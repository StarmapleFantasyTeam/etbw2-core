package sfmod.etbw2_core.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.entity.ThrownShadowEnergyField;
import sfmod.etbw2_core.init.ModItems;

/**
 * 暗影能量场投掷物 实体渲染器
 */
public class ThrownShadowEnergyFieldRenderer extends EntityRenderer<ThrownShadowEnergyField> {

    private static final ResourceLocation TEXTURE = ShadowLoom.loc("textures/item/shadow_energy_field.png");

    public ThrownShadowEnergyFieldRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
    }

    @Override
    public void render(ThrownShadowEnergyField entity, float entityYaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource buffer, int packedLight) {
        poseStack.pushPose();
        poseStack.translate(0.0, 0.125, 0.0);
        poseStack.scale(0.75f, 0.75f, 0.75f);
        // 旋转动画
        float rotation = (entity.tickCount + partialTick) * 20f;
        poseStack.mulPose(com.mojang.math.Axis.YP.rotationDegrees(rotation));
        Minecraft.getInstance().getItemRenderer().renderStatic(
                ModItems.SHADOW_ENERGY_FIELD.get().getDefaultInstance(),
                ItemDisplayContext.GROUND,
                packedLight, OverlayTexture.NO_OVERLAY,
                poseStack, buffer, entity.level(), 0);
        poseStack.popPose();
        super.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
    }

    @Override
    public ResourceLocation getTextureLocation(ThrownShadowEnergyField entity) {
        return TEXTURE;
    }
}
