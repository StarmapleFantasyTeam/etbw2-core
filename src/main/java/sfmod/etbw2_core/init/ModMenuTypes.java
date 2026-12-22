package sfmod.etbw2_core.init;

import net.minecraft.world.inventory.MenuType;
import net.minecraftforge.common.extensions.IForgeMenuType;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.container.ShadowContainerMenu;

public class ModMenuTypes {

    public static final DeferredRegister<MenuType<?>> MENU_TYPES =
            DeferredRegister.create(ForgeRegistries.MENU_TYPES, ShadowLoom.MODID);

    public static final RegistryObject<MenuType<ShadowContainerMenu>> SHADOW_CONTAINER =
            MENU_TYPES.register("shadow_container",
                    () -> IForgeMenuType.create((id, inv, data) -> new ShadowContainerMenu(id, inv)));
}
