package sfmod.etbw2_core.event;

import com.Polarice3.Goety.utils.SEHelper;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2_core.config.ModConfigs;
import sfmod.etbw2_core.effect.ShadowCorrosionEffect;


import java.util.List;
import java.util.UUID;

/**
 * 暗影聚晶法术逻辑 —— 所有6种聚晶的技能实现
 */
public class FocusSpellLogic {

    private static final Logger LOGGER = LoggerFactory.getLogger("etbw2:FocusSpellLogic");

    // ==================== 通用 ====================

    /**
     * 获取玩家手持暗影法杖是否过载
     */
    public static boolean isOverloaded(Player player) {
        return ShadowStaffHandler.isPlayerOverloaded(player);
    }

    /**
     * 从 Goety 消耗灵魂能量（使用官方 decreaseSouls，含灵魂折扣/事件/同步/图腾回退）
     * @return 是否成功消耗
     */
    public static boolean consumeGoetySoul(Player player, int amount) {
        if (!ModList.get().isLoaded("goety")) return true;
        try {
            // getSoulsAmount 同时检查 Arca 和灵魂图腾(Totem of Souls)
            if (SEHelper.getSoulsAmount(player, amount)) {
                // decreaseSouls 处理：折扣 → 触发事件 → Arca扣减+同步 → 图腾回退
                SEHelper.decreaseSouls(player, amount);
                return true;
            }
            return false;
        } catch (Exception e) {
            LOGGER.warn("Failed to consume Goety soul energy: {}", e.getMessage());
            return false;
        }
    }

    /**
     * 获取 Goety 灵魂量（仅Arca，不含图腾）
     */
    public static int getGoetySoul(Player player) {
        if (!ModList.get().isLoaded("goety")) return Integer.MAX_VALUE;
        try {
            return SEHelper.getSESouls(player);
        } catch (Exception e) {
            LOGGER.warn("Failed to get Goety soul energy: {}", e.getMessage());
            return 0;
        }
    }

    /**
     * 获取实际灵魂消耗（根据过载状态）
     */
    public static int getCost(int baseCost, int overloadCost, Player player) {
        return isOverloaded(player) ? overloadCost : baseCost;
    }

    // ==================== 墟壤聚晶：腐墟践踏 ====================

    /** 手持右键施法 —— 含灵魂检查，无debuff */
    public static void castRottenSoil(Level level, Player player) {
        int cost = getCost(ModConfigs.SOUL_COST_ROTTEN.get(), ModConfigs.SOUL_COST_ROTTEN.get(), player);
        if (!consumeGoetySoul(player, cost)) return;
        executeRottenSoil(level, player, false);
    }

    /** Goety法杖施法 —— 含debuff（Wither） */
    public static void castRottenSoilFromSpell(Level level, Player player) {
        int cost = getCost(ModConfigs.SOUL_COST_ROTTEN.get(), ModConfigs.SOUL_COST_ROTTEN.get(), player);
        if (!consumeGoetySoul(player, cost)) return;
        executeRottenSoil(level, player, true);
    }

    private static void executeRottenSoil(Level level, Player player, boolean applyDebuff) {
        boolean overload = isOverloaded(player);

        if (level instanceof ServerLevel sl) {
            if (overload) {
                // 过载：定点爆发——在脚下或准星处生成污染区
                Vec3 origin = player.position().add(0, 0.1, 0);
                spawnPollutionBurst(sl, origin);
                // 对附近敌人造成伤害
                AABB zone = new AABB(origin.x - 5, origin.y - 5, origin.z - 5,
                        origin.x + 5, origin.y + 5, origin.z + 5);
                for (LivingEntity e : sl.getEntitiesOfClass(LivingEntity.class, zone, e -> e != player && !e.isAlliedTo(player))) {
                    e.hurt(player.damageSources().magic(), 6f);
                    if (applyDebuff) {
                        e.addEffect(new MobEffectInstance(MobEffects.WITHER, 60, 0));
                    }
                }
            } else {
                // 基础：沿玩家视线方向生成污染路径
                Vec3 look = player.getLookAngle();
                Vec3 start = player.position().add(0, 0.1, 0);
                for (int i = 0; i < 8; i++) {
                    Vec3 pos = start.add(look.scale(i * 1.5));
                    spawnPollutionParticles(sl, pos);
                }
                // 路径终点小爆发
                Vec3 end = player.position().add(0, 0.1, 0).add(look.scale(12));
                spawnPollutionBurst(sl, end);
            }
        }
        player.getCooldowns().addCooldown(player.getUseItem().getItem(), 40); // 2秒冷却
    }

    private static void spawnPollutionParticles(ServerLevel level, Vec3 pos) {
        for (int i = 0; i < 8; i++) {
            level.sendParticles(ParticleTypes.SCULK_SOUL,
                    pos.x + (level.random.nextDouble() - 0.5) * 2,
                    pos.y + 0.1,
                    pos.z + (level.random.nextDouble() - 0.5) * 2,
                    1, 0, 0.05, 0, 0.02);
        }
    }

    private static void spawnPollutionBurst(ServerLevel level, Vec3 pos) {
        for (int i = 0; i < 20; i++) {
            double dx = (level.random.nextDouble() - 0.5) * 4;
            double dz = (level.random.nextDouble() - 0.5) * 4;
            level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME,
                    pos.x + dx, pos.y + level.random.nextDouble() * 2,
                    pos.z + dz, 1, 0, 0.02, 0, 0.05);
        }
        level.playSound(null, pos.x, pos.y, pos.z,
                SoundEvents.SCULK_BLOCK_BREAK, SoundSource.PLAYERS, 0.8f, 0.5f);
    }

    // ==================== 缚魂聚晶：幽黯囚笼 ====================

    /** 手持右键施法 —— 无debuff */
    public static void castSoulBind(Level level, Player player) {
        int cost = getCost(ModConfigs.SOUL_COST_CAGE.get(), ModConfigs.SOUL_COST_CAGE.get(), player);
        if (!consumeGoetySoul(player, cost)) return;
        executeSoulBind(level, player, false);
    }

    /** Goety法杖施法 —— 含debuff（MOVEMENT_SLOWDOWN + WITHER） */
    public static void castSoulBindFromSpell(Level level, Player player) {
        int cost = getCost(ModConfigs.SOUL_COST_CAGE.get(), ModConfigs.SOUL_COST_CAGE.get(), player);
        if (!consumeGoetySoul(player, cost)) return;
        executeSoulBind(level, player, true);
    }

    private static void executeSoulBind(Level level, Player player, boolean applyDebuff) {
        if (level instanceof ServerLevel sl) {
            boolean overload = isOverloaded(player);
            double radius = overload ? 15.0 : 5.0;

            Vec3 center = player.position().add(0, 0.5, 0);
            AABB cage = new AABB(center.x - radius, center.y - 3, center.z - radius,
                    center.x + radius, center.y + 3, center.z + radius);

            // 禁锢范围内敌人
            List<LivingEntity> targets = sl.getEntitiesOfClass(LivingEntity.class, cage,
                    e -> e != player && !e.isAlliedTo(player));
            for (LivingEntity e : targets) {
                if (applyDebuff) {
                    e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 100, 6)); // 强减速
                    e.addEffect(new MobEffectInstance(MobEffects.WITHER, 60, overload ? 1 : 0));
                }
                // 粒子：在目标周围显示牢笼
                for (int i = 0; i < 8; i++) {
                    sl.sendParticles(ParticleTypes.SOUL_FIRE_FLAME,
                            e.getX() + (sl.random.nextDouble() - 0.5) * 2,
                            e.getY() + sl.random.nextDouble() * e.getBbHeight(),
                            e.getZ() + (sl.random.nextDouble() - 0.5) * 2,
                            1, 0, 0, 0, 0);
                }
            }

            // 环形粒子效果
            for (int i = 0; i < 36; i++) {
                double angle = i * Math.PI * 2 / 36;
                double px = center.x + Math.cos(angle) * radius;
                double pz = center.z + Math.sin(angle) * radius;
                sl.sendParticles(ParticleTypes.SCULK_SOUL, px, center.y + 0.5, pz,
                        1, 0, 0, 0, 0.01);
            }

            sl.playSound(null, center.x, center.y, center.z,
                    SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.PLAYERS, 1.0f, 0.5f);
        }
        player.getCooldowns().addCooldown(player.getUseItem().getItem(), 60); // 3秒冷却
    }

    // ==================== 掠风聚晶：暗影冲撞 ====================

    public static void castWindSteal(Level level, Player player) {
        int cost = getCost(ModConfigs.SOUL_COST_SPRINT.get(), ModConfigs.SOUL_COST_SPRINT.get(), player);
        if (!consumeGoetySoul(player, cost)) return;
        executeWindSteal(level, player);
    }

    public static void castWindStealFromSpell(Level level, Player player) {
        int cost = getCost(ModConfigs.SOUL_COST_SPRINT.get(), ModConfigs.SOUL_COST_SPRINT.get(), player);
        if (!consumeGoetySoul(player, cost)) return;
        executeWindSteal(level, player);
    }

    private static void executeWindSteal(Level level, Player player) {
        boolean overload = isOverloaded(player);
        int duration = overload ? ModConfigs.SPRINT_DURATION_HIGH.get() * 20
                : ModConfigs.SPRINT_DURATION_BASE.get() * 20;

        player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, duration, overload ? 3 : 2));
        player.addEffect(new MobEffectInstance(MobEffects.JUMP, duration, overload ? 2 : 1));

        // 存储影盾数据到NBT（供碰撞检测使用）
        storeSpellData(player, "wind_steal", duration, overload);

        player.displayClientMessage(
                net.minecraft.network.chat.Component.translatable("message.etbw2.sprint.activated")
                        .withStyle(s -> s.withColor(0x9944FF)),
                true);

        if (level instanceof ServerLevel sl) {
            sl.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.ENDER_DRAGON_FLAP, SoundSource.PLAYERS, 0.8f, 1.5f);
        }
        player.getCooldowns().addCooldown(player.getUseItem().getItem(), duration + 20);
    }

    // ==================== 影盾聚晶：暗影护盾 ====================

    public static void castShadowShield(Level level, Player player) {
        int cost = getCost(ModConfigs.SOUL_COST_SHIELD.get(), ModConfigs.SOUL_COST_SHIELD.get(), player);
        if (!consumeGoetySoul(player, cost)) return;
        executeShadowShield(level, player);
    }

    public static void castShadowShieldFromSpell(Level level, Player player) {
        int cost = getCost(ModConfigs.SOUL_COST_SHIELD.get(), ModConfigs.SOUL_COST_SHIELD.get(), player);
        if (!consumeGoetySoul(player, cost)) return;
        executeShadowShield(level, player);
    }

    private static void executeShadowShield(Level level, Player player) {
        boolean overload = isOverloaded(player);
        int duration = overload ? ModConfigs.SHIELD_DURATION_HIGH.get() * 20
                : ModConfigs.SHIELD_DURATION_BASE.get() * 20;

        player.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, duration, 1));
        storeSpellData(player, "shadow_shield", duration, overload);

        player.displayClientMessage(
                net.minecraft.network.chat.Component.translatable("message.etbw2.shield.activated")
                        .withStyle(s -> s.withColor(0x9944FF)),
                true);

        if (level instanceof ServerLevel sl) {
            sl.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.PLAYERS, 1.0f, 0.6f);
        }
        player.getCooldowns().addCooldown(player.getUseItem().getItem(), duration + 20);
    }

    // ==================== 影奴聚晶：噬影召役 ====================

    public static void castShadowSlave(Level level, Player player) {
        int cost = getCost(ModConfigs.SOUL_COST_SUMMON.get(), ModConfigs.SOUL_COST_SUMMON.get(), player);
        if (!consumeGoetySoul(player, cost)) return;
        executeShadowSlave(level, player);
    }

    public static void castShadowSlaveFromSpell(Level level, Player player) {
        int cost = getCost(ModConfigs.SOUL_COST_SUMMON.get(), ModConfigs.SOUL_COST_SUMMON.get(), player);
        if (!consumeGoetySoul(player, cost)) return;
        executeShadowSlave(level, player);
    }

    private static void executeShadowSlave(Level level, Player player) {
        if (level instanceof ServerLevel sl) {
            boolean overload = isOverloaded(player);
            int count = overload ? 4 : 2;

            for (int i = 0; i < count; i++) {
                double angle = i * Math.PI * 2 / count;
                double dx = Math.cos(angle) * 3;
                double dz = Math.sin(angle) * 3;
                Vec3 spawnPos = player.position().add(dx, 1, dz);

                // 尝试召唤暗影仆从（使用模组自身实体或通用敌对生物）
                spawnShadowMinion(sl, spawnPos, player, overload);
            }

            sl.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.EVOKER_CAST_SPELL, SoundSource.PLAYERS, 0.8f, 0.3f);
        }
        player.getCooldowns().addCooldown(player.getUseItem().getItem(), 200); // 10秒冷却
    }

    private static void spawnShadowMinion(ServerLevel level, Vec3 pos, Player owner, boolean boosted) {
        // 使用凋零骷髅作为暗影仆从（LivingChangeTargetEvent 拦截友伤）
        LivingEntity minion = net.minecraft.world.entity.EntityType.WITHER_SKELETON.create(level);
        if (minion != null) {
            minion.setPos(pos);
            if (minion instanceof Mob mob) {
                mob.setPersistenceRequired();
                // 标记主人 UUID（ModEvents 用此标签拦截对主人及其友方的攻击）
                minion.getPersistentData().putUUID("ShadowMaster", owner.getUUID());
                // 寻找附近敌人作为初始目标
                AABB searchArea = new AABB(pos.x - 16, pos.y - 8, pos.z - 16,
                        pos.x + 16, pos.y + 8, pos.z + 16);
                List<LivingEntity> enemies = level.getEntitiesOfClass(LivingEntity.class, searchArea,
                        e -> e != owner && e.isAlive() && !e.isAlliedTo(owner)
                                && !isOwnedBy(e, owner)
                                && (e instanceof Mob || e instanceof Player));
                if (!enemies.isEmpty()) {
                    mob.setTarget(enemies.get(level.random.nextInt(enemies.size())));
                }
            }
            if (boosted) {
                minion.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, Integer.MAX_VALUE, 1));
                minion.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, Integer.MAX_VALUE, 1));
            }
            level.addFreshEntity(minion);

            // 粒子效果
            for (int j = 0; j < 10; j++) {
                level.sendParticles(ParticleTypes.SOUL,
                        pos.x + (level.random.nextDouble() - 0.5),
                        pos.y + level.random.nextDouble() * 2,
                        pos.z + (level.random.nextDouble() - 0.5),
                        2, 0.2, 0.2, 0.2, 0.05);
            }
        }
    }

    /** 检查实体是否属于指定玩家（驯服宠物等） */
    private static boolean isOwnedBy(LivingEntity entity, Player owner) {
        if (entity instanceof OwnableEntity ownable) {
            UUID petOwner = ownable.getOwnerUUID();
            return petOwner != null && petOwner.equals(owner.getUUID());
        }
        return false;
    }

    // ==================== 绝视聚晶：黯魂射线 ====================

    /**
     * 开始引导射线（手持聚晶右键）
     */
    public static void startBeam(Player player, ItemStack stack) {
        // 初始灵魂消耗
        int initCost = ModConfigs.SOUL_COST_BEAM_PER_SEC.get();
        if (!consumeGoetySoul(player, initCost)) {
            player.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable("message.etbw2.focus.no_soul")
                            .withStyle(s -> s.withColor(0xFF4444)), true);
            return;
        }
        boolean overload = isOverloaded(player);
        int maxDuration = overload ? ModConfigs.BEAM_DURATION_HIGH.get() * 20
                : ModConfigs.BEAM_DURATION_BASE.get() * 20;

        // 记录射线起始数据（方向每tick实时读取玩家朝向，不锁定）
        stack.getOrCreateTag().putLong("BeamStartTick", player.level().getGameTime());
        stack.getOrCreateTag().putInt("BeamMaxDuration", maxDuration);
        stack.getOrCreateTag().putBoolean("BeamOverloaded", overload);
    }

    /** 每Tick引导射线（手持聚晶——实时跟随玩家视野） */
    public static void tickBeam(Player player, ItemStack stack) {
        if (!stack.hasTag()) return;
        if (!(player.level() instanceof ServerLevel sl)) return;

        long startedTick = stack.getTag().getLong("BeamStartTick");
        int maxDuration = stack.getTag().getInt("BeamMaxDuration");
        long elapsed = player.level().getGameTime() - startedTick;

        // 时间到 → 强制停止
        if (elapsed >= maxDuration) {
            player.stopUsingItem();
            return;
        }

        // 每 5 tick 消耗灵魂（公式：soulPerSec * 5 / 20，如 64*5/20=16点/5tick=64/秒）
        int soulPerSec = ModConfigs.SOUL_COST_BEAM_PER_SEC.get();
        if (elapsed % 5 == 0) {
            int cost = Math.max(1, soulPerSec * 5 / 20);
            if (!consumeGoetySoul(player, cost)) {
                player.stopUsingItem();
                return;
            }
        }

        boolean overload = stack.getTag().getBoolean("BeamOverloaded");
        // 每tick读取玩家实时朝向，激光跟随视野
        float yaw = player.getYRot();
        float pitch = player.getXRot();

        // 计算射线方向
        float yawRad = yaw * ((float) Math.PI / 180f);
        float pitchRad = pitch * ((float) Math.PI / 180f);
        Vec3 dir = new Vec3(
                -Math.sin(yawRad) * Math.cos(pitchRad),
                -Math.sin(pitchRad),
                Math.cos(yawRad) * Math.cos(pitchRad)
        );

        double beamRange = 32;
        Vec3 start = player.getEyePosition();

        if (overload) {
            // 三束射线：中心+左右各偏转15度
            double spread = ModConfigs.BEAM_SPREAD_ANGLE.get() * Math.PI / 180;
            for (int b = -1; b <= 1; b++) {
                Vec3 beamDir = b == 0 ? dir : rotateY(dir, b * spread);
                fireBeam(sl, player, start, beamDir, beamRange, ModConfigs.BEAM_DAMAGE_HIGH.get(), true);
            }
        } else {
            fireBeam(sl, player, start, dir, beamRange, ModConfigs.BEAM_DAMAGE_BASE.get(), false);
        }
    }

    private static void fireBeam(ServerLevel level, Player player, Vec3 start, Vec3 dir,
                                  double range, double damage, boolean applyErosion) {
        // 射线粒子效果 + 伤害检测
        double step = 0.5;
        LivingEntity hitTarget = null;
        Vec3 hitPos = start;

        for (double d = 0; d < range; d += step) {
            Vec3 pos = start.add(dir.scale(d));
            level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME,
                    pos.x, pos.y, pos.z, 1, 0, 0, 0, 0);

            AABB check = new AABB(pos, pos).inflate(1.0);
            List<LivingEntity> targets = level.getEntitiesOfClass(LivingEntity.class, check,
                    e -> e != player && e.isAlive() && !e.isAlliedTo(player));
            if (!targets.isEmpty()) {
                hitTarget = targets.get(0);
                hitPos = pos;
                break;
            }
        }

        if (hitTarget != null) {
            hitTarget.hurt(player.damageSources().magic(), (float) damage);
            if (applyErosion) {
                // 过载光束：暗影腐蚀 II，5秒
                hitTarget.addEffect(ShadowCorrosionEffect.createInstance(1, 5 * 20));
            }
            // 命中粒子
            level.sendParticles(ParticleTypes.SOUL, hitPos.x, hitPos.y, hitPos.z,
                    10, 0.3, 0.3, 0.3, 0.1);
        }
    }

    /** 沿Y轴旋转方向向量 */
    private static Vec3 rotateY(Vec3 v, double angle) {
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);
        return new Vec3(v.x * cos - v.z * sin, v.y, v.x * sin + v.z * cos);
    }

    // ==================== 绝视聚晶：暗影法杖引导（用法杖NBT存储射线状态） ====================

    /**
     * 暗影仪式法杖右键施放绝视聚晶：开始/停止射线引导
     */
    public static void castBlindVisionFromStaff(Level level, Player player, ItemStack staff) {
        CompoundTag tag = staff.getOrCreateTag();
        if (tag.contains("BeamStartTick")) {
            // 正在引导中 → 停止
            stopBeamFromStaff(player, staff);
        } else {
            // 开始引导（方向每tick实时读取玩家朝向，不锁定）
            boolean overload = isOverloaded(player);
            int maxDuration = overload ? ModConfigs.BEAM_DURATION_HIGH.get() * 20
                    : ModConfigs.BEAM_DURATION_BASE.get() * 20;
            int soulCost = FocusSpellLogic.getCost(
                    ModConfigs.SOUL_COST_BEAM_PER_SEC.get(),
                    ModConfigs.SOUL_COST_BEAM_PER_SEC.get(), player);
            if (!consumeGoetySoul(player, soulCost)) {
                player.displayClientMessage(
                        net.minecraft.network.chat.Component.translatable("message.etbw2.focus.no_soul")
                                .withStyle(s -> s.withColor(0xFF4444)), true);
                return;
            }
            tag.putLong("BeamStartTick", level.getGameTime());
            tag.putInt("BeamMaxDuration", maxDuration);
            tag.putBoolean("BeamOverloaded", overload);
            player.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable("message.etbw2.beam.started")
                            .withStyle(s -> s.withColor(0x9944FF)), true);
        }
    }

    /** Tick 射线引导（用法杖NBT——实时跟随玩家视野） */
    public static void tickBeamFromStaff(Player player, ItemStack staff) {
        if (!(player.level() instanceof ServerLevel sl)) return;
        CompoundTag tag = staff.getTag();
        if (tag == null || !tag.contains("BeamStartTick")) return;

        long startedTick = tag.getLong("BeamStartTick");
        int maxDuration = tag.getInt("BeamMaxDuration");
        long elapsed = player.level().getGameTime() - startedTick;

        if (elapsed >= maxDuration) {
            stopBeamFromStaff(player, staff);
            return;
        }

        // 每 5 tick 检查一次灵魂消耗
        int soulPerSec = ModConfigs.SOUL_COST_BEAM_PER_SEC.get();
        if (elapsed % 5 == 0) {
            int cost = Math.max(1, soulPerSec * 5 / 20);
            if (!consumeGoetySoul(player, cost)) {
                stopBeamFromStaff(player, staff);
                return;
            }
        }

        boolean overload = tag.getBoolean("BeamOverloaded");
        // 每tick读取玩家实时朝向
        float yaw = player.getYRot();
        float pitch = player.getXRot();

        float yawRad = yaw * ((float) Math.PI / 180f);
        float pitchRad = pitch * ((float) Math.PI / 180f);
        Vec3 dir = new Vec3(
                -Math.sin(yawRad) * Math.cos(pitchRad),
                -Math.sin(pitchRad),
                Math.cos(yawRad) * Math.cos(pitchRad)
        );

        double beamRange = 32;
        Vec3 start = player.getEyePosition();

        if (overload) {
            double spread = ModConfigs.BEAM_SPREAD_ANGLE.get() * Math.PI / 180;
            for (int b = -1; b <= 1; b++) {
                Vec3 beamDir = b == 0 ? dir : rotateY(dir, b * spread);
                fireBeam(sl, player, start, beamDir, beamRange, ModConfigs.BEAM_DAMAGE_HIGH.get(), true);
            }
        } else {
            fireBeam(sl, player, start, dir, beamRange, ModConfigs.BEAM_DAMAGE_BASE.get(), false);
        }
    }

    /** 停止法杖射线引导 */
    public static void stopBeamFromStaff(Player player, ItemStack staff) {
        CompoundTag tag = staff.getTag();
        if (tag != null) {
            tag.remove("BeamStartTick");
            tag.remove("BeamMaxDuration");
            tag.remove("BeamOverloaded");
            if (tag.isEmpty()) staff.setTag(null);
        }
        player.displayClientMessage(
                net.minecraft.network.chat.Component.translatable("message.etbw2.beam.stopped")
                        .withStyle(s -> s.withColor(0x888888)), true);
    }

    // ==================== 绝视聚晶：Goety法杖引导（用玩家持久数据） ====================

    private static final String BEAM_START_TICK = "ShadowBeamStartTick";
    private static final String BEAM_OVERLOADED = "ShadowBeamOverloaded";

    /** Goety法杖开始引导射线 */
    public static void startBeamChannel(Player player) {
        // 初始灵魂消耗
        int soulCost = ModConfigs.SOUL_COST_BEAM_PER_SEC.get();
        if (!consumeGoetySoul(player, soulCost)) return;
        boolean overload = isOverloaded(player);
        player.getPersistentData().putLong(BEAM_START_TICK, player.level().getGameTime());
        player.getPersistentData().putBoolean(BEAM_OVERLOADED, overload);
    }

    /** Goety法杖每Tick引导（实时跟随玩家视野） */
    public static void tickBeamChannel(Player player, int useTick) {
        if (!(player.level() instanceof ServerLevel sl)) return;

        long startedTick = player.getPersistentData().getLong(BEAM_START_TICK);
        long elapsed = player.level().getGameTime() - startedTick;

        // 时间到自动停止
        int maxDuration = player.getPersistentData().getBoolean(BEAM_OVERLOADED)
                ? ModConfigs.BEAM_DURATION_HIGH.get() * 20
                : ModConfigs.BEAM_DURATION_BASE.get() * 20;
        if (elapsed >= maxDuration) return;

        // 每 tick 检查灵魂消耗
        int soulPerSec = ModConfigs.SOUL_COST_BEAM_PER_SEC.get();
        if (elapsed % 5 == 0) {
            int cost = Math.max(1, soulPerSec * 5 / 20);
            if (!consumeGoetySoul(player, cost)) {
                stopBeamChannel(player, useTick);
                return;
            }
        }

        boolean overload = player.getPersistentData().getBoolean(BEAM_OVERLOADED);
        // 每tick读取玩家实时朝向
        float yaw = player.getYRot();
        float pitch = player.getXRot();

        float yawRad = yaw * ((float) Math.PI / 180f);
        float pitchRad = pitch * ((float) Math.PI / 180f);
        Vec3 dir = new Vec3(
                -Math.sin(yawRad) * Math.cos(pitchRad),
                -Math.sin(pitchRad),
                Math.cos(yawRad) * Math.cos(pitchRad)
        );

        double beamRange = 32;
        Vec3 start = player.getEyePosition();

        if (overload) {
            double spread = ModConfigs.BEAM_SPREAD_ANGLE.get() * Math.PI / 180;
            for (int b = -1; b <= 1; b++) {
                Vec3 beamDir = b == 0 ? dir : rotateY(dir, b * spread);
                fireBeam(sl, player, start, beamDir, beamRange, ModConfigs.BEAM_DAMAGE_HIGH.get(), true);
            }
        } else {
            fireBeam(sl, player, start, dir, beamRange, ModConfigs.BEAM_DAMAGE_BASE.get(), false);
        }
    }

    /** Goety法杖停止引导 */
    public static void stopBeamChannel(Player player, int useTick) {
        player.getPersistentData().remove(BEAM_START_TICK);
        player.getPersistentData().remove(BEAM_OVERLOADED);
    }

    // ==================== NBT 法术数据存储 ====================

    private static final String SPELL_TAG = "ShadowSpellData";

    public static void storeSpellData(Player player, String spellId, int duration, boolean overload) {
        player.getPersistentData().putLong(SPELL_TAG + "_" + spellId + "_end",
                player.level().getGameTime() + duration);
        player.getPersistentData().putBoolean(SPELL_TAG + "_" + spellId + "_ol", overload);
    }

    public static boolean hasSpellActive(Player player, String spellId) {
        long endTick = player.getPersistentData().getLong(SPELL_TAG + "_" + spellId + "_end");
        return player.level().getGameTime() < endTick;
    }

    public static boolean isSpellOverloaded(Player player, String spellId) {
        return player.getPersistentData().getBoolean(SPELL_TAG + "_" + spellId + "_ol");
    }

    public static void clearSpellData(Player player, String spellId) {
        player.getPersistentData().remove(SPELL_TAG + "_" + spellId + "_end");
        player.getPersistentData().remove(SPELL_TAG + "_" + spellId + "_ol");
    }
}
