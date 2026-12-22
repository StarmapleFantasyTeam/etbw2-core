package sfmod.etbw2_core.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import sfmod.etbw2_core.container.ShadowContainerMenu;
import sfmod.etbw2_core.init.ModBlockEntities;
import sfmod.etbw2_core.item.ShadowMagicCoreItem;

/**
 * 暗影储存器方块实体
 * 仅 1 个槽位，只接受「渊影魔能核心」。
 * <p>
 * V2.1.0：能量来源由「暗影能量场」改为「渊影魔能核心」（全部能量 NBT 已迁移至核心）。
 */
public class ShadowContainerBlockEntity extends BaseContainerBlockEntity implements WorldlyContainer {

    private static final int SLOT_COUNT = 1;
    private NonNullList<ItemStack> items = NonNullList.withSize(SLOT_COUNT, ItemStack.EMPTY);

    private int openCount = 0;

    public ShadowContainerBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.SHADOW_CONTAINER.get(), pos, state);
    }

    // ========== 容器接口 ==========

    @Override
    public int getContainerSize() {
        return SLOT_COUNT;
    }

    @Override
    public boolean isEmpty() {
        return items.get(0).isEmpty();
    }

    @Override
    public ItemStack getItem(int slot) {
        return items.get(slot);
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        ItemStack result = ContainerHelper.removeItem(items, slot, amount);
        if (!result.isEmpty()) setChanged();
        return result;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        return ContainerHelper.takeItem(items, slot);
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        items.set(slot, stack);
        if (stack.getCount() > getMaxStackSize()) stack.setCount(getMaxStackSize());
        setChanged();
    }

    @Override
    public int getMaxStackSize() {
        return 1;
    }

    @Override
    public boolean stillValid(Player player) {
        if (level == null || level.getBlockEntity(worldPosition) != this) return false;
        return player.distanceToSqr(worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5) <= 64.0;
    }

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        return stack.getItem() instanceof ShadowMagicCoreItem;
    }

    @Override
    public void clearContent() {
        items.clear();
        setChanged();
    }

    @Override
    protected Component getDefaultName() {
        return Component.translatable("block.etbw2.shadow_container");
    }

    @Override
    protected AbstractContainerMenu createMenu(int id, Inventory inventory) {
        return new ShadowContainerMenu(id, inventory, this);
    }

    // ========== WorldlyContainer ==========

    @Override
    public int[] getSlotsForFace(Direction side) {
        return new int[]{0};
    }

    @Override
    public boolean canPlaceItemThroughFace(int slot, ItemStack stack, Direction dir) {
        return canPlaceItem(slot, stack);
    }

    @Override
    public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction dir) {
        return true;
    }

    // ========== NBT ==========

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        items = NonNullList.withSize(SLOT_COUNT, ItemStack.EMPTY);
        ContainerHelper.loadAllItems(tag, items);
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        ContainerHelper.saveAllItems(tag, items);
    }

    @Override
    public CompoundTag getUpdateTag() {
        CompoundTag tag = super.getUpdateTag();
        ContainerHelper.saveAllItems(tag, items);
        return tag;
    }

    @Nullable
    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    // ========== 工具方法 ==========

    /** 获取储存的核心物品（可能为空） */
    public ItemStack getEnergyField() {
        return items.get(0);
    }

    /** 消耗核心能量以执行仪式，返回是否成功 */
    public boolean tryConsumeRitualEnergy() {
        ItemStack stack = getEnergyField();
        if (stack.isEmpty() || !(stack.getItem() instanceof ShadowMagicCoreItem)) return false;
        if (!ShadowMagicCoreItem.hasEnoughEnergy(stack)) return false;
        return ShadowMagicCoreItem.consumeEnergy(stack,
                sfmod.etbw2_core.config.ModConfigs.ENERGY_RITUAL_COST.get());
    }

    /** 获取当前能量值（上限由配置决定，默认 100） */
    public int getEnergyAmount() {
        ItemStack stack = getEnergyField();
        if (stack.isEmpty()) return -1; // 无物品
        return ShadowMagicCoreItem.getEnergy(stack);
    }

    public NonNullList<ItemStack> getInventory() {
        return items;
    }

    // ========== Tick ==========

    public static void serverTick(Level level, BlockPos pos, BlockState state, ShadowContainerBlockEntity be) {
        // 目前无需每Tick逻辑，预留扩展
    }

    // ========== 容器开放计数 ==========

    @Override
    public void startOpen(Player player) {
        if (!remove && !player.isSpectator()) {
            openCount++;
            if (openCount == 1) {
                // 首次被打开
            }
        }
    }

    @Override
    public void stopOpen(Player player) {
        if (!remove && !player.isSpectator()) {
            openCount--;
            if (openCount <= 0) {
                openCount = 0;
            }
        }
    }
}
