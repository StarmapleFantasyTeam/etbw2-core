package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.CutsceneClient;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：渊影巨魔 BOSS 跨维度召唤段就绪，携带演示 BOSS 实体 id + 祭坛落点，
 * 供 plot1cg 157.380~164.073s「召唤并讨伐渊影巨魔」镜头取实时实体坐标低角度仰拍。
 *
 * <p>玩家与相机锚点已被服务端<b>真实跨维度传送</b>到 {@code shadowlands:shadow_forest} 的
 * 暗影竞技场，实体就在祭坛上方；客户端据此读取<b>实时</b>实体位置，实体未加载时退回落点坐标。</p>
 */
public final class TrollBossPacket {

    private final int entityId;
    private final double x;
    private final double y;
    private final double z;

    public TrollBossPacket(int entityId, double x, double y, double z) {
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

    public static TrollBossPacket decode(FriendlyByteBuf buf) {
        int id = buf.readVarInt();
        double x = buf.readDouble();
        double y = buf.readDouble();
        double z = buf.readDouble();
        return new TrollBossPacket(id, x, y, z);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> CutsceneClient.onTrollBoss(entityId, x, y, z)));
        ctx.get().setPacketHandled(true);
    }
}
