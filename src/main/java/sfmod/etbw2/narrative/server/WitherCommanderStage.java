package sfmod.etbw2.narrative.server;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * 凋零骷髅司令官引导段舞台（2.2.8）：plot1cg「踏入暗影森林之前」在<b>触发点附近</b>真实召唤
 * 一只 {@code shadowlands:wither_skeleton_commander}（软依赖，缺失则整段优雅跳过），作为引导
 * 实体供镜头取景。实体 NoAI 站桩、无敌、静音，演出结束 / 跳过后回收。
 *
 * <p><b>落点算法（用户定案）</b>：以触发点为圆心做<b>环形扫描</b>——
 * <ol>
 *   <li>半径从 20 格向内递减，每圈 24 个方位（优先玩家正前方），取<b>第一个</b>可站陆地，
 *       即「20 格内最远能站人的陆地」；</li>
 *   <li>可站判定：脚下实心可站、非液体 / 非树叶、身体 2 格通透、该柱体无液体（海面 /
 *       水下自动排除，绝不在海面上落脚）；</li>
 *   <li>若 20 格内全是海域（找不到任何可站陆地），则在玩家正前方 20 格处造一座
 *       <b>10×10 临时石砖平台</b>落脚；每个被替换方块的原状态都记录，还原时逐格恢复。</li>
 * </ol>
 * 与村庄实景不同：这里<b>不搬地形、不传送玩家</b>，只是就近生成一个演示实体（必要时加一块
 * 临时平台），所以与主世界群系天然一致。</p>
 */
public final class WitherCommanderStage {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    /** 软依赖实体：shadowlands 的凋灵骷髅司令（zh_cn 名即「凋灵骷髅司令」）。 */
    private static final ResourceLocation COMMANDER_RL =
            new ResourceLocation("shadowlands", "wither_skeleton_commander");

    /** 环形扫描最大半径（格）——用户定案「20 格内最远」。 */
    private static final int MAX_RADIUS = 20;
    /** 环形扫描最小半径（格）——避免贴脸生成。 */
    private static final int MIN_RADIUS = 6;
    /** 每圈采样方位数（24 → 每 15° 一个候选点）。 */
    private static final int ANGLE_SAMPLES = 24;

    /** 临时平台边长（格）——用户定案 10×10。 */
    private static final int PLATFORM_SIZE = 10;
    /** 临时平台相对最高地表（含液面）再抬高多少格，避免被浪淹。 */
    private static final int PLATFORM_LIFT = 1;

    /** 还原时逐格复原的记录项。 */
    private static final class PosState {
        final BlockPos pos;
        final BlockState prev;

        PosState(BlockPos pos, BlockState prev) {
            this.pos = pos;
            this.prev = prev;
        }
    }

    /** 一次司令官布置的快照（含实体、落点、平台记录；还原幂等）。 */
    public static final class Snapshot {
        final ServerLevel level;
        int entityId = -1;
        @Nullable Vec3 landing;
        boolean platformBuilt;
        boolean restored;
        final List<PosState> platformBlocks = new ArrayList<>();

        Snapshot(ServerLevel level) {
            this.level = level;
        }
    }

    private WitherCommanderStage() {
    }

    /**
     * 布置司令官：环形扫描落点（全海域则造临时平台）→ 软依赖生成实体。
     *
     * @return 快照（含实体 id / 落点 / 平台记录）；shadowlands 缺失或生成失败返回 null（调用方整段跳过）
     */
    @Nullable
    public static Snapshot stage(ServerLevel level, Vec3 anchor, float yaw) {
        Snapshot snap = new Snapshot(level);
        try {
            Vec3 landing = findLanding(level, anchor, yaw);
            if (landing == null) {
                landing = buildPlatform(level, anchor, yaw, snap);
                LOGGER.info("[plot1cg] wither commander — no standable land within {} blocks, "
                        + "built {}x{} temporary platform at {}", MAX_RADIUS, PLATFORM_SIZE, PLATFORM_SIZE, landing);
            } else {
                LOGGER.info("[plot1cg] wither commander — farthest standable land within {} blocks at {}",
                        MAX_RADIUS, landing);
            }
            snap.landing = landing;

            int id = spawn(level, landing, anchor);
            if (id < 0) {
                // shadowlands 缺席 / 生成失败：整段优雅跳过，若已造平台则一并还原，不留残迹
                LOGGER.warn("[plot1cg] shadowlands:wither_skeleton_commander unavailable — "
                        + "commander guide segment skipped");
                restore(snap);
                return null;
            }
            snap.entityId = id;
            LOGGER.info("[plot1cg] wither commander staged (id={}) at {}", id, landing);
            return snap;
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg] wither commander stage failed: {}", t.toString());
            restore(snap);
            return null;
        }
    }

    /**
     * 环形扫描：半径从 20 向内递减，每圈优先正前方，返回第一个可站陆地（即 20 格内最远的陆地）。
     * 全海域 / 无可站点返回 null。
     */
    @Nullable
    static Vec3 findLanding(ServerLevel level, Vec3 anchor, float yaw) {
        int ax = (int) Math.floor(anchor.x);
        int az = (int) Math.floor(anchor.z);
        // 与全项目一致的前向量约定：yaw=0 → +Z，fwd=(-sin yaw, 0, cos yaw)
        double yawRad = Math.toRadians(yaw);
        double fwdBase = Math.atan2(-Math.sin(yawRad), Math.cos(yawRad));

        for (int r = MAX_RADIUS; r >= MIN_RADIUS; r--) {
            for (int k = 0; k < ANGLE_SAMPLES; k++) {
                // 从正前方开始，左右交替扩散（k=0 正前；1/2 两侧；3/4 更偏……）
                int sector = (k % 2 == 0) ? (k / 2) : -((k + 1) / 2);
                double angle = fwdBase + sector * (2.0 * Math.PI / ANGLE_SAMPLES);
                int bx = ax + (int) Math.round(Math.sin(angle) * r);
                int bz = az + (int) Math.round(Math.cos(angle) * r);
                Vec3 stand = standableLandAt(level, bx, bz);
                if (stand != null) {
                    return stand;
                }
            }
        }
        return null;
    }

    /** 该 XZ 柱体是否有可站陆地（脚底坐标）；海面 / 水下 / 树叶 / 屋檐下一律排除。 */
    @Nullable
    private static Vec3 standableLandAt(ServerLevel level, int bx, int bz) {
        try {
            int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, bx, bz);
            // 从表面向下探 4 格，找第一块实心可站方块
            for (int y = top; y >= top - 4 && y > level.getMinBuildHeight(); y--) {
                BlockPos p = new BlockPos(bx, y, bz);
                if (!standable(level, p)) {
                    continue;
                }
                // 身体 2 格通透（站在水里时水是流体 → passable=false → 跳过，自然排除海面）
                if (!passable(level, new BlockPos(bx, y + 1, bz))
                        || !passable(level, new BlockPos(bx, y + 2, bz))) {
                    continue;
                }
                return new Vec3(bx + 0.5, y + 1.0, bz + 0.5);
            }
            return null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 全海域兜底：正前方 20 格造 10×10 石砖平台，返回平台顶面中心（脚底）。 */
    private static Vec3 buildPlatform(ServerLevel level, Vec3 anchor, float yaw, Snapshot snap) {
        double yawRad = Math.toRadians(yaw);
        int cx = (int) Math.floor(anchor.x + (-Math.sin(yawRad)) * MAX_RADIUS);
        int cz = (int) Math.floor(anchor.z + Math.cos(yawRad) * MAX_RADIUS);
        int surface = level.getHeight(Heightmap.Types.WORLD_SURFACE, cx, cz);
        int topY = Math.max(surface + PLATFORM_LIFT, level.getSeaLevel() + PLATFORM_LIFT);
        BlockState brick = Blocks.STONE_BRICKS.defaultBlockState();
        int half = PLATFORM_SIZE / 2;
        for (int dx = -half; dx < PLATFORM_SIZE - half; dx++) {
            for (int dz = -half; dz < PLATFORM_SIZE - half; dz++) {
                BlockPos p = new BlockPos(cx + dx, topY - 1, cz + dz);
                snap.platformBlocks.add(new PosState(p, level.getBlockState(p)));
                level.setBlock(p, brick, 3);
            }
        }
        snap.platformBuilt = true;
        return new Vec3(cx + 0.5, topY, cz + 0.5);
    }

    /** 软依赖生成司令官：NoAI + 持久化 + 无敌 + 静音，面朝触发点（玩家）。 */
    static int spawn(ServerLevel level, Vec3 landing, Vec3 anchor) {
        EntityType<?> type = ForgeRegistries.ENTITY_TYPES.getValue(COMMANDER_RL);
        if (type == null) {
            return -1;
        }
        Entity e = type.create(level);
        if (e == null) {
            return -1;
        }
        e.moveTo(landing.x, landing.y + 0.1, landing.z, 0.0F, 0.0F);
        if (e instanceof Mob mob) {
            mob.setNoAi(true);
            mob.setPersistenceRequired();
        }
        e.setInvulnerable(true);
        e.setSilent(true);
        // 面朝触发点：fwd=(-sin yaw, 0, cos yaw) → yaw=atan2(-dx, dz)
        double dx = anchor.x - landing.x;
        double dz = anchor.z - landing.z;
        float faceYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        e.setYRot(faceYaw);
        e.setYHeadRot(faceYaw);
        level.addFreshEntity(e);
        return e.getId();
    }

    /** 还原：丢弃实体 + 逐格恢复平台原方块（幂等）。 */
    public static void restore(@Nullable Snapshot snap) {
        if (snap == null || snap.restored) {
            return;
        }
        snap.restored = true;
        try {
            if (snap.entityId >= 0) {
                Entity e = snap.level.getEntity(snap.entityId);
                if (e != null) {
                    e.discard();
                }
            }
            for (PosState ps : snap.platformBlocks) {
                snap.level.setBlock(ps.pos, ps.prev, 3);
            }
            snap.platformBlocks.clear();
            LOGGER.info("[plot1cg] wither commander restored (entity discarded, platform reverted)");
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg] wither commander restore failed: {}", t.toString());
        }
    }

    /** 落点周边 3×3 区块（供调用方加入 CutsceneChunkGuard 保活，弱设备防卸载）。 */
    public static List<ChunkPos> chunksAround(@Nullable Snapshot snap) {
        List<ChunkPos> out = new ArrayList<>();
        if (snap == null || snap.landing == null) {
            return out;
        }
        ChunkPos c = new ChunkPos(new BlockPos((int) Math.floor(snap.landing.x),
                (int) Math.floor(snap.landing.y), (int) Math.floor(snap.landing.z)));
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                out.add(new ChunkPos(c.x + dx, c.z + dz));
            }
        }
        return out;
    }

    // ---- 站位 / 通透判定（与 VillageStage 同口径）----

    /** 脚下是否可站：非空、有碰撞、非液体、非树叶。 */
    private static boolean standable(ServerLevel level, BlockPos pos) {
        BlockState st = level.getBlockState(pos);
        if (st.isAir() || !st.getFluidState().isEmpty() || st.is(BlockTags.LEAVES)) {
            return false;
        }
        try {
            return !st.getCollisionShape(level, pos).isEmpty();
        } catch (Throwable t) {
            return true;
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
}
