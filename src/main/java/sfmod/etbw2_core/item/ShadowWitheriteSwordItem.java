package sfmod.etbw2_core.item;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.Tiers;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.fml.ModList;
import sfmod.etbw2_core.config.ModConfigs;
import sfmod.etbw2_core.init.ModItems;

/**
 * 暗影凋灵剑（Shadow Wither Sword）—— 由原「暗影凋灵剑」与「暗影凋零剑」合并而成的单一物品。
 * 物品 ID 固定为 {@code etbw2:shadow_witherite_sword}，命名统一为「暗影凋灵剑」。
 * <p>
 * 合并后保留两版剑的全部能力与效果（无削弱、无遗漏）：
 * <ul>
 *   <li><b>渊影球拦截</b>：唯一能够拦截并摧毁 BOSS「渊影球」的武器
 *       （拦截逻辑位于 {@code AbyssalOrbProjectile#hurt}，仅当玩家主手/副手持此剑攻击渊影球时才生效）。
 *       其余剑与任何来源均无法摧毁渊影球，渊影球会继续追踪目标玩家。</li>
 *   <li><b>暗影之日加成</b>：在「暗影之日」下攻击怪物，额外附加 {@code sword_shadow_day_bonus} 点魔法伤害
 *       （无视常规防护）。</li>
 *   <li><b>击杀回血</b>：击杀怪物时立即恢复 {@code sword_kill_heal} 点生命（可与其他效果并存）。</li>
 *   <li><b>击杀修复</b>：击杀 {@code etbw2:shadow_mobs} 标签内怪物时自动修复 {@code sword_kill_repair} 点耐久
 *       （可与其他自动修复叠加）。</li>
 *   <li><b>击杀反伤</b>：击杀时有 {@code sword_reflect_chance} 概率附加 {@code sword_reflect_damage} 点暗影伤害（自我），
 *       穿着完整暗影甲壳套装时可被完全免疫。</li>
 *   <li><b>套装联动</b>：穿着全套暗影甲壳护甲时，用此剑攻击任意生物，为被攻击者附加 10 秒「暗影腐蚀」，
 *       并按本次造成伤害量的 1/2 比例回复玩家生命（可与吸血类附魔叠加）。</li>
 * </ul>
 * 注：除「暗影之日加成」外的击杀相关逻辑（回血/修复/反伤/套装联动）均在 {@code ModEvents} 中处理，
 * 此处仅负责暗影之日的额外伤害。
 * <p>
 * 合并后数值（来自两版剑的取舍，由用户指定）：基础攻击伤害 12，最大耐久 3800。
 */
public class ShadowWitheriteSwordItem extends SwordItem {

    public ShadowWitheriteSwordItem(Item.Properties properties) {
        // 下界合金级（与原两版同级）；基础攻击伤害 12、攻击速度 -2.4F 由用户指定
        super(Tiers.NETHERITE, 12, -2.4F, properties);
    }

    @Override
    public int getMaxDamage(ItemStack stack) {
        return 3800;
    }

    @Override
    public boolean isValidRepairItem(ItemStack toRepair, ItemStack repair) {
        return repair.is(ModItems.SHADOW_WITHERITE.get()) || super.isValidRepairItem(toRepair, repair);
    }

    @Override
    public boolean hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        if (!target.level().isClientSide()
                && attacker instanceof Player player
                && target instanceof Monster
                && isShadowDayActive((ServerLevel) target.level())) {
            // 暗影之日下攻击怪物，额外造成固定伤害（魔法伤害，无视常规防护）
            target.hurt(player.damageSources().indirectMagic(player, player),
                    ModConfigs.SWORD_SHADOW_DAY_BONUS.get().floatValue());
        }
        return super.hurtEnemy(stack, target, attacker);
    }

    /**
     * 检测当前维度是否处于「暗影之日」（来自 shadow_fog 模组的 Shadow Sun 事件）。
     * 通过反射调用以避免硬依赖；若 shadow_fog 未加载则恒为 false。
     */
    private static boolean isShadowDayActive(ServerLevel level) {
        if (!ModList.get().isLoaded("shadow_fog")) return false;
        try {
            Class<?> cls = Class.forName("sfmod.shadow_fog.event.ShadowSunEventHandler");
            java.lang.reflect.Method m = cls.getMethod("isShadowSunActive", ServerLevel.class);
            return (boolean) m.invoke(null, level);
        } catch (Exception ignored) {
            return false;
        }
    }
}
