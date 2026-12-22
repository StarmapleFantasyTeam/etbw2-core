package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.CutsceneClient;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：村庄舞台就绪，携带演示村民信息与<b>已校验的摄像机机位</b>供特写取景。
 *
 * <p>2.2.7 第 26 轮（方案 B）：机位不再由客户端按村民 yaw 硬推相对偏移（那样相机可能卡进
 * 墙里、或落在建筑外被墙挡住村民）。服务端在真实村庄内选落点时一并选出「自身通透 + 视线
 * 无遮挡」的近景 / 中景机位，作为<b>绝对世界坐标</b>随本包下发。村民同样面朝该机位。</p>
 */
public final class VillageVillagerPacket {

    private final int villagerEntityId;
    private final double spawnX;
    private final double spawnY;
    private final double spawnZ;
    private final float facingYaw;
    private final double villageCenterX;
    private final double villageCenterZ;
    /** 演示实体类型（Registry Key，如 {@code minecraft:villager} / {@code shadow_fog:shadow_villager}）。
     *  2.2.7：客户端在实体缺席时按此类型生成 ghost。 */
    private final String entityType;

    /** 服务端是否成功选出合法机位；false 时客户端回退旧相对机位算法。 */
    private final boolean cameraValid;
    private final double cameraCloseX;
    private final double cameraCloseY;
    private final double cameraCloseZ;
    private final double cameraWideX;
    private final double cameraWideY;
    private final double cameraWideZ;

    /** 兼容旧调用：无服务端机位。 */
    public VillageVillagerPacket(int villagerEntityId, double spawnX, double spawnY, double spawnZ,
                                 float facingYaw, double villageCenterX, double villageCenterZ) {
        this(villagerEntityId, spawnX, spawnY, spawnZ, facingYaw, villageCenterX, villageCenterZ,
                "minecraft:villager");
    }

    /** 兼容旧调用：无服务端机位，指定实体类型。 */
    public VillageVillagerPacket(int villagerEntityId, double spawnX, double spawnY, double spawnZ,
                                 float facingYaw, double villageCenterX, double villageCenterZ,
                                 String entityType) {
        this(villagerEntityId, spawnX, spawnY, spawnZ, facingYaw, villageCenterX, villageCenterZ,
                entityType, false, 0, 0, 0, 0, 0, 0);
    }

    public VillageVillagerPacket(int villagerEntityId, double spawnX, double spawnY, double spawnZ,
                                 float facingYaw, double villageCenterX, double villageCenterZ,
                                 String entityType, boolean cameraValid,
                                 double cameraCloseX, double cameraCloseY, double cameraCloseZ,
                                 double cameraWideX, double cameraWideY, double cameraWideZ) {
        this.villagerEntityId = villagerEntityId;
        this.spawnX = spawnX;
        this.spawnY = spawnY;
        this.spawnZ = spawnZ;
        this.facingYaw = facingYaw;
        this.villageCenterX = villageCenterX;
        this.villageCenterZ = villageCenterZ;
        this.entityType = entityType == null ? "minecraft:villager" : entityType;
        this.cameraValid = cameraValid;
        this.cameraCloseX = cameraCloseX;
        this.cameraCloseY = cameraCloseY;
        this.cameraCloseZ = cameraCloseZ;
        this.cameraWideX = cameraWideX;
        this.cameraWideY = cameraWideY;
        this.cameraWideZ = cameraWideZ;
    }

    public String entityType() {
        return entityType;
    }

    public int villagerEntityId() {
        return villagerEntityId;
    }

    public double spawnX() {
        return spawnX;
    }

    public double spawnY() {
        return spawnY;
    }

    public double spawnZ() {
        return spawnZ;
    }

    public float facingYaw() {
        return facingYaw;
    }

    public double villageCenterX() {
        return villageCenterX;
    }

    public double villageCenterZ() {
        return villageCenterZ;
    }

    public boolean cameraValid() {
        return cameraValid;
    }

    public double cameraCloseX() {
        return cameraCloseX;
    }

    public double cameraCloseY() {
        return cameraCloseY;
    }

    public double cameraCloseZ() {
        return cameraCloseZ;
    }

    public double cameraWideX() {
        return cameraWideX;
    }

    public double cameraWideY() {
        return cameraWideY;
    }

    public double cameraWideZ() {
        return cameraWideZ;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(villagerEntityId);
        buf.writeDouble(spawnX);
        buf.writeDouble(spawnY);
        buf.writeDouble(spawnZ);
        buf.writeFloat(facingYaw);
        buf.writeDouble(villageCenterX);
        buf.writeDouble(villageCenterZ);
        buf.writeUtf(entityType, 256);
        buf.writeBoolean(cameraValid);
        buf.writeDouble(cameraCloseX);
        buf.writeDouble(cameraCloseY);
        buf.writeDouble(cameraCloseZ);
        buf.writeDouble(cameraWideX);
        buf.writeDouble(cameraWideY);
        buf.writeDouble(cameraWideZ);
    }

    public static VillageVillagerPacket decode(FriendlyByteBuf buf) {
        int id = buf.readVarInt();
        double sx = buf.readDouble();
        double sy = buf.readDouble();
        double sz = buf.readDouble();
        float yaw = buf.readFloat();
        double cx = buf.readDouble();
        double cz = buf.readDouble();
        String type = buf.readUtf(256);
        boolean valid = buf.readBoolean();
        double ccx = buf.readDouble();
        double ccy = buf.readDouble();
        double ccz = buf.readDouble();
        double cwx = buf.readDouble();
        double cwy = buf.readDouble();
        double cwz = buf.readDouble();
        return new VillageVillagerPacket(id, sx, sy, sz, yaw, cx, cz, type,
                valid, ccx, ccy, ccz, cwx, cwy, cwz);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> CutsceneClient.onVillageVillager(
                        villagerEntityId, spawnX, spawnY, spawnZ, facingYaw, villageCenterX, villageCenterZ,
                        entityType, cameraValid,
                        cameraCloseX, cameraCloseY, cameraCloseZ,
                        cameraWideX, cameraWideY, cameraWideZ)));
        ctx.get().setPacketHandled(true);
    }
}
