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
import sfmod.etbw2.narrative.cutscene.DoomStarLines;
import sfmod.etbw2.narrative.cutscene.DoomStarTimeline;
import sfmod.etbw2.narrative.network.CutsceneSkipPacket;
import sfmod.etbw2.narrative.network.DoomStarCutsceneStartPacket;
import sfmod.etbw2.narrative.network.NarrativePackets;
import sfmod.etbw2.narrative.network.CutsceneClientFinishedPacket;

import javax.annotation.Nullable;

/**
 * doomstarcg（厄星击杀过场 · 玩家叙事）客户端演出驱动：厄星被玩家击杀后触发，
 * 以收到 {@link DoomStarCutsceneStartPacket} 的时刻为 0 点，驱动确定性时间轴
 * （主题曲 + 三句玩家叙事台词 / 四段平滑分镜 / 跳过）。
 *
 * <p><b>四段分镜</b>（cmd cam 风格平滑推轨，全部以<b>玩家</b>为叙事主体，
 * {@code P} = 玩家、{@code F} = 玩家面朝水平向量、{@code K} = 厄星击杀点）：</p>
 * <ol>
 *   <li>0~8s　低角英雄 · 缓推仰视（击杀余韵）；</li>
 *   <li>8~16s　平滑环绕（约 137°，中段扫过厄星击杀点余烬）；</li>
 *   <li>16~24s　面部特写 · 缓推（玩家凝视）；</li>
 *   <li>24~30s　后拉升高 · 远眺收尾（望向下一处指引）。</li>
 * </ol>
 *
 * <p>段间 0.7s 交叉混合；任意机位与玩家水平距离 ≤ {@value DoomStarTimeline#CAMERA_MAX_DIST_PLAYER}
 * 格（{@link CutsceneCameraController} 统一钳制）。</p>
 *
 * <p>测试模式（{@code /etbw2 play_cg doomstarcg}）：以当前坐标前方虚拟击杀点播放，长按空格结束。</p>
 */
@OnlyIn(Dist.CLIENT)
public final class DoomStarCutsceneClient {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);
    private static final Minecraft MC = Minecraft.getInstance();

    /** 段间交叉混合时长（秒）。 */
    private static final double BLEND = 0.7;
    /** 分镜切换点（秒）。 */
    private static final double[] SHOT_BOUNDS = {8.0, 16.0, 24.0};

    /** 会话视图（供覆盖层 / 输入锁 / 镜头控制器查询）。 */
    public static final CutsceneSession SESSION = new CutsceneSession() {
        @Override
        public boolean isActive() {
            return active;
        }

        @Override
        public double elapsedSeconds() {
            return DoomStarCutsceneClient.elapsedSeconds();
        }

        @Override
        public boolean isHintVisible() {
            return DoomStarCutsceneClient.hintVisible;
        }

        @Override
        public float hintAlpha() {
            return DoomStarCutsceneClient.hintAlpha;
        }

        @Override
        public float holdProgress() {
            return DoomStarCutsceneClient.holdProgress;
        }

        @Override
        public double restoreAt() {
            return DoomStarTimeline.RESTORE;
        }

        @Override
        public double fadeStartAt() {
            return DoomStarTimeline.FADE_START;
        }

        @Override
        public double fullBlackAt() {
            return DoomStarTimeline.TITLE;
        }

        @Override
        public double endAt() {
            return DoomStarTimeline.TITLE_END;
        }

        @Override
        public double skipLockAt() {
            return DoomStarTimeline.SKIP_LOCK;
        }

        @Override
        public CutsceneSession.CameraPose cameraPose(double t) {
            return DoomStarCutsceneClient.cameraPose(t);
        }

        @Override
        public boolean isTestMode() {
            return testMode;
        }

        @Override
        public boolean suppressForeignMusic() {
            // 厄星击杀过场刻意不改 BGM：不播放自定义主题曲，原版维度曲自然延续。
            // 因此不参与全模组 BGM 压制，避免把本该保留的维度环境曲一并掐掉。
            return false;
        }
    };

    private static volatile boolean active;
    private static boolean testMode;
    private static long startNanos;
    private static int cameraEntityId = -1;
    /** 厄星击杀点（服务端给出发死亡坐标；测试模式为玩家前方虚拟点）。 */
    private static Vec3 killAnchor = Vec3.ZERO;
    private static boolean cameraWarned;

    private static boolean restored;
    private static boolean finished;

    // ---- 跳过提示 / 长按（真实时间驱动，带渐隐）----
    private static boolean hintVisible;
    private static long hintShownAtMillis;   // 当前提示显形起点（5s 后渐隐）
    private static float hintAlpha;          // 当前透明度 0~1，逐帧 lerp 实现渐入/渐隐
    private static boolean holding;
    private static long holdStartMillis;
    private static float holdProgress;

    private DoomStarCutsceneClient() {
    }

    // ==================== 开始 / 中止 ====================

    public static void onStart(DoomStarCutsceneStartPacket packet) {
        active = true;
        testMode = false;
        finished = false;
        restored = false;
        cameraEntityId = packet.cameraEntityId();
        killAnchor = new Vec3(packet.focusX(), packet.focusY(), packet.focusZ());
        startNanos = CutsceneClock.nowNanos();

        showHint();

        // 厄星击杀过场不更改 BGM：不压制原版维度 BGM，也不播放任何自定义主题曲，
        // 原版维度 BGM 在 CG 中自然延续（击杀后直接恢复原版氛围）。
        try {
            CutsceneSubtitleClient.registerAllStyles();
            if (CutsceneSubtitleClient.isBackendAvailable()) {
                CutsceneSubtitleClient.terminateOwned();   // 清场：避免上一场残留/重复触发叠加
                SrtSubtitleLoader.trigger("cg_doomstar", "dialogue", CutsceneSubtitleClient.TYPE_DIALOGUE_PLAYER, DoomStarLines::dialogueTable);
            } else {
                LOGGER.warn("[doomstarcg] cinematic_subtitles missing — cutscene subtitles unavailable");
            }
        } catch (Throwable t) {
            LOGGER.warn("[doomstarcg] subtitle trigger failed: {}", t.toString());
        }

        LOGGER.info("[doomstarcg] client kill-cutscene started (camera={} killAt={})",
                cameraEntityId, killAnchor);
    }

    /**
     * 测试模式开始（{@code /etbw2 play_cg doomstarcg}）：以当前坐标前方虚拟击杀点播放整套演出。
     * 服务端同样生成相机盔甲架（与正式触发一致），仅不写存档标记、不触发实体事件。
     */
    public static void onTestStart(int cameraEntityId, int suppressSeconds, float entryYaw) {
        active = true;
        testMode = true;
        finished = false;
        restored = false;
        DoomStarCutsceneClient.cameraEntityId = cameraEntityId;
        startNanos = CutsceneClock.nowNanos();

        showHint();   // 测试模式同样遵循：初始 5 秒显示 → 渐隐；按住空格锁定常显，松开渐隐

        // 厄星击杀过场不更改 BGM（见 onStart 注释）
        try {
            CutsceneSubtitleClient.registerAllStyles();
            if (CutsceneSubtitleClient.isBackendAvailable()) {
                CutsceneSubtitleClient.terminateOwned();   // 清场：避免上一场残留/重复触发叠加
                SrtSubtitleLoader.trigger("cg_doomstar", "dialogue", CutsceneSubtitleClient.TYPE_DIALOGUE_PLAYER, DoomStarLines::dialogueTable);
            }
        } catch (Throwable t) {
            LOGGER.warn("[doomstarcg][test] subtitle trigger failed: {}", t.toString());
        }
        LOGGER.info("[doomstarcg][test] kill-cutscene test started (camera={} yaw={})", cameraEntityId, entryYaw);
    }

    /** 服务端中止（玩家死亡/掉线等）：立即还原。 */
    public static void onAbort() {
        if (!active) {
            return;
        }
        LOGGER.info("[doomstarcg] client cutscene aborted by server");
        teardown();
    }

    private static void teardown() {
        active = false;
        holding = false;
        holdProgress = 0;
        hintVisible = false;
        CutsceneSubtitleClient.terminateTypes(
                CutsceneSubtitleClient.TYPE_DIALOGUE_PLAYER);
        releaseCamera();
    }

    /** 显形提示：重置显形起点并从透明开始渐入（5 秒后渐隐；按住空格期间锁定常显，松开后渐隐）。 */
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
            } else if (cam == null && !cameraWarned && t < DoomStarTimeline.FADE_START) {
                cameraWarned = true;
                LOGGER.warn("[doomstarcg] camera entity not found; staying on player camera");
            }
        }

        // —— 提示可见性（按住空格期间锁定常显，松开后才渐隐；未交互则初始 5 秒后渐隐）——
        if (holding) {
            hintVisible = true;   // 按住期间提示锁定不消，保证长按进度条始终可见
        } else if (hintVisible
                && CutsceneClock.nowMillis() - hintShownAtMillis > DoomStarTimeline.HINT_VISIBLE_SECONDS * 1000L) {
            hintVisible = false;
        }
        // 透明度 lerp（渐入 / 渐隐）
        float alphaTarget = hintVisible ? 1.0F : 0.0F;
        hintAlpha += (alphaTarget - hintAlpha) * 0.2F;
        if (Math.abs(alphaTarget - hintAlpha) < 1.0E-3F) {
            hintAlpha = alphaTarget;
        }

        // —— 长按空格跳过（渐黑后失效）——
        handleSkipInput(t);

        // —— 「恢复操作」节点：交还玩家视角 ——
        if (!restored && t >= DoomStarTimeline.RESTORE) {
            restored = true;
            finished = true;   // v1.8.7：自然结束同样在转场起点关闭跳过（渐亮/收黑边不属于剧情内部画面）
            releaseCamera();
            LOGGER.info("[doomstarcg] controls restored");
        }

        // —— 演出结束 ——
        if (t >= DoomStarTimeline.TITLE_END + 2.0) {
            CutsceneSubtitleClient.endSuppression();  // 2.2.7：结束即清压制余量，外部 BGM 恢复
            active = false;
            // v1.8.2：自然播完主动通知服务端回收运镜测试会话，
            // 避免「画面已恢复但仍判定演出进行中、新 CG 触发不了」的残留。
            NarrativePackets.INSTANCE.sendToServer(
                    new CutsceneClientFinishedPacket(Etbw2Narrative.CG_DOOMSTAR));
            LOGGER.info("[doomstarcg] client cutscene finished");
        }
    }

    // ==================== 跳过 ====================

    private static void handleSkipInput(double t) {
        if (finished || (!testMode && t >= DoomStarTimeline.SKIP_LOCK) || t < 0.5) {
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
                showHint();   // 重新显形（按住期间锁定常显）
            }
        }
        if (!down && holding) {
            holding = false;
            hintVisible = false;   // 松开后立即开始渐隐（提示隐藏）
        }
        holdProgress = holding
                ? (float) Math.min(1.0, (now - holdStartMillis) / (CgSharedParams.SKIP_HOLD_SECONDS * 1000))
                : 0.0F;
        if (holdProgress >= 1.0F) {
            doSkip();
        }
    }

    private static void doSkip() {
        LOGGER.info("[doomstarcg] skip: {}", testMode ? "restore transition (test)" : "restore transition");
        holding = false;
        holdProgress = 0;
        hintVisible = false;
        finished = true;   // v1.8.7：跳过触发瞬间立即禁用（渐亮转场期间不再响应空格）
        NarrativePackets.INSTANCE.sendToServer(new CutsceneSkipPacket());
        CutsceneSubtitleClient.terminateTypes(CutsceneSubtitleClient.TYPE_DIALOGUE_PLAYER);
        // 2.2.7：全模式统一退出过渡 —— 测试模式跳过不再瞬间 teardown（那样 active=false、
        // 覆盖层会话消失，「瞬黑→渐亮→收黑边」根本没机会渲染）。改为与正式模式一致地
        // 跳到 SKIP_TARGET(=RESTORE，渐亮起点)：覆盖层当帧全黑 → 1s 渐亮 + 同步收黑边，
        // RESTORE 门控同时移除相机锚点 / 切回玩家视角 / 恢复 UI 与自主操作。
        // finished=true 立即禁用长按空格跳过（按住中也会被中断）并让提示渐隐。
        // 服务端仍由 CutsceneSkipPacket 当帧回收会话、还原世界（时间 / 暗影之日）。
        CutsceneSubtitleClient.endSuppression();  // 2.2.7：跳过即清压制余量，外部 BGM 恢复
        startNanos = CutsceneClock.nowNanos() - (long) (DoomStarTimeline.SKIP_TARGET * 1.0E9);
    }

    // ==================== 状态查询 ====================

    public static boolean isActive() {
        return active;
    }

    public static boolean isTestMode() {
        return testMode;
    }

    public static boolean locksInput() {
        return active && elapsedSeconds() < DoomStarTimeline.RESTORE;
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

    /** 交还玩家第一人称相机。 */
    private static void releaseCamera() {
        if (MC.player != null && MC.getCameraEntity() != MC.player) {
            MC.setCameraEntity(MC.player);
        }
    }

    // ==================== 电影机位（玩家叙事 · 四段分镜） ====================

    /** 当前时间轴对应的机位。返回 null = 不干预相机（恢复操作后交还玩家视角）。 */
    @Nullable
    public static CutsceneSession.CameraPose cameraPose(double t) {
        if (t >= DoomStarTimeline.RESTORE) {
            return null;
        }
        LocalPlayer player = MC.player;
        if (player == null || MC.level == null) {
            return null;
        }
        Vec3 P = player.position();

        // 玩家面朝水平向量（演出期间输入锁定，方向稳定）
        Vec3 look = player.getLookAngle();
        Vec3 F = new Vec3(look.x, 0, look.z);
        if (F.lengthSqr() < 1.0E-4) {
            F = new Vec3(1, 0, 0);
        }
        F = F.normalize();
        Vec3 perp = new Vec3(-F.z, 0, F.x);

        // 击杀点方向（K≈P 时回退为面朝方向）
        Vec3 toK = new Vec3(killAnchor.x - P.x, 0, killAnchor.z - P.z);
        if (toK.lengthSqr() < 1.0E-4) {
            toK = F;
        }
        toK = toK.normalize();

        CutsceneSession.CameraPose pose = shotAt(t, P, F, perp, toK);
        if (pose == null) {
            return null;
        }

        // 段间交叉混合（与相邻段平滑过渡，避免跳切）
        for (double b : SHOT_BOUNDS) {
            if (t > b - BLEND && t < b + BLEND) {
                CutsceneSession.CameraPose before = shotAt(Math.min(t, b - 1.0E-4), P, F, perp, toK);
                CutsceneSession.CameraPose after = shotAt(Math.max(t, b + 1.0E-4), P, F, perp, toK);
                if (before != null && after != null) {
                    double w = smooth((t - (b - BLEND)) / (2 * BLEND));
                    pose = blend(before, after, w);
                }
            }
        }

        // 约束：与玩家水平距离 ≤ 14 格（玩家叙事近景运镜）
        Vec3 pos = pose.pos();
        Vec3 delta = pos.subtract(P);
        double d = delta.horizontalDistance();
        if (d > DoomStarTimeline.CAMERA_MAX_DIST_PLAYER) {
            pos = P.add(delta.scale(DoomStarTimeline.CAMERA_MAX_DIST_PLAYER / d));
        }
        return new CutsceneSession.CameraPose(pos, pose.look());
    }

    /** 四段机位表（时间 → 机位）。 */
    @Nullable
    private static CutsceneSession.CameraPose shotAt(double t, Vec3 P, Vec3 F, Vec3 perp, Vec3 toK) {
        Vec3 pos;
        Vec3 look;

        if (t < 8.0) { // ① 低角英雄 · 缓推仰视
            double p = t / 8.0;
            pos = P.add(F.scale(4.2 - p * 1.0)).add(perp.scale(0.9)).add(0, 0.7 + p * 0.15, 0);
            look = P.add(0, 1.65, 0);
        } else if (t < 16.0) { // ② 平滑环绕（中段扫过击杀点）
            double p = (t - 8.0) / 8.0;
            // 击杀点方向在 (F, perp) 基下的方位角；环绕中点（p=0.5）对准该方向
            double thetaK = Math.atan2(toK.dot(perp), toK.dot(F));
            double theta = thetaK - 1.2 + p * 2.4;
            Vec3 camDir = new Vec3(
                    F.x * Math.cos(theta) + perp.x * Math.sin(theta),
                    0,
                    F.z * Math.cos(theta) + perp.z * Math.sin(theta));
            pos = P.subtract(camDir.scale(5.2)).add(0, 1.7 + Math.sin(p * Math.PI) * 0.9, 0);
            look = P.add(0, 1.5, 0);
        } else if (t < 24.0) { // ③ 面部特写 · 缓推
            double p = (t - 16.0) / 8.0;
            pos = P.add(F.scale(2.7 - p * 0.5)).add(perp.scale(0.45)).add(0, 1.72, 0);
            look = P.add(0, 1.68, 0);
        } else { // ④ 后拉升高 · 远眺收尾
            double p = (t - 24.0) / 6.0;
            pos = P.subtract(F.scale(3.2 + p * 4.6)).subtract(perp.scale(0.8 - p * 1.6)).add(0, 2.1 + p * 2.8, 0);
            look = P.add(F.scale(5.0 + p * 8.0)).add(0, 2.0 + p * 1.6, 0);
        }

        return new CutsceneSession.CameraPose(pos, look);
    }

    private static CutsceneSession.CameraPose blend(CutsceneSession.CameraPose a, CutsceneSession.CameraPose b, double w) {
        w = Math.min(1.0, Math.max(0.0, w));
        Vec3 pos = a.pos().lerp(b.pos(), w);
        Vec3 look = a.look().lerp(b.look(), w);
        return new CutsceneSession.CameraPose(pos, look);
    }

    private static double smooth(double p) {
        p = Math.min(1, Math.max(0, p));
        return p * p * (3 - 2 * p);
    }
}
