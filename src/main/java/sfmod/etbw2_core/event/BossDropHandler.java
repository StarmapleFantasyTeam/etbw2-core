package sfmod.etbw2_core.event;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.init.ModItems;

/**
 * BOSS 固定掉落补充（2.1.1 增量）。
 *
 * <p>通过 Forge 事件在实体原有战利品之上「追加」固定掉落，不覆盖、不修改
 * shadowlands 的原生 loot table，因此既不会丢失原掉落，也不会因多模组
 * 提供同名 {@code data/shadowlands/loot_tables/...} 而产生加载顺序冲突。</p>
 *
 * <p>按<strong>实体注册名字符串</strong>匹配，不引用 shadowlands 的任何类：
 * 未安装 shadowlands 时这些实体根本不存在，处理器自然休眠，无硬依赖、
 * 无 {@code NoClassDefFoundError} 风险。</p>
 *
 * <p>当前规则：</p>
 * <ul>
 *   <li>{@code shadowlands:ascendant_star_stage_5}（昇星 · 最终阶段）
 *       → 固定 1 个 {@code etbw2:shadow_energy_field}（暗影能量场）。
 *       昇星共 5 个独立阶段实体，1~4 阶段死亡时由 procedure 切换下一阶段，
 *       仅 stage_5 是终点、走标准战利品流程，故以此作为「最终阶段」判定。</li>
 * </ul>
 *
 * <p>厄星（{@code shadowlands:doom_star}）的渊影之星由
 * {@code etbw2_narrative} 的 {@code DoomStarKillHandler} 以「击杀奖励」形式
 * 发到玩家背包，本处理器<strong>不重复发放</strong>，避免一次击杀产出 2 个。</p>
 */
@Mod.EventBusSubscriber(modid = ShadowLoom.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class BossDropHandler {

    /** 昇星最终阶段实体 id（shadowlands 4.0.2）。 */
    private static final ResourceLocation ASCENDANT_STAR_FINAL =
            new ResourceLocation("shadowlands", "ascendant_star_stage_5");

    private BossDropHandler() {
    }

    @SubscribeEvent
    public static void onLivingDrops(LivingDropsEvent event) {
        LivingEntity entity = event.getEntity();
        if (entity.level().isClientSide()) {
            return;
        }
        // 常量在前，getKey 返回 null 时也能安全比较
        ResourceLocation id = ForgeRegistries.ENTITY_TYPES.getKey(entity.getType());
        if (!ASCENDANT_STAR_FINAL.equals(id)) {
            return;
        }

        // 固定 1 个，追加进原掉落集合；不改 shadowlands 原生战利品表
        ItemStack stack = new ItemStack(ModItems.SHADOW_ENERGY_FIELD.get(), 1);
        ItemEntity drop = new ItemEntity(entity.level(),
                entity.getX(), entity.getY(), entity.getZ(), stack);
        drop.setDefaultPickUpDelay();
        event.getDrops().add(drop);

        ShadowLoom.LOGGER.info("[bossdrop] 昇星最终阶段被击杀，固定追加 1 个暗影能量场");
    }
}
