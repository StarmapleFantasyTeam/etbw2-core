package sfmod.etbw2.narrative.cutscene;

/**
 * {@code plot5cg}（虚空回响 / Echoes of the Void）时间轴常量（2026-12-11 实装定案）。
 *
 * <p>131s / 14 镜；悼亡者濒死独白（五语言 × 9 页拆 22 条字幕），紫烟消散收尾。
 * 剧情指引链：奥术秘境（净化双眼）→ 末地（虚空壁垒）→ 血色森林（真正黑暗）。
 * 无标题卡（plot5cg 非章节载体）；无 BGM 压制（维度环境曲自然延续）。</p>
 */
public final class Plot5Timeline {

    public static final String CG_ID = "plot5cg";

    /** 台词起点（镜① 空镜定调后半段入字）。 */
    public static final double DIALOGUE_START = 4.0;
    /** 台词终点（页9 紫烟旁白收束）。 */
    public static final double DIALOGUE_END = 126.0;

    /** 运镜总时长：⑬ 俯拍收束推进到 128s。 */
    public static final double CAMERA_END = 128.0;
    /** 渐黑开始。 */
    public static final double FADE_START = 128.0;
    /** 全黑。 */
    public static final double FULL_BLACK = 130.0;
    /** 玩家视角恢复 / 收黑边。 */
    public static final double RESTORE = 130.5;
    /** 演出彻底结束。 */
    public static final double TITLE_END = 131.0;
    public static final double TOTAL = 131.0;

    // ---- 跳过 ----
    public static final double SKIP_TARGET = RESTORE;
    public static final double SKIP_LOCK = FADE_START;
    public static final double SKIP_HOLD_SECONDS = CgSharedParams.SKIP_HOLD_SECONDS; // 三秒制·全 CG 共用（单一真源见 CgSharedParams）
    public static final double HINT_VISIBLE_SECONDS = 5.0;

    // ---- 相机约束 ----
    public static final double CAMERA_MAX_DIST_PLAYER = 14.0;
    public static final double CAMERA_MIN_LIFT = 0.9;

    private Plot5Timeline() {
    }
}
