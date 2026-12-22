package sfmod.etbw2_core.item;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 暗影能量场 —— 一次性祭坛激活道具（V2.1.0 起）。
 * <p>
 * 职责单一：手持右键「渊影祭坛」→ 消耗该物品并把祭坛永久激活；
 * 激活后即可用「渊影之星」右键祭坛召唤 BOSS。
 * <p>
 * 历史沿革：本物品原为「仪式钥匙」，持有 {@code ShadowEnergy} 能量 NBT（上限/仪式消耗/击杀恢复/能量条）。
 * 自 V2.1.0 起**全部 NBT 属性迁移至 {@link ShadowMagicCoreItem}（渊影魔能核心）**，
 * 本物品不再携带任何 NBT，也不再参与诡厄巫法仪式供能，仅作为一次性的祭坛激活媒介。
 */
public class ShadowEnergyFieldItem extends Item {

    public ShadowEnergyFieldItem() {
        super(new Properties().rarity(Rarity.RARE).stacksTo(16));
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.etbw2.energy_field.once")
                .withStyle(s -> s.withColor(0xAA55FF)));
        super.appendHoverText(stack, level, tooltip, flag);
    }
}
