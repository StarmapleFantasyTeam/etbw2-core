package sfmod.etbw2.narrative.server;

import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.network.protocol.game.ClientboundSetChunkCacheCenterPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

/**
 * 电影舞台投递器：把<b>远端舞台区域</b>的地形与叙事实体「流式投递」给演出玩家，
 * 而玩家本体<b>不传送</b>——始终留在触发点面对 NPC 听故事，机位（相机）飞到舞台处拍摄。
 *
 * <p><b>为什么需要它</b>：客户端区块缓存只有一个中心（跟随服务端下发的
 * {@code SetChunkCacheCenter} 包），且只接受中心 ± 视距范围内的区块；而 vanilla 实体
 * 跟踪同样只覆盖玩家周边。演出舞台位于几百至几千格外时，地形与实体都不会自然下发。</p>
 *
 * <ul>
 *   <li><b>地形</b>：预布置阶段 {@code setChunkForced} 强制生成/加载舞台区块；
 *       {@link #startStream()} 时下发 {@code SetChunkCacheCenter(舞台)} 并把强制区块
 *       （由内向外）逐 tick 附带光照推送给客户端；</li>
 *   <li><b>实体</b>：舞台实体（巨龙 / 尸壳 / 遗魂 / 宝珠 / 演示村民等）走<b>手动同步</b>——
 *       {@code AddEntity} 一次 + 每 tick {@code TeleportEntity / RotateHead} 跟随服务端
 *       权威位置，元数据（隐身切换等）周期刷新；</li>
 *   <li><b>收尾</b>：{@link #restore()} 移除同步实体、解除强制加载（清理非必要地形缓存）、
 *       把区块中心与玩家周边 5×5 区块发回去，客户端恢复原地视野。</li>
 * </ul>
 *
 * <p>时序约定：预布置阶段只 {@link #begin()}（强制加载 + 等待生成）；正式时间轴内
 * 由演出处理器在镜头切往舞台的时刻调用 {@link #startStream()}；收尾统一 {@link #restore()}。</p>
 */
public final class CinematicRelay {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    /**
     * 每 tick 下发预算（v1.5.8：区块序列化在低端设备上极耗时——实测一口气 169 个区块
     * 让服务器单帧卡死 9.2 秒、客户端 FPS 掉到 1 且长时间无法完成网格构建）。
     * 改为每 tick 最多 2 个 + 25ms 时间预算双重限制，把下发摊到数秒内完成。
     */
    private static final int CHUNKS_PER_TICK = 2;
    private static final long BUDGET_NANOS = 25_000_000L;
    /** 实体元数据刷新周期（tick）：隐身切换等最迟此时同步。 */
    private static final int META_REFRESH_PERIOD = 5;

    /** 待同步实体（服务端权威 → 每 tick 手动推送给客户端）。 */
    private static final class Tracked {
        final Entity entity;
        boolean added;

        Tracked(Entity entity) {
            this.entity = entity;
        }
    }

    private final ServerPlayer viewer;
    private final ServerLevel level;
    private final ChunkPos centerChunk;
    private final int radius;
    /** 服务器原视距（restore 时归还）。 */
    private final int savedRadius;
    /** 按环距由内向外排序的强制区块（= 下发顺序）。 */
    private final List<ChunkPos> forced = new ArrayList<>();
    private final ArrayDeque<ChunkPos> pending = new ArrayDeque<>();
    private final List<Tracked> tracked = new ArrayList<>();
    private final IntSet removedSent = new IntOpenHashSet();

    /** 标签：中心已切到舞台、区块开始下发。 */
    private boolean streaming;
    /** 是否向客户端发送过视距调整包（restore 时仅此情况才还原）。 */
    private boolean radiusChanged;
    /** 已调用 restore（幂等守卫）。 */
    private boolean finished;
    /**
     * 2.2.7 地形渲染修复：「实景传送模式」——玩家本体被真实传送到舞台，
     * 客户端区块缓存中心由原版流送跟随玩家，本类<b>不再</b>迁移 chunk cache center、
     * 不再手动下发区块、restore 也不再归还中心。仅保留强制加载（服务端侧预生成）
     * 与实体同步能力。plot2 / plot3 等未启用本模式的剧情行为完全不变。
     */
    private boolean passthrough;
    private int tickCount;

    /**
     * @param viewer   投递目标（演出玩家，全程不被传送）
     * @param level    舞台所在维度
     * @param anchor   舞台锚点（世界坐标，取整到区块）
     * @param radius   强制加载 / 下发半径（区块）
     */
    public CinematicRelay(ServerPlayer viewer, ServerLevel level, BlockPos anchor, int radius) {
        this.viewer = viewer;
        this.level = level;
        this.centerChunk = new ChunkPos(anchor);
        this.radius = Math.max(1, radius);
        this.savedRadius = level.getServer().getPlayerList().getViewDistance();
        // 由内向外强制加载（保证镜头最常看的舞台中心最先就绪 / 最先下发）
        for (int ring = 0; ring <= this.radius; ring++) {
            for (int dx = -ring; dx <= ring; dx++) {
                for (int dz = -ring; dz <= ring; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) {
                        continue;
                    }
                    ChunkPos cp = new ChunkPos(centerChunk.x + dx, centerChunk.z + dz);
                    try {
                        level.setChunkForced(cp.x, cp.z, true);
                        forced.add(cp);
                        pending.add(cp);
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        LOGGER.info("[cinematic-relay] staged region at {} (radius={} chunks, {} forced)",
                centerChunk, this.radius, forced.size());
    }

    /** 预布置入口（幂等）：本构造器已强制加载；此方法供语义清晰调用。 */
    public void begin() {
        // 强制加载在构造器完成；区块生成由服务端 chunk 系统异步推进。
    }

    /**
     * 2.2.7：启用「实景传送模式」（plot1 村庄段）。玩家真实传送后，原版区块流送会
     * 自然把舞台区块送进客户端渲染网格；{@code SetChunkCacheCenter} 只改两个 int，
     * 不会让 {@code LevelRenderer}/{@code ViewArea} 按远端相机重建网格——这正是
     * 「pending=0 但村庄仍是纯紫虚空」的根因。启用后本类退化为纯实体同步 +
     * 服务端强制加载，{@link #startStream()} 与 {@link #restore()} 的中心迁移全部跳过。
     */
    public void beginPassthrough() {
        this.passthrough = true;
        this.pending.clear();   // 不再手动下发任何区块
        LOGGER.info("[cinematic-relay] passthrough enabled at {} — terrain owned by vanilla streaming after real teleport",
                centerChunk);
    }

    /** 服务端侧舞台区块是否全部加载完成（FULL 状态，可下发 / 可取地表高度）。 */
    public boolean chunksLoaded() {
        for (ChunkPos cp : forced) {
            if (level.getChunkSource().getChunkNow(cp.x, cp.z) == null) {
                return false;
            }
        }
        return !forced.isEmpty();
    }

    /**
     * 2.2.7 补全：中心 3×3 锚点区块是否已全部加载为 FULL（plot4 就绪门控范式）。
     * 只等取景最关键的 9 块，避免为整个投递半径等待过久；{@code getChunkNow} 返回的
     * 是 {@link LevelChunk}（即已 FULL），因此可直接用于取地表前的就绪判定。
     */
    public boolean anchorChunksLoaded() {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (level.getChunkSource().getChunkNow(centerChunk.x + dx, centerChunk.z + dz) == null) {
                    return false;
                }
            }
        }
        return true;
    }

    /** 是否全部区块已下发完成（startStream 之后才有意义）。 */
    public boolean allChunksSent() {
        return streaming && pending.isEmpty();
    }

    /**
     * 把客户端区块中心切到舞台并开始下发（由演出处理器在镜头切往舞台的时刻调用；
     * 客户端此后渲染舞台地形，玩家周边区块暂被挤出缓存——收尾由 {@link #restore()} 归还）。
     */
    public void startStream() {
        if (passthrough) {
            // 实景传送模式：不下发 SetChunkCacheCenter / ChunkCacheRadius，也不手动推区块。
            // 客户端渲染网格由原版按真实传送后的玩家位置重建。
            LOGGER.info("[cinematic-relay] passthrough — startStream() intentionally skipped at {}", centerChunk);
            return;
        }
        if (streaming || finished) {
            return;
        }
        streaming = true;
        // 客户端区块缓存半径必须覆盖舞台区域（服务器视距可能小于投递半径）。
        // 注意：半径包会让客户端整块重建缓存（丢弃已加载区块），因此仅在必要时发送，
        // 且 restore 时只在「确实改过」的情况下才还原，避免无谓的缓存重建。
        if (radius + 2 > savedRadius) {
            radiusChanged = true;
            send(new net.minecraft.network.protocol.game.ClientboundSetChunkCacheRadiusPacket(radius + 2));
        }
        send(new ClientboundSetChunkCacheCenterPacket(centerChunk.x, centerChunk.z));
        LOGGER.info("[cinematic-relay] streaming started at {} ({} chunks pending)",
                centerChunk, pending.size());
    }

    /** 注册一个叙事实体进入手动同步（AddEntity 一次 + 逐 tick 位置/朝向跟随）。 */
    public void track(@Nullable Entity entity) {
        if (entity == null || !entity.isAlive()) {
            return;
        }
        removedSent.remove(entity.getId());
        for (Tracked t : tracked) {
            if (t.entity == entity) {
                return;
            }
        }
        tracked.add(new Tracked(entity));
    }

    /**
     * 2.2.7 复核（第六轮实机）：强制重发某实体的 spawn 包（{@link ClientboundAddEntityPacket}）。
     * 场景：实体 spawn 包首次下发时，<b>客户端所在区块尚未编译渲染</b>（如村庄段玩家
     * 真实传送前，村庄距触发点数百格）——原版 {@code LevelRenderer} 对「实体所在 chunk
     * 未编译」的实体一律跳过渲染（{@code isChunkCompiled} 检查），且区块后来编译也
     * 不会补渲染已注入实体。玩家传送到位、区块编译完成后重发 spawn 包，实体即走
     * 100% 原版渲染路径出现。
     */
    public void resync(@Nullable Entity entity) {
        if (entity == null || finished) {
            return;
        }
        removedSent.remove(entity.getId());
        for (Tracked t : tracked) {
            if (t.entity == entity) {
                t.added = false;
                return;
            }
        }
        tracked.add(new Tracked(entity));
    }

    /** 每 tick 推进：下发待发区块 + 同步实体。仅由演出处理器在开始下发后调用。 */
    public void tick() {
        if (finished) {
            return;
        }
        tickCount++;
        if (streaming && !passthrough && !pending.isEmpty()) {
            int budget = CHUNKS_PER_TICK;
            long deadline = System.nanoTime() + BUDGET_NANOS;
            int requeued = 0;
            while (budget > 0 && requeued < pending.size() && System.nanoTime() < deadline) {
                ChunkPos cp = pending.pollFirst();
                LevelChunk chunk = level.getChunkSource().getChunkNow(cp.x, cp.z);
                if (chunk == null) {
                    // 尚未加载完：排到队尾等下一轮（不阻塞后面的区块）
                    pending.addLast(cp);
                    requeued++;
                    continue;
                }
                try {
                    send(new ClientboundLevelChunkWithLightPacket(
                            chunk, level.getLightEngine(), null, null));
                } catch (Throwable t) {
                    LOGGER.warn("[cinematic-relay] chunk send failed at {}: {}", cp, t.toString());
                }
                budget--;
            }
        }
        // v1.8.7 诊断：每 40 tick（约 2s）汇报下发进度——不再置于 pending 非空门内，
        // 服务器冻结恢复后也能看到队列是否清空。
        if (streaming && tickCount % 40 == 0) {
            LOGGER.info("[cinematic-relay][diag] tick={} pending={} tracked={}",
                    tickCount, pending.size(), tracked.size());
        }
        syncEntities();
    }

    private void syncEntities() {
        for (var it = tracked.iterator(); it.hasNext(); ) {
            Tracked t = it.next();
            Entity e = t.entity;
            if (e == null || e.isRemoved()) {
                if (e != null && removedSent.add(e.getId())) {
                    send(new ClientboundRemoveEntitiesPacket(e.getId()));
                    LOGGER.info("[cinematic-relay] entity removed id={} (server-side removed)",
                            e.getId());
                }
                it.remove();
                continue;
            }
            if (!t.added) {
                int ecx = e.blockPosition().getX() >> 4;
                int ecz = e.blockPosition().getZ() >> 4;
                if (level.getChunkSource().getChunkNow(ecx, ecz) == null) {
                    continue;   // 实体所在区块未加载完：等下一 tick
                }
                try {
                    send(new ClientboundAddEntityPacket(e));
                    sendMeta(e);
                    t.added = true;
                    LOGGER.info("[cinematic-relay] entity synced id={} {} at {}",
                            e.getId(), e.getClass().getSimpleName(), e.blockPosition());
                } catch (Throwable ignored) {
                }
                continue;
            }
            try {
                // 位置 + 朝向（20Hz 权威推送，客户端插值渲染）
                send(new ClientboundTeleportEntityPacket(e));
                send(new ClientboundRotateHeadPacket(e,
                        (byte) ((int) (e.getYHeadRot() * 256.0F / 360.0F))));
                if (tickCount % META_REFRESH_PERIOD == 0) {
                    sendMeta(e);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private void sendMeta(Entity e) {
        try {
            var values = e.getEntityData().getNonDefaultValues();
            if (values != null) {
                send(new ClientboundSetEntityDataPacket(e.getId(), values));
            }
        } catch (Throwable ignored) {
        }
    }

    /** 收尾（幂等）：移除同步实体、解除强制加载、区块中心与玩家周边视野归还客户端。 */
    public void restore() {
        if (finished) {
            return;
        }
        finished = true;
        streaming = false;
        pending.clear();
        // 1) 移除手动同步的实体
        for (Tracked t : tracked) {
            if (t.entity != null && !t.entity.isRemoved() && removedSent.add(t.entity.getId())) {
                try {
                    send(new ClientboundRemoveEntitiesPacket(t.entity.getId()));
                } catch (Throwable ignored) {
                }
            }
        }
        tracked.clear();
        // 2) 解除强制加载（清理非必要地形缓存，直到真正走到哪里再自然加载）
        for (ChunkPos cp : forced) {
            try {
                level.setChunkForced(cp.x, cp.z, false);
            } catch (Throwable ignored) {
            }
        }
        forced.clear();
        // 3) 区块中心与视距归还玩家 + 归还玩家周边 5×5 区块（含光照）
        //    实景传送模式下跳过：中心本就跟随服务端玩家位置（切回时原版自己会同步），
        //    此时若再手动发 SetChunkCacheCenter / 5×5 补发，反而会在回传窗口里把客户端
        //    缓存中心错设到「调用瞬间玩家所在的村庄」，与随后到达的原版位置包打架。
        ChunkPos pc = viewer.chunkPosition();
        if (passthrough) {
            LOGGER.info("[cinematic-relay] restored in passthrough mode (forced chunks released at {}, center left to vanilla)",
                    centerChunk);
            return;
        }
        if (radiusChanged) {
            send(new net.minecraft.network.protocol.game.ClientboundSetChunkCacheRadiusPacket(savedRadius));
        }
        send(new ClientboundSetChunkCacheCenterPacket(pc.x, pc.z));
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(pc.x + dx, pc.z + dz);
                if (chunk != null) {
                    try {
                        send(new ClientboundLevelChunkWithLightPacket(
                                chunk, level.getLightEngine(), null, null));
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        LOGGER.info("[cinematic-relay] restored (center back to player at {})", pc);
    }

    /**
     * v2.2.7：跨场景真实传送<b>回传</b>后立即补发周边地形（含光照）。
     *
     * <p>玩家从远端舞台传送回触发点时，客户端区块缓存随玩家整体重建，原版流送从零开始，
     * 弱设备上「传回后短暂空白」可持续十余秒（实测出现在「这些可怜虫」台词段）。传送后
     * 同一 tick 显式下发 chunk cache center + 周边区块包，客户端 ViewArea 重建时数据已在手，
     * 空窗缩短到 1~2 秒。</p>
     *
     * <p>必须在 {@code player.teleportTo} <b>之后</b>调用：位置包先到，客户端 center
     * 才会同步到触发点，随后到达的区块包才在接收范围内。</p>
     */
    public static void pushTerrainAround(ServerPlayer viewer, ChunkPos center, int radius) {
        try {
            if (viewer.connection == null) {
                return;
            }
            viewer.connection.send(new ClientboundSetChunkCacheCenterPacket(center.x, center.z));
            int pushed = 0;
            ServerLevel level = viewer.serverLevel();
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    LevelChunk chunk = level.getChunkSource().getChunkNow(center.x + dx, center.z + dz);
                    if (chunk != null) {
                        try {
                            viewer.connection.send(new ClientboundLevelChunkWithLightPacket(
                                    chunk, level.getLightEngine(), null, null));
                            pushed++;
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
            LOGGER.info("[cinematic-relay] post-teleport pre-warm: pushed {} chunks around {} (r={})",
                    pushed, center, radius);
        } catch (Throwable t) {
            LOGGER.warn("[cinematic-relay] pushTerrainAround failed", t);
        }
    }

    private void send(net.minecraft.network.protocol.Packet<?> packet) {
        if (viewer.connection != null) {
            viewer.connection.send(packet);
        }
    }
}
