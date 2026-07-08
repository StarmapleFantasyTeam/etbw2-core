package sfmod.etbw2_core.init;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.item.ShadowEnergyFieldItem;

/**
 * 核心物品注册（不依赖 Goety）
 * Goety 联动物品（法杖、聚晶）由 GoetyCompat 条件注册。
 */
public class ModItems {

    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, ShadowLoom.MODID);

    // 召唤材料
    public static final RegistryObject<Item> SHADOW_STAR = ITEMS.register("shadow_star",
            () -> new Item(new Item.Properties().rarity(Rarity.UNCOMMON)));
    public static final RegistryObject<Item> SHADOW_FORCE_FIELD = ITEMS.register("shadow_force_field",
            () -> new Item(new Item.Properties().rarity(Rarity.RARE)));

    // 暗影能量场（BOSS掉落，仪式钥匙）
    public static final RegistryObject<Item> SHADOW_ENERGY_FIELD = ITEMS.register("shadow_energy_field",
            ShadowEnergyFieldItem::new);

    // BOSS掉落物
    public static final RegistryObject<Item> SHADOW_SOUL = ITEMS.register("shadow_soul",
            () -> new Item(new Item.Properties().rarity(Rarity.EPIC).stacksTo(1).fireResistant()));
}
