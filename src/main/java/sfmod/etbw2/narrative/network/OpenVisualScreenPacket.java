package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.VisualConfig;

import java.util.function.Supplier;

/** 服务端 → 客户端：打开视觉偏好设置屏（/etbw2 visual）。空载荷。 */
public final class OpenVisualScreenPacket {

    public OpenVisualScreenPacket() {
    }

    public void encode(FriendlyByteBuf buf) {
    }

    public static OpenVisualScreenPacket decode(FriendlyByteBuf buf) {
        return new OpenVisualScreenPacket();
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> {
            // 2.3.0 合并：配置面板统一收口到 core 的 ViewSettingsScreen（带选项卡、UI 更好）。
            VisualConfig.reload();
            sfmod.etbw2_core.config.ViewSettings.reload();
            net.minecraft.client.Minecraft.getInstance()
                    .setScreen(new sfmod.etbw2_core.client.screen.ViewSettingsScreen(
                            net.minecraft.client.Minecraft.getInstance().screen));
        }));
        ctx.get().setPacketHandled(true);
    }
}
