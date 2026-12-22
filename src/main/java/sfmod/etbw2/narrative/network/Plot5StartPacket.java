package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.Plot5CutsceneClient;

import java.util.function.Supplier;

/** plot5cg（虚空回响）演出开始包（S→C）。 */
public final class Plot5StartPacket {

    private final int cameraEntityId;
    private final float entryYaw;

    public Plot5StartPacket(int cameraEntityId, float entryYaw) {
        this.cameraEntityId = cameraEntityId;
        this.entryYaw = entryYaw;
    }

    public int cameraEntityId() {
        return cameraEntityId;
    }

    public float entryYaw() {
        return entryYaw;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(cameraEntityId);
        buf.writeFloat(entryYaw);
    }

    public static Plot5StartPacket decode(FriendlyByteBuf buf) {
        return new Plot5StartPacket(buf.readVarInt(), buf.readFloat());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> Plot5CutsceneClient.onStart(this)));
        ctx.get().setPacketHandled(true);
    }
}
