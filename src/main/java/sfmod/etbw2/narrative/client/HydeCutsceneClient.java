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
import sfmod.etbw2.narrative.cutscene.HydeLines;
import sfmod.etbw2.narrative.cutscene.HydeTimeline;
import sfmod.etbw2.narrative.network.CutsceneSkipPacket;
import sfmod.etbw2.narrative.network.NarrativePackets;
import sfmod.etbw2.narrative.network.CutsceneClientFinishedPacket;
import sfmod.etbw2.narrative.network.HydeCutsceneStartPacket;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * hydecg（海德对话 CG）客户端演出驱动：以收到 {@link HydeCutsceneStartPacket} 的时刻为 0 点，
 * 驱动确定性时间轴（三轨字幕 / 7 机位分镜硬切 / 跳过）。
 *
 * <p>本段为「第一缕正常的光」——无标题卡、无 BGM（不压制原版音乐）、无 glitch；
 * 运镜以玩家与海德两点为锚做正反打特写（暖色平静，克制推进）。测试模式
 * （{@code /etbw2 play_cg hydecg}）以玩家面朝前方 3.5 格为虚拟海德位播放整套演出。</p>
 */
@OnlyIn(Dist.CLIENT)
public final class HydeCutsceneClient {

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
            return HydeCutsceneClient.elapsedSeconds();
        }

        @Override
        public boolean isHintVisible() {
            return HydeCutsceneClient.hintVisible;
        }

        @Override
        public float hintAlpha() {
            return HydeCutsceneClient.hintAlpha;
        }

        @Override
        public float holdProgress() {
            return HydeCutsceneClient.holdProgress;
        }

        @Override
        public double restoreAt() {
            return HydeTimeline.RESTORE;
        }

        @Override
        public double fadeStartAt() {
            return HydeTimeline.FADE_START;
        }

        @Override
        public double fullBlackAt() {
            return HydeTimeline.TITLE;
        }

        @Override
        public double endAt() {
            return HydeTimeline.TOTAL;
        }

        @Override
        public double skipLockAt() {
            return HydeTimeline.SKIP_LOCK;
        }

        @Override
        public CutsceneSession.CameraPose cameraPose(double t) {
            return HydeCutsceneClient.cameraPose(t);
        }

        @Override
        public boolean isTestMode() {
            return testMode;
        }

        @Override
        public boolean suppressForeignMusic() {
            // hydecg 刻意不配主题曲、让维度环境曲自然延续（HYDE_MUSIC_SUPPRESS_SECONDS=0），
            // 因此不参与全模组 BGM 压制，避免把本就该放的维度曲一并掐掉。
            return false;
        }
    };

    private static volatile boolean active;
    private static boolean testMode;
    private static long startNanos;
    private static int cameraEntityId = -1;
    private static float entryYaw;
    private static boolean cameraWarned;

    private static boolean restored;
    private static boolean finished;

    private static Vec3 playerRef = Vec3.ZERO;
    private static Vec3 npcRef = Vec3.ZERO;
    private static List<Shot> SHOTS = List.of();

    private static boolean hintVisible;
    private static long hintShownAtMillis;
    private static float hintAlpha;
    private static boolean holding;
    private static long holdStartMillis;
    private static float holdProgress;

    private HydeCutsceneClient() {
    }

    // ==================== 开始 / 中止 ====================

    public static void onStart(HydeCutsceneStartPacket packet) {
        active = true;
        testMode = false;
        finished = false;
        restored = false;
        cameraEntityId = packet.cameraEntityId();
        entryYaw = packet.entryYaw();
        startNanos = CutsceneClock.nowNanos();
        captureRefs(packet.npcX(), packet.npcY(), packet.npcZ());
        showHint();
        CutsceneSubtitleClient.beginSuppression(packet.suppressSeconds());
        triggerDialogue();
        LOGGER.info("[hydecg] client cutscene started (camera={})", cameraEntityId);
    }

    /** 测试模式开始（{@code /etbw2 play_cg hydecg}）：以玩家面朝前方 3.5 格为虚拟海德位。 */
    public static void onTestStart(int cameraEntityId, int suppressSeconds, float entryYaw) {
        active = true;
        testMode = true;
        finished = false;
        restored = false;
        HydeCutsceneClient.cameraEntityId = cameraEntityId;
        HydeCutsceneClient.entryYaw = entryYaw;
        startNanos = CutsceneClock.nowNanos();
        Vec3 p = (MC.player != null) ? MC.player.position() : Vec3.ZERO;
        Vec3 f = new Vec3(-Math.sin(entryYaw), 0, Math.cos(entryYaw));
        Vec3 npc = p.add(f.scale(3.5));
        captureRefs(npc.x, npc.y, npc.z);
        showHint();
        CutsceneSubtitleClient.beginSuppression(suppressSeconds);
        triggerDialogue();
        LOGGER.info("[hydecg][test] cutscene test started (camera={} yaw={})", cameraEntityId, entryYaw);
    }

    private static void triggerDialogue() {
        try {
            CutsceneSubtitleClient.registerAllStyles();
            if (CutsceneSubtitleClient.isBackendAvailable()) {
                CutsceneSubtitleClient.terminateOwned();
                SrtSubtitleLoader.trigger("cg_hyde", "dialogue", CutsceneSubtitleClient.TYPE_DIALOGUE, HydeLines::dialogueTable);
            } else {
                LOGGER.warn("[hydecg] cinematic_subtitles missing — cutscene subtitles unavailable");
            }
        } catch (Throwable t) {
            LOGGER.warn("[hydecg] subtitle trigger failed: {}", t.toString());
        }
    }

    /** 服务端中止（玩家死亡/掉线等）：立即还原。 */
    public static void onAbort() {
        if (!active) {
            return;
        }
        LOGGER.info("[hydecg] client cutscene aborted by server");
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
            } else if (cam == null && !cameraWarned && t < HydeTimeline.FADE_START) {
                cameraWarned = true;
                LOGGER.warn("[hydecg] camera entity not found; staying on player camera");
            }
        }

        if (holding) {
            hintVisible = true;
        } else if (hintVisible
                && CutsceneClock.nowMillis() - hintShownAtMillis > HydeTimeline.HINT_VISIBLE_SECONDS * 1000L) {
            hintVisible = false;
        }
        float alphaTarget = hintVisible ? 1.0F : 0.0F;
        hintAlpha += (alphaTarget - hintAlpha) * 0.2F;
        if (Math.abs(alphaTarget - hintAlpha) < 1.0E-3F) {
            hintAlpha = alphaTarget;
        }

        handleSkipInput(t);

        if (!restored && t >= HydeTimeline.RESTORE) {
            restored = true;
            finished = true;   // v1.8.7：自然结束同样在转场起点关闭跳过（渐亮/收黑边不属于剧情内部画面）
            releaseCamera();
            LOGGER.info("[hydecg] controls restored");
        }

        if (t >= HydeTimeline.TOTAL + 2.0) {
            CutsceneSubtitleClient.endSuppression();  // 2.2.7：结束即清压制余量，外部 BGM 恢复
            active = false;
            // v1.8.2：自然播完主动通知服务端回收运镜测试会话，
            // 避免「画面已恢复但仍判定演出进行中、新 CG 触发不了」的残留。
            NarrativePackets.INSTANCE.sendToServer(
                    new CutsceneClientFinishedPacket(Etbw2Narrative.CG_HYDE));
            LOGGER.info("[hydecg] client cutscene finished");
        }
    }

    // ==================== 跳过 ====================

    private static void handleSkipInput(double t) {
        if (finished || (!testMode && t >= HydeTimeline.SKIP_LOCK) || t < 0.5) {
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
        LOGGER.info("[hydecg] skip: {}", testMode ? "restore transition (test)" : "restore transition");
        holding = false;
        holdProgress = 0;
        hintVisible = false;
        finished = true;   // v1.8.7：跳过触发瞬间立即禁用（渐亮转场期间不再响应空格）
        NarrativePackets.INSTANCE.sendToServer(new CutsceneSkipPacket());
        CutsceneSubtitleClient.terminateTypes(CutsceneSubtitleClient.TYPE_DIALOGUE,
                CutsceneSubtitleClient.TYPE_DIALOGUE_PLAYER, CutsceneSubtitleClient.TYPE_NARRATOR);
        // 2.2.7：全模式统一退出过渡 —— 测试模式跳过不再瞬间 teardown（那样 active=false、
        // 覆盖层会话消失，「瞬黑→渐亮→收黑边」根本没机会渲染）。改为与正式模式一致地
        // 跳到 SKIP_TARGET(=RESTORE，渐亮起点)：覆盖层当帧全黑 → 1s 渐亮 + 同步收黑边，
        // RESTORE 门控同时移除相机锚点 / 切回玩家视角 / 恢复 UI 与自主操作。
        // finished=true 立即禁用长按空格跳过（按住中也会被中断）并让提示渐隐。
        // 服务端仍由 CutsceneSkipPacket 当帧回收会话、还原世界（时间 / 暗影之日）。
        CutsceneSubtitleClient.endSuppression();  // 2.2.7：跳过即清压制余量，外部 BGM 恢复
        startNanos = CutsceneClock.nowNanos() - (long) (HydeTimeline.SKIP_TARGET * 1.0E9);
    }

    // ==================== 状态查询 ====================

    public static boolean isActive() {
        return active;
    }

    public static boolean isTestMode() {
        return testMode;
    }

    public static boolean locksInput() {
        return active && elapsedSeconds() < HydeTimeline.RESTORE;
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

    private static void captureRefs(double npcX, double npcY, double npcZ) {
        playerRef = (MC.player != null) ? MC.player.position() : Vec3.ZERO;
        npcRef = new Vec3(npcX, npcY, npcZ);
        SHOTS = buildHydeShots(playerRef, npcRef);
    }

    @Nullable
    public static CutsceneSession.CameraPose cameraPose(double t) {
        if (SHOTS.isEmpty() || t >= HydeTimeline.CAMERA_END) {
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

    /**
     * 构建 hydecg 七镜分镜（对话型，正反打特写为主，暖色克制推进）：
     * 村庄全景推近 → 海德面部特写（过肩）→ 反打玩家特写 → 双人过肩横移 →
     * 海德半身特写 → 玩家近景拉远双人 → 后拉上摇收束。段间硬切，段内 lerp 运镜。
     */
    private static List<Shot> buildHydeShots(Vec3 P, Vec3 N) {
        List<Shot> s = new ArrayList<>();
        // 玩家 → 海德 的单位方向
        Vec3 dir = new Vec3(N.x - P.x, 0, N.z - P.z);
        double dl = Math.max(0.5, dir.length());
        Vec3 F = dir.scale(1.0 / dl);              // 玩家 → 海德
        Vec3 R = new Vec3(-F.z, 0, F.x);           // 右向量
        Vec3 Heye = N.add(0, 1.65, 0);             // 海德头部
        Vec3 Peye = P.add(0, 1.65, 0);             // 玩家头部
        Vec3 mid = P.add(F.scale(dl / 2));         // 双人中点

        // 镜1 0–5s：村庄全景 → 中景，缓慢推近
        s.add(new Shot(0.0, 5.0,
                mid.add(F.scale(-7)).add(R.scale(5)).add(0, 3.5, 0), mid.add(0, 1.4, 0),
                mid.add(F.scale(-3.5)).add(R.scale(2.5)).add(0, 2.2, 0), mid.add(0, 1.5, 0)));
        // 镜2 5–11s：海德面部特写（玩家肩后过肩），极轻推近
        s.add(new Shot(5.0, 6.0,
                P.add(F.scale(1.4)).add(R.scale(0.5)).add(0, 1.72, 0), Heye,
                P.add(F.scale(1.9)).add(R.scale(0.3)).add(0, 1.74, 0), Heye));
        // 镜3 11–17s：反打——玩家面部特写（海德肩后）
        s.add(new Shot(11.0, 6.0,
                N.subtract(F.scale(1.4)).add(R.scale(0.5)).add(0, 1.72, 0), Peye,
                N.subtract(F.scale(1.8)).add(R.scale(0.3)).add(0, 1.74, 0), Peye));
        // 镜4 17–24s：双人过肩中景（海德侧），缓慢横移
        s.add(new Shot(17.0, 7.0,
                N.subtract(F.scale(2.4)).add(R.scale(-1.3)).add(0, 1.8, 0), Peye,
                N.subtract(F.scale(2.6)).add(R.scale(1.3)).add(0, 1.8, 0), mid.add(0, 1.4, 0)));
        // 镜5 24–32s：海德半身特写，轻推近
        s.add(new Shot(24.0, 8.0,
                N.add(F.scale(3.4)).add(R.scale(0.6)).add(0, 1.85, 0), Heye,
                N.add(F.scale(2.3)).add(R.scale(0.35)).add(0, 1.75, 0), Heye));
        // 镜6 32–40s：反打玩家近景 → 拉远至双人同框
        s.add(new Shot(32.0, 8.0,
                N.subtract(F.scale(1.9)).add(R.scale(0.4)).add(0, 1.72, 0), Peye,
                mid.add(R.scale(3.6)).add(0, 2.3, 0), mid.add(0, 1.4, 0)));
        // 镜7 40–43s：后拉 + 上摇（玩家背影留在画面里，海德照常做事）
        s.add(new Shot(40.0, HydeTimeline.CAMERA_END - 40.0,
                mid.add(R.scale(-3.0)).add(0, 2.4, 0), mid.add(0, 1.4, 0),
                mid.add(F.scale(-6)).add(R.scale(-4)).add(0, 6.0, 0), mid.add(0, 0.8, 0)));
        return s;
    }
}
