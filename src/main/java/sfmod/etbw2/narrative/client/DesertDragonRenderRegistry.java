package sfmod.etbw2.narrative.client;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.ModEntities;

/**
 * 沙漠巨龙的客户端渲染注册（模组事件总线，仅物理客户端加载）。
 *
 * <p>注册实体渲染器 + 模型层定义；纹理
 * {@code assets/etbw2_narrative/textures/entity/desert_dragon.png} 随资源包发布。</p>
 */
@Mod.EventBusSubscriber(modid = Etbw2Narrative.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class DesertDragonRenderRegistry {

    private DesertDragonRenderRegistry() {
    }

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntities.DESERT_DRAGON.get(), DesertDragonRenderer::new);
    }

    @SubscribeEvent
    public static void onRegisterLayers(EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(DesertDragonModel.LAYER, DesertDragonModel::createBodyLayer);
    }
}
