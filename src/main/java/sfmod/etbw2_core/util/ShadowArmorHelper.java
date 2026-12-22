package sfmod.etbw2_core.util;

import com.armors_api.api.ArmorSetAPI;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.config.ModConfigs;
import sfmod.etbw2_core.init.ModTags;
import top.theillusivec4.curios.api.CuriosApi;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 暗影甲壳（Shadow Shell）及「暗影免疫套装」的统一判定与免疫机制中枢。
 * <p>
 * 设计要点：
 * <ul>
 *   <li>「暗影免疫套装」= 本模组的 shadow_shell 全套（4 件） OR
 *       Armors API 套装 "shadow_armors"（向后兼容/配置） OR
 *       本模组配置 {@code shadow_shell.immune_armor_items} 中列出的护甲（默认空）。</li>
 *   <li>必须穿满 4 件才可触发免疫；少穿任意一件 → 完全不免疫。</li>
 *   <li>真·暗影伤害（shadow_damnation）：全套且最低耐久 > 阈值 → 完全免疫；
 *       全套但最低耐久 ≤ 阈值 → 减半；未穿全套 → 不免疫。</li>
 *   <li>技能伤害：技能2（幽黯囚笼）完全免疫；技能1/5/其余攻击减半（穿全套时）。</li>
 *   <li>代价：仅在「暗影之日 + 完全免疫暗影伤害」期间，每 5 秒消耗每件护甲
 *       {@code shadow_shell_gear.armor_bonus_durability_per_interval} 点耐久（默认 2），并同步授予力量/抗性提升加成。</li>
 * </ul>
 */
public final class ShadowArmorHelper {

    private ShadowArmorHelper() {
    }

    /** 暗影甲壳 4 件物品的注册名 */
    private static final Set<String> SHADOW_SHELL_IDS = new HashSet<>();

    static {
        SHADOW_SHELL_IDS.add(ShadowLoom.loc("shadow_shell_helmet").toString());
        SHADOW_SHELL_IDS.add(ShadowLoom.loc("shadow_shell_chestplate").toString());
        SHADOW_SHELL_IDS.add(ShadowLoom.loc("shadow_shell_leggings").toString());
        SHADOW_SHELL_IDS.add(ShadowLoom.loc("shadow_shell_boots").toString());
    }

    /** 暗影护符标签（仅对真·暗影伤害提供完全免疫，无耐久代价） */
    private static boolean hasShadowAmulet(Player player) {
        for (var stack : player.getInventory().items) {
            if (stack.is(ModTags.SHADOW_AMULET)) return true;
        }
        return false;
    }

    /** 玩家 4 个护甲槽的物品栈（顺序：靴/护腿/胸甲/头盔，与 Inventory.armor 一致） */
    public static List<ItemStack> getArmorStacks(Player player) {
        return new ArrayList<>(player.getInventory().armor);
    }

    private static String idOf(ItemStack stack) {
        return ForgeRegistries.ITEMS.getKey(stack.getItem()).toString();
    }

    private static boolean matchesAll(List<ItemStack> armor, Set<String> ids) {
        if (ids.isEmpty()) return false;
        for (ItemStack s : armor) {
            if (s.isEmpty() || !ids.contains(idOf(s))) return false;
        }
        return true;
    }

    /** 是否穿着任意「暗影免疫套装」（4 件齐全） */
    public static boolean isWearingShadowImmuneSet(Player player) {
        List<ItemStack> armor = getArmorStacks(player);
        if (armor.size() != 4) return false;
        for (ItemStack s : armor) {
            if (s.isEmpty()) return false;
        }
        // 1) 暗影甲壳全套
        if (matchesAll(armor, SHADOW_SHELL_IDS)) return true;
        // 2) Armors API 套装（向后兼容 + 配置）
        if (ArmorSetAPI.isWearingSet(player, "shadow_armors")) return true;
        // 3) 本模组配置额外护甲
        if (matchesAll(armor, getConfigArmorIds())) return true;
        return false;
    }

    private static Set<String> getConfigArmorIds() {
        Set<String> set = new HashSet<>();
        for (String s : ModConfigs.SHADOW_IMMUNE_ARMORS.get()) {
            set.add(s.trim());
        }
        return set;
    }

    /** 4 件护甲中最低的剩余耐久（任意一件破损/缺失返回 -1） */
    public static int minRemainingDurability(Player player) {
        int min = Integer.MAX_VALUE;
        for (ItemStack s : getArmorStacks(player)) {
            if (s.isEmpty()) return -1;
            int remain = s.getMaxDamage() - s.getDamageValue();
            min = Math.min(min, remain);
        }
        return min == Integer.MAX_VALUE ? -1 : min;
    }

    /**
     * 真·暗影伤害（shadow_damnation）的减免系数：
     * <ul>
     *   <li>护符 → 0（完全免疫）</li>
     *   <li>穿全套且最低耐久 > 阈值 → 0（完全免疫）</li>
     *   <li>穿全套但最低耐久 ≤ 阈值 → 0.5（减半）</li>
     *   <li>未穿全套 → 1.0（不减免）</li>
     * </ul>
     */
    public static float getShadowDamageScale(Player player) {
        if (hasShadowAmulet(player)) return 0.0F;
        if (!isWearingShadowImmuneSet(player)) return 1.0F;
        if (minRemainingDurability(player) > ModConfigs.SHADOW_IMMUNE_DURABILITY_THRESHOLD.get()) {
            return 0.0F;
        }
        return 0.5F;
    }

    /** 是否对真·暗影伤害完全免疫（护符或穿全套且高耐久） */
    public static boolean isFullyImmuneToShadow(Player player) {
        return getShadowDamageScale(player) <= 0.0F;
    }

    /**
     * 读取玩家所穿戴暗影护身符的等级（NBT: AmuletLevel，1~5）。
     * 护身符为 Curios 饰品，通常佩戴于 Curios 槽位；背包主物品栏中的护身符也会被识别。
     * 用于渊影牵引（技能8）的高阶护身符豁免判定。若未穿戴则返回 0。
     */
    public static int getShadowAmuletLevel(Player player) {
        int maxLevel = 0;
        // 1) 背包主物品栏（兼容手持/携带）
        for (var stack : player.getInventory().items) {
            if (!stack.isEmpty() && stack.is(ModTags.SHADOW_AMULET)) {
                maxLevel = Math.max(maxLevel, stack.getOrCreateTag().getInt("AmuletLevel"));
            }
        }
        // 2) Curios 饰品槽（护身符通常佩戴于此）
        try {
            var curiosOpt = CuriosApi.getCuriosInventory(player);
            if (curiosOpt.isPresent()) {
                var handler = curiosOpt.resolve().get();
                var equipped = handler.getEquippedCurios();
                for (int i = 0; i < equipped.getSlots(); i++) {
                    var stack = equipped.getStackInSlot(i);
                    if (!stack.isEmpty() && stack.is(ModTags.SHADOW_AMULET)) {
                        maxLevel = Math.max(maxLevel, stack.getOrCreateTag().getInt("AmuletLevel"));
                    }
                }
            }
        } catch (Throwable ignored) {
            // Curios 未加载时静默跳过
        }
        return maxLevel;
    }

    /**
     * 技能/其余攻击伤害减免系数。
     * @param fullImmune true → 穿全套时完全免疫(0)；false → 穿全套时减半(0.5)
     */
    public static float getSkillScale(Player player, boolean fullImmune) {
        if (!isWearingShadowImmuneSet(player)) return 1.0F;
        return fullImmune ? 0.0F : 0.5F;
    }

    /**
     * 消耗全套护甲各 {@code amount} 点耐久（上限为 maxDamage，不会真正破坏）。
     * 仅在「暗影之日 + 完全免疫暗影伤害」加成生效期间由事件总线调用。
     */
    public static void drainDurability(Player player, int amount) {
        if (amount <= 0) return;
        for (ItemStack s : getArmorStacks(player)) {
            if (s.isEmpty()) continue;
            int newDamage = s.getDamageValue() + amount;
            s.setDamageValue(Math.min(newDamage, s.getMaxDamage()));
        }
    }
}
