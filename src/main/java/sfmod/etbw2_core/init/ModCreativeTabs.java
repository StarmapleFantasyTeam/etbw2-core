package sfmod.etbw2_core.init;

import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.compat.goety.GoetyCompat;

public class ModCreativeTabs {

    public static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, ShadowLoom.MODID);

    public static final RegistryObject<CreativeModeTab> SHADOW_LOOM_TAB = TABS.register("shadow_loom",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.etbw2.shadow_loom"))
                    .icon(() -> ModItems.SHADOW_SOUL.get().getDefaultInstance())
                    .displayItems((params, output) -> {
                        // 材料
                        output.accept(ModItems.SHADOW_STAR.get());
                        output.accept(ModItems.SHADOW_FORCE_FIELD.get());
                        output.accept(ModItems.SHADOW_ENERGY_FIELD.get());
                        output.accept(ModItems.SHADOW_SOUL.get());

                        // 方块
                        output.accept(ModBlocks.SHADOW_ALTAR.get());
                        output.accept(ModBlocks.SHADOW_CONTAINER.get());
                        output.accept(ModBlocks.SHADOW_PURIFIER.get());

                        // Goety 联动物品（仅 Goety 已安装时显示）
                        if (ModList.get().isLoaded("goety")) {
                            GoetyCompat.addToCreativeTab(output);
                        }
                    })
                    .build());
}
