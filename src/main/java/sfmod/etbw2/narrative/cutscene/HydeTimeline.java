package sfmod.etbw2.narrative.cutscene;

/**
 * hydecg（海德对话 CG）共享时间轴（服务端与客户端共用，单位：秒）。演出时长 46 秒。
 *
 * <p>hydecg 由玩家右键 {@code arcanmira:serene_hyde}（海德，软依赖 arcanmira）触发：
 * 玩家与海德原地面对面对话，NPC 全程冻结 AI（结束解冻）；玩家不传送。本段为「第一缕
 * 正常的光」——无章节标题卡、无 BGM（不压制原版音乐）、无 glitch，暖色平静运镜。
 * 每存档只播一次（{@code /etbw2 reset_cg hydecg} 可重置）。</p>
 *
 * <p>运镜为「多机位硬切」（7 镜，段间不插值），沿用 {@code CAMERA_MAX_DIST_PLAYER = 14}、
 * {@code CAMERA_MIN_LIFT = 0.9} 约束；特写镜机位与主体水平距离 3~5 格、注视点抬至
 * 角色头部高度（约 1.6）。</p>
 */
public final class HydeTimeline {

    /** 对白起点（秒）：首句旁白 / 建立镜头。 */
    public static final double DIALOGUE_START = 2.0;
    /** 对白铺陈总时长（秒，至 42.0）。 */
    public static final double DIALOGUE_SPAN = 40.0;

    /** 运镜总时长（秒）：7 机位分镜在此区间内推进。 */
    public static final double CAMERA_END = 43.0;

    /** 渐黑开始（运镜结束）。 */
    public static final double FADE_START = 43.0;
    /** 全黑（本段无章节标题卡，仅用于黑边框架）。 */
    public static final double TITLE = 44.0;
    /** 服务端解冻 NPC / 执行可选奖励命令 / 黑边收起 / 恢复操作。 */
    public static final double RESTORE = 44.5;
    /** 演出彻底结束。 */
    public static final double TITLE_END = 46.0;
    public static final double TOTAL = 46.0;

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

    private HydeTimeline() {
    }

    /** 秒 → tick（服务端调度用）。 */
    public static int ticks(double seconds) {
        return (int) Math.round(seconds * 20.0);
    }
}
