package sfmod.etbw2.narrative.cutscene;

/**
 * doomstarcg（厄星击杀过场 · 玩家叙事）共享时间轴（服务端与客户端共用，单位：秒）。
 *
 * <p>v1.4.1 重构：<b>厄星被玩家击杀后</b>触发（厄星按原版流程正常死亡、正常掉落），
 * 以<b>玩家为叙事主体</b>，摄像机围绕玩家与击杀点做平滑推轨 / 环绕（cmd cam 风格），
 * 中途切换四次分镜，全程播放主题曲《暗影笼罩》+ 三句玩家台词（白色台词层，无名称前缀）：
 * </p>
 * <pre>
 *   0.0    21:9 黑边滑入 / HUD 隐藏 / 跳过提示出现 / 主题曲起播（客户端）
 *   0.0~7.5    台词①「暗影之星到手——……」
 *   8.5~13.5   台词②「它似乎没有任何能量唤醒渊影巨魔。」
 *   16.5~22.5  台词③「算了，再探索一下这里……」
 *   30.0   运镜结束
 *   30.5   渐黑开始（此段跳过失效）
 *   31.5   全黑
 *   32.5   玩家视角亮起 / 黑边收起 / 恢复操作
 *   34.0   演出彻底结束
 * </pre>
 */
public final class DoomStarTimeline {

    /** 主题曲起点（CG 开始即起播）。 */
    public static final double THEME = 0.0;
    /** 主题曲长度（秒，与 ogg 实际时长一致）。 */
    public static final double SONG_LENGTH = 49.4;

    /** 运镜总时长（秒）：四段分镜 0-8 / 8-16 / 16-24 / 24-30。 */
    public static final double CAMERA_END = 30.0;

    /** 渐黑开始（运镜结束）。 */
    public static final double FADE_START = 30.5;
    /** 全黑点。 */
    public static final double TITLE = 31.5;
    /** 第 3 秒：玩家视角亮起 / 黑边收起 / 恢复操作。 */
    public static final double RESTORE = 32.5;
    /** 演出彻底结束。 */
    public static final double TITLE_END = 34.0;
    public static final double TOTAL = 34.0;

    // ---- 跳过 ----
    public static final double SKIP_TARGET = RESTORE;  // 2.2.7：跳过落到渐亮起点（瞬切黑屏→渐亮→收黑边）
    public static final double SKIP_LOCK = FADE_START;    // 渐黑后跳过失效
    public static final double SKIP_HOLD_SECONDS = CgSharedParams.SKIP_HOLD_SECONDS; // 三秒制·全 CG 共用（单一真源见 CgSharedParams）
    public static final double HINT_VISIBLE_SECONDS = 5.0;

    // ---- 相机约束 ----
    /** 机位与玩家最大水平距离（格）：以玩家为叙事主体的近景运镜。 */
    public static final double CAMERA_MAX_DIST_PLAYER = 14.0;

    private DoomStarTimeline() {
    }

    /** 秒 → tick（服务端调度用）。 */
    public static int ticks(double seconds) {
        return (int) Math.round(seconds * 20.0);
    }
}
