package sfmod.etbw2_core.compat.goety;

import com.Polarice3.Goety.api.magic.ISpell;
import com.Polarice3.Goety.api.magic.SpellType;
import com.Polarice3.Goety.common.magic.Spell;
import com.Polarice3.Goety.common.magic.SpellStat;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import sfmod.etbw2_core.config.ModConfigs;
import sfmod.etbw2_core.event.FocusSpellLogic;
import sfmod.etbw2_core.item.ShadowFocusItem;

import java.util.Collections;
import java.util.List;

/**
 * 暗影聚晶法术桥接 —— 为 6 种聚晶提供 Goety ISpell 实现
 * <p>
 * 聚晶在 Goety 法杖系统中作为 IFocus 使用，getSpell() 返回此处的 ISpell 实例；
 * 暗影仪式法杖通过 getSpellType() 返回自定义 SpellType 以匹配 Goety 法杖体系。
 * <br>
 * 实际法术逻辑由 {@link FocusSpellLogic} 统一处理，此处仅提供 Goety API 兼容层。
 */
public final class ShadowSpells {

    /** 自定义暗影法术类型（通过 IExtensibleEnum 注册） */
    public static final SpellType SHADOW = SpellType.create("SHADOW", "shadow");

    // --- 6 种聚晶对应的 ISpell 单例 ---

    public static final ISpell ROTTEN_SOIL_SPELL = new BaseShadowSpell(ModConfigs.SOUL_COST_ROTTEN.get(), 30, 40);
    public static final ISpell SOUL_BIND_SPELL   = new BaseShadowSpell(ModConfigs.SOUL_COST_CAGE.get(), 30, 60);
    public static final ISpell WIND_STEAL_SPELL  = new BaseShadowSpell(ModConfigs.SOUL_COST_SPRINT.get(), 20, 40);
    public static final ISpell SHADOW_SHIELD_SPELL = new BaseShadowSpell(ModConfigs.SOUL_COST_SHIELD.get(), 20, 40);
    public static final ISpell SHADOW_SLAVE_SPELL  = new BaseShadowSpell(ModConfigs.SOUL_COST_SUMMON.get(), 40, 200);
    public static final ISpell BLIND_VISION_SPELL  = new BaseShadowSpell(
            ModConfigs.SOUL_COST_BEAM_PER_SEC.get(), 0, 100);

    private ShadowSpells() {}

    /**
     * 聚晶类型 → ISpell 映射
     */
    public static ISpell getSpellForFocus(ShadowFocusItem.FocusType type) {
        return switch (type) {
            case ROTTEN_SOIL   -> ROTTEN_SOIL_SPELL;
            case SOUL_BIND     -> SOUL_BIND_SPELL;
            case WIND_STEAL   -> WIND_STEAL_SPELL;
            case SHADOW_SHIELD -> SHADOW_SHIELD_SPELL;
            case SHADOW_SLAVE  -> SHADOW_SLAVE_SPELL;
            case BLIND_VISION  -> BLIND_VISION_SPELL;
        };
    }

    /**
     * 暗影仪式法杖的 SpellType（Goety 法杖系统用此来匹配聚晶）
     */
    public static SpellType getShadowSpellType() {
        return SHADOW;
    }

    // ==================== ISpell 基础实现 ====================

    /**
     * 暗影系列法术基类——Goety 兼容层。
     * <p>
     * 所有聚晶法术共用此实现，差异化通过 FocusSpellLogic 的 {@code castXxxFromSpell()} 处理。
     * SpellResult 是 Goety 法杖施法完成后的回调入口。
     */
    private static class BaseShadowSpell extends Spell {
        private final int soulCost;
        private final int castDuration;
        private final int cooldown;

        BaseShadowSpell(int soulCost, int castDuration, int cooldown) {
            this.soulCost = soulCost;
            this.castDuration = castDuration;
            this.cooldown = cooldown;
        }

        @Override
        public int defaultSoulCost() { return soulCost; }

        @Override
        public int defaultCastDuration() { return castDuration; }

        @Override
        public int defaultSpellCooldown() { return cooldown; }

        @Override
        public SpellType getSpellType() { return SHADOW; }

        @Override
        public List<Enchantment> acceptedEnchantments() { return Collections.emptyList(); }

        /**
         * 法杖施法完成回调 —— 按聚晶类型分发到 FocusSpellLogic
         */
        @Override
        public void SpellResult(ServerLevel level, LivingEntity caster, ItemStack staff, SpellStat stat) {
            if (!(caster instanceof net.minecraft.world.entity.player.Player player)) return;

            // 从法杖读取当前装入的聚晶类型
            ShadowFocusItem.FocusType type = sfmod.etbw2_core.item.ShadowStaffItem.getFocusType(staff);
            if (type == null) return;

            switch (type) {
                case ROTTEN_SOIL   -> FocusSpellLogic.castRottenSoilFromSpell(level, player);
                case SOUL_BIND     -> FocusSpellLogic.castSoulBindFromSpell(level, player);
                case WIND_STEAL   -> FocusSpellLogic.castWindStealFromSpell(level, player);
                case SHADOW_SHIELD -> FocusSpellLogic.castShadowShieldFromSpell(level, player);
                case SHADOW_SLAVE  -> FocusSpellLogic.castShadowSlaveFromSpell(level, player);
                case BLIND_VISION  -> FocusSpellLogic.castBlindVisionFromStaff(level, player, staff);
            }
        }
    }
}
