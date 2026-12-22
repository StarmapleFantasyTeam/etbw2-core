package sfmod.etbw2_core.config;

import net.minecraftforge.common.ForgeConfigSpec;

import java.util.Collections;
import java.util.List;

public class ModConfigs {

    public static final ForgeConfigSpec SPEC;

    // === BOSS Configuration (BOSS 配置) ===
    public static final ForgeConfigSpec.IntValue BOSS_MAX_HEALTH;
    public static final ForgeConfigSpec.IntValue PHASE_TWO_THRESHOLD;
    public static final ForgeConfigSpec.DoubleValue PHASE_TWO_DAMAGE_REDUCTION;
    public static final ForgeConfigSpec.DoubleValue PHASE_ONE_SPEED;
    public static final ForgeConfigSpec.DoubleValue PHASE_TWO_SPEED;
    public static final ForgeConfigSpec.IntValue COMBAT_ARENA_RADIUS;
    public static final ForgeConfigSpec.IntValue DISENGAGE_RADIUS;
    public static final ForgeConfigSpec.IntValue REENGAGE_RADIUS;
    public static final ForgeConfigSpec.IntValue HEAL_PER_TICK;
    /** 暗影竞技场半边长（99x99 → 半边长 49），用于参战/脱战判定（以中心祭坛为基准） */
    public static final ForgeConfigSpec.IntValue ARENA_HALF_SIZE;
    /** 未受击持续多少秒后开始持续回血（默认 30） */
    public static final ForgeConfigSpec.IntValue REGEN_DELAY_SECONDS;
    /** 持续回血间隔（秒，默认 2） */
    public static final ForgeConfigSpec.IntValue REGEN_INTERVAL_SECONDS;
    /** 每次持续回血恢复的生命值（默认 5） */
    public static final ForgeConfigSpec.IntValue REGEN_AMOUNT;
    public static final ForgeConfigSpec.IntValue MINION_LIFETIME_SECONDS;
    public static final ForgeConfigSpec.IntValue MINION_DECAY_INTERVAL_TICKS;
    public static final ForgeConfigSpec.DoubleValue MINION_DECAY_DAMAGE;
    public static final ForgeConfigSpec.DoubleValue PHASE_TWO_MINION_ATTACK_BONUS;
    /** BOSS 技能释放间隔（秒）：技能结束后等待该时长再释放下一招 */
    public static final ForgeConfigSpec.IntValue SKILL_COOLDOWN_SECONDS;
    /** 震地拍击：正前 ±20° 扇形造成的物理伤害 */
    public static final ForgeConfigSpec.DoubleValue GROUND_SMASH_DAMAGE;
    /** 震地拍击：落地时客户端相机震动的峰值幅度（度） */
    public static final ForgeConfigSpec.DoubleValue GROUND_SMASH_SHAKE_AMPLITUDE;
    /** 震地拍击：相机震动持续时长（秒），振幅在该时间内线性渐弱至 0 */
    public static final ForgeConfigSpec.DoubleValue GROUND_SMASH_SHAKE_DURATION;

    // === V7 新技能配置 (Abyssal Claw / Abyssal Pull / Combo Smash) ===
    /** 黯影挥爪（技能6）：一阶单次挥爪伤害 */
    public static final ForgeConfigSpec.DoubleValue ABYSSAL_CLAW_DAMAGE_1;
    /** 黯影挥爪（技能6）：二阶双次挥爪（每次）伤害 */
    public static final ForgeConfigSpec.DoubleValue ABYSSAL_CLAW_DAMAGE_2;
    /** 渊影牵引（技能8）：目标被拉向 BOSS 的速度（格/秒） */
    public static final ForgeConfigSpec.DoubleValue ABYSSAL_PULL_SPEED;
    /** 渊影牵引（技能8）：牵引开始时目标与 BOSS 距离大于此值，才允许高阶护身符豁免（格） */
    public static final ForgeConfigSpec.DoubleValue ABYSSAL_PULL_EXEMPT_DISTANCE;
    /** 渊影牵引（技能8）：BOSS 与目标距离小于等于此值时执行衔接普攻（格） */
    public static final ForgeConfigSpec.DoubleValue ABYSSAL_PULL_MELEE_RANGE;
    /** 渊影牵引（技能8）：牵引阶段最长持续 tick 数（超时强制进入衔接攻击） */
    public static final ForgeConfigSpec.IntValue ABYSSAL_PULL_MAX_TICKS;
    /** 渊影牵引（技能8）：一阶段单 tick 距离骤增超过此值即判定为瞬移脱离（格） */
    public static final ForgeConfigSpec.DoubleValue ABYSSAL_PULL_TELEPORT_ESCAPE_DISTANCE;
    /** 冲爪连偕（技能9）：冲撞结束后触发单次挥爪的概率（默认 0.6） */
    public static final ForgeConfigSpec.DoubleValue COMBO_SMASH_CLAW_CHANCE;
    /** 渊影牵引 / 冲爪连偕：衔接普攻结束后等待多少 tick 再抽取下一技能 */
    public static final ForgeConfigSpec.IntValue FOLLOWUP_END_DELAY;
    /** 冲爪连偕（技能9）：掠风蓄力持续 tick 数（默认 60 = 3 秒） */
    public static final ForgeConfigSpec.IntValue COMBO_SMASH_CHARGE_TICKS;
    /** 冲爪连偕（技能9）：蓄力冲撞伤害（一阶） */
    public static final ForgeConfigSpec.DoubleValue COMBO_SMASH_CHARGE_DAMAGE_1;
    /** 冲爪连偕（技能9）：蓄力冲撞伤害（二阶） */
    public static final ForgeConfigSpec.DoubleValue COMBO_SMASH_CHARGE_DAMAGE_2;
    /** 渊影牵引（技能8）：挣脱牵引所需的最低暗影护身符等级 */
    public static final ForgeConfigSpec.IntValue AMULET_EXEMPT_LEVEL;

    // === Ritual Configuration (仪式配置) ===
    public static final ForgeConfigSpec.IntValue RITUAL_SOUL_COST;
    public static final ForgeConfigSpec.IntValue CONTAINER_MAX_RANGE;
    public static final ForgeConfigSpec.IntValue ENERGY_MAX_CAPACITY;
    public static final ForgeConfigSpec.IntValue ENERGY_RITUAL_COST;
    public static final ForgeConfigSpec.IntValue ENERGY_REGEN_PER_KILL;
    public static final ForgeConfigSpec.ConfigValue<String> ENERGY_REGEN_TAG;

    // === Focus Soul Costs (聚晶灵魂消耗) ===
    public static final ForgeConfigSpec.IntValue SOUL_COST_ROTTEN;
    public static final ForgeConfigSpec.IntValue SOUL_COST_CAGE;
    public static final ForgeConfigSpec.IntValue SOUL_COST_SPRINT;
    public static final ForgeConfigSpec.IntValue SOUL_COST_SHIELD;
    public static final ForgeConfigSpec.IntValue SOUL_COST_SUMMON;
    public static final ForgeConfigSpec.IntValue SOUL_COST_BEAM_PER_SEC;

    // === Gloom Beam Configuration (黯魂射线配置) ===
    public static final ForgeConfigSpec.IntValue BEAM_DURATION_BASE;
    public static final ForgeConfigSpec.IntValue BEAM_DURATION_HIGH;
    public static final ForgeConfigSpec.DoubleValue BEAM_DAMAGE_BASE;
    public static final ForgeConfigSpec.DoubleValue BEAM_DAMAGE_HIGH;
    public static final ForgeConfigSpec.IntValue BEAM_COUNT_HIGH;
    public static final ForgeConfigSpec.DoubleValue BEAM_SPREAD_ANGLE;
    public static final ForgeConfigSpec.BooleanValue BEAM_LOCK_DIRECTION;
    public static final ForgeConfigSpec.BooleanValue BEAM_LOCK_MOVE;
    public static final ForgeConfigSpec.BooleanValue BEAM_LOCK_JUMP;
    public static final ForgeConfigSpec.BooleanValue BEAM_LOCK_ATTACK;

    // === Shadow Shield Configuration (影盾配置) ===
    public static final ForgeConfigSpec.IntValue SHIELD_DURATION_BASE;
    public static final ForgeConfigSpec.IntValue SHIELD_DURATION_HIGH;
    public static final ForgeConfigSpec.DoubleValue SHIELD_DAMAGE;
    public static final ForgeConfigSpec.IntValue SHIELD_KNOCKBACK_BASE;
    public static final ForgeConfigSpec.IntValue SHIELD_KNOCKBACK_HIGH;
    public static final ForgeConfigSpec.IntValue SHIELD_ERODE_DURATION;
    public static final ForgeConfigSpec.IntValue SHIELD_ERODE_LEVEL;
    public static final ForgeConfigSpec.DoubleValue SHIELD_RADIUS_MULT;

    // === Shadow Amulet (暗影护身符，原 etbw2_curios 并入) ===
    public static final ForgeConfigSpec.IntValue SHADOW_AMULET_BASE_DURABILITY;
    public static final ForgeConfigSpec.IntValue SHADOW_AMULET_DURABILITY_PER_LEVEL;
    public static final ForgeConfigSpec.IntValue SHADOW_AMULET_UPGRADE_HEAL;
    public static final ForgeConfigSpec.IntValue SHADOW_AMULET_REPAIR_AMOUNT;
    public static final ForgeConfigSpec.IntValue SHADOW_AMULET_UPGRADE_XP_COST;
    public static final ForgeConfigSpec.IntValue SHADOW_AMULET_REPAIR_XP_COST;
    public static final ForgeConfigSpec.IntValue SHADOW_AMULET_UPGRADE_XP_INCREMENT;
    public static final ForgeConfigSpec.ConfigValue<String> SHADOW_AMULET_UPGRADE_ITEM;
    public static final ForgeConfigSpec.ConfigValue<String> SHADOW_AMULET_REPAIR_ITEM;

    // === Doom Sprint Focus (掠风聚晶) ===
    public static final ForgeConfigSpec.IntValue SPRINT_DURATION_BASE;
    public static final ForgeConfigSpec.IntValue SPRINT_DURATION_HIGH;
    public static final ForgeConfigSpec.DoubleValue SPRINT_DAMAGE_BASE;
    public static final ForgeConfigSpec.DoubleValue SPRINT_DAMAGE_HIGH;

    // === FTB Quests Compatibility (FTB Quests 兼容) ===
    /** 是否启用「完成 FTB Quests 任务解锁最终 BOSS 召唤」机制（默认 true） */
    public static final ForgeConfigSpec.BooleanValue FTB_UNLOCK_ENABLED;
    /** 解锁最终 BOSS 召唤所需的 FTB Quests 任务 ID 列表（十六进制，如 163331BCFD9A80AF）；任一完成即解锁 */
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> FTB_UNLOCK_QUEST_IDS;

    // === Shadow Shell Armor (暗影甲壳套装) ===
    /** 额外视为「暗影免疫套装」的护甲物品 ID 列表（默认空） */
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> SHADOW_IMMUNE_ARMORS;
    /** 完全免疫暗影伤害的剩余耐久阈值（默认 500） */
    public static final ForgeConfigSpec.IntValue SHADOW_IMMUNE_DURABILITY_THRESHOLD;

    // === Boss VFX Performance (BOSS 特效性能档位，统一收口到主模组) ===
    /** BOSS / 演出特效总档位（core 独立安装时生效；装了 narrative 时以共享 JSON 为准）。 */
    public static final ForgeConfigSpec.ConfigValue<String> BOSS_VFX_LEVEL;
    /** 粒子密度旋钮：full=1.0 / reduced=0.5 / off=0.0（与叙事 particles 旋钮同语义）。 */
    public static final ForgeConfigSpec.ConfigValue<String> BOSS_VFX_PARTICLES;
    /** BOSS 光束风格：legacy=保留现状粒子射线 / beacon=信标式旋转立方体光束（后者渲染待实装）。 */
    public static final ForgeConfigSpec.ConfigValue<String> BOSS_VFX_BEAM_STYLE;
    /** 中/高配光束透明度（0.0~1.0，预留，默认 0.6）。 */
    public static final ForgeConfigSpec.DoubleValue BOSS_VFX_BEAM_ALPHA;
    /** 光束贴图宽度倍率（预留，默认 0.86 = 比原版信标细 14%）。 */
    public static final ForgeConfigSpec.DoubleValue BOSS_VFX_BEAM_WIDTH_SCALE;
    /** 高配光束周围紫色粒子装饰开关（预留）。 */
    public static final ForgeConfigSpec.BooleanValue BOSS_VFX_BEAM_EDGE_PARTICLES;
    /** 高配光束释放/收缩动画时长（秒，预留，默认 0.25）。 */
    public static final ForgeConfigSpec.DoubleValue BOSS_VFX_BEAM_ANIM_SECONDS;

    // === Shadow Shell Armor Bonus & Witherite Sword (暗影甲壳加成 & 凋零钢剑) ===
    /** 暗影之日加成效果（力量 + 抗性提升）的持续时间（游戏刻），每 5 秒刷新一次 */
    public static final ForgeConfigSpec.IntValue ARMOR_BONUS_EFFECT_DURATION;
    /** 暗影之日、穿满暗影甲壳套装且完全免疫暗影伤害时授予的 力量 等级（默认 2） */
    public static final ForgeConfigSpec.IntValue ARMOR_BONUS_STRENGTH_LEVEL;
    /** 暗影之日、穿满暗影甲壳套装且完全免疫暗影伤害时授予的 抗性提升 等级（默认 3） */
    public static final ForgeConfigSpec.IntValue ARMOR_BONUS_RESISTANCE_LEVEL;
    /** 暗影之日加成生效期间，每 5 秒（100 tick）消耗每件护甲的耐久点数（默认 2，设为 0 关闭消耗） */
    public static final ForgeConfigSpec.IntValue ARMOR_BONUS_DURABILITY_PER_INTERVAL;
    /** 暗影凋灵剑在「暗影之日」下攻击怪物额外附加的伤害 */
    public static final ForgeConfigSpec.DoubleValue SWORD_SHADOW_DAY_BONUS;
    /** 暗影凋灵剑击杀怪物时附加暗影反伤的概率（穿着套装完全免疫） */
    public static final ForgeConfigSpec.DoubleValue SWORD_REFLECT_CHANCE;
    /** 暗影凋灵剑概率反伤的暗影伤害量 */
    public static final ForgeConfigSpec.DoubleValue SWORD_REFLECT_DAMAGE;
    /** 暗影凋灵剑击杀 shadow_mobs 标签内怪物自动修复的耐久点数 */
    public static final ForgeConfigSpec.IntValue SWORD_KILL_REPAIR;
    /** 暗影凋灵剑击杀怪物立即恢复的生命值 */
    public static final ForgeConfigSpec.IntValue SWORD_KILL_HEAL;

    static {
        var builder = new ForgeConfigSpec.Builder();

        // ===== BOSS =====
        builder.comment("Abyssal Shadow Troll — Boss Configuration (渊影巨魔 — BOSS 配置)").push("boss");
        BOSS_MAX_HEALTH = builder
                .comment("Boss maximum health points (aligned with bossmod: 2600).",
                        "BOSS 最大生命值（对齐 bossmod：2600）")
                .defineInRange("maxHealth", 2600, 100, 100000);
        PHASE_TWO_THRESHOLD = builder
                .comment("Health threshold at which the boss enters Phase Two (half of max health; health is NOT reset).",
                        "进入二阶段的生命值阈值（总血量一半，二阶段不重置血量）")
                .defineInRange("phaseTwoThreshold", 1300, 1, 100000);
        PHASE_TWO_DAMAGE_REDUCTION = builder
                .comment("Flat damage reduction applied to every incoming physical hit, in BOTH phases (0.0 ~ 1.0).",
                        "全阶段固定伤害减免（0.0 ~ 1.0）：默认 1/3.5 ≈ 28.57%，先乘后走原版护甲结算")
                .defineInRange("phaseTwoDamageReduction", 0.2857, 0.0, 1.0);
        PHASE_ONE_SPEED = builder
                .comment("Phase One movement speed multiplier.",
                        "一阶段移动速度倍率")
                .defineInRange("phaseOneSpeed", 1.56, 0.01, 10.0);
        PHASE_TWO_SPEED = builder
                .comment("Phase Two movement speed multiplier.",
                        "二阶段移动速度倍率")
                .defineInRange("phaseTwoSpeed", 1.66, 0.01, 10.0);
        COMBAT_ARENA_RADIUS = builder
                .comment("Combat arena radius; the boss despawns outside this range.",
                        "战斗竞技场半径（超出则消失）")
                .defineInRange("combatArenaRadius", 150, 50, 500);
        DISENGAGE_RADIUS = builder
                .comment("Radius at which the boss disengages from its target.",
                        "BOSS 脱离目标的距离")
                .defineInRange("disengageRadius", 150, 20, 500);
        REENGAGE_RADIUS = builder
                .comment("Radius at which the boss re-engages a target.",
                        "BOSS 重新锁定目标的距离")
                .defineInRange("reengageRadius", 50, 10, 500);
        HEAL_PER_TICK = builder
                .comment("Health regenerated per second (internally applied per tick).",
                        "每秒恢复的生命值")
                .defineInRange("healPerSecond", 5, 0, 1000);
        ARENA_HALF_SIZE = builder
                .comment("Shadow Arena half-size (the arena is a 99x99 square, so half-size is 49). " +
                                "Engagement/disengagement is judged by whether the player is within this square centered on the central altar.",
                        "暗影竞技场半边长（竞技场为 99x99 的正方形，故半边长为 49）。" +
                                "参战/脱战以玩家是否处于以中心祭坛为基准的这个正方形范围内判定。")
                .defineInRange("arenaHalfSize", 49, 10, 200);
        REGEN_DELAY_SECONDS = builder
                .comment("Seconds without taking damage before the boss begins continuous regeneration.",
                        "BOSS 未受击多少秒后开始持续回血（默认 30）")
                .defineInRange("regenDelaySeconds", 30, 1, 600);
        REGEN_INTERVAL_SECONDS = builder
                .comment("Interval (seconds) between each regeneration tick while idle.",
                        "持续回血间隔（秒，默认 2）")
                .defineInRange("regenIntervalSeconds", 2, 1, 600);
        REGEN_AMOUNT = builder
                .comment("Health restored per regeneration tick.",
                        "每次持续回血恢复的生命值（默认 5）")
                .defineInRange("regenAmount", 5, 0, 1000);
        MINION_LIFETIME_SECONDS = builder
                .comment("Summoned minion lifetime in seconds.",
                        "召唤小怪的存活时间（秒）")
                .defineInRange("minionLifetimeSeconds", 30, 5, 600);
        MINION_DECAY_INTERVAL_TICKS = builder
                .comment("Minion decay check interval in ticks.",
                        "小怪衰减的检测间隔（tick）")
                .defineInRange("minionDecayIntervalTicks", 20, 1, 200);
        MINION_DECAY_DAMAGE = builder
                .comment("Decay damage dealt to minions per interval.",
                        "每次衰减对小怪造成的伤害")
                .defineInRange("minionDecayDamage", 2.0, 0.0, 100.0);
        PHASE_TWO_MINION_ATTACK_BONUS = builder
                .comment("Phase Two minion attack damage bonus.",
                        "二阶段小怪攻击伤害加成")
                .defineInRange("phaseTwoMinionAttackBonus", 2.0, 0.0, 100.0);
        SKILL_COOLDOWN_SECONDS = builder
                .comment("Ultimate rotation cooldown (seconds): the boss draws one skill from the pool every this many " +
                        "seconds while idle. Larger value = slower skill casting rhythm (bossmod default: 15).",
                        "BOSS 大招轮间隔（秒）：空闲时每该时长从技能池抽取一招。数值越大技能释放越慢（bossmod 默认 15）。")
                .defineInRange("skillCooldownSeconds", 15, 1, 600);
        GROUND_SMASH_DAMAGE = builder
                .comment("Ground Smash skill — physical damage dealt in the front ±20° sector.",
                        "震地拍击 — 正前 ±20° 扇形造成的物理伤害")
                .defineInRange("groundSmashDamage", 8.0, 0.0, 100.0);
        GROUND_SMASH_SHAKE_AMPLITUDE = builder
                .comment("Ground Smash skill — peak camera shake amplitude in degrees.",
                        "震地拍击 — 落地时相机震动的峰值幅度（度）")
                .defineInRange("groundSmashShakeAmplitude", 8.0, 0.0, 90.0);
        GROUND_SMASH_SHAKE_DURATION = builder
                .comment("Ground Smash skill — camera shake duration in seconds; amplitude decays linearly to 0.",
                        "震地拍击 — 相机震动持续时长（秒），振幅在该时间内线性渐弱到 0")
                .defineInRange("groundSmashShakeDuration", 1.5, 0.1, 10.0);
        ABYSSAL_CLAW_DAMAGE_1 = builder
                .comment("Abyssal Claw (skill 6) — Phase 1 single swipe damage.",
                        "黯影挥爪（技能6）— 一阶单次挥爪伤害（V9.3：8 点，无腐蚀）")
                .defineInRange("abyssalClawDamage1", 8.0, 0.0, 100.0);
        ABYSSAL_CLAW_DAMAGE_2 = builder
                .comment("Abyssal Claw (skill 6) — Phase 2 single swipe damage.",
                        "黯影挥爪（技能6）— 二阶单次挥爪伤害（V9.3：12 点 + 8s 暗影腐蚀 II）")
                .defineInRange("abyssalClawDamage2", 12.0, 0.0, 100.0);
        ABYSSAL_PULL_SPEED = builder
                .comment("Abyssal Pull (skill 8) — speed (blocks/sec) the target is dragged toward the boss. " +
                        "The boss keeps chasing while pulling, so the closing speed is much higher than this value.",
                        "渊影牵引（技能8）— 目标被拉向 BOSS 的速度（格/秒，对齐 bossmod：0.6）。" +
                                "BOSS 牵引期间仍在全程追击，实际接近速度远高于此值。")
                .defineInRange("abyssalPullSpeed", 0.6, 0.01, 10.0);
        ABYSSAL_PULL_TELEPORT_ESCAPE_DISTANCE = builder
                .comment("Abyssal Pull (skill 8) — single-tick distance jump threshold that counts as a teleport escape in Phase One.",
                        "渊影牵引（技能8）— 一阶段单 tick 内距离骤增超过此值即判定为瞬移脱离（格）")
                .defineInRange("abyssalPullTeleportEscapeDistance", 6.0, 1.0, 100.0);
        ABYSSAL_PULL_EXEMPT_DISTANCE = builder
                .comment("Abyssal Pull (skill 8) — if the target starts farther than this distance AND wears a high-level shadow amulet, the pull is defused.",
                        "渊影牵引（技能8）— 牵引开始时目标与 BOSS 距离大于此值且穿戴高阶暗影护身符时，牵引被挣脱。")
                .defineInRange("abyssalPullExemptDistance", 25.0, 1.0, 200.0);
        ABYSSAL_PULL_MELEE_RANGE = builder
                .comment("Abyssal Pull (skill 8) — when boss is within this distance of target, the follow-up melee triggers.",
                        "渊影牵引（技能8）— BOSS 与目标距离小于等于此值时执行衔接普攻。")
                .defineInRange("abyssalPullMeleeRange", 4.0, 1.0, 30.0);
        ABYSSAL_PULL_MAX_TICKS = builder
                .comment("Abyssal Pull (skill 8) — maximum duration of the drag phase in ticks (safety cap).",
                        "渊影牵引（技能8）— 牵引阶段最长持续 tick 数（保险上限，超时直接衔接攻击）。")
                .defineInRange("abyssalPullMaxTicks", 200, 20, 1200);
        FOLLOWUP_END_DELAY = builder
                .comment("Ticks to wait after a follow-up melee (Abyssal Pull / Combo Smash) before drawing the next skill.",
                        "渊影牵引 / 冲爪连偕衔接普攻结束后，等待多少 tick 再抽取下一技能。")
                .defineInRange("followupEndDelay", 20, 1, 200);
        COMBO_SMASH_CHARGE_TICKS = builder
                .comment("Combo Smash (skill 9) — Doom Sprint charge duration in ticks (60 = 3s).",
                        "冲爪连偕（技能9）— 掠风蓄力持续 tick 数（60 = 3 秒）。")
                .defineInRange("comboSmashChargeTicks", 60, 10, 600);
        COMBO_SMASH_CHARGE_DAMAGE_1 = builder
                .comment("Combo Smash (skill 9) — charge collision damage (Phase 1).",
                        "冲爪连偕（技能9）— 蓄力冲撞伤害（一阶）。")
                .defineInRange("comboSmashChargeDamage1", 8.0, 0.0, 100.0);
        COMBO_SMASH_CHARGE_DAMAGE_2 = builder
                .comment("Combo Smash (skill 9) — charge collision damage (Phase 2).",
                        "冲爪连偕（技能9）— 蓄力冲撞伤害（二阶）。")
                .defineInRange("comboSmashChargeDamage2", 12.0, 0.0, 100.0);
        COMBO_SMASH_CLAW_CHANCE = builder
                .comment("Combo Smash (skill 9) — chance to follow up with a single claw swipe after the charge (V9.3).",
                        "冲爪连偕（技能9）— 冲撞结束后触发单次挥爪的概率（V9.3：默认 60%）。")
                .defineInRange("comboSmashClawChance", 0.6, 0.0, 1.0);
        AMULET_EXEMPT_LEVEL = builder
                .comment("Abyssal Pull (skill 8) — minimum shadow amulet level required to escape the pull.",
                        "渊影牵引（技能8）— 挣脱牵引所需的最低暗影护身符等级。")
                .defineInRange("amuletExemptLevel", 4, 1, 5);
        builder.pop();

        // ===== 仪式 =====
        builder.comment("Shadow Ritual — Ritual Configuration (暗影仪式 — 仪式配置)").push("ritual");
        RITUAL_SOUL_COST = builder
                .comment("Soul cost to perform the ritual.",
                        "举行仪式消耗的灵魂")
                .defineInRange("soul_cost", 500, 0, 100000);
        CONTAINER_MAX_RANGE = builder
                .comment("Maximum range for the ritual container to take effect.",
                        "仪式容器生效的最大范围")
                .defineInRange("container_max_range", 5, 1, 64);
        builder.pop();

        // ===== 能量 =====
        builder.comment("Abyssal Magic Core — Energy Configuration (渊影魔能核心 — 能量配置；V2.1.0 起由暗影能量场迁移至核心)")
                .push("energy");
        ENERGY_MAX_CAPACITY = builder
                .comment("Maximum energy capacity of the Abyssal Magic Core.",
                        "渊影魔能核心的最大能量容量")
                .defineInRange("max_capacity", 100, 1, 10000);
        ENERGY_RITUAL_COST = builder
                .comment("Energy consumed per ritual cast.",
                        "每次仪式消耗的能量")
                .defineInRange("ritual_cost", 5, 1, 100);
        ENERGY_REGEN_PER_KILL = builder
                .comment("Energy regenerated per kill.",
                        "每次击杀恢复的能量")
                .defineInRange("regen_per_kill", 2, 0, 100);
        ENERGY_REGEN_TAG = builder
                .comment("Entity tag that counts as a shadow mob for energy regen.",
                        "视为暗影生物以恢复能量的实体标签")
                .define("regen_tag", "etbw2:shadow_mob");
        builder.pop();

        // ===== 聚晶灵魂消耗 =====
        builder.comment("Focus Soul Costs (聚晶灵魂消耗)").push("soul_cost");
        SOUL_COST_ROTTEN = builder
                .comment("Soul cost of the Rotten Stomp focus.",
                        "腐踏聚晶的灵魂消耗")
                .defineInRange("rotten_stomp", 20, 0, 10000);
        SOUL_COST_CAGE = builder
                .comment("Soul cost of the Gloom Cage focus.",
                        "幽笼聚晶的灵魂消耗")
                .defineInRange("gloom_cage", 24, 0, 10000);
        SOUL_COST_SPRINT = builder
                .comment("Soul cost of the Doom Sprint focus.",
                        "掠风聚晶的灵魂消耗")
                .defineInRange("doom_sprint", 40, 0, 10000);
        SOUL_COST_SHIELD = builder
                .comment("Soul cost of the Shadow Shield focus.",
                        "影盾聚晶的灵魂消耗")
                .defineInRange("shadow_shield", 40, 0, 10000);
        SOUL_COST_SUMMON = builder
                .comment("Soul cost of the Shadow Summon focus.",
                        "暗影召唤聚晶的灵魂消耗")
                .defineInRange("shadow_summon", 40, 0, 10000);
        SOUL_COST_BEAM_PER_SEC = builder
                .comment("Soul cost per second of the Shadow Beam focus.",
                        "黯魂射线聚晶每秒的灵魂消耗")
                .defineInRange("shadow_beam_per_sec", 64, 1, 10000);
        builder.pop();

        // ===== 黯魂射线 =====
        builder.comment("Gloom Beam Focus — Ray Configuration (黯魂射线 — 射线配置)").push("beam");
        BEAM_DURATION_BASE = builder
                .comment("Base beam duration (seconds).",
                        "基础射线持续时长（秒）")
                .defineInRange("duration_base", 5, 1, 60);
        BEAM_DURATION_HIGH = builder
                .comment("High-tier beam duration (seconds).",
                        "高阶射线持续时长（秒）")
                .defineInRange("duration_high", 8, 1, 60);
        BEAM_DAMAGE_BASE = builder
                .comment("Base beam damage per tick.",
                        "基础射线每 tick 伤害")
                .defineInRange("damage_base", 4.0, 0.0, 100.0);
        BEAM_DAMAGE_HIGH = builder
                .comment("High-tier beam damage per tick.",
                        "高阶射线每 tick 伤害")
                .defineInRange("damage_high", 8.0, 0.0, 100.0);
        BEAM_COUNT_HIGH = builder
                .comment("Number of beams at high tier.",
                        "高阶射线数量")
                .defineInRange("count_high", 3, 1, 10);
        BEAM_SPREAD_ANGLE = builder
                .comment("Angle between beams (degrees).",
                        "射线之间的夹角（度）")
                .defineInRange("spread_angle", 15.0, 0.0, 90.0);
        BEAM_LOCK_DIRECTION = builder
                .comment("Lock the boss's facing direction while beaming.",
                        "射线期间锁定 BOSS 朝向")
                .define("lock_direction", true);
        BEAM_LOCK_MOVE = builder
                .comment("Lock the boss's movement while beaming.",
                        "射线期间锁定 BOSS 移动")
                .define("lock_move", true);
        BEAM_LOCK_JUMP = builder
                .comment("Prevent the boss from jumping while beaming.",
                        "射线期间禁止 BOSS 跳跃")
                .define("lock_jump", true);
        BEAM_LOCK_ATTACK = builder
                .comment("Prevent the boss from melee attacking while beaming.",
                        "射线期间禁止 BOSS 近战攻击")
                .define("lock_attack", true);
        builder.pop();

        // ===== 影盾 =====
        builder.comment("Shadow Shield Focus — Shield Configuration (影盾 — 护盾配置)").push("shield");
        SHIELD_DURATION_BASE = builder
                .comment("Base shield duration (seconds).",
                        "基础护盾持续时长（秒）")
                .defineInRange("duration_base", 10, 1, 300);
        SHIELD_DURATION_HIGH = builder
                .comment("High-tier shield duration (seconds).",
                        "高阶护盾持续时长（秒）")
                .defineInRange("duration_high", 20, 1, 300);
        SHIELD_DAMAGE = builder
                .comment("Shield contact damage.",
                        "护盾接触伤害")
                .defineInRange("damage", 4.0, 0.0, 100.0);
        SHIELD_KNOCKBACK_BASE = builder
                .comment("Base shield knockback level.",
                        "基础护盾击退等级")
                .defineInRange("knockback_base", 1, 0, 10);
        SHIELD_KNOCKBACK_HIGH = builder
                .comment("High-tier shield knockback level.",
                        "高阶护盾击退等级")
                .defineInRange("knockback_high", 2, 0, 10);
        SHIELD_ERODE_DURATION = builder
                .comment("Duration of the erode (armor-weakening) effect applied by the shield.",
                        "护盾施加侵蚀（削甲）效果的持续时长")
                .defineInRange("erode_duration", 5, 0, 60);
        SHIELD_ERODE_LEVEL = builder
                .comment("Level of the erode effect applied by the shield.",
                        "护盾施加侵蚀效果的等级")
                .defineInRange("erode_level", 2, 1, 10);
        SHIELD_RADIUS_MULT = builder
                .comment("Radius multiplier of the shield's area of effect.",
                        "护盾作用范围的半径倍率")
                .defineInRange("radius_multiplier", 1.5, 0.5, 5.0);
        builder.pop();

        // ===== 掠风 =====
        builder.comment("Doom Sprint Focus — Sprint Configuration (掠风聚晶 — 冲刺配置)").push("sprint");
        SPRINT_DURATION_BASE = builder
                .comment("Base sprint duration (seconds).",
                        "基础冲刺持续时长（秒）")
                .defineInRange("duration_base", 10, 1, 300);
        SPRINT_DURATION_HIGH = builder
                .comment("High-tier sprint duration (seconds).",
                        "高阶冲刺持续时长（秒）")
                .defineInRange("duration_high", 20, 1, 300);
        SPRINT_DAMAGE_BASE = builder
                .comment("Base sprint damage.",
                        "基础冲刺伤害")
                .defineInRange("damage_base", 4.0, 0.0, 100.0);
        SPRINT_DAMAGE_HIGH = builder
                .comment("High-tier sprint damage.",
                        "高阶冲刺伤害")
                .defineInRange("damage_high", 8.0, 0.0, 100.0);
        builder.pop();

        // ===== 暗影甲壳 =====
        builder.comment("Shadow Shell Armor — Immunity Configuration (暗影甲壳 — 免疫配置)").push("shadow_shell");
        SHADOW_IMMUNE_ARMORS = builder
                .comment("Extra armor item IDs treated as a \"Shadow-Immune Set\" (e.g. \"minecraft:netherite_chestplate\"). Default empty.",
                        "These armor pieces share the same immunity mechanic as shadow_shell (full set required,",
                        "half/full immunity by remaining durability, durability drained per second).",
                        "额外的「暗影免疫套装」护甲物品 ID（如 \"minecraft:netherite_chestplate\"）。",
                        "默认空。这些护甲与 shadow_shell 共用同一套免疫机制（需穿满4件、",
                        "按剩余耐久决定减半/完全免疫、每秒消耗耐久）。")
                .defineList("immune_armor_items", Collections.emptyList(), o -> o instanceof String);
        SHADOW_IMMUNE_DURABILITY_THRESHOLD = builder
                .comment("Above this remaining durability, true shadow damage is fully immune; at or below, halved. (Default 500)",
                        "剩余耐久高于此值时对真·暗影伤害完全免疫；低于或等于时减半（默认 500）。")
                .defineInRange("durability_threshold", 500, 0, 100000);
        builder.pop();

        // ===== FTB Quests 兼容 =====
        builder.comment("FTB Quests — Unlock Final Boss Summon by Quest Completion (FTB Quests — 完成任务解锁最终 BOSS 召唤)").push("ftbquests");
        FTB_UNLOCK_ENABLED = builder
                .comment("When enabled, completing any of the quests below unlocks the final boss summon (same as killing all etbw2:shadow_boss tagged entities).",
                        "启用后，完成下方任一任务即可解锁最终 BOSS 召唤（等价于击杀全部 etbw2:shadow_boss 标签实体）。")
                .define("unlock_enabled", true);
        FTB_UNLOCK_QUEST_IDS = builder
                .comment("FTB Quests quest IDs (hex, matching the id in .snbt, e.g. 163331BCFD9A80AF) required to unlock the final boss summon.",
                        "Completing any one of them unlocks the summon. Empty falls back to kill progress only.",
                        "解锁最终 BOSS 召唤所需的 FTB Quests 任务 ID（十六进制，与 .snbt 中 id 一致，如 163331BCFD9A80AF）。",
                        "填写多个时，完成其中任意一个即解锁。留空则仅依赖击杀进度。")
                .defineList("unlock_quest_ids", List.of("163331BCFD9A80AF"), o -> o instanceof String);
        builder.pop();

        // ===== 暗影甲壳加成 & 凋零钢剑 =====
        builder.comment("Shadow Shell Armor Bonus & Witherite Sword (暗影甲壳加成 & 凋零钢剑)").push("shadow_shell_gear");
        ARMOR_BONUS_EFFECT_DURATION = builder
                .comment("Duration (in ticks) of the Shadow Day bonus effects (Strength + Resistance), refreshed every 5s (100 ticks).",
                        "暗影之日加成效果（力量 + 抗性提升）的持续时间（游戏刻，每 5 秒刷新）。")
                .defineInRange("armor_bonus_effect_duration", 120, 20, 6000);
        ARMOR_BONUS_STRENGTH_LEVEL = builder
                .comment("Strength (力量) level granted during Shadow Day while wearing the full shadow_shell set and fully immune to shadow damage. (Default 2)",
                        "暗影之日、穿满暗影甲壳套装且完全免疫暗影伤害时授予的 力量 等级（默认 2）。")
                .defineInRange("armor_bonus_strength_level", 2, 0, 10);
        ARMOR_BONUS_RESISTANCE_LEVEL = builder
                .comment("Resistance (抗性提升) level granted during Shadow Day while wearing the full shadow_shell set and fully immune to shadow damage. (Default 3)",
                        "暗影之日、穿满暗影甲壳套装且完全免疫暗影伤害时授予的 抗性提升 等级（默认 3）。")
                .defineInRange("armor_bonus_resistance_level", 3, 0, 10);
        ARMOR_BONUS_DURABILITY_PER_INTERVAL = builder
                .comment("Durability drained per piece every 5 seconds (100 ticks) while the Shadow Day bonus is active. (Default 2, set 0 to disable)",
                        "暗影之日加成生效期间，每 5 秒（100 tick）消耗每件护甲的耐久点数（默认 2，设为 0 关闭消耗）。")
                .defineInRange("armor_bonus_durability_per_interval", 2, 0, 1000);
        SWORD_SHADOW_DAY_BONUS = builder
                .comment("Extra damage dealt by the Shadow Wither Sword to monsters while under Shadow Day.",
                        "暗影凋灵剑在「暗影之日」下攻击怪物时额外附加的伤害。")
                .defineInRange("sword_shadow_day_bonus", 4.0, 0.0, 100.0);
        SWORD_REFLECT_CHANCE = builder
                .comment("Chance (0.0 ~ 1.0) that killing a mob with the sword applies 4 shadow reflect damage to the user.",
                        "Wearing the full shadow_shell set makes this fully immune.",
                        "暗影凋灵剑击杀怪物时附加暗影反伤的概率（0.0 ~ 1.0）。穿着完整暗影甲壳套装可完全免疫。")
                .defineInRange("sword_reflect_chance", 0.2, 0.0, 1.0);
        SWORD_REFLECT_DAMAGE = builder
                .comment("Shadow damage amount of the sword's reflect effect.",
                        "暗影凋灵剑概率反伤的暗影伤害量。")
                .defineInRange("sword_reflect_damage", 4.0, 0.0, 100.0);
        SWORD_KILL_REPAIR = builder
                .comment("Durability repaired when killing a mob tagged etbw2:shadow_mobs with the sword (stacks with other auto-repair).",
                        "暗影凋灵剑击杀 shadow_mobs 标签内怪物自动修复的耐久点数（可与其他自动修复叠加）。")
                .defineInRange("sword_kill_repair", 2, 0, 100);
        SWORD_KILL_HEAL = builder
                .comment("Health instantly restored when killing a mob with the sword.",
                        "暗影凋灵剑击杀怪物时立即恢复的生命值。")
                .defineInRange("sword_kill_heal", 2, 0, 100);
        builder.pop();

        // ===== BOSS 特效性能档位（统一收口到主模组）=====
        builder.comment("Boss VFX Performance — 演出 / BOSS 特效性能档位（统一收口到主模组；装了 narrative 时以共享 JSON 为准）")
                .push("boss_vfx");
        BOSS_VFX_LEVEL = builder
                .comment("Overall VFX tier: ultra / medium / low. When etbw2_narrative is installed, "
                                + "the shared config/etbw2_visual_config.json takes precedence over this value.",
                        "演出 / BOSS 特效总档位：ultra / medium / low。安装 narrative 时以共享 JSON 为准，此处作为独立安装时的默认。")
                .define("level", "medium");
        BOSS_VFX_PARTICLES = builder
                .comment("Particle density knob: full=1.0 / reduced=0.5 / off=0.0 (matches narrative particles knob).",
                        "粒子密度旋钮：full=1.0 / reduced=0.5 / off=0.0（与 narrative 的 particles 旋钮同语义）。")
                .define("particles", "full");
        BOSS_VFX_BEAM_STYLE = builder
                .comment("Boss beam style: legacy = keep current particle beam; beacon = rotating-cube beacon beam " +
                                "(reserved; beacon rendering not implemented yet).",
                        "BOSS 光束风格：legacy=保留现状粒子射线；beacon=信标式旋转立方体光束（预留，渲染尚未实装）。")
                .define("beam_style", "legacy");
        BOSS_VFX_BEAM_ALPHA = builder
                .comment("Beam opacity for medium/high tiers (0.0~1.0; reserved, default 0.6).",
                        "中/高配光束透明度（0.0~1.0；预留，默认 0.6）。")
                .defineInRange("beam_alpha", 0.6, 0.0, 1.0);
        BOSS_VFX_BEAM_WIDTH_SCALE = builder
                .comment("Beam texture width multiplier (reserved, default 0.86 = 14% slimmer than vanilla beacon).",
                        "光束贴图宽度倍率（预留，默认 0.86 = 比原版信标细 14%）。")
                .defineInRange("beam_width_scale", 0.86, 0.1, 2.0);
        BOSS_VFX_BEAM_EDGE_PARTICLES = builder
                .comment("High-tier purple particle decoration around the beam (reserved).",
                        "高配光束周围紫色粒子装饰开关（预留）。")
                .define("beam_edge_particles", true);
        BOSS_VFX_BEAM_ANIM_SECONDS = builder
                .comment("High-tier beam release/retract scale animation duration in seconds (reserved, default 0.25).",
                        "高配光束释放/收缩宽度与透明度缩放动画时长（秒；预留，默认 0.25）。")
                .defineInRange("beam_anim_seconds", 0.25, 0.0, 2.0);
        builder.pop();

        // === Shadow Amulet（暗影护身符，原 etbw2_curios 1.1.2 配置并入，2.2.15）===
        builder.comment("Shadow Amulet (暗影护身符) — 原 etbw2_curios 独立模组配置并入 core").push("shadow_amulet");
        SHADOW_AMULET_BASE_DURABILITY = builder
                .comment("等级1基础最大耐久 (默认 200).", "Base max durability at level 1.")
                .defineInRange("baseDurability", 200, 1, Integer.MAX_VALUE);
        SHADOW_AMULET_DURABILITY_PER_LEVEL = builder
                .comment("每级增加的耐久上限 (默认 120).", "Extra max durability per level.")
                .defineInRange("durabilityPerLevel", 120, 0, Integer.MAX_VALUE);
        SHADOW_AMULET_UPGRADE_HEAL = builder
                .comment("升级恢复耐久 (默认 60).", "Durability recovered on upgrade.")
                .defineInRange("upgradeHeal", 60, 0, Integer.MAX_VALUE);
        SHADOW_AMULET_REPAIR_AMOUNT = builder
                .comment("铁砧修理恢复耐久 (默认 60).", "Durability recovered per repair.")
                .defineInRange("repairAmount", 60, 1, Integer.MAX_VALUE);
        SHADOW_AMULET_UPGRADE_XP_COST = builder
                .comment("升级基础经验消耗 (默认 5).", "Base XP cost of an upgrade.")
                .defineInRange("upgradeXpCost", 5, 0, Integer.MAX_VALUE);
        SHADOW_AMULET_REPAIR_XP_COST = builder
                .comment("修理经验消耗 (默认 3).", "XP cost of a repair.")
                .defineInRange("repairXpCost", 3, 0, Integer.MAX_VALUE);
        SHADOW_AMULET_UPGRADE_XP_INCREMENT = builder
                .comment("每级递增经验消耗 (默认 3).", "XP increment per level.")
                .defineInRange("upgradeXpIncrement", 3, 0, Integer.MAX_VALUE);
        SHADOW_AMULET_UPGRADE_ITEM = builder
                .comment("升级材料物品ID (空=默认 etbw2:shadow_crystal).", "Upgrade item id (empty = etbw2:shadow_crystal).")
                .define("upgradeItem", "");
        SHADOW_AMULET_REPAIR_ITEM = builder
                .comment("修理材料物品ID (空=默认 etbw2:shadow_essence).", "Repair item id (empty = etbw2:shadow_essence).")
                .define("repairItem", "");
        builder.pop();

        SPEC = builder.build();
    }
}
