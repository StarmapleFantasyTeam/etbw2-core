package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.CutsceneSubtitleClient;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：终止字幕。
 *
 * <p>{@code type} 传 {@link #ALL} 时终止本模组触发的全部字幕类型；
 * 否则仅终止指定字幕类型（如 {@code etbw2_narrative_dialogue}）。
 * 终止同时立即解除原版音乐压制（过场被中断时使用）。</p>
 */
public final class SubtitleStopPacket {

    /** 终止全部字幕类型的魔法值。 */
    public static final String ALL = "all";

    private final String type;

    public SubtitleStopPacket(String type) {
        this.type = (type == null || type.isEmpty()) ? ALL : type;
    }

    public String type() {
        return type;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(type, 64);
    }

    public static SubtitleStopPacket decode(FriendlyByteBuf buf) {
        return new SubtitleStopPacket(buf.readUtf(64));
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> CutsceneSubtitleClient.handleStop(this)));
        ctx.get().setPacketHandled(true);
    }
}
