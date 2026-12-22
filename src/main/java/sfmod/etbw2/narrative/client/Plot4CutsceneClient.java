package sfmod.etbw2.narrative.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.cutscene.CgSharedParams;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.ModSounds;
import sfmod.etbw2.narrative.cutscene.CutsceneConfig;
import sfmod.etbw2.narrative.cutscene.Plot4Lines;
import sfmod.etbw2.narrative.cutscene.Plot4Timeline;
import sfmod.etbw2.narrative.network.CutsceneSkipPacket;
import sfmod.etbw2.narrative.network.NarrativePackets;
import sfmod.etbw2.narrative.network.CutsceneClientFinishedPacket;
import sfmod.etbw2.narrative.network.Plot4CutsceneStartPacket;
import sfmod.etbw2.narrative.network.Plot4SceneTeleportPacket;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * plot4cg（《污秽之源》· 先驱者濒死过场）客户端演出驱动：以收到 {@link Plot4CutsceneStartPacket}
 * 的时刻为 0 点，驱动确定性时间轴（机械断语字幕 / 多机位分镜硬切 / 章节标题卡 / 跳过）。
 *
 * <p>plot4 由 cataclysm 先驱者（默认 {@code cataclysm:harbinger}）致死伤触发；本段为濒死短演出
 * （2.2.5 起 57s，原 45s），<b>不配 BGM</b>——只压制原版音乐，以「机械静默 + glitch 断语」
 * 烘托故障氛围。字幕每句台词停留 3s / 系统信息 2s，末条 56.5s，故整段演出同步拉长。</p>
 *
 * <p>运镜为<b>多机位硬切</b>（6 镜：肩后推近 → 正面环绕 → 俯角快切 → 越肩横摇 →
 * 核心急推特写 → 拉远上摇），段间不插值；镜3 内含手持抖动与两次快切。
 * 8 段分镜按 {@code CAMERA_END / 40.0} 等比缩放，保持原节奏。</p>
 *
 * <p>测试模式（{@code /etbw2 play_cg plot4cg}）：以当前坐标播放整套演出，长按空格结束。</p>
 */
@OnlyIn(Dist.CLIENT)
public final class Plot4CutsceneClient {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);
    private static final Minecraft MC = Minecraft.getInstance();

    /** 会话视图（供覆盖层 / 输入锁 / 镜头控制器查询）。 */
    public static final CutsceneSession SESSION = new CutsceneSession() {
        @Override
        public boolean isActive() {
            return active;
        }

        @Override
        public double elapsedSeconds() {
            return Plot4CutsceneClient.elapsedSeconds();
        }

        @Override
        public boolean isHintVisible() {
            return Plot4CutsceneClient.hintVisible;
        }

        @Override
        public float hintAlpha() {
            return Plot4CutsceneClient.hintAlpha;
        }

        @Override
        public float holdProgress() {
            return Plot4CutsceneClient.holdProgress;
        }

        @Override
        public double restoreAt() {
            return restoredAt();
        }

        @Override
        public double fadeStartAt() {
            // 2.3.6：黑屏渐入以「死亡动画结束/实体清除」实测节点为基准（未到节点前不渐黑）
            return explosionAt >= 0.0
                    ? explosionAt + Plot4Timeline.BLACK_AT_OFFSET : Double.MAX_VALUE;
        }

        @Override
        public double fullBlackAt() {
            return explosionAt >= 0.0
                    ? explosionAt + Plot4Timeline.FULL_BLACK_OFFSET : Double.MAX_VALUE;
        }

        @Override
        public double endAt() {
            return explosionAt >= 0.0
                    ? explosionAt + Plot4Timeline.END_OFFSET : Double.MAX_VALUE;
        }

        @Override
        public double skipLockAt() {
            return Plot4Timeline.SKIP_LOCK;
        }

        @Override
        public CutsceneSession.CameraPose cameraPose(double t) {
            return Plot4CutsceneClient.cameraPose(t);
        }

        @Override
        public boolean isTestMode() {
            return testMode;
        }

        @Override
        public boolean hardCutOpening() {
            return true;   // 2.3.4：击杀瞬间直切先驱者第一人称，无开场渐黑
        }
    };

    private static volatile boolean active;
    private static boolean testMode;
    private static long startNanos;
    private static int cameraEntityId = -1;
    private static float entryYaw;
    private static boolean cameraWarned;

    private static boolean titleChTriggered;
    private static boolean titleNameTriggered;
    private static boolean restored;
    private static boolean finished;

    private static Vec3 playerRef = Vec3.ZERO;
    private static List<Shot> SHOTS = List.of();

    private static boolean hintVisible;
    private static long hintShownAtMillis;
    private static float hintAlpha;
    private static boolean holding;
    private static long holdStartMillis;
    private static float holdProgress;

    // —— 2.3.4 污秽群系实时分镜（SCENE 幕布）：玩家不传送，服务端后台搜索+预生成+强推地形，
    //    锚点经 Plot4SceneTeleportPacket（纯通知）到达后，客户端按时间轴 24.5s 硬切远程机位。 ——
    /** true = 实景段进行中（时间轴驱动：SCENE_OUT_AT ~ SCENE_BACK_AT 且锚点已到）。 */
    private static volatile boolean sceneActive;
    /** 实景机位锚点（污秽群系取景点，服务端搜索结果；null = 未找到，实景段跳过）。 */
    @Nullable
    private static volatile Vec3 sceneAnchor;
    private static List<Shot> SCENE_SHOTS = List.of();

    // —— 2.3.4 先驱者第一人称（FP 幕布）——
    /** 先驱者 BOSS 实体 id（0 = 无：测试降级，FP 用虚拟先驱者坐标）。 */
    private static int bossEntityId;

    // —— 2.3.6 结尾·死亡演出（与跳过分离）——
    /**
     * 爆炸节点（演出时间轴秒）：先驱者死亡动画结束、BOSS 实体被清除的<b>实测瞬间</b>
     * （客户端逐帧 {@code level.getEntity(bossId) == null} 判定，兜底
     * {@link Plot4Timeline#EXPLOSION_FALLBACK}）。-1 = 尚未发生。白屏/黑屏/恢复/结束
     * 全部相对本节点偏移；跳过路径直接预置为 {@code SKIP_TARGET - RESTORE_OFFSET}。
     */
    private static volatile double explosionAt = -1.0;
    /** 死亡运镜固定机位（69s 切出第一人称瞬间由 BOSS 位置一次性确定，之后不再移动）。 */
    @Nullable
    private static Vec3 deathCamPos;
    /** BOSS 最后已知位置（死亡运镜朝向跟踪源；实体清除后冻结在最后位置）。 */
    @Nullable
    private static Vec3 lastBossLook;
    /** 死亡运镜机位已初始化。 */
    private static boolean deathCamInit;

    // —— 2.3.5 GL 故障阵时间轴（FP 幕布专属，固定种子预生成）——
    /**
     * 一阵故障信号：{@code [start, start+dur)} 窗口内生效。
     * {@code peak} 为画面强度峰值，{@code pitch} 为该阵音效音高（音效与阵同帧起停）。
     */
    private record GlitchBurst(double start, double dur, float peak, float pitch) {
    }

    /** 预生成的固定故障阵时间轴（含开场 FATAL 阵；绝不跨入 SCENE 实景窗）。 */
    private static List<GlitchBurst> GLITCH_BURSTS = List.of();
    /** 当前音效所属阵（阵结束即截断音效，保证音效与画面故障严格同起同停）。 */
    @Nullable
    private static GlitchBurst sfxBurst;
    @Nullable
    private static SimpleSoundInstance sfxInstance;

    private Plot4CutsceneClient() {
    }

    // ==================== 开始 / 中止 ====================

    public static void onStart(Plot4CutsceneStartPacket packet) {
        active = true;
        testMode = false;
        finished = false;
        restored = false;
        titleChTriggered = false;
        titleNameTriggered = false;
        cameraEntityId = packet.cameraEntityId();
        bossEntityId = packet.bossEntityId();
        sceneAnchor = null;
        sceneActive = false;
        entryYaw = packet.entryYaw();
        startNanos = CutsceneClock.nowNanos();
        resetDeathSequenceState();   // 2.3.6：死亡演出状态复位
        buildGlitchTimeline();   // 2.3.5：固定故障阵时间轴
        captureRefs();
        showHint();
        CutsceneSubtitleClient.beginSuppression(packet.suppressSeconds());
        try {
            CutsceneSubtitleClient.registerAllStyles();
            if (CutsceneSubtitleClient.isBackendAvailable()) {
                CutsceneSubtitleClient.terminateOwned();
                // 2.5.5：预布置阶段 boss_dialogs 的入场台词包可能先于本包到达（测试模式
                // 尤其明显），清一次避免与先驱者 CG 台词在 actionbar 位置重叠。
                CutsceneSubtitleClient.terminateTypes(CutsceneSubtitleClient.TYPE_BOSS_DIALOGUE);
                SrtSubtitleLoader.trigger("cg_plot4", "dialogue", CutsceneSubtitleClient.TYPE_DIALOGUE_PLOT4, Plot4Lines::dialogueTable);
            } else {
                LOGGER.warn("[plot4cg] cinematic_subtitles missing — cutscene subtitles unavailable");
            }
        } catch (Throwable t) {
            LOGGER.warn("[plot4cg] subtitle trigger failed: {}", t.toString());
        }
        bindHarbingerScreen();
        LOGGER.info("[plot4cg] client cutscene started (camera={} boss={} hard-cut FP entry)",
                cameraEntityId, bossEntityId);
    }

    /** 测试模式开始（{@code /etbw2 play_cg plot4cg}）：以当前坐标播放整套演出。 */
    public static void onTestStart(int cameraEntityId, int suppressSeconds, float entryYaw) {
        onTestStart(cameraEntityId, suppressSeconds, entryYaw, 0);
    }

    /**
     * 2.3.5：测试模式重载——完整模式可携带演示先驱者实体 id（对照 cataclysm
     * {@code cataclysm:the_harbinger} 现场生成），FP 即获得真实 BOSS 第一人称；
     * {@code bossEntityId=0} 时 FP 用虚拟先驱者坐标（视觉效果保留）。
     */
    public static void onTestStart(int cameraEntityId, int suppressSeconds, float entryYaw, int bossEntityId) {
        active = true;
        testMode = true;
        finished = false;
        restored = false;
        titleChTriggered = false;
        titleNameTriggered = false;
        Plot4CutsceneClient.cameraEntityId = cameraEntityId;
        Plot4CutsceneClient.bossEntityId = bossEntityId;   // 测试完整模式有演示 BOSS，否则虚拟坐标
        sceneAnchor = null;
        sceneActive = false;
        Plot4CutsceneClient.entryYaw = entryYaw;
        startNanos = CutsceneClock.nowNanos();
        resetDeathSequenceState();   // 2.3.6：死亡演出状态复位
        buildGlitchTimeline();   // 2.3.5：固定故障阵时间轴
        captureRefs();
        showHint();
        CutsceneSubtitleClient.beginSuppression(suppressSeconds);
        try {
            CutsceneSubtitleClient.registerAllStyles();
            if (CutsceneSubtitleClient.isBackendAvailable()) {
                CutsceneSubtitleClient.terminateOwned();
                // 2.5.5：预布置阶段 boss_dialogs 的入场台词包可能先于本包到达（测试模式
                // 尤其明显），清一次避免与先驱者 CG 台词在 actionbar 位置重叠。
                CutsceneSubtitleClient.terminateTypes(CutsceneSubtitleClient.TYPE_BOSS_DIALOGUE);
                SrtSubtitleLoader.trigger("cg_plot4", "dialogue", CutsceneSubtitleClient.TYPE_DIALOGUE_PLOT4, Plot4Lines::dialogueTable);
            }
        } catch (Throwable t) {
            LOGGER.warn("[plot4cg][test] subtitle trigger failed: {}", t.toString());
        }
        bindHarbingerScreen();
        LOGGER.info("[plot4cg][test] cutscene test started (camera={} yaw={})", cameraEntityId, entryYaw);
    }

    // ==================== 2.3.4 虚拟幕布（系统弹窗只绑定先驱者第一人称） ====================

    /** FP 幕布 id（系统弹窗字幕只在该幕布活跃时渲染）。 */
    public static final String SCREEN_HARBINGER_FP = "harbinger_fp";

    /** 把系统弹窗类型绑定到 FP 幕布 + 注册幕布可见性提供者（字幕模组 1.0.2 API）。 */
    private static void bindHarbingerScreen() {
        try {
            sfmod.cinematic_subtitles.api.SubtitleAPI.bindTypeToScreen(
                    CutsceneSubtitleClient.TYPE_SYSTEM_BROKEN, SCREEN_HARBINGER_FP);
            sfmod.cinematic_subtitles.api.SubtitleAPI.setScreenVisibilityProvider(
                    screenId -> SCREEN_HARBINGER_FP.equals(screenId) && isHarbingerFirstPersonActive());
            LOGGER.info("[plot4cg] system popup bound to FP screen '{}'", SCREEN_HARBINGER_FP);
        } catch (Throwable t) {
            LOGGER.warn("[plot4cg] screen binding failed (subtitle backend too old?): {}", t.toString());
        }
    }

    /** 解除幕布绑定（演出结束调用；不解除会污染后续 CG 的系统行渲染）。 */
    private static void unbindHarbingerScreen() {
        try {
            sfmod.cinematic_subtitles.api.SubtitleAPI.unbindType(
                    CutsceneSubtitleClient.TYPE_SYSTEM_BROKEN);
            sfmod.cinematic_subtitles.api.SubtitleAPI.setScreenVisibilityProvider(null);
        } catch (Throwable ignored) {
        }
    }

    // ==================== 2.3.8 三态视角分镜判定 ====================
    // FP 屏幕内视角（隐藏先驱者实体 + 系统边框/日志/故障）
    // ↔ 对话特写（纯相机固定机位拍先驱者本体，实体可见，无系统元素）
    // ↔ 环境回放（复用 SCENE 机位拍污秽之地 + 系统元素图层）。
    // 全程纯相机运镜，不依赖先驱者动画骨骼（仰首只是死亡动画动作，旁观视角绑不上）。

    /** 对话特写窗口（纯相机固定机位拍先驱者本体；4 个关键节点）。 */
    public static boolean isDialogueCloseUpActive(double t) {
        if (!active || restored) {
            return false;
        }
        for (double[] w : Plot4Timeline.TALK_WINDOWS) {
            if (t >= w[0] && t < w[1]) {
                return true;
            }
        }
        return false;
    }

    /** 环境回放窗口（复用 SCENE 运镜机位拍污秽之地；锚点已到才真正切出）。 */
    public static boolean isSceneReplayActive(double t) {
        return active && !restored && sceneAnchor != null
                && t >= Plot4Timeline.SCENE_OUT_AT && t < Plot4Timeline.SCENE_BACK_AT;
    }

    /**
     * 先驱者「屏幕内视角」是否活跃——FP 段 + 环境回放段（对话特写段除外）。
     * 系统弹窗字幕 / 系统边框 / 日志 / 偶发故障全部以此为开关（对话特写段不叠加系统元素）。
     */
    public static boolean isHarbingerFirstPersonActive() {
        if (!active || restored) {
            return false;
        }
        double t = elapsedSeconds();
        if (t >= Plot4Timeline.DEATH_CUT_AT) {
            return false;
        }
        if (isDialogueCloseUpActive(t)) {
            return false;   // 对话特写段：实体可见、无系统元素
        }
        return true;        // FP 段与环境回放段均属先驱者视角（回放段叠加系统图层）
    }

    /**
     * 2.3.8：该实体是否应在当前帧隐藏——供 mixin 同帧判定（与 cameraPose 共用 elapsedSeconds()）。
     * 只在「先驱者屏幕内视角」且实体就是先驱者本体时隐藏（对话特写/死亡运镜段实体可见）。
     */
    public static boolean shouldHideHarbingerModel(Entity entity) {
        if (!active || entity == null || bossEntityId <= 0 || bossEntityId != entity.getId()) {
            return false;
        }
        return isHarbingerFirstPersonActive();
    }

    /** 服务端中止（玩家死亡/掉线等）：立即还原。 */
    public static void onAbort() {
        if (!active) {
            return;
        }
        LOGGER.info("[plot4cg] client cutscene aborted by server");
        teardown();
    }

    /** 2.3.6：死亡演出状态复位（开场 / 跳过 / teardown 共用）。 */
    private static void resetDeathSequenceState() {
        explosionAt = -1.0;
        deathCamPos = null;
        lastBossLook = null;
        deathCamInit = false;
        TALK_POSES.clear();   // 2.3.8：对话特写机位缓存复位
    }

    /** 2.3.6：恢复操作节点（相对爆炸节点；未发生前取兜底，跳过路径已预置）。 */
    private static double restoredAt() {
        return (explosionAt >= 0.0 ? explosionAt : Plot4Timeline.EXPLOSION_FALLBACK)
                + Plot4Timeline.RESTORE_OFFSET;
    }

    private static void teardown() {
        active = false;
        holding = false;
        holdProgress = 0;
        hintVisible = false;
        // 2.3.4：复位实景段 / FP 幕布状态
        sceneActive = false;
        sceneAnchor = null;
        SCENE_SHOTS = List.of();
        resetDeathSequenceState();   // 2.3.6：死亡演出状态一并复位
        stopGlitchSfx();   // 2.3.5：截断未完成的故障音效
        Plot4GlitchPass.shutdown();   // 2.3.5：释放故障后处理临时 target
        unbindHarbingerScreen();
        CutsceneSubtitleClient.terminateTypes(
                CutsceneSubtitleClient.TYPE_DIALOGUE,
                CutsceneSubtitleClient.TYPE_DIALOGUE_PLOT4,
                CutsceneSubtitleClient.TYPE_SYSTEM_BROKEN,
                CutsceneSubtitleClient.TYPE_DIALOGUE_WEAK,
                CutsceneSubtitleClient.TYPE_TITLE_MAIN,
                CutsceneSubtitleClient.TYPE_TITLE_NAME);
        releaseCamera();
    }

    private static void showHint() {
        hintVisible = true;
        hintShownAtMillis = CutsceneClock.nowMillis();
        hintAlpha = 0.0F;
        holding = false;
        holdProgress = 0;
    }

    // ==================== 每客户端 tick ====================

    public static void tick() {
        if (!active) {
            return;
        }
        double t = elapsedSeconds();
        if (MC.player == null || !MC.player.isAlive() || MC.level == null) {
            onAbort();
            return;
        }

        // 2.3.9：演出期受伤晃动钳制——环境群系效果持续扣血时 vanilla bobHurt 会把受伤
        // 甩动叠加在电影机位（纯相机反射）上，实测表现为「相机被放上摇晃轴疯狂抽搐」
        // （用户对比假死 bug）。服务端已无敌，此处兜底清残留 hurtTime / hurt 相关视觉，
        // 保证任何伤害源都不再抖动电影机位。
        if (!restored) {
            MC.player.hurtTime = 0;
        }

        if (!restored) {
            // 2.3.8：全程纯相机运镜——不把相机绑到先驱者本体（对话特写若绑实体会跟随
            // 其动画骨骼，仰首等动作反而绑不上、且切镜有跳帧风险）。仅 FP 屏幕内视角
            // 为取「先驱者眼位」才临时挂 BOSS；对话特写 / 环境回放 / 死亡运镜均挂相机锚点，
            // 由 cameraPose 反射覆盖机位。
            boolean fpEye = bossEntityId > 0 && isHarbingerFirstPersonActive()
                    && !isSceneReplayActive(t) && !isDialogueCloseUpActive(t);
            int wantId = fpEye ? bossEntityId : cameraEntityId;
            Entity cam = (wantId >= 0 && MC.level != null) ? MC.level.getEntity(wantId) : null;
            if (cam != null && MC.getCameraEntity() != cam) {
                MC.setCameraEntity(cam);
            } else if (cam == null && !cameraWarned && t < Plot4Timeline.DEATH_CUT_AT) {
                cameraWarned = true;
                LOGGER.warn("[plot4cg] camera entity {} not found; staying on player camera", wantId);
            }
        }

        if (holding) {
            hintVisible = true;
        } else if (hintVisible
                && CutsceneClock.nowMillis() - hintShownAtMillis > Plot4Timeline.HINT_VISIBLE_SECONDS * 1000L) {
            hintVisible = false;
        }
        float alphaTarget = hintVisible ? 1.0F : 0.0F;
        hintAlpha += (alphaTarget - hintAlpha) * 0.2F;
        if (Math.abs(alphaTarget - hintAlpha) < 1.0E-3F) {
            hintAlpha = alphaTarget;
        }

        handleSkipInput(t);
        tickGlitchSfx(t);   // 2.3.4：故障脉冲音效（FP 幕布段，确定性时间轴驱动）

        // —— 2.3.6 死亡演出：实测「死亡动画结束、BOSS 实体清除」瞬间为爆炸节点 ——
        // KILL_AT 后逐帧检测；实体已消失 → 记录节点（白屏/黑屏/恢复/结束全部相对它偏移），
        // 实体仍在 → 持续记录最后位置供死亡运镜朝向跟踪。兜底 EXPLOSION_FALLBACK 防卡死。
        if (!restored && explosionAt < 0.0 && t >= Plot4Timeline.KILL_AT) {
            Entity boss = (bossEntityId > 0 && MC.level != null)
                    ? MC.level.getEntity(bossEntityId) : null;
            if (boss == null) {
                explosionAt = Math.max(t, Plot4Timeline.KILL_AT);
                LOGGER.info("[plot4cg] harbinger entity removed at t={} — death sequence triggered", t);
            } else {
                lastBossLook = boss.position();
            }
        }
        if (explosionAt < 0.0 && t >= Plot4Timeline.EXPLOSION_FALLBACK) {
            explosionAt = t;   // 兜底：实测判定失败（无实体 id / 清除检测异常）也按时收尾
            LOGGER.info("[plot4cg] explosion fallback triggered at t={}", t);
        }

        if (!restored && t >= restoredAt()) {
            restored = true;
            finished = true;   // v1.8.7：自然结束同样在转场起点关闭跳过（渐亮/收黑边不属于剧情内部画面）
            releaseCamera();
            LOGGER.info("[plot4cg] controls restored");
        }

        if (t >= (explosionAt >= 0.0 ? explosionAt : Plot4Timeline.EXPLOSION_FALLBACK)
                + Plot4Timeline.END_OFFSET + 2.0) {
            CutsceneSubtitleClient.endSuppression();  // 2.2.7：结束即清压制余量，外部 BGM 恢复
            active = false;
            // v1.8.2：自然播完主动通知服务端回收运镜测试会话，
            // 避免「画面已恢复但仍判定演出进行中、新 CG 触发不了」的残留。
            NarrativePackets.INSTANCE.sendToServer(
                    new CutsceneClientFinishedPacket(Etbw2Narrative.CG_PLOT4));
            LOGGER.info("[plot4cg] client cutscene finished");
        }
    }

    private static void triggerTitle(sfmod.cinematic_subtitles.subtitle.SubtitleTable table, String type) {
        if (!CutsceneSubtitleClient.isBackendAvailable()) {
            return;
        }
        try {
            CutsceneSubtitleClient.registerAllStyles();
            // 2.2.7：标题样式 IMMEDIATE_CLEAR + 后端 trigger 原子替换，无需（也不能）先
            // terminate —— 显式 terminate 会制造 fadingInstances 残影，正是标题重叠的根因。
            String style = CutsceneSubtitleClient.TYPE_TITLE_MAIN.equals(type)
                    ? "title_chapter" : "title_name";
            SrtSubtitleLoader.trigger("cg_plot4", style, type, () -> table);
        } catch (Throwable t) {
            LOGGER.warn("[plot4cg] title trigger failed: {}", t.toString());
        }
    }

    // ==================== 跳过 ====================

    private static void handleSkipInput(double t) {
        if (finished || (!testMode && t >= Plot4Timeline.SKIP_LOCK) || t < 0.5) {
            holding = false;
            holdProgress = 0;
            return;
        }
        boolean down = InputConstants.isKeyDown(MC.getWindow().getWindow(), GLFW.GLFW_KEY_SPACE);
        long now = CutsceneClock.nowMillis();
        if (down && !holding) {
            holding = true;
            holdStartMillis = now;
            if (!hintVisible) {
                showHint();
            }
        }
        if (!down && holding) {
            holding = false;
            hintVisible = false;
        }
        holdProgress = holding
                ? (float) Math.min(1.0, (now - holdStartMillis) / (CgSharedParams.SKIP_HOLD_SECONDS * 1000))
                : 0.0F;
        if (holdProgress >= 1.0F) {
            doSkip();
        }
    }

    private static void doSkip() {
        LOGGER.info("[plot4cg] skip: {}", testMode ? "restore transition (test)" : "restore transition");
        holding = false;
        holdProgress = 0;
        hintVisible = false;
        sceneAnchor = null;   // 2.3.4：跳过直接落收尾，实景段状态一并清理
        finished = true;   // v1.8.7：跳过触发瞬间立即禁用（渐亮转场期间不再响应空格）
        NarrativePackets.INSTANCE.sendToServer(new CutsceneSkipPacket());
        CutsceneSubtitleClient.terminateTypes(CutsceneSubtitleClient.TYPE_DIALOGUE,
                CutsceneSubtitleClient.TYPE_DIALOGUE_PLOT4,
                CutsceneSubtitleClient.TYPE_SYSTEM_BROKEN,
                CutsceneSubtitleClient.TYPE_DIALOGUE_WEAK,
                CutsceneSubtitleClient.TYPE_BOSS_DIALOGUE);
        // 2.2.7：全模式统一退出过渡 —— 测试模式跳过不再瞬间 teardown（那样 active=false、
        // 覆盖层会话消失，「瞬黑→渐亮→收黑边」根本没机会渲染）。改为与正式模式一致地
        // 跳到 SKIP_TARGET（=兜底爆炸节点+RESTORE_OFFSET，渐亮起点）：覆盖层当帧全黑 →
        // 1s 渐亮 + 同步收黑边，恢复门控同时移除相机锚点 / 切回玩家视角 / 恢复 UI 与自主操作。
        // finished=true 立即禁用长按空格跳过（按住中也会被中断）并让提示渐隐。
        // 服务端由 CutsceneSkipPacket 当帧回收会话并**立即补杀**（真实击杀）；
        // 若跳过发生在死亡节点之后则被 SKIP_LOCK 拒绝——已补杀不再重复补杀。
        // 2.3.6：预置爆炸节点使覆盖层直接呈现「黑屏已完成 → 渐亮」状态。
        explosionAt = Plot4Timeline.SKIP_TARGET - Plot4Timeline.RESTORE_OFFSET;
        CutsceneSubtitleClient.endSuppression();  // 2.2.7：跳过即清压制余量，外部 BGM 恢复
        startNanos = CutsceneClock.nowNanos() - (long) (Plot4Timeline.SKIP_TARGET * 1.0E9);
    }

    // ==================== 状态查询 ====================

    public static boolean isActive() {
        return active;
    }

    public static boolean isTestMode() {
        return testMode;
    }

    public static boolean locksInput() {
        return active && elapsedSeconds() < restoredAt();
    }

    public static boolean isHintVisible() {
        return hintVisible;
    }

    public static float hintAlpha() {
        return hintAlpha;
    }

    public static float holdProgress() {
        return holdProgress;
    }

    public static double elapsedSeconds() {
        return active ? (CutsceneClock.nowNanos() - startNanos) / 1.0E9 : 0.0;
    }

    /**
     * 2.3.6：爆炸瞬间白屏 alpha（0~1，overlay 绘制用）——白屏在死亡动画结束/实体清除的
     * 实测节点起 0.25s 渐亮到满；随后 1.0s 渐隐（黑层渐入覆盖，交叉过渡）。
     * 2.3.9：新增渐隐段——旧版白屏只升不降，跳过路径（t 预置到爆炸+5s）白 alpha 恒 1，
     * 黑层渐出后露出满屏白 → 实测「卡白屏然后瞬间恢复」；渐隐后跳过路径白屏自动归零，
     * 同时消除「白屏触发两次」（跳过预置 explosionAt 重放白屏）。
     */
    public static float whiteFlashAlpha(double t) {
        if (!active || explosionAt < 0.0) {
            return 0.0F;
        }
        double since = t - explosionAt;
        if (since < 0.0) {
            return 0.0F;
        }
        // 2.8.6 修「白屏渐消与渐黑叠加露底」：旧版升满后 1.0s 线性渐隐，
        // 与黑幕渐入（0.55→1.55s）在中段叠加不透明度远小于 1，短暂露出死亡特写场景。
        // 新版：瞬亮到满后<b>保持满</b>——黑幕是半透明黑、绘制在白屏之上，白屏保持满时
        // 画面从纯白经灰阶无缝过渡到纯黑，全程不露底；黑幕盖满（FULL_BLACK_OFFSET）后
        // 白屏才归零（此时下方已是纯黑，归零无视觉变化）。跳过路径 t 预置到爆炸+5s，
        // since 远超全黑点 → 白屏恒 0，不会再"卡白屏后瞬恢"。
        double rise = since / Plot4Timeline.WHITE_IN;
        if (rise < 1.0) {
            return (float) Math.max(0.0, rise);
        }
        return since < Plot4Timeline.FULL_BLACK_OFFSET + 0.02 ? 1.0F : 0.0F;
    }

    private static void releaseCamera() {
        if (MC.player != null && MC.getCameraEntity() != MC.player) {
            MC.setCameraEntity(MC.player);
        }
    }

    // ==================== 2.2.7 污秽群系实景切镜（客户端侧） ====================

    /**
     * 2.3.4：实景锚点通知（服务端后台搜索定位后推送，纯通知包——<b>不传送玩家</b>）。
     * 客户端按时间轴 24.5s 硬切实景机位；锚点未到（搜索失败/未完成）则整段实景跳过，
     * 节点照常推进，绝不等待。
     */
    public static void onSceneTeleport(Plot4SceneTeleportPacket packet) {
        if (!active) {
            return;
        }
        if (packet.toScene()) {
            sceneAnchor = new Vec3(packet.x(), packet.y(), packet.z());
            SCENE_SHOTS = buildSceneShots(sceneAnchor);
            LOGGER.info("[plot4cg][scene] scene anchor received (no teleport, hard cut at {}s, anchor={})",
                    Plot4Timeline.SCENE_OUT_AT, sceneAnchor);
        } else {
            sceneAnchor = null;
            sceneActive = false;
            SCENE_SHOTS = List.of();
            LOGGER.info("[plot4cg][scene] scene anchor cleared");
        }
    }

    /**
     * 2.3.4：预布置加载屏已废除——保留 no-op 兼容旧协议（服务端可能仍发中止/关闭包），
     * 不再渲染任何加载界面。
     */
    public static void onScenePreload(boolean begin, int code, int arg) {
        LOGGER.info("[plot4cg][scene] preload packet ignored (no preload UI in 2.3.4, code={}, arg={})",
                code, arg);
    }

    /** SCENE 幕布段是否实际切出（锚点已到且在窗口内）；供边框/glitch 判定复用。 */
    public static boolean isSceneActive() {
        return active && sceneAnchor != null && isHarbingerFirstPersonActive() == false
                && elapsedSeconds() >= Plot4Timeline.SCENE_OUT_AT
                && elapsedSeconds() < Plot4Timeline.SCENE_BACK_AT;
    }

    /** 2.3.4：玩家全程不传送，无需隐藏本地玩家渲染。 */
    public static boolean sceneHidesPlayer() {
        return false;
    }

    // ==================== 2.3.5 GL 故障阵（FP 幕布专属，间歇性固定时间轴） ====================

    /**
     * 固定种子预生成故障阵时间轴（每次演出同一条时间轴，节奏稳定可预期）：
     * <ul>
     *   <li>开场 FATAL 阵：0~1.4s 强脉冲（直切第一人称 + 红字 FATAL 同步）；</li>
     *   <li>每阵时长 0.2~1.5s；</li>
     *   <li>间隔：前半程（{@code start < 40.5s}）4~8s，后半程（FP2 段，系统崩坏
     *       第二阶段）2.3~3.85s（2.4.3 密度 +30%）；<b>最后 5 秒</b>（60.6~65.6s，
     *       BOSS 濒死前崩坏最终阶段）收紧为 0.25~0.5s 极密集短脉冲串；</li>
     *   <li>峰值：前半程 0.5~0.75，后半程 0.65~0.9，最后 5 秒 0.9~1.0；</li>
     *   <li>2.4.0：环境回放窗（24.5~40.5s）故障稀疏化（间隔 9~14s）且峰值封顶
     *       0.42——污秽之地群系关键线索大部分时间清晰可辨，仅少数节点轻微异常；
     *       对话特写窗（{@code TALK_WINDOWS}）恒静默——只拍本体、不叠系统元素。</li>
     * </ul>
     */
    private static void buildGlitchTimeline() {
        RandomSource rnd = RandomSource.create(0x2025_1128L);
        List<GlitchBurst> out = new ArrayList<>();
        // 开场 FATAL 阵
        out.add(new GlitchBurst(0.0, 1.4, 1.0F, 0.9F));
        double t = 1.4;
        while (true) {
            boolean finalFive = t >= Plot4Timeline.FINAL_FIVE_AT;
            boolean late = t >= Plot4Timeline.SCENE_BACK_AT;
            boolean replay = t >= Plot4Timeline.SCENE_OUT_AT && t < Plot4Timeline.SCENE_BACK_AT;
            // 2.4.3：后半程（FP2 段）密度 +30%——间隔 ×0.77；最后 5 秒为 BOSS 濒死前的
            // 崩坏最终阶段，改为 0.25~0.5s 极密集短脉冲串。环境回放段仍稀疏（线索可辨）。
            double gap = finalFive ? 0.25 + rnd.nextDouble() * 0.25
                    : late ? (3.0 + rnd.nextDouble() * 2.0) * 0.77
                    : replay ? 9.0 + rnd.nextDouble() * 5.0
                    : 4.0 + rnd.nextDouble() * 4.0;
            t += gap;
            if (t >= Plot4Timeline.FP_END) {
                break;
            }
            // 对话特写窗（先驱者本体可见段）跳过——故障只属于先驱者「屏幕内视角」
            if (inTalkWindow(t)) {
                continue;
            }
            // 最后 5 秒阵长收短，形成急促连续脉冲（避免长阵重叠、音效卡在单阵）
            double dur = finalFive ? 0.18 + rnd.nextDouble() * 0.20
                    : 0.2 + rnd.nextDouble() * 1.3;
            // 阵区间不得跨入任何对话特写窗
            for (double[] w : Plot4Timeline.TALK_WINDOWS) {
                if (t < w[1] && t + dur > w[0]) {
                    dur = Math.max(0.0, w[0] - t);
                }
            }
            if (t + dur > Plot4Timeline.FP_END) {
                dur = Plot4Timeline.FP_END - t;
            }
            if (dur < (finalFive ? 0.12 : 0.2)) {
                continue;
            }
            finalFive = t >= Plot4Timeline.FINAL_FIVE_AT;
            late = t >= Plot4Timeline.SCENE_BACK_AT;
            replay = t >= Plot4Timeline.SCENE_OUT_AT && t < Plot4Timeline.SCENE_BACK_AT;
            float peak = finalFive ? 0.9F + rnd.nextFloat() * 0.10F
                    : late ? 0.65F + rnd.nextFloat() * 0.25F
                    : 0.5F + rnd.nextFloat() * 0.25F;
            if (replay) {
                peak = Math.min(peak, 0.42F);   // 回放段封顶：轻微异常，线索可辨
            }
            out.add(new GlitchBurst(t, dur, peak, 0.85F + rnd.nextFloat() * 0.3F));
            t += dur;
        }
        GLITCH_BURSTS = List.copyOf(out);
        LOGGER.info("[plot4cg] glitch timeline built: {} bursts (fixed seed)", out.size());
    }

    /** 该时刻是否落在对话特写窗（先驱者本体可见段，不叠故障/系统元素）。 */
    private static boolean inTalkWindow(double t) {
        for (double[] w : Plot4Timeline.TALK_WINDOWS) {
            if (t >= w[0] && t < w[1]) {
                return true;
            }
        }
        return false;
    }

    /** 该时刻所在故障阵；不在任何阵内返回 {@code null}。 */
    @Nullable
    private static GlitchBurst glitchBurstAt(double t) {
        for (GlitchBurst b : GLITCH_BURSTS) {
            if (t >= b.start() && t < b.start() + b.dur()) {
                return b;
            }
        }
        return null;
    }

    /**
     * 2.3.5：GL 故障强度（0~1，故障 pass 逐帧采样）——查固定时间轴表，阵内按
     * 快速淡入（0.10s）/淡出（0.16s）包络取值；阵间与 SCENE 段恒 0（间歇性，
     * 不再像旧版那样整场持续抖动）。
     */
    public static float glitchIntensity(double t) {
        if (!active || restored || t < 0.0 || t >= Plot4Timeline.DEATH_CUT_AT) {
            return 0.0F;
        }
        if (inTalkWindow(t)) {
            return 0.0F;   // 对话特写段：先驱者本体可见、无系统元素
        }
        // 2.4.3：最后 5 秒（60.6~65.6s）= BOSS 濒死前的崩坏最终阶段。用「底噪 + 脉冲」
        // 而非恒定满强度：底噪（60.6~62.0 为 0.55，62.0 起 0.9）让画面始终带故障纹理、
        // 不会明暗交替闪屏（守住光敏底线）；密集短阵只在此基础上叠加增强，封顶 1.0。
        // 全屏大马赛克阈值 0.98，此段仍不整屏糊死，抬头特写与 POWER OFF 弹窗可辨。
        if (t >= Plot4Timeline.FINAL_FIVE_AT) {
            float floor = t >= Plot4Timeline.BLUR_START ? 0.9F : 0.55F;
            GlitchBurst finalBurst = glitchBurstAt(t);
            if (finalBurst == null) {
                return floor;
            }
            double finalLt = t - finalBurst.start();
            double finalRem = finalBurst.dur() - finalLt;
            float finalEnv = 1.0F;
            if (finalLt < 0.04) {
                finalEnv = (float) (finalLt / 0.04);
            }
            if (finalRem < 0.08) {
                finalEnv = Math.min(finalEnv, (float) (finalRem / 0.08));
            }
            finalEnv = Math.max(0.0F, Math.min(1.0F, finalEnv));
            return Math.min(1.0F, floor + (1.0F - floor) * finalBurst.peak() * finalEnv);
        }
        GlitchBurst b = glitchBurstAt(t);
        if (b == null) {
            return 0.0F;
        }
        double lt = t - b.start();
        double rem = b.dur() - lt;
        float env = 1.0F;
        if (lt < 0.10) {
            env = (float) (lt / 0.10);
        }
        if (rem < 0.16) {
            env = Math.min(env, (float) (rem / 0.16));
        }
        env = Math.max(0.0F, Math.min(1.0F, env));
        return b.peak() * env;
    }

    // ==================== 2.8.6 结尾崩坏连续包络（渐模糊 / 收缩折叠） ====================

    /**
     * 2.8.6：结尾渐模糊包络（0~1，连续不再是阵发）。
     * 最后一句口述台词 59.0s 起平滑升到 1，直到 FP_END 硬切死亡运镜。
     * 只作用于 FP 视角段、且不在对话特写窗口内（特写段画面清晰）。
     */
    public static float endingBlur(double t) {
        if (!active || restored || t < Plot4Timeline.ENDING_BLUR_START || t >= Plot4Timeline.FP_END) {
            return 0.0F;
        }
        if (inTalkWindow(t)) {
            return 0.0F;
        }
        double span = Plot4Timeline.HEAD_TILT_AT - Plot4Timeline.ENDING_BLUR_START; // 59.0→63.6 渐糊
        float p = (float) Math.max(0.0, Math.min(1.0, (t - Plot4Timeline.ENDING_BLUR_START) / span));
        return p * p * (3.0F - 2.0F * p);   // smoothstep，连续渐糊
    }

    /**
     * 2.8.6：老电视信号中断式「收缩折叠」包络（0~1）。
     * 抬头口述句 62.6s 起从 0 平滑升到 1（FP_END 65.6s 到位即硬切）。
     * 与 {@link #endingBlur} 叠加：模糊先行、折叠随后跟上。
     */
    public static float endingFold(double t) {
        if (!active || restored || t < Plot4Timeline.ENDING_FOLD_START || t >= Plot4Timeline.FP_END) {
            return 0.0F;
        }
        if (inTalkWindow(t)) {
            return 0.0F;
        }
        double span = Plot4Timeline.FP_END - Plot4Timeline.ENDING_FOLD_START; // 62.6→65.6
        float p = (float) Math.max(0.0, Math.min(1.0, (t - Plot4Timeline.ENDING_FOLD_START) / span));
        return p * p * (3.0F - 2.0F * p);
    }

    /**
     * 2.8.6：FP 视角期间，某粒子生成点是否应被抑制（先驱者本体自带粒子穿帮修复）。
     *
     * <p>症状：先驱者模型在 FP 视角被 {@code HarbingerRenderMixin} 隐藏，但它自带的红色粒子
     * 由灾变在实体 tick 里 {@code addParticle} 生成、走粒子引擎独立渲染，不经过模型渲染那一步，
     * 于是玩家在自己视角里看到远处一团凭空红光。这里按<b>生成点与先驱者本体的距离</b>
     * 精准抑制本体附近的粒子——只藏先驱者自己喷的那团，场景环境粒子/污秽之地粒子一律不受影响；
     * 切出 FP（对话特写/死亡运镜）判定即失效，粒子照常恢复。绝不全局关闭粒子。</p>
     */
    public static boolean shouldSuppressHarbingerParticle(double x, double y, double z) {
        if (!active || restored || bossEntityId <= 0 || MC.level == null) {
            return false;
        }
        if (!isHarbingerFirstPersonActive()) {
            return false;
        }
        Entity boss = MC.level.getEntity(bossEntityId);
        if (boss == null) {
            return false;
        }
        double dx = x - boss.getX();
        double dy = y - boss.getY();
        double dz = z - boss.getZ();
        // 先驱者自带粒子特效（红色能量场/护盾）会扩散到本体周围十余格，第一人称下
        // 这些相对本体的粒子在视野里就成了"远处一团红光"穿帮。取 12 格球半径覆盖
        // 该特效范围；FP 段之外本判定立即失效，且只按"相对本体距离"过滤，
        // 场景环境粒子（远景/污秽之地）离本体远不受影响，绝不全局关闭粒子。
        return dx * dx + dy * dy + dz * dz < 144.0;
    }

    /**
     * 2.3.5：故障音效与阵<b>同帧起停</b>——进入新阵当帧播放（随机音高为该阵自带），
     * 阵结束当帧截断，音效严格只为这一阵故障叠加，绝不空转连播。
     */
    public static void tickGlitchSfx(double t) {
        if (!active || restored || MC.getSoundManager() == null) {
            stopGlitchSfx();
            return;
        }
        GlitchBurst b = glitchBurstAt(t);
        if (b == sfxBurst) {
            return;   // 同一阵播放中
        }
        stopGlitchSfx();
        if (b == null) {
            return;
        }
        try {
            float vol = 1.0F;
            try {
                vol = (float) (double) CutsceneConfig.PLOT4_SFX_VOLUME.get();
            } catch (Throwable ignored) {
            }
            if (vol > 0.0F) {
                SimpleSoundInstance inst = new SimpleSoundInstance(
                        ModSounds.PLOT4_MALFUNCTION_SFX.getId(),
                        SoundSource.MASTER, Math.min(vol * 0.9F, 2.0F), b.pitch(),
                        RandomSource.create(), true, 0,
                        SoundInstance.Attenuation.NONE, 0.0, 0.0, 0.0, false);
                MC.getSoundManager().play(inst);
                sfxBurst = b;
                sfxInstance = inst;
            }
        } catch (Throwable ex) {
            LOGGER.warn("[plot4cg] glitch sfx play failed: {}", ex.toString());
        }
    }

    /** 截断当前故障音效（阵结束 / 演出中止 / 跳过）。 */
    private static void stopGlitchSfx() {
        if (sfxInstance != null && MC.getSoundManager() != null) {
            try {
                MC.getSoundManager().stop(sfxInstance);
            } catch (Throwable ignored) {
            }
        }
        sfxInstance = null;
        sfxBurst = null;
    }

    /** 故障爆点同步音效（2D 相对声像，master 分类；0.68s 一次性 SFX）。 */
    public static void onMalfunctionSfx() {
        if (!active) {
            return;
        }
        try {
            float vol = 1.0F;
            try {
                vol = (float) (double) CutsceneConfig.PLOT4_SFX_VOLUME.get();
            } catch (Throwable ignored) {
            }
            if (vol <= 0.0F) {
                return;
            }
            SimpleSoundInstance inst = new SimpleSoundInstance(
                    ModSounds.PLOT4_MALFUNCTION_SFX.getId(),
                    SoundSource.MASTER, Math.min(vol, 2.0F), 1.0F,
                    RandomSource.create(), true, 0,
                    SoundInstance.Attenuation.NONE, 0.0, 0.0, 0.0, false);
            MC.getSoundManager().play(inst);
        } catch (Throwable t) {
            LOGGER.warn("[plot4cg] malfunction sfx play failed: {}", t.toString());
        }
    }

    /** 实景段三分镜（约 17s：高位全景缓推 → 低角度掠地横移 → 拉远上摇收束于天际线）。 */
    private static List<Shot> buildSceneShots(Vec3 A) {
        List<Shot> s = new ArrayList<>();
        // S1 0–7s：高位全景，自缓推看向群系腹地
        s.add(new Shot(0.0, 7.0,
                A.add(16, 13, 16), A.add(0, 2, 0),
                A.add(11, 10, 11), A.add(-4, 3, -4)));
        // S2 7–12s：低角度掠地横移，紫雾地平线
        s.add(new Shot(7.0, 5.0,
                A.add(7, 2.4, 12), A.add(0, 4, -14),
                A.add(-6, 2.6, 12), A.add(0, 3, -14)));
        // S3 12–17s：拉远上摇，收束于天际线
        s.add(new Shot(12.0, 5.0,
                A.add(5, 3, 7), A.add(0, 2, -8),
                A.add(11, 9, 13), A.add(0, 12, -34)));
        return s;
    }

    /** 对话特写机位缓存（窗口索引 → [相机位, 注视点]）；窗口进入时锁定一次，之后固定。 */
    private static final java.util.Map<Integer, CutsceneSession.CameraPose> TALK_POSES =
            new java.util.HashMap<>();

    /**
     * 2.3.8：对话特写固定机位——相对先驱者本体构建「正面略俯 / 侧前方」中景，
     * 全程纯相机（不 setCameraEntity、不读先驱者动画骨骼）。窗口内机位固定；
     * 先驱者 NoAI 本就静止，故注视点取锁定时的本体位置即可（无抖动）。
     */
    private static CutsceneSession.CameraPose talkCloseUpPose(double t) {
        int win = -1;
        for (int i = 0; i < Plot4Timeline.TALK_WINDOWS.length; i++) {
            double[] w = Plot4Timeline.TALK_WINDOWS[i];
            if (t >= w[0] && t < w[1]) {
                win = i;
                break;
            }
        }
        if (win < 0) {
            return null;
        }
        CutsceneSession.CameraPose cached = TALK_POSES.get(win);
        if (cached != null) {
            return cached;
        }
        Vec3 center = playerRef;   // 默认落玩家附近（先驱者就在玩家前方 4~5 格）
        Entity boss = (bossEntityId > 0 && MC.level != null) ? MC.level.getEntity(bossEntityId) : null;
        if (boss == null && cameraEntityId >= 0 && MC.level != null) {
            boss = MC.level.getEntity(cameraEntityId);   // 虚拟先驱者兜底
        }
        if (boss != null) {
            center = boss.position();
        }
        float yawRad = (float) Math.toRadians(boss != null ? boss.getYRot() : entryYaw);
        Vec3 fwd = new Vec3(-Math.sin(yawRad), 0, Math.cos(yawRad));
        Vec3 right = new Vec3(-fwd.z, 0, fwd.x);
        // 4 个窗口用不同角度，避免重复构图：正面 / 侧前方 / 略高俯视 / 近景
        double[][] OFFSETS = {
                {4.6, 2.2, 1.0},    // ①正面中景
                {3.8, 2.0, -2.4},   // ②侧前方
                {4.2, 3.4, 1.6},    // ③略高俯视
                {3.2, 1.9, 0.6},    // ④近景
        };
        double[] off = OFFSETS[Math.min(win, OFFSETS.length - 1)];
        Vec3 pos = center.add(fwd.scale(off[0])).add(right.scale(off[2])).add(0, off[1], 0);
        Vec3 look = center.add(0, 2.0, 0);   // 先驱者躯干中部
        CutsceneSession.CameraPose pose = new CutsceneSession.CameraPose(pos, look);
        TALK_POSES.put(win, pose);
        LOGGER.info("[plot4cg][talk] close-up #{} locked at {} → {}", win, pos, look);
        return pose;
    }

    // ==================== 参考点捕获 + 多机位分镜 ====================

    private static void captureRefs() {
        Vec3 f0 = new Vec3(-Math.sin(entryYaw), 0, Math.cos(entryYaw));
        Vec3 p0 = (MC.player != null) ? MC.player.position() : Vec3.ZERO;
        playerRef = p0;
        Vec3 r0 = new Vec3(-f0.z, 0, f0.x);
        SHOTS = buildPlot4Shots(playerRef, f0, r0);
    }

    @Nullable
    public static CutsceneSession.CameraPose cameraPose(double t) {
        // —— 2.3.8 对话特写：纯相机固定机位拍先驱者本体（不绑实体、不依赖动画骨骼）——
        // 机位在窗口进入瞬间由先驱者/锚点位置一次性锁定，朝向缓慢跟踪本体（静态 NoAI 近似固定）；
        // 先驱者在此窗口实体可见、无系统元素（边框/日志/故障）。
        if (isDialogueCloseUpActive(t)) {
            return talkCloseUpPose(t);
        }
        // —— 2.3.4 SCENE 幕布：污秽之地实时机位（时间轴驱动，玩家不传送）——
        // 锚点已到（服务端后台搜索完成）才切实景分镜；未到则节点照切不等（FP 保持）。
        if (sceneAnchor != null && t >= Plot4Timeline.SCENE_OUT_AT
                && t < Plot4Timeline.SCENE_BACK_AT && !SCENE_SHOTS.isEmpty()) {
            double st = Math.max(0.0, t - Plot4Timeline.SCENE_OUT_AT);
            Shot shot = SCENE_SHOTS.get(0);
            for (Shot c : SCENE_SHOTS) {
                if (st >= c.at()) {
                    shot = c;
                } else {
                    break;
                }
            }
            double lt = Math.max(0.0, Math.min(1.0, (st - shot.at()) / shot.dur()));
            return new CutsceneSession.CameraPose(
                    shot.posA().lerp(shot.posB(), lt),
                    shot.lookA().lerp(shot.lookB(), lt));
        }
        // —— 2.3.6 死亡运镜：69s 硬切出第一人称 → 固定机位中景（先驱者原生死亡动画）——
        // 机位在切出瞬间由 BOSS 位置一次性确定（前侧方 ~7 格、略高于眼位），此后完全固定；
        // 朝向每帧跟踪先驱者当前位置（实体清除后冻结在最后已知位置——爆炸白屏在即）。
        if (t >= Plot4Timeline.DEATH_CUT_AT) {
            if (!deathCamInit) {
                deathCamInit = true;
                Entity b0 = (bossEntityId > 0 && MC.level != null) ? MC.level.getEntity(bossEntityId) : null;
                if (b0 == null && cameraEntityId >= 0 && MC.level != null) {
                    b0 = MC.level.getEntity(cameraEntityId);   // 虚拟先驱者（测试降级）兜底
                }
                if (b0 != null) {
                    Vec3 bp = b0.position();
                    float yawRad = (float) Math.toRadians(b0.getYRot());
                    Vec3 fwd = new Vec3(-Math.sin(yawRad), 0, Math.cos(yawRad));
                    Vec3 right = new Vec3(-fwd.z, 0, fwd.x);
                    // 前侧方中景：前 5.2 / 右 2.6 / 高 2.4（先驱者类人躯干中部）
                    deathCamPos = bp.add(fwd.scale(5.2)).add(right.scale(2.6)).add(0, 2.4, 0);
                    lastBossLook = bp;
                } else {
                    deathCamPos = playerRef.add(0, 2.4, 0);
                    lastBossLook = playerRef;
                }
                LOGGER.info("[plot4cg] death camera locked at {} (tracking {})", deathCamPos, lastBossLook);
            }
            Vec3 look = lastBossLook != null ? lastBossLook.add(0, 1.6, 0) : deathCamPos;
            return new CutsceneSession.CameraPose(deathCamPos, look);
        }
        // —— 2.3.5 FP 幕布：先驱者第一人称（机位 = 先驱者眼位，视线 = 分镜脚本）——
        // 实体来源三级降级：真实 BOSS（正式/测试完整模式）→ 相机锚点盔甲架作「虚拟先驱者」
        // （类人眼高，视觉元素全套保留）→ 无锚点则落回兜底分镜。
        if (isHarbingerFirstPersonActive() && MC.level != null) {
            Entity boss = (bossEntityId > 0) ? MC.level.getEntity(bossEntityId) : null;
            Vec3 eye = null;
            if (boss != null) {
                eye = new Vec3(boss.getX(), boss.getEyeY(), boss.getZ());
            } else if (cameraEntityId >= 0) {
                Entity anchor = MC.level.getEntity(cameraEntityId);
                if (anchor != null) {
                    eye = new Vec3(anchor.getX(), anchor.getY() + 2.55, anchor.getZ());
                    boss = anchor;
                }
            }
            if (eye != null && boss != null) {
                return new CutsceneSession.CameraPose(eye, harbingerGaze(t, boss, eye));
            }
        }
        // —— 兜底：原 6 机位分镜（FP 降级 / SCENE 前后过渡 / 测试无 BOSS）——
        if (SHOTS.isEmpty() || t >= Plot4Timeline.FP_END) {
            return null;
        }
        LocalPlayer player = MC.player;
        if (player == null || MC.level == null) {
            return null;
        }
        Shot shot = SHOTS.get(0);
        for (Shot c : SHOTS) {
            if (t >= c.at()) {
                shot = c;
            } else {
                break;
            }
        }
        double lt = (t - shot.at()) / shot.dur();
        lt = Math.max(0.0, Math.min(1.0, lt));
        Vec3 pos = shot.posA().lerp(shot.posB(), lt);
        Vec3 look = shot.lookA().lerp(shot.lookB(), lt);
        return new CutsceneSession.CameraPose(pos, look);
    }

    /**
     * 2.3.4：先驱者第一人称<b>视线脚本</b>（FP 幕布运镜 = 摆头）。
     * 服务端已把 BOSS 冻结（noAi），视线完全由客户端驱动：
     * <ul>
     *   <li>FP1（0~8s）：击杀者（玩家）→ 自身核心方向 → 缓慢抬起环视；</li>
     *   <li>FP1 后半（8~24.5s）：锁定玩家头部缓慢逼近（对话特写第一人称口径）；</li>
     *   <li>FP2（40.5~56s）：凝视玩家 → 随口述低垂（核心熄灭感）；</li>
     *   <li>FP4（58~69s）：最后凝视玩家 → POWER OFF 时视线散焦下垂。</li>
     * </ul>
     * 各段间用平滑插值（0.8s 过渡），段内目标点随时间轻微漂移模拟伺服电机感。
     */
    private static Vec3 harbingerGaze(double t, Entity boss, Vec3 eye) {
        Vec3 bossPos = boss.position();
        Vec3 playerHead = (MC.player != null)
                ? MC.player.position().add(0, 1.4, 0)
                : bossPos.add(0, -2, 0);
        // 自身核心（胸前方位）：沿先驱者当前朝向略前下方（以眼位为基准，虚拟先驱者同效）
        float yawRad = (float) Math.toRadians(boss.getYRot());
        Vec3 fwd = new Vec3(-Math.sin(yawRad), 0, Math.cos(yawRad));
        Vec3 core = eye.add(fwd.scale(1.2)).add(0, -0.8, 0);

        // 分段目标（起点段边界与过渡时长）
        double[][] segs = {
                {0.0, 8.0},     // FP1 前半：玩家 → 核心
                {8.0, 24.5},    // FP1 后半：锁定玩家
                {40.5, 56.0},   // FP2：凝视玩家 → 低垂
                {58.0, 69.0},   // FP4：最后凝视 → 散焦下垂 → 快速抬头（67s）
        };
        Vec3 target;
        double sinceSeg;
        if (t < 8.0) {
            target = playerHead;
            sinceSeg = t;
        } else if (t < 16.0) {
            target = core;
            sinceSeg = t - 8.0;
        } else if (t < 40.5) {
            target = playerHead;
            sinceSeg = t - 16.0;
        } else if (t < 56.0) {
            target = playerHead;
            sinceSeg = t - 40.5;
        } else if (t < 63.0) {
            target = playerHead;
            sinceSeg = t - 58.0;
        } else if (t < Plot4Timeline.HEAD_TILT_AT) {
            // POWER OFF：视线散焦下垂（核心以下、地面方向）——持续到抬头节点
            target = eye.add(fwd.scale(0.5)).add(0, -1.5, 0);
            sinceSeg = t - 63.0;
        } else {
            // 2.3.9：63.6~65.6s 缓缓抬头（2.0s smoothstep，抬到水平线上方约 28° 仰角）——
            // 实测定稿：不再抬到近乎正上方（旧版 zenith 为眼位正上 12 格 = 90°），轻微仰首
            // 更贴近「POWER OFF 后视角游离」的语义；65.6s 到位即硬切死亡运镜。
            // 击杀瞬间（64.6s）仍在第一人称内，仰首特写呼应先驱者原生死亡动画的抬头姿态。
            double k = Math.min(1.0, (t - Plot4Timeline.HEAD_TILT_AT) / Plot4Timeline.HEAD_TILT_DUR);
            k = k * k * (3.0 - 2.0 * k);
            Vec3 droop = eye.add(fwd.scale(0.5)).add(0, -1.5, 0);
            // 28° 仰角终点：水平前向 8 格 + 上抬 8·tan(28°)≈4.26 格
            Vec3 tiltEnd = eye.add(fwd.scale(8.0)).add(0, 8.0 * Math.tan(Math.toRadians(28.0)), 0);
            target = droop.lerp(tiltEnd, (float) k);
            sinceSeg = t - Plot4Timeline.HEAD_TILT_AT;
        }
        // 段内伺服微漂（0.2 格正弦摆动），段切换由 lerp 通道自然过渡
        target = target.add(
                Math.sin(sinceSeg * 0.7) * 0.25,
                Math.sin(sinceSeg * 0.5) * 0.12,
                Math.cos(sinceSeg * 0.6) * 0.25);
        return target;
    }

    private record Shot(double at, double dur, Vec3 posA, Vec3 lookA, Vec3 posB, Vec3 lookB) {
    }

    private static Vec3 rel(Vec3 base, Vec3 F, Vec3 R, double fx, double fy, double fz) {
        return base.add(F.scale(fx)).add(R.scale(fz)).add(0, fy, 0);
    }

    /**
     * 构建 plot4 六镜分镜（含镜3 两次快切，共 8 段）：肩后推近 → 正面环绕半圈 →
     * 俯角中景（两次快切）→ 越肩横摇扫向污秽群系地平线 → 核心急推特写 → 拉远上摇收束。
     * 段间硬切，段内 lerp 作运镜。
     */
    private static List<Shot> buildPlot4Shots(Vec3 P, Vec3 F, Vec3 R) {
        List<Shot> s = new ArrayList<>();
        // 分镜脚本仍按原 40s 基准书写，末尾统一按 CAMERA_END/40 等比缩放，
        // 避免逐个改 8 段数字时把镜头节奏改歪。
        final double baseEnd = 40.0;
        // 镜1 0–7s：肩后 → 中景，缓慢推近
        s.add(new Shot(0.0, 7.0,
                rel(P, F, R, -3.6, 1.8, 1.3), rel(P, F, R, 4.5, 2.0, 0),
                rel(P, F, R, -2.3, 1.7, 0.8), rel(P, F, R, 4.5, 2.0, 0)));
        // 镜2 7–15s：正面 → 环绕半圈
        s.add(new Shot(7.0, 8.0,
                rel(P, F, R, 5.5, 1.9, 1.0), rel(P, F, R, 4.5, 2.0, 0),
                rel(P, F, R, 2.6, 2.1, -3.4), rel(P, F, R, 4.5, 2.0, 0)));
        // 镜3a 15–19.5s：俯角中景（快切 1）
        s.add(new Shot(15.0, 4.5,
                rel(P, F, R, -1.4, 4.3, 2.8), rel(P, F, R, 4.5, 1.8, 0),
                rel(P, F, R, -1.2, 4.1, 2.4), rel(P, F, R, 4.5, 1.8, 0)));
        // 镜3b 19.5–22s：快切 2（换近一点的角度）
        s.add(new Shot(19.5, 2.5,
                rel(P, F, R, 0.8, 3.6, 2.2), rel(P, F, R, 4.5, 1.9, 0),
                rel(P, F, R, 0.6, 3.4, 1.9), rel(P, F, R, 4.5, 1.9, 0)));
        // 镜3c 22–24s：快切 3（另一侧低角）
        s.add(new Shot(22.0, 2.0,
                rel(P, F, R, 3.0, 1.6, 2.6), rel(P, F, R, 4.5, 2.0, 0),
                rel(P, F, R, 2.8, 1.7, 2.3), rel(P, F, R, 4.5, 2.0, 0)));
        // 镜4 24–32s：越过主体 → 缓慢横摇扫向地平线（污秽群系）
        s.add(new Shot(24.0, 8.0,
                rel(P, F, R, 0.6, 2.4, -2.6), rel(P, F, R, 4.5, 2.0, 0),
                rel(P, F, R, -0.8, 2.6, -3.0), rel(P, F, R, 26.0, 4.0, -7.0)));
        // 镜5 32–39s：正面 → 核心特写，急速推近
        s.add(new Shot(32.0, 7.0,
                rel(P, F, R, 4.2, 2.1, 0.3), rel(P, F, R, 4.5, 2.0, 0),
                rel(P, F, R, 2.0, 2.0, 0.0), rel(P, F, R, 4.5, 2.0, 0)));
        // 镜6 39–40s：拉远 + 上摇（核心熄灭 → 雾合拢）
        s.add(new Shot(39.0, baseEnd - 39.0,
                rel(P, F, R, 2.4, 2.0, 0.2), rel(P, F, R, 4.5, 2.2, 0),
                rel(P, F, R, 7.0, 5.0, 0.4), rel(P, F, R, 4.5, 6.5, 0)));

        // 2.3.4：兜底分镜按 FP_END(69s) 等比缩放，
        // 只改 at / dur，机位坐标与朝向完全不动。
        final double scale = Plot4Timeline.FP_END / baseEnd;
        List<Shot> scaled = new ArrayList<>(s.size());
        for (Shot sh : s) {
            scaled.add(new Shot(sh.at() * scale, sh.dur() * scale,
                    sh.posA(), sh.lookA(), sh.posB(), sh.lookB()));
        }
        return scaled;
    }
}
