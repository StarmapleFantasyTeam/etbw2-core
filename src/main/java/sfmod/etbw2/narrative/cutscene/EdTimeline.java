package sfmod.etbw2.narrative.cutscene;

import sfmod.etbw2.narrative.Etbw2Narrative;

/**
 * 片尾演出（ED）时间轴常量——{@code etbw2ed.mp4} 字幕轨的绝对秒轴基准。
 *
 * <p>ED 属于<b>片尾演出</b>类型（{@link CgSharedParams.Type#ENDING}）：宽幕黑边
 * 瞬黑直上、无滑入，从黑渐亮；跳过时长与其它类型共用 3s。参数取
 * {@link CgSharedParams#ENDING}。</p>
 *
 * <p>时间基准：新底片 {@code 视频模板+中文配乐.mp4}（205s / 2524×1080 / 30fps）。
 * ED 歌词轨按资料库 LRC《曙光重现》全表 +1.43s（首句落在 19.43s），详见
 * 《ED素材整理与实机改造方案》。三段式结构：实机净化仪式开场 → 视频画面 →
 * 实机「当前位置缓缓抬高」收尾；音乐全程由模组双语配，视频音轨静音。</p>
 *
 * <p>本类只定义时间锚点；字幕数据（歌词 .sfst / credits .json / 尾声旁白 / 许可 /
 * 鸣谢平台）由资源包按 {@code cg_ed/{lang}/{style}} 提供，代码侧仅做触发点。</p>
 */
public final class EdTimeline {

    /** ED 演出注册名（{@code /etbw2 play_ed @选择器}）。 */
    public static final String CG_ID = Etbw2Narrative.CG_ED;

    /** ED 演出类型：片尾（决定黑边/渐亮/跳过的共享参数组）。 */
    public static final CgSharedParams.Type CG_TYPE = CgSharedParams.Type.ENDING;

    /** 视频画面总时长（秒），歌词轨时长基准。 */
    public static final double VIDEO_DURATION = 205.0;

    /** 开场从黑渐亮起点（黑边瞬黑直上，用 ED 参数 fadeInSeconds 渐亮）。 */
    public static final double FADE_START = 0.0;

    /** 歌词轨触发点（首句 19.43s 前一点起播，留字幕预载余量）。 */
    public static final double LYRIC_START = 18.5;

    /** credits 名单上滚触发点（旧版成品约 88s 起滚；新底片按此锚点）。 */
    public static final double CREDITS_START = 88.0;

    /** 尾声旁白 / 许可声明 / 鸣谢平台触发点（收尾段）。 */
    public static final double OUTRO_START = 185.0;

    /** 实机「当前位置缓缓抬高」收尾接棒点：视频画面结束处裁掉尾部纯黑填充。 */
    public static final double LIVE_OUTRO_AT = 193.0;

    /** 控制恢复 / 收尾时刻（实机抬高段结束）。 */
    public static final double RESTORE = 205.0;

    /** 演出彻底结束时刻（恢复提示消失）。 */
    public static final double END = 207.0;

    /** 跳过锁定起点（收尾段起禁止跳过，避免压掉旁白/鸣谢）。 */
    public static final double SKIP_LOCK = 185.0;

    /** 跳过后拨到的时间锚点（拨到收尾段，走渐黑过渡）。 */
    public static final double SKIP_TARGET = 193.0;

    private EdTimeline() {
    }
}
