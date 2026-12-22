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
import sfmod.etbw2.narrative.cutscene.PrologueLines;
import sfmod.etbw2.narrative.cutscene.PrologueTimeline;
import sfmod.etbw2.narrative.network.CutsceneClientFinishedPacket;
import sfmod.etbw2.narrative.network.CutsceneSkipPacket;
import sfmod.etbw2.narrative.network.NarrativePackets;
import sfmod.etbw2.narrative.network.PrologueCutsceneStartPacket;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * prologuecg（序章 · 最后一缕阳光 / The Latest Sunlight）客户端演出驱动。
 *
 * <p>由玩家<b>首次进入天境维度（{@code aether:the_aether}）</b>触发，每存档只播一次。
 * 纯运镜无台词：以天境维度实景为舞台（穿门第一眼 → 缓升环绕 → 低掠云海 → 仰视逆光 →
 * 后拉全景五段硬切），结尾渐黑揭幕、序章标题卡浮于全景之上。无自带 BGM——
 * {@link #SESSION} 覆写 {@code suppressForeignMusic() = false}，天境维度环境曲自然延续。</p>
 *
 * <p>机位为「多机位时间切换」：预置 {@link Shot} 列表，开场以玩家入场点为锚点
 * （{@code P = 玩家眼位}、{@code F = 入场水平朝向}、{@code R = 右向}）构建五段分镜，
 * {@link #cameraPose} 按时间轴选段、段间硬切，段内 lerp 作呼吸感；
 * {@code t >= CAMERA_END} 返回 null 后由 {@code CutsceneCameraFrozen} 沿用末机位，
 * 渐黑稳定发生在电影机位上。</p>
 *
 * <p>测试模式（{@code /etbw2 play_cg prologuecg}）：以当前坐标播放整套演出，
 * 长按空格结束。</p>
 */
@OnlyIn(Dist.CLIENT)
public final class PrologueCutsceneClient {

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
            return PrologueCutsceneClient.elapsedSeconds();
        }

        @Override
        public boolean isHintVisible() {
            return PrologueCutsceneClient.hintVisible;
        }

        @Override
        public float hintAlpha() {
            return PrologueCutsceneClient.hintAlpha;
        }

        @Override
        public float holdProgress() {
            return PrologueCutsceneClient.holdProgress;
        }

        @Override
        public double restoreAt() {
            return PrologueTimeline.RESTORE;
        }

        @Override
        public double fadeStartAt() {
            return PrologueTimeline.FADE_START;
        }

        @Override
        public double fullBlackAt() {
            return PrologueTimeline.TITLE;
        }

        @Override
        public double endAt() {
            return PrologueTimeline.TITLE_END;
        }

        @Override
        public double skipLockAt() {
            return PrologueTimeline.SKIP_LOCK;
        }

        @Override
        public CutsceneSession.CameraPose cameraPose(double t) {
            return PrologueCutsceneClient.cameraPose(t);
        }

        @Override
        public boolean isTestMode() {
            return testMode;
        }

        /**
         * 序章 CG 无自带 BGM：不压制其它模组 / 原版音乐，天境维度环境曲自然延续
         * （与 hydecg 同口径）。{@code musicSuppressSeconds} 配置默认 0，双保险。
         */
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

    private PrologueCutsceneClient() {
    }

    // ==================== 开始 / 中止 ====================

    public static void onStart(PrologueCutsceneStartPacket packet) {
        active = true;
        testMode = false;
        finished = false;
        restored = false;
        titleChTriggered = false;
        titleNameTriggered = false;
        cameraEntityId = packet.cameraEntityId();
        entryYaw = packet.entryYaw();
        startNanos = CutsceneClock.nowNanos();
        captureRefs();
        showHint();
        CutsceneSubtitleClient.beginSuppression(packet.suppressSeconds());
        CutsceneSubtitleClient.registerAllStyles();
        LOGGER.info("[prologuecg] client cutscene started (camera={})", cameraEntityId);
    }

    /** 测试模式开始（{@code /etbw2 play_cg prologuecg}）：以当前坐标播放整套演出。 */
    public static void onTestStart(int cameraEntityId, int suppressSeconds, float entryYaw) {
        active = true;
        testMode = true;
        finished = false;
        restored = false;
        titleChTriggered = false;
        titleNameTriggered = false;
        PrologueCutsceneClient.cameraEntityId = cameraEntityId;
        PrologueCutsceneClient.entryYaw = entryYaw;
        startNanos = CutsceneClock.nowNanos();
        captureRefs();
        showHint();
        CutsceneSubtitleClient.beginSuppression(suppressSeconds);
        CutsceneSubtitleClient.registerAllStyles();
        LOGGER.info("[prologuecg][test] cutscene test started (camera={} yaw={})", cameraEntityId, entryYaw);
    }

    /** 服务端中止（玩家死亡/掉线等）：立即还原。 */
    public static void onAbort() {
        if (!active) {
            return;
        }
        LOGGER.info("[prologuecg] client cutscene aborted by server");
        teardown();
    }

    private static void teardown() {
        active = false;
        holding = false;
        holdProgress = 0;
        hintVisible = false;
        CutsceneSubtitleClient.terminateTypes(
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

        if (!restored && cameraEntityId >= 0) {
            Entity cam = MC.level.getEntity(cameraEntityId);
            if (cam != null && MC.getCameraEntity() != cam) {
                MC.setCameraEntity(cam);
            } else if (cam == null && !cameraWarned && t < PrologueTimeline.FADE_START) {
                cameraWarned = true;
                LOGGER.warn("[prologuecg] camera entity not found; staying on player camera");
            }
        }

        if (holding) {
            hintVisible = true;
        } else if (hintVisible
                && CutsceneClock.nowMillis() - hintShownAtMillis > PrologueTimeline.HINT_VISIBLE_SECONDS * 1000L) {
            hintVisible = false;
        }
        float alphaTarget = hintVisible ? 1.0F : 0.0F;
        hintAlpha += (alphaTarget - hintAlpha) * 0.2F;
        if (Math.abs(alphaTarget - hintAlpha) < 1.0E-3F) {
            hintAlpha = alphaTarget;
        }

        handleSkipInput(t);

        // —— 结尾标题（两段独立实例：金色主标题 / 白色章节名，各自按语言取轨）——
        if (!titleChTriggered && t >= PrologueTimeline.TITLE_CH) {
            titleChTriggered = true;
            triggerTitle(PrologueLines.titleChapterTable(), CutsceneSubtitleClient.TYPE_TITLE_MAIN);
        }
        if (!titleNameTriggered && t >= PrologueTimeline.TITLE_NAME) {
            titleNameTriggered = true;
            triggerTitle(PrologueLines.titleNameTable(), CutsceneSubtitleClient.TYPE_TITLE_NAME);
        }

        if (!restored && t >= PrologueTimeline.RESTORE) {
            restored = true;
            finished = true;   // 自然结束同样在揭幕起点关闭跳过（渐亮/收黑边不属于剧情内部画面）
            releaseCamera();
            LOGGER.info("[prologuecg] controls restored");
        }

        if (t >= PrologueTimeline.TITLE_END + 2.0) {
            CutsceneSubtitleClient.endSuppression();
            active = false;
            // 自然播完主动通知服务端回收运镜测试会话（v1.8.2 范式）。
            NarrativePackets.INSTANCE.sendToServer(
                    new CutsceneClientFinishedPacket(Etbw2Narrative.CG_PROLOGUE));
            LOGGER.info("[prologuecg] client cutscene finished");
        }
    }

    private static void triggerTitle(sfmod.cinematic_subtitles.subtitle.SubtitleTable table, String type) {
        if (!CutsceneSubtitleClient.isBackendAvailable()) {
            return;
        }
        try {
            CutsceneSubtitleClient.registerAllStyles();
            // 标题样式 IMMEDIATE_CLEAR + 后端 trigger 原子替换（与 forestcg/plot3cg 同口径，无残影）。
            String style = CutsceneSubtitleClient.TYPE_TITLE_MAIN.equals(type)
                    ? "title_chapter" : "title_name";
            SrtSubtitleLoader.trigger("cg_prologue", style, type, () -> table);
        } catch (Throwable t) {
            LOGGER.warn("[prologuecg] title trigger failed: {}", t.toString());
        }
    }

    // ==================== 跳过 ====================

    private static void handleSkipInput(double t) {
        if (finished || (!testMode && t >= PrologueTimeline.SKIP_LOCK) || t < 0.5) {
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
        LOGGER.info("[prologuecg] skip: {}", testMode ? "restore transition (test)" : "restore transition");
        holding = false;
        holdProgress = 0;
        hintVisible = false;
        finished = true;   // 跳过触发瞬间立即禁用（揭幕转场期间不再响应空格）
        NarrativePackets.INSTANCE.sendToServer(new CutsceneSkipPacket());
        // 与正式模式统一退出过渡：跳到 SKIP_TARGET（全黑窗口内），覆盖层当帧全黑 →
        // RESTORE 揭幕渐亮 + 收黑边，标题卡照常在 TITLE_CH/TITLE_NAME 浮现。
        startNanos = CutsceneClock.nowNanos() - (long) (PrologueTimeline.SKIP_TARGET * 1.0E9);
    }

    // ==================== 状态查询 ====================

    public static boolean isActive() {
        return active;
    }

    public static boolean isTestMode() {
        return testMode;
    }

    public static boolean locksInput() {
        return active && elapsedSeconds() < PrologueTimeline.RESTORE;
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

    // ==================== 参考点捕获 + 多机位分镜 ====================

    private static void captureRefs() {
        Vec3 f0 = new Vec3(-Math.sin(entryYaw), 0, Math.cos(entryYaw));
        Vec3 p0 = (MC.player != null) ? MC.player.getEyePosition() : Vec3.ZERO;
        playerRef = p0;
        Vec3 r0 = new Vec3(-f0.z, 0, f0.x);
        SHOTS = buildPrologueShots(playerRef, f0, r0);
    }

    @Nullable
    public static CutsceneSession.CameraPose cameraPose(double t) {
        if (SHOTS.isEmpty() || t >= PrologueTimeline.CAMERA_END) {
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

    private static Vec3 rel(Vec3 base, Vec3 F, Vec3 R, double rx, double ry, double rf) {
        return base.add(R.scale(rx)).add(0, ry, 0).add(F.scale(rf));
    }

    /**
     * 构建 prologuecg 五段分镜（与预览器演示版逐秒对应；坐标为相对锚点的
     * {@code (右向 rx, 眼位上抬 ry, 前向 rf)} 偏移，锚点 = 玩家入场眼位）：
     *
     * <ol>
     *   <li>0–6s ① 渐亮 · 穿门第一眼：身后偏右低机位，仰望前方天空（仰望落日光方向）；</li>
     *   <li>6–12s ② 缓升环绕 · 以入场点为轴环绕 86° 缓升，视线锁定前上方；</li>
     *   <li>12–18s ③ 低掠云海：左后低机位向前上方推进，掠向浮岛群；</li>
     *   <li>18–24s ④ 仰视逆光：右前低机位定点，仰角上摇「最后一缕阳光」点题；</li>
     *   <li>24–26.5s ⑤ 后拉升高全景：升高后拉，广角收束天境全貌。</li>
     * </ol>
     * 段间硬切，段内 lerp 作呼吸感；26.5s 后 cameraPose 返回 null，末机位冻结至揭幕。
     */
    private static List<Shot> buildPrologueShots(Vec3 P, Vec3 F, Vec3 R) {
        List<Shot> s = new ArrayList<>();
        // ① 穿门第一眼（0–6s）
        s.add(new Shot(0, 6,
                rel(P, F, R, 1.1, 0.10, -4.6), rel(P, F, R, 2.0, 2.85, 10.0),
                rel(P, F, R, 1.7, 0.35, -5.7), rel(P, F, R, 3.5, 5.05, 18.0)));
        // ② 缓升环绕（6–12s）：绕入场点 86°，半径 8.5
        double a0 = -0.7, a1 = 0.8;
        s.add(new Shot(6, 6,
                orbit(P, a0, 0.65), rel(P, F, R, 3.0, 1.75, 5.0),
                orbit(P, a1, 2.25), rel(P, F, R, 3.0, 1.75, 5.0)));
        // ③ 低掠云海（12–18s）
        s.add(new Shot(12, 6,
                rel(P, F, R, -9.0, -0.45, -8.0), rel(P, F, R, 12.0, 3.35, 18.0),
                rel(P, F, R, -3.0, 1.55, 12.0), rel(P, F, R, 10.0, 5.35, 26.0)));
        // ④ 仰视逆光（18–24s）
        s.add(new Shot(18, 6,
                rel(P, F, R, 7.2, -0.35, 1.5), rel(P, F, R, 11.0, 7.85, 7.0),
                rel(P, F, R, 7.2, -0.35, 1.5), rel(P, F, R, 14.0, 6.85, 22.0)));
        // ⑤ 后拉升高全景（24–26.5s）
        s.add(new Shot(24, 2.5,
                rel(P, F, R, 7.0, 1.55, -5.0), rel(P, F, R, 12.0, 4.35, 16.0),
                rel(P, F, R, 2.5, 5.15, -11.0), rel(P, F, R, 11.0, 5.35, 22.0)));
        return s;
    }

    /** 环绕机位：以入场点为轴，{@code a}（弧度）为水平角、{@code lift} 为眼位上抬。 */
    private static Vec3 orbit(Vec3 P, double a, double lift) {
        return P.add(Math.cos(a) * 8.5, lift, Math.sin(a) * 8.5);
    }
}
