package sfmod.etbw2_core.container;

import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import sfmod.etbw2_core.init.ModMenuTypes;
import sfmod.etbw2_core.item.ShadowMagicCoreItem;

/**
 * 暗影储存器 GUI 菜单
 * 仅 1 个槽位，只接受「渊影魔能核心」（{@link ShadowMagicCoreItem}，V2.1.0 起接替暗影能量场供能）。
 */
public class ShadowContainerMenu extends AbstractContainerMenu {

    private final Container container;

    public ShadowContainerMenu(int id, Inventory playerInv) {
        this(id, playerInv, new SimpleContainer(1));
    }

    public ShadowContainerMenu(int id, Inventory playerInv, Container container) {
        super(ModMenuTypes.SHADOW_CONTAINER.get(), id);
        this.container = container;
        container.startOpen(playerInv.player);

        // 渊影魔能核心槽位 (x=80, y=35)
        this.addSlot(new Slot(container, 0, 80, 35) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return stack.getItem() instanceof ShadowMagicCoreItem;
            }

            @Override
            public int getMaxStackSize() {
                return 1;
            }
        });

        // 玩家物品栏 3行×9列
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                this.addSlot(new Slot(playerInv, col + row * 9 + 9, 8 + col * 18, 84 + row * 18));
            }
        }
        // 玩家快捷栏
        for (int col = 0; col < 9; col++) {
            this.addSlot(new Slot(playerInv, col, 8 + col * 18, 142));
        }
    }

    @Override
    public ItemStack quickMoveStack(Player player, int slotIndex) {
        ItemStack result = ItemStack.EMPTY;
        Slot slot = this.slots.get(slotIndex);
        if (slot.hasItem()) {
            ItemStack stack = slot.getItem();
            result = stack.copy();
            if (slotIndex == 0) {
                // 从祭坛槽位移到玩家物品栏
                if (!this.moveItemStackTo(stack, 1, 37, true)) return ItemStack.EMPTY;
            } else {
                // 从玩家物品栏移到祭坛槽位
                if (stack.getItem() instanceof ShadowMagicCoreItem) {
                    if (!this.moveItemStackTo(stack, 0, 1, false)) return ItemStack.EMPTY;
                } else {
                    return ItemStack.EMPTY;
                }
            }
            if (stack.isEmpty()) slot.set(ItemStack.EMPTY);
            else slot.setChanged();
        }
        return result;
    }

    @Override
    public boolean stillValid(Player player) {
        return container.stillValid(player);
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        container.stopOpen(player);
    }
}
