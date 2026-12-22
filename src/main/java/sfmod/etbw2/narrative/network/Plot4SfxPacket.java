package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.Plot4CutsceneClient;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：plot4cg 故障爆点同步音效（一次性 SFX，2.2.7 新增）。
 *
 * <p>服务端在先驱者故障爆炸粒子爆点处（{@code Plot4CutsceneHandler}）发送；客户端以
 * <b>2D 相对声像</b>播放 {@code etbw2_narrative:plot4_mechanical_damage}（master 分类、
 * 无衰减、非流式）——不受运镜相机距离与原版音乐压制影响。空载荷，触发即播。</p>
 *
 * <p>plot4 的 BGM 基调保持「机械静默」不变：本音效是爆点点缀而非配乐，
 * 播放节流由服务端爆炸粒子的随机间隔（2.5~5s）天然保证。</p>
 */
public final class Plot4SfxPacket {

    public Plot4SfxPacket() {
    }

    public void encode(FriendlyByteBuf buf) {
    }

    public static Plot4SfxPacket decode(FriendlyByteBuf buf) {
        return new Plot4SfxPacket();
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> Plot4CutsceneClient.onMalfunctionSfx()));
        ctx.get().setPacketHandled(true);
    }
}
