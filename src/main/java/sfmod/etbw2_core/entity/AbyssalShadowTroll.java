package sfmod.etbw2_core.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.config.ModConfigs;
import sfmod.etbw2_core.effect.ShadowCorrosionEffect;
import sfmod.etbw2_core.entity.ai.SkillType;
import sfmod.etbw2_core.init.ModEntities;
import sfmod.etbw2_core.init.ModEffects;
import sfmod.etbw2_core.init.ModItems;
import sfmod.etbw2_core.init.ModSounds;
import sfmod.etbw2_core.init.ModTags;
import sfmod.etbw2_core.network.ModNetwork;
import sfmod.etbw2_core.network.packets.BossMusicPacket;
import sfmod.etbw2_core.util.ModDamageSources;

import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.*;
import software.bernie.geckolib.core.object.PlayState;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.*;

/**
 * 渊影·黯蚀巨魔 — 最终BOSS，Cataclysm架构重写版。
 * <p>
 * 架构特点：
 * <ul>
 *   <li>伤害桶/DPS上限系统 — 防止瞬时秒杀，确保BOSS战体验</li>
 *   <li>内联动画帧驱动技能 — 5个技能逻辑直接内嵌在tick()中，类似Cataclysm的Ender Golem</li>
 *   <li>内部类AI Goals — AttackGoal + ReturnGoal，动画感知的智能战斗AI</li>
 *   <li>家园位置追踪 — 脱战后自动返回召唤点并回血</li>
 *   <li>GeckoLib渲染 — 保留现有的动画模型系统</li>
 * </ul>
 */
public class AbyssalShadowTroll extends Monster implements GeoEntity {

    // ==================== 常量 ====================

    /** 黯魂射线最大长度（供渲染器引用） */
    public static final double BEAM_LENGTH = 25.0;

    // 二阶段减伤系数（仅承受 1/3.5 ≈ 28.57% 伤害）
    public static final float PHASE_TWO_DAMAGE_MULTIPLIER = 1.0f / 3.5f;

    // 外部模组暗影仆从实体ID
    private static final ResourceLocation SHADOW_WEAVER = new ResourceLocation("shadowlands:shadow");

    // ==================== GeckoLib 动画 ====================

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private static final RawAnimation ANIM_IDLE = RawAnimation.begin().thenLoop("idle");
    private static final RawAnimation ANIM_MOVE = RawAnimation.begin().thenLoop("move");
    private static final RawAnimation ANIM_SPAWN = RawAnimation.begin().thenPlayAndHold("spawn");
    private static final RawAnimation ANIM_ATTACK = RawAnimation.begin().thenPlay("attack");
    private static final RawAnimation ANIM_DEATH = RawAnimation.begin().thenPlayAndHold("death");
    private static final RawAnimation ANIM_STAGE_TWO = RawAnimation.begin().thenPlay("stage_two");
    private static final RawAnimation ANIM_SPRINT = RawAnimation.begin().thenPlay("skill_sprint");
    private static final RawAnimation ANIM_SUMMON = RawAnimation.begin().thenPlay("skill_summon");
    private static final RawAnimation ANIM_BEAM = RawAnimation.begin().thenPlayAndHold("skill_beam");

    // ==================== 同步数据 ====================

    private static final EntityDataAccessor<Boolean> DATA_SPAWNING =
            SynchedEntityData.defineId(AbyssalShadowTroll.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_PHASE_TWO =
            SynchedEntityData.defineId(AbyssalShadowTroll.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> DATA_CURRENT_SKILL =
            SynchedEntityData.defineId(AbyssalShadowTroll.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_ANIM_STATE =
            SynchedEntityData.defineId(AbyssalShadowTroll.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> DATA_BEAM_ACTIVE =
            SynchedEntityData.defineId(AbyssalShadowTroll.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Optional<GlobalPos>> DATA_HOME_POS =
            SynchedEntityData.defineId(AbyssalShadowTroll.class, EntityDataSerializers.OPTIONAL_GLOBAL_POS);

    // ==================== BOSS血条 ====================

    private final ServerBossEvent bossEvent = new ServerBossEvent(
            getDisplayName(), BossEvent.BossBarColor.PURPLE, BossEvent.BossBarOverlay.PROGRESS);

    // ==================== 基础状态 ====================

    private BlockPos homePos = BlockPos.ZERO;
    private int spawnTick = 0;
    private boolean spawnAnimDone = false;
    private boolean phaseTwoTriggered = false;

    // ==================== 技能系统 ====================


    private SkillType currentSkill = null;
    private SkillType lastSkill = null;
    private int skillTick = 0;
    private int skillDuration = 0;
    private int skillCooldown = 0;

    /** 动画帧计数器（每次动画状态变更时重置） */
    private int animTick = 0;
    private AnimState prevAnimState = AnimState.IDLE;

    // === 技能专用状态 ===

    /** 殛蚀冲撞：冲刺方向 */
    private Vec3 sprintDirection = Vec3.ZERO;

    /** 噬影召役：已召唤的仆从 → 存活tick数 */
    private final Map<Mob, Integer> summonedMinions = new LinkedHashMap<>();
    private int summonRound = 0;
    private int summonRoundCounter = 0;
    private int summonIntervalTimer = 0;

    /** 黯魂射线：锁定方向 */
    private Vec3 beamDirection = Vec3.ZERO;

    // ==================== 战斗状态 ====================

    private int healTick = 0;

    /** 祭坛破坏区域保存的方块 → 原始状态，用于死亡/脱战后恢复 */
    @Nullable
    private Map<BlockPos, BlockState> savedBlocks = null;

    // ==================== 构造 ====================

    public AbyssalShadowTroll(EntityType<? extends Monster> type, Level level) {
        super(type, level);
        this.setMaxUpStep(1.0f);
        this.xpReward = 500;
        this.setNoGravity(true);
    }

    // ==================== 属性 ====================

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, ModConfigs.BOSS_MAX_HEALTH.get())
                .add(Attributes.ARMOR, 8.0)
                .add(Attributes.ARMOR_TOUGHNESS, 4.0)
                .add(Attributes.ATTACK_DAMAGE, 4.0)
                .add(Attributes.MOVEMENT_SPEED, 0.28)
                .add(Attributes.FOLLOW_RANGE, 150.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.9);
    }

    // ==================== Goal注册 ====================

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(1, new ShadowTrollAttackGoal());
        this.goalSelector.addGoal(5, new LookAtPlayerGoal(this, Player.class, 30f));
        this.goalSelector.addGoal(6, new RandomLookAroundGoal(this));

        this.targetSelector.addGoal(1, new HurtByTargetGoal(this));
        this.targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
        this.targetSelector.addGoal(3, new NearestAttackableTargetGoal<>(this, Mob.class, 10,
                true, false, e -> !(e instanceof AbyssalShadowTroll)));
    }

    // ==================== 同步数据定义 ====================

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(DATA_SPAWNING, true);
        this.entityData.define(DATA_PHASE_TWO, false);
        this.entityData.define(DATA_CURRENT_SKILL, -1);
        this.entityData.define(DATA_ANIM_STATE, AnimState.IDLE.ordinal());
        this.entityData.define(DATA_BEAM_ACTIVE, false);
        this.entityData.define(DATA_HOME_POS, Optional.empty());
    }

    // ==================== 访问器 ====================

    public boolean isSpawning() { return this.entityData.get(DATA_SPAWNING); }
    public void setSpawning(boolean v) { this.entityData.set(DATA_SPAWNING, v); }

    public boolean isPhaseTwo() { return this.entityData.get(DATA_PHASE_TWO); }
    public boolean isPhaseOne() { return !isPhaseTwo(); }
    public void setPhaseTwo(boolean v) {
        this.entityData.set(DATA_PHASE_TWO, v);
        if (v) bossEvent.setColor(BossEvent.BossBarColor.PURPLE);
    }

    @Nullable
    public SkillType getCurrentSkill() {
        int id = this.entityData.get(DATA_CURRENT_SKILL);
        return id < 0 ? null : SkillType.values()[id];
    }
    private void setCurrentSkillData(@Nullable SkillType skill) {
        this.entityData.set(DATA_CURRENT_SKILL, skill == null ? -1 : skill.ordinal());
    }

    public boolean isBeamActive() { return this.entityData.get(DATA_BEAM_ACTIVE); }
    public void setBeamActive(boolean v) { this.entityData.set(DATA_BEAM_ACTIVE, v); }

    public AnimState getAnimState() { return AnimState.values()[this.entityData.get(DATA_ANIM_STATE)]; }
    public void setAnimState(AnimState s) {
        this.entityData.set(DATA_ANIM_STATE, s.ordinal());
    }

    public BlockPos getHomePos() { return homePos; }
    public void setHomePos(BlockPos pos) {
        this.homePos = pos;
        if (!this.level().isClientSide()) {
            this.entityData.set(DATA_HOME_POS, Optional.of(GlobalPos.of(this.level().dimension(), pos)));
        }
    }

    /** 由祭坛在召唤时调用，注入待恢复方块数据 */
    public void setSavedBlocks(Map<BlockPos, BlockState> blocks) {
        this.savedBlocks = blocks;
    }

    /** 供渲染器查询光束方向 */
    public Vec3 getBeamDirection() { return beamDirection; }

    public ServerBossEvent getBossEvent() { return bossEvent; }
    public boolean isExecutingSkill() { return currentSkill != null; }

    @Override
    public boolean removeWhenFarAway(double dist) { return false; }

    @Override
    public void checkDespawn() {
        if (this.level().getDifficulty() == Difficulty.PEACEFUL) {
            this.discard();
        }
    }

    @Override
    protected boolean shouldDespawnInPeaceful() { return true; }

    // ==================== NBT ====================

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("SpawnAnimDone", spawnAnimDone);
        tag.putBoolean("PhaseTwoTriggered", phaseTwoTriggered);
        tag.putBoolean("PhaseTwo", isPhaseTwo());
        if (homePos != BlockPos.ZERO) {
            tag.putLong("HomePos", homePos.asLong());
        }
        if (savedBlocks != null && !savedBlocks.isEmpty()) {
            CompoundTag blocksTag = new CompoundTag();
            int i = 0;
            for (var entry : savedBlocks.entrySet()) {
                CompoundTag entryTag = new CompoundTag();
                entryTag.putLong("Pos", entry.getKey().asLong());
                entryTag.putInt("BlockId", net.minecraft.world.level.block.Block.getId(entry.getValue()));
                blocksTag.put(String.valueOf(i++), entryTag);
            }
            tag.put("SavedBlocks", blocksTag);
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.spawnAnimDone = tag.getBoolean("SpawnAnimDone");
        this.phaseTwoTriggered = tag.getBoolean("PhaseTwoTriggered");
        setPhaseTwo(tag.getBoolean("PhaseTwo"));
        if (tag.contains("HomePos")) {
            this.homePos = BlockPos.of(tag.getLong("HomePos"));
        }
        if (tag.contains("SavedBlocks")) {
            this.savedBlocks = new HashMap<>();
            CompoundTag blocksTag = tag.getCompound("SavedBlocks");
            for (String key : blocksTag.getAllKeys()) {
                CompoundTag entryTag = blocksTag.getCompound(key);
                BlockPos pos = BlockPos.of(entryTag.getLong("Pos"));
                BlockState state = net.minecraft.world.level.block.Block.stateById(entryTag.getInt("BlockId"));
                this.savedBlocks.put(pos, state);
            }
        }
        if (!this.spawnAnimDone) {
            setSpawning(true);
        }
    }

    // ==================== 主Tick ====================

    @Override
    public void tick() {
        super.tick();

        // 浮空逻辑：保持离地 1~3 格，可越过3格高障碍
        if (!this.isDeadOrDying() && !this.isSpawning()) {
            tickFloating();
        }

        // 底部紫色漂浮粒子
        if (this.level().isClientSide() && !this.isDeadOrDying()) {
            if (this.tickCount % 3 == 0) {
                this.level().addParticle(ParticleTypes.PORTAL,
                        this.getX() + (random.nextDouble() - 0.5) * 2.0,
                        this.getY() + 0.1,
                        this.getZ() + (random.nextDouble() - 0.5) * 2.0,
                        (random.nextDouble() - 0.5) * 0.05,
                        -0.05 - random.nextDouble() * 0.05,
                        (random.nextDouble() - 0.5) * 0.05);
            }
            if (this.tickCount % 6 == 0) {
                this.level().addParticle(ParticleTypes.REVERSE_PORTAL,
                        this.getX() + (random.nextDouble() - 0.5) * 1.5,
                        this.getY() + 0.05,
                        this.getZ() + (random.nextDouble() - 0.5) * 1.5,
                        0, -0.02, 0);
            }
        }

        // 动画帧追踪
        AnimState currentAnim = getAnimState();
        if (currentAnim != prevAnimState) {
            animTick = 0;
            prevAnimState = currentAnim;
        } else {
            animTick++;
        }

        if (!this.level().isClientSide()) {
            serverTick();
        }
    }

    private void serverTick() {
        // 冷却衰减
        if (skillCooldown > 0) skillCooldown--;


        // 出生动画
        if (isSpawning()) {
            tickSpawnAnimation();
            return;
        }

        // 阶段检测
        checkPhaseTransition();

        // 脱战检测（所有玩家脱离祭坛150半径 → BOSS消失）
        checkEngagement();

        // BOSS血条更新
        bossEvent.setProgress(this.getHealth() / this.getMaxHealth());

        // 技能tick
        if (currentSkill != null) {
            tickActiveSkill();
            skillTick++;
            if (skillTick >= skillDuration) {
                endCurrentSkill();
            }
        }

        // 噬影召役——持续追踪仆从寿命
        if (currentSkill != SkillType.SHADOW_SUMMON && !summonedMinions.isEmpty()) {
            tickMinionDecay();
        }
    }

    // ==================== 出生动画 ====================

    private void tickSpawnAnimation() {
        this.setDeltaMovement(Vec3.ZERO);
        this.setInvulnerable(true);
        spawnTick++;

        if (spawnTick % 20 == 0) {
            double r = 2.0;
            for (int i = 0; i < 20; i++) {
                this.level().addParticle(ParticleTypes.PORTAL,
                        this.getX() + (random.nextDouble() - 0.5) * r * 2,
                        this.getY() + random.nextDouble() * this.getBbHeight(),
                        this.getZ() + (random.nextDouble() - 0.5) * r * 2,
                        (random.nextDouble() - 0.5) * 0.5,
                        random.nextDouble() * 0.5,
                        (random.nextDouble() - 0.5) * 0.5);
            }
        }

        if (spawnTick >= 60) {
            setSpawning(false);
            spawnAnimDone = true;
            this.setInvulnerable(false);
            this.setHealth(this.getMaxHealth());
            this.bossEvent.setVisible(true);
            this.bossEvent.setProgress(1f);
            spawnTick = 0;
            broadcastMessage("spawn");
            skillCooldown = 40;
        }
    }

    // ==================== 阶段检测 ====================

    private void checkPhaseTransition() {
        if (!phaseTwoTriggered && this.getHealth() <= ModConfigs.PHASE_TWO_THRESHOLD.get()) {
            phaseTwoTriggered = true;
            setPhaseTwo(true);
            setAnimState(AnimState.STAGE_TWO);
            broadcastMessage("stage_two");
            this.level().broadcastEntityEvent(this, (byte) 10);
            this.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(6.0);
        }
    }

    // ==================== 脱战检测 ====================

    private void checkEngagement() {
        if (homePos == BlockPos.ZERO) return;

        // 检查是否所有存活玩家都在 150x150 立方体范围之外（以祭坛为中心）
        double arenaRadius = 150.0;
        double cx = homePos.getX() + 0.5;
        double cy = homePos.getY() + 0.5;
        double cz = homePos.getZ() + 0.5;

        boolean anyPlayerInArena = this.level().players().stream()
                .filter(p -> p.isAlive())
                .anyMatch(p -> Math.abs(p.getX() - cx) <= arenaRadius
                        && Math.abs(p.getY() - cy) <= arenaRadius
                        && Math.abs(p.getZ() - cz) <= arenaRadius);

        if (!anyPlayerInArena && currentSkill != SkillType.GLOOM_BEAM) {
            // 所有玩家脱离竞技场 → BOSS消失 + 返还暗影之星 + 恢复祭坛 + 停止BGM
            this.bossEvent.setVisible(false);
            this.spawnAtLocation(ModItems.SHADOW_STAR.get());
            for (Player player : this.level().players()) {
                if (player instanceof ServerPlayer sp) {
                    ModNetwork.sendToPlayer(sp, new BossMusicPacket(false, true));
                }
            }
            restoreAltarBlocks();
            this.discard();
        }
    }



    // ==================== 浮空系统 ====================

    /**
     * 保持BOSS离地1~3格悬浮，可越过3格高障碍。
     * 通过检测脚下方块高度，动态调整Y轴速度实现浮空。
     */
    private void tickFloating() {
        final float HOVER_MIN = 1.0f;
        final float HOVER_MAX = 3.0f;
        final float FLOAT_SPEED = 0.08f;

        // 找到脚下最近的固体方块高度
        BlockPos.MutableBlockPos checkPos = this.blockPosition().mutable();
        int groundY = this.level().getMinBuildHeight();
        for (int y = this.blockPosition().getY(); y >= this.level().getMinBuildHeight(); y--) {
            checkPos.setY(y);
            if (this.level().getBlockState(checkPos).isSolid()) {
                groundY = y;
                break;
            }
        }

        double targetY = groundY + 1.0 + HOVER_MIN + (HOVER_MAX - HOVER_MIN) / 2.0; // 目标高度：地面+2.0
        double currentY = this.getY();
        double diff = targetY - currentY;

        Vec3 velocity = this.getDeltaMovement();

        if (Math.abs(diff) > 0.1) {
            // 向目标高度移动
            double newVy = Math.signum(diff) * FLOAT_SPEED;
            // 限制不超过地面+HOVER_MAX
            if (diff > 0 && currentY - groundY > HOVER_MAX) {
                newVy = 0;
            }
            if (diff < 0 && currentY - groundY < HOVER_MIN) {
                newVy = 0;
            }
            this.setDeltaMovement(velocity.x, newVy, velocity.z);
        } else {
            // 在目标范围内，悬停
            this.setDeltaMovement(velocity.x, 0, velocity.z);
        }
    }

    // ==================== 伤害系统 ====================

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (isSpawning()) return false;

        // 魔法伤害免疫
        if (source.is(DamageTypes.MAGIC) || source.is(DamageTypes.INDIRECT_MAGIC)) return false;

        // 自定义暗影伤害免疫
        if (source.is(ModDamageSources.SHADOW_DAMNATION)) return false;

        // 二阶段减伤：仅承受 1/3.5 伤害
        float finalDamage = amount;
        if (isPhaseTwo()) {
            finalDamage = amount * PHASE_TWO_DAMAGE_MULTIPLIER;
        }

        if (finalDamage <= 0.0f) return false;

        // 目标切换逻辑
        Entity attacker = source.getEntity();
        if (attacker != null && !(attacker instanceof Player) && this.getTarget() == null) {
            this.setTarget(attacker instanceof Mob ? (Mob) attacker : null);
        }
        if (this.getHealth() <= 3000 && this.getTarget() instanceof Mob
                && !(this.getTarget() instanceof Player)) {
            Player nearest = this.level().getNearestPlayer(this, 150);
            if (nearest != null) this.setTarget(nearest);
        }

        return super.hurt(source, finalDamage);
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        if (isSpawning()) return false;
        setAnimState(AnimState.ATTACK);
        this.level().broadcastEntityEvent(this, (byte) 4);
        return super.doHurtTarget(target);
    }

    // ==================== 技能系统 ====================

    public boolean canUseSkill() {
        return !isSpawning() && skillCooldown <= 0 && currentSkill == null;
    }

    /** 随机选择并执行一个技能 */
    public void executeRandomSkill() {
        if (!canUseSkill()) return;

        List<SkillType> available = new ArrayList<>(Arrays.asList(SkillType.values()));
        available.remove(lastSkill);
        // 幽黯囚笼不能连续使用
        if (lastSkill == SkillType.GLOOM_CAGE) {
            available.remove(SkillType.GLOOM_CAGE);
        }

        if (available.isEmpty()) {
            skillCooldown = 40;
            return;
        }

        SkillType chosen = available.get(random.nextInt(available.size()));
        lastSkill = chosen;
        broadcastSkillMessage(chosen);
        startSkill(chosen);
    }

    private void startSkill(SkillType skill) {
        currentSkill = skill;
        setCurrentSkillData(skill);
        skillTick = 0;

        switch (skill) {
            case ROTTEN_STOMP -> {
                skillDuration = 20 * 20; // 20秒
                setAnimState(AnimState.SKILL_BEAM); // 复用beam动画作为通道类技能标识
                // 实际粒子效果在tickActiveSkill中处理
            }
            case GLOOM_CAGE -> {
                skillDuration = isPhaseOne() ? 30 * 20 : 20 * 20;
            }
            case DOOM_SPRINT -> {
                skillDuration = 3 * 20; // 3秒
                setAnimState(AnimState.SKILL_SPRINT);
                LivingEntity target = getTarget();
                sprintDirection = target != null
                        ? target.position().subtract(this.position()).normalize()
                        : this.getLookAngle().normalize();
            }
            case SHADOW_SUMMON -> {
                skillDuration = isPhaseOne() ? 30 * 20 : 60 * 20;
                setAnimState(AnimState.SKILL_SUMMON);
                summonRound = 0;
                summonRoundCounter = isPhaseOne() ? 3 : 6;
                summonIntervalTimer = 0;
                doSummonWave();
            }
            case GLOOM_BEAM -> {
                skillDuration = isPhaseOne() ? 3 * 20 : 6 * 20;
                setAnimState(AnimState.SKILL_BEAM);
                this.getNavigation().stop();
                beamDirection = this.getLookAngle().normalize();
                setBeamActive(true);
            }
        }
    }

    private void tickActiveSkill() {
        if (currentSkill == null) return;

        switch (currentSkill) {
            case ROTTEN_STOMP -> tickSkillRottenStomp();
            case GLOOM_CAGE -> tickSkillGloomCage();
            case DOOM_SPRINT -> tickSkillDoomSprint();
            case SHADOW_SUMMON -> tickSkillShadowSummon();
            case GLOOM_BEAM -> tickSkillGloomBeam();
        }
    }

    private void endCurrentSkill() {
        if (currentSkill == SkillType.SHADOW_SUMMON) {
            summonedMinions.clear();
        }
        if (currentSkill == SkillType.GLOOM_BEAM) {
            setBeamActive(false);
        }
        if (currentSkill == SkillType.DOOM_SPRINT) {
            this.setDeltaMovement(Vec3.ZERO);
        }
        currentSkill = null;
        setCurrentSkillData(null);
        skillTick = 0;
        skillDuration = 0;
        skillCooldown = isPhaseTwo() ? 40 : 60;
        setAnimState(AnimState.IDLE);
    }

    // === 技能1：腐墟践踏 ===

    private void tickSkillRottenStomp() {
        // 地上紫色污染粒子
        if (skillTick % 10 == 0) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    double x = getX() + dx * 0.8 + (random.nextDouble() - 0.5) * 0.6;
                    double z = getZ() + dz * 0.8 + (random.nextDouble() - 0.5) * 0.6;
                    level().addParticle(ParticleTypes.PORTAL,
                            x, getY() + 0.1, z,
                            (random.nextDouble() - 0.5) * 0.05,
                            0.08 + random.nextDouble() * 0.04,
                            (random.nextDouble() - 0.5) * 0.05);
                    if (random.nextInt(2) == 0) {
                        level().addParticle(ParticleTypes.REVERSE_PORTAL,
                                x, getY() + 0.3, z,
                                0, 0.06 + random.nextDouble() * 0.03, 0);
                    }
                }
            }
        }
        // 每20tick范围伤害并施加暗影腐蚀
        if (skillTick > 0 && skillTick % 20 == 0) {
            AABB zone = new AABB(this.blockPosition()).inflate(3);
            for (Player player : level().getEntitiesOfClass(Player.class, zone)) {
                player.hurt(level().damageSources().magic(), 2.0f);
                if (!ShadowCorrosionEffect.hasFullShadowArmor(player)) {
                    player.addEffect(ShadowCorrosionEffect.createInstance(0, 5 * 20));
                }
            }
        }
    }

    // === 技能2：幽黯囚笼 ===

    private void tickSkillGloomCage() {
        int damageInterval = isPhaseOne() ? 5 * 20 : 2 * 20;
        float damageAmount = 4.0f;

        // 范围粒子
        if (skillTick % 4 == 0) {
            for (int i = 0; i < 50; i++) {
                double angle = random.nextDouble() * Math.PI * 2;
                double r = random.nextDouble() * 20;
                level().addParticle(ParticleTypes.PORTAL,
                        getX() + Math.cos(angle) * r,
                        getY() + random.nextDouble() * 10,
                        getZ() + Math.sin(angle) * r,
                        (random.nextDouble() - 0.5) * 0.03,
                        0.05 + random.nextDouble() * 0.05,
                        (random.nextDouble() - 0.5) * 0.03);
            }
            for (int i = 0; i < 15; i++) {
                double angle = random.nextDouble() * Math.PI * 2;
                double r = 1.0 + random.nextDouble() * 19;
                level().addParticle(ParticleTypes.REVERSE_PORTAL,
                        getX() + Math.cos(angle) * r, getY() + 0.1, getZ() + Math.sin(angle) * r,
                        (random.nextDouble() - 0.5) * 0.02,
                        0.04 + random.nextDouble() * 0.06,
                        (random.nextDouble() - 0.5) * 0.02);
            }
        }
        // 周期性伤害并施加暗影腐蚀
        if (skillTick > 0 && skillTick % damageInterval == 0) {
            AABB cage = new AABB(this.blockPosition()).inflate(20);
            for (Player player : level().getEntitiesOfClass(Player.class, cage)) {
                player.hurt(level().damageSources().magic(), damageAmount);
                if (!ShadowCorrosionEffect.hasFullShadowArmor(player)) {
                    player.addEffect(ShadowCorrosionEffect.createInstance(0, 5 * 20));
                }
            }
        }
    }

    // === 技能3：殛蚀冲撞 ===

    private void tickSkillDoomSprint() {
        float baseSpeed = 2.5f;
        float maxSpeed = 4.5f;
        float acceleration = 1.0f;
        float impactDamage = isPhaseOne() ? 8.0f : 12.0f;

        float currentSpeed = Math.min(baseSpeed + skillTick / 20f * acceleration, maxSpeed);
        Vec3 velocity = sprintDirection.scale(currentSpeed / 20.0);
        this.setDeltaMovement(velocity);

        // 破坏非基岩方块
        BlockPos front = this.blockPosition().offset(
                (int) Math.round(sprintDirection.x * 2), 0,
                (int) Math.round(sprintDirection.z * 2));
        for (int y = 0; y < this.getBbHeight(); y++) {
            BlockPos check = front.above(y);
            var state = level().getBlockState(check);
            if (!state.isAir() && !state.is(net.minecraft.world.level.block.Blocks.BEDROCK)) {
                level().destroyBlock(check, false);
            }
        }

        // 粒子
        if (skillTick % 3 == 0) {
            level().addParticle(ParticleTypes.POOF,
                    getX(), getY() + 0.5, getZ(), 0, 0, 0);
        }

        // 碰撞实体
        for (LivingEntity entity : level().getEntitiesOfClass(LivingEntity.class,
                this.getBoundingBox().inflate(1.5))) {
            if (entity != this && !(entity instanceof AbyssalShadowTroll)) {
                if (entity.isBlocking()) {
                    this.hurt(this.damageSources().generic(), 6.0f);
                } else {
                    entity.hurt(this.damageSources().mobAttack(this), impactDamage);
                }
            }
        }
    }

    // === 技能4：噬影召役 ===

    private void tickSkillShadowSummon() {
        summonIntervalTimer++;
        tickMinionDecay();

        if (summonIntervalTimer >= 10 * 20 && summonRound < summonRoundCounter) {
            doSummonWave();
            summonIntervalTimer = 0;
        }
    }

    private void doSummonWave() {
        int count = random.nextInt(
                isPhaseOne() ? 3 : 4,
                (isPhaseOne() ? 5 : 7) + 1);
        EntityType<?> shadowType = ForgeRegistries.ENTITY_TYPES.getValue(SHADOW_WEAVER);

        for (int i = 0; i < count; i++) {
            double angle = random.nextDouble() * Math.PI * 2;
            double dist = 3.0 + random.nextDouble() * 8;
            double x = getX() + Math.cos(angle) * dist;
            double z = getZ() + Math.sin(angle) * dist;

            if (shadowType != null) {
                var entity = shadowType.create(level());
                if (entity instanceof Mob mob) {
                    mob.setPos(x, getY(), z);
                    mob.setTarget(getTarget());
                    mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(40.0);
                    mob.setHealth(40.0f);
                    // 标记归属BOSS，防止仆从互殴/攻击BOSS
                    mob.getPersistentData().putUUID("ShadowBoss", AbyssalShadowTroll.this.getUUID());
                    level().addFreshEntity(mob);
                    summonedMinions.put(mob, 0);
                }
            }

            for (int p = 0; p < 8; p++) {
                level().addParticle(ParticleTypes.PORTAL,
                        x, getY() + 1, z,
                        (random.nextDouble() - 0.5) * 0.3,
                        random.nextDouble() * 0.3,
                        (random.nextDouble() - 0.5) * 0.3);
            }
        }
        summonRound++;
    }

    /** 仆从寿命追踪：超过配置时间（默认30秒）后每秒2点自噬伤害 */
    private void tickMinionDecay() {
        int lifetimeTicks = ModConfigs.MINION_LIFETIME_SECONDS.get() * 20;
        var it = summonedMinions.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            Mob minion = entry.getKey();
            int age = entry.getValue() + 1;
            entry.setValue(age);

            if (!minion.isAlive() || minion.isRemoved()) {
                it.remove();
                continue;
            }
            // 超过保留时长后每秒2点自噬伤害
            if (age > lifetimeTicks && age % 20 == 0) {
                minion.hurt(minion.level().damageSources().generic(), 2.0f);
                minion.level().addParticle(ParticleTypes.SOUL,
                        minion.getX(), minion.getY() + minion.getBbHeight() * 0.5, minion.getZ(),
                        0, 0.05, 0);
            }
        }
    }

    // === 技能5：黯魂射线 ===

    private void tickSkillGloomBeam() {
        if (isPhaseOne()) {
            castBeamRay(beamDirection, 0);
        } else {
            castBeamRay(beamDirection, 0);
            castBeamRay(beamDirection.yRot((float) Math.toRadians(20)), 1);
            castBeamRay(beamDirection.yRot((float) Math.toRadians(-20)), -1);
        }
    }

    private void castBeamRay(Vec3 direction, int index) {
        double step = 0.5;
        float beamRadius = 2.0f;
        float damagePerHit = 5.0f;

        for (double d = 0; d < BEAM_LENGTH; d += step) {
            double x = getX() + direction.x * d;
            double y = getY() + getBbHeight() * 0.9;
            double z = getZ() + direction.z * d;

            AABB hitbox = new AABB(x - beamRadius, y - beamRadius, z - beamRadius,
                    x + beamRadius, y + beamRadius, z + beamRadius);

            for (LivingEntity entity : level().getEntitiesOfClass(LivingEntity.class, hitbox)) {
                if (entity != this && !(entity instanceof AbyssalShadowTroll)) {
                    if (skillTick % 20 == 0) {
                        entity.hurt(damageSources().magic(), damagePerHit);
                        if (entity instanceof Player player
                                && !ShadowCorrosionEffect.hasFullShadowArmor(player)) {
                            player.addEffect(ShadowCorrosionEffect.createInstance(1, 3 * 20));
                        }
                    }
                }
            }
        }

        // 地面灼烧粒子
        if (skillTick % 2 == 0) {
            double endX = getX() + direction.x * BEAM_LENGTH;
            double endZ = getZ() + direction.z * BEAM_LENGTH;
            level().addParticle(ParticleTypes.SOUL_FIRE_FLAME,
                    endX, getY() + 0.1, endZ,
                    (random.nextDouble() - 0.5) * 0.1, 0.02,
                    (random.nextDouble() - 0.5) * 0.1);
        }
    }

    // ==================== 消息系统 ====================

    public void broadcastMessage(String key) {
        MutableComponent msg = switch (key) {
            case "spawn" -> Component.translatable("message.etbw2.troll.spawn")
                    .withStyle(Style.EMPTY.withColor(0xFF5555).withBold(true));
            case "stage_two" -> Component.translatable("message.etbw2.troll.stage_two")
                    .withStyle(Style.EMPTY.withColor(0x4D1C6B).withBold(true));
            case "death" -> Component.translatable("message.etbw2.troll.death")
                    .withStyle(Style.EMPTY.withColor(0x9E47C6));
            default -> Component.empty();
        };
        if (!msg.getString().isEmpty()) {
            for (Player p : this.level().players()) {
                p.displayClientMessage(msg, true);
            }
        }
    }

    public void broadcastSkillMessage(SkillType skill) {
        String key = switch (skill) {
            case ROTTEN_STOMP -> "message.etbw2.troll.skill_rotten_stomp";
            case GLOOM_CAGE -> "message.etbw2.troll.skill_gloom_cage";
            case DOOM_SPRINT -> "message.etbw2.troll.skill_doom_sprint";
            case SHADOW_SUMMON -> "message.etbw2.troll.skill_shadow_summon";
            case GLOOM_BEAM -> "message.etbw2.troll.skill_gloom_beam";
        };
        MutableComponent msg = Component.translatable(key)
                .withStyle(Style.EMPTY.withColor(0xAA00FF).withBold(true));
        for (Player p : this.level().players()) {
            p.displayClientMessage(msg, true);
        }
    }

    public MutableComponent getLocalizedMessage(String key, Player player) {
        return Component.translatable("message.etbw2.troll.disengage")
                .withStyle(Style.EMPTY.withColor(0x990066).withBold(true));
    }

    /** 恢复祭坛结构（死亡或全员脱战后调用） */
    private void restoreAltarBlocks() {
        if (homePos == BlockPos.ZERO) return;
        if (savedBlocks == null || savedBlocks.isEmpty()) return;
        if (!(this.level() instanceof ServerLevel sl)) return;

        for (var entry : savedBlocks.entrySet()) {
            BlockPos target = entry.getKey();
            BlockState original = entry.getValue();
            var current = sl.getBlockState(target);
            if (current.isAir() || current.getDestroySpeed(sl, target) >= 0) {
                sl.setBlock(target, original, 3);
            }
        }
        int count = savedBlocks.size();
        savedBlocks.clear();
        ShadowLoom.LOGGER.info("祭坛结构已恢复，共 {} 个方块", count);
    }


    // ==================== 死亡 ====================

    @Override
    public void die(DamageSource source) {
        if (!this.level().isClientSide()) {
            broadcastMessage("death");
            this.bossEvent.setVisible(false);
            // 停止所有玩家的BGM
            for (Player player : this.level().players()) {
                if (player instanceof ServerPlayer sp) {
                    ModNetwork.sendToPlayer(sp, new BossMusicPacket(false, true));
                }
            }
            // 立刻杀死所有小弟
            for (Mob minion : summonedMinions.keySet()) {
                if (minion.isAlive()) {
                    minion.kill();
                }
            }
            summonedMinions.clear();
            // 清除所有技能效果（暗影腐蚀等）
            endCurrentSkill();
            for (Player player : this.level().players()) {
                player.removeEffect(ModEffects.SHADOW_CORROSION.get());
            }
            // 恢复祭坛结构
            restoreAltarBlocks();
        }
        super.die(source);
    }


    @Override
    protected void dropCustomDeathLoot(DamageSource source, int looting, boolean recentlyHit) {
        super.dropCustomDeathLoot(source, looting, recentlyHit);
        // 掉落物由战利品表控制
    }

    // ==================== BOSS血条 ====================

    @Override
    public void startSeenByPlayer(ServerPlayer player) {
        super.startSeenByPlayer(player);
        this.bossEvent.addPlayer(player);
    }

    @Override
    public void stopSeenByPlayer(ServerPlayer player) {
        super.stopSeenByPlayer(player);
        this.bossEvent.removePlayer(player);
    }

    // ==================== 实体事件 ====================

    @Override
    public void handleEntityEvent(byte id) {
        switch (id) {
            case 4 -> setAnimState(AnimState.ATTACK);
            case 10 -> {
                setAnimState(AnimState.STAGE_TWO);
                this.level().playLocalSound(this.getX(), this.getY(), this.getZ(),
                        ModSounds.TROLL_STAGE_TWO.get(), this.getSoundSource(), 2f, 1f, false);
            }
            default -> super.handleEntityEvent(id);
        }
    }

    // ==================== GeckoLib 动画 ====================

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "controller", 0, this::predicate));
    }

    private <T extends GeoEntity> PlayState predicate(software.bernie.geckolib.core.animation.AnimationState<T> state) {
        AnimState anim = getAnimState();

        if (this.dead) {
            state.getController().setAnimation(ANIM_DEATH);
            return PlayState.CONTINUE;
        }

        state.getController().setAnimation(switch (anim) {
            case SPAWN -> ANIM_SPAWN;
            case ATTACK -> ANIM_ATTACK;
            case STAGE_TWO -> ANIM_STAGE_TWO;
            case SKILL_SPRINT -> ANIM_SPRINT;
            case SKILL_SUMMON -> ANIM_SUMMON;
            case SKILL_BEAM -> ANIM_BEAM;
            case MOVE -> ANIM_MOVE;
            default -> ANIM_IDLE;
        });
        return PlayState.CONTINUE;
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() { return cache; }

    @Override
    public double getTick(Object o) { return this.tickCount; }

    // ==================== 内部类：攻击AI ====================

    /**
     * 主攻击AI — 控制近战节奏、距离保持与技能释放决策。
     * 技能释放中不移动，让动画自行控制位移。
     */
    private class ShadowTrollAttackGoal extends Goal {

        private int meleeCooldown = 0;

        ShadowTrollAttackGoal() {
            this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK, Goal.Flag.TARGET));
        }

        @Override
        public boolean canUse() {
            return getTarget() != null && getTarget().isAlive() && !isSpawning();
        }

        @Override
        public boolean canContinueToUse() {
            return canUse() || (getTarget() != null && !getTarget().isAlive());
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            LivingEntity target = getTarget();
            if (target == null) return;

            // 技能释放中不干涉移动
            if (isExecutingSkill()) return;

            double dist = distanceTo(target);

            // 接近目标进行普攻
            if (dist > 6.0) {
                getNavigation().moveTo(target, 0.7);
                setAnimState(AnimState.MOVE);
            } else {
                getNavigation().stop();
                if (meleeCooldown <= 0) {
                    doHurtTarget(target);
                    meleeCooldown = 30;
                }
            }

            if (meleeCooldown > 0) meleeCooldown--;

            // 技能释放决策：冷却完毕 + 距离合适
            if (canUseSkill() && dist < 25.0 && dist > 5.0) {
                executeRandomSkill();
            }
        }

        @Override
        public void stop() {
            getNavigation().stop();
        }
    }

    // ==================== 动画状态枚举 ====================

    public enum AnimState {
        IDLE, MOVE, SPAWN, ATTACK, DEATH, STAGE_TWO,
        SKILL_SPRINT, SKILL_SUMMON, SKILL_BEAM
    }
}
