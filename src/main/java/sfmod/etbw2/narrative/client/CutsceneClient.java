/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  com.mojang.blaze3d.platform.InputConstants
 *  javax.annotation.Nullable
 *  net.minecraft.client.Minecraft
 *  net.minecraft.client.resources.sounds.SoundInstance
 *  net.minecraft.core.BlockPos
 *  net.minecraft.resources.ResourceLocation
 *  net.minecraft.sounds.SoundEvent
 *  net.minecraft.world.entity.Entity
 *  net.minecraft.world.entity.Entity$RemovalReason
 *  net.minecraft.world.entity.EntityType
 *  net.minecraft.world.level.Level
 *  net.minecraft.world.level.levelgen.Heightmap$Types
 *  net.minecraft.world.phys.Vec3
 *  net.minecraftforge.api.distmarker.Dist
 *  net.minecraftforge.api.distmarker.OnlyIn
 *  net.minecraftforge.registries.ForgeRegistries
 *  org.slf4j.Logger
 *  org.slf4j.LoggerFactory
 *  sfmod.etbw2.narrative.ModSounds
 *  sfmod.etbw2.narrative.cutscene.CutsceneLines
 *  sfmod.etbw2.narrative.cutscene.CutsceneTimeline
 *  sfmod.etbw2.narrative.network.CutsceneClientFinishedPacket
 *  sfmod.etbw2.narrative.network.CutscenePreloadPacket
 *  sfmod.etbw2.narrative.network.CutsceneSkipPacket
 *  sfmod.etbw2.narrative.network.CutsceneStartPacket
 *  sfmod.etbw2.narrative.network.ForestWarmupReadyPacket
 *  sfmod.etbw2.narrative.network.NarrativePackets
 *  sfmod.etbw2.narrative.network.Plot1SceneTeleportPacket
 */
package sfmod.etbw2.narrative.client;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.ModSounds;
import sfmod.etbw2.narrative.client.CutsceneClock;
import sfmod.etbw2.narrative.client.CutsceneSession;
import sfmod.etbw2.narrative.client.CutsceneSubtitleClient;
import sfmod.etbw2.narrative.client.CutsceneThemeInstance;
import sfmod.etbw2.narrative.client.SrtSubtitleLoader;
import sfmod.etbw2.narrative.cutscene.CutsceneLines;
import sfmod.etbw2.narrative.cutscene.CutsceneTimeline;
import sfmod.etbw2.narrative.network.CutsceneClientFinishedPacket;
import sfmod.etbw2.narrative.network.CutscenePreloadPacket;
import sfmod.etbw2.narrative.network.CutsceneSkipPacket;
import sfmod.etbw2.narrative.network.CutsceneStartPacket;
import sfmod.etbw2.narrative.network.ForestWarmupReadyPacket;
import sfmod.etbw2.narrative.network.NarrativePackets;
import sfmod.etbw2.narrative.network.Plot1SceneTeleportPacket;
import sfmod.etbw2.narrative.network.Plot1WarpPacket;
import sfmod.etbw2.narrative.network.Plot1WarpRequestPacket;

@OnlyIn(value=Dist.CLIENT)
public final class CutsceneClient {
    private static final Logger LOGGER = LoggerFactory.getLogger((String)"etbw2_narrative");
    private static final Minecraft MC = Minecraft.getInstance();
    public static final CutsceneSession SESSION = new CutsceneSession(){

        @Override
        public boolean isActive() {
            return active;
        }

        @Override
        public double elapsedSeconds() {
            return CutsceneClient.elapsedSeconds();
        }

        @Override
        public boolean isHintVisible() {
            return hintVisible;
        }

        @Override
        public float hintAlpha() {
            return hintAlpha;
        }

        @Override
        public float holdProgress() {
            return holdProgress;
        }

        @Override
        public double restoreAt() {
            return 194.5;
        }

        @Override
        public double fadeStartAt() {
            return 192.0;
        }

        @Override
        public double fullBlackAt() {
            return 193.2;
        }

        @Override
        public double endAt() {
            return 198.0;
        }

        @Override
        public double skipLockAt() {
            return 192.0;
        }

        @Override
        public CutsceneSession.CameraPose cameraPose(double t) {
            return CutsceneClient.cameraPose(t);
        }

        @Override
        public boolean isTestMode() {
            return testMode;
        }
    };
    private static volatile boolean active;
    private static boolean testMode;
    private static long startNanos;
    private static int bossEntityId;
    private static int cameraEntityId;
    @Nullable
    private static Vec3 villageAnchor;
    private static boolean cameraWarned;
    private static int villagerEntityId;
    private static String villagerEntityType;
    private static boolean villagerGhostSpawned;
    private static boolean villagerPresenceLogged;
    @Nullable
    private static Vec3 villagerSpawnPos;
    private static float villageFacingYaw;
    @Nullable
    private static Vec3 villagerCameraClose;
    @Nullable
    private static Vec3 villagerCameraWide;
    private static volatile boolean villagerShotClampBypass;
    private static int crabEntityId;
    @Nullable
    private static Vec3 crabSpawnPos;
    private static int commanderEntityId;
    @Nullable
    private static Vec3 commanderSpawnPos;
    private static int trollBossEntityId;
    @Nullable
    private static Vec3 trollAltarPos;
    @Nullable
    private static Vec3 forestArenaCenter;
    private static double forestGroundY;
    private static int warmupToken;
    private static int warmupCheckTick;
    private static boolean preloading;
    private static float cinematicFov;
    private static volatile boolean villageSceneActive;
    private static volatile boolean undergroundSceneActive;

    // ===== 2.2.8_pre8：跨维度客户端主导传送 + 黑幕状态机（照抄 etbw4 build 14009）=====
    /** 幕布握手 token（服务端 ENGAGE 下发，请求时原样回传）。 */
    private static int warpToken;
    /** 黑幕是否全程活跃（等价 etbw4 的 lockInput=phase!=0）：拦屏/输入锁/避免 respawn abort 全靠它。 */
    private static volatile boolean warpCurtainActive;
    /** 幕布阶段：0 idle / 1 DEPART 盖幕 / 2 LANDING 满幕等地形 / 3 RESTORE 渐亮。 */
    private static int warpCurtainPhase;
    /** 当前阶段（Plot1WarpPacket.STAGE_*），仅去程。 */
    private static int warpStage;
    /** 每阶段仅发一次 C2S 请求。 */
    private static boolean warpRequestSent;
    /** 黑幕 alpha 0..1（渲染用，纯黑）。 */
    private static volatile float warpCurtainAlpha;
    /** 落地落点（LAND 携带），区块就绪门取中心。 */
    @Nullable
    private static Vec3 warpLandPos;
    /** 进入 RESTORE 的时钟（CutsceneClock.nowNanos），驱动 0.8s 渐亮。 */
    private static long warpLandNanos;
    /** DEPART 盖幕起始时钟，驱动 ~0.4s 盖满。 */
    private static long warpCurtainStartNanos;
    /** 跳过：跳过发生在去程幕布中时，服务端补发 LAND(SKIP) 后走快渐亮 + 3s 兜底。 */
    private static boolean warpSkipFading;
    private static long warpSkipAtNanos;
    /** skip 快渐亮时：服务端 LAND(SKIP) 是否已到达（到达即渐亮，3s 兜底强制）。 */
    private static boolean warpLandReceived;
    /**
     * 2.3.1：LAND 携带的<b>目标维度</b> id（null=不带）。揭幕硬条件：客户端
     * {@code MC.level.dimension()} 已切到该维度（原版 respawn 完成、渲染目标已由
     * 原版自动切换）。零 LevelRenderer 干预，对 Embeddium/Sodium 完全兼容。
     */
    @Nullable
    private static String warpLandDim;

    @Nullable
    private static Vec3 villageShotOffset;
    private static Vec3 playerRef;
    private static Vec3 bossRef;
    private static Vec3 dirRef;
    private static Vec3 perpRef;
    private static Vec3 vdirRef;
    private static List<Shot> SHOTS;
    private static List<Shot> QUEEN_DIALOGUE_SHOTS;
    private static boolean restored;
    private static boolean finished;
    private static boolean hintVisible;
    private static long hintShownAtMillis;
    private static float hintAlpha;
    private static boolean holding;
    private static long holdStartMillis;
    private static float holdProgress;
    @Nullable
    private static CutsceneThemeInstance themeInstance;
    // —— 2.2.8_pre10：跨维度 BGM 连续性守卫 ——
    // 原版 Minecraft.setLevel → updateScreenAndTick → soundManager.stop() 无条件停掉
    // 全部声音（无事件可拦），跨维度会把主题曲拦腰杀掉。这里记录主题曲起播的演出时刻，
    // 每 tick 检测「该响却没响」→ 立即重播并用 OpenAL AL_SAMPLE_OFFSET 精确 seek 到
    // 被打断的采样位置（主题曲经 sounds.json 未标 stream → 整段 OGG 一次性解码进
    // 静态 AL buffer，sample offset 可任意 seek，与字幕时间轴保持严格同步）。
    private static double themeStartT = -1.0;
    private static long themeLastRestartNanos;
    private static double themeSeekSeconds = -1.0;
    private static long themeSeekDeadlineNanos;

    private CutsceneClient() {
    }

    public static void onStart(CutsceneStartPacket packet) {
        active = true;
        testMode = false;
        finished = false;
        restored = false;
        preloading = false;
        villageSceneActive = false;
        undergroundSceneActive = false;
        villageShotOffset = null;
        cinematicFov = 1.0f;
        bossEntityId = packet.bossEntityId();
        cameraEntityId = packet.cameraEntityId();
        villageAnchor = packet.hasVillage() ? new Vec3(packet.villageX(), 0.0, packet.villageZ()) : null;
        villagerEntityId = -1;
        villagerSpawnPos = null;
        villageFacingYaw = 0.0f;
        villagerCameraClose = null;
        villagerCameraWide = null;
        villagerShotClampBypass = false;
        crabEntityId = -1;
        crabSpawnPos = null;
        commanderEntityId = -1;
        commanderSpawnPos = null;
        trollBossEntityId = -1;
        trollAltarPos = null;
        forestArenaCenter = null;
        forestGroundY = 0.0;
        startNanos = CutsceneClock.nowNanos();
        Vec3 pp = CutsceneClient.MC.player != null ? CutsceneClient.MC.player.position() : Vec3.ZERO;
        Vec3 pp2 = CutsceneClient.offsetRenderAnchor(pp);
        Vec3 bb = pp.add(CutsceneClient.MC.player != null ? CutsceneClient.MC.player.getLookAngle().scale(10.0) : Vec3.ZERO);
        if (bossEntityId >= 0 && CutsceneClient.MC.level != null) {
            Entity b = CutsceneClient.MC.level.getEntity(bossEntityId);
            if (b != null && b.isAlive()) {
                bb = b.position();
            }
        } else {
            Vec3 look = CutsceneClient.MC.player != null ? CutsceneClient.MC.player.getLookAngle() : Vec3.ZERO;
            Vec3 horiz = new Vec3(look.x, 0.0, look.z);
            if (horiz.lengthSqr() < 1.0E-4) {
                horiz = new Vec3(1.0, 0.0, 0.0);
            }
            bb = pp2.add(horiz.normalize().scale(10.0)).add(0.0, 3.0, 0.0);
        }
        CutsceneClient.captureRefs(pp2, bb, villageAnchor);
        CutsceneClient.showHint();
        CutsceneSubtitleClient.beginSuppression(packet.suppressSeconds());
        CutsceneClient.startTheme();
        try {
            CutsceneSubtitleClient.registerAllStyles();
            if (CutsceneSubtitleClient.isBackendAvailable()) {
                CutsceneSubtitleClient.terminateOwned();
                SrtSubtitleLoader.trigger("cg_plot1", "dialogue", "etbw2_narrative_dialogue", CutsceneLines::dialogueTable);
            } else {
                LOGGER.warn("[plot1cg] cinematic_subtitles missing \u2014 cutscene subtitles unavailable");
            }
        }
        catch (Throwable t) {
            LOGGER.warn("[plot1cg] subtitle trigger failed: {}", (Object)t.toString());
        }
        LOGGER.info("[plot1cg] client cutscene started (boss={} camera={} village={})", new Object[]{bossEntityId, cameraEntityId, villageAnchor});
    }

    public static void onTestStart(int cameraEntityId, int suppressSeconds, float entryYaw) {
        active = true;
        testMode = true;
        finished = false;
        restored = false;
        preloading = false;
        villageSceneActive = false;
        undergroundSceneActive = false;
        villageShotOffset = null;
        cinematicFov = 1.0f;
        bossEntityId = -1;
        CutsceneClient.cameraEntityId = cameraEntityId;
        villageAnchor = null;
        villagerEntityId = -1;
        villagerSpawnPos = null;
        villageFacingYaw = 0.0f;
        villagerCameraClose = null;
        villagerCameraWide = null;
        villagerShotClampBypass = false;
        crabEntityId = -1;
        crabSpawnPos = null;
        commanderEntityId = -1;
        commanderSpawnPos = null;
        trollBossEntityId = -1;
        trollAltarPos = null;
        forestArenaCenter = null;
        forestGroundY = 0.0;
        startNanos = CutsceneClock.nowNanos();
        Vec3 pp = CutsceneClient.MC.player != null ? CutsceneClient.MC.player.position() : Vec3.ZERO;
        Vec3 pp2 = CutsceneClient.offsetRenderAnchor(pp);
        double yawRad = Math.toRadians(entryYaw);
        Vec3 horiz = new Vec3(-Math.sin(yawRad), 0.0, Math.cos(yawRad));
        if (horiz.lengthSqr() < 1.0E-4) {
            horiz = new Vec3(1.0, 0.0, 0.0);
        }
        Vec3 bb = pp2.add(horiz.normalize().scale(10.0)).add(0.0, 3.0, 0.0);
        CutsceneClient.captureRefs(pp2, bb, null);
        CutsceneClient.showHint();
        CutsceneSubtitleClient.beginSuppression(suppressSeconds);
        CutsceneClient.startTheme();
        try {
            CutsceneSubtitleClient.registerAllStyles();
            if (CutsceneSubtitleClient.isBackendAvailable()) {
                CutsceneSubtitleClient.terminateOwned();
                SrtSubtitleLoader.trigger("cg_plot1", "dialogue", "etbw2_narrative_dialogue", CutsceneLines::dialogueTable);
            }
        }
        catch (Throwable t) {
            LOGGER.warn("[plot1cg][test] subtitle trigger failed: {}", (Object)t.toString());
        }
        LOGGER.info("[plot1cg][test] camera test started (camera={})", (Object)cameraEntityId);
    }

    public static void onAbort() {
        if (!active) {
            return;
        }
        LOGGER.info("[plot1cg] client cutscene aborted by server");
        CutsceneClient.teardown();
    }

    /**
     * pre21：存档退出 / 断线时的强制清空。
     *
     * <p>此前客户端没有任何 LoggingOut 清理，剧情会话 / 跨维度黑幕 / 主题曲跨存档存活：
     * 重进世界后旧会话仍每帧接管相机、旧幕布仍全黑、音乐续播，画面永久卡黑屏。
     * 这里在 teardown 之外额外清掉幕布状态机与 finished/restored 标志，确保重进是干净起点。</p>
     */
    public static void forceCleanupOnDisconnect() {
        LOGGER.info("[plot1cg] client disconnect — force cleanup cutscene + warp curtain state");
        try {
            CutsceneClient.teardown();
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg] teardown on disconnect failed: {}", (Object) t.toString());
        }
        warpToken = 0;
        warpCurtainActive = false;
        warpCurtainPhase = 0;
        warpStage = 0;
        warpRequestSent = false;
        warpCurtainAlpha = 0.0f;
        warpLandPos = null;
        warpLandNanos = 0L;
        warpCurtainStartNanos = 0L;
        warpSkipFading = false;
        warpSkipAtNanos = 0L;
        warpLandReceived = false;
        warpLandDim = null;
        finished = false;
        restored = false;
        testMode = false;
        holding = false;
        holdProgress = 0.0f;
        hintVisible = false;
        try {
            CutsceneClient.releaseCamera();
        } catch (Throwable ignored) {
        }
    }

    public static void onPreload(CutscenePreloadPacket packet) {
        preloading = true;
        warmupToken = 0;
        warmupCheckTick = 0;
        testMode = false;
        finished = false;
        restored = false;
        villageSceneActive = false;
        undergroundSceneActive = false;
        villageShotOffset = null;
        villagerEntityId = -1;
        villagerSpawnPos = null;
        villageFacingYaw = 0.0f;
        villagerCameraClose = null;
        villagerCameraWide = null;
        villagerShotClampBypass = false;
        crabEntityId = -1;
        crabSpawnPos = null;
        commanderEntityId = -1;
        commanderSpawnPos = null;
        trollBossEntityId = -1;
        trollAltarPos = null;
        forestArenaCenter = null;
        forestGroundY = 0.0;
        villageAnchor = packet.hasVillage() ? new Vec3(packet.villageX(), 0.0, packet.villageZ()) : null;
        cinematicFov = 1.0f;
        LOGGER.info("[plot1cg] preload stage entered (village={})", (Object)villageAnchor);
    }

    public static boolean isPreloading() {
        return preloading;
    }

    public static float getCinematicFov() {
        return cinematicFov;
    }

    public static void onVillageVillager(int id, double sx, double sy, double sz, float yaw, double cx, double cz, String entityType, boolean cameraValid, double ccx, double ccy, double ccz, double cwx, double cwy, double cwz) {
        Vec3 wide;
        String type = entityType == null || entityType.isEmpty() ? "minecraft:villager" : entityType;
        Vec3 close = cameraValid ? new Vec3(ccx, ccy, ccz) : null;
        Vec3 vec3 = wide = cameraValid ? new Vec3(cwx, cwy, cwz) : null;
        if (id == villagerEntityId && type.equals(villagerEntityType) && villagerSpawnPos != null && Math.abs(CutsceneClient.villagerSpawnPos.x - sx) < 0.01 && Math.abs(CutsceneClient.villagerSpawnPos.y - sy) < 0.01 && Math.abs(CutsceneClient.villagerSpawnPos.z - sz) < 0.01 && CutsceneClient.sameVec(villagerCameraClose, close) && CutsceneClient.sameVec(villagerCameraWide, wide)) {
            return;
        }
        if (villagerGhostSpawned && CutsceneClient.MC.level != null && villagerEntityId >= 0 && villagerEntityId != id) {
            try {
                ShadowWorldManager.unregisterDemoEntity(villagerEntityId);
                CutsceneClient.MC.level.removeEntity(villagerEntityId, Entity.RemovalReason.DISCARDED);
            }
            catch (Throwable throwable) {
                // empty catch block
            }
        }
        villagerEntityId = id;
        villagerEntityType = type;
        villagerSpawnPos = new Vec3(sx, sy, sz);
        villageFacingYaw = yaw;
        villagerCameraClose = close;
        villagerCameraWide = wide;
        villagerGhostSpawned = false;
        villagerPresenceLogged = false;
        if (villageAnchor == null) {
            villageAnchor = new Vec3(cx, 0.0, cz);
        }
        CutsceneClient.rebuildShots();
        LOGGER.info("[plot1cg] village villager staged on client (id={}, type={}, spawn=({}, {}, {}), camClose={}, camWide={})", new Object[]{id, type, String.format("%.1f", sx), String.format("%.1f", sy), String.format("%.1f", sz), close == null ? "none" : String.format("(%.1f,%.1f,%.1f)", ccx, ccy, ccz), wide == null ? "none" : String.format("(%.1f,%.1f,%.1f)", cwx, cwy, cwz)});
    }

    private static boolean sameVec(@Nullable Vec3 a, @Nullable Vec3 b) {
        if (a == null || b == null) {
            return a == b;
        }
        return a.distanceToSqr(b) < 1.0E-4;
    }

    public static boolean villagerShotClampBypassed() {
        return active && villagerShotClampBypass;
    }

    public static void onVillageSceneTeleport(Plot1SceneTeleportPacket packet) {
        boolean enter = packet.toScene();
        villageSceneActive = enter && active;
        boolean bl = undergroundSceneActive = enter && active && packet.underground();
        if (enter && active) {
            villageShotOffset = new Vec3(packet.x(), packet.y(), packet.z()).subtract(playerRef);
            LOGGER.info("[plot1cg] scene shot offset applied (anchor={},{},{}, underground={}, offset={})", new Object[]{packet.x(), packet.y(), packet.z(), packet.underground(), villageShotOffset});
        } else {
            villageShotOffset = null;
        }
        LOGGER.info("[plot1cg] village scene {} (anchor={},{},{}, active={}, underground={})", new Object[]{enter ? "ENTER" : "LEAVE", packet.x(), packet.y(), packet.z(), active, packet.underground()});
    }

    public static boolean villageSceneHidesPlayer() {
        return active && villageSceneActive;
    }

    public static boolean undergroundSceneActive() {
        return undergroundSceneActive;
    }

    /** 供各 CG 客户端直接设置地下实景态（plot3 穿插式实景段全程旁路 WORLD_SURFACE 钳制）。 */
    public static void setUndergroundSceneActive(boolean v) {
        undergroundSceneActive = v;
    }

    public static boolean fogCullSuppressed() {
        if (!active) {
            return false;
        }
        if (villageSceneActive) {
            return true;
        }
        double t = CutsceneClient.elapsedSeconds();
        return t >= 78.0 && t < 194.5;
    }

    public static void onAmethystCrab(int id, double x, double y, double z) {
        crabEntityId = id;
        crabSpawnPos = new Vec3(x, y, z);
        LOGGER.info("[plot1cg] amethyst crab staged on client (id={})", (Object)id);
    }

    public static void onWitherCommander(int id, double x, double y, double z) {
        commanderEntityId = id;
        commanderSpawnPos = new Vec3(x, y, z);
        LOGGER.info("[plot1cg] wither commander staged on client (id={}, landing=({}, {}, {}))", new Object[]{id, x, y, z});
    }

    public static void onTrollBoss(int id, double x, double y, double z) {
        trollBossEntityId = id;
        trollAltarPos = new Vec3(x, y, z);
        LOGGER.info("[plot1cg] troll boss staged on client (id={}, altar=({}, {}, {}))", new Object[]{id, x, y, z});
    }

    public static void onForestArena(double cx, double cy, double cz, double groundY) {
        forestArenaCenter = new Vec3(cx, groundY, cz);
        forestGroundY = groundY;
        if (preloading) {
            warmupToken = 1;
            warmupCheckTick = 0;
            LOGGER.info("[plot1cg] forest warmup wait armed on client (arena center=({}, {}, {}))", new Object[]{cx, groundY, cz});
        }
        LOGGER.info("[plot1cg] forest arena staged on client (center=({}, {}, {}), groundY={})", new Object[]{cx, cy, cz, groundY});
        if (active) {
            try {
                boolean themeActive = themeInstance != null && MC.getSoundManager().isActive((SoundInstance)themeInstance);
                LOGGER.info("[plot1cg] BGM diag @forest-enter: themeInstance={} active={}", (Object)(themeInstance != null ? 1 : 0), (Object)themeActive);
            }
            catch (Throwable throwable) {
                // empty catch block
            }
        }
    }

    // ===== 2.2.8_pre8：跨维度黑幕握手（照抄 etbw4 JumpCinematic 三段时序）=====

    /** 收到服务端幕布指令：ENGAGE 盖幕→发请求；LAND 满幕→等地形；ABORT 撤幕。 */
    public static void onWarpPacket(Plot1WarpPacket p) {
        if (!active && !warpCurtainActive) {
            return;
        }
        byte a = p.action();
        if (a == Plot1WarpPacket.ACTION_ENGAGE) {
            // token<=0 视为无效（未初始化），忽略
            if (p.token() <= 0) {
                LOGGER.warn("[plot1cg] warp ENGAGE ignored: invalid token {}", p.token());
                return;
            }
            warpToken = p.token();
            warpStage = p.stage();
            warpRequestSent = false;
            warpSkipFading = false;
            warpLandReceived = false;
            // 2.3.2：plot1 跨维度全部顺切（硬切）——不起黑幕、无渐黑渐亮转场。
            // ENGAGE 仅作为握手起点：收到即直接发切换请求，画面随维度切换自然顺切；
            // 目标维度区块已由预加载阶段提前生成，客户端只做一次快速重渲染，
            // 分镜节点时间轴绝不因任何设备等待而停顿。
            warpCurtainPhase = 0;
            warpCurtainActive = false;
            warpCurtainAlpha = 0.0f;
            if (!warpRequestSent && warpToken > 0) {
                warpRequestSent = true;
                NarrativePackets.INSTANCE.sendToServer((Object)new Plot1WarpRequestPacket(warpToken, warpStage));
                LOGGER.info("[plot1cg] warp ARMED (hard-cut) \u2014 request sent immediately stage={} token={}",
                        warpStage, warpToken);
            }
        } else if (a == Plot1WarpPacket.ACTION_LAND) {
            // token 不符：迟到/串场落地包，忽略（skip 场景 token 可能为 0，放行）
            if (warpToken != 0 && p.token() != warpToken) {
                LOGGER.warn("[plot1cg] warp LAND ignored: token mismatch got={} want={}", p.token(), warpToken);
                return;
            }
            warpLandPos = new Vec3(p.x(), p.y(), p.z());
            warpLandDim = p.dimensionId();
            warpLandReceived = true;
            // pre12：跨维度后相机锚点在新维度重建（id 变化）。更新客户端 id——tick() 里
            // 既有的相机跟踪逻辑会在新实体同步到客户端后自动 setCameraEntity（本帧实体可能尚未到达）。
            if (p.cameraEntityId() > 0 && p.cameraEntityId() != cameraEntityId) {
                LOGGER.info("[plot1cg] warp LAND rebinding camera entity {} -> {}",
                        cameraEntityId, p.cameraEntityId());
                cameraEntityId = p.cameraEntityId();
                cameraWarned = false;
            }
            if (warpCurtainActive) {
                // skip / 已盖幕场景：走硬切揭幕状态机（LANDING→立即 RESTORE）
                if (warpCurtainPhase == 0) {
                    warpCurtainPhase = 2;
                    warpCurtainAlpha = 1.0f;
                    warpSkipFading = true;
                    warpSkipAtNanos = CutsceneClock.nowNanos();
                } else {
                    warpCurtainPhase = 2;
                }
            }
            // 2.3.2 顺切流程：幕未激活——LAND 只记录落点/维度/相机锚点，
            // 画面随维度 respawn 自然顺切，无任何黑幕帧。
            LOGGER.info("[plot1cg] warp LAND stage={} pos=({},{},{})", p.stage(), p.x(), p.y(), p.z());
        } else if (a == Plot1WarpPacket.ACTION_ABORT) {
            LOGGER.warn("[plot1cg] warp ABORT stage={} \u2014 releasing curtain", p.stage());
            if (warpCurtainActive) {
                warpCurtainPhase = 3;
                warpLandNanos = CutsceneClock.nowNanos();
            } else {
                // 2.3.2 顺切：从未盖幕时 ABORT 只做状态清理，不凭空起幕
                warpCurtainPhase = 0;
                warpCurtainAlpha = 0.0f;
            }
        }
    }

    /**
     * 黑幕状态机，由 {@link #tick()} 每帧驱动（在 active 判空之前）。
     * 关键不变量：DEPART 阶段只有 alpha≥0.999 才发 C2S 请求——保证 teleportTo 只发生在
     * 黑幕盖满、输入锁铁定 true 的那一刻。
     */
    private static void warpCurtainTick() {
        if (warpCurtainPhase == 0) {
            return;
        }
        long now = CutsceneClock.nowNanos();
        if (warpCurtainPhase == 1) {
            // DEPART：默认 ~0.4s 盖满；pre20 森林回程（STAGE_FOREST_LEAVE）用 1.2s 缓慢渐黑，
            // 对齐分镜：段落内 7.9s 渐黑开始 → 9.1s 盖满切回主世界。
            double span = (warpStage == Plot1WarpPacket.STAGE_FOREST_LEAVE) ? 1.2E9 : 4.0E8;
            double frac = Math.min(1.0, (double)(now - warpCurtainStartNanos) / span);
            warpCurtainAlpha = CutsceneClient.warpSmooth((float)frac);
            if (warpCurtainAlpha >= 0.999f && !warpRequestSent && warpToken > 0) {
                warpRequestSent = true;
                NarrativePackets.INSTANCE.sendToServer((Object)new Plot1WarpRequestPacket(warpToken, warpStage));
                LOGGER.info("[plot1cg] warp CURTAIN FULL \u2014 request sent stage={} token={}", warpStage, warpToken);
            }
            return;
        }
        if (warpCurtainPhase == 2) {
            // LANDING：2.3.2 口径——分镜节点权威，硬切。
            // 落地揭幕不等维度切换、不等区块渲染、无任何等待/超时兜底：
            // 预加载阶段服务端已提前生成目标维度落点区块（客户端只需对缓存区块
            // 做快速重渲染，中高配设备瞬间完成）；不同设备渲染快慢只影响画面
            // 短暂呈现，绝不允许拖慢/错位分镜节点与音乐情绪。
            // 黑幕仅作为叙事转场（DEPART 渐黑 + RESTORE 渐亮），不承担加载等待。
            warpCurtainAlpha = 1.0f;
            LOGGER.info("[plot1cg] warp LAND hard-cut release stage={} dim={} (no render wait)",
                    warpStage, MC.level == null ? "null" : MC.level.dimension().location());
            warpCurtainPhase = 3;
            warpLandNanos = now;
            return;
        }
        if (warpCurtainPhase == 3) {
            // RESTORE：0.8s 渐亮（skip 走 0.4s 更快）
            double span = warpSkipFading ? 4.0E8 : 8.0E8;
            double frac = Math.min(1.0, (double)(now - warpLandNanos) / span);
            warpCurtainAlpha = 1.0f - CutsceneClient.warpSmooth((float)frac);
            if (warpCurtainAlpha <= 0.001f) {
                LOGGER.info("[plot1cg] warp curtain FADE-IN done stage={}", warpStage);
                warpCurtainAlpha = 0.0f;
                warpCurtainPhase = 0;
                warpCurtainActive = false;
                warpToken = 0;
                warpStage = 0;
                warpSkipFading = false;
                warpLandReceived = false;
                warpLandPos = null;
            }
        }
    }

    private static float warpSmooth(float p) {
        p = Math.min(1.0f, Math.max(0.0f, p));
        return p * p * (3.0f - 2.0f * p);
    }

    /** 供覆盖层渲染读取的黑幕 alpha（0~1，纯黑）。 */
    public static float warpCurtainAlpha() {
        return warpCurtainActive ? warpCurtainAlpha : 0.0f;
    }

    /** 供拦屏层判断是否处于跨维度窗口（等价 etbw4 lockInput）。 */
    public static boolean warpCurtainActive() {
        return warpCurtainActive;
    }

    /**
     * pre14：供 {@code GuiHudMixin} 判断「是否应彻底隐藏原版 HUD」。
     * 覆盖预加载黑屏、跨维度幕布、演出全程；退出/保存（player/level 为空）时返回 false，
     * 避免 HUD 恢复逻辑压在「保存世界中」/标题界面上。
     */
    public static boolean shouldHideVanillaHud() {
        // pre16：幕布/预加载期必须无条件隐藏 HUD，且判定顺序要与覆盖层 onRenderUnder 一致。
        // 覆盖层画黑幕时【不检查】player/level（直接 fill 全屏 + 「剧情加载中」），
        // 因此这里也不能先判空——否则跨维度/预加载瞬间 player 或 level 为 null 时，
        // 覆盖层照画黑幕、HUD 却被判空分支放行，出现快捷栏物品/聊天栏透过黑幕的残留。
        // 2.3.1：预加载 HUD 隐藏通用化——收口所有剧情的预布置旗标（plot1 / plot2 / plot4），
        // 任一剧情预加载期间都隐藏聊天栏与物品栏贴图（用户定案：以 plot1 口径为通用设置）。
        if (warpCurtainActive || isPreloading()
                || Plot2CutsceneClient.isPreloading()) {
            // 2.3.4：plot4 实景预布置加载屏已废除，相关旗标移除。
            return true;
        }
        // 幕布/预加载都已结束，此时 player/level 为空只可能是保存退出/断线 → 放行 HUD。
        if (MC.player == null || MC.level == null) {
            return false;
        }
        CutsceneSession session = CutsceneSession.active();
        return session != null && session.elapsedSeconds() < session.restoreAt();
    }

    public static void warmupTick() {
        if (warmupToken <= 0 || CutsceneClient.MC.level == null || CutsceneClient.MC.player == null) {
            return;
        }
        if (++warmupCheckTick < 10) {
            return;
        }
        warmupCheckTick = 0;
        String dim = CutsceneClient.MC.level.dimension().location().toString();
        if (!"shadowlands:shadow_forest".equals(dim)) {
            return;
        }
        Vec3 center = forestArenaCenter;
        if (center == null) {
            return;
        }
        int cx = (int)Math.floor(center.x) >> 4;
        int cz = (int)Math.floor(center.z) >> 4;
        int loaded = 0;
        int need = 0;
        for (int dx = -2; dx <= 2; ++dx) {
            for (int dz = -2; dz <= 2; ++dz) {
                ++need;
                if (!CutsceneClient.MC.level.hasChunk(cx + dx, cz + dz)) continue;
                ++loaded;
            }
        }
        if (loaded >= need * 7 / 10) {
            int token = warmupToken;
            warmupToken = 0;
            NarrativePackets.INSTANCE.sendToServer((Object)new ForestWarmupReadyPacket(token));
            LOGGER.info("[plot1cg] forest warmup READY report sent (dim={}, chunks={}/{})", new Object[]{dim, loaded, need});
        }
    }

    public static boolean forestShotActive(double t) {
        return active && t >= 11.06 && t < 20.16 && forestArenaCenter != null;
    }

    public static boolean trollShotActive(double t) {
        return active && t >= 157.38 && t < 169.073 && (trollBossEntityId >= 0 || trollAltarPos != null);
    }

    private static void rebuildShots() {
        SHOTS = CutsceneClient.buildPlot1Shots();
        QUEEN_DIALOGUE_SHOTS = CutsceneClient.buildQueenDialogueShots();
    }

    private static void teardown() {
        active = false;
        holding = false;
        holdProgress = 0.0f;
        hintVisible = false;
        preloading = false;
        warmupToken = 0;
        warmupCheckTick = 0;
        villageSceneActive = false;
        undergroundSceneActive = false;
        villageShotOffset = null;
        cinematicFov = 1.0f;
        villagerCameraClose = null;
        villagerCameraWide = null;
        villagerShotClampBypass = false;
        CutsceneClient.removeVillagerGhost();
        CutsceneClient.stopTheme();
        CutsceneSubtitleClient.terminateTypes("etbw2_narrative_dialogue", "etbw2_narrative_dialogue_player", "etbw2_narrative_title_main", "etbw2_narrative_title_name");
        CutsceneClient.releaseCamera();
    }

    private static void showHint() {
        hintVisible = true;
        hintShownAtMillis = CutsceneClock.nowMillis();
        hintAlpha = 0.0f;
        holding = false;
        holdProgress = 0.0f;
    }

    private static void startTheme() {
        CutsceneClient.stopTheme();
        try {
            themeInstance = new CutsceneThemeInstance((SoundEvent)ModSounds.PLOT1_THEME_SONG.get());
            MC.getSoundManager().play((SoundInstance)themeInstance);
            themeStartT = CutsceneClient.elapsedSeconds();
            themeLastRestartNanos = System.nanoTime();
            LOGGER.info("[plot1cg] theme song started @t={}", Math.round(themeStartT * 10.0) / 10.0);
        }
        catch (Throwable th) {
            LOGGER.warn("[plot1cg] theme song failed to start: {}", (Object)th.toString());
        }
    }

    private static void stopTheme() {
        if (themeInstance != null) {
            try {
                MC.getSoundManager().stop((SoundInstance)themeInstance);
            }
            catch (Throwable throwable) {
                // empty catch block
            }
            themeInstance = null;
        }
        themeStartT = -1.0;
        themeSeekSeconds = -1.0;
    }

    /**
     * 2.2.8_pre10 BGM 连续性守卫：每 tick 检测主题曲「该响却没响」。
     *
     * <p>原版 {@code Minecraft.setLevel → updateScreenAndTick → soundManager.stop()} 在
     * 跨维度瞬间无条件停掉全部声音（无任何事件可拦），主题曲被拦腰杀掉。检测到死亡后
     * 立即重播新实例，并尝试用 {@code AL_SAMPLE_OFFSET} seek 到被打断的采样位置——
     * 主题曲在 sounds.json 未标 {@code stream}，走 {@code getCompleteBuffer} 整段静态
     * 加载，单 buffer 内 sample offset 可任意 seek，与字幕时间轴严格同步。</p>
     *
     * <p>守卫参数：t 需已过起播 4s（避开起播异步加载的短暂不活跃）；t < 起播+188s
     * （主题曲实测 189.6s，自然播完不重启）；距上次重启 ≥4s（防 seek 未完成时连环重启）。
     * seek 5s 内未就绪（channel 异步创建）则放弃 seek、从头播（比静音好）。</p>
     */
    private static void bgmGuardTick() {
        if (!active || themeInstance == null) {
            return;
        }
        // pre11：退出/保存流程（保存世界中、断线）期间音效设备正在关闭，此时任何 AL 调用
        // 都会打出 "Stop: Invalid parameter parameter value" 设备错误——一律停手。
        if (CutsceneClient.MC.level == null || CutsceneClient.MC.player == null) {
            return;
        }
        double t = CutsceneClient.elapsedSeconds();
        if (themeStartT < 0.0 || t < themeStartT + 4.0 || t >= themeStartT + 188.0) {
            return;
        }
        boolean playing;
        try {
            playing = CutsceneClient.MC.getSoundManager().isActive((SoundInstance)themeInstance);
        }
        catch (Throwable th) {
            return;
        }
        long now = System.nanoTime();
        if (!playing) {
            if (now - themeLastRestartNanos < 4_000_000_000L) {
                return; // 刚重启过，等 channel 异步就绪
            }
            double missed = t - themeStartT;
            try {
                CutsceneThemeInstance fresh = new CutsceneThemeInstance((SoundEvent)ModSounds.PLOT1_THEME_SONG.get());
                CutsceneClient.MC.getSoundManager().play((SoundInstance)fresh);
                themeInstance = fresh;
                themeLastRestartNanos = now;
                themeSeekSeconds = missed;
                // pre13：静态音源首次解码在慢设备（Android/HMCL-PE）上可能较慢，
                // 放宽 seek 就绪窗口，避免超时后退回 0s 播放（那正是「重头播」）。
                themeSeekDeadlineNanos = now + 12_000_000_000L;
                LOGGER.info("[plot1cg] BGM killed mid-song by dimension change \u2014 replaying & seeking to {}s",
                        Math.round(missed * 10.0) / 10.0);
            }
            catch (Throwable th) {
                LOGGER.warn("[plot1cg] BGM restart failed: {}", (Object)th.toString());
            }
            return;
        }
        // 正在播：若带 seek 任务，等 channel 就绪后应用采样偏移
        if (themeSeekSeconds > 0.0) {
            if (now > themeSeekDeadlineNanos) {
                LOGGER.info("[plot1cg] BGM seek timeout \u2014 playing from 0s (better than silence)");
                themeSeekSeconds = -1.0;
                return;
            }
            if (trySeekTheme(themeInstance, themeSeekSeconds)) {
                LOGGER.info("[plot1cg] BGM seeked to {}s \u2014 continuity restored",
                        Math.round(themeSeekSeconds * 10.0) / 10.0);
                themeSeekSeconds = -1.0;
            }
        }
    }

    /**
     * 用 OpenAL {@code AL_SAMPLE_OFFSET} 把静态加载的主题曲 channel seek 到目标采样位置。
     * 反射链：SoundEngine.instanceToChannel(Map, value=ChannelHandle) → handle.channel
     * (blaze3d Channel) → channel 的 final int 字段（AL source）。任一环不可用返回 false
     * （降级为从头播）。不接触任何状态机，失败无副作用。
     */
    private static boolean trySeekTheme(SoundInstance instance, double seconds) {
        try {
            SoundManager manager = CutsceneClient.MC.getSoundManager();
            SoundEngine engine = CutsceneMusicGuard.findSoundEngine(manager);
            if (engine == null) {
                return false;
            }
            java.util.Map<SoundInstance, ?> channelMap = null;
            for (java.lang.reflect.Field f : SoundEngine.class.getDeclaredFields()) {
                if (f.getType() == java.util.Map.class) {
                    f.setAccessible(true);
                    Object v = f.get(engine);
                    if (v instanceof java.util.Map<?, ?> m && !m.isEmpty()
                            && m.values().iterator().next().getClass().getName().endsWith("ChannelHandle")) {
                        channelMap = (java.util.Map<SoundInstance, ?>) m;
                        break;
                    }
                }
            }
            if (channelMap == null) {
                return false;
            }
            Object handle = channelMap.get(instance);
            if (handle == null) {
                return false; // channel 尚未异步创建
            }
            Object channel = null;
            for (java.lang.reflect.Field f : handle.getClass().getDeclaredFields()) {
                if (f.getType().getName().equals("com.mojang.blaze3d.audio.Channel")) {
                    f.setAccessible(true);
                    channel = f.get(handle);
                    break;
                }
            }
            if (channel == null) {
                return false;
            }
            int source = -1;
            for (java.lang.reflect.Field f : channel.getClass().getDeclaredFields()) {
                if (f.getType() == int.class && java.lang.reflect.Modifier.isFinal(f.getModifiers())
                        && !java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                    f.setAccessible(true);
                    source = f.getInt(channel);
                    break;
                }
            }
            if (source <= 0) {
                return false;
            }
            int state = org.lwjgl.openal.AL10.alGetSourcei(source, org.lwjgl.openal.AL10.AL_SOURCE_STATE);
            if (state != org.lwjgl.openal.AL10.AL_PLAYING && state != org.lwjgl.openal.AL10.AL_PAUSED) {
                return false;
            }
            int samples = (int)(seconds * themeSampleRate());
            org.lwjgl.openal.AL10.alSourcei(source, org.lwjgl.openal.AL11.AL_SAMPLE_OFFSET, samples);
            return true;
        }
        catch (Throwable th) {
            return false;
        }
    }

    /** 主题曲 OGG 采样率（Vorbis identification header，小端 4 字节）；解析失败回落 44100。 */
    private static int themeSampleRate() {
        try {
            if (themeInstance == null) {
                return 44100;
            }
            var events = themeInstance.resolve(CutsceneClient.MC.getSoundManager());
            if (events == null) {
                return 44100;
            }
            var sound = events.getSound(net.minecraft.util.RandomSource.create());
            if (sound == null) {
                return 44100;
            }
            var resource = CutsceneClient.MC.getResourceManager().getResource(sound.getPath());
            try (java.io.InputStream is = resource.get().open()) {
                byte[] head = new byte[96];
                int n = is.read(head);
                for (int i = 0; i + 16 <= n; i++) {
                    if (head[i] == 1 && head[i + 1] == 'v' && head[i + 2] == 'o' && head[i + 3] == 'r'
                            && head[i + 4] == 'b' && head[i + 5] == 'i' && head[i + 6] == 's') {
                        return (head[i + 12] & 0xFF) | ((head[i + 13] & 0xFF) << 8)
                                | ((head[i + 14] & 0xFF) << 16) | ((head[i + 15] & 0xFF) << 24);
                    }
                }
            }
        }
        catch (Throwable ignored) {
        }
        return 44100;
    }

    private static void maintainVillagerGhost() {
        if (!active || villagerEntityId < 0 || villagerSpawnPos == null || CutsceneClient.MC.level == null || CutsceneClient.MC.player == null) {
            return;
        }
        if (villagerGhostSpawned) {
            return;
        }
        Entity existing = CutsceneClient.MC.level.getEntity(villagerEntityId);
        if (existing != null && !existing.isRemoved()) {
            if (!villagerPresenceLogged) {
                villagerPresenceLogged = true;
                LOGGER.info("[plot1cg] villager real entity present on client (id={}) \u2014 ghost not needed", (Object)villagerEntityId);
            }
            return;
        }
        try {
            Entity ghost;
            ResourceLocation rl = new ResourceLocation(villagerEntityType);
            EntityType type = (EntityType)ForgeRegistries.ENTITY_TYPES.getValue(rl);
            if (type == null) {
                type = EntityType.VILLAGER;
            }
            if ((ghost = type.create((Level)CutsceneClient.MC.level)) == null) {
                return;
            }
            ghost.setId(villagerEntityId);
            ghost.moveTo(CutsceneClient.villagerSpawnPos.x, CutsceneClient.villagerSpawnPos.y, CutsceneClient.villagerSpawnPos.z, villageFacingYaw, 0.0f);
            ghost.setNoGravity(true);
            ghost.setSilent(true);
            CutsceneClient.MC.level.putNonPlayerEntity(villagerEntityId, ghost);
            // 2.6.7：村民 ghost 是场景演员——登记进影子隔离豁免表，避免被
            // ShadowSceneIsolation 当作覆盖区域内的真实生物取消渲染。
            ShadowWorldManager.registerDemoEntity(villagerEntityId);
            villagerGhostSpawned = true;
            LOGGER.info("[plot1cg] villager ghost spawned client-side (id={}, type={}, pos={}) \u2014 real entity absent", new Object[]{villagerEntityId, villagerEntityType, villagerSpawnPos});
        }
        catch (Throwable t) {
            LOGGER.warn("[plot1cg] villager ghost spawn failed: {}", (Object)t.toString());
        }
    }

    private static void removeVillagerGhost() {
        if (villagerGhostSpawned && CutsceneClient.MC.level != null && villagerEntityId >= 0) {
            try {
                ShadowWorldManager.unregisterDemoEntity(villagerEntityId);
                CutsceneClient.MC.level.removeEntity(villagerEntityId, Entity.RemovalReason.DISCARDED);
            }
            catch (Throwable throwable) {
                // empty catch block
            }
        }
        villagerGhostSpawned = false;
    }

    public static void tick() {
        // 2.5.5：BOSS 台词防重叠守卫——演出期间每 tick 清除 etbw2_boss_dialogue 台词。
        // etbw2_boss_dialogs 的服务端闸口（≤1.4.1）只反射 plot1 的 QueenBeeCutsceneHandler
        // .isRunning()，plot4 演出中击杀先驱者的死亡台词（"祝你好运"）、测试模式入场台词
        // 会与 CG 台词层（同一 actionbar +4.8% 屏高位置）重叠。这里客户端每 tick 兜底
        // terminate：台词类型不存在时是空操作；升级到识别全局闸口的 boss-dialogs 后，
        // 服务端不再发包，本守卫保持无害兜底。
        if (active) {
            CutsceneSubtitleClient.terminateTypes(CutsceneSubtitleClient.TYPE_BOSS_DIALOGUE);
        }
        // pre8：黑幕状态机每帧驱动（必须在 active 判空之前——respawn 帧 active 可能短暂失效）
        CutsceneClient.warpCurtainTick();
        // 2.2.8_pre10：BGM 连续性守卫（主题曲被原版跨维度 soundManager.stop 杀掉时无缝续播）
        if (active) {
            CutsceneClient.bgmGuardTick();
        }
        if (!active && !warpCurtainActive) {
            return;
        }
        if (!active) {
            return;
        }
        CutsceneClient.maintainVillagerGhost();
        double t = CutsceneClient.elapsedSeconds();
        if (t >= 121.6 && t < CutsceneTimeline.AMETHYST_STAGE_START && !undergroundSceneActive && (villageSceneActive || villageShotOffset != null)) {
            villageSceneActive = false;
            villageShotOffset = null;
            LOGGER.info("[plot1cg] queen dialogue fallback \u2014 LEAVE packet lost, force-cleared village scene state (player visible)");
        }
        if (CutsceneClient.MC.player == null || !CutsceneClient.MC.player.isAlive() || CutsceneClient.MC.level == null) {
            // pre8：跨维度 respawn 帧 player/level 短暂为空是正常现象。黑幕活跃时保持会话，
            // 绝不 abort——否则 active=false→拦截窗口失效→ProgressScreen 漏拦（历史根因之一）。
            if (warpCurtainActive) {
                LOGGER.info("[plot1cg] warp curtain: player/level null on respawn frame \u2014 holding session");
                return;
            }
            CutsceneClient.onAbort();
            return;
        }
        if (!testMode) {
            Entity boss;
            Entity entity = boss = bossEntityId >= 0 ? CutsceneClient.MC.level.getEntity(bossEntityId) : null;
            // pre8：黑幕活跃（跨维度落地段）时 BOSS 实体可能尚未同步到客户端，跳过丢失判定避免误 abort。
            // 2.6.5：地下实景态（巨蟹段真实传送进巢穴）同样豁免——巢穴远超实体跟踪半径，
            // 蜂后必然脱离客户端可见范围，看门狗若不豁免会在巨蟹段开场即误杀整场演出
            // （2.6.4 实测铁证：村庄段真实传送后 0.15s「boss lost on client — aborting」）。
            // 2.3.9：plot1 由「击杀蜂后」触发，boss 在客户端被判死亡（一击秒杀）是预期，
            // 不再 abort——否则「音乐响了、运镜被掐断」。仅在实体彻底查不到（id 失效 /
            // 维度切换未同步）且非黑幕/地下豁免态时才中止，保留真正的异常看门狗。
            if (t < 190.0 && boss == null && !warpCurtainActive
                    && !undergroundSceneActive) {
                LOGGER.info("[plot1cg] boss entity missing on client \u2014 aborting");
                CutsceneClient.onAbort();
                return;
            }
        }
        if (!restored && cameraEntityId >= 0) {
            Entity cam = CutsceneClient.MC.level.getEntity(cameraEntityId);
            if (cam != null && MC.getCameraEntity() != cam) {
                MC.setCameraEntity(cam);
            } else if (cam == null && !cameraWarned && t < 190.0) {
                cameraWarned = true;
                LOGGER.warn("[plot1cg] camera entity not found; staying on player camera");
            }
        }
        if (holding) {
            hintVisible = true;
        } else if (hintVisible && (double)(CutsceneClock.nowMillis() - hintShownAtMillis) > 5000.0) {
            hintVisible = false;
        }
        float alphaTarget = hintVisible ? 1.0f : 0.0f;
        hintAlpha += (alphaTarget - hintAlpha) * 0.2f;
        if (Math.abs(alphaTarget - hintAlpha) < 0.001f) {
            hintAlpha = alphaTarget;
        }
        CutsceneClient.handleSkipInput(t);
        if (!restored && t >= 194.5) {
            restored = true;
            finished = true;
            villageSceneActive = false;
            undergroundSceneActive = false;
            villageShotOffset = null;
            CutsceneClient.releaseCamera();
            LOGGER.info("[plot1cg] controls restored");
        }
        if (t >= 200.0) {
            CutsceneClient.stopTheme();
            CutsceneSubtitleClient.endSuppression();
            active = false;
            villageSceneActive = false;
            undergroundSceneActive = false;
            villageShotOffset = null;
            NarrativePackets.INSTANCE.sendToServer((Object)new CutsceneClientFinishedPacket("plot1cg"));
            LOGGER.info("[plot1cg] client cutscene finished");
        }
    }

    private static void handleSkipInput(double t) {
        if (finished || !testMode && t >= 192.0 || t < 0.5) {
            holding = false;
            holdProgress = 0.0f;
            return;
        }
        boolean down = InputConstants.isKeyDown((long)MC.getWindow().getWindow(), (int)32);
        long now = CutsceneClock.nowMillis();
        if (down && !holding) {
            holding = true;
            holdStartMillis = now;
            if (!hintVisible) {
                CutsceneClient.showHint();
            }
        }
        if (!down && holding) {
            holding = false;
            hintVisible = false;
        }
        float f = holdProgress = holding ? (float)Math.min(1.0, (double)(now - holdStartMillis) / 5000.0) : 0.0f;
        if (holdProgress >= 1.0f) {
            CutsceneClient.doSkip();
        }
    }

    private static void doSkip() {
        LOGGER.info("[plot1cg] skip: {} ", (Object)(testMode ? "restore transition (test)" : "restore transition"));
        // pre8：若跳过发生在去程黑幕中，立刻把幕布置满并等服务端 finishCutscene 补发 LAND(SKIP)，
        // 保证跳过瞬间的跨维度同样被黑幕盖住；3s 兜底由 LANDING 阶段强制渐亮，绝不黑屏卡死。
        if (warpCurtainActive && warpCurtainPhase != 0) {
            warpCurtainPhase = 2;
            warpCurtainAlpha = 1.0f;
            warpSkipFading = true;
            warpSkipAtNanos = CutsceneClock.nowNanos();
            LOGGER.info("[plot1cg] warp skip during curtain \u2014 holding full black until LAND(SKIP)");
        }
        // pre11：跳过即拆会话——绝不等 t>=200 自拆。pre10 实机铁证：跳过后只置 finished，
        // 会话残留（active=true），玩家随后保存退出 → 拦屏守卫把 GenericDirtMessageScreen /
        // TitleScreen 全部掐掉 → Minecraft.tick 的 handleKeybinds 在 player=null 下 NPE 崩溃，
        // 且保存期间 plot1cg 覆盖层/运镜日志还在刷。立即 teardown，跨维度幕布（若在途）由
        // warpCurtainActive 独立状态机继续接管，互不影响。
        finished = true;
        CutsceneClient.teardown();
        holding = false;
        holdProgress = 0.0f;
        hintVisible = false;
        NarrativePackets.INSTANCE.sendToServer((Object)new CutsceneSkipPacket());
        CutsceneSubtitleClient.terminateTypes("etbw2_narrative_dialogue");
        CutsceneClient.stopTheme();
        CutsceneSubtitleClient.endSuppression();
        startNanos = CutsceneClock.nowNanos() - 194500000000L;
    }

    public static boolean isActive() {
        return active;
    }

    /**
     * pre13：供 {@code SoundManagerMixin} 判断「主题曲实例是否应当保活」。
     * 只看实例是否存在，不查 level/player，也不查 SoundManager.isActive()——后者在
     * 跨维度 respawn、OpenAL source 正在回收的瞬间会误报 false，导致 stop() 被放行。
     */
    public static boolean hasThemeInstance() {
        return themeInstance != null;
    }

    /**
     * pre12：供 {@code SoundManagerMixin} 判断「演出主题曲是否仍在播」。
     * 仅当实例存在且 SoundManager 仍认定其活跃时返回 true——跨维度瞬间音源还没被
     * 销毁的那一刻为真，Mixin 据此取消原版全停，从源头保住主题曲 channel。
     */
    public static boolean isThemePlaying() {
        if (themeInstance == null || MC.level == null || MC.player == null) {
            return false;
        }
        try {
            return MC.getSoundManager().isActive((SoundInstance)themeInstance);
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean isTestMode() {
        return testMode;
    }

    public static boolean locksInput() {
        return (active && CutsceneClient.elapsedSeconds() < 194.5) || warpCurtainActive;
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
        return active ? (double)(CutsceneClock.nowNanos() - startNanos) / 1.0E9 : 0.0;
    }

    private static void releaseCamera() {
        if (CutsceneClient.MC.player != null && MC.getCameraEntity() != CutsceneClient.MC.player) {
            MC.setCameraEntity((Entity)CutsceneClient.MC.player);
        }
    }

    public static int bossId() {
        return bossEntityId;
    }

    @Nullable
    public static Vec3 villageAnchor() {
        return villageAnchor;
    }

    private static Vec3 rel(Vec3 base, double fx, double fy, double fz) {
        return base.add(dirRef.scale(fx)).add(perpRef.scale(fz)).add(0.0, fy, 0.0);
    }

    private static Vec3 offsetRenderAnchor(Vec3 pp) {
        try {
            if (CutsceneClient.MC.player != null && CutsceneClient.MC.level != null) {
                int bz;
                int bx = (int)Math.floor(pp.x);
                if (!CutsceneClient.MC.level.hasChunkAt(new BlockPos(bx, 0, bz = (int)Math.floor(pp.z)))) {
                    return pp;
                }
                int gy = CutsceneClient.MC.level.getHeight(Heightmap.Types.WORLD_SURFACE, bx, bz) + 1;
                if (pp.y > (double)gy + 1.2) {
                    LOGGER.info("[plot1cg] render anchor {} is above surface y={} \u2014 offsetting camera anchor (player untouched)", (Object)pp, (Object)gy);
                    return new Vec3(pp.x, (double)gy, pp.z);
                }
            }
        }
        catch (Throwable throwable) {
            // empty catch block
        }
        return pp;
    }

    private static void captureRefs(Vec3 pp, Vec3 bb, @Nullable Vec3 village) {
        Vec3 vv;
        Vec3 perp;
        Vec3 ax = new Vec3(pp.x - bb.x, 0.0, pp.z - bb.z);
        if (ax.lengthSqr() < 1.0E-4) {
            ax = new Vec3(1.0, 0.0, 0.0);
        }
        Vec3 d = ax.normalize();
        Vec3 vd = perp = new Vec3(-d.z, 0.0, d.x);
        if (village != null && (vv = new Vec3(village.x - bb.x, 0.0, village.z - bb.z)).lengthSqr() >= 1.0E-4) {
            vd = vv.normalize();
        }
        playerRef = pp;
        bossRef = bb;
        dirRef = d;
        perpRef = perp;
        vdirRef = vd;
        SHOTS = CutsceneClient.buildPlot1Shots();
        QUEEN_DIALOGUE_SHOTS = CutsceneClient.buildQueenDialogueShots();
        LOGGER.info("[plot1cg] refs captured \u2014 playerRef={}, bossRef={}, dirRef=({}, {}), playerPos={}, lookYaw={}", new Object[]{playerRef, bossRef, String.format("%.2f", CutsceneClient.dirRef.x), String.format("%.2f", CutsceneClient.dirRef.z), CutsceneClient.MC.player != null ? CutsceneClient.MC.player.position().toString() : "null", CutsceneClient.MC.player != null ? String.format("%.1f", Float.valueOf(CutsceneClient.MC.player.getYRot())) : "null"});
    }

    private static List<Shot> buildPlot1Shots() {
        ArrayList<Shot> s = new ArrayList<Shot>();
        Vec3 M = new Vec3((CutsceneClient.playerRef.x + CutsceneClient.bossRef.x) / 2.0, (CutsceneClient.playerRef.y + CutsceneClient.bossRef.y) / 2.0, (CutsceneClient.playerRef.z + CutsceneClient.bossRef.z) / 2.0);
        s.add(new Shot(2.0, 16.0, CutsceneClient.rel(M, 13.0, 5.0, 0.0), CutsceneClient.rel(M, 1.0, 1.6, 0.0), CutsceneClient.rel(M, 12.0, 5.5, 0.0), CutsceneClient.rel(M, 1.0, 1.6, 0.0)));
        s.add(new Shot(18.0, 16.0, CutsceneClient.rel(bossRef, 4.2, 1.8, -0.5), CutsceneClient.rel(bossRef, 1.5, 1.5, 0.0), CutsceneClient.rel(bossRef, 4.0, 2.0, 0.0), CutsceneClient.rel(bossRef, 1.5, 1.5, 0.0)));
        s.add(new Shot(34.0, 16.0, CutsceneClient.rel(playerRef, 3.2, 1.5, 0.6), CutsceneClient.rel(playerRef, 1.5, 1.4, 0.0), CutsceneClient.rel(playerRef, 2.8, 1.7, 0.9), CutsceneClient.rel(playerRef, 1.5, 1.4, 0.0)));
        s.add(new Shot(50.0, CutsceneTimeline.SKY_REND_START - 50.0, CutsceneClient.rel(bossRef, 3.4, 1.9, 0.0), CutsceneClient.rel(bossRef, 1.8, 1.5, 0.0), CutsceneClient.rel(bossRef, 3.0, 2.1, 0.0), CutsceneClient.rel(bossRef, 1.8, 1.5, 0.0)));
        Vec3 sunLook = new Vec3(M.x, M.y + 45.0, M.z + 4.0);
        s.add(new Shot(CutsceneTimeline.SKY_REND_START, CutsceneTimeline.VILLAGE_MUTATION_SHOT_START - CutsceneTimeline.SKY_REND_START, new Vec3(M.x, M.y + 1.6, M.z), sunLook, new Vec3(M.x + CutsceneClient.vdirRef.x * 1.5, M.y + 2.2, M.z + CutsceneClient.vdirRef.z * 1.5), sunLook));
        double mEnd = CutsceneTimeline.VILLAGE_MUTATION_SHOT_END;
        s.add(new Shot(mEnd, 16.0, CutsceneClient.rel(M, -4.2, 2.8, 3.4), CutsceneClient.rel(M, 0.8, 1.2, 0.0), CutsceneClient.rel(M, -5.4, 3.1, 2.7), CutsceneClient.rel(M, 0.8, 1.2, 0.0)));
        s.add(new Shot(mEnd + 16.0, 16.0, CutsceneClient.rel(playerRef, 3.1, 1.7, 2.4), CutsceneClient.rel(playerRef, 0.0, 1.3, 0.0), CutsceneClient.rel(playerRef, 2.7, 1.8, 1.8), CutsceneClient.rel(playerRef, 0.0, 1.3, 0.0)));
        s.add(new Shot(mEnd + 32.0, 16.0, CutsceneClient.rel(bossRef, 3.4, 1.9, 0.0), CutsceneClient.rel(bossRef, 1.8, 1.5, 0.0), CutsceneClient.rel(bossRef, 3.0, 2.1, 0.0), CutsceneClient.rel(bossRef, 1.8, 1.5, 0.0)));
        s.add(new Shot(mEnd + 48.0, 16.0, CutsceneClient.rel(playerRef, 2.5, 1.8, 1.5), CutsceneClient.rel(bossRef, 1.5, 1.5, 0.0), CutsceneClient.rel(playerRef, 3.0, 2.0, 0.5), CutsceneClient.rel(bossRef, 1.5, 1.5, 0.0)));
        s.add(new Shot(mEnd + 64.0, 16.0, CutsceneClient.rel(bossRef, 3.4, 1.9, 0.0), CutsceneClient.rel(bossRef, 1.8, 1.5, 0.0), CutsceneClient.rel(bossRef, 3.0, 2.2, 0.0), CutsceneClient.rel(bossRef, 1.8, 1.5, 0.0)));
        s.add(new Shot(mEnd + 80.0, 198.0 - (mEnd + 80.0), CutsceneClient.rel(bossRef, 7.0, 3.0, 2.0), CutsceneClient.rel(bossRef, 0.5, 1.6, 0.0), CutsceneClient.rel(bossRef, 9.0, 5.0, 3.0), CutsceneClient.rel(bossRef, 0.5, 1.6, 0.0)));
        return s;
    }

    private static List<Shot> buildQueenDialogueShots() {
        ArrayList<Shot> s = new ArrayList<Shot>();
        Vec3 M = new Vec3((CutsceneClient.playerRef.x + CutsceneClient.bossRef.x) / 2.0, (CutsceneClient.playerRef.y + CutsceneClient.bossRef.y) / 2.0, (CutsceneClient.playerRef.z + CutsceneClient.bossRef.z) / 2.0);
        s.add(new Shot(123.38, 1.36, CutsceneClient.rel(bossRef, 3.4, 1.9, 0.0), CutsceneClient.rel(bossRef, 1.8, 1.5, 0.0), CutsceneClient.rel(bossRef, 3.0, 2.0, 0.3), CutsceneClient.rel(bossRef, 1.8, 1.5, 0.0)));
        s.add(new Shot(124.74, 2.54, CutsceneClient.rel(playerRef, 3.1, 1.7, 2.4), CutsceneClient.rel(playerRef, 0.0, 1.3, 0.0), CutsceneClient.rel(playerRef, 2.7, 1.8, 1.8), CutsceneClient.rel(playerRef, 0.0, 1.3, 0.0)));
        s.add(new Shot(127.28, 2.12, CutsceneClient.rel(bossRef, 3.2, 1.9, -1.2), CutsceneClient.rel(bossRef, 1.8, 1.5, 0.0), CutsceneClient.rel(bossRef, 3.4, 1.9, -0.6), CutsceneClient.rel(bossRef, 1.8, 1.5, 0.0)));
        s.add(new Shot(129.4, 4.86, CutsceneClient.rel(M, -4.2, 2.8, 3.4), CutsceneClient.rel(M, 0.8, 1.2, 0.0), CutsceneClient.rel(M, -5.4, 3.1, 2.7), CutsceneClient.rel(M, 0.8, 1.2, 0.0)));
        s.add(new Shot(134.26, 3.56, CutsceneClient.rel(playerRef, 2.9, 1.6, 1.6), CutsceneClient.rel(playerRef, 0.0, 1.3, 0.0), CutsceneClient.rel(playerRef, 3.2, 1.7, 1.2), CutsceneClient.rel(playerRef, 0.0, 1.3, 0.0)));
        s.add(new Shot(137.82, 2.458, CutsceneClient.rel(M, -6.5, 3.6, 4.5), CutsceneClient.rel(M, 0.8, 1.3, 0.0), CutsceneClient.rel(M, -5.8, 3.3, 3.9), CutsceneClient.rel(M, 0.8, 1.3, 0.0)));
        s.add(new Shot(140.278, 1.502, CutsceneClient.rel(bossRef, 3.4, 1.9, 0.4), CutsceneClient.rel(bossRef, 1.8, 1.5, 0.0), CutsceneClient.rel(bossRef, 3.1, 2.0, 0.2), CutsceneClient.rel(bossRef, 1.8, 1.5, 0.0)));
        s.add(new Shot(141.78, 3.36, CutsceneClient.rel(playerRef, 2.5, 1.8, 1.5), CutsceneClient.rel(bossRef, 1.5, 1.5, 0.0), CutsceneClient.rel(playerRef, 3.0, 2.0, 0.8), CutsceneClient.rel(bossRef, 1.5, 1.5, 0.0)));
        return s;
    }

    @Nullable
    private static CutsceneSession.CameraPose queenDialoguePose(double t) {
        if (QUEEN_DIALOGUE_SHOTS.isEmpty()) {
            return null;
        }
        Shot shot = QUEEN_DIALOGUE_SHOTS.get(0);
        for (Shot c : QUEEN_DIALOGUE_SHOTS) {
            if (!(t >= c.at())) break;
            shot = c;
        }
        double lt = (t - shot.at()) / shot.dur();
        lt = CinematicEase.ease(lt);  // 2.8.25：段内 smootherstep 缓动，消除匀速滑轨感
        Vec3 pos = shot.posA().lerp(shot.posB(), lt);
        Vec3 look = shot.lookA().lerp(shot.lookB(), lt);
        cinematicFov = 0.9f;
        return new CutsceneSession.CameraPose(pos, look);
    }

    @Nullable
    public static CutsceneSession.CameraPose cameraPose(double t) {
        CutsceneSession.CameraPose queen;
        cinematicFov = 1.0f;
        villagerShotClampBypass = false;
        if (SHOTS.isEmpty() || t >= 194.5) {
            return null;
        }
        if (CutsceneClient.MC.player == null || CutsceneClient.MC.level == null) {
            return null;
        }
        if (t >= CutsceneTimeline.VILLAGE_MUTATION_SHOT_START && t < 121.6 && villagerEntityId >= 0) {
            boolean wide = t >= CutsceneTimeline.VILLAGE_MUTATION_SHOT_END;
            cinematicFov = wide ? 0.86f : 0.72f;
            villagerShotClampBypass = true;
            return CutsceneClient.dynamicVillagerPose(wide);
        }
        if (t >= 123.38 && t < 145.14 && !QUEEN_DIALOGUE_SHOTS.isEmpty() && (queen = CutsceneClient.queenDialoguePose(t)) != null) {
            return queen;
        }
        if (t >= 145.14 && t < 155.61 && (commanderEntityId >= 0 || commanderSpawnPos != null)) {
            cinematicFov = 0.82f;
            villagerShotClampBypass = true;
            return CutsceneClient.commanderPose();
        }
        if (t >= 11.06 && t < 20.16 && forestArenaCenter != null) {
            // 2.7.4：仅影子运镜真正接管时才让位（预注入期 cameraPose=null，影子不碰相机，
            // 此时必须返回 forestArenaPose 供 CutsceneCameraFrozen 缓存机位，否则相机停在玩家头里）。
            if (ShadowWorldManager.controlsCamera()) {
                return null;
            }
            cinematicFov = 0.78f;
            villagerShotClampBypass = true;
            return CutsceneClient.forestArenaPose(t);
        }
        if (t >= 157.38 && t < 169.073 && ShadowWorldManager.isEngaged()) {
            // 2.6.4：巨魔段改「竞技场远程实拍」——影子世界已揭幕接管渲染与相机
            // （ShadowWorldManager camMode=2 仰拍环绕），剧情镜头在此让位（同森林前瞻段）。
            villagerShotClampBypass = true;
            return null;
        }
        if (t >= 157.38 && t < 169.073 && (trollBossEntityId >= 0 || trollAltarPos != null)) {
            cinematicFov = 0.74f;
            villagerShotClampBypass = true;
            return CutsceneClient.trollBossPose();
        }
        if (t >= CutsceneTimeline.AMETHYST_SHOT_START && t < CutsceneTimeline.AMETHYST_SHOT_END && crabEntityId >= 0) {
            cinematicFov = 0.8f;
            return CutsceneClient.dynamicCrabPose();
        }
        if (t >= CutsceneTimeline.SKY_REND_START && t < CutsceneTimeline.VILLAGE_MUTATION_SHOT_START) {
            cinematicFov = 0.72f;
        }
        Shot shot = SHOTS.get(0);
        for (Shot c : SHOTS) {
            if (!(t >= c.at())) break;
            shot = c;
        }
        double lt = (t - shot.at()) / shot.dur();
        lt = CinematicEase.ease(lt);  // 2.8.25：段内 smootherstep 缓动，消除匀速滑轨感
        Vec3 pos = shot.posA().lerp(shot.posB(), lt);
        Vec3 look = shot.lookA().lerp(shot.lookB(), lt);
        if (villageShotOffset != null && villageSceneActive) {
            pos = pos.add(villageShotOffset);
            look = look.add(villageShotOffset);
        }
        return new CutsceneSession.CameraPose(pos, look);
    }

    @Nullable
    private static CutsceneSession.CameraPose dynamicVillagerPose(boolean wide) {
        Vec3 cam;
        Vec3 p;
        Entity v = CutsceneClient.MC.level.getEntity(villagerEntityId);
        Vec3 vec3 = p = v != null ? v.position() : villagerSpawnPos;
        if (p == null) {
            return null;
        }
        Vec3 look = p.add(0.0, 1.3, 0.0);
        Vec3 vec32 = cam = wide ? villagerCameraWide : villagerCameraClose;
        if (cam != null) {
            return new CutsceneSession.CameraPose(cam, look);
        }
        float yaw = v != null ? v.getYRot() : villageFacingYaw;
        double rad = Math.toRadians(yaw);
        Vec3 fwd = new Vec3(Math.sin(rad), 0.0, Math.cos(rad));
        Vec3 camPos = p.add(fwd.scale(wide ? 6.0 : 3.2)).add(0.0, 1.6, 0.0);
        return new CutsceneSession.CameraPose(camPos, look);
    }

    @Nullable
    private static CutsceneSession.CameraPose dynamicCrabPose() {
        Vec3 p;
        Entity c = crabEntityId >= 0 && CutsceneClient.MC.level != null ? CutsceneClient.MC.level.getEntity(crabEntityId) : null;
        Vec3 vec3 = p = c != null ? c.position() : crabSpawnPos;
        if (p == null) {
            return null;
        }
        float yaw = c != null ? c.getYRot() : 0.0f;
        double rad = Math.toRadians(yaw);
        Vec3 fwd = new Vec3(Math.sin(rad), 0.0, Math.cos(rad));
        double h = c != null ? (double)c.getBbHeight() : 2.0;
        double frac = (CutsceneClient.elapsedSeconds() - CutsceneTimeline.AMETHYST_SHOT_START) / Math.max(0.001, CutsceneTimeline.AMETHYST_SHOT_END - CutsceneTimeline.AMETHYST_SHOT_START);
        frac = Math.max(0.0, Math.min(1.0, frac));
        Vec3 camPos = p.add(fwd.scale(4.2)).add(0.0, 0.3 + 0.8 * frac, 0.0);
        double lookY = p.y + 0.2 + (h - 0.2) * frac;
        Vec3 look = new Vec3(p.x, lookY, p.z);
        // 2.6.0：遮挡回拉——巨蟹贴墙时固定 4.2 格前置机位会插进墙里（穿模视角），
        // 从注视点向机位做一次碰撞射线，命中方块则回撤到命中点前 0.4 格。
        camPos = pullbackIfBlocked(look, camPos);
        return new CutsceneSession.CameraPose(camPos, look);
    }

    /**
     * 2.6.0：机位遮挡回拉。从注视点到目标机位做 COLLIDER 射线，
     * 命中方块时把机位拉回命中点之前（保底 1.2 格可视距离），避免相机插入墙体。
     */
    private static Vec3 pullbackIfBlocked(Vec3 look, Vec3 cam) {
        var lvl = MC.level;
        if (lvl == null || look == null || cam == null) {
            return cam;
        }
        try {
            net.minecraft.world.phys.Vec3 l = new net.minecraft.world.phys.Vec3(look.x, look.y, look.z);
            net.minecraft.world.phys.Vec3 c2 = new net.minecraft.world.phys.Vec3(cam.x, cam.y, cam.z);
            var ctx = new net.minecraft.world.level.ClipContext(l, c2,
                    net.minecraft.world.level.ClipContext.Block.COLLIDER,
                    net.minecraft.world.level.ClipContext.Fluid.NONE,
                    MC.getCameraEntity() != null ? MC.getCameraEntity() : MC.player);
            net.minecraft.world.phys.HitResult hit = lvl.clip(ctx);
            if (hit != null && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) {
                net.minecraft.world.phys.Vec3 dir = c2.subtract(l);
                double len = dir.length();
                if (len > 0.01) {
                    double hitLen = hit.getLocation().subtract(l).length();
                    double safe = Math.max(1.2, hitLen - 0.4);
                    net.minecraft.world.phys.Vec3 pulled = l.add(dir.normalize().scale(Math.min(safe, len)));
                    return new Vec3(pulled.x, pulled.y, pulled.z);
                }
            }
        } catch (Throwable ignored) {
            // 射线失败按原机位使用（不影响演出时间轴）
        }
        return cam;
    }

    @Nullable
    private static CutsceneSession.CameraPose commanderPose() {
        Vec3 p;
        Entity c = commanderEntityId >= 0 && CutsceneClient.MC.level != null ? CutsceneClient.MC.level.getEntity(commanderEntityId) : null;
        Vec3 vec3 = p = c != null ? c.position() : commanderSpawnPos;
        if (p == null) {
            return null;
        }
        float yaw = c != null ? c.getYRot() : 0.0f;
        double rad = Math.toRadians(yaw);
        Vec3 fwd = new Vec3(-Math.sin(rad), 0.0, Math.cos(rad));
        Vec3 side = new Vec3(-fwd.z, 0.0, fwd.x);
        double frac = (CutsceneClient.elapsedSeconds() - 145.14) / Math.max(0.001, 10.470000000000027);
        frac = Math.max(0.0, Math.min(1.0, frac));
        double dist = 5.6 - 0.8 * frac;
        Vec3 camPos = p.add(fwd.scale(-dist)).add(side.scale(1.5)).add(0.0, 2.6, 0.0);
        double lookY = p.y + (c != null ? Math.min(1.9, (double)c.getBbHeight() * 0.75) : 1.5);
        Vec3 look = new Vec3(p.x, lookY, p.z);
        return new CutsceneSession.CameraPose(camPos, look);
    }

    @Nullable
    private static CutsceneSession.CameraPose forestArenaPose(double t) {
        if (forestArenaCenter == null) {
            return null;
        }
        // 2.2.8_pre5 分镜语义修正：本段（11.060~20.160s，对上「暗影森林 / 乐土」两句字幕）
        // 是【暗影森林自然环境的简短概要特写】，竞技场结构此刻尚未落地（见 ShadowArenaStage
        // .placeArena 推迟到 BOSS 段）。旧版这里从地表 +88~+100 高空俯拍竞技场全貌，与定案不符；
        // 改为贴地表上方约 3~5 格的低机位、绕选址中心缓慢横移 + 轻微抬升，直视自然林地
        // （红仙人掌林地表 / 暗影树冠），把环境本身作为画面主体，画面里没有任何临时结构。
        Vec3 anchor = new Vec3(CutsceneClient.forestArenaCenter.x, forestGroundY, CutsceneClient.forestArenaCenter.z);
        Vec3 fwd = dirRef;
        Vec3 side = perpRef;
        // 2.8.25：与主路径 ShadowWorldManager.storyboardPose 同口径——两段式 smootherstep，
        // 段内加减速缓冲、无匀速滑轨感；段间在 5s 处交叉混合，避免瞬间跳切。
        double local = Math.max(0.0, Math.min(1.0, (t - 11.06) / 9.10)) * 9.10; // 相对秒数 0~9.1
        double w2 = CinematicEase.blendWeight(local, 5.0, CinematicEase.DEFAULT_BLEND);
        double k1 = CinematicEase.ease(local / 5.0);
        double k2 = CinematicEase.ease((local - 5.0) / 4.1);
        // 第一段：侧前方推进 + 轻微抬升（缓入缓出）。
        double dist1 = 14.0 - 5.0 * k1;
        double lift1 = 3.2 + 0.8 * k1;
        double lateral1 = -6.0 + 12.0 * k1;
        // 第二段：横移巡览 + 视线抬高，始终贴地表、绝不升高空。
        double dist2 = 9.0 - 1.0 * k2;
        double lift2 = 4.0 + 0.9 * k2;
        double lateral2 = 6.0 + 4.0 * k2;
        double dist = dist1 + (dist2 - dist1) * w2;
        double lift = lift1 + (lift2 - lift1) * w2;
        double lateral = lateral1 + (lateral2 - lateral1) * w2;
        double liftLook = (2.6 + 0.9 * k1) + ((2.6 + 0.9) - (2.6 + 0.9 * k1)) * w2;
        Vec3 cam = anchor.add(fwd.scale(dist)).add(side.scale(lateral)).add(0.0, lift, 0.0);
        Vec3 look = anchor.add(fwd.scale(-3.0)).add(side.scale(lateral * 0.35)).add(0.0, liftLook, 0.0);
        return new CutsceneSession.CameraPose(cam, look);
    }

    @Nullable
    private static CutsceneSession.CameraPose trollBossPose() {
        Vec3 p;
        Entity c = trollBossEntityId >= 0 && CutsceneClient.MC.level != null ? CutsceneClient.MC.level.getEntity(trollBossEntityId) : null;
        Vec3 vec3 = p = c != null ? c.position() : trollAltarPos;
        if (p == null) {
            return null;
        }
        double frac = (CutsceneClient.elapsedSeconds() - 157.38) / Math.max(0.001, 6.693000000000012);
        frac = Math.max(0.0, Math.min(1.0, frac));
        double height = c != null ? (double)c.getBbHeight() : 6.0;
        double angle = 1.5707963267948966 - frac * 0.75;
        double dist = 11.0 - 1.6 * frac;
        Vec3 camPos = new Vec3(p.x + Math.cos(angle) * dist, p.y + 1.4 + 0.9 * frac, p.z + Math.sin(angle) * dist);
        double lookY = p.y + Math.min(height * 0.85, 2.6 + 2.2 * frac);
        Vec3 look = new Vec3(p.x, lookY, p.z);
        return new CutsceneSession.CameraPose(camPos, look);
    }

    static {
        bossEntityId = -1;
        cameraEntityId = -1;
        villagerEntityId = -1;
        villagerEntityType = "minecraft:villager";
        crabEntityId = -1;
        commanderEntityId = -1;
        trollBossEntityId = -1;
        cinematicFov = 1.0f;
        playerRef = Vec3.ZERO;
        bossRef = Vec3.ZERO;
        dirRef = new Vec3(1.0, 0.0, 0.0);
        perpRef = new Vec3(0.0, 0.0, 1.0);
        vdirRef = new Vec3(0.0, 0.0, 1.0);
        SHOTS = List.of();
        QUEEN_DIALOGUE_SHOTS = List.of();
    }

    private record Shot(double at, double dur, Vec3 posA, Vec3 lookA, Vec3 posB, Vec3 lookB) {
    }
}
