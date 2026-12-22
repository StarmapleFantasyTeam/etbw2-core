package sfmod.etbw2.narrative.server;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * 暗影行者指引对话「每存档只触一次」标记（持久化于主世界 dimension data）。
 *
 * <p>玩家初次进入暗影森林（主题曲 CG 已播）后，<b>空手右击</b> {@code shadowlands:shadow_walker}
 * （暗影行者）会触发一段纯文本指引对话（寻找厄星祭坛 / 虚空宝珠召唤 / 暗影之星掉落 / 暗影能量激活
 * / 暗影之星唤醒 / 虚空升级核心 + plot2 指引）。该对话不涉及任何环境搜寻，且仅首次触发，
 * 触发后写入本标记；之后空手右击不再重复播放。演出中途异常中止不写标记，可重新触发。</p>
 */
public final class ShadowWalkerGuidanceState extends SavedData {

    private static final String DATA_NAME = "etbw2_sw_guidance";

    private boolean shown;

    public static ShadowWalkerGuidanceState get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                ShadowWalkerGuidanceState::load, ShadowWalkerGuidanceState::new, DATA_NAME);
    }

    public boolean isShown() {
        return shown;
    }

    public void markShown() {
        shown = true;
        setDirty();
    }

    /** 重置标记（{@code /etbw2 reset_cg swguidance}）：清掉「已展示」，下次空手右击可重新触发。 */
    public void reset() {
        shown = false;
        setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putBoolean("shown", shown);
        return tag;
    }

    public static ShadowWalkerGuidanceState load(CompoundTag tag) {
        ShadowWalkerGuidanceState state = new ShadowWalkerGuidanceState();
        state.shown = tag.getBoolean("shown");
        return state;
    }
}
