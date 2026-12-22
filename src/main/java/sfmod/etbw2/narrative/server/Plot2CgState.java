package sfmod.etbw2.narrative.server;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * plot2cg「每存档只播一次」标记（持久化于主世界 dimension data）。
 *
 * <p>plot2 软依赖 cataclysm（灾变），在整合包内 cataclysm 已预配置，剧情完整；
 * cataclysm 缺失时整章删减、不触发。成功完成（含跳过）后写入标记，之后不再触发。
 * 演出中途异常中止不写标记，可重新触发。</p>
 */
public final class Plot2CgState extends SavedData {

    private static final String DATA_NAME = "etbw2_plot2cg";

    private boolean played;

    public static Plot2CgState get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                Plot2CgState::load, Plot2CgState::new, DATA_NAME);
    }

    public boolean isPlayed() {
        return played;
    }

    public void markPlayed() {
        played = true;
        setDirty();
    }

    /** 重置标记（{@code /etbw2 reset_cg plot2cg}）：清掉「已播放」，下次到达节点可重新触发。 */
    public void reset() {
        played = false;
        setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putBoolean("played", played);
        return tag;
    }

    public static Plot2CgState load(CompoundTag tag) {
        Plot2CgState state = new Plot2CgState();
        state.played = tag.getBoolean("played");
        return state;
    }
}
