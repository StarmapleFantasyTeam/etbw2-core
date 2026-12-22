package sfmod.etbw2.narrative.cutscene;

/**
 * plot4cg / plot5cg / plot6cg 共享占位时间轴（服务端与客户端共用，单位：秒）。
 *
 * <p><b>预留占位</b>：三段 CG 各 30 秒，仅作剧情位占位——运镜为简单三段硬切，
 * 对白区整段显示「当前CG尚未完成，敬请期待」提示；正式叙事内容、运镜分镜与触发节点
 * 待后续按实际剧情扩充（届时替换本时间轴常量与对应 Lines / 客户端分镜即可）。</p>
 *
 * <p>无 BGM（不压制原版音乐，原版维度 BGM 自然延续）；章节标题卡采用正式命名：
 * 第四章「污秽之源」/ 第五章「虚空回响」/ 第六章「血色蔓延」（来源：整合包剧情脚本
 * {@code demo50-all_plots_player.js}）。</p>
 */
public final class PlotStubTimeline {

    /** 提示字幕起点（秒）。 */
    public static final double DIALOGUE_START = 2.0;
    /** 提示字幕铺陈时长（秒，几乎贯穿全片）。 */
    public static final double DIALOGUE_SPAN = 22.0;

    /** 运镜总时长（秒）：三段占位机位在此区间内推进。 */
    public static final double CAMERA_END = 25.0;

    /** 渐黑开始（运镜结束）。 */
    public static final double FADE_START = 25.0;
    /** 全黑 = 章节标题框架起点。 */
    public static final double TITLE = 26.0;
    /** 副标题·章节名渐显。 */
    public static final double TITLE_NAME = 27.0;
    /** 玩家视角亮起 / 黑边收起 / 恢复操作。 */
    public static final double RESTORE = 28.5;
    /** 标题渐隐完成 / 演出彻底结束。 */
    public static final double TITLE_END = 30.0;
    public static final double TOTAL = 30.0;

    // ---- 跳过 ----
    public static final double SKIP_TARGET = RESTORE;  // 2.2.7：跳过落到渐亮起点（瞬切黑屏→渐亮→收黑边）
    public static final double SKIP_LOCK = FADE_START;     // 渐黑后跳过失效
    public static final double SKIP_HOLD_SECONDS = CgSharedParams.SKIP_HOLD_SECONDS; // 三秒制·全 CG 共用（单一真源见 CgSharedParams）
    public static final double HINT_VISIBLE_SECONDS = 5.0;

    // ---- 相机约束 ----
    /** 机位与玩家最大水平距离（格）。 */
    public static final double CAMERA_MAX_DIST_PLAYER = 14.0;
    /** 机位不低于玩家脚底 + 该高度（格）：绝不往地下走。 */
    public static final double CAMERA_MIN_LIFT = 0.9;

    private PlotStubTimeline() {
    }

    /** 秒 → tick（服务端调度用）。 */
    public static int ticks(double seconds) {
        return (int) Math.round(seconds * 20.0);
    }
}
