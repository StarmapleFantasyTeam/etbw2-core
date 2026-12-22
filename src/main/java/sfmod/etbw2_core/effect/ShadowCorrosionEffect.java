package sfmod.etbw2_core.effect;

import java.util.UUID;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.init.ModEffects;
import sfmod.etbw2_core.util.ModDamageSources;
import sfmod.etbw2_core.util.ShadowArmorHelper;

/**
 * 暗影腐蚀 Debuff
 * <p>
 * 效果：每秒造成 [1 × (等级+1)] 暗影伤害（shadow_damnation），无视常规防护；<br>
 * 并附带 15% 移速降低，可与幽黯囚笼减速叠加。<br>
 * 免疫规则：暗影护符完全免疫；穿着暗影免疫套装（shadow_shell / 配置套装）时，
 * 剩余耐久 > 阈值完全免疫，否则减半（见 {@link ShadowArmorHelper}）。<br>
 * 清除规则：无法通过牛奶/蜂蜜瓶解除，仅能通过 /effect clear 指令强制移除。<br>
 */
public class ShadowCorrosionEffect extends MobEffect {

    /** 暗影护甲在 Armors API 中注册的套装 ID（向后兼容识别用） */
    public static final String SHADOW_ARMOR_SET_ID = "shadow_armors";

    private static final UUID SLOW_UUID = UUID.fromString("a1b2c3d4-0000-4000-8000-00000000000c");

    public ShadowCorrosionEffect() {
        super(MobEffectCategory.HARMFUL, 0x3D0A5C); // 暗紫色
        // V7：暗影腐蚀附带移速降低（可与幽黯囚笼减速叠加）。
        // 具体数值按等级在 getAttributeModifierValue 中显式指定：I 级 -15%，II 级 -20%。
        this.addAttributeModifier(Attributes.MOVEMENT_SPEED,
                SLOW_UUID.toString(), -0.15,
                AttributeModifier.Operation.MULTIPLY_TOTAL);
    }

    /**
     * V9.3：暗影腐蚀的移速降低非线性（I 级 -15%、II 级 -20%），
     * 覆盖默认的「基数 × (等级+1)」线性缩放（否则 II 级会变成 -30%）。
     */
    @Override
    public double getAttributeModifierValue(int amplifier, AttributeModifier modifier) {
        if (modifier != null && SLOW_UUID.equals(modifier.getId())) {
            return amplifier >= 1 ? -0.20 : -0.15;
        }
        return super.getAttributeModifierValue(amplifier, modifier);
    }

    @Override
    public void applyEffectTick(LivingEntity entity, int amplifier) {
        // 完全免疫（暗影护符 / 暗影免疫套装且高耐久）→ 直接清除，不受伤害
        if (entity instanceof Player player && ShadowArmorHelper.isFullyImmuneToShadow(player)) {
            entity.removeEffect(ModEffects.SHADOW_CORROSION.get());
            return;
        }
        // 暗影伤害：每秒 1 点（V7）；减半/完全免疫由 LivingHurtEvent 内的 ShadowArmorHelper 处理
        float damage = 1.0F * (amplifier + 1);
        entity.hurt(ModDamageSources.shadowDamnation(entity.level(), null), damage);
    }

    @Override
    public boolean isDurationEffectTick(int duration, int amplifier) {
        // 每秒触发一次
        return duration % 20 == 0;
    }

    // === 工具方法 ===

    /**
     * 检查玩家是否穿着任意「暗影免疫套装」（4 件齐全）。
     * 包括本模组 shadow_shell、Armors API 套装 "shadow_armors" 以及配置额外护甲。
     */
    public static boolean hasFullShadowArmor(Player player) {
        return ShadowArmorHelper.isWearingShadowImmuneSet(player);
    }

    /**
     * 创建暗影腐蚀效果实例（自动清空可治愈物品 → 牛奶无法解除）
     */
    public static MobEffectInstance createInstance(int amplifier, int durationTicks) {
        MobEffectInstance instance = new MobEffectInstance(
                ModEffects.SHADOW_CORROSION.get(), durationTicks, amplifier);
        instance.getCurativeItems().clear();
        return instance;
    }
}
