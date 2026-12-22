package sfmod.etbw2.narrative.client.ic;

import io.netty.buffer.Unpooled;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderBuffers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacketData;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Iterator;

/**
 * 2.8.9：跨维度「独立视图」（移植自 ImmersiveCinematics 0.4.0 的 DimensionView）。
 *
 * <p>与当前 2.6.7+ 注入式（把目标维度区块覆盖到玩家当前 ClientLevel）不同，本类为目标维度
 * 创建一套<b>完全独立的 ClientLevel + LevelRenderer + LightTexture</b>。渲染时由
 * {@link IcLaneRenderer} 把它离屏渲染到 FBO 再合成回主画面，玩家本体、主世界、主渲染器全程不动。</p>
 *
 * <p>区块来源复用本项目既有的 {@code ShadowWorldServer} 自序列化
 * {@code ClientboundLevelChunkWithLightPacket} 字节流（{@link #feedChunk}），与 IC 服务端
 * CameraViewManager 下发同源。实体 tick 独立运行、失败连续 3 次自动停用（借鉴 IC 的容错）。</p>
 */
public final class IcDimensionView {
    private static final Logger LOGGER = LoggerFactory.getLogger("etbw2_narrative");

    private final String dimId;
    private final ResourceKey<Level> dimension;
    private final ClientLevel level;
    private final LevelRenderer renderer;
    private final LightTexture lightTexture;
    private int tickFailures;
    private boolean tickDisabled;

    private IcDimensionView(String dimId, ResourceKey<Level> dimension, ClientLevel level,
                            LevelRenderer renderer, LightTexture lightTexture) {
        this.dimId = dimId;
        this.dimension = dimension;
        this.level = level;
        this.renderer = renderer;
        this.lightTexture = lightTexture;
    }

    /** 主维度哨兵：不创建独立视图，lane 直接用主世界。 */
    static IcDimensionView main() {
        return new IcDimensionView("", null, null, null, null);
    }

    public boolean isMain() {
        return dimension == null;
    }

    String dimId() {
        return dimId;
    }

    ClientLevel level() {
        return level;
    }

    LevelRenderer renderer() {
        return renderer;
    }

    LightTexture lightTexture() {
        return lightTexture;
    }

    /**
     * 创建独立视图。dimTypeId 来自 Begin 包（服务端 shadow_arena 的维度类型 id），
     * 缺省时回退按 dimId 解析。任一步失败返回 null（调用方跳过该会话、维持主世界画面）。
     */
    public static IcDimensionView create(Minecraft mc, String dimId, String dimTypeId, Vec3 center) {
        LevelRenderer renderer = null;
        LightTexture lightTexture = null;
        ClientLevel prevLevel = mc.level;
        try {
            ClientPacketListener connection = mc.getConnection();
            if (connection == null || prevLevel == null) {
                return null;
            }
            ResourceLocation dimLoc = ResourceLocation.tryParse(dimId);
            if (dimLoc == null) {
                LOGGER.warn("[ic-view] 维度 id 非法：{}", dimId);
                return null;
            }
            ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, dimLoc);
            Registry<DimensionType> types = connection.registryAccess().registryOrThrow(Registries.DIMENSION_TYPE);
            ResourceLocation typeLoc = ResourceLocation.tryParse(dimTypeId == null || dimTypeId.isEmpty() ? dimId : dimTypeId);
            Holder<DimensionType> type = types.getHolder(ResourceKey.create(Registries.DIMENSION_TYPE, typeLoc)).orElse(null);
            if (type == null) {
                // 回退：尝试用主世界维度类型（缺维度类型元数据时的兜底，避免整段不上屏）
                Holder<DimensionType> overworld = types.getHolder(ResourceKey.create(Registries.DIMENSION_TYPE,
                        new ResourceLocation("minecraft", "overworld"))).orElse(null);
                if (overworld == null) {
                    LOGGER.warn("[ic-view] 缺维度类型 {}（含 overworld 兜底），本会话不上屏", typeLoc);
                    return null;
                }
                type = overworld;
            }
            RenderBuffers buffers = new RenderBuffers();
            renderer = new LevelRenderer(mc, mc.getEntityRenderDispatcher(), mc.getBlockEntityRenderDispatcher(), buffers);
            int viewDistance = Math.max(2, Math.min(16, mc.options.getEffectiveRenderDistance()));
            int simDistance = Math.max(2, Math.min(16, prevLevel.getServerSimulationDistance()));
            ClientLevel level = new ClientLevel(connection,
                    new ClientLevel.ClientLevelData(Difficulty.NORMAL, false, false),
                    key, type, viewDistance, simDistance, mc::getProfiler, renderer, false, 0L);
            lightTexture = new LightTexture(mc.gameRenderer, mc);
            renderer.setLevel(level);
            renderer.resize(mc.getWindow().getWidth(), mc.getWindow().getHeight());
            // 独立视图中心 = 目标维度场景中心
            ClientChunkCache chunks = level.getChunkSource();
            chunks.updateViewCenter(SectionPos.posToSectionCoord(center.x), SectionPos.posToSectionCoord(center.z));
            chunks.updateViewRadius(viewDistance);
            LOGGER.info("[ic-view] 已创建跨维度独立视图 dim={} type={} viewDistance={} simDistance={} center=({},{},{})",
                    dimId, typeLoc, viewDistance, simDistance,
                    String.format("%.1f", center.x), String.format("%.1f", center.y), String.format("%.1f", center.z));
            return new IcDimensionView(dimId, key, level, renderer, lightTexture);
        } catch (Throwable t) {
            LOGGER.error("[ic-view] 跨维度独立视图创建失败 dim={}（本会话维持主世界画面）", dimId, t);
            releaseFailed(renderer, lightTexture, mc, prevLevel);
            return null;
        }
    }

    private static void releaseFailed(LevelRenderer renderer, LightTexture lightTexture, Minecraft mc, ClientLevel prevLevel) {
        if (renderer != null) {
            try {
                renderer.setLevel(null);
            } catch (Throwable ignored) {
            }
            try {
                renderer.close();
            } catch (Throwable ignored) {
            }
        }
        if (lightTexture != null) {
            try {
                lightTexture.close();
            } catch (Throwable ignored) {
            }
        }
        // 复原可能被构造函数临时改动的渲染器关联
        if (mc != null && prevLevel != null) {
            try {
                mc.getBlockEntityRenderDispatcher().setLevel(prevLevel);
                mc.getEntityRenderDispatcher().setLevel(prevLevel);
            } catch (Throwable ignored) {
            }
        }
    }

    /** 独立视图实体 tick（每客户端 tick），连续 3 次异常停用。 */
    void tickEntities() {
        if (level == null || tickDisabled) {
            return;
        }
        try {
            level.tickEntities();
            tickFailures = 0;
        } catch (Throwable t) {
            if (++tickFailures >= 3) {
                tickDisabled = true;
                LOGGER.warn("[ic-view] 实体 tick 连续失败，已停用 dim={}", dimId);
            }
        }
    }

    void resize(int width, int height) {
        if (renderer != null) {
            try {
                renderer.resize(width, height);
            } catch (Throwable ignored) {
            }
        }
    }

    /** 把服务端下发的目标维度区块字节注入独立 ClientLevel 的 chunk 缓存。 */
    void feedChunk(int x, int z, byte[] raw) {
        if (level == null) {
            return;
        }
        try {
            ClientboundLevelChunkWithLightPacket pkt = new ClientboundLevelChunkWithLightPacket(
                    new FriendlyByteBuf(Unpooled.wrappedBuffer(raw)));
            ClientboundLevelChunkPacketData cd = pkt.getChunkData();
            LevelChunk chunk = level.getChunkSource().replaceWithPacketData(x, z,
                    cd.getReadBuffer(), cd.getHeightmaps(), cd.getBlockEntitiesTagsConsumer(x, z));
            if (chunk == null) {
                return;
            }
            applyLightData(level, x, z, pkt.getLightData());
            level.onChunkLoaded(new ChunkPos(x, z));
            for (int sy = level.getMinSection(); sy < level.getMaxSection(); sy++) {
                level.setSectionDirtyWithNeighbors(x, sy, z);
            }
        } catch (Throwable t) {
            LOGGER.error("[ic-view] 区块注入失败 dim={} chunk={},{}", dimId, x, z, t);
        }
    }

    /**
     * 复刻 ClientPacketListener.applyLightData（1.20.1 同构），作用于独立视图。
     * 对 !has && !empty 的 section 补满天空光 DataLayer——避免无天光影子维度被以 0 光照
     * 渲染成纯黑面（与 2.8.3 注入式修复同因；IC 视图光照本应来自服务端真实数据，
     * 补满是双保险，缺数据时也不露黑面）。
     */
    private static void applyLightData(ClientLevel lvl, int x, int z, ClientboundLightUpdatePacketData ld) {
        LevelLightEngine le = lvl.getChunkSource().getLightEngine();
        applyLayer(le, LightLayer.SKY, x, z, ld.getSkyYMask(), ld.getEmptySkyYMask(), ld.getSkyUpdates().iterator());
        applyLayer(le, LightLayer.BLOCK, x, z, ld.getBlockYMask(), ld.getEmptyBlockYMask(), ld.getBlockUpdates().iterator());
        le.setLightEnabled(new ChunkPos(x, z), true);
    }

    private static void applyLayer(LevelLightEngine le, LightLayer layer, int x, int z,
                                   java.util.BitSet mask, java.util.BitSet emptyMask, Iterator<byte[]> it) {
        for (int i = 0; i < le.getLightSectionCount(); ++i) {
            int y = le.getMinLightSection() + i;
            boolean has = mask.get(i);
            boolean empty = emptyMask.get(i);
            DataLayer data;
            if (has) {
                data = new DataLayer(it.next().clone());
            } else if (empty) {
                data = new DataLayer();
            } else {
                data = (layer == LightLayer.SKY) ? fullSkyLayer() : new DataLayer();
            }
            le.queueSectionData(layer, SectionPos.of(x, y, z), data);
        }
    }

    private static DataLayer fullSkyLayer() {
        byte[] full = new byte[2048];
        java.util.Arrays.fill(full, (byte) 0xFF);
        return new DataLayer(full);
    }

    /**
     * 2.8.9：演示实体（远程实拍 BOSS 副本）注入独立视图。复用主世界方案的负数 id 隔离，
     * 实体随离屏视图一并渲染，玩家所在主世界不受影响。
     */
    void onShadowEntity(int entityId, String entityType, double x, double y, double z, float yaw, boolean remove) {
        if (level == null) {
            return;
        }
        try {
            int localId = -Math.abs(entityId);
            if (remove) {
                Entity old = level.getEntity(localId);
                if (old != null) {
                    level.removeEntity(localId, Entity.RemovalReason.DISCARDED);
                }
                return;
            }
            Entity prev = level.getEntity(localId);
            if (prev != null) {
                level.removeEntity(localId, Entity.RemovalReason.DISCARDED);
            }
            net.minecraft.world.entity.EntityType<?> type = net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES
                    .getValue(ResourceLocation.tryParse(entityType));
            if (type == null) {
                LOGGER.warn("[ic-view] 演示实体类型未知：{}", entityType);
                return;
            }
            Entity ghost = type.create(level);
            if (ghost == null) {
                return;
            }
            ghost.setId(localId);
            ghost.moveTo(x, y, z, yaw, 0.0F);
            ghost.setNoGravity(true);
            ghost.setSilent(true);
            ghost.setInvulnerable(true);
            if (ghost instanceof net.minecraft.world.entity.Mob mob) {
                mob.setNoAi(true);
            }
            ((sfmod.etbw2.narrative.mixin.ClientLevelAccessor) level).etbw2nar$invokeAddEntity(localId, ghost);
            LOGGER.info("[ic-view] 演示实体注入独立视图 (serverId={} type={} at {},{},{})",
                    entityId, entityType, String.format("%.1f", x), String.format("%.1f", y), String.format("%.1f", z));
        } catch (Throwable t) {
            LOGGER.error("[ic-view] 演示实体注入失败 type={}", entityType, t);
        }
    }

    /** 会话结束：释放独立视图持有的 GL 资源（setLevel(null) + close），零残留。 */
    void close() {
        tickDisabled = true;
        if (renderer == null) {
            return;
        }
        try {
            renderer.setLevel(null);
        } catch (Throwable ignored) {
        }
        try {
            renderer.close();
        } catch (Throwable ignored) {
        }
        if (lightTexture != null) {
            try {
                lightTexture.close();
            } catch (Throwable ignored) {
            }
        }
        LOGGER.info("[ic-view] 已释放跨维度独立视图 dim={}", dimId);
    }

    /** 相机取景尺寸诊断用（区块是否已编译的采样点）。 */
    boolean isChunkCompiled(Vec3 center, int radiusChunks) {
        if (renderer == null || center == null) {
            return false;
        }
        try {
            BlockPos bp = BlockPos.containing(center.x + 8, center.y + 1.0, center.z + 8);
            return renderer.isChunkCompiled(bp);
        } catch (Throwable ignored) {
            return false;
        }
    }
}
