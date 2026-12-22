package sfmod.etbw2.narrative.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.PortalFlashClient;

import java.util.function.Supplier;

/**
 * 传送门激活仪式演出 · 开始包（S→C）。
 *
 * <p>服务端在探测到「框架放满、传送门方块即将生成」的瞬间发出，携带传送门中心坐标、
 * 方块类型（end / otherside）与演出时长（秒）。客户端据此启动 unbound 式相机 blend
 * 挪出特写 + 粒子汇聚/填充表现。原版传送门方块的生成被服务端推迟到演出结束，
 * 因此包内坐标此刻仍是空气（或临时空气墙）。</p>
 *
 * <p>协议号保持 "5"，追加注册在末尾，既有消息 id 不变。</p>
 */
public final class PortalActivationBeginPacket {

    /** 传送门类型：0 = minecraft:end_portal，1 = deeperdarker:otherside_portal。 */
    private final int portalKind;
    private final BlockPos center;
    /** 演出时长（秒），通常 3~5。 */
    private final float durationSeconds;
    /** 门框朝向：0 = 南北向（portal 面朝 X），1 = 东西向（portal 面朝 Z）；未知 = -1。 */
    private final int axis;

    public PortalActivationBeginPacket(int portalKind, BlockPos center, float durationSeconds, int axis) {
        this.portalKind = portalKind;
        this.center = center;
        this.durationSeconds = durationSeconds;
        this.axis = axis;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(portalKind);
        buf.writeBlockPos(center);
        buf.writeFloat(durationSeconds);
        buf.writeVarInt(axis);
    }

    public static PortalActivationBeginPacket decode(FriendlyByteBuf buf) {
        return new PortalActivationBeginPacket(buf.readVarInt(), buf.readBlockPos(),
                buf.readFloat(), buf.readVarInt());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> PortalFlashClient.onActivationBegin(portalKind, center, durationSeconds, axis)));
        ctx.get().setPacketHandled(true);
    }
}
