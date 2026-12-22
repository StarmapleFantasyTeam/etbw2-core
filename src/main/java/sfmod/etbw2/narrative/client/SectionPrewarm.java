package sfmod.etbw2.narrative.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.ChunkRenderDispatcher;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.core.BlockPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import sfmod.etbw2.narrative.mixin.LevelRendererPrewarmAccessor;
import sfmod.etbw2.narrative.mixin.ViewAreaPrewarmInvoker;

/**
 * 2.7.0：section 预烘焙——移植《地牢列车》ClientPortalPrewarm/PortalPrewarmTicker，
 * 解 2.6.x "mesh 编译滞后（紫雾）" 遗留问题。
 *
 * <p><b>为什么</b>：2.6.7 原地覆盖把区块注入 ClientChunkCache 后靠 setSectionDirty 标脏
 * 等渲染器自己编译。Embeddium 下刚注入/视窗边缘的 section 不一定及时进编译队列。
 * 本类改为<b>主动</b>把目标区域 RenderChunk 按「离中心从近到远」逐个走原版
 * {@code rebuildChunkSync} 同步重建——通过 mixin Accessor/Invoker 访问
 * （编译期自动 remap，dev/prod 双环境一致，比反射可靠）。</p>
 *
 * <p><b>时序</b>：Begin 时 {@link #arm} 圈定目标 section（中心邻域，按距离平方排序）；
 * 揭幕后每 tick 由 {@link #tick} 烘焙最多 N 个（N 由
 * {@link AdaptivePerf#sectionBudget()} 给，性能差自动降到 0~1）。全程后台静默、无加载屏、
 * 不占剧情时间。Embeddium 兼容：若 Embeddium 替换了 LevelRenderer 的这些字段，
 * 访问会异常，此时自动禁用烘焙、退回 2.6.7 标脏行为（不崩）。</p>
 */
public final class SectionPrewarm {
    private static final Logger LOGGER = LoggerFactory.getLogger("etbw2_narrative");

    private static final int RADIUS_XZ = 3;   // section 半径（±3 → 7×7=49 个/层）
    private static final int RADIUS_Y = 1;    // ±1 层
    private static final long TTL_NANOS = 15_000_000_000L;  // 15s 窗口

    private static volatile boolean armed = false;
    private static volatile long armedAt;
    private static volatile long ttlNanos = TTL_NANOS;
    private static volatile int centreX;
    private static volatile int centreY;
    private static volatile int centreZ;
    private static long[] pending = new long[0];
    private static int cursor = 0;
    /** 2.8.3：就绪前被推迟的 section（区块注入/光照尚未到位），下一 tick 重新尝试，
     *  而不是永久跳过——永久跳过会让这些 section 保持未编译，表现为纯黑面/接缝。 */
    private static final java.util.ArrayDeque<Long> deferred = new java.util.ArrayDeque<>();
    private static volatile int bakedCount = 0;
    private static volatile boolean disabled = false;   // Embeddium 不兼容时整体禁用

    private SectionPrewarm() {
    }

    public static void arm(double blockX, double blockY, double blockZ) {
        arm(blockX, blockY, blockZ, TTL_NANOS);
    }

    /**
     * 2.7.4：战斗期静默预载用的加长窗口重载——战斗可能远超 CG 的 15s 标准窗口，
     * 移动端预算低时 147 个 section 在 15s 内烘焙不完，需要更长的渐进窗口。
     * 烘焙成果在渲染缓存中持久有效（TTL 只是停止继续烘焙，不影响已烘焙的 mesh）。
     */
    public static void arm(double blockX, double blockY, double blockZ, long ttlNanosOverride) {
        int sx = ((int) blockX) >> 4;
        int sy = ((int) blockY) >> 4;
        int sz = ((int) blockZ) >> 4;
        centreX = sx;
        centreY = sy;
        centreZ = sz;
        pending = spanAround(sx, sy, sz);
        cursor = 0;
        deferred.clear();
        armedAt = System.nanoTime();
        ttlNanos = ttlNanosOverride;
        armed = true;
        bakedCount = 0;
        LOGGER.info("[prewarm] armed at section ({},{},{}) — {} sections, near→far",
                sx, sy, sz, pending.length);
    }

    public static void reset() {
        armed = false;
        pending = new long[0];
        cursor = 0;
        deferred.clear();
    }

    public static boolean live() {
        return armed && !disabled && System.nanoTime() - armedAt <= ttlNanos;
    }

    public static int bakedCount() {
        return bakedCount;
    }

    /** 每客户端 tick 调用（主线程）；预算由 AdaptivePerf 自适应给出。 */
    public static void tick() {
        if (!live()) {
            return;
        }
        int budget = AdaptivePerf.sectionBudget();
        if (budget <= 0) {
            return;   // 性能吃紧：让路给演出，绝不抢占主线程
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        LevelRenderer renderer = mc.levelRenderer;
        if (level == null || renderer == null) {
            return;
        }
        ViewArea viewArea;
        ChunkRenderDispatcher dispatcher;
        try {
            viewArea = ((LevelRendererPrewarmAccessor) renderer).etbw2nar$viewArea();
            dispatcher = ((LevelRendererPrewarmAccessor) renderer).etbw2nar$chunkRenderDispatcher();
        } catch (Throwable t) {
            disable("accessor failed: " + t.toString());
            return;
        }
        if (viewArea == null || dispatcher == null) {
            return;   // 渲染器尚未初始化
        }
        // 2.8.3：本 tick 的工作项 = 上 tick 推迟的（优先重试）+ 尚未处理的主队列。
        // 用本地列表承载，避免原地改数组；每 tick 预算仍由 AdaptivePerf 限制。
        java.util.ArrayDeque<Long> work = new java.util.ArrayDeque<>();
        work.addAll(deferred);
        deferred.clear();
        for (int i = cursor; i < pending.length; i++) {
            work.addLast(pending[i]);
        }
        cursor = pending.length;   // 主队列全部交给 work 统一调度
        RenderRegionCache regions = null;
        int attempted = 0;
        while (attempted < budget && !work.isEmpty()) {
            long packed = work.pollFirst();
            int sx = secX(packed);
            int sy = secY(packed);
            int sz = secZ(packed);
            attempted++;
            try {
                if (!level.getChunkSource().hasChunk(sx, sz)) {
                    deferred.addLast(packed);   // 2.8.3：区块还没注入到位 → 推迟重试（不再永久跳过）
                    continue;
                }
                BlockPos origin = new BlockPos(sx << 4, sy << 4, sz << 4);
                if (!level.getLightEngine().lightOnInSection(
                        net.minecraft.core.SectionPos.of(origin))) {
                    deferred.addLast(packed);   // 2.8.3：光照没算完 → 推迟重试
                    continue;
                }
                ChunkRenderDispatcher.RenderChunk chunk =
                        ((ViewAreaPrewarmInvoker) viewArea).etbw2nar$getRenderChunkAt(origin);
                if (chunk == null) {
                    deferred.addLast(packed);   // 渲染块尚未建立 → 推迟重试
                    continue;
                }
                if (!chunk.isDirty()) {
                    if (chunk.getCompiledChunk() != null) {
                        bakedCount++;   // 已编译
                    }
                    continue;
                }
                if (regions == null) {
                    regions = new RenderRegionCache();
                }
                dispatcher.rebuildChunkSync(chunk, regions);
                chunk.setNotDirty();
                bakedCount++;
            } catch (Throwable t) {
                if (attempted == 1) {
                    LOGGER.warn("[prewarm] rebuild failed (disabling prewarm, non-fatal): {}", t.toString());
                    disable("rebuild failed");
                    return;
                }
            }
        }
        // 把本 tick 未处理完的工作项写回主队列供下一 tick 继续。
        // 注意：deferred 单独保留（下 tick 通过 work 优先重试），不并入 pending，避免重复入队。
        long[] merged = new long[work.size()];
        int w = 0;
        for (long p : work) { merged[w++] = p; }
        pending = merged;
        cursor = 0;
        if (work.isEmpty() && deferred.isEmpty()) {
            LOGGER.info("[prewarm] done — baked/verified {} sections", bakedCount);
            reset();
        }
    }

    private static void disable(String why) {
        if (!disabled) {
            disabled = true;
            armed = false;
            LOGGER.warn("[prewarm] disabled ({}); falling back to 2.6.7 dirty-mark behavior", why);
        }
    }

    /** 中心邻域 section，按距离平方从近到远排序（镜头一带先编译）。 */
    private static long[] spanAround(int cx, int cy, int cz) {
        int n = (2 * RADIUS_XZ + 1) * (2 * RADIUS_Y + 1) * (2 * RADIUS_XZ + 1);
        long[] span = new long[n];
        int[] order = new int[n];
        int k = 0;
        for (int dy = -RADIUS_Y; dy <= RADIUS_Y; dy++) {
            for (int dx = -RADIUS_XZ; dx <= RADIUS_XZ; dx++) {
                for (int dz = -RADIUS_XZ; dz <= RADIUS_XZ; dz++) {
                    span[k] = pack(cx + dx, cy + dy, cz + dz);
                    order[k] = dx * dx + 4 * dy * dy + dz * dz;
                    k++;
                }
            }
        }
        for (int i = 1; i < n; i++) {
            long s = span[i];
            int d = order[i];
            int j = i - 1;
            while (j >= 0 && order[j] > d) {
                span[j + 1] = span[j];
                order[j + 1] = order[j];
                j--;
            }
            span[j + 1] = s;
            order[j + 1] = d;
        }
        return span;
    }

    private static long pack(int x, int y, int z) {
        return (long) (x & 0x3FFFFF) << 42 | (long) (y & 0xFFFFF) << 22 | (long) z & 0x3FFFFFL;
    }

    private static int secX(long p) { return (int) (p >> 42); }
    private static int secY(long p) { return (int) (p << 22 >> 44); }
    private static int secZ(long p) { return (int) (p << 42 >> 42); }
}
