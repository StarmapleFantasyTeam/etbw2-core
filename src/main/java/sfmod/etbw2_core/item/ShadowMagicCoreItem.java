package sfmod.etbw2_core.item;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import sfmod.etbw2_core.config.ModConfigs;

import java.util.List;

/**
 * 渊影魔能核心 —— 暗影仪式的关键道具（V2.1.0 起接替原「暗影能量场」的全部 NBT 属性）。
 * <p>
 * 职责：
 * <ul>
 *   <li>承载仪式能量 NBT（键 {@code ShadowEnergy}，沿用旧键以兼容既有存档）；</li>
 *   <li>放入「暗影储存器」后作为诡厄巫法黑暗祭坛仪式的能量来源，每次仪式消耗
 *       {@link ModConfigs#ENERGY_RITUAL_COST} 点；</li>
 *   <li>击杀 {@link ModConfigs#ENERGY_REGEN_TAG} 标签生物时恢复
 *       {@link ModConfigs#ENERGY_REGEN_PER_KILL} 点能量；</li>
 *   <li>物品本身永不消失：能量归零后仍保留（仅显示为 0/上限，上限由配置决定，默认 100）。</li>
 * </ul>
 * 由 BOSS「渊影·黯噬巨魔」掉落，能量 100/200 由 {@code etbw2-curios} 侧物品或击杀充能提供。
 * <p>
 * 历史沿革：这些 NBT 属性原属 {@link ShadowEnergyFieldItem}（暗影能量场）；
 * 自 V2.1.0 起暗影能量场改为一次性祭坛激活道具，全部能量 NBT 迁移至本物品。
 */
public class ShadowMagicCoreItem extends Item {

    /** 能量 NBT 键（沿用旧「暗影能量场」的键名，保证旧存档物品数据可读）。 */
    private static final String TAG_ENERGY = "ShadowEnergy";

    public ShadowMagicCoreItem() {
        super(new Properties().rarity(Rarity.EPIC).stacksTo(1).fireResistant());
    }

    /** 获取当前能量（没有 NBT 时默认满能量）。 */
    public static int getEnergy(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains(TAG_ENERGY)) {
            return ModConfigs.ENERGY_MAX_CAPACITY.get();
        }
        return tag.getInt(TAG_ENERGY);
    }

    /** 设置能量（上限由配置决定，不会超过上限）。 */
    public static void setEnergy(ItemStack stack, int amount) {
        int capped = Math.min(amount, ModConfigs.ENERGY_MAX_CAPACITY.get());
        capped = Math.max(capped, 0);
        stack.getOrCreateTag().putInt(TAG_ENERGY, capped);
    }

    /** 增加能量（用于击杀恢复）。 */
    public static void addEnergy(ItemStack stack, int amount) {
        setEnergy(stack, getEnergy(stack) + amount);
    }

    /** 消耗能量，返回是否成功。 */
    public static boolean consumeEnergy(ItemStack stack, int amount) {
        int current = getEnergy(stack);
        if (current < amount) return false;
        setEnergy(stack, current - amount);
        return true;
    }

    /** 能量是否足够执行仪式。 */
    public static boolean hasEnoughEnergy(ItemStack stack) {
        return getEnergy(stack) >= ModConfigs.ENERGY_RITUAL_COST.get();
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return getEnergy(stack) > 0;
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        int max = ModConfigs.ENERGY_MAX_CAPACITY.get();
        return max > 0 ? Math.round(13f * getEnergy(stack) / max) : 0;
    }

    @Override
    public int getBarColor(ItemStack stack) {
        return 0xAA00FF; // 暗紫色
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        int energy = getEnergy(stack);
        int max = ModConfigs.ENERGY_MAX_CAPACITY.get();
        tooltip.add(Component.translatable("tooltip.etbw2.magic_core.energy", energy, max)
                .withStyle(s -> s.withColor(0xAA00FF)));
        super.appendHoverText(stack, level, tooltip, flag);
    }
}
