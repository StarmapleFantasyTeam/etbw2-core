package sfmod.etbw2_core.event;

import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.event.entity.living.LivingChangeTargetEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.effect.ShadowCorrosionEffect;
import sfmod.etbw2_core.entity.AbyssalShadowTroll;
import sfmod.etbw2_core.entity.ai.SkillType;
import sfmod.etbw2_core.init.ModEffects;
import sfmod.etbw2_core.init.ModEntities;
import sfmod.etbw2_core.init.ModTags;
import sfmod.etbw2_core.util.ModDamageSources;
import sfmod.etbw2_core.util.ShadowArmorHelper;
import sfmod.etbw2_core.util.ShadowDayHelper;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import sfmod.etbw2_core.config.ModConfigs;
import sfmod.etbw2_core.init.ModItems;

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
         * V9.0：二阶段渊影牵引期间，禁止玩家使用末影珍珠 / 紫颂果等瞬移道具。
         * 一阶段不在此拦截（允许瞬移脱离牵引）。
         */
        @SubscribeEvent
        public static void onRightClickItem(net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickItem event) {
            Player player = event.getEntity();
            if (player.level().isClientSide()) return;
            var stack = event.getItemStack();
            if (stack.is(net.minecraft.world.item.Items.ENDER_PEARL)
                    || stack.is(net.minecraft.world.item.Items.CHORUS_FRUIT)) {
                // 二阶牵引：封锁瞬移道具；一阶：允许脱离并中断牵引
                if (player instanceof ServerPlayer sp && AbyssalShadowTroll.onTeleportItemUsed(sp)) {
                    event.setCanceled(true);
                    player.sendSystemMessage(
                            net.minecraft.network.chat.Component.translatable("message.etbw2.troll.teleport_blocked")
                                    .withStyle(net.minecraft.ChatFormatting.DARK_PURPLE, net.minecraft.ChatFormatting.BOLD));
                }
            }
        }

        /**
         * 伤害豁免中枢：
         * <ul>
         *   <li>真·暗影伤害（shadow_damnation）：暗影护符完全免疫；暗影免疫套装按剩余耐久
         *       完全免疫（>阈值）或减半（≤阈值）。</li>
         *   <li>BOSS 其余攻击（普通近战等，冲撞技能除外）：穿着暗影免疫套装时减半。</li>
         * </ul>
         */
        @SubscribeEvent
        public static void onPlayerHurt(LivingHurtEvent event) {
            if (!(event.getEntity() instanceof Player player)) return;
            DamageSource src = event.getSource();

            // 真·暗影伤害
            if (src.is(ModDamageSources.SHADOW_DAMNATION)) {
                float scale = ShadowArmorHelper.getShadowDamageScale(player);
                if (scale <= 0.0F) {
                    event.setCanceled(true);
                } else if (scale < 1.0F) {
                    event.setAmount(event.getAmount() * scale);
                }
                return;
            }

            // BOSS 其余攻击（普通近战/非冲撞技能）→ 穿暗影免疫套装时减半
            Entity attacker = src.getEntity();
            if (attacker instanceof AbyssalShadowTroll troll) {
                // 殛蚀冲撞（技能3）为通用冲撞伤害，由基础护甲处理，不在此减半
                if (troll.getCurrentSkillType() == SkillType.DOOM_SPRINT) return;
                float scale = ShadowArmorHelper.getSkillScale(player, false);
                if (scale < 1.0F) {
                    event.setAmount(event.getAmount() * scale);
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
         * 每刻：
         * <ul>
         *   <li>穿着全套暗影免疫护甲时每秒消耗耐久（免疫的代价）。</li>
         *   <li>完全免疫暗影伤害时自动清除暗影腐蚀 Debuff。</li>
         * </ul>
         */
        @SubscribeEvent
        public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
            if (event.phase != TickEvent.Phase.END) return;
            Player player = event.player;
            if (player.level().isClientSide()) return;

            // 暗影甲壳套装：仅在「暗影之日 + 完全免疫暗影伤害」期间，每 5 秒授予 力量 + 抗性提升，
            // 并作为代价消耗每件护甲 durability_per_interval 点耐久；非能力期间不消耗、不给予加成。
            if (player.tickCount % 100 == 0) {
                if (wearsFullShadowShellSet(player)
                        && ShadowArmorHelper.isFullyImmuneToShadow(player)
                        && ShadowDayHelper.isShadowSunActive(player)) {
                    int dur = ModConfigs.ARMOR_BONUS_EFFECT_DURATION.get();
                    int strLvl = ModConfigs.ARMOR_BONUS_STRENGTH_LEVEL.get();
                    int resLvl = ModConfigs.ARMOR_BONUS_RESISTANCE_LEVEL.get();
                    if (strLvl > 0) {
                        MobEffectInstance str = player.getEffect(MobEffects.DAMAGE_BOOST);
                        if (str == null || str.getAmplifier() < strLvl - 1)
                            player.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, dur, strLvl - 1, false, false, true));
                    }
                    if (resLvl > 0) {
                        MobEffectInstance res = player.getEffect(MobEffects.DAMAGE_RESISTANCE);
                        if (res == null || res.getAmplifier() < resLvl - 1)
                            player.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, dur, resLvl - 1, false, false, true));
                    }
                    ShadowArmorHelper.drainDurability(player, ModConfigs.ARMOR_BONUS_DURABILITY_PER_INTERVAL.get());
                }
            }

            // 完全免疫时清理暗影腐蚀 Debuff
            if (player.hasEffect(ModEffects.SHADOW_CORROSION.get())
                    && ShadowArmorHelper.isFullyImmuneToShadow(player)) {
                player.removeEffect(ModEffects.SHADOW_CORROSION.get());
            }
        }

        /**
         * 玩家重生事件：若重生的玩家曾参与过某个活跃 BOSS 战，记录为"最后重生的玩家"，
         * 供全员脱战时优先返还暗影之星。
         */
        @SubscribeEvent
        public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
            if (!(event.getEntity() instanceof ServerPlayer player)) return;
            ServerLevel level = player.serverLevel();
            UUID uuid = player.getUUID();
            for (AbyssalShadowTroll troll : AbyssalShadowTroll.getActiveBosses()) {
                if (!troll.isRemoved() && troll.level().dimension().equals(level.dimension())
                        && troll.wasEverEngaged(uuid)) {
                    troll.setLastRespawnedPlayer(uuid);
                }
            }
        }

        /**
         * 暗影凋灵剑击杀逻辑（合并后物品 etbw2:shadow_witherite_sword）：
         * <ul>
         *   <li>击杀怪物立即恢复生命（可与其他效果并存）。</li>
         *   <li>击杀 {@code etbw2:shadow_mobs} 标签内怪物时自动修复耐久（在当前基础上叠加，可与其他自动修复并存）。</li>
         *   <li>有概率附加暗影反伤（自我）；穿着完整暗影甲壳套装时可被完全免疫。</li>
         * </ul>
         */
        @SubscribeEvent
        public static void onLivingDeath(LivingDeathEvent event) {
            if (event.getEntity().level().isClientSide()) return;
            DamageSource src = event.getSource();
            if (!(src.getDirectEntity() instanceof Player player)) return;
            ItemStack weapon = player.getMainHandItem();
            if (!weapon.is(ModItems.SHADOW_WITHERITE_SWORD.get())) return;
            if (!player.isAlive()) return; // 反射致死后自身再次进入，直接跳过，避免递归

            LivingEntity victim = event.getEntity();

            // 击杀立即恢复生命
            player.heal(ModConfigs.SWORD_KILL_HEAL.get().floatValue());

            // 击杀 shadow_mobs 标签内怪物自动修复耐久（叠加，可与其他自动修复并存）
            if (victim.getType().is(ModTags.SHADOW_MOBS)) {
                int dmg = Math.max(0, weapon.getDamageValue() - ModConfigs.SWORD_KILL_REPAIR.get());
                weapon.setDamageValue(dmg);
            }

            // 概率附加暗影反伤；穿着完整暗影甲壳套装完全免疫
            if (!ShadowArmorHelper.isWearingShadowImmuneSet(player)
                    && player.getRandom().nextFloat() < ModConfigs.SWORD_REFLECT_CHANCE.get()) {
                player.hurt(ModDamageSources.shadowDamnation(player.level(), player),
                        ModConfigs.SWORD_REFLECT_DAMAGE.get().floatValue());
            }
        }

        private static boolean wearsFullShadowShellSet(Player player) {
            int c = 0;
            for (ItemStack s : player.getArmorSlots()) {
                if (s.is(ModItems.SHADOW_SHELL_HELMET.get()) || s.is(ModItems.SHADOW_SHELL_CHESTPLATE.get())
                        || s.is(ModItems.SHADOW_SHELL_LEGGINGS.get()) || s.is(ModItems.SHADOW_SHELL_BOOTS.get()))
                    c++;
            }
            return c == 4;
        }

        /**
         * 暗影凋灵剑 + 全套暗影甲壳 联动能力（合并后物品 etbw2:shadow_witherite_sword）：
         * <ul>
         *   <li>穿着全套暗影甲壳护甲时，使用暗影凋灵剑攻击任意生物，为被攻击者附加 10 秒「暗影腐蚀」。</li>
         *   <li>同时按本次造成伤害量的 1/2 比例，为玩家回复一次生命（可与吸血类附魔的回血叠加）。</li>
         * </ul>
         */
        @SubscribeEvent
        public static void onWitheriteSwordLinkage(LivingHurtEvent event) {
            LivingEntity target = event.getEntity();
            if (target.level().isClientSide()) return;
            // 排除自伤（如反伤等）
            if (event.getSource().getDirectEntity() instanceof Player player && player != target) {
                ItemStack weapon = player.getMainHandItem();
                if (!weapon.is(ModItems.SHADOW_WITHERITE_SWORD.get())) return;
                if (!wearsFullShadowShellSet(player)) return;

                // 为被攻击者附加 10 秒暗影腐蚀
                target.addEffect(new MobEffectInstance(
                        ModEffects.SHADOW_CORROSION.get(), 200, 0, false, true));

                // 按造成伤害量的 1/2 为玩家回血一次（吸血类附魔各自独立结算，可叠加）
                float heal = event.getAmount() * 0.5F;
                if (heal > 0.0F) {
                    player.heal(heal);
                }
            }
        }
    }
}
