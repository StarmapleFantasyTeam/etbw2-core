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
import sfmod.etbw2_core.entity.AbyssalOrbProjectile;
import sfmod.etbw2_core.init.ModItems;

/**
 * 渊影球（Abyssal Orb）实体渲染器。
 * <p>
 * 暂复用「暗影能量场」物品材质（{@code shadow_energy_field.png}）作为贴图，
 * 渲染时会随飞行持续旋转并轻微缩放，呈现暗影追踪弹的观感。
 */
public class AbyssalOrbRenderer extends EntityRenderer<AbyssalOrbProjectile> {

    private static final ResourceLocation TEXTURE = ShadowLoom.loc("textures/item/shadow_energy_field.png");

    public AbyssalOrbRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
    }

    @Override
    public void render(AbyssalOrbProjectile entity, float entityYaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource buffer, int packedLight) {
        poseStack.pushPose();
        poseStack.translate(0.0, 0.25, 0.0);
        float scale = 1.4f + 0.1f * (float) Math.sin((entity.tickCount + partialTick) * 0.3f);
        poseStack.scale(scale, scale, scale);
        // 飞行旋转动画
        float rotation = (entity.tickCount + partialTick) * 18f;
        poseStack.mulPose(com.mojang.math.Axis.YP.rotationDegrees(rotation));
        poseStack.mulPose(com.mojang.math.Axis.XP.rotationDegrees(rotation * 0.5f));
        Minecraft.getInstance().getItemRenderer().renderStatic(
                ModItems.SHADOW_ENERGY_FIELD.get().getDefaultInstance(),
                ItemDisplayContext.GROUND,
                packedLight, OverlayTexture.NO_OVERLAY,
                poseStack, buffer, entity.level(), 0);
        poseStack.popPose();
        super.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
    }

    @Override
    public ResourceLocation getTextureLocation(AbyssalOrbProjectile entity) {
        return TEXTURE;
    }
}
