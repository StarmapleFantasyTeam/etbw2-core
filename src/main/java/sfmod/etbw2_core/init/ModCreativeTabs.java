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
                    .icon(() -> ModItems.SHADOW_ESSENCE.get().getDefaultInstance())
                    .displayItems((params, output) -> {
                        // 《暗影手册》（官方图鉴，Patchouli 可选依赖）置于标签页首位
                        output.accept(ModItems.SHADOW_CODEX.get());

                        // 材料
                        output.accept(ModItems.SHADOW_STAR.get());
                        output.accept(ModItems.SHADOW_ENERGY_FIELD.get());
                        output.accept(ModItems.SHADOW_SOUL.get());
                        output.accept(ModItems.SHADOW_MAGIC_CORE.get());
                        output.accept(ModItems.SHADOW_ESSENCE.get());
                        output.accept(ModItems.SHADOW_SHELL.get());
                        output.accept(ModItems.SHADOW_WITHERITE.get());
                        output.accept(ModItems.SHADOW_STICK.get());
                        output.accept(ModItems.SHADOW_CRYSTAL.get());

                        // 定制之眼（纯物品，功能绑定留待后续规划；2.2.10 起四颗全部归核心模组）
                        output.accept(ModItems.ARCANE_EYE.get());
                        output.accept(ModItems.SHADOW_EYE.get());
                        output.accept(ModItems.TOXIC_EYE.get());
                        output.accept(ModItems.MOURNER_EYE.get());

                        // 暗影甲壳套装
                        output.accept(ModItems.SHADOW_SHELL_HELMET.get());
                        output.accept(ModItems.SHADOW_SHELL_CHESTPLATE.get());
                        output.accept(ModItems.SHADOW_SHELL_LEGGINGS.get());
                        output.accept(ModItems.SHADOW_SHELL_BOOTS.get());

                        // 武器（暗影凋灵剑：由原两版剑合并而成）
                        output.accept(ModItems.SHADOW_WITHERITE_SWORD.get());

                        // 护身符饰品（原 etbw2_curios 独立模组，2.2.15 整体并入 core；注册名统一走 etbw2）
                        output.accept(sfmod.etbw2_core.curios.init.ModItems.SHADOW_AMULET.get());
                        if (sfmod.etbw2_core.curios.init.ModItems.NIGHTMARE_AMULET != null) {
                            output.accept(sfmod.etbw2_core.curios.init.ModItems.NIGHTMARE_AMULET.get());
                        }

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
