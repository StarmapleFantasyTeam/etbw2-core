package sfmod.etbw2.narrative.cutscene;

/**
 * 过场演出<b>共用参数</b>（单一真源）——按<b>演出类型</b>分组共享。
 *
 * <p>设计约定（2026-12-18 用户定案）：整场演出的大架构按「演出类型」分类，
 * 同一类型的所有剧情共用一套参数模板；新增同类演出直接声明 {@link Type}，
 * 不再在各自 Timeline / Client 里散写参数。三类：</p>
 * <ul>
 *   <li>{@link Type#ROLE} 角色演出——plot 系及其他对话类剧情，最常见典型；</li>
 *   <li>{@link Type#CEREMONY} 仪式演出——纯 BOSS 出场特写 / 传送门激活特写；</li>
 *   <li>{@link Type#ENDING} 片尾演出——ED 专用演出模式。</li>
 * </ul>
 *
 * <p>{@link #SKIP_HOLD_SECONDS}（长按跳过 3s）为<b>三类共用</b>——
 * 用户明确「跳过逻辑共用长按 3s 空格就能跳过」；其余参数（黑边模式 / 渐亮 /
 * 滑入节奏）按类型分组，见 {@link Params} 与 {@link #of(Type)}。</p>
 */
public final class CgSharedParams {

    /**
     * 长按空格跳过演出所需秒数。三秒制（对齐「魔之逆鳞」手感），
     * <b>所有演出类型共用</b>：角色 / 仪式 / 片尾一致。
     * 客户端长按进度 = 已按时长 / (本值 × 1000)。
     */
    public static final double SKIP_HOLD_SECONDS = 3.0;

    /** 演出类型：决定该场演出引用哪组 {@link Params}。 */
    public enum Type {
        /** 角色演出：plot 系及其他对话类剧情（默认、最常见典型）。 */
        ROLE,
        /** 仪式演出：纯 BOSS 出场特写 / 传送门激活特写。 */
        CEREMONY,
        /** 片尾演出：ED 专用演出模式。 */
        ENDING
    }

    /** 21:9 宽幕黑边的入场模式。 */
    public enum LetterboxMode {
        /** 平滑滑入：从 {@code slideInStart} 起用 {@code slideInSeconds} 平滑展开（角色 / 仪式默认）。 */
        SLIDE_IN,
        /** 瞬黑直上：t=0 起黑边满格、无滑入动画，配合从黑渐亮（ED 片尾用）。 */
        INSTANT
    }

    /**
     * 单个演出类型的参数组。同类演出共享同一组实例，一处改、该类全局生效。
     *
     * @param letterboxMode      黑边入场模式
     * @param slideInStart       滑入起点秒（SLIDE_IN 用；INSTANT 忽略）
     * @param slideInSeconds     滑入时长秒（SLIDE_IN 用；INSTANT 忽略）
     * @param slideOutSeconds    收起时长秒（restoreAt 之后）
     * @param fadeInSeconds      开场从黑渐亮时长秒
     * @param widescreen         是否启用 21:9 宽幕
     */
    public record Params(
            LetterboxMode letterboxMode,
            double slideInStart,
            double slideInSeconds,
            double slideOutSeconds,
            double fadeInSeconds,
            boolean widescreen) {

        /** 该类是否走平滑滑入动画。 */
        public boolean slidesIn() {
            return letterboxMode == LetterboxMode.SLIDE_IN;
        }
    }

    /** 角色演出（plot 系 / 对话类剧情）：宽幕平滑滑入 + 0.8s 渐亮。 */
    public static final Params ROLE = new Params(
            LetterboxMode.SLIDE_IN, 0.3, 1.0, 1.0, 0.8, true);

    /**
     * 仪式演出（纯 BOSS 出场特写 / 传送门激活特写）：默认沿用宽幕滑入。
     * 现网这类多为 C 类轻演出（无黑边），由各场自行覆写 {@code widescreen()}；
     * 本组给出「若开启宽幕」时的统一节奏。
     */
    public static final Params CEREMONY = new Params(
            LetterboxMode.SLIDE_IN, 0.3, 1.0, 1.0, 0.8, true);

    /** 片尾演出（ED）：瞬黑直上宽幕、无滑入，1.0s 从黑渐亮。 */
    public static final Params ENDING = new Params(
            LetterboxMode.INSTANT, 0.0, 0.0, 1.0, 1.0, true);

    /** 取某演出类型的共享参数组。 */
    public static Params of(Type type) {
        return switch (type) {
            case ROLE -> ROLE;
            case CEREMONY -> CEREMONY;
            case ENDING -> ENDING;
        };
    }

    private CgSharedParams() {
    }
}
