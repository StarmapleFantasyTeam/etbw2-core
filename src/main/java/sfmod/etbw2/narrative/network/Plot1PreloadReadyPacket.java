package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.server.Plot1PreloadGate;

import java.util.function.Supplier;

/**
 * 2.7.4 客户端 → 服务端：plot1 战斗期静默预载完成回报。
 *
 * <p>客户端收到 {@link Plot1PreloadPacket}（begin=true）后开始后台预载，完成（或
 * 30s 客户端 fail-open 兜底）后回报本包。服务端收到后把蜂后无敌闸门从 REQUESTED
 * 置为 READY——此后致命伤不再被吸收，直接拦截开播剧情。</p>
 *
 * <p>追加在注册表末尾，既有消息 id 不变，协议号保持 "5"。旧客户端不会发送本包，
 * 服务端 60s fail-open 兜底，玩家不会被永久无敌锁死。</p>
 */
public final class Plot1PreloadReadyPacket {

    public Plot1PreloadReadyPacket() {
    }

    public void encode(FriendlyByteBuf buf) {
    }

    public static Plot1PreloadReadyPacket decode(FriendlyByteBuf buf) {
        return new Plot1PreloadReadyPacket();
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer sender = ctx.get().getSender();
        if (sender != null) {
            ctx.get().enqueueWork(() -> Plot1PreloadGate.onClientReady(sender));
        }
        ctx.get().setPacketHandled(true);
    }
}
