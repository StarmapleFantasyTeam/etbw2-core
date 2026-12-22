package sfmod.etbw2_core.curios.init;

import sfmod.etbw2_core.curios.Etbw2Curios;
import sfmod.etbw2_core.curios.config.Etbw2Config;
import sfmod.etbw2_core.curios.item.NightmareAmuletItem;
import sfmod.etbw2_core.curios.item.ShadowAmuletItem;
import net.minecraft.world.item.Item;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public class ModItems {
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, Etbw2Curios.MOD_ID);

    /** Shadow Amulet - always registered, with config-driven durability and tier system */
    public static final RegistryObject<Item> SHADOW_AMULET = ITEMS.register("shadow_amulet",
            () -> new ShadowAmuletItem(new Item.Properties()
                    .stacksTo(1)
                    .durability(1))); // Placeholder, actual max damage is dynamic per stack

    /** Nightmare Amulet - only registered if Born in Chaos is loaded */
    public static final RegistryObject<Item> NIGHTMARE_AMULET;

    static {
        if (Etbw2Curios.BORN_IN_CHAOS_LOADED) {
            NIGHTMARE_AMULET = ITEMS.register("nightmare_amulet",
                    () -> new NightmareAmuletItem(new Item.Properties().stacksTo(1)));
            Etbw2Curios.LOGGER.info("Registered nightmare_amulet (Born in Chaos detected)");
        } else {
            NIGHTMARE_AMULET = null;
            Etbw2Curios.LOGGER.info("Skipped nightmare_amulet registration (Born in Chaos not installed)");
        }
    }
}
