package sfmod.etbw2.narrative.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.network.NarrativePackets;
import sfmod.etbw2.narrative.network.Plot1PreloadReadyPacket;

/**
 * 2.7.4 plot1 战斗期「静默预载」客户端执行器——<b>全程无任何加载 UI</b>。
 *
 * <p><b>为什么</b>（用户定案）：正式剧情里，玩家击败蜂后 → 蜂后要开始与玩家对话。
 * 如果此刻弹出「剧情加载中」黑屏等待，别人看到的就是「打败了 BOSS、屏幕突然黑了、
 * 右下角加载、转圈完了刚被打败的角色才开始说话」——衔接感全无。所以预载必须发生在
 * <b>战斗期间</b>：玩家和蜂后打得正凶时，后台悄悄把剧情开场所需的地形 section
 * 预烘焙好（复用 {@link SectionPrewarm}，预算由 {@link AdaptivePerf} 自适应，
 * 性能差自动让路，绝不抢占战斗帧）。等玩家真正打出致命一击时，场景早已就绪——
 * 击杀即播，浑然一体。</p>
 *
 * <p><b>生命周期</b>（服务端 {@code Plot1PreloadGate} 权威驱动）：</p>
 * <ul>
 *   <li>战斗开始（蜂后受玩家伤害）→ 服务端下发 begin → 本类静默预载，完成后回报
 *       {@link Plot1PreloadReadyPacket}；</li>
 *   <li>清理只发生在：① 蜂后超时未受伤害 <b>且</b> 无玩家在半径内；② 玩家退档。
 *       <b>玩家死亡不清理</b>——60 秒窗口内回来补刀时预载还在，最后一击不用重等；
 *       退档时由 {@code NarrativeClientEvents.onClientLogout} 统一清理（防缓存占内存）；</li>
 *   <li>预载完成前致命伤被服务端吸收（蜂后不掉血）——玩家感知就是「最后一击总是
 *       打得动」，实际闸门在无声地保证开播质量。</li>
 * </ul>
 *
 * <p><b>fail-open</b>：30 秒内预载未收敛（移动端极慢/预烘焙不可用）也照样回报就绪——
 * 宁可开播后由 CG begin 再 arm 补余量，也不让玩家无限期打不死蜂后。</p>
 *
 * <p><b>指令触发不受影响</b>：{@code /etbw2 play_cg} 直接触发、没有前置战斗过程，
 * 继续走原有「实景预布置」加载画面流程（用户定案保留）。</p>
 */
public final class Plot1Preloader {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    /** 客户端 fail-open：预载超过该时长未收敛也回报就绪（服务端还有 60s 二级兜底）。 */
    private static final long FAIL_OPEN_MS = 30_000L;
    /** 战斗期预烘焙的加长窗口：战斗可能比 CG 的 15s 标准窗口长得多。 */
    private static final long PREWARM_TTL_NANOS = 120_000_000_000L;

    private static volatile boolean active = false;
    private static volatile boolean readySent = false;
    private static volatile long beginAtMs;

    private Plot1Preloader() {
    }

    /**
     * 收到服务端指令（主线程）。begin=true 静默预载；begin=false 清理。
     */
    public static void onPacket(boolean begin, double x, double y, double z) {
        if (!begin) {
            clear("server clear");
            return;
        }
        // CG 已在播（或正在触发中）：预载无从谈起，也不得与 CG begin 的 arm 抢状态
        if (CutsceneClient.isActive()) {
            return;
        }
        active = true;
        readySent = false;
        beginAtMs = System.currentTimeMillis();
        try {
            SectionPrewarm.arm(x, y, z, PREWARM_TTL_NANOS);
            LOGGER.info("[plot1-preload] battle preload started at section ({},{},{}) — silent, no UI",
                    ((int) x) >> 4, ((int) y) >> 4, ((int) z) >> 4);
        } catch (Throwable t) {
            LOGGER.warn("[plot1-preload] prewarm arm failed (will report ready anyway): {}", t.toString());
        }
        // 2.5.0 路线 A：把 Oculus 光影 pipeline 首次编译（allChanged → GL arena 重建）
        // 从「击杀开播瞬间」前移到「进范围战斗期」——此刻区块尚未注入，arena 重建不与注入撞车。
        // 开播时 ShadowWorldManager.begin() 的同名调用因幂等 latch 直接跳过，走缓存零编译。
        // 全容错：光影不可用/未装 Oculus 时内部静默跳过，绝不影响预载主流程。
        try {
            ShaderWorldSpoof.prewarmPipelines();
        } catch (Throwable t) {
            LOGGER.warn("[plot1-preload] pipeline prewarm (route A) failed (non-fatal): {}", t.toString());
        }
    }

    /** 每客户端 tick 调用（调用方已包 try-catch）：预载收敛即回报就绪。 */
    public static void tick() {
        if (!active || readySent) {
            return;
        }
        boolean settled;
        try {
            // !live() 覆盖三种收敛：烘焙完成（armed 置 false）/ Embeddium 不兼容禁用 / TTL 到期
            settled = !SectionPrewarm.live();
        } catch (Throwable t) {
            settled = true;
        }
        boolean failOpen = System.currentTimeMillis() - beginAtMs > FAIL_OPEN_MS;
        if (settled || failOpen) {
            readySent = true;
            try {
                NarrativePackets.INSTANCE.sendToServer(new Plot1PreloadReadyPacket());
                LOGGER.info("[plot1-preload] ready reported (prewarmSettled={}, failOpen={})",
                        settled, failOpen);
            } catch (Throwable t) {
                LOGGER.warn("[plot1-preload] ready report failed: {}", t.toString());
            }
        }
    }

    /** 清理（退档 / 服务端 clear 指令）。烘焙成果在渲染缓存里自然老化，不做破坏性回收。 */
    public static void clear(String why) {
        if (active) {
            LOGGER.info("[plot1-preload] cleared ({})", why);
        }
        active = false;
        readySent = false;
        try {
            SectionPrewarm.reset();
        } catch (Throwable ignored) {
        }
    }
}
