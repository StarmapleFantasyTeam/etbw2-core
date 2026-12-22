package sfmod.etbw2.narrative.cutscene;

import sfmod.etbw2.narrative.client.VisualConfig;

import java.util.Locale;
import java.util.function.Supplier;

/**
 * B 类「召唤 BOSS 顺切宽幕过场」通用模板规格（2.8.7 / 2026-12-15 定案）。
 *
 * <p>本类只定义<b>数据契约与行为开关</b>，不持有任何具体 BOSS 的分镜 / 机位 —— 那些由
 * 后续每个 BOSS 接入时填入各自的 {@code Timeline} + {@code Lines} + 客户端会话。
 * 框架阶段先把「顺切宽幕、固定渐黑渐亮、独立黑幕节点、不可跳过、逐 BOSS 开关、
 * 名牌字幕接口、出场台词保留」七条规则收敛到一处，避免每个 BOSS 各写一套跑偏。</p>
 *
 * <h3>七条模板规则</h3>
 * <ol>
 *   <li><b>顺切宽幕</b>：letterbox 一帧开满 / 一帧收，无 0.3→1.3s 滑入滑出
 *       （{@link #letterboxStyle()} → {@code SEAMLESS}）。</li>
 *   <li><b>固定渐黑渐亮</b>：出场开场固定 0.8s 从黑渐亮、入场收尾固定渐黑
 *       （{@link #REVEAL_SECONDS} / {@link #FADE_OUT_SECONDS}）。</li>
 *   <li><b>独立黑幕节点</b>：分镜切换处的黑幕写进时间轴（{@code blackoutAt/FullAt/EndAt}），
 *       硬切进出、无黑幕滑入过渡（{@link #blackoutStyle()} → {@code HARD_CUT}）。</li>
 *   <li><b>不可跳过</b>：全程长按空格 / 跳过按钮无效（{@link #skippable()} = false，
 *       skipLock 覆盖 0~end）。</li>
 *   <li><b>逐 BOSS 开关</b>：客户端视觉 JSON {@code bossSummonCg.entrance/.death}
 *       按 BOSS 实体注册名单独关闭；缺键默认开（{@link VisualConfig}）。</li>
 *   <li><b>名牌字幕接口</b>：每个 BOSS 提供 {@link #nameplateTable()} 供应器，
 *       框架在名幕节点统一以 {@code TYPE_TITLE_NAME} 触发。</li>
 *   <li><b>保留出场台词</b>：B 类过场期间 boss_dialogs 的 entrance.0 不在源头取消，
 *       由分镜在名幕 / 定格段与名牌同框播出（{@link #preserveEntranceLine()} = true）。</li>
 * </ol>
 *
 * <h3>接入一个新召唤 BOSS 的步骤</h3>
 * <ol>
 *   <li>在 {@link CgTemplateKind#SUMMON_IDS} 注册 cgId；</li>
 *   <li>填该 BOSS 的 {@code XxxSummonTimeline} / {@code XxxSummonLines}；</li>
 *   <li>新建 {@code XxxSummonCg extends BossSummonCg} 覆写 bossId / 时间轴 / 名牌供应器；</li>
 *   <li>触发侧（服务端 handler）先查 {@link #entranceEnabled()} / {@link #deathEnabled()}，
 *       关闭则直接走原版生成 / 战斗，不起会话。</li>
 * </ol>
 */
public abstract class BossSummonCg {

    /** 宽幕风格：B 类固定顺切（一帧开满 / 一帧收），A 类沿用缓滑入滑出。 */
    public enum LetterboxStyle {
        SEAMLESS,
        SLIDE
    }

    /** 黑幕风格：B 类固定硬切进出（无滑入），A 类沿用渐黑渐亮。 */
    public enum BlackoutStyle {
        HARD_CUT,
        FADE
    }

    /** 出场开场从黑渐亮时长（秒，固定）。 */
    public static final double REVEAL_SECONDS = 0.8;
    /** 入场收尾渐黑时长（秒，固定）。 */
    public static final double FADE_OUT_SECONDS = 0.8;
    /** 名幕默认停留时长（秒）。 */
    public static final double NAMEPLATE_HOLD_SECONDS = 3.0;

    /** 本过场对应的 BOSS 实体注册名（用于逐 BOSS 开关 + 台词归属）。 */
    public abstract String bossId();

    /** 本过场的 cgId。 */
    public abstract String cgId();

    /** 名牌字幕表供应器（SRT 优先、内嵌表兜底由调用侧包 SrtSubtitleLoader）。 */
    public abstract Supplier<sfmod.cinematic_subtitles.subtitle.SubtitleTable> nameplateTable();

    // ===== 七条规则的默认实现（B 类统一值，子类一般无需覆写） =====

    public LetterboxStyle letterboxStyle() {
        return LetterboxStyle.SEAMLESS;
    }

    public BlackoutStyle blackoutStyle() {
        return BlackoutStyle.HARD_CUT;
    }

    public boolean skippable() {
        return false;
    }

    public boolean preserveEntranceLine() {
        return true;
    }

    /**
     * 2.8.10：本过场是否配字幕（名牌 / 台词字幕）。B 类召唤 BOSS 默认配字幕；
     * 传送门激活类覆写为 {@code false}（不配字幕）。供字幕桥在名幕节点门控。
     */
    public boolean subtitlesEnabled() {
        return true;
    }

    public double revealSeconds() {
        return REVEAL_SECONDS;
    }

    public double fadeOutSeconds() {
        return FADE_OUT_SECONDS;
    }

    // ===== 逐 BOSS 开关（委托 VisualConfig 客户端视觉 JSON） =====

    /** 该 BOSS 的出场过场是否开启（配置关闭时触发侧应跳过本过场）。 */
    public boolean entranceEnabled() {
        return VisualConfig.bossEntranceEnabled(bossId());
    }

    /** 该 BOSS 的死亡过场是否开启。 */
    public boolean deathEnabled() {
        return VisualConfig.bossDeathEnabled(bossId());
    }

    /** 模板分类常量——供闸门 / 覆盖层快速判定，不必实例化即可问规则。 */
    public static boolean isBossClass() {
        return true;
    }

    /** 供日志 / 配置面板显示：把实体注册名转成可读短名。 */
    public static String shortName(String bossId) {
        if (bossId == null) {
            return "";
        }
        String s = bossId.toLowerCase(Locale.ROOT);
        int colon = s.indexOf(':');
        return colon >= 0 ? s.substring(colon + 1) : s;
    }
}
