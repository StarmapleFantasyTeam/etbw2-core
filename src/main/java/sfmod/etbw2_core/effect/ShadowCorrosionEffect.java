package sfmod.etbw2_core.effect;

import com.armors_api.api.ArmorSetAPI;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import sfmod.etbw2_core.init.ModEffects;
import sfmod.etbw2_core.util.ModDamageSources;

/**
 * 暗影腐蚀 Debuff
 * <p>
 * 效果：每秒造成 [2 × (等级+1)] 暗影伤害（shadow_damnation），无视常规防护。<br>
 * 免疫规则：装备全套暗影护甲（通过 Armors API 套装 "shadow_armors" 识别）可免疫（自动移除效果且不受伤害）。<br>
 * 清除规则：无法通过牛奶/蜂蜜瓶解除，仅能通过 /effect clear 指令强制移除。<br>
 */
public class ShadowCorrosionEffect extends MobEffect {

    /** 暗影护甲在 Armors API 中注册的套装 ID */
    public static final String SHADOW_ARMOR_SET_ID = "shadow_armors";

    public ShadowCorrosionEffect() {
        super(MobEffectCategory.HARMFUL, 0x3D0A5C); // 暗紫色
    }

    @Override
    public void applyEffectTick(LivingEntity entity, int amplifier) {
        // 全套暗影护甲→直接移除，不受伤害
        if (entity instanceof Player player && hasFullShadowArmor(player)) {
            entity.removeEffect(ModEffects.SHADOW_CORROSION.get());
            return;
        }
        // 暗影伤害：每级+2
        float damage = 2.0F * (amplifier + 1);
        entity.hurt(ModDamageSources.shadowDamnation(entity.level(), null), damage);
    }

    @Override
    public boolean isDurationEffectTick(int duration, int amplifier) {
        // 每秒触发一次
        return duration % 20 == 0;
    }

    // === 工具方法 ===

    /**
     * 检查玩家是否装备全套暗影护甲。
     * 通过 Armors API 的 {@link ArmorSetAPI#isWearingSet} 判断，
     * 只有当头盔/胸甲/护腿/靴子四个槽位全部匹配 "shadow_armors" 套装配置时才返回 true。
     * <p>
     * 套装通过 {@code config/armors_api/shadow_armors.json} 定义，或使用
     * {@code /armors_api add shadow_armors all} 命令交互式注册。
     */
    public static boolean hasFullShadowArmor(Player player) {
        return ArmorSetAPI.isWearingSet(player, SHADOW_ARMOR_SET_ID);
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
