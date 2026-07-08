package sfmod.etbw2_core.client.renderer;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.entity.AbyssalShadowTroll;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

/**
 * 渊影·黯蚀巨魔 实体渲染器
 */
public class AbyssalShadowTrollRenderer extends GeoEntityRenderer<AbyssalShadowTroll> {

    private static final ResourceLocation TEXTURE = ShadowLoom.loc("textures/entity/shadow_troll_boss.png");
    private static final ResourceLocation MODEL = ShadowLoom.loc("geo/shadow_troll_boss.geo.json");
    private static final ResourceLocation ANIM = ShadowLoom.loc("animations/shadow_troll_boss.animation.json");
    private static final ResourceLocation BEAM_TEXTURE = ShadowLoom.loc("textures/block/shadow_container_side.png");

    public AbyssalShadowTrollRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new GeoModel<AbyssalShadowTroll>() {
            @Override
            public ResourceLocation getModelResource(AbyssalShadowTroll animatable) { return MODEL; }

            @Override
            public ResourceLocation getTextureResource(AbyssalShadowTroll animatable) { return TEXTURE; }

            @Override
            public ResourceLocation getAnimationResource(AbyssalShadowTroll animatable) { return ANIM; }
        });
        this.shadowRadius = 3.0f;
    }

    @Override
    public void render(AbyssalShadowTroll entity, float entityYaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource buffer, int packedLight) {
        // 二阶段渲染红色叠加
        if (entity.isPhaseTwo() && entity.hurtTime > 0) {
            poseStack.pushPose();
            poseStack.popPose();
        }
        poseStack.pushPose();
        poseStack.scale(8.0f, 8.0f, 8.0f);
        super.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
        poseStack.popPose();

        // 黯魂射线视觉效果
        if (entity.isBeamActive()) {
            renderGloomBeam(entity, partialTick, poseStack);
        }
    }

    @Override
    public RenderType getRenderType(AbyssalShadowTroll animatable, ResourceLocation texture,
                                     @Nullable MultiBufferSource buffer, float partialTick) {
        return RenderType.entityTranslucent(texture);
    }

    /** 渲染黯魂射线 */
    private void renderGloomBeam(AbyssalShadowTroll entity, float partialTick, PoseStack poseStack) {
        Vec3 dir = entity.getBeamDirection();
        double len = AbyssalShadowTroll.BEAM_LENGTH;
        var camera = net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera();
        Vec3 camPos = camera.getPosition();

        poseStack.pushPose();
        double x = entity.getX() - camPos.x;
        double y = entity.getY() + 5.0 - camPos.y;
        double z = entity.getZ() - camPos.z;
        poseStack.translate(x, y, z);

        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder builder = tesselator.getBuilder();
        builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR_TEX);

        Matrix4f mat = poseStack.last().pose();
        float thickness = 1.2f;
        int segments = 8;
        int r = 100, g = 40, b = 200, a = 180;

        for (int i = 0; i < segments; i++) {
            float t0 = (float) i / segments * (float) len;
            float t1 = (float) (i + 1) / segments * (float) len;
            float alpha0 = a * (1.0f - (float) i / segments);
            float alpha1 = a * (1.0f - (float) (i + 1) / segments);

            builder.vertex(mat, (float)(dir.x * t0 - thickness), (float)(dir.y * t0), (float)(dir.z * t0 - thickness))
                    .color(r, g, b, (int)alpha0).uv(0, 0).endVertex();
            builder.vertex(mat, (float)(dir.x * t0 + thickness), (float)(dir.y * t0), (float)(dir.z * t0 + thickness))
                    .color(r, g, b, (int)alpha0).uv(1, 0).endVertex();
            builder.vertex(mat, (float)(dir.x * t1 + thickness), (float)(dir.y * t1), (float)(dir.z * t1 + thickness))
                    .color(r, g, b, (int)alpha1).uv(1, 1).endVertex();
            builder.vertex(mat, (float)(dir.x * t1 - thickness), (float)(dir.y * t1), (float)(dir.z * t1 - thickness))
                    .color(r, g, b, (int)alpha1).uv(0, 1).endVertex();
        }

        RenderSystem.setShader(GameRenderer::getPositionColorTexShader);
        RenderSystem.setShaderTexture(0, BEAM_TEXTURE);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(false);
        tesselator.end();
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();

        poseStack.popPose();
    }
}
