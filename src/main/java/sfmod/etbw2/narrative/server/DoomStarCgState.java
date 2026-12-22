package sfmod.etbw2.narrative.server;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * doomstarcg「每存档只播一次」标记（持久化于主世界 dimension data）。
 *
 * <p>存档首次<b>击杀</b> {@code shadowlands:doom_star} 实体后播放厄星击杀过场
 * （玩家叙事四段分镜 + 主题曲 + 三句玩家台词）；成功完成（含跳过）后写入标记，
 * 之后不再触发。演出中途异常中止不写标记，可重新触发。</p>
 */
public final class DoomStarCgState extends SavedData {

    private static final String DATA_NAME = "etbw2_doomstarcg";

    private boolean played;

    public static DoomStarCgState get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                DoomStarCgState::load, DoomStarCgState::new, DATA_NAME);
    }

    public boolean isPlayed() {
        return played;
    }

    public void markPlayed() {
        played = true;
        setDirty();
    }

    /** 重置标记（{@code /etbw2 reset_cg doomstarcg}）：清掉「已播放」，下次击杀厄星可重新触发。 */
    public void reset() {
        played = false;
        setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putBoolean("played", played);
        return tag;
    }

    public static DoomStarCgState load(CompoundTag tag) {
        DoomStarCgState state = new DoomStarCgState();
        state.played = tag.getBoolean("played");
        return state;
    }
}
