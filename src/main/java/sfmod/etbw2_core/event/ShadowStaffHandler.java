package sfmod.etbw2_core.event;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * 暗影仪式法杖处理器（不依赖 Goety）
 * <p>
 * 通过 NBT 检测 Goety 联动物品：
 * - "Overloaded" NBT → 法杖过载状态
 * <p>
 * 注意：绝视聚晶已移除移动/跳跃/左键锁定，玩家可在射线引导期间自由移动和转动视角。
 */
public class ShadowStaffHandler {

    // ===== 辅助方法 =====

    /** 检查玩家手持法杖是否处于过载状态（通过 "Overloaded" NBT 标签，无需类引用） */
    public static boolean isPlayerOverloaded(Player player) {
        for (var hand : net.minecraft.world.InteractionHand.values()) {
            ItemStack stack = player.getItemInHand(hand);
            if (stack.hasTag() && stack.getTag().getBoolean("Overloaded")) {
                return true;
            }
        }
        return false;
    }

    /** 获取玩家过载法杖（可能为 ItemStack.EMPTY） */
    public static ItemStack getOverloadStaff(Player player) {
        for (var hand : net.minecraft.world.InteractionHand.values()) {
            ItemStack stack = player.getItemInHand(hand);
            if (stack.hasTag() && stack.getTag().getBoolean("Overloaded")) {
                return stack;
            }
        }
        return ItemStack.EMPTY;
    }
}
