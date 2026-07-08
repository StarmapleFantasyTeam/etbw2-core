package sfmod.etbw2_core.config;

import net.minecraftforge.common.ForgeConfigSpec;

public class ModConfigs {

    public static final ForgeConfigSpec SPEC;

    // === BOSS 配置 ===
    public static final ForgeConfigSpec.IntValue BOSS_MAX_HEALTH;
    public static final ForgeConfigSpec.IntValue PHASE_TWO_THRESHOLD;
    public static final ForgeConfigSpec.DoubleValue PHASE_TWO_DAMAGE_REDUCTION;
    public static final ForgeConfigSpec.IntValue COMBAT_ARENA_RADIUS;
    public static final ForgeConfigSpec.IntValue DISENGAGE_RADIUS;
    public static final ForgeConfigSpec.IntValue REENGAGE_RADIUS;
    public static final ForgeConfigSpec.IntValue HEAL_PER_TICK;
    public static final ForgeConfigSpec.IntValue MINION_LIFETIME_SECONDS;

    // === 仪式配置 ===
    public static final ForgeConfigSpec.IntValue RITUAL_SOUL_COST;
    public static final ForgeConfigSpec.IntValue CONTAINER_MAX_RANGE;
    public static final ForgeConfigSpec.IntValue ENERGY_MAX_CAPACITY;
    public static final ForgeConfigSpec.IntValue ENERGY_RITUAL_COST;
    public static final ForgeConfigSpec.IntValue ENERGY_REGEN_PER_KILL;
    public static final ForgeConfigSpec.ConfigValue<String> ENERGY_REGEN_TAG;

    // === 聚晶灵魂消耗 ===
    public static final ForgeConfigSpec.IntValue SOUL_COST_ROTTEN;
    public static final ForgeConfigSpec.IntValue SOUL_COST_CAGE;
    public static final ForgeConfigSpec.IntValue SOUL_COST_SPRINT;
    public static final ForgeConfigSpec.IntValue SOUL_COST_SHIELD;
    public static final ForgeConfigSpec.IntValue SOUL_COST_SUMMON;
    public static final ForgeConfigSpec.IntValue SOUL_COST_BEAM_PER_SEC;

    // === 黯魂射线配置 ===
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

    // === 影盾配置 ===
    public static final ForgeConfigSpec.IntValue SHIELD_DURATION_BASE;
    public static final ForgeConfigSpec.IntValue SHIELD_DURATION_HIGH;
    public static final ForgeConfigSpec.DoubleValue SHIELD_DAMAGE;
    public static final ForgeConfigSpec.IntValue SHIELD_KNOCKBACK_BASE;
    public static final ForgeConfigSpec.IntValue SHIELD_KNOCKBACK_HIGH;
    public static final ForgeConfigSpec.IntValue SHIELD_ERODE_DURATION;
    public static final ForgeConfigSpec.IntValue SHIELD_ERODE_LEVEL;
    public static final ForgeConfigSpec.DoubleValue SHIELD_RADIUS_MULT;

    // === 掠风聚晶 ===
    public static final ForgeConfigSpec.IntValue SPRINT_DURATION_BASE;
    public static final ForgeConfigSpec.IntValue SPRINT_DURATION_HIGH;
    public static final ForgeConfigSpec.DoubleValue SPRINT_DAMAGE_BASE;
    public static final ForgeConfigSpec.DoubleValue SPRINT_DAMAGE_HIGH;

    static {
        var builder = new ForgeConfigSpec.Builder();

        // ===== BOSS =====
        builder.comment("Abyssal Shadow Troll — Boss Configuration").push("boss");
        BOSS_MAX_HEALTH = builder.defineInRange("maxHealth", 3600, 100, 100000);
        PHASE_TWO_THRESHOLD = builder.defineInRange("phaseTwoThreshold", 1800, 1, 100000);
        PHASE_TWO_DAMAGE_REDUCTION = builder.defineInRange("phaseTwoDamageReduction", 0.2857, 0.0, 1.0);
        COMBAT_ARENA_RADIUS = builder.defineInRange("combatArenaRadius", 150, 50, 500);
        DISENGAGE_RADIUS = builder.defineInRange("disengageRadius", 80, 20, 500);
        REENGAGE_RADIUS = builder.defineInRange("reengageRadius", 50, 10, 500);
        HEAL_PER_TICK = builder.defineInRange("healPerSecond", 5, 0, 1000);
        MINION_LIFETIME_SECONDS = builder.defineInRange("minionLifetimeSeconds", 30, 5, 600);
        builder.pop();

        // ===== 仪式 =====
        builder.comment("Shadow Ritual — Ritual Configuration").push("ritual");
        RITUAL_SOUL_COST = builder.defineInRange("soul_cost", 500, 0, 100000);
        CONTAINER_MAX_RANGE = builder.defineInRange("container_max_range", 5, 1, 64);
        builder.pop();

        // ===== 能量 =====
        builder.comment("Shadow Energy Field — Energy Configuration").push("energy");
        ENERGY_MAX_CAPACITY = builder.defineInRange("max_capacity", 100, 1, 10000);
        ENERGY_RITUAL_COST = builder.defineInRange("ritual_cost", 5, 1, 100);
        ENERGY_REGEN_PER_KILL = builder.defineInRange("regen_per_kill", 2, 0, 100);
        ENERGY_REGEN_TAG = builder.define("regen_tag", "etbw2:shadow_mob");
        builder.pop();

        // ===== 聚晶灵魂消耗 =====
        builder.comment("Focus Soul Costs").push("soul_cost");
        SOUL_COST_ROTTEN = builder.defineInRange("rotten_stomp", 20, 0, 10000);
        SOUL_COST_CAGE = builder.defineInRange("gloom_cage", 24, 0, 10000);
        SOUL_COST_SPRINT = builder.defineInRange("doom_sprint", 40, 0, 10000);
        SOUL_COST_SHIELD = builder.defineInRange("shadow_shield", 40, 0, 10000);
        SOUL_COST_SUMMON = builder.defineInRange("shadow_summon", 40, 0, 10000);
        SOUL_COST_BEAM_PER_SEC = builder.defineInRange("shadow_beam_per_sec", 64, 1, 10000);
        builder.pop();

        // ===== 黯魂射线 =====
        builder.comment("Gloom Beam Focus — Ray Configuration").push("beam");
        BEAM_DURATION_BASE = builder.defineInRange("duration_base", 5, 1, 60);
        BEAM_DURATION_HIGH = builder.defineInRange("duration_high", 8, 1, 60);
        BEAM_DAMAGE_BASE = builder.defineInRange("damage_base", 4.0, 0.0, 100.0);
        BEAM_DAMAGE_HIGH = builder.defineInRange("damage_high", 8.0, 0.0, 100.0);
        BEAM_COUNT_HIGH = builder.defineInRange("count_high", 3, 1, 10);
        BEAM_SPREAD_ANGLE = builder.defineInRange("spread_angle", 15.0, 0.0, 90.0);
        BEAM_LOCK_DIRECTION = builder.define("lock_direction", true);
        BEAM_LOCK_MOVE = builder.define("lock_move", true);
        BEAM_LOCK_JUMP = builder.define("lock_jump", true);
        BEAM_LOCK_ATTACK = builder.define("lock_attack", true);
        builder.pop();

        // ===== 影盾 =====
        builder.comment("Shadow Shield Focus — Shield Configuration").push("shield");
        SHIELD_DURATION_BASE = builder.defineInRange("duration_base", 10, 1, 300);
        SHIELD_DURATION_HIGH = builder.defineInRange("duration_high", 20, 1, 300);
        SHIELD_DAMAGE = builder.defineInRange("damage", 4.0, 0.0, 100.0);
        SHIELD_KNOCKBACK_BASE = builder.defineInRange("knockback_base", 1, 0, 10);
        SHIELD_KNOCKBACK_HIGH = builder.defineInRange("knockback_high", 2, 0, 10);
        SHIELD_ERODE_DURATION = builder.defineInRange("erode_duration", 5, 0, 60);
        SHIELD_ERODE_LEVEL = builder.defineInRange("erode_level", 2, 1, 10);
        SHIELD_RADIUS_MULT = builder.defineInRange("radius_multiplier", 1.5, 0.5, 5.0);
        builder.pop();

        // ===== 掠风 =====
        builder.comment("Doom Sprint Focus — Sprint Configuration").push("sprint");
        SPRINT_DURATION_BASE = builder.defineInRange("duration_base", 10, 1, 300);
        SPRINT_DURATION_HIGH = builder.defineInRange("duration_high", 20, 1, 300);
        SPRINT_DAMAGE_BASE = builder.defineInRange("damage_base", 4.0, 0.0, 100.0);
        SPRINT_DAMAGE_HIGH = builder.defineInRange("damage_high", 8.0, 0.0, 100.0);
        builder.pop();

        SPEC = builder.build();
    }
}
