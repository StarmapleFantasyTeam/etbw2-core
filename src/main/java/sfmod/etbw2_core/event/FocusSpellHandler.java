package sfmod.etbw2_core.event;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.config.ModConfigs;
import sfmod.etbw2_core.effect.ShadowCorrosionEffect;

import java.util.List;

/**
 * 暗影聚晶持续效果处理器（不依赖 Goety）
 * - 影盾：受击反击 + 击退
 * - 掠风：疾跑碰撞伤害
 * - 绝视：射线引导逻辑
 * <p>
 * 通过 NBT 和标签检测 Goety 联动物品，避免直接引用 Goety 相关类。
 */
public class FocusSpellHandler {

    /** 绝视聚晶标签（对应 etbw2:beam_focus → [etbw2:focus_blind_vision]） */
    private static final TagKey<Item> BEAM_FOCUS = TagKey.create(Registries.ITEM,
            new ResourceLocation(ShadowLoom.MODID, "beam_focus"));

    // ==================== 影盾：受击反击 ====================

    @SubscribeEvent
    public void onPlayerHurt(LivingHurtEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (player.level().isClientSide()) return;
        if (event.getSource().getEntity() == null) return;

        if (!FocusSpellLogic.hasSpellActive(player, "shadow_shield")) return;

        boolean overload = FocusSpellLogic.isSpellOverloaded(player, "shadow_shield");
        boolean canCounter = player.getPersistentData().getLong("ShadowShield_LastCounter") <
                player.level().getGameTime();

        if (!canCounter) return;

        // 反击伤害
        if (event.getSource().getEntity() instanceof LivingEntity attacker && attacker.isAlive()) {
            attacker.hurt(player.damageSources().magic(), ModConfigs.SHIELD_DAMAGE.get().floatValue());

            if (overload) {
                // 暗影腐蚀 II，5秒
                attacker.addEffect(ShadowCorrosionEffect.createInstance(1, 5 * 20));

                double kb = ModConfigs.SHIELD_KNOCKBACK_HIGH.get() * 0.4;
                Vec3 dir = attacker.position().subtract(player.position()).normalize();
                attacker.push(dir.x * kb, 0.4, dir.z * kb);
            } else {
                double kb = ModConfigs.SHIELD_KNOCKBACK_BASE.get() * 0.4;
                Vec3 dir = attacker.position().subtract(player.position()).normalize();
                attacker.push(dir.x * kb, 0.2, dir.z * kb);
            }

            player.getPersistentData().putLong("ShadowShield_LastCounter",
                    player.level().getGameTime() + 10);

            player.level().playSound(null, player, SoundEvents.SHIELD_BLOCK,
                    SoundSource.PLAYERS, 1.0f, 1.0f);
        }
    }

    // ==================== 掠风：疾跑碰撞伤害 ====================

    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Player player = event.player;
        if (player.level().isClientSide()) return;

        // === 射线施法禁操：检测是否正在引导绝视聚晶 ===
        if (isPlayerCastingBeam(player)) {
            // 禁止水平移动
            player.setDeltaMovement(0, player.getDeltaMovement().y, 0);
            // 禁止跳跃
            player.setJumping(false);
        }

        // 疾跑碰撞检测
        if (FocusSpellLogic.hasSpellActive(player, "wind_steal")) {
            boolean overload = FocusSpellLogic.isSpellOverloaded(player, "wind_steal");
            double damage = overload ? ModConfigs.SPRINT_DAMAGE_HIGH.get()
                    : ModConfigs.SPRINT_DAMAGE_BASE.get();

            long lastHit = player.getPersistentData().getLong("WindSteal_LastHit");
            if (player.level().getGameTime() - lastHit < 10) return;

            if (player.isSprinting() && player.getDeltaMovement().length() > 0.3) {
                AABB hitbox = player.getBoundingBox().inflate(1.2);
                List<LivingEntity> targets = player.level().getEntitiesOfClass(LivingEntity.class, hitbox,
                        e -> e != player && e.isAlive() && !e.isAlliedTo(player));

                if (!targets.isEmpty()) {
                    LivingEntity target = targets.get(0);
                    target.hurt(player.damageSources().playerAttack(player), (float) damage);

                    if (overload) {
                        // 暗影腐蚀 I，5秒
                        target.addEffect(ShadowCorrosionEffect.createInstance(0, 5 * 20));
                        double kb = 0.8;
                        Vec3 dir = target.position().subtract(player.position()).normalize();
                        target.push(dir.x * kb, 0.4, dir.z * kb);
                    } else {
                        double kb = 0.4;
                        Vec3 dir = target.position().subtract(player.position()).normalize();
                        target.push(dir.x * kb, 0.2, dir.z * kb);
                    }

                    player.getPersistentData().putLong("WindSteal_LastHit", player.level().getGameTime());
                    player.level().playSound(null, player, SoundEvents.PLAYER_ATTACK_CRIT,
                            SoundSource.PLAYERS, 0.5f, 1.2f);
                }
            }
        }

        // 射线引导逻辑（手持聚晶）：通过标签检测，无 Goety 类依赖
        if (player.isUsingItem()) {
            ItemStack useStack = player.getUseItem();
            if (useStack.is(BEAM_FOCUS)) {
                FocusSpellLogic.tickBeam(player, useStack);
            }
        }

        // 暗影法杖射线引导：纯 NBT 检测（无 instanceof 依赖）
        ItemStack mainHand = player.getMainHandItem();
        if (mainHand.hasTag() && mainHand.getTag().contains("BeamStartTick")) {
            FocusSpellLogic.tickBeamFromStaff(player, mainHand);
        }
        ItemStack offHand = player.getOffhandItem();
        if (offHand.hasTag() && offHand.getTag().contains("BeamStartTick")) {
            FocusSpellLogic.tickBeamFromStaff(player, offHand);
        }

        // 检查法术是否过期
        checkSpellExpiry(player, "shadow_shield");
        checkSpellExpiry(player, "wind_steal");
    }

    private void checkSpellExpiry(Player player, String spellId) {
        if (!FocusSpellLogic.hasSpellActive(player, spellId)) {
            if (player.getPersistentData().getBoolean("ShadowSpell_was_" + spellId)) {
                player.displayClientMessage(
                        net.minecraft.network.chat.Component.translatable(
                                "message.etbw2." + (spellId.equals("shadow_shield") ? "shield" : "sprint") + ".expired")
                                .withStyle(s -> s.withColor(0x888888)),
                        true);
                player.getPersistentData().putBoolean("ShadowSpell_was_" + spellId, false);
                FocusSpellLogic.clearSpellData(player, spellId);
            }
        } else {
            player.getPersistentData().putBoolean("ShadowSpell_was_" + spellId, true);
        }
    }

    // ==================== 射线施法启动 ====================

    @SubscribeEvent
    public void onPlayerAttack(LivingAttackEvent event) {
        if (event.getEntity() instanceof Player player) {
            if (player.level().isClientSide()) return;
            if (!FocusSpellLogic.hasSpellActive(player, "shadow_shield")) return;

            if (event.getSource().getEntity() instanceof LivingEntity attacker) {
                double shieldRadius = player.getBbWidth() * ModConfigs.SHIELD_RADIUS_MULT.get();
                Vec3 shieldCenter = player.getEyePosition();
                double dist = attacker.getEyePosition().distanceTo(shieldCenter);

                if (dist <= shieldRadius && attacker.isAlive()) {
                    boolean overload = FocusSpellLogic.isSpellOverloaded(player, "shadow_shield");
                    attacker.hurt(player.damageSources().magic(), ModConfigs.SHIELD_DAMAGE.get().floatValue());

                    if (overload) {
                        // 暗影腐蚀 II，5秒
                        attacker.addEffect(ShadowCorrosionEffect.createInstance(1, 5 * 20));
                        double kb = ModConfigs.SHIELD_KNOCKBACK_HIGH.get() * 0.4;
                        Vec3 dir = attacker.position().subtract(player.position()).normalize();
                        attacker.push(dir.x * kb, 0.4, dir.z * kb);
                    } else {
                        double kb = ModConfigs.SHIELD_KNOCKBACK_BASE.get() * 0.4;
                        Vec3 dir = attacker.position().subtract(player.position()).normalize();
                        attacker.push(dir.x * kb, 0.2, dir.z * kb);
                    }

                    player.level().playSound(null, player, SoundEvents.SHIELD_BLOCK,
                            SoundSource.PLAYERS, 1.0f, 1.0f);
                }
            }
        }
    }

    // ==================== 射线施法禁操 ====================

    /**
     * 判断玩家是否正在引导绝视聚晶射线
     */
    private static boolean isPlayerCastingBeam(Player player) {
        // 手持聚晶引导中
        if (player.isUsingItem()) {
            ItemStack useStack = player.getUseItem();
            if (useStack.is(BEAM_FOCUS)) return true;
        }
        // 暗影法杖NBT射线引导中
        ItemStack mainHand = player.getMainHandItem();
        if (mainHand.hasTag() && mainHand.getTag().contains("BeamStartTick")) return true;
        ItemStack offHand = player.getOffhandItem();
        if (offHand.hasTag() && offHand.getTag().contains("BeamStartTick")) return true;
        return false;
    }

    /**
     * 射线施法期间禁止左键攻击/破坏
     */
    @SubscribeEvent
    public void onLeftClick(PlayerInteractEvent.LeftClickBlock event) {
        if (isPlayerCastingBeam(event.getEntity())) {
            event.setCanceled(true);
        }
    }
}
