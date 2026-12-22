package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.DimCgCutsceneClient;

import java.util.function.Supplier;

/** 维度首入 CG 演出中止包（S→C，异常路径：玩家死亡/掉线/离开维度）。 */
public final class DimCgAbortPacket {

    public DimCgAbortPacket() {
    }

    public void encode(FriendlyByteBuf buf) {
    }

    public static DimCgAbortPacket decode(FriendlyByteBuf buf) {
        return new DimCgAbortPacket();
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> DimCgCutsceneClient::onAbort));
        ctx.get().setPacketHandled(true);
    }
}
