package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.Plot5CutsceneClient;

import java.util.function.Supplier;

/** plot5cg 演出中止包（S→C，异常路径）。 */
public final class Plot5AbortPacket {

    public Plot5AbortPacket() {
    }

    public void encode(FriendlyByteBuf buf) {
    }

    public static Plot5AbortPacket decode(FriendlyByteBuf buf) {
        return new Plot5AbortPacket();
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> Plot5CutsceneClient::onAbort));
        ctx.get().setPacketHandled(true);
    }
}
