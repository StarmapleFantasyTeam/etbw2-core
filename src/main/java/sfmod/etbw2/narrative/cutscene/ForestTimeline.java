package sfmod.etbw2.narrative.cutscene;

/**
 * forestcg（暗影森林初见 · 第一章标题卡）共享时间轴（服务端与客户端共用，单位：秒）。
 *
 * <p>触发：存档首次进入 {@code shadowlands:shadow_forest} 维度。玩家从传送门位置
 * 自动向前走 8 格，随后 53 秒小幅度第三人称运镜展示维度环境，全程播放主题曲
 * 《暗影笼罩》（含左侧竖排歌词，仅中文轨），结尾接章节标题卡。</p>
 * <pre>
 *   0.0    21:9 黑边滑入 / HUD 隐藏 / 测试或跳过提示出现（客户端）
 *   0.0    主题曲《暗影笼罩》起播（49.4s）+ 竖排歌词（zh_cn）
 *   0.0~2.5 服务端：玩家沿面朝方向安全前行 8 格（逐段碰撞检测，不穿墙）
 *   3.5~38.0  五句玩家台词（「厄星」为亮紫粗体，行内 § 格式码）
 *   53.0   运镜结束 + 渐黑开始
 *   54.2   全黑 → 顶部金色「第一章/Chapter 1」渐显
 *   55.2   屏幕正中白色章节名「黑暗再次降临」（-20% 字号）渐显
 *   57.2   第 3 秒：玩家视角亮起 / 黑边收起 / 恢复操作（此段跳过失效）
 *   59.2   标题 2s 渐隐完成
 * </pre>
 */
public final class ForestTimeline {

    /** 玩家自动前行时长（秒）：8 格 / 2.5s ≈ 3.2 格/秒，步行感。 */
    public static final double WALK_DURATION = 2.5;
    /** 自动前行距离（格）。 */
    public static final double WALK_DISTANCE = 8.0;

    /**
     * 运镜总时长（秒）。v1.8.6c：53.0 → 43.4——抬升收尾镜头从歌词「终结这场 黑色洪流」
     * （36.2s）起运镜、持续 6s 至 42.2s，随后保持 1.2s 渐黑收束；整个收尾框架前移，
     * 全片恰在主题曲结束（49.4s）前后收束，不再出现「歌放完了还要再等四五秒才切」。
     */
    public static final double CAMERA_END = 43.4;

    /** 主题曲起点（CG 开始即起播）。 */
    public static final double THEME = 0.0;
    /** 主题曲长度（秒，与 ogg 实际时长一致）。 */
    public static final double SONG_LENGTH = 49.4;
    public static final double SONG_END = THEME + SONG_LENGTH;

    /** 渐黑开始（运镜结束）。 */
    public static final double FADE_START = 44.6 - 1.2;   // 43.4
    /** 全黑 = 章节标题框架起点。 */
    public static final double TITLE = 44.6;
    /** 副标题·章节名渐显。 */
    public static final double TITLE_NAME = 45.6;
    /** 第 3 秒：玩家视角亮起 / 黑边收起 / 恢复操作。 */
    public static final double RESTORE = TITLE + 3.0;     // 47.6
    /** 标题 2s 渐隐完成。 */
    public static final double TITLE_END = TITLE + 5.0;   // 49.6
    public static final double TOTAL = 50.0;

    // ---- 跳过 ----
    public static final double SKIP_TARGET = RESTORE;  // 2.2.7：跳过落到渐亮起点；两个标题同帧触发=同时显示
    public static final double SKIP_LOCK = FADE_START;    // 渐黑后跳过失效
    public static final double SKIP_HOLD_SECONDS = CgSharedParams.SKIP_HOLD_SECONDS; // 三秒制·全 CG 共用（单一真源见 CgSharedParams）
    public static final double HINT_VISIBLE_SECONDS = 5.0;

    // ---- 相机约束 ----
    /** 机位与玩家最大水平距离（格）：小幅度运镜。 */
    public static final double CAMERA_MAX_DIST_PLAYER = 12.0;
    /** 机位不低于玩家脚底 + 该高度（格）：绝不往地下走。 */
    public static final double CAMERA_MIN_LIFT = 0.9;

    private ForestTimeline() {
    }

    /** 秒 → tick（服务端调度用）。 */
    public static int ticks(double seconds) {
        return (int) Math.round(seconds * 20.0);
    }
}
