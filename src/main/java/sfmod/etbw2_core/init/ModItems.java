package sfmod.etbw2_core.init;

import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.item.ShadowCodexItem;
import sfmod.etbw2_core.item.ShadowEnergyFieldItem;
import sfmod.etbw2_core.item.ShadowMagicCoreItem;
import sfmod.etbw2_core.item.ShadowShellArmorItem;
import sfmod.etbw2_core.item.ShadowShellArmorMaterial;
import sfmod.etbw2_core.item.ShadowWitheriteSwordItem;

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

    // 暗影结晶（暗影护符升级材料，由 etbw2-curios 迁移至本体模组）
    public static final RegistryObject<Item> SHADOW_CRYSTAL = ITEMS.register("shadow_crystal",
            () -> new Item(new Item.Properties().stacksTo(64)));

    // 暗影能量场（一次性祭坛激活道具，右键祭坛消耗并永久激活）
    // 2.1.1 起：击杀昇星最终阶段 shadowlands:ascendant_star_stage_5 会固定掉落 1 个（见 BossDropHandler）
    public static final RegistryObject<Item> SHADOW_ENERGY_FIELD = ITEMS.register("shadow_energy_field",
            ShadowEnergyFieldItem::new);

    // BOSS掉落物
    public static final RegistryObject<Item> SHADOW_SOUL = ITEMS.register("shadow_soul",
            () -> new Item(new Item.Properties().rarity(Rarity.EPIC).stacksTo(1).fireResistant()));

    // 渊影魔能核心（V2.1.0：BOSS 唯一核心掉落，接替「暗影能量场」成为暗影仪式的关键道具，
    // 承载全部能量 NBT：上限 100 / 每次仪式消耗 5 / 击杀暗影生物 +2）
    public static final RegistryObject<Item> SHADOW_MAGIC_CORE = ITEMS.register("shadow_magic_core",
            ShadowMagicCoreItem::new);

    // === 暗影甲壳套装材料（由 KubeJS 迁移至本模组） ===
    public static final RegistryObject<Item> SHADOW_SHELL = ITEMS.register("shadow_shell",
            () -> new Item(new Item.Properties()));
    public static final RegistryObject<Item> SHADOW_WITHERITE = ITEMS.register("shadow_witherite",
            () -> new Item(new Item.Properties()));
    public static final RegistryObject<Item> SHADOW_STICK = ITEMS.register("shadow_stick",
            () -> new Item(new Item.Properties()));

    // ==================== 暗影甲壳（Shadow Shell）护甲套装 ====================
    // 耐久 1760；护甲 头盔4/胸甲9/护腿7/靴子3；韧性每片 7；击退 头盔0.4/靴子0.4
    public static final ShadowShellArmorMaterial SHADOW_SHELL_MATERIAL = new ShadowShellArmorMaterial();

    public static final RegistryObject<Item> SHADOW_SHELL_HELMET = ITEMS.register("shadow_shell_helmet",
            () -> new ShadowShellArmorItem(SHADOW_SHELL_MATERIAL, ArmorItem.Type.HELMET, 7.0, 0.4,
                    new Item.Properties().fireResistant()));
    public static final RegistryObject<Item> SHADOW_SHELL_CHESTPLATE = ITEMS.register("shadow_shell_chestplate",
            () -> new ShadowShellArmorItem(SHADOW_SHELL_MATERIAL, ArmorItem.Type.CHESTPLATE, 7.0, 0.0,
                    new Item.Properties().fireResistant()));
    public static final RegistryObject<Item> SHADOW_SHELL_LEGGINGS = ITEMS.register("shadow_shell_leggings",
            () -> new ShadowShellArmorItem(SHADOW_SHELL_MATERIAL, ArmorItem.Type.LEGGINGS, 7.0, 0.0,
                    new Item.Properties().fireResistant()));
    public static final RegistryObject<Item> SHADOW_SHELL_BOOTS = ITEMS.register("shadow_shell_boots",
            () -> new ShadowShellArmorItem(SHADOW_SHELL_MATERIAL, ArmorItem.Type.BOOTS, 7.0, 0.4,
                    new Item.Properties().fireResistant()));

    // 暗影凋灵剑（由原「暗影凋灵剑」与「暗影凋零剑」合并而成，V2.1.0 起为单一物品）
    // 物品 ID 沿用 shadow_witherite_sword，命名统一为「暗影凋灵剑」；
    // 保留渊影球拦截、暗影之日加成、击杀回血/修复/反伤、套装联动全部能力。
    public static final RegistryObject<Item> SHADOW_WITHERITE_SWORD = ITEMS.register("shadow_witherite_sword",
            () -> new ShadowWitheriteSwordItem(new Item.Properties().rarity(Rarity.EPIC)));

    // ==================== 《暗影手册》（Patchouli 图鉴书，book id: etbw2:shadow_manual） ====================
    // 帕秋莉为可选依赖：未安装时右键仅提示，绝不崩溃。V2.1.1 起由 etbw2_narrative 迁移至本体模组。
    public static final RegistryObject<Item> SHADOW_CODEX = ITEMS.register("shadow_codex",
            () -> new ShadowCodexItem(new Item.Properties().stacksTo(1).rarity(Rarity.RARE)));

    // 暗影精华（由 KubeJS startup_scripts/etbw2_new_items.js 迁移至本模组）
    public static final RegistryObject<Item> SHADOW_ESSENCE = ITEMS.register("shadow_essence",
            () -> new Item(new Item.Properties().rarity(Rarity.UNCOMMON).stacksTo(64)));

    // ==================== 定制之眼（纯物品注册，功能绑定留待后续规划） ====================
    // 2.2.10 起四颗定制之眼全部归核心模组（原 etbw2_narrative 三颗「叙事之眼」本轮迁入），
    // 不继承 endrem、不引入其依赖；endrem 框架绑定按《末地创世眼睛系统_扩展与替换研究.md》另行一轮。
    // 奥术之眼：末地传送门流程用（opening_ender_portal 演出触发物）。浅粉白主题贴图。
    public static final RegistryObject<Item> ARCANE_EYE = ITEMS.register("arcane_eye",
            () -> new Item(new Item.Properties().rarity(Rarity.RARE).stacksTo(64)));

    // 暗影之眼（暗影线）：由 etbw2_narrative 迁入，纯注册占位。
    public static final RegistryObject<Item> SHADOW_EYE = ITEMS.register("shadow_eye",
            () -> new Item(new Item.Properties().rarity(Rarity.RARE).stacksTo(64)));

    // 剧毒之眼（孢子线）：由 etbw2_narrative 迁入，纯注册占位。
    public static final RegistryObject<Item> TOXIC_EYE = ITEMS.register("toxic_eye",
            () -> new Item(new Item.Properties().rarity(Rarity.RARE).stacksTo(64)));

    // 悼亡之眼（悼亡者掉落）：由 etbw2_narrative 迁入，纯注册占位。
    public static final RegistryObject<Item> MOURNER_EYE = ITEMS.register("mourner_eye",
            () -> new Item(new Item.Properties().rarity(Rarity.RARE).stacksTo(64)));
}
