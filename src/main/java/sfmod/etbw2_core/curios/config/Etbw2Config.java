package sfmod.etbw2_core.curios.config;

import net.minecraftforge.common.ForgeConfigSpec;
import sfmod.etbw2_core.config.ModConfigs;

/**
 * 暗影护身符配置适配器。
 * <p>
 * 原 etbw2_curios 独立使用自己的 COMMON spec；合并进 core 后，同一 modid 不能注册第二个
 * COMMON spec，故全部配置项已迁入 {@link ModConfigs}（shadow_amulet 段）。
 * 本类保留原 {@code Etbw2Config.COMMON.xxx} 访问形态，字段直接镜像 ModConfigs，
 * 使饰品物品/事件处理器代码无需改动。
 */
public final class Etbw2Config {

    private Etbw2Config() {}

    public static final Common COMMON = new Common();

    public static final class Common {
        public final ForgeConfigSpec.IntValue shadowAmuletBaseDurability = ModConfigs.SHADOW_AMULET_BASE_DURABILITY;
        public final ForgeConfigSpec.IntValue shadowAmuletDurabilityPerLevel = ModConfigs.SHADOW_AMULET_DURABILITY_PER_LEVEL;
        public final ForgeConfigSpec.IntValue shadowAmuletUpgradeHeal = ModConfigs.SHADOW_AMULET_UPGRADE_HEAL;
        public final ForgeConfigSpec.IntValue shadowAmuletRepairAmount = ModConfigs.SHADOW_AMULET_REPAIR_AMOUNT;
        public final ForgeConfigSpec.IntValue shadowAmuletUpgradeXpCost = ModConfigs.SHADOW_AMULET_UPGRADE_XP_COST;
        public final ForgeConfigSpec.IntValue shadowAmuletRepairXpCost = ModConfigs.SHADOW_AMULET_REPAIR_XP_COST;
        public final ForgeConfigSpec.IntValue shadowAmuletUpgradeXpIncrement = ModConfigs.SHADOW_AMULET_UPGRADE_XP_INCREMENT;
        public final ForgeConfigSpec.ConfigValue<String> shadowAmuletUpgradeItem = ModConfigs.SHADOW_AMULET_UPGRADE_ITEM;
        public final ForgeConfigSpec.ConfigValue<String> shadowAmuletRepairItem = ModConfigs.SHADOW_AMULET_REPAIR_ITEM;
    }
}
