package sfmod.etbw2.narrative.network;

import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.CutsceneInputLock;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：BOSS 对话剧情「双方面对面」的<b>玩家侧</b>平滑转向指令（2.8.27）。
 *
 * <p><b>为什么需要包</b>：BOSS 是服务端实体，服务端每 tick 设 {@code yRot} 会原版同步到客户端；
 * 但本地玩家的朝向被 {@link CutsceneInputLock} 每 tick + 每渲染帧钉死到入场朝向，服务端直接
 * 设 {@code ServerPlayer#setYRot} 在本地玩家身上<b>无效</b>（下一帧就被钉回）。所以要让本地玩家
 * 也平滑转向面对 BOSS，必须由服务端把目标朝向发下来，客户端 InputLock 据此在本机做 0.55s
 * smootherstep 平滑，并把这个平滑值作为唯一写入点钉死——避免"服务端朝向 / 客户端钉死"两处
 * 抢写同一字段导致头部抽搐（2.8.26 已修过一次同类问题）。</p>
 *
 * <p>只在服务端 {@code BossDialogueFacing} 新建转向（目标变化超阈值）时发一次；客户端收到后
 * 自行按 0.55s 平滑到目标，之后服务端每 tick 的重复目标被客户端节流忽略。</p>
 */
public final class BossDialogueFacingPacket {

    private final boolean enable;
    private final float targetYaw;
    private final float targetPitch;

    public BossDialogueFacingPacket(boolean enable, float targetYaw, float targetPitch) {
        this.enable = enable;
        this.targetYaw = targetYaw;
        this.targetPitch = targetPitch;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeBoolean(enable);
        buf.writeFloat(targetYaw);
        buf.writeFloat(targetPitch);
    }

    public static BossDialogueFacingPacket decode(FriendlyByteBuf buf) {
        return new BossDialogueFacingPacket(buf.readBoolean(), buf.readFloat(), buf.readFloat());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        final boolean en = enable;
        final float y = targetYaw;
        final float p = targetPitch;
        ctx.get().enqueueWork(() -> {
            if (Minecraft.getInstance().level != null) {
                CutsceneInputLock.onDialogueFacingPacket(en, y, p);
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
