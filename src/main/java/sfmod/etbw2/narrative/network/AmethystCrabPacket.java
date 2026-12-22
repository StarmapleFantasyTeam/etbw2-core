package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.CutsceneClient;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：紫水晶巨蟹（cataclysm:amethyst_crab）实体就绪，携带实体 id 与生成点，
 * 供 plot1cg 结尾「寒苦监牢」彩蛋段的对白镜头取景。
 *
 * <p>仅在世界中确实存在 {@code cataclysm:amethyst_nest}（灾变地下繁茂洞穴结构）且 cataclysm 已加载时发出。
 * 客户端据此在对应对白窗口读取<b>实时</b>巨蟹实体，从下身缓缓抬头特写；镜头窗外该实体已被服务端回收。</p>
 */
public final class AmethystCrabPacket {

    private final int crabEntityId;
    private final double x;
    private final double y;
    private final double z;

    public AmethystCrabPacket(int crabEntityId, double x, double y, double z) {
        this.crabEntityId = crabEntityId;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public int crabEntityId() {
        return crabEntityId;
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

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(crabEntityId);
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
    }

    public static AmethystCrabPacket decode(FriendlyByteBuf buf) {
        int id = buf.readVarInt();
        double x = buf.readDouble();
        double y = buf.readDouble();
        double z = buf.readDouble();
        return new AmethystCrabPacket(id, x, y, z);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> CutsceneClient.onAmethystCrab(crabEntityId, x, y, z)));
        ctx.get().setPacketHandled(true);
    }
}
