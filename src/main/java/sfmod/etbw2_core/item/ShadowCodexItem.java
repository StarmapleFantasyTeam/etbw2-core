package sfmod.etbw2_core.item;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import sfmod.etbw2_core.ShadowLoom;

import java.lang.reflect.Method;

/**
 * 《暗影手册》——探光2 暗影灾变官方图鉴（Patchouli 数据驱动书，book id: {@code etbw2:shadow_manual}）。
 *
 * <p>帕秋莉手册（Patchouli）为<b>可选依赖</b>：未安装时物品仍可持有，右键仅提示需要 Patchouli，绝不崩溃。
 * 打开逻辑全程反射调用 {@code PatchouliAPI.get().openBookGUI(ServerPlayer, ResourceLocation)}，
 * 编译期不依赖 Patchouli 的任何类。</p>
 *
 * <p><b>反射注意（1.20.1-85 实测踩坑）</b>：{@code openBookGUI} 定义在
 * {@code PatchouliAPI$IPatchouliAPI} 接口上，外壳类 {@code PatchouliAPI} 只有静态 {@code get()}。
 * 若在外壳类上 {@code getMethod} 会抛 {@link NoSuchMethodException}——日志表现为
 * 「《暗影手册》打开失败」。因此这里先经外壳类取实例，再经接口类查方法。</p>
 */
public class ShadowCodexItem extends Item {

    /** 《暗影手册》的 Patchouli book id（book.json 位于 data/etbw2/patchouli_books/shadow_manual）。 */
    public static final ResourceLocation BOOK_ID = new ResourceLocation(ShadowLoom.MODID, "shadow_manual");

    private static final String PATCHOULI_SHELL = "vazkii.patchouli.api.PatchouliAPI";
    private static final String PATCHOULI_IFACE = "vazkii.patchouli.api.PatchouliAPI$IPatchouliAPI";

    public ShadowCodexItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
            if (openPatchouliBook(serverPlayer, BOOK_ID)) {
                level.playSound(null, serverPlayer.blockPosition(),
                        SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 1.0F, 1.0F);
                return InteractionResultHolder.success(stack);
            }
            if (isPatchouliLoaded()) {
                serverPlayer.sendSystemMessage(Component.literal(
                        "§c《暗影手册》打开失败，请检查帕秋莉手册 (Patchouli) 是否正常运行。"));
            } else {
                serverPlayer.sendSystemMessage(Component.literal(
                        "§c需要安装 §d帕秋莉手册 §c(Patchouli) 才能阅览《暗影手册》。"));
            }
        }
        return InteractionResultHolder.success(stack);
    }

    private static boolean isPatchouliLoaded() {
        try {
            Class.forName(PATCHOULI_SHELL);
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    /**
     * 反射调用 Patchouli 打开书界面。成功返回 true；Patchouli 未安装或任何异常返回 false。
     */
    private static boolean openPatchouliBook(ServerPlayer player, ResourceLocation bookId) {
        try {
            Class<?> shellClass = Class.forName(PATCHOULI_SHELL);
            Object api = shellClass.getMethod("get").invoke(null);
            Class<?> ifaceClass = Class.forName(PATCHOULI_IFACE);
            Method open = ifaceClass.getMethod("openBookGUI", ServerPlayer.class, ResourceLocation.class);
            open.invoke(api, player, bookId);
            return true;
        } catch (Throwable t) {
            ShadowLoom.LOGGER.warn("[shadow_manual] failed to open patchouli book '{}': {}", bookId, t.toString());
            return false;
        }
    }
}
