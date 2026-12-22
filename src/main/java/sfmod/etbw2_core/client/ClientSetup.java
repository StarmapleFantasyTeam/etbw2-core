package sfmod.etbw2_core.client;

import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.client.renderer.AbyssalOrbRenderer;
import sfmod.etbw2_core.client.renderer.AbyssalShadowTrollRenderer;
import sfmod.etbw2_core.client.renderer.ShadowAltarBlockEntityRenderer;
import sfmod.etbw2_core.client.renderer.ThrownShadowEnergyFieldRenderer;
import sfmod.etbw2_core.client.screen.ShadowContainerScreen;
import sfmod.etbw2_core.init.ModBlockEntities;
import sfmod.etbw2_core.init.ModBlocks;
import sfmod.etbw2_core.init.ModEntities;
import sfmod.etbw2_core.init.ModMenuTypes;

@Mod.EventBusSubscriber(modid = ShadowLoom.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public class ClientSetup {

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        ShadowLoom.LOGGER.info("Shadow Cataclysm Client 初始化");
        // 2.2.13：把视听/性能配置面板挂到 mod 列表「配置」按钮。
        ViewSettingsAccess.registerModListConfigScreen();
        event.enqueueWork(() -> {
            MenuScreens.register(ModMenuTypes.SHADOW_CONTAINER.get(), ShadowContainerScreen::new);
            // 暗影净化器：模型中段使用 shadow_glass（alpha 仅 0/255 的二值贴图）
            // → 必须登记 cutout 渲染层，否则按 SOLID 渲染，透明像素被画成实心（贴图“不透明”）
            ItemBlockRenderTypes.setRenderLayer(ModBlocks.SHADOW_PURIFIER.get(), RenderType.cutout());
        });
    }

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntities.ABYSSAL_SHADOW_TROLL.get(),
                AbyssalShadowTrollRenderer::new);
        event.registerEntityRenderer(ModEntities.THROWN_SHADOW_ENERGY_FIELD.get(),
                ThrownShadowEnergyFieldRenderer::new);
        event.registerEntityRenderer(ModEntities.ABYSSAL_ORB.get(),
                AbyssalOrbRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntities.SHADOW_ALTAR.get(),
                ShadowAltarBlockEntityRenderer::new);
    }

    @SubscribeEvent
    public static void registerOverlays(RegisterGuiOverlaysEvent event) {
        // 统一使用 AbyssalShadowTroll 内的 ServerBossEvent 原版 BOSS 血条
    }
}
