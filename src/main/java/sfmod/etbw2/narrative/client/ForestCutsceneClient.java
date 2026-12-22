package sfmod.etbw2.narrative.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import java.util.ArrayList;
import java.util.List;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.cutscene.CgSharedParams;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.ModSounds;
import sfmod.etbw2.narrative.cutscene.CutsceneLines;
import sfmod.etbw2.narrative.cutscene.CutsceneLinesForest;
import sfmod.etbw2.narrative.cutscene.ForestTimeline;
import sfmod.etbw2.narrative.network.CutsceneSkipPacket;
import sfmod.etbw2.narrative.network.ForestCutsceneStartPacket;
import sfmod.etbw2.narrative.network.NarrativePackets;
import sfmod.etbw2.narrative.network.CutsceneClientFinishedPacket;

import javax.annotation.Nullable;

/**
 * forestcg（暗影森林初见）客户端演出驱动：以收到 {@link ForestCutsceneStartPacket} 的时刻为 0 点，
 * 驱动确定性时间轴（主题曲 + 竖排歌词 / 五句玩家台词 / 小幅度第三人称运镜 / 章节标题卡 / 跳过）。
 *
 * <p>运镜全部以玩家为中心（前向 {@code F} 由入场朝向锁定，右向 {@code R}），共五段（v1.8.6c）：
 * 越肩跟拍 → 左横移微升 → 低角度仰看树冠 → 面部特写（收在末句歌词起句）→ 从歌词
 * 「终结这场 黑色洪流」起缓缓后拉抬高 6s 收尾。段间硬切；任意机位与玩家距离 ≤
 * {@value ForestTimeline#CAMERA_MAX_DIST_PLAYER} 格、
 * 且不低于玩家脚底（{@link CutsceneCameraController} 统一钳制）——绝不往地下走、不穿墙。</p>
 *
 * <p>测试模式（{@code /etbw2 play_cg forestcg}）：以当前坐标直接播放，长按空格结束。</p>
 */
@OnlyIn(Dist.CLIENT)
public final class ForestCutsceneClient {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);
    private static final Minecraft MC = Minecraft.getInstance();

    /** 段间交叉混合时长（秒）。 */
    private static final double BLEND = 0.7;

    /** 会话视图（供覆盖层 / 输入锁 / 镜头控制器查询）。 */
    public static final CutsceneSession SESSION = new CutsceneSession() {
        @Override
        public boolean isActive() {
            return active;
        }

        @Override
        public double elapsedSeconds() {
            return ForestCutsceneClient.elapsedSeconds();
        }

        @Override
        public boolean isHintVisible() {
            return ForestCutsceneClient.hintVisible;
        }

        @Override
        public float hintAlpha() {
            return ForestCutsceneClient.hintAlpha;
        }

        @Override
        public float holdProgress() {
            return ForestCutsceneClient.holdProgress;
        }

        @Override
        public double restoreAt() {
            return ForestTimeline.RESTORE;
        }

        @Override
        public double fadeStartAt() {
            return ForestTimeline.FADE_START;
        }

        @Override
        public double fullBlackAt() {
            return ForestTimeline.TITLE;
        }

        @Override
        public double endAt() {
            return ForestTimeline.TITLE_END;
        }

        @Override
        public double skipLockAt() {
            return ForestTimeline.SKIP_LOCK;
        }

        @Override
        public CutsceneSession.CameraPose cameraPose(double t) {
            return ForestCutsceneClient.cameraPose(t);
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
    /** 入场朝向（弧度，锁定为整场运镜的前向基准）。 */
    private static float walkYaw;
    private static boolean cameraWarned;

    private static boolean dimCardTriggered;
    private static boolean titleChTriggered;
    private static boolean titleNameTriggered;
    private static boolean restored;
    private static boolean finished;

    /** 运镜参考点：玩家自动前行 {@value ForestTimeline#WALK_DISTANCE} 格后的静止位置（整场机位基准）。 */
    private static Vec3 playerRef = Vec3.ZERO;
    /** 多机位分镜表（按 at 升序；cameraPose 按当前时间选段，段间硬切，如影视分镜）。 */
    private static List<Shot> SHOTS = List.of();

    // ---- 主题曲（t=0 直接播放，与字幕时间轴严格同步）----
    @Nullable
    private static CutsceneThemeInstance themeInstance;

    // ---- 跳过提示 / 长按（真实时间驱动，带渐隐）----
    private static boolean hintVisible;
    private static long hintShownAtMillis;   // 当前提示显形起点（5s 后渐隐）
    private static float hintAlpha;          // 当前透明度 0~1，逐帧 lerp 实现渐入/渐隐
    private static boolean holding;
    private static long holdStartMillis;
    private static float holdProgress;

    private ForestCutsceneClient() {
    }

    // ==================== 开始 / 中止 ====================

    public static void onStart(ForestCutsceneStartPacket packet) {
        active = true;
        testMode = false;
        finished = false;
        restored = false;
        dimCardTriggered = false;
        titleChTriggered = false;
        titleNameTriggered = false;
        cameraEntityId = packet.cameraEntityId();
        walkYaw = packet.entryYaw();
        startNanos = CutsceneClock.nowNanos();

        // 运镜机位基准：玩家沿入场朝向前行 WALK_DISTANCE 格后的静止位置
        Vec3 f0 = new Vec3(-Math.sin(walkYaw), 0, Math.cos(walkYaw));
        Vec3 p0 = (MC.player != null) ? MC.player.position() : Vec3.ZERO;
        playerRef = p0.add(f0.scale(ForestTimeline.WALK_DISTANCE));
        Vec3 r0 = new Vec3(-f0.z, 0, f0.x);
        SHOTS = buildForestShots(playerRef, f0, r0);

        showHint();

        // 原版音乐压制 + 自身配乐让位
        CutsceneSubtitleClient.beginSuppression(packet.suppressSeconds());

        // 主题曲《暗影笼罩》t=0 起播 + 字幕（对白 + 竖排歌词）一次触发
        startTheme();
        try {
            CutsceneSubtitleClient.registerAllStyles();
            if (CutsceneSubtitleClient.isBackendAvailable()) {
                CutsceneSubtitleClient.terminateOwned();   // 清场：避免上一场残留/重复触发叠加
                SrtSubtitleLoader.trigger("cg_forest", "dialogue", CutsceneSubtitleClient.TYPE_DIALOGUE_PLAYER, CutsceneLinesForest::dialogueTable);
                // 英文/日文等非中文版本不叠加歌词字幕；仅中文系语言显示《暗影笼罩》中文歌词
                if (CutsceneSubtitleClient.shouldShowLyrics()) {
                    SrtSubtitleLoader.trigger("cg_forest", "lyric", CutsceneSubtitleClient.TYPE_LYRIC, CutsceneLinesForest::lyricTable);
                }
            } else {
                LOGGER.warn("[forestcg] cinematic_subtitles missing — cutscene subtitles unavailable");
            }
        } catch (Throwable t) {
            LOGGER.warn("[forestcg] subtitle trigger failed: {}", t.toString());
        }

        LOGGER.info("[forestcg] client cutscene started (camera={} yaw={})", cameraEntityId, walkYaw);
    }

    /**
     * 测试模式开始（{@code /etbw2 play_cg forestcg}）：以当前坐标播放整套演出。
     * 服务端同样执行「安全前行 8 格」（与正式触发一致），仅不写存档标记、不触发维度事件。
     */
    public static void onTestStart(int cameraEntityId, int suppressSeconds, float entryYaw) {
        active = true;
        testMode = true;
        finished = false;
        restored = false;
        dimCardTriggered = false;
        titleChTriggered = false;
        titleNameTriggered = false;
        ForestCutsceneClient.cameraEntityId = cameraEntityId;
        walkYaw = entryYaw;
        startNanos = CutsceneClock.nowNanos();

        // 运镜机位基准（测试模式：以当前玩家位置为起点，向前 WALK_DISTANCE 格）
        Vec3 f0 = new Vec3(-Math.sin(walkYaw), 0, Math.cos(walkYaw));
        Vec3 p0 = (MC.player != null) ? MC.player.position() : Vec3.ZERO;
        playerRef = p0.add(f0.scale(ForestTimeline.WALK_DISTANCE));
        Vec3 r0 = new Vec3(-f0.z, 0, f0.x);
        SHOTS = buildForestShots(playerRef, f0, r0);

        showHint();   // 测试模式同样遵循：初始 5 秒显示 → 渐隐；按住空格锁定常显，松开渐隐

        CutsceneSubtitleClient.beginSuppression(suppressSeconds);

        startTheme();
        try {
            CutsceneSubtitleClient.registerAllStyles();
            if (CutsceneSubtitleClient.isBackendAvailable()) {
                CutsceneSubtitleClient.terminateOwned();   // 清场：避免上一场残留/重复触发叠加
                SrtSubtitleLoader.trigger("cg_forest", "dialogue", CutsceneSubtitleClient.TYPE_DIALOGUE_PLAYER, CutsceneLinesForest::dialogueTable);
                // 英文/日文等非中文版本不叠加歌词字幕；仅中文系语言显示《暗影笼罩》中文歌词
                if (CutsceneSubtitleClient.shouldShowLyrics()) {
                    SrtSubtitleLoader.trigger("cg_forest", "lyric", CutsceneSubtitleClient.TYPE_LYRIC, CutsceneLinesForest::lyricTable);
                }
            }
        } catch (Throwable t) {
            LOGGER.warn("[forestcg][test] subtitle trigger failed: {}", t.toString());
        }
        LOGGER.info("[forestcg][test] camera test started (camera={} yaw={})", cameraEntityId, entryYaw);
    }

    /** 服务端中止（玩家死亡/掉线等）：立即还原。 */
    public static void onAbort() {
        if (!active) {
            return;
        }
        LOGGER.info("[forestcg] client cutscene aborted by server");
        teardown();
    }

    private static void teardown() {
        active = false;
        holding = false;
        holdProgress = 0;
        hintVisible = false;
        stopTheme();
        CutsceneSubtitleClient.terminateTypes(
                CutsceneSubtitleClient.TYPE_DIALOGUE_PLAYER,
                CutsceneSubtitleClient.TYPE_LYRIC,
                CutsceneSubtitleClient.TYPE_TITLE_MAIN,
                CutsceneSubtitleClient.TYPE_TITLE_NAME,
                CutsceneSubtitleClient.TYPE_DIM_CARD);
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

        // —— 异常自检 ——
        if (MC.player == null || !MC.player.isAlive() || MC.level == null) {
            onAbort();
            return;
        }

        // —— 相机跟随（服务端盔甲架锚点；机位由 cameraPose 计算）——
        if (!restored && cameraEntityId >= 0) {
            Entity cam = MC.level.getEntity(cameraEntityId);
            if (cam != null && MC.getCameraEntity() != cam) {
                MC.setCameraEntity(cam);
            } else if (cam == null && !cameraWarned && t < ForestTimeline.FADE_START) {
                cameraWarned = true;
                LOGGER.warn("[forestcg] camera entity not found; staying on player camera");
            }
        }

        // —— 自动前行 8 格 + 演出期玩家模型朝向锁定（至「恢复操作」）——
        if (!restored) {
            driveWalk(t);
        }

        // —— 开头维度标题卡（2026-12-11 新规：与画面同步渐亮 → 正中满显 3 秒 → 渐隐；
        //    「暗影森林」紫色无发光。forest 是目前唯一带两张标题卡的 CG：开头维度卡 + 末尾章节卡）——
        if (!dimCardTriggered) {
            dimCardTriggered = true;
            try {
                CutsceneSubtitleClient.registerDimCardStyle("#B18CFF");
                SrtSubtitleLoader.trigger("cg_forest", "dimcard",
                        CutsceneSubtitleClient.TYPE_DIM_CARD, ForestCutsceneClient::dimCardTable);
            } catch (Throwable ex) {
                LOGGER.warn("[forestcg] dim card trigger failed: {}", ex.toString());
            }
        }

        // —— 结尾标题（两段独立实例：金色主标题 / 白色章节名，各自按语言取轨）——
        if (!titleChTriggered && t >= ForestTimeline.TITLE) {
            titleChTriggered = true;
            triggerTitle(CutsceneLines.titleChapterTable(), CutsceneSubtitleClient.TYPE_TITLE_MAIN);
        }
        if (!titleNameTriggered && t >= ForestTimeline.TITLE_NAME) {
            titleNameTriggered = true;
            triggerTitle(CutsceneLines.titleNameTable(), CutsceneSubtitleClient.TYPE_TITLE_NAME);
        }

        // —— 提示可见性（按住空格期间锁定常显，松开后才渐隐；未交互则初始 5 秒后渐隐）——
        if (holding) {
            hintVisible = true;   // 按住期间提示锁定不消，保证长按进度条始终可见
        } else if (hintVisible
                && CutsceneClock.nowMillis() - hintShownAtMillis > ForestTimeline.HINT_VISIBLE_SECONDS * 1000L) {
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
        if (!restored && t >= ForestTimeline.RESTORE) {
            restored = true;
            finished = true;   // v1.8.7：自然结束同样在转场起点关闭跳过（渐亮/收黑边不属于剧情内部画面）
            releaseCamera();
            LOGGER.info("[forestcg] controls restored");
        }

        // —— 演出结束 ——
        if (t >= ForestTimeline.TITLE_END + 2.0) {
            stopTheme();                              // 2.2.7：播完即停剧情配乐（RECORDS 独立声道，幂等）
            CutsceneSubtitleClient.endSuppression();  // 2.2.7：结束即清压制余量，外部 BGM 恢复
            active = false;
            // v1.8.2：自然播完主动通知服务端回收运镜测试会话，
            // 避免「画面已恢复但仍判定演出进行中、新 CG 触发不了」的残留。
            NarrativePackets.INSTANCE.sendToServer(
                    new CutsceneClientFinishedPacket(Etbw2Narrative.CG_FOREST));
            LOGGER.info("[forestcg] client cutscene finished");
        }
    }

    private static void triggerTitle(sfmod.cinematic_subtitles.subtitle.SubtitleTable table, String type) {
        if (!CutsceneSubtitleClient.isBackendAvailable()) {
            return;
        }
        try {
            CutsceneSubtitleClient.registerAllStyles();
            // 2.2.7：不再显式 terminate —— 那会把同类型旧实例送进后端 fadingInstances 继续
            // 渲染（叠在新实例 + glow 8 向描边 = 白色噪点/多层重影）。标题样式已设为
            // IMMEDIATE_CLEAR，后端 trigger 原子替换旧实例时旧实例立即 TERMINATED，无残影。
            String style = CutsceneSubtitleClient.TYPE_TITLE_MAIN.equals(type)
                    ? "title_chapter" : "title_name";
            SrtSubtitleLoader.trigger("cg_forest", style, type, () -> table);
        } catch (Throwable t) {
            LOGGER.warn("[forestcg] title trigger failed: {}", t.toString());
        }
    }

    // ==================== 自动前行（0~2.5s，8 格） ====================

    /**
     * 前行段驱动：沿入场朝向每 tick 前进 {@value ForestTimeline#WALK_DISTANCE} /
     * ({@value ForestTimeline#WALK_DURATION} × 20) 格，全程 8 格、步行速度。
     *
     * <ul>
     *   <li>{@code Entity.move} 自带碰撞解析——<b>不会穿墙</b>，被挡住就地停下；</li>
     *   <li>每 tick 清空水平 deltaMovement——防止 {@code travel()} 二次位移
     *       （{@code move()} 会把位移写回 deltaMovement），速度精确可控；
     *       Y 分量保留，重力/落地照常；</li>
     *   <li>整场演出（至「恢复操作」）把玩家模型朝向锁定为入场朝向，与运镜前向基准一致。</li>
     * </ul>
     */
    private static void driveWalk(double t) {
        LocalPlayer player = MC.player;
        if (player == null || MC.level == null) {
            return;
        }
        if (t < ForestTimeline.WALK_DURATION) {
            double step = ForestTimeline.WALK_DISTANCE / (ForestTimeline.WALK_DURATION * 20.0);
            Vec3 dir = new Vec3(-Math.sin(walkYaw), 0.0, Math.cos(walkYaw));
            player.move(MoverType.SELF, dir.scale(step));
        }
        // 冻结水平漂移（冰面 / 击退 / 创造飞行惯性），不清 Y：重力与落地照常
        Vec3 velocity = player.getDeltaMovement();
        player.setDeltaMovement(0.0, velocity.y, 0.0);
        // 头部抽搐修复：walkYaw 是服务端下发的度数（player.getYRot()），不是弧度。
        // 旧版 *180/π 把头部设成超大角度，与 CutsceneInputLock 每帧钉死的归一化 lockYaw
        // 冲突，两处逐帧抢夺 yHeadRot/yBodyRot → 玩家头部持续抽搐。改为归一化度数，
        // 与 InputLock 锁定值同口径；俯仰不再在此设置，交由 InputLock 的 lockPitch 统一钉死，
        // 消除第二处 xRot 冲突。移动方向仍按原样用 walkYaw（不改运镜基准）。
        float yawDeg = net.minecraft.util.Mth.wrapDegrees(walkYaw);
        player.setYRot(yawDeg);
        player.setYHeadRot(yawDeg);
        player.setYBodyRot(yawDeg);
    }

    // ==================== 跳过 ====================

    private static void handleSkipInput(double t) {
        // 测试模式：长按空格随时结束运镜测试（SKIP_LOCK 只约束正式演出的标题框架段）
        if (finished || (!testMode && t >= ForestTimeline.SKIP_LOCK) || t < 0.5) {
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

    /**
     * 跳过：普通模式 = 瞬黑直切全黑段（服务端同步收尾：标记已播 + 还原）；
     * 测试模式 = 直接结束本地测试（包仅用于让服务端回收相机盔甲架）。
     */
    private static void doSkip() {
        LOGGER.info("[forestcg] skip: {}", testMode ? "restore transition (test)" : "restore transition");
        holding = false;
        holdProgress = 0;
        hintVisible = false;
        finished = true;   // v1.8.7：跳过触发瞬间立即禁用（渐亮转场期间不再响应空格）
        NarrativePackets.INSTANCE.sendToServer(new CutsceneSkipPacket());
        CutsceneSubtitleClient.terminateTypes(
                CutsceneSubtitleClient.TYPE_DIALOGUE_PLAYER,
                CutsceneSubtitleClient.TYPE_LYRIC);
        // 2.2.7：全模式统一退出过渡 —— 测试模式跳过不再瞬间 teardown（那样 active=false、
        // 覆盖层会话消失，「瞬黑→渐亮→收黑边」根本没机会渲染）。改为与正式模式一致地
        // 跳到 SKIP_TARGET(=RESTORE，渐亮起点)：覆盖层当帧全黑 → 1s 渐亮 + 同步收黑边，
        // RESTORE 门控同时移除相机锚点 / 切回玩家视角 / 恢复 UI 与自主操作。
        // finished=true 立即禁用长按空格跳过（按住中也会被中断）并让提示渐隐。
        // 服务端仍由 CutsceneSkipPacket 当帧回收会话、还原世界（时间 / 暗影之日）。
        stopTheme();                              // 2.2.7：跳过即停剧情配乐
        CutsceneSubtitleClient.endSuppression();  // 2.2.7：跳过即清压制余量，外部 BGM 恢复
        // 2.2.7：SKIP_TARGET 已改为 RESTORE（渐亮起点）——跳过瞬间 t 跳到该点，两个标题的
        // !xxxTriggered 守卫在同一 tick 同时成立，实现「跳过后章节标题同时显示 3s 再渐隐」；
        // 自动结束仍按 TITLE / TITLE_NAME 的 1s 间隔分开渐显（现状不变）。
        // 不可在跳过时重置这两个标志，否则标题会被二次触发。2.2.7 已把标题样式设为
        // IMMEDIATE_CLEAR 且不再显式 terminate，双重保证「同类型只画一份、不叠残影」。
        startNanos = CutsceneClock.nowNanos() - (long) (ForestTimeline.SKIP_TARGET * 1.0E9);
    }

    // ==================== 状态查询 ====================

    public static boolean isActive() {
        return active;
    }

    public static boolean isTestMode() {
        return testMode;
    }

    public static boolean locksInput() {
        return active && elapsedSeconds() < ForestTimeline.RESTORE;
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

    private static void startTheme() {
        stopTheme();
        try {
            // 中文系语言 → 《暗影笼罩》中文版（配合中文竖排歌词）；
            // 英文/日文等非中文版本 → 英文翻唱版（不叠加歌词字幕）。
            // 中文版音频缺失时自动回退到英文翻唱版，保证始终有配乐。
            boolean useCn = CutsceneSubtitleClient.isChineseFamilyLanguage() && cnThemeAudioAvailable();
            SoundEvent ev = useCn ? ModSounds.CHAPTER1_THEME_SONG_CN.get()
                    : ModSounds.CHAPTER1_THEME_SONG_EN.get();
            themeInstance = new CutsceneThemeInstance(ev);
            MC.getSoundManager().play(themeInstance);
            LOGGER.info("[forestcg] theme song started (chinese-family={}, cn-audio={}, use-cn={})",
                    CutsceneSubtitleClient.isChineseFamilyLanguage(), cnThemeAudioAvailable(), useCn);
        } catch (Throwable th) {
            LOGGER.warn("[forestcg] theme song failed to start: {}", th.toString());
        }
    }

    /** 中文版主题曲音频（chapter1_theme_song_cn.ogg）是否已打包进资源；未就绪则回退英文翻唱版。 */
    private static boolean cnThemeAudioAvailable() {
        try {
            return MC.getResourceManager()
                    .getResource(new ResourceLocation(Etbw2Narrative.MOD_ID, "sounds/chapter1_theme_song_cn.ogg"))
                    .isPresent();
        } catch (Throwable t) {
            return false;
        }
    }

    private static void stopTheme() {
        if (themeInstance != null) {
            try {
                MC.getSoundManager().stop(themeInstance);
            } catch (Throwable ignored) {
            }
            themeInstance = null;
        }
    }

    // ==================== 电影机位（森林初见 · 多机位分镜切换） ====================

    /**
     * 多机位分镜：把整场运镜拆成若干「机位」（每段一个固定视角），段间<b>硬切</b>（不再把单台相机
     * 从 A 点连续推到 B 点跟拍），像影视剧那样多镜头分镜切换。每个机位自带一段极轻微的推/移
     * （posA→posB），仅作镜头「呼吸感」，不改变段间硬切的剪辑节奏。
     * 机位基准为玩家前行后的静止点 {@link #playerRef}，全程稳定不抖；绝不低于玩家脚底由
     * {@link CutsceneCameraController} 统一钳制。
     */
    private record Shot(double at, double dur, Vec3 posA, Vec3 lookA, Vec3 posB, Vec3 lookB) {
    }

    /** 相对基准点按「前向 F / 右向 R / 上」偏移得到世界坐标。 */
    private static Vec3 rel(Vec3 base, Vec3 F, Vec3 R, double fx, double fy, double fz) {
        return base.add(F.scale(fx)).add(R.scale(fz)).add(0, fy, 0);
    }

    /**
     * 构建六段机位表（按 at 升序）。fx>0 = 朝玩家前方，fx<0 = 在玩家身后（标准第三人称机位）；
     * fz>0 = 玩家右方。所有机位均相对 {@code P}（玩家静止点）计算，稳定不随运镜漂移。
     */
    private static List<Shot> buildForestShots(Vec3 P, Vec3 F, Vec3 R) {
        List<Shot> s = new ArrayList<>();
        // ① 0~8s    越肩跟拍（身后稍右、头部高度，缓推向玩家）
        s.add(new Shot(0.0, 8.0,
                rel(P, F, R, -3.0, 1.7, 0.8), rel(P, F, R, 6.0, 1.5, 0),
                rel(P, F, R, -2.0, 1.9, 1.4), rel(P, F, R, 7.0, 1.5, 0)));
        // ② 8~18s   低角度侧广（左侧拉开 + 微升）
        s.add(new Shot(8.0, 10.0,
                rel(P, F, R, -3.5, 1.8, -2.5), rel(P, F, R, 5.0, 1.5, 0),
                rel(P, F, R, -2.3, 2.6, -0.5), rel(P, F, R, 7.0, 1.6, 0)));
        // ③ 18~28s  低角仰看树冠
        s.add(new Shot(18.0, 10.0,
                rel(P, F, R, -2.2, 1.0, 1.2), rel(P, F, R, 3.0, 7.5, 0),
                rel(P, F, R, -2.0, 1.6, 1.5), rel(P, F, R, 3.0, 6.5, 0)));
        // ④ 28~36.2s 玩家面部特写（3/4，贴近）；v1.8.6c：为抬升镜头让位，收在歌词
        //    「终结这场 黑色洪流」（36.2s）起句处
        s.add(new Shot(28.0, 8.2,
                rel(P, F, R, 3.2, 1.3, 0.6), rel(P, F, R, 0.0, 1.5, 0),
                rel(P, F, R, 2.8, 1.5, 0.9), rel(P, F, R, 0.0, 1.5, 0)));
        // ⑤ 36.2~42.2s 后拉升高收尾（v1.8.6c：原 38~48s 广角 + 48~53s 抬升合并前移——
        //    从歌词「终结这场 黑色洪流」起句开始缓缓抬高，持续 6s 运动到 42.2s 结束，
        //    再保持 1.2s 至渐黑（FADE_START=43.4），全片在主题曲结束前收束，不再拖尾）
        s.add(new Shot(36.2, 6.0,
                rel(P, F, R, -3.4, 1.8, -1.0), rel(P, F, R, 8.0, 1.6, 0),
                rel(P, F, R, -6.0, 4.2, 0), rel(P, F, R, 7.0, 1.6, 0)));
        return s;
    }

    /**
     * 当前时间轴对应的机位：按时间选段（段间硬切），段内从 posA 缓动到 posB（仅作呼吸感）。
     * 运镜结束（CAMERA_END）返回 null，交还相机控制，避免结尾窗口 NPE。
     */
    @Nullable
    public static CutsceneSession.CameraPose cameraPose(double t) {
        if (SHOTS.isEmpty() || t >= ForestTimeline.CAMERA_END) {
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
     * 「暗影森林」维度卡内嵌兜底表（紫色、无发光；2026-12-11 新规：开头叠加，
     * 与画面同步渐亮 → 正中满显 3 秒 → 渐隐，0 → 4.1s）。
     */
    private static sfmod.cinematic_subtitles.subtitle.SubtitleTable dimCardTable() {
        sfmod.cinematic_subtitles.subtitle.SubtitleTable.Builder b =
                sfmod.cinematic_subtitles.subtitle.SubtitleTable.builder()
                        .id("dim_card")
                        .type(CutsceneSubtitleClient.TYPE_DIM_CARD);
        b.language("zh_cn");
        b.add(0.0, 4.1, sfmod.cinematic_subtitles.subtitle.SubtitleText.literal("暗影森林"), null);
        b.language("zh_tw");
        b.add(0.0, 4.1, sfmod.cinematic_subtitles.subtitle.SubtitleText.literal("暗影森林"), null);
        b.language("lzh");
        b.add(0.0, 4.1, sfmod.cinematic_subtitles.subtitle.SubtitleText.literal("暗影之林"), null);
        b.language("en_us");
        b.add(0.0, 4.1, sfmod.cinematic_subtitles.subtitle.SubtitleText.literal("Shadow Forest"), null);
        b.language("ja_jp");
        b.add(0.0, 4.1, sfmod.cinematic_subtitles.subtitle.SubtitleText.literal("暗影の森"), null);
        return b.build();
    }
}
