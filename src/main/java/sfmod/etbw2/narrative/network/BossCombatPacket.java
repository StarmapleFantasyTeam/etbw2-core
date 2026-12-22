package sfmod.etbw2.narrative.network;

import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.BossMusicManager;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：通知某玩家附近 BOSS 战状态的起停。
 *
 * <p>携带 BOSS 注册名与对应的战斗 BGM 音效注册名；客户端据此直接起停 BGM，
 * 无需在客户端扫描 {@code Mob#getTarget()}（该字段不同步到客户端，恒为 null）。</p>
 */
public final class BossCombatPacket {

    private final boolean start;
    private final String bossId;
    private final String soundId;

    public BossCombatPacket(boolean start, String bossId, String soundId) {
        this.start = start;
        this.bossId = bossId;
        this.soundId = soundId;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeBoolean(start);
        buf.writeUtf(bossId, 256);
        buf.writeUtf(soundId, 256);
    }

    public static BossCombatPacket decode(FriendlyByteBuf buf) {
        return new BossCombatPacket(buf.readBoolean(), buf.readUtf(256), buf.readUtf(256));
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        final boolean s = start;
        final String b = bossId;
        final String snd = soundId;
        ctx.get().enqueueWork(() -> {
            if (Minecraft.getInstance().level != null) {
                BossMusicManager.onBossCombatUpdate(s, b, snd);
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
