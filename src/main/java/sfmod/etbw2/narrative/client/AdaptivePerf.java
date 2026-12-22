package sfmod.etbw2.narrative.client;

import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;

/**
 * 2.7.0：自适应性能调控器——演出期间所有"重活"（section 烘焙、区块注入）的预算闸门。
 *
 * <p><b>目标</b>：主线程只跑演出分镜；预载/烘焙按帧预算切片，且预算随机器负载动态伸缩：
 * 机器好就多干（尽快备好场景），机器差/内存吃紧就自动降速甚至暂停，绝不因预载抢主线程
 * 导致掉帧、卡演出、乃至内存过载崩溃（用户整合包主播机器 C 盘只剩 2G 的教训）。</p>
 *
 * <p><b>输入</b>：①CPU 可用核数（一次性）；②每 tick 采样的帧时（FPS 倒数）；
 * ③JVM 堆内存占用率；④系统可用物理内存（可选，读不到忽略）。</p>
 *
 * <p><b>输出</b>：{@link #sectionBudget()} / {@link #chunkInjectBudget()}：
 * 0=本 tick 完全让路（只跑演出），1~N=可做的最大件数。</p>
 */
public final class AdaptivePerf {
    private static final Logger LOGGER = LoggerFactory.getLogger("etbw2_narrative");

    /** 帧时阈值（ms）：超过即认为帧率吃紧，逐步降预算。60FPS≈16.7ms。 */
    private static final float FRAME_BUDGET_MS = 22.0f;   // ≈45FPS 以下开始收敛
    private static final float FRAME_CRITICAL_MS = 40.0f; // ≈25FPS 以下只做最低限度
    /** 堆占用率阈值：超过停止预载（防 OOM）。 */
    private static final double HEAP_CRITICAL = 0.90;
    private static final double HEAP_WARN = 0.78;
    /** 预算上下限。 */
    private static final int SECTION_MAX = 4;
    private static final int SECTION_MIN = 0;
    private static final int CHUNK_MAX = 12;
    private static final int CHUNK_MIN = 0;
    /** 2.8.23 方案 A：演出揭幕期区块注入保底——过载闸门 cap=0 时仍保证每 tick 至少注入这些块。 */
    private static final int CHUNK_CINEMATIC_FLOOR = 6;

    private static final int CORES = Math.max(1, Runtime.getRuntime().availableProcessors());
    private static final MemoryMXBean MEM = ManagementFactory.getMemoryMXBean();

    /** 平滑帧时（EMA），避免单帧抖动误判。 */
    private static volatile float smoothFrameMs = 16.7f;
    private static volatile long lastTickNs;
    private static volatile boolean loggedCap = false;

    private AdaptivePerf() {
    }

    /** 每客户端 tick 调用一次（主线程，START 阶段），更新负载观测。 */
    public static void sample() {
        long now = System.nanoTime();
        long prev = lastTickNs;
        lastTickNs = now;
        if (prev == 0L) {
            return;
        }
        float dtMs = (now - prev) / 1_000_000.0f;
        // 忽略异常大间隔（切后台/断点），不当作负载
        if (dtMs <= 0.0f || dtMs > 500.0f) {
            return;
        }
        smoothFrameMs = smoothFrameMs * 0.85f + dtMs * 0.15f;
    }

    /** section 烘焙本 tick 预算。 */
    public static int sectionBudget() {
        int cap = baseCap();
        if (cap == 0) {
            return SECTION_MIN;
        }
        int scaled = Math.round(SECTION_MAX * cap / 4.0f);
        return Math.max(SECTION_MIN, Math.min(SECTION_MAX, scaled));
    }

    /** 区块注入本 tick 预算（覆盖 ShadowWorldManager 写死的 INJECT_PER_TICK）。 */
    public static int chunkInjectBudget() {
        int cap = baseCap();
        if (cap == 0) {
            return CHUNK_MIN;
        }
        int scaled = Math.round(CHUNK_MAX * cap / 4.0f);
        return Math.max(CHUNK_MIN, Math.min(CHUNK_MAX, scaled));
    }

    /**
     * 2.8.23 方案 A：演出揭幕期专用区块注入预算——只降速、不停摆。
     * <p>与普通 {@link #chunkInjectBudget()} 的区别：即便负载闸门判定 cap=0（帧时≥40ms
     * 或堆≥90%），也保底返回 {@link #CHUNK_CINEMATIC_FLOOR} 块/tick，确保 injectQueue
     * 一定被消费、地形一定编译出来。根因：plot1 跨维度演出中光影 prewarm 卡 3.7s 顶高帧时
     * 触发 cap=0 → budget=0 → 队列永不消费 → 天空出（shaderspoof 独立切换）而地形全无。</p>
     * <p>代价：低端机揭幕期可能略掉帧，但地形必然就绪——这正是 "cinematic unaffected"
     * 的设计初衷（旧逻辑只保了分镜、漏保了演出地形）。</p>
     */
    public static int chunkInjectBudgetCinematic() {
        return Math.max(CHUNK_CINEMATIC_FLOOR, chunkInjectBudget());
    }

    /**
     * 0~4 的全局负载档位：0=停做预载（内存/帧率告急），4=满速。
     * 综合 CPU 核数、帧时、堆占用取最保守者。
     */
    private static int baseCap() {
        int cap = 4;
        // CPU：核数少（≤2）上限压到 2
        if (CORES <= 2) {
            cap = Math.min(cap, 2);
        } else if (CORES <= 4) {
            cap = Math.min(cap, 3);
        }
        // 帧时：越慢档位越低
        float f = smoothFrameMs;
        if (f >= FRAME_CRITICAL_MS) {
            cap = Math.min(cap, 0);
        } else if (f >= FRAME_BUDGET_MS) {
            cap = Math.min(cap, 1);
        } else if (f >= 18.0f) {
            cap = Math.min(cap, 2);
        }
        // 堆：占用率高直接停（防 OOM）；注意用 after-GC 之外的当前占用
        double heap = heapUsage();
        if (heap >= HEAP_CRITICAL) {
            cap = 0;
        } else if (heap >= HEAP_WARN) {
            cap = Math.min(cap, 1);
        }
        if (cap == 0 && !loggedCap) {
            loggedCap = true;
            LOGGER.warn("[adaptiveperf] overload guard engaged (frame={}ms heap={}%) — section preload paused; chunk inject keeps floor budget in cinematic",
                    String.format("%.1f", f), String.format("%.0f", heap * 100.0));
        } else if (cap > 0) {
            loggedCap = false;
        }
        return cap;
    }

    private static double heapUsage() {
        try {
            long used = MEM.getHeapMemoryUsage().getUsed();
            long max = MEM.getHeapMemoryUsage().getMax();
            return max > 0 ? (double) used / (double) max : 0.0;
        } catch (Throwable t) {
            return 0.0;
        }
    }

    /** 诊断字符串（HUD/日志用）。 */
    public static String describe() {
        return String.format("perf cap=%d/4 frame=%.1fms heap=%.0f%% cores=%d",
                baseCap(), smoothFrameMs, heapUsage() * 100.0, CORES);
    }

    /** 供外部在会话开始时重置平滑值（避免上一场的负载残留影响新一场）。 */
    public static void reset() {
        smoothFrameMs = 16.7f;
        lastTickNs = 0L;
        loggedCap = false;
    }

    @SuppressWarnings("unused")
    private static void refs() {
        Minecraft mc = Minecraft.getInstance();
    }
}
