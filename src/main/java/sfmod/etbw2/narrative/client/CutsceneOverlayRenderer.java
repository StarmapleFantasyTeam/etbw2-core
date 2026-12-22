/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  net.minecraft.client.Minecraft
 *  net.minecraft.client.gui.Font
 *  net.minecraft.client.gui.GuiGraphics
 *  net.minecraft.network.chat.Component
 *  net.minecraft.network.chat.FormattedText
 *  net.minecraft.network.chat.MutableComponent
 *  net.minecraftforge.api.distmarker.Dist
 *  net.minecraftforge.api.distmarker.OnlyIn
 *  net.minecraftforge.client.event.RenderGuiEvent$Post
 *  net.minecraftforge.eventbus.api.EventPriority
 *  net.minecraftforge.eventbus.api.SubscribeEvent
 *  net.minecraftforge.fml.common.Mod$EventBusSubscriber
 */
package sfmod.etbw2.narrative.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import sfmod.etbw2.narrative.client.CutsceneClient;
import sfmod.etbw2.narrative.client.CutsceneSession;
import sfmod.etbw2.narrative.client.Plot2CutsceneClient;
import sfmod.etbw2.narrative.client.Plot4CutsceneClient;
import sfmod.etbw2.narrative.client.VisualConfig;
import sfmod.etbw2.narrative.cutscene.CgSharedParams;

@OnlyIn(value=Dist.CLIENT)
@Mod.EventBusSubscriber(modid="etbw2_narrative", value={Dist.CLIENT})
public final class CutsceneOverlayRenderer {
    private static final Minecraft MC = Minecraft.getInstance();

    private CutsceneOverlayRenderer() {
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void onRenderGlitchLayer(RenderGuiEvent.Pre event) {
        // 2.3.5：plot4 FP 幕布「系统摄像头」层——边框先画、GL 故障后做（全屏画面级
        // 后处理，马赛克错位 + 扭曲波）。本层在 RenderGuiEvent.Pre 阶段执行：世界画面
        // 已就位而电影黑边 / 字幕 / 跳过提示未绘制，因此故障只牵连画面内容与系统边框，
        // 黑边 / 文字 / 提示全部干净不受影响。SCENE 实景段（运镜机位）不进本层。
        if (!Plot4CutsceneClient.isActive()
                || !Plot4CutsceneClient.isHarbingerFirstPersonActive()) {
            return;
        }
        if (MC.player == null || MC.level == null) {
            return;
        }
        CutsceneSession session = CutsceneSession.active();
        if (session == null) {
            return;
        }
        GuiGraphics g = event.getGuiGraphics();
        int w = g.guiWidth();
        int h = g.guiHeight();
        double t = session.elapsedSeconds();
        int barH = Math.round(letterboxFactor(session, t) * Math.max(0.0f, (float) h - (float) w * 9.0f / 21.0f) / 2.0f);
        float edgeA = smooth(Math.min(1.0, Math.max(0.0, (t - 0.1) / 0.6)));
        float glitch = Plot4CutsceneClient.glitchIntensity(t);

        // 2.8.10 光敏模式：高频闪光类特效（GL 故障 / 结尾信号波 Pass）锁最低档，
        // 改走 2D 低频兜底；白屏峰值降为柔和灰。稳态演出（运镜/宽幕/渐黑渐亮）不受影响。
        boolean photo = VisualConfig.photosensitive();

        // 2.8.6 结尾崩坏（渐模糊 → 抬头收缩折叠 + 信号波）：这是一段连续包络，
        // 与常规阵发故障分开走专用 Pass。结尾段内常规 glitchIntensity 仍返回底噪，
        // 但我们改用 applyEnding 统一处理（内部已含模糊 + 折叠 + 信号波 + 马赛克），
        // 2D 兜底层照常叠加，确保 GL 失败的低端机也能看到"渐糊 + 暗场收拢"。
        float endingBlur = Plot4CutsceneClient.endingBlur(t);
        float endingFold = Plot4CutsceneClient.endingFold(t);
        if (endingBlur > 0.02F || endingFold > 0.02F) {
            if (!photo) {
                // GL 真滤镜（极致/中配内部按 full 判定幅度）；轻量档 shader=off 时内部直接返回。
                Plot4GlitchPass.applyEnding(endingBlur, endingFold + glitch * 0.06F, t,
                        () -> drawHarbingerFrame(g, w, h, barH, edgeA));
            }
            // 2D 兜底：随折叠进度在上下叠暗场横条（GL 失败/轻量档/光敏档也可见）。
            // 光敏下把折叠/信号波幅度压低（传入较小的 fold），避免高频闪动。
            drawEndingCollapse2D(g, w, h, barH, endingBlur,
                    photo ? endingFold * 0.35F : endingFold, t);
            return;
        }

        // 2.4.9 故障三档（shader 旋钮单一驱动，hud_glitch 只管 2D 轻重）：
        //   full  = 极致：每个故障阵都走完整 GL（错位阵+多层马赛克），再叠完整 2D；
        //   light = 中配：仅强度峰值(≥0.72)走 GL 轻幅度实现"降频"，其余帧走 2D 顶上；
        //   off   = 轻量：完全不走 GL，纯 2D 轻强化（多一条滚动带+扫描线）。
        String shaderMode = VisualConfig.knobValue(VisualConfig.SHADER);
        String hudMode = VisualConfig.knobValue(VisualConfig.HUD_GLITCH);
        // 光敏模式：高频闪光类旋钮锁最低档——shader 强制 off（无 GL 闪烁），
        // hud_glitch 强制 light（保留低频 2D 故障，不闪）。
        if (photo) {
            shaderMode = "off";
            hudMode = "light";
        }
        boolean shaderFull = "full".equalsIgnoreCase(shaderMode);
        boolean shaderOff = "off".equalsIgnoreCase(shaderMode);
        boolean hudOff = "off".equalsIgnoreCase(hudMode);
        boolean hudFull = "full".equalsIgnoreCase(hudMode);

        if (hudOff && shaderOff) {
            // 两者都关：只画取景框，不做任何故障
            drawHarbingerFrame(g, w, h, barH, edgeA);
            return;
        }

        // GL 阈值：极致 0.45（几乎全阵）；中配 0.72（只走峰值阵＝降频）；轻量不走。
        float shaderThreshold = shaderFull ? 0.45F : 0.72F;
        boolean glThisFrame = !shaderOff && glitch >= shaderThreshold;
        // 2D 轻重：极致用 hud 旋钮原值（full 则完整）；中配/轻量按 hud 旋钮，
        // 但轻量档（shader=off）强制至少 light 强度以保证"2D 轻强化"可见。
        boolean twoDLight = !hudFull && !(shaderOff && !hudOff);

        if (glThisFrame) {
            // GL 世界级故障；边框随回调画入一起被撕裂；之后再叠 2D 层（清晰可读故障）。
            Plot4GlitchPass.apply(glitch, t, () -> drawHarbingerFrame(g, w, h, barH, edgeA));
            if (!hudOff) {
                drawGlitch2D(g, w, h, barH, glitch, t, twoDLight);
            }
        } else {
            // 2D 故障层路径：先画边框，再叠加扫描线 / 错位条 / 滚动带。
            drawHarbingerFrame(g, w, h, barH, edgeA);
            if (!hudOff) {
                drawGlitch2D(g, w, h, barH, glitch, t, twoDLight);
            }
        }
    }

    /**
     * 2.4.7：2D GUI 故障层（不依赖 framebuffer / GL shader，走 GuiGraphics 直绘，
     * 已被字幕与取景框证明"一定能显示"）。用作轻量档与中配非重要场景的可见故障，
     * 彻底绕开 GL blit 静默失败导致"叠不上去却查不到"的问题。
     *
     * <p>颜色全部采样自制式蓝灰 / 系统青，低 alpha、相位 ≤10 相/秒（光敏友好），
     * 只画在 21:9 画面区内，不压电影黑边 / 字幕 / 跳过提示。</p>
     */
    private static void drawGlitch2D(GuiGraphics g, int w, int h, int barH,
                                     float strength, double t, boolean light) {
        if (strength <= 0.03F) {
            return;
        }
        int top = barH + 2;
        int bottom = h - barH - 2;
        int span = bottom - top;
        if (span <= 20) {
            return;
        }
        long seed = ((long) (t * 10.0)) * 0x45D9F3BL;
        int maxBands = light ? 2 : 4;
        int bands = Math.max(1, (int) (strength * maxBands));
        for (int i = 0; i < bands; i++) {
            seed = nextSeed(seed);
            float fy = (seed & 0xFFFF) / 65535.0F;
            int by = top + (int) (fy * span);
            int bh = Math.max(2, Math.round(span * (0.008F + (light ? 0.01F : 0.02F) * strength)));
            int shift = (int) (((nextSeed(seed) & 0x3F) - 32) * strength * (light ? 0.4F : 1.0F));
            int a = Math.round((light ? 40 : 90) * Math.min(1.0F, strength));
            // 错位亮条（蓝灰）
            g.fill(shift, by, w + shift, Math.min(bottom, by + bh), (a << 24) | 0xBCC9F7);
            // 暗缝（青灰），紧随其后形成撕裂感
            g.fill(shift, Math.min(bottom, by + bh), w + shift, Math.min(bottom, by + bh + 2),
                    ((a / 2) << 24) | 0x1A2438);
        }
        // 扫描线：稀疏横细线，全程低透明（系统摄像头感）
        // 2.4.9 轻强化：light 档由 1 条增至 2 条，保证"叠不上去"时也有可见故障
        int lines = light ? 2 : 3;
        int phase = (int) (t * 8.0) & 0x7F;
        for (int i = 0; i < lines; i++) {
            int ly = top + ((phase * (i + 3) * 37) % span);
            int la = Math.round((light ? 22 : 34) * Math.min(1.0F, strength));
            g.fill(0, ly, w, ly + 1, (la << 24) | 0x8BE9FD);
        }

        // 2.4.9 轻强化：VHS 滚动头带——一条较亮的横向带缓慢下移，纯 GuiGraphics 直绘，
        // 不依赖 framebuffer，手机/Krypton 转译层下也能看见（故障"在动"的关键线索）。
        int bandH = Math.max(3, Math.round(span * 0.035F));
        int bandY = top + (int) (((t * 0.22) % 1.0) * span);
        int bandA = Math.round((light ? 26 : 44) * Math.min(1.0F, strength));
        g.fill(0, bandY, w, Math.min(bottom, bandY + bandH), (bandA << 24) | 0xBCC9F7);
        // 带前沿亮线
        g.fill(0, bandY, w, bandY + 1, (Math.min(90, bandA * 3) << 24) | 0x8BE9FD);
    }

    /**
     * 2.8.6 结尾折叠的 2D 兜底层（GuiGraphics 直绘，不依赖 framebuffer）：
     * 随 fold 在画面上下叠暗场横条收拢成"中间横带"，带边缘画低频信号波亮线 + 青红描边。
     * 手机 / Krypton 转译层下 GL blit 失败时，这层保证"渐糊 + 收缩"仍看得见；
     * 轻量档（shader=off）也靠这层给出结尾观感。低 alpha、低频，光敏友好。
     */
    private static void drawEndingCollapse2D(GuiGraphics g, int w, int h, int barH,
                                              float blur, float fold, double t) {
        int top = barH + 2;
        int bottom = h - barH - 2;
        int span = bottom - top;
        if (span <= 20) {
            return;
        }
        // 渐模糊在 2D 层的体现：多条低透明扫描线随 blur 加密（越糊线越密）。
        if (blur > 0.03F) {
            int lines = 2 + (int) (blur * 6.0F);
            int la = Math.round(20 * Math.min(1.0F, blur));
            for (int i = 0; i < lines; i++) {
                int ly = top + (int) (((i + 1) / (float) (lines + 1)) * span);
                g.fill(0, ly, w, ly + 1, (la << 24) | 0xBCC9F7);
            }
        }
        if (fold <= 0.02F) {
            return;
        }
        // 上下暗场收拢：带高比例 1 → 0.16。
        float bandRatio = 1.0F - 0.84F * fold;
        int bandTop = top + Math.round(span * (1.0F - bandRatio) * 0.5F);
        int bandBot = bottom - Math.round(span * (1.0F - bandRatio) * 0.5F);
        if (bandTop > top) {
            int darkA = (int) (205 * fold) << 24;
            g.fill(0, top, w, bandTop, darkA);
        }
        if (bandBot < bottom) {
            int darkA = (int) (205 * fold) << 24;
            g.fill(0, bandBot, w, bottom, darkA);
        }
        // 带边缘低频信号波亮线（青上 + 紫红下），按水平分段错相位。
        int seg = Math.max(16, w / 32);
        int waveA = (int) (150 * fold);
        for (int x = 0; x < w; x += seg) {
            int dy = (int) (Math.sin(t * 5.0 + x / (float) w * Math.PI * 6.0) * 2.5F);
            g.fill(x, bandTop + dy, Math.min(w, x + seg), bandTop + dy + 2, (waveA << 24) | 0x8BE9FD);
            g.fill(x, bandBot - 2 + dy, Math.min(w, x + seg), bandBot + dy, (waveA << 24) | 0xC9A6F2);
        }
    }

    private static long nextSeed(long s) {
        s ^= s << 13;
        s ^= s >>> 7;
        s ^= s << 17;
        return s;
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void onRenderUnder(RenderGuiEvent.Post event) {
        float fade;
        CutsceneSession session;
        boolean preloading;
        GuiGraphics g = event.getGuiGraphics();
        int w = g.guiWidth();
        int h = g.guiHeight();
        // 2.2.8_pre8：跨维度客户端主导传送的全屏黑幕（照抄 etbw4 白幕布，改纯黑）。
        // 盖住 letterbox/fade/hint 等一切 GUI；字幕由独立渲染器绘制不受影响。
        float warpA = CutsceneClient.warpCurtainAlpha();
        if (warpA > 0.001f) {
            int a = (int)(warpA * 255.0f) << 24;
            g.fill(0, 0, w, h, a);
            // 2.3.0：黑幕期间同步绘制电影黑边。旧实现在此直接 return，跳过 letterbox，
            // 导致渐亮全程无黑边、幕布消失的下一帧 letterboxFactor 已满格 → 黑边突然跳出。
            // 黑边为纯黑不透明条（画在半透明黑幕之上）：幕布渐亮时中间画面渐显、上下黑条
            // 始终在位，过渡完成后黑边已就位，不再突兀跳变。字幕由独立渲染器绘制不受影响。
            CutsceneSession warpSession = CutsceneSession.active();
            if (warpSession != null && CutsceneOverlayRenderer.MC.player != null
                    && CutsceneOverlayRenderer.MC.level != null) {
                double wt = warpSession.elapsedSeconds();
                float wk = CutsceneOverlayRenderer.letterboxFactor(warpSession, wt);
                int wBarH = Math.round(wk * Math.max(0.0f, (float)h - (float)w * 9.0f / 21.0f) / 2.0f);
                if (wBarH > 0) {
                    g.fill(0, 0, w, wBarH, -16777216);
                    g.fill(0, h - wBarH, w, h, -16777216);
                }
            }
            return;
        }
        // 2.7.0：plot1 三段「击杀即播 · 零加载屏」——彻底移除「剧情加载中」全屏绘制。
        // 所有场景搜寻/预载/烘焙都在后台静默进行，揭幕由演出时间轴驱动（森林 11s /
        // 村庄 70s / 巨魔 123s），开场对白即天然预载窗口，任何中途加载画面都会撕裂演出。
        // preloading 标志保留为内部状态（测试/兼容），但不再绘制任何屏幕层。
        preloading = CutsceneClient.isPreloading() || Plot2CutsceneClient.isPreloading();
        float gateA = Plot2CutsceneClient.transferGateAlpha();
        if (gateA > 0.01f) {
            int a = (int)(gateA * 255.0f) << 24;
            g.fill(0, 0, w, h, a);
        }
        if ((session = CutsceneSession.active()) == null) {
            return;
        }
        // 2.2.8_pre11：玩家已下线（保存退出 / 断线流程）→ 演出覆盖层立即停画，
        // 绝不让 letterbox/黑场压在「保存世界中」/标题界面上。
        if (CutsceneOverlayRenderer.MC.player == null || CutsceneOverlayRenderer.MC.level == null) {
            return;
        }
        double t = session.elapsedSeconds();
        float k = CutsceneOverlayRenderer.letterboxFactor(session, t);
        int barH = Math.round(k * Math.max(0.0f, (float)h - (float)w * 9.0f / 21.0f) / 2.0f);
        if (barH > 0) {
            g.fill(0, 0, w, barH, -16777216);
            g.fill(0, h - barH, w, h, -16777216);
        }
        // 2.3.5：plot4 系统边框 / GL 故障已移至 onRenderGlitchLayer（RenderGuiEvent.Pre）：
        // 边框与故障同属画面内元素，故障先把边框一起撕裂，黑边 / 字幕 / 提示在故障后
        // 绘制不受影响。
        // 2.3.6：爆炸瞬间白屏（0.25s 渐亮到满，随后被其上 1.0s 渐黑覆盖）——
        // 节点为死亡动画结束/BOSS 实体清除的实测瞬间，节点前恒 0。
        float whiteA = Plot4CutsceneClient.whiteFlashAlpha(t);
        if (whiteA <= 0.002f) {
            whiteA = MournersCutsceneClient.whiteFlashAlpha(t);
        }
        if (whiteA > 0.002f) {
            int wa = (int)(whiteA * 255.0f) << 24;
            // 2.8.10 光敏模式：白屏转场保留（剧情需要），但纯白降为柔和灰，降低高频光刺激。
            int flashColor = VisualConfig.photosensitive() ? 0xA8A8A8 : 0xFFFFFF;
            g.fill(0, 0, w, h, wa | flashColor);
        }
        if ((fade = CutsceneOverlayRenderer.fadeFactor(session, t)) > 0.002f) {
            int a = (int)(fade * 255.0f) << 24;
            g.fill(0, 0, w, h, a);
        }
    }

    /**
     * 2.3.5：先驱者「系统摄像头」取景框——四角 L 形框（概念图口径），
     * 四角粗直角线条 + 顶/底细横线增强「机器取景」感。
     * 2.4.6：线条配色由近黑改为蓝灰（见下方 FRAME_RGB 说明）。
     * <b>只画在 21:9 画幅内</b>（{@code barH} 为电影黑边高度，四角 L 框贴画面区边缘，
     * 绝不压黑边）；alpha 由入场平滑控制。
     */
    private static void drawHarbingerFrame(GuiGraphics g, int w, int h, int barH, float alpha) {
        if (alpha <= 0.01f) {
            return;
        }
        int frameH = h - barH * 2;             // 21:9 画面区高度
        if (frameH <= 20) {
            return;
        }
        int a = (int)(alpha * 255.0f) << 24;
        int m = Math.round(w * 0.045f);        // 边距（相对画面区边缘）
        int arm = Math.round(w * 0.10f);       // L 臂长
        int th = Math.max(2, Math.round(frameH * 0.008f));  // 线厚
        // 2.4.7：取景框配色 = #BCC9F7（比台词色 #B8C4E3 浅、偏冷蓝，按实测微调）。
        int frameRgb = 0xBCC9F7;
        int c = a | frameRgb;
        int top = barH + m;                    // 画面区内四角
        int bottom = h - barH - m;
        // 四角 L 框
        g.fill(m, top, m + arm, top + th, c);
        g.fill(m, top, m + th, top + arm, c);
        g.fill(w - m - arm, top, w - m, top + th, c);
        g.fill(w - m - th, top, w - m, top + arm, c);
        g.fill(m, bottom - th, m + arm, bottom, c);
        g.fill(m, bottom - arm, m + th, bottom, c);
        g.fill(w - m - arm, bottom - th, w - m, bottom, c);
        g.fill(w - m - th, bottom - arm, w - m, bottom, c);
        // 顶 / 底部细横线（系统日志感）
        int lineA = (int)(alpha * 140.0f) << 24;
        g.fill(m + arm, top + th, w - m - arm, top + th + 1, lineA | frameRgb);
        g.fill(m + arm, bottom - th - 1, w - m - arm, bottom - th, lineA | frameRgb);
    }

    private static float letterboxFactor(CutsceneSession session, double t) {
        // 2026-12-11 CG 模式分级：C 类轻演出系全程无黑边（不复用宽幕效果）。
        if (!session.widescreen()) {
            return 0.0f;
        }
        // 2.8.7 B 类顺切宽幕：一帧开满 / 一帧收，无滑入滑出（顺切硬切）。
        if (session.seamlessLetterbox()) {
            if (t < 0.05) {
                return 0.0f;
            }
            return t < session.restoreAt() ? 1.0f : 0.0f;
        }
        // 2026-12-18 演出类型参数：片尾 ENDING 黑边瞬黑直上（无滑入）。
        CgSharedParams.Params params = session.cgParams();
        if (params.letterboxMode() == CgSharedParams.LetterboxMode.INSTANT) {
            if (t < session.restoreAt()) {
                return 1.0f;
            }
            if (t < session.restoreAt() + params.slideOutSeconds()) {
                return 1.0f - CutsceneOverlayRenderer.smooth(
                        (t - session.restoreAt()) / params.slideOutSeconds());
            }
            return 0.0f;
        }
        // A 类剧情对话式：沿用 0.3→1.3s 缓滑入 / restore 缓滑出（ROLE 参数）。
        double lbStart = params.slideInStart();
        double lbDur = params.slideInSeconds();
        if (t < lbStart) {
            return 0.0f;
        }
        if (t < lbStart + lbDur) {
            return CutsceneOverlayRenderer.smooth((t - lbStart) / lbDur);
        }
        if (t < session.restoreAt()) {
            return 1.0f;
        }
        if (t < session.restoreAt() + 1.0) {
            return 1.0f - CutsceneOverlayRenderer.smooth((t - session.restoreAt()) / 1.0);
        }
        return 0.0f;
    }

    private static float fadeFactor(CutsceneSession session, double t) {
        double typeFadeIn = session.cgParams().fadeInSeconds();
        if (t >= 0.0 && t < typeFadeIn) {
            // 2.3.4：plot4 击杀瞬间直切（hardCutOpening）——跳过开场从黑渐亮
            if (session.hardCutOpening()) {
                return 0.0f;
            }
            return 1.0f - CutsceneOverlayRenderer.smooth(t / typeFadeIn);
        }
        // 2.2.8_pre8：plot1 跨维度黑场已从固定时间窗改为客户端主导的幕布状态机
        // （见 CutsceneClient.warpCurtainTick + onRenderUnder 全屏黑幕），旧的 dimensionBlackout 已删除。
        double ba = session.blackoutAt();
        if (ba >= 0.0) {
            double bf = session.blackoutFullAt();
            double be = session.blackoutEndAt();
            if (bf > ba && be > bf) {
                // 2.8.7 B 类独立黑幕节点：硬切进出（一帧全黑 / 一帧揭示），无黑幕滑入过渡。
                if (session.hardCutBlackout()) {
                    return t >= ba && t < be ? 1.0f : 0.0f;
                }
                // A 类剧情对话式：渐黑渐亮滑入（沿用旧行为）。
                if (t >= ba && t < bf) {
                    return CutsceneOverlayRenderer.smooth((t - ba) / (bf - ba));
                }
                if (t >= bf && t < be) {
                    return 1.0f - CutsceneOverlayRenderer.smooth((t - bf) / (be - bf));
                }
            }
        }
        if (t >= session.fadeStartAt() && t < session.fullBlackAt()) {
            return CutsceneOverlayRenderer.smooth((t - session.fadeStartAt()) / (session.fullBlackAt() - session.fadeStartAt()));
        }
        if (t >= session.fullBlackAt() && t < session.restoreAt()) {
            return 1.0f;
        }
        if (t >= session.restoreAt() && t < session.restoreAt() + 1.0) {
            return 1.0f - CutsceneOverlayRenderer.smooth((t - session.restoreAt()) / 1.0);
        }
        return 0.0f;
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void onRenderOver(RenderGuiEvent.Post event) {
        boolean hintOn;
        CutsceneSession session = CutsceneSession.active();
        if (session == null) {
            return;
        }
        double t = session.elapsedSeconds();
        GuiGraphics g = event.getGuiGraphics();
        int w = g.guiWidth();
        int h = g.guiHeight();
        int barH = Math.round(CutsceneOverlayRenderer.letterboxFactor(session, t) * Math.max(0.0f, (float)h - (float)w * 9.0f / 21.0f) / 2.0f);
        float hintA = session.hintAlpha();
        // 2.8.7：B 类召唤 BOSS 过场全程不可跳过——不显示任何跳过提示（测试模式也不显示）。
        boolean bl = hintOn = !session.skipLocked()
                && hintA > 0.01f && (session.isTestMode() || t < session.skipLockAt());
        if (hintOn) {
            MutableComponent text = Component.translatable((String)(session.isTestMode() ? "etbw2_narrative.cutscene.test_hint" : "etbw2_narrative.cutscene.skip_hint"));
            Font font = CutsceneOverlayRenderer.MC.font;
            int tw = font.width((FormattedText)text);
            int x = w - tw - Math.round((float)w * 0.045f);
            int y = h - barH - 26;
            int boxA = (int)(89.0f * hintA);
            if (boxA > 0) {
                g.fill(x - 8, y - 6, w - Math.round((float)w * 0.045f) + 8, y + 16, boxA << 24);
            }
            int textA = (int)(hintA * 255.0f);
            g.drawString(font, (Component)text, x, y, textA << 24 | 0xDCDCDC, true);
            float prog = session.holdProgress();
            if (prog > 0.0f) {
                int bw = tw;
                int baseA = (int)(40.0f * hintA);
                int progA = (int)(255.0f * hintA);
                g.fill(x, y + 12, x + bw, y + 15, baseA << 24 | 0xFFFFFF);
                g.fill(x, y + 12, x + Math.round((float)bw * Math.min(1.0f, prog)), y + 15, progA << 24 | 0xC9A6F2);
            }
        }
    }

    private static float smooth(double p) {
        p = Math.min(1.0, Math.max(0.0, p));
        return (float)(p * p * (3.0 - 2.0 * p));
    }
}
