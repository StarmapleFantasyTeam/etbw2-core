package sfmod.etbw2_core.init;

import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.block.ShadowAltarBlock;
import sfmod.etbw2_core.block.ShadowContainerBlock;
import sfmod.etbw2_core.block.ShadowPurifierBlock;

import java.util.function.Supplier;

public class ModBlocks {

    public static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(ForgeRegistries.BLOCKS, ShadowLoom.MODID);

    // 渊影祭坛
    public static final RegistryObject<Block> SHADOW_ALTAR = registerBlock("shadow_altar",
            ShadowAltarBlock::new);

    // 暗影储存器
    public static final RegistryObject<Block> SHADOW_CONTAINER = registerBlock("shadow_container",
            ShadowContainerBlock::new);

    // 暗影净化器
    public static final RegistryObject<Block> SHADOW_PURIFIER = registerBlock("shadow_purifier",
            ShadowPurifierBlock::new);

    private static RegistryObject<Block> registerBlock(String name, Supplier<Block> blockSupplier) {
        var block = BLOCKS.register(name, blockSupplier);
        ModItems.ITEMS.register(name, () -> new BlockItem(block.get(), new Item.Properties()));
        return block;
    }
}
