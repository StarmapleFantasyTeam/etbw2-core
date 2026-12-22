package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.PrologueCutsceneClient;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：开始 prologuecg（序章 · 最后一缕阳光）过场演出。
 *
 * <p>客户端收到后以本包到达时刻为 0 点驱动整套确定性时间轴（五段多机位分镜 /
 * 渐黑揭幕 / 序章标题卡 / 跳过），服务端以同一时间轴（{@code PrologueTimeline}）
 * 在揭幕节点收尾（标记已播 + 回收相机盔甲架）。</p>
 *
 * <p>追加在注册表末尾，既有消息 id 不变，协议号保持 "5"。</p>
 */
public final class PrologueCutsceneStartPacket {

    private final int cameraEntityId;
    private final int suppressSeconds;
    private final float entryYaw;

    public PrologueCutsceneStartPacket(int cameraEntityId, int suppressSeconds, float entryYaw) {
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

    public static PrologueCutsceneStartPacket decode(FriendlyByteBuf buf) {
        int camera = buf.readVarInt();
        int suppress = buf.readVarInt();
        float yaw = buf.readFloat();
        return new PrologueCutsceneStartPacket(camera, suppress, yaw);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> PrologueCutsceneClient.onStart(this)));
        ctx.get().setPacketHandled(true);
    }
}
