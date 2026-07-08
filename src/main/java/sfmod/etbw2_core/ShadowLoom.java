package sfmod.etbw2_core;

import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2_core.compat.goety.GoetyCompat;
import sfmod.etbw2_core.config.ModConfigs;
import sfmod.etbw2_core.event.FocusSpellHandler;
import sfmod.etbw2_core.event.ModEvents;
import sfmod.etbw2_core.event.ShadowArenaHandler;
import sfmod.etbw2_core.event.ShadowEnergyHandler;
import sfmod.etbw2_core.event.ShadowStaffHandler;
import sfmod.etbw2_core.init.*;
import sfmod.etbw2_core.network.ModNetwork;
import software.bernie.geckolib.GeckoLib;

@Mod(ShadowLoom.MODID)
public class ShadowLoom {

    public static final String MODID = "etbw2";
    public static final Logger LOGGER = LoggerFactory.getLogger("ShadowLoom");

    public ShadowLoom() {
        var modBus = FMLJavaModLoadingContext.get().getModEventBus();
        var forgeBus = MinecraftForge.EVENT_BUS;

        GeckoLib.initialize();

        // 核心注册（不依赖 Goety）
        ModItems.ITEMS.register(modBus);
        ModBlocks.BLOCKS.register(modBus);
        ModBlockEntities.BLOCK_ENTITIES.register(modBus);
        ModEntities.ENTITY_TYPES.register(modBus);
        ModEffects.EFFECTS.register(modBus);
        ModMenuTypes.MENU_TYPES.register(modBus);
        ModSounds.SOUND_EVENTS.register(modBus);
        ModCreativeTabs.TABS.register(modBus);

        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, ModConfigs.SPEC);

        // 核心事件（不依赖 Goety）
        forgeBus.register(new ModEvents());
        forgeBus.register(new ShadowEnergyHandler());
        forgeBus.register(new ShadowStaffHandler());
        forgeBus.register(new FocusSpellHandler());
        forgeBus.register(new ShadowArenaHandler());

        // Goety 联动（仅当 Goety 已安装）
        if (ModList.get().isLoaded("goety")) {
            GoetyCompat.init(modBus, forgeBus);
        }

        ModNetwork.init();

        LOGGER.info("Shadow Loom — 渊影降临，此界终将腐灭。");
    }

    public static ResourceLocation loc(String path) {
        return new ResourceLocation(MODID, path);
    }

}
