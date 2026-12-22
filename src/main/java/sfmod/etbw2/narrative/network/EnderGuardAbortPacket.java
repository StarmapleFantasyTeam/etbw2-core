package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.EnderGuardCutsceneClient;

import java.util.function.Supplier;

/** 末影收尾演出中止包（S→C，异常路径）。 */
public final class EnderGuardAbortPacket {

    public EnderGuardAbortPacket() {
    }

    public void encode(FriendlyByteBuf buf) {
    }

    public static EnderGuardAbortPacket decode(FriendlyByteBuf buf) {
        return new EnderGuardAbortPacket();
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> EnderGuardCutsceneClient::onAbort));
        ctx.get().setPacketHandled(true);
    }
}
