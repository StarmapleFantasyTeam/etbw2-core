package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.HydeCutsceneClient;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：hydecg 演出被服务端中止（玩家死亡 / 掉线等异常）。
 * 客户端立即还原相机 / 字幕 / 黑边 / 输入，不写存档标记；海德 NPC 由服务端解冻还原。
 */
public final class HydeCutsceneAbortPacket {

    public HydeCutsceneAbortPacket() {
    }

    public void encode(FriendlyByteBuf buf) {
    }

    public static HydeCutsceneAbortPacket decode(FriendlyByteBuf buf) {
        return new HydeCutsceneAbortPacket();
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> HydeCutsceneClient.onAbort()));
        ctx.get().setPacketHandled(true);
    }
}
