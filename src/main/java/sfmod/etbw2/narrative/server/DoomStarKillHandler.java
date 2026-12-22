package sfmod.etbw2.narrative.server;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.chat.Component;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.cutscene.CutsceneConfig;
import sfmod.etbw2.narrative.cutscene.CutsceneLinesForest;
import sfmod.etbw2.narrative.network.NarrativePackets;
import sfmod.etbw2.narrative.server.DoomStarCutsceneHandler;

/**
 * 厄星（{@code shadowlands:doom_star}）击杀奖励 + 台词序列。
 *
 * <p><b>触发</b>：{@code LivingDeathEvent} 且致死来源为玩家、实体为配置的厄星注册名。
 * 不做死亡特写、不拦截死亡——按原版流程正常死亡，只是额外：</p>
 * <ol>
 *   <li>发放暗影之星（默认 {@code etbw2:shadow_star}，注册表直取，可配置）；</li>
 *   <li>系统提示「获得了 %s」（取物品自身译名）；</li>
 *   <li>推送三句玩家台词字幕（{@code CutsceneLinesForest.doomStarKillPacket()}，
 *       白色台词层；玩家正在演出中时跳过，避免字幕叠层）。</li>
 * </ol>
 *
 * <p>无任何硬依赖：厄星模组未安装时该实体不存在，处理器自然休眠。</p>
 */
@Mod.EventBusSubscriber(modid = Etbw2Narrative.MOD_ID)
public final class DoomStarKillHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    private DoomStarKillHandler() {
    }

    @SubscribeEvent
    public static void onLivingDeath(LivingDeathEvent event) {
        if (event.getEntity().level().isClientSide()) {
            return;
        }
        if (!CutsceneConfig.DOOM_STAR_KILL_ENABLED.get()) {
            return;
        }
        LivingEntity entity = event.getEntity();
        if (!isDoomStar(entity)) {
            return;
        }
        Entity killer = event.getSource().getEntity();
        if (!(killer instanceof ServerPlayer player)) {
            return; // 仅玩家击杀发放（弹射物等间接击杀的 getEntity 仍是射手）
        }

        grantReward(player);

        // 首次击杀 → 启动「击杀过场 · 玩家叙事」演出（台词由过场内呈现）；
        // 过场不可用（已播过 / 关闭 / 演出冲突）→ 回退为独立的击杀台词字幕
        boolean cutsceneStarted = DoomStarCutsceneHandler.tryStartOnKill(
                player, (net.minecraft.server.level.ServerLevel) entity.level(), entity.position());
        if (!cutsceneStarted) {
            sendDialogue(player);
        }
        LOGGER.info("[doomstar] defeated by {} — reward delivered{}",
                player.getName().getString(), cutsceneStarted ? " + kill cutscene started" : " + dialogue");
    }

    // ==================== 奖励 ====================

    private static void grantReward(ServerPlayer player) {
        String itemId = CutsceneConfig.DOOM_STAR_REWARD_ITEM.get();
        if (itemId == null || itemId.isBlank()) {
            return; // 配置为空 = 不发放
        }
        ResourceLocation id = ResourceLocation.tryParse(itemId.trim());
        Item item = id != null ? ForgeRegistries.ITEMS.getValue(id) : null;
        if (item == null) {
            LOGGER.warn("[doomstar] reward item '{}' not in registry — nothing granted", itemId);
            return;
        }
        ItemStack stack = new ItemStack(item);
        Component itemName = stack.getHoverName(); // 先取完整显示名（add 会就地改写剩余数）
        // add() 返回「整堆是否全部装入」，未装入部分会就地改写在 stack 上（剩余数）
        if (!player.getInventory().add(stack)) {
            player.drop(stack, false); // 背包满：剩余掉在脚下而非吞掉
        }
        player.sendSystemMessage(
                Component.translatable("etbw2_narrative.doom_star.reward", itemName));
    }

    // ==================== 三句台词 ====================

    private static void sendDialogue(ServerPlayer player) {
        if (!CutsceneConfig.DOOM_STAR_KILL_DIALOGUE.get()) {
            return;
        }
        // 玩家正在过场演出中（理论上不会发生）：跳过，避免字幕叠层
        if (QueenBeeCutsceneHandler.isRunningFor(player)
                || ForestCutsceneHandler.isRunningFor(player)
                || DoomStarCutsceneHandler.isRunningFor(player)
                || Plot2CutsceneHandler.isRunningFor(player)
                || Plot3CutsceneHandler.isRunningFor(player)) {
            return;
        }
        NarrativePackets.INSTANCE.send(
                PacketDistributor.PLAYER.with(() -> player),
                CutsceneLinesForest.doomStarKillPacket());
    }

    // ==================== 工具 ====================

    private static boolean isDoomStar(LivingEntity entity) {
        ResourceLocation expected = ResourceLocation.tryParse(CutsceneConfig.DOOM_STAR_ID.get());
        return expected != null && ForgeRegistries.ENTITY_TYPES
                .getKey(entity.getType()).equals(expected);
    }
}
