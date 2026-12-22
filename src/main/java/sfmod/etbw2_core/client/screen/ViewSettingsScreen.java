package sfmod.etbw2_core.client.screen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import sfmod.etbw2_core.config.EffectQuality;
import sfmod.etbw2_core.config.ViewSettings;

import java.util.Map;

/**
 * 视听 / 性能配置面板（core 主模组，2.2.13）。
 *
 * <p>把原本叙事模组的视觉偏好面板收口到 core，统一承载：三档预设、细调旋钮、
 * <b>光敏模式</b>（开启后高频闪光类旋钮锁最低档）、配乐总开关 / 音量、<b>各维度音乐开关</b>。
 * 与叙事面板读写同一份 {@code config/etbw2_visual_config.json}，两边透传对方字段。</p>
 *
 * <p>入口：① 模组列表 → 本模组「配置」按钮；② 存档内默认 {@code Alt+H}；
 * ③ 细调旋钮区快捷调整。</p>
 */
public class ViewSettingsScreen extends Screen {

    private final Screen back;
    private boolean advanced;
    private int scroll;
    private int maxScroll;
    private int listX, listY, listW, listH;
    private boolean draggingThumb = false;
    private static final int ROW_H = 26;
    private static final int LIST_PAD = 8;
    private static final int SB_W = 14;
    private static final int SB_BTN = 12;
    private static final int BOTTOM_RESERVE = 84;

    private static final String P = "etbw2.view.";

    public ViewSettingsScreen(Screen back) {
        super(Component.translatable(P + "title"));
        this.back = back;
    }

    private static Component tr(String key) {
        return Component.translatable(P + key);
    }

    private static Component tr(String key, Object... args) {
        return Component.translatable(P + key, args);
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        this.addRenderableWidget(Button.builder(
                        Component.translatable(P + (this.advanced ? "collapse" : "expand")),
                        b -> { this.advanced = !this.advanced; this.rebuildWidgets(); })
                .bounds(cx - 80, this.height - 58, 160, 20).build());
        this.addRenderableWidget(Button.builder(tr("done"), b -> close())
                .bounds(cx - 90, this.height - 30, 180, 22).build());

        if (this.advanced) {
            int rows = totalRows();
            this.listX = 0;
            this.listW = this.width;
            this.listY = 78;
            int contentH = rows * ROW_H + LIST_PAD * 2;
            int avail = this.height - this.listY - BOTTOM_RESERVE;
            this.listH = Math.max(ROW_H + 8, Math.min(contentH, avail));
            this.maxScroll = Math.max(0, contentH - this.listH);
            this.scroll = clamp(this.scroll, 0, this.maxScroll);
        } else {
            this.maxScroll = 0;
            this.scroll = 0;
        }
    }

    /** 细调行数 = 旋钮 + 光敏开关 + 配乐开关 + 各维度开关。 */
    private int totalRows() {
        return ViewSettings.knobKeys().length + 3 + ViewSettings.dimensionMusicSnapshot().size();
    }

    private void close() {
        Minecraft.getInstance().setScreen(this.back);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float pt) {
        this.renderBackground(g);
        int cx = this.width / 2;
        g.drawCenteredString(this.font, tr("title"), cx, 16, 0xFFFFFF);

        // 三档选项卡：选中 = 金色背景，未选中 = 紫色背景（暗影主题）
        EffectQuality[] levels = EffectQuality.values();
        int cardW = Math.min(220, Math.max(140, this.width / 4 - 10));
        int gap = 10;
        int totalW = cardW * levels.length + gap * (levels.length - 1);
        int x0 = cx - totalW / 2;
        for (int i = 0; i < levels.length; i++) {
            EffectQuality q = levels[i];
            int bx = x0 + i * (cardW + gap);
            boolean sel = ViewSettings.level() == q;
            // 选中：金色底 + 亮金边 + 深棕黑字；未选中：紫色底 + 亮紫边 + 白字
            int bg    = sel ? 0xFFDCAE2E : 0xFF6E49A5;
            int edge  = sel ? 0xFFFFE387 : 0xFFB388E8;
            int text  = sel ? 0xFF2A1C00 : 0xFFFFFFFF;
            g.fill(bx, 38, bx + cardW, 70, bg);
            g.fill(bx, 38, bx + cardW, 40, edge);
            g.fill(bx, 68, bx + cardW, 70, edge);
            g.fill(bx, 38, bx + 2, 70, edge);
            g.fill(bx + cardW - 2, 38, bx + cardW, 70, edge);
            g.drawCenteredString(this.font, tr("level." + q.id()), bx + cardW / 2, 48, text);
        }

        if (this.advanced) {
            int viewRight = this.listX + this.listW - SB_W;
            g.fill(this.listX, this.listY, this.listX + this.listW,
                    this.listY + this.listH, 0xC0080B12);
            g.fill(this.listX + 2, this.listY + 2, viewRight - 2,
                    this.listY + this.listH - 2, 0x40101826);

            g.enableScissor(this.listX + 2, this.listY + 2,
                    viewRight - 2, this.listY + this.listH - 2);
            drawRows(g, cx);
            g.disableScissor();

            drawScrollbar(g, viewRight);
        }

        String lvl = tr("level." + ViewSettings.level().id()).getString();
        g.drawCenteredString(this.font,
                tr("current", lvl).getString(), cx, this.advanced
                        ? this.listY + this.listH + 4 : 82, 0xFF8BE9FD);
        g.drawCenteredString(this.font, tr("path_hint").getString(), cx,
                (this.advanced ? this.listY + this.listH + 4 : 82) + 14, 0xFF8892A2);

        super.render(g, mouseX, mouseY, pt);
    }

    private void drawRows(GuiGraphics g, int cx) {
        int row = 0;
        // 1) 光敏模式
        row = drawToggleRow(g, cx, row, tr("photosensitive").getString(),
                ViewSettings.photosensitive(), new int[]{0xFFFF7A7A, 0xFF7AFF9A});
        // 2) 配乐总开关
        row = drawToggleRow(g, cx, row, tr("music_enabled").getString(),
                ViewSettings.musicEnabled(), new int[]{0xFF7AFF9A, 0xFFFF7A7A});
        // 3) 配乐音量（用文字档）
        int vy = this.listY + LIST_PAD + row * ROW_H - this.scroll;
        if (visible(vy)) {
            int pct = (int) Math.round(ViewSettings.musicVolume() * 100);
            g.drawCenteredString(this.font,
                    tr("music_volume").getString() + " : " + pct + "%", cx, vy + 6, 0xFFDCDCDC);
        }
        row++;
        // 4) 各维度音乐开关
        for (Map.Entry<String, Boolean> e : ViewSettings.dimensionMusicSnapshot().entrySet()) {
            row = drawToggleRow(g, cx, row, tr("dim").getString() + " " + e.getKey(),
                    e.getValue(), new int[]{0xFF7AFF9A, 0xFFFF7A7A});
        }
        // 5) 细调旋钮（只读展示 + 点击左右箭头在 mouseClicked 里处理）
        for (String key : ViewSettings.knobKeys()) {
            int ry = this.listY + LIST_PAD + row * ROW_H - this.scroll;
            if (visible(ry)) {
                boolean flashy = ViewSettings.isFlashy(key);
                boolean locked = flashy && ViewSettings.photosensitive();
                String val = locked
                        ? tr("locked_low").getString()
                        : ViewSettings.knobValue(key);
                int color = locked ? 0xFFFF8080 : 0xFFDCDCDC;
                String label = tr("knob." + key).getString() + " : " + val;
                if (flashy) {
                    label += "  " + tr("flashy_tag").getString();
                }
                g.drawCenteredString(this.font, label, cx, ry + 6, color);
            }
            row++;
        }
    }

    /** 画一行"开关"文字（开/关用颜色区分），返回下一行号。点击切换在 mouseClicked 处理。 */
    private int drawToggleRow(GuiGraphics g, int cx, int row, String label, boolean on, int[] colors) {
        int ry = this.listY + LIST_PAD + row * ROW_H - this.scroll;
        if (visible(ry)) {
            String state = on ? tr("on").getString() : tr("off").getString();
            int color = on ? colors[0] : colors[1];
            g.drawCenteredString(this.font, label + " : " + state, cx, ry + 6, color);
        }
        return row + 1;
    }

    private boolean visible(int ry) {
        return ry + ROW_H > this.listY + 2 && ry < this.listY + this.listH - 2;
    }

    private void drawScrollbar(GuiGraphics g, int sbX) {
        int trackTop = this.listY + SB_BTN;
        int trackBottom = this.listY + this.listH - SB_BTN;
        int trackH = trackBottom - trackTop;
        int thumbH = Math.max(10, trackH * this.listH / Math.max(1, totalRows() * ROW_H + LIST_PAD * 2));
        int thumbY = trackTop + (int) ((long) (trackH - thumbH) * this.scroll / Math.max(1, this.maxScroll));
        g.fill(sbX, this.listY, this.listX + this.listW, this.listY + this.listH, 0xFF0A0D14);
        g.fill(sbX + 3, trackTop, sbX + SB_W - 3, trackBottom, 0xFF232B3A);
        g.drawCenteredString(this.font, "\u25B2", sbX + SB_W / 2, this.listY + 1, 0xFF8BE9FD);
        g.drawCenteredString(this.font, "\u25BC", sbX + SB_W / 2,
                this.listY + this.listH - SB_BTN + 1, 0xFF8BE9FD);
        g.fill(sbX + 3, thumbY, sbX + SB_W - 3, thumbY + thumbH, 0xFF6FA8C8);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (this.advanced && this.maxScroll > 0 && inList(mx, my)) {
            this.scroll = clamp(this.scroll - (int) Math.signum(delta) * ROW_H, 0, this.maxScroll);
            return true;
        }
        return super.mouseScrolled(mx, my, delta);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (!this.advanced || button != 0 || !inList(mx, my)) {
            return super.mouseClicked(mx, my, button);
        }
        int row = (int) ((my - this.listY - LIST_PAD + this.scroll) / ROW_H);
        int idx = row;
        // 行序：0 光敏 / 1 配乐总 / 2 音量 / 3.. 维度 / .. 旋钮
        if (idx == 0) {
            ViewSettings.setPhotosensitive(!ViewSettings.photosensitive());
            return true;
        }
        if (idx == 1) {
            ViewSettings.setMusicEnabled(!ViewSettings.musicEnabled());
            return true;
        }
        if (idx == 2) {
            // 音量：每次 +10%，到 100% 回到 0%
            double v = ViewSettings.musicVolume() + 0.1D;
            ViewSettings.setMusicVolume(v > 1.0D ? 0.0D : v);
            return true;
        }
        int dimCount = ViewSettings.dimensionMusicSnapshot().size();
        if (idx >= 3 && idx < 3 + dimCount) {
            String dim = (String) ViewSettings.dimensionMusicSnapshot().keySet().toArray()[idx - 3];
            ViewSettings.setDimensionMusicEnabled(dim, !ViewSettings.dimensionMusicEnabled(dim));
            return true;
        }
        int knobIdx = idx - 3 - dimCount;
        String[] keys = ViewSettings.knobKeys();
        if (knobIdx >= 0 && knobIdx < keys.length) {
            String key = keys[knobIdx];
            if (ViewSettings.isFlashy(key) && ViewSettings.photosensitive()) {
                return true; // 光敏锁定，忽略手动调节
            }
            int n = ViewSettings.knobStepCount(key);
            ViewSettings.setKnob(key, (ViewSettings.knobIndex(key) + 1) % n);
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    private boolean inList(double mx, double my) {
        return mx >= this.listX && mx <= this.listX + this.listW - SB_W
                && my >= this.listY && my <= this.listY + this.listH;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
