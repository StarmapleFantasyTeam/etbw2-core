package sfmod.etbw2_core.network.packets;

import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * BOSS 消息网络包 — 服务端向客户端发送Boss技能/阶段提示
 */
public class BossMessagePacket {

    private final Component message;

    public BossMessagePacket(Component message) {
        this.message = message;
    }

    public static void encode(BossMessagePacket packet, FriendlyByteBuf buf) {
        buf.writeComponent(packet.message);
    }

    public static BossMessagePacket decode(FriendlyByteBuf buf) {
        return new BossMessagePacket(buf.readComponent());
    }

    @SuppressWarnings("resource")
    public static void handle(BossMessagePacket packet, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            var player = Minecraft.getInstance().player;
            if (player != null) {
                player.displayClientMessage(packet.message, true);
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
