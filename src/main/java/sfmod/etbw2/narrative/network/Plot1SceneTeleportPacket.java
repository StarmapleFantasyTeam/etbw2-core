package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.CutsceneClient;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：plot1cg 村庄实景段的真实传送通知（2.2.7 地形渲染修复）。
 *
 * <p>与 {@link Plot4SceneTeleportPacket} 的区别：plot4 实景切镜允许「黑幕渐入 + 区块就绪门控」，
 * 而 plot1 是<b>连续运镜</b>（66s 紫日仰拍 → 85.8s 变异特写，中间不黑屏），因此本包
 * 只切换客户端的「村庄实景态」，不做渐黑、不做等待：</p>
 * <ul>
 *   <li>{@code toScene=true}：服务端已把玩家与相机锚点真实传送到村庄地表（原版流送跟随玩家，
 *       村庄区块进入客户端渲染网格）。客户端据此隐藏本地玩家渲染，并在该窗口内压制
 *       shadow_fog 的削减视距迷雾（否则 far plane 被压到约 60，村庄方块被裁掉）。</li>
 *   <li>{@code toScene=false}：服务端已把玩家传回原触发点，客户端退出实景态，恢复
 *       正常玩家渲染与雾处理。</li>
 * </ul>
 *
 * <p>坐标仅用于日志与后续扩展；真正决定渲染的是服务端 {@code teleportTo} 引发的原版流送。</p>
 */
public final class Plot1SceneTeleportPacket {

    private final boolean toScene;
    private final double x;
    private final double y;
    private final double z;
    /**
     * v2.2.7：目的地是否在地下（紫水晶巨蟹实景段 = cataclysm amethyst_nest，繁茂洞穴 Y≈-10~10）。
     * 客户端 {@code CutsceneCameraController.clampAboveGround} 按 WORLD_SURFACE 高度图把机位
     * 钳到地表 +0.9——地下实景若不旁路，相机会被顶到地表拍不到巨蟹。{@code true} 时客户端
     * 进入地下实景态：跳过贴地钳制（玩家隐藏与雾压制沿用 {@code toScene} 现有语义）。
     */
    private final boolean underground;

    public Plot1SceneTeleportPacket(boolean toScene, double x, double y, double z) {
        this(toScene, x, y, z, false);
    }

    public Plot1SceneTeleportPacket(boolean toScene, double x, double y, double z, boolean underground) {
        this.toScene = toScene;
        this.x = x;
        this.y = y;
        this.z = z;
        this.underground = underground;
    }

    public boolean toScene() {
        return toScene;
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

    /** 目的地是否在地下（巨蟹实景段）；客户端据此旁路贴地钳制。 */
    public boolean underground() {
        return underground;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeBoolean(toScene);
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
        buf.writeBoolean(underground);
    }

    public static Plot1SceneTeleportPacket decode(FriendlyByteBuf buf) {
        boolean toScene = buf.readBoolean();
        double x = buf.readDouble();
        double y = buf.readDouble();
        double z = buf.readDouble();
        boolean underground = buf.readBoolean();
        return new Plot1SceneTeleportPacket(toScene, x, y, z, underground);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> CutsceneClient.onVillageSceneTeleport(this)));
        ctx.get().setPacketHandled(true);
    }
}
