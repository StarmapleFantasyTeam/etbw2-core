package sfmod.etbw2.narrative.server;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * plot1cg「每存档只播一次」标记（持久化于主世界 dimension data）。
 */
public final class Plot1cgState extends SavedData {

    private static final String DATA_NAME = "etbw2_plot1cg";

    private boolean played;

    public static Plot1cgState get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                Plot1cgState::load, Plot1cgState::new, DATA_NAME);
    }

    public boolean isPlayed() {
        return played;
    }

    public void markPlayed() {
        played = true;
        setDirty();
    }

    /** 重置标记（{@code /etbw2 reset_cg plot1cg}）：清掉「已播放」，下次击杀蜂后可重新触发。 */
    public void reset() {
        played = false;
        setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putBoolean("played", played);
        return tag;
    }

    public static Plot1cgState load(CompoundTag tag) {
        Plot1cgState state = new Plot1cgState();
        state.played = tag.getBoolean("played");
        return state;
    }
}
