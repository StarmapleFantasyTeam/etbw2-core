package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.EnderGuardCutsceneClient;

import java.util.function.Supplier;

/** 末影收尾（ender_guarder_spawn）演出开始包（S→C）。 */
public final class EnderGuardStartPacket {

    private final int cameraEntityId;
    private final float entryYaw;

    public EnderGuardStartPacket(int cameraEntityId, float entryYaw) {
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

    public static EnderGuardStartPacket decode(FriendlyByteBuf buf) {
        return new EnderGuardStartPacket(buf.readVarInt(), buf.readFloat());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> EnderGuardCutsceneClient.onStart(this)));
        ctx.get().setPacketHandled(true);
    }
}
