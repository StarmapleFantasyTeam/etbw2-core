package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.Plot1Preloader;

import java.util.function.Supplier;

/**
 * 2.7.4 服务端 → 客户端：plot1 战斗期「静默预载」指令（无任何加载 UI）。
 *
 * <p><b>begin=true</b>：蜂后战斗开始（BOSS 受玩家伤害），请求客户端在后台静默预载
 * 剧情场景（section 预烘焙等），载荷为 BOSS 当前位置（预烘焙中心）。预载完成后客户端
 * 回 {@link Plot1PreloadReadyPacket}，服务端随即解除蜂后无敌闸门——此后下一记致命伤
 * 直接无缝开播剧情，全程没有加载画面。</p>
 *
 * <p><b>begin=false</b>：清理预载。清理只发生在两个条件（用户定案）：
 * ① 蜂后超时未受伤害 <b>且</b> 无玩家在半径内；② 玩家退档。玩家死亡<b>不</b>清理——
 * 60 秒窗口内回来补刀时预载还在，最后一击不必重新等待。</p>
 *
 * <p>追加在注册表末尾，既有消息 id 不变，协议号保持 "5"（新旧 jar 混连不会握手失败）。</p>
 */
public final class Plot1PreloadPacket {

    private final boolean begin;
    private final double x;
    private final double y;
    private final double z;

    public Plot1PreloadPacket(boolean begin, double x, double y, double z) {
        this.begin = begin;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public boolean begin() {
        return begin;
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
        buf.writeBoolean(begin);
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
    }

    public static Plot1PreloadPacket decode(FriendlyByteBuf buf) {
        return new Plot1PreloadPacket(buf.readBoolean(), buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> Plot1Preloader.onPacket(begin(), x(), y(), z())));
        ctx.get().setPacketHandled(true);
    }
}
