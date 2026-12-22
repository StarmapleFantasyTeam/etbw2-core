package sfmod.etbw2.narrative.server;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashSet;
import java.util.Set;

/**
 * 维度首入 CG / 末影收尾 / plot5cg「每存档只播一次」标记（持久化于主世界 dimension data）。
 *
 * <p>统一存储已播放的 cgId 集合：{@code endcg} / {@code glowshroomcg} / {@code sculkcg} /
 * {@code arcanmiracg} / {@code ender_guarder_spawn} / {@code plot5cg}。成功完成（含跳过）
 * 写入标记，之后不再触发；异常中止不写标记，下次可重新触发。</p>
 */
public final class DimCgState extends SavedData {

    private static final String DATA_NAME = "etbw2_dimcg";

    private final Set<String> played = new HashSet<>();

    public static DimCgState get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                DimCgState::load, DimCgState::new, DATA_NAME);
    }

    public boolean isPlayed(String cgId) {
        return played.contains(cgId);
    }

    public void markPlayed(String cgId) {
        played.add(cgId);
        setDirty();
    }

    /** 重置标记（{@code /etbw2 reset_cg <cgId>} / {@code all}）。 */
    public boolean reset(String cgId) {
        if ("all".equalsIgnoreCase(cgId)) {
            boolean changed = !played.isEmpty();
            played.clear();
            if (changed) {
                setDirty();
            }
            return changed;
        }
        boolean changed = played.remove(cgId);
        if (changed) {
            setDirty();
        }
        return changed;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
        for (String id : played) {
            list.add(net.minecraft.nbt.StringTag.valueOf(id));
        }
        tag.put("played", list);
        return tag;
    }

    public static DimCgState load(CompoundTag tag) {
        DimCgState state = new DimCgState();
        net.minecraft.nbt.ListTag list = tag.getList("played", net.minecraft.nbt.Tag.TAG_STRING);
        for (int i = 0; i < list.size(); i++) {
            state.played.add(list.getString(i));
        }
        return state;
    }
}
