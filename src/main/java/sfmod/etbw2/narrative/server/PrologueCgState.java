package sfmod.etbw2.narrative.server;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * prologuecg「每存档只播一次」标记（持久化于主世界 dimension data）。
 *
 * <p>prologuecg 由玩家首次进入天境维度（{@code aether:the_aether}）触发，
 * 每存档只播一次。成功完成（含跳过）后写入标记，之后不再触发；
 * 演出中途异常中止不写标记，下次进入天境可重新触发。</p>
 */
public final class PrologueCgState extends SavedData {

    private static final String DATA_NAME = "etbw2_prologuecg";

    private boolean played;

    public static PrologueCgState get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                PrologueCgState::load, PrologueCgState::new, DATA_NAME);
    }

    public boolean isPlayed() {
        return played;
    }

    public void markPlayed() {
        played = true;
        setDirty();
    }

    /** 重置标记（{@code /etbw2 reset_cg prologuecg}）：清掉「已播放」，下次进入天境可重新触发。 */
    public void reset() {
        played = false;
        setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putBoolean("played", played);
        return tag;
    }

    public static PrologueCgState load(CompoundTag tag) {
        PrologueCgState state = new PrologueCgState();
        state.played = tag.getBoolean("played");
        return state;
    }
}
