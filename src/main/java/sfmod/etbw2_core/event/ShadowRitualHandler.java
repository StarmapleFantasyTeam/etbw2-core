package sfmod.etbw2_core.event;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.block.ShadowContainerBlockEntity;
import sfmod.etbw2_core.config.ModConfigs;
import sfmod.etbw2_core.init.ModBlocks;

/**
 * Goety 暗影仪式处理器
 * 拦截黑暗祭坛仪式，增加暗影能量判定。
 *
 * 由于 Goety 是可选依赖，此类通过反射/事件间接与 Goety 交互。
 * 实际仪式判定通过 KubeJS Goety 事件或 Goety API 实现。
 *
 * 核心逻辑：
 * 1. Goety 基础判定通过
 * 2. 检查 5 格内是否有暗影储存器
 * 3. 检查储存器内能量场能量是否 ≥ 5
 * 4. 全部通过 → 消耗5点能量 → 执行仪式
 */
public class ShadowRitualHandler {

    /**
     * 在 Goety 黑暗祭坛 5 格范围内查找暗影储存器
     * @return 找到的储存器方块位置，未找到返回 null
     */
    public static BlockPos findShadowContainer(Level level, BlockPos altarPos) {
        int range = ModConfigs.CONTAINER_MAX_RANGE.get();
        BlockPos.MutableBlockPos mPos = new BlockPos.MutableBlockPos();
        for (int x = -range; x <= range; x++) {
            for (int y = -1; y <= 1; y++) {
                for (int z = -range; z <= range; z++) {
                    mPos.set(altarPos.getX() + x, altarPos.getY() + y, altarPos.getZ() + z);
                    if (level.getBlockState(mPos).is(ModBlocks.SHADOW_CONTAINER.get())) {
                        // 仅检查水平距离（x,z）
                        double dist = Math.sqrt(x * x + z * z);
                        if (dist <= range) {
                            return mPos.immutable();
                        }
                    }
                }
            }
        }
        return null;
    }

    /**
     * 完整的仪式能量判定（供 KubeJS 调用）：
     * @param level    世界
     * @param altarPos 黑暗祭坛位置
     * @return 是否满足能量条件
     */
    public static RitualCheckResult checkRitualEnergy(Level level, BlockPos altarPos) {
        BlockPos containerPos = findShadowContainer(level, altarPos);
        if (containerPos == null) {
            return RitualCheckResult.fail("message.etbw2.ritual.no_container");
        }

        BlockEntity be = level.getBlockEntity(containerPos);
        if (!(be instanceof ShadowContainerBlockEntity container)) {
            return RitualCheckResult.fail("message.etbw2.ritual.no_container");
        }

        ItemStack energyField = container.getEnergyField();
        if (energyField.isEmpty()) {
            return RitualCheckResult.fail("message.etbw2.ritual.no_energy_source");
        }

        int energy = container.getEnergyAmount();
        if (energy < ModConfigs.ENERGY_RITUAL_COST.get()) {
            return RitualCheckResult.fail("message.etbw2.ritual.energy_low", energy);
        }

        // 消耗能量
        boolean consumed = container.tryConsumeRitualEnergy();
        if (!consumed) {
            return RitualCheckResult.fail("message.etbw2.ritual.energy_low", energy);
        }

        return RitualCheckResult.success(containerPos, container);
    }

    /**
     * 仪式判定结果
     */
    public static class RitualCheckResult {
        public final boolean success;
        public final String messageKey;
        public final Object[] messageArgs;
        public final BlockPos containerPos;
        public final ShadowContainerBlockEntity container;

        private RitualCheckResult(boolean success, String msgKey, BlockPos pos,
                                   ShadowContainerBlockEntity be, Object... args) {
            this.success = success;
            this.messageKey = msgKey;
            this.messageArgs = args;
            this.containerPos = pos;
            this.container = be;
        }

        public static RitualCheckResult success(BlockPos pos, ShadowContainerBlockEntity be) {
            return new RitualCheckResult(true, null, pos, be);
        }

        public static RitualCheckResult fail(String key, Object... args) {
            return new RitualCheckResult(false, key, null, null, args);
        }

        public Component getMessage() {
            return Component.translatable(messageKey, messageArgs);
        }
    }

    // ========== KubeJS 桥接入口 ==========

    /**
     * 由 KubeJS Goety 事件调用的仪式入口
     * 在 registerRitual / modifyRitual 的 setOnFinish 回调中调用此方法。
     *
     * 使用示例（KubeJS）：
     * GoetyEvents.registerRitual('shadow_staff_ritual', e => {
     *     e.setJeiIcon('etbw2:shadow_staff');
     *     e.setOnFinish((ritual, event) => {
     *         let result = Java.loadClass('sfmod.etbw2_core.event.ShadowRitualHandler')
     *             .getStaticMethod('checkRitualEnergy', Level, BlockPos);
     *         let check = result.invoke(event.level, event.pos);
     *         if (!check.success) {
     *             event.player.sendSystemMessage(check.getMessage());
     *             event.setCanceled(true);
     *         }
     *     });
     * });
     */
}
