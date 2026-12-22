package sfmod.etbw2.narrative.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.joml.Matrix4f;

/**
 * 2.3.5：plot4 FP 幕布「GL 故障信号」全屏后处理 Pass（先驱者第一人称专属）。
 *
 * <p><b>渲染层次</b>：本 Pass 在 {@code RenderGuiEvent.Pre} 阶段执行——世界画面已就位、
 * 电影黑边 / 字幕 / 右下角跳过提示尚未绘制。因此：</p>
 * <ul>
 *   <li><b>被牵连</b>：画面内容（{@code contentDrawer} 画入的系统摄像头边框等）——
 *       元素先画、故障后做，故障把它们一起撕裂；</li>
 *   <li><b>不受影响</b>：21:9 电影黑边、剧情字幕文字、跳过提示——它们在 Pass 之后
 *       绘制，干净地盖在故障画面之上。</li>
 * </ul>
 *
 * <p><b>效果构成</b>（全部为对主帧纹理的<b>采样重绘</b>，颜色全部来自画面本身，
 * 无鲜艳着色 / 无闪屏，对光敏性癫痫患者友好）：</p>
 * <ul>
 *   <li>逐行扰动波：全屏按细条带做低频正弦 + hash 噪声水平错位（磁带磁头跟踪不良感）；</li>
 *   <li>马赛克错位：1~2 条随机横带做低采样块状重绘（块状失真）；</li>
 *   <li>撕裂线：随机 1~2 条水平细条错位复制（信号丢失感）；</li>
 *   <li>2.4.0 <b>轻微模糊</b>：故障阵内图像轻微柔化失焦（低分辨率降采样重绘），
 *       保留关键线索可辨，不糊死；</li>
 *   <li>2.4.0 <b>低透明花屏叠加层</b>：少量半透明噪点块叠加（底透明度），
 *       相位 8 相/秒（低于光敏危险频段），不引入鲜艳色。</li>
 * </ul>
 *
 * <p><b>2.4.5 VHS 磁带模式</b>（参考 ton618 {@code ton_vhs.fsh} 与 etbw4 全息扫描线，
 * 只借算法思路、不引入依赖）：先驱者演出主题即「信号崩坏 / POWER OFF / 系统摄像头」，
 * 故在原有收敛骨架上叠加四项磁带观感——</p>
 * <ul>
 *   <li>逐行扰动：低频双正弦 + 少量 hash 毛刺，替代原纯正弦条带（相邻行相关、不碎屏）；</li>
 *   <li>滚动头带：一条横带缓慢下滚（约 22s 一圈，借鉴 etbw4 的 0.25/0.5/1.0 分层渐变），
 *       带内强错位，模拟磁带跟踪不良的滚动条；</li>
 *   <li>磁头切换噪声：画面底部一条固定区域的密集细线错位；</li>
 *   <li>色度渗色：主帧横向轻微偏移、极低 alpha 半透明叠回，模拟磁带色度信号滞后。</li>
 * </ul>
 * <p>全部颜色采样自画面本身、无鲜艳着色；滚动/噪点相位压在 8~10 相/秒，光敏友好。</p>
 *
 * <p><b>2.4.0 光敏收敛</b>：全屏大块马赛克阈值由 0.85 提到 0.98（只有收尾满强度
 * 极限瞬间才触发，常规故障阵不再整屏糊死）；环境回放段强度在客户端时间轴侧封顶，
 * 保证污秽之地群系关键线索可见。</p>
 *
 * <p><b>实现口径照抄原版 {@code RenderTarget#_blitToScreen}</b>：ortho(0,W,H,0,1000,3000)
 * + modelView 平移 z=-2000 + POSITION_TEX_COLOR 顶点（屏幕底 ↔ v=0），uv 与屏幕像素
 * 线性对应；主帧 → 临时 target 单向拷贝后从临时 target 采样回主帧，避免自采样回路。</p>
 */
@OnlyIn(Dist.CLIENT)
public final class Plot4GlitchPass {

    private static final Minecraft MC = Minecraft.getInstance();
    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    /** 2.4.6 诊断：故障 Pass 静默异常的节流日志（每 2s 最多一条），用于确认手机端 GL 是否失败。 */
    private static long lastFailNanos = 0L;
    private static int failCount = 0;

    /** 主帧的一次性拷贝（尺寸跟随主帧；LINEAR 采样）。 */
    private static TextureTarget scratch;

    /** 2.4.0 轻微模糊用：低分辨率降采样 target（主帧的 1/8，LINEAR 放大产生柔化）。 */
    private static TextureTarget blurTarget;

    private Plot4GlitchPass() {
    }

    /**
     * 故障帧入口。
     *
     * @param strength       故障强度 0~1（阵内包络值）；≤0.02 时只绘制画面内元素、不做故障
     * @param t              演出时间轴秒（驱动伪随机相与波形相位，确定性）
     * @param contentDrawer  画面内元素绘制回调（先画，随后被故障一起撕裂）
     */
    /**
     * 2.8.6 结尾崩坏专用 Pass（先驱者最后一句台词 → 抬头）：
     * 「逐渐模糊 → 老电视信号中断式收缩折叠成横带 + 边缘信号波 + 青红描边 + 马赛克错位」。
     *
     * <p>与 {@link #apply} 的常规 VHS 故障不同，本 Pass 是<b>连续包络</b>驱动（不是阵发脉冲）：
     * {@code blur} 从 0 平滑升到 1（画面连续渐糊，不再是"阵发性一下"），
     * {@code fold} 在抬头段从 0 平滑升到 1（画面被垂直压缩到中间一条横带，
     * 上下收敛为暗场，带边缘正弦信号波）。完全是主帧纹理的采样重绘，颜色取自画面本身，
     * 相位低频（≤10 相/秒）、无鲜艳频闪，光敏友好。</p>
     *
     * @param blur   渐模糊包络 0~1（最后一句台词期间连续升）
     * @param fold   收缩折叠包络 0~1（抬头期间连续升；0 时只做模糊）
     * @param t      演出秒（驱动波形相位，确定性）
     * @param contentDrawer 画面内元素绘制回调（先画，随后一并被折叠/撕裂）
     */
    public static void applyEnding(float blur, float fold, double t, Runnable contentDrawer) {
        contentDrawer.run();
        if (blur <= 0.02F && fold <= 0.02F) {
            return;
        }
        // shader 旋钮 off（轻量档）：结尾不做 GL 滤镜，只留给 2D / 渐黑收尾。
        String shaderMode = VisualConfig.knobValue(VisualConfig.SHADER);
        if ("off".equalsIgnoreCase(shaderMode)) {
            return;
        }
        boolean full = "full".equalsIgnoreCase(shaderMode);
        try {
            RenderTarget main = MC.getMainRenderTarget();
            if (main.width <= 16 || main.height <= 16) {
                return;
            }
            ensureScratch(main.width, main.height);
            int w = main.width;
            int h = main.height;
            Matrix4f projSave = new Matrix4f(RenderSystem.getProjectionMatrix());
            PoseStack mv = RenderSystem.getModelViewStack();
            mv.pushPose();
            try {
                enterBlitState();
                // 1) 主帧 → scratch（单向拷贝，作为采样源）
                scratch.bindWrite(true);
                RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
                RenderSystem.setShaderTexture(0, main.getColorTextureId());
                blitQuad(0, 0, w, h, 0, 1, 1, 0);

                // 2) 连续渐模糊：低分辨率降采样重绘。极致档可糊到 0.9，中配档封顶 0.72，
                //    始终保留部分原画面 → 抬头特写仍可辨，不会像全屏马赛克那样糊死。
                float blurMix = Math.min(full ? 0.90F : 0.72F, blur * (full ? 0.92F : 0.74F));
                if (blurMix > 0.03F) {
                    drawEndingBlur(blurMix, w, h);
                    // 把模糊后主帧回拷到 scratch，令后续折叠带基于"已模糊"画面采样，
                    // 保持"渐模糊 → 折叠"两段观感连续（否则折叠带会退回清晰原帧）。
                    scratch.bindWrite(true);
                    RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
                    RenderSystem.setShaderTexture(0, main.getColorTextureId());
                    blitQuad(0, 0, w, h, 0, 1, 1, 0);
                }

                // 3) 收缩折叠横带 + 边缘信号波 + 青红描边（fold>0 的抬头段才做）
                if (fold > 0.02F) {
                    drawCollapseBand(fold, blur, t, w, h, full);
                }
            } finally {
                restoreState(projSave, mv);
            }
        } catch (Throwable ex) {
            long now = System.nanoTime();
            if (lastFailNanos == 0L || now - lastFailNanos > 2_000_000_000L) {
                lastFailNanos = now;
                failCount++;
                LOGGER.warn("[plot4cg][ending] GL pass 失败(第{}次+) blur={} fold={} t={}: {}",
                        failCount, String.format("%.3f", blur), String.format("%.3f", fold),
                        String.format("%.2f", t), ex.toString());
            }
        }
    }

    /**
     * 2.8.6 结尾渐模糊：把主帧降采样到 1/8 低分辨率 target，再 LINEAR 放大半透明叠回主帧。
     * 与 {@link #drawSoftBlur} 的区别：混合系数由外部连续包络直接给定（不做阵发门控），
     * 保证"连续渐糊"观感。
     */
    private static void drawEndingBlur(float mix, int w, int h) {
        ensureBlur(w, h);
        // 主帧 → blurTarget（降采样）
        blurTarget.bindWrite(true);
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, MC.getMainRenderTarget().getColorTextureId());
        blitQuad(0, 0, blurTarget.width, blurTarget.height, 0, 1, 1, 0);
        // blurTarget → 主帧（LINEAR 放大叠回）
        MC.getMainRenderTarget().bindWrite(true);
        RenderSystem.setShaderTexture(0, blurTarget.getColorTextureId());
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA,
                GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, mix);
        blitQuad(0, 0, w, h, 0, 1, 1, 0);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.disableBlend();
    }

    /**
     * 2.8.6 收缩折叠横带（老电视信号中断核心形态）：把画面垂直压缩到中间一条横带，
     * 上下区间用暗色底收拢；带上下缘叠低频正弦信号波 + 青/红描边（色差），
     * 极致档在带内再叠一条马赛克错位。全部采样自 scratch（画面自身），无鲜艳着色。
     *
     * <p>{@code fold}=0 时带高=整屏（无压缩），{@code fold}=1 时带高压到约 16% 屏高。</p>
     */
    private static void drawCollapseBand(float fold, float blur, double t, int w, int h, boolean full) {
        // 带高比例：1 → 0.16（收拢到中间横带）；上下暗场各占 (1-bandRatio)/2
        float bandRatio = 1.0F - 0.84F * fold;
        float bandH = h * bandRatio;
        float bandTop = (h - bandH) * 0.5F;
        float bandBot = bandTop + bandH;

        // 1) 上下暗场：用画面最暗采样（scratch uv 指向屏幕顶部一小条）+ 低 alpha 黑色压暗。
        //    先在主帧整屏叠一层随 fold 增强的暗色，使非带区域收敛为暗场。
        if (fold > 0.05F) {
            MC.getMainRenderTarget().bindWrite(true);
            RenderSystem.enableBlend();
            RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA,
                    GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
            int darkA = (int) (200.0F * fold);
            RenderSystem.setShaderColor(0.0F, 0.0F, 0.0F, darkA / 255.0F);
            //  POSITION_TEX_COLOR shader：color 乘算到采样纹理；用黑色顶点色即得到暗场。
            //  上半 + 下半分两块，避免覆盖中间带。
            drawDarkBand(0.0F, bandTop, w, h);
            drawDarkBand(bandBot, h, w, h);
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            RenderSystem.disableBlend();
        }

        // 2) 折叠横带：把 scratch 整幅画面压缩到 [bandTop, bandBot]，从 scratch 采样。
        mainBindScratch();
        RenderSystem.setShaderTexture(0, scratch.getColorTextureId());
        // 带内按细条带重绘：源 v 覆盖全画面 [0,1]，目标 y 覆盖 [bandTop,bandBot]。
        int strips = Math.max(12, (int) (bandH / 3.0F));
        float waveAmp = 3.0F + 7.0F * fullF(fold, full);   // 极致档信号波幅度略大
        long seed = ((long) (t * 8.0)) * 0x27D4EB2DL;
        for (int i = 0; i < strips; i++) {
            float ty0 = bandTop + bandH * (i / (float) strips);
            float ty1 = bandTop + bandH * ((i + 1) / (float) strips);
            float vTop = 1.0F - i / (float) strips;
            float vBot = 1.0F - (i + 1) / (float) strips;
            // 低频正弦信号波：水平位移随时间与纵向位置变化（≤8 相/秒，光敏友好）。
            seed = xorshift(seed);
            float phase = (float) (t * 6.0 + (i / (float) strips) * Math.PI * 4.0);
            float dx = (float) Math.sin(phase) * waveAmp + (((seed & 0xF) / 15.0F) - 0.5F) * 2.0F * fold;
            blitQuad(dx, ty0, dx + w, ty1, 0, 1, vTop, vBot);
        }

        // 3) 带上下缘信号波亮线 + 青/红描边（色差观感，低 alpha，采样自画面）。
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA,
                GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        drawEdgeWave(t, bandTop, w, h, 0x8BE9FD, full ? 150 : 96);  // 青（冷色高光）
        drawEdgeWave(t, bandBot - 2.0F, w, h, 0xC9A6F2, full ? 120 : 72); // 紫红（色差边）
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.disableBlend();

        // 4) 极致档：带内叠一条马赛克错位带（复用现有马赛克算法，但限定在带内）。
        if (full && fold > 0.2F) {
            mainBindScratch();
            RenderSystem.setShaderTexture(0, scratch.getColorTextureId());
            drawBandMosaic(t, bandTop, bandH, w, h, fold);
        }
    }

    private static void mainBindScratch() {
        MC.getMainRenderTarget().bindWrite(true);
    }

    private static float fullF(float fold, boolean full) {
        return full ? fold : fold * 0.35F;
    }

    /** 暗场矩形：POSITION_TEX_COLOR + 黑色顶点色（renderPass 中 setShaderColor 已设暗色）。 */
    private static void drawDarkBand(float y0, float y1, int w, int h) {
        if (y1 - y0 < 1.0F) {
            return;
        }
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, scratch.getColorTextureId());
        blitQuad(0, y0, w, y1, 0, 1, 1 - y0 / h, 1 - y1 / h);
    }

    /** 带边缘信号波亮线：按低频正弦波动的一条细带（颜色为青/紫，alpha 由调用方 blend 控制）。 */
    private static void drawEdgeWave(double t, float y, int w, int h, int rgb, int alpha) {
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, scratch.getColorTextureId());
        int seg = Math.max(16, w / 40);
        float r = ((rgb >> 16) & 0xFF) / 255.0F;
        float g = ((rgb >> 8) & 0xFF) / 255.0F;
        float b = (rgb & 0xFF) / 255.0F;
        for (int x = 0; x < w; x += seg) {
            float x1 = Math.min(w, x + seg);
            float dy = (float) Math.sin(t * 5.0 + x / (float) w * Math.PI * 6.0) * 2.5F;
            float vTop = 1.0F - Math.max(0.0F, y + dy) / h;
            float vBot = 1.0F - Math.min((float) h, y + dy + 2.0F) / h;
            RenderSystem.setShaderColor(r, g, b, alpha / 255.0F);
            blitQuad(x, y + dy, x1, y + dy + 2.0F, x / (float) w, x1 / (float) w, vTop, vBot);
        }
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /** 带内马赛克错位（限定在 [bandTop, bandTop+bandH] 内，块采样自 scratch）。 */
    private static void drawBandMosaic(double t, float bandTop, float bandH, int w, int h, float fold) {
        int cell = Math.max(6, Math.round(h * (0.012F + 0.02F * fold)));
        float yEnd = Math.min(h, bandTop + bandH);
        long seed = ((long) (t * 10.0)) * 0x811C9DC5L;
        seed = xorshift(seed);
        float shift = (((seed & 0x3F) / 63.0F) - 0.5F) * 40.0F * fold;
        for (float cy = bandTop; cy < yEnd; cy += cell) {
            float cy1 = Math.min(yEnd, cy + cell);
            for (float cx = 0; cx < w; cx += cell) {
                float cx1 = Math.min(w, cx + cell);
                float u = (((cx + cx1) * 0.5F - shift + w) % w) / w;
                float v = 1.0F - (cy + cy1) * 0.5F / h;
                blitQuad(cx, cy, cx1, cy1, u, u, v, v);
            }
        }
    }

    public static void apply(float strength, double t, Runnable contentDrawer) {
        contentDrawer.run();
        if (strength <= 0.02F) {
            return;
        }
        // 2.4.7 特效分级：shader 旋钮 off 时只保留画面内元素（边框），不做 GL 后处理。
        // 中配档的"重要场景判定"由调用方 CutsceneOverlayRenderer 通过 strength 体现——
        // 非重要场景调用方改走 2D GUI 故障层，不会走到这里。
        String shaderMode = VisualConfig.knobValue(VisualConfig.SHADER);
        if ("off".equalsIgnoreCase(shaderMode)) {
            return;
        }
        boolean full = "full".equalsIgnoreCase(shaderMode);
        try {
            RenderTarget main = MC.getMainRenderTarget();
            if (main.width <= 16 || main.height <= 16) {
                return;
            }
            ensureScratch(main.width, main.height);
            int w = main.width;
            int h = main.height;
            Matrix4f projSave = new Matrix4f(RenderSystem.getProjectionMatrix());
            PoseStack mv = RenderSystem.getModelViewStack();
            mv.pushPose();
            try {
                enterBlitState();
                // 1) 主帧 → scratch（单向拷贝）
                scratch.bindWrite(true);
                RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
                RenderSystem.setShaderTexture(0, main.getColorTextureId());
                blitQuad(0, 0, w, h, 0, 1, 1, 0);
                // 2) scratch → 主帧：2.4.5 逐行扰动波（低频双正弦 + hash 毛刺，替代原纯正弦）
                main.bindWrite(true);
                RenderSystem.setShaderTexture(0, scratch.getColorTextureId());
                drawVhsWander(strength, t, w, h);
                // 极致模式：幅度放大 1.6x（ scratch→main 重画一次更强错位，覆盖上一遍）
                if (full) {
                    main.bindWrite(true);
                    RenderSystem.setShaderTexture(0, scratch.getColorTextureId());
                    drawVhsWander(Math.min(1.0F, strength * 1.6F), t + 0.37, w, h);
                }
                // 3) 2.4.0 轻微模糊：低分辨率降采样重绘（保留线索可辨，不糊死）
                drawSoftBlur(strength, w, h);
                // 3.5) 2.4.5 磁带：滚动头带 + 磁头切换噪声 + 色度渗色（全部重绑 scratch 采样）
                main.bindWrite(true);
                RenderSystem.setShaderTexture(0, scratch.getColorTextureId());
                drawRollingBand(strength, t, w, h);
                drawHeadSwitchNoise(strength, t, w, h);
                drawChromaBleed(strength, w, h);
                // 4) 马赛克错位带（块状低采样重绘）
                main.bindWrite(true);
                RenderSystem.setShaderTexture(0, scratch.getColorTextureId());
                drawMosaicBands(strength, t, w, h);
                // 4.5) 2.4.8 极致档：世界画面短暂整幅错位 + 多层马赛克错位阵（仅 shader=full）
                if (full) {
                    main.bindWrite(true);
                    RenderSystem.setShaderTexture(0, scratch.getColorTextureId());
                    drawUltraGlitchLayers(strength, t, w, h);
                }
                // 5) 撕裂线（随机水平细条错位复制）
                drawTearLines(strength, t, w, h);
                // 6) 2.4.0 低透明花屏叠加层（稀疏半透明噪点块，8 相/秒，光敏友好）
                drawStaticNoise(strength, t, w, h);
                // 7) 2.4.0 光敏收敛：全屏大块马赛克阈值 0.85→0.98，常规故障阵不再整屏糊死
                //    仅收尾满强度极限瞬间触发（采样自画面本身，无鲜艳色/无闪屏）
                if (strength >= 0.98F) {
                    drawFullMosaic(strength, t, w, h);
                }
            } finally {
                restoreState(projSave, mv);
            }
        } catch (Throwable ex) {
            // 2.4.7：接上诊断日志（2s 节流），此前 catch 空吞异常导致 GL 失败无任何痕迹，
            // 正是"特效叠不上去却查不到"的根因。任何异常绝不打断演出：下一帧自动恢复。
            long now = System.nanoTime();
            if (lastFailNanos == 0L || now - lastFailNanos > 2_000_000_000L) {
                lastFailNanos = now;
                failCount++;
                LOGGER.warn("[plot4cg][glitch] GL pass 失败(第{}次+, x{}) strength={} t={}: {}",
                        failCount, String.format("%.3f", strength), String.format("%.2f", t), ex.toString());
            }
        }
    }

    /** 释放临时 target（演出结束清理）。 */
    public static void shutdown() {
        if (scratch != null) {
            try {
                scratch.destroyBuffers();
            } catch (Throwable ignored) {
            }
            scratch = null;
        }
        if (blurTarget != null) {
            try {
                blurTarget.destroyBuffers();
            } catch (Throwable ignored) {
            }
            blurTarget = null;
        }
    }

    // ==================== 内部实现 ====================

    private static void ensureScratch(int w, int h) {
        if (scratch != null && scratch.width == w && scratch.height == h) {
            return;
        }
        if (scratch != null) {
            try {
                scratch.destroyBuffers();
            } catch (Throwable ignored) {
            }
        }
        scratch = new TextureTarget(w, h, false, false);
        scratch.setFilterMode(org.lwjgl.opengl.GL11.GL_LINEAR);
        scratch.setClearColor(0.0F, 0.0F, 0.0F, 1.0F);
    }

    /** 2.4.0：确保低分辨率模糊 target 尺寸为当前主帧 1/8（LINEAR 放大自然柔化）。 */
    private static void ensureBlur(int w, int h) {
        int bw = Math.max(16, w / 8);
        int bh = Math.max(9, h / 8);
        if (blurTarget != null && blurTarget.width == bw && blurTarget.height == bh) {
            return;
        }
        if (blurTarget != null) {
            try {
                blurTarget.destroyBuffers();
            } catch (Throwable ignored) {
            }
        }
        blurTarget = new TextureTarget(bw, bh, false, false);
        blurTarget.setFilterMode(org.lwjgl.opengl.GL11.GL_LINEAR);
        blurTarget.setClearColor(0.0F, 0.0F, 0.0F, 1.0F);
    }

    /** 进入 blit 状态（照抄 {@code RenderTarget#_blitToScreen} 的 GL 口径）。 */
    private static void enterBlitState() {
        RenderSystem.setProjectionMatrix(
                new Matrix4f().setOrtho(0.0F, MC.getMainRenderTarget().width,
                        MC.getMainRenderTarget().height, 0.0F, 1000.0F, 3000.0F),
                VertexSorting.ORTHOGRAPHIC_Z);
        RenderSystem.getModelViewStack().setIdentity();
        RenderSystem.getModelViewStack().translate(0.0F, 0.0F, -2000.0F);
        RenderSystem.applyModelViewMatrix();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.colorMask(true, true, true, false);
        RenderSystem.disableBlend();
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private static void restoreState(Matrix4f projSave, PoseStack mv) {
        mv.popPose();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.setProjectionMatrix(projSave, VertexSorting.ORTHOGRAPHIC_Z);
        RenderSystem.colorMask(true, true, true, true);
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        RenderSystem.enableBlend();
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /**
     * blit 顶点（uv 约定与 {@code _blitToScreen} 一致：屏幕底 ↔ v=0，屏幕顶 ↔ v=1）。
     * 参数：屏幕像素矩形 [x0,x1)×[y0,y1)，vTop/vBottom 为该矩形上/下边缘的纹理 v 值。
     */
    private static void blitQuad(float x0, float y0, float x1, float y1,
                                 float u0, float u1, float vTop, float vBottom) {
        Tesselator ts = RenderSystem.renderThreadTesselator();
        BufferBuilder bb = ts.getBuilder();
        bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        bb.vertex(x0, y1, 0.0).uv(u0, vBottom).color(255, 255, 255, 255).endVertex();
        bb.vertex(x1, y1, 0.0).uv(u1, vBottom).color(255, 255, 255, 255).endVertex();
        bb.vertex(x1, y0, 0.0).uv(u1, vTop).color(255, 255, 255, 255).endVertex();
        bb.vertex(x0, y0, 0.0).uv(u0, vTop).color(255, 255, 255, 255).endVertex();
        BufferUploader.drawWithShader(bb.end());
    }

    /** xorshift 确定性伪随机（与故障时间轴同为逐客户端一致口径）。 */
    private static long xorshift(long s) {
        s ^= s << 13;
        s ^= s >>> 7;
        s ^= s << 17;
        return s;
    }

    // ==================== 2.4.5 VHS 磁带模式 ====================

    /**
     * 2.4.5 逐行扰动波：替代原纯正弦条带。低频双正弦保证相邻行相关（不像逐行随机那样碎屏），
     * 叠加少量 hash 毛刺强化磁带磁头跟踪不良感。相位取 10 相/秒量级、振幅随 strength。
     * 颜色全部采样自 scratch（画面本身），无鲜艳色。
     */
    private static void drawVhsWander(float strength, double t, int w, int h) {
        float amp = 12.0F * strength;
        float stripH = Math.max(2.0F, h * 0.012F);
        long seed = ((long) (t * 10.0)) * 0x45D9F3BL;
        for (float y = 0; y < h; y += stripH) {
            float fy = y / h;
            seed = xorshift(seed);
            // 双正弦（相邻行平滑相关）+ 小幅度 hash 毛刺（行随机）
            float smooth = (float) (Math.sin(fy * Math.PI * 7.0 + t * 2.3) * 0.6
                    + Math.sin(fy * Math.PI * 19.0 - t * 1.4) * 0.4);
            float jitter = ((seed & 0xF) / 15.0F - 0.5F) * 0.5F;
            float dx = (smooth + jitter) * amp;
            float y1 = Math.min(h, y + stripH);
            blitQuad(dx, y, dx + w, y1, 0, 1, 1 - fy, 1 - Math.min(1.0F, y1 / h));
        }
    }

    /**
     * 2.4.5 滚动头带：一条横带缓慢向下滚动（约 22s 一圈，ton618 原值 0.045），带内强水平错位，
     * 形态借鉴 etbw4 {@code HoloRenderUtil.scanline} 的分层渐变（0.25/0.5/1.0 三层），
     * 但颜色采样自画面、不引入青蓝着色。周期极慢、不闪屏，光敏友好。
     */
    private static void drawRollingBand(float strength, double t, int w, int h) {
        float bandY = (float) ((t * 0.045) % 1.0) * h;
        float bandH = Math.max(6.0F, h * 0.055F);
        // 三层渐变：上层弱、中层中、下层强（对应 etbw4 0.25/0.5/1.0）
        float[] alpha = {0.25F, 0.5F, 1.0F};
        long seed = ((long) (t * 10.0)) * 0x27D4EB2DL;
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA,
                GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        for (int i = 0; i < alpha.length; i++) {
            seed = xorshift(seed);
            float y = bandY + i * (bandH / alpha.length);
            if (y >= h) {
                continue;
            }
            float y1 = Math.min(h, y + bandH / alpha.length + 1.0F);
            float dx = ((seed & 0x3F) - 32) / 32.0F * 26.0F * strength;
            float vTop = 1.0F - y / h;
            float vBot = 1.0F - y1 / h;
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, alpha[i]);
            blitQuad(dx, y, dx + w, y1, 0, 1, vTop, vBot);
        }
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.disableBlend();
    }

    /**
     * 2.4.5 磁头切换噪声：画面底部约 4% 高度的一条固定区域，密集细线随机水平错位
     * （VHS 磁带 head-switching noise 的标志形态）。相位 10 相/秒，光敏友好。
     */
    private static void drawHeadSwitchNoise(float strength, double t, int w, int h) {
        float zoneH = Math.max(4.0F, h * 0.038F);
        long seed = ((long) (t * 10.0)) * 0x165667B1L;
        int lines = Math.max(3, (int) (zoneH / 2.0F));
        for (int i = 0; i < lines; i++) {
            seed = xorshift(seed);
            float y = h - zoneH + (i / (float) lines) * zoneH;
            float y1 = Math.min(h, y + Math.max(1.0F, zoneH / lines - 1.0F));
            float dx = ((seed & 0xFF) / 255.0F - 0.5F) * 40.0F * strength;
            blitQuad(dx, y, dx + w, y1, 0, 1, 1 - y / h, 1 - y1 / h);
        }
    }

    /**
     * 2.4.5 色度渗色：主帧经 1/8 降采样（blurTarget）后横向轻微偏移、极低 alpha 叠回，
     * 模拟磁带色度信号滞后导致的彩色拖影。复用 blurTarget 低通近似 YIQ 色度抽样，
     * alpha 极低且颜色仍来自画面，不引入鲜艳色、不糊死。
     */
    private static void drawChromaBleed(float strength, int w, int h) {
        if (strength < 0.15F) {
            return;
        }
        ensureBlur(w, h);
        blurTarget.bindWrite(true);
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, MC.getMainRenderTarget().getColorTextureId());
        blitQuad(0, 0, blurTarget.width, blurTarget.height, 0, 1, 1, 0);
        MC.getMainRenderTarget().bindWrite(true);
        RenderSystem.setShaderTexture(0, blurTarget.getColorTextureId());
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA,
                GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        float alpha = 0.06F + 0.10F * strength;   // 0.06~0.16，极低
        float shift = 2.0F + 4.0F * strength;
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, alpha);
        blitQuad(shift, 0, shift + w, h, 0, 1, 1, 0);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.disableBlend();
    }

    /**
     * 2.4.0 轻微模糊：把当前主帧先降采样到 1/8 低分辨率 target，再 LINEAR 放大叠回主帧，
     * 使画面整体轻微柔化失焦。强度越高、混合越接近完全（但最高 0.82，永远保留原画面
     * 18% 锐利细节 → 关键线索可辨，不会像全屏大马赛克那样糊死）。全部采样自画面本身，
     * 无鲜艳色 / 无闪屏。
     */
    private static void drawSoftBlur(float strength, int w, int h) {
        if (strength < 0.12F) {
            return;
        }
        // 1) 主帧 → blurTarget（降采样，LINEAR 平均）
        ensureBlur(w, h);
        blurTarget.bindWrite(true);
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, MC.getMainRenderTarget().getColorTextureId());
        blitQuad(0, 0, blurTarget.width, blurTarget.height, 0, 1, 1, 0);
        // 2) blurTarget → 主帧（LINEAR 放大，半透明叠回产生柔化；保留部分原画面锐度）
        MC.getMainRenderTarget().bindWrite(true);
        RenderSystem.setShaderTexture(0, blurTarget.getColorTextureId());
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA,
                GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        float mix = 0.30F + 0.52F * strength;   // 0.36~0.82，最高仍留 18% 原画面
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, mix);
        blitQuad(0, 0, w, h, 0, 1, 1, 0);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.disableBlend();
    }

    /**
     * 2.4.0 低透明花屏叠加层：稀疏半透明噪点块，颜色采样自画面本身（无鲜艳色），
     * alpha 极低（底透明度），相位 8 相/秒（低于光敏性癫痫危险频段 15~25Hz）。
     * 只在故障阵内出现，量很少，仅作「信号异常」点缀，不喧宾夺主。
     */
    private static void drawStaticNoise(float strength, double t, int w, int h) {
        int phase = (int) (t * 8.0);   // 8 相/秒：光敏友好
        long seed = phase * 0x5DEECE66DL;
        int blocks = 2 + (int) (strength * 3.0F);   // 2~5 块，稀疏
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA,
                GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        for (int i = 0; i < blocks; i++) {
            seed = xorshift(seed);
            float bw = w * (0.04F + (xorshift(seed) & 0x7) / 7.0F * 0.10F);
            seed = xorshift(seed);
            float bh = h * (0.012F + (xorshift(seed) & 0x7) / 7.0F * 0.03F);
            seed = xorshift(seed);
            float bx = (xorshift(seed) % Math.max(1, (int) (w - bw)));
            seed = xorshift(seed);
            float by = (xorshift(seed) % Math.max(1, (int) (h - bh)));
            // 采样源 uv（画面自身颜色），alpha 底透明度 0.05~0.13
            float u0 = bx / w;
            float u1 = (bx + bw) / w;
            float vTop = 1.0F - by / h;
            float vBot = 1.0F - Math.min(1.0F, (by + bh) / h);
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 0.05F + 0.08F * strength);
            RenderSystem.setShaderTexture(0, scratch.getColorTextureId());
            blitQuad(bx, by, bx + bw, by + bh, u0, u1, vTop, vBot);
        }
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.disableBlend();
    }

    /** 马赛克错位：1~2 条随机横带，带内按块低采样重绘（单点采样 → 纯色块）。 */
    private static void drawMosaicBands(float strength, double t, int w, int h) {
        int phases = (int) (t * 10.0);   // 10 相/秒：马赛克块随时间变动（乱码变动感）
        long seed = phases * 0x811C9DC5L;
        int bands = 1 + (int) (xorshift(seed) % 2);
        for (int i = 0; i < bands; i++) {
            seed = xorshift(seed);
            float by = (xorshift(seed) % Math.max(1, h - 10)) / (float) h;
            seed = xorshift(seed);
            float bh = (0.06F + (xorshift(seed) % 12) / 100.0F) * (strength * 0.6F + 0.4F) * h;
            int cell = Math.max(6, Math.round(h * (0.010F + 0.02F * strength)));
            float yEnd = Math.min(h, by * h + bh);
            for (float cy = by * h; cy < yEnd; cy += cell) {
                float cy1 = Math.min(h, cy + cell);
                for (float cx = 0; cx < w; cx += cell) {
                    float cx1 = Math.min(w, cx + cell);
                    float u = ((cx + cx1) * 0.5F % w) / w;
                    float v = 1.0F - (cy + cy1) * 0.5F / h;
                    blitQuad(cx, cy, cx1, cy1, u, u, v, v);
                }
            }
        }
    }

    /**
     * 2.4.8 极致档（shader=full）：世界画面「短暂错位阵 + 多层马赛克错位」。
     *
     * <p>设计要点（回应用户"极致模式用 shader 把世界画面短暂错位几阵、叠几层马赛克"）：</p>
     * <ul>
     *   <li><b>阵发性</b>：不由每帧 strength 常驻驱动，而用独立低频相位 {@code burstPhase} 控制——
     *       每 1.35s 来一阵、每阵仅持续 0.11s（约 8 阵/10s），避免常驻糊屏，光敏友好；</li>
     *   <li><b>整幅错位</b>：阵内把整幅画面按一个 hash 位移量整体水平错位一次（幅度随 strength，
     *       上限约 ±56px），是"世界画面被拉扯"的来源；</li>
     *   <li><b>多层马赛克</b>：阵内叠 3 层不同 cell 尺寸（大/中/小）的横向马赛克错位带，
     *       各层错开纵向位置与位移方向，形成"叠几层"的信号错乱感；</li>
     *   <li><b>覆盖黑边</b>：本 pass 作用于主 framebuffer 全幅（含 21:9 宽幕黑边区域），
     *       按用户确认"黑边可无视影响"——故障撕扯到黑边无需回避；字幕文字在更晚阶段绘制不受影响。</li>
     * </ul>
     * 颜色全部采样自 scratch（画面本身），无鲜艳着色、无闪屏；相位 ≤10 相/秒。
     */
    private static void drawUltraGlitchLayers(float strength, double t, int w, int h) {
        // 阵发窗口：每 1.35s 一阵、每阵 0.11s。仅窗口内绘制，其余帧零开销。
        final double period = 1.35;
        final double burstLen = 0.11;
        double phase = t % period;
        if (phase > burstLen) {
            return;
        }
        long seed = ((long) (t / period)) * 0x9E3779B97F4A7C15L ^ 0x1B873593L;
        seed = xorshift(seed);

        // ① 整幅水平错位：整屏按单一 hash 位移重画一次。
        float wholeDx = (((seed & 0xFF) / 255.0F) - 0.5F) * 112.0F * Math.min(1.0F, strength);
        blitQuad(wholeDx, 0, wholeDx + w, h, 0, 1, 1, 0);

        // ② 三层马赛克错位带：cell 由大到小、纵向位置与位移方向各异。
        int[] cells = {Math.max(14, Math.round(h * 0.055F)),
                       Math.max(9, Math.round(h * 0.030F)),
                       Math.max(6, Math.round(h * 0.016F))};
        for (int layer = 0; layer < cells.length; layer++) {
            seed = xorshift(seed);
            float by = (xorshift(seed) % Math.max(1, h - 12)) / (float) h;
            seed = xorshift(seed);
            float bh = (0.05F + (xorshift(seed) % 12) / 100.0F) * h * (0.5F + 0.5F * strength);
            int cell = cells[layer];
            seed = xorshift(seed);
            float shift = (((seed & 0x7F) / 127.0F) - 0.5F) * 80.0F * Math.min(1.0F, strength)
                    * (layer % 2 == 0 ? 1.0F : -1.0F);
            float yEnd = Math.min(h, by * h + bh);
            for (float cy = by * h; cy < yEnd; cy += cell) {
                float cy1 = Math.min(yEnd, cy + cell);
                for (float cx = 0; cx < w; cx += cell) {
                    float cx1 = Math.min(w, cx + cell);
                    // 采样点整体随 shift 错位，但仍落在 [0,1] 内，避免拉出画面黑边噪点。
                    float sx = Math.max(0.0F, Math.min(w - 1.0F, (cx + cx1) * 0.5F - shift));
                    float u = sx / w;
                    float v = 1.0F - (cy + cy1) * 0.5F / h;
                    blitQuad(cx - shift, cy, cx1 - shift, cy1, u, u, v, v);
                }
            }
        }
    }

    /**
     * 2.3.6：全屏大块马赛克（最大信号丢失口径）——整屏按大单元格单点采样重绘，
     * 画面内容与系统边框一起被彻底模糊成不可辨识的色块；块相位每 0.12s 变动
     * （乱码变动感），单元格尺寸随强度增大。
     */
    private static void drawFullMosaic(float strength, double t, int w, int h) {
        int cell = Math.max(10, Math.round(h * (0.045F + 0.03F * (strength - 0.85F) / 0.15F)));
        int phases = (int) (t / 0.12);
        long seed = phases * 0x9E3779B97F4A7C15L;
        // 行相位抖动：各错开半个块宽，强化信号错乱感
        float rowShift = (xorshift(seed) % Math.max(1, cell)) - cell * 0.5F;
        for (float cy = 0; cy < h; cy += cell) {
            float cy1 = Math.min(h, cy + cell);
            float shift = rowShift * (0.6F + (xorshift(seed ^= 0x2545F491L) & 0x7) / 7.0F * 0.8F);
            for (float cx = 0; cx < w; cx += cell) {
                float cx1 = Math.min(w, cx + cell);
                float sx = cx + shift;
                float u = Math.max(0.0F, Math.min(1.0F, ((sx + cx1 + shift) * 0.5F % w) / w));
                float v = 1.0F - (cy + cy1) * 0.5F / h;
                blitQuad(cx, cy, cx1, cy1, u, u, v, v);
            }
        }
    }

    /** 撕裂线：1~2 条 2~3px 水平细条错位复制（颜色来自画面本身，无鲜艳色）。 */
    private static void drawTearLines(float strength, double t, int w, int h) {
        int phases = (int) (t * 14.0);
        long seed = phases * 0x2545F491L;
        int lines = 1 + (int) (xorshift(seed) % 2);
        for (int i = 0; i < lines; i++) {
            seed = xorshift(seed);
            float ly = xorshift(seed) % Math.max(1, h - 3);
            seed = xorshift(seed);
            float lh = 2.0F + (xorshift(seed) % 2);
            seed = xorshift(seed);
            float dx = ((xorshift(seed) % 48) - 24) * strength;
            float vTop = 1.0F - ly / h;
            float vBottom = 1.0F - Math.min(1.0F, (ly + lh) / h);
            blitQuad(dx, ly, dx + w, Math.min(h, ly + lh), 0, 1, vTop, vBottom);
        }
    }
}
