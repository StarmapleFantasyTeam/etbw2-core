package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.Plot3CutsceneClient;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：开始 plot3cg（幽邃黑暗 · deeperdarker）过场演出（2.2.10 穿插式 v2）。
 *
 * <p>除既有字段外，新增<b>剧情段构图轴</b>（咒翼灵骸位置 + 玩家→BOSS 水平朝向），
 * 供客户端把 ①③⑤⑦⑩ 剧情机位落到真实击杀点；城市 / 迷宫实景锚点由后续
 * {@link Plot3ScenePacket} 就绪后补发。</p>
 */
public final class Plot3CutsceneStartPacket {

    private final int cameraEntityId;
    private final int suppressSeconds;
    private final float entryYaw;
    /** 剧情段构图基准：咒翼灵骸位置（演出开始时）。 */
    private final double bossX;
    private final double bossY;
    private final double bossZ;
    /** 玩家→BOSS 水平单位向量（剧情段机位轴）。 */
    private final float storyFx;
    private final float storyFz;

    public Plot3CutsceneStartPacket(int cameraEntityId, int suppressSeconds, float entryYaw,
                                    double bossX, double bossY, double bossZ,
                                    float storyFx, float storyFz) {
        this.cameraEntityId = cameraEntityId;
        this.suppressSeconds = suppressSeconds;
        this.entryYaw = entryYaw;
        this.bossX = bossX;
        this.bossY = bossY;
        this.bossZ = bossZ;
        this.storyFx = storyFx;
        this.storyFz = storyFz;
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

    public double bossX() {
        return bossX;
    }

    public double bossY() {
        return bossY;
    }

    public double bossZ() {
        return bossZ;
    }

    public float storyFx() {
        return storyFx;
    }

    public float storyFz() {
        return storyFz;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(cameraEntityId);
        buf.writeVarInt(suppressSeconds);
        buf.writeFloat(entryYaw);
        buf.writeDouble(bossX);
        buf.writeDouble(bossY);
        buf.writeDouble(bossZ);
        buf.writeFloat(storyFx);
        buf.writeFloat(storyFz);
    }

    public static Plot3CutsceneStartPacket decode(FriendlyByteBuf buf) {
        int camera = buf.readVarInt();
        int suppress = buf.readVarInt();
        float yaw = buf.readFloat();
        double bx = buf.readDouble();
        double by = buf.readDouble();
        double bz = buf.readDouble();
        float fx = buf.readFloat();
        float fz = buf.readFloat();
        return new Plot3CutsceneStartPacket(camera, suppress, yaw, bx, by, bz, fx, fz);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> Plot3CutsceneClient.onStart(this)));
        ctx.get().setPacketHandled(true);
    }
}
