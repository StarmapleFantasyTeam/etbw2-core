package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.CutsceneClient;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：凋零骷髅司令官（{@code shadowlands:wither_skeleton_commander}）演示实体就绪，
 * 携带实体 id 与生成点，供 plot1cg 145.140~155.610s「踏入暗影森林之前」的引导镜头取景。
 *
 * <p>仅在 shadowlands 已安装且世界中确实召唤到该实体时发出（软依赖，缺失则整段优雅跳过）。
 * 客户端据此在引导镜头窗读取<b>实时</b>实体坐标做稳定取景；窗口结束后实体由服务端回收。</p>
 */
public final class WitherCommanderPacket {

    private final int entityId;
    private final double x;
    private final double y;
    private final double z;

    public WitherCommanderPacket(int entityId, double x, double y, double z) {
        this.entityId = entityId;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public int entityId() {
        return entityId;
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
        buf.writeVarInt(entityId);
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
    }

    public static WitherCommanderPacket decode(FriendlyByteBuf buf) {
        int id = buf.readVarInt();
        double x = buf.readDouble();
        double y = buf.readDouble();
        double z = buf.readDouble();
        return new WitherCommanderPacket(id, x, y, z);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> CutsceneClient.onWitherCommander(entityId, x, y, z)));
        ctx.get().setPacketHandled(true);
    }
}
