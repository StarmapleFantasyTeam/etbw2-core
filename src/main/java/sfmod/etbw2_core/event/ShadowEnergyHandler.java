package sfmod.etbw2_core.event;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import sfmod.etbw2_core.config.ModConfigs;
import sfmod.etbw2_core.item.ShadowMagicCoreItem;

/**
 * 渊影魔能核心 能量恢复处理器。
 * <p>
 * 击杀 {@link ModConfigs#ENERGY_REGEN_TAG} 标签的怪物时，玩家手持 / 背包中的「渊影魔能核心」+N 能量。
 * <p>
 * V2.1.0 起，能量 NBT 由「暗影能量场」迁移至「渊影魔能核心」，本处理器随之改判核心物品。
 */
public class ShadowEnergyHandler {

    private static final TagKey<EntityType<?>> SHADOW_MOB_TAG =
            TagKey.create(Registries.ENTITY_TYPE, new ResourceLocation(ModConfigs.ENERGY_REGEN_TAG.get()));

    @SubscribeEvent
    public void onLivingDeath(LivingDeathEvent event) {
        if (event.getEntity().level().isClientSide()) return;

        LivingEntity victim = event.getEntity();
        if (!victim.getType().is(SHADOW_MOB_TAG)) return;

        LivingEntity killerEntity = victim.getKillCredit();
        if (!(killerEntity instanceof Player killer)) return;

        int regen = ModConfigs.ENERGY_REGEN_PER_KILL.get();
        if (regen <= 0) return;
        int max = ModConfigs.ENERGY_MAX_CAPACITY.get();

        // 检查手持（允许超出上限判定：setEnergy 内部封顶）
        for (var hand : net.minecraft.world.InteractionHand.values()) {
            ItemStack stack = killer.getItemInHand(hand);
            if (stack.getItem() instanceof ShadowMagicCoreItem) {
                ShadowMagicCoreItem.addEnergy(stack, regen);
            }
        }

        // 检查背包
        for (ItemStack stack : killer.getInventory().items) {
            if (stack.getItem() instanceof ShadowMagicCoreItem
                    && ShadowMagicCoreItem.getEnergy(stack) < max) {
                ShadowMagicCoreItem.addEnergy(stack, regen);
            }
        }
    }
}
