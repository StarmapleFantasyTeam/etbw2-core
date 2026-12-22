package sfmod.etbw2.narrative.server;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * plot4cg「每存档只播一次」标记（持久化于主世界 dimension data）。
 *
 * <p>plot4 由 cataclysm 先驱者（默认 {@code cataclysm:harbinger}）的致死伤触发：
 * 拦截死亡、冻结 BOSS 播放濒死过场，结尾真正击杀。成功完成（含跳过）后写入标记，
 * 之后不再触发（已播过的 BOSS 按普通死亡处理）；演出中途异常中止不写标记，可重新触发。</p>
 */
public final class Plot4CgState extends SavedData {

    private static final String DATA_NAME = "etbw2_plot4cg";

    private boolean played;

    public static Plot4CgState get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                Plot4CgState::load, Plot4CgState::new, DATA_NAME);
    }

    public boolean isPlayed() {
        return played;
    }

    public void markPlayed() {
        played = true;
        setDirty();
    }

    /** 重置标记（{@code /etbw2 reset_cg plot4cg}）：清掉「已播放」，下次到达节点可重新触发。 */
    public void reset() {
        played = false;
        setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putBoolean("played", played);
        return tag;
    }

    public static Plot4CgState load(CompoundTag tag) {
        Plot4CgState state = new Plot4CgState();
        state.played = tag.getBoolean("played");
        return state;
    }
}
