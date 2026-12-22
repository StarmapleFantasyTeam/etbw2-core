package sfmod.etbw2.narrative.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.cutscene.CgSharedParams;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.cutscene.PlotStubLines;
import sfmod.etbw2.narrative.cutscene.PlotStubTimeline;
import sfmod.etbw2.narrative.network.CutsceneSkipPacket;
import sfmod.etbw2.narrative.network.NarrativePackets;
import sfmod.etbw2.narrative.network.CutsceneClientFinishedPacket;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * plot4cg / plot5cg / plot6cg 共享占位客户端演出驱动（slot = 4/5/6，三段互斥）。
 *
 * <p><b>预留占位</b>：每段 30 秒——黑边 + 三段多机位硬切占位运镜 + 底部提示字幕
 * 「当前CG尚未完成，敬请期待」（五语言轨）+ 正式命名章节标题卡（污秽之源 / 虚空回响 / 血色蔓延）。
 * 无 BGM（不压制原版音乐）。正式叙事内容、运镜分镜与触发节点待后续扩充：
 * 届时为对应 slot 增加 Start/Abort 网络包与 {@link #onStart} 正式入口即可，客户端框架无需改动。</p>
 *
 * <p>当前入口：{@code /etbw2 play_cg plot4cg|plot5cg|plot6cg}（测试模式，以当前坐标播放，长按空格结束）。</p>
 */
@OnlyIn(Dist.CLIENT)
public final class PlotStubCutsceneClient {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);
    private static final Minecraft MC = Minecraft.getInstance();

    /** 段间硬切（与 plot2/plot3 一致的多机位分镜节奏）。 */
    private static final double BLEND = 0.0;

    /** 会话视图（供覆盖层 / 输入锁 / 镜头控制器查询）。 */
    public static final CutsceneSession SESSION = new CutsceneSession() {
        @Override
        public boolean isActive() {
            return active;
        }

        @Override
        public double elapsedSeconds() {
            return PlotStubCutsceneClient.elapsedSeconds();
        }

        @Override
        public boolean isHintVisible() {
            return PlotStubCutsceneClient.hintVisible;
        }

        @Override
        public float hintAlpha() {
            return PlotStubCutsceneClient.hintAlpha;
        }

        @Override
        public float holdProgress() {
            return PlotStubCutsceneClient.holdProgress;
        }

        @Override
        public double restoreAt() {
            return PlotStubTimeline.RESTORE;
        }

        @Override
        public double fadeStartAt() {
            return PlotStubTimeline.FADE_START;
        }

        @Override
        public double fullBlackAt() {
            return PlotStubTimeline.TITLE;
        }

        @Override
        public double endAt() {
            return PlotStubTimeline.TITLE_END;
        }

        @Override
        public double skipLockAt() {
            return PlotStubTimeline.SKIP_LOCK;
        }

        @Override
        public CutsceneSession.CameraPose cameraPose(double t) {
            return PlotStubCutsceneClient.cameraPose(t);
        }

        @Override
        public boolean isTestMode() {
            return testMode;
        }

        /**
         * 2026-12-11 CG 模式分级：v3 占位 CG 中的 C 类轻演出系
         * （overlordcg / overlordexitcg / destroyer_boss_spawn / shadow_troll_spawn /
         * opening_ender_portal）全程无 21:9 黑边；其余（sculkcg / arcanmiracg 等展示系、
         * mourners_boss_spawn 转场）保持宽幕。
         */
        @Override
        public CgSharedParams.Type cgType() {
            return isCeremonyCg(cgId) ? CgSharedParams.Type.CEREMONY : CgSharedParams.Type.ROLE;
        }

        @Override
        public boolean widescreen() {
            // opening_ender_portal 虽已轻演出化（不再走占位镜），仍防御性保留在 C 类名单里。
            return !(Etbw2Narrative.CG_OVERLORD.equals(cgId)
                    || Etbw2Narrative.CG_OVERLORD_EXIT.equals(cgId)
                    || Etbw2Narrative.CG_DESTROYER_SPAWN.equals(cgId)
                    || Etbw2Narrative.CG_SHADOW_TROLL_SPAWN.equals(cgId)
                    || Etbw2Narrative.CG_OPENING_ENDER_PORTAL.equals(cgId));
        }
    };

    private static volatile boolean active;
    private static boolean testMode;
    /** 当前占位槽位：4 / 5 / 6（旧 plot 占位）；v3 新占位 CG 统一记为 5（仅日志/字幕 key 用）。 */
    private static int slot = 5;
    /**
     * 当前占位 CG 的真实注册名（v3 新占位 CG 用）。为空时按旧逻辑用 "plot"+slot+"cg"。
     * 客户端自然播完上报必须带真实 cgId，否则服务端 onClientFinished 比对失败只能靠超时回收。
     */
    private static String cgId = "";
    private static long startNanos;
    private static int cameraEntityId = -1;
    /** 入场朝向（弧度，锁定为整场运镜的前向基准）。 */
    private static float entryYaw;
    private static boolean cameraWarned;

    private static boolean titleChTriggered;
    private static boolean titleNameTriggered;
    private static boolean restored;
    private static boolean finished;

    /** 运镜参考点：玩家静止位置（整场机位基准）。 */
    private static Vec3 playerRef = Vec3.ZERO;
    /** 三段占位分镜表（按 at 升序，段间硬切）。 */
    private static List<Shot> SHOTS = List.of();

    // ---- 跳过提示 / 长按（真实时间驱动，带渐隐）----
    private static boolean hintVisible;
    private static long hintShownAtMillis;
    private static float hintAlpha;
    private static boolean holding;
    private static long holdStartMillis;
    private static float holdProgress;

    private PlotStubCutsceneClient() {
    }

    // ==================== 开始 / 中止 ====================

    /**
     * 测试模式开始（{@code /etbw2 play_cg plot4cg|plot5cg|plot6cg}）：以当前坐标播放整套占位演出。
     *
     * @param stubSlot 4 / 5 / 6（对应 plot4cg / plot5cg / plot6cg）
     */
    public static void onTestStart(int stubSlot, int cameraEntityId, int suppressSeconds, float entryYaw) {
        begin(stubSlot, cameraEntityId, entryYaw, "");
        testMode = true;
        LOGGER.info("[plot{}cg][stub][test] placeholder cutscene started (camera={} yaw={})",
                stubSlot, cameraEntityId, entryYaw);
    }

    /**
     * v3 占位 CG 测试入口：复用同一套占位镜，但保留真实 cgId 供结束上报 / 日志。
     *
     * @param realCgId 真实注册名（如 {@code sculkcg} / {@code mourners_boss_spawn}）
     */
    public static void onTestStart(String realCgId, int cameraEntityId, int suppressSeconds, float entryYaw) {
        begin(5, cameraEntityId, entryYaw, realCgId);
        testMode = true;
        LOGGER.info("[{}][stub][test] placeholder cutscene started (camera={} yaw={})",
                realCgId, cameraEntityId, entryYaw);
    }

    /**
     * 正式演出开始入口（供未来触发节点 / 网络包调用——当前 plot4~6 触发未设计，
     * 预留以保持与 plot2/plot3 相同的扩展路径）。
     *
     * @param stubSlot 4 / 5 / 6（对应 plot4cg / plot5cg / plot6cg）
     */
    public static void onStart(int stubSlot, int cameraEntityId, int suppressSeconds, float entryYaw) {
        begin(stubSlot, cameraEntityId, entryYaw, "");
        testMode = false;
        LOGGER.info("[plot{}cg][stub] placeholder cutscene started (camera={})", stubSlot, cameraEntityId);
    }

    /** v3 占位 CG 正式入口（预留给未来触发节点）：复用占位镜并保留真实 cgId。 */
    public static void onStart(String realCgId, int cameraEntityId, int suppressSeconds, float entryYaw) {
        begin(5, cameraEntityId, entryYaw, realCgId);
        testMode = false;
        LOGGER.info("[{}][stub] placeholder cutscene started (camera={})", realCgId, cameraEntityId);
    }

    /** 共用开始逻辑：重置状态、捕获参考点、触发提示字幕（无 BGM、不压制原版音乐）。 */
    private static void begin(int stubSlot, int cameraEntityId, float yaw, String realCgId) {
        active = true;
        finished = false;
        restored = false;
        titleChTriggered = false;
        titleNameTriggered = false;
        cameraWarned = false;
        slot = Math.max(4, Math.min(6, stubSlot));
        cgId = (realCgId == null || realCgId.isEmpty()) ? "" : realCgId;
        PlotStubCutsceneClient.cameraEntityId = cameraEntityId;
        entryYaw = yaw;
        startNanos = CutsceneClock.nowNanos();
        captureRefs();
        showHint();
        try {
            CutsceneSubtitleClient.registerAllStyles();
            if (CutsceneSubtitleClient.isBackendAvailable()) {
                CutsceneSubtitleClient.terminateOwned();
                SrtSubtitleLoader.trigger("cg_plot" + slot, "dialogue", CutsceneSubtitleClient.TYPE_DIALOGUE, PlotStubLines::dialogueTable);
            } else {
                LOGGER.warn("[plot{}cg][stub] cinematic_subtitles missing — cutscene subtitles unavailable", slot);
            }
        } catch (Throwable t) {
            LOGGER.warn("[plot{}cg][stub] subtitle trigger failed: {}", slot, t.toString());
        }
    }

    /** 客户端本地中止（玩家死亡 / 世界丢失）：立即还原。 */
    private static void onAbort() {
        if (!active) {
            return;
        }
        LOGGER.info("[plot{}cg][stub] client cutscene aborted", slot);
        teardown();
    }

    private static void teardown() {
        active = false;
        holding = false;
        holdProgress = 0;
        hintVisible = false;
        CutsceneSubtitleClient.terminateTypes(
                CutsceneSubtitleClient.TYPE_DIALOGUE,
                CutsceneSubtitleClient.TYPE_TITLE_MAIN,
                CutsceneSubtitleClient.TYPE_TITLE_NAME);
        releaseCamera();
    }

    /** 显形提示：重置显形起点并从透明开始渐入。 */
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

        // —— 相机跟随（服务端盔甲架锚点；机位由 cameraPose 计算）——
        if (!restored && cameraEntityId >= 0) {
            Entity cam = MC.level.getEntity(cameraEntityId);
            if (cam != null && MC.getCameraEntity() != cam) {
                MC.setCameraEntity(cam);
            } else if (cam == null && !cameraWarned && t < PlotStubTimeline.FADE_START) {
                cameraWarned = true;
                LOGGER.warn("[plot{}cg][stub] camera entity not found; staying on player camera", slot);
            }
        }

        if (holding) {
            hintVisible = true;
        } else if (hintVisible
                && CutsceneClock.nowMillis() - hintShownAtMillis > PlotStubTimeline.HINT_VISIBLE_SECONDS * 1000L) {
            hintVisible = false;
        }
        float alphaTarget = hintVisible ? 1.0F : 0.0F;
        hintAlpha += (alphaTarget - hintAlpha) * 0.2F;
        if (Math.abs(alphaTarget - hintAlpha) < 1.0E-3F) {
            hintAlpha = alphaTarget;
        }

        handleSkipInput(t);

        if (!restored && t >= PlotStubTimeline.RESTORE) {
            restored = true;
            finished = true;   // v1.8.7：自然结束同样在转场起点关闭跳过（渐亮/收黑边不属于剧情内部画面）
            releaseCamera();
            LOGGER.info("[plot{}cg][stub] controls restored", slot);
        }

        if (t >= PlotStubTimeline.TITLE_END + 2.0) {
            CutsceneSubtitleClient.endSuppression();  // 2.2.7：结束即清压制余量，外部 BGM 恢复
            active = false;
            // v1.8.2：自然播完主动通知服务端回收运镜测试会话，
            // 避免「画面已恢复但仍判定演出进行中、新 CG 触发不了」的残留。
            String reportId = (cgId == null || cgId.isEmpty()) ? "plot" + slot + "cg" : cgId;
            NarrativePackets.INSTANCE.sendToServer(
                    new CutsceneClientFinishedPacket(reportId));
            LOGGER.info("[{}][stub] client cutscene finished", reportId);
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
            SrtSubtitleLoader.trigger("cg_plot" + slot, style, type, () -> table);
        } catch (Throwable t) {
            LOGGER.warn("[plot{}cg][stub] title trigger failed: {}", slot, t.toString());
        }
    }

    // ==================== 跳过 ====================

    private static void handleSkipInput(double t) {
        if (finished || (!testMode && t >= PlotStubTimeline.SKIP_LOCK) || t < 0.5) {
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
        LOGGER.info("[plot{}cg][stub] skip: {}", slot, testMode ? "restore transition (test)" : "restore transition");
        holding = false;
        holdProgress = 0;
        hintVisible = false;
        finished = true;   // v1.8.7：跳过触发瞬间立即禁用（渐亮转场期间不再响应空格）
        NarrativePackets.INSTANCE.sendToServer(new CutsceneSkipPacket());
        CutsceneSubtitleClient.terminateTypes(CutsceneSubtitleClient.TYPE_DIALOGUE);
        // 2.2.7：全模式统一退出过渡 —— 测试模式跳过不再瞬间 teardown（那样 active=false、
        // 覆盖层会话消失，「瞬黑→渐亮→收黑边」根本没机会渲染）。改为与正式模式一致地
        // 跳到 SKIP_TARGET(=RESTORE，渐亮起点)：覆盖层当帧全黑 → 1s 渐亮 + 同步收黑边，
        // RESTORE 门控同时移除相机锚点 / 切回玩家视角 / 恢复 UI 与自主操作。
        // finished=true 立即禁用长按空格跳过（按住中也会被中断）并让提示渐隐。
        // 服务端仍由 CutsceneSkipPacket 当帧回收会话、还原世界（时间 / 暗影之日）。
        CutsceneSubtitleClient.endSuppression();  // 2.2.7：跳过即清压制余量，外部 BGM 恢复
        startNanos = CutsceneClock.nowNanos() - (long) (PlotStubTimeline.SKIP_TARGET * 1.0E9);
    }

    // ==================== 状态查询 ====================

    /** 仪式演出类型：纯 BOSS 出场特写 / 传送门激活特写（B 类召唤系 + 传送门）。 */
    private static boolean isCeremonyCg(String id) {
        return Etbw2Narrative.CG_OVERLORD.equals(id)
                || Etbw2Narrative.CG_OVERLORD_EXIT.equals(id)
                || Etbw2Narrative.CG_DESTROYER_SPAWN.equals(id)
                || Etbw2Narrative.CG_SHADOW_TROLL_SPAWN.equals(id)
                || Etbw2Narrative.CG_OPENING_ENDER_PORTAL.equals(id)
                || Etbw2Narrative.CG_MOURNERS_SPAWN.equals(id);
    }

    public static boolean isActive() {
        return active;
    }

    public static boolean isTestMode() {
        return testMode;
    }

    /** 当前占位槽位（4/5/6），供调试 / 日志。 */
    public static int slot() {
        return slot;
    }

    public static boolean locksInput() {
        return active && elapsedSeconds() < PlotStubTimeline.RESTORE;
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

    private static void releaseCamera() {
        if (MC.player != null && MC.getCameraEntity() != MC.player) {
            MC.setCameraEntity(MC.player);
        }
    }

    // ==================== 参考点捕获 + 三段占位分镜 ====================

    /** 开场捕获玩家参考点（位置 + 前向 F + 右向 R），并构建分镜表。 */
    private static void captureRefs() {
        Vec3 f0 = new Vec3(-Math.sin(entryYaw), 0, Math.cos(entryYaw));
        Vec3 p0 = (MC.player != null) ? MC.player.position() : Vec3.ZERO;
        playerRef = p0;
        Vec3 r0 = new Vec3(-f0.z, 0, f0.x);
        SHOTS = buildStubShots(playerRef, f0, r0);
    }

    /** 当前时间轴对应的机位：三段占位（越肩跟拍 → 环绕侧位 → 缓推收尾），段间硬切。 */
    @Nullable
    public static CutsceneSession.CameraPose cameraPose(double t) {
        if (SHOTS.isEmpty() || t >= PlotStubTimeline.CAMERA_END) {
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

    private record Shot(double at, double dur, Vec3 posA, Vec3 lookA, Vec3 posB, Vec3 lookB) {
    }

    private static Vec3 rel(Vec3 base, Vec3 F, Vec3 R, double fx, double fy, double fz) {
        return base.add(F.scale(fx)).add(R.scale(fz)).add(0, fy, 0);
    }

    /**
     * 构建占位三段分镜（均匀覆盖 0~CAMERA_END）：越肩跟拍 → 侧位缓移 → 正面缓推。
     * 段间硬切，段内极轻微 lerp 作呼吸感。正式运镜后续按剧情重新设计替换本方法即可。
     */
    private static List<Shot> buildStubShots(Vec3 P, Vec3 F, Vec3 R) {
        List<Shot> s = new ArrayList<>();
        double end = PlotStubTimeline.CAMERA_END;
        double[] bounds = {0, end / 3.0, end * 2 / 3.0};
        int n = bounds.length;
        for (int i = 0; i < n; i++) {
            double at = bounds[i];
            double dur = (i + 1 < n ? bounds[i + 1] : end) - at;
            s.add(new Shot(at, dur,
                    rel(P, F, R, -3.0 + i * 1.2, 1.7 + (i % 2) * 0.4, 0.9 - (i % 2) * 1.8),
                    rel(P, F, R, 6.0, 1.5, 0),
                    rel(P, F, R, -2.2 + i * 1.0, 1.9 + (i % 2) * 0.3, 1.4 - (i % 2) * 0.8),
                    rel(P, F, R, 7.0, 1.5, 0)));
        }
        return s;
    }
}
