package sfmod.etbw2_core.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.client.screen.ViewSettingsScreen;

/**
 * 视听 / 性能配置面板的三个入口（core 主模组，2.2.13）：
 * <ol>
 *   <li>模组列表 → 本模组「配置」按钮（{@link ConfigScreenHandler.ConfigScreenFactory} 扩展点）；</li>
 *   <li>存档内默认 {@code Alt+H} 快捷键（可在按键设置里改绑）；</li>
 *   <li>细调旋钮区快捷调整（见 {@link ViewSettingsScreen}）。</li>
 * </ol>
 */
@Mod.EventBusSubscriber(modid = ShadowLoom.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ViewSettingsAccess {

    /** 可改绑按键，默认 H；配合 Alt 修饰键触发（Alt+H）。 */
    public static final KeyMapping OPEN_VIEW_SETTINGS = new KeyMapping(
            "key.etbw2.view_settings", InputConstants.KEY_H, "key.categories.etbw2");

    private ViewSettingsAccess() {
    }

    @SubscribeEvent
    public static void registerKeys(RegisterKeyMappingsEvent event) {
        event.register(OPEN_VIEW_SETTINGS);
    }

    /** 装配期注册 mod 列表配置界面入口。 */
    public static void registerModListConfigScreen() {
        ModList.get().getModContainerById(ShadowLoom.MODID).ifPresent(container -> {
            try {
                container.registerExtensionPoint(
                        ConfigScreenHandler.ConfigScreenFactory.class,
                        () -> new ConfigScreenHandler.ConfigScreenFactory(
                                (mc, parent) -> new ViewSettingsScreen(parent)));
            } catch (Throwable t) {
                ShadowLoom.LOGGER.warn("[view-settings] mod 列表配置入口注册失败：{}", t.toString());
            }
        });
    }

    /** 游戏内 Alt+H 打开面板（FORGE bus，客户端）。 */
    @Mod.EventBusSubscriber(modid = ShadowLoom.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
    public static final class KeyHandler {
        private KeyHandler() {
        }

        @SubscribeEvent
        public static void onKey(InputEvent.Key event) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.level == null) {
                return; // 仅在存档内生效
            }
            // Alt+H：判自定义键（默认 H）+ Left/Right Alt 修饰
            boolean alt = (event.getModifiers() & GLFW.GLFW_MOD_ALT) != 0;
            boolean hit = event.getKey() == OPEN_VIEW_SETTINGS.getKey().getValue();
            if (alt && hit && event.getAction() == GLFW.GLFW_PRESS) {
                if (!(mc.screen instanceof ViewSettingsScreen)) {
                    mc.setScreen(new ViewSettingsScreen(null));
                }
            }
        }
    }
}
