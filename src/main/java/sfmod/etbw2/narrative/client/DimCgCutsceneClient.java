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
import sfmod.etbw2.narrative.cutscene.DimCgLines;
import sfmod.etbw2.narrative.cutscene.DimCgSpecs;
import sfmod.etbw2.narrative.network.CutsceneClientFinishedPacket;
import sfmod.etbw2.narrative.network.CutsceneSkipPacket;
import sfmod.etbw2.narrative.network.DimCgStartPacket;
import sfmod.etbw2.narrative.network.NarrativePackets;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * 维度首入 CG 通用客户端演出驱动（{@code endcg} / {@code glowshroomcg} / {@code sculkcg} /
 * {@code arcanmiracg}，四场互斥共用一套框架）。
 *
 * <p>以 prologuecg 客户端为模板：多机位时间切换（段间硬切、段内 lerp 呼吸感）、
 * 收尾渐黑揭幕、长按空格跳过。四场均为纯环境展示——无台词、无角色演出，
 * 唯一的文字演出是<b>开头的维度标题卡</b>（2026-12-11 新规：与画面同步渐亮 →
 * 屏幕正中满显 3 秒 → 渐隐，无发光；之后运镜持续播到结束）。</p>
 *
 * <p>规格（分镜表文档 §〇）：A 类宽幕（21:9 letterbox 开）；不压制原版音乐
 * （维度环境曲自然延续）；CG 期间锁定玩家自主操作、结束恢复；每存档一次。</p>
 */
@OnlyIn(Dist.CLIENT)
public final class DimCgCutsceneClient {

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
            return DimCgCutsceneClient.elapsedSeconds();
        }

        @Override
        public boolean isHintVisible() {
            return DimCgCutsceneClient.hintVisible;
        }

        @Override
        public float hintAlpha() {
            return DimCgCutsceneClient.hintAlpha;
        }

        @Override
        public float holdProgress() {
            return DimCgCutsceneClient.holdProgress;
        }

        @Override
        public double restoreAt() {
            return spec != null ? spec.restore() : 0;
        }

        @Override
        public double fadeStartAt() {
            return spec != null ? spec.fadeStart() : 0;
        }

        @Override
        public double fullBlackAt() {
            return spec != null ? spec.fullBlack() : 0;
        }

        @Override
        public double endAt() {
            return spec != null ? spec.end() : 0;
        }

        @Override
        public double skipLockAt() {
            return spec != null ? spec.fadeStart() : 0;
        }

        @Override
        public CutsceneSession.CameraPose cameraPose(double t) {
            return DimCgCutsceneClient.cameraPose(t);
        }

        @Override
        public boolean isTestMode() {
            return testMode;
        }

        /** 维度环境曲自然延续：不压制原版 / 其它模组音乐（与 prologuecg/hydecg 同口径）。 */
        @Override
        public boolean suppressForeignMusic() {
            return false;
        }
    };

    private static volatile boolean active;
    private static boolean testMode;
    private static DimCgSpecs.Spec spec;
    private static long startNanos;
    private static int cameraEntityId = -1;
    private static float entryYaw;
    private static boolean cameraWarned;

    private static boolean dimCardTriggered;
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

    private DimCgCutsceneClient() {
    }

    // ==================== 开始 / 中止 ====================

    /** 正式演出开始（服务端首入触发）。 */
    public static void onStart(DimCgStartPacket packet) {
        begin(packet.cgId(), packet.cameraEntityId(), packet.entryYaw(), false);
        LOGGER.info("[{}] client cutscene started (camera={})", packet.cgId(), packet.cameraEntityId());
    }

    /** 测试模式开始（{@code /etbw2 play_cg <dim cg>}）：以当前坐标播放整套演出。 */
    public static void onTestStart(String cgId, int cameraEntityId, int suppressSeconds, float entryYaw) {
        begin(cgId, cameraEntityId, entryYaw, true);
        LOGGER.info("[{}][test] cutscene test started (camera={} yaw={})", cgId, cameraEntityId, entryYaw);
    }

    private static void begin(String cgId, int cameraId, float yaw, boolean test) {
        spec = DimCgSpecs.specOf(cgId);
        if (spec == null) {
            LOGGER.warn("[{}] unknown dim cg id — ignoring", cgId);
            return;
        }
        active = true;
        testMode = test;
        finished = false;
        restored = false;
        dimCardTriggered = false;
        cameraWarned = false;
        cameraEntityId = cameraId;
        entryYaw = yaw;
        startNanos = CutsceneClock.nowNanos();
        captureRefs();
        showHint();
        CutsceneSubtitleClient.registerAllStyles();
    }

    /** 服务端中止（玩家死亡/掉线等）：立即还原。 */
    public static void onAbort() {
        if (!active) {
            return;
        }
        LOGGER.info("[{}] client cutscene aborted", spec != null ? spec.cgId() : "?");
        teardown();
    }

    private static void teardown() {
        active = false;
        holding = false;
        holdProgress = 0;
        hintVisible = false;
        CutsceneSubtitleClient.terminateTypes(CutsceneSubtitleClient.TYPE_DIM_CARD);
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
        if (!active || spec == null) {
            return;
        }
        double t = elapsedSeconds();
        if (MC.player == null || !MC.player.isAlive() || MC.level == null) {
            onAbort();
            return;
        }

        // —— 相机跟随（服务端盔甲架锚点）——
        if (!restored && cameraEntityId >= 0) {
            Entity cam = MC.level.getEntity(cameraEntityId);
            if (cam != null && MC.getCameraEntity() != cam) {
                MC.setCameraEntity(cam);
            } else if (cam == null && !cameraWarned && t < spec.fadeStart()) {
                cameraWarned = true;
                LOGGER.warn("[{}] camera entity not found; staying on player camera", spec.cgId());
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

        // —— 维度标题卡（开头叠加：同步渐亮 → 正中满显 3 秒 → 渐隐）——
        if (!dimCardTriggered && t >= DimCgSpecs.DIM_CARD_START) {
            dimCardTriggered = true;
            triggerDimCard();
        }

        if (!restored && t >= spec.restore()) {
            restored = true;
            finished = true;   // 揭幕起点关闭跳过（渐亮/收黑边不属于剧情内部画面）
            releaseCamera();
            LOGGER.info("[{}] controls restored", spec.cgId());
        }

        if (t >= spec.end() + 2.0) {
            active = false;
            // 自然播完主动通知服务端回收运镜测试会话（v1.8.2 范式；正式会话由服务端墙钟自收）。
            NarrativePackets.INSTANCE.sendToServer(
                    new CutsceneClientFinishedPacket(spec.cgId()));
            LOGGER.info("[{}] client cutscene finished", spec.cgId());
        }
    }

    /** 触发维度标题卡（资源优先，缺资源走内嵌表）。 */
    private static void triggerDimCard() {
        if (!CutsceneSubtitleClient.isBackendAvailable()) {
            return;
        }
        try {
            CutsceneSubtitleClient.registerDimCardStyle(spec.card().color());
            SrtSubtitleLoader.trigger("cg_" + spec.cgId(), "dimcard",
                    CutsceneSubtitleClient.TYPE_DIM_CARD, () -> DimCgLines.cardTable(spec.card()));
        } catch (Throwable t) {
            LOGGER.warn("[{}] dim card trigger failed: {}", spec.cgId(), t.toString());
        }
    }

    // ==================== 跳过 ====================

    private static void handleSkipInput(double t) {
        if (finished || (!testMode && t >= spec.fadeStart()) || t < 0.5) {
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
        LOGGER.info("[{}] skip: restore transition {}", spec.cgId(), testMode ? "(test)" : "");
        holding = false;
        holdProgress = 0;
        hintVisible = false;
        finished = true;
        NarrativePackets.INSTANCE.sendToServer(new CutsceneSkipPacket());
        CutsceneSubtitleClient.terminateTypes(CutsceneSubtitleClient.TYPE_DIM_CARD);
        // 与正式模式统一退出过渡：跳到恢复起点（当帧全黑 → 渐亮 + 收黑边）。
        startNanos = CutsceneClock.nowNanos() - (long) (spec.restore() * 1.0E9);
    }

    // ==================== 状态查询 ====================

    public static boolean isActive() {
        return active;
    }

    public static boolean isTestMode() {
        return testMode;
    }

    public static boolean locksInput() {
        return active && spec != null && elapsedSeconds() < spec.restore();
    }

    public static double elapsedSeconds() {
        return active ? (CutsceneClock.nowNanos() - startNanos) / 1.0E9 : 0.0;
    }

    private static void releaseCamera() {
        if (MC.player != null && MC.getCameraEntity() != MC.player) {
            MC.setCameraEntity(MC.player);
        }
    }

    // ==================== 参考点捕获 + 多机位分镜 ====================

    private static void captureRefs() {
        Vec3 f0 = new Vec3(-Math.sin(entryYaw), 0, Math.cos(entryYaw));
        Vec3 p0 = (MC.player != null) ? MC.player.position() : Vec3.ZERO;
        playerRef = p0;
        Vec3 r0 = new Vec3(-f0.z, 0, f0.x);
        SHOTS = buildShots(playerRef, f0, r0);
    }

    @Nullable
    public static CutsceneSession.CameraPose cameraPose(double t) {
        if (spec == null || SHOTS.isEmpty() || t >= spec.cameraEnd()) {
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
        // 机位绝不入地：不低于玩家脚底 + CAMERA_MIN_LIFT（分镜表 §〇.1 约束）。
        double minY = playerRef.y + DimCgSpecs.CAMERA_MIN_LIFT;
        if (pos.y < minY) {
            pos = new Vec3(pos.x, minY, pos.z);
        }
        return new CutsceneSession.CameraPose(pos, look);
    }

    private record Shot(double at, double dur, Vec3 posA, Vec3 lookA, Vec3 posB, Vec3 lookB) {
    }

    /** rel(P,F,R, fx, fy, fz)：fx=前向偏移、fy=脚底高度、fz=右向偏移（与分镜表约定一致）。 */
    private static Vec3 rel(Vec3 base, Vec3 F, Vec3 R, double fx, double fy, double fz) {
        return base.add(F.scale(fx)).add(R.scale(fz)).add(0, fy, 0);
    }

    /** 按规格表构建分镜（段间硬切）。 */
    private static List<Shot> buildShots(Vec3 P, Vec3 F, Vec3 R) {
        List<Shot> s = new ArrayList<>();
        for (double[] row : spec.shots()) {
            double at = row[0], dur = row[1];
            Vec3 posA = rel(P, F, R, row[2], row[3], row[4]);
            Vec3 lookA = rel(P, F, R, row[5], row[6], row[7]);
            Vec3 posB = rel(P, F, R, row[8], row[9], row[10]);
            Vec3 lookB = rel(P, F, R, row[11], row[12], row[13]);
            s.add(new Shot(at, dur, posA, lookA, posB, lookB));
        }
        return s;
    }
}
