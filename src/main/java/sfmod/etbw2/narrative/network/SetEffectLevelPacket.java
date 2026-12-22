package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.VisualConfig;
import sfmod.etbw2.narrative.cutscene.FxQuality;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：快捷切换特效级别（{@code /etbw2 effect_level <ultra|medium|low>}，
 * 2.5.2 新增）。载荷为三档 id 字符串；客户端收到后调用 {@link VisualConfig#choose}
 * （写盘 {@code config/etbw2_visual_config.json} + 更新内存档位），下次渲染即生效。
 * 单机/局域网下客户端与服务端同 JVM，静态档位即时同步，服务端粒子分级随之变化。
 */
public final class SetEffectLevelPacket {

    private final String level;

    public SetEffectLevelPacket(String level) {
        this.level = level == null ? "medium" : level;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(this.level, 32);
    }

    public static SetEffectLevelPacket decode(FriendlyByteBuf buf) {
        return new SetEffectLevelPacket(buf.readUtf(32));
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> {
            FxQuality q = FxQuality.fromId(this.level);
            VisualConfig.choose(q);
        }));
        ctx.get().setPacketHandled(true);
    }
}
