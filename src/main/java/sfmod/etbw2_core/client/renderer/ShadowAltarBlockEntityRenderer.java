package sfmod.etbw2_core.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import sfmod.etbw2_core.block.ShadowAltarBlockEntity;
import sfmod.etbw2_core.init.ModItems;

/**
 * 暗影祭坛方块实体渲染器 — 仪式期间悬浮旋转暗影之星
 */
public class ShadowAltarBlockEntityRenderer implements BlockEntityRenderer<ShadowAltarBlockEntity> {

    public ShadowAltarBlockEntityRenderer(BlockEntityRendererProvider.Context ctx) {}

    @Override
    public void render(ShadowAltarBlockEntity be, float partialTick, PoseStack poseStack,
                       MultiBufferSource buffer, int packedLight, int packedOverlay) {
        if (!be.isRitualActive()) return;

        // 暗影之星悬浮在祭坛上方
        renderShadowStar(be, partialTick, poseStack, buffer, packedLight, packedOverlay);
    }

    /** 渲染浮在祭坛上方的暗影之星 */
    private void renderShadowStar(ShadowAltarBlockEntity be, float partialTick, PoseStack poseStack,
                                   MultiBufferSource buffer, int packedLight, int packedOverlay) {
        var level = be.getLevel();
        if (level == null) return;

        float time = (level.getGameTime() + partialTick) * 0.05f;
        float bob = (float) Math.sin(time * 1.5f) * 0.15f;

        poseStack.pushPose();
        poseStack.translate(0.5, 1.2 + bob, 0.5);
        poseStack.mulPose(Axis.YP.rotation(time));
        poseStack.scale(1.5f, 1.5f, 1.5f);

        var itemRenderer = net.minecraft.client.Minecraft.getInstance().getItemRenderer();
        itemRenderer.renderStatic(
                new ItemStack(ModItems.SHADOW_STAR.get()),
                ItemDisplayContext.GROUND,
                packedLight,
                packedOverlay,
                poseStack,
                buffer,
                level,
                0
        );

        poseStack.popPose();
    }
}
