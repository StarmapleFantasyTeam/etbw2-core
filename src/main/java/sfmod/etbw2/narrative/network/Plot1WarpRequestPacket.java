package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.server.CutsceneTestManager;
import sfmod.etbw2.narrative.server.QueenBeeCutsceneHandler;

import java.util.function.Supplier;

/**
 * 客户端 → 服务端：黑幕盖满后请求执行真跨维度传送（2.2.8_pre8）。
 *
 * <p>照抄 etbw4 build 14009 的 {@code CinematicWarpPacket} 握手：客户端只有在
 * 黑幕 alpha ≥ 0.999、输入锁铁定 true 时才发本包，服务端收到才执行 teleportTo。
 * 这保证原版 respawn 弹出的 ProgressScreen 一定被黑幕盖住 + 被拦屏层取消，
 * 是"真跨维度却无加载屏"的关键不变量。</p>
 *
 * <p>{@code token} 与 {@code stage} 原样回传服务端挂幕时下发的值，服务端校验
 * 本场 token / 玩家 / 当前挂幕阶段一致才受理，迟到或串场请求直接丢弃。
 * 路由同 {@link CutsceneSkipPacket}：优先测试会话，再正式会话。
 * 追加在注册表末尾，协议号保持 "5"。</p>
 */
public final class Plot1WarpRequestPacket {

    private final int token;
    private final int stage;

    public Plot1WarpRequestPacket(int token, int stage) {
        this.token = token;
        this.stage = stage;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeInt(token);
        buf.writeInt(stage);
    }

    public static Plot1WarpRequestPacket decode(FriendlyByteBuf buf) {
        return new Plot1WarpRequestPacket(buf.readInt(), buf.readInt());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer sender = ctx.get().getSender();
        if (sender != null) {
            final int t = token;
            final int s = stage;
            ctx.get().enqueueWork(() -> {
                if (CutsceneTestManager.onWarpRequest(sender, t, s)) {
                    return;
                }
                QueenBeeCutsceneHandler.onWarpRequest(sender, t, s);
            });
        }
        ctx.get().setPacketHandled(true);
    }
}
