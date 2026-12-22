package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.server.QueenBeeCutsceneHandler;

import java.util.function.Supplier;

/**
 * 客户端 → 服务端：预布置期「暗影森林维度预热往返」的就绪回报。
 *
 * <p>2.2.8_pre2 新增。plot1 演出中 11.060s 会把玩家真实跨维度传送进
 * {@code shadow_forest}（10~20s 前瞻段），20.160s 传回主世界。弱设备（手机）首次连接
 * shadow 维度要下载 + 光照 + 构建渲染网格，卡 30~40s。而客户端演出时钟在加载期几乎
 * 停摆、服务端墙钟照冲，导致暗影之日节点相对画面提前 5~10s。</p>
 *
 * <p>正解：把这段卡顿消化在 <b>t=0 之前的预布置黑屏期</b>——服务端先把玩家悄悄送进
 * shadow 让客户端缓存区块，等客户端回报本包（竞技场周围区块就绪），再传回主世界、
 * 重新锚定墙钟开演。这样正式演出跨过去时秒进，两套时钟不再脱钩。</p>
 *
 * <p>带 {@code token} 防串场：仅当与服务端记录的预热 token 一致时才采信，避免上一场
 * 迟到包误放行下一场预热。追加在注册表末尾、协议号保持 "5"，旧客户端不发本包时
 * 服务端靠超时兜底继续。</p>
 */
public final class ForestWarmupReadyPacket {

    private final int token;

    public ForestWarmupReadyPacket(int token) {
        this.token = token;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeInt(token);
    }

    public static ForestWarmupReadyPacket decode(FriendlyByteBuf buf) {
        return new ForestWarmupReadyPacket(buf.readInt());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer sender = ctx.get().getSender();
        if (sender != null) {
            final int t = token;
            ctx.get().enqueueWork(() -> QueenBeeCutsceneHandler.onForestWarmupReady(sender, t));
        }
        ctx.get().setPacketHandled(true);
    }
}
