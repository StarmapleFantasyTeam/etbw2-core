package sfmod.etbw2.narrative.server;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.ModDeps;
import sfmod.etbw2.narrative.cutscene.CutsceneConfig;
import sfmod.etbw2.narrative.cutscene.HydeTimeline;
import sfmod.etbw2.narrative.network.HydeCutsceneAbortPacket;
import sfmod.etbw2.narrative.network.HydeCutsceneStartPacket;
import sfmod.etbw2.narrative.network.NarrativePackets;

import javax.annotation.Nullable;

/**
 * hydecg（海德对话 CG）服务端剧情处理器：玩家右键 {@code arcanmira:serene_hyde}
 * （海德，软依赖 arcanmira）触发一场「第一缕正常的光」的对话演出。
 *
 * <p><b>触发</b>：{@code PlayerInteractEvent.EntityInteract}（主手）右键海德即开始；
 * 海德 NPC 全程冻结 AI（{@code setNoAi(true)}），CG 结束解冻还原（常驻 NPC，不移除）；
 * 玩家不传送，双端互相强制面朝（正反打前提）。每存档只播一次（{@code HydeCgState}），
 * 中途异常中止不写标记可重试；2 秒右键冷却防连点。</p>
 *
 * <p><b>软依赖</b>：arcanmira 缺失时整段休眠，不触发不崩溃。</p>
 */
@Mod.EventBusSubscriber(modid = Etbw2Narrative.MOD_ID)
public final class HydeCutsceneHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    /** 右键冷却（毫秒），防主手连点重复触发。 */
    private static final long INTERACT_COOLDOWN_MS = 2000;

    @Nullable
    private static volatile long lastAttemptMs;

    @Nullable
    private static ActiveCutscene current;

    /** 一次进行中的演出（同一时刻最多一场，全存档共用）。 */
    private static final class ActiveCutscene {
        final ServerPlayer player;
        final Mob npc;
        final ServerLevel level;
        final float npcSavedYaw;
        final float npcSavedPitch;
        final CutsceneCameraRig camera = new CutsceneCameraRig();
        int tick;
        /** v1.8.7：演出墙钟锚点（开播时刻）——节点按真实秒触发，服务端 tick 卡顿不再拖慢节点。 */
        long startWallMs;
        /** v1.8.7：RESTORE 收尾节点一次性门（墙钟下不再用 tick 精确相等）。 */
        boolean restoreFired;
        boolean finished;
        /** 2.2.7 安全点保护：玩家与海德 NPC 周边 3×3 强制加载，finish/abort 才释放。 */
        final java.util.Set<net.minecraft.world.level.ChunkPos> guardedChunks = new java.util.HashSet<>();

        ActiveCutscene(ServerPlayer player, Mob npc, ServerLevel level) {
            this.player = player;
            this.npc = npc;
            this.level = level;
            this.npcSavedYaw = npc.getYRot();
            this.npcSavedPitch = npc.getXRot();
            CutsceneChunkGuard.forceAround(level, player.position(), 1, this.guardedChunks);
            CutsceneChunkGuard.forceAround(level, npc.position(), 1, this.guardedChunks);
        }
    }

    private HydeCutsceneHandler() {
    }

    // ==================== 触发：右键海德 ====================

    @SubscribeEvent
    public static void onInteract(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (event.getHand() != InteractionHand.MAIN_HAND) {
            return;
        }
        Entity target = event.getTarget();
        if (target == null || !target.isAlive() || !(target instanceof Mob npc)) {
            return;
        }
        if (!isHydeNpc(target)) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastAttemptMs < INTERACT_COOLDOWN_MS) {
            return;
        }
        lastAttemptMs = now;
        if (tryStart(player, player.serverLevel(), npc)) {
            LOGGER.info("[hydecg] triggered by right-click (player={}, npc={})",
                    player.getName().getString(), target.getId());
        }
    }

    /**
     * 尝试为玩家开始 hydecg（右键触发；亦可被 KubeJS / 未来触发器复用）。
     *
     * @return true = 已开始（或已播过时返回 false）
     */
    public static boolean tryStart(ServerPlayer player, ServerLevel level, Mob npc) {
        if (!CutsceneConfig.HYDE_CG_ENABLED.get() || !ModDeps.isArcanmiraLoaded()) {
            return false;
        }
        // 每存档只播一次
        MinecraftServer server = level.getServer();
        if (server == null || HydeCgState.get(server).isPlayed()) {
            return false;
        }
        if (current != null || isBusy(player)) {
            return false;
        }
        startCutscene(player, npc, level);
        return true;
    }

    private static void startCutscene(ServerPlayer player, Mob npc, ServerLevel level) {
        try {
            // 冻结 NPC
            npc.setNoAi(true);
            npc.setTarget(null);
            npc.getNavigation().stop();
            npc.setDeltaMovement(Vec3.ZERO);

            current = new ActiveCutscene(player, npc, level);
            int cameraId = current.camera.spawn(level, player);

            NarrativePackets.INSTANCE.send(
                    PacketDistributor.PLAYER.with(() -> player),
                    new HydeCutsceneStartPacket(cameraId,
                            CutsceneConfig.HYDE_MUSIC_SUPPRESS_SECONDS.get(), player.getYRot(),
                            npc.getX(), npc.getY(), npc.getZ()));
            LOGGER.info("[hydecg] cutscene started: player={} npc={} at {}",
                    player.getName().getString(), npc.getId(), npc.blockPosition().toShortString());
        } catch (Throwable t) {
            LOGGER.warn("[hydecg] failed to start cutscene: {}", t.toString());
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
        cs.tick++;
        // v1.8.7：墙钟时间轴——服务端 tick 在手机端卡顿时严重滞后（实测 15s behind），
        // 所有节点晚触发；首个演出 tick 锚定墙钟、节点按真实秒触发（对齐客户端墙钟）。
        if (cs.startWallMs == 0L) {
            cs.startWallMs = System.currentTimeMillis();
        }
        double t = (System.currentTimeMillis() - cs.startWallMs) / 1000.0;

        // —— 异常中止检测 ——
        if (!cs.player.isAlive() || cs.player.hasDisconnected() || cs.player.serverLevel() != cs.level) {
            LOGGER.info("[hydecg] player lost/dead/left — aborting cutscene");
            abortCurrent();
            return;
        }
        if (t < HydeTimeline.RESTORE - 2.0
                && (!cs.npc.isAlive() || cs.npc.isRemoved() || cs.npc.level() != cs.level)) {
            LOGGER.info("[hydecg] npc lost — aborting cutscene");
            abortCurrent();
            return;
        }

        // —— 面向强制：海德面对玩家、玩家面对海德（正反打前提） ——
        if (cs.npc.isAlive() && t < HydeTimeline.RESTORE) {
            faceTowards(cs.npc, cs.player);
        }
        if (cs.player.isAlive() && t < HydeTimeline.RESTORE) {
            faceTowards(cs.player, cs.npc);
        }

        // —— 收尾：解冻 NPC + 可选奖励命令 + 写标记 ——
        if (!cs.restoreFired && t >= HydeTimeline.RESTORE) {
            cs.restoreFired = true;
            finishCutscene(cs, true);
        }
        // —— 安全超时 ——
        if (t > HydeTimeline.TOTAL + 10.0) {
            LOGGER.warn("[hydecg] timeline stalled — force finishing");
            finishCutscene(cs, true);
        }
    }

    // ==================== NPC 免伤（演出期间） ====================

    @SubscribeEvent
    public static void onLivingHurt(LivingHurtEvent event) {
        if (current != null && event.getEntity() == current.npc && !current.finished) {
            event.setCanceled(true);
        }
    }

    // ==================== 收尾 / 中止 ====================

    /**
     * 收尾：解冻 NPC + 回收相机 +（成功时）写标记 + 可选奖励命令。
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

        // 解冻还原海德（常驻 NPC，不移除）
        if (cs.npc.isAlive()) {
            cs.npc.setNoAi(false);
            cs.npc.setYRot(cs.npcSavedYaw);
            cs.npc.setXRot(cs.npcSavedPitch);
            cs.npc.setYHeadRot(cs.npcSavedYaw);
        }

        if (grantReward) {
            HydeCgState.get(cs.level.getServer()).markPlayed();
            LOGGER.info("[hydecg] cutscene completed by {}", cs.player.getName().getString());
        } else {
            LOGGER.info("[hydecg] cutscene aborted; npc unfrozen, nothing granted");
        }
        // 2.8.27：清理 BOSS 对话双向面向状态 + 通知客户端退出对话朝向模式
        BossDialogueFacing.end(cs.player);
        current = null;
    }

    /** 异常中止（玩家死亡/掉线）：通知客户端立即还原。 */
    private static void abortCurrent() {
        ActiveCutscene cs = current;
        if (cs == null) {
            return;
        }
        finishCutscene(cs, false);
        if (cs.player.connection != null) {
            NarrativePackets.INSTANCE.send(
                    PacketDistributor.PLAYER.with(() -> cs.player),
                    new HydeCutsceneAbortPacket());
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
        // v1.8.7：墙钟判定（handleSkipRequest 无 t 变量，直接按锚点换算真实秒）
        if (cs.startWallMs != 0L
                && (System.currentTimeMillis() - cs.startWallMs) / 1000.0 >= HydeTimeline.SKIP_LOCK) {
            return true; // 渐黑段内跳过失效
        }
        LOGGER.info("[hydecg] skip requested by {}", player.getName().getString());
        finishCutscene(cs, true);
        return true;
    }

    // ==================== 玩家死亡 / 掉线 ====================

    @SubscribeEvent
    public static void onPlayerDeath(LivingDeathEvent event) {
        if (current != null && event.getEntity() == current.player) {
            LOGGER.info("[hydecg] player died mid-cutscene — aborting");
            abortCurrent();
        }
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (current != null && event.getEntity() == current.player) {
            LOGGER.info("[hydecg] player logged out mid-cutscene — aborting");
            abortCurrent();
        }
    }

    // ==================== 工具 ====================

    /** 该实体是否为配置的海德 NPC（默认 arcanmira:serene_hyde）。 */
    private static boolean isHydeNpc(Entity entity) {
        ResourceLocation expected = ResourceLocation.tryParse(CutsceneConfig.HYDE_NPC_ID.get());
        return expected != null && ForgeRegistries.ENTITY_TYPES
                .getKey(entity.getType()).equals(expected);
    }

    /** 该玩家是否处于任意过场演出 / 运镜测试中（防冲突）。 */
    private static boolean isBusy(ServerPlayer player) {
        return QueenBeeCutsceneHandler.isRunningFor(player)
                || ForestCutsceneHandler.isRunningFor(player)
                || DoomStarCutsceneHandler.isRunningFor(player)
                || Plot2CutsceneHandler.isRunningFor(player)
                || Plot3CutsceneHandler.isRunningFor(player)
                || Plot4CutsceneHandler.isRunningFor(player)
                || RedKnightCutsceneHandler.isRunningFor(player)
                || sfmod.etbw2.narrative.server.PrologueCutsceneHandler.isRunningFor(player)
                || UnifiedCgHandler.isRunningFor(player)|| CutsceneTestManager.isActive(player);
    }

    /** 强制 from 面向 to（水平朝向 + 头部朝向 + 俯仰）。 */
    /**
     * 2.8.27：统一委托 {@link BossDialogueFacing}——0.55s smootherstep 平滑转向面对面，
     * 替代旧版瞬时 setYRot（BOSS 服务端权威 + 玩家侧包驱动客户端本地平滑）。
     */
    private static void faceTowards(Entity from, Entity to) {
        BossDialogueFacing.faceTowards(from, to);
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
