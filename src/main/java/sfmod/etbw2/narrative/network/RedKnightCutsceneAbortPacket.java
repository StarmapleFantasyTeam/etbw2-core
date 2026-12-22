package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.RedKnightCutsceneClient;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：redknightcg 演出被服务端中止（玩家死亡 / 掉线等异常）。
 * 客户端立即还原相机 / 字幕 / 黑边 / 输入，不写存档标记；真身 NPC 保留在场（可再次右键重试）。
 */
public final class RedKnightCutsceneAbortPacket {

    public RedKnightCutsceneAbortPacket() {
    }

    public void encode(FriendlyByteBuf buf) {
    }

    public static RedKnightCutsceneAbortPacket decode(FriendlyByteBuf buf) {
        return new RedKnightCutsceneAbortPacket();
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> RedKnightCutsceneClient.onAbort()));
        ctx.get().setPacketHandled(true);
    }
}
