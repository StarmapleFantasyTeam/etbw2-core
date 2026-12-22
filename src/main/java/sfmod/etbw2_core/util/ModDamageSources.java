package sfmod.etbw2_core.util;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import sfmod.etbw2_core.ShadowLoom;

import javax.annotation.Nullable;

/**
 * 自定义伤害类型工具类
 */
public class ModDamageSources {

    public static final ResourceKey<DamageType> SHADOW_DAMNATION =
            ResourceKey.create(Registries.DAMAGE_TYPE, ShadowLoom.loc("shadow_damnation"));

    /**
     * 创建暗影伤害源——无视常规防护，仅暗影护甲/护符可免疫
     */
    public static DamageSource shadowDamnation(Level level, @Nullable Entity source) {
        var registry = level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE);
        var type = registry.getHolderOrThrow(SHADOW_DAMNATION);
        return new DamageSource(type, source);
    }
}
