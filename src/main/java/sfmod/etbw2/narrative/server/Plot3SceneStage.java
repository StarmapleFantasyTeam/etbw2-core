package sfmod.etbw2.narrative.server;

import com.mojang.datafixers.util.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.cutscene.CutsceneConfig;
import sfmod.etbw2.narrative.cutscene.Plot3Timeline;
import sfmod.etbw2.narrative.network.NarrativePackets;
import sfmod.etbw2.narrative.network.Plot3ScenePacket;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * plot3cg 实景穿插舞台（2.2.10 新增）：完整复用 {@link Plot4DefiledStage} 验证过的
 * 「分帧渐进选址 → 异步常驻预载 → 硬切零等待 → 兜底降级」范式。
 *
 * <p>负责三套实景锚点的选址与就绪：</p>
 * <ol>
 *   <li><b>远古城市</b>（②④⑥⑧ 展示段）：定位最近 {@code minecraft:ancient_city}，
 *       异步预载取景点周边区块，扫描城市中心的 {@code deeperdarker:otherside_portal}
 *       回响传送门方块作为构图锚点；</li>
 *   <li><b>幽黯维度迷宫</b>（⑨ 跨维度特写）：在 {@code deeperdarker:otherside} 维度定位
 *       {@code etbw2:labyrinth_otherside}（DNL 迷宫由纯数据包 etbw2-otherside-labyrinth
 *       迁入 Otherside、会自然生成；兼容旧 ID {@code dungeonnowloading:labyrinth}），
 *       预载 boss_room 周边区块，扫描 {@code dungeonnowloading:chaos_spawner}
 *       混沌刷怪笼方块作为特写锚点。⑨ 段设计要求正对刷怪笼，找不到则降级城市近景，
 *       不做「自然地形假跨维度」；</li>
 *   <li><b>剧情段</b>（①③⑤⑦⑩）：无需选址，锚点 = 击杀点的咒翼灵骸 + 玩家朝向轴。</li>
 * </ol>
 *
 * <p>任一实景定位失败（范围内无结构 / 区块超时未就绪）→ 对应 {@code ok} 标志置 false，
 * 客户端把该段机位降级为剧情场景构图（演出完整性不受影响）——同 plot4 兜底口径。</p>
 */
public final class Plot3SceneStage {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    /**
     * 2.8.3：迷宫结构 ID 候选（按优先级）。beta5 数据包实际注册的是
     * {@code etbw2:labyrinth_otherside}（biome tag {@code #etbw2:has_structure/otherside}
     * 含 4 个 Otherside 群系、start_height=20、structure_set spacing=40）。
     * 旧代码写死的 {@code dungeonnowloading:labyrinth} 其 biome tag {@code #etbw2:never}
     * 为空 → 永远不生成 → ⑨ 段永远降级、从不真正跨维度进 Otherside。
     * 两个 ID 一起尝试以兼容新旧数据包版本。
     */
    private static final ResourceLocation[] LAB_STRUCTURE_IDS = {
            new ResourceLocation("etbw2", "labyrinth_otherside"),
            new ResourceLocation("dungeonnowloading", "labyrinth"),
    };

    /** 选址半径档位（格）：渐进尝试，找到即停。 */
    private static final int[] SEARCH_RADIUS_STEPS = {192, 384, 768};
    /** 两次选址尝试的间隔（tick）。 */
    private static final int SEARCH_ATTEMPT_INTERVAL_TICKS = 10;
    /** 城市预载半径（区块，13×13 常驻 + 异步生成到 FULL）。 */
    private static final int CITY_PREPARE_RADIUS_CHUNKS = 6;
    /** 迷宫预载半径（区块，5×5：⑨ 段只有 8s 近景）。 */
    private static final int LAB_PREPARE_RADIUS_CHUNKS = 2;
    /** 就绪底线（tick，自演出开始算）：城市 12s 段边界前必须就绪，放宽到 11s（220 tick）。 */
    private static final int CITY_READY_DEADLINE_TICKS = 220;
    /** 迷宫就绪底线：138s 段边界，放宽到 134s（2680 tick）。 */
    private static final int LAB_READY_DEADLINE_TICKS = 2680;
    /** 城市区块 FULL 等待上限（tick，12s；超时放弃城市实景段）。 */
    private static final int CITY_CHUNKS_WAIT_MAX_TICKS = 240;

    /** 选址/预载状态码（同 plot4 口径，测试管理器可转发加载界面）。 */
    public static final int STATUS_SEARCH = 1;
    public static final int STATUS_LOCATED = 2;
    public static final int STATUS_FALLBACK = 4;
    public static final int STATUS_ABORT = 8;

    private enum Phase {SEARCH, PREPARE, READY, FAILED}

    /** 城市子系统状态。 */
    private Phase cityPhase = Phase.SEARCH;
    private int citySearchAttempt;
    private int cityCooldown;
    /** 城市中心（结构包围盒中心）。 */
    @Nullable private Vec3 cityCenter;
    /** 回响传送门方块锚点（找不到则退化为城市中心）。 */
    @Nullable private Vec3 portalAnchor;
    /** 城市 spectator 取景点（安全地面站位）。 */
    @Nullable private Vec3 citySpot;
    /** 构图轴：portal → 城市内部（入口方向）单位水平向量。 */
    @Nullable private Vec3 cityF;
    private final List<ChunkPos> cityPrepareQueue = new ArrayList<>();
    private int cityPrepareCursor;
    private int cityChunksWaitTicks;

    /** 迷宫子系统状态。 */
    private Phase labPhase = Phase.SEARCH;
    private int labSearchAttempt;
    private int labCooldown;
    @Nullable private ServerLevel labLevel;
    @Nullable private Vec3 spawnerAnchor;
    /** 迷宫 spectator 取景点。 */
    @Nullable private Vec3 labSpot;
    /** 构图轴：刷怪笼 → 迷宫外围（相机从该方向推近）。 */
    @Nullable private Vec3 labF;
    private final List<ChunkPos> labPrepareQueue = new ArrayList<>();
    private int labPrepareCursor;

    /** 结果标志（发给客户端，决定机位是否降级）。 */
    private volatile boolean cityOk;
    private volatile boolean labOk;
    /** 城市实景是否允许（BOSS 必须死在主世界）。 */
    private final boolean cityAllowed;

    private final ServerLevel level;
    private final ServerLevel overworld;
    private final ServerPlayer player;
    private final Mob boss;
    private final CutsceneCameraRig camera;
    private final Vec3 savedPlayerPos;
    /** 常驻区块（当前维度 + 迷宫维度各一组），finish/abort 时释放。 */
    final Set<ChunkPos> cityChunks = new HashSet<>();
    final Set<ChunkPos> labChunks = new HashSet<>();

    Plot3SceneStage(ServerLevel level, ServerPlayer player, Mob boss,
                    CutsceneCameraRig camera, Vec3 savedPlayerPos) {
        this.level = level;
        this.overworld = level.getServer().overworld() != null ? level.getServer().overworld() : level;
        this.player = player;
        this.boss = boss;
        this.camera = camera;
        this.savedPlayerPos = savedPlayerPos;
        // 城市实景要求 BOSS 死在主世界（ancient_city 是主世界结构，跨维拍摄不再扩展）；
        // 否则 ②④⑥⑧ 展示段直接走兜底构图，演出完整性不受影响。
        this.cityAllowed = level == this.overworld;
    }

    // ==================== 就绪状态（handler 段边界动作查询） ====================

    public boolean isCityReady() {
        return cityOk;
    }

    public boolean isLabReady() {
        return labOk;
    }

    @Nullable
    public Vec3 getCitySpot() {
        return citySpot;
    }

    @Nullable
    public Vec3 getPortalAnchor() {
        return portalAnchor;
    }

    @Nullable
    public Vec3 getCityCenter() {
        return cityCenter;
    }

    @Nullable
    public Vec3 getLabSpot() {
        return labSpot;
    }

    @Nullable
    public ServerLevel getLabLevel() {
        return labLevel;
    }

    // ==================== 每 tick 状态机 ====================

    /** 服务端每 tick 推进（选址 / 异步预载）。开销受分帧保护，不卡主线程。 */
    public void tick(int elapsedTicks) {
        tickCity(elapsedTicks);
        tickLab(elapsedTicks);
    }

    // ---------- 远古城市 ----------

    private void tickCity(int elapsedTicks) {
        switch (cityPhase) {
            case SEARCH -> {
                if (!cityAllowed) {
                    cityPhase = Phase.FAILED;
                    return;
                }
                if (++cityCooldown < SEARCH_ATTEMPT_INTERVAL_TICKS) {
                    return;
                }
                cityCooldown = 0;
                int radius = citySearchAttempt < SEARCH_RADIUS_STEPS.length
                        ? SEARCH_RADIUS_STEPS[citySearchAttempt] : SEARCH_RADIUS_STEPS[SEARCH_RADIUS_STEPS.length - 1];
                citySearchAttempt++;
                BlockPos found = locateStructure(overworld,
                        new ResourceLocation("minecraft", "ancient_city"),
                        BlockPos.containing(boss.position()), radius);
                if (found != null) {
                    cityCenter = structureCenter(overworld, found,
                            new ResourceLocation("minecraft", "ancient_city"));
                    if (cityCenter == null) {
                        cityCenter = Vec3.atLowerCornerOf(found).add(0.5, 0, 0.5);
                    }
                    LOGGER.info("[plot3cg][stage] ancient_city located at {}", cityCenter);
                    beginPrepareCity();
                } else if (citySearchAttempt > SEARCH_RADIUS_STEPS.length) {
                    LOGGER.info("[plot3cg][stage] ancient_city not found within {} blocks — show segments fall back", radius);
                    cityPhase = Phase.FAILED;
                    pushScenePacket();
                }
            }
            case PREPARE -> {
                if (elapsedTicks > CITY_READY_DEADLINE_TICKS) {
                    LOGGER.info("[plot3cg][stage] city prepare deadline exceeded — fallback");
                    cityPhase = Phase.FAILED;
                    releaseChunks(overworld, cityChunks);
                    pushScenePacket();
                    return;
                }
                // 原版区块系统异步生成：每 tick 只查就绪状态，就绪即扫描传送门
                if (++cityChunksWaitTicks > CITY_CHUNKS_WAIT_MAX_TICKS
                        && !anchorChunksReady(overworld, cityCenter)) {
                    LOGGER.info("[plot3cg][stage] city chunks not FULL in time — fallback");
                    cityPhase = Phase.FAILED;
                    releaseChunks(overworld, cityChunks);
                    pushScenePacket();
                    return;
                }
                if (anchorChunksReady(overworld, cityCenter)) {
                    finishCityPrepare();
                }
            }
            default -> {
            }
        }
    }

    private void beginPrepareCity() {
        cityPhase = Phase.PREPARE;
        ChunkPos c = new ChunkPos(BlockPos.containing(cityCenter));
        CutsceneChunkGuard.forceAround(overworld, cityCenter, 1, cityChunks);
        for (int dx = -CITY_PREPARE_RADIUS_CHUNKS; dx <= CITY_PREPARE_RADIUS_CHUNKS; dx++) {
            for (int dz = -CITY_PREPARE_RADIUS_CHUNKS; dz <= CITY_PREPARE_RADIUS_CHUNKS; dz++) {
                if (dx * dx + dz * dz <= CITY_PREPARE_RADIUS_CHUNKS * CITY_PREPARE_RADIUS_CHUNKS) {
                    ChunkPos p = new ChunkPos(c.x + dx, c.z + dz);
                    overworld.setChunkForced(p.x, p.z, true);
                    cityChunks.add(p);
                    cityPrepareQueue.add(p);
                }
            }
        }
        LOGGER.info("[plot3cg][stage] city prepare: {} chunks forced (async gen)", cityPrepareQueue.size());
    }

    private void finishCityPrepare() {
        // 扫描回响传送门（城市中心区 ±24/±20）
        BlockPos portal = scanBlock(overworld, BlockPos.containing(cityCenter), 24, 20,
                id -> id.getNamespace().equals("deeperdarker") && id.getPath().equals("otherside_portal"));
        portalAnchor = portal != null
                ? Vec3.atLowerCornerOf(portal).add(0.5, 1.0, 0.5)
                : cityCenter.add(0, 2.0, 0);
        // spectator 取景点：传送门 → 城市内部方向 8 格处的安全地面
        Vec3 dir = horizontal(portal != null
                ? Vec3.atCenterOf(cityCenterBlock()).subtract(portalAnchor)
                : new Vec3(0, 0, 1));
        cityF = dir;
        Vec3 want = portalAnchor.add(dir.scale(9.0));
        citySpot = safeSpot(overworld, want, 8);
        if (citySpot == null) {
            LOGGER.info("[plot3cg][stage] no safe city spectator spot — fallback");
            cityPhase = Phase.FAILED;
            pushScenePacket();
            return;
        }
        cityPhase = Phase.READY;
        cityOk = true;
        LOGGER.info("[plot3cg][stage] city READY portal={} spot={} F={}",
                portalAnchor, citySpot, cityF);
        pushScenePacket();
    }

    private BlockPos cityCenterBlock() {
        return BlockPos.containing(cityCenter);
    }

    // ---------- 幽黯维度迷宫 ----------

    private void tickLab(int elapsedTicks) {
        switch (labPhase) {
            case SEARCH -> {
                if (++labCooldown < SEARCH_ATTEMPT_INTERVAL_TICKS) {
                    return;
                }
                labCooldown = 0;
                ServerLevel otherside = othersideLevel();
                if (otherside == null) {
                    labPhase = Phase.FAILED;
                    pushScenePacket();
                    return;
                }
                labLevel = otherside;
                int radius = labSearchAttempt < SEARCH_RADIUS_STEPS.length
                        ? SEARCH_RADIUS_STEPS[labSearchAttempt] : SEARCH_RADIUS_STEPS[SEARCH_RADIUS_STEPS.length - 1];
                labSearchAttempt++;
                // 2.8.3：依次尝试多个迷宫结构 ID（beta5 实际为 etbw2:labyrinth_otherside）。
                BlockPos found = null;
                ResourceLocation foundId = null;
                for (ResourceLocation sid : LAB_STRUCTURE_IDS) {
                    found = locateStructure(otherside, sid,
                            BlockPos.containing(player.position()), radius);
                    if (found != null) {
                        foundId = sid;
                        break;
                    }
                }
                if (found != null) {
                    Vec3 center = structureCenter(otherside, found, foundId);
                    if (center == null) {
                        center = Vec3.atLowerCornerOf(found).add(0.5, 4, 0.5);
                    }
                    LOGGER.info("[plot3cg][stage] labyrinth ({}) located in {} at {}",
                            foundId, otherside.dimension().location(), center);
                    beginPrepareLab(center);
                } else if (labSearchAttempt > SEARCH_RADIUS_STEPS.length) {
                    // 所有半径都找不到迷宫结构 → ⑨ 段降级为城市传送门近景特写。
                    // ⑨ 段设计要求「正对混沌刷怪笼」，不做「自然地形假跨维度」取景：
                    // 客户端 FRAME_LAB 在 labOk=false 时自动降级到城市近景，演出完整性不受影响。
                    LOGGER.info("[plot3cg][stage] labyrinth structure absent after all search radii — ⑨ falls back to city close-up");
                    labPhase = Phase.FAILED;
                    pushScenePacket();
                }
            }
            case PREPARE -> {
                if (elapsedTicks > LAB_READY_DEADLINE_TICKS) {
                    LOGGER.info("[plot3cg][stage] labyrinth prepare deadline exceeded — fallback");
                    labPhase = Phase.FAILED;
                    releaseChunks(labLevel, labChunks);
                    pushScenePacket();
                    return;
                }
                if (anchorChunksReady(labLevel, spawnerAnchorOrCenter())) {
                    finishLabPrepare();
                }
            }
            default -> {
            }
        }
    }

    private Vec3 spawnerAnchorOrCenter() {
        return spawnerAnchor != null ? spawnerAnchor : labLastCenter;
    }

    @Nullable
    private Vec3 labLastCenter;

    private void beginPrepareLab(Vec3 center) {
        labPhase = Phase.PREPARE;
        labLastCenter = center;
        labSpot = safeSpot(labLevel, center.add(0, 1, 0), 6);
        ChunkPos c = new ChunkPos(BlockPos.containing(center));
        CutsceneChunkGuard.forceAround(labLevel, center, 1, labChunks);
        for (int dx = -LAB_PREPARE_RADIUS_CHUNKS; dx <= LAB_PREPARE_RADIUS_CHUNKS; dx++) {
            for (int dz = -LAB_PREPARE_RADIUS_CHUNKS; dz <= LAB_PREPARE_RADIUS_CHUNKS; dz++) {
                ChunkPos p = new ChunkPos(c.x + dx, c.z + dz);
                labLevel.setChunkForced(p.x, p.z, true);
                labChunks.add(p);
                labPrepareQueue.add(p);
            }
        }
        LOGGER.info("[plot3cg][stage] labyrinth prepare: {} chunks forced", labPrepareQueue.size());
    }

    private void finishLabPrepare() {
        // 扫描混沌刷怪笼方块（boss_room 内 chaos_spawner_* 家族）
        BlockPos spawner = scanBlock(labLevel, BlockPos.containing(labLastCenter), 14, 8,
                id -> (id.getNamespace().equals("dungeonnowloading") || id.getNamespace().equals("etbw2"))
                        && id.getPath().startsWith("chaos_spawner"));
        Vec3 core = spawner != null
                ? Vec3.atLowerCornerOf(spawner).add(0.5, 1.0, 0.5)
                : labLastCenter.add(0, 1.5, 0);
        spawnerAnchor = core;
        // 构图轴：从迷宫中心指向刷怪笼的反方向（相机从回廊内侧推向核心）
        Vec3 outward = horizontal(core.subtract(labLastCenter));
        if (outward.lengthSqr() < 1.0E-4) {
            outward = new Vec3(0, 0, 1);
        }
        labF = outward;
        labOk = true;
        labPhase = Phase.READY;
        LOGGER.info("[plot3cg][stage] labyrinth READY spawner={} F={}", core, labF);
        pushScenePacket();
    }

    // ==================== 段边界传送（handler 调用） ====================

    /** 切到城市取景点（②④⑥⑧ 段）。返回 false = 未就绪（保持剧情场景，客户端降级）。 */
    public boolean toCity() {
        if (!cityOk || citySpot == null) {
            return false;
        }
        teleportWithin(level, citySpot);
        return true;
    }

    /** 切回剧情场景（③⑤⑦ 段）。 */
    public void toStory() {
        teleportWithin(level, savedPlayerPos);
    }

    /**
     * ⑨ 段：跨维度场景渲染（plot1 范式）——把 Otherside 迷宫 boss_room 区块注入当前世界渲染，
     * 玩家本体不传送、零覆盖、一镜到底。调用 {@link ShadowWorldServer#start} 预注入并立即
     * {@link ShadowWorldServer#engage} 揭幕；相机不跨维度重建（仍由 plot3 FRAME_LAB 机位接管）。
     * camMode=3 = 影子只渲染区块、相机透传给剧情相机（同 plot1 村庄段）。
     *
     * @return 当前相机实体 id（-1 = 未就绪/注入失败，handler 走城市近景降级）
     */
    public int toLabyrinth() {
        if (!labOk || labLevel == null || spawnerAnchor == null) {
            return -1;
        }
        if (ShadowWorldServer.isRunning()) {
            // 已由 prepareLabyrinthOverlay 预注入，直接揭幕。
            ShadowWorldServer.engage("plot3 labyrinth enter (138s)");
            int camId = camera.currentId();
            LOGGER.info("[plot3cg][stage] labyrinth overlay engaged (camId={})", camId);
            return camId;
        }
        float yaw = labF != null
                ? (float) (Math.atan2(-labF.x, -labF.z) * 180.0 / Math.PI)
                : player.getYRot();
        int durSec = (int) Math.ceil(Plot3Timeline.FADE_START - Plot3Timeline.SEG9_TO_LABYRINTH) + 2;
        ShadowWorldServer.start(player, labLevel.dimension().location(),
                spawnerAnchor.x, spawnerAnchor.y, spawnerAnchor.z,
                durSec, 4, true, 3, yaw);
        ShadowWorldServer.engage("plot3 labyrinth enter (138s)");
        int camId = camera.currentId();
        LOGGER.info("[plot3cg][stage] labyrinth overlay started+engaged (camId={})", camId);
        return camId;
    }

    /** ⑨ 段预注入：在迷宫就绪后、138s 揭幕前调用， BLOCKING 无关的后台区块流送。 */
    public void prepareLabyrinthOverlay() {
        if (!labOk || labLevel == null || spawnerAnchor == null || ShadowWorldServer.isRunning()) {
            return;
        }
        float yaw = labF != null
                ? (float) (Math.atan2(-labF.x, -labF.z) * 180.0 / Math.PI)
                : player.getYRot();
        int durSec = (int) Math.ceil(Plot3Timeline.FADE_START - Plot3Timeline.SEG9_TO_LABYRINTH) + 2;
        // manualEnd=true + camMode=3：只预注入区块、相机透传给 plot3 FRAME_LAB，节点再 engage。
        ShadowWorldServer.start(player, labLevel.dimension().location(),
                spawnerAnchor.x, spawnerAnchor.y, spawnerAnchor.z,
                durSec, 4, true, 3, yaw);
        LOGGER.info("[plot3cg][stage] labyrinth overlay ARMED (pre-inject) center={}", spawnerAnchor);
    }

    /** ⑩ 段：结束跨维度渲染、恢复玩家所在真实世界。玩家本体从未传送，无需回程传送。 */
    public int backToStoryCross() {
        if (ShadowWorldServer.isRunning()) {
            ShadowWorldServer.finish("plot3 labyrinth leave (146s)");
        }
        return camera.currentId();
    }

    private void teleportWithin(ServerLevel lvl, Vec3 to) {
        player.teleportTo(lvl, to.x, to.y, to.z, player.getYRot(), 0.0F);
        camera.teleportTo(lvl, to.x, to.y, to.z);
    }

    // ==================== 广播 ====================

    /** 当前锚点/标志全量下发给客户端（就绪状态变化时调用）。 */
    public void pushScenePacket() {
        try {
            NarrativePackets.INSTANCE.send(
                    net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                    new Plot3ScenePacket(
                            -1, // cameraId 不变时由 handler 填；-1 = 保持当前
                            cityOk, labOk,
                            portalAnchor, cityF, citySpot,
                            spawnerAnchor, labF, labSpot));
        } catch (Throwable t) {
            LOGGER.warn("[plot3cg][stage] scene packet push failed: {}", t.toString());
        }
    }

    /** 带相机 id 的下发（跨维度切换后）。 */
    public void pushScenePacket(int cameraId, int scene) {
        try {
            NarrativePackets.INSTANCE.send(
                    net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                    new Plot3ScenePacket(cameraId, cityOk, labOk,
                            portalAnchor, cityF, citySpot,
                            spawnerAnchor, labF, labSpot));
        } catch (Throwable t) {
            LOGGER.warn("[plot3cg][stage] scene packet push failed: {}", t.toString());
        }
        LOGGER.info("[plot3cg][stage] scene packet pushed (cam={} scene={})", cameraId, scene);
    }

    // ==================== 生命周期 ====================

    public void release() {
        releaseChunks(overworld, cityChunks);
        releaseChunks(labLevel, labChunks);
    }

    private void releaseChunks(@Nullable ServerLevel lvl, Set<ChunkPos> chunks) {
        if (lvl == null) {
            return;
        }
        for (ChunkPos p : chunks) {
            try {
                lvl.setChunkForced(p.x, p.z, false);
            } catch (Throwable ignored) {
            }
        }
        chunks.clear();
    }

    // ==================== 工具 ====================

    @Nullable
    private ServerLevel othersideLevel() {
        String dim = CutsceneConfig.PLOT3_LABYRINTH_DIMENSION_ID.get();
        ResourceLocation rl = ResourceLocation.tryParse(dim);
        if (rl == null) {
            return null;
        }
        return level.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, rl));
    }

    /** 定位最近结构（原版 findNearestMapStructure 同步扫描，分帧调用）。 */
    @Nullable
    private BlockPos locateStructure(ServerLevel lvl, ResourceLocation structureId, BlockPos from, int radius) {
        try {
            Structure structure = lvl.registryAccess().registryOrThrow(Registries.STRUCTURE).get(structureId);
            if (structure == null) {
                return null;
            }
            Holder<Structure> holder = Holder.direct(structure);
            Pair<BlockPos, Holder<Structure>> found = lvl.getChunkSource().getGenerator()
                    .findNearestMapStructure(lvl, HolderSet.direct(holder), from, radius, false);
            return found != null ? found.getFirst() : null;
        } catch (Throwable t) {
            LOGGER.warn("[plot3cg][stage] locate {} failed: {}", structureId, t.toString());
            return null;
        }
    }

    /** 结构包围盒中心（找不到 start 则返回 null）。 */
    @Nullable
    private Vec3 structureCenter(ServerLevel lvl, BlockPos found, ResourceLocation structureId) {
        try {
            Structure structure = lvl.registryAccess().registryOrThrow(Registries.STRUCTURE).get(structureId);
            List<StructureStart> starts = lvl.structureManager()
                    .startsForStructure(new ChunkPos(found), s -> s == structure);
            if (!starts.isEmpty()) {
                BoundingBox bb = starts.get(0).getBoundingBox();
                BlockPos c = bb.getCenter();
                return new Vec3(c.getX() + 0.5, c.getY(), c.getZ() + 0.5);
            }
        } catch (Throwable t) {
            LOGGER.warn("[plot3cg][stage] structure center failed: {}", t.toString());
        }
        return null;
    }

    /** 锚点 3×3 区块是否全部 FULL（客户端可渲染）。 */
    private boolean anchorChunksReady(@Nullable ServerLevel lvl, @Nullable Vec3 anchor) {
        if (lvl == null || anchor == null) {
            return false;
        }
        ChunkPos c = new ChunkPos(BlockPos.containing(anchor));
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (lvl.getChunkSource().getChunk(c.x + dx, c.z + dz, ChunkStatus.FULL, false) == null) {
                    return false;
                }
            }
        }
        return true;
    }

    /** 在锚点附近扫描满足条件的方块（小范围，仅预载完成后调用）。 */
    @Nullable
    private BlockPos scanBlock(ServerLevel lvl, BlockPos center, int hRadius, int vRadius,
                               java.util.function.Predicate<ResourceLocation> test) {
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (int dy = vRadius; dy >= -vRadius; dy--) {
            for (int dx = -hRadius; dx <= hRadius; dx++) {
                for (int dz = -hRadius; dz <= hRadius; dz++) {
                    BlockPos p = center.offset(dx, dy, dz);
                    BlockState st = lvl.getBlockState(p);
                    ResourceLocation id = ForgeRegistries.BLOCKS.getKey(st.getBlock());
                    if (id != null && test.test(id)) {
                        double d = VectorDist(p, center);
                        if (d < bestD) {
                            bestD = d;
                            best = p;
                        }
                    }
                }
            }
        }
        return best;
    }

    private static double VectorDist(BlockPos a, BlockPos b) {
        double dx = a.getX() - b.getX();
        double dy = (a.getY() - b.getY()) * 2.0;
        double dz = a.getZ() - b.getZ();
        return dx * dx + dy * dy + dz * dz;
    }

    /** 安全站位：从 want 向下/向上找「下方实心 + 2 格空气」的落点，找不到返回 null。 */
    @Nullable
    private Vec3 safeSpot(ServerLevel lvl, Vec3 want, int searchRange) {
        BlockPos w = BlockPos.containing(want);
        for (int r = 0; r <= searchRange; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                        continue;
                    }
                    Vec3 hit = columnSpot(lvl, w.offset(dx, 0, dz));
                    if (hit != null) {
                        return hit;
                    }
                }
            }
        }
        return null;
    }

    /** 单列扫描：y±10 内找「实心 + 上下 2 格空气」落点。 */
    @Nullable
    private Vec3 columnSpot(ServerLevel lvl, BlockPos column) {
        int baseY = column.getY();
        for (int dy = 6; dy >= -10; dy--) {
            BlockPos p = column.offset(0, dy, 0);
            BlockState floor = lvl.getBlockState(p);
            if (!floor.isSolidRender(lvl, p) || !lvl.getFluidState(p).isEmpty()) {
                continue;
            }
            BlockState a1 = lvl.getBlockState(p.above());
            BlockState a2 = lvl.getBlockState(p.above(2));
            if (a1.isAir() && a2.isAir()) {
                return new Vec3(p.getX() + 0.5, p.getY() + 1.0, p.getZ() + 0.5);
            }
        }
        return null;
    }

    /** 水平单位向量（长度过小则返回 +Z）。 */
    private Vec3 horizontal(Vec3 v) {
        Vec3 h = new Vec3(v.x, 0, v.z);
        if (h.lengthSqr() < 1.0E-6) {
            return new Vec3(0, 0, 1);
        }
        return h.normalize();
    }
}
