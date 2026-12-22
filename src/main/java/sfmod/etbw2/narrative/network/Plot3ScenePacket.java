package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.Plot3CutsceneClient;

import javax.annotation.Nullable;
import java.util.function.Supplier;

/**
 * 服务端 → 客户端：plot3cg 实景舞台状态包（2.2.10 穿插式实装）。
 *
 * <p>两类用途：</p>
 * <ul>
 *   <li><b>锚点下发</b>：城市 / 迷宫实景定位就绪（或降级判定）后，把构图锚点
 *       （回响传送门 / 混沌刷怪笼 + 构图轴 + 取景点）与 {@code ok} 标志发给客户端，
 *       客户端据此重建穿插机位表（未就绪段降级为剧情场景构图）；</li>
 *   <li><b>跨维度相机换锚</b>：⑨/⑩ 段边界跨维度传送后相机盔甲架在新维度重建，
 *       {@code cameraId} 为新实体 id（-1 = 保持当前）。</li>
 * </ul>
 *
 * <p>anchors 全部可空：null 段 = 该实景未就绪，客户端用兜底构图。</p>
 */
public final class Plot3ScenePacket {

    private final int cameraId;
    private final boolean cityOk;
    private final boolean labOk;
    @Nullable private final Vec3 portalAnchor;
    @Nullable private final Vec3 cityF;
    @Nullable private final Vec3 citySpot;
    @Nullable private final Vec3 spawnerAnchor;
    @Nullable private final Vec3 labF;
    @Nullable private final Vec3 labSpot;

    public Plot3ScenePacket(int cameraId, boolean cityOk, boolean labOk,
                            @Nullable Vec3 portalAnchor, @Nullable Vec3 cityF, @Nullable Vec3 citySpot,
                            @Nullable Vec3 spawnerAnchor, @Nullable Vec3 labF, @Nullable Vec3 labSpot) {
        this.cameraId = cameraId;
        this.cityOk = cityOk;
        this.labOk = labOk;
        this.portalAnchor = portalAnchor;
        this.cityF = cityF;
        this.citySpot = citySpot;
        this.spawnerAnchor = spawnerAnchor;
        this.labF = labF;
        this.labSpot = labSpot;
    }

    public int cameraId() {
        return cameraId;
    }

    public boolean cityOk() {
        return cityOk;
    }

    public boolean labOk() {
        return labOk;
    }

    @Nullable
    public Vec3 portalAnchor() {
        return portalAnchor;
    }

    @Nullable
    public Vec3 cityF() {
        return cityF;
    }

    @Nullable
    public Vec3 citySpot() {
        return citySpot;
    }

    @Nullable
    public Vec3 spawnerAnchor() {
        return spawnerAnchor;
    }

    @Nullable
    public Vec3 labF() {
        return labF;
    }

    @Nullable
    public Vec3 labSpot() {
        return labSpot;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(cameraId);
        buf.writeBoolean(cityOk);
        buf.writeBoolean(labOk);
        writeVec(buf, portalAnchor);
        writeVec(buf, cityF);
        writeVec(buf, citySpot);
        writeVec(buf, spawnerAnchor);
        writeVec(buf, labF);
        writeVec(buf, labSpot);
    }

    public static Plot3ScenePacket decode(FriendlyByteBuf buf) {
        int cameraId = buf.readVarInt();
        boolean cityOk = buf.readBoolean();
        boolean labOk = buf.readBoolean();
        return new Plot3ScenePacket(cameraId, cityOk, labOk,
                readVec(buf), readVec(buf), readVec(buf),
                readVec(buf), readVec(buf), readVec(buf));
    }

    private static void writeVec(FriendlyByteBuf buf, @Nullable Vec3 v) {
        if (v == null) {
            buf.writeBoolean(false);
        } else {
            buf.writeBoolean(true);
            buf.writeDouble(v.x);
            buf.writeDouble(v.y);
            buf.writeDouble(v.z);
        }
    }

    @Nullable
    private static Vec3 readVec(FriendlyByteBuf buf) {
        if (!buf.readBoolean()) {
            return null;
        }
        return new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> Plot3CutsceneClient.onScenePacket(this)));
        ctx.get().setPacketHandled(true);
    }
}
