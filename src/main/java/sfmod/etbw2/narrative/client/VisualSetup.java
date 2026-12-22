package sfmod.etbw2.narrative.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2_core.client.screen.ViewSettingsScreen;

/**
 * 视觉偏好首次弹出（2.4.7 引入，2.3.0 合并后曾停用，2.4.0 按用户诉求恢复）。
 *
 * <p>2.3.0 合并：视听/性能配置面板统一收口到 core 的 {@link ViewSettingsScreen}。
 * 2.4.0 恢复「初次启动自动打开」——但打开的是 core 面板（不是已删除的 narrative 面板）：
 * 玩家首次进入主菜单（{@link TitleScreen}）时自动弹出一次 core 面板，返回即回到主菜单。
 * 进程内一次（每次启动游戏弹一次），不写持久化标记，避免老用户被反复打扰。
 * 手动入口仍为 {@code /etbw2 visual} 与 Alt+H。</p>
 */
@Mod.EventBusSubscriber(modid = "etbw2_narrative", bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class VisualSetup {
    private static final Logger LOGGER = LoggerFactory.getLogger("etbw2_narrative");
    private static boolean popped = false;
    /** 防止 setScreen 触发的 Opening 事件递归弹窗。 */
    private static boolean opening = false;

    private VisualSetup() {
    }

    @SubscribeEvent(priority = EventPriority.NORMAL)
    public static void onScreenOpening(ScreenEvent.Opening event) {
        if (popped || opening) {
            return;
        }
        Screen screen = event.getScreen();
        // 仅在主菜单首次出现时弹（标题界面 = 游戏刚启动到主界面）。
        if (!(screen instanceof TitleScreen)) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level != null) {
            return; // 只在主菜单（未进存档）弹
        }
        popped = true;
        opening = true;
        try {
            event.setNewScreen(new ViewSettingsScreen(screen));
            LOGGER.info("[visual-setup] first launch — opened core ViewSettingsScreen");
        } catch (Throwable t) {
            LOGGER.warn("[visual-setup] failed to open core ViewSettingsScreen: {}", t.toString());
        } finally {
            opening = false;
        }
    }
}
