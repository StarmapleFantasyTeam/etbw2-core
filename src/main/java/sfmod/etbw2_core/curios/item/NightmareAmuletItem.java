package sfmod.etbw2_core.curios.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 梦魇护身符 - Nightmare Amulet
 * <p>
 * When equipped in the bright_ornaments curios slot, grants immunity to negative
 * effects applied by Born in Chaos's Nightmare Stalker (born_in_chaos_v1:nightmare_stalker).
 * <p>
 * Blocked effects: Blindness (minecraft:blindness), Wither (minecraft:wither),
 * Fear Gaze (born_in_chaos_v1:gaze_of_terror), Mana Drain (born_in_chaos_v1:magic_depletion).
 * <p>
 * This item does NOT block these effects from other sources.
 */
public class NightmareAmuletItem extends Item {

    public NightmareAmuletItem(Properties properties) {
        super(properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.etbw2.nightmare_amulet.1")
                .withStyle(ChatFormatting.DARK_PURPLE));
        tooltip.add(Component.translatable("tooltip.etbw2.nightmare_amulet.2")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.empty());
        tooltip.add(Component.translatable("tooltip.etbw2.nightmare_amulet.immune")
                .withStyle(ChatFormatting.GOLD));
        tooltip.add(Component.literal(" - ").append(Component.translatable("effect.minecraft.blindness"))
                .withStyle(ChatFormatting.RED));
        tooltip.add(Component.literal(" - ").append(Component.translatable("effect.minecraft.wither"))
                .withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.literal(" - ")
                .append(Component.translatable("effect.born_in_chaos_v1.gaze_of_terror"))
                .withStyle(ChatFormatting.DARK_RED));
        tooltip.add(Component.literal(" - ")
                .append(Component.translatable("effect.born_in_chaos_v1.magic_depletion"))
                .withStyle(ChatFormatting.DARK_AQUA));
        super.appendHoverText(stack, level, tooltip, flag);
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return true;
    }
}
