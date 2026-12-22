package sfmod.etbw2.narrative.server;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.cutscene.CutsceneConfig;
import sfmod.etbw2.narrative.cutscene.DoomStarTimeline;
import sfmod.etbw2.narrative.network.DoomStarCutsceneAbortPacket;
import sfmod.etbw2.narrative.network.DoomStarCutsceneStartPacket;
import sfmod.etbw2.narrative.network.NarrativePackets;

import javax.annotation.Nullable;

/**
 * doomstarcg 服务端剧情处理器：<b>厄星（{@code shadowlands:doom_star}）被玩家击杀后</b>
 * 触发「击杀过场 · 玩家叙事」演出（由 {@link DoomStarKillHandler} 在死亡事件中调用）。
 *
 * <p><b>触发</b>：厄星按原版流程正常死亡、正常掉落后，若本存档未播过（{@link DoomStarCgState}）、
 * 玩家不在任何演出中且 {@code [doomstarcg] enabled}，则以厄星死亡坐标为击杀点开始演出。
 * 每存档只播一次；已播过后再击杀仅保留击杀奖励与三句台词字幕。</p>
 *
 * <p><b>演出内容</b>（由客户端 {@code DoomStarCutsceneClient} 驱动，服务端按同一时间轴
 * 等待收尾）：玩家原地驻足，摄像机以<b>玩家为叙事主体</b>做四段平滑分镜
 * （低角缓推 → 环绕扫过击杀点 → 面部特写 → 后拉远眺），主题曲《暗影笼罩》+
 * 三句玩家叙事台词，随后恢复操作。演出不改动世界。</p>
 *
 * <p><b>服务端职责</b>：生成相机盔甲架锚点、发送起始包（含击杀点坐标）、
 * 按时间轴收尾（写存档标记 + 回收盔甲架）、异常中止（玩家死亡 / 掉线时通知客户端还原）、
 * 跳过请求（长按空格 5 秒，渐黑后失效）。</p>
 */
@Mod.EventBusSubscriber(modid = Etbw2Narrative.MOD_ID)
public final class DoomStarCutsceneHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    @Nullable
    private static ActiveDoomStar current;

    private DoomStarCutsceneHandler() {
    }

    /** 一次进行中的演出（同一时刻最多一场，全存档共用）。 */
    private static final class ActiveDoomStar {
        final ServerPlayer player;
        final ServerLevel level;
        final Vec3 killAnchor;
        final CutsceneCameraRig camera = new CutsceneCameraRig();
        /** 演出前玩家的无敌状态——演出结束后精确还原（避免误伤后残留无敌）。 */
        final boolean wasInvulnerable;
        int tick;
        /** v1.8.7：演出墙钟锚点（开播时刻）——节点按真实秒触发，服务端 tick 卡顿不再拖慢节点。 */
        long startWallMs;
        boolean finished;
        /** 2.2.7 安全点保护：核心场景（击杀锚点周边 3×3）强制加载，finish/abort 才释放。 */
        final java.util.Set<net.minecraft.world.level.ChunkPos> guardedChunks = new java.util.HashSet<>();

        ActiveDoomStar(ServerPlayer player, ServerLevel level, Vec3 killAnchor) {
            this.player = player;
            this.level = level;
            this.killAnchor = killAnchor;
            this.wasInvulnerable = player.isInvulnerable();
            CutsceneChunkGuard.forceAround(level, killAnchor, 1, this.guardedChunks);
            CutsceneChunkGuard.forceAround(level, player.position(), 1, this.guardedChunks);
        }
    }

    /** 该玩家是否为任意过场演出（含运镜测试）的主角——用于防冲突。 */
    private static boolean isBusy(ServerPlayer player) {
        return QueenBeeCutsceneHandler.isRunningFor(player)
                || ForestCutsceneHandler.isRunningFor(player)
                || DoomStarCutsceneHandler.isRunningFor(player)
                || Plot2CutsceneHandler.isRunningFor(player)
                || Plot3CutsceneHandler.isRunningFor(player)
                || sfmod.etbw2.narrative.server.PrologueCutsceneHandler.isRunningFor(player)
                || UnifiedCgHandler.isRunningFor(player)|| CutsceneTestManager.isActive(player);
    }

    // ==================== 触发：厄星被玩家击杀 ====================

    /**
     * 厄星死亡后调用（{@link DoomStarKillHandler}）。条件全部满足时开始演出。
     *
     * @return true = 演出已开始（调用方应跳过独立的击杀台词字幕，避免叠层）
     */
    public static boolean tryStartOnKill(ServerPlayer player, ServerLevel level, Vec3 deathPos) {
        if (current != null) {
            return false;
        }
        if (!CutsceneConfig.DOOM_STAR_CG_ENABLED.get()) {
            return false;
        }
        if (!player.isAlive() || isBusy(player)) {
            return false;
        }
        if (DoomStarCgState.get(level.getServer()).isPlayed()) {
            return false;
        }
        start(player, level, deathPos);
        return true;
    }

    // ==================== 开始 ====================

    private static void start(ServerPlayer player, ServerLevel level, Vec3 killAnchor) {
        try {
            ActiveDoomStar cs = new ActiveDoomStar(player, level, killAnchor);
            current = cs;

            // 过场期间玩家锁定原地——临时设为无敌，避免演出中被残余敌对生物误伤
            if (!cs.wasInvulnerable) {
                player.setInvulnerable(true);
            }

            int cameraId = cs.camera.spawn(level, player);

            NarrativePackets.INSTANCE.send(
                    PacketDistributor.PLAYER.with(() -> player),
                    new DoomStarCutsceneStartPacket(
                            -1, cameraId,
                            CutsceneConfig.DOOM_STAR_CG_MUSIC_SUPPRESS_SECONDS.get(),
                            player.getYRot(),
                            killAnchor.x, killAnchor.y, killAnchor.z));

            LOGGER.info("[doomstarcg] kill-cutscene started: player={} killAt={} (camera={})",
                    player.getName().getString(), killAnchor, cameraId);
        } catch (Throwable t) {
            LOGGER.warn("[doomstarcg] failed to start cutscene: {}", t.toString());
            abortCurrent();
        }
    }

    // ==================== 服务端状态机（进行中） ====================

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (current != null) {
            tickActive(event.getServer());
        }
    }

    private static void tickActive(MinecraftServer server) {
        ActiveDoomStar cs = current;
        cs.tick++;
        // v1.8.7：墙钟时间轴——服务端 tick 在手机端卡顿时严重滞后（实测 15s behind），
        // 所有节点晚触发；首个演出 tick 锚定墙钟、节点按真实秒触发（对齐客户端墙钟）。
        if (cs.startWallMs == 0L) {
            cs.startWallMs = System.currentTimeMillis();
        }
        double t = (System.currentTimeMillis() - cs.startWallMs) / 1000.0;

        // —— 异常中止检测 ——
        if (!cs.player.isAlive() || cs.player.hasDisconnected() || cs.player.serverLevel() != cs.level) {
            LOGGER.info("[doomstarcg] player lost/dead/left — aborting cutscene");
            abortCurrent();
            return;
        }

        // —— 演出期间免疫摔落 ——
        if (cs.player.fallDistance > 0.0F) {
            cs.player.fallDistance = 0.0F;
        }

        // —— 收尾（写存档标记 + 回收相机）——
        if (t >= DoomStarTimeline.RESTORE) {
            finishCutscene(cs, true);
            return;
        }
        // —— 安全超时（客户端异常未走完时间轴时强制收尾）——
        if (t > DoomStarTimeline.TOTAL + 10.0) {
            LOGGER.warn("[doomstarcg] timeline stalled — force finishing");
            finishCutscene(cs, true);
        }
    }

    // ==================== 收尾 / 中止 ====================

    private static void finishCutscene(ActiveDoomStar cs, boolean grantReward) {
        if (cs.finished) {
            return;
        }
        cs.finished = true;
        cs.camera.discard();
        CutsceneChunkGuard.release(cs.level, cs.guardedChunks);

        // 精确还原演出前的无敌状态（创作者/原无敌玩家不受影响）
        if (!cs.wasInvulnerable && cs.player.isInvulnerable()) {
            cs.player.setInvulnerable(false);
        }

        if (grantReward) {
            DoomStarCgState.get(cs.level.getServer()).markPlayed();
            LOGGER.info("[doomstarcg] cutscene completed by {}", cs.player.getName().getString());
        } else {
            LOGGER.info("[doomstarcg] cutscene aborted; flag not written");
        }
        current = null;
    }

    /** 异常中止（玩家死亡/掉线）：通知客户端立即还原。 */
    private static void abortCurrent() {
        ActiveDoomStar cs = current;
        if (cs == null) {
            return;
        }
        finishCutscene(cs, false);
        if (cs.player.connection != null) {
            NarrativePackets.INSTANCE.send(
                    PacketDistributor.PLAYER.with(() -> cs.player),
                    new DoomStarCutsceneAbortPacket());
        }
    }

    // ==================== 跳过（C→S） ====================

    /**
     * 客户端长按空格 5 秒触发；渐黑开始后（{@code SKIP_LOCK}）跳过失效。
     *
     * @return true = 请求已被本处理器消费（无论是否接受跳过）
     */
    public static boolean handleSkipRequest(ServerPlayer player) {
        ActiveDoomStar cs = current;
        if (cs == null || cs.player != player) {
            return false;
        }
        if (cs.finished) {
            return true;
        }
        // v1.8.7：墙钟判定（handleSkipRequest 无 t 变量，直接按锚点换算真实秒）
        if (cs.startWallMs != 0L
                && (System.currentTimeMillis() - cs.startWallMs) / 1000.0 >= DoomStarTimeline.SKIP_LOCK) {
            return true; // 渐黑段内跳过失效
        }
        LOGGER.info("[doomstarcg] skip requested by {}", player.getName().getString());
        finishCutscene(cs, true);   // 客户端本地瞬黑直切全黑段，双端在渐黑中汇合
        return true;
    }

    // ==================== 查询 ====================

    public static boolean isRunningFor(ServerPlayer player) {
        return current != null && current.player == player && !current.finished;
    }

    /** 仅供调试 / 命令守卫：当前是否有进行中的厄星 CG。 */
    public static boolean isRunning() {
        return current != null;
    }
}
