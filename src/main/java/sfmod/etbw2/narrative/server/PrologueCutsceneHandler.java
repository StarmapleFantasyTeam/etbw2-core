package sfmod.etbw2.narrative.server;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.cutscene.CutsceneConfig;
import sfmod.etbw2.narrative.cutscene.PrologueTimeline;
import sfmod.etbw2.narrative.network.NarrativePackets;
import sfmod.etbw2.narrative.network.PrologueCutsceneAbortPacket;
import sfmod.etbw2.narrative.network.PrologueCutsceneStartPacket;

import javax.annotation.Nullable;

/**
 * prologuecg（序章 · 最后一缕阳光）服务端剧情处理器：由玩家<b>首次进入天境维度
 * （{@code aether:the_aether}，配置可改）</b>触发，每存档只播一次。
 *
 * <p><b>触发</b>：{@link PlayerEvent.PlayerChangedDimensionEvent} 目标维度为配置的天境维度
 * （默认 {@code aether:the_aether}）时开始演出。纯运镜无台词：玩家入场点为锚点的五段
 * 分镜（穿门第一眼 → 缓升环绕 → 低掠云海 → 仰视逆光 → 后拉全景），结尾序章标题卡。
 * 演出期间服务端把玩家钉在入场点（{@link CutscenePlayerPin}，清摔落距离——天境传送门
 * 落点若临空可防坠落），并强制加载周边区块。</p>
 *
 * <p><b>收尾</b>：揭幕节点（{@code PrologueTimeline.RESTORE}，28.2s）写标记 + 回收相机
 * 盔甲架（标题卡在客户端继续浮于全景之上直至隐去）。玩家死亡 / 掉线 / 离开维度则异常
 * 中止，不写标记。</p>
 *
 * <p>软依赖说明：天境模组未安装时玩家根本无法进入该维度，处理器自然不触发，无需额外判载。</p>
 */
@Mod.EventBusSubscriber(modid = Etbw2Narrative.MOD_ID)
public final class PrologueCutsceneHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    @Nullable
    private static ActiveCutscene current;

    /** 一次进行中的演出（同一时刻最多一场，全存档共用）。 */
    private static final class ActiveCutscene {
        final ServerPlayer player;
        final ServerLevel level;
        final Vec3 anchor;
        final CutsceneCameraRig camera = new CutsceneCameraRig();
        long startWallMs;
        boolean finishFired;
        boolean finished;
        /** 2.2.7 安全点保护：入场点周边 3×3 强制加载，finish/abort 才释放。 */
        final java.util.Set<net.minecraft.world.level.ChunkPos> guardedChunks = new java.util.HashSet<>();

        ActiveCutscene(ServerPlayer player, ServerLevel level) {
            this.player = player;
            this.level = level;
            this.anchor = player.position();
            CutsceneChunkGuard.forceAround(level, this.anchor, 1, this.guardedChunks);
        }
    }

    private PrologueCutsceneHandler() {
    }

    // ==================== 触发：首次进入天境维度 ====================

    @SubscribeEvent
    public static void onDimensionChanged(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (current != null) {
            return; // 同一时刻最多一场演出
        }
        if (!CutsceneConfig.PROLOGUE_CG_ENABLED.get()) {
            return;
        }
        // 目标维度 = 配置的天境维度（默认 aether:the_aether）
        String expected = CutsceneConfig.PROLOGUE_DIMENSION_ID.get();
        if (event.getTo() == null || !event.getTo().location().toString().equals(expected)) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null || PrologueCgState.get(server).isPlayed()) {
            return; // 每存档只播一次
        }
        if (!player.isAlive()) {
            return;
        }
        // 防冲突：其他过场 / 运镜测试进行中时不触发
        if (isBusy(player)) {
            return;
        }
        startCutscene(player, player.serverLevel());
    }

    // ==================== 开始 ====================

    private static void startCutscene(ServerPlayer player, ServerLevel level) {
        try {
            current = new ActiveCutscene(player, level);

            // 服务端相机装置（隐形盔甲架，锚定入场眼位）
            int cameraId = current.camera.spawn(level, player);

            NarrativePackets.INSTANCE.send(
                    PacketDistributor.PLAYER.with(() -> player),
                    new PrologueCutsceneStartPacket(cameraId,
                            CutsceneConfig.PROLOGUE_MUSIC_SUPPRESS_SECONDS.get(), player.getYRot()));

            LOGGER.info("[prologuecg] cutscene started: player={} at {} in {}",
                    player.getName().getString(), player.blockPosition().toShortString(),
                    level.dimension().location());
        } catch (Throwable t) {
            LOGGER.warn("[prologuecg] failed to start cutscene: {}", t.toString());
            abortCurrent();
        }
    }

    // ==================== 服务端状态机 ====================

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || current == null) {
            return;
        }
        ActiveCutscene cs = current;
        MinecraftServer server = cs.level.getServer();
        if (server == null || !server.isRunning()) {
            return;
        }
        if (cs.startWallMs == 0L) {
            cs.startWallMs = System.currentTimeMillis();
        }
        double t = (System.currentTimeMillis() - cs.startWallMs) / 1000.0;

        // —— 异常中止检测 ——
        if (!cs.player.isAlive() || cs.player.hasDisconnected() || cs.player.serverLevel() != cs.level) {
            LOGGER.info("[prologuecg] player lost/dead/left — aborting cutscene");
            abortCurrent();
            return;
        }

        // —— 玩家钉位：入场点 + 清摔落距离（天境传送门落点临空防坠落）——
        CutscenePlayerPin.pin(cs.player, cs.anchor);

        // —— 揭幕节点收尾：写标记 + 回收相机（标题卡由客户端继续呈现）——
        if (!cs.finishFired && t >= PrologueTimeline.RESTORE) {
            cs.finishFired = true;
            finishCutscene(cs, true);
            return;
        }
        // —— 安全超时（客户端异常未走完时间轴时强制收尾）——
        if (!cs.finished && t > PrologueTimeline.TOTAL + 10.0) {
            LOGGER.warn("[prologuecg] timeline stalled — force finishing");
            finishCutscene(cs, true);
        }
    }

    // ==================== 收尾 / 中止 ====================

    /**
     * 收尾：回收相机盔甲架 + 释放区块保护。
     *
     * @param grantReward true = 正常完成或跳过（写标记）；false = 异常中止（不写标记）
     */
    private static void finishCutscene(ActiveCutscene cs, boolean grantReward) {
        if (cs.finished) {
            return;
        }
        cs.finished = true;
        cs.camera.discard();
        CutsceneChunkGuard.release(cs.level, cs.guardedChunks);

        if (grantReward) {
            PrologueCgState.get(cs.level.getServer()).markPlayed();
            LOGGER.info("[prologuecg] cutscene completed by {}", cs.player.getName().getString());
        } else {
            LOGGER.info("[prologuecg] cutscene aborted; nothing granted, re-triggerable on next entry");
        }
        current = null;
    }

    /** 异常中止（玩家死亡/掉线/离开维度）：通知客户端立即还原。 */
    private static void abortCurrent() {
        ActiveCutscene cs = current;
        if (cs == null) {
            return;
        }
        finishCutscene(cs, false);
        if (cs.player.connection != null) {
            NarrativePackets.INSTANCE.send(
                    PacketDistributor.PLAYER.with(() -> cs.player),
                    new PrologueCutsceneAbortPacket());
        }
    }

    // ==================== 跳过（C→S） ====================

    /**
     * 客户端长按空格 5 秒触发；渐黑开始后（{@code SKIP_LOCK}）跳过失效。
     *
     * @return true = 请求已被本处理器消费（无论是否接受跳过）
     */
    public static boolean handleSkipRequest(ServerPlayer player) {
        ActiveCutscene cs = current;
        if (cs == null || cs.player != player) {
            return false;
        }
        if (cs.finished) {
            return true;
        }
        if (cs.startWallMs != 0L
                && (System.currentTimeMillis() - cs.startWallMs) / 1000.0 >= PrologueTimeline.SKIP_LOCK) {
            return true; // 渐黑段内跳过失效
        }
        LOGGER.info("[prologuecg] skip requested by {}", player.getName().getString());
        finishCutscene(cs, true);
        return true;
    }

    // ==================== 玩家死亡 / 掉线 ====================

    @SubscribeEvent
    public static void onPlayerDeath(LivingDeathEvent event) {
        if (current != null && event.getEntity() == current.player) {
            LOGGER.info("[prologuecg] player died mid-cutscene — aborting");
            abortCurrent();
        }
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (current != null && event.getEntity() == current.player) {
            LOGGER.info("[prologuecg] player logged out mid-cutscene — aborting");
            abortCurrent();
        }
    }

    // ==================== 工具 ====================

    /** 该玩家是否处于任意过场演出 / 运镜测试中（防冲突）。 */
    private static boolean isBusy(ServerPlayer player) {
        return QueenBeeCutsceneHandler.isRunningFor(player)
                || ForestCutsceneHandler.isRunningFor(player)
                || DoomStarCutsceneHandler.isRunningFor(player)
                || Plot2CutsceneHandler.isRunningFor(player)
                || Plot3CutsceneHandler.isRunningFor(player)
                || Plot4CutsceneHandler.isRunningFor(player)
                || HydeCutsceneHandler.isRunningFor(player)
                || RedKnightCutsceneHandler.isRunningFor(player)
                || CutsceneTestManager.isActive(player);
    }

    /** 仅供调试：当前是否有进行中的演出。 */
    public static boolean isRunning() {
        return current != null;
    }

    /** 该玩家是否是当前演出的主角（指令防冲突用）。 */
    public static boolean isRunningFor(ServerPlayer player) {
        return current != null && current.player == player && !current.finished;
    }
}
