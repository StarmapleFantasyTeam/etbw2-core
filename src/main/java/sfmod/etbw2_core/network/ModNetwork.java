package sfmod.etbw2_core.network;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.network.packets.BossMusicPacket;
import sfmod.etbw2_core.network.packets.RitualShakePacket;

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
        CHANNEL.registerMessage(id++, RitualShakePacket.class,
                RitualShakePacket::encode, RitualShakePacket::decode, RitualShakePacket::handle);
    }

    /** 发送包给指定玩家 */
    public static void sendToPlayer(ServerPlayer player, Object packet) {
        CHANNEL.sendTo(packet, player.connection.connection, NetworkDirection.PLAY_TO_CLIENT);
    }

    /** 发送包给所有追踪该实体的玩家 */
    public static void sendToTracking(Object packet, net.minecraft.world.entity.Entity entity) {
        CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(() -> entity), packet);
    }

    /** 把仪式爆炸的相机震动发送给 pos 周围 radius 格内的所有玩家（客户端再按距离平方衰减） */
    public static void sendShakeToNear(ServerLevel level, BlockPos pos, double radius,
                                        double amplitude, double durationSec) {
        RitualShakePacket pkt = new RitualShakePacket(amplitude, durationSec,
                pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, radius);
        double r2 = radius * radius;
        double cx = pos.getX() + 0.5, cy = pos.getY() + 0.5, cz = pos.getZ() + 0.5;
        for (ServerPlayer p : level.players()) {
            if (p.distanceToSqr(cx, cy, cz) <= r2) {
                CHANNEL.sendTo(pkt, p.connection.connection, NetworkDirection.PLAY_TO_CLIENT);
            }
        }
    }
}
