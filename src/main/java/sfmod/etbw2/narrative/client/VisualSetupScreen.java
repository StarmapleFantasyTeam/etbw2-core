package sfmod.etbw2.narrative.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import sfmod.etbw2.narrative.cutscene.FxQuality;

import java.util.ArrayList;
import java.util.List;

/**
 * 2.8.2 视觉偏好选择屏——首次进入主菜单前自动弹出（无配置文件时），
 * 也可通过 {@code /etbw2 visual} 手动重开。三档卡片（Ultra / Medium / Low）
 * + 可滚动细调旋钮 + 后续可改提示。
 *
 * <p>2.8.2 细调区重构：细调旋钮不再按绝对坐标逐行铺开（选项一多就重叠/溢出屏幕），
 * 改为放进一个固定高度、全宽的暗色滚动视口。视口内用 scissor 裁剪 + 滚轮滚动 +
 * 右侧滚动条（箭头翻页 / 轨道跳转 / 滑块拖动）翻看任意数量的细调项；档位切换卡片、
 * 展开/收起按钮、完成按钮的位置全部固定，不随细调展开或滚动改变。</p>
 *
 * <p>所有展示文案走本地化 key（lang/*.json），档位名统一为 Ultra / Medium / Low。</p>
 */
@OnlyIn(Dist.CLIENT)
public final class VisualSetupScreen extends Screen {

    private static final String PREFIX = "etbw2_narrative.visual.";

    /** 细调行高（像素）。 */
    private static final int ROW_H = 26;
    /** 滚动视口上下内边距。 */
    private static final int LIST_PAD = 10;
    /** 右侧滚动条宽度。 */
    private static final int SB_W = 16;
    /** 滚动条上下翻页箭头高度。 */
    private static final int SB_BTN = 14;
    /** 底部给状态文字（当前档/路径提示/可重调）/ 完成按钮预留的高度。 */
    private static final int BOTTOM_RESERVE = 96;

    private final boolean firstTime;
    private final Screen back;
    private boolean advanced;   // 是否展开细调旋钮

    // 细调滚动视口状态
    private int scroll = 0;         // 当前滚动偏移（像素，0..maxScroll）
    private int maxScroll = 0;
    private int listX, listY, listW, listH;  // 视口矩形（全宽）
    private boolean draggingThumb = false;   // 是否正在拖动滚动条滑块

    // 细调行按钮（左右箭头），随滚动重定位，视口外隐藏
    private final List<Button> leftButtons = new ArrayList<>();
    private final List<Button> rightButtons = new ArrayList<>();

    // 固定控件位置（展开/滚动时保持不变）
    private int headerY = 44;
    private int rowY = 0;

    public VisualSetupScreen(boolean firstTime, Screen back) {
        super(Component.translatable(PREFIX + (firstTime ? "title_first" : "title")));
        this.firstTime = firstTime;
        this.back = back;
    }

    @Override
    protected void init() {
        this.leftButtons.clear();
        this.rightButtons.clear();
        this.draggingThumb = false;

        int cx = this.width / 2;
        int cardW = Math.min(240, Math.max(150, this.width / 4 - 10));
        int cardH = 78;
        int gap = 12;
        int totalW = cardW * 3 + gap * 2;
        int x0 = cx - totalW / 2;
        this.headerY = this.firstTime ? 60 : 44;
        this.rowY = this.headerY + cardH + 16;

        // ===== 档位切换卡片：位置固定，不随细调展开/滚动改变 =====
        FxQuality[] levels = FxQuality.values();
        for (int i = 0; i < levels.length; i++) {
            FxQuality q = levels[i];
            int bx = x0 + i * (cardW + gap);
            this.addRenderableWidget(Button.builder(
                    Component.translatable(PREFIX + "level." + q.id()), b -> {
                        VisualConfig.choose(q);
                        this.afterChoose();
                    }).bounds(bx, this.headerY, cardW, cardH).build());
        }

        // ===== 展开 / 收起切换按钮：位置固定 =====
        this.addRenderableWidget(Button.builder(
                        Component.translatable(PREFIX + (this.advanced ? "collapse" : "expand")),
                        b -> {
                            this.advanced = !this.advanced;
                            this.rebuildWidgets();
                        })
                .bounds(cx - 80, this.rowY, 160, 22).build());

        // ===== 完成按钮：固定在屏幕底部，位置不随细调改变 =====
        this.addRenderableWidget(Button.builder(
                        Component.translatable(PREFIX + "done"), b -> this.afterChoose())
                .bounds(cx - 90, this.height - 30, 180, 24).build());

        if (this.advanced) {
            // ===== 细调滚动视口几何（全宽暗色区域）=====
            this.listX = 0;
            this.listW = this.width;
            this.listY = this.rowY + 30;
            int contentH = VisualConfig.KNOBS.length * ROW_H + LIST_PAD * 2;
            int avail = this.height - this.listY - BOTTOM_RESERVE;
            this.listH = Math.max(ROW_H + 8, Math.min(contentH, avail));
            this.maxScroll = Math.max(0, contentH - this.listH);
            this.scroll = clamp(this.scroll, 0, this.maxScroll);

            // ===== 细调行按钮：只创建一次，按滚动偏移重定位 =====
            VisualConfig.Knob[] knobs = VisualConfig.KNOBS;
            for (int i = 0; i < knobs.length; i++) {
                final int idx = i;
                Button left = Button.builder(Component.literal("\u25C0"), b -> {
                    VisualConfig.Knob k = VisualConfig.KNOBS[idx];
                    VisualConfig.setKnob(k, Math.max(0, VisualConfig.knobIndex(k) - 1));
                    this.rebuildWidgets();
                }).bounds(cx - 150, 0, 20, 20).build();
                Button right = Button.builder(Component.literal("\u25B6"), b -> {
                    VisualConfig.Knob k = VisualConfig.KNOBS[idx];
                    VisualConfig.setKnob(k, Math.min(k.steps.length - 1,
                            VisualConfig.knobIndex(k) + 1));
                    this.rebuildWidgets();
                }).bounds(cx + 130, 0, 20, 20).build();
                this.leftButtons.add(left);
                this.rightButtons.add(right);
                this.addRenderableWidget(left);
                this.addRenderableWidget(right);
            }
            relayoutKnobRows();
        } else {
            this.maxScroll = 0;
            this.scroll = 0;
        }
    }

    /** 按当前 scroll 重排细调行按钮的 Y，视口外的隐藏。 */
    private void relayoutKnobRows() {
        for (int i = 0; i < this.leftButtons.size(); i++) {
            int ry = this.listY + LIST_PAD + i * ROW_H - this.scroll;
            boolean visible = ry + 20 > this.listY + 2 && ry < this.listY + this.listH - 2;
            Button left = this.leftButtons.get(i);
            Button right = this.rightButtons.get(i);
            left.setY(ry);
            right.setY(ry);
            left.visible = visible;
            right.visible = visible;
        }
    }

    private void afterChoose() {
        Minecraft mc = Minecraft.getInstance();
        mc.setScreen(this.firstTime ? null : this.back);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (this.advanced && this.maxScroll > 0
                && mouseX >= this.listX && mouseX <= this.listX + this.listW
                && mouseY >= this.listY && mouseY <= this.listY + this.listH) {
            this.scroll = clamp(this.scroll - (int) Math.signum(delta) * ROW_H, 0, this.maxScroll);
            relayoutKnobRows();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (this.advanced && this.maxScroll > 0 && button == 0 && inScrollbar(mouseX, mouseY)) {
            int sbX = this.listX + this.listW - SB_W;
            int trackTop = this.listY + SB_BTN;
            int trackBottom = this.listY + this.listH - SB_BTN;
            int trackH = trackBottom - trackTop;
            int thumbH = thumbHeight(trackH);

            if (mouseY < trackTop) {                 // 顶部箭头：上翻一页
                this.scroll = clamp(this.scroll - this.listH, 0, this.maxScroll);
            } else if (mouseY > trackBottom) {       // 底部箭头：下翻一页
                this.scroll = clamp(this.scroll + this.listH, 0, this.maxScroll);
            } else {
                int thumbY = thumbTop(trackTop, trackH, thumbH);
                if (mouseY >= thumbY && mouseY <= thumbY + thumbH) {
                    this.draggingThumb = true;       // 抓住滑块
                } else {                             // 点轨道：跳到对应位置
                    float ratio = (float) (mouseY - trackTop - thumbH / 2) / Math.max(1, trackH - thumbH);
                    this.scroll = clamp((int) (ratio * this.maxScroll), 0, this.maxScroll);
                }
            }
            relayoutKnobRows();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button,
                                double dragX, double dragY) {
        if (this.draggingThumb && this.maxScroll > 0) {
            int trackTop = this.listY + SB_BTN;
            int trackBottom = this.listY + this.listH - SB_BTN;
            int trackH = trackBottom - trackTop;
            int thumbH = thumbHeight(trackH);
            float ratio = (float) (mouseY - trackTop - thumbH / 2) / Math.max(1, trackH - thumbH);
            this.scroll = clamp((int) (ratio * this.maxScroll), 0, this.maxScroll);
            relayoutKnobRows();
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (this.draggingThumb) {
            this.draggingThumb = false;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    private boolean inScrollbar(double mouseX, double mouseY) {
        int sbX = this.listX + this.listW - SB_W;
        return mouseX >= sbX && mouseX <= this.listX + this.listW
                && mouseY >= this.listY && mouseY <= this.listY + this.listH;
    }

    private int thumbHeight(int trackH) {
        int total = VisualConfig.KNOBS.length * ROW_H + LIST_PAD * 2;
        return Math.max(12, trackH * this.listH / Math.max(1, total));
    }

    private int thumbTop(int trackTop, int trackH, int thumbH) {
        return trackTop + (int) ((long) (trackH - thumbH) * this.scroll / Math.max(1, this.maxScroll));
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(g);
        int cx = this.width / 2;

        if (this.firstTime) {
            g.drawCenteredString(this.font, tr("welcome"), cx, 22, 0xFFFFD45C);
            g.drawCenteredString(this.font, tr("first_hint"), cx, 40, 0xFFB8C4E3);
        } else {
            g.drawCenteredString(this.font, tr("title"), cx, 22, 0xFFFFFF);
        }

        // ===== 档位卡片 =====
        int cardW = Math.min(240, Math.max(150, this.width / 4 - 10));
        int gap = 12;
        int totalW = cardW * 3 + gap * 2;
        int x0 = cx - totalW / 2;
        int cardH = 78;
        FxQuality[] levels = FxQuality.values();
        Component hoverTitle = null;
        Component hoverDesc = null;
        for (int i = 0; i < levels.length; i++) {
            FxQuality q = levels[i];
            int bx = x0 + i * (cardW + gap);
            boolean chosen = VisualConfig.level() == q;
            int border = chosen ? 0xFF8BE9FD : 0xFF404A5C;
            g.fill(bx, this.headerY, bx + cardW, this.headerY + cardH, 0xE010141C);
            g.fill(bx, this.headerY, bx + cardW, this.headerY + 2, border);
            g.fill(bx, this.headerY + cardH - 2, bx + cardW, this.headerY + cardH, border);
            g.fill(bx, this.headerY, bx + 2, this.headerY + cardH, border);
            g.fill(bx + cardW - 2, this.headerY, bx + cardW, this.headerY + cardH, border);
            g.drawCenteredString(this.font, tr("level." + q.id()), bx + cardW / 2, this.headerY + 12,
                    chosen ? 0xFF8BE9FD : 0xFFFFFF);
            drawWrapped(g, tr("desc." + q.id()), bx + 10, this.headerY + 34, cardW - 20, 0xFFC8D2EC);
            if (hoverTitle == null && mouseX >= bx && mouseX < bx + cardW
                    && mouseY >= this.headerY && mouseY < this.headerY + cardH) {
                hoverTitle = Component.translatable(PREFIX + "level." + q.id());
                hoverDesc = Component.translatable(PREFIX + "desc." + q.id());
            }
        }

        // ===== 细调滚动视口 =====
        if (this.advanced) {
            int viewRight = this.listX + this.listW - SB_W;

            // 第一层：全宽暗色区域（整个视口，含滚动条列）
            g.fill(this.listX, this.listY, this.listX + this.listW,
                    this.listY + this.listH, 0xC0080B12);
            // 视口上下描边
            g.fill(this.listX, this.listY, this.listX + this.listW, this.listY + 1, 0xFF3A4658);
            g.fill(this.listX, this.listY + this.listH - 1, this.listX + this.listW,
                    this.listY + this.listH, 0xFF3A4658);

            // 第二层：选区 distinguishable —— 内容区单独再叠一层全宽暗色背景
            g.fill(this.listX + 2, this.listY + 2, viewRight - 2,
                    this.listY + this.listH - 2, 0x40101826);

            // 细调文字行：scissor 裁剪到内容区，超出视口的项不绘制
            g.enableScissor(this.listX + 2, this.listY + 2,
                    viewRight - 2, this.listY + this.listH - 2);
            VisualConfig.Knob[] knobs = VisualConfig.KNOBS;
            for (int i = 0; i < knobs.length; i++) {
                int ry = this.listY + LIST_PAD + i * ROW_H - this.scroll;
                if (ry + 20 < this.listY || ry > this.listY + this.listH) {
                    continue;
                }
                String name = tr("knob." + knobs[i].key);
                String value = tr("step." + VisualConfig.knobValue(knobs[i]));
                g.drawCenteredString(this.font, tr("knob_line", name, value), cx, ry + 5, 0xFFDCDCDC);
            }
            g.disableScissor();

            // 右侧滚动条：轨道 + 上下箭头 + 滑块
            if (this.maxScroll > 0) {
                int sbX = viewRight;
                int trackTop = this.listY + SB_BTN;
                int trackBottom = this.listY + this.listH - SB_BTN;
                int trackH = trackBottom - trackTop;
                int thumbH = thumbHeight(trackH);
                int thumbY = thumbTop(trackTop, trackH, thumbH);

                g.fill(sbX, this.listY, this.listX + this.listW, this.listY + this.listH, 0xFF0A0D14);
                g.fill(sbX + 3, trackTop, sbX + SB_W - 3, trackBottom, 0xFF232B3A);
                // 上箭头 ▲
                g.drawCenteredString(this.font, "\u25B2", sbX + SB_W / 2,
                        this.listY + 1, 0xFF8BE9FD);
                // 下箭头 ▼
                g.drawCenteredString(this.font, "\u25BC", sbX + SB_W / 2,
                        this.listY + this.listH - SB_BTN + 1, 0xFF8BE9FD);
                // 滑块
                g.fill(sbX + 3, thumbY, sbX + SB_W - 3, thumbY + thumbH,
                        this.draggingThumb ? 0xFFB8E8FF : 0xFF6FA8C8);
            } else {
                // 内容未超出视口：滚动条列画暗色占位，箭头淡化
                int sbX = viewRight;
                g.fill(sbX, this.listY, this.listX + this.listW, this.listY + this.listH, 0xFF0A0D14);
                g.drawCenteredString(this.font, "\u25B2", sbX + SB_W / 2,
                        this.listY + 1, 0xFF4A5568);
                g.drawCenteredString(this.font, "\u25BC", sbX + SB_W / 2,
                        this.listY + this.listH - SB_BTN + 1, 0xFF4A5568);
            }
        }

        // ===== 底部状态文字（位置固定，不随细调改变）=====
        int infoY = this.advanced
                ? this.listY + this.listH + 4
                : this.rowY + 30;
        infoY = Math.min(infoY, this.height - 80);
        g.drawCenteredString(this.font,
                tr("current", tr("level." + VisualConfig.level().id())), cx, infoY, 0xFF8BE9FD);
        g.drawCenteredString(this.font, tr("path_hint"), cx, infoY + 16, 0xFF9AA5B5);
        if (this.firstTime && infoY + 34 < this.height) {
            g.drawCenteredString(this.font, tr("readjust"), cx, infoY + 32, 0xFF9AA5B5);
        }

        super.render(g, mouseX, mouseY, partialTick);
        // 悬停 tooltip 画在最顶层
        if (hoverTitle != null) {
            g.renderComponentTooltip(this.font,
                    java.util.List.of(hoverTitle, hoverDesc), mouseX + 8, mouseY - 8);
        }
    }

    /** 取本地化文案。 */
    private static String tr(String key) {
        return Component.translatable(PREFIX + key).getString();
    }

    /** 取带参本地化文案。 */
    private static String tr(String key, Object... args) {
        return Component.translatable(PREFIX + key, args).getString();
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** 简单按像素宽度折行绘制（按字拆分）。 */
    private void drawWrapped(GuiGraphics g, String text, int x, int y, int maxW, int color) {
        StringBuilder line = new StringBuilder();
        int cy = y;
        for (char c : text.toCharArray()) {
            String test = line.toString() + c;
            if (this.font.width(test) > maxW && line.length() > 0) {
                g.drawString(this.font, line.toString(), x, cy, color, false);
                line.setLength(0);
                cy += 12;
            }
            line.append(c);
        }
        if (line.length() > 0) {
            g.drawString(this.font, line.toString(), x, cy, color, false);
        }
    }
}
