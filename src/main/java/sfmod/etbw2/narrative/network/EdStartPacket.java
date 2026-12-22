package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.EdCutsceneClient;

import java.util.function.Supplier;

/**
 * 片尾演出（ED）开始包（S→C）。
 *
 * <p>由 {@code /etbw2 play_ed @targets} 按目标选择器下发给每名玩家。
 * {@code withVideo} 指示客户端是否尝试加载视频画面（帧序列播放器就绪后启用）；
 * 当前骨架下仅作为驱动标志传入会话。</p>
 */
public final class EdStartPacket {

    private final boolean withVideo;

    public EdStartPacket(boolean withVideo) {
        this.withVideo = withVideo;
    }

    public boolean withVideo() {
        return withVideo;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeBoolean(withVideo);
    }

    public static EdStartPacket decode(FriendlyByteBuf buf) {
        return new EdStartPacket(buf.readBoolean());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> EdCutsceneClient.onStart(this)));
        ctx.get().setPacketHandled(true);
    }
}
