package sfmod.etbw2.narrative.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.cutscene.CgSharedParams;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.cutscene.Plot3Lines;
import sfmod.etbw2.narrative.cutscene.Plot3Timeline;
import sfmod.etbw2.narrative.network.CutsceneSkipPacket;
import sfmod.etbw2.narrative.network.NarrativePackets;
import sfmod.etbw2.narrative.network.CutsceneClientFinishedPacket;
import sfmod.etbw2.narrative.network.Plot3CutsceneStartPacket;
import sfmod.etbw2.narrative.network.Plot3ScenePacket;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * plot3cg（幽邃黑暗 · deeperdarker）客户端演出驱动 v2（2.2.10 穿插式实装）：
 * 以收到 {@link Plot3CutsceneStartPacket} 的时刻为 0 点驱动确定性时间轴。
 *
 * <p><b>穿插式机位</b>（对齐预览器 plot3cg 定稿）：12 段分镜表带「帧」标记——
 * 剧情帧（咒翼灵骸击杀点轴）/ 城市帧（回响传送门锚点，服务端 {@code Plot3SceneStage}
 * 定位后经 {@code Plot3ScenePacket} 下发）/ 迷宫帧（混沌刷怪笼锚点）；镜头表给出
 * 场景局部坐标，{@link #cameraPose} 按段选择帧映射到真实坐标，段边界硬切（零覆盖瞬切）。
 * 实景未就绪的段自动降级：展示段 → 剧情帧宽景，⑨ 段 → 城市帧传送门推近。</p>
 *
 * <p><b>无章节标题卡</b>（plot3 是过渡引导非转章节点）：154 渐黑 / 157 全黑 → 保持黑屏
 * 至 160 结束；跳过落 155.4（黑屏窗口内），154 后跳过失效。</p>
 *
 * <p>BGM 临时借用 deeperdarker 维度音乐（软依赖安全）。测试模式
 * （{@code /etbw2 play_cg plot3cg}）：以当前坐标播放整套机位编排（不做实景选址，
 * 城市帧/迷宫帧全部降级为剧情帧）。</p>
 */
@OnlyIn(Dist.CLIENT)
public final class Plot3CutsceneClient {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);
    private static final Minecraft MC = Minecraft.getInstance();

    /** 借用的 deeperdarker 维度 BGM（幽黯之渊 · deeplands）。同维度另两首可选：
     *  {@code music.otherside.echoing_forest}（回响森林）、{@code music.otherside.overcast_columns}（阴云石柱）。 */
    private static final ResourceLocation DEEPERDARKER_MUSIC =
            new ResourceLocation("deeperdarker", "music.otherside.deeplands");

    // ---- 帧定义（场景局部坐标 → 真实坐标的映射基准） ----
    private static final int FRAME_STORY = 0;    // 剧情帧：咒翼灵骸单人近景（⑩执念散去用）
    private static final int FRAME_CITY = 1;     // 城市帧：回响传送门锚点
    private static final int FRAME_LAB = 2;      // 迷宫帧：混沌刷怪笼锚点
    private static final int FRAME_SHOULDER = 3; // 越肩帧：玩家背影 + 咒翼灵骸同框（①③⑤⑦ 在场对话）

    /** 会话视图（供覆盖层 / 输入锁 / 镜头控制器查询）。 */
    public static final CutsceneSession SESSION = new CutsceneSession() {
        @Override
        public boolean isActive() {
            return active;
        }

        @Override
        public double elapsedSeconds() {
            return Plot3CutsceneClient.elapsedSeconds();
        }

        @Override
        public boolean isHintVisible() {
            return Plot3CutsceneClient.hintVisible;
        }

        @Override
        public float hintAlpha() {
            return Plot3CutsceneClient.hintAlpha;
        }

        @Override
        public float holdProgress() {
            return Plot3CutsceneClient.holdProgress;
        }

        @Override
        public double restoreAt() {
            return Plot3Timeline.RESTORE;
        }

        @Override
        public double fadeStartAt() {
            return Plot3Timeline.FADE_START;
        }

        @Override
        public double fullBlackAt() {
            return Plot3Timeline.FULL_BLACK;
        }

        @Override
        public double endAt() {
            return Plot3Timeline.TITLE_END;
        }

        @Override
        public double skipLockAt() {
            return Plot3Timeline.SKIP_LOCK;
        }

        @Override
        public CutsceneSession.CameraPose cameraPose(double t) {
            return Plot3CutsceneClient.cameraPose(t);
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
    private static boolean cameraWarned;

    private static boolean restored;
    private static boolean finished;

    // ---- 构图帧锚点（服务端下发） ----
    private static Vec3 storyBase = Vec3.ZERO;   // 咒翼灵骸基座（演出开始时）
    private static Vec3 storyF = new Vec3(0, 0, 1); // 玩家→BOSS 水平单位向量
    private static boolean cityOk;
    @Nullable private static Vec3 cityPortal;    // 回响传送门锚点
    @Nullable private static Vec3 cityF;         // 传送门 → 城市内部 水平单位向量
    private static boolean labOk;
    @Nullable private static Vec3 labCore;       // 混沌刷怪笼核心锚点
    @Nullable private static Vec3 labF;          // 迷宫中心 → 刷怪笼 水平单位向量

    private static List<Shot> SHOTS = List.of();

    @Nullable
    private static CutsceneThemeInstance themeInstance;

    private static boolean hintVisible;
    private static long hintShownAtMillis;
    private static float hintAlpha;
    private static boolean holding;
    private static long holdStartMillis;
    private static float holdProgress;

    private Plot3CutsceneClient() {
    }

    // ==================== 开始 / 场景包 / 中止 ====================

    public static void onStart(Plot3CutsceneStartPacket packet) {
        active = true;
        testMode = false;
        finished = false;
        restored = false;
        cameraEntityId = packet.cameraEntityId();
        startNanos = CutsceneClock.nowNanos();
        // 剧情帧锚点（击杀点的咒翼灵骸 + 玩家→BOSS 轴）
        storyBase = new Vec3(packet.bossX(), packet.bossY(), packet.bossZ());
        Vec3 f = new Vec3(packet.storyFx(), 0, packet.storyFz());
        storyF = f.lengthSqr() > 1.0E-6 ? f.normalize() : new Vec3(0, 0, 1);
        cityOk = false;
        labOk = false;
        cityPortal = null;
        cityF = null;
        labCore = null;
        labF = null;
        rebuildShots();
        // 实景段（地下城市 / 迷宫）钳制旁路：机位为服务端定位的绝对坐标，
        // WORLD_SURFACE 高度图会把地下机位顶到地表（同 plot4 实景段口径）
        CutsceneClient.setUndergroundSceneActive(true);
        showHint();
        CutsceneSubtitleClient.beginSuppression(packet.suppressSeconds());
        startTheme();
        try {
            CutsceneSubtitleClient.registerAllStyles();
            if (CutsceneSubtitleClient.isBackendAvailable()) {
                CutsceneSubtitleClient.terminateOwned();
                SrtSubtitleLoader.trigger("cg_plot3", "dialogue", CutsceneSubtitleClient.TYPE_DIALOGUE, Plot3Lines::dialogueTable);
            } else {
                LOGGER.warn("[plot3cg] cinematic_subtitles missing — cutscene subtitles unavailable");
            }
        } catch (Throwable t) {
            LOGGER.warn("[plot3cg] subtitle trigger failed: {}", t.toString());
        }
        LOGGER.info("[plot3cg] client cutscene started (camera={} boss={})", cameraEntityId, storyBase);
    }

    /** 实景舞台状态包：锚点 / 降级标志 / 跨维度相机换锚。 */
    public static void onScenePacket(Plot3ScenePacket packet) {
        if (!active) {
            return;
        }
        if (packet.cameraId() > 0) {
            cameraEntityId = packet.cameraId();
        }
        cityOk = packet.cityOk();
        cityPortal = packet.portalAnchor();
        cityF = packet.cityF();
        labOk = packet.labOk();
        labCore = packet.spawnerAnchor();
        labF = packet.labF();
        rebuildShots();
        LOGGER.info("[plot3cg] scene packet applied (cityOk={} labOk={} camId={})",
                cityOk, labOk, packet.cameraId());
    }

    /** 测试模式开始（{@code /etbw2 play_cg plot3cg}）：以当前坐标播放整套机位（不做实景选址）。 */
    public static void onTestStart(int cameraEntityId, int suppressSeconds, float entryYaw) {
        active = true;
        testMode = true;
        finished = false;
        restored = false;
        Plot3CutsceneClient.cameraEntityId = cameraEntityId;
        startNanos = CutsceneClock.nowNanos();
        LocalPlayer p = MC.player;
        Vec3 base = p != null ? p.position() : Vec3.ZERO;
        storyBase = base;
        Vec3 f0 = new Vec3(-Math.sin(entryYaw), 0, Math.cos(entryYaw));
        storyF = f0.lengthSqr() > 1.0E-6 ? f0.normalize() : new Vec3(0, 0, 1);
        cityOk = false;
        labOk = false;
        cityPortal = null;
        cityF = null;
        labCore = null;
        labF = null;
        rebuildShots();
        CutsceneClient.setUndergroundSceneActive(true);
        showHint();
        CutsceneSubtitleClient.beginSuppression(suppressSeconds);
        startTheme();
        try {
            CutsceneSubtitleClient.registerAllStyles();
            if (CutsceneSubtitleClient.isBackendAvailable()) {
                CutsceneSubtitleClient.terminateOwned();
                SrtSubtitleLoader.trigger("cg_plot3", "dialogue", CutsceneSubtitleClient.TYPE_DIALOGUE, Plot3Lines::dialogueTable);
            }
        } catch (Throwable t) {
            LOGGER.warn("[plot3cg][test] subtitle trigger failed: {}", t.toString());
        }
        LOGGER.info("[plot3cg][test] cutscene test started (camera={} yaw={})", cameraEntityId, entryYaw);
    }

    /** 服务端中止（玩家死亡/掉线等）：立即还原。 */
    public static void onAbort() {
        if (!active) {
            return;
        }
        LOGGER.info("[plot3cg] client cutscene aborted by server");
        teardown();
    }

    private static void teardown() {
        active = false;
        holding = false;
        holdProgress = 0;
        hintVisible = false;
        CutsceneClient.setUndergroundSceneActive(false);
        stopTheme();
        CutsceneSubtitleClient.terminateTypes(
                CutsceneSubtitleClient.TYPE_DIALOGUE,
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
            } else if (cam == null && !cameraWarned && t < Plot3Timeline.FADE_START) {
                cameraWarned = true;
                LOGGER.warn("[plot3cg] camera entity not found; staying on player camera");
            }
        }

        if (holding) {
            hintVisible = true;
        } else if (hintVisible
                && CutsceneClock.nowMillis() - hintShownAtMillis > Plot3Timeline.HINT_VISIBLE_SECONDS * 1000L) {
            hintVisible = false;
        }
        float alphaTarget = hintVisible ? 1.0F : 0.0F;
        hintAlpha += (alphaTarget - hintAlpha) * 0.2F;
        if (Math.abs(alphaTarget - hintAlpha) < 1.0E-3F) {
            hintAlpha = alphaTarget;
        }

        handleSkipInput(t);

        if (!restored && t >= Plot3Timeline.RESTORE) {
            restored = true;
            finished = true;   // 转场起点关闭跳过（黑屏收尾不属于剧情内部画面）
            releaseCamera();
            LOGGER.info("[plot3cg] controls restored (blackout tail)");
        }

        if (t >= Plot3Timeline.TITLE_END + 2.0) {
            stopTheme();                              // 播完即停剧情配乐
            CutsceneSubtitleClient.endSuppression();  // 结束即清压制余量
            active = false;
            CutsceneClient.setUndergroundSceneActive(false);
            // 自然播完主动通知服务端回收运镜测试会话
            NarrativePackets.INSTANCE.sendToServer(
                    new CutsceneClientFinishedPacket(Etbw2Narrative.CG_PLOT3));
            LOGGER.info("[plot3cg] client cutscene finished");
        }
    }

    // ==================== 跳过 ====================

    private static void handleSkipInput(double t) {
        if (finished || (!testMode && t >= Plot3Timeline.SKIP_LOCK) || t < 0.5) {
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
        LOGGER.info("[plot3cg] skip: {}", testMode ? "blackout tail (test)" : "blackout tail");
        holding = false;
        holdProgress = 0;
        hintVisible = false;
        finished = true;   // 跳过触发瞬间立即禁用长按空格
        NarrativePackets.INSTANCE.sendToServer(new CutsceneSkipPacket());
        CutsceneSubtitleClient.terminateTypes(CutsceneSubtitleClient.TYPE_DIALOGUE);
        // 跳过 → 落到 SKIP_TARGET（全黑窗口内）：覆盖层当帧全黑 → 保持黑屏至结束
        stopTheme();
        CutsceneSubtitleClient.endSuppression();
        startNanos = CutsceneClock.nowNanos() - (long) (Plot3Timeline.SKIP_TARGET * 1.0E9);
    }

    // ==================== 状态查询 ====================

    public static boolean isActive() {
        return active;
    }

    public static boolean isTestMode() {
        return testMode;
    }

    public static boolean locksInput() {
        return active && elapsedSeconds() < Plot3Timeline.RESTORE;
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

    /** 借用的 deeperdarker 维度 BGM：反射构造 SoundEvent（deeperdarker 未加载时静默失败）。 */
    private static void startTheme() {
        stopTheme();
        try {
            SoundEvent borrowed = SoundEvent.createVariableRangeEvent(DEEPERDARKER_MUSIC);
            themeInstance = new CutsceneThemeInstance(borrowed);
            MC.getSoundManager().play(themeInstance);
            LOGGER.info("[plot3cg] borrowed deeperdarker BGM started ({})", DEEPERDARKER_MUSIC);
        } catch (Throwable th) {
            LOGGER.warn("[plot3cg] borrowed BGM failed to start (deeperdarker absent?): {}", th.toString());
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

    // ==================== 穿插式多机位分镜 ====================

    private record Shot(double at, double dur, int frame,
                        Vec3 pa, Vec3 la, Vec3 pb, Vec3 lb, String nm) {
    }

    /** 场景局部坐标（预览器定稿）→ 穿插机位表。段边界硬切，段内 lerp 呼吸感。 */
    private static void rebuildShots() {
        List<Shot> s = new ArrayList<>();
        // ① 在场对话：玩家越肩视角，玩家背影 + 咒翼灵骸同框
        s.add(new Shot(0, 12, FRAME_SHOULDER,
                v(-3.2, 1.7, 4), v(0, 2.4, -2), v(-2.1, 1.9, 2.5), v(0, 2.6, -2), "① 越肩·对话起"));
        // ② 穿插展示：场景搜寻 → 远古城市入口
        s.add(new Shot(12, 14, FRAME_CITY,
                v(-1, 1.7, 5), v(0, 1.5, -8), v(0.5, 1.7, 3.5), v(0, 1.5, -10), "② 穿插·城市入口"));
        // ③ 剧情：咒翼灵骸面部特写
        s.add(new Shot(26, 12, FRAME_STORY,
                v(-2.6, 3.8, 0.5), v(0, 4.2, -2), v(-2, 3.9, 0), v(0, 4.2, -2), "③ 剧情·特写"));
        // ④ 穿插展示：城市主街 / 尖啸器（不触发）
        s.add(new Shot(38, 16, FRAME_CITY,
                v(0, 2, -10), v(0, 1.5, -24), v(0, 1.8, -14), v(0, 1.5, -26), "④ 穿插·主街/尖啸器"));
        // ⑤ 在场对话：越肩环绕推进，玩家与 BOSS 持续同框
        s.add(new Shot(54, 12, FRAME_SHOULDER,
                v(3, 2, 3), v(0, 2.4, -2), v(-3, 2.2, 3), v(0, 2.4, -2), "⑤ 越肩·环绕推进"));
        // ⑥ 穿插展示：坚守者剪影 / 深渊之心特写
        s.add(new Shot(66, 14, FRAME_CITY,
                v(2, 1.5, -16), v(0, 2, -20), v(1.5, 1.6, -17), v(0, 2, -21), "⑥ 穿插·剪影/深渊之心"));
        // ⑦ 在场对话：越肩收尾，玩家与 BOSS 同框渐收
        s.add(new Shot(80, 14, FRAME_SHOULDER,
                v(0, 6, 4), v(0, 1, -2), v(0, 5, 0), v(0, 1.5, -2), "⑦ 越肩·收尾"));
        // ⑧ 穿插展示：传送门中景（不激活）+ 坚守者演示入场→击杀→掉深渊之心
        s.add(new Shot(94, 44, FRAME_CITY,
                v(0, 2, -12), v(0, 2.2, -18), v(0, 6, -4), v(0, 1.5, -18), "⑧ 穿插·传送门/坚守者演示"));
        // ⑨ 跨维度特写：幽黯维度迷宫混沌刷怪笼近景正对（零覆盖瞬切）
        s.add(new Shot(138, 8, FRAME_LAB,
                v(0, 2.5, 7.4), v(0, 2.0, 0), v(0, 2.25, 4.8), v(0, 2.0, 0), "⑨ 跨维度·混沌刷怪笼"));
        // ⑩ 切回收尾：零覆盖瞬切回咒翼灵骸，执念散去（上浮淡出 + 缓拉远）
        s.add(new Shot(146, 8, FRAME_STORY,
                v(0, 2.9, 4.6), v(0, 3.0, -2), v(0, 3.6, 7.8), v(0, 3.2, -2), "⑩ 切回·执念散去"));
        SHOTS = List.copyOf(s);
    }

    private static Vec3 v(double x, double y, double z) {
        return new Vec3(x, y, z);
    }

    @Nullable
    public static CutsceneSession.CameraPose cameraPose(double t) {
        if (SHOTS.isEmpty() || t >= Plot3Timeline.FADE_START) {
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
        Vec3 localPos = shot.pa().lerp(shot.pb(), lt);
        Vec3 localLook = shot.la().lerp(shot.lb(), lt);
        Vec3 pos = mapFrame(shot.frame(), localPos);
        Vec3 look = mapFrame(shot.frame(), localLook);
        if (pos == null || look == null) {
            return null;
        }
        return new CutsceneSession.CameraPose(pos, look);
    }

    /**
     * 帧映射：场景局部坐标 → 真实世界坐标（机位与 look 用同一映射，构图关系与预览器一致）。
     * <ul>
     *   <li>剧情帧：原点 = 咒翼灵骸基座；scene (x, y, z) → base + F·(z+2) + R·x + (0, y−0.4, 0)
     *       （scene (0,2.4,−2) ≈ BOSS 眼位 +2.0，与预览器剧情场景对齐）；</li>
     *   <li>城市帧：原点 = 回响传送门锚点；scene (x, y, z) → portal + F·(z+18) + R·x + (0, y−2.5, 0)
     *       （scene 传送门位于 (0, 2.2, −18)）；</li>
     *   <li>迷宫帧：原点 = 混沌刷怪笼核心；scene (x, y, z) → core + F·z + R·x + (0, y−2.5, 0)
     *       （scene 核心位于 (0, 2.0, 0)，look (0,2,0) 恰好锁在核心上）。</li>
     * </ul>
     * 实景未就绪的降级：城市帧/迷宫帧 → 剧情帧（show 段改用宽景构图，⑨ 段留在原地缓推）。
     */
    @Nullable
    private static Vec3 mapFrame(int frame, Vec3 local) {
        switch (frame) {
            case FRAME_CITY -> {
                if (cityOk && cityPortal != null && cityF != null) {
                    Vec3 R = right(cityF);
                    return cityPortal
                            .add(cityF.scale(local.z + 18))
                            .add(R.scale(local.x))
                            .add(0, local.y - 2.5, 0);
                }
                return mapStoryWide(local);
            }
            case FRAME_SHOULDER -> {
                // 玩家越肩视角：相机在玩家肩后（沿 -storyF），越过玩家看向 BOSS——玩家背影与 BOSS 同框。
                // local.z>0 = 相机位（玩家身后距离），local.z<0 = 看向点（BOSS 上身）；local.x = 肩侧偏移。
                Vec3 R = right(storyF);
                if (local.z >= 0) {
                    // 相机：storyBase − F·(3 + z·0.3) + R·(x·0.25) + 抬高
                    return storyBase
                            .add(storyF.scale(-(3.0 + local.z * 0.3)))
                            .add(R.scale(local.x * 0.25))
                            .add(0, 1.55 + local.y * 0.16, 0);
                }
                // 看向 BOSS 上身（越肩视线越过玩家落在 BOSS 上）
                return storyBase
                        .add(storyF.scale(local.z * 0.15))
                        .add(R.scale(local.x * 0.25))
                        .add(0, 1.15 + local.y * 0.44, 0);
            }
            case FRAME_LAB -> {
                if (labOk && labCore != null && labF != null) {
                    Vec3 R = right(labF);
                    return labCore
                            .add(labF.scale(local.z))
                            .add(R.scale(local.x))
                            .add(0, local.y - 2.5, 0);
                }
                // ⑨ 降级：城市就绪 → 传送门近景缓推；否则 → 剧情帧原地缓推
                if (cityOk && cityPortal != null && cityF != null) {
                    Vec3 R = right(cityF);
                    return cityPortal
                            .add(cityF.scale(local.z + 12))
                            .add(R.scale(local.x))
                            .add(0, local.y - 1.8, 0);
                }
                return mapStory(local);
            }
            default -> {
                return mapStory(local);
            }
        }
    }

    /** 剧情帧映射（近景构图，scene (0,2.4,−2) ≈ BOSS 眼位）。 */
    private static Vec3 mapStory(Vec3 local) {
        Vec3 R = right(storyF);
        return storyBase
                .add(storyF.scale(local.z + 2))
                .add(R.scale(local.x))
                .add(0, local.y - 0.4, 0);
    }

    /** 实景未就绪时的降级宽景：拉远 + 抬高，把击杀点环境收进画面。 */
    private static Vec3 mapStoryWide(Vec3 local) {
        Vec3 R = right(storyF);
        return storyBase
                .add(storyF.scale(14 + local.z * 0.2))
                .add(R.scale(local.x * 0.8))
                .add(0, local.y + 6.0, 0);
    }

    private static Vec3 right(Vec3 f) {
        return new Vec3(-f.z, 0, f.x);
    }

}
