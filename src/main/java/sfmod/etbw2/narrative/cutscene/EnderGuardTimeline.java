package sfmod.etbw2.narrative.cutscene;

/**
 * 末影收尾（{@code ender_guarder_spawn}）时间轴常量（2026-12-11 定案）。
 *
 * <p>末影守卫召唤 = 末影收尾：<b>既是召唤系 BOSS 出场，又是独立叙事 CG</b>——
 * 恢复完整叙事 CG 全套功能：21:9 宽幕 + 可跳过 + 输入锁定 + 独立字幕轨。
 * 结构：前半召唤运镜（0–18s）→ 8 段对话（18–46s）→ 渐黑收尾（46–48s）→ 开战。</p>
 *
 * <p>末尾衔接：第 8 段对话后紧接 BOSS dialog 出场台词
 * {@code bossdialog.boss.cataclysm_ender_guardian.entrance.0}
 * ＝「末地的意志尚未熄灭，我便是最后的壁垒！」（客户端在 {@link #ENTRANCE_AT} 触发回放），
 * 随后开战。</p>
 */
public final class EnderGuardTimeline {

    public static final String CG_ID = "ender_guarder_spawn";

    /** 八段对话起点（召唤运镜结束）。 */
    public static final double DIALOGUE_START = 18.0;
    /** 八段对话终点。 */
    public static final double DIALOGUE_END = 46.0;
    /**
     * BOSS dialog 出场台词（entrance.0）客户端回放起点。
     * 2026-12-18 修正：原 46.0（渐黑收尾段）导致出场台词「大幅延后」——实测 21s 起播、49s 才回放出场台词。
     * 提前到 42.5s＝第 7 段对话「它抬起头，紫色的目光穿透虚空」结束瞬间，与守卫轮廓完全显现同框，
     * 符合「出场即宣告」的观感；仍在 RESTORE(47.5) 之前，不越界。
     */
    public static final double ENTRANCE_AT = 42.5;

    /** 运镜总时长（秒）：8 镜分镜推进区间（含对话段机位）。 */
    public static final double CAMERA_END = 46.0;
    /** 渐黑开始。 */
    public static final double FADE_START = 46.0;
    /** 全黑。 */
    public static final double FULL_BLACK = 47.0;
    /** 玩家视角恢复 / 收黑边 / 开战。 */
    public static final double RESTORE = 47.5;
    /** 演出彻底结束。 */
    public static final double TITLE_END = 48.0;
    public static final double TOTAL = 48.0;

    // ---- 跳过 ----
    public static final double SKIP_TARGET = RESTORE;
    public static final double SKIP_LOCK = FADE_START;
    public static final double SKIP_HOLD_SECONDS = CgSharedParams.SKIP_HOLD_SECONDS; // 三秒制·全 CG 共用（单一真源见 CgSharedParams）
    public static final double HINT_VISIBLE_SECONDS = 5.0;

    // ---- 相机约束 ----
    public static final double CAMERA_MAX_DIST_PLAYER = 14.0;
    public static final double CAMERA_MIN_LIFT = 0.9;

    private EnderGuardTimeline() {
    }
}
