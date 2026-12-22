package sfmod.etbw2.narrative.server;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import sfmod.etbw2.narrative.BossCombatConfig;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.network.BossCombatPacket;
import sfmod.etbw2.narrative.network.NarrativePackets;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * BOSS 战斗 BGM 检测（服务端权威）。
 *
 * <p>客户端无法读取 {@code Mob#getTarget()}（目标不同步），故检测放在服务端：
 * 每个玩家附近扫描正在与之战斗的 BOSS，状态变化时发 {@link BossCombatPacket}
 * 给该玩家客户端。每玩家独立维护「当前激活 BOSS」，脱战/击杀/离开射程时推送停止。</p>
 */
@Mod.EventBusSubscriber(modid = Etbw2Narrative.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class BossCombatDetector {

    /** 每玩家当前激活的 BOSS 注册名（null = 无）。 */
    private static final Map<UUID, String> ACTIVE = new ConcurrentHashMap<>();
    private static int tickCounter;

    private BossCombatDetector() {
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null || !server.isRunning()) {
            return;
        }
        var players = server.getPlayerList().getPlayers();
        if (players.isEmpty()) {
            return;
        }

        int interval = Math.max(1, BossCombatConfig.SCAN_INTERVAL_TICKS.get());
        if (tickCounter % interval != 0) {
            return;
        }
        tickCounter = 0;

        double radius = BossCombatConfig.TRIGGER_RADIUS.get();
        boolean needPlayerTarget = BossCombatConfig.REQUIRE_PLAYER_TARGET.get();
        Map<String, net.minecraft.resources.ResourceLocation> mappings = BossCombatConfig.mappings();

        for (ServerPlayer player : players) {
            if (player.level() == null || !player.isAlive()) {
                clearFor(player);
                continue;
            }
            String hit = scan(player, radius, needPlayerTarget, mappings);
            String current = ACTIVE.get(player.getUUID());

            if (hit == null) {
                if (current != null) {
                    ACTIVE.remove(player.getUUID());
                    send(player, false, current);
                }
            } else if (!hit.equals(current)) {
                ACTIVE.put(player.getUUID(), hit);
                // 若此前有其他 BOSS 激活，先停再起（保险）
                if (current != null) {
                    send(player, false, current);
                }
                send(player, true, hit);
            }
        }
    }

    /** 在玩家附近按映射优先级查找正在战斗的 BOSS，返回其注册名（null = 无）。 */
    @Nullable
    private static String scan(ServerPlayer player, double radius, boolean needPlayerTarget,
                               Map<String, net.minecraft.resources.ResourceLocation> mappings) {
        if (mappings.isEmpty()) {
            return null;
        }
        ServerLevel level = player.serverLevel();
        AABB area = player.getBoundingBox().inflate(radius);
        for (Map.Entry<String, net.minecraft.resources.ResourceLocation> entry : mappings.entrySet()) {
            net.minecraft.resources.ResourceLocation bossId = net.minecraft.resources.ResourceLocation.tryParse(entry.getKey());
            if (bossId == null || !ForgeRegistries.ENTITY_TYPES.containsKey(bossId)) {
                continue; // BOSS 模组未安装 → 该条目永不命中
            }
            java.util.List<Mob> bosses = level.getEntitiesOfClass(Mob.class, area,
                    mob -> isFighting(mob, bossId, needPlayerTarget, player));
            if (!bosses.isEmpty()) {
                return entry.getKey();
            }
        }
        return null;
    }

    private static boolean isFighting(Mob mob, net.minecraft.resources.ResourceLocation bossId,
                                      boolean needPlayerTarget, ServerPlayer player) {
        if (!mob.isAlive()) {
            return false;
        }
        if (!ForgeRegistries.ENTITY_TYPES.getKey(mob.getType()).equals(bossId)) {
            return false;
        }
        LivingEntity target = mob.getTarget();
        if (target == null || !target.isAlive()) {
            return false; // 脱战
        }
        return !needPlayerTarget || target == player;
    }

    private static void send(ServerPlayer player, boolean start, String bossId) {
        if (player.connection == null) {
            return;
        }
        net.minecraft.resources.ResourceLocation sound = BossCombatConfig.mappings().get(bossId);
        String soundId = sound != null ? sound.toString() : "";
        NarrativePackets.INSTANCE.send(
                net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                new BossCombatPacket(start, bossId, soundId));
    }

    private static void clearFor(ServerPlayer player) {
        if (ACTIVE.remove(player.getUUID()) != null) {
            // 玩家离场：客户端会自行清理，无需发包
        }
    }
}
