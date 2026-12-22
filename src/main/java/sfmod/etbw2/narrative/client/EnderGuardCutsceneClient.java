package sfmod.etbw2.narrative.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.cutscene.CgSharedParams;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.cutscene.EnderGuardLines;
import sfmod.etbw2.narrative.cutscene.EnderGuardTimeline;
import sfmod.cinematic_subtitles.subtitle.SubtitleTable;
import sfmod.etbw2.narrative.network.CutsceneClientFinishedPacket;
import sfmod.etbw2.narrative.network.CutsceneSkipPacket;
import sfmod.etbw2.narrative.network.EnderGuardStartPacket;
import sfmod.etbw2.narrative.network.NarrativePackets;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * 末影收尾（{@code ender_guarder_spawn}）客户端演出驱动。
 *
 * <p>末影守卫召唤 = 末影收尾：既是召唤系 BOSS 出场，又是独立叙事 CG——
 * 完整叙事 CG 全套功能：21:9 宽幕 + 可跳过 + 输入锁定 + 独立字幕轨。
 * 结构：前半召唤运镜（0–18s，8 镜分镜）→ 8 段对话（18–46s，旁白/玩家交替）→
 * 渐黑收尾（46–48s）→ CG 结束即开战。</p>
 *
 * <p><b>末尾衔接</b>：第 8 段对话后（{@code ENTRANCE_AT}=46s）客户端回放 BOSS dialog
 * 出场台词 entrance.0「末地的意志尚未熄灭，我便是最后的壁垒！」——正式触发路径中
 * boss_dialogs 的 {@code onEntityJoin} 入场宣告被全局闸口在源头取消（守卫出生即播
 * 会与 CG 台词同位重叠），此处补播同一条台词实现「CG → 出场台词 → 开战」的闭环。</p>
 */
@OnlyIn(Dist.CLIENT)
public final class EnderGuardCutsceneClient {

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
            return EnderGuardCutsceneClient.elapsedSeconds();
        }

        @Override
        public boolean isHintVisible() {
            return EnderGuardCutsceneClient.hintVisible;
        }

        @Override
        public float hintAlpha() {
            return EnderGuardCutsceneClient.hintAlpha;
        }

        @Override
        public float holdProgress() {
            return EnderGuardCutsceneClient.holdProgress;
        }

        @Override
        public double restoreAt() {
            return EnderGuardTimeline.RESTORE;
        }

        @Override
        public double fadeStartAt() {
            return EnderGuardTimeline.FADE_START;
        }

        @Override
        public double fullBlackAt() {
            return EnderGuardTimeline.FULL_BLACK;
        }

        @Override
        public double endAt() {
            return EnderGuardTimeline.TITLE_END;
        }

        @Override
        public double skipLockAt() {
            return EnderGuardTimeline.SKIP_LOCK;
        }

        @Override
        public CutsceneSession.CameraPose cameraPose(double t) {
            return EnderGuardCutsceneClient.cameraPose(t);
        }

        @Override
        public boolean isTestMode() {
            return testMode;
        }
    };

    private static volatile boolean active;
    private static boolean testMode;
    private static long startNanos;
    private static int cameraEntityId = -1;
    private static float entryYaw;
    private static boolean cameraWarned;

    private static boolean dialogueTriggered;
    private static boolean entranceTriggered;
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

    private EnderGuardCutsceneClient() {
    }

    // ==================== 开始 / 中止 ====================

    /** 正式演出开始（服务端守卫出生触发）。 */
    public static void onStart(EnderGuardStartPacket packet) {
        begin(packet.cameraEntityId(), packet.entryYaw(), false);
        LOGGER.info("[ender_guard] client cutscene started (camera={})", packet.cameraEntityId());
    }

    /** 测试模式开始（{@code /etbw2 play_cg ender_guarder_spawn}）。 */
    public static void onTestStart(String cgId, int cameraEntityId, int suppressSeconds, float entryYaw) {
        begin(cameraEntityId, entryYaw, true);
        LOGGER.info("[ender_guard][test] cutscene test started (camera={} yaw={})", cameraEntityId, entryYaw);
    }

    private static void begin(int cameraId, float yaw, boolean test) {
        active = true;
        testMode = test;
        finished = false;
        restored = false;
        dialogueTriggered = false;
        entranceTriggered = false;
        cameraWarned = false;
        cameraEntityId = cameraId;
        entryYaw = yaw;
        startNanos = CutsceneClock.nowNanos();
        captureRefs();
        showHint();
        try {
            CutsceneSubtitleClient.registerAllStyles();
            CutsceneSubtitleClient.terminateOwned();
        } catch (Throwable t) {
            LOGGER.warn("[ender_guard] subtitle setup failed: {}", t.toString());
        }
    }

    /** 服务端中止：立即还原。 */
    public static void onAbort() {
        if (!active) {
            return;
        }
        LOGGER.info("[ender_guard] client cutscene aborted");
        teardown();
    }

    private static void teardown() {
        active = false;
        holding = false;
        holdProgress = 0;
        hintVisible = false;
        CutsceneSubtitleClient.terminateTypes(
                CutsceneSubtitleClient.TYPE_DIALOGUE,
                CutsceneSubtitleClient.TYPE_DIALOGUE_PLAYER,
                CutsceneSubtitleClient.TYPE_NARRATOR,
                CutsceneSubtitleClient.TYPE_BOSS_DIALOGUE);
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

        if (!restored && cameraEntityId >= 0) {
            Entity cam = MC.level.getEntity(cameraEntityId);
            if (cam != null && MC.getCameraEntity() != cam) {
                MC.setCameraEntity(cam);
            } else if (cam == null && !cameraWarned && t < EnderGuardTimeline.FADE_START) {
                cameraWarned = true;
                LOGGER.warn("[ender_guard] camera entity not found; staying on player camera");
            }
        }

        if (holding) {
            hintVisible = true;
        } else if (hintVisible
                && CutsceneClock.nowMillis() - hintShownAtMillis > 5000L) {
            hintVisible = false;
        }
        float alphaTarget = hintVisible ? 1.0F : 0.0F;
        hintAlpha += (alphaTarget - hintAlpha) * 0.2F;
        if (Math.abs(alphaTarget - hintAlpha) < 1.0E-3F) {
            hintAlpha = alphaTarget;
        }

        handleSkipInput(t);

        // —— 八段对话 / 出场台词（资源优先，缺资源走内嵌表）——
        if (!dialogueTriggered && t >= EnderGuardTimeline.DIALOGUE_START) {
            dialogueTriggered = true;
            SrtSubtitleLoader.trigger("cg_ender_guard", "dialogue",
                    CutsceneSubtitleClient.TYPE_DIALOGUE_PLAYER, EnderGuardLines::dialogueTable);
        }
        if (!entranceTriggered && t >= EnderGuardTimeline.ENTRANCE_AT) {
            entranceTriggered = true;
            triggerEntrance();
        }

        if (!restored && t >= EnderGuardTimeline.RESTORE) {
            restored = true;
            finished = true;
            releaseCamera();
            LOGGER.info("[ender_guard] controls restored — fight begins");
        }

        if (t >= EnderGuardTimeline.TITLE_END + 2.0) {
            active = false;
            NarrativePackets.INSTANCE.sendToServer(
                    new CutsceneClientFinishedPacket(EnderGuardTimeline.CG_ID));
            LOGGER.info("[ender_guard] client cutscene finished");
        }
    }

    /**
     * 回放 BOSS dialog 出场台词：优先借用 boss_dialogs 已注册的 {@code etbw2_boss_dialogue}
     * 样式（与其原生出场宣告观感一致）；样式缺失（boss_dialogs 未注册过）时回退本模组台词样式。
     */
    private static void triggerEntrance() {
        if (!CutsceneSubtitleClient.isBackendAvailable()) {
            return;
        }
        try {
            CutsceneSubtitleClient.registerAllStyles();
            boolean bossStyle = false;
            try {
                bossStyle = sfmod.cinematic_subtitles.api.SubtitleAPI
                        .hasStyle(CutsceneSubtitleClient.TYPE_BOSS_DIALOGUE);
            } catch (Throwable ignored) {
            }
            String type = bossStyle
                    ? CutsceneSubtitleClient.TYPE_BOSS_DIALOGUE
                    : CutsceneSubtitleClient.TYPE_DIALOGUE;
            SrtSubtitleLoader.trigger("cg_ender_guard", "entrance", type,
                    EnderGuardLines::entranceTable);
            LOGGER.info("[ender_guard] entrance line replayed (style={})", type);
        } catch (Throwable t) {
            LOGGER.warn("[ender_guard] entrance trigger failed: {}", t.toString());
        }
    }

    // ==================== 跳过 ====================

    private static void handleSkipInput(double t) {
        if (finished || (!testMode && t >= EnderGuardTimeline.SKIP_LOCK) || t < 0.5) {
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
        LOGGER.info("[ender_guard] skip: restore transition {}", testMode ? "(test)" : "");
        holding = false;
        holdProgress = 0;
        hintVisible = false;
        finished = true;
        NarrativePackets.INSTANCE.sendToServer(new CutsceneSkipPacket());
        CutsceneSubtitleClient.terminateTypes(
                CutsceneSubtitleClient.TYPE_DIALOGUE_PLAYER,
                CutsceneSubtitleClient.TYPE_NARRATOR);
        startNanos = CutsceneClock.nowNanos() - (long) (EnderGuardTimeline.SKIP_TARGET * 1.0E9);
    }

    // ==================== 状态查询 ====================

    public static boolean isActive() {
        return active;
    }

    public static boolean isTestMode() {
        return testMode;
    }

    public static boolean locksInput() {
        return active && elapsedSeconds() < EnderGuardTimeline.RESTORE;
    }

    public static double elapsedSeconds() {
        return active ? (CutsceneClock.nowNanos() - startNanos) / 1.0E9 : 0.0;
    }

    private static void releaseCamera() {
        if (MC.player != null && MC.getCameraEntity() != MC.player) {
            MC.setCameraEntity(MC.player);
        }
    }

    // ==================== 参考点捕获 + 8 镜分镜 ====================

    private static void captureRefs() {
        Vec3 f0 = new Vec3(-Math.sin(entryYaw), 0, Math.cos(entryYaw));
        Vec3 p0 = (MC.player != null) ? MC.player.position() : Vec3.ZERO;
        playerRef = p0;
        Vec3 r0 = new Vec3(-f0.z, 0, f0.x);
        SHOTS = buildShots(playerRef, f0, r0);
    }

    @Nullable
    public static CutsceneSession.CameraPose cameraPose(double t) {
        if (SHOTS.isEmpty() || t >= EnderGuardTimeline.CAMERA_END) {
            return null;
        }
        if (MC.player == null || MC.level == null) {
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
        double minY = playerRef.y + EnderGuardTimeline.CAMERA_MIN_LIFT;
        if (pos.y < minY) {
            pos = new Vec3(pos.x, minY, pos.z);
        }
        return new CutsceneSession.CameraPose(pos, look);
    }

    private record Shot(double at, double dur, Vec3 posA, Vec3 lookA, Vec3 posB, Vec3 lookB) {
    }

    private static Vec3 rel(Vec3 base, Vec3 F, Vec3 R, double fx, double fy, double fz) {
        return base.add(F.scale(fx)).add(R.scale(fz)).add(0, fy, 0);
    }

    /**
     * 8 镜分镜（分镜表 §5.1）：①定场缓推 → ②横扫 → ③柱群仰拍 → ④轮廓凝聚缓推 →
     * ⑤对话段①②③（越肩）→ ⑥对话段④⑤⑥（轮廓渐显缓推）→ ⑦对话段⑦⑧（守卫正面特写）。
     * 机位 fx=前向、fy=脚底高度、fz=右向偏移。
     */
    private static List<Shot> buildShots(Vec3 P, Vec3 F, Vec3 R) {
        List<Shot> s = new ArrayList<>();
        // ① 0–5 渐显开场·定场：越肩低角（虚空壁垒剪影、紫雾背光），缓推
        s.add(new Shot(0, 5,
                rel(P, F, R, -2.6, 1.0, 0), rel(P, F, R, 8, 3.0, 0),
                rel(P, F, R, -1.6, 1.2, 1.2), rel(P, F, R, 8, 3.0, 0)));
        // ② 5–9 摇镜扫景·环境全貌：岛链轮廓横扫，右 -5 → +5
        s.add(new Shot(5, 4,
                rel(P, F, R, 0, 2.2, -5), rel(P, F, R, 10, 2.0, 0),
                rel(P, F, R, 0, 2.2, 5), rel(P, F, R, 10, 2.0, 0)));
        // ③ 9–13 仰拍神圣·压迫感：黑曜石柱高耸、紫光顶逆（固定 + 仰角）
        s.add(new Shot(9, 4,
                rel(P, F, R, 3, 0.95, 0), rel(P, F, R, 5, 9.0, 0),
                rel(P, F, R, 3, 0.95, 0), rel(P, F, R, 5, 9.0, 0)));
        // ④ 13–18 焦点转换·信息揭示：柱影中高大轮廓缓缓凝聚、微光粒子，缓推
        s.add(new Shot(13, 5,
                rel(P, F, R, 4, 1.1, -1), rel(P, F, R, 7, 1.5, 0),
                rel(P, F, R, 5.5, 1.3, -0.5), rel(P, F, R, 7, 1.5, 0)));
        // ⑤ 18–28 对话段①②③：越肩（旁白空镜交替），固定为主
        s.add(new Shot(18, 10,
                rel(P, F, R, -2.4, 1.6, 0.8), P.add(0, 1.6, 0),
                rel(P, F, R, -2.2, 1.7, 0.9), P.add(0, 1.6, 0)));
        // ⑥ 28–38 对话段④⑤⑥：轮廓渐显（缓推，紫辉增强）
        s.add(new Shot(28, 10,
                rel(P, F, R, 2, 1.5, 0), P.add(0, 1.5, 0),
                rel(P, F, R, 3, 1.6, 0), P.add(0, 1.5, 0)));
        // ⑦ 38–46 对话段⑦⑧：守卫正面特写（固定微推，紫色目光穿透虚空）
        s.add(new Shot(38, 8,
                rel(P, F, R, 3, 1.6, 0), P.add(0, 1.8, 0),
                rel(P, F, R, 4.2, 1.8, 0), P.add(0, 1.8, 0)));
        return s;
    }
}
