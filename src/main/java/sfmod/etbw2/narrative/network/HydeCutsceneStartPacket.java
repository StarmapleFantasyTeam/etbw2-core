package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.HydeCutsceneClient;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：开始 hydecg（海德对话 CG）演出。
 *
 * <p>携带对话 NPC（海德）的世界坐标（客户端镜头以此为正反打锚点）。客户端收到后以本包
 * 到达时刻为 0 点驱动整套确定性时间轴（7 机位分镜硬切 / 三轨字幕 / 跳过），服务端以
 * 同一时间轴（{@code HydeTimeline}）等待收尾节点（解冻 NPC + 写标记 + 回收相机盔甲架）。</p>
 */
public final class HydeCutsceneStartPacket {

    private final int cameraEntityId;
    private final int suppressSeconds;
    private final float entryYaw;
    private final double npcX;
    private final double npcY;
    private final double npcZ;

    public HydeCutsceneStartPacket(int cameraEntityId, int suppressSeconds, float entryYaw,
                                   double npcX, double npcY, double npcZ) {
        this.cameraEntityId = cameraEntityId;
        this.suppressSeconds = suppressSeconds;
        this.entryYaw = entryYaw;
        this.npcX = npcX;
        this.npcY = npcY;
        this.npcZ = npcZ;
    }

    public int cameraEntityId() {
        return cameraEntityId;
    }

    public int suppressSeconds() {
        return suppressSeconds;
    }

    public float entryYaw() {
        return entryYaw;
    }

    public double npcX() {
        return npcX;
    }

    public double npcY() {
        return npcY;
    }

    public double npcZ() {
        return npcZ;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(cameraEntityId);
        buf.writeVarInt(suppressSeconds);
        buf.writeFloat(entryYaw);
        buf.writeDouble(npcX);
        buf.writeDouble(npcY);
        buf.writeDouble(npcZ);
    }

    public static HydeCutsceneStartPacket decode(FriendlyByteBuf buf) {
        int camera = buf.readVarInt();
        int suppress = buf.readVarInt();
        float yaw = buf.readFloat();
        double x = buf.readDouble();
        double y = buf.readDouble();
        double z = buf.readDouble();
        return new HydeCutsceneStartPacket(camera, suppress, yaw, x, y, z);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> HydeCutsceneClient.onStart(this)));
        ctx.get().setPacketHandled(true);
    }
}
