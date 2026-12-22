package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.MournersCutsceneClient;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：悼亡者演示演出中「毁灭者 → 悼亡者」实体替换通知。
 *
 * <p>服务端在爆炸节点清除演示毁灭者、生成演示悼亡者后下发新实体 id，
 * 客户端据此把机位注视目标切换到悼亡者本体（白幕渐隐 + BOSS 名幕段同框仰视）。</p>
 */
public final class MournersBossSwapPacket {

    private final int newBossEntityId;
    private final double x;
    private final double y;
    private final double z;

    public MournersBossSwapPacket(int newBossEntityId, double x, double y, double z) {
        this.newBossEntityId = newBossEntityId;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(newBossEntityId);
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
    }

    public static MournersBossSwapPacket decode(FriendlyByteBuf buf) {
        return new MournersBossSwapPacket(buf.readVarInt(), buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> {
            MournersCutsceneClient.updateBossPos(x, y, z);
            MournersCutsceneClient.updateBossEntityId(newBossEntityId);
        }));
        ctx.get().setPacketHandled(true);
    }
}
