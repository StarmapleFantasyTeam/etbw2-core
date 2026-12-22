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
import sfmod.etbw2.narrative.cutscene.Plot5Lines;
import sfmod.etbw2.narrative.cutscene.Plot5Timeline;
import sfmod.etbw2.narrative.network.CutsceneClientFinishedPacket;
import sfmod.etbw2.narrative.network.CutsceneSkipPacket;
import sfmod.etbw2.narrative.network.Plot5StartPacket;
import sfmod.etbw2.narrative.network.NarrativePackets;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * {@code plot5cg}（虚空回响 / Echoes of the Void）客户端演出驱动。
 *
 * <p>悼亡者濒死独白 CG：131s / 14 镜；五语言 × 9 页台词拆 21 条字幕
 * （页9 紫烟旁白走 {@code TYPE_NARRATOR}）。剧情指引链：奥术秘境（净化双眼）→
 * 末地（虚空壁垒）→ 血色森林（真正黑暗），濒死消散收尾。</p>
 *
 * <p>无标题卡（plot5cg 非章节载体，正式章节卡在 plot4cg / redknightcg）；
 * 无 BGM 压制（维度环境曲自然延续）；A 类宽幕；可跳过；输入锁定；每存档一次。</p>
 */
@OnlyIn(Dist.CLIENT)
public final class Plot5CutsceneClient {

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
            return Plot5CutsceneClient.elapsedSeconds();
        }

        @Override
        public boolean isHintVisible() {
            return Plot5CutsceneClient.hintVisible;
        }

        @Override
        public float hintAlpha() {
            return Plot5CutsceneClient.hintAlpha;
        }

        @Override
        public float holdProgress() {
            return Plot5CutsceneClient.holdProgress;
        }

        @Override
        public double restoreAt() {
            return Plot5Timeline.RESTORE;
        }

        @Override
        public double fadeStartAt() {
            return Plot5Timeline.FADE_START;
        }

        @Override
        public double fullBlackAt() {
            return Plot5Timeline.FULL_BLACK;
        }

        @Override
        public double endAt() {
            return Plot5Timeline.TITLE_END;
        }

        @Override
        public double skipLockAt() {
            return Plot5Timeline.SKIP_LOCK;
        }

        @Override
        public CutsceneSession.CameraPose cameraPose(double t) {
            return Plot5CutsceneClient.cameraPose(t);
        }

        @Override
        public boolean isTestMode() {
            return testMode;
        }

        /** 维度环境曲自然延续：不压制原版 / 其它模组音乐。 */
        @Override
        public boolean suppressForeignMusic() {
            return false;
        }
    };

    private static volatile boolean active;
    private static boolean testMode;
    private static long startNanos;
    private static int cameraEntityId = -1;
    private static float entryYaw;
    private static boolean cameraWarned;

    private static boolean dialogueTriggered;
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

    private Plot5CutsceneClient() {
    }

    // ==================== 开始 / 中止 ====================

    /** 正式演出开始（服务端悼亡者死亡触发）。 */
    public static void onStart(Plot5StartPacket packet) {
        begin(packet.cameraEntityId(), packet.entryYaw(), false);
        LOGGER.info("[plot5cg] client cutscene started (camera={})", packet.cameraEntityId());
    }

    /** 测试模式开始（{@code /etbw2 play_cg plot5cg}）。 */
    public static void onTestStart(String cgId, int cameraEntityId, int suppressSeconds, float entryYaw) {
        begin(cameraEntityId, entryYaw, true);
        LOGGER.info("[plot5cg][test] cutscene test started (camera={} yaw={})", cameraEntityId, entryYaw);
    }

    private static void begin(int cameraId, float yaw, boolean test) {
        active = true;
        testMode = test;
        finished = false;
        restored = false;
        dialogueTriggered = false;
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
            LOGGER.warn("[plot5cg] subtitle setup failed: {}", t.toString());
        }
    }

    /** 服务端中止：立即还原。 */
    public static void onAbort() {
        if (!active) {
            return;
        }
        LOGGER.info("[plot5cg] client cutscene aborted");
        teardown();
    }

    private static void teardown() {
        active = false;
        holding = false;
        holdProgress = 0;
        hintVisible = false;
        CutsceneSubtitleClient.terminateTypes(
                CutsceneSubtitleClient.TYPE_DIALOGUE,
                CutsceneSubtitleClient.TYPE_NARRATOR);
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
            } else if (cam == null && !cameraWarned && t < Plot5Timeline.FADE_START) {
                cameraWarned = true;
                LOGGER.warn("[plot5cg] camera entity not found; staying on player camera");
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

        // —— 21 条字幕（悼亡者独白；资源优先）——
        if (!dialogueTriggered && t >= Plot5Timeline.DIALOGUE_START) {
            dialogueTriggered = true;
            SrtSubtitleLoader.trigger("cg_plot5", "dialogue",
                    CutsceneSubtitleClient.TYPE_DIALOGUE, Plot5Lines::dialogueTable);
        }

        if (!restored && t >= Plot5Timeline.RESTORE) {
            restored = true;
            finished = true;
            releaseCamera();
            LOGGER.info("[plot5cg] controls restored");
        }

        if (t >= Plot5Timeline.TITLE_END + 2.0) {
            active = false;
            NarrativePackets.INSTANCE.sendToServer(
                    new CutsceneClientFinishedPacket(Plot5Timeline.CG_ID));
            LOGGER.info("[plot5cg] client cutscene finished");
        }
    }

    // ==================== 跳过 ====================

    private static void handleSkipInput(double t) {
        if (finished || (!testMode && t >= Plot5Timeline.SKIP_LOCK) || t < 0.5) {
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
        LOGGER.info("[plot5cg] skip: restore transition {}", testMode ? "(test)" : "");
        holding = false;
        holdProgress = 0;
        hintVisible = false;
        finished = true;
        NarrativePackets.INSTANCE.sendToServer(new CutsceneSkipPacket());
        CutsceneSubtitleClient.terminateTypes(
                CutsceneSubtitleClient.TYPE_DIALOGUE,
                CutsceneSubtitleClient.TYPE_NARRATOR);
        startNanos = CutsceneClock.nowNanos() - (long) (Plot5Timeline.SKIP_TARGET * 1.0E9);
    }

    // ==================== 状态查询 ====================

    public static boolean isActive() {
        return active;
    }

    public static boolean isTestMode() {
        return testMode;
    }

    public static boolean locksInput() {
        return active && elapsedSeconds() < Plot5Timeline.RESTORE;
    }

    public static double elapsedSeconds() {
        return active ? (CutsceneClock.nowNanos() - startNanos) / 1.0E9 : 0.0;
    }

    private static void releaseCamera() {
        if (MC.player != null && MC.getCameraEntity() != MC.player) {
            MC.setCameraEntity(MC.player);
        }
    }

    // ==================== 参考点捕获 + 14 镜分镜 ====================

    private static void captureRefs() {
        Vec3 f0 = new Vec3(-Math.sin(entryYaw), 0, Math.cos(entryYaw));
        Vec3 p0 = (MC.player != null) ? MC.player.position() : Vec3.ZERO;
        playerRef = p0;
        Vec3 r0 = new Vec3(-f0.z, 0, f0.x);
        SHOTS = buildShots(playerRef, f0, r0);
    }

    @Nullable
    public static CutsceneSession.CameraPose cameraPose(double t) {
        if (SHOTS.isEmpty() || t >= Plot5Timeline.CAMERA_END) {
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
        double minY = playerRef.y + Plot5Timeline.CAMERA_MIN_LIFT;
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
     * 14 镜分镜（分镜表 §6.1）：空镜定调 → 濒死特写 → 主观视角（缓摇）→ 环境回放 →
     * 长叹近景 → 奥术秘境闪回 → 末地虚空 → 壁垒剪影仰拍 → 血色森林闪回 → 崩解 →
     * 核心熄灭 → 紫烟追随升镜 → 全景收束 → 渐黑。
     */
    private static List<Shot> buildShots(Vec3 P, Vec3 F, Vec3 R) {
        List<Shot> s = new ArrayList<>();
        // ① 0–8 渐显开场·空镜定调：污秽大陆、暗影之日渐暗（缓推）
        s.add(new Shot(0, 8,
                rel(P, F, R, -6, 5, 0), rel(P, F, R, 8, 1, 0),
                rel(P, F, R, -4, 5, 2), rel(P, F, R, 8, 1, 0)));
        // ② 8–15 特写情绪·濒死：悼亡者核心明灭（固定微推）
        s.add(new Shot(8, 7,
                rel(P, F, R, 2.5, 1.4, 0), rel(P, F, R, 4, 1.5, 0),
                rel(P, F, R, 3, 1.45, 0), rel(P, F, R, 4, 1.5, 0)));
        // ③ 15–29 主观视角·濒死代入：视线摇晃失焦（固定微摇 ±6° 近似为注视点左右缓移）
        s.add(new Shot(15, 14,
                rel(P, F, R, 1.8, 1.2, 0), rel(P, F, R, 6, 1.4, -1),
                rel(P, F, R, 1.8, 1.2, 0), rel(P, F, R, 6, 1.4, 1)));
        // ④ 29–36 焦点转换·环境回放：执念散去的环境回放（侧移）
        s.add(new Shot(29, 7,
                rel(P, F, R, 0, 2, -3), rel(P, F, R, 6, 1.8, 0),
                rel(P, F, R, 3, 2, -3), rel(P, F, R, 6, 1.8, 0)));
        // ⑤ 36–44 特写情绪·长叹：悼亡者半身（缓推）
        s.add(new Shot(36, 8,
                rel(P, F, R, 2.2, 1.5, 0.8), rel(P, F, R, 3.6, 1.6, 0),
                rel(P, F, R, 2.9, 1.55, 0.5), rel(P, F, R, 3.6, 1.6, 0)));
        // ⑥ 44–58 氛围空镜·魔法回响：奥术秘境闪回（侧移）
        s.add(new Shot(44, 14,
                rel(P, F, R, -3, 3, 0), rel(P, F, R, 7, 2, 0),
                rel(P, F, R, 0, 3, 2), rel(P, F, R, 7, 2, 0)));
        // ⑦ 58–72 氛围空镜·虚空之境：末地虚空闪回、紫黑星雾（缓拉）
        s.add(new Shot(58, 14,
                rel(P, F, R, 0, 4, -4), rel(P, F, R, 10, 3, 0),
                rel(P, F, R, -2, 4, -6), rel(P, F, R, 10, 3, 0)));
        // ⑧ 72–86 仰拍神圣·壁垒剪影：末地城尽头、虚空壁垒剪影（固定 + 仰）
        s.add(new Shot(72, 14,
                rel(P, F, R, 3, 0.95, 0), rel(P, F, R, 6, 8, 0),
                rel(P, F, R, 3, 0.95, 0), rel(P, F, R, 6, 8, 0)));
        // ⑨ 86–100 氛围空镜·血色森林：血雾森林闪回、暗红雾气（侧移）
        s.add(new Shot(86, 14,
                rel(P, F, R, -2, 2.5, 3), rel(P, F, R, 8, 2, 0),
                rel(P, F, R, 1, 2.5, 3), rel(P, F, R, 8, 2, 0)));
        // ⑩ 100–108 慢动作升格·崩解：悼亡者全面崩解、紫烟升腾（固定）
        s.add(new Shot(100, 8,
                rel(P, F, R, 3, 1.6, 0), rel(P, F, R, 3.4, 2.0, 0),
                rel(P, F, R, 3, 1.6, 0), rel(P, F, R, 3.4, 2.0, 0)));
        // ⑪ 108–115 特写情绪·核心熄灭：微光收敛（固定微推）
        s.add(new Shot(108, 7,
                rel(P, F, R, 2.6, 1.5, 0), rel(P, F, R, 3, 1.5, 0),
                rel(P, F, R, 2.85, 1.5, 0), rel(P, F, R, 3, 1.5, 0)));
        // ⑫ 115–124 推轨跟拍·紫烟追随：紫烟飘散、主观追随（升镜）
        s.add(new Shot(115, 9,
                rel(P, F, R, 2, 1.4, 0), rel(P, F, R, 6, 2, 0),
                rel(P, F, R, 2, 4, 0), rel(P, F, R, 6, 2, 0)));
        // ⑬ 124–128 俯拍众生·全局收束：污秽大陆全景、紫烟飘散（升 + 后拉）
        s.add(new Shot(124, 4,
                rel(P, F, R, -4, 6, 0), rel(P, F, R, 8, 1, 0),
                rel(P, F, R, -2, 9, 0), rel(P, F, R, 8, 1, 0)));
        return s;
    }
}
