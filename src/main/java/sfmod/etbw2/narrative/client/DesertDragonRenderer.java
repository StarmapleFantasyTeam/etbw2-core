package sfmod.etbw2.narrative.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.entity.DesertDragonEntity;

/**
 * 沙漠巨龙渲染器（plot2cg 叙事专用）。
 *
 * <ul>
 *   <li>模型面朝 +Z、原点在脚底；按实体躯干朝向（{@code yBodyRot} 插值）旋转；</li>
 *   <li>整体缩放 1.55——16 格级骨架放大到 ~25 格体量，低空盘旋段可清晰入画
 *       （v1.8.2：原 0.55 过小，画面里几乎看不到龙）；</li>
 *   <li>本体为<b>沙漠浅黄 / 沙金</b>鳞甲（代表沙漠，不使用暗影紫系）；</li>
 *   <li>暗影侵蚀度（{@code DATA_SHADOW}）以「沙褐压暗」着色表现鳞甲被诅咒浸染，
 *       压暗后偏焦褐而非紫黑（v1.8.2：与沙漠配色统一）；</li>
 *   <li>不渲染名牌 / 不投影（叙事布景，避免穿帮）。</li>
 * </ul>
 */
@OnlyIn(Dist.CLIENT)
public class DesertDragonRenderer extends EntityRenderer<DesertDragonEntity> {

    private static final ResourceLocation TEXTURE = new ResourceLocation(
            Etbw2Narrative.MOD_ID, "textures/entity/desert_dragon.png");

    /** 模型整体缩放（骨架 ~16 格 → 视觉 ~25 格；v1.8.2 由 0.55 放大）。 */
    private static final float SCALE = 1.55F;

    private final DesertDragonModel<DesertDragonEntity> model;

    public DesertDragonRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.model = new DesertDragonModel<>(context.bakeLayer(DesertDragonModel.LAYER));
        this.shadowRadius = 0.0F;
    }

    @Override
    public void render(DesertDragonEntity entity, float entityYaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource buffers, int packedLight) {
        // v2.2.8：遵守 invisible 标志——编舞前（节点 [3] 19.71s 前）巨龙不可见；
        // 旧实现无条件绘制模型，导致舞台一建好龙就"裸奔"在画面里。
        if (entity.isInvisible()) {
            return;
        }
        poseStack.pushPose();
        float bodyYaw = Mth.rotLerp(partialTick, entity.yBodyRotO, entity.yBodyRot);
        poseStack.mulPose(Axis.YP.rotationDegrees(-bodyYaw));
        poseStack.scale(SCALE, SCALE, SCALE);

        this.model.setupAnim(entity, 0.0F, 0.0F, entity.tickCount + partialTick, 0.0F, 0.0F);

        // 暗影侵蚀：沙褐压暗（诅咒完成时转为焦褐，不回暗影紫系）
        float shadow = entity.getShadow();
        float r = 1.0F - 0.45F * shadow;
        float g = 1.0F - 0.58F * shadow;
        float b = 1.0F - 0.72F * shadow;

        VertexConsumer consumer = buffers.getBuffer(this.model.renderType(TEXTURE));
        this.model.renderToBuffer(poseStack, consumer, packedLight,
                OverlayTexture.NO_OVERLAY, r, g, b, 1.0F);
        poseStack.popPose();
    }

    @Override
    public ResourceLocation getTextureLocation(DesertDragonEntity entity) {
        return TEXTURE;
    }
}
