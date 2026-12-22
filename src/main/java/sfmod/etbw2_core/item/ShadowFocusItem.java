package sfmod.etbw2_core.item;

import com.Polarice3.Goety.api.items.magic.IFocus;
import com.Polarice3.Goety.api.magic.ISpell;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import sfmod.etbw2_core.compat.goety.ShadowSpells;
import sfmod.etbw2_core.config.ModConfigs;
import sfmod.etbw2_core.event.FocusSpellLogic;

import java.util.List;

/**
 * 暗影聚晶 —— 所有6种聚晶（仅在 Goety 已安装时注册）
 * <p>
 * 每种对应BOSS一项技能，有基础/过载双形态。
 * <br>
 * - 手持右键直接施法（消耗Goety灵魂能量）
 * - 放入Goety法杖的聚晶槽位，通过法杖施法（Goety处理灵魂消耗）
 */
public class ShadowFocusItem extends Item implements IFocus {

    public enum FocusType {
        ROTTEN_SOIL,
        SOUL_BIND,
        WIND_STEAL,
        SHADOW_SHIELD,
        SHADOW_SLAVE,
        BLIND_VISION
    }

    private final FocusType focusType;
    private final String descriptionKey;
    private final int soulCost;
    private final int soulCostOverload;

    public ShadowFocusItem(FocusType focusType, String descriptionKey, int soulCost, int soulCostOverload) {
        super(new Properties().rarity(Rarity.EPIC).stacksTo(1).fireResistant());
        this.focusType = focusType;
        this.descriptionKey = descriptionKey;
        this.soulCost = soulCost;
        this.soulCostOverload = soulCostOverload;
    }

    public ShadowFocusItem(FocusType focusType, String descriptionKey, int soulCost) {
        this(focusType, descriptionKey, soulCost, soulCost);
    }

    public FocusType getFocusType() { return focusType; }
    public int getSoulCost() { return soulCost; }
    public int getSoulCostOverload() { return soulCostOverload; }

    // ==================== 使用逻辑 ====================

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);

        // 检查灵魂能量
        int actualCost = FocusSpellLogic.getCost(soulCost, soulCostOverload, player);
        int soul = FocusSpellLogic.getGoetySoul(player);
        if (soul < actualCost && focusType != FocusType.BLIND_VISION) {
            player.displayClientMessage(
                    Component.translatable("message.etbw2.focus.no_soul").withStyle(s -> s.withColor(0xFF4444)),
                    true);
            return InteractionResultHolder.fail(stack);
        }

        switch (focusType) {
            case ROTTEN_SOIL:
                FocusSpellLogic.castRottenSoil(level, player);
                return InteractionResultHolder.consume(stack);
            case SOUL_BIND:
                FocusSpellLogic.castSoulBind(level, player);
                return InteractionResultHolder.consume(stack);
            case WIND_STEAL:
                FocusSpellLogic.castWindSteal(level, player);
                return InteractionResultHolder.consume(stack);
            case SHADOW_SHIELD:
                FocusSpellLogic.castShadowShield(level, player);
                return InteractionResultHolder.consume(stack);
            case SHADOW_SLAVE:
                FocusSpellLogic.castShadowSlave(level, player);
                return InteractionResultHolder.consume(stack);
            case BLIND_VISION:
                if (soul < actualCost) {
                    player.displayClientMessage(
                            Component.translatable("message.etbw2.focus.no_soul").withStyle(s -> s.withColor(0xFF4444)),
                            true);
                    return InteractionResultHolder.fail(stack);
                }
                FocusSpellLogic.startBeam(player, stack);
                player.startUsingItem(hand);
                return InteractionResultHolder.consume(stack);
            default:
                return InteractionResultHolder.pass(stack);
        }
    }

    @Override
    public int getUseDuration(ItemStack stack) {
        return focusType == FocusType.BLIND_VISION ? 72000 : 0;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return focusType == FocusType.BLIND_VISION ? UseAnim.BOW : UseAnim.NONE;
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity user, int timeLeft) {
        if (focusType == FocusType.BLIND_VISION && user instanceof Player player) {
            int usedTicks = getUseDuration(stack) - timeLeft;
            boolean overload = stack.hasTag() && stack.getTag().getBoolean("BeamOverloaded");
            int cd = overload ? ModConfigs.BEAM_DURATION_HIGH.get() * 20 + 20
                    : ModConfigs.BEAM_DURATION_BASE.get() * 20 + 20;
            player.getCooldowns().addCooldown(this, cd);

            if (stack.hasTag()) {
                stack.getTag().remove("BeamStartTick");
                stack.getTag().remove("BeamMaxDuration");
                stack.getTag().remove("BeamOverloaded");
            }
        }
        super.releaseUsing(stack, level, user, timeLeft);
    }

    // ==================== Goety IFocus 接口 ====================

    @Override
    public ISpell getSpell() {
        return ShadowSpells.getSpellForFocus(this.focusType);
    }

    // ==================== Tooltip ====================

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable(descriptionKey).withStyle(s -> s.withColor(0xAA88FF)));
        tooltip.add(Component.translatable("tooltip.etbw2.focus.soul_cost", soulCost)
                .withStyle(s -> s.withColor(0x77AAFF)));
        if (soulCostOverload != soulCost) {
            tooltip.add(Component.translatable("tooltip.etbw2.focus.soul_cost_overload", soulCostOverload)
                    .withStyle(s -> s.withColor(0xFF6644)));
        }
        tooltip.add(Component.translatable("tooltip.etbw2.focus.goety_staff")
                .withStyle(s -> s.withColor(0x88CC88)));
        super.appendHoverText(stack, level, tooltip, flag);
    }
}
