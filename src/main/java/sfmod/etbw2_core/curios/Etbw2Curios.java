package sfmod.etbw2_core.curios;

import sfmod.etbw2_core.curios.event.CuriosEventHandler;
import sfmod.etbw2_core.curios.init.ModItems;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 原独立模组 etbw2_curios 的饰品内容，已整体并入 core 主模组（2.2.15）。
 * <p>
 * 本类不再是一个 {@code @Mod} 入口，而是作为 core 内部的一个初始化模块，
 * 由 {@code ShadowLoom} 主类在构造时调用 {@link #init(IEventBus, IEventBus)}。
 * 所有注册名统一走 core 主模组 id（etbw2），不再使用 etbw2_curios 命名空间。
 */
public final class Etbw2Curios {
    public static final String MOD_ID = "etbw2";
    public static final Logger LOGGER = LoggerFactory.getLogger("ETBW2 Curios");

    /** 生于混沌（梦魇循踪兽来源）现已为 core 强依赖，此常量恒为 true（保留供逻辑分支使用）。 */
    public static final boolean BORN_IN_CHAOS_LOADED = true;
    /** Shadowlands 维度模组是否加载（决定暗影护身符生效维度）。 */
    public static final boolean SHADOWLANDS_LOADED = ModList.get().isLoaded("shadowlands");

    private Etbw2Curios() {}

    /** 由 core 主类调用：注册饰品物品与事件处理器（配置已并入 ModConfigs.SPEC，由主类统一注册）。 */
    public static void init(IEventBus modEventBus, IEventBus forgeEventBus) {
        ModItems.ITEMS.register(modEventBus);
        forgeEventBus.register(new CuriosEventHandler());
        LOGGER.info("ETBW2 Curios (merged into core) initialized. Born in Chaos loaded: {}, Shadowlands loaded: {}",
                BORN_IN_CHAOS_LOADED, SHADOWLANDS_LOADED);
    }
}
