package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.server.CutsceneTestManager;

import java.util.function.Supplier;

/**
 * 客户端 → 服务端：一场过场演出（含 {@code /etbw2 play_cg} 运镜测试）<b>自然播放完毕</b>。
 *
 * <p>v1.8.2 新增。此前客户端 tick 到时间轴末尾只会把本地 {@code active/finished} 置位，
 * <b>不通知服务端</b>；服务端的 {@link CutsceneTestManager} 测试会话只能靠
 * 「长按空格的跳过包」或 {@code getGameTime()} 超时（TOTAL+15 秒）被动回收。于是出现：
 * 玩家画面与操作早已恢复（如 forestcg 61.2s 结束），服务端却仍判定「演出已在进行中」，
 * 直到 75s 超时才放行；玩家暂停 / 切维度时 gametime 不推进，残留甚至更久，
 * 表现为 {@code /etbw2 play_cg} 反复回报「演出已在进行中」、任何新 CG 都触发不了。</p>
 *
 * <p>本包在客户端自然收尾时主动上报，服务端立即回收该玩家测试会话（相机盔甲架 /
 * 免伤 / 舞台还原），做到「播完即可再次触发」。携带 {@code cgId} 用于比对会话，
 * 避免上一场迟到包误杀下一场新开的测试。</p>
 *
 * <p>不写存档标记、不改剧情状态——与 {@link CutsceneSkipPacket} 的
 * 「测试会话仅回收」语义一致；正式演出的服务端状态机仍由各自 Handler 自行收尾，
 * 本包只负责清理运镜测试会话（若该玩家当前没有测试会话则为空操作）。</p>
 */
public final class CutsceneClientFinishedPacket {

    private final String cgId;

    public CutsceneClientFinishedPacket(String cgId) {
        this.cgId = cgId == null ? "" : cgId;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(cgId, 64);
    }

    public static CutsceneClientFinishedPacket decode(FriendlyByteBuf buf) {
        return new CutsceneClientFinishedPacket(buf.readUtf(64));
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer sender = ctx.get().getSender();
        if (sender != null) {
            final String id = cgId;
            ctx.get().enqueueWork(() -> CutsceneTestManager.onClientFinished(sender, id));
        }
        ctx.get().setPacketHandled(true);
    }
}
