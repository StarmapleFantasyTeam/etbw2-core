package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.Plot2CutsceneClient;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：plot2cg 进入「剧情加载中」预布置阶段（v1.5.6）。
 *
 * <p>与 plot1cg 的 {@link CutscenePreloadPacket} 同构：客户端收到后显示全黑 + 右下角
 * 「剧情加载中…」提示；服务端此刻已生成整套舞台实体（巨龙 / 尸壳 / 遗魂 / 宝珠 / 线 / 水晶）、
 * 冻结暗影行者 NPC，并通过<b>临时动作 AI</b> 让玩家与 NPC 互相面对（自动转向对话者）。
 * 待预布置计时结束后发送 {@link Plot2CutsceneStartPacket} 正式开始演出。</p>
 *
 * <p>该阶段同时锁定镜头与玩家全部操作（仅保留长按空格跳过），保证演出从「舞台布置完成」
 * 的确定性状态起步——与 plot1cg 的加载流程体验一致。</p>
 */
public final class Plot2CutscenePreloadPacket {

    public Plot2CutscenePreloadPacket() {
    }

    public void encode(FriendlyByteBuf buf) {
    }

    public static Plot2CutscenePreloadPacket decode(FriendlyByteBuf buf) {
        return new Plot2CutscenePreloadPacket();
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> Plot2CutsceneClient.onPreload()));
        ctx.get().setPacketHandled(true);
    }
}
