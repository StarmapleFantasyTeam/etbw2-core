package sfmod.etbw2_core.client.renderer;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BeaconRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.config.EffectQuality;
import sfmod.etbw2_core.config.ModConfigs;
import sfmod.etbw2_core.config.VisualConfigBridge;
import sfmod.etbw2_core.entity.AbyssalShadowTroll;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

/**
 * 渊影·黯蚀巨魔 实体渲染器
 *
 * <p>黯魂射线视觉按演出 / BOSS 特效档位分流（档位源见 {@link VisualConfigBridge}）：</p>
 * <ul>
 *   <li>低配（low）：保留原紫色渐隐四边形带（legacy，现状不动）；</li>
 *   <li>中配（medium）：原版信标式旋转立方体纹理动态光束（BeaconRenderer），
 *       透明度 / 宽度倍率均由 boss_vfx 配置读取；</li>
 *   <li>高配（ultra）：中配基础上叠加紫粒子装饰 + 释放/收缩 0.25s 宽度/透明度缩放动画。</li>
 * </ul>
 */
public class AbyssalShadowTrollRenderer extends GeoEntityRenderer<AbyssalShadowTroll> {

    private static final ResourceLocation TEXTURE = ShadowLoom.loc("textures/entity/shadow_troll_boss.png");
    private static final ResourceLocation MODEL = ShadowLoom.loc("geo/shadow_troll_boss.geo.json");
    private static final ResourceLocation ANIM = ShadowLoom.loc("animations/shadow_troll_boss.animation.json");
    private static final ResourceLocation BEAM_TEXTURE = ShadowLoom.loc("textures/block/shadow_container_side.png");
    /** 高配紫粒子装饰用的软光点贴图（复用现有 shadow_beam 渐变，避免新增资源）。 */
    private static final ResourceLocation PARTICLE_TEXTURE = ShadowLoom.loc("textures/entity/shadow_beam.png");

    /** 高配释放/收缩动画状态机（渲染器本地，不依赖服务端协议）。 */
    private long beamAnimStartTick = -1L;
    private boolean prevBeamActive = false;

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

        // 黯魂射线视觉效果：按档位分流
        if (entity.isBeamActive()) {
            EffectQuality q = VisualConfigBridge.level();
            if (q == EffectQuality.LOW) {
                renderGloomBeamLegacy(entity, partialTick, poseStack);
            } else {
                // 2.2.13 光敏模式：光束本身是持续光效（稳态），仍按档位渲染；
                // 但 ULTRA 的高频边缘粒子爆发属闪光类，光敏下强制关闭。
                boolean ultra = q == EffectQuality.ULTRA && !VisualConfigBridge.photosensitive();
                renderBeaconStyle(entity, partialTick, poseStack, buffer, ultra);
            }
            prevBeamActive = true;
        } else if (prevBeamActive) {
            prevBeamActive = false;
            beamAnimStartTick = -1L;
        }
    }

    @Override
    public RenderType getRenderType(AbyssalShadowTroll animatable, ResourceLocation texture,
                                     @Nullable MultiBufferSource buffer, float partialTick) {
        return RenderType.entityTranslucent(texture);
    }

    // ==================== 低配：现状粒子色带（保留原样） ====================
    /** 渲染黯魂射线（legacy 紫色渐隐四边形带） */
    private void renderGloomBeamLegacy(AbyssalShadowTroll entity, float partialTick, PoseStack poseStack) {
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

    // ==================== 中/高配：原版信标式旋转立方体纹理动态光束 ====================
    /**
     * 用原版 {@link BeaconRenderer#renderBeaconBeam} 渲染水平光束：
     * 先把 poseStack 旋转，使 +Y（信标光束方向）对齐 BOSS 的水平朝向 dir。
     * 半径由 boss_vfx.beam_width_scale 控制（默认 0.86 = 比原版细约 14%）。
     */
    private void renderBeaconStyle(AbyssalShadowTroll entity, float partialTick, PoseStack poseStack,
                                   MultiBufferSource buffer, boolean ultra) {
        Vec3 dir = entity.getBeamDirection();
        int heightBlocks = Mth.clamp((int) Math.round(AbyssalShadowTroll.BEAM_LENGTH), 1, 256);

        double alphaD = ModConfigs.BOSS_VFX_BEAM_ALPHA.get();
        double widthD = ModConfigs.BOSS_VFX_BEAM_WIDTH_SCALE.get();
        float alpha = Mth.clamp((float) alphaD, 0.0F, 1.0F);
        float widthScale = Math.max(0.1F, (float) widthD);
        int radius = Math.max(1, Math.round((int) Math.round(20 * widthScale))); // 原版半径 20 → 缩放

        // 高配释放/收缩动画：宽度倍率与透明度各按 animSeconds 渐变（渐入 + 渐出）
        float animWidth = 1.0F, animAlpha = 1.0F;
        if (ultra) {
            double animD = ModConfigs.BOSS_VFX_BEAM_ANIM_SECONDS.get();
            float animSeconds = Mth.clamp((float) animD, 0.0F, 2.0F);
            if (animSeconds > 0.0F) {
                long now = entity.level().getGameTime();
                if (beamAnimStartTick < 0) beamAnimStartTick = now;
                float elapsedTicks = (now - beamAnimStartTick) + partialTick;
                float grow = Mth.clamp(elapsedTicks / (animSeconds * 20.0F), 0.0F, 1.0F); // 释放渐入
                // 收缩渐出：末 animSeconds 内按剩余时间渐弱；总时长由服务端同步，未知(0)时只做渐入
                float shrink = 1.0F;
                int totalTicks = entity.getBeamDurationTicks();
                if (totalTicks > 0) {
                    float remainTicks = totalTicks - elapsedTicks;
                    shrink = Mth.clamp(remainTicks / (animSeconds * 20.0F), 0.0F, 1.0F);
                }
                animWidth = Math.min(grow, shrink);
                animAlpha = Math.min(grow, shrink);
            }
        }

        int rC = 156, gC = 60, bC = 255; // 紫色光柱
        float[] colors = { rC / 255.0F, gC / 255.0F, bC / 255.0F };
        float beamAlphaOuter = Mth.clamp(alpha * 0.35F * animAlpha, 0.0F, 1.0F);
        float beamAlphaInner = Mth.clamp(alpha * animAlpha, 0.0F, 1.0F);
        int finalRadius = Math.max(1, Math.round(radius * animWidth));

        poseStack.pushPose();
        // 原点移到光束起点（BOSS 上方 5 格），相对相机
        Vec3 camPos = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        poseStack.translate(entity.getX() - camPos.x,
                entity.getY() + 5.0 - camPos.y,
                entity.getZ() - camPos.z);
        // 旋转 +Y → dir
        Quaternionf rot = new Quaternionf().rotateTo(new Vector3f(0.0F, 1.0F, 0.0F),
                new Vector3f((float) dir.x, (float) dir.y, (float) dir.z).normalize());
        poseStack.mulPose(rot);

        long gameTime = entity.level().getGameTime();
        // 复用原版信标贴图（旋转立方体纹理）；renderBeaconBeam 内部做旋转与滚动动画
        BeaconRenderer.renderBeaconBeam(poseStack, buffer, BeaconRenderer.BEAM_LOCATION,
                partialTick, 0.0F, gameTime, heightBlocks, finalRadius,
                colors, beamAlphaOuter, beamAlphaInner);

        poseStack.popPose(); // 先撤销旋转，粒子在未旋转的相机相对空间绘制

        // 高配：紫粒子装饰（poseStack 已恢复到未旋转、未平移状态）
        if (ultra && ModConfigs.BOSS_VFX_BEAM_EDGE_PARTICLES.get()) {
            renderBeamParticles(entity, dir, heightBlocks, beamAlphaInner, poseStack);
        }
    }

    /** 高配：沿光束周围绘制少量紫色发光点（相机朝向 billboard quad，复用 shadow_beam 贴图）。 */
    private void renderBeamParticles(AbyssalShadowTroll entity, Vec3 dir, int heightBlocks,
                                     float alpha, PoseStack poseStack) {
        Vec3 camPos = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder builder = tesselator.getBuilder();
        builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR_TEX);
        Matrix4f mat = poseStack.last().pose();

        // 构造垂直于 dir 的两个基向量（粒子环绕光束）
        Vec3 up = new Vec3(0, 1, 0);
        Vec3 side = dir.cross(up);
        if (side.lengthSqr() < 1e-4) side = new Vec3(1, 0, 0);
        side = side.normalize();
        Vec3 up2 = side.cross(dir).normalize();

        long seed = entity.tickCount;
        int count = 12;
        for (int i = 0; i < count; i++) {
            float t = ((i * 37L + seed) % 100L) / 100.0F;
            double d = t * heightBlocks;
            double ang = ((i * 137.5 + seed * 3.0) % 360.0) * Mth.DEG_TO_RAD;
            double ring = 0.6 + (i % 3) * 0.18;
            double ox = side.x * Math.cos(ang) * ring + up2.x * Math.sin(ang) * ring;
            double oy = side.y * Math.cos(ang) * ring + up2.y * Math.sin(ang) * ring;
            double oz = side.z * Math.cos(ang) * ring + up2.z * Math.sin(ang) * ring;
            // 世界坐标 → 相机相对
            float wx = (float)(entity.getX() + dir.x * d + ox - camPos.x);
            float wy = (float)(entity.getY() + 5.0 + dir.y * d + oy - camPos.y);
            float wz = (float)(entity.getZ() + dir.z * d + oz - camPos.z);
            float s = 0.12F;
            int a = (int) Mth.clamp(alpha * 180.0F, 0.0F, 255.0F);
            builder.vertex(mat, wx - s, wy - s, wz).color(180, 90, 255, a).uv(0, 0).endVertex();
            builder.vertex(mat, wx + s, wy - s, wz).color(180, 90, 255, a).uv(1, 0).endVertex();
            builder.vertex(mat, wx + s, wy + s, wz).color(180, 90, 255, a).uv(1, 1).endVertex();
            builder.vertex(mat, wx - s, wy + s, wz).color(180, 90, 255, a).uv(0, 1).endVertex();
        }
        RenderSystem.setShader(GameRenderer::getPositionColorTexShader);
        RenderSystem.setShaderTexture(0, PARTICLE_TEXTURE);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(false);
        tesselator.end();
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
    }
}
