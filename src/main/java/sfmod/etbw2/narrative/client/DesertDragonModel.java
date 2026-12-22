package sfmod.etbw2.narrative.client;

import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.entity.DesertDragonEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * 沙漠巨龙模型（plot2cg 叙事专用，注册名 {@code etbw2_narrative:desert_dragon}）。
 *
 * <p><b>骨架</b>（全部保留沙漠风飞龙结构）：躯干 / 颈 / 头（含鼻吻与双角）/ 尾三段 /
 * 双翼各三段（内翼-中翼-外翼）/ 四腿各三段（上腿-下腿-爪）。模型面朝 +Z，
 * 原点位于巨龙<b>脚底</b>（与实体位置契约一致）。</p>
 *
 * <p><b>动画</b>（{@link #setupAnim} 读取实体的三个同步参数驱动）：</p>
 * <ul>
 *   <li>盘旋（pose=0, wingFold&lt;1）：躯体轻浮、双翼扇动、尾摆、四腿后收；</li>
 *   <li>收翼（wingFold 0→1）：双翼自展开态平滑收拢贴背（初变期仍有翼）；</li>
 *   <li>沉睡（pose 0→1）：躯体下沉、颈垂、尾卷、四肢折叠——蜷伏于沙面。</li>
 * </ul>
 *
 * <p>纹理 64×32：{@code assets/etbw2_narrative/textures/entity/desert_dragon.png}
 * （沙漠浅黄 / 沙金鳞甲 + 浅金翼缘高光，代表沙漠；v1.8.2 起不使用暗影紫系）。</p>
 */
@OnlyIn(Dist.CLIENT)
public class DesertDragonModel<T extends Entity> extends EntityModel<T> {

    /** 模型层注册名。 */
    public static final ModelLayerLocation LAYER = new ModelLayerLocation(
            new ResourceLocation(Etbw2Narrative.MOD_ID, "desert_dragon"), "main");

    private final ModelPart body;
    private final ModelPart neck;
    private final ModelPart head;
    private final ModelPart tail1;
    private final ModelPart tail2;
    private final ModelPart tail3;
    private final ModelPart wingL;
    private final ModelPart wingLmid;
    private final ModelPart wingLouter;
    private final ModelPart wingR;
    private final ModelPart wingRmid;
    private final ModelPart wingRouter;
    private final ModelPart legFL;
    private final ModelPart legFR;
    private final ModelPart legBL;
    private final ModelPart legBR;

    public DesertDragonModel(ModelPart root) {
        this.body = root.getChild("body");
        this.neck = this.body.getChild("neck");
        this.head = this.neck.getChild("head");
        this.tail1 = this.body.getChild("tail1");
        this.tail2 = this.tail1.getChild("tail2");
        this.tail3 = this.tail2.getChild("tail3");
        this.wingL = this.body.getChild("wingL");
        this.wingLmid = this.wingL.getChild("wingLmid");
        this.wingLouter = this.wingLmid.getChild("wingLouter");
        this.wingR = this.body.getChild("wingR");
        this.wingRmid = this.wingR.getChild("wingRmid");
        this.wingRouter = this.wingRmid.getChild("wingRouter");
        this.legFL = this.body.getChild("legFL");
        this.legFR = this.body.getChild("legFR");
        this.legBL = this.body.getChild("legBL");
        this.legBR = this.body.getChild("legBR");
    }

    /** 构建模型层定义（纹理 64×32）。 */
    public static LayerDefinition createBodyLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();

        // ---- 躯干（原点即巨龙脚底平面，躯干悬浮于 y 1.3~3.5）----
        PartDefinition body = root.addOrReplaceChild("body",
                CubeListBuilder.create().texOffs(0, 0)
                        .addBox(-1.3F, -1.1F, -2.6F, 2.6F, 2.2F, 5.2F),
                PartPose.offset(0.0F, 2.4F, 0.0F));

        // ---- 颈 + 头 ----
        PartDefinition neck = body.addOrReplaceChild("neck",
                CubeListBuilder.create().texOffs(0, 8)
                        .addBox(-0.7F, -0.7F, 0.0F, 1.4F, 1.4F, 2.6F),
                PartPose.offsetAndRotation(0.0F, 0.7F, 2.3F, -0.30F, 0.0F, 0.0F));
        PartDefinition head = neck.addOrReplaceChild("head",
                CubeListBuilder.create().texOffs(8, 8)
                        .addBox(-1.0F, -0.9F, -1.0F, 2.0F, 1.8F, 2.2F)
                        // 鼻吻（前伸）
                        .texOffs(17, 8).addBox(-0.6F, -0.55F, 1.1F, 1.2F, 0.9F, 1.1F)
                        // 双角
                        .texOffs(22, 8).addBox(0.35F, -1.5F, -0.2F, 0.45F, 1.0F, 0.45F)
                        .texOffs(22, 8).addBox(-0.8F, -1.5F, -0.2F, 0.45F, 1.0F, 0.45F),
                PartPose.offset(0.0F, 0.1F, 2.4F));

        // ---- 尾三段（渐细）----
        PartDefinition tail1 = body.addOrReplaceChild("tail1",
                CubeListBuilder.create().texOffs(0, 12)
                        .addBox(-0.9F, -0.8F, -2.2F, 1.8F, 1.6F, 2.2F),
                PartPose.offset(0.0F, 0.3F, -2.4F));
        PartDefinition tail2 = tail1.addOrReplaceChild("tail2",
                CubeListBuilder.create().texOffs(8, 12)
                        .addBox(-0.6F, -0.5F, -2.0F, 1.2F, 1.0F, 2.0F),
                PartPose.offset(0.0F, 0.0F, -2.0F));
        tail2.addOrReplaceChild("tail3",
                CubeListBuilder.create().texOffs(15, 12)
                        .addBox(-0.35F, -0.35F, -1.8F, 0.7F, 0.7F, 1.8F),
                PartPose.offset(0.0F, 0.0F, -1.8F));

        // ---- 左翼（内-中-外三段，沿 +X 展开）----
        PartDefinition wingL = body.addOrReplaceChild("wingL",
                CubeListBuilder.create().texOffs(0, 16)
                        .addBox(0.0F, -0.2F, -1.5F, 3.2F, 0.35F, 3.0F),
                PartPose.offsetAndRotation(1.1F, 0.8F, 0.6F, 0.0F, 0.0F, 0.55F));
        PartDefinition wingLmid = wingL.addOrReplaceChild("wingLmid",
                CubeListBuilder.create().texOffs(13, 16)
                        .addBox(0.0F, -0.18F, -1.2F, 2.6F, 0.3F, 2.4F),
                PartPose.offset(3.0F, 0.0F, 0.0F));
        wingLmid.addOrReplaceChild("wingLouter",
                CubeListBuilder.create().texOffs(23, 16)
                        .addBox(0.0F, -0.16F, -0.9F, 2.0F, 0.28F, 1.8F),
                PartPose.offset(2.4F, 0.0F, 0.0F));

        // ---- 右翼（内-中-外三段，沿 -X 展开）----
        PartDefinition wingR = body.addOrReplaceChild("wingR",
                CubeListBuilder.create().texOffs(0, 16)
                        .addBox(-3.2F, -0.2F, -1.5F, 3.2F, 0.35F, 3.0F),
                PartPose.offsetAndRotation(-1.1F, 0.8F, 0.6F, 0.0F, 0.0F, -0.55F));
        PartDefinition wingRmid = wingR.addOrReplaceChild("wingRmid",
                CubeListBuilder.create().texOffs(13, 16)
                        .addBox(-2.6F, -0.18F, -1.2F, 2.6F, 0.3F, 2.4F),
                PartPose.offset(-3.0F, 0.0F, 0.0F));
        wingRmid.addOrReplaceChild("wingRouter",
                CubeListBuilder.create().texOffs(23, 16)
                        .addBox(-2.0F, -0.16F, -0.9F, 2.0F, 0.28F, 1.8F),
                PartPose.offset(-2.4F, 0.0F, 0.0F));

        // ---- 四腿（上腿-下腿-爪；左右腿共用 UV）镜像摆位）----
        for (int side = 0; side < 2; side++) {
            float sx = side == 0 ? 0.85F : -0.85F;           // 右前 / 左前
            float bx = side == 0 ? 0.85F : -0.85F;
            String nameF = side == 0 ? "legFL" : "legFR";
            String nameB = side == 0 ? "legBL" : "legBR";
            PartDefinition legF = body.addOrReplaceChild(nameF,
                    CubeListBuilder.create().texOffs(0, 20)
                            .addBox(-0.35F, 0.0F, -0.35F, 0.7F, 0.75F, 0.7F),
                    PartPose.offset(sx, -0.9F, 1.7F));
            addLowerLeg(legF);
            PartDefinition legB = body.addOrReplaceChild(nameB,
                    CubeListBuilder.create().texOffs(0, 20)
                            .addBox(-0.35F, 0.0F, -0.35F, 0.7F, 0.75F, 0.7F),
                    PartPose.offset(bx, -0.9F, -1.9F));
            addLowerLeg(legB);
        }

        return LayerDefinition.create(mesh, 64, 32);
    }

    private static void addLowerLeg(PartDefinition upper) {
        PartDefinition lower = upper.addOrReplaceChild("lower",
                CubeListBuilder.create().texOffs(3, 20)
                        .addBox(-0.3F, 0.0F, -0.3F, 0.6F, 0.55F, 0.6F),
                PartPose.offset(0.0F, 0.7F, 0.0F));
        lower.addOrReplaceChild("foot",
                CubeListBuilder.create().texOffs(6, 20)
                        .addBox(-0.4F, 0.0F, -0.6F, 0.8F, 0.3F, 1.0F),
                PartPose.offset(0.0F, 0.5F, -0.1F));
    }

    @Override
    public void setupAnim(T entity, float limbSwing, float limbSwingAmount,
                          float ageInTicks, float netHeadYaw, float headPitch) {
        float wingFold = 0.0F;
        float pose = 0.0F;
        if (entity instanceof DesertDragonEntity dragon) {
            wingFold = dragon.getWingFold();
            pose = dragon.getBodyPose();
        }
        float inv = 1.0F - pose;   // 飞行权重
        float t = ageInTicks;

        // ---- 躯干：悬浮轻浮 / 沉睡下沉 ----
        body.setPos(0.0F, 2.4F + (float) Math.sin(t * 0.11F) * 0.16F * inv - pose * 0.55F, 0.0F);
        body.setRotation(pose * 0.05F, 0.0F, 0.0F);

        // ---- 双翼：扇动 + 收拢 ----
        float flap = (float) Math.sin(t * 0.17F) * 0.55F * inv;
        float segA = (float) Math.sin(t * 0.17F - 0.7F) * 0.35F * inv;
        float segB = (float) Math.sin(t * 0.17F - 1.3F) * 0.28F * inv;
        float lz = 0.55F + flap - wingFold * 0.45F;
        wingL.setRotation(0.0F, 0.0F, lz);
        wingR.setRotation(0.0F, 0.0F, -lz);
        float lmz = segA - wingFold * 0.10F;
        wingLmid.setRotation(0.0F, 0.0F, lmz);
        wingRmid.setRotation(0.0F, 0.0F, -lmz);
        float loz = segB - wingFold * 0.08F;
        wingLouter.setRotation(0.0F, 0.0F, loz);
        wingRouter.setRotation(0.0F, 0.0F, -loz);

        // ---- 颈 / 头：飞行平伸、沉睡垂落 ----
        float neckRot = -0.30F + pose * 1.40F + (float) Math.sin(t * 0.09F) * 0.05F * inv;
        neck.setRotation(neckRot, 0.0F, 0.0F);
        head.setRotation(pose * 0.30F, 0.0F, 0.0F);

        // ---- 尾：摆尾 + 沉睡微卷 ----
        float sway = (float) Math.sin(t * 0.08F) * 0.10F * inv;
        tail1.setRotation(pose * 0.20F, sway, 0.0F);
        tail2.setRotation(0.0F, sway * 0.8F, 0.0F);
        tail3.setRotation(0.0F, sway * 0.6F, 0.0F);

        // ---- 四腿：飞行后收 / 沉睡折叠 ----
        float tuck = -0.85F - pose * 0.55F;
        legFL.setRotation(tuck, 0.0F, 0.0F);
        legFR.setRotation(tuck, 0.0F, 0.0F);
        legBL.setRotation(tuck, 0.0F, 0.0F);
        legBR.setRotation(tuck, 0.0F, 0.0F);
    }

    /**
     * 整龙渲染（含暗影侵蚀着色）：颜色参数由渲染器按 {@code DATA_SHADOW} 计算
     * （沙褐压暗 / 焦褐），逐段下传至各翼段 / 尾段 / 四肢。
     */
    @Override
    public void renderToBuffer(com.mojang.blaze3d.vertex.PoseStack poseStack,
                               com.mojang.blaze3d.vertex.VertexConsumer consumer,
                               int packedLight, int packedOverlay,
                               float red, float green, float blue, float alpha) {
        this.body.render(poseStack, consumer, packedLight, packedOverlay, red, green, blue, alpha);
    }
}
