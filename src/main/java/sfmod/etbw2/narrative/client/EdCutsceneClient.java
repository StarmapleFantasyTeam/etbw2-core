package sfmod.etbw2.narrative.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.ModSounds;
import sfmod.etbw2.narrative.cutscene.CgSharedParams;
import sfmod.etbw2.narrative.cutscene.EdTimeline;
import sfmod.etbw2.narrative.network.CutsceneClientFinishedPacket;
import sfmod.etbw2.narrative.network.CutsceneSkipPacket;
import sfmod.etbw2.narrative.network.EdAbortPacket;
import sfmod.etbw2.narrative.network.EdStartPacket;
import sfmod.etbw2.narrative.network.NarrativePackets;

import javax.annotation.Nullable;

/**
 * 片尾演出（ED）客户端驱动——{@code /etbw2 play_ed @targets} 触发。
 *
 * <p>与剧情 CG 共用演出会话抽象（{@link CutsceneSession}）、输入锁、覆盖层黑边、
 * 跳过逻辑（长按空格 {@link CgSharedParams#SKIP_HOLD_SECONDS}=3s）与 C→S 回包；
 * 差异在演出类型 {@link CgSharedParams.Type#ENDING}：宽幕黑边瞬黑直上、无滑入，
 * 从黑渐亮。当前阶段（2.8.18）用<b>固定静止第三人称机位</b>接管相机 + 模组侧配乐
 * （{@code ed_theme_cn/en.ogg}，中文系选中文版、缺资源回退英文版），画面为触发点实机；
 * 字幕 / 视频画面播放在后续阶段接入。</p>
 *
 * <p>字幕轨（歌词 / credits / 尾声旁白 / 许可 / 鸣谢平台）按
 * {@code cg_ed/{lang}/{style}} 资源由 {@link SrtSubtitleLoader} 加载，各触发点见
 * {@link EdTimeline}。本类只驱动会话时序与触发，不含字幕数据。</p>
 *
 * <p>视频画面播放方式（帧序列 / 模组内解码）尚未定案：{@link #onStart} 收到
 * {@code withVideo} 标志，预留给后续接帧序列播放器；当前骨架只驱动字幕与会话，
 * 保证会话/黑边/跳过/回包链路可编译可运行。</p>
 */
@OnlyIn(Dist.CLIENT)
public final class EdCutsceneClient {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);
    private static final Minecraft MC = Minecraft.getInstance();

    /** ED 会话视图：类型 = 片尾演出（ENDING）。 */
    public static final CutsceneSession SESSION = new CutsceneSession() {
        @Override
        public CgSharedParams.Type cgType() {
            return EdTimeline.CG_TYPE;
        }

        @Override
        public boolean isActive() {
            return active;
        }

        @Override
        public double elapsedSeconds() {
            return EdCutsceneClient.elapsedSeconds();
        }

        @Override
        public boolean isHintVisible() {
            return EdCutsceneClient.hintVisible;
        }

        @Override
        public float hintAlpha() {
            return EdCutsceneClient.hintAlpha;
        }

        @Override
        public float holdProgress() {
            return EdCutsceneClient.holdProgress;
        }

        @Override
        public double restoreAt() {
            return EdTimeline.RESTORE;
        }

        @Override
        public double fadeStartAt() {
            return EdTimeline.FADE_START;
        }

        @Override
        public double fullBlackAt() {
            return EdTimeline.FADE_START;
        }

        @Override
        public double endAt() {
            return EdTimeline.END;
        }

        @Override
        public double skipLockAt() {
            return EdTimeline.SKIP_LOCK;
        }

        /** ED 固定机位：全程静态第三人称静止机位；restore 之后返回 null 交还第一人称。 */
        @Nullable
        @Override
        public CutsceneSession.CameraPose cameraPose(double t) {
            return EdCutsceneClient.cameraPose(t);
        }

        @Override
        public boolean isTestMode() {
            return true; // play_ed 即手动触发
        }

        /** ED 音乐由模组按当前语言播放，压制其它模组 BGM。 */
        @Override
        public boolean suppressForeignMusic() {
            return true;
        }
    };

    private static volatile boolean active;
    private static long startNanos;
    private static boolean withVideo;

    /** ED 配乐实例（RECORDS 白名单声道，演出期压制其它 BGM）；起播于 begin，收尾/跳过/中止停播。 */
    private static CutsceneThemeInstance themeInstance;

    /** 固定机位锚点：begin 时按玩家触发瞬间位置算一次，全程静止。 */
    private static Vec3 camPos;
    private static Vec3 camLook;

    private static boolean lyricTriggered;
    private static boolean creditsTriggered;
    private static boolean outroTriggered;
    private static boolean restored;
    private static boolean finished;

    private static boolean hintVisible;
    private static long hintShownAtMillis;
    private static float hintAlpha;
    private static boolean holding;
    private static long holdStartMillis;
    private static float holdProgress;

    private EdCutsceneClient() {
    }

    // ==================== 开始 / 中止 ====================

    /** 服务端下发开始（{@code /etbw2 play_ed}）。 */
    public static void onStart(EdStartPacket packet) {
        begin(packet.withVideo());
        LOGGER.info("[ed] client cutscene started (video={})", packet.withVideo());
    }

    private static void begin(boolean video) {
        active = true;
        withVideo = video;
        startNanos = CutsceneClock.nowNanos();
        lyricTriggered = false;
        creditsTriggered = false;
        outroTriggered = false;
        restored = false;
        finished = false;
        showHint();

        // 固定机位：以触发瞬间玩家眼位为锚，回退一点抬高做第三人称静止机位，正视前方。
        captureFixedCamera();

        // 原版/模组 BGM 压制 + ED 配乐起播（中文系选中文演唱版，缺资源回退英文版）。
        try {
            CutsceneSubtitleClient.beginSuppression((int) EdTimeline.RESTORE);
        } catch (Throwable t) {
            LOGGER.warn("[ed] music suppression setup failed: {}", t.toString());
        }
        startTheme();

        try {
            CutsceneSubtitleClient.registerAllStyles();
            CutsceneSubtitleClient.terminateOwned();
        } catch (Throwable t) {
            LOGGER.warn("[ed] subtitle setup failed: {}", t.toString());
        }
    }

    /** 服务端中止：立即还原。 */
    public static void onAbort() {
        if (!active) {
            return;
        }
        LOGGER.info("[ed] client cutscene aborted");
        teardown();
    }

    private static void teardown() {
        active = false;
        holding = false;
        holdProgress = 0;
        hintVisible = false;
        camPos = null;
        camLook = null;
        stopTheme();
        try {
            CutsceneSubtitleClient.endSuppression();
        } catch (Throwable ignored) {
        }
        clearSubtitles();
    }

    private static void clearSubtitles() {
        try {
            CutsceneSubtitleClient.terminateTypes(
                    CutsceneSubtitleClient.TYPE_LYRIC,
                    CutsceneSubtitleClient.TYPE_LYRIC_SOFT,
                    CutsceneSubtitleClient.TYPE_DIALOGUE,
                    CutsceneSubtitleClient.TYPE_NARRATOR,
                    CutsceneSubtitleClient.TYPE_TITLE);
        } catch (Throwable ignored) {
        }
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

        // 跳过提示 5s 后淡出（长按则常驻）。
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

        // —— 字幕轨触发（资源优先，数据由 cg_ed/{lang}/{style} 提供）——
        if (!lyricTriggered && t >= EdTimeline.LYRIC_START) {
            lyricTriggered = true;
            triggerTrack("lyric", CutsceneSubtitleClient.TYPE_LYRIC);
            triggerTrack("credits", CutsceneSubtitleClient.TYPE_DIALOGUE);
        }
        if (!outroTriggered && t >= EdTimeline.OUTRO_START) {
            outroTriggered = true;
            triggerTrack("narration", CutsceneSubtitleClient.TYPE_NARRATOR);
            triggerTrack("license", CutsceneSubtitleClient.TYPE_DIALOGUE);
            triggerTrack("credits_platform", CutsceneSubtitleClient.TYPE_DIALOGUE);
        }

        if (!restored && t >= EdTimeline.RESTORE) {
            restored = true;
            finished = true;
            stopTheme();  // 收尾抬高段结束即停配乐，交还控制权
            LOGGER.info("[ed] controls restored");
        }

        if (t >= EdTimeline.END + 2.0) {
            active = false;
            stopTheme();
            try {
                CutsceneSubtitleClient.endSuppression();
            } catch (Throwable ignored) {
            }
            NarrativePackets.INSTANCE.sendToServer(
                    new CutsceneClientFinishedPacket(EdTimeline.CG_ID));
            clearSubtitles();
            LOGGER.info("[ed] client cutscene finished");
        }
    }

    /** 触发一张字幕轨（资源缺失时 SrtSubtitleLoader 回退到空表，不会中断演出）。 */
    private static void triggerTrack(String style, String defaultType) {
        try {
            // null fallback：ED 字幕数据完全走资源包；未安装资源包时静默跳过。
            SrtSubtitleLoader.trigger("cg_ed", style, defaultType, () -> null);
        } catch (Throwable t) {
            LOGGER.warn("[ed] subtitle track '{}' trigger failed: {}", style, t.toString());
        }
    }

    // ==================== 跳过 ====================

    private static void handleSkipInput(double t) {
        if (finished || t >= EdTimeline.SKIP_LOCK || t < 0.5) {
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
        LOGGER.info("[ed] skip");
        holding = false;
        holdProgress = 0;
        hintVisible = false;
        finished = true;
        stopTheme();  // 跳过即刻停配乐
        NarrativePackets.INSTANCE.sendToServer(new CutsceneSkipPacket());
        clearSubtitles();
        startNanos = CutsceneClock.nowNanos() - (long) (EdTimeline.SKIP_TARGET * 1.0E9);
    }

    // ==================== 配乐（RECORDS 白名单声道） ====================

    /** 起播 ED 配乐：中文系语言选中文演唱版，缺资源或非中文系回退英文翻唱版。 */
    private static void startTheme() {
        stopTheme();
        try {
            boolean useCn = CutsceneSubtitleClient.isChineseFamilyLanguage() && cnThemeAudioAvailable();
            SoundEvent event = useCn ? ModSounds.ED_THEME_CN.get() : ModSounds.ED_THEME_EN.get();
            themeInstance = new CutsceneThemeInstance(event);
            MC.getSoundManager().play(themeInstance);
            LOGGER.info("[ed] theme started (zh-family={}, cn-audio={}, use-cn={})",
                    CutsceneSubtitleClient.isChineseFamilyLanguage(), cnThemeAudioAvailable(), useCn);
        } catch (Throwable t) {
            LOGGER.warn("[ed] theme failed to start: {}", t.toString());
        }
    }

    /** 停播 ED 配乐（幂等）。 */
    private static void stopTheme() {
        if (themeInstance != null) {
            try {
                MC.getSoundManager().stop(themeInstance);
            } catch (Throwable ignored) {
            }
            themeInstance = null;
        }
    }

    /** 中文版配乐 ogg 是否已打包；未就绪回退英文版，保证始终有音乐。 */
    private static boolean cnThemeAudioAvailable() {
        try {
            return MC.getResourceManager()
                    .getResource(new ResourceLocation(Etbw2Narrative.MOD_ID, "sounds/ed_theme_cn.ogg"))
                    .isPresent();
        } catch (Throwable t) {
            return false;
        }
    }

    // ==================== 固定机位 ====================

    /** 触发瞬间按玩家眼位算一次静止机位：玩家身后略高、正视前方，全程不动。 */
    private static void captureFixedCamera() {
        try {
            if (MC.player == null) {
                camPos = null;
                camLook = null;
                return;
            }
            Vec3 eye = MC.player.getEyePosition();
            float yaw = MC.player.getYRot();
            // 面向方向（水平）：yaw=0 朝 +Z；Forest 同款 f=(-sin,0,cos)
            double sx = -Math.sin(Math.toRadians(yaw));
            double sz = Math.cos(Math.toRadians(yaw));
            Vec3 f = new Vec3(sx, 0, sz);
            // 机位在玩家身后 3.2 格、抬高 1.3 格；注视点在玩家前方 4 格、眼高略上
            camPos = eye.add(f.scale(-3.2)).add(0, 1.3, 0);
            camLook = eye.add(f.scale(4.0)).add(0, 0.2, 0);
        } catch (Throwable t) {
            camPos = null;
            camLook = null;
            LOGGER.warn("[ed] fixed camera setup failed: {}", t.toString());
        }
    }

    /** 全程返回同一固定机位；restore 之后交还相机（applies 以 restoreAt 判定，此处也兜底）。 */
    private static CutsceneSession.CameraPose cameraPose(double t) {
        if (camPos == null || camLook == null || t >= EdTimeline.RESTORE) {
            return null;
        }
        return new CutsceneSession.CameraPose(camPos, camLook);
    }

    // ==================== 状态查询 ====================

    public static boolean isActive() {
        return active;
    }

    public static boolean isWithVideo() {
        return withVideo;
    }

    public static double elapsedSeconds() {
        return active ? (CutsceneClock.nowNanos() - startNanos) / 1.0E9 : 0.0;
    }
}
