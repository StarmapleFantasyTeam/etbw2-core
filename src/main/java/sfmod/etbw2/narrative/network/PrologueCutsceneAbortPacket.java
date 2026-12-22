package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.PrologueCutsceneClient;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：中止 prologuecg（序章）演出（玩家死亡 / 掉线等异常路径）。
 *
 * <p>追加在注册表末尾，既有消息 id 不变，协议号保持 "5"。</p>
 */
public final class PrologueCutsceneAbortPacket {

    public PrologueCutsceneAbortPacket() {
    }

    public void encode(FriendlyByteBuf buf) {
    }

    public static PrologueCutsceneAbortPacket decode(FriendlyByteBuf buf) {
        return new PrologueCutsceneAbortPacket();
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> PrologueCutsceneClient::onAbort));
        ctx.get().setPacketHandled(true);
    }
}
