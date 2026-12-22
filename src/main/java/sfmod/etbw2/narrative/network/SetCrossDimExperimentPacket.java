package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.CrossDimExperiment;
import sfmod.etbw2.narrative.client.VisualConfig;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：切换跨维度渲染实验开关（{@code /etbw2 crossdim on|off|ack}，2.8.8）。
 *
 * <p>载荷：{@code action} 字节（0=on, 1=off, 2=ack）。客户端收到后写盘
 * {@code config/etbw2_visual_config.json} 并即时生效；on 时通过
 * {@link CrossDimExperiment#maybeWarn()} 弹一次性安全警告。</p>
 */
public final class SetCrossDimExperimentPacket {

    private static final int ACTION_ON = 0;
    private static final int ACTION_OFF = 1;
    private static final int ACTION_ACK = 2;

    private final int action;

    public SetCrossDimExperimentPacket(boolean on) {
        this.action = on ? ACTION_ON : ACTION_OFF;
    }

    private SetCrossDimExperimentPacket(int action) {
        this.action = action;
    }

    public static SetCrossDimExperimentPacket ack() {
        return new SetCrossDimExperimentPacket(ACTION_ACK);
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeByte(this.action);
    }

    public static SetCrossDimExperimentPacket decode(FriendlyByteBuf buf) {
        return new SetCrossDimExperimentPacket(buf.readByte());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> {
            switch (this.action) {
                case ACTION_ON -> {
                    VisualConfig.setCrossDimExperiment(true);
                    CrossDimExperiment.onToggle();
                    CrossDimExperiment.maybeWarn();
                }
                case ACTION_OFF -> {
                    VisualConfig.setCrossDimExperiment(false);
                    CrossDimExperiment.onToggle();
                }
                case ACTION_ACK -> VisualConfig.ackCrossDimExperiment();
                default -> {
                }
            }
        }));
        ctx.get().setPacketHandled(true);
    }
}
