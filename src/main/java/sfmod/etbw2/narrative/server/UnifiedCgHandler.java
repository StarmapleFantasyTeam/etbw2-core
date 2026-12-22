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
import sfmod.etbw2.narrative.cutscene.DimCgSpecs;
import sfmod.etbw2.narrative.cutscene.EnderGuardTimeline;
import sfmod.etbw2.narrative.cutscene.Plot5Timeline;
import sfmod.etbw2.narrative.network.DimCgAbortPacket;
import sfmod.etbw2.narrative.network.DimCgStartPacket;
import sfmod.etbw2.narrative.network.EnderGuardAbortPacket;
import sfmod.etbw2.narrative.network.EnderGuardStartPacket;
import sfmod.etbw2.narrative.network.NarrativePackets;
import sfmod.etbw2.narrative.network.Plot5AbortPacket;
import sfmod.etbw2.narrative.network.Plot5StartPacket;

import javax.annotation.Nullable;

/**
 * 统一剧情 CG 服务端状态机（UnifiedCgHandler）：维度首入 CG（{@code endcg} / {@code glowshroomcg} /
 * {@code sculkcg} / {@code arcanmiracg}）、末影收尾（{@code ender_guarder_spawn}）、
 * plot5cg（{@code plot5cg}）。
 *
 * <p>四类触发共用同一会话结构（同一时刻最多一场，全存档共用）：</p>
 * <ul>
 *   <li><b>维度首入</b>：{@link PlayerEvent.PlayerChangedDimensionEvent} 目标维度匹配
 *       （{@link DimCgSpecs#dimensionOf}），每存档一次（{@link DimCgState}）；</li>
 *   <li><b>末影收尾</b>：{@code cataclysm:ender_guardian} 在末地出生（HIGHEST 优先级，
 *       抢在 boss_dialogs 的入场台词事件处理器之前把闸口立起来——CG 期间出场台词被
 *       {@code BossDialogEventHandlerMixin} 在源头取消，CG 渐黑段由客户端回放补上）；</li>
 *   <li><b>plot5cg</b>：悼亡者（{@code defiledlands:the_mourner}）死亡。</li>
 * </ul>
 *
 * <p>演出期间玩家钉在触发点（{@link CutscenePlayerPin}），周边 3×3 强制加载；
 * 揭幕节点写标记 + 回收相机。玩家死亡 / 掉线 / 离开维度异常中止、不写标记。</p>
 */
@Mod.EventBusSubscriber(modid = Etbw2Narrative.MOD_ID)
public final class UnifiedCgHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    /** 末影守卫实体注册名。 */
    public static final String ENDER_GUARDIAN_ID = "cataclysm:ender_guardian";
    /** 悼亡者实体注册名。 */
    public static final String MOURNER_ID = "defiledlands:the_mourner";

    /** 触发类别。 */
    private enum Kind { DIM, ENDER_GUARD, PLOT5 }

    @Nullable
    private static ActiveCutscene current;

    /** 一次进行中的演出。 */
    private static final class ActiveCutscene {
        final Kind kind;
        final String cgId;
        final ServerPlayer player;
        final ServerLevel level;
        final Vec3 anchor;
        final CutsceneCameraRig camera = new CutsceneCameraRig();
        long startWallMs;
        boolean finishFired;
        boolean finished;
        final double restoreAt;
        final double total;
        final double skipLock;
        final java.util.Set<net.minecraft.world.level.ChunkPos> guardedChunks = new java.util.HashSet<>();

        ActiveCutscene(Kind kind, String cgId, ServerPlayer player, ServerLevel level,
                       double restoreAt, double total, double skipLock) {
            this.kind = kind;
            this.cgId = cgId;
            this.player = player;
            this.level = level;
            this.anchor = player.position();
            this.restoreAt = restoreAt;
            this.total = total;
            this.skipLock = skipLock;
            CutsceneChunkGuard.forceAround(level, this.anchor, 1, this.guardedChunks);
        }
    }

    private UnifiedCgHandler() {
    }

    // ==================== 触发 1：维度首入 ====================

    @SubscribeEvent
    public static void onDimensionChanged(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (current != null || event.getTo() == null) {
            return;
        }
        String to = event.getTo().location().toString();
        for (String cgId : DimCgSpecs.IDS) {
            if (DimCgSpecs.dimensionOf(cgId).equals(to)) {
                tryStart(Kind.DIM, cgId, player);
                return;
            }
        }
    }

    // ==================== 触发 2：末影守卫出生（末影收尾） ====================

    /**
     * 守卫在末地出生即开演。<b>HIGHEST 优先级</b>：抢在 boss_dialogs 的入场台词
     * 处理器（NORMAL）之前把 {@link NarrativeCinematicGate} 立起来，使
     * {@code BossDialogEventHandlerMixin} 能在源头取消 entrance.0（避免与 CG 同位重叠）；
     * 台词由客户端在 CG 渐黑段回放补上。
     */
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.HIGHEST)
    public static void onEntityJoin(net.minecraftforge.event.entity.EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || event.getLevel() == null || current != null) {
            return;
        }
        if (event.getEntity() instanceof ServerPlayer) {
            return;
        }
        net.minecraft.resources.ResourceLocation id = net.minecraft.world.entity.EntityType
                .getKey(event.getEntity().getType());
        if (id == null || !ENDER_GUARDIAN_ID.equals(id.toString())) {
            return;
        }
        if (!"minecraft:the_end".equals(event.getLevel().dimension().location().toString())) {
            return;
        }
        // 找 100 格内最近的玩家作为主角（守卫通常紧邻召唤者出生）
        ServerLevel level = (ServerLevel) event.getLevel();
        ServerPlayer player = level.getNearestPlayer(event.getEntity().getX(),
                event.getEntity().getY(), event.getEntity().getZ(), 100.0, false) instanceof ServerPlayer sp
                ? sp : null;
        if (player != null) {
            tryStart(Kind.ENDER_GUARD, EnderGuardTimeline.CG_ID, player);
        }
    }

    // ==================== 触发 3：悼亡者死亡（plot5cg） ====================

    @SubscribeEvent
    public static void onLivingDeath(net.minecraftforge.event.entity.living.LivingDeathEvent event) {
        if (event.getEntity().level().isClientSide() || current != null) {
            return;
        }
        String id = net.minecraft.world.entity.EntityType
                .getKey(event.getEntity().getType()).toString();
        if (!MOURNER_ID.equals(id)) {
            return;
        }
        if (!(event.getSource().getEntity() instanceof ServerPlayer player)) {
            return;
        }
        tryStart(Kind.PLOT5, Plot5Timeline.CG_ID, player);
    }

    // ==================== 触发 4：奥术之眼（轻演出短特写，非锁定会话） ====================

    /**
     * {@code opening_ender_portal} 轻演出化（2026-12-11 定案）：奥术之眼
     * （{@code etbw2:arcane_eye}）激活末地传送门的动作直接触发秒级短特写——
     * 仅隐藏 HUD + FOV 缓推，无宽幕、无锁定、不建会话。主世界使用时触发。
     */
    @SubscribeEvent
    public static void onRightClickItem(net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickItem event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        net.minecraft.resources.ResourceLocation itemId = net.minecraft.core.registries.BuiltInRegistries.ITEM
                .getKey(event.getItemStack().getItem());
        if (!"etbw2:arcane_eye".equals(itemId.toString())) {
            return;
        }
        if (!"minecraft:overworld".equals(player.serverLevel().dimension().location().toString())) {
            return;
        }
        NarrativePackets.INSTANCE.send(PacketDistributor.PLAYER.with(() -> player),
                new sfmod.etbw2.narrative.network.PortalFlashPacket(false));
    }

    // ==================== 开始 ====================

    private static void tryStart(Kind kind, String cgId, ServerPlayer player) {
        if (!player.isAlive() || player.getServer() == null) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (DimCgState.get(server).isPlayed(cgId)) {
            return; // 每存档只播一次
        }
        // 防冲突：其它过场 / 运镜测试进行中时不触发
        if (isBusy(player)) {
            return;
        }
        double restoreAt;
        double total;
        double skipLock;
        switch (kind) {
            case ENDER_GUARD -> {
                restoreAt = EnderGuardTimeline.RESTORE;
                total = EnderGuardTimeline.TOTAL;
                skipLock = EnderGuardTimeline.SKIP_LOCK;
            }
            case PLOT5 -> {
                restoreAt = Plot5Timeline.RESTORE;
                total = Plot5Timeline.TOTAL;
                skipLock = Plot5Timeline.SKIP_LOCK;
            }
            default -> {
                DimCgSpecs.Spec spec = DimCgSpecs.specOf(cgId);
                if (spec == null) {
                    return;
                }
                restoreAt = spec.restore();
                total = spec.end();
                skipLock = spec.fadeStart();
            }
        }
        try {
            current = new ActiveCutscene(kind, cgId, player, player.serverLevel(), restoreAt, total, skipLock);
            int cameraId = current.camera.spawn(player.serverLevel(), player);
            float yaw = player.getYRot();
            NarrativePackets.INSTANCE.send(PacketDistributor.PLAYER.with(() -> player),
                    switch (kind) {
                        case ENDER_GUARD -> new EnderGuardStartPacket(cameraId, yaw);
                        case PLOT5 -> new Plot5StartPacket(cameraId, yaw);
                        default -> new DimCgStartPacket(cgId, cameraId, yaw);
                    });
            LOGGER.info("[{}] cutscene started: player={} at {} in {}",
                    cgId, player.getName().getString(), player.blockPosition().toShortString(),
                    player.serverLevel().dimension().location());
        } catch (Throwable t) {
            LOGGER.warn("[{}] failed to start cutscene: {}", cgId, t.toString());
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

        if (!cs.player.isAlive() || cs.player.hasDisconnected() || cs.player.serverLevel() != cs.level) {
            LOGGER.info("[{}] player lost/dead/left — aborting cutscene", cs.cgId);
            abortCurrent();
            return;
        }

        CutscenePlayerPin.pin(cs.player, cs.anchor);

        if (!cs.finishFired && t >= cs.restoreAt) {
            cs.finishFired = true;
            finishCutscene(cs, true);
            return;
        }
        if (!cs.finished && t > cs.total + 10.0) {
            LOGGER.warn("[{}] timeline stalled — force finishing", cs.cgId);
            finishCutscene(cs, true);
        }
    }

    // ==================== 收尾 / 中止 ====================

    private static void finishCutscene(ActiveCutscene cs, boolean grantReward) {
        if (cs.finished) {
            return;
        }
        cs.finished = true;
        cs.camera.discard();
        CutsceneChunkGuard.release(cs.level, cs.guardedChunks);
        if (grantReward) {
            DimCgState.get(cs.level.getServer()).markPlayed(cs.cgId);
            LOGGER.info("[{}] cutscene completed by {}", cs.cgId, cs.player.getName().getString());
        } else {
            LOGGER.info("[{}] cutscene aborted; nothing granted, re-triggerable", cs.cgId);
        }
        current = null;
    }

    private static void abortCurrent() {
        ActiveCutscene cs = current;
        if (cs == null) {
            return;
        }
        finishCutscene(cs, false);
        if (cs.player.connection != null) {
            NarrativePackets.INSTANCE.send(PacketDistributor.PLAYER.with(() -> cs.player),
                    switch (cs.kind) {
                        case ENDER_GUARD -> new EnderGuardAbortPacket();
                        case PLOT5 -> new Plot5AbortPacket();
                        default -> new DimCgAbortPacket();
                    });
        }
    }

    // ==================== 跳过（C→S） ====================

    /** @return true = 请求已被本处理器消费（无论是否接受跳过）。 */
    public static boolean handleSkipRequest(ServerPlayer player) {
        ActiveCutscene cs = current;
        if (cs == null || cs.player != player) {
            return false;
        }
        if (cs.finished) {
            return true;
        }
        if (cs.startWallMs != 0L
                && (System.currentTimeMillis() - cs.startWallMs) / 1000.0 >= cs.skipLock) {
            return true; // 渐黑段内跳过失效
        }
        LOGGER.info("[{}] skip requested by {}", cs.cgId, player.getName().getString());
        finishCutscene(cs, true);
        return true;
    }

    // ==================== 玩家死亡 / 掉线 ====================

    @SubscribeEvent
    public static void onPlayerDeath(LivingDeathEvent event) {
        if (current != null && event.getEntity() == current.player) {
            LOGGER.info("[{}] player died mid-cutscene — aborting", current.cgId);
            abortCurrent();
        }
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (current != null && event.getEntity() == current.player) {
            LOGGER.info("[{}] player logged out mid-cutscene — aborting", current.cgId);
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
                || PrologueCutsceneHandler.isRunningFor(player)
                || CutsceneTestManager.isActive(player);
    }

    /** 仅供调试 / 全局闸口。 */
    public static boolean isRunning() {
        return current != null;
    }

    /** 该玩家是否是当前演出的主角。 */
    public static boolean isRunningFor(ServerPlayer player) {
        return current != null && current.player == player && !current.finished;
    }
}
