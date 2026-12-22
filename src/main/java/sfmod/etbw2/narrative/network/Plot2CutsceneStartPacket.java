package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.Plot2CutsceneClient;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：开始 plot2cg（灾变 · cataclysm）过场演出。
 *
 * <p>客户端收到后以本包到达时刻为 0 点驱动整套确定性时间轴（多机位分镜硬切 / 主题曲
 * 《古老的诅咒剧情插曲》/ 五语言对白 / 中段黑场转场 / 跳过）。机位按实体 id 实时取景——
 * 巨龙、被右键的暗影行者 NPC、尸壳、远古遗魂、遗忘宝珠、诅咒之线、光之水晶均由服务端
 * 舞台（{@code Plot2Stage}）生成并随本包下发 id，客户端逐帧跟踪其世界坐标做电影化拍摄。</p>
 *
 * <p>{@code testMode} 仅改变提示文案与结束方式（测试为长按空格结束、不写存档标记），
 * 运镜 / 字幕 / 配乐与正式演出完全一致。</p>
 */
public final class Plot2CutsceneStartPacket {

    private final int cameraEntityId;
    private final int suppressSeconds;
    private final float entryYaw;
    private final boolean testMode;

    private final int npcId;
    private final int dragonId;
    private final int huskId;
    private final int remnantId;
    private final int orbId;
    private final int threadId;
    private final int lightCrystalId;

    // ---- v1.5.7 远端舞台锚点（诅咒金字塔旁地表 / 寒苦监牢旁地表；玩家不传送，机位基于锚点取景）----
    private final double stageX;
    private final double stageY;
    private final double stageZ;
    private final double prisonX;
    private final double prisonY;
    private final double prisonZ;

    public Plot2CutsceneStartPacket(int cameraEntityId, int suppressSeconds, float entryYaw,
                                   int npcId, int dragonId, int huskId, int remnantId,
                                   int orbId, int threadId, int lightCrystalId, boolean testMode,
                                   double stageX, double stageY, double stageZ,
                                   double prisonX, double prisonY, double prisonZ) {
        this.cameraEntityId = cameraEntityId;
        this.suppressSeconds = suppressSeconds;
        this.entryYaw = entryYaw;
        this.testMode = testMode;
        this.npcId = npcId;
        this.dragonId = dragonId;
        this.huskId = huskId;
        this.remnantId = remnantId;
        this.orbId = orbId;
        this.threadId = threadId;
        this.lightCrystalId = lightCrystalId;
        this.stageX = stageX;
        this.stageY = stageY;
        this.stageZ = stageZ;
        this.prisonX = prisonX;
        this.prisonY = prisonY;
        this.prisonZ = prisonZ;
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

    public boolean testMode() {
        return testMode;
    }

    public int npcId() {
        return npcId;
    }

    public int dragonId() {
        return dragonId;
    }

    public int huskId() {
        return huskId;
    }

    public int remnantId() {
        return remnantId;
    }

    public int orbId() {
        return orbId;
    }

    public int threadId() {
        return threadId;
    }

    public int lightCrystalId() {
        return lightCrystalId;
    }

    /** 诅咒金字塔旁的舞台锚点（地表）。 */
    public double stageX() {
        return stageX;
    }

    public double stageY() {
        return stageY;
    }

    public double stageZ() {
        return stageZ;
    }

    /** 寒苦监牢旁的彩蛋锚点（地表）。 */
    public double prisonX() {
        return prisonX;
    }

    public double prisonY() {
        return prisonY;
    }

    public double prisonZ() {
        return prisonZ;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(cameraEntityId);
        buf.writeVarInt(suppressSeconds);
        buf.writeFloat(entryYaw);
        buf.writeBoolean(testMode);
        buf.writeVarInt(npcId);
        buf.writeVarInt(dragonId);
        buf.writeVarInt(huskId);
        buf.writeVarInt(remnantId);
        buf.writeVarInt(orbId);
        buf.writeVarInt(threadId);
        buf.writeVarInt(lightCrystalId);
        buf.writeDouble(stageX);
        buf.writeDouble(stageY);
        buf.writeDouble(stageZ);
        buf.writeDouble(prisonX);
        buf.writeDouble(prisonY);
        buf.writeDouble(prisonZ);
    }

    public static Plot2CutsceneStartPacket decode(FriendlyByteBuf buf) {
        int camera = buf.readVarInt();
        int suppress = buf.readVarInt();
        float yaw = buf.readFloat();
        boolean test = buf.readBoolean();
        int npc = buf.readVarInt();
        int dragon = buf.readVarInt();
        int husk = buf.readVarInt();
        int remnant = buf.readVarInt();
        int orb = buf.readVarInt();
        int thread = buf.readVarInt();
        int crystal = buf.readVarInt();
        double sx = buf.readDouble();
        double sy = buf.readDouble();
        double sz = buf.readDouble();
        double px = buf.readDouble();
        double py = buf.readDouble();
        double pz = buf.readDouble();
        return new Plot2CutsceneStartPacket(camera, suppress, yaw, npc, dragon, husk, remnant,
                orb, thread, crystal, test, sx, sy, sz, px, py, pz);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> Plot2CutsceneClient.onStart(this)));
        ctx.get().setPacketHandled(true);
    }
}
