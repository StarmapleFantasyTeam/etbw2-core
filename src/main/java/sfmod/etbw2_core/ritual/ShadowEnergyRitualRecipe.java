package sfmod.etbw2_core.ritual;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 影能仪式配方（数据模型）—— 自研暗影仪式体系共用的合成配方数据结构。
 * <p>
 * 对应「祭坛中心固定放渊影魔能核心启动」的那一类合成仪式：这类仪式此后统一走本模组自研的
 * 暗影仪式路线（与 {@code ShadowRitualHandler} / {@code SummonRitualHandler} 同属自研仪式体系），
 * 不再依赖 Goety 的 {@code RitualRecipe}。本类刻意不依赖 Goety，保证软依赖安全。
 * <p>
 * 与 Goety 原生 {@code RitualRecipe} 的区别（本类刻意不依赖 Goety，保证软依赖安全）：
 * <ul>
 *   <li><b>启动物品固定为渊影魔能核心</b>（{@code etbw2:shadow_magic_core}），不随配方变化；</li>
 *   <li>核心是<b>耐久式</b>消耗：合成完成只扣 {@link #shadowEnergyCost} 点影能值，核心本身不消失；</li>
 *   <li>{@link #materials} 是外围一次性耗材，合成完成照常逐个消耗；</li>
 *   <li>{@link #result} 是合成产物，与「扣影能后的核心」一并作为掉落物返还玩家。</li>
 * </ul>
 * <p>
 * 当前阶段：合成表尚未定稿，注册表 {@link ShadowEnergyRitualRegistry} 为空；本类仅提供数据结构，
 * 不会主动参与任何合成，因而不会引发注册表或行为异常。
 */
public final class ShadowEnergyRitualRecipe {

    private final ResourceLocation id;
    private final ItemStack result;
    private final List<Ingredient> materials;
    private final int shadowEnergyCost;

    public ShadowEnergyRitualRecipe(ResourceLocation id, ItemStack result,
                                    List<Ingredient> materials, int shadowEnergyCost) {
        this.id = id;
        // 产物与耗材均做防御性拷贝，避免配方被外部持有引用后污染。
        this.result = result.copy();
        this.materials = Collections.unmodifiableList(new ArrayList<>(materials));
        this.shadowEnergyCost = Math.max(0, shadowEnergyCost);
    }

    public ResourceLocation getId() {
        return id;
    }

    /** 返回产物的副本（调用方可安全改写 NBT / 数量）。 */
    public ItemStack getResult() {
        return result.copy();
    }

    public List<Ingredient> getMaterials() {
        return materials;
    }

    /** 合成时需要从中心魔能核心扣除的影能值。 */
    public int getShadowEnergyCost() {
        return shadowEnergyCost;
    }

    /**
     * 检查给出的一次性耗材是否满足本配方（每种耗材至少有一份匹配）。
     * 仅做存在性检查，不做精确计数——精确消耗在引擎执行阶段逐个 shrink。
     */
    public boolean matchesMaterials(List<ItemStack> offered) {
        for (Ingredient ingredient : materials) {
            boolean found = false;
            for (ItemStack stack : offered) {
                if (!stack.isEmpty() && ingredient.test(stack)) {
                    found = true;
                    break;
                }
            }
            if (!found) return false;
        }
        return true;
    }

    @Override
    public String toString() {
        return "ShadowEnergyRitualRecipe{" + id + ", shadowEnergyCost=" + shadowEnergyCost
                + ", materials=" + materials.size() + "}";
    }
}
