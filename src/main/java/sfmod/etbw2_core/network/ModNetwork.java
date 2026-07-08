package sfmod.etbw2_core.network;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.network.packets.BossMusicPacket;
import sfmod.etbw2_core.network.packets.BossMessagePacket;

public class ModNetwork {

    private static final String PROTOCOL = "1";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(ShadowLoom.MODID, "main"),
            () -> PROTOCOL,
            PROTOCOL::equals,
            PROTOCOL::equals);

    private static int id = 0;

    public static void init() {
        CHANNEL.registerMessage(id++, BossMusicPacket.class,
                BossMusicPacket::encode, BossMusicPacket::decode, BossMusicPacket::handle);
        CHANNEL.registerMessage(id++, BossMessagePacket.class,
                BossMessagePacket::encode, BossMessagePacket::decode, BossMessagePacket::handle);
    }

    /** 发送包给指定玩家 */
    public static void sendToPlayer(ServerPlayer player, Object packet) {
        CHANNEL.sendTo(packet, player.connection.connection, NetworkDirection.PLAY_TO_CLIENT);
    }

    /** 发送包给所有追踪该实体的玩家 */
    public static void sendToTracking(Object packet, net.minecraft.world.entity.Entity entity) {
        CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(() -> entity), packet);
    }
}
