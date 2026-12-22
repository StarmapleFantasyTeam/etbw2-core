package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.EdCutsceneClient;

import java.util.function.Supplier;

/** 片尾演出（ED）中止包（S→C，异常路径）。 */
public final class EdAbortPacket {

    public EdAbortPacket() {
    }

    public void encode(FriendlyByteBuf buf) {
    }

    public static EdAbortPacket decode(FriendlyByteBuf buf) {
        return new EdAbortPacket();
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> EdCutsceneClient::onAbort));
        ctx.get().setPacketHandled(true);
    }
}
