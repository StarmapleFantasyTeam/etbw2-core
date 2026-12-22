package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.DimCgCutsceneClient;

import java.util.function.Supplier;

/**
 * 维度首入 CG 演出开始包（S→C）：{@code endcg} / {@code glowshroomcg} /
 * {@code sculkcg} / {@code arcanmiracg} 四场共用（cgId 区分）。
 */
public final class DimCgStartPacket {

    private final String cgId;
    private final int cameraEntityId;
    private final float entryYaw;

    public DimCgStartPacket(String cgId, int cameraEntityId, float entryYaw) {
        this.cgId = cgId;
        this.cameraEntityId = cameraEntityId;
        this.entryYaw = entryYaw;
    }

    public String cgId() {
        return cgId;
    }

    public int cameraEntityId() {
        return cameraEntityId;
    }

    public float entryYaw() {
        return entryYaw;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(cgId, 64);
        buf.writeVarInt(cameraEntityId);
        buf.writeFloat(entryYaw);
    }

    public static DimCgStartPacket decode(FriendlyByteBuf buf) {
        return new DimCgStartPacket(buf.readUtf(64), buf.readVarInt(), buf.readFloat());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> DimCgCutsceneClient.onStart(this)));
        ctx.get().setPacketHandled(true);
    }
}
