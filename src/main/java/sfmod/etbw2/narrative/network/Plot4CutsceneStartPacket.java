package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.Plot4CutsceneClient;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：开始 plot4cg（《污秽之源》· 先驱者濒死过场）演出。
 *
 * <p>客户端收到后以本包到达时刻为 0 点驱动整套确定性时间轴（6 机位分镜硬切 /
 * 机械断语字幕 / 章节标题卡 / 跳过），服务端以同一时间轴（{@code Plot4Timeline}）
 * 等待收尾节点（真正击杀先驱者 + 写标记 + 回收相机盔甲架）。</p>
 */
public final class Plot4CutsceneStartPacket {

    private final int cameraEntityId;
    private final int suppressSeconds;
    private final float entryYaw;
    /** 2.3.4：先驱者 BOSS 实体 id（0 = 无/测试降级）——第一人称幕布机位锚定它的眼位。 */
    private final int bossEntityId;

    public Plot4CutsceneStartPacket(int cameraEntityId, int suppressSeconds, float entryYaw, int bossEntityId) {
        this.cameraEntityId = cameraEntityId;
        this.suppressSeconds = suppressSeconds;
        this.entryYaw = entryYaw;
        this.bossEntityId = bossEntityId;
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

    /** 2.3.4：先驱者 BOSS 实体 id（0 = 无）。 */
    public int bossEntityId() {
        return bossEntityId;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(cameraEntityId);
        buf.writeVarInt(suppressSeconds);
        buf.writeFloat(entryYaw);
        buf.writeVarInt(bossEntityId);
    }

    public static Plot4CutsceneStartPacket decode(FriendlyByteBuf buf) {
        int camera = buf.readVarInt();
        int suppress = buf.readVarInt();
        float yaw = buf.readFloat();
        int boss = buf.readVarInt();
        return new Plot4CutsceneStartPacket(camera, suppress, yaw, boss);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> Plot4CutsceneClient.onStart(this)));
        ctx.get().setPacketHandled(true);
    }
}
