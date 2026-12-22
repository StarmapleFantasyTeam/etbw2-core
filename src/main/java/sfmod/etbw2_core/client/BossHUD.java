package sfmod.etbw2_core.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.entity.AbyssalShadowTroll;

/**
 * BOSS血条HUD — 对标凋灵紫色血条格式
 * 跟随BOSS模型悬浮显示，脱离范围自动隐藏
 */
public class BossHUD {

    private static final ResourceLocation BOSS_BAR_BG = ShadowLoom.loc("textures/gui/boss_bar_bg.png");
    private static final ResourceLocation BOSS_BAR_FILL = ShadowLoom.loc("textures/gui/boss_bar_fill.png");

    private static final int BAR_WIDTH = 182;
    private static final int BAR_HEIGHT = 5;

    public static void register(RegisterGuiOverlaysEvent event) {
        event.registerAbove(VanillaGuiOverlay.BOSS_EVENT_PROGRESS.id(), "troll_boss_bar",
                (gui, graphics, partialTick, screenWidth, screenHeight) -> {
                    renderBossBar(graphics, screenWidth, screenHeight);
                });
    }

    private static void renderBossBar(GuiGraphics graphics, int screenWidth, int screenHeight) {
        var player = Minecraft.getInstance().player;
        var level = Minecraft.getInstance().level;
        if (player == null || level == null) return;

        for (Entity entity : level.entitiesForRendering()) {
            if (entity instanceof AbyssalShadowTroll troll && !troll.isSpawning()) {
                if (troll.distanceTo(player) > 128) continue;

                int x = (screenWidth - BAR_WIDTH) / 2;
                int y = screenHeight / 4;

                // 背景
                graphics.fill(x, y, x + BAR_WIDTH, y + BAR_HEIGHT, 0x88000000);

                // 血量填充
                float healthPercent = troll.getHealth() / troll.getMaxHealth();
                int fillColor = troll.isPhaseTwo() ? 0xFF9E47C6 : 0xFFAA00FF;
                int fillWidth = (int) (BAR_WIDTH * healthPercent);
                graphics.fill(x, y, x + fillWidth, y + BAR_HEIGHT, fillColor);

                // 二阶段暗紫色流光边框
                if (troll.isPhaseTwo()) {
                    long time = System.currentTimeMillis();
                    float glow = (float) (Math.sin(time * 0.005) * 0.3 + 0.7);
                    int glowColor = (int) (glow * 255) << 24 | 0x6A00A0;
                    graphics.fill(x - 1, y - 1, x + BAR_WIDTH + 1, y, glowColor);
                    graphics.fill(x - 1, y + BAR_HEIGHT, x + BAR_WIDTH + 1, y + BAR_HEIGHT + 1, glowColor);
                }

                // BOSS名称
                String name = troll.getDisplayName().getString();
                graphics.drawCenteredString(Minecraft.getInstance().font, name,
                        screenWidth / 2, y - 10, 0xFFFFFF);

                break;
            }
        }
    }
}
