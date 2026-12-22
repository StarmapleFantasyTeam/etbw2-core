package sfmod.etbw2_core.event;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.init.ModItems;
import sfmod.etbw2_core.item.ShadowCodexItem;

/**
 * 首次进入世界（存档级，每玩家一次）自动获得《暗影手册》，便于生存模式玩家查阅。
 * 赠书标记写入 {@link net.minecraft.world.entity.player.Player#PERSISTED_NBT_TAG}，
 * 死亡重生不重复赠送。
 */
@Mod.EventBusSubscriber(modid = ShadowLoom.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class CodexGrantHandler {

    private static final String GRANT_FLAG = "etbw2_codex_granted";

    private CodexGrantHandler() {
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return; // 客户端 LocalPlayer 跳过；仅服务端逻辑派发物品
        }
        CompoundTag root = player.getPersistentData();
        CompoundTag persisted = root.getCompound(Player.PERSISTED_NBT_TAG);
        if (persisted.getBoolean(GRANT_FLAG)) {
            return;
        }
        ItemStack codex = new ItemStack(ModItems.SHADOW_CODEX.get());
        if (!player.getInventory().add(codex)) {
            player.drop(codex, false);
        }
        persisted.putBoolean(GRANT_FLAG, true);
        root.put(Player.PERSISTED_NBT_TAG, persisted);
    }
}
