package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.ForestCutsceneClient;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：开始 forestcg（暗影森林初见）过场演出。
 *
 * <p>客户端收到后以本包到达时刻为 0 点驱动整套确定性时间轴（黑边 / 机位 / 主题曲 /
 * 台词 / 歌词 / 章节标题卡 / 跳过），服务端以同一时间轴（{@code ForestTimeline}）
 * 等待收尾节点（标记已播 + 回收相机盔甲架）。</p>
 *
 * <p>{@code entryYaw}：入场朝向（弧度），锁定为整场运镜的前向基准，同时驱动
 * 客户端「自动向前走 8 格」的方向与玩家模型朝向。</p>
 */
public final class ForestCutsceneStartPacket {

    private final int cameraEntityId;
    private final int suppressSeconds;
    private final float entryYaw;

    public ForestCutsceneStartPacket(int cameraEntityId, int suppressSeconds, float entryYaw) {
        this.cameraEntityId = cameraEntityId;
        this.suppressSeconds = suppressSeconds;
        this.entryYaw = entryYaw;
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

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(cameraEntityId);
        buf.writeVarInt(suppressSeconds);
        buf.writeFloat(entryYaw);
    }

    public static ForestCutsceneStartPacket decode(FriendlyByteBuf buf) {
        int camera = buf.readVarInt();
        int suppress = buf.readVarInt();
        float yaw = buf.readFloat();
        return new ForestCutsceneStartPacket(camera, suppress, yaw);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> ForestCutsceneClient.onStart(this)));
        ctx.get().setPacketHandled(true);
    }
}
