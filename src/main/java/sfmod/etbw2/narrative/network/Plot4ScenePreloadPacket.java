package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.Plot4CutsceneClient;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：plot4cg 测试（{@code /etbw2 play_cg plot4cg false}）实景完整模式的
 * 「实景预布置」阶段通知——<b>实景专属</b>加载界面，独立于 plot1/plot2 通用的「剧情加载中」。
 *
 * <p>begin=true 进入实景预布置（全黑 + 右下角实景选址状态文案）：
 * <ul>
 *   <li>code=1（{@code STATUS_SEARCH}）：正在搜索污秽群系（arg = 当前搜索半径，格）；</li>
 *   <li>code=2（{@code STATUS_LOCATED}）：已定位污秽群系，正在预载实景区块；</li>
 *   <li>code=4（{@code STATUS_FALLBACK}）：调试兜底——未找到污秽群系，改用调试取景点预载。</li>
 * </ul>
 * begin=false 结束预布置，紧随其后的 {@link CutsceneTestStartPacket} 正式开播；
 * 此后切出/切回仍由 {@link Plot4SceneTeleportPacket} 事件驱动（与正式演出同一套状态机）。</p>
 */
public final class Plot4ScenePreloadPacket {

    private final boolean begin;
    private final int code;
    private final int arg;

    public Plot4ScenePreloadPacket(boolean begin, int code, int arg) {
        this.begin = begin;
        this.code = code;
        this.arg = arg;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeBoolean(begin);
        buf.writeVarInt(code);
        buf.writeVarInt(arg);
    }

    public static Plot4ScenePreloadPacket decode(FriendlyByteBuf buf) {
        return new Plot4ScenePreloadPacket(buf.readBoolean(), buf.readVarInt(), buf.readVarInt());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> Plot4CutsceneClient.onScenePreload(begin, code, arg)));
        ctx.get().setPacketHandled(true);
    }
}
