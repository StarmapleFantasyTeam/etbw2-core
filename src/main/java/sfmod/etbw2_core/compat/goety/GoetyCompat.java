package sfmod.etbw2_core.compat.goety;

import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.config.ModConfigs;
import sfmod.etbw2_core.item.ShadowFocusItem;
import sfmod.etbw2_core.item.ShadowStaffItem;

/**
 * Goety 模组兼容层
 * <p>
 * 仅在 Goety 已加载时初始化，负责注册暗影法杖、6种暗影聚晶，以及 Goety 法术系统的桥接。
 */
public class GoetyCompat {

    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, ShadowLoom.MODID);

    // ---- 暗影仪式法杖 ----
    public static final RegistryObject<Item> SHADOW_STAFF = ITEMS.register("shadow_staff",
            ShadowStaffItem::new);

    // ---- 6 种暗影聚晶 ----
    public static final RegistryObject<Item> FOCUS_ROTTEN_SOIL = ITEMS.register("focus_rotten_soil",
            () -> new ShadowFocusItem(ShadowFocusItem.FocusType.ROTTEN_SOIL,
                    "tooltip.etbw2.focus.rotten_soil", ModConfigs.SOUL_COST_ROTTEN.get()));
    public static final RegistryObject<Item> FOCUS_SOUL_BIND = ITEMS.register("focus_soul_bind",
            () -> new ShadowFocusItem(ShadowFocusItem.FocusType.SOUL_BIND,
                    "tooltip.etbw2.focus.soul_bind", ModConfigs.SOUL_COST_CAGE.get()));
    public static final RegistryObject<Item> FOCUS_WIND_STEAL = ITEMS.register("focus_wind_steal",
            () -> new ShadowFocusItem(ShadowFocusItem.FocusType.WIND_STEAL,
                    "tooltip.etbw2.focus.wind_steal", ModConfigs.SOUL_COST_SPRINT.get()));
    public static final RegistryObject<Item> FOCUS_SHADOW_SHIELD = ITEMS.register("focus_shadow_shield",
            () -> new ShadowFocusItem(ShadowFocusItem.FocusType.SHADOW_SHIELD,
                    "tooltip.etbw2.focus.shadow_shield", ModConfigs.SOUL_COST_SHIELD.get()));
    public static final RegistryObject<Item> FOCUS_SHADOW_SLAVE = ITEMS.register("focus_shadow_slave",
            () -> new ShadowFocusItem(ShadowFocusItem.FocusType.SHADOW_SLAVE,
                    "tooltip.etbw2.focus.shadow_slave", ModConfigs.SOUL_COST_SUMMON.get()));
    public static final RegistryObject<Item> FOCUS_BLIND_VISION = ITEMS.register("focus_blind_vision",
            () -> new ShadowFocusItem(ShadowFocusItem.FocusType.BLIND_VISION,
                    "tooltip.etbw2.focus.blind_vision", ModConfigs.SOUL_COST_BEAM_PER_SEC.get()));

    /**
     * 仅 Goety 已加载时由 ShadowLoom 构造器调用。
     */
    public static void init(IEventBus modBus, IEventBus forgeBus) {
        ShadowLoom.LOGGER.info("Shadow Cataclysm + Goety 联动已激活");
        ITEMS.register(modBus);
        forgeBus.register(new GoetySpellEvents());
    }

    /**
     * 将 Goety 联动物品加入创造模式物品栏。
     */
    public static void addToCreativeTab(CreativeModeTab.Output output) {
        output.accept(SHADOW_STAFF.get());
        output.accept(FOCUS_ROTTEN_SOIL.get());
        output.accept(FOCUS_SOUL_BIND.get());
        output.accept(FOCUS_WIND_STEAL.get());
        output.accept(FOCUS_SHADOW_SHIELD.get());
        output.accept(FOCUS_SHADOW_SLAVE.get());
        output.accept(FOCUS_BLIND_VISION.get());
    }
}
