package sfmod.etbw2_core.init;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.entity.AbyssalShadowTroll;
import sfmod.etbw2_core.entity.AbyssalOrbProjectile;
import sfmod.etbw2_core.entity.ThrownShadowEnergyField;

public class ModEntities {

    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, ShadowLoom.MODID);

    public static final RegistryObject<EntityType<AbyssalShadowTroll>> ABYSSAL_SHADOW_TROLL =
            ENTITY_TYPES.register("abyssal_shadow_troll",
                    () -> EntityType.Builder.of(AbyssalShadowTroll::new, MobCategory.MONSTER)
                            .sized(6.0f, 10.0f)




                            .clientTrackingRange(128)
                            .build("abyssal_shadow_troll"));

    // 暗影能量场投掷物
    public static final RegistryObject<EntityType<ThrownShadowEnergyField>> THROWN_SHADOW_ENERGY_FIELD =
            ENTITY_TYPES.register("thrown_shadow_energy_field",
                    () -> EntityType.Builder.<ThrownShadowEnergyField>of(ThrownShadowEnergyField::new, MobCategory.MISC)
                            .sized(0.25f, 0.25f)
                            .clientTrackingRange(64)
                            .updateInterval(10)
                            .build("thrown_shadow_energy_field"));

    // 渊影球——BOSS「渊影·黯噬巨魔」渊影球技能释放的追踪弹（仅暗影凋灵剑可拦截）
    public static final RegistryObject<EntityType<AbyssalOrbProjectile>> ABYSSAL_ORB =
            ENTITY_TYPES.register("abyssal_orb",
                    () -> EntityType.Builder.<AbyssalOrbProjectile>of(AbyssalOrbProjectile::new, MobCategory.MISC)
                            .sized(0.6f, 0.6f)
                            .clientTrackingRange(64)
                            .updateInterval(1)
                            .build("abyssal_orb"));
}
