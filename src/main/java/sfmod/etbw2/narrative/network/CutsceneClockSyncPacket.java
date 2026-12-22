package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.CutsceneClock;
import sfmod.etbw2.narrative.server.CutsceneTestManager;
import sfmod.etbw2.narrative.server.QueenBeeCutsceneHandler;

import java.util.function.Supplier;

/**
 * 客户端 → 服务端：上报「权威演出时钟」当前进度（秒）。
 *
 * <p>2.3.0 修复「暂停 / 切后台后暗影之日节点提前触发」：</p>
 * <ul>
 *   <li>服务端 plot1 演出时间轴过去用 {@code System.currentTimeMillis()} 墙钟，
 *       暂停菜单打开 / 切后台时世界不 tick 但墙钟照走 → 正午 / 紫日 / 变异等节点
 *       在玩家离开期间被提前触发，回到游戏分镜还在蜂后对话、环境却已是暗影之日；</li>
 *   <li>客户端 {@link CutsceneClock} 是<b>可暂停、可钳制后台停摆</b>的权威演出时钟，
 *       {@code CutsceneSession.elapsedSeconds()} 即以其为基准（起始包锚定 0 点）。</li>
 * </ul>
 *
 * <p>本包由客户端每服务器 tick 上报当前活跃演出的 elapsed 秒数；服务端（正式演出
 * {@link QueenBeeCutsceneHandler} / 运镜测试 {@link CutsceneTestManager}）一旦收到，
 * 即<b>永久改用该客户端时钟</b>驱动节点（单调取最大值防乱序）；暂停 / 切后台期间
 * 客户端时钟冻结 → 上报值不变或停止上报 → 服务端 t 冻结，节点不再偷跑。</p>
 *
 * <p>未收到过本包的旧客户端 / 场景仍走墙钟兜底，保持协议兼容。</p>
 */
public final class CutsceneClockSyncPacket {

    /** 客户端权威演出时钟当前进度（秒，0 点 = 收到起始包）。 */
    private final double elapsedSeconds;

    public CutsceneClockSyncPacket(double elapsedSeconds) {
        this.elapsedSeconds = elapsedSeconds;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeDouble(this.elapsedSeconds);
    }

    public static CutsceneClockSyncPacket decode(FriendlyByteBuf buf) {
        return new CutsceneClockSyncPacket(buf.readDouble());
    }

    public void handle(Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ServerPlayer sender = ctx.getSender();
        if (sender != null) {
            double elapsed = this.elapsedSeconds;
            ctx.enqueueWork(() -> {
                // 两条服务端 plot1 路径互斥；各自按 sender 判定是否自己的演出玩家。
                QueenBeeCutsceneHandler.handleClockSync(sender, elapsed);
                CutsceneTestManager.handleClockSync(sender, elapsed);
            });
        }
        ctx.setPacketHandled(true);
    }
}
