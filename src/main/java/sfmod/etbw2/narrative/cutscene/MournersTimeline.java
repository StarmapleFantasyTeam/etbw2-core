package sfmod.etbw2.narrative.cutscene;

/**
 * 悼亡者时间扭曲出场（{@code mourners_boss_spawn}，v3 #16）测试模式时间轴（单位：秒）。
 *
 * <p>击杀毁灭者瞬间触发 → 阻止死亡 + NoAi → 时间加速到次日正午 6000 tick →
 * 暗影之日降临 → 毁灭者散发暗紫光束 → 爆炸直接替换成悼亡者 → BOSS 名幕。
 * 全程无对白、纯视觉演出；BOSS 名幕是唯一文字元素。</p>
 *
 * <p><b>仅为测试模式演示</b>：按用户 2026-11-30 决策，正式触发链（玩家主动击杀毁灭者
 * 的真实节点）仅预留接口、当前不实装。测试会话演完后立即 {@code /kill} 演示悼亡者，
 * 便于反复调试运镜。<b>状态保持 {@code ~}（未实装正式链）</b>。</p>
 */
public final class MournersTimeline {

    /** 仰头看天空、时间飞速流逝（每 tick 加速 50）起点。 */
    public static final double TIME_RUSH_START = 0.0;
    /** 抬头到正上方的时刻（加速 ≥3000 tick 触发）。 */
    public static final double LOOK_UP_AT = 8.0;
    /** 到达 6000 tick 后等待 5 秒 → 暗影之日降临。 */
    public static final double SHADOW_SUN_AT = 15.0;
    /** 镜头对准毁灭者、暗紫光束汇聚起点（紫光成型 3 秒）。 */
    public static final double BEAM_START = 18.0;
    /**
     * 毁灭者→悼亡者切换锚点（演出秒·权威时钟）。服务端实体切换与客户端白屏曲线共用本常量，
     * 二者由同一权威演出时钟驱动，从根本上消除「先变悼亡者、后白屏」的错位。
     */
    public static final double EXPLODE_AT = 22.0;
    /** 白屏渐白前置量：切换前 WHITE_RISE_LEAD 秒开始渐白（此刻毁灭者仍在）。 */
    public static final double WHITE_RISE_LEAD = 0.45;
    /** 白屏满白保持秒数：切换发生在此窗口内、被白屏遮住。 */
    public static final double WHITE_HOLD = 0.35;
    /** 白屏渐隐秒数：褪尽后画面即为悼亡者。 */
    public static final double WHITE_FALL = 1.0;
    /** BOSS 名幕：白屏褪尽后显示（同框、机位压低仰视、停留 3 秒）。 */
    public static final double NAME_CARD_AT = EXPLODE_AT + WHITE_HOLD + WHITE_FALL + 0.15;
    public static final double NAME_CARD_HOLD = 3.0;

    /** 渐黑开始 / 恢复操作。 */
    public static final double FADE_START = 28.5;
    public static final double TITLE = 29.0;
    public static final double RESTORE = 29.5;
    /** 演出彻底结束（测试会话在此后回收 + kill 悼亡者）。 */
    public static final double TITLE_END = 31.0;
    public static final double TOTAL = 31.0;

    // ---- 跳过 ----
    public static final double SKIP_TARGET = RESTORE;
    public static final double SKIP_LOCK = FADE_START;
    public static final double SKIP_HOLD_SECONDS = CgSharedParams.SKIP_HOLD_SECONDS; // 三秒制·全 CG 共用（单一真源见 CgSharedParams）
    public static final double HINT_VISIBLE_SECONDS = 5.0;

    // ---- 相机约束 ----
    public static final double CAMERA_MAX_DIST_PLAYER = 14.0;
    public static final double CAMERA_MIN_LIFT = 0.9;

    // ==================== 阶段门控（2026-12-18 重构 · 用户权威规格 §8.12.2）====================

    /** 时间流速：每服务端 tick 固定推进的 dayTime 量（原版 1/tick，此处 50 倍加速）。 */
    public static final long DAYTIME_PER_TICK = 50L;
    /** 时间扭曲的目标正午 tick（MC dayTime 6000＝正午）。 */
    public static final long TIME_GATE_TICKS = 6000L;
    /** MC 一日总 tick。 */
    public static final long DAY_LENGTH_TICKS = 24000L;
    /** 到 6000 tick 后「锁时间 + 5s 暗影之日强制触发」计时器（tick 数）。 */
    public static final int SHADOW_FORCE_DELAY_TICKS = ticks(5.0);   // 100 tick = 5s

    /**
     * 给定起始 dayTime，求「下一个正午 6000」的绝对 tick（始终 >= 起点，杜绝时间倒流）。
     * 若起点恰为 6000 则取本日；若已越过 6000 则取次日正午。
     */
    public static long nextNoon6000(long fromDayTime) {
        long day = Math.floorDiv(fromDayTime, DAY_LENGTH_TICKS);
        long noon = day * DAY_LENGTH_TICKS + TIME_GATE_TICKS;
        if (noon < fromDayTime) {
            noon += DAY_LENGTH_TICKS;
        }
        return noon;
    }

    /** 时间加速阶段提示轨「时间正在被扭曲，暗影能量正在爆发」显示秒数。 */
    public static final double TIME_RUSH_HINT_SECONDS = 6.0;

    /** 服务端节点门控使用：秒 → tick。 */
    public static int ticks(double seconds) {
        return (int) Math.round(seconds * 20.0);
    }

    private MournersTimeline() {
    }
}
