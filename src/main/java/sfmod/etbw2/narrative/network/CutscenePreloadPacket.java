package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.CutsceneClient;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：进入「剧情加载中」预布置阶段。
 *
 * <p>客户端收到后显示全黑 + 右下角「剧情加载中…」提示；服务端此刻已完成目标地点
 * （最近真实村庄）的寻找、玩家/蜂后传送、区块强制加载与演示村民生成，待客户端区块
 * 就绪后再发送 {@link CutsceneStartPacket} 正式开始演出（渐亮进入时间轴）。</p>
 *
 * <p>该阶段用于修复「传送到村庄后地形与生物未渲染」：客户端区块加载中心是玩家位置，
 * 因此必须先把玩家（及蜂后）传送到村庄、等待客户端把村庄区块下载完成，再开始运镜。</p>
 */
public final class CutscenePreloadPacket {

    private final boolean hasVillage;
    private final double villageX;
    private final double villageZ;

    public CutscenePreloadPacket(boolean hasVillage, double villageX, double villageZ) {
        this.hasVillage = hasVillage;
        this.villageX = villageX;
        this.villageZ = villageZ;
    }

    public boolean hasVillage() {
        return hasVillage;
    }

    public double villageX() {
        return villageX;
    }

    public double villageZ() {
        return villageZ;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeBoolean(hasVillage);
        if (hasVillage) {
            buf.writeDouble(villageX);
            buf.writeDouble(villageZ);
        }
    }

    public static CutscenePreloadPacket decode(FriendlyByteBuf buf) {
        boolean hv = buf.readBoolean();
        double vx = 0, vz = 0;
        if (hv) {
            vx = buf.readDouble();
            vz = buf.readDouble();
        }
        return new CutscenePreloadPacket(hv, vx, vz);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> CutsceneClient.onPreload(this)));
        ctx.get().setPacketHandled(true);
    }
}
