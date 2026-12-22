package sfmod.etbw2_core.init;

import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.block.ShadowAltarBlockEntity;
import sfmod.etbw2_core.block.ShadowContainerBlockEntity;

public class ModBlockEntities {

    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, ShadowLoom.MODID);

    public static final RegistryObject<BlockEntityType<ShadowAltarBlockEntity>> SHADOW_ALTAR =
            BLOCK_ENTITIES.register("shadow_altar",
                    () -> BlockEntityType.Builder.of(ShadowAltarBlockEntity::new, ModBlocks.SHADOW_ALTAR.get())
                            .build(null));

    public static final RegistryObject<BlockEntityType<ShadowContainerBlockEntity>> SHADOW_CONTAINER =
            BLOCK_ENTITIES.register("shadow_container",
                    () -> BlockEntityType.Builder.of(ShadowContainerBlockEntity::new, ModBlocks.SHADOW_CONTAINER.get())
                            .build(null));
}
