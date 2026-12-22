package sfmod.etbw2_core.ritual;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.Level;
import sfmod.etbw2_core.init.ModItems;
import sfmod.etbw2_core.item.ShadowMagicCoreItem;

import java.util.List;

/**
 * 影能仪式事务引擎 —— 自研暗影仪式体系共用的「中心魔能核心耐久式消耗」事务逻辑。
 * <p>
 * 实现「中心魔能核心耐久式消耗、一次性耗材照常消耗、产物与核心掉落返还」。此后所有此类合成
 * 统一走本模组自研的暗影仪式路线，与 {@code ShadowRitualHandler} / {@code SummonRitualHandler}
 * 同属自研仪式体系；不再挂靠 Goety 的 {@code CraftItemRitual}。
 * <p>
 * 刻意<b>不依赖 Goety 任何类</b>：只接收 vanilla 的 {@link Level}/{@link BlockPos}/{@link ItemStack}，
 * 因此无论 Goety 是否安装都不会触发类加载错误。上层自研祭坛未来只需在仪式完成回调里调用
 * {@link #complete(Level, BlockPos, ItemStack, List)}，无需引擎感知 Goety。
 * <p>
 * <b>事务顺序（关键：核心不消失）</b>：
 * <ol>
 *   <li>校验中心启动物品是 {@code etbw2:shadow_magic_core}；</li>
 *   <li>按外围耗材匹配配方；</li>
 *   <li>校验核心影能值 ≥ 配方消耗（不足则整笔事务中止，不做任何改动）；</li>
 *   <li>复制核心并扣除影能值（耐久式，原核心 stack 本身不被 shrink）；</li>
 *   <li>逐个消耗外围一次性耗材（每个匹配物 shrink 1）；</li>
 *   <li>把「扣影能后的核心」与「合成产物」作为掉落物在祭坛附近生成，返还玩家。</li>
 * </ol>
 * 当前注册表为空，故 {@link #complete} 恒返回 {@link Result#NO_RECIPE}，不产生任何副作用。
 */
public final class ShadowEnergyRitualEngine {

    private ShadowEnergyRitualEngine() {
    }

    /** 事务结果，供上层决定提示语 / 是否中断 Goety 原生 finish。 */
    public enum Result {
        SUCCESS,            // 仪式成功完成
        NO_CORE,            // 中心启动物品不是渊影魔能核心
        NO_RECIPE,          // 没有匹配配方（含合成表未定的当前阶段）
        INSUFFICIENT_ENERGY,// 核心影能值不足
        NOT_SERVER          // 非服务端，忽略
    }

    /**
     * 完成一次影能仪式。
     *
     * @param level      世界（仅服务端生效）
     * @param altarPos   祭坛位置，掉落物在此上方生成
     * @param centerCore 中心启动位的物品（应为渊影魔能核心）
     * @param materials  外围一次性耗材列表（会被就地 shrink）
     */
    public static Result complete(Level level, BlockPos altarPos, ItemStack centerCore,
                                  List<ItemStack> materials) {
        if (!(level instanceof ServerLevel server)) {
            return Result.NOT_SERVER;
        }

        // 1) 中心启动物品必须是渊影魔能核心。
        if (centerCore.isEmpty() || !centerCore.is(ModItems.SHADOW_MAGIC_CORE.get())) {
            return Result.NO_CORE;
        }

        // 2) 按外围耗材匹配配方（当前空表 → NO_RECIPE，零副作用）。
        ShadowEnergyRitualRecipe recipe = ShadowEnergyRitualRegistry.findMatching(materials);
        if (recipe == null) {
            return Result.NO_RECIPE;
        }

        // 3) 影能值预检：不足则整笔中止，避免"扣了一半"的脏事务。
        int cost = recipe.getShadowEnergyCost();
        if (ShadowMagicCoreItem.getEnergy(centerCore) < cost) {
            return Result.INSUFFICIENT_ENERGY;
        }

        // 4) 核心耐久式消耗：复制一份并扣影能，原 centerCore 不被 shrink（核心不消失）。
        ItemStack refundCore = centerCore.copy();
        if (cost > 0) {
            ShadowMagicCoreItem.consumeEnergy(refundCore, cost);
        }

        // 5) 外围一次性耗材照常消耗（每种配方耗材各 shrink 一份）。
        consumeMaterials(recipe, materials);

        // 6) 掉落返还：产物 + 扣影能后的核心，均在祭坛上方生成。
        dropResult(server, altarPos, recipe.getResult());
        dropResult(server, altarPos, refundCore);

        return Result.SUCCESS;
    }

    /** 逐个消耗外围耗材：每种 ingredient 在提供物里找到首个匹配项并 shrink 1。 */
    private static void consumeMaterials(ShadowEnergyRitualRecipe recipe, List<ItemStack> materials) {
        for (Ingredient ingredient : recipe.getMaterials()) {
            for (ItemStack stack : materials) {
                if (!stack.isEmpty() && ingredient.test(stack)) {
                    stack.shrink(1);
                    break;
                }
            }
        }
    }

    /** 在祭坛上方生成掉落物（vanilla ItemEntity，默认拾取延迟，避免刚生成即被吸回）。 */
    private static void dropResult(ServerLevel level, BlockPos pos, ItemStack stack) {
        if (stack.isEmpty()) {
            return;
        }
        ItemEntity entity = new ItemEntity(level,
                pos.getX() + 0.5D, pos.getY() + 1.0D, pos.getZ() + 0.5D, stack);
        entity.setDefaultPickUpDelay();
        level.addFreshEntity(entity);
    }
}
