package sfmod.etbw2.narrative.server;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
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
import sfmod.etbw2.narrative.cutscene.RedKnightTimeline;
import sfmod.etbw2.narrative.network.NarrativePackets;
import sfmod.etbw2.narrative.network.RedKnightCutsceneAbortPacket;
import sfmod.etbw2.narrative.network.RedKnightCutsceneStartPacket;

import javax.annotation.Nullable;

/**
 * 血红骑士真身（redknightcg）服务端处理器——「独立 NPC」方案：
 *
 * <ol>
 *   <li><b>召唤真身 NPC</b>：玩家击杀 {@code shadowlands:the_red_knight}（假身）后，在原地
 *       生成一只<b>直接复用同类型模型、但没有 AI</b> 的真身 NPC（{@code setNoAi(true)} +
 *       {@code setPersistenceRequired()} + 不可攻击），「假身与真身不同框」；记录其 UUID
 *       与维度到 {@link RedKnightTruthCgState}。</li>
 *   <li><b>右键触发对话 CG</b>：玩家右键真身 NPC 触发 redknightcg（每存档一次）。</li>
 *   <li><b>剧情结束移除 NPC</b>：CG 收尾（{@code RedKnightTimeline.RESTORE}）时
 *       {@code discard()} 移除真身 NPC 并写入每存档标记；此后不再生成
 *       （剧情已完）。演出中途异常中止则 NPC 保留在场，可再次右键重试。</li>
 * </ol>
 *
 * <p><b>软依赖</b>：shadowlands 缺失时整段休眠，不生成、不触发、不崩溃。</p>
 */
@Mod.EventBusSubscriber(modid = Etbw2Narrative.MOD_ID)
public final class RedKnightCutsceneHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    /** 真身 NPC 实体标记（forge entity tag，用于识别「这是真身 NPC」）。 */
    public static final String TRUTH_NPC_TAG = "etbw2_redknight_truth";

    /** 右键冷却（毫秒），防主手连点重复触发。 */
    private static final long INTERACT_COOLDOWN_MS = 2000;

    @Nullable
    private static volatile long lastAttemptMs;

    @Nullable
    private static ActiveCutscene current;

    /** 一次进行中的演出（同一时刻最多一场，全存档共用）。 */
    private static final class ActiveCutscene {
        final ServerPlayer player;
        final Entity npc;
        final ServerLevel level;
        final CutsceneCameraRig camera = new CutsceneCameraRig();
        int tick;
        /** v1.8.7：演出墙钟锚点（开播时刻）——节点按真实秒触发，服务端 tick 卡顿不再拖慢节点。 */
        long startWallMs;
        /** v1.8.7：RESTORE 收尾节点一次性门（墙钟下不再用 tick 精确相等）。 */
        boolean restoreFired;
        boolean finished;
        /** 2.2.7 安全点保护：玩家与真身 NPC 周边 3×3 强制加载，finish/abort 才释放。 */
        final java.util.Set<net.minecraft.world.level.ChunkPos> guardedChunks = new java.util.HashSet<>();

        ActiveCutscene(ServerPlayer player, Entity npc, ServerLevel level) {
            this.player = player;
            this.npc = npc;
            this.level = level;
            CutsceneChunkGuard.forceAround(level, player.position(), 1, this.guardedChunks);
            CutsceneChunkGuard.forceAround(level, npc.position(), 1, this.guardedChunks);
        }
    }

    private RedKnightCutsceneHandler() {
    }

    // ==================== ① 击杀假身 → 原地生成真身 NPC ====================

    @SubscribeEvent
    public static void onLivingDeath(LivingDeathEvent event) {
        if (event.getEntity().level().isClientSide()) {
            return;
        }
        LivingEntity dead = event.getEntity();
        if (!isFakeKnight(dead)) {
            return;
        }
        MinecraftServer server = dead.level().getServer();
        if (server == null) {
            return;
        }
        // 剧情已完整播过 → 真身故事已完，不再生成
        RedKnightTruthCgState state = RedKnightTruthCgState.get(server);
        if (state.isPlayed()) {
            return;
        }
        // 真身 NPC 已在场（存档记录仍在）→ 不重复生成
        if (findNpc(server, state) != null) {
            return;
        }
        // 仅玩家击杀触发
        if (!(event.getSource().getEntity() instanceof ServerPlayer)) {
            return;
        }
        if (!CutsceneConfig.REDKNIGHT_CG_ENABLED.get() || !ModDeps.isShadowlandsLoaded()) {
            return;
        }
        if (!(dead.level() instanceof ServerLevel level)) {
            return;
        }
        // 原地生成复用模型、无 AI 的真身 NPC
        try {
            EntityType<?> type = dead.getType();
            Entity npc = type.create(level);
            if (npc == null) {
                return;
            }
            npc.moveTo(dead.getX(), dead.getY(), dead.getZ(), dead.getYRot(), dead.getXRot());
            if (npc instanceof Mob spawnMob) {
                spawnMob.setNoAi(true);
                spawnMob.setPersistenceRequired();
                spawnMob.setTarget(null);
            }
            npc.addTag(TRUTH_NPC_TAG);
            if (!level.addFreshEntity(npc)) {
                return;
            }
            state.setNpc(npc.getUUID(), level.dimension().location());
            LOGGER.info("[redknightcg] truth NPC spawned at {} (dim={}, uuid={})",
                    npc.blockPosition().toShortString(), level.dimension().location(), npc.getUUID());
        } catch (Throwable t) {
            LOGGER.warn("[redknightcg] failed to spawn truth NPC: {}", t.toString());
        }
    }

    // ==================== ② 右键真身 NPC → 触发对话 CG ====================

    @SubscribeEvent
    public static void onInteract(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (event.getHand() != InteractionHand.MAIN_HAND) {
            return;
        }
        Entity target = event.getTarget();
        if (target == null || !target.isAlive() || !target.getTags().contains(TRUTH_NPC_TAG)) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastAttemptMs < INTERACT_COOLDOWN_MS) {
            return;
        }
        lastAttemptMs = now;
        if (tryStart(player, player.serverLevel(), target)) {
            LOGGER.info("[redknightcg] triggered by right-click (player={}, npc={})",
                    player.getName().getString(), target.getId());
        }
    }

    /**
     * 尝试为玩家开始 redknightcg（右键触发；亦可被 KubeJS / 未来触发器复用）。
     *
     * @return true = 已开始
     */
    public static boolean tryStart(ServerPlayer player, ServerLevel level, Entity npc) {
        if (!CutsceneConfig.REDKNIGHT_CG_ENABLED.get() || !ModDeps.isShadowlandsLoaded()) {
            return false;
        }
        MinecraftServer server = level.getServer();
        if (server == null || RedKnightTruthCgState.get(server).isPlayed()) {
            return false;
        }
        if (current != null || isBusy(player)) {
            return false;
        }
        startCutscene(player, npc, level);
        return true;
    }

    private static void startCutscene(ServerPlayer player, Entity npc, ServerLevel level) {
        try {
            // 冻结（生成时已 NoAi，此处兜底）
            if (npc instanceof Mob npcMob) {
                npcMob.setNoAi(true);
                npcMob.getNavigation().stop();
            }
            npc.setDeltaMovement(Vec3.ZERO);

            current = new ActiveCutscene(player, npc, level);
            int cameraId = current.camera.spawn(level, player);

            NarrativePackets.INSTANCE.send(
                    PacketDistributor.PLAYER.with(() -> player),
                    new RedKnightCutsceneStartPacket(cameraId,
                            CutsceneConfig.REDKNIGHT_MUSIC_SUPPRESS_SECONDS.get(), player.getYRot(),
                            npc.getX(), npc.getY(), npc.getZ()));
            LOGGER.info("[redknightcg] cutscene started: player={} npc={} at {}",
                    player.getName().getString(), npc.getId(), npc.blockPosition().toShortString());
        } catch (Throwable t) {
            LOGGER.warn("[redknightcg] failed to start cutscene: {}", t.toString());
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
            LOGGER.info("[redknightcg] player lost/dead/left — aborting cutscene");
            abortCurrent();
            return;
        }
        if (t < RedKnightTimeline.RESTORE - 2.0
                && (!cs.npc.isAlive() || cs.npc.isRemoved() || cs.npc.level() != cs.level)) {
            LOGGER.info("[redknightcg] npc lost — aborting cutscene");
            abortCurrent();
            return;
        }

        // —— 面向强制：真身面对玩家、玩家面对真身（正反打前提） ——
        if (cs.npc.isAlive() && t < RedKnightTimeline.RESTORE) {
            faceTowards(cs.npc, cs.player);
        }
        if (cs.player.isAlive() && t < RedKnightTimeline.RESTORE) {
            faceTowards(cs.player, cs.npc);
        }

        // —— 收尾：移除真身 NPC + 写标记 ——
        if (!cs.restoreFired && t >= RedKnightTimeline.RESTORE) {
            cs.restoreFired = true;
            finishCutscene(cs, true);
        }
        // —— 安全超时 ——
        if (t > RedKnightTimeline.TOTAL + 10.0) {
            LOGGER.warn("[redknightcg] timeline stalled — force finishing");
            finishCutscene(cs, true);
        }
    }

    // ==================== 真身 NPC 不可攻击 ====================

    @SubscribeEvent
    public static void onLivingHurt(LivingHurtEvent event) {
        // 演出中的真身 NPC 免伤；非演出期的真身 NPC 同样不可攻击（关仇恨 / 不可伤害口径）
        if (event.getEntity().getTags().contains(TRUTH_NPC_TAG)) {
            event.setCanceled(true);
        }
    }

    // ==================== 收尾 / 中止 ====================

    /**
     * 收尾：回收相机 +（成功时）<b>移除真身 NPC</b> + 写标记。
     *
     * @param grantReward true = 正常完成或跳过（移除 NPC、写标记）；false = 异常中止（NPC 保留，可重试）
     */
    private static void finishCutscene(ActiveCutscene cs, boolean grantReward) {
        if (cs.finished) {
            return;
        }
        cs.finished = true;
        cs.camera.discard();
        CutsceneChunkGuard.release(cs.level, cs.guardedChunks);

        MinecraftServer server = cs.level.getServer();
        RedKnightTruthCgState state = RedKnightTruthCgState.get(server);

        if (grantReward) {
            // 剧情结束 → 移除真身 NPC
            if (cs.npc.isAlive()) {
                cs.npc.discard();
                LOGGER.info("[redknightcg] truth NPC removed at cutscene end");
            }
            state.markPlayed();
            state.clearNpc();
            LOGGER.info("[redknightcg] cutscene completed by {}", cs.player.getName().getString());
        } else {
            // 异常中止：NPC 保留在场，可再次右键重试
            LOGGER.info("[redknightcg] cutscene aborted; truth NPC kept in place");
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
                    new RedKnightCutsceneAbortPacket());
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
                && (System.currentTimeMillis() - cs.startWallMs) / 1000.0 >= RedKnightTimeline.SKIP_LOCK) {
            return true; // 渐黑段内跳过失效
        }
        LOGGER.info("[redknightcg] skip requested by {}", player.getName().getString());
        finishCutscene(cs, true);
        return true;
    }

    // ==================== 玩家死亡 / 掉线 ====================

    @SubscribeEvent
    public static void onPlayerDeath(LivingDeathEvent event) {
        if (current != null && event.getEntity() == current.player) {
            LOGGER.info("[redknightcg] player died mid-cutscene — aborting");
            abortCurrent();
        }
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (current != null && event.getEntity() == current.player) {
            LOGGER.info("[redknightcg] player logged out mid-cutscene — aborting");
            abortCurrent();
        }
    }

    // ==================== 工具 ====================

    /** 该实体是否为配置的血红骑士（假身）（默认 shadowlands:the_red_knight）。 */
    private static boolean isFakeKnight(LivingEntity entity) {
        ResourceLocation expected = ResourceLocation.tryParse(CutsceneConfig.REDKNIGHT_BOSS_ID.get());
        return expected != null && ForgeRegistries.ENTITY_TYPES
                .getKey(entity.getType()).equals(expected);
    }

    /** 从存档记录中查找在场的真身 NPC（UUID + 维度；找不到/已失效返回 null）。 */
    @Nullable
    public static Entity findNpc(MinecraftServer server, RedKnightTruthCgState state) {
        if (state.getNpcUuid() == null || state.getNpcDimension() == null) {
            return null;
        }
        ServerLevel level = server.getLevel(net.minecraft.resources.ResourceKey.create(
                net.minecraft.core.registries.Registries.DIMENSION, state.getNpcDimension()));
        if (level == null) {
            return null;
        }
        Entity e = level.getEntity(state.getNpcUuid());
        return (e != null && e.isAlive() && e.getTags().contains(TRUTH_NPC_TAG)) ? e : null;
    }

    /** 移除在场真身 NPC（{@code /etbw2 reset_cg redknightcg} 用）。 */
    public static void removeExistingNpc(MinecraftServer server) {
        RedKnightTruthCgState state = RedKnightTruthCgState.get(server);
        Entity npc = findNpc(server, state);
        if (npc != null) {
            npc.discard();
            LOGGER.info("[redknightcg] truth NPC removed by reset");
        }
        state.clearNpc();
    }

    /** 该玩家是否处于任意过场演出 / 运镜测试中（防冲突）。 */
    private static boolean isBusy(ServerPlayer player) {
        return QueenBeeCutsceneHandler.isRunningFor(player)
                || ForestCutsceneHandler.isRunningFor(player)
                || DoomStarCutsceneHandler.isRunningFor(player)
                || Plot2CutsceneHandler.isRunningFor(player)
                || Plot3CutsceneHandler.isRunningFor(player)
                || Plot4CutsceneHandler.isRunningFor(player)
                || HydeCutsceneHandler.isRunningFor(player)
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
