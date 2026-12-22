package sfmod.etbw2_core.ritual;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 影能仪式配方注册表 —— 纯内存，不注册任何 Forge 全局对象（RecipeType/Serializer/Block/Item）。
 * <p>
 * 设计目的：合成表尚未定稿，先搭好可扩展框架。由于不使用 {@code DeferredRegister}、不写 Mixin，
 * 本注册表在任何阶段都不会参与 Forge 注册流程，因此<b>不会因注册表错误导致游戏启动崩溃</b>。
 * <p>
 * 后续正式实装合成表时，只需在 {@link #bootstrap()} 中按「影能值暂定表」逐条
 * {@link #register(ShadowEnergyRitualRecipe)} 即可，无需改动引擎与调用方：
 * <pre>
 *   register(new ShadowEnergyRitualRecipe(id, result, materials, shadowEnergyCost));
 *   // 墟壤聚晶 40 / 缚魂聚晶 60 / 掠风聚晶 50 / 影盾聚晶 100 / 影奴聚晶 60
 *   // 绝视聚晶 100 / 暗影法杖 50（数值暂定，后续可调）
 * </pre>
 */
public final class ShadowEnergyRitualRegistry {

    private ShadowEnergyRitualRegistry() {
    }

    private static final Map<ResourceLocation, ShadowEnergyRitualRecipe> RECIPES = new LinkedHashMap<>();

    /** 供主类无条件初始化调用（自研仪式体系，不依赖 Goety）；仅填充内存表，不触碰 Forge 注册。 */
    public static void bootstrap() {
        RECIPES.clear();
        // 合成表未定稿：当前刻意留空。正式配方后续在此 register(...)。
        // 空表即代表"该仪式类型暂不产出任何合成"，引擎会安全返回 NO_RECIPE。
    }

    public static void register(ShadowEnergyRitualRecipe recipe) {
        RECIPES.put(recipe.getId(), recipe);
    }

    public static ShadowEnergyRitualRecipe get(ResourceLocation id) {
        return RECIPES.get(id);
    }

    /** 按提供的一次性耗材查找首个匹配配方（当前为空表时恒返回 null）。 */
    public static ShadowEnergyRitualRecipe findMatching(List<ItemStack> offered) {
        for (ShadowEnergyRitualRecipe recipe : RECIPES.values()) {
            if (recipe.matchesMaterials(offered)) {
                return recipe;
            }
        }
        return null;
    }

    public static List<ShadowEnergyRitualRecipe> all() {
        return Collections.unmodifiableList(new ArrayList<>(RECIPES.values()));
    }

    public static int size() {
        return RECIPES.size();
    }
}
