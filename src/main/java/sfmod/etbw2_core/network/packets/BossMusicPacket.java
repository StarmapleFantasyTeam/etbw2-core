package sfmod.etbw2_core.network.packets;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * BOSS BGM 网络包 — 通知客户端播放/停止战斗音乐
 */
public class BossMusicPacket {

    private final boolean enterCombat;
    private final boolean stopMusic;

    public BossMusicPacket(boolean enterCombat, boolean stopMusic) {
        this.enterCombat = enterCombat;
        this.stopMusic = stopMusic;
    }

    public static void encode(BossMusicPacket packet, FriendlyByteBuf buf) {
        buf.writeBoolean(packet.enterCombat);
        buf.writeBoolean(packet.stopMusic);
    }

    public static BossMusicPacket decode(FriendlyByteBuf buf) {
        return new BossMusicPacket(buf.readBoolean(), buf.readBoolean());
    }

    public static void handle(BossMusicPacket packet, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            // 客户端事件 — 由 ClientEvents 监听处理
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(
                    new ClientBossMusicEvent(packet.enterCombat, packet.stopMusic));
        });
        ctx.get().setPacketHandled(true);
    }

    /** 客户端BGM事件，由 ClientSetup 监听 */
    public static class ClientBossMusicEvent extends net.minecraftforge.eventbus.api.Event {
        public final boolean enterCombat;
        public final boolean stopMusic;

        public ClientBossMusicEvent(boolean enterCombat, boolean stopMusic) {
            this.enterCombat = enterCombat;
            this.stopMusic = stopMusic;
        }
    }
}
