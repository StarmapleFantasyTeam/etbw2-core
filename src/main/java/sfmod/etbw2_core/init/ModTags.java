package sfmod.etbw2_core.init;

import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import sfmod.etbw2_core.ShadowLoom;

public class ModTags {

    public static final TagKey<Item> SHADOW_AMULET = TagKey.create(
            Registries.ITEM, ShadowLoom.loc("shadow_amulets"));

    /** 血量低于3000时BOSS可继续战斗的盟友实体（如模块化傀儡） */
    public static final TagKey<EntityType<?>> BOSS_COMBAT_ALLIES = TagKey.create(
            Registries.ENTITY_TYPE, ShadowLoom.loc("boss_combat_allies"));

    /** 暗影凋灵剑击杀自动修复耐久所针对的怪物标签 */
    public static final TagKey<EntityType<?>> SHADOW_MOBS = TagKey.create(
            Registries.ENTITY_TYPE, ShadowLoom.loc("shadow_mobs"));
}
