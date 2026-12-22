package sfmod.etbw2.narrative.cutscene;

/**
 * prologuecg（序章 · 最后一缕阳光 / The Latest Sunlight）共享时间轴（服务端与客户端共用，单位：秒）。
 *
 * <p>prologuecg 由<b>玩家首次进入天境维度（{@code aether:the_aether}）</b>触发，每存档只播一次。
 * 纯运镜无台词：天境维度实景展示（穿门第一眼 → 缓升环绕 → 低掠云海 → 仰视逆光 → 后拉全景），
 * 结尾渐黑揭幕、序章标题卡浮于全景之上。无自带 BGM（压制关闭，让天境维度环境曲自然延续）。</p>
 *
 * <p>时间轴与预览器（etbw2-cg-player.html 演示版，2026-12 定稿）逐秒一致：</p>
 * <pre>
 * 0–26.5s  五段运镜（段间硬切、段内 lerp 呼吸感）
 * 26.5–27.5s 渐黑
 * 27.5–28.2s 全黑
 * 28.2s   揭幕（渐亮 + 黑边收起），标题卡浮于全景之上
 * 28.4–30.6s 金色主标题「序章」
 * 29.0–30.6s 白色章节名「最后一缕阳光」
 * </pre>
 *
 * <p>运镜为「多机位时间切换」（影视分镜硬切），段间不连续插值跟拍。</p>
 */
public final class PrologueTimeline {

    /** 运镜总时长（秒）：五段分镜在此区间内推进，之后进入渐黑。 */
    public static final double CAMERA_END = 26.5;

    /** 渐黑开始（与运镜结束同刻）。 */
    public static final double FADE_START = 26.5;
    /** 全黑（揭幕前）。 */
    public static final double TITLE = 27.5;
    /** 揭幕：渐亮 + 黑边收起 + 恢复操作（标题卡自此浮于全景之上）。 */
    public static final double RESTORE = 28.2;
    /** 金色主标题「序章」渐显。 */
    public static final double TITLE_CH = 28.4;
    /** 白色章节名「最后一缕阳光」渐显。 */
    public static final double TITLE_NAME = 29.0;
    /** 标题全部隐去 / 演出彻底结束。 */
    public static final double TITLE_END = 30.6;
    public static final double TOTAL = 30.6;

    // ---- 跳过 ----
    /** 跳过落点：全黑窗口内（27.9s），此后 1s 内揭幕渐亮，与自然播放的观感一致。 */
    public static final double SKIP_TARGET = 27.9;
    /** 渐黑后跳过失效。 */
    public static final double SKIP_LOCK = FADE_START;
    public static final double SKIP_HOLD_SECONDS = CgSharedParams.SKIP_HOLD_SECONDS; // 三秒制·全 CG 共用（单一真源见 CgSharedParams）
    public static final double HINT_VISIBLE_SECONDS = 5.0;

    private PrologueTimeline() {
    }

    /** 秒 → tick（服务端调度用）。 */
    public static int ticks(double seconds) {
        return (int) Math.round(seconds * 20.0);
    }
}
