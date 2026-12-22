package sfmod.etbw2.narrative.server;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.network.VillageVillagerPacket;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * 村庄舞台（v1.5.2 重构，v2.2.7 第 26 轮落点/机位校验）：plot1cg「暗影之日」演出不再原地
 * 生成假村庄，而是<b>寻找世界中最近的真实村庄</b>（{@code StructureTags.VILLAGE}），在村庄
 * 内挑一处<b>室外开阔地表</b>生成一名演示专用村民，并同时挑出<b>不穿墙、视线无遮挡</b>的
 * 近景 / 中景摄像机机位，随实体信息一起下发给客户端。
 *
 * <p>地形一个方块都不搬：村庄本来就是它自己（草原 / 沙漠 / 雪原 / 针叶林皆可），不存在
 * 「把村庄复制到触发点后与触发点群系对不上」的问题。演示村民与镜头都使用<b>同一个真实
 * 村庄的绝对世界坐标</b>。</p>
 *
 * <p>2.2.7 第 26 轮（用户定案「方案 B」）：旧逻辑固定 {@code 中心 +4 格 / WORLD_SURFACE+1}
 * 生成，落点可能撞进墙里、站在屋顶或树叶上；变异特写机位又按村民 yaw 硬推 3.2 格，
 * 机位可能落在墙内 / 墙外被墙挡住。现改为候选点扫描 + 逐点硬校验：
 * <ol>
 *   <li><b>落点</b>：脚下实心可站、非液体 / 非树叶、身体 2 格通透、头顶 4 格通透（＝室外）；</li>
 *   <li><b>机位</b>：自身所在格通透、该 XZ 的 {@code WORLD_SURFACE} 高度图不会把相机顶到
 *       屋顶 / 树冠上、机位到村民头部连线逐 0.35 格采样无遮挡；</li>
 *   <li><b>村民朝向</b>：面朝校验通过的机位（不再面朝站在旁边的玩家）。</li>
 * </ol>
 * 严格模式找不到时自动放宽一档重试，最坏情况退回旧单点逻辑（客户端有 ghost 与钳制旁路兜底）。</p>
 *
 * <p>演示村民出生即 {@code NoAI} 站桩，变异句末 2.1 秒由服务端强制变异为「暗影村民」
 * （{@code shadow_fog:shadow_villager}，软依赖；缺失时优雅跳过变异）。CG 结束后
 * {@link #restore} 丢弃演示村民并解除强制加载，真实村庄与世界零改动。</p>
 */
public final class VillageStage {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    /** 寻找村庄的搜索半径（区块）。 */
    private static final int SEARCH_RADIUS_CHUNKS = 100;
    /** 旧版兜底：演示村民相对村庄中心的水平偏移。 */
    private static final double VILLAGER_OFFSET = 4.0;
    /** 强制加载村庄区块的半径（区块，围绕村庄中心）。 */
    private static final int FORCE_LOAD_RADIUS = 2;
    /** 变异后暗影村民的清理搜索半径（方块，围绕演示村民生成点）。 */
    private static final AABB MUTATED_CLEANUP_BOX = new AABB(-4, -4, -4, 4, 4, 4);
    private static final ResourceLocation SHADOW_VILLAGER_RL =
            new ResourceLocation("shadow_fog", "shadow_villager");

    // ---- 2.2.7 第 26 轮：落点 / 机位候选扫描参数 ----
    /** 候选落点相对村庄中心的水平半径（格），由内向外。 */
    private static final int[] SPAWN_RADII = {4, 6, 8, 10, 12, 14};
    /** 每圈候选方位数。 */
    private static final int SPAWN_ANGLES = 12;
    /** 相对 WORLD_SURFACE 高度图向上 / 向下探测站位的格数。 */
    private static final int STAND_SCAN_UP = 2;
    private static final int STAND_SCAN_DOWN = 12;
    /** 严格模式要求落点头顶通透的格数（判定「室外、不在屋檐 / 树下」）。 */
    private static final int HEADROOM_STRICT = 4;
    /** 放宽模式要求落点头顶通透的格数。 */
    private static final int HEADROOM_LOOSE = 2;
    /** 近景 / 中景机位距村民的水平距离（格）。 */
    private static final double CAMERA_CLOSE_DIST = 3.2;
    private static final double CAMERA_WIDE_DIST = 6.0;
    /** 机位眼高（相对村民脚底）。 */
    private static final double CAMERA_EYE_OFFSET = 1.6;
    /** 机位候选方位数。 */
    private static final int CAMERA_ANGLES = 16;
    /** 视线采样步长（格）。 */
    private static final double SIGHT_STEP = 0.35;

    private VillageStage() {
    }

    /**
     * 寻找世界中离原点最近的真实村庄中心（XZ）。
     *
     * @return 村庄中心（地表）坐标（{@code Vec3}）；未找到或无可生成结构时返回 null
     */
    @Nullable
    public static Vec3 findNearestVillage(ServerLevel level, Vec3 origin) {
        try {
            BlockPos center = level.findNearestMapStructure(
                    net.minecraft.tags.StructureTags.VILLAGE,
                    new BlockPos((int) Math.floor(origin.x), (int) Math.floor(origin.y), (int) Math.floor(origin.z)),
                    SEARCH_RADIUS_CHUNKS, false);
            if (center == null) {
                LOGGER.info("[plot1cg] no village found within {} chunks", SEARCH_RADIUS_CHUNKS);
                return null;
            }
            LOGGER.info("[plot1cg] nearest village found at {}", center.toShortString());
            return new Vec3(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg] findNearestMapStructure failed: {}", t.toString());
            return null;
        }
    }

    /**
     * 在村庄内挑一处室外开阔地表生成演示专用村民，挑出合法摄像机机位，并强制加载村庄区块。
     *
     * @param center 村庄中心（来自 {@link #findNearestVillage}）
     * @return 快照（还原时传回）；生成失败返回 null
     */
    @Nullable
    public static Snapshot stageVillage(ServerLevel level, BlockPos center, ServerPlayer player) {
        try {
            int cx = center.getX();
            int cz = center.getZ();

            Placement pl = findOpenPlacement(level, center, true);
            boolean strict = pl != null;
            if (pl == null) {
                pl = findOpenPlacement(level, center, false);
            }
            if (pl == null) {
                // 最坏兜底：完全沿用旧单点逻辑，机位留空 → 客户端走旧相对机位算法。
                int bx = (int) Math.floor(cx + VILLAGER_OFFSET);
                int bz = (int) Math.floor(cz + VILLAGER_OFFSET);
                int sy = level.getHeight(Heightmap.Types.WORLD_SURFACE, bx, bz);
                pl = new Placement();
                pl.spawn = new Vec3(cx + VILLAGER_OFFSET, sy + 1.0, cz + VILLAGER_OFFSET);
                pl.yaw = (float) (Math.atan2(player.getX() - pl.spawn.x,
                        player.getZ() - pl.spawn.z) * 180.0 / Math.PI);
                pl.cameraClose = null;
                pl.cameraWide = null;
                strict = false;
                LOGGER.warn("[plot1cg] no open village placement found — falling back to legacy single point {}",
                        pl.spawn);
            }

            Villager v = EntityType.VILLAGER.create(level);
            if (v == null) {
                LOGGER.warn("[plot1cg] villager entity creation failed");
                return null;
            }
            v.moveTo(pl.spawn.x, pl.spawn.y, pl.spawn.z, pl.yaw, 0.0F);
            v.setPersistenceRequired();   // 演示期间不被清除
            // 出生即冻结（NoAI）+ 面朝已校验机位站桩，避免变异特写前乱走 80+ 秒。
            v.setNoAi(true);
            level.addFreshEntity(v);

            List<ChunkPos> forced = new ArrayList<>();
            int ccx = cx >> 4;
            int ccz = cz >> 4;
            for (int dx = -FORCE_LOAD_RADIUS; dx <= FORCE_LOAD_RADIUS; dx++) {
                for (int dz = -FORCE_LOAD_RADIUS; dz <= FORCE_LOAD_RADIUS; dz++) {
                    ChunkPos cp = new ChunkPos(ccx + dx, ccz + dz);
                    if (level.setChunkForced(cp.x, cp.z, true)) {
                        forced.add(cp);
                    }
                }
            }

            Snapshot snap = new Snapshot(level);
            snap.demoVillagerId = v.getId();
            snap.spawnPos = pl.spawn;
            snap.facingYaw = pl.yaw;
            snap.cameraClose = pl.cameraClose;
            snap.cameraWide = pl.cameraWide;
            snap.placementStrict = strict;
            snap.villageCenter = new Vec3(cx, level.getHeight(Heightmap.Types.WORLD_SURFACE, cx, cz), cz);
            snap.forcedChunks = forced;
            LOGGER.info("[plot1cg] village placement selected (strict={}, spawn={}, camClose={}, camWide={}, yaw={}, candidates={})",
                    strict, fmt(pl.spawn), fmt(pl.cameraClose), fmt(pl.cameraWide),
                    String.format("%.1f", pl.yaw), pl.candidates);
            return snap;
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg] village staging failed: {}", t.toString());
            return null;
        }
    }

    private static String fmt(@Nullable Vec3 v) {
        return v == null ? "none" : String.format("(%.1f,%.1f,%.1f)", v.x, v.y, v.z);
    }

    // ==================== 落点 / 机位候选扫描（2.2.7 第 26 轮） ====================

    /** 一次选点结果。 */
    private static final class Placement {
        Vec3 spawn;
        @Nullable Vec3 cameraClose;
        @Nullable Vec3 cameraWide;
        float yaw;
        int candidates;
    }

    /**
     * 绕村庄中心扫候选点，找到第一个「室外开阔站位 + 至少一个合法机位方位」的组合。
     *
     * @param strict true = 头顶 4 格通透 + 机位高度图校验；false = 放宽到 2 格、机位只校验自身与视线
     */
    @Nullable
    private static Placement findOpenPlacement(ServerLevel level, BlockPos center, boolean strict) {
        int tested = 0;
        int headroom = strict ? HEADROOM_STRICT : HEADROOM_LOOSE;
        for (int radius : SPAWN_RADII) {
            for (int a = 0; a < SPAWN_ANGLES; a++) {
                double ang = 2.0 * Math.PI * a / SPAWN_ANGLES;
                int x = center.getX() + (int) Math.round(Math.cos(ang) * radius);
                int z = center.getZ() + (int) Math.round(Math.sin(ang) * radius);
                int y = findStandY(level, x, z, headroom);
                if (y == Integer.MIN_VALUE) {
                    continue;
                }
                tested++;
                Vec3 spawn = new Vec3(x + 0.5, y, z + 0.5);

                Vec3 close = null;
                Vec3 wide = null;
                for (int ca = 0; ca < CAMERA_ANGLES; ca++) {
                    double cang = 2.0 * Math.PI * ca / CAMERA_ANGLES;
                    Vec3 c = cameraAt(level, spawn, cang, CAMERA_CLOSE_DIST, strict);
                    if (c == null) {
                        continue;
                    }
                    close = c;
                    // 中景优先与近景同方位（近→中景不硬切方向）；该方位不通则再独立找。
                    wide = cameraAt(level, spawn, cang, CAMERA_WIDE_DIST, strict);
                    break;
                }
                if (close == null) {
                    continue;   // 该落点四周都被墙/建筑包住，换下一个落点
                }
                if (wide == null) {
                    for (int ca = 0; ca < CAMERA_ANGLES; ca++) {
                        wide = cameraAt(level, spawn, 2.0 * Math.PI * ca / CAMERA_ANGLES,
                                CAMERA_WIDE_DIST, strict);
                        if (wide != null) {
                            break;
                        }
                    }
                }
                if (wide == null) {
                    wide = close;   // 客户端用 FOV 差异区分近/中景，机位退化为同一绝对点
                }

                Placement pl = new Placement();
                pl.spawn = spawn;
                pl.cameraClose = close;
                pl.cameraWide = wide;
                // 村民面朝近景机位（Minecraft yaw：面朝方向 = (-sin yaw, 0, cos yaw)，
                // 故由方向向量反推 yaw 用 atan2(-dx, dz)；旧式 atan2(dx, dz) 会镜像，
                // 导致村民在特写里背对/侧对镜头——pre23 修复）。
                pl.yaw = (float) (Math.atan2(-(close.x - spawn.x), close.z - spawn.z) * 180.0 / Math.PI);
                pl.candidates = tested;
                return pl;
            }
        }
        return null;
    }

    /** 从高度图附近自上而下找一个开阔站位的 y；找不到返回 {@code Integer.MIN_VALUE}。 */
    private static int findStandY(ServerLevel level, int x, int z, int headroom) {
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
        for (int y = top + STAND_SCAN_UP; y >= top - STAND_SCAN_DOWN; y--) {
            if (openStand(level, x, y, z, headroom)) {
                return y;
            }
        }
        return Integer.MIN_VALUE;
    }

    /**
     * 开阔站位：脚下实心可站、身体 2 格通透、头顶 {@code headroom} 格通透。
     * 头顶检查把「屋顶 / 屋檐 / 树冠下」判为室内并排除——既保证村民在室外，
     * 也保证客户端 {@code WORLD_SURFACE} 贴地钳制不会把机位顶到屋顶上。
     */
    private static boolean openStand(ServerLevel level, int x, int y, int z, int headroom) {
        if (!standable(level, new BlockPos(x, y - 1, z))) {
            return false;
        }
        if (!passable(level, new BlockPos(x, y, z))
                || !passable(level, new BlockPos(x, y + 1, z))) {
            return false;
        }
        for (int h = 2; h <= headroom + 1; h++) {
            if (!passable(level, new BlockPos(x, y + h, z))) {
                return false;
            }
        }
        return true;
    }

    /** 脚下是否可站：非空、有碰撞、非液体、非树叶。 */
    private static boolean standable(ServerLevel level, BlockPos pos) {
        BlockState st = level.getBlockState(pos);
        if (st.isAir() || !st.getFluidState().isEmpty() || st.is(BlockTags.LEAVES)) {
            return false;
        }
        try {
            return !st.getCollisionShape(level, pos).isEmpty();
        } catch (Throwable t) {
            return true;   // 某些 mod 方块取形状失败：宁可当成可站，由后续通透检查兜底
        }
    }

    /** 是否通透（实体 / 相机可穿过）：空气或无碰撞箱，且非液体。 */
    private static boolean passable(ServerLevel level, BlockPos pos) {
        BlockState st = level.getBlockState(pos);
        if (!st.getFluidState().isEmpty()) {
            return false;
        }
        if (st.isAir()) {
            return true;
        }
        try {
            return st.getCollisionShape(level, pos).isEmpty();
        } catch (Throwable t) {
            return false;
        }
    }

    /** 生成某方位 / 距离上的候选机位，合法则返回，否则 null。 */
    @Nullable
    private static Vec3 cameraAt(ServerLevel level, Vec3 spawn, double angle, double dist, boolean strict) {
        Vec3 cam = new Vec3(spawn.x + Math.sin(angle) * dist,
                spawn.y + CAMERA_EYE_OFFSET,
                spawn.z + Math.cos(angle) * dist);
        return cameraValid(level, spawn, cam, strict) ? cam : null;
    }

    /**
     * 机位硬校验（用户点名的「摄像机不能卡墙里 / 不能被墙挡住村民变异特写」）：
     * <ol>
     *   <li>机位自身所在格与头上一格通透（相机不在实体方块内）；</li>
     *   <li>严格模式下，该 XZ 的 {@code WORLD_SURFACE} 高度图须≈村民地面，否则客户端
     *       {@code clampAboveGround} 会把相机顶到屋顶 / 树冠上；</li>
     *   <li>村民头部 → 机位连线逐 {@link #SIGHT_STEP} 格采样，全部通透（视线无遮挡）。</li>
     * </ol>
     */
    private static boolean cameraValid(ServerLevel level, Vec3 spawn, Vec3 cam, boolean strict) {
        int bx = (int) Math.floor(cam.x);
        int by = (int) Math.floor(cam.y);
        int bz = (int) Math.floor(cam.z);
        if (!passable(level, new BlockPos(bx, by, bz))
                || !passable(level, new BlockPos(bx, by + 1, bz))) {
            return false;
        }
        if (strict) {
            int surface = level.getHeight(Heightmap.Types.WORLD_SURFACE, bx, bz);
            if (surface + 0.9 > cam.y + 0.6) {
                return false;
            }
        }
        Vec3 look = spawn.add(0, 1.3, 0);
        double dist = look.distanceTo(cam);
        int steps = Math.max(1, (int) Math.ceil(dist / SIGHT_STEP));
        for (int i = 1; i < steps; i++) {
            Vec3 p = look.lerp(cam, (double) i / steps);
            if (!passable(level, new BlockPos((int) Math.floor(p.x),
                    (int) Math.floor(p.y), (int) Math.floor(p.z)))) {
                return false;
            }
        }
        return true;
    }

    /**
     * 构造村民信息包：统一带上服务端校验过的近景 / 中景机位绝对坐标，以及「面朝机位」的
     * yaw。正式演出、测试模式、变异换 id 三处共用，避免任何一处漏带机位导致镜头回退。
     */
    public static VillageVillagerPacket villagerPacket(@Nullable Snapshot snap, int entityId,
                                                       double x, double y, double z,
                                                       @Nullable String entityType,
                                                       double fallbackCenterX, double fallbackCenterZ) {
        double centerX = (snap != null && snap.villageCenter != null)
                ? snap.villageCenter.x : fallbackCenterX;
        double centerZ = (snap != null && snap.villageCenter != null)
                ? snap.villageCenter.z : fallbackCenterZ;
        float yaw = (snap != null) ? snap.facingYaw : 0.0F;
        Vec3 close = (snap != null) ? snap.cameraClose : null;
        Vec3 wide = (snap != null) ? snap.cameraWide : null;
        boolean valid = close != null && wide != null;
        if (close == null) {
            close = Vec3.ZERO;
        }
        if (wide == null) {
            wide = Vec3.ZERO;
        }
        return new VillageVillagerPacket(entityId, x, y, z, yaw, centerX, centerZ,
                entityType == null ? "minecraft:villager" : entityType,
                valid, close.x, close.y, close.z, wide.x, wide.y, wide.z);
    }

    /**
     * 计算村庄中心附近的地表安全站位（沿 X 偏移 offset 格，落在 WORLD_SURFACE 之上），
     * 供预布置阶段把玩家 / 蜂后传送到村庄舞台使用。
     */
    public static Vec3 villageGround(ServerLevel level, Vec3 center, double offset) {
        int cx = (int) Math.floor(center.x + offset);
        int cz = (int) Math.floor(center.z);
        int sy = level.getHeight(Heightmap.Types.WORLD_SURFACE, cx, cz);
        return new Vec3(cx + 0.5, sy + 1.0, cz + 0.5);
    }

    /**
     * 2.2.7 地形渲染修复：村庄实景段的<b>真实传送锚点</b>（玩家脚底所在的地表安全点）。
     *
     * <p>取演示村民生成点附近：村民与村庄建筑都在玩家跟踪 / 视距范围内，且该落点已通过
     * 「室外开阔」校验，玩家与镜头同处一片已编译地形。</p>
     *
     * @return y = {@code WORLD_SURFACE} 高度（脚底位置）；调用方 {@code +1.0} 后传给 teleportTo
     */
    @Nullable
    public static Vec3 sceneAnchor(ServerLevel level, @Nullable Snapshot snap, @Nullable Vec3 fallbackCenter) {
        Vec3 base = (snap != null && snap.spawnPos != null) ? snap.spawnPos : fallbackCenter;
        if (base == null) {
            return null;
        }
        int bx = (int) Math.floor(base.x);
        int bz = (int) Math.floor(base.z);
        int gy = level.getHeight(Heightmap.Types.WORLD_SURFACE, bx, bz);
        return new Vec3(bx + 0.5, gy, bz + 0.5);
    }

    /** 安全传送实体到指定位置（维度不变），失败静默。 */
    public static void teleport(Entity e, ServerLevel level, Vec3 pos, float yaw, float pitch) {
        try {
            e.teleportTo(pos.x, pos.y, pos.z);
            e.setYRot(yaw);
            e.setXRot(pitch);
            e.setYHeadRot(yaw);
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg] teleport to village failed: {}", t.toString());
        }
    }

    /** 将演示村民（id）变异为暗影村民后，更新快照记录的活动实体 id（供还原清理）。 */
    public static void markMutated(Snapshot snap, int newEntityId) {
        if (snap != null) {
            snap.demoVillagerId = newEntityId;
        }
    }

    /**
     * 演示村民 → 暗影村民（{@code shadow_fog:shadow_villager}，软依赖）。
     * 返回暗影村民实体 id；-1 = shadow_fog 缺席 / 生成失败（调用方优雅跳过）。
     */
    public static int mutateToShadowVillager(ServerLevel level, int villagerId) {
        Entity e = level.getEntity(villagerId);
        if (!(e instanceof Villager v) || !v.isAlive()) {
            return -1;
        }
        EntityType<?> shadowType = ForgeRegistries.ENTITY_TYPES.getValue(
                new ResourceLocation("shadow_fog", "shadow_villager"));
        if (shadowType == null) {
            return -1;
        }
        Entity shadow = shadowType.create(level);
        if (shadow == null) {
            return -1;
        }
        shadow.moveTo(v.getX(), v.getY(), v.getZ(), v.getYRot(), v.getXRot());
        // ShadowVillagerEntity extends Monster，和平难度下 Mob.checkDespawn 会在生成后一 tick
        // 内把它清掉；演出用暗影村民：持久化 + NoAI + 无敌 + 静音，全程存活到 restore。
        if (shadow instanceof Mob mob) {
            mob.setNoAi(true);
            mob.setPersistenceRequired();
        }
        shadow.setInvulnerable(true);
        shadow.setSilent(true);
        level.addFreshEntity(shadow);
        v.discard();
        return shadow.getId();
    }

    /** 还原：丢弃演示村民（含变异后的暗影村民）并解除强制加载；不改变任何真实村庄地形/村民。 */
    public static void restore(@Nullable Snapshot snap) {
        if (snap == null || snap.restored) {
            return;
        }
        snap.restored = true;
        try {
            ServerLevel level = snap.level;

            if (snap.demoVillagerId >= 0) {
                Entity e = level.getEntity(snap.demoVillagerId);
                if (e != null) {
                    e.discard();
                }
            }
            if (snap.spawnPos != null) {
                EntityType<?> st = ForgeRegistries.ENTITY_TYPES.getValue(SHADOW_VILLAGER_RL);
                if (st != null) {
                    AABB box = MUTATED_CLEANUP_BOX.move(snap.spawnPos);
                    for (Entity e : level.getEntitiesOfClass(Entity.class, box)) {
                        if (e.getType() == st) {
                            e.discard();
                        }
                    }
                }
            }
            for (ChunkPos cp : snap.forcedChunks) {
                try {
                    level.setChunkForced(cp.x, cp.z, false);
                } catch (Throwable ignored) {
                }
            }
            LOGGER.info("[plot1cg] village staging restored (demo villager removed, chunks released)");
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg] village restore failed: {}", t.toString());
        } finally {
            snap.forcedChunks.clear();
        }
    }

    /** 一次村庄舞台的快照（还原后释放）。 */
    public static final class Snapshot {
        final ServerLevel level;
        int demoVillagerId = -1;
        Vec3 spawnPos;
        float facingYaw;
        Vec3 villageCenter;
        /** 服务端校验通过的近景 / 中景机位（绝对世界坐标）；null = 客户端回退旧算法。 */
        @Nullable Vec3 cameraClose;
        @Nullable Vec3 cameraWide;
        boolean placementStrict;
        List<ChunkPos> forcedChunks = new ArrayList<>();
        boolean restored;

        private Snapshot(ServerLevel level) {
            this.level = level;
        }

        /** 村民应锁定的朝向：面朝已校验机位，保证变异特写拍到正脸。 */
        public float facingYaw() {
            return facingYaw;
        }

        /**
         * pre22：村民出生点（特写/中景机位全部按此绝对坐标取景）。
         * 锁定 AI 前先把村民钉回这里——村民锁定前有 AI 会游走，游走后
         * 机位仍对着出生点拍空位，表现为「村民跑到镜头外」。
         */
        @Nullable
        public Vec3 stagedSpawnPos() {
            return spawnPos;
        }
    }
}
