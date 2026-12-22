package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.CutsceneClient;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：开始 plot1cg 过场演出。
 *
 * <p>客户端收到后以本包到达时刻为 0 点驱动整套确定性时间轴（黑边/机位/字幕/跳过）；
 * 服务端以同一时间轴调度游戏状态（冻结/暗影之日/主题曲/击杀/还原/奖励）。
 * 双侧时间轴由相同常量（{@code CutsceneTimeline}）对齐，延迟误差 &lt; 100ms。</p>
 *
 * <p>携带临时村庄锚点（XZ，供「暗影之日」机位取景；{@code hasVillage=false} 表示
 * 村庄演出关闭，机位退化为天空上摇）。</p>
 */
public final class CutsceneStartPacket {

    private final int bossEntityId;
    private final int cameraEntityId;
    private final int suppressSeconds;
    private final boolean hasVillage;
    private final double villageX;
    private final double villageZ;

    public CutsceneStartPacket(int bossEntityId, int cameraEntityId, int suppressSeconds,
                               boolean hasVillage, double villageX, double villageZ) {
        this.bossEntityId = bossEntityId;
        this.cameraEntityId = cameraEntityId;
        this.suppressSeconds = suppressSeconds;
        this.hasVillage = hasVillage;
        this.villageX = villageX;
        this.villageZ = villageZ;
    }

    public int cameraEntityId() {
        return cameraEntityId;
    }

    public int bossEntityId() {
        return bossEntityId;
    }

    public int suppressSeconds() {
        return suppressSeconds;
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
        buf.writeVarInt(bossEntityId);
        buf.writeVarInt(cameraEntityId);
        buf.writeVarInt(suppressSeconds);
        buf.writeBoolean(hasVillage);
        if (hasVillage) {
            buf.writeDouble(villageX);
            buf.writeDouble(villageZ);
        }
    }

    public static CutsceneStartPacket decode(FriendlyByteBuf buf) {
        int boss = buf.readVarInt();
        int camera = buf.readVarInt();
        int suppress = buf.readVarInt();
        boolean hasVillage = buf.readBoolean();
        double vx = 0, vz = 0;
        if (hasVillage) {
            vx = buf.readDouble();
            vz = buf.readDouble();
        }
        return new CutsceneStartPacket(boss, camera, suppress, hasVillage, vx, vz);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> CutsceneClient.onStart(this)));
        ctx.get().setPacketHandled(true);
    }
}
