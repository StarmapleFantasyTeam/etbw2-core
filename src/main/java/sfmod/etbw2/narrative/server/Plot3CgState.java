package sfmod.etbw2.narrative.server;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * plot3cg「每存档只播一次」标记（持久化于主世界 dimension data）。
 *
 * <p>plot3 软依赖 deeperdarker（幽邃黑暗），在整合包内已预配置，剧情完整；
 * deeperdarker 缺失时整章删减、不触发。由 cataclysm BOSS 击杀触发，叙述 deeperdarker 维度。
 * 成功完成（含跳过）后写入标记，之后不再触发。演出中途异常中止不写标记，可重新触发。</p>
 */
public final class Plot3CgState extends SavedData {

    private static final String DATA_NAME = "etbw2_plot3cg";

    private boolean played;

    public static Plot3CgState get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                Plot3CgState::load, Plot3CgState::new, DATA_NAME);
    }

    public boolean isPlayed() {
        return played;
    }

    public void markPlayed() {
        played = true;
        setDirty();
    }

    /** 重置标记（{@code /etbw2 reset_cg plot3cg}）：清掉「已播放」，下次到达节点可重新触发。 */
    public void reset() {
        played = false;
        setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putBoolean("played", played);
        return tag;
    }

    public static Plot3CgState load(CompoundTag tag) {
        Plot3CgState state = new Plot3CgState();
        state.played = tag.getBoolean("played");
        return state;
    }
}
