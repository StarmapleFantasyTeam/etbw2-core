package sfmod.etbw2.narrative.server;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * hydecg（海德对话 CG）「每存档只播一次」标记（持久化于主世界 dimension data）。
 *
 * <p>hydecg 由玩家右键 {@code arcanmira:serene_hyde}（海德）触发（软依赖 arcanmira）：
 * 成功完成（含跳过）后写入标记，之后右键不再触发；演出中途异常中止不写标记，
 * 可重新触发。{@code /etbw2 reset_cg hydecg} 可重置。</p>
 */
public final class HydeCgState extends SavedData {

    private static final String DATA_NAME = "etbw2_hydecg";

    private boolean played;

    public static HydeCgState get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                HydeCgState::load, HydeCgState::new, DATA_NAME);
    }

    public boolean isPlayed() {
        return played;
    }

    public void markPlayed() {
        played = true;
        setDirty();
    }

    /** 重置标记（{@code /etbw2 reset_cg hydecg}）：清掉「已播放」，下次右键可重新触发。 */
    public void reset() {
        played = false;
        setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putBoolean("played", played);
        return tag;
    }

    public static HydeCgState load(CompoundTag tag) {
        HydeCgState state = new HydeCgState();
        state.played = tag.getBoolean("played");
        return state;
    }
}
