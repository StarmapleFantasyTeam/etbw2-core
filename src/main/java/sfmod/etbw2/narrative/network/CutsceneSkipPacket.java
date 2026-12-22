package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.server.CutsceneTestManager;
import sfmod.etbw2.narrative.server.DoomStarCutsceneHandler;
import sfmod.etbw2.narrative.server.ForestCutsceneHandler;
import sfmod.etbw2.narrative.server.Plot2CutsceneHandler;
import sfmod.etbw2.narrative.server.Plot3CutsceneHandler;
import sfmod.etbw2.narrative.server.QueenBeeCutsceneHandler;

import java.util.function.Supplier;

/**
 * 客户端 → 服务端：玩家长按空格 5 秒，请求跳过演出 / 结束运镜测试。
 *
 * <p>按优先级路由：</p>
 * <ol>
 *   <li><b>运镜测试</b>（{@code /etbw2 play_cg}）：直接结束测试会话，服务端仅回收
 *       相机盔甲架（无剧情状态机）；</li>
 *   <li><b>forestcg</b>：服务端立即收尾（写存档标记 + 回收盔甲架），客户端本地
 *       瞬黑直切全黑段，双端在渐黑中汇合；</li>
 *   <li><b>doomstarcg</b>：服务端立即收尾（写存档标记 + 回收盔甲架），客户端本地
 *       瞬黑直切全黑段，双端在渐黑中汇合；</li>
 *   <li><b>plot1cg</b>：服务端立即执行收尾（击杀蜂后 / 还原时间与暗影状态 /
 *       移除临时村庄 / 写入标记），客户端本地拨到标题框架起点。</li>
 * </ol>
 *
 * <p>标题框架内（歌曲结束后）跳过失效——服务端二次校验。</p>
 */
public final class CutsceneSkipPacket {

    public CutsceneSkipPacket() {
    }

    public void encode(FriendlyByteBuf buf) {
    }

    public static CutsceneSkipPacket decode(FriendlyByteBuf buf) {
        return new CutsceneSkipPacket();
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer sender = ctx.get().getSender();
        if (sender != null) {
            ctx.get().enqueueWork(() -> {
                if (CutsceneTestManager.handleSkip(sender)) {
                    return; // 运镜测试：服务端仅回收相机
                }
                if (ForestCutsceneHandler.handleSkipRequest(sender)) {
                    return;
                }
                if (DoomStarCutsceneHandler.handleSkipRequest(sender)) {
                    return;
                }
                if (Plot2CutsceneHandler.handleSkipRequest(sender)) {
                    return;
                }
                if (Plot3CutsceneHandler.handleSkipRequest(sender)) {
                    return;
                }
                if (sfmod.etbw2.narrative.server.Plot4CutsceneHandler.handleSkipRequest(sender)) {
                    return;
                }
                if (sfmod.etbw2.narrative.server.HydeCutsceneHandler.handleSkipRequest(sender)) {
                    return;
                }
                if (sfmod.etbw2.narrative.server.RedKnightCutsceneHandler.handleSkipRequest(sender)) {
                    return;
                }
                if (sfmod.etbw2.narrative.server.PrologueCutsceneHandler.handleSkipRequest(sender)) {
                    return;
                }
                if (sfmod.etbw2.narrative.server.UnifiedCgHandler.handleSkipRequest(sender)) {
                    return; // 2026-12-11 实装：维度首入 CG / 末影收尾 / plot5cg
                }
                QueenBeeCutsceneHandler.handleSkipRequest(sender);
            });
        }
        ctx.get().setPacketHandled(true);
    }
}
