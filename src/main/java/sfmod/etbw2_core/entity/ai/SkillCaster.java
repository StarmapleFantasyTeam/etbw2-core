package sfmod.etbw2_core.entity.ai;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;
import sfmod.etbw2_core.config.ModConfigs;
import sfmod.etbw2_core.effect.ShadowCorrosionEffect;
import sfmod.etbw2_core.entity.AbyssalOrbProjectile;
import sfmod.etbw2_core.entity.AbyssalShadowTroll;
import sfmod.etbw2_core.entity.AbyssalShadowTroll.TrollAnim;
import sfmod.etbw2_core.init.ModEntities;
import sfmod.etbw2_core.init.ModSounds;
import sfmod.etbw2_core.network.ModNetwork;
import sfmod.etbw2_core.util.ShadowArmorHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 渊影·黯噬巨魔 技能施放器（对齐 bossmod 最新实现 {@code sfmod.etbw2_core.world.combat.SkillCaster}）。
 * <p>
 * 由 BOSS 每服务端刻驱动 {@link #updateTick()}；技能内部状态（污染场 / 囚笼场 / 冲撞 / 射线 /
 * 旋爪 / 牵引 / 连偕）在此推进，BOSS 只负责调度（大招轮、busy 锁、动画与台词）。
 * <p>
 * 与 bossmod 的差异（保留本模组资产）：
 * <ul>
 *   <li>污染区 / 囚笼场改为本模组自持的 {@link FieldZone}，不依赖 bossmod 的 PollutionZone / CageField；</li>
 *   <li>渊影球使用本模组既有弹体 {@link AbyssalOrbProjectile}（暗影凋灵剑可拦截）；</li>
 *   <li>射线沿用本模组渲染器的 {@code skill_beam} 光束视觉（BOSS 侧 {@code isBeamActive()} 驱动）；</li>
 *   <li>震地拍击额外叠加本模组的相机震动（{@code ModNetwork#sendShakeToNear}）；</li>
 *   <li>腐蚀统一走本模组 {@link ShadowCorrosionEffect}；伤害按 {@link ShadowArmorHelper} 套装系数缩放。</li>
 * </ul>
 */
public final class SkillCaster {

    // ============ 冲撞参数（对齐 bossmod）：蓄力 1 秒后以 15 格/秒直线冲出，总位移封顶 7 格 ============
    private static final int CHARGE_PREP_TICKS = 20;
    private static final double CHARGE_DISTANCE = 7.0D;
    private static final double CHARGE_SPEED_BLOCKS_PER_SEC = 15.0D;
    private static final int CHARGE_DASH_TICKS =
            (int) Math.ceil(CHARGE_DISTANCE / (CHARGE_SPEED_BLOCKS_PER_SEC / 20.0D));
    private static final int CHARGE_BUSY_TICKS = CHARGE_PREP_TICKS + CHARGE_DASH_TICKS;

    // ============ 黯影旋爪（仅二阶）============
    private static final int WHIRL_TICKS = 31;      // 1.5417s，与 whirlwind_claw 动画同步
    private static final float WHIRL_SHIELD = 4.0F; // 能量场护盾：抵消 4 点来袭伤害
    private static final float WHIRL_DAMAGE = 6.0F;

    // ============ 黯魂射线 ============
    private static final int BEAM_PREP_TICKS = 20;  // 1s 动画前摇（伤害判定在动画结束后才触发）
    private static final float BEAM_DAMAGE = 5.0F;  // 每秒 5 点暗影伤害
    private static final double BEAM_HALF_WIDTH = 0.75D;
    private static final double BEAM_RANGE = 64.0D;

    // ============ 渊影牵引 ============
    private static final int PULL_DRAG_TICKS = 60;  // 3 秒拖拽窗口（拖拽速度取自 ModConfigs.ABYSSAL_PULL_SPEED：
                                                    // 恒定定速，BOSS 全程追击补足接近距离）

    // ============ 场域（腐墟践踏 / 幽黯囚笼）============
    private static final int TRAMPLE_ZONE_INTERVAL = 10;
    private static final int TRAMPLE_PATH_TICKS = 3 * 20;

    private final AbyssalShadowTroll boss;
    /** 当前进行中的技能（供台词模组反射读取技能键）。 */
    private SkillType currentSkill = null;

    // 施法内部状态
    private boolean hoverPaused = false;
    private int tramplePathTicks = 0;
    private int chargePrepTicks = 0;
    private int chargeTicks = 0;
    private double chargeDistanceRemaining = 0.0D;
    private Vec3 chargeDir = Vec3.ZERO;
    private ServerPlayer chargeTarget = null;
    private boolean chargeEnhanced = false;
    private boolean comboPending = false;
    private int beamPrep = 0;
    private int beamTicks = 0;
    private int beamCount = 1;
    private int whirlTicks = 0;
    private float whirlShield = 0.0F;
    private ServerPlayer pullTarget = null;
    private int pullTicks = 0;
    private boolean pullBroken = false;

    /** 存活中的场域（践踏污染区 / 囚笼场）。 */
    private final List<FieldZone> zones = new ArrayList<>();

    public SkillCaster(AbyssalShadowTroll boss) {
        this.boss = boss;
    }

    // ============ 大招执行入口（BOSS 调度调用）============

    /**
     * 释放技能：返回 busy 时长（刻），并播放动画与台词。
     * 调用方负责「不可连续」池逻辑与 ultTicks 归零时机。
     */
    public int beginSkill(SkillType skill, ServerPlayer target) {
        this.currentSkill = skill;
        int busy = 0;
        switch (skill) {
            case ROTTEN_STOMP -> {
                // 践踏无独立动画资源 → 复用 skill_slam（跺地）作起手，之后继续追击播 moving
                boss.playTrollAnim(TrollAnim.SKILL_SLAM);
                spawnTrampleZone(true);
                tramplePathTicks = TRAMPLE_PATH_TICKS;
                busy = 21;
                playSkillSound(ModSounds.TROLL_ROTTEN_STOMP.get());
            }
            case GLOOM_CAGE -> {
                // 囚笼无独立动画资源 → 复用 skill_summon（抬手）作起手
                boss.playTrollAnim(TrollAnim.SKILL_SUMMON);
                spawnCageZone();
                busy = 40;
                playSkillSound(ModSounds.TROLL_GLOOM_CAGE.get());
            }
            case DOOM_SPRINT -> {
                boss.playTrollAnim(TrollAnim.SKILL_SPRINT);
                startCharge(target, false);
                busy = CHARGE_BUSY_TICKS;
                playSkillSound(ModSounds.TROLL_DOOM_SPRINT.get());
            }
            case SHADOW_SUMMON -> {
                boss.playTrollAnim(TrollAnim.SKILL_SUMMON);
                startSummon();
                busy = 40;
                playSkillSound(ModSounds.TROLL_SHADOW_SUMMON.get());
            }
            case GLOOM_BEAM -> {
                boss.playTrollAnim(TrollAnim.SKILL_BEAM);
                startBeam(target);
                busy = BEAM_PREP_TICKS + beamTicks;
                playSkillSound(ModSounds.TROLL_GLOOM_BEAM.get());
            }
            case GROUND_SMASH -> {
                boss.playTrollAnim(TrollAnim.SKILL_SLAM);
                groundSlam();
                busy = 21; // 1.0417s 动画同步
                playSkillSound(ModSounds.TROLL_GROUND_SMASH.get());
            }
            case ABYSSAL_PULL -> {
                boss.playTrollAnim(TrollAnim.SKILL_PULL);
                startPull(target);
                busy = BEAM_PREP_TICKS + PULL_DRAG_TICKS + 20; // 前摇 1s + 拖拽 3s + 衔接缓冲
            }
            case skill_combo_smash -> {
                boss.playTrollAnim(TrollAnim.SKILL_SPRINT);
                comboPending = true; // 冲撞结束后按概率衔接单次挥爪
                startCharge(target, true); // 增强冲撞（二阶形态）
                busy = CHARGE_BUSY_TICKS;
                playSkillSound(ModSounds.TROLL_DOOM_SPRINT.get());
            }
            case ABYSSAL_ORB -> {
                // Blockbench 源无 skill_orb → 复用 skill_beam 前推动作
                boss.playTrollAnim(TrollAnim.SKILL_BEAM);
                fireOrbs(target);
                busy = 0; // 球不锁：弹体独立追踪，不占用大招轮
                playSkillSound(ModSounds.TROLL_GROUND_SMASH.get());
            }
            case WHIRLWIND_CLAW -> {
                boss.playTrollAnim(TrollAnim.WHIRLWIND_CLAW);
                startWhirl();
                busy = WHIRL_TICKS;
                playSkillSound(ModSounds.TROLL_GROUND_SMASH.get());
            }
            default -> {
            }
        }
        return busy;
    }

    /** 当前技能对应的台词模组技能键（供 etbw2-boss-dialogs 反射读取）。 */
    public String currentSkillDialogKey() {
        if (currentSkill == null) return null;
        return switch (currentSkill) {
            case ROTTEN_STOMP -> "ROTTEN_STOMP";
            case GLOOM_CAGE -> "GLOOM_CAGE";
            case DOOM_SPRINT -> "DOOM_SPRINT";
            case SHADOW_SUMMON -> "SHADOW_SUMMON";
            case GLOOM_BEAM -> "GLOOM_BEAM";
            case GROUND_SMASH -> "GROUND_SMASH";
            case ABYSSAL_PULL -> "ABYSSAL_PULL";
            case skill_combo_smash -> "skill_combo_smash";
            case ABYSSAL_CLAW -> "ABYSSAL_CLAW";
            case WHIRLWIND_CLAW -> "ABYSSAL_CLAW"; // 台词表无独立键，复用黯影挥爪
            case ABYSSAL_ORB -> null;              // 台词表无键，不播报
        };
    }

    public SkillType currentSkillType() {
        return this.currentSkill;
    }

    /** 技能演出结束（busy 归零）时清空当前技能，避免残留技能键影响后续伤害判定与台词。 */
    public void clearCurrentSkill() {
        this.currentSkill = null;
    }

    /** 每服务端刻推进技能内部状态。 */
    public void updateTick() {
        if (tramplePathTicks > 0) {
            tramplePathTicks--;
            if (tramplePathTicks % TRAMPLE_ZONE_INTERVAL == 0) {
                spawnTrampleZone(false);
            }
        }
        if (chargeTicks > 0) {
            tickCharge();
        }
        if (beamPrep > 0) {
            beamPrep--;
        } else if (beamTicks > 0) {
            beamTicks--;
            tickBeamDamage();
            if (beamTicks == 0) {
                boss.setBeamActive(false);
            }
        }
        // 射线结束清 hoverPaused（bossmod：startBeam 置 true 后此前无复位 → 常驻站桩）
        if (beamPrep <= 0 && beamTicks <= 0 && hoverPaused && chargeTicks <= 0 && pullTarget == null) {
            hoverPaused = false;
        }
        if (whirlTicks > 0) {
            tickWhirl();
        }
        if (pullTarget != null) {
            tickPull();
        }
        tickZones();
    }

    /** 死亡 / 重置时中断一切技能内部状态（BOSS 实体调用）。 */
    public void cancelAll() {
        tramplePathTicks = 0;
        chargePrepTicks = 0;
        chargeTicks = 0;
        chargeDistanceRemaining = 0.0D;
        beamPrep = 0;
        beamTicks = 0;
        whirlTicks = 0;
        whirlShield = 0;
        if (pullTarget != null) {
            releasePullLock(pullTarget);
        }
        pullTarget = null;
        pullTicks = 0;
        pullBroken = false;
        comboPending = false;
        hoverPaused = false;
        boss.setBeamActive(false);
        zones.clear();
    }

    public boolean isHoverPaused() {
        return hoverPaused || chargePrepTicks > 0 || chargeTicks > 0 || pullTarget != null;
    }

    /** 黯影旋爪能量场护盾：吸收 4 点来袭伤害（持续至技能结束）。 */
    public float shieldFilter(float amount) {
        if (whirlShield > 0.0F) {
            float absorbed = Math.min(whirlShield, amount);
            whirlShield -= absorbed;
            return amount - absorbed;
        }
        return amount;
    }

    // ============ 1 腐墟践踏（路径污染）============

    private void spawnTrampleZone(boolean main) {
        ServerLevel level = (ServerLevel) boss.level();
        BlockPos foot = boss.blockPosition();
        double radius = boss.getBodyRadius() + 2.0D;
        int life = 10 * 20;
        zones.add(new FieldZone(level, foot, radius, life, 20, 2.0F, 0, false, main));
        if (main) {
            level.sendParticles(ParticleTypes.REVERSE_PORTAL,
                    foot.getX() + 0.5D, foot.getY() + 0.3D, foot.getZ() + 0.5D,
                    40, radius * 0.6D, 0.4D, radius * 0.6D, 0.06D);
        }
    }

    // ============ 2 幽黯囚笼 ============

    private void spawnCageZone() {
        ServerLevel level = (ServerLevel) boss.level();
        BlockPos center = boss.blockPosition();
        boolean p2 = boss.getStage() == 2;
        int interval = (p2 ? 2 : 5) * 20;
        int life = (p2 ? 20 : 30) * 20;
        zones.add(new FieldZone(level, center, 20.0D, life, interval, 4.0F, 0, true, true));
        level.sendParticles(ParticleTypes.PORTAL,
                center.getX() + 0.5D, center.getY() + 6.0D, center.getZ() + 0.5D,
                60, 18.0D, 8.0D, 18.0D, 0.05D);
    }

    // ============ 3 / 9 殛蚀冲撞 & 冲爪连偕 ============

    private void startCharge(ServerPlayer target, boolean enhanced) {
        chargeTarget = target;
        chargeEnhanced = enhanced;
        chargePrepTicks = CHARGE_PREP_TICKS;
        chargeTicks = CHARGE_DASH_TICKS;
        chargeDistanceRemaining = CHARGE_DISTANCE;
        Vec3 look = boss.getViewVector(1.0F);
        chargeDir = look.horizontalDistanceSqr() < 1.0E-4D ? new Vec3(1, 0, 0) : look.normalize();
        chargeDir = new Vec3(chargeDir.x, 0, chargeDir.z).normalize();
        hoverPaused = true;
        boss.getNavigation().stop();
    }

    private void tickCharge() {
        if (chargePrepTicks > 0) {
            chargePrepTicks--;
            // 蓄力阶段：脚下汇聚紫色粒子做预警
            ServerLevel level = (ServerLevel) boss.level();
            if (level.random.nextInt(2) == 0) {
                double a = level.random.nextDouble() * Math.PI * 2.0D;
                double r = boss.getBodyRadius() * 0.8D;
                level.sendParticles(ParticleTypes.REVERSE_PORTAL,
                        boss.getX() + Math.cos(a) * r, boss.getY() + 0.2D, boss.getZ() + Math.sin(a) * r,
                        2, 0.15D, 0.05D, 0.15D, 0.02D);
            }
            return;
        }
        chargeTicks--;
        double stepDistance = Math.min(CHARGE_SPEED_BLOCKS_PER_SEC / 20.0D, chargeDistanceRemaining);
        Vec3 step = chargeDir.scale(stepDistance);

        ServerLevel level = (ServerLevel) boss.level();
        breakBlocksAlongCharge(level, step);

        Vec3 before = boss.position();
        boss.move(MoverType.SELF, step);
        double moved = boss.position().distanceTo(before);
        if (moved < step.length() * 0.25D) {
            endCharge(); // 撞墙自然停止
            return;
        }
        chargeDistanceRemaining -= moved;

        double hitRadius = boss.getBodyRadius() + 2.5D;
        if (chargeTarget != null && chargeTarget.isAlive()
                && boss.distanceToSqr(chargeTarget) < hitRadius * hitRadius) {
            if (chargeTarget.isBlocking()) {
                // 格挡：反弹 6 点伤害并停止
                boss.hurt(chargeTarget.damageSources().mobAttack(chargeTarget), 6.0F);
                boss.bossKb(chargeTarget);
                endCharge();
                return;
            }
            float dmg = chargeEnhanced ? 12.0F : (boss.getStage() == 1 ? 8.0F : 12.0F);
            dmg *= ShadowArmorHelper.getSkillScale(chargeTarget, false);
            if (dmg > 0.0F && chargeTarget.hurt(boss.damageSources().mobAttack(boss), dmg)) {
                boss.bossKb(chargeTarget);
            }
            endCharge();
            return;
        }
        if (chargeTicks <= 0 || chargeDistanceRemaining <= 1.0E-4D) {
            endCharge();
        }
    }

    /** 破坏冲撞路径上的可破坏方块（无掉落物）。 */
    private void breakBlocksAlongCharge(ServerLevel level, Vec3 step) {
        for (BlockPos probe : new BlockPos[]{
                boss.blockPosition(),
                boss.blockPosition().offset((int) Math.signum(step.x), 0, (int) Math.signum(step.z))}) {
            BlockState state = level.getBlockState(probe);
            if (state.isAir() || state.getDestroySpeed(level, probe) < 0.0F
                    || state.is(Blocks.BEDROCK) || state.is(Blocks.BARRIER)
                    || state.is(Blocks.STRUCTURE_BLOCK) || state.is(Blocks.STRUCTURE_VOID)) {
                continue;
            }
            level.destroyBlock(probe, false);
            level.sendParticles(ParticleTypes.REVERSE_PORTAL,
                    probe.getX() + 0.5D, probe.getY() + 0.5D, probe.getZ() + 0.5D,
                    4, 0.3D, 0.3D, 0.3D, 0.05D);
        }
    }

    private void endCharge() {
        chargePrepTicks = 0;
        chargeTicks = 0;
        chargeDistanceRemaining = 0.0D;
        hoverPaused = false;
        // 冲爪连偕：增强冲撞结束后按概率衔接黯影挥爪
        if (comboPending) {
            comboPending = false;
            ServerLevel level = (ServerLevel) boss.level();
            if (boss.getStage() == 2 && level.random.nextDouble() < ModConfigs.COMBO_SMASH_CLAW_CHANCE.get()) {
                if (chargeTarget != null && chargeTarget.isAlive()
                        && boss.distanceToSqr(chargeTarget) < 12.0D * 12.0D) {
                    boss.meleeClawHit(chargeTarget, false);
                }
            }
        }
        chargeTarget = null;
    }

    // ============ 4 冥影召役 ============

    /**
     * 技能4入口。二阶段第一批召唤完成后立即给 BOSS 套绝对无敌影盾，
     * 第二批由 BOSS 实体的 tickWardShield 在 6 秒后调用 {@link #spawnSecondWave()} 触发。
     */
    private void startSummon() {
        boolean p2 = boss.getStage() == 2;
        spawnWeavers(p2);
        // 一阶段：移除暗影漩涡召唤，仅编织者；无护盾，BOSS 持续移动攻击（保持默认追击）。
        if (!p2) {
            spawnSummonParticles();
            return;
        }
        // 二阶段第一批：额外召唤 2 个暗影漩涡 + 套绝对无敌影盾
        spawnVortexes(2);
        spawnSummonParticles();
        boss.activateWardShield();
    }

    /** 二阶段第二批（由 BOSS 影盾倒计时触发）：同样召唤编织者 + 2 漩涡，不再重复上盾。 */
    public void spawnSecondWave() {
        if (boss.getStage() != 2 || boss.isDeadOrDying()) return;
        spawnWeavers(true);
        spawnVortexes(2);
        spawnSummonParticles();
    }

    /** 召唤暗影编织者。一阶段 20 血/无攻击加成；二阶段 30 血/攻击 +40%。 */
    private void spawnWeavers(boolean p2) {
        ServerLevel level = (ServerLevel) boss.level();
        BlockPos origin = boss.blockPosition();
        int weaverCount = p2 ? 8 : 6;
        double weaverHealth = p2 ? 30.0D : 20.0D;
        EntityType<?> shadowType = ForgeRegistries.ENTITY_TYPES.getValue(
                new ResourceLocation("shadowlands", "shadow"));

        for (int i = 0; i < weaverCount; i++) {
            Mob minion = null;
            if (shadowType != null) {
                var created = shadowType.create(level);
                if (created instanceof Mob m) minion = m;
                else if (created != null) created.discard();
            }
            if (minion == null) continue;

            double a = level.random.nextDouble() * Math.PI * 2.0D;
            double r = boss.getBodyRadius() + 1.0D + level.random.nextDouble() * 4.0D;
            minion.moveTo(origin.getX() + 0.5D + Math.cos(a) * r,
                    origin.getY() + 1.0D, origin.getZ() + 0.5D + Math.sin(a) * r,
                    level.random.nextFloat() * 360.0F, 0.0F);
            minion.setPersistenceRequired();
            var maxHp = minion.getAttribute(Attributes.MAX_HEALTH);
            if (maxHp != null) {
                maxHp.setBaseValue(weaverHealth);
                minion.setHealth((float) weaverHealth);
            }
            var atk = minion.getAttribute(Attributes.ATTACK_DAMAGE);
            if (atk != null && p2) {
                // 二阶段：攻击力 +40%（乘算基准值），取代旧的固定 +2.0 加成
                atk.setBaseValue(atk.getBaseValue() * 1.4D);
            }
            // 标记归属 BOSS（防互殴 / 防攻击 BOSS，见 ModEvents#onLivingChangeTarget）
            minion.getPersistentData().putUUID("ShadowBoss", boss.getUUID());
            // 二阶段召唤的单位永久存在（不衰减），破盾方式为击杀全部召唤小怪
            if (p2) minion.getPersistentData().putBoolean("WardMinion", true);
            level.addFreshEntity(minion);
            boss.registerMinion(minion);
        }
    }

    /** 召唤指定数量的 Born in Chaos 暗影漩涡（缺模组安全跳过）。 */
    private void spawnVortexes(int count) {
        ServerLevel level = (ServerLevel) boss.level();
        BlockPos origin = boss.blockPosition();
        for (int i = 0; i < count; i++) {
            spawnVortex(level, origin);
        }
    }

    /** 召唤视觉：紫色漩涡粒子。 */
    private void spawnSummonParticles() {
        ServerLevel level = (ServerLevel) boss.level();
        BlockPos origin = boss.blockPosition();
        for (int k = 0; k < 10; k++) {
            level.sendParticles(ParticleTypes.REVERSE_PORTAL,
                    origin.getX() + 0.5D + (level.random.nextDouble() - 0.5D) * 6,
                    origin.getY() + 0.5D + level.random.nextDouble() * 2.5D,
                    origin.getZ() + 0.5D + (level.random.nextDouble() - 0.5D) * 6,
                    1, 0.0D, 0.5D, 0.0D, 0.05D);
        }
    }

    /**
     * Born in Chaos 暗影漩涡：{@code born_in_chaos_v1:dark_vortex}。
     * 按注册名查询，缺联动模组时安全跳过；与普通仆从同样打标归属 BOSS（同衰减 / 同死清）。
     */
    private void spawnVortex(ServerLevel level, BlockPos origin) {
        EntityType<?> vortexType = ForgeRegistries.ENTITY_TYPES.getValue(
                new ResourceLocation("born_in_chaos_v1", "dark_vortex"));
        if (vortexType == null) return;
        var created = vortexType.create(level);
        if (!(created instanceof Mob mob)) {
            if (created != null) created.discard();
            return;
        }
        double a = level.random.nextDouble() * Math.PI * 2.0D;
        mob.moveTo(origin.getX() + 0.5D + Math.cos(a) * 4.0D,
                origin.getY() + 1.0D, origin.getZ() + 0.5D + Math.sin(a) * 4.0D,
                level.random.nextFloat() * 360.0F, 0.0F);
        mob.setPersistenceRequired();
        var maxHp = mob.getAttribute(Attributes.MAX_HEALTH);
        if (maxHp != null) {
            maxHp.setBaseValue(20.0D);
            mob.setHealth(20.0F);
        }
        mob.getPersistentData().putUUID("ShadowBoss", boss.getUUID());
        // 二阶段漩涡同样永久存在（不衰减）
        mob.getPersistentData().putBoolean("WardMinion", true);
        level.addFreshEntity(mob);
        boss.registerMinion(mob);
    }

    // ============ 5 黯魂射线 ============
    private void startBeam(ServerPlayer target) {
        beamPrep = BEAM_PREP_TICKS;
        beamCount = boss.getStage() == 1 ? 1 : 3;
        beamTicks = boss.getStage() == 1 ? 60 : 120;
        // 施放瞬间把朝向对准目标（后续追击中 BOSS 转向时光束实时跟随其朝向）
        if (target != null) {
            boss.setYRot((float) Math.toDegrees(Math.atan2(
                    -(target.getX() - boss.getX()), target.getZ() - boss.getZ())));
        }
        hoverPaused = true;
        // 同步光束总时长（前摇 + 持续），供客户端高配光束做释放/收缩缩放动画
        boss.startBeamVisual(BEAM_PREP_TICKS + beamTicks);
    }

    private void tickBeamDamage() {
        ServerLevel level = (ServerLevel) boss.level();
        if (level.getGameTime() % 20 != 0) return;
        for (int i = 0; i < beamCount; i++) {
            float offset = beamCount > 1 ? (i - (beamCount - 1) / 2.0F) * 20.0F : 0.0F;
            beamHitAlong(boss.getYRot() + offset);
        }
    }

    private void beamHitAlong(float yaw) {
        ServerLevel level = (ServerLevel) boss.level();
        double rad = Math.toRadians(yaw);
        Vec3 dir = new Vec3(-Math.sin(rad), 0, Math.cos(rad));
        for (ServerPlayer p : level.players()) {
            if (p.isSpectator() || !p.isAlive()) continue;
            Vec3 to = p.position().add(0, p.getBbHeight() * 0.5D, 0).subtract(boss.position());
            double proj = to.x * dir.x + to.z * dir.z;
            if (proj < 1.0D || proj > BEAM_RANGE) continue;
            if (to.subtract(dir.scale(proj)).horizontalDistanceSqr() > BEAM_HALF_WIDTH * BEAM_HALF_WIDTH) continue;
            float dmg = BEAM_DAMAGE * ShadowArmorHelper.getSkillScale(p, false);
            if (dmg > 0.0F && p.hurt(boss.damageSources().mobAttack(boss), dmg)
                    && !ShadowArmorHelper.isWearingShadowImmuneSet(p)) {
                p.addEffect(ShadowCorrosionEffect.createInstance(0, 5 * 20));
            }
        }
    }

    // ============ 7 渊影牵引 ============

    private void startPull(ServerPlayer target) {
        pullTarget = target;
        pullBroken = false;
        pullTicks = PULL_DRAG_TICKS;
        if (target != null) {
            // 本模组联动（bossmod 无此机制，保留）：起手时目标距离 > 阈值且佩戴高阶暗影护身符 → 直接挣脱
            if (ShadowArmorHelper.getShadowAmuletLevel(target) >= ModConfigs.AMULET_EXEMPT_LEVEL.get()
                    && target.distanceTo(boss) > ModConfigs.ABYSSAL_PULL_EXEMPT_DISTANCE.get()) {
                notifyPullEscaped(target);
                pullBroken = true;
                hoverPaused = false;
                return;
            }
            boss.trackPull(target.getUUID());
            // 绝对禁锢：牵引期间禁止自主位移（缓慢，隐藏图标）
            target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,
                    PULL_DRAG_TICKS + 60, 5, false, false, true));
        }
        hoverPaused = true;
        boss.getNavigation().stop();
    }

    private void tickPull() {
        if (pullTarget == null) return;
        ServerPlayer p = pullTarget;
        if (pullBroken || !p.isAlive() || p.isSpectator() || p.isCreative()) {
            finishPull(true);
            return;
        }
        if (pullTicks > 0) {
            pullTicks--;
            Vec3 to = boss.position().subtract(p.position());
            double h = Math.sqrt(to.x * to.x + to.z * to.z);
            if (h < boss.getBodyRadius() + ModConfigs.ABYSSAL_PULL_MELEE_RANGE.get()) {
                finishPull(false); // 已贴身：牵引完成
                return;
            }
            // 恒定定速拖拽（水平）
            double pull = ModConfigs.ABYSSAL_PULL_SPEED.get() / 20.0D;
            Vec3 dir = new Vec3(to.x / h, 0, to.z / h);
            p.setPos(p.getX() + dir.x * pull, p.getY(), p.getZ() + dir.z * pull);
            // 锁足：钳制水平速度 + 禁起跳
            Vec3 pv = p.getDeltaMovement();
            p.setDeltaMovement(pv.x * 0.1D, p.onGround() ? Math.min(0.0D, pv.y) : pv.y, pv.z * 0.1D);
            p.fallDistance = 0.0F;
            // 暗影锁链粒子：BOSS ↔ 玩家
            if (pullTicks % 2 == 0) {
                Vec3 from = boss.position().add(0, boss.getBbHeight() * 0.5D, 0);
                Vec3 to2 = p.position().add(0, p.getBbHeight() * 0.5D, 0);
                int seg = 12;
                for (int i = 0; i <= seg; i++) {
                    Vec3 pt = from.lerp(to2, i / (double) seg);
                    ((ServerLevel) boss.level()).sendParticles(ParticleTypes.REVERSE_PORTAL,
                            pt.x, pt.y, pt.z, 1, 0.0D, 0.01D, 0.0D, 0.0D);
                }
            }
            return;
        }
        finishPull(false);
    }

    private void finishPull(boolean interrupted) {
        ServerPlayer last = pullTarget;
        releasePullLock(last);
        pullTarget = null;
        hoverPaused = false;
        if (interrupted || last == null) {
            // 一阶瞬移脱牵：立即结束本技能、跳过衔接、下一轮重抽
            boss.interruptSkill();
            return;
        }
        // 未中断：二阶固定黯影挥爪，一阶 50/50 普攻或挥爪
        if (boss.getStage() == 2 || ((ServerLevel) boss.level()).random.nextBoolean()) {
            boss.meleeClawHit(last, false);
        } else {
            boss.meleeBasicHit(last, false);
        }
    }

    private void releasePullLock(Player player) {
        if (player == null) return;
        boss.untrackPull(player.getUUID());
        player.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
    }

    /** 挣脱牵引的提示与紫粒子（暗影护身符豁免 / 一阶瞬移脱离共用）。 */
    private void notifyPullEscaped(Player player) {
        player.sendSystemMessage(net.minecraft.network.chat.Component
                .translatable("message.etbw2.troll.pull_escaped")
                .withStyle(net.minecraft.ChatFormatting.LIGHT_PURPLE));
        ServerLevel sl = (ServerLevel) player.level();
        for (int i = 0; i < 20; i++) {
            sl.sendParticles(ParticleTypes.PORTAL,
                    player.getX() + (sl.random.nextDouble() - 0.5D) * 1.5D,
                    player.getY() + sl.random.nextDouble() * 2.0D,
                    player.getZ() + (sl.random.nextDouble() - 0.5D) * 1.5D,
                    1, 0.0D, 0.1D, 0.0D, 0.02D);
        }
    }

    /** 瞬移事件接入：返回是否应拦截（二阶封锁，一阶允许脱离）。 */
    public static boolean onPlayerTeleportAttempt(AbyssalShadowTroll boss, ServerPlayer player) {
        if (boss == null || player == null) return false;
        if (boss.getStage() == 2) return true; // 二阶：封锁瞬移道具
        // 一阶：允许瞬移脱离 → 牵引终止
        boss.breakActivePull();
        return false;
    }

    /** 外部（瞬移道具事件）请求中断当前牵引。 */
    public void breakActivePull() {
        this.pullBroken = true;
    }

    // ============ 6 震地拍击 ============

    /** 正前方左右各 20° 扇形（150 格边界内）8 点物理伤害 + 击飞 + 紫波纹 + 相机震动。 */
    private void groundSlam() {
        ServerLevel level = (ServerLevel) boss.level();
        Vec3 look = boss.getViewVector(1.0F);
        double llen = Math.sqrt(look.x * look.x + look.z * look.z);
        double fx = llen > 1.0E-4D ? look.x / llen : 0.0D;
        double fz = llen > 1.0E-4D ? look.z / llen : 1.0D;
        double cos20 = Math.cos(Math.toRadians(20.0D));
        double maxRange = ModConfigs.COMBAT_ARENA_RADIUS.get();

        for (ServerPlayer p : level.players()) {
            if (p.isSpectator() || !p.isAlive()) continue;
            double ox = p.getX() - boss.getX();
            double oz = p.getZ() - boss.getZ();
            double dist = Math.sqrt(ox * ox + oz * oz);
            if (dist > maxRange) continue;
            if (dist > boss.getBodyRadius() && (ox * fx + oz * fz) / dist < cos20) continue; // 扇形外
            float dmg = ModConfigs.GROUND_SMASH_DAMAGE.get().floatValue()
                    * ShadowArmorHelper.getSkillScale(p, false);
            if (dmg > 0.0F && p.hurt(boss.damageSources().mobAttack(boss), dmg)) {
                boss.bossKb(p);
                p.setDeltaMovement(p.getDeltaMovement().x, 0.5D, p.getDeltaMovement().z);
            }
        }

        // 本模组特效：落地冲击的相机震动（Cataclysm 式：半径内按距离平方衰减）
        ModNetwork.sendShakeToNear(level, boss.blockPosition(), maxRange,
                ModConfigs.GROUND_SMASH_SHAKE_AMPLITUDE.get(),
                ModConfigs.GROUND_SMASH_SHAKE_DURATION.get());

        double r = boss.getBodyRadius();
        level.sendParticles(ParticleTypes.REVERSE_PORTAL,
                boss.getX(), boss.getY() + 0.3D, boss.getZ(), 40,
                r * 0.8D, 0.4D, r * 0.8D, 0.25D);
    }

    // ============ 渊影球追击 ============

    private void fireOrbs(ServerPlayer primary) {
        ServerLevel level = (ServerLevel) boss.level();
        int count = boss.getStage() == 1 ? 1 : 3;
        List<ServerPlayer> candidates = new ArrayList<>();
        for (ServerPlayer p : level.players()) {
            if (p.isSpectator() || !p.isAlive()) continue;
            if (boss.position().distanceToSqr(p.position()) <= 150.0D * 150.0D) {
                candidates.add(p);
            }
        }
        for (int i = 0; i < count; i++) {
            ServerPlayer target = i == 0 ? primary
                    : (candidates.isEmpty() ? primary : candidates.get(level.random.nextInt(candidates.size())));
            if (target == null) continue;
            AbyssalOrbProjectile orb = new AbyssalOrbProjectile(level, boss);
            Vec3 origin = boss.position().add(0, boss.getBbHeight() * 0.35D, 0)
                    .add(boss.getViewVector(1.0F).scale(boss.getBodyRadius() + 1.0D));
            orb.setPos(origin.x, origin.y, origin.z);
            orb.setTarget(target);
            level.addFreshEntity(orb);
        }
    }

    // ============ 10 黯影旋爪（仅二阶）============

    private void startWhirl() {
        whirlTicks = WHIRL_TICKS;
        whirlShield = WHIRL_SHIELD;
        hoverPaused = false;
    }

    private void tickWhirl() {
        if (whirlTicks <= 0) return;
        whirlTicks--;
        // 1.54 秒内 3 次判定（≈ 每 10 刻一次）
        if (whirlTicks % 10 == 0 || whirlTicks == 0) {
            ServerLevel level = (ServerLevel) boss.level();
            double reach = boss.getBodyRadius() + 4.0D;
            for (ServerPlayer p : level.getEntitiesOfClass(ServerPlayer.class,
                    new AABB(boss.blockPosition()).inflate(reach + 1.0D))) {
                if (p.isSpectator() || !p.isAlive()) continue;
                if (p.distanceToSqr(boss) > reach * reach) continue;
                float dmg = WHIRL_DAMAGE * ShadowArmorHelper.getSkillScale(p, false);
                if (dmg > 0.0F && p.hurt(boss.damageSources().mobAttack(boss), dmg)
                        && !ShadowArmorHelper.isWearingShadowImmuneSet(p)) {
                    p.addEffect(ShadowCorrosionEffect.createInstance(0, 5 * 20));
                }
            }
            level.sendParticles(ParticleTypes.REVERSE_PORTAL,
                    boss.getX(), boss.getY() + 1.0D, boss.getZ(), 24,
                    reach * 0.7D, 2.2D, reach * 0.7D, 0.1D);
        }
        if (whirlTicks <= 0) {
            whirlShield = 0.0F;
            whirlTicks = 0;
        }
    }

    // ============ 场域（践踏污染区 / 囚笼场）============

    private void tickZones() {
        if (zones.isEmpty()) return;
        zones.removeIf(FieldZone::tick);
    }

    /** 一个简易的持续伤害场域（服务端自持，不依赖 bossmod 的 PollutionZone / CageField）。 */
    private final class FieldZone {
        private final ServerLevel level;
        private final BlockPos center;
        private final double radius;
        private final int damageInterval;
        private final float damage;
        private final int corrosionAmplifier;
        private final boolean fullImmune; // true → 穿暗影免疫套装时完全免疫
        private int life;
        private int nextDamageAt;

        FieldZone(ServerLevel level, BlockPos center, double radius, int life,
                  int damageInterval, float damage, int corrosionAmplifier,
                  boolean fullImmune, boolean immediate) {
            this.level = level;
            this.center = center.immutable();
            this.radius = radius;
            this.life = life;
            this.damageInterval = Math.max(1, damageInterval);
            this.damage = damage;
            this.corrosionAmplifier = corrosionAmplifier;
            this.fullImmune = fullImmune;
            this.nextDamageAt = immediate ? 0 : this.damageInterval;
        }

        /** @return true 表示本场域已结束，应被移除。 */
        boolean tick() {
            if (--life <= 0) return true;
            if (life % 4 == 0) {
                level.sendParticles(ParticleTypes.PORTAL,
                        center.getX() + 0.5D, center.getY() + 0.2D, center.getZ() + 0.5D,
                        6, radius * 0.5D, 0.3D, radius * 0.5D, 0.03D);
            }
            if (--nextDamageAt > 0) return false;
            nextDamageAt = damageInterval;
            AABB area = new AABB(center).inflate(radius);
            double cx = center.getX() + 0.5D, cz = center.getZ() + 0.5D;
            for (Player p : level.getEntitiesOfClass(Player.class, area)) {
                if (!p.isAlive() || p.isSpectator() || p.isCreative()) continue;
                double dx = p.getX() - cx;
                double dz = p.getZ() - cz;
                if (dx * dx + dz * dz > radius * radius) continue;
                float dmg = damage * ShadowArmorHelper.getSkillScale(p, fullImmune);
                if (dmg > 0.0F) p.hurt(level.damageSources().magic(), dmg);
                if (!ShadowArmorHelper.isWearingShadowImmuneSet(p)) {
                    p.addEffect(ShadowCorrosionEffect.createInstance(corrosionAmplifier, 5 * 20));
                }
            }
            return false;
        }
    }

    // ============ 供 BOSS 实体查询 ============

    /** 是否仍在冲撞技能流程中（包含 1 秒蓄力阶段）。 */
    public boolean isCharging() {
        return chargePrepTicks > 0 || chargeTicks > 0;
    }

    /** 是否已经进入实际冲刺段（蓄力结束后）。 */
    public boolean isChargeDashing() {
        return chargePrepTicks <= 0 && chargeTicks > 0;
    }

    public boolean isPulling() {
        return pullTarget != null;
    }

    /** 当前被牵引目标的 UUID（无牵引返回 null）。 */
    @javax.annotation.Nullable
    public UUID currentPullTargetUuid() {
        return pullTarget == null ? null : pullTarget.getUUID();
    }

    public boolean isWhirling() {
        return whirlTicks > 0;
    }

    /** 是否处于腐墟践踏技能期间（路径污染窗口内；供移动控制器判断是否允许继续追压）。 */
    public boolean isTrampling() {
        return tramplePathTicks > 0;
    }

    private void playSkillSound(net.minecraft.sounds.SoundEvent event) {
        if (event == null) return;
        boss.level().playSound(null, boss.blockPosition(), event,
                SoundSource.HOSTILE, 2.0F, 1.0F);
    }
}
