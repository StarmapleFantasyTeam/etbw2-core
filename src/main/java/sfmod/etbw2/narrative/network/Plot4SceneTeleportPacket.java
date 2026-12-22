package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.Plot4CutsceneClient;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：plot4cg 污秽群系实景切镜的传送通知（2.2.7 新增）。
 *
 * <p>服务端在真实传送玩家前后发送本包：{@code toScene=true} = 即将传往污秽群系取景点
 * （开始实景段），{@code toScene=false} = 即将传回原触发点（实景段结束）。客户端收到后
 * 立即全屏渐黑 + 隐藏本地玩家渲染，然后按包内目标点<b>自查区块是否已在客户端就绪</b>
 * （目标区块 3×3 全部加载，最短黑屏 1.5s、超时 10s 兜底放行），就绪后才渐亮——
 * 确保玩家绝不会看到「传送过去满屏虚空慢慢加载」的破相画面（手机端实测痛点）。</p>
 *
 * <p>坐标语义：{@code toScene=true} 时为群系取景点地表锚点（客户端据此构建实景分镜）；
 * {@code toScene=false} 时为原触发点（客户端据此判断回归区块就绪）。</p>
 */
public final class Plot4SceneTeleportPacket {

    private final boolean toScene;
    private final double x;
    private final double y;
    private final double z;

    public Plot4SceneTeleportPacket(boolean toScene, double x, double y, double z) {
        this.toScene = toScene;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public boolean toScene() {
        return toScene;
    }

    public double x() {
        return x;
    }

    public double y() {
        return y;
    }

    public double z() {
        return z;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeBoolean(toScene);
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
    }

    public static Plot4SceneTeleportPacket decode(FriendlyByteBuf buf) {
        boolean toScene = buf.readBoolean();
        double x = buf.readDouble();
        double y = buf.readDouble();
        double z = buf.readDouble();
        return new Plot4SceneTeleportPacket(toScene, x, y, z);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> Plot4CutsceneClient.onSceneTeleport(this)));
        ctx.get().setPacketHandled(true);
    }
}
