package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.CutsceneClient;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：过场演出被服务端中止（玩家死亡 / 掉线 / BOSS 丢失等异常）。
 * 客户端立即还原相机 / 字幕 / 黑边 / 输入，不进入结尾框架、不给奖励。
 */
public final class CutsceneAbortPacket {

    public CutsceneAbortPacket() {
    }

    public void encode(FriendlyByteBuf buf) {
    }

    public static CutsceneAbortPacket decode(FriendlyByteBuf buf) {
        return new CutsceneAbortPacket();
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> CutsceneClient.onAbort()));
        ctx.get().setPacketHandled(true);
    }
}
