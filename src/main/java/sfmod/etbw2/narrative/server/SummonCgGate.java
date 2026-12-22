package sfmod.etbw2.narrative.server;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * B 类「召唤 BOSS 顺切宽幕过场」对 boss_dialogs 台词闸口的专用旁路（2.8.7）。
 *
 * <p>背景：{@code BossDialogEventHandlerMixin} 在任意 narrative 演出期间会把 boss_dialogs
 * 的四类台词（入场 / 死亡 / 技能 / 轮播）在源头全部取消；这服务于 A 类剧情 CG（避免
 * NPC 台词与 CG 字幕层在同一位置重叠）。但 B 类召唤 BOSS 过场要求<b>保留出场台词</b>——
 * 名牌与 entrance.0 同框是演出的一部分，不能取消。</p>
 *
 * <p>做法：B 类会话开始 / 结束时，把参与演出的 BOSS 实体注册名登记进本类。
 * {@link NarrativeCinematicGate#entranceSuppressed()} 读取本表——只要当前有 B 类过场
 * 且该入场台词属于登记的 BOSS，就<b>不取消</b> entrance；其余三类台词仍按旧规则压制。
 * 本类只持注册名（无实体引用、无客户端类），服务端安全，空表时零开销短路。</p>
 */
public final class SummonCgGate {

    /** 当前处于 B 类出场过场、需要保留 entrance 台词的 BOSS 注册名集合。 */
    private static final Set<String> ENTRANCE_KEEP = new LinkedHashSet<>();

    private SummonCgGate() {
    }

    /** B 类过场开始：登记一个需要保留出场台词的 BOSS。可重复登记（幂等）。 */
    public static synchronized void enter(@Nullable String bossId) {
        if (bossId != null && !bossId.isEmpty()) {
            ENTRANCE_KEEP.add(bossId);
        }
    }

    /** B 类过场结束：撤销登记。 */
    public static synchronized void exit(@Nullable String bossId) {
        if (bossId != null) {
            ENTRANCE_KEEP.remove(bossId);
        }
    }

    /** 全部清空（会话异常中止 / 玩家退出时兜底）。 */
    public static synchronized void clear() {
        ENTRANCE_KEEP.clear();
    }

    /** 该 BOSS 的出场台词是否应保留（不被全局闸口取消）。 */
    public static synchronized boolean keepsEntrance(@Nullable String bossId) {
        return bossId != null && ENTRANCE_KEEP.contains(bossId);
    }

    /** 当前是否有任意 B 类出场过场在保留台词。 */
    public static synchronized boolean any() {
        return !ENTRANCE_KEEP.isEmpty();
    }

    /** 只读快照（调试 / 日志用）。 */
    public static synchronized Set<String> snapshot() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(ENTRANCE_KEEP));
    }
}
