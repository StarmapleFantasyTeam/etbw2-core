package sfmod.etbw2_core.item;

import com.google.common.collect.HashMultimap;
import com.google.common.collect.Multimap;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.Item;

import java.util.UUID;

/**
 * 暗影甲壳护甲物品。
 * <p>
 * 在材质护甲值基础上，逐件叠加「韧性（Armor Toughness）」与「击退抗性（Knockback Resistance）」：
 * 韧性每片统一 7；击退抗性 头盔 0.4 / 靴子 0.4，其余 0。
 */
public class ShadowShellArmorItem extends ArmorItem {

    private static final UUID TOUGHNESS_UUID =
            UUID.fromString("a3c4e8b0-1234-4f56-9a78-0123456789ab");
    private static final UUID KNOCKBACK_UUID =
            UUID.fromString("b3c4e8b0-1234-4f56-9a78-0123456789ac");

    private final double shellToughness;
    private final double shellKnockback;

    public ShadowShellArmorItem(ArmorMaterial material, Type type, double toughness, double knockback,
                                Item.Properties properties) {
        super(material, type, properties);
        this.shellToughness = toughness;
        this.shellKnockback = knockback;
    }

    @Override
    public Multimap<Attribute, AttributeModifier> getDefaultAttributeModifiers(EquipmentSlot slot) {
        Multimap<Attribute, AttributeModifier> map =
                HashMultimap.create(super.getDefaultAttributeModifiers(slot));
        if (slot == this.getType().getSlot()) {
            map.put(Attributes.ARMOR_TOUGHNESS, new AttributeModifier(
                    TOUGHNESS_UUID, "shadow_shell_toughness",
                    this.shellToughness, AttributeModifier.Operation.ADDITION));
            map.put(Attributes.KNOCKBACK_RESISTANCE, new AttributeModifier(
                    KNOCKBACK_UUID, "shadow_shell_knockback",
                    this.shellKnockback, AttributeModifier.Operation.ADDITION));
        }
        return map;
    }
}
