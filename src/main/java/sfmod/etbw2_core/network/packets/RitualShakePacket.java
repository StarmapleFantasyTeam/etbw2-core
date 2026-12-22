package sfmod.etbw2_core.network.packets;

import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2_core.client.CameraShakeManager;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：在接收客户端上启动一次相机震动。
 *
 * <p>amplitude 为峰值抖动（度）；duration 为秒数，震动在该时间内线性渐出到 0。
 * x/y/z 为震动源位置，radius 为衰减半径——客户端按玩家与源的距离做平方衰减
 * （与灾变 Cataclysm 的 {@code ScreenShake_Entity.getShakeAmount} 一致：越远越弱，半径外无震动）。
 */
public class RitualShakePacket {

    private final double amplitude;   // 峰值（度）
    private final double durationSec; // 秒
    private final double x, y, z;     // 震动源中心
    private final double radius;      // 衰减半径

    public RitualShakePacket(double amplitude, double durationSec,
                             double x, double y, double z, double radius) {
        this.amplitude = amplitude;
        this.durationSec = durationSec;
        this.x = x;
        this.y = y;
        this.z = z;
        this.radius = radius;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeDouble(amplitude);
        buf.writeDouble(durationSec);
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
        buf.writeDouble(radius);
    }

    public static RitualShakePacket decode(FriendlyByteBuf buf) {
        return new RitualShakePacket(buf.readDouble(), buf.readDouble(),
                buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(this::applyClient);
        ctx.get().setPacketHandled(true);
    }

    @OnlyIn(Dist.CLIENT)
    private void applyClient() {
        Player player = Minecraft.getInstance().player;
        if (player == null) return;
        double dist = Math.sqrt(player.distanceToSqr(x, y, z));
        double distFrac = 1.0 - Mth.clamp(dist / Math.max(radius, 1e-4), 0.0, 1.0);
        double falloff = distFrac * distFrac; // 与灾变一致：平方衰减
        if (falloff <= 0.0) return;
        CameraShakeManager.getInstance().trigger(amplitude * falloff, durationSec);
    }
}
