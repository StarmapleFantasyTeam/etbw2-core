package sfmod.etbw2.narrative.cutscene;

/**
 * redknightcg（血红骑士真身 · 终局真相对话 CG）共享时间轴（服务端与客户端共用，单位：秒）。
 * 演出时长 48 秒。
 *
 * <p>redknightcg 由玩家右键「血红骑士真身 NPC」触发（击杀 {@code shadowlands:the_red_knight}
 * 假身后原地生成的无 AI NPC，见 {@code RedKnightCutsceneHandler}）：玩家与真身原地面对面对话，
 * 结尾（{@link #RESTORE}）由服务端<b>移除真身 NPC</b>并写入每存档标记。
 * 每存档只播一次。</p>
 *
 * <p>血色森林不褪色、不退潮、不演苏醒；无标题卡、无 BGM（压制原版音乐 60 秒）、
 * 无 glitch；真身语气疲惫断续。运镜为「多机位硬切」（8 镜，正反打特写为主，
 * 段间不插值），沿用 {@code CAMERA_MAX_DIST_PLAYER = 14}、{@code CAMERA_MIN_LIFT = 0.9}。</p>
 */
public final class RedKnightTimeline {

    /** 对白起点（秒）：建立镜头后起旁白。 */
    public static final double DIALOGUE_START = 3.5;
    /** 对白铺陈总时长（秒，至 47.0）。 */
    public static final double DIALOGUE_SPAN = 43.5;

    /** 运镜总时长（秒）：8 机位分镜在此区间内推进。 */
    public static final double CAMERA_END = 45.0;

    /** 渐黑开始（运镜结束）。 */
    public static final double FADE_START = 45.0;
    /** 全黑（本段无章节标题卡，仅用于黑边框架）。 */
    public static final double TITLE = 46.0;
    /** 服务端移除真身 NPC / 写标记 / 黑边收起 / 恢复操作。 */
    public static final double RESTORE = 47.0;
    /** 演出彻底结束。 */
    public static final double TITLE_END = 48.0;
    public static final double TOTAL = 48.0;

    // ---- 跳过 ----
    // ---- 终章正式章节卡（2026-12-11 定案：在 redknightcg 对话中显示，非转章卡）----
    /** 终章主标题「终章」渐显（对话段末）。 */
    public static final double FINAL_TITLE_CH = 39.0;
    /** 终章副标题「黑暗彻底消散」渐显。 */
    public static final double FINAL_TITLE_NAME = 40.0;

    public static final double SKIP_TARGET = RESTORE;  // 2.2.7：跳过落到渐亮起点（瞬切黑屏→渐亮→收黑边）
    public static final double SKIP_LOCK = FADE_START;     // 渐黑后跳过失效
    public static final double SKIP_HOLD_SECONDS = CgSharedParams.SKIP_HOLD_SECONDS; // 三秒制·全 CG 共用（单一真源见 CgSharedParams）
    public static final double HINT_VISIBLE_SECONDS = 5.0;

    // ---- 相机约束 ----
    /** 机位与玩家最大水平距离（格）。 */
    public static final double CAMERA_MAX_DIST_PLAYER = 14.0;
    /** 机位不低于玩家脚底 + 该高度（格）：绝不往地下走。 */
    public static final double CAMERA_MIN_LIFT = 0.9;

    private RedKnightTimeline() {
    }

    /** 秒 → tick（服务端调度用）。 */
    public static int ticks(double seconds) {
        return (int) Math.round(seconds * 20.0);
    }
}
