package sfmod.etbw2_core.curios.item;

import sfmod.etbw2_core.curios.config.Etbw2Config;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 暗影护身符 - Shadow Amulet
 * <p>
 * A tiered curios accessory placed in the bright_ornaments slot.
 * Provides buffs in shadow dimensions (shadowlands) or the End dimension.
 * <p>
 * Level system (1-5):
 * <ul>
 *   <li>Level 1-2: Resistance I, Strength I</li>
 *   <li>Level 3-4: Resistance II, Strength II, Regeneration I</li>
 *   <li>Level 5: Resistance IV, Strength III, Regeneration I, Speed I</li>
 * </ul>
 * <p>
 * All levels: immune to etbw2:shadow_damnation damage type.
 * <p>
 * Durability: drains 1 point every 5 seconds in effective dimensions.
 * Upgrade: shadow_crystal + XP in anvil. Repair: shadow_essence + XP in anvil.
 */
public class ShadowAmuletItem extends Item {

    /** NBT key for amulet tier level (1-5) */
    public static final String TAG_LEVEL = "AmuletLevel";

    // ==================== Config Accessors ====================

    /** Base max durability at level 1 (from config) */
    public static int getBaseDurability() {
        return Etbw2Config.COMMON.shadowAmuletBaseDurability.get();
    }

    /** Extra max durability per level beyond 1 (from config) */
    public static int getDurabilityPerLevel() {
        return Etbw2Config.COMMON.shadowAmuletDurabilityPerLevel.get();
    }

    /** Durability recovered on upgrade (from config) */
    public static int getUpgradeHeal() {
        return Etbw2Config.COMMON.shadowAmuletUpgradeHeal.get();
    }

    /** Durability recovered on repair (from config) */
    public static int getRepairAmount() {
        return Etbw2Config.COMMON.shadowAmuletRepairAmount.get();
    }

    public ShadowAmuletItem(Properties properties) {
        super(properties);
    }

    // ==================== Level System ====================

    /**
     * Get the current tier level of this amulet (1-5).
     */
    public static int getLevel(ItemStack stack) {
        CompoundTag tag = stack.getOrCreateTag();
        if (tag.contains(TAG_LEVEL)) {
            int level = tag.getInt(TAG_LEVEL);
            return Math.max(1, Math.min(5, level));
        }
        // Default to level 1
        tag.putInt(TAG_LEVEL, 1);
        return 1;
    }

    /**
     * Set the tier level and update max durability accordingly.
     */
    public static void setLevel(ItemStack stack, int level) {
        level = Math.max(1, Math.min(5, level));
        CompoundTag tag = stack.getOrCreateTag();
        tag.putInt(TAG_LEVEL, level);
    }

    /**
     * Get the max durability for a given level.
     */
    public static int getMaxDurabilityForLevel(int level) {
        return getBaseDurability() + (level - 1) * getDurabilityPerLevel();
    }

    /**
     * Heal durability while respecting the new max durability after level change.
     */
    public static void healDurability(ItemStack stack, int amount) {
        int currentDamage = stack.getDamageValue();
        int newDamage = Math.max(0, currentDamage - amount);
        stack.setDamageValue(newDamage);
    }

    /**
     * Upgrade the amulet to the next level.
     * Increases max durability, heals some durability.
     */
    public static void upgrade(ItemStack stack) {
        int currentLevel = getLevel(stack);
        if (currentLevel >= 5) return;

        int newLevel = currentLevel + 1;
        setLevel(stack, newLevel);
        healDurability(stack, getUpgradeHeal());
    }

    /**
     * Get the XP cost for upgrading from the current level.
     * Formula: base + (level - 1) * increment
     */
    public static int getUpgradeXpCost(int currentLevel) {
        if (currentLevel < 1 || currentLevel >= 5) return -1;
        int base = Etbw2Config.COMMON.shadowAmuletUpgradeXpCost.get();
        int increment = Etbw2Config.COMMON.shadowAmuletUpgradeXpIncrement.get();
        return base + (currentLevel - 1) * increment;
    }

    // ==================== Durability Display ====================

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return stack.isDamaged();
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        return Math.round(13.0F - (float) stack.getDamageValue() * 13.0F / (float) getMaxDurabilityForLevel(getLevel(stack)));
    }

    @Override
    public int getBarColor(ItemStack stack) {
        int level = getLevel(stack);
        return switch (level) {
            case 1 -> 0x8B4513; // Brown
            case 2 -> 0x808080; // Gray
            case 3 -> 0xFFD700; // Gold
            case 4 -> 0x00CED1; // Dark Turquoise
            case 5 -> 0xFF4500; // Orange-Red (max tier)
            default -> 0x555555;
        };
    }

    @Override
    public int getMaxDamage(ItemStack stack) {
        return getMaxDurabilityForLevel(getLevel(stack));
    }

    // ==================== Tooltip ====================

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        int amuletLevel = getLevel(stack);
        int currentDurability = getMaxDurabilityForLevel(amuletLevel) - stack.getDamageValue();
        int maxDurability = getMaxDurabilityForLevel(amuletLevel);

        // Level display
        ChatFormatting levelColor = switch (amuletLevel) {
            case 1 -> ChatFormatting.GRAY;
            case 2 -> ChatFormatting.GREEN;
            case 3 -> ChatFormatting.AQUA;
            case 4 -> ChatFormatting.LIGHT_PURPLE;
            case 5 -> ChatFormatting.GOLD;
            default -> ChatFormatting.WHITE;
        };

        tooltip.add(Component.translatable("tooltip.etbw2.shadow_amulet.level",
                        Component.literal(String.valueOf(amuletLevel)).withStyle(levelColor))
                .withStyle(ChatFormatting.DARK_GRAY));

        // Durability
        tooltip.add(Component.translatable("tooltip.etbw2.shadow_amulet.durability",
                        Component.literal(currentDurability + "/" + maxDurability).withStyle(ChatFormatting.WHITE))
                .withStyle(ChatFormatting.DARK_GRAY));

        tooltip.add(Component.empty());

        // Dimension info
        tooltip.add(Component.translatable("tooltip.etbw2.shadow_amulet.dimension")
                .withStyle(ChatFormatting.DARK_PURPLE));

        // Effect description
        tooltip.add(Component.translatable("tooltip.etbw2.shadow_amulet.effects")
                .withStyle(ChatFormatting.GOLD));
        tooltip.add(Component.literal("  ")
                .append(Component.translatable("tooltip.etbw2.shadow_amulet.effects_detail"))
                .withStyle(ChatFormatting.GRAY));

        // Passive immunity
        tooltip.add(Component.translatable("tooltip.etbw2.shadow_amulet.immunity")
                .withStyle(ChatFormatting.DARK_RED));

        // Upgrade hint
        if (amuletLevel < 5) {
            tooltip.add(Component.empty());
            String upgradeName = getMaterialDisplayName(getUpgradeMaterial());
            tooltip.add(Component.translatable("tooltip.etbw2.shadow_amulet.upgrade_hint",
                            Component.literal(upgradeName).withStyle(ChatFormatting.AQUA),
                            Component.literal(String.valueOf(getUpgradeXpCost(amuletLevel))).withStyle(ChatFormatting.WHITE))
                    .withStyle(ChatFormatting.YELLOW));
        } else if (stack.isDamaged()) {
            tooltip.add(Component.empty());
            String repairName = getMaterialDisplayName(getRepairMaterial());
            tooltip.add(Component.translatable("tooltip.etbw2.shadow_amulet.repair_hint",
                            Component.literal(repairName).withStyle(ChatFormatting.AQUA),
                            Component.literal(String.valueOf(Etbw2Config.COMMON.shadowAmuletRepairXpCost.get())).withStyle(ChatFormatting.WHITE))
                    .withStyle(ChatFormatting.YELLOW));
        }

        super.appendHoverText(stack, level, tooltip, flag);
    }

    // ==================== Material Resolution ====================

    private static ResourceLocation getUpgradeMaterial() {
        return resolveMaterialItem(Etbw2Config.COMMON.shadowAmuletUpgradeItem.get(),
                "etbw2", "shadow_crystal", "minecraft", "ender_eye");
    }

    private static ResourceLocation getRepairMaterial() {
        return resolveMaterialItem(Etbw2Config.COMMON.shadowAmuletRepairItem.get(),
                "etbw2", "shadow_essence", "minecraft", "quartz");
    }

    private static ResourceLocation resolveMaterialItem(String configValue, String defaultNamespace, String defaultPath, String fallbackNamespace, String fallbackPath) {
        if (configValue != null && !configValue.isEmpty()) {
            String[] parts = configValue.split(":");
            if (parts.length == 2) {
                return new ResourceLocation(parts[0], parts[1]);
            }
        }
        Item defaultItem = ForgeRegistries.ITEMS.getValue(new ResourceLocation(defaultNamespace, defaultPath));
        if (defaultItem != null && defaultItem != Items.AIR) {
            return new ResourceLocation(defaultNamespace, defaultPath);
        }
        return new ResourceLocation(fallbackNamespace, fallbackPath);
    }

    private static String getMaterialDisplayName(ResourceLocation itemId) {
        Item item = ForgeRegistries.ITEMS.getValue(itemId);
        if (item != null && item != Items.AIR) {
            return item.getDefaultInstance().getHoverName().getString();
        }
        return itemId.toString();
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return getLevel(stack) >= 5;
    }
}
