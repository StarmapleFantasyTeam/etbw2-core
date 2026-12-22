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
import sfmod.etbw2.narrative.cutscene.RedKnightLines;
import sfmod.etbw2.narrative.cutscene.RedKnightTimeline;
import sfmod.etbw2.narrative.network.CutsceneSkipPacket;
import sfmod.etbw2.narrative.network.NarrativePackets;
import sfmod.etbw2.narrative.network.CutsceneClientFinishedPacket;
import sfmod.etbw2.narrative.network.RedKnightCutsceneStartPacket;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * redknightcg（血红骑士真身 · 终局真相对话 CG）客户端演出驱动：以收到
 * {@link RedKnightCutsceneStartPacket} 的时刻为 0 点，驱动确定性时间轴
 * （三轨字幕 / 8 机位分镜硬切 / 跳过）。
 *
 * <p>本段为对话型 CG——血色森林不褪色、不演苏醒、无标题卡；真身台词灰斜体疲惫断续，
 * 无 glitch。运镜以玩家与真身两点为锚做正反打特写（8 镜：中景建立 → 真身正脸 →
 * 反打玩家 → 过肩横移 → tighter 特写 → 中景信息 → 半身收束 → 全景告别）。
 * 测试模式（{@code /etbw2 play_cg redknightcg}）以玩家面朝前方 3.5 格为虚拟真身位。</p>
 */
@OnlyIn(Dist.CLIENT)
public final class RedKnightCutsceneClient {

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
            return RedKnightCutsceneClient.elapsedSeconds();
        }

        @Override
        public boolean isHintVisible() {
            return RedKnightCutsceneClient.hintVisible;
        }

        @Override
        public float hintAlpha() {
            return RedKnightCutsceneClient.hintAlpha;
        }

        @Override
        public float holdProgress() {
            return RedKnightCutsceneClient.holdProgress;
        }

        @Override
        public double restoreAt() {
            return RedKnightTimeline.RESTORE;
        }

        @Override
        public double fadeStartAt() {
            return RedKnightTimeline.FADE_START;
        }

        @Override
        public double fullBlackAt() {
            return RedKnightTimeline.TITLE;
        }

        @Override
        public double endAt() {
            return RedKnightTimeline.TOTAL;
        }

        @Override
        public double skipLockAt() {
            return RedKnightTimeline.SKIP_LOCK;
        }

        @Override
        public CutsceneSession.CameraPose cameraPose(double t) {
            return RedKnightCutsceneClient.cameraPose(t);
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

    private RedKnightCutsceneClient() {
    }

    // ==================== 开始 / 中止 ====================

    public static void onStart(RedKnightCutsceneStartPacket packet) {
        active = true;
        testMode = false;
        finished = false;
        restored = false;

        finalChTriggered = false;
        finalNameTriggered = false;        cameraEntityId = packet.cameraEntityId();
        entryYaw = packet.entryYaw();
        startNanos = CutsceneClock.nowNanos();
        captureRefs(packet.npcX(), packet.npcY(), packet.npcZ());
        showHint();
        CutsceneSubtitleClient.beginSuppression(packet.suppressSeconds());
        triggerDialogue();
        LOGGER.info("[redknightcg] client cutscene started (camera={})", cameraEntityId);
    }

    /** 测试模式开始（{@code /etbw2 play_cg redknightcg}）：以玩家面朝前方 3.5 格为虚拟真身位。 */
    public static void onTestStart(int cameraEntityId, int suppressSeconds, float entryYaw) {
        active = true;
        testMode = true;
        finished = false;
        restored = false;

        finalChTriggered = false;
        finalNameTriggered = false;        RedKnightCutsceneClient.cameraEntityId = cameraEntityId;
        RedKnightCutsceneClient.entryYaw = entryYaw;
        startNanos = CutsceneClock.nowNanos();
        Vec3 p = (MC.player != null) ? MC.player.position() : Vec3.ZERO;
        Vec3 f = new Vec3(-Math.sin(entryYaw), 0, Math.cos(entryYaw));
        Vec3 npc = p.add(f.scale(3.5));
        captureRefs(npc.x, npc.y, npc.z);
        showHint();
        CutsceneSubtitleClient.beginSuppression(suppressSeconds);
        triggerDialogue();
        LOGGER.info("[redknightcg][test] cutscene test started (camera={} yaw={})", cameraEntityId, entryYaw);
    }

    private static void triggerDialogue() {
        try {
            CutsceneSubtitleClient.registerAllStyles();
            if (CutsceneSubtitleClient.isBackendAvailable()) {
                CutsceneSubtitleClient.terminateOwned();
                SrtSubtitleLoader.trigger("cg_redknight", "dialogue", CutsceneSubtitleClient.TYPE_DIALOGUE, RedKnightLines::dialogueTable);
            } else {
                LOGGER.warn("[redknightcg] cinematic_subtitles missing — cutscene subtitles unavailable");
            }
        } catch (Throwable t) {
            LOGGER.warn("[redknightcg] subtitle trigger failed: {}", t.toString());
        }
    }

    /** 服务端中止（玩家死亡/掉线等）：立即还原。 */
    public static void onAbort() {
        if (!active) {
            return;
        }
        LOGGER.info("[redknightcg] client cutscene aborted by server");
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
                CutsceneSubtitleClient.TYPE_TITLE_MAIN,
                CutsceneSubtitleClient.TYPE_TITLE_NAME);
        releaseCamera();
    }

    private static boolean finalChTriggered;
    private static boolean finalNameTriggered;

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
            } else if (cam == null && !cameraWarned && t < RedKnightTimeline.FADE_START) {
                cameraWarned = true;
                LOGGER.warn("[redknightcg] camera entity not found; staying on player camera");
            }
        }

        if (holding) {
            hintVisible = true;
        } else if (hintVisible
                && CutsceneClock.nowMillis() - hintShownAtMillis > RedKnightTimeline.HINT_VISIBLE_SECONDS * 1000L) {
            hintVisible = false;
        }
        float alphaTarget = hintVisible ? 1.0F : 0.0F;
        hintAlpha += (alphaTarget - hintAlpha) * 0.2F;
        if (Math.abs(alphaTarget - hintAlpha) < 1.0E-3F) {
            hintAlpha = alphaTarget;
        }

        handleSkipInput(t);

        // —— 终章正式章节卡（2026-12-11 定案：在对话中显示「终章 / 黑暗彻底消散」；
        //    转章点是浸入血色森林但那里不加卡，本卡是第一类正式章节标题卡）——
        if (!finalChTriggered && t >= RedKnightTimeline.FINAL_TITLE_CH) {
            finalChTriggered = true;
            SrtSubtitleLoader.trigger("cg_redknight", "final_ch",
                    CutsceneSubtitleClient.TYPE_TITLE_MAIN, RedKnightCutsceneClient::finalChapterTable);
        }
        if (!finalNameTriggered && t >= RedKnightTimeline.FINAL_TITLE_NAME) {
            finalNameTriggered = true;
            SrtSubtitleLoader.trigger("cg_redknight", "final_name",
                    CutsceneSubtitleClient.TYPE_TITLE_NAME, RedKnightCutsceneClient::finalNameTable);
        }

        if (!restored && t >= RedKnightTimeline.RESTORE) {
            restored = true;
            finished = true;   // v1.8.7：自然结束同样在转场起点关闭跳过（渐亮/收黑边不属于剧情内部画面）
            releaseCamera();
            LOGGER.info("[redknightcg] controls restored");
        }

        if (t >= RedKnightTimeline.TOTAL + 2.0) {
            CutsceneSubtitleClient.endSuppression();  // 2.2.7：结束即清压制余量，外部 BGM 恢复
            active = false;
            // v1.8.2：自然播完主动通知服务端回收运镜测试会话，
            // 避免「画面已恢复但仍判定演出进行中、新 CG 触发不了」的残留。
            NarrativePackets.INSTANCE.sendToServer(
                    new CutsceneClientFinishedPacket(Etbw2Narrative.CG_REDKNIGHT));
            LOGGER.info("[redknightcg] client cutscene finished");
        }
    }

    // ==================== 跳过 ====================

    private static void handleSkipInput(double t) {
        if (finished || (!testMode && t >= RedKnightTimeline.SKIP_LOCK) || t < 0.5) {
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
        LOGGER.info("[redknightcg] skip: {}", testMode ? "restore transition (test)" : "restore transition");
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
        startNanos = CutsceneClock.nowNanos() - (long) (RedKnightTimeline.SKIP_TARGET * 1.0E9);
    }

    // ==================== 状态查询 ====================

    public static boolean isActive() {
        return active;
    }

    public static boolean isTestMode() {
        return testMode;
    }

    public static boolean locksInput() {
        return active && elapsedSeconds() < RedKnightTimeline.RESTORE;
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
        SHOTS = buildRedKnightShots(playerRef, npcRef);
    }

    @Nullable
    public static CutsceneSession.CameraPose cameraPose(double t) {
        if (SHOTS.isEmpty() || t >= RedKnightTimeline.CAMERA_END) {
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
     * 构建 redknightcg 八镜分镜（对话型，正反打特写为主，克制无急推）：
     * 中景建立 → 真身正脸特写 → 反打玩家 → 过肩横移（真相①）→ tighter 特写（真相②）→
     * 中景（召唤链）→ 半身（点题 BOSS）→ 全景告别（交书）。段间硬切，段内 lerp 运镜。
     */
    private static List<Shot> buildRedKnightShots(Vec3 P, Vec3 N) {
        List<Shot> s = new ArrayList<>();
        Vec3 dir = new Vec3(N.x - P.x, 0, N.z - P.z);
        double dl = Math.max(0.5, dir.length());
        Vec3 F = dir.scale(1.0 / dl);              // 玩家 → 真身
        Vec3 R = new Vec3(-F.z, 0, F.x);           // 右向量
        Vec3 Heye = N.add(0, 1.65, 0);             // 真身头部
        Vec3 Peye = P.add(0, 1.65, 0);             // 玩家头部
        Vec3 mid = P.add(F.scale(dl / 2));         // 双人中点

        // 镜1 0–5s：血色森林中景 → 祭坛旁双人，缓慢推近（真身已站立、微微垂首）
        s.add(new Shot(0.0, 5.0,
                mid.add(F.scale(-6.5)).add(R.scale(-4.5)).add(0, 3.2, 0), mid.add(0, 1.4, 0),
                mid.add(F.scale(-3.2)).add(R.scale(-2.2)).add(0, 2.1, 0), mid.add(0, 1.5, 0)));
        // 镜2 5–11s：真身面部特写（正面），极轻推近
        s.add(new Shot(5.0, 6.0,
                N.add(F.scale(2.8)).add(R.scale(0.5)).add(0, 1.8, 0), Heye,
                N.add(F.scale(2.1)).add(R.scale(0.3)).add(0, 1.74, 0), Heye));
        // 镜3 11–16s：反打——玩家面部特写（真身肩后）
        s.add(new Shot(11.0, 5.0,
                N.subtract(F.scale(1.5)).add(R.scale(0.5)).add(0, 1.72, 0), Peye,
                N.subtract(F.scale(1.9)).add(R.scale(0.3)).add(0, 1.74, 0), Peye));
        // 镜4 16–23s：真身 ↔ 玩家过肩半身，缓慢横移（真相①：假身）
        s.add(new Shot(16.0, 7.0,
                N.add(F.scale(2.6)).add(R.scale(-1.3)).add(0, 1.85, 0), Peye,
                N.add(F.scale(2.8)).add(R.scale(1.3)).add(0, 1.85, 0), mid.add(0, 1.4, 0)));
        // 镜5 23–30s：真身面部特写（略侧），轻推近（真相②：自愿未变异）
        s.add(new Shot(23.0, 7.0,
                N.add(F.scale(3.0)).add(R.scale(0.9)).add(0, 1.85, 0), Heye,
                N.add(F.scale(2.1)).add(R.scale(0.5)).add(0, 1.74, 0), Heye));
        // 镜6 30–37s：双人中景 → 真身半身，缓慢推近（召唤链：昇星 → 能量场 → 渊影祭坛）
        s.add(new Shot(30.0, 7.0,
                mid.add(R.scale(3.4)).add(0, 2.3, 0), mid.add(0, 1.4, 0),
                N.add(F.scale(2.7)).add(R.scale(0.5)).add(0, 1.85, 0), Heye));
        // 镜7 37–43s：真身半身固定（点题 BOSS + 战斗建议；停顿更久）
        s.add(new Shot(37.0, 6.0,
                N.add(F.scale(2.5)).add(R.scale(-0.6)).add(0, 1.8, 0), Heye,
                N.add(F.scale(2.4)).add(R.scale(-0.5)).add(0, 1.78, 0), Heye));
        // 镜8 43–45s：后拉全景（真身递书 → 玩家接过 → 渐黑）
        s.add(new Shot(43.0, RedKnightTimeline.CAMERA_END - 43.0,
                mid.add(R.scale(-2.6)).add(0, 2.2, 0), mid.add(0, 1.3, 0),
                mid.add(F.scale(-5)).add(R.scale(-3.5)).add(0, 4.5, 0), mid.add(0, 0.8, 0)));
        return s;
    }

    /** 终章主标题「终章 / The Final Chapter」（金色主标题样式，语言按轨取）。 */
    private static sfmod.cinematic_subtitles.subtitle.SubtitleTable finalChapterTable() {
        sfmod.cinematic_subtitles.subtitle.SubtitleTable.Builder b =
                sfmod.cinematic_subtitles.subtitle.SubtitleTable.builder()
                        .id("cg_redknight_final_ch")
                        .type(CutsceneSubtitleClient.TYPE_TITLE_MAIN);
        b.language("zh_cn");
        b.add(0.0, 2.2, sfmod.cinematic_subtitles.subtitle.SubtitleText.literal("终章"), null);
        b.language("zh_tw");
        b.add(0.0, 2.2, sfmod.cinematic_subtitles.subtitle.SubtitleText.literal("終章"), null);
        b.language("lzh");
        b.add(0.0, 2.2, sfmod.cinematic_subtitles.subtitle.SubtitleText.literal("終章"), null);
        b.language("en_us");
        b.add(0.0, 2.2, sfmod.cinematic_subtitles.subtitle.SubtitleText.literal("The Final Chapter"), null);
        b.language("ja_jp");
        b.add(0.0, 2.2, sfmod.cinematic_subtitles.subtitle.SubtitleText.literal("終章"), null);
        return b.build();
    }

    /** 终章副标题「黑暗彻底消散」（白色章节名样式）。 */
    private static sfmod.cinematic_subtitles.subtitle.SubtitleTable finalNameTable() {
        sfmod.cinematic_subtitles.subtitle.SubtitleTable.Builder b =
                sfmod.cinematic_subtitles.subtitle.SubtitleTable.builder()
                        .id("cg_redknight_final_name")
                        .type(CutsceneSubtitleClient.TYPE_TITLE_NAME);
        b.language("zh_cn");
        b.add(0.0, 1.6, sfmod.cinematic_subtitles.subtitle.SubtitleText.literal("黑暗彻底消散"), null);
        b.language("zh_tw");
        b.add(0.0, 1.6, sfmod.cinematic_subtitles.subtitle.SubtitleText.literal("黑暗徹底消散"), null);
        b.language("lzh");
        b.add(0.0, 1.6, sfmod.cinematic_subtitles.subtitle.SubtitleText.literal("大暗盡散"), null);
        b.language("en_us");
        b.add(0.0, 1.6, sfmod.cinematic_subtitles.subtitle.SubtitleText.literal("Darkness Dispelled"), null);
        b.language("ja_jp");
        b.add(0.0, 1.6, sfmod.cinematic_subtitles.subtitle.SubtitleText.literal("闇は消え去り"), null);
        return b.build();
    }
}
