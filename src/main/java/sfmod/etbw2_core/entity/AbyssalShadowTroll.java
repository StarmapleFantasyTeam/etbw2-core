package sfmod.etbw2_core.entity;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.block.ShadowAltarBlockEntity;
import sfmod.etbw2_core.config.ModConfigs;
import sfmod.etbw2_core.effect.ShadowCorrosionEffect;
import sfmod.etbw2_core.entity.ai.SkillCaster;
import sfmod.etbw2_core.entity.ai.SkillType;
import sfmod.etbw2_core.init.ModEffects;
import sfmod.etbw2_core.init.ModSounds;
import sfmod.etbw2_core.network.ModNetwork;
import sfmod.etbw2_core.network.packets.BossMusicPacket;
import sfmod.etbw2_core.util.ModDamageSources;
import sfmod.etbw2_core.util.ShadowArmorHelper;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.core.object.PlayState;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * 渊影·黯噬巨魔 —— 最终 BOSS。
 * <p>
 * 本类已按 bossmod（{@code sfmod.etbw2_core.entity.AbyssalShadowTrollEntity} +
 * {@code world.combat.SkillCaster}）的最新实现重做：幻翼式低空追击、全程追压、大招轮洗牌袋、
 * 10 技能独立状态机、动画序号驱动的一次性动画重放。
 * <p>
 * 保留本模组（shadow-loom）自有体系：暗影竞技场参战/脱战/被动待战回血、祭坛结构复原与渊影之星返还、
 * 暗影甲壳套装伤害缩放、暗影腐蚀 Debuff、BOSS 战 BGM、相机震动。
 *
 * <ul>
 *   <li>属性：由 {@link ModConfigs#BOSS_MAX_HEALTH} 配置（默认 2600），二阶段阈值 1300，血量不重置；</li>
 *   <li>近战双轨：普通攻击 4/6、黯影挥爪 6/10（+ 击飞 + 二阶段腐蚀），3 秒共享冷却、共用 {@code attack} 动画；</li>
 *   <li>免疫：魔法伤害与真·暗影伤害；额外固定减伤（默认 1/3.5 ≈ 28.57%）；</li>
 *   <li>悬浮：常驻失重、低空 0~3 格、遇障自动跳跃 2 格；</li>
 *   <li>死亡演出：{@code death} 动画 + 暗紫漩涡 61 刻 → 掉落（战利品表）→ 场地复原。</li>
 * </ul>
 */
public class AbyssalShadowTroll extends Monster implements GeoEntity {

    /** 黯魂射线最大长度（供渲染器引用） */
    public static final double BEAM_LENGTH = 25.0;

    // ==================== 战斗数值（对齐 bossmod 最新实现） ====================

    /** 普攻距离余量（格）：实际判定 = 碰撞箱半宽 + 该余量（6 宽体 → 6 格，与原 dist≤6 手感一致）。 */
    private static final double MELEE_REACH = 3.0D;
    private static final float MELEE_DMG_P1 = 4.0F;
    private static final float MELEE_DMG_P2 = 6.0F;
    private static final float CLAW_DMG_P1 = 6.0F;
    private static final float CLAW_DMG_P2 = 10.0F;
    /** 原版移速属性（玩家基准 0.1；一阶段 0.75×=0.075，二阶段 0.9×=0.09；实际位移走下方追击常量）。 */
    private static final float SPEED_P1 = 0.075F;
    private static final float SPEED_P2 = 0.09F;
    /** 出场降临演出时长（4 秒，期间无敌）。 */
    private static final int SPAWN_GRACE_TICKS = 80;
    /** 二阶段变身演出时长（2 秒，期间无敌）。 */
    private static final int STAGE_TRANSITION_TICKS = 40;
    /** 死亡演出时长（覆盖 DEATH 动画窗口 61 刻，确保 death 动画完整播完）。 */
    private static final int DEATH_RITUAL_TICKS = 61;
    /** 挥击节奏（刻）：普通攻击 / 黯影挥爪共享 3s 冷却（ATTACK 动画 2.625s，60t 保证完整播完）。 */
    private static final int MELEE_ATTACK_INTERVAL_TICKS = 60;
    /** 玩家正常行走速度（格/秒，原版基准 ≈4.317；疾跑 5.612）。 */
    private static final double PLAYER_WALK_SPEED = 4.317D;
    private static final double CHASE_MULT_P1 = 0.75D;
    private static final double CHASE_MULT_P2 = 0.9D;
    /** 自动跳跃高度（格）：峰值 = 低空 1 格 + 跳高 2 格 = 离地 3 格，仍在 0~3 格浮空上限内。 */
    private static final double AUTO_JUMP_HEIGHT = 2.0D;
    /** 自动跳跃上升速度（格/刻）：约 6 刻完成 2 格。 */
    private static final double AUTO_JUMP_RISE = 0.35D;
    /** 障碍前视距离（格）：按半宽 + 余量取 3 格。 */
    private static final double OBSTACLE_LOOKAHEAD = 3.0D;
    /** 出场/变身/死亡演出之外的额外固定减伤（1/3.5）。 */
    private static final double EXTRA_REDUCTION_MULT = 1.0D - 1.0D / 3.5D;

    // ==================== 二阶段技能4：冥影召役 · 绝对无敌影盾 ====================
    /** 二阶段第一批召唤完成后，间隔多少 tick 召唤第二批（6 秒）。 */
    private static final int SUMMON_WAVE2_DELAY_TICKS = 6 * 20;
    /** 二阶段每批额外召唤的暗影漩涡数量（生于混沌 born_in_chaos_v1:dark_vortex）。 */
    private static final int SUMMON_VORTEX_COUNT_P2 = 2;
    /** 二阶段暗影编织者血量。 */
    private static final double SUMMON_WEAVER_HEALTH_P2 = 30.0D;
    /** 二阶段暗影编织者额外攻击力倍率（+40%）。 */
    private static final double SUMMON_WEAVER_ATTACK_MULT_P2 = 1.4D;

    // ==================== 动画状态（经同步数据广播给客户端模型驱动） ====================

    /** 与 Blockbench 13 段动画一一对应。 */
    public enum TrollAnim {
        IDLE, MOVING, SPAWN, ATTACK, SKILL_CLAW, STAGE_TWO, DEATH,
        SKILL_SUMMON, SKILL_SPRINT, SKILL_SLAM, WHIRLWIND_CLAW, SKILL_PULL, SKILL_BEAM
    }

    private static final EntityDataAccessor<Integer> DATA_ANIM =
            SynchedEntityData.defineId(AbyssalShadowTroll.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_ANIM_TICK =
            SynchedEntityData.defineId(AbyssalShadowTroll.class, EntityDataSerializers.INT);
    /** 每次播放动画递增一次；即使连续播放同一段 ATTACK，也能强制客户端重新开始。 */
    private static final EntityDataAccessor<Integer> DATA_ANIM_SERIAL =
            SynchedEntityData.defineId(AbyssalShadowTroll.class, EntityDataSerializers.INT);
    /** 服务端是否正在向目标移动（客户端据此驱动 MOVING/IDLE；move() 位移不会改 deltaMovement）。 */
    private static final EntityDataAccessor<Boolean> DATA_MOVING =
            SynchedEntityData.defineId(AbyssalShadowTroll.class, EntityDataSerializers.BOOLEAN);

    private static final EntityDataAccessor<Boolean> DATA_SPAWNING =
            SynchedEntityData.defineId(AbyssalShadowTroll.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_PHASE_TWO =
            SynchedEntityData.defineId(AbyssalShadowTroll.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_BEAM_ACTIVE =
            SynchedEntityData.defineId(AbyssalShadowTroll.class, EntityDataSerializers.BOOLEAN);
    /** 黯魂射线从激活到结束的总 tick 数（含前摇），供客户端高配光束做释放/收缩缩放动画。 */
    private static final EntityDataAccessor<Integer> DATA_BEAM_DURATION =
            SynchedEntityData.defineId(AbyssalShadowTroll.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_CURRENT_SKILL =
            SynchedEntityData.defineId(AbyssalShadowTroll.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Optional<GlobalPos>> DATA_HOME_POS =
            SynchedEntityData.defineId(AbyssalShadowTroll.class, EntityDataSerializers.OPTIONAL_GLOBAL_POS);
    /** 二阶段影盾是否激活（绝对无敌，仅 /kill 强杀或杀光召唤小怪可破）。 */
    private static final EntityDataAccessor<Boolean> DATA_WARD_SHIELD =
            SynchedEntityData.defineId(AbyssalShadowTroll.class, EntityDataSerializers.BOOLEAN);

    // ==================== GeckoLib ====================

    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);
    private static final RawAnimation GEO_IDLE = RawAnimation.begin().thenLoop("idle");
    private static final RawAnimation GEO_MOVING = RawAnimation.begin().thenLoop("moving");
    private static final RawAnimation GEO_SPAWN = RawAnimation.begin().thenPlay("spawn");
    private static final RawAnimation GEO_ATTACK = RawAnimation.begin().thenPlay("attack");
    private static final RawAnimation GEO_SKILL_CLAW = RawAnimation.begin().thenPlay("skill_claw");
    private static final RawAnimation GEO_STAGE_TWO = RawAnimation.begin().thenPlay("stage_two");
    private static final RawAnimation GEO_DEATH = RawAnimation.begin().thenPlayAndHold("death");
    private static final RawAnimation GEO_SKILL_SUMMON = RawAnimation.begin().thenPlay("skill_summon");
    private static final RawAnimation GEO_SKILL_SPRINT = RawAnimation.begin().thenPlay("skill_sprint");
    private static final RawAnimation GEO_SKILL_SLAM = RawAnimation.begin().thenPlay("skill_slam");
    private static final RawAnimation GEO_WHIRLWIND_CLAW = RawAnimation.begin().thenPlay("whirlwind_claw");
    private static final RawAnimation GEO_SKILL_PULL = RawAnimation.begin().thenPlay("skill_pull");
    private static final RawAnimation GEO_SKILL_BEAM = RawAnimation.begin().thenPlay("skill_beam");

    /** 各单次动画窗口（刻；与 Blockbench 动画长度对齐）。 */
    private static int geoWindowTicks(TrollAnim anim) {
        return switch (anim) {
            case SPAWN -> 80;              // 4.000s
            case ATTACK -> 53;             // 2.625s
            case SKILL_CLAW -> 61;         // 3.0417s
            case STAGE_TWO -> 51;          // 2.5417s
            case DEATH -> DEATH_RITUAL_TICKS;
            case SKILL_SUMMON -> 40;       // 2.000s
            case SKILL_SPRINT -> 28;       // 1.4167s
            case SKILL_SLAM -> 21;         // 1.0417s
            case WHIRLWIND_CLAW -> 31;     // 1.5417s
            case SKILL_PULL -> 18;         // 0.9167s
            case SKILL_BEAM -> 20;         // 1.000s
            default -> 0;
        };
    }

    private static @Nullable RawAnimation geoRaw(TrollAnim anim) {
        return switch (anim) {
            case SPAWN -> GEO_SPAWN;
            case ATTACK -> GEO_ATTACK;
            case SKILL_CLAW -> GEO_SKILL_CLAW;
            case STAGE_TWO -> GEO_STAGE_TWO;
            case DEATH -> GEO_DEATH;
            case SKILL_SUMMON -> GEO_SKILL_SUMMON;
            case SKILL_SPRINT -> GEO_SKILL_SPRINT;
            case SKILL_SLAM -> GEO_SKILL_SLAM;
            case WHIRLWIND_CLAW -> GEO_WHIRLWIND_CLAW;
            case SKILL_PULL -> GEO_SKILL_PULL;
            case SKILL_BEAM -> GEO_SKILL_BEAM;
            default -> null;
        };
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "boss", 0, state -> {
            // 死亡优先：血量同步归零后（收尾交还原版流程）直接保持 death 动画，不受窗口回落影响
            if (this.isDeadOrDying()) {
                return state.setAndContinue(GEO_DEATH);
            }
            TrollAnim[] values = TrollAnim.values();
            int code = Mth.clamp(this.trollAnimCode(), 0, values.length - 1);
            TrollAnim anim = values[code];
            RawAnimation oneShot = geoRaw(anim);
            if (oneShot != null) {
                int serial = this.trollAnimSerial();
                if (serial != clientObservedAnimSerial) {
                    clientObservedAnimSerial = serial;
                    clientAnimStartTick = this.tickCount;
                    state.resetCurrentAnimation();
                }
                // 死亡演出一旦开始即完整播完并停在末帧（DEATH 为保持型动画，不设窗口回落）
                if (anim == TrollAnim.DEATH) {
                    return state.setAndContinue(GEO_DEATH);
                }
                int elapsed = this.tickCount - clientAnimStartTick;
                if (elapsed >= 0 && elapsed <= geoWindowTicks(anim)) {
                    return state.setAndContinue(oneShot);
                }
            }
            // 循环位：以服务端同步的追击旗标为准（move() 显式位移不改 deltaMovement，速度判定恒为静止）
            boolean moving = this.isMovingFlag() || state.isMoving();
            return state.setAndContinue(moving ? GEO_MOVING : GEO_IDLE);
        }));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.geoCache;
    }

    @Override
    public double getTick(Object object) {
        return this.tickCount;
    }

    // ==================== 状态字段 ====================

    private final ServerBossEvent bossEvent = new ServerBossEvent(
            getDisplayName(), BossEvent.BossBarColor.PURPLE, BossEvent.BossBarOverlay.PROGRESS);

    private final SkillCaster caster = new SkillCaster(this);

    /** 当前战斗目标（每服务端刻刷新；供渊影球等子实体追踪）。 */
    private ServerPlayer combatTarget = null;
    private int stage = 1;
    private int stageTransitionTicks = 0;
    private int spawnGraceTicks = 0;
    private int deathRitualTicks = -1;
    private boolean deathStarted = false;
    /** 死亡演出已收尾并已交还原版死亡流程（避免 serverAiTick 二次驱动）。 */
    private boolean deathFinal = false;
    private DamageSource deathSource = null;
    private double deathStartY = 0.0D;
    private int castBusyTicks = 0;
    private int ultTicks = 0;
    private int lastSkill = -1;
    private long lastMeleeAnimTick = -10;
    private boolean meleeLineArmed = true;
    private double hoverGroundY = 0.0D;
    private boolean summonDone = false;

    /** 客户端本地记录动画起点；不能直接使用服务端 tickCount，两个实体的 tick 基准可能不同。 */
    private int clientAnimStartTick = 0;
    private int clientObservedAnimSerial = Integer.MIN_VALUE;

    /** 最近攻击者时间表（仇恨：正在攻击 BOSS 的玩家优先，10 秒后过期）。 */
    private final Map<UUID, Long> recentAttackers = new HashMap<>();

    // ---- 本模组自有：竞技场 / 参战 / 脱战 / 仆从 ----

    private BlockPos homePos = BlockPos.ZERO;
    private boolean spawnAnimDone = false;
    private boolean phaseTwoTriggered = false;
    private int lastDamageTick = -100000;
    private boolean passive = false;
    private boolean soloMode = false;
    private int healTick = 0;

    @Nullable
    private Map<BlockPos, BlockState> savedBlocks = null;
    private final Set<UUID> engagedPlayers = new HashSet<>();
    private UUID lastDisengagedPlayer = null;
    private UUID lastRespawnedPlayer = null;
    private boolean starReturned = false;
    private final Set<UUID> everEngaged = new HashSet<>();
    /** 噬影召役：已召唤的仆从 → 存活 tick 数 */
    private final Map<Mob, Integer> summonedMinions = new LinkedHashMap<>();

    // ---- 二阶段技能4：影盾 + 两批召唤 ----
    /** 二阶段影盾是否激活（绝对无敌；杀光本 BOSS 召唤的小怪后自动解除）。 */
    private boolean wardShieldActive = false;
    /** 二阶段第一批召唤后，第二批的倒计时（tick）；<=0 表示无待召唤批次。 */
    private int summonWave2Ticks = -1;

    /** 渊影牵引期间被锁定的玩家（供外部事件取消瞬移物品）。 */
    public static final Set<UUID> PULLED_PLAYERS = new HashSet<>();
    private static final Set<AbyssalShadowTroll> ACTIVE_BOSSES =
            Collections.newSetFromMap(new WeakHashMap<>());

    // ==================== 构造 ====================

    public AbyssalShadowTroll(EntityType<? extends Monster> type, Level level) {
        super(type, level);
        this.moveControl = new PhantomChaseMoveControl(this);
        // 悬浮生物：构造即失重（/summon 无出场演出也能正常低空追击）
        this.setNoGravity(true);
        this.setMaxUpStep(2.0F);
        this.xpReward = 600;
        this.ultTicks = ultCooldownTicks();
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, ModConfigs.BOSS_MAX_HEALTH.get())
                .add(Attributes.MOVEMENT_SPEED, SPEED_P1)
                .add(Attributes.ARMOR, 8.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0D)
                .add(Attributes.FOLLOW_RANGE, 256.0D);
    }

    @Override
    protected float getJumpPower() {
        return 0.7F; // 约 2 格跳跃高度
    }

    // ==================== 同步数据 ====================

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(DATA_ANIM, TrollAnim.SPAWN.ordinal());
        this.entityData.define(DATA_ANIM_TICK, 0);
        this.entityData.define(DATA_ANIM_SERIAL, 0);
        this.entityData.define(DATA_MOVING, false);
        this.entityData.define(DATA_SPAWNING, false);
        this.entityData.define(DATA_PHASE_TWO, false);
        this.entityData.define(DATA_BEAM_ACTIVE, false);
        this.entityData.define(DATA_BEAM_DURATION, 0);
        this.entityData.define(DATA_CURRENT_SKILL, -1);
        this.entityData.define(DATA_HOME_POS, Optional.empty());
        this.entityData.define(DATA_WARD_SHIELD, false);
    }

    public boolean isSpawning() {
        return this.entityData.get(DATA_SPAWNING);
    }

    public void setSpawning(boolean v) {
        this.entityData.set(DATA_SPAWNING, v);
        if (v && !this.level().isClientSide()) {
            beginSpawnEntrance();
        }
    }

    public boolean isPhaseTwo() {
        return this.entityData.get(DATA_PHASE_TWO);
    }

    public boolean isPhaseOne() {
        return !isPhaseTwo();
    }

    public int getStage() {
        return this.stage;
    }

    /** 二阶段影盾是否激活（客户端渲染/逻辑查询）。 */
    public boolean isWardShieldActive() {
        return this.entityData.get(DATA_WARD_SHIELD);
    }

    public boolean isBeamActive() {
        return this.entityData.get(DATA_BEAM_ACTIVE);
    }

    public void setBeamActive(boolean v) {
        this.entityData.set(DATA_BEAM_ACTIVE, v);
    }

    /** 启动光束视觉并同步总时长（含前摇），供客户端高配缩放动画使用。 */
    public void startBeamVisual(int totalTicks) {
        this.entityData.set(DATA_BEAM_DURATION, Math.max(0, totalTicks));
        this.entityData.set(DATA_BEAM_ACTIVE, true);
    }

    /** 光束总 tick 数（含前摇）；0 表示未知，客户端动画退化为仅渐入。 */
    public int getBeamDurationTicks() {
        return this.entityData.get(DATA_BEAM_DURATION);
    }

    /**
     * 供台词模组（{@code etbw2-boss-dialogs}）反射读取的当前技能键。
     * 必须与台词表 {@code bossdialog.boss.etbw2_abyssal_shadow_troll.skill.<KEY>} 一致。
     */
    @Nullable
    public String getCurrentSkill() {
        return this.caster.currentSkillDialogKey();
    }

    /** 当前进行中的技能枚举（无则为 null）。 */
    @Nullable
    public SkillType getCurrentSkillType() {
        return this.caster.currentSkillType();
    }

    @Nullable
    public SkillType getSyncedSkill() {
        int id = this.entityData.get(DATA_CURRENT_SKILL);
        return id < 0 ? null : SkillType.values()[id];
    }

    void setCurrentSkillData(@Nullable SkillType skill) {
        this.entityData.set(DATA_CURRENT_SKILL, skill == null ? -1 : skill.ordinal());
    }

    /** 供渲染器查询光束方向（由实体朝向实时推导，客户端可用）。 */
    public Vec3 getBeamDirection() {
        double rad = Math.toRadians(this.getYRot());
        return new Vec3(-Mth.sin((float) rad), 0.0D, Mth.cos((float) rad));
    }

    /** 碰撞箱水平半宽（用于把 bossmod 的「贴身」判定换算到本模组 6 格宽的体型）。 */
    public double getBodyRadius() {
        return this.getBbWidth() * 0.5D;
    }

    public boolean isExecutingSkill() {
        return this.castBusyTicks > 0 || this.caster.isPulling();
    }

    public ServerBossEvent getBossEvent() {
        return bossEvent;
    }

    public BlockPos getHomePos() {
        return homePos;
    }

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

    public boolean isPassive() {
        return passive;
    }

    public boolean isSoloMode() {
        return soloMode;
    }

    // ==================== 动画同步 ====================

    public int trollAnimCode() {
        return this.entityData.get(DATA_ANIM);
    }

    public int trollAnimStartTick() {
        return this.entityData.get(DATA_ANIM_TICK);
    }

    public int trollAnimSerial() {
        return this.entityData.get(DATA_ANIM_SERIAL);
    }

    /** 服务端播放一段动画（客户端经同步数据驱动模型）。 */
    public void playTrollAnim(TrollAnim anim) {
        if (this.level().isClientSide()) return;
        this.entityData.set(DATA_ANIM, anim.ordinal());
        this.entityData.set(DATA_ANIM_TICK, this.tickCount);
        this.entityData.set(DATA_ANIM_SERIAL, this.entityData.get(DATA_ANIM_SERIAL) + 1);
    }

    public boolean isMovingFlag() {
        return this.entityData.get(DATA_MOVING);
    }

    private void setMovingFlag(boolean moving) {
        this.entityData.set(DATA_MOVING, moving);
    }

    // ==================== BOSS 台词（本地化） ====================

    /**
     * 以本地化方式向全场玩家播报 BOSS 台词（fallback）。
     * 当 {@code etbw2_boss_dialogs} 模组已加载时，台词统一由该模组接管显示，此处跳过避免重复。
     */
    private void speak(String translationKey) {
        if (this.level().isClientSide()) return;
        if (net.minecraftforge.fml.ModList.get().isLoaded("etbw2_boss_dialogs")) return;
        Component line = Component.translatable(translationKey)
                .withStyle(s -> s.withColor(0xAA44FF).withBold(true));
        for (Player player : this.level().players()) {
            player.sendSystemMessage(line);
        }
    }

    private static String skillLineKey(SkillType skill) {
        return switch (skill) {
            case ROTTEN_STOMP -> "message.etbw2.troll.skill_rotten_stomp";
            case GLOOM_CAGE -> "message.etbw2.troll.skill_gloom_cage";
            case DOOM_SPRINT -> "message.etbw2.troll.skill_doom_sprint";
            case SHADOW_SUMMON -> "message.etbw2.troll.skill_shadow_summon";
            case GLOOM_BEAM -> "message.etbw2.troll.skill_gloom_beam";
            case ABYSSAL_CLAW -> "message.etbw2.troll.skill_abyssal_claw";
            case GROUND_SMASH -> "message.etbw2.troll.skill_ground_smash";
            case ABYSSAL_PULL -> "message.etbw2.troll.skill_abyssal_pull";
            case skill_combo_smash -> "message.etbw2.troll.skill_combo_smash";
            case ABYSSAL_ORB -> "message.etbw2.troll.skill_abyssal_orb";
            case WHIRLWIND_CLAW -> "message.etbw2.troll.skill_whirlwind_claw";
        };
    }

    // ==================== NBT ====================

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("SpawnAnimDone", spawnAnimDone);
        tag.putBoolean("PhaseTwoTriggered", phaseTwoTriggered);
        tag.putInt("LastDamageTick", this.lastDamageTick);
        tag.putBoolean("PhaseTwo", isPhaseTwo());
        tag.putInt("Stage", this.stage);
        tag.putBoolean("WardShieldActive", this.wardShieldActive);
        tag.putInt("SummonWave2Ticks", this.summonWave2Ticks);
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
        if (tag.contains("LastDamageTick")) {
            this.lastDamageTick = tag.getInt("LastDamageTick");
        }
        this.stage = Math.max(1, Math.min(2, tag.getInt("Stage")));
        this.entityData.set(DATA_PHASE_TWO, tag.getBoolean("PhaseTwo"));
        this.wardShieldActive = tag.getBoolean("WardShieldActive");
        this.entityData.set(DATA_WARD_SHIELD, this.wardShieldActive);
        this.summonWave2Ticks = tag.contains("SummonWave2Ticks") ? tag.getInt("SummonWave2Ticks") : -1;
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
            this.entityData.set(DATA_SPAWNING, true);
        }
        if (this.stage == 2) {
            var attr = this.getAttribute(Attributes.MOVEMENT_SPEED);
            if (attr != null) attr.setBaseValue(SPEED_P2);
        }
    }

    // ==================== 主 tick ====================

    @Override
    public void aiStep() {
        super.aiStep();
        if (!this.level().isClientSide()) {
            serverAiTick();
        }
    }

    @Override
    public void tick() {
        super.tick();
        // 底部紫色漂浮粒子（客户端）
        if (this.level().isClientSide() && !this.isDeadOrDying()) {
            if (this.tickCount % 3 == 0) {
                this.level().addParticle(ParticleTypes.PORTAL,
                        this.getX() + (random.nextDouble() - 0.5) * this.getBbWidth(),
                        this.getY() + 0.1,
                        this.getZ() + (random.nextDouble() - 0.5) * this.getBbWidth(),
                        (random.nextDouble() - 0.5) * 0.05,
                        -0.05 - random.nextDouble() * 0.05,
                        (random.nextDouble() - 0.5) * 0.05);
            }
            if (this.tickCount % 6 == 0) {
                this.level().addParticle(ParticleTypes.REVERSE_PORTAL,
                        this.getX() + (random.nextDouble() - 0.5) * this.getBbWidth(),
                        this.getY() + 0.05,
                        this.getZ() + (random.nextDouble() - 0.5) * this.getBbWidth(),
                        0, -0.02, 0);
            }
        }
    }

    private void serverAiTick() {
        // 血条同步（每服务端刻；含出场/变身/死亡演出全程）
        this.bossEvent.setProgress(Mth.clamp(this.getHealth() / this.getMaxHealth(), 0.0F, 1.0F));
        if (deathFinal) return; // 死亡演出已收尾，交还原版死亡流程

        if (deathRitualTicks >= 0) {
            tickDeathRitual();
            return;
        }
        if (spawnGraceTicks > 0) {
            spawnGraceTicks--;
            hoverTick();
            tickSpawnParticles();
            if (spawnGraceTicks == 0) {
                endSpawnEntrance();
            }
            return;
        }
        if (stageTransitionTicks > 0) {
            stageTransitionTicks--;
            hoverTickUnlessCaster();
            return;
        }

        // 技能内部状态推进（场域 / 冲撞 / 牵引 / 射线 / 旋爪）
        caster.updateTick();

        // busy 窗口：技能演出期间不抽取下一大招；技能结束后立即启动下一轮计时
        if (castBusyTicks > 0 && --castBusyTicks == 0) {
            ultTicks = ultCooldownTicks();
            caster.clearCurrentSkill();
            setCurrentSkillData(null);
        }

        // 本模组：竞技场参战/脱战/回血
        this.soloMode = this.level().players().size() <= 1;
        checkEngagement();
        tickRegen();
        checkPassiveDisengage();

        // 仆从寿命衰减
        tickMinionDecay();

        // 二阶段技能4：影盾持续特效 / 第二批召唤倒计时 / 破盾判定
        tickWardShield();

        ServerPlayer target = passive ? null : pickTarget();
        this.combatTarget = target;
        if (target != null) {
            this.setTarget(target);
            // 大招轮（仅空闲时计时）
            if (castBusyTicks == 0 && --ultTicks <= 0) {
                castUltimate(target);
            }
            if (caster.isCharging()) {
                // 冲撞位移完全由 SkillCaster 接管：停掉幻翼追击防双倍位移；
                // 蓄力阶段僵直（IDLE 姿态），冲刺段切 MOVING 姿态。
                stopChase();
                setMovingFlag(caster.isChargeDashing());
            } else {
                // 全程追击（含射线/牵引/旋爪/践踏/囚笼演出中）
                flyToTarget(target);
                if (castBusyTicks == 0 && inMeleeRange(target)) {
                    tryMeleeAttack(target);
                }
                setMovingFlag(true);
            }
            faceTarget(target);
        } else {
            setMovingFlag(false);
            stopChase();
            Vec3 v = this.getDeltaMovement();
            this.setDeltaMovement(v.x * 0.2D, v.y, v.z * 0.2D);
            if (passive && homePos != BlockPos.ZERO) {
                driftHome();
            }
            hoverTickUnlessCaster();
        }

        checkFullReset();
    }

    private int ultCooldownTicks() {
        return ModConfigs.SKILL_COOLDOWN_SECONDS.get() * 20;
    }

    // ==================== 出场演出 ====================

    /** 由召唤流程（祭坛 / 仪式处理器）调用：出场降临动画 + 无敌窗口 + 出场台词。 */
    public void beginSpawnEntrance() {
        if (this.level().isClientSide()) return;
        this.spawnGraceTicks = SPAWN_GRACE_TICKS;
        this.setInvulnerable(true);
        this.playTrollAnim(TrollAnim.SPAWN);
    }

    private void tickSpawnParticles() {
        if (this.tickCount % 4 != 0) return;
        ServerLevel sl = (ServerLevel) this.level();
        double r = this.getBodyRadius();
        sl.sendParticles(ParticleTypes.PORTAL,
                this.getX(), this.getY() + this.getBbHeight() * 0.5D, this.getZ(),
                8, r, this.getBbHeight() * 0.4D, r, 0.05D);
    }

    private void endSpawnEntrance() {
        this.entityData.set(DATA_SPAWNING, false);
        this.spawnAnimDone = true;
        this.setInvulnerable(false);
        this.setHealth(this.getMaxHealth());
        this.bossEvent.setVisible(true);
        this.bossEvent.setProgress(1.0F);
        this.ultTicks = ultCooldownTicks();
        speak("message.etbw2.troll.spawn");

        // 将当前竞技场内所有玩家加入参战集合（按结构范围判定）
        for (Player p : this.level().players()) {
            if (!p.isAlive() || !isInStructure(p)) continue;
            engagedPlayers.add(p.getUUID());
            everEngaged.add(p.getUUID());
            if (p instanceof ServerPlayer sp) {
                bossEvent.addPlayer(sp);
                ModNetwork.sendToPlayer(sp, new BossMusicPacket(true, false));
            }
        }
    }

    // ==================== 索敌 ====================

    /** 战斗判定中心：已绑定祭坛 = 祭坛坐标；否则回退为实体自身位置（保证 /summon 也能正常索敌）。 */
    private BlockPos combatCenter() {
        return homePos != BlockPos.ZERO ? homePos : this.blockPosition();
    }

    /**
     * 仇恨选择：150 格（圈心）内、非旁观者；10 秒内的攻击者短暂优先复仇，到期回到最近狩猎。
     */
    @Nullable
    private ServerPlayer pickTarget() {
        if (!(this.level() instanceof ServerLevel serverLevel)) return null;
        double radius = ModConfigs.COMBAT_ARENA_RADIUS.get();
        double limit = radius * radius;
        long now = this.level().getGameTime();
        if (recentAttackers.size() > 8) {
            recentAttackers.entrySet().removeIf(e -> now - e.getValue() > 200L);
        }
        ServerPlayer best = null;
        double bestDist = Double.MAX_VALUE;
        boolean bestAggro = false;
        BlockPos center = combatCenter();
        for (ServerPlayer p : serverLevel.players()) {
            if (p.isSpectator() || !p.isAlive()) continue;
            double d = p.distanceToSqr(center.getX() + 0.5D, center.getY() + 0.5D, center.getZ() + 0.5D);
            if (d > limit) continue;
            Long t = recentAttackers.get(p.getUUID());
            boolean aggro = t != null && now - t <= 200L; // 10s 内攻击过才优先
            if (best == null) {
                best = p;
                bestDist = d;
                bestAggro = aggro;
                continue;
            }
            if (aggro != bestAggro) {
                if (aggro) {
                    best = p;
                    bestDist = d;
                    bestAggro = true;
                }
                continue;
            }
            if (aggro) {
                Long bt = recentAttackers.get(best.getUUID());
                if (bt != null && t != null && t > bt) {
                    best = p;
                    bestDist = d;
                }
            } else if (d < bestDist) {
                best = p;
                bestDist = d;
            }
        }
        return best;
    }

    private boolean inMeleeRange(Player target) {
        double range = this.getBodyRadius() + MELEE_REACH;
        return this.distanceToSqr(target) <= range * range;
    }

    // ==================== 近战双轨 ====================

    /** 空闲近战（仅 busy==0 调用）：3s 冷却到后 50/50 抽取普攻或挥爪。 */
    private void tryMeleeAttack(ServerPlayer target) {
        long now = this.tickCount;
        if (now - lastMeleeAnimTick < MELEE_ATTACK_INTERVAL_TICKS) {
            return; // 共享冷却中：不重复伤害也不重置动画，保证每次 attack 完整播完
        }
        lastMeleeAnimTick = now;
        if (this.random.nextBoolean()) {
            meleeClawHit(target, true);
        } else {
            meleeBasicHit(target, true);
        }
    }

    /** 普通攻击：4/6 点物理伤害 + attack 动画。 */
    public void meleeBasicHit(ServerPlayer target, boolean withLine) {
        float dmg = (stage == 1 ? MELEE_DMG_P1 : MELEE_DMG_P2)
                * ShadowArmorHelper.getSkillScale(target, false);
        if (dmg > 0.0F) {
            target.hurt(this.damageSources().mobAttack(this), dmg);
        }
        playTrollAnim(TrollAnim.ATTACK);
        if (withLine && meleeLineArmed) {
            meleeLineArmed = false;
            speak(skillLineKey(SkillType.ABYSSAL_CLAW));
        }
    }

    /** 黯影挥爪：6/10 点 + 击飞（二阶段附加 5s 腐蚀）+ attack 动画。 */
    public void meleeClawHit(ServerPlayer target, boolean withLine) {
        float base = stage == 1 ? CLAW_DMG_P1 : CLAW_DMG_P2;
        float dmg = base * ShadowArmorHelper.getSkillScale(target, false);
        if (dmg > 0.0F && target.hurt(this.damageSources().mobAttack(this), dmg)) {
            bossKb(target);
            if (stage == 2 && !ShadowArmorHelper.isWearingShadowImmuneSet(target)) {
                target.addEffect(ShadowCorrosionEffect.createInstance(0, 5 * 20));
            }
        }
        playTrollAnim(TrollAnim.ATTACK);
        if (withLine) {
            meleeLineArmed = false;
            speak(skillLineKey(SkillType.ABYSSAL_CLAW));
        }
    }

    /** 技能击飞（挥爪 / 冲撞 / 震地衔接）。 */
    public void bossKb(LivingEntity target) {
        double dx = target.getX() - this.getX();
        double dz = target.getZ() - this.getZ();
        target.knockback(1.6D, dx, dz);
    }

    /** 牵引瞬移脱离：立即结束本技能并下一刻重抽（跳过后续衔接）。 */
    public void interruptSkill() {
        this.castBusyTicks = 0;
        this.ultTicks = 0;
    }

    // ==================== 大招轮 ====================

    private static final List<SkillType> POOL_P1 = List.of(
            SkillType.ROTTEN_STOMP, SkillType.GLOOM_CAGE, SkillType.DOOM_SPRINT,
            SkillType.SHADOW_SUMMON, SkillType.GLOOM_BEAM, SkillType.GROUND_SMASH,
            SkillType.ABYSSAL_PULL, SkillType.ABYSSAL_ORB);
    private static final List<SkillType> POOL_P2 = List.of(
            SkillType.ROTTEN_STOMP, SkillType.GLOOM_CAGE, SkillType.DOOM_SPRINT,
            SkillType.SHADOW_SUMMON, SkillType.GLOOM_BEAM, SkillType.GROUND_SMASH,
            SkillType.ABYSSAL_PULL, SkillType.skill_combo_smash, SkillType.ABYSSAL_ORB,
            SkillType.WHIRLWIND_CLAW);
    private final List<SkillType> ultimateBag = new ArrayList<>();
    private int ultimateBagStage = 0;

    private void castUltimate(ServerPlayer target) {
        List<SkillType> pool = new ArrayList<>(stage == 1 ? POOL_P1 : POOL_P2);
        // 召役每阶段只生成一次；完成后从后续洗牌袋中移除，避免抽到无效果的空技能。
        if (summonDone) {
            pool.remove(SkillType.SHADOW_SUMMON);
        }
        if (ultimateBagStage != stage || ultimateBag.isEmpty()) {
            ultimateBag.clear();
            ultimateBag.addAll(pool);
            ultimateBagStage = stage;
            Collections.shuffle(ultimateBag, new java.util.Random(this.random.nextLong()));
            if (ultimateBag.size() > 1 && ultimateBag.get(0).ordinal() == lastSkill) {
                Collections.swap(ultimateBag, 0, 1);
            }
        }
        SkillType skill = ultimateBag.remove(ultimateBag.size() - 1);
        lastSkill = skill.ordinal();
        meleeLineArmed = true; // 新一轮周期：普攻台词重 armed
        setCurrentSkillData(skill);
        if (skill == SkillType.SHADOW_SUMMON) {
            summonDone = true;
        }
        speak(skillLineKey(skill));
        int busy = caster.beginSkill(skill, target);
        castBusyTicks = busy;
        if (busy == 0) {
            ultTicks = ultCooldownTicks(); // 球不锁：立即进入下一轮计时
        }
    }

    // ==================== 阶段转换 ====================

    private void maybeEnterStageTwo() {
        // 死亡优先：致命一击时 super.hurt() 内部已调用 die()→startDeathRitual()（血量被设为 1），
        // 若此处继续判定「血量 ≤ 阈值」会误触发二阶段变身并 playTrollAnim(STAGE_TWO) 顶掉 death 动画
        // → 死亡瞬间必须先走死亡演出。
        if (deathStarted || deathRitualTicks >= 0 || deathFinal || this.isDeadOrDying()) return;
        if (phaseTwoTriggered || stage != 1) return;
        if (this.getHealth() > ModConfigs.PHASE_TWO_THRESHOLD.get()) return;
        phaseTwoTriggered = true;
        stage = 2;
        stageTransitionTicks = STAGE_TRANSITION_TICKS;
        // 变身打断进行中的技能演出
        caster.cancelAll();
        castBusyTicks = 0;
        summonDone = false; // 二阶段允许再召一次
        this.entityData.set(DATA_PHASE_TWO, true);
        playTrollAnim(TrollAnim.STAGE_TWO);
        this.level().broadcastEntityEvent(this, (byte) 10);
        var speed = this.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) speed.setBaseValue(SPEED_P2);
        speak("message.etbw2.troll.stage_two");

        if (this.level() instanceof ServerLevel sl) {
            sl.sendParticles(ParticleTypes.REVERSE_PORTAL,
                    this.getX(), this.getY() + this.getBbHeight() * 0.5D, this.getZ(),
                    60, this.getBodyRadius(), this.getBbHeight() * 0.4D, this.getBodyRadius(), 0.2D);
            sl.playSound(null, this.blockPosition(), ModSounds.TROLL_STAGE_TWO.get(),
                    SoundSource.HOSTILE, 2.0F, 1.0F);
        }
    }

    // ==================== 伤害接入 ====================

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (this.level().isClientSide()) return false;
        // 二阶段影盾：绝对无敌，任何伤害无效；唯一例外是 /kill 强杀（GENERIC_KILL）。
        if (this.wardShieldActive && !source.is(DamageTypes.GENERIC_KILL)) {
            if (this.level() instanceof ServerLevel sl) {
                sl.sendParticles(ParticleTypes.REVERSE_PORTAL,
                        this.getX(), this.getY() + this.getBbHeight() * 0.5D, this.getZ(),
                        6, this.getBodyRadius() * 0.9D, this.getBbHeight() * 0.5D,
                        this.getBodyRadius() * 0.9D, 0.08D);
            }
            return false;
        }
        if (deathRitualTicks >= 0 || spawnGraceTicks > 0 || stageTransitionTicks > 0) {
            return false;
        }
        // 免疫：魔法伤害与真·暗影伤害
        if (source.is(DamageTypes.MAGIC) || source.is(DamageTypes.INDIRECT_MAGIC)
                || source.is(ModDamageSources.SHADOW_DAMNATION)) {
            return false;
        }
        // 黯影旋爪能量场护盾（抵消 4 点来袭伤害，持续至技能结束）
        amount = caster.shieldFilter(amount);
        if (amount <= 0.0F) return false;

        // 额外固定减伤（先乘后走原版护甲结算）
        float finalDamage = (float) (amount * EXTRA_REDUCTION_MULT);
        boolean result = super.hurt(source, finalDamage);
        if (result) {
            if (source.getEntity() instanceof Player p) {
                recentAttackers.put(p.getUUID(), this.level().getGameTime());
                if (recentAttackers.size() > 16) {
                    recentAttackers.entrySet().removeIf(e ->
                            this.level().getGameTime() - e.getValue() > 20L * 60L);
                }
            }
            if (source.getEntity() instanceof LivingEntity le && !(le instanceof Player)) {
                this.setTarget(le);
            }
            lastDamageTick = this.tickCount;
            // 被动待战中遭到攻击 → 取消被动、重新锁定攻击者
            if (passive && source.getEntity() instanceof Player p) {
                passive = false;
                this.setTarget(p);
                engagedPlayers.add(p.getUUID());
                everEngaged.add(p.getUUID());
                if (p instanceof ServerPlayer sp && !bossEvent.getPlayers().contains(sp)) {
                    bossEvent.addPlayer(sp);
                }
            }
            maybeEnterStageTwo();
        }
        return result;
    }

    // ==================== 死亡演出 ====================

    @Override
    public void die(DamageSource source) {
        if (!this.level().isClientSide() && !deathStarted) {
            startDeathRitual(source);
            return; // 延后真正死亡：先播完 death 动画 + 漩涡演出
        }
        super.die(source);
    }

    private void startDeathRitual(DamageSource source) {
        deathStarted = true;
        deathRitualTicks = 0;
        deathSource = source;
        this.deathStartY = this.getY();
        this.setHealth(1.0F);
        // 停止一切位移（不设 NoAi：死亡演出必须继续由 serverAiTick 驱动）
        this.setDeltaMovement(Vec3.ZERO);
        this.setNoGravity(true);
        this.stopChase();
        this.bossEvent.setVisible(false);
        caster.cancelAll();
        castBusyTicks = 0;
        // BOSS 死亡：影盾与待召唤批次一并清除（无需播放解除台词）
        this.wardShieldActive = false;
        this.entityData.set(DATA_WARD_SHIELD, false);
        this.summonWave2Ticks = -1;
        playTrollAnim(TrollAnim.DEATH);
        speak("message.etbw2.troll.death");
        cleanupAllMinions(true);
        for (Player player : this.level().players()) {
            player.removeEffect(ModEffects.SHADOW_CORROSION.get());
            if (player instanceof ServerPlayer sp) {
                ModNetwork.sendToPlayer(sp, new BossMusicPacket(false, true));
            }
        }
        restoreAltarBlocks();
        ACTIVE_BOSSES.remove(this);
    }

    private void tickDeathRitual() {
        deathRitualTicks++;
        ServerLevel level = (ServerLevel) this.level();
        double progress = deathRitualTicks / (double) DEATH_RITUAL_TICKS;
        // 每刻重申：彻底锁死位移
        this.setDeltaMovement(Vec3.ZERO);
        this.stopChase();
        // 沉入漩涡：脚底锚点 deathStartY 不动，BOSS 缓慢下沉约 2 格没入漩涡
        double sink = 2.0D * progress;
        this.setPos(this.getX(), this.deathStartY - sink, this.getZ());
        // 暗紫漩涡粒子：固定在脚底地面锚点，逆时针螺旋收紧
        double baseY = this.deathStartY - 0.85D;
        double ang = deathRitualTicks * 0.35D;
        double r = Math.max(0.4D, this.getBodyRadius() * (1.0D - progress * 0.7D));
        for (int i = 0; i < 3; i++) {
            double a = ang + i * (Math.PI * 2.0D / 3.0D);
            level.sendParticles(ParticleTypes.REVERSE_PORTAL,
                    this.getX() + Math.cos(a) * r, baseY, this.getZ() + Math.sin(a) * r,
                    1, 0.0D, 0.05D, 0.0D, 0.08D);
        }
        double a2 = -ang * 1.6D;
        double r2 = Math.max(0.2D, r * 0.45D);
        level.sendParticles(ParticleTypes.PORTAL,
                this.getX() + Math.cos(a2) * r2, baseY - 0.1D, this.getZ() + Math.sin(a2) * r2,
                1, 0.0D, -0.05D, 0.0D, 0.06D);
        if (deathRitualTicks >= DEATH_RITUAL_TICKS) {
            finishDeathRitual();
        }
    }

    private void finishDeathRitual() {
        // 把掉落点抬回死亡瞬间脚底高度（BOSS 已沉入地下，避免掉落物卡进方块）
        this.setPos(this.getX(), this.deathStartY + 0.5D, this.getZ());
        this.setHealth(0.0F);
        this.deathRitualTicks = -1;
        this.deathFinal = true;
        // 交还原版死亡流程：触发战利品表、经验与 LivingDeathEvent
        super.die(deathSource != null ? deathSource : this.damageSources().generic());
    }

    // ==================== 悬浮与移动 ====================

    /** 当前阶段追击速度（格/秒）。 */
    private double chaseBlocksPerSec() {
        return PLAYER_WALK_SPEED * (stage == 1 ? CHASE_MULT_P1 : CHASE_MULT_P2);
    }

    /** 幻翼式追击：把目标点（脚下地面 +1 的低空悬浮高度）喂给移动控制器，由控制器执行位移。 */
    private void flyToTarget(Player target) {
        if (this.tickCount % 10 == 0) {
            updateHoverGround();
        }
        double groundHere = this.hoverGroundY;
        // 前视地面：向目标方向提前取样，遇上坡/台阶提前抬升
        double dxT = target.getX() - this.getX();
        double dzT = target.getZ() - this.getZ();
        double distT = Math.sqrt(dxT * dxT + dzT * dzT);
        double aheadGround = groundHere;
        if (distT > 1.0E-4D) {
            double ax = this.getX() + dxT / distT * OBSTACLE_LOOKAHEAD;
            double az = this.getZ() + dzT / distT * OBSTACLE_LOOKAHEAD;
            aheadGround = groundHeightAt(ax, az, Math.max(this.getY(), groundHere) + 2.0D);
        }
        double baseHover = Math.max(groundHere, aheadGround) + 1.0D;
        double targetY = Math.max(baseHover, this.getY() - 1.0D);
        this.moveControl.setWantedPosition(target.getX(), targetY, target.getZ(), 1.0D);
    }

    private void stopChase() {
        if (this.moveControl instanceof PhantomChaseMoveControl ctl) {
            ctl.requestStop();
        }
    }

    private void hoverTickUnlessCaster() {
        if (!caster.isHoverPaused()) {
            hoverTick();
        }
    }

    private void faceTarget(Player target) {
        Vec3 dir = target.position().subtract(this.position());
        if (dir.lengthSqr() < 1.0E-4) return;
        double yaw = Math.toDegrees(Math.atan2(-dir.x, dir.z));
        this.setYRot((float) yaw);
        this.yHeadRot = this.getYRot();
    }

    /** 指定 XZ 列在参考高度附近向下扫描实心顶面。 */
    private double groundHeightAt(double x, double z, double refY) {
        int baseX = Mth.floor(x);
        int baseZ = Mth.floor(z);
        int startY = Mth.floor(refY);
        int minY = Math.max(this.level().getMinBuildHeight(), startY - 12);
        for (int y = startY; y >= minY; y--) {
            BlockPos p = new BlockPos(baseX, y, baseZ);
            var state = this.level().getBlockState(p);
            if (!state.isAir() && !state.getCollisionShape(this.level(), p).isEmpty()) {
                return y + 1.0D;
            }
        }
        return this.level().getMinBuildHeight() + 1.0D;
    }

    /** 前方是否有 1~2 格高障碍（撞墙前预判，用于提前起跳；考虑宽体，左右各取样）。 */
    private boolean isObstacleAhead(double dirX, double dirZ) {
        if (dirX * dirX + dirZ * dirZ < 1.0E-6D) return false;
        double len = Math.sqrt(dirX * dirX + dirZ * dirZ);
        double nx = dirX / len;
        double nz = dirZ / len;
        double feetY = this.getY();
        double half = this.getBodyRadius();
        double[][] samples = {
                {this.getX() + nx * (OBSTACLE_LOOKAHEAD + half), this.getZ() + nz * (OBSTACLE_LOOKAHEAD + half)},
                {this.getX() + nx * (OBSTACLE_LOOKAHEAD + half) - nz * half,
                        this.getZ() + nz * (OBSTACLE_LOOKAHEAD + half) + nx * half},
                {this.getX() + nx * (OBSTACLE_LOOKAHEAD + half) + nz * half,
                        this.getZ() + nz * (OBSTACLE_LOOKAHEAD + half) - nx * half},
        };
        for (double[] s : samples) {
            int bx = Mth.floor(s[0]);
            int bz = Mth.floor(s[1]);
            for (int dy = 1; dy <= 2; dy++) {
                BlockPos p = new BlockPos(bx, Mth.floor(feetY) + dy, bz);
                var state = this.level().getBlockState(p);
                if (!state.isAir() && !state.getCollisionShape(this.level(), p).isEmpty()) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 扫描脚下实心方块顶面并记录 hoverGroundY。 */
    private void updateHoverGround() {
        int startY = Math.max(this.level().getMinBuildHeight(), this.blockPosition().getY());
        double gy = this.blockPosition().getY();
        for (int y = startY; y >= this.level().getMinBuildHeight() && y > startY - 12; y--) {
            BlockPos p = new BlockPos(this.blockPosition().getX(), y, this.blockPosition().getZ());
            var state = this.level().getBlockState(p);
            if (!state.isAir() && !state.getCollisionShape(this.level(), p).isEmpty()) {
                gy = y + 1.0D;
                break;
            }
        }
        hoverGroundY = Math.max(this.level().getMinBuildHeight() + 1.0D, gy);
    }

    private void hoverTick() {
        this.setNoGravity(true);
        if (this.tickCount % 10 == 0) {
            updateHoverGround();
        }
        double targetY = hoverGroundY + 1.0D; // 低空 1 格悬浮（0~3 允许范围）
        Vec3 v = this.getDeltaMovement();
        double vy = Mth.clamp((targetY - this.getY()) * 0.2D, -0.6D, 0.6D);
        this.setDeltaMovement(v.x, vy, v.z);
    }

    /**
     * 幻翼式移动控制（分阶段倍速 · 只低空）：
     * 由 {@code Mob.serverAiStep} 每服务端刻驱动（operation=MOVE_TO 时执行）：
     * 朝向目标点 → 水平按 {@link #chaseBlocksPerSec()} 推进、垂直小幅缓动 →
     * 用 {@code move(MoverType.SELF, …)} 显式位移（带碰撞且必然生效）。
     */
    private class PhantomChaseMoveControl extends MoveControl {
        private final AbyssalShadowTroll boss;

        PhantomChaseMoveControl(AbyssalShadowTroll boss) {
            super(boss);
            this.boss = boss;
        }

        void requestStop() {
            this.operation = Operation.WAIT;
        }

        boolean chasing() {
            return this.operation == Operation.MOVE_TO;
        }

        @Override
        public void tick() {
            if (this.operation != Operation.MOVE_TO) return;
            double dx = this.wantedX - this.boss.getX();
            double dy = this.wantedY - this.boss.getY();
            double dz = this.wantedZ - this.boss.getZ();
            double d3 = Math.sqrt(dx * dx + dz * dz);
            double d2 = dx * dx + dy * dy + dz * dz;
            // 旋爪 / 践踏为贴身技能：期间跳过抵达停止，持续向目标追压
            boolean keepPressing = this.boss.caster.isWhirling() || this.boss.caster.isTrampling();
            if (!keepPressing && (d2 < 0.04D || (d3 < 0.05D && Math.abs(dy) < 0.35D))) {
                this.operation = Operation.WAIT;
                return;
            }
            this.boss.setYRot((float) (-Math.toDegrees(Math.atan2(dx, dz))));
            this.boss.yHeadRot = this.boss.getYRot();
            double step = this.boss.chaseBlocksPerSec() / 20.0D;
            double hx = d3 > 1.0E-6D ? dx / d3 * step : 0.0D;
            double hz = d3 > 1.0E-6D ? dz / d3 * step : 0.0D;
            boolean blocked = this.boss.horizontalCollision || this.boss.isObstacleAhead(dx, dz);
            double maxJumpY = this.boss.hoverGroundY + 1.0D + AUTO_JUMP_HEIGHT;
            double vy;
            if (blocked && this.boss.getY() < maxJumpY + 0.1D) {
                vy = AUTO_JUMP_RISE; // 自动跳跃：固定上升速度抬升，期间保持水平推进
            } else {
                vy = Mth.clamp(dy * 0.2D, -0.1D, 0.1D); // 常规低空缓动
            }
            this.boss.move(MoverType.SELF, new Vec3(hx, vy, hz));
        }
    }

    // ==================== 被动待战 / 参战 / 回血（本模组自有） ====================

    /** 每 tick 检查玩家是否仍在竞技场结构范围内，维护参战集合与 BGM。 */
    private void checkEngagement() {
        if (homePos == BlockPos.ZERO) return;
        List<ServerPlayer> allPlayers = new ArrayList<>();
        for (Player p : this.level().players()) {
            if (p.isAlive() && p instanceof ServerPlayer sp) allPlayers.add(sp);
        }
        boolean solo = allPlayers.size() <= 1;

        for (ServerPlayer sp : allPlayers) {
            if (solo) {
                engagedPlayers.add(sp.getUUID());
                everEngaged.add(sp.getUUID());
                if (!bossEvent.getPlayers().contains(sp)) {
                    bossEvent.addPlayer(sp);
                }
            } else if (isInStructure(sp)) {
                engagedPlayers.add(sp.getUUID());
                everEngaged.add(sp.getUUID());
                if (!bossEvent.getPlayers().contains(sp)) {
                    bossEvent.addPlayer(sp);
                }
            } else if (engagedPlayers.remove(sp.getUUID())) {
                lastDisengagedPlayer = sp.getUUID();
                ModNetwork.sendToPlayer(sp, new BossMusicPacket(false, true));
                bossEvent.removePlayer(sp);
                ShadowLoom.LOGGER.debug("玩家 {} 离开竞技场结构，脱战", sp.getName().getString());
            }
        }
        if (solo) return; // 单人模式不脱战、不重置
        if (engagedPlayers.isEmpty() && !caster.isPulling()) {
            goPassive();
        }
    }

    /** 长时间未受击且场内人数 ≥3 → 返回中心、脱离仇恨、静待再战。 */
    private void checkPassiveDisengage() {
        if (passive || soloMode) return;
        int noDamageTicks = this.tickCount - this.lastDamageTick;
        if (noDamageTicks < ModConfigs.REGEN_DELAY_SECONDS.get() * 20) return;
        int inArena = 0;
        for (Player sp : this.level().players()) {
            if (sp.isAlive() && isInStructure(sp)) inArena++;
        }
        if (inArena <= 2) return; // 1~2 人仍在场内：维持战斗
        goPassive();
    }

    private void goPassive() {
        if (passive) return;
        passive = true;
        this.setTarget(null);
        this.getNavigation().stop();
        speak("message.etbw2.troll.passive");
    }

    /** 被动待战：返回祭坛中心静候玩家重返再战。 */
    private void driftHome() {
        double cx = homePos.getX() + 0.5D;
        double cz = homePos.getZ() + 0.5D;
        double dx = cx - this.getX();
        double dz = cz - this.getZ();
        double d = Math.sqrt(dx * dx + dz * dz);
        if (d > 1.0D) {
            double speed = 0.25D;
            this.setDeltaMovement(dx / d * speed, this.getDeltaMovement().y, dz / d * speed);
        } else {
            this.setDeltaMovement(0.0D, this.getDeltaMovement().y, 0.0D);
        }
    }

    /** 长时间未受击则按配置持续回血。 */
    private void tickRegen() {
        if (engagedPlayers.isEmpty() && !passive) return;
        if (this.getHealth() >= this.getMaxHealth()) return;
        int delayTicks = ModConfigs.REGEN_DELAY_SECONDS.get() * 20;
        int intervalTicks = ModConfigs.REGEN_INTERVAL_SECONDS.get() * 20;
        if (intervalTicks <= 0) return;
        int noDamageTicks = this.tickCount - this.lastDamageTick;
        if (noDamageTicks >= delayTicks && (noDamageTicks - delayTicks) % intervalTicks == 0) {
            this.heal(ModConfigs.REGEN_AMOUNT.get().floatValue());
            healTick++;
            if (this.level() instanceof ServerLevel) {
                for (int i = 0; i < 6; i++) {
                    this.level().addParticle(ParticleTypes.HEART,
                            this.getX() + (random.nextDouble() - 0.5) * 1.5,
                            this.getY() + random.nextDouble() * this.getBbHeight(),
                            this.getZ() + (random.nextDouble() - 0.5) * 1.5,
                            0, 0.1, 0);
                }
            }
        }
    }

    /** 完全重置：被动待战且所有玩家均脱离距离 → 复原祭坛、返还渊影之星、移除 BOSS。 */
    private void checkFullReset() {
        if (homePos == BlockPos.ZERO || !passive || soloMode || starReturned) return;
        List<ServerPlayer> allPlayers = new ArrayList<>();
        for (Player p : this.level().players()) {
            if (p.isAlive() && p instanceof ServerPlayer sp) allPlayers.add(sp);
        }
        for (ServerPlayer sp : allPlayers) {
            if (isWithinDisengageRadius(sp)) return; // 仍有玩家在脱离距离内，继续静候
        }
        this.bossEvent.setVisible(false);
        for (ServerPlayer sp : allPlayers) {
            ModNetwork.sendToPlayer(sp, new BossMusicPacket(false, true));
        }
        speak("message.etbw2.troll.disengage");
        returnShadowStar();
        this.starReturned = true;
        ACTIVE_BOSSES.remove(this);
        restoreAltarBlocks();
        this.discard();
    }

    private boolean isWithinDisengageRadius(Player p) {
        double dx = p.getX() - (homePos.getX() + 0.5D);
        double dz = p.getZ() - (homePos.getZ() + 0.5D);
        return Math.sqrt(dx * dx + dz * dz) <= ModConfigs.DISENGAGE_RADIUS.get();
    }

    /** 判断玩家是否处于暗影竞技场范围内（以中心祭坛为基准的正方形）。 */
    private boolean isInStructure(Player player) {
        if (homePos == BlockPos.ZERO) return false;
        int half = ModConfigs.ARENA_HALF_SIZE.get();
        double dx = Math.abs(player.getX() - (homePos.getX() + 0.5D));
        double dz = Math.abs(player.getZ() - (homePos.getZ() + 0.5D));
        double dy = Math.abs(player.getY() - (homePos.getY() + 0.5D));
        return dx <= half && dz <= half && dy <= 64.0D;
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

        var altarBe = sl.getBlockEntity(homePos);
        if (altarBe instanceof ShadowAltarBlockEntity altar) {
            altar.setActivated(false);
        }
        ShadowLoom.LOGGER.info("祭坛结构已恢复，共 {} 个方块", count);
    }

    /** 脱战后返还暗影之星：优先给最后重生的玩家，否则给最后脱战的玩家；始终仅返还一次。 */
    private void returnShadowStar() {
        ServerLevel level = (ServerLevel) this.level();
        UUID recipient = this.lastRespawnedPlayer != null ? this.lastRespawnedPlayer : this.lastDisengagedPlayer;
        net.minecraft.world.item.ItemStack star =
                new net.minecraft.world.item.ItemStack(sfmod.etbw2_core.init.ModItems.SHADOW_STAR.get());
        if (recipient != null) {
            Player p = level.getPlayerByUUID(recipient);
            if (p != null) {
                if (!p.addItem(star)) {
                    p.drop(star, false);
                } else {
                    p.sendSystemMessage(Component.translatable("message.etbw2.shadow_star_returned")
                            .withStyle(ChatFormatting.GOLD));
                }
                return;
            }
        }
        this.spawnAtLocation(star);
    }

    // ==================== 二阶段技能4：影盾与召唤批次 ====================

    /** 由 SkillCaster 在二阶段第一批召唤完成后调用：套上绝对无敌影盾并排定第二批。 */
    public void activateWardShield() {
        if (this.level().isClientSide()) return;
        this.wardShieldActive = true;
        this.entityData.set(DATA_WARD_SHIELD, true);
        this.summonWave2Ticks = SUMMON_WAVE2_DELAY_TICKS;
        speak("message.etbw2.troll.ward_shield_on");
        if (this.level() instanceof ServerLevel sl) {
            sl.sendParticles(ParticleTypes.REVERSE_PORTAL,
                    this.getX(), this.getY() + this.getBbHeight() * 0.5D, this.getZ(),
                    80, this.getBodyRadius(), this.getBbHeight() * 0.6D, this.getBodyRadius(), 0.12D);
        }
    }

    /** 解除影盾（杀光召唤小怪 / BOSS 死亡 / 退出战斗时调用）。 */
    public void deactivateWardShield() {
        if (!this.wardShieldActive && this.summonWave2Ticks <= 0) return;
        this.wardShieldActive = false;
        this.entityData.set(DATA_WARD_SHIELD, false);
        this.summonWave2Ticks = -1;
        speak("message.etbw2.troll.ward_shield_off");
    }

    /**
     * 影盾每刻维护：
     * ① 激活期间环绕粒子；
     * ② 第二批倒计时到点后召唤（二阶段两批召唤）；
     * ③ 破盾判定——本 BOSS 召唤的小怪全部死亡/移除时自动解除影盾（本版唯一破盾方式）。
     */
    private void tickWardShield() {
        if (this.level().isClientSide()) return;

        // ① 影盾环绕粒子（每隔几刻喷一次，避免开销）
        if (this.wardShieldActive && this.tickCount % 3 == 0 && this.level() instanceof ServerLevel sl) {
            double r = this.getBodyRadius() + 0.5D;
            double a = this.tickCount * 0.35D;
            sl.sendParticles(ParticleTypes.REVERSE_PORTAL,
                    this.getX() + Math.cos(a) * r, this.getY() + this.getBbHeight() * 0.5D + Math.sin(a) * 0.6D,
                    this.getZ() + Math.sin(a) * r, 3, 0.1D, 0.1D, 0.1D, 0.02D);
        }

        // ② 第二批倒计时（仅影盾激活期间推进）
        if (this.wardShieldActive && this.summonWave2Ticks > 0 && --this.summonWave2Ticks == 0) {
            caster.spawnSecondWave();
            this.summonWave2Ticks = -1;
        }

        // ③ 破盾判定：影盾激活且召唤小怪全部清空 → 解除
        if (this.wardShieldActive && this.summonWave2Ticks <= 0 && allSummonedMinionsGone()) {
            deactivateWardShield();
        }
    }

    /** 本 BOSS 召唤的小怪是否全部死亡/移除。 */
    private boolean allSummonedMinionsGone() {
        for (Mob minion : summonedMinions.keySet()) {
            if (minion.isAlive() && !minion.isRemoved()) return false;
        }
        return true;
    }

    // ==================== 仆从 ====================

    public void registerMinion(Mob minion) {
        summonedMinions.put(minion, 0);
    }

    /** 仆从寿命追踪：超过配置存活时长后按配置间隔扣血。 */
    private void tickMinionDecay() {
        if (summonedMinions.isEmpty()) return;
        int lifetimeTicks = ModConfigs.MINION_LIFETIME_SECONDS.get() * 20;
        int decayInterval = ModConfigs.MINION_DECAY_INTERVAL_TICKS.get();
        double decayDamage = ModConfigs.MINION_DECAY_DAMAGE.get();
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
            // 二阶段技能4召唤的单位永久存在（不衰减），只能被玩家击杀或随 BOSS 死亡清理
            boolean wardMinion = minion.getPersistentData().getBoolean("WardMinion");
            if (!wardMinion && age > lifetimeTicks && age % decayInterval == 0) {
                minion.hurt(minion.level().damageSources().generic(), (float) decayDamage);
                minion.level().addParticle(ParticleTypes.SOUL,
                        minion.getX(), minion.getY() + minion.getBbHeight() * 0.5D, minion.getZ(),
                        0, 0.05, 0);
            }
            // 持续锁定竞技场内的玩家（协助 BOSS）
            if (minion.getTarget() == null || !minion.getTarget().isAlive()) {
                Player nearest = null;
                double best = Double.MAX_VALUE;
                for (Player p : minion.level().players()) {
                    if (p.isSpectator() || !p.isAlive()) continue;
                    double d = p.distanceToSqr(minion);
                    if (d < best && d < 48.0D * 48.0D) {
                        best = d;
                        nearest = p;
                    }
                }
                if (nearest != null) minion.setTarget(nearest);
            }
        }
    }

    /** 清理所有 BOSS 召唤的小怪（仅 BOSS 死亡 / 移除时调用）。 */
    private void cleanupAllMinions(boolean withParticles) {
        UUID bossId = this.getUUID();
        for (Mob minion : summonedMinions.keySet()) {
            if (!minion.isAlive() || minion.isRemoved()) continue;
            if (withParticles) {
                for (int i = 0; i < 12; i++) {
                    minion.level().addParticle(ParticleTypes.SOUL,
                            minion.getX() + (random.nextDouble() - 0.5) * 1.5,
                            minion.getY() + minion.getBbHeight() * 0.5D,
                            minion.getZ() + (random.nextDouble() - 0.5) * 1.5,
                            (random.nextDouble() - 0.5) * 0.2,
                            random.nextDouble() * 0.3,
                            (random.nextDouble() - 0.5) * 0.2);
                }
            }
            minion.kill();
        }
        summonedMinions.clear();

        double r = ModConfigs.DISENGAGE_RADIUS.get();
        var scanArea = new net.minecraft.world.phys.AABB(this.blockPosition()).inflate(r);
        for (LivingEntity entity : this.level().getEntitiesOfClass(
                LivingEntity.class, scanArea, e -> e != this && !(e instanceof Player))) {
            if (!entity.getPersistentData().contains("ShadowBoss")) continue;
            if (!bossId.equals(entity.getPersistentData().getUUID("ShadowBoss"))) continue;
            if (withParticles) {
                for (int i = 0; i < 8; i++) {
                    entity.level().addParticle(ParticleTypes.SOUL,
                            entity.getX() + (random.nextDouble() - 0.5),
                            entity.getY() + entity.getBbHeight() * 0.5D,
                            entity.getZ() + (random.nextDouble() - 0.5),
                            (random.nextDouble() - 0.5) * 0.2,
                            random.nextDouble() * 0.3,
                            (random.nextDouble() - 0.5) * 0.2);
                }
            }
            entity.kill();
        }
    }

    // ==================== 牵引与瞬移道具联动 ====================

    public void trackPull(UUID uuid) {
        PULLED_PLAYERS.add(uuid);
    }

    public void untrackPull(UUID uuid) {
        PULLED_PLAYERS.remove(uuid);
    }

    public void breakActivePull() {
        this.caster.breakActivePull();
    }

    @Nullable
    public UUID pullTargetUuid() {
        return this.caster.currentPullTargetUuid();
    }

    /**
     * 玩家尝试使用末影珍珠 / 紫颂果等瞬移道具时的判定：
     * 二阶封锁（返回 true 取消使用）；一阶允许脱离并中断牵引（返回 false）。
     */
    public static boolean onTeleportItemUsed(ServerPlayer player) {
        if (player == null) return false;
        for (AbyssalShadowTroll boss : ACTIVE_BOSSES) {
            if (!boss.isAlive() || !boss.caster.isPulling()) continue;
            if (!player.getUUID().equals(boss.pullTargetUuid())) continue;
            return SkillCaster.onPlayerTeleportAttempt(boss, player);
        }
        return false;
    }

    // ==================== 杂项 ====================

    public static void registerActive(AbyssalShadowTroll troll) {
        ACTIVE_BOSSES.add(troll);
    }

    public static Set<AbyssalShadowTroll> getActiveBosses() {
        return ACTIVE_BOSSES;
    }

    public void setLastRespawnedPlayer(UUID uuid) {
        this.lastRespawnedPlayer = uuid;
    }

    public boolean wasEverEngaged(UUID uuid) {
        return everEngaged.contains(uuid);
    }

    /** 当前战斗目标（供渊影球等子实体追踪；无目标返回 null）。 */
    @Nullable
    public ServerPlayer getCombatTarget() {
        return this.combatTarget;
    }

    @Override
    public boolean removeWhenFarAway(double dist) {
        return false;
    }

    @Override
    public void checkDespawn() {
        if (this.level().getDifficulty() == Difficulty.PEACEFUL) {
            this.discard();
        }
    }

    @Override
    protected boolean shouldDespawnInPeaceful() {
        return true;
    }

    @Override
    public void remove(RemovalReason reason) {
        if (!this.level().isClientSide()) {
            for (UUID uuid : new HashSet<>(PULLED_PLAYERS)) {
                PULLED_PLAYERS.remove(uuid);
            }
            this.caster.cancelAll();
            ACTIVE_BOSSES.remove(this);
            this.bossEvent.removeAllPlayers();
        }
        super.remove(reason);
    }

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

    @Override
    public void handleEntityEvent(byte id) {
        if (id == 10) {
            this.level().playLocalSound(this.getX(), this.getY(), this.getZ(),
                    ModSounds.TROLL_STAGE_TWO.get(), this.getSoundSource(), 2.0F, 1.0F, false);
            return;
        }
        super.handleEntityEvent(id);
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return null;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource damageSource) {
        return null;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return null;
    }

    /** 供外部（如仪式处理器）确认当前是否有 BOSS 正在演出死亡，避免重复召唤。 */
    public boolean isDeathRitualRunning() {
        return this.deathRitualTicks >= 0;
    }

    /** 实体尺寸变更时同步一次脚下地面（外部改体型后用）。 */
    public void refreshHoverGround() {
        updateHoverGround();
    }

    /** 未使用的旧接口保留：是否正在释放技能。 */
    public boolean isCasting() {
        return this.castBusyTicks > 0;
    }

    /** 未使用的旧接口保留：当前追击速度（格/秒）。 */
    public double currentChaseSpeed() {
        return chaseBlocksPerSec();
    }
}
