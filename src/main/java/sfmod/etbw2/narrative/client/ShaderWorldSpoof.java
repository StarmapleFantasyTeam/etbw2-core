package sfmod.etbw2.narrative.client;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;

/**
 * 2.7.0：光影「维度欺骗」中枢——移植《地牢列车》ShaderWorld 思路，用于 plot1
 * 影子会话期间让 Oculus/Iris 用目标维度（地狱/末地）的天空、雾、光照来渲染，
 * 而无需真的切换玩家维度（零存档污染 / 零 setLevel / 零 GL arena 重建）。
 *
 * <p><b>原理</b>：Oculus/Iris 通过 {@code Iris.getCurrentDimension()} 决定用哪套
 * shader 管线。我们用一个 mixin 在该方法 RETURN 处读取本类的 {@link #irisOverride()}，
 * 返回伪造的 DimensionId.NETHER / END。反射拿到真实枚举对象，不硬依赖任何光影类。</p>
 *
 * <p><b>双包名兼容</b>：1.20.1 Forge Oculus 用 {@code net.coderbot.iris.*}（旧包名），
 * 1.21.1 Iris 用 {@code net.irisshaders.iris.*}（新包名）。两者方法签名一致，本类
 * 先试新包名、再试旧包名，全失败则静默降级（天空 spoof 跳过，游戏照常，绝不崩）。</p>
 *
 * <p><b>时序</b>：服务端在时间轴节点发 spoof 包（或客户端演出节点直接调
 * {@link #setReporting(World)}），揭幕前设目标维度、收束时 {@link #reset()}。
 * 带稳定滞后（连续 N 帧才开始 / 才结束），避免光影管线反复重建导致频闪。</p>
 */
public final class ShaderWorldSpoof {
    private static final Logger LOGGER = LoggerFactory.getLogger("etbw2_narrative");

    /** 目标光影维度。 */
    public enum World {
        OVERWORLD, NETHER, END
    }

    /** 切换滞后：连续多少帧声明同一目标后才真正生效（防管线反复重建/频闪）。 */
    private static final int SWAP_HOLD_FRAMES = 12;

    private static volatile World reporting = World.OVERWORLD;
    private static volatile World candidate = World.OVERWORLD;
    private static int candidateHold = 0;

    private static volatile boolean irisResolved = false;
    private static volatile Object idNether;
    private static volatile Object idEnd;
    private static volatile Method getPipelineManager;
    private static volatile Method preparePipeline;
    // 2.8.16：光影健康探测——用于判断"光影是否真正在渲染"，避免光影包编译失败/
    // 未启用时 prewarm/spoof 仍反复 Destroy/Create 管线，导致 Embeddium GL 句柄失效崩溃。
    private static volatile Method isShaderPackInUse;
    private static volatile Method getCurrentPipeline;
    private static volatile boolean spoofEnabled = false;
    /**
     * 2.4.0：光影失效锁存。Oculus 在光影包编译失败（如 C7537 语法错）时会反复
     * 「disable shaders → 重建管线」，此刻 getCurrentPipeline() 短暂为 null 又恢复，
     * 我方 spoof 若在此期间切维度会触发 Iris 反复 Destroy/Create 管线 →
     * Embeddium GL 句柄失效崩溃（实测 19:19:13 切 NETHER → 19:19:21 Handle is not valid）。
     * 一旦探测到光影不可用立即锁存，本会话内不再 spoof（reset 到 OVERWORLD），
     * 只有当探测连续稳定为「光影在用」一段时间后才解锁，杜绝边界抖动。
     */
    private static volatile boolean shaderDeadLatch = false;
    private static volatile int    shaderHealthyFrames = 0;
    private static final int       HEALTHY_FRAMES_TO_UNLATCH = 200; // ~10s 稳定才解锁

    /**
     * 2.5.0（路线 A）：pipeline 预建幂等 latch——一个演出会话只真正编译一次。
     *
     * <p>背景：Oculus {@code PipelineManager.preparePipeline(dim)} 首次编译会调用
     * {@code levelRenderer.allChanged()} 重建整个 GL arena（实测 3044ms），伴随 Embeddium
     * 把地形 mesh 全部作废重建——这正是"开播卡一下 + 地形消失又重渲染"的根因，且若与
     * 注入式区块上传同帧撞车，就会 {@code Handle is not valid} 崩溃。</p>
     *
     * <p>路线 A：把这次编译前移到「进范围静默预载」阶段（战斗期，玩家注意力在 BOSS 上、
     * 区块尚未注入），开播时从 {@code pipelinesPerDimension} 缓存直接取、零编译零 arena 重建。
     * 本 latch 保证进范围预建 + 开播兜底调用之间只真正编译一次，杜绝双次 allChanged。</p>
     *
     * <p>只在真正发起编译时置位；因光影未就绪而跳过时不置位，允许开播时重试。
     * 编译抛异常同样置位（光影包编译失败就别再试，避免反复 Destroy/Create）。</p>
     */
    private static volatile boolean prewarmAttempted = false;

    private ShaderWorldSpoof() {
    }

    /** 演出节点请求把光影切到目标维度（带滞后，下一帧起累积）。 */
    public static void setReporting(World world) {
        World w = world == null ? World.OVERWORLD : world;
        if (w == candidate) {
            return;
        }
        candidate = w;
        candidateHold = 0;
    }

    /** 立即复位到主世界（演出收束/跳过/登出；跳过滞后以尽快还原）。 */
    public static void reset() {
        candidate = World.OVERWORLD;
        reporting = World.OVERWORLD;
        candidateHold = 0;
        // 2.4.0：登出/收束时清掉滞后计数，避免残留在 SWAP_HOLD 边界上继续切维度。
        shaderHealthyFrames = 0;
        // 2.5.0：新会话允许重新预建 pipeline（上一场已编译的缓存由 Oculus 自己持有）。
        prewarmAttempted = false;
    }

    /** 当前已生效的光影维度（诊断用）。 */
    public static World reporting() {
        return reporting;
    }

    /**
     * 每客户端 tick 调用：推进切换滞后。须在主线程（含 Minecraft.getInstance()）。
     */
    public static void tick() {
        if (Minecraft.getInstance() == null || Minecraft.getInstance().level == null) {
            return;
        }
        // 2.8.16：光影未真正启用时（编译失败/被禁用）不推进 spoof 状态，
        // 从源头避免 Iris 反复切维度重建管线（Embeddium GL 句柄失效崩溃）。
        if (!shadersActive()) {
            candidateHold = 0;
            return;
        }
        if (candidate == reporting) {
            candidateHold = 0;
            return;
        }
        if (++candidateHold >= SWAP_HOLD_FRAMES) {
            World prev = reporting;
            reporting = candidate;
            candidateHold = 0;
            LOGGER.info("[shaderspoof] reporting {} -> {} (irisSpoof={})", prev, reporting, spoofEnabled);
        }
    }

    /**
     * 供 Iris mixin 在 {@code getCurrentDimension()} RETURN 处调用。
     * 返回伪造的 DimensionId（NETHER/END）或 null（不覆盖→保持真实维度）。
     */
    public static Object irisOverride() {
        if (!spoofEnabled || reporting == World.OVERWORLD) {
            return null;
        }
        resolveIris();
        if (!spoofEnabled || !shadersActive()) {
            return null;  // 2.8.16：光影未真正启用时不伪造维度，避免触发管线切维度重建
        }
        return reporting == World.NETHER ? idNether : idEnd;
    }

    /** 伪造天空角度：目标维度的 DimensionType.timeOfDay(dayTime)，让末地星空/地狱天幕正确。 */
    public static Float spoofedSkyAngle() {
        if (!spoofEnabled || reporting == World.OVERWORLD || !shadersActive()) {
            return null;  // 2.8.16：光影未启用时不伪造天空角度
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null) {
            return null;
        }
        try {
            ResourceKey<DimensionType> key = reporting == World.NETHER
                    ? BuiltinDimensionTypes.NETHER : BuiltinDimensionTypes.END;
            DimensionType type = mc.level.registryAccess()
                    .registryOrThrow(net.minecraft.core.registries.Registries.DIMENSION_TYPE).get(key);
            return type == null ? null : type.timeOfDay(mc.level.getDayTime());
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 2.8.16：光影是否"真正在渲染"（区别于"反射绑定到了 Iris 类"）。
     *
     * <p>背景：Oculus/Iris 在光影包编译失败时会打印 "disabling shaders!" 并销毁管线，
     * 但 Iris 类仍在场、反射绑定仍成功（spoofEnabled=true）。此时若继续调用
     * preparePipeline 预编译 / 用 spoof 切维度，会让 Iris 在这种"已禁用"状态下反复
     * Destroy/Create 管线；叠加 Embeddium 时其 GL buffer 句柄失效，直接
     * {@code IllegalStateException: Handle is not valid} 崩溃。</p>
     *
     * <p>判据（保守，绝不误伤正常光影用户）：拿到信号且明确报告"未启用/无活管线"才
     * 判定不可用；老版本 Iris 无这些 API（信号缺失）则放行，维持 2.8.15 及以前行为。</p>
     */
    public static boolean shadersActive() {
        resolveIris();
        if (!spoofEnabled) {
            return false;  // 连 Iris 都不在场 → 光影一定没在跑
        }
        // 2.4.0：一旦探测到光影失效就锁存，避免编译失败边界反复切维度诱发 GL 崩溃。
        if (shaderDeadLatch) {
            if (probeShadersUsable()) {
                if (++shaderHealthyFrames >= HEALTHY_FRAMES_TO_UNLATCH) {
                    shaderDeadLatch = false;
                    shaderHealthyFrames = 0;
                    LOGGER.info("[shaderspoof] shader healthy again — unlatching spoof enable");
                }
            } else {
                shaderHealthyFrames = 0;
            }
            return false;
        }
        boolean usable = probeShadersUsable();
        if (!usable) {
            shaderDeadLatch = true;
            shaderHealthyFrames = 0;
            LOGGER.warn("[shaderspoof] shader pipeline unusable — LATCH OFF (prevents Iris pipeline rebuild crash)");
            return false;
        }
        return true;
    }

    /** 光影健康探测：明确报告未启用 / 无活管线 → false；老版 Iris 无信号 → true（保持旧行为）。 */
    private static boolean probeShadersUsable() {
        boolean haveSignal = false;
        if (isShaderPackInUse != null) {
            try {
                Object r = isShaderPackInUse.invoke(null);
                if (r instanceof Boolean) {
                    haveSignal = true;
                    if (!((Boolean) r).booleanValue()) {
                        return false;  // Iris 明确报告光影未启用
                    }
                }
            } catch (Throwable ignore) {
            }
        }
        if (getCurrentPipeline != null) {
            try {
                Object pipeline = getCurrentPipeline.invoke(null);
                haveSignal = true;
                if (pipeline == null) {
                    return false;  // 没有活的光影管线（编译失败被禁用时即此状态）
                }
            } catch (Throwable ignore) {
            }
        }
        // 有信号但都报告在用 → true；无任何信号（老版 Iris）→ true（放行，保持旧行为）
        return true;
    }

    /**
     * 预编译三套光影管线（地狱/末地/主世界），消除首次切换时的 shader 编译卡顿。
     * 纯反射 + 全容错；拿不到就跳过（只是切换时可能卡一瞬，不影响正确性）。
     *
     * <p><b>2.5.0 路线 A</b>：本方法由「进范围静默预载」（{@code Plot1Preloader}）提前调用，
     * 把 Oculus 首次编译的 {@code allChanged()} / GL arena 重建挪到战斗期，开播时走缓存零编译。
     * 幂等：一个会话只真正编译一次；<b>不</b>因 {@code shadersActive()} 短暂 false 而锁死
     * （那样"最需要预建时光影编译失败 → 跳过 → 开播现编译 → 崩"）。只有真正发起编译
     * 或捕获到编译异常才置 {@link #prewarmAttempted}，避免反复 Destroy/Create。</p>
     */
    public static void prewarmPipelines() {
        resolveIris();
        if (!spoofEnabled || getPipelineManager == null || preparePipeline == null) {
            return;
        }
        // 2.5.0：幂等——进范围已建 / 上次编译失败，开播兜底调用都直接跳过，绝不二次 allChanged。
        if (prewarmAttempted) {
            return;
        }
        // 2.5.0：光影未就绪时不置 latch，允许开播时重试；下层的 shaderDeadLatch 才是
        // 「反复失效」的锁存，二者分工：这里管"只编一次"，那里管"光影抖动"。
        if (!shadersActive()) {
            LOGGER.info("[shaderspoof] prewarm deferred: shaderpack not active yet — will retry at cutscene begin");
            return;
        }
        // 走到这里才真正要编译：立即置 latch，杜绝任何并发/重入造成的双次编译。
        prewarmAttempted = true;
        World was = reporting;
        try {
            reporting = World.OVERWORLD;   // 临时屏蔽 spoof，读到真实维度
            Object real = null;
            try {
                Class<?> irisCls = Class.forName(irisBase() + ".Iris");
                Method getCurrent = irisCls.getMethod("getCurrentDimension");
                real = getCurrent.invoke(null);
            } catch (Throwable ignored) {
            }
            Object manager = getPipelineManager.invoke(null);
            long t0 = System.nanoTime();
            if (idNether != null) preparePipeline.invoke(manager, idNether);
            if (idEnd != null) preparePipeline.invoke(manager, idEnd);
            if (real != null) preparePipeline.invoke(manager, real);
            LOGGER.info("[shaderspoof] pipelines pre-warmed in {} ms (ahead of cutscene, arena rebuild isolated)",
                    (System.nanoTime() - t0) / 1_000_000L);
        } catch (Throwable t) {
            // 编译失败（如光影包语法错）：latch 已在上面置位 → 本会话不再重试，避免反复 Destroy/Create。
            // 开播时 shadersActive() 会检测到光影失效并锁存，irisOverride 不 spoof，保持真实维度 → 不崩。
            LOGGER.warn("[shaderspoof] pipeline pre-warm failed (non-fatal, latched for this session): {}", t.toString());
        } finally {
            reporting = was;
        }
    }

    /** 是否已探测到可用的光影模组（诊断用）。 */
    public static boolean spoofAvailable() {
        resolveIris();
        return spoofEnabled;
    }

    /** 探测并缓存 Iris/Oculus 反射句柄。双包名 + 全容错。 */
    private static synchronized void resolveIris() {
        if (irisResolved) {
            return;
        }
        irisResolved = true;
        for (String base : new String[]{"net.irisshaders.iris", "net.coderbot.iris"}) {
            try {
                Class<?> dimId = Class.forName(base + ".shaderpack.DimensionId");
                Object nether = dimId.getField("NETHER").get(null);
                Object end = dimId.getField("END").get(null);
                Class<?> iris = Class.forName(base + ".Iris");
                Method getMgr = iris.getMethod("getPipelineManager");
                // 2.8.16：健康检查句柄，各自容错——老版本 Iris 无这些方法时保持 null，
                // shadersActive() 会据此放行（维持旧行为），不误伤正常光影用户。
                try {
                    isShaderPackInUse = iris.getMethod("isShaderPackInUse");
                } catch (Throwable ignore) {
                    isShaderPackInUse = null;
                }
                try {
                    getCurrentPipeline = iris.getMethod("getCurrentPipeline");
                } catch (Throwable ignore) {
                    getCurrentPipeline = null;
                }
                Class<?> namespacedId = Class.forName(base + ".shaderpack.materialmap.NamespacedId");
                Class<?> pipelineMgr = Class.forName(base + ".pipeline.PipelineManager");
                Method prepare = pipelineMgr.getMethod("preparePipeline", namespacedId);
                idNether = nether;
                idEnd = end;
                getPipelineManager = getMgr;
                preparePipeline = prepare;
                spoofEnabled = true;
                LOGGER.info("[shaderspoof] shader pipeline bound via {} (mixins will override getCurrentDimension)", base);
                return;
            } catch (ClassNotFoundException e) {
                // 该包名不存在，试下一个
            } catch (Throwable t) {
                LOGGER.warn("[shaderspoof] {} present but reflection failed (non-fatal): {}", base, t.toString());
            }
        }
        LOGGER.info("[shaderspoof] no compatible Iris/Oculus detected — shader world spoof disabled (vanilla sky)");
    }

    private static String irisBase() {
        // resolveIris 已保证命中其一；用 idNether 的实际类名反推包名。
        if (idNether == null) {
            return "net.coderbot.iris";
        }
        String cn = idNether.getClass().getName();
        int idx = cn.indexOf(".shaderpack.DimensionId");
        return idx > 0 ? cn.substring(0, idx) : "net.coderbot.iris";
    }
}
