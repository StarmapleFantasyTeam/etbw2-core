package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.client.CutsceneClient;
import sfmod.etbw2.narrative.client.DoomStarCutsceneClient;
import sfmod.etbw2.narrative.client.ForestCutsceneClient;
import sfmod.etbw2.narrative.client.Plot2CutsceneClient;
import sfmod.etbw2.narrative.client.Plot3CutsceneClient;
import sfmod.etbw2.narrative.client.PrologueCutsceneClient;
import sfmod.etbw2.narrative.client.PlotStubCutsceneClient;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：以当前坐标开始一场「运镜测试」（{@code /etbw2 play_cg <cg>}）。
 *
 * <p>与正式演出的区别：无击杀 / 不写存档标记 / 不放奖励，仅在本客户端播放运镜与字幕；
 * 右下角常驻「长按 [空格] 结束运镜测试」提示，长按空格走统一退出过渡后结束。</p>
 *
 * <p><b>2.2.7</b>：{@code quick=false} 完整模式会先由服务端完成初始化（预载 / 选址 /
 * 必要的世界脚本），再发本包开播；{@code quick=true} 快速模式零初始化直接开播。
 * 因此「不改时间」不再是全模式约束——仅快速模式保证不改动世界。</p>
 *
 * <p>{@code cgId}：{@value Etbw2Narrative#CG_PLOT1}、{@value Etbw2Narrative#CG_FOREST} 或
 * {@value Etbw2Narrative#CG_DOOMSTAR}（编译期常量内联，服务端不会加载客户端类）。</p>
 */
public final class CutsceneTestStartPacket {

    private final String cgId;
    private final int cameraEntityId;
    private final int suppressSeconds;
    private final float entryYaw;
    /** 2.3.5：plot4 测试完整模式的演示先驱者实体 id（0 = 无，FP 用虚拟坐标）。 */
    private final int bossEntityId;

    public CutsceneTestStartPacket(String cgId, int cameraEntityId, int suppressSeconds, float entryYaw) {
        this(cgId, cameraEntityId, suppressSeconds, entryYaw, 0);
    }

    public CutsceneTestStartPacket(String cgId, int cameraEntityId, int suppressSeconds, float entryYaw, int bossEntityId) {
        this.cgId = cgId;
        this.cameraEntityId = cameraEntityId;
        this.suppressSeconds = suppressSeconds;
        this.entryYaw = entryYaw;
        this.bossEntityId = bossEntityId;
    }

    public String cgId() {
        return cgId;
    }

    public int cameraEntityId() {
        return cameraEntityId;
    }

    public int suppressSeconds() {
        return suppressSeconds;
    }

    public float entryYaw() {
        return entryYaw;
    }

    public int bossEntityId() {
        return bossEntityId;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(cgId, 64);
        buf.writeVarInt(cameraEntityId);
        buf.writeVarInt(suppressSeconds);
        buf.writeFloat(entryYaw);
        buf.writeVarInt(bossEntityId);
    }

    public static CutsceneTestStartPacket decode(FriendlyByteBuf buf) {
        String cgId = buf.readUtf(64);
        int camera = buf.readVarInt();
        int suppress = buf.readVarInt();
        float yaw = buf.readFloat();
        int boss = buf.readVarInt();
        return new CutsceneTestStartPacket(cgId, camera, suppress, yaw, boss);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> {
            if (Etbw2Narrative.CG_FOREST.equals(cgId)) {
                ForestCutsceneClient.onTestStart(cameraEntityId, suppressSeconds, entryYaw);
            } else if (Etbw2Narrative.CG_DOOMSTAR.equals(cgId)) {
                DoomStarCutsceneClient.onTestStart(cameraEntityId, suppressSeconds, entryYaw);
            } else if (Etbw2Narrative.CG_PLOT3.equals(cgId)) {
                Plot3CutsceneClient.onTestStart(cameraEntityId, suppressSeconds, entryYaw);
            } else if (Etbw2Narrative.CG_PROLOGUE.equals(cgId)) {
                PrologueCutsceneClient.onTestStart(cameraEntityId, suppressSeconds, entryYaw);
            } else if (Etbw2Narrative.CG_PLOT4.equals(cgId)) {
                sfmod.etbw2.narrative.client.Plot4CutsceneClient.onTestStart(
                        cameraEntityId, suppressSeconds, entryYaw, bossEntityId);
            } else if (Etbw2Narrative.CG_HYDE.equals(cgId)) {
                sfmod.etbw2.narrative.client.HydeCutsceneClient.onTestStart(cameraEntityId, suppressSeconds, entryYaw);
            } else if (Etbw2Narrative.CG_REDKNIGHT.equals(cgId)) {
                sfmod.etbw2.narrative.client.RedKnightCutsceneClient.onTestStart(cameraEntityId, suppressSeconds, entryYaw);
            } else if (Etbw2Narrative.CG_PLOT5.equals(cgId)) {
                // 2026-12-11 实装：plot5cg 正式分镜（131s / 14 镜 / 21 条字幕），不再走占位镜。
                sfmod.etbw2.narrative.client.Plot5CutsceneClient.onTestStart(
                        cgId, cameraEntityId, suppressSeconds, entryYaw);
            } else if (Etbw2Narrative.CG_PLOT6.equals(cgId)) {
                PlotStubCutsceneClient.onTestStart(6, cameraEntityId, suppressSeconds, entryYaw);
            } else if (Etbw2Narrative.CG_MOURNERS_SPAWN.equals(cgId)) {
                // 悼亡者时间扭曲出场（v3 #16）：测试模式专用完整演出（保持 ~ 未实装正式链）。
                sfmod.etbw2.narrative.client.MournersCutsceneClient.onTestStart(
                        cgId, cameraEntityId, suppressSeconds, entryYaw, bossEntityId);
            } else if (Etbw2Narrative.CG_END.equals(cgId) || Etbw2Narrative.CG_GLOWSHROOM.equals(cgId)
                    || Etbw2Narrative.CG_SCULK.equals(cgId) || Etbw2Narrative.CG_ARCANMIRA.equals(cgId)) {
                // 2026-12-11 实装：维度首入 CG 正式分镜（四场共用通用客户端）。
                sfmod.etbw2.narrative.client.DimCgCutsceneClient.onTestStart(
                        cgId, cameraEntityId, suppressSeconds, entryYaw);
            } else if (Etbw2Narrative.CG_ENDER_GUARDER_SPAWN.equals(cgId)) {
                // 末影收尾：完整叙事 CG（8 镜 + 8 段对话，末尾衔接 bossdialog entrance）。
                sfmod.etbw2.narrative.client.EnderGuardCutsceneClient.onTestStart(
                        cgId, cameraEntityId, suppressSeconds, entryYaw);
            } else if (Etbw2Narrative.CG_OPENING_ENDER_PORTAL.equals(cgId)) {
                // 轻演出短特写：仅隐藏 HUD + FOV 缓推（无宽幕、无锁定、无会话）。
                sfmod.etbw2.narrative.client.PortalFlashClient.trigger(true);
            } else if (Etbw2Narrative.isStubCg(cgId)) {
                // v3 占位 CG（sculk/arcanmira/overlord/…/shadow_troll）：复用同一套占位镜，
                // 传真实 cgId 以便结束时正确回收服务端会话。
                PlotStubCutsceneClient.onTestStart(cgId, cameraEntityId, suppressSeconds, entryYaw);
            } else {
                CutsceneClient.onTestStart(cameraEntityId, suppressSeconds, entryYaw);
            }
        }));
        ctx.get().setPacketHandled(true);
    }
}
