package sfmod.etbw2_core.event;

import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.event.entity.living.LivingChangeTargetEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.effect.ShadowCorrosionEffect;
import sfmod.etbw2_core.entity.AbyssalShadowTroll;
import sfmod.etbw2_core.init.ModEffects;
import sfmod.etbw2_core.init.ModEntities;
import sfmod.etbw2_core.init.ModTags;
import sfmod.etbw2_core.util.ModDamageSources;

import java.util.UUID;

@Mod.EventBusSubscriber(modid = ShadowLoom.MODID, bus = Mod.EventBusSubscriber.Bus.MOD)
public class ModEvents {

    @SubscribeEvent
    public static void onAttributeCreate(EntityAttributeCreationEvent event) {
        event.put(ModEntities.ABYSSAL_SHADOW_TROLL.get(),
                AbyssalShadowTroll.createAttributes().build());
    }

    @net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid = ShadowLoom.MODID, bus = net.minecraftforge.fml.common.Mod.EventBusSubscriber.Bus.FORGE)
    public static class ForgeEvents {

        /**
         * 暗影伤害豁免 — 全套暗影护甲（Armors API 套装 "shadow_armors"）或暗影护符可免疫
         */
        @SubscribeEvent
        public static void onPlayerHurt(LivingHurtEvent event) {
            if (!(event.getEntity() instanceof Player player)) return;
            if (event.getSource().is(ModDamageSources.SHADOW_DAMNATION)) {
                if (hasFullShadowArmor(player) || hasShadowAmulet(player)) {
                    event.setCanceled(true);
                }
            }
        }

        /**
         * 阻止影奴聚晶召唤的暗影仆从攻击召唤者及其友方单位
         * 同时阻止BOSS噬影召役的仆从互殴/攻击BOSS
         * 覆盖：主人本人、其他影奴、驯服宠物（OwnableEntity）、队友、任何结盟实体
         */
        @SubscribeEvent
        public static void onLivingChangeTarget(LivingChangeTargetEvent event) {
            LivingEntity entity = event.getEntity();
            CompoundTag tag = entity.getPersistentData();

            // === BOSS仆从保护：阻止攻击BOSS或其他同BOSS仆从 ===
            if (tag.hasUUID("ShadowBoss")) {
                UUID bossUUID = tag.getUUID("ShadowBoss");
                LivingEntity newTarget = event.getNewTarget();
                if (newTarget == null) return;

                // 目标是BOSS本人
                if (newTarget.getUUID().equals(bossUUID)) {
                    event.setCanceled(true);
                    return;
                }
                // 目标是同BOSS的其他仆从
                CompoundTag targetTag = newTarget.getPersistentData();
                if (targetTag.hasUUID("ShadowBoss")
                        && bossUUID.equals(targetTag.getUUID("ShadowBoss"))) {
                    event.setCanceled(true);
                    return;
                }
                return; // BOSS仆从不受ShadowMaster逻辑影响
            }

            // === 玩家影奴保护 ===
            if (!tag.hasUUID("ShadowMaster")) return;

            UUID ownerUUID = tag.getUUID("ShadowMaster");
            LivingEntity newTarget = event.getNewTarget();
            if (newTarget == null) return;

            // 1. 目标是主人本人
            if (newTarget.getUUID().equals(ownerUUID)) {
                event.setCanceled(true);
                return;
            }

            // 2. 目标是同主人的其他影奴（防止互殴）
            CompoundTag targetTag = newTarget.getPersistentData();
            if (targetTag.hasUUID("ShadowMaster")
                    && ownerUUID.equals(targetTag.getUUID("ShadowMaster"))) {
                event.setCanceled(true);
                return;
            }

            // 3. 目标是主人的驯服宠物（狼、猫、鹦鹉等 OwnableEntity）
            if (newTarget instanceof OwnableEntity ownable) {
                UUID petOwner = ownable.getOwnerUUID();
                if (petOwner != null && petOwner.equals(ownerUUID)) {
                    event.setCanceled(true);
                    return;
                }
            }

            // 4. 目标与主人结盟（同队伍、同主人等）
            Player owner = entity.level().getPlayerByUUID(ownerUUID);
            if (owner != null && newTarget.isAlliedTo(owner)) {
                event.setCanceled(true);
            }
        }

        private static boolean hasFullShadowArmor(Player player) {
            return ShadowCorrosionEffect.hasFullShadowArmor(player);
        }

        private static boolean hasShadowAmulet(Player player) {
            for (var stack : player.getInventory().items) {
                if (stack.is(ModTags.SHADOW_AMULET)) return true;
            }
            return false;
        }

        /**
         * 穿上全套暗影护甲时自动移除暗影腐蚀效果
         */
        @SubscribeEvent
        public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
            if (event.phase != TickEvent.Phase.END) return;
            Player player = event.player;
            if (player.level().isClientSide()) return;
            if (player.hasEffect(ModEffects.SHADOW_CORROSION.get())
                    && ShadowCorrosionEffect.hasFullShadowArmor(player)) {
                player.removeEffect(ModEffects.SHADOW_CORROSION.get());
            }
        }
    }
}
