package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.VisualConfig;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：切换光敏模式（{@code /etbw2 strobe_light_reduce <true|false>}，2.8.11）。
 *
 * <p>载荷：1 字节布尔（0=关, 1=开）。客户端收到后调用
 * {@link VisualConfig#setPhotosensitive(boolean)} 写盘 {@code config/etbw2_visual_config.json}
 * 并即时生效——叙事侧的 GL 故障 / HUD 故障 / 字幕 FX 走各自的光敏降级分支；core 主模组
 * 通过 mtime + size 检测在下一帧重载同一文件的 {@code photosensitive} 字段，光束边缘粒子
 * 等高频闪光同步削减。双方对对方字段原样透传，不会互相抹掉配置。</p>
 */
public final class SetPhotosensitivePacket {

    private final boolean enabled;

    public SetPhotosensitivePacket(boolean enabled) {
        this.enabled = enabled;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeBoolean(this.enabled);
    }

    public static SetPhotosensitivePacket decode(FriendlyByteBuf buf) {
        return new SetPhotosensitivePacket(buf.readBoolean());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> {
            VisualConfig.setPhotosensitive(this.enabled);
        }));
        ctx.get().setPacketHandled(true);
    }
}
