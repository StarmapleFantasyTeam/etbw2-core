package sfmod.etbw2.narrative.client.ic;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.mojang.math.Axis;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

import sfmod.etbw2.narrative.mixin.IcCameraAccessor;
import sfmod.etbw2.narrative.mixin.IcGameRendererAccessor;
import sfmod.etbw2.narrative.mixin.IcMinecraftAccessor;

import java.util.Locale;

/**
 * 2.8.9：跨维度独立视图「离屏 lane 渲染器」（移植自 ImmersiveCinematics 0.4.0 的
 * LaneRenderer + LaneCompositor 精简版，单 lane、全屏合成）。
 *
 * <p><b>渲染时序</b>（{@code IcLaneRendererMixin} 注入 {@code GameRenderer.renderLevel} TAIL）：
 * 主世界照常渲染完毕 → 本类把 {@link IcDimensionView} 的独立 ClientLevel 渲染到离屏
 * TextureTarget（临时把 {@code mc.level} / {@code levelRenderer} / {@code lightTexture} 换成
 * 视图对象，renderLevel 后<b>逐字段恢复</b>）→ 用 position_tex 全屏 blit 合成回主 RenderTarget。</p>
 *
 * <p><b>光影兼容关键</b>：渲染前后用 {@link IcIrisState} 保存/恢复 Iris 内部 pipeline、
 * gbuffer 矩阵、fog、阴影/HUD/系统时钟等字段（IC 同款），主画面光影不被污染。
 * 每步都做 FBO 完整性与 GL 错误检查，任何异常 → 本帧跳过 lane（露出主画面），
 * 连续失败触发 {@link #onFatalFailure()} 回退到注入式路径。</p>
 *
 * <p><b>为何全屏 blit 不用专用 shader</b>：plot1/plot3 跨维度段是「整屏切到另一维度」，
 * 无多 lane 异形掩码需求，原版 {@code position_tex} 足够；IC 的 ic_lane_blit 是为多机位
 * 圆/圆角矩形掩码准备的，此处不需引入额外 shader 资源。</p>
 */
public final class IcLaneRenderer {
    private static final Logger LOGGER = LoggerFactory.getLogger("etbw2_narrative");
    public static final IcLaneRenderer INSTANCE = new IcLaneRenderer();

    private static final int FRAMEBUFFER_COMPLETE = 36053;
    private static final int MAX_GL_ERRORS = 16;
    private static final int FAILURE_LIMIT = 3;

    /** 当前激活的独立视图（null = 不渲染 lane）。 */
    private IcDimensionView view;
    /** 会话中心与运镜（由 ShadowWorldManager 灌入，复用其 cameraPose 数学）。 */
    private Vec3 center;
    private double[] lanePose;
    /** 离屏缓冲（按主 RT 尺寸复用）。 */
    private TextureTarget target;
    /** 连续失败计数（触发回退注入式）。 */
    private int consecutiveFailures;
    /** 本帧标识：正在渲染 lane（供其它 mixin 让位）。 */
    private boolean renderingLane;
    /** 失败降级回调（由 ShadowWorldManager 注册：切回注入式）。 */
    private Runnable fallbackHook;

    private IcLaneRenderer() {
    }

    /** 是否有激活的跨维度 lane。 */
    public boolean isActive() {
        return view != null && !view.isMain();
    }

    public static boolean isRenderingLane() {
        return INSTANCE.renderingLane;
    }

    /**
     * 2.8.12：当前 lane 相机世界坐标 {x, y, z}（非渲染期返回 null）。
     * 供 {@code IcLevelRendererMixin} 把 {@code LevelRenderer.setupRender} 里
     * 以「主世界玩家」为基准的区块网格重定位中心改到跨维度相机处——这正是
     * ImmersiveCinematics 让离屏相机看到地形的关键（否则 viewArea 重定位到
     * 几千米外的玩家位置，独立视图只剩天空 + 实体）。
     */
    public static double[] currentLaneCameraPos() {
        if (!INSTANCE.renderingLane || INSTANCE.lanePose == null || INSTANCE.lanePose.length < 3) {
            return null;
        }
        return INSTANCE.lanePose;
    }

    public void setFallbackHook(Runnable hook) {
        this.fallbackHook = hook;
    }

    /**
     * 开启一次跨维度 lane 会话。由 ShadowWorldManager.begin 在 IC 判定为 true 时调用。
     *
     * @param view   已创建的独立视图；null 表示创建失败（调用方应维持主世界）
     * @param center 场景中心
     */
    public void begin(IcDimensionView view, Vec3 center) {
        end();
        this.view = view;
        this.center = center;
        this.consecutiveFailures = 0;
        if (view != null) {
            LOGGER.info("[ic-lane] 会话开始 dim={} 采用独立视图离屏渲染（实验路径）", view.dimId());
        }
    }

    /** 更新每帧运镜位姿（ShadowWorldManager.cameraPose() 结果：{x,y,z,yaw,pitch}）。 */
    public void setLanePose(double[] pose) {
        this.lanePose = pose;
    }

    /** 独立视图实体 tick（由 ShadowWorldManager.onClientTick 驱动）。 */
    public void tickEntities() {
        if (view != null) {
            view.tickEntities();
        }
    }

    /** 区块字节喂入独立视图（ShadowWorldManager.onShadowChunk 分流）。 */
    public void feedChunk(int x, int z, byte[] raw) {
        if (view != null) {
            view.feedChunk(x, z, raw);
        }
    }

    /** 演示实体注入/回收独立视图（ShadowWorldManager.onShadowEntity 分流）。 */
    public void feedEntity(int entityId, String entityType, double x, double y, double z,
                           float yaw, boolean remove) {
        if (view != null) {
            view.onShadowEntity(entityId, entityType, x, y, z, yaw, remove);
        }
    }

    /** 会话结束：释放离屏缓冲与视图，清零状态。 */
    public void end() {
        renderingLane = false;
        view = null;
        center = null;
        lanePose = null;
        consecutiveFailures = 0;
        releaseTarget();
    }

    /** 窗口尺寸变化：同步调整独立视图与离屏缓冲。 */
    public void resize(int width, int height) {
        if (view != null) {
            view.resize(width, height);
        }
        if (target != null && (target.width != width || target.height != height)) {
            releaseTarget();
        }
    }

    private void releaseTarget() {
        if (target != null) {
            try {
                target.destroyBuffers();
            } catch (Throwable ignored) {
            }
            target = null;
        }
    }

    /**
     * 渲染入口（GameRenderer.renderLevel TAIL）：离屏渲染 + 合成回主画面。
     * 任何异常都只跳过本帧，绝不把异常抛进渲染循环（2.6.6 老坑教训）。
     */
    public void render(Minecraft mc, float partialTick, long nanoTime) {
        if (!isActive() || mc.level == null || mc.player == null || lanePose == null) {
            return;
        }
        RenderTarget main = mc.getMainRenderTarget();
        if (main == null || main.width <= 0 || main.height <= 0) {
            return;
        }
        // 保存全部将被临时改写的状态
        ClientLevel prevLevel = mc.level;
        LevelRenderer prevRenderer = mc.levelRenderer;
        LightTexture prevLightTexture = mc.gameRenderer.lightTexture();
        Matrix4f prevProjection = RenderSystem.getProjectionMatrix();
        VertexSorting prevSorting = RenderSystem.getVertexSorting();
        Matrix3f prevInvViewRotation = RenderSystem.getInverseViewRotationMatrix();
        boolean rendered = false;
        IcIrisState iris = null;
        try {
            RenderTarget fbo = offscreenTarget(main.width, main.height, main);
            drainGlErrors();
            // 切到离屏 FBO
            ((IcMinecraftAccessor) mc).ic$setMainRenderTarget(fbo);
            RenderTarget previousMain = main;
            setupLaneCamera(mc, fbo);

            // 光影状态：捕获 + 绑定目标视图 pipeline
            try {
                iris = IcIrisState.capture(view.renderer(), mc);
                if (iris != null) {
                    Object bound = IcShaderCompat.invoke(IcShaderCompat.manager(), "getPipelineNullable");
                    iris.bindPipeline(bound);
                }
            } catch (Throwable ignored) {
                iris = null;
            }

            // 临时替换 mc 的 level / levelRenderer / lightTexture
            boolean swapped = false;
            try {
                mc.level = view.level();
                ((IcMinecraftAccessor) mc).ic$setLevelRenderer(view.renderer());
                mc.getBlockEntityRenderDispatcher().setLevel(view.level());
                mc.getEntityRenderDispatcher().setLevel(view.level());
                view.lightTexture().tick();
                view.lightTexture().updateLightTexture(partialTick);
                ((IcGameRendererAccessor) mc.gameRenderer).ic$setLightTexture(view.lightTexture());
                swapped = true;

                // 检查 FBO 完整性（Iris 可能在切换时改深度附件）
                int status = framebufferStatus(fbo);
                if (status != FRAMEBUFFER_COMPLETE) {
                    noteFailure("lane FBO 不完整 status=0x" + Integer.toHexString(status));
                    return;
                }

                renderingLane = true;
                Camera laneCamera = mc.gameRenderer.getMainCamera();
                PoseStack poseStack = new PoseStack();
                poseStack.mulPose(Axis.XP.rotationDegrees(laneCamera.getXRot()));
                poseStack.mulPose(Axis.YP.rotationDegrees(laneCamera.getYRot() + 180.0F));
                RenderSystem.setInverseViewRotationMatrix(new Matrix3f(poseStack.last().pose()).invert());

                double fov = ((IcGameRendererAccessor) mc.gameRenderer).ic$getFov(laneCamera, partialTick, true);
                Matrix4f projection = ((IcGameRendererAccessor) mc.gameRenderer).ic$getProjectionMatrix(fov);
                RenderSystem.setProjectionMatrix(projection, VertexSorting.DISTANCE_TO_ORIGIN);

                Vec3 camPos = laneCamera.getPosition();
                view.renderer().prepareCullFrustum(poseStack, camPos, projection);
                view.renderer().renderLevel(poseStack, partialTick, nanoTime, false,
                        laneCamera, mc.gameRenderer, view.lightTexture(), projection);

                GlErrors errors = drainGlErrors();
                int postStatus = framebufferStatus(fbo);
                if (errors.count > 0 || postStatus != FRAMEBUFFER_COMPLETE) {
                    noteFailure("lane 渲染 GL 错误 " + errors.describe()
                            + " / postStatus=0x" + Integer.toHexString(postStatus));
                    return;
                }
                rendered = true;
            } finally {
                renderingLane = false;
                if (swapped) {
                    ((IcGameRendererAccessor) mc.gameRenderer).ic$setLightTexture(prevLightTexture);
                    mc.level = prevLevel;
                    ((IcMinecraftAccessor) mc).ic$setLevelRenderer(prevRenderer);
                    mc.getBlockEntityRenderDispatcher().setLevel(prevLevel);
                    mc.getEntityRenderDispatcher().setLevel(prevLevel);
                }
            }

            // 合成回主画面
            ((IcMinecraftAccessor) mc).ic$setMainRenderTarget(previousMain);
            if (rendered) {
                compose(fbo, previousMain, partialTick);
            }
            resetFailures();
        } catch (Throwable t) {
            noteFailure("lane 渲染异常：" + t.toString());
            LOGGER.error("[ic-lane] 渲染异常（本帧跳过，保留主画面）", t);
        } finally {
            // 无条件恢复：无论哪一步失败，主画面状态必须还原
            try {
                ((IcMinecraftAccessor) mc).ic$setMainRenderTarget(main);
                mc.level = prevLevel;
                ((IcMinecraftAccessor) mc).ic$setLevelRenderer(prevRenderer);
                mc.getBlockEntityRenderDispatcher().setLevel(prevLevel);
                mc.getEntityRenderDispatcher().setLevel(prevLevel);
                ((IcGameRendererAccessor) mc.gameRenderer).ic$setLightTexture(prevLightTexture);
                RenderSystem.setProjectionMatrix(prevProjection, prevSorting);
                RenderSystem.setInverseViewRotationMatrix(prevInvViewRotation);
                main.bindWrite(false);
                RenderSystem.viewport(0, 0, main.width, main.height);
                if (iris != null) {
                    iris.restore(rendered);
                }
            } catch (Throwable restoreError) {
                LOGGER.error("[ic-lane] 状态恢复异常（可能需重启客户端）", restoreError);
            }
        }
    }

    /** 把主相机摆到运镜位姿：IC 离屏渲染期临时改写，渲染后由 CameraMixin 下一帧复原。 */
    private void setupLaneCamera(Minecraft mc, RenderTarget fbo) {
        Camera camera = mc.gameRenderer.getMainCamera();
        if (camera == null || lanePose == null) {
            return;
        }
        // lane 相机朝离屏视图取景，先以独立视图为 BlockGetter 走原版 setup，
        // 再直接用 invoker 覆盖为运镜位姿（同源 ShadowWorldManager.cameraPose，运镜数学不变）。
        try {
            camera.setup(view.level() != null ? view.level() : mc.level, mc.player,
                    !mc.options.bobView().get(), false, 0.0F);
        } catch (Throwable ignored) {
        }
        ((IcCameraAccessor) camera).ic$setPosition(lanePose[0], lanePose[1], lanePose[2]);
        ((IcCameraAccessor) camera).ic$setRotation((float) lanePose[3], (float) lanePose[4]);
    }

    /** position_tex 全屏 blit：把离屏 FBO 直接画回主 RenderTarget（不透明覆盖）。 */
    private void compose(RenderTarget texture, RenderTarget main, float partialTick) {
        if (texture.getColorTextureId() <= 0) {
            return;
        }
        int screenW = main.width;
        int screenH = main.height;
        Matrix4f prevProjection = RenderSystem.getProjectionMatrix();
        VertexSorting prevSorting = RenderSystem.getVertexSorting();
        float[] prevColor = RenderSystem.getShaderColor().clone();
        int prevTexture = RenderSystem.getShaderTexture(0);
        main.bindWrite(true);
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        try {
            RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(0.0F, screenW, screenH, 0.0F, 1000.0F, 3000.0F),
                    VertexSorting.DISTANCE_TO_ORIGIN);
            PoseStack modelView = RenderSystem.getModelViewStack();
            modelView.pushPose();
            try {
                modelView.setIdentity();
                modelView.translate(0.0F, 0.0F, -2000.0F);
                RenderSystem.applyModelViewMatrix();
                RenderSystem.setShader(GameRenderer::getPositionTexShader);
                RenderSystem.setShaderTexture(0, texture.getColorTextureId());
                RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
                BufferBuilder builder = new BufferBuilder(256);
                builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
                builder.vertex(0.0D, screenH, 0.0D).uv(0.0F, 0.0F).endVertex();
                builder.vertex(screenW, screenH, 0.0D).uv(1.0F, 0.0F).endVertex();
                builder.vertex(screenW, 0.0D, 0.0D).uv(1.0F, 1.0F).endVertex();
                builder.vertex(0.0D, 0.0D, 0.0D).uv(0.0F, 1.0F).endVertex();
                BufferUploader.drawWithShader(builder.end());
            } finally {
                modelView.popPose();
                RenderSystem.applyModelViewMatrix();
            }
        } catch (Throwable t) {
            noteFailure("lane 合成异常：" + t.toString());
        } finally {
            RenderSystem.setShaderColor(prevColor[0], prevColor[1], prevColor[2], prevColor[3]);
            RenderSystem.setShaderTexture(0, prevTexture);
            RenderSystem.setProjectionMatrix(prevProjection, prevSorting);
            RenderSystem.disableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
        }
    }

    private TextureTarget offscreenTarget(int width, int height, RenderTarget main) {
        if (target == null) {
            target = new TextureTarget(width, height, true, Minecraft.ON_OSX);
            target.setClearColor(0.0F, 0.0F, 0.0F, 1.0F);
            target.clear(false);
        } else if (target.width != width || target.height != height) {
            target.resize(width, height, false);
            target.setClearColor(0.0F, 0.0F, 0.0F, 1.0F);
            target.clear(false);
        }
        return target;
    }

    private static int framebufferStatus(RenderTarget buffer) {
        if (buffer == null || buffer.frameBufferId <= 0) {
            return 0;
        }
        int prev = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        try {
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, buffer.frameBufferId);
            return GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
        } finally {
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, prev);
        }
    }

    private static GlErrors drainGlErrors() {
        int first = 0;
        int count = 0;
        for (int i = 0; i < MAX_GL_ERRORS; ++i) {
            int error = GL11.glGetError();
            if (error == 0) {
                break;
            }
            if (count == 0) {
                first = error;
            }
            count++;
        }
        return new GlErrors(first, count);
    }

    private void noteFailure(String what) {
        if (++consecutiveFailures >= FAILURE_LIMIT && view != null) {
            String dim = view.dimId();
            end();
            LOGGER.warn("[ic-lane] 连续 {} 次失败（{}）→ 自动回退注入式路径 dim={}",
                    FAILURE_LIMIT, what, dim);
            if (fallbackHook != null) {
                try {
                    fallbackHook.run();
                } catch (Throwable ignored) {
                }
            }
        } else {
            LOGGER.warn("[ic-lane] 本帧跳过（{}/{}）：{}", consecutiveFailures, FAILURE_LIMIT, what);
        }
    }

    private void resetFailures() {
        consecutiveFailures = 0;
    }

    private static final class GlErrors {
        final int first;
        final int count;

        GlErrors(int first, int count) {
            this.first = first;
            this.count = count;
        }

        String describe() {
            return count == 0 ? "无" : String.format(Locale.ROOT, "%d 条首个=0x%04X", count, first);
        }
    }
}
