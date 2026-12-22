package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.PortalFlashClient;

import java.util.function.Supplier;

/**
 * 奥术之眼激活末地传送门 · 轻演出短特写触发包（S→C，空载荷）。
 * 仅隐藏 HUD + FOV 缓推，无宽幕、无锁定、无会话。
 */
public final class PortalFlashPacket {

    private final boolean test;

    public PortalFlashPacket(boolean test) {
        this.test = test;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeBoolean(test);
    }

    public static PortalFlashPacket decode(FriendlyByteBuf buf) {
        return new PortalFlashPacket(buf.readBoolean());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> PortalFlashClient.trigger(test)));
        ctx.get().setPacketHandled(true);
    }
}
