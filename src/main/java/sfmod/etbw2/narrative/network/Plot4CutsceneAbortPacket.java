package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.Plot4CutsceneClient;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：plot4cg 演出被服务端中止（玩家死亡 / 掉线等异常）。
 * 客户端立即还原相机 / 字幕 / 黑边 / 输入，不进入结尾标题框架、不写存档标记。
 */
public final class Plot4CutsceneAbortPacket {

    public Plot4CutsceneAbortPacket() {
    }

    public void encode(FriendlyByteBuf buf) {
    }

    public static Plot4CutsceneAbortPacket decode(FriendlyByteBuf buf) {
        return new Plot4CutsceneAbortPacket();
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> Plot4CutsceneClient.onAbort()));
        ctx.get().setPacketHandled(true);
    }
}
