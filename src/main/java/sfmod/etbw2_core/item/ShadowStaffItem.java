package sfmod.etbw2_core.item;

import com.Polarice3.Goety.api.items.magic.IFocus;
import com.Polarice3.Goety.api.items.magic.IWand;
import com.Polarice3.Goety.api.magic.ISpell;
import com.Polarice3.Goety.api.magic.SpellType;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraftforge.items.IItemHandler;
import org.jetbrains.annotations.Nullable;
import sfmod.etbw2_core.compat.goety.GoetyCompat;
import sfmod.etbw2_core.compat.goety.ShadowSpells;
import sfmod.etbw2_core.config.ModConfigs;
import sfmod.etbw2_core.event.FocusSpellLogic;

import java.util.List;

/**
 * 暗影仪式法杖
 * <p>
 * 仅在 Goety 已安装时注册。实现 IWand 接口，使用 Goety 原生
 * Capability 系统管理聚晶槽位，直接调用 SEHelper 管理灵魂。
 * <br>
 * - 聚晶通过 Goety 的 FocusBag / FocusPack 装入/取出
 * - Shift+右键：切换暗影过载
 * - 右键（已装聚晶）：施放聚晶法术
 */
public class ShadowStaffItem extends Item implements IWand {

    private static final String TAG_OVERLOAD = "Overloaded";

    public ShadowStaffItem() {
        super(new Properties().rarity(Rarity.EPIC).stacksTo(1).fireResistant());
    }

    // ==================== IWand 接口 ====================

    @Override
    public SpellType getSpellType() {
        return ShadowSpells.getShadowSpellType();
    }

    @Override
    public ISpell getSpell(ItemStack stack) {
        IFocus focus = IWand.getMagicFocus(stack);
        if (focus != null) return focus.getSpell();
        return null;
    }

    // ==================== 过载 ====================

    public static boolean isOverloaded(ItemStack stack) {
        return stack.hasTag() && stack.getTag().getBoolean(TAG_OVERLOAD);
    }

    public static void toggleOverload(ItemStack stack) {
        boolean current = isOverloaded(stack);
        stack.getOrCreateTag().putBoolean(TAG_OVERLOAD, !current);
    }

    // ==================== 聚晶存取（Goety 原生） ====================

    /** 获取法杖中存储的聚晶（使用 Goety IWand 静态方法） */
    public static ItemStack getStoredFocus(ItemStack staff) {
        return IWand.getFocus(staff);
    }

    public static boolean hasStoredFocus(ItemStack staff) {
        return !getStoredFocus(staff).isEmpty();
    }

    public static ShadowFocusItem.FocusType getFocusType(ItemStack staff) {
        ItemStack focus = getStoredFocus(staff);
        if (focus.getItem() instanceof ShadowFocusItem sf) {
            return sf.getFocusType();
        }
        return null;
    }

    // ==================== 右键逻辑 ====================

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack staff = player.getItemInHand(hand);

        // 1. Shift+右键 → 切换过载
        if (player.isShiftKeyDown()) {
            if (!level.isClientSide()) {
                toggleOverload(staff);
                boolean now = isOverloaded(staff);
                player.displayClientMessage(
                        Component.translatable(now ? "message.etbw2.overload.on" : "message.etbw2.overload.off")
                                .withStyle(s -> s.withColor(now ? 0xFF4444 : 0xAAAAAA)),
                        true);
            }
            return InteractionResultHolder.sidedSuccess(staff, level.isClientSide());
        }

        // 2. 另一只手持有暗影聚晶 → 装入 Goety 槽位
        InteractionHand otherHand = hand == InteractionHand.MAIN_HAND
                ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        ItemStack otherStack = player.getItemInHand(otherHand);

        if (otherStack.getItem() instanceof ShadowFocusItem) {
            return insertFocus(level, player, hand, staff, otherStack);
        }

        // 3. 法杖已装聚晶 → 施法
        if (hasStoredFocus(staff)) {
            return castFocusSpell(level, player, hand, staff);
        }

        // 4. 无聚晶 → 提示
        if (!level.isClientSide()) {
            player.displayClientMessage(
                    Component.translatable("message.etbw2.staff.no_focus")
                            .withStyle(s -> s.withColor(0x888888)),
                    true);
        }
        return InteractionResultHolder.sidedSuccess(staff, level.isClientSide());
    }

    /** 使用 Goety IItemHandler Capability 装入聚晶 */
    private InteractionResultHolder<ItemStack> insertFocus(
            Level level, Player player, InteractionHand hand, ItemStack staff, ItemStack otherStack) {

        IItemHandler handler = IWand.getItemHandler(staff);
        if (handler == null) {
            return InteractionResultHolder.pass(staff);
        }

        if (!level.isClientSide()) {
            // 检查是否已有聚晶，有则先弹出
            ItemStack oldFocus = handler.getStackInSlot(0);
            if (!oldFocus.isEmpty()) {
                ItemStack extracted = handler.extractItem(0, 1, false);
                if (!extracted.isEmpty()) {
                    player.addItem(extracted);
                    player.displayClientMessage(
                            Component.translatable("message.etbw2.staff.focus_swapped")
                                    .withStyle(s -> s.withColor(0xFFAA44)), true);
                }
            }

            // 装入新聚晶
            ItemStack toInsert = otherStack.copy();
            toInsert.setCount(1);
            ItemStack remainder = handler.insertItem(0, toInsert, false);
            if (remainder.isEmpty()) {
                otherStack.shrink(1);
                player.displayClientMessage(
                        Component.translatable("message.etbw2.staff.focus_inserted",
                                toInsert.getHoverName())
                                .withStyle(s -> s.withColor(0xAA88FF)), true);
            }
        }
        return InteractionResultHolder.sidedSuccess(staff, level.isClientSide());
    }

    /** 施放法杖中的聚晶法术（直接调用 GoetyCompat 管理灵魂） */
    private InteractionResultHolder<ItemStack> castFocusSpell(
            Level level, Player player, InteractionHand hand, ItemStack staff) {

        ShadowFocusItem.FocusType type = getFocusType(staff);
        if (type == null) {
            return InteractionResultHolder.pass(staff);
        }

        // 射线类型：右键开始/停止引导（灵魂消耗在 castBlindVisionFromStaff 内部处理）
        if (type == ShadowFocusItem.FocusType.BLIND_VISION) {
            if (!level.isClientSide()) {
                FocusSpellLogic.castBlindVisionFromStaff(level, player, staff);
            }
            return InteractionResultHolder.sidedSuccess(staff, level.isClientSide());
        }

        // 其他聚晶：FromSpell 版本内部已处理灵魂消耗
        if (!level.isClientSide()) {
            switch (type) {
                case ROTTEN_SOIL:
                    FocusSpellLogic.castRottenSoilFromSpell(level, player);
                    break;
                case SOUL_BIND:
                    FocusSpellLogic.castSoulBindFromSpell(level, player);
                    break;
                case WIND_STEAL:
                    FocusSpellLogic.castWindStealFromSpell(level, player);
                    break;
                case SHADOW_SHIELD:
                    FocusSpellLogic.castShadowShieldFromSpell(level, player);
                    break;
                case SHADOW_SLAVE:
                    FocusSpellLogic.castShadowSlaveFromSpell(level, player);
                    break;
            }
        }
        staff.hurtAndBreak(1, player, p -> p.broadcastBreakEvent(hand));
        return InteractionResultHolder.sidedSuccess(staff, level.isClientSide());
    }

    // ==================== 工具方法 ====================

    @Override
    public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        return slotChanged;
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        if (isOverloaded(stack)) {
            tooltip.add(Component.translatable("tooltip.etbw2.staff.overloaded")
                    .withStyle(s -> s.withColor(0xFF4444)));
        } else {
            tooltip.add(Component.translatable("tooltip.etbw2.staff.normal")
                    .withStyle(s -> s.withColor(0x888888)));
        }

        if (hasStoredFocus(stack)) {
            ItemStack focus = getStoredFocus(stack);
            tooltip.add(Component.translatable("tooltip.etbw2.staff.focus_stored",
                            focus.getHoverName())
                    .withStyle(s -> s.withColor(0xCC88FF)));
        }

        tooltip.add(Component.translatable("tooltip.etbw2.staff.usage")
                .withStyle(s -> s.withColor(0x666666)));

        super.appendHoverText(stack, level, tooltip, flag);
    }
}
