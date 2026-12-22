package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.DoomStarCutsceneClient;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：开始 doomstarcg（厄星击杀过场 · 玩家叙事）演出。
 *
 * <p>客户端收到后以本包到达时刻为 0 点驱动整套确定性时间轴（聚焦厄星的运镜 /
 * 玩家台词 / 主题曲 / 跳过），服务端以同一时间轴（{@code DoomStarTimeline}）
 * 等待收尾节点（标记已播 + 回收相机盔甲架）。</p>
 *
 * <p>{@code focusEntityId}：保留字段（击杀过场中厄星已死亡，恒为 {@code -1}）；
 * 实体丢失时回退到 {@code focusX/Y/Z} 兜底坐标。{@code entryYaw}：入场朝向（弧度），
 * 仅用于测试模式虚拟锚点的朝向基准。</p>
 */
public final class DoomStarCutsceneStartPacket {

    private final int focusEntityId;
    private final int cameraEntityId;
    private final int suppressSeconds;
    private final float entryYaw;
    private final double focusX;
    private final double focusY;
    private final double focusZ;

    public DoomStarCutsceneStartPacket(int focusEntityId, int cameraEntityId, int suppressSeconds,
                                       float entryYaw, double focusX, double focusY, double focusZ) {
        this.focusEntityId = focusEntityId;
        this.cameraEntityId = cameraEntityId;
        this.suppressSeconds = suppressSeconds;
        this.entryYaw = entryYaw;
        this.focusX = focusX;
        this.focusY = focusY;
        this.focusZ = focusZ;
    }

    public int focusEntityId() {
        return focusEntityId;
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

    public double focusX() {
        return focusX;
    }

    public double focusY() {
        return focusY;
    }

    public double focusZ() {
        return focusZ;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(focusEntityId);
        buf.writeVarInt(cameraEntityId);
        buf.writeVarInt(suppressSeconds);
        buf.writeFloat(entryYaw);
        buf.writeDouble(focusX);
        buf.writeDouble(focusY);
        buf.writeDouble(focusZ);
    }

    public static DoomStarCutsceneStartPacket decode(FriendlyByteBuf buf) {
        int focus = buf.readVarInt();
        int camera = buf.readVarInt();
        int suppress = buf.readVarInt();
        float yaw = buf.readFloat();
        double x = buf.readDouble();
        double y = buf.readDouble();
        double z = buf.readDouble();
        return new DoomStarCutsceneStartPacket(focus, camera, suppress, yaw, x, y, z);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> DoomStarCutsceneClient.onStart(this)));
        ctx.get().setPacketHandled(true);
    }
}
