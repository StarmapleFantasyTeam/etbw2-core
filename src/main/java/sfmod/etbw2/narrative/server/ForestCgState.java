package sfmod.etbw2.narrative.server;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * forestcg「每存档只播一次」标记（持久化于主世界 dimension data）。
 *
 * <p>存档首次进入 {@code shadowlands:shadow_forest} 维度时播放暗影森林初见 CG
 * （前行 8 格 + 53 秒运镜 + 主题曲 + 章节标题卡）；成功完成（含跳过）后写入标记，
 * 之后进入该维度不再触发。演出中途异常中止不写标记，可重新触发。</p>
 */
public final class ForestCgState extends SavedData {

    private static final String DATA_NAME = "etbw2_forestcg";

    private boolean played;

    public static ForestCgState get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                ForestCgState::load, ForestCgState::new, DATA_NAME);
    }

    public boolean isPlayed() {
        return played;
    }

    public void markPlayed() {
        played = true;
        setDirty();
    }

    /** 重置标记（{@code /etbw2 reset_cg forestcg}）：清掉「已播放」，下次进入维度可重新触发。 */
    public void reset() {
        played = false;
        setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putBoolean("played", played);
        return tag;
    }

    public static ForestCgState load(CompoundTag tag) {
        ForestCgState state = new ForestCgState();
        state.played = tag.getBoolean("played");
        return state;
    }
}
