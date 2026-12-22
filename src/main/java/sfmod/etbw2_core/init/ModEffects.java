package sfmod.etbw2_core.init;

import net.minecraft.world.effect.MobEffect;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.effect.ShadowCorrosionEffect;

public class ModEffects {

    public static final DeferredRegister<MobEffect> EFFECTS =
            DeferredRegister.create(ForgeRegistries.MOB_EFFECTS, ShadowLoom.MODID);

    public static final RegistryObject<MobEffect> SHADOW_CORROSION =
            EFFECTS.register("shadow_corrosion", ShadowCorrosionEffect::new);
}
