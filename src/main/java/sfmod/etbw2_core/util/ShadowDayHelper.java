package sfmod.etbw2_core.util;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;

import java.lang.reflect.Method;

/**
 * 暗影之日（Shadow Day）软依赖桥接。
 * <p>
 * shadow_fog 模组为可选依赖（mods.toml 中 mandatory=false）。本类通过反射调用
 * {@code sfmod.shadow_fog.event.ShadowSunEventHandler#isShadowSunActive(ServerLevel)}，
 * 在 shadow_fog 未安装时安全返回 false，不影响本模组运行。
 */
public final class ShadowDayHelper {

    private ShadowDayHelper() {
    }

    private static boolean resolved = false;
    private static Method isShadowSunActive = null;

    private static void resolve() {
        if (resolved) return;
        resolved = true;
        try {
            Class<?> cls = Class.forName("sfmod.shadow_fog.event.ShadowSunEventHandler");
            isShadowSunActive = cls.getMethod("isShadowSunActive", ServerLevel.class);
        } catch (Throwable ignored) {
            isShadowSunActive = null;
        }
    }

    /** 玩家当前所在维度是否处于「暗影之日」。shadow_fog 未安装时返回 false。 */
    public static boolean isShadowSunActive(Player player) {
        resolve();
        if (isShadowSunActive == null) return false;
        if (!(player.level() instanceof ServerLevel level)) return false;
        try {
            return (boolean) isShadowSunActive.invoke(null, level);
        } catch (Throwable ignored) {
            return false;
        }
    }
}
