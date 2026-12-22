package sfmod.etbw2.narrative.network;

import java.util.function.Supplier;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraftforge.network.NetworkEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import sfmod.etbw2.narrative.client.ShadowWorldManager;

/**
 * 2.2.8_pre18：「不传送玩家 · mixin 热渲染」影子世界 P1 包组（S→C）。
 *
 * <ul>
 *   <li>{@link ShadowWorldBeginPacket}：开启影子会话（目标维度 / 祭坛中心 / 半径 / 时长）；</li>
 *   <li>{@link ShadowChunkPacket}：目标维度单个区块的完整序列化数据（chunk+光照），
 *       客户端直接注入影子 {@code ClientLevel}，不经过原版 chunk 处理链路；</li>
 *   <li>{@link ShadowWorldEndPacket}：结束影子会话，渲染目标切回真实世界。</li>
 * </ul>
 *
 * <p>P1（技术验证）：玩家全程不跨维度传送，客户端渲染目标维度地形 + 环绕运镜。
 * 后续（P2/P3）将把 plot1cg 测试流的跨维度段替换为影子渲染。</p>
 */
public final class ShadowWorldPackets {

    private static final Logger LOGGER = LoggerFactory.getLogger("etbw2_narrative");

    private ShadowWorldPackets() {
    }

    /** S→C：影子会话开启。 */
    public static final class ShadowWorldBeginPacket {
        public final String dimId;
        public final String dimTypeId;
        public final double cx;
        public final double cy;
        public final double cz;
        public final int radiusChunks;
        public final int durationSec;
        /** pre20：相机模式（0=命令环绕，1=剧情俯瞰）与触发朝向 yaw。 */
        public final int camMode;
        public final float camYaw;
        /**
         * 2.3.2：影子场景的「渲染锚点平移量」（区块单位）。
         * 服务端把影子维度的 arena 区块平移到玩家所在 chunk 后再发送，
         * 使注入区块始终落在客户端渲染器视窗内（避免远处 arena 触发视窗扩容
         * 13→60 导致 Embeddium 不编译网格 → 虚空）。演示实体坐标按此平移。
         */
        public final int offsetX;
        public final int offsetZ;

        public ShadowWorldBeginPacket(String dimId, String dimTypeId, double cx, double cy, double cz,
                int radiusChunks, int durationSec) {
            this(dimId, dimTypeId, cx, cy, cz, radiusChunks, durationSec, 0, 0.0F, 0, 0);
        }

        public ShadowWorldBeginPacket(String dimId, String dimTypeId, double cx, double cy, double cz,
                int radiusChunks, int durationSec, int camMode, float camYaw) {
            this(dimId, dimTypeId, cx, cy, cz, radiusChunks, durationSec, camMode, camYaw, 0, 0);
        }

        public ShadowWorldBeginPacket(String dimId, String dimTypeId, double cx, double cy, double cz,
                int radiusChunks, int durationSec, int camMode, float camYaw, int offsetX, int offsetZ) {
            this.dimId = dimId;
            this.dimTypeId = dimTypeId;
            this.cx = cx;
            this.cy = cy;
            this.cz = cz;
            this.radiusChunks = radiusChunks;
            this.durationSec = durationSec;
            this.camMode = camMode;
            this.camYaw = camYaw;
            this.offsetX = offsetX;
            this.offsetZ = offsetZ;
        }

        public static void encode(ShadowWorldBeginPacket msg, FriendlyByteBuf buf) {
            buf.writeUtf(msg.dimId);
            buf.writeUtf(msg.dimTypeId);
            buf.writeDouble(msg.cx);
            buf.writeDouble(msg.cy);
            buf.writeDouble(msg.cz);
            buf.writeVarInt(msg.radiusChunks);
            buf.writeVarInt(msg.durationSec);
            buf.writeVarInt(msg.camMode);
            buf.writeFloat(msg.camYaw);
            buf.writeVarInt(msg.offsetX);
            buf.writeVarInt(msg.offsetZ);
        }

        public static ShadowWorldBeginPacket decode(FriendlyByteBuf buf) {
            return new ShadowWorldBeginPacket(buf.readUtf(), buf.readUtf(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readVarInt(), buf.readVarInt(),
                    buf.readVarInt(), buf.readFloat(),
                    buf.readVarInt(), buf.readVarInt());
        }

        public static void handle(ShadowWorldBeginPacket msg, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> ShadowWorldManager.begin(msg));
            ctx.get().setPacketHandled(true);
        }
    }

    /** S→C：单个区块的完整序列化（原版 {@code ClientboundLevelChunkWithLightPacket} 的字节流原样封装）。
     *  2.6.7：{@code restore=true} 表示这是<b>会话结束后的现场恢复</b>——数据来自玩家真实维度，
     *  客户端只回注「覆盖前本地原本就有」的区块，其余（原本没有的）直接丢弃清场。 */
    public static final class ShadowChunkPacket {
        public final int x;
        public final int z;
        public final byte[] data;
        public final boolean restore;

        public ShadowChunkPacket(int x, int z, byte[] data) {
            this(x, z, data, false);
        }

        public ShadowChunkPacket(int x, int z, byte[] data, boolean restore) {
            this.x = x;
            this.z = z;
            this.data = data;
            this.restore = restore;
        }

        public static void encode(ShadowChunkPacket msg, FriendlyByteBuf buf) {
            buf.writeInt(msg.x);
            buf.writeInt(msg.z);
            buf.writeByteArray(msg.data);
            buf.writeBoolean(msg.restore);
        }

        public static ShadowChunkPacket decode(FriendlyByteBuf buf) {
            return new ShadowChunkPacket(buf.readInt(), buf.readInt(), buf.readByteArray(), buf.readBoolean());
        }

        public static void handle(ShadowChunkPacket msg, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> ShadowWorldManager.onShadowChunk(msg.x, msg.z, msg.data, msg.restore));
            ctx.get().setPacketHandled(true);
        }
    }

    /** S→C：影子会话揭幕（2.6.0）——客户端把渲染目标切到影子世界 + 锚定运镜时钟。 */
    public static final class ShadowWorldEngagePacket {

        public ShadowWorldEngagePacket() {
        }

        public static void encode(ShadowWorldEngagePacket msg, FriendlyByteBuf buf) {
            // 空载荷：揭幕不含参数，时序由服务端节点控制
        }

        public static ShadowWorldEngagePacket decode(FriendlyByteBuf buf) {
            return new ShadowWorldEngagePacket();
        }

        public static void handle(ShadowWorldEngagePacket msg, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> {
                ShadowWorldManager.engage();
                LOGGER.info("[shadoww] ENGAGE received — render target switching to shadow world");
            });
            ctx.get().setPacketHandled(true);
        }
    }

    /** S→C：影子会话结束（服务端权威：全部区块送达 + 演出时长到 / 超时兜底）。 */
    public static final class ShadowWorldEndPacket {
        public final String reason;

        public ShadowWorldEndPacket(String reason) {
            this.reason = reason;
        }

        public static void encode(ShadowWorldEndPacket msg, FriendlyByteBuf buf) {
            buf.writeUtf(msg.reason);
        }

        public static ShadowWorldEndPacket decode(FriendlyByteBuf buf) {
            return new ShadowWorldEndPacket(buf.readUtf());
        }

        public static void handle(ShadowWorldEndPacket msg, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> {
                ShadowWorldManager.end();
                LOGGER.info("[shadoww] session ended by server ({})", msg.reason);
            });
            ctx.get().setPacketHandled(true);
        }
    }

    /**
     * 2.6.4：影子世界演示实体下发（S→C）——远程实拍段的客户端副本。
     *
     * <p>背景：{@code ClientboundAddEntityPacket} 只对玩家所在维度的实体跟踪生效，
     * 玩家留在主世界时 shadow_forest 里的演示 BOSS 永远不会被客户端跟踪。本包把
     * 服务端实体（类型 / 坐标 / 朝向）作为「影子实体」注入客户端影子 {@code ClientLevel}：
     * 渲染目标切到影子世界后（ENGAGE），实体随地形一并渲染。{@code remove=true}
     * 为段末回收（服务端 discard 演示 BOSS 的镜像操作）。</p>
     */
    public static final class ShadowEntityPacket {
        public final int entityId;
        public final String entityType;
        public final double x;
        public final double y;
        public final double z;
        public final float yaw;
        public final boolean remove;

        public ShadowEntityPacket(int entityId, String entityType, double x, double y, double z,
                float yaw, boolean remove) {
            this.entityId = entityId;
            this.entityType = entityType == null ? "" : entityType;
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
            this.remove = remove;
        }

        public static void encode(ShadowEntityPacket msg, FriendlyByteBuf buf) {
            buf.writeVarInt(msg.entityId);
            buf.writeUtf(msg.entityType);
            buf.writeDouble(msg.x);
            buf.writeDouble(msg.y);
            buf.writeDouble(msg.z);
            buf.writeFloat(msg.yaw);
            buf.writeBoolean(msg.remove);
        }

        public static ShadowEntityPacket decode(FriendlyByteBuf buf) {
            return new ShadowEntityPacket(buf.readVarInt(), buf.readUtf(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readFloat(), buf.readBoolean());
        }

        public static void handle(ShadowEntityPacket msg, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> ShadowWorldManager.onShadowEntity(msg));
            ctx.get().setPacketHandled(true);
        }
    }
}
