package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.CutsceneClient;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：plot1cg 11.060~20.160s「暗影森林前瞻」跨维度实景段就绪，携带
 * <b>临时生成的暗影竞技场</b>场地中心（地表点）与地表 Y。客户端据此在该窗口内把镜头
 * 映射到 shadow_forest 地表、在约地表 +100 格高空呈现竞技场全貌（非玩家出境段）。
 *
 * <p>玩家本体随后由服务端真实跨维度传送（{@code Plot1SceneTeleportPacket} ENTER + respawn），
 * 本包只负责给客户端镜头提供森林侧锚点坐标。</p>
 */
public final class ForestArenaPacket {

    private final double cx;
    private final double cy;
    private final double cz;
    private final double groundY;

    public ForestArenaPacket(double cx, double cy, double cz, double groundY) {
        this.cx = cx;
        this.cy = cy;
        this.cz = cz;
        this.groundY = groundY;
    }

    public double cx() {
        return cx;
    }

    public double cy() {
        return cy;
    }

    public double cz() {
        return cz;
    }

    public double groundY() {
        return groundY;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeDouble(cx);
        buf.writeDouble(cy);
        buf.writeDouble(cz);
        buf.writeDouble(groundY);
    }

    public static ForestArenaPacket decode(FriendlyByteBuf buf) {
        return new ForestArenaPacket(buf.readDouble(), buf.readDouble(),
                buf.readDouble(), buf.readDouble());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> CutsceneClient.onForestArena(cx, cy, cz, groundY)));
        ctx.get().setPacketHandled(true);
    }
}
