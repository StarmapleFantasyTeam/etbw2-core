package sfmod.etbw2.narrative.server;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.cutscene.CutsceneConfig;
import sfmod.etbw2.narrative.cutscene.ForestTimeline;
import sfmod.etbw2.narrative.network.ForestCutsceneAbortPacket;
import sfmod.etbw2.narrative.network.ForestCutsceneStartPacket;
import sfmod.etbw2.narrative.network.NarrativePackets;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * forestcg 服务端剧情处理器：存档首次进入 {@code shadowlands:shadow_forest} 维度时
 * 触发「暗影森林初见」过场演出。
 *
 * <p><b>触发</b>：{@code PlayerChangedDimensionEvent}（穿越传送门 / 跨维度传送）或
 * 首次登入时已身处该维度（延迟 3 秒等客户端加载完毕）。每存档只播一次
 * （{@link ForestCgState}）。</p>
 *
 * <p><b>演出内容</b>（由客户端 {@code ForestCutsceneClient} 驱动，服务端按同一时间轴
 * 等待收尾）：玩家沿入场朝向自动向前走 8 格 → 43 秒小幅度第三人称运镜（v1.8.6c 前移收尾，
 * 全片约在主题曲结束 49.4s 时收束）→ 主题曲《暗影笼罩》+ 竖排歌词 + 五句玩家台词 →
 * 章节标题卡 → 47.6s 收尾。</p>
 *
 * <p><b>服务端职责</b>：生成相机盔甲架锚点、发送起始包、按时间轴收尾（写存档标记 +
 * 回收盔甲架）、异常中止（玩家死亡 / 掉线 / 离开维度时通知客户端还原）、
 * 跳过请求（长按空格 5 秒，渐黑后失效）。「前行 8 格」由客户端驱动
 * （{@code MoverType.SELF} 自带碰撞，不穿墙），服务端不干涉移动。</p>
 */
@Mod.EventBusSubscriber(modid = Etbw2Narrative.MOD_ID)
public final class ForestCutsceneHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    /** 登入触发延迟（tick）：等客户端世界加载完毕再开始演出。 */
    private static final int LOGIN_DELAY_TICKS = 60;

    @Nullable
    private static ActiveForest current;

    /** 登入待触发队列：玩家 UUID → 剩余延迟 tick。 */
    private static final Map<UUID, Integer> PENDING_LOGIN = new HashMap<>();

    /** 一次进行中的演出（同一时刻最多一场，全存档共用）。 */
    private static final class ActiveForest {
        final ServerPlayer player;
        final ServerLevel level;
        /** 入场朝向（度，锁定为整场运镜的前向基准）。 */
        final float entryYaw;
        final CutsceneCameraRig camera = new CutsceneCameraRig();
        int tick;
        /** v1.8.7：演出墙钟锚点（开播时刻）——节点按真实秒触发，服务端 tick 卡顿不再拖慢节点。 */
        long startWallMs;
        boolean finished;
        /** 2.2.7 安全点保护：核心场景（触发点周边 3×3）强制加载，finish/abort 才释放。 */
        final java.util.Set<net.minecraft.world.level.ChunkPos> guardedChunks = new java.util.HashSet<>();

        ActiveForest(ServerPlayer player, ServerLevel level, float entryYaw) {
            this.player = player;
            this.level = level;
            this.entryYaw = entryYaw;
            CutsceneChunkGuard.forceAround(level, player.position(), 1, this.guardedChunks);
        }
    }

    private ForestCutsceneHandler() {
    }

    // ==================== 触发：维度切换 ====================

    /** 由 plot1cg 跨维度召唤段临时设置：其传送玩家进 shadow_forest 是剧情演出，不得触发 forestcg。 */
    private static final java.util.Set<java.util.UUID> SUPPRESSED = java.util.Collections.newSetFromMap(
            new java.util.concurrent.ConcurrentHashMap<java.util.UUID, Boolean>());

    /** plot1cg 传送前登记：该玩家本次进入 shadow_forest 不触发 forestcg（一次性）。 */
    public static void suppressNextEntry(java.util.UUID playerUuid) {
        SUPPRESSED.add(playerUuid);
    }

    @SubscribeEvent
    public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity().level().isClientSide()) {
            return;
        }
        if (!CutsceneConfig.FOREST_CG_ENABLED.get()) {
            return;
        }
        if (!isTargetDimension(event.getTo().location())) {
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        // 2.2.8：plot1cg 巨魔段剧情传送进 shadow_forest——不得被 forestcg 抢占（一次性消费）。
        if (SUPPRESSED.remove(player.getUUID())) {
            LOGGER.info("[forestcg] suppressed entry for {} (plot1cg troll cross-dimension)", player.getName().getString());
            return;
        }
        if (current != null || isPlayed(player)) {
            return;
        }
        start(player, player.serverLevel());
    }

    // ==================== 触发：登入时已身处目标维度 ====================

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!CutsceneConfig.FOREST_CG_ENABLED.get()) {
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (player.level().isClientSide() || current != null || isPlayed(player)) {
            return;
        }
        if (!isTargetDimension(player.serverLevel().dimension().location())) {
            return;
        }
        // 延迟数 tick：等客户端世界加载完毕，避免演出抢在 terrain streaming 之前
        PENDING_LOGIN.put(player.getUUID(), LOGIN_DELAY_TICKS);
        LOGGER.info("[forestcg] first login inside {} — queuing cutscene", player.serverLevel().dimension().location());
    }

    // ==================== 开始 ====================

    private static void start(ServerPlayer player, ServerLevel level) {
        try {
            float entryYaw = player.getYRot();
            ActiveForest cs = new ActiveForest(player, level, entryYaw);
            current = cs;

            // 服务端相机装置（隐形盔甲架）：客户端 setCameraEntity 跟随 + 逐帧机位覆盖
            int cameraId = cs.camera.spawn(level, player);

            NarrativePackets.INSTANCE.send(
                    PacketDistributor.PLAYER.with(() -> player),
                    new ForestCutsceneStartPacket(cameraId,
                            CutsceneConfig.FOREST_MUSIC_SUPPRESS_SECONDS.get(), entryYaw));

            LOGGER.info("[forestcg] cutscene started: player={} at {} (yaw={})",
                    player.getName().getString(), player.blockPosition().toShortString(), entryYaw);
        } catch (Throwable t) {
            LOGGER.warn("[forestcg] failed to start cutscene: {}", t.toString());
            abortCurrent();
        }
    }

    // ==================== 服务端状态机 ====================

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        MinecraftServer server = event.getServer();

        // —— 登入待触发队列 ——
        if (!PENDING_LOGIN.isEmpty()) {
            PENDING_LOGIN.entrySet().removeIf(entry -> {
                ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
                if (player == null) {
                    return true; // 已离开
                }
                int left = entry.getValue() - 1;
                if (left > 0) {
                    entry.setValue(left);
                    return false;
                }
                if (current == null && !isPlayed(player) && player.isAlive()
                        && isTargetDimension(player.serverLevel().dimension().location())) {
                    start(player, player.serverLevel());
                }
                return true;
            });
        }

        if (current == null) {
            return;
        }
        ActiveForest cs = current;
        cs.tick++;
        // v1.8.7：墙钟时间轴——服务端 tick 在手机端卡顿时严重滞后（实测 15s behind），
        // 所有节点晚触发；首个演出 tick 锚定墙钟、节点按真实秒触发（对齐客户端墙钟）。
        if (cs.startWallMs == 0L) {
            cs.startWallMs = System.currentTimeMillis();
        }
        double t = (System.currentTimeMillis() - cs.startWallMs) / 1000.0;

        // —— 异常中止检测 ——
        if (!cs.player.isAlive() || cs.player.hasDisconnected() || cs.player.serverLevel() != cs.level) {
            LOGGER.info("[forestcg] player lost/dead/left — aborting cutscene");
            abortCurrent();
            return;
        }

        // —— 演出期间免疫摔落（前行段可能从高处落地）——
        if (cs.player.fallDistance > 0.0F) {
            cs.player.fallDistance = 0.0F;
        }

        // —— 收尾（写存档标记 + 回收相机）——
        if (t >= ForestTimeline.RESTORE) {
            finishCutscene(cs, true);
            return;
        }
        // —— 安全超时（客户端异常未走完时间轴时强制收尾）——
        if (t > ForestTimeline.TOTAL + 10.0) {
            LOGGER.warn("[forestcg] timeline stalled — force finishing");
            finishCutscene(cs, true);
        }
    }

    // ==================== 收尾 / 中止 ====================

    /**
     * 收尾：回收相机盔甲架 +（成功时）写每存档标记。
     *
     * @param grantReward true = 正常完成或跳过（写标记）；false = 异常中止（不写标记）
     */
    private static void finishCutscene(ActiveForest cs, boolean grantReward) {
        if (cs.finished) {
            return;
        }
        cs.finished = true;
        cs.camera.discard();
        CutsceneChunkGuard.release(cs.level, cs.guardedChunks);
        if (grantReward) {
            ForestCgState.get(cs.level.getServer()).markPlayed();
            LOGGER.info("[forestcg] cutscene completed by {}", cs.player.getName().getString());
        } else {
            LOGGER.info("[forestcg] cutscene aborted; flag not written");
        }
        current = null;
    }

    /** 异常中止（玩家死亡/掉线/离开维度）：通知客户端立即还原。 */
    private static void abortCurrent() {
        ActiveForest cs = current;
        if (cs == null) {
            return;
        }
        finishCutscene(cs, false);
        if (cs.player.connection != null) {
            NarrativePackets.INSTANCE.send(
                    PacketDistributor.PLAYER.with(() -> cs.player),
                    new ForestCutsceneAbortPacket());
        }
    }

    // ==================== 跳过（C→S） ====================

    /**
     * 客户端长按空格 5 秒触发；渐黑开始后（{@code SKIP_LOCK}）跳过失效。
     *
     * @return true = 请求已被本处理器消费（无论是否接受跳过）
     */
    public static boolean handleSkipRequest(ServerPlayer player) {
        ActiveForest cs = current;
        if (cs == null || cs.player != player) {
            return false;
        }
        if (cs.finished) {
            return true;
        }
        // v1.8.7：墙钟判定（handleSkipRequest 无 t 变量，直接按锚点换算真实秒）
        if (cs.startWallMs != 0L
                && (System.currentTimeMillis() - cs.startWallMs) / 1000.0 >= ForestTimeline.SKIP_LOCK) {
            return true; // 标题框架内跳过失效
        }
        LOGGER.info("[forestcg] skip requested by {}", player.getName().getString());
        finishCutscene(cs, true);   // 客户端本地瞬黑直切全黑段，双端在渐黑中汇合
        return true;
    }

    // ==================== 查询 ====================

    /** 该玩家是否是当前森林 CG 的演出者（指令防冲突用）。 */
    public static boolean isRunningFor(ServerPlayer player) {
        return current != null && current.player == player && !current.finished;
    }

    /** 仅供调试 / 命令守卫：当前是否有进行中的森林 CG。 */
    public static boolean isRunning() {
        return current != null;
    }

    private static boolean isPlayed(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        return server != null && ForestCgState.get(server).isPlayed();
    }

    private static boolean isTargetDimension(ResourceLocation dimension) {
        ResourceLocation target = ResourceLocation.tryParse(CutsceneConfig.FOREST_DIMENSION_ID.get());
        return target != null && target.equals(dimension);
    }
}
