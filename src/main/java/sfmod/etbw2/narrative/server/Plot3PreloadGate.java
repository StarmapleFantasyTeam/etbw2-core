package sfmod.etbw2.narrative.server;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.cutscene.CutsceneConfig;
import sfmod.etbw2.narrative.network.NarrativePackets;
import sfmod.etbw2.narrative.network.Plot1PreloadPacket;

import javax.annotation.Nullable;
import java.util.HashSet;
import java.util.Set;

/**
 * 2.3.8 plot3 战斗期「静默预载 + 脱战清理」服务端状态机（用户定案）。
 *
 * <p><b>目标</b>：咒翼灵骸（{@code cataclysm:maledictus}）锁定玩家开战时，后台静默预载
 * 剧情开场景观——客户端烘焙 BOSS 周边 section（复用 {@link Plot1PreloadPacket}）、
 * 服务端强制保活 BOSS / 玩家周边区块（{@link CutsceneChunkGuard}）；这样玩家击杀瞬间
 * 直接开播，场景已就绪，衔接浑然一体。结构选址的缓存早在登录时已预热（毫秒级），
 * 演出内的城市 / 迷宫搜寻不受影响。</p>
 *
 * <p><b>开战判定</b>：复用 {@link BossCombatDetector} 同款口径——BOSS 的
 * {@code getTarget()} 为存活玩家即开战；目标清空即脱战（BOSS 自带脱战机制）。</p>
 *
 * <p><b>清理条件</b>（用户定案「脱战自动清理」）：任一满足即清理——
 * <ol>
 *   <li>BOSS target 清空 / 死亡 / 移除（脱战）；</li>
 *   <li>被追踪玩家距离 BOSS 超出 {@link #RANGE} 或退档。</li>
 * </ol>
 * 开播时由 handler 调 {@link #deactivate(String)}：复位但不下发 clear，预载成果继续服务演出。
 * 与 plot1 闸门互不干扰（各自独立状态；plot1 的 ready 回报只认 plot1 的 player）。</p>
 */
@Mod.EventBusSubscriber(modid = Etbw2Narrative.MOD_ID)
public final class Plot3PreloadGate {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    /** 开战扫描半径（格）：与 BossCombatDetector 的触发射程同量级。 */
    private static final double RANGE = 64.0;
    private static final int SCAN_INTERVAL_TICKS = 10;
    private static final ResourceLocation MALADICTUS =
            new ResourceLocation("cataclysm", "maledictus");

    private static int tickCounter;
    private static boolean active = false;
    @Nullable private static Mob boss;
    @Nullable private static ServerPlayer player;
    @Nullable private static ServerLevel level;
    private static final Set<net.minecraft.world.level.ChunkPos> guarded = new HashSet<>();

    private Plot3PreloadGate() {
    }

    private static boolean isTriggerBoss(LivingEntity e) {
        ResourceLocation key = ForgeRegistries.ENTITY_TYPES.getKey(e.getType());
        if (key == null) {
            return false;
        }
        ResourceLocation cfg = ResourceLocation.tryParse(CutsceneConfig.PLOT3_TRIGGER_BOSS_ID.get());
        return key.equals(MALADICTUS) || key.equals(cfg);
    }

    /** 开播时调用：复位状态，但保留客户端烘焙成果（不下发 clear）。 */
    public static void deactivate(String why) {
        if (!active) {
            return;
        }
        active = false;
        boss = null;
        player = null;
        level = null;
        // 区块保活交给演出自身的 guardedChunks 接管；此处只释放本 gate 的临时集合，
        // 但若演出尚未接管，直接 release 会让开播瞬间区块卸载——故由 handler 在 stage 接管后
        // 再调 releaseGuard()。这里仅清引用，不 release。
        guarded.clear();
        LOGGER.info("[plot3-preload] deactivated ({}) — preload results keep serving the cutscene", why);
    }

    /** 演出接管后释放本 gate 保活的区块（由 handler 在 startCutscene 成功后调用）。 */
    public static void releaseGuard() {
        if (level != null && !guarded.isEmpty()) {
            CutsceneChunkGuard.release(level, guarded);
        }
        guarded.clear();
    }

    private static void start(ServerPlayer p, Mob b, ServerLevel lvl) {
        active = true;
        boss = b;
        player = p;
        level = lvl;
        guarded.clear();
        // 客户端静默烘焙 BOSS 周边 section（复用 plot1 包；plot3 开播不依赖其 ready 回报）
        NarrativePackets.INSTANCE.send(PacketDistributor.PLAYER.with(() -> p),
                new Plot1PreloadPacket(true, b.getX(), b.getY(), b.getZ()));
        // 服务端保活 BOSS 周边区块（演出场景开播后由 stage 接管）
        CutsceneChunkGuard.forceAround(lvl, b.position(), 2, guarded);
        LOGGER.info("[plot3-preload] combat started — silent preload + chunk guard (boss at {}, player {})",
                b.position(), p.getName().getString());
    }

    private static void clear(String why) {
        if (!active) {
            return;
        }
        ServerPlayer p = player;
        ServerLevel lvl = level;
        active = false;
        boss = null;
        player = null;
        level = null;
        if (lvl != null && !guarded.isEmpty()) {
            CutsceneChunkGuard.release(lvl, guarded);
        }
        guarded.clear();
        if (p != null && p.connection != null) {
            try {
                NarrativePackets.INSTANCE.send(PacketDistributor.PLAYER.with(() -> p),
                        new Plot1PreloadPacket(false, 0, 0, 0));
            } catch (Throwable ignored) {
            }
        }
        LOGGER.info("[plot3-preload] cleared ({})", why);
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (++tickCounter % SCAN_INTERVAL_TICKS != 0) {
            return;
        }
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null || !server.isRunning()) {
            return;
        }
        if (!CutsceneConfig.PLOT3_CG_ENABLED.get()) {
            if (active) clear("plot3 disabled");
            return;
        }
        if (Plot3CutsceneHandler.isRunning()) {
            // 演出进行中：gate 已移交，不再扫描
            return;
        }

        if (!active) {
            // IDLE：扫描是否有 maledictus 锁定玩家 → 开战
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (p.level() == null || !p.isAlive()) {
                    continue;
                }
                ServerLevel lvl = p.serverLevel();
                AABB area = p.getBoundingBox().inflate(RANGE);
                for (Mob m : lvl.getEntitiesOfClass(Mob.class, area, Plot3PreloadGate::isTriggerBoss)) {
                    LivingEntity target = m.getTarget();
                    if (target instanceof ServerPlayer tp && tp == p && tp.isAlive()) {
                        start(p, m, lvl);
                        return;
                    }
                }
            }
            return;
        }

        // ACTIVE：脱战判定（target 清空 / BOSS 亡 / 玩家远离或退档）
        Mob b = boss;
        ServerPlayer p = player;
        ServerLevel lvl = level;
        if (b == null || p == null || lvl == null || !b.isAlive() || b.isRemoved()) {
            clear("boss gone");
            return;
        }
        LivingEntity target = b.getTarget();
        if (!(target instanceof ServerPlayer) || target != p) {
            clear("boss disengaged (target cleared)");
            return;
        }
        if (p.hasDisconnected() || !p.isAlive()
                || p.distanceToSqr(b.getX(), b.getY(), b.getZ()) > RANGE * RANGE) {
            clear("player away/disconnected");
        }
    }

    /** BOSS 在预载期被环境/他人杀死：立刻清理悬空状态。 */
    @SubscribeEvent
    public static void onBossDeath(LivingDeathEvent event) {
        if (active && event.getEntity() == boss) {
            clear("boss died outside gate flow");
        }
    }

    /** 被追踪玩家退档：立即清理。 */
    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (active && event.getEntity() == player) {
            clear("player logged out");
        }
    }

    /** 预载闸门是否处于开战状态。 */
    public static boolean isActive() {
        return active;
    }
}
