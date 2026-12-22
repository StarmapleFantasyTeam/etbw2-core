package sfmod.etbw2.narrative.server;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;

/**
 * 血红骑士真身（redknightcg）持久化状态（主世界 dimension data）。
 *
 * <ul>
 *   <li>{@code npcUuid} / {@code npcDimension}：击杀假身后原地生成的「真身 NPC」
 *       （复用 {@code shadowlands:the_red_knight} 模型、无 AI、不可攻击）；
 *       剧情结束（RESTORE）即移除并清空。</li>
 *   <li>{@code played}：对话 CG 已完整播放（含跳过）——此后不再生成新真身 NPC。</li>
 * </ul>
 *
 * <p>{@code /etbw2 reset_cg redknightcg}：清 played 标记并移除在场真身 NPC（可重走全流程）。</p>
 */
public final class RedKnightTruthCgState extends SavedData {

    private static final String DATA_NAME = "etbw2_redknightcg";

    private boolean played;
    @Nullable
    private java.util.UUID npcUuid;
    @Nullable
    private ResourceLocation npcDimension;

    public static RedKnightTruthCgState get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                RedKnightTruthCgState::load, RedKnightTruthCgState::new, DATA_NAME);
    }

    public boolean isPlayed() {
        return played;
    }

    public void markPlayed() {
        played = true;
        setDirty();
    }

    @Nullable
    public java.util.UUID getNpcUuid() {
        return npcUuid;
    }

    @Nullable
    public ResourceLocation getNpcDimension() {
        return npcDimension;
    }

    /** 记录在场真身 NPC（UUID + 所在维度）。 */
    public void setNpc(java.util.UUID uuid, ResourceLocation dimension) {
        this.npcUuid = uuid;
        this.npcDimension = dimension;
        setDirty();
    }

    /** 清空真身 NPC 记录（剧情结束移除后）。 */
    public void clearNpc() {
        this.npcUuid = null;
        this.npcDimension = null;
        setDirty();
    }

    /** 重置（{@code /etbw2 reset_cg redknightcg}）。 */
    public void reset() {
        played = false;
        npcUuid = null;
        npcDimension = null;
        setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putBoolean("played", played);
        if (npcUuid != null && npcDimension != null) {
            tag.putUUID("npcUuid", npcUuid);
            tag.putString("npcDimension", npcDimension.toString());
        }
        return tag;
    }

    public static RedKnightTruthCgState load(CompoundTag tag) {
        RedKnightTruthCgState state = new RedKnightTruthCgState();
        state.played = tag.getBoolean("played");
        if (tag.hasUUID("npcUuid")) {
            state.npcUuid = tag.getUUID("npcUuid");
            state.npcDimension = ResourceLocation.tryParse(tag.getString("npcDimension"));
        }
        return state;
    }
}
