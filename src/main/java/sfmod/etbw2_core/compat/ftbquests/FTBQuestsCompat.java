package sfmod.etbw2_core.compat.ftbquests;

import dev.ftb.mods.ftbquests.api.FTBQuestsAPI;
import dev.ftb.mods.ftbquests.quest.Quest;
import dev.ftb.mods.ftbquests.quest.ServerQuestFile;
import dev.ftb.mods.ftbquests.quest.TeamData;
import net.minecraft.world.entity.player.Player;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.config.ModConfigs;

import java.util.ArrayList;
import java.util.List;

/**
 * FTB Quests 兼容层（可选依赖）。
 * <p>
 * 当玩家所在队伍完成配置中指定任务（{@code ftbquests.unlock_quest_ids}）的任意一个时，
 * 解锁「渊影·黯噬巨魔」的最终召唤条件，等价于击杀全部 {@code etbw2:shadow_boss} 标签实体。
 * <p>
 * 该类的所有 FTB Quests 引用仅在 ftbquests 模组已加载时被调用，
 * 因此未安装 ftbquests 时此类不会被加载，不会触发 NoClassDefFoundError。
 */
public final class FTBQuestsCompat {

    private FTBQuestsCompat() {
    }

    /**
     * 查询指定玩家所在队伍是否已完成任意一个配置中的解锁任务。
     * 任何异常（FTB Quests 未初始化 / API 版本差异 / 玩家无队伍 / 配置无效）均安全返回 false，
     * 由调用方回退到原有的 shadow_boss 击杀进度判定。
     */
    public static boolean isBossSummonUnlocked(Player player) {
        if (!ModConfigs.FTB_UNLOCK_ENABLED.get()) return false;
        List<Long> ids = parseQuestIds();
        if (ids.isEmpty()) return false;
        try {
            var file = FTBQuestsAPI.api().getQuestFile(false);
            if (!(file instanceof ServerQuestFile sqf)) return false;
            TeamData team = TeamData.get(player);
            if (team == null) return false;
            for (long id : ids) {
                Quest quest = sqf.getQuest(id);
                if (quest != null && team.isCompleted(quest)) {
                    return true;
                }
            }
            return false;
        } catch (Throwable t) {
            ShadowLoom.LOGGER.debug("FTBQuests 解锁查询失败: {}", t.getMessage());
            return false;
        }
    }

    /** 将配置中的十六进制任务 ID 字符串解析为 long 列表（忽略无效项） */
    private static List<Long> parseQuestIds() {
        List<Long> result = new ArrayList<>();
        for (String raw : ModConfigs.FTB_UNLOCK_QUEST_IDS.get()) {
            if (raw == null) continue;
            String s = raw.trim();
            if (s.isEmpty()) continue;
            try {
                result.add(Long.parseLong(s, 16));
            } catch (NumberFormatException e) {
                ShadowLoom.LOGGER.warn("FTB Quests 解锁任务 ID 无效（需十六进制）: {}", s);
            }
        }
        return result;
    }
}
