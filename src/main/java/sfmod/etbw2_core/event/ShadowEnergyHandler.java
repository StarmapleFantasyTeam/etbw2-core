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
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.config.ModConfigs;
import sfmod.etbw2_core.item.ShadowEnergyFieldItem;

/**
 * 暗影能量恢复处理器
 * 击杀 shadow_mob 标签的怪物时，背包/手持中的暗影能量场 +2 能量。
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

        // 检查手持
        for (var hand : net.minecraft.world.InteractionHand.values()) {
            ItemStack stack = killer.getItemInHand(hand);
            if (stack.getItem() instanceof ShadowEnergyFieldItem) {
                ShadowEnergyFieldItem.addEnergy(stack, regen);
            }
        }

        // 检查背包
        for (ItemStack stack : killer.getInventory().items) {
            if (stack.getItem() instanceof ShadowEnergyFieldItem) {
                int current = ShadowEnergyFieldItem.getEnergy(stack);
                if (current < ModConfigs.ENERGY_MAX_CAPACITY.get()) {
                    ShadowEnergyFieldItem.addEnergy(stack, regen);
                }
            }
        }
    }
}
