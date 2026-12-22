package sfmod.etbw2.narrative.server;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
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
import sfmod.etbw2.narrative.network.NarrativePackets;
import sfmod.etbw2.narrative.network.Plot1PreloadPacket;

import javax.annotation.Nullable;

/**
 * 2.7.4 plot1 战斗期「静默预载 + 击杀闸门」——服务端权威状态机。
 *
 * <p><b>目标</b>（用户定案）：把「击杀蜂后 → 剧情开播」之间的场景等待彻底藏进战斗期。
 * 战斗期间后台静默预载剧情开场景观；预载未完成时蜂后保持无敌（致命伤不掉血），
 * 预载完成后解除无敌——此后下一记致命伤直接无缝开播，全程没有加载画面。
 * 否则蜂后想告诉玩家一件事，结果场景没载好、屏幕一黑、转圈之后刚被打败的角色
 * 才开始说话——衔接感全无。</p>
 *
 * <h2>状态机</h2>
 * <pre>
 *   IDLE ──(蜂后受玩家伤害，战斗开始)──▶ REQUESTED ──(客户端回报就绪)──▶ READY
 *     ▲                                    │                            │
 *     └────────── 清理(见下) ◀─────────────┴────────────────────────────┘
 *   READY 后：致命伤 → 拦截 + 开播（{@code QueenBeeCutsceneHandler.startCutscene}）
 *   开播时 deactivate()——预载成果继续服务于演出本体。
 * </pre>
 *
 * <h2>清理条件（仅两条，用户定案）</h2>
 * <ol>
 *   <li>蜂后连续 {@code idleTimeoutSeconds}（默认 60s）未受到<b>任何</b>伤害，
 *       <b>且</b>此刻无玩家在 {@code range}（默认 100 格）半径内——两个条件同时满足
 *       才清理。有玩家在范围内就不清（说不准在准备什么）；只超时但在范围内也不清。</li>
 *   <li>被追踪玩家退档（登出）——立即清理，防预载缓存占内存。</li>
 * </ol>
 * <p><b>玩家死亡不清理</b>：60 秒窗口内回来补刀时预载还在，最后一击不必重新等待；
 * 超时+半径外自然会清掉，不占内存。</p>
 *
 * <h2>保底</h2>
 * <ul>
 *   <li>fail-open：REQUESTED 60 秒无就绪回报（旧客户端 / 客户端异常）自动置 READY，
 *       玩家永远不会被无敌锁死；</li>
 *   <li>配置 {@code plot1Preload.enabled=false}：闸门直接放行（旧行为击杀即播）；</li>
 *   <li>BOSS 消失 / 被环境杀死 / 区块卸载：立即清理；</li>
 *   <li>指令触发（{@code /etbw2 play_cg}）不经本闸门——它没有前置战斗过程，
 *       继续保留原有实景预布置加载画面（用户定案）。</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = Etbw2Narrative.MOD_ID)
public final class Plot1PreloadGate {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    private enum State { IDLE, REQUESTED, READY }

    private static State state = State.IDLE;
    @Nullable private static Mob boss;
    @Nullable private static ServerPlayer player;
    @Nullable private static ServerLevel level;
    private static long lastHurtGameTime;
    private static long requestedAtGameTime;

    // ===== 2.4.0：场景查找前移——进范围即后台寻村 / 寻巢穴，结果缓存供开播零等待消费 =====
    /** 进范围时已完成（或进行中）的寻村结果；开播时由 startCutscene 直接取走。 */
    @Nullable private static java.util.concurrent.CompletableFuture<net.minecraft.world.phys.Vec3> cachedVillageFuture;
    /** 进范围时已完成（或进行中）的寻巢穴结果。 */
    @Nullable private static java.util.concurrent.CompletableFuture<net.minecraft.world.phys.Vec3> cachedAmethystFuture;
    /** 寻村 / 寻巢穴所用的种子（进范围瞬间的 BOSS 与玩家坐标，与击杀点基本一致）。 */
    @Nullable private static net.minecraft.world.phys.Vec3 sceneSeedBoss;
    @Nullable private static net.minecraft.world.phys.Vec3 sceneSeedPlayer;

    private Plot1PreloadGate() {
    }

    /**
     * 2.4.0：进范围即启动全部场景预查找（寻村 + 寻巢穴），后台线程执行、结果缓存。
     * 用户定案：正常击杀必须「一击即开播、击杀后不再找场景」——所以场景查找要趁玩家
     * 靠近蜂后、开战之前就做完；只有作弊式一击秒杀（未经过预载）才允许开播后边等边载。
     */
    private static void prefindScenes(ServerPlayer p, Mob b, ServerLevel lvl) {
        sceneSeedBoss = b.position();
        sceneSeedPlayer = p.position();
        if (CutsceneConfig.VILLAGE_ENABLED.get()) {
            final ServerLevel searchLvl = lvl;
            final net.minecraft.world.phys.Vec3 seed = sceneSeedBoss;
            cachedVillageFuture = java.util.concurrent.CompletableFuture.supplyAsync(
                    () -> VillageStage.findNearestVillage(searchLvl, seed), net.minecraft.Util.backgroundExecutor());
        }
        if (CutsceneConfig.AMETHYST_ENABLED.get()) {
            final ServerLevel searchLvl = lvl;
            final net.minecraft.world.phys.Vec3 seed = sceneSeedPlayer;
            cachedAmethystFuture = java.util.concurrent.CompletableFuture.supplyAsync(
                    () -> Plot2Sites.findStructureLimited(searchLvl,
                            new net.minecraft.resources.ResourceLocation("cataclysm", "amethyst_nest"), seed),
                    net.minecraft.Util.backgroundExecutor());
        }
        LOGGER.info("[plot1-preload] scene pre-find started (village={}, amethyst={}) — ready before kill",
                cachedVillageFuture != null, cachedAmethystFuture != null);
    }

    /** 开播取走寻村 future（已由进范围预查找启动）；null 表示未预载（作弊秒杀等），由 handler 兜底现查。 */
    @Nullable
    public static java.util.concurrent.CompletableFuture<net.minecraft.world.phys.Vec3> takeVillageFuture() {
        java.util.concurrent.CompletableFuture<net.minecraft.world.phys.Vec3> f = cachedVillageFuture;
        cachedVillageFuture = null;
        return f;
    }

    /** 开播取走寻巢穴 future。 */
    @Nullable
    public static java.util.concurrent.CompletableFuture<net.minecraft.world.phys.Vec3> takeAmethystFuture() {
        java.util.concurrent.CompletableFuture<net.minecraft.world.phys.Vec3> f = cachedAmethystFuture;
        cachedAmethystFuture = null;
        return f;
    }

    /** 蜂后无敌闸门是否已打开（预载完成 / fail-open / 配置关闭）。 */
    public static boolean isReady() {
        return state == State.READY;
    }

    /** 闸门是否在起作用（未就绪时致命伤应被吸收）。 */
    public static boolean isActive() {
        return state != State.IDLE;
    }

    /**
     * 战斗驱动：蜂后受到<b>任何</b>伤害时刷新「最近受击」计时（含非玩家伤害，
     * 对应用户的「蜂后在 60 秒内没受到任何伤害」口径）。闸门未启动时忽略。
     */
    public static void noteBossHurt(Entity entity, ServerLevel lvl) {
        if (state != State.IDLE && entity == boss && lvl == level) {
            lastHurtGameTime = lvl.getGameTime();
        }
    }

    /**
     * 战斗驱动：蜂后受玩家伤害且闸门空闲 → 启动静默预载。
     * 由 {@code QueenBeeCutsceneHandler.onLivingHurt} 在确认（蜂后 + 每存档一次 +
     * 非演出中）后调用；玩家死亡不调用本方法也无需清理（见类注释）。
     */
    public static void ensurePreload(ServerPlayer p, Mob b, ServerLevel lvl) {
        if (state != State.IDLE) {
            return;
        }
        if (!CutsceneConfig.PLOT1_PRELOAD_ENABLED.get()) {
            // 配置关闭：闸门直接放行（保持旧行为），不下发预载
            state = State.READY;
            return;
        }
        boss = b;
        player = p;
        level = lvl;
        lastHurtGameTime = lvl.getGameTime();
        requestedAtGameTime = lvl.getGameTime();
        state = State.REQUESTED;
        NarrativePackets.INSTANCE.send(PacketDistributor.PLAYER.with(() -> p),
                new Plot1PreloadPacket(true, b.getX(), b.getY(), b.getZ()));
        // 2.4.0：场景查找前移——进范围/开战即后台寻村+寻巢穴，开播零等待。
        prefindScenes(p, b, lvl);
        LOGGER.info("[plot1-preload] battle started — silent preload requested (boss at {}, player {})",
                b.position(), p.getName().getString());
    }

    /** 客户端就绪回报：REQUESTED → READY，解除无敌闸门。 */
    public static void onClientReady(ServerPlayer sender) {
        if (state == State.REQUESTED && sender == player) {
            state = State.READY;
            LOGGER.info("[plot1-preload] client ready — gate open, next lethal hit plays the cutscene seamlessly");
        }
    }

    /**
     * 正式开播时收尾（由 {@code QueenBeeCutsceneHandler.startCutscene} 调用）：
     * 闸门复位但<b>不</b>下发 clear——客户端预载成果（已烘焙 section）继续服务演出本体。
     */
    public static void deactivate(String why) {
        if (state == State.IDLE) {
            return;
        }
        state = State.IDLE;
        boss = null;
        player = null;
        level = null;
        LOGGER.info("[plot1-preload] gate deactivated ({}) — preload results keep serving the cutscene", why);
    }

    /** 全量清理：闸门复位 + 通知客户端清掉预载状态。 */
    private static void resetFull(String why) {
        if (state == State.IDLE) {
            return;
        }
        state = State.IDLE;
        ServerPlayer p = player;
        boss = null;
        player = null;
        level = null;
        // 2.4.0：场景查找缓存一并清理，避免玩家远离后旧场景结果滞留 / 串场。
        cachedVillageFuture = null;
        cachedAmethystFuture = null;
        sceneSeedBoss = null;
        sceneSeedPlayer = null;
        LOGGER.info("[plot1-preload] cleared ({})", why);
        if (p != null && p.connection != null && p.server != null) {
            try {
                NarrativePackets.INSTANCE.send(PacketDistributor.PLAYER.with(() -> p),
                        new Plot1PreloadPacket(false, 0, 0, 0));
            } catch (Throwable ignored) {
            }
        }
    }

    /** 2.3.9：靠近预载触发半径（格）——玩家进入此范围即静默预载，第一次攻击就秒杀也能从容开播。 */
    private static final double PROXIMITY_RADIUS = 40.0;
    private static int proximityScanTick;

    /**
     * 2.3.9 按范围预载：state==IDLE 时每秒扫描，玩家靠近目标蜂后（{@value #PROXIMITY_RADIUS}
     * 格）即启动静默预载，无需先打出伤害。这样「第一次攻击就一击秒杀」时场景早已就绪，
     * 开播不再依赖预载时序。仅在剧情未播、无演出进行、配置开启时生效。
     */
    private static void scanProximity(ServerLevel lvl) {
        if (lvl == null || !CutsceneConfig.PLOT1_PRELOAD_ENABLED.get()) {
            return;
        }
        net.minecraft.resources.ResourceLocation beeId =
                net.minecraft.resources.ResourceLocation.tryParse(CutsceneConfig.QUEEN_BEE_ID.get());
        if (beeId == null) {
            return;
        }
        try {
            if (QueenBeeCutsceneHandler.isRunning()
                    || Plot1cgState.get(lvl.getServer()).isPlayed()) {
                return;
            }
        } catch (Throwable t) {
            return;
        }
        double r2 = PROXIMITY_RADIUS * PROXIMITY_RADIUS;
        net.minecraft.world.phys.AABB area;
        for (ServerPlayer p : lvl.players()) {
            if (!p.isAlive() || p.isSpectator()) {
                continue;
            }
            area = new net.minecraft.world.phys.AABB(
                    p.getX() - PROXIMITY_RADIUS, p.getY() - PROXIMITY_RADIUS, p.getZ() - PROXIMITY_RADIUS,
                    p.getX() + PROXIMITY_RADIUS, p.getY() + PROXIMITY_RADIUS, p.getZ() + PROXIMITY_RADIUS);
            java.util.List<Mob> bees = lvl.getEntitiesOfClass(Mob.class, area,
                    e -> net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getKey(e.getType()).equals(beeId)
                            && e.isAlive());
            for (Mob b : bees) {
                if (p.distanceToSqr(b) <= r2) {
                    ensurePreload(p, b, lvl);
                    return;
                }
            }
        }
    }

    /** 每秒巡检：fail-open 与清理条件。 */
    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        // 2.3.9：空闲时按范围预载扫描（每 20 tick = 1s）。
        if (state == State.IDLE) {
            if (++proximityScanTick % 20 == 0) {
                for (ServerLevel lvl : event.getServer().getAllLevels()) {
                    scanProximity(lvl);
                }
            }
            return;
        }
        ServerLevel lvl = level;
        Mob b = boss;
        if (lvl == null || b == null) {
            resetFull("missing refs");
            return;
        }
        long now = lvl.getGameTime();
        // fail-open：客户端 60s 不回报就绪（旧客户端/异常）自动放行，绝不永久无敌
        if (state == State.REQUESTED && now - requestedAtGameTime > 60L * 20L) {
            LOGGER.warn("[plot1-preload] no ready reply within 60s — fail-open, gate open");
            state = State.READY;
        }
        // BOSS 消失兜底
        if (b.isRemoved() || !b.isAlive()) {
            resetFull("boss gone");
            return;
        }
        // 清理条件①：超时无任何伤害 且 无玩家在半径内（两个条件缺一不可）
        if (now - lastHurtGameTime > CutsceneConfig.PLOT1_PRELOAD_IDLE_SECONDS.get() * 20L) {
            int range = CutsceneConfig.PLOT1_PRELOAD_RANGE.get();
            double rangeSqr = (double) range * range;
            boolean anyInRange = false;
            for (ServerPlayer p : lvl.players()) {
                if (p.distanceToSqr(b.getX(), b.getY(), b.getZ()) <= rangeSqr) {
                    anyInRange = true;
                    break;
                }
            }
            if (!anyInRange) {
                resetFull("idle " + CutsceneConfig.PLOT1_PRELOAD_IDLE_SECONDS.get()
                        + "s and no player within " + range + " blocks");
            }
        }
    }

    /** 清理条件②：被追踪玩家退档（退存档/掉线）→ 立即清理预载缓存。 */
    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (state != State.IDLE && event.getEntity() == player) {
            resetFull("player logged out");
        }
    }

    /** BOSS 被环境/其他生物杀死（非闸门流程）：立即清理，避免悬空状态。 */
    @SubscribeEvent
    public static void onBossDeath(LivingDeathEvent event) {
        if (state != State.IDLE && event.getEntity() == boss) {
            resetFull("boss died outside gate flow");
        }
    }
}
