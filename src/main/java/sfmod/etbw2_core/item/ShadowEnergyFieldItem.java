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
 * 暗影能量场 —— 仪式钥匙
 * 不消耗物品本身，仅扣 NBT 能量值。
 * 最大100点，仪式消耗5点，归零不消失。
 */
public class ShadowEnergyFieldItem extends Item {

    private static final String TAG_ENERGY = "ShadowEnergy";

    public ShadowEnergyFieldItem() {
        super(new Properties().rarity(Rarity.RARE).stacksTo(1));
    }

    /** 获取当前能量（没有NBT时默认满能量） */
    public static int getEnergy(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains(TAG_ENERGY)) {
            return ModConfigs.ENERGY_MAX_CAPACITY.get();
        }
        return tag.getInt(TAG_ENERGY);
    }

    /** 设置能量（不会超过上限） */
    public static void setEnergy(ItemStack stack, int amount) {
        int capped = Math.min(amount, ModConfigs.ENERGY_MAX_CAPACITY.get());
        capped = Math.max(capped, 0);
        stack.getOrCreateTag().putInt(TAG_ENERGY, capped);
    }

    /** 增加能量（用于击杀恢复） */
    public static void addEnergy(ItemStack stack, int amount) {
        setEnergy(stack, getEnergy(stack) + amount);
    }

    /** 消耗能量，返回是否成功 */
    public static boolean consumeEnergy(ItemStack stack, int amount) {
        int current = getEnergy(stack);
        if (current < amount) return false;
        setEnergy(stack, current - amount);
        return true;
    }

    /** 能量是否足够执行仪式 */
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
        tooltip.add(Component.translatable("tooltip.etbw2.energy_field.energy", energy, max)
                .withStyle(s -> s.withColor(0xAA00FF)));
        super.appendHoverText(stack, level, tooltip, flag);
    }
}
