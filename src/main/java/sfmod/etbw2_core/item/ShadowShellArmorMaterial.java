package sfmod.etbw2_core.item;

import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.resources.ResourceLocation;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.init.ModItems;

/**
 * 暗影甲壳（Shadow Shell）护甲材质。
 * <p>
 * 耐久统一 1760；护甲值按件：头盔 4 / 胸甲 9 / 护腿 7 / 靴子 3。
 * 韧性（Armor Toughness）每片统一 7，击退抗性 头盔/靴子 0.4，由 {@link ShadowShellArmorItem} 逐件叠加。
 */
public class ShadowShellArmorMaterial implements ArmorMaterial {

    private final ResourceLocation name = ShadowLoom.loc("shadow_shell");

    @Override
    public int getDurabilityForType(ArmorItem.Type type) {
        return 1760;
    }

    @Override
    public int getDefenseForType(ArmorItem.Type type) {
        return switch (type) {
            case HELMET -> 4;
            case CHESTPLATE -> 9;
            case LEGGINGS -> 7;
            case BOOTS -> 3;
        };
    }

    @Override
    public int getEnchantmentValue() {
        return 22;
    }

    @Override
    public SoundEvent getEquipSound() {
        return SoundEvents.ARMOR_EQUIP_NETHERITE;
    }

    @Override
    public Ingredient getRepairIngredient() {
        return Ingredient.of(ModItems.SHADOW_SHELL.get());
    }

    @Override
    public String getName() {
        return name.toString();
    }

    @Override
    public float getToughness() {
        // 韧性由物品逐件叠加，材质本身返回 0
        return 0.0F;
    }

    @Override
    public float getKnockbackResistance() {
        // 击退抗性改由 ShadowShellArmorItem 按件叠加（头盔/靴子 0.4），此处归零避免重复计算
        return 0.0F;
    }
}
