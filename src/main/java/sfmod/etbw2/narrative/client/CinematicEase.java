package sfmod.etbw2.narrative.client;

/**
 * 2.8.25：电影级运镜缓动工具——统一替代各新增分镜里"裸 {@code lerp(a,b,线性t)}"的匀速直线移动。
 *
 * <p><b>为什么要这个类</b>：真实摄影机的运动一定有起停缓冲（加速→巡航→减速），
 * 不存在"匀速直线平移到点瞬间切下一段"。此前 Forest/Plot3/PlotStub/Hyde/RedKnight/
 * Prologue/DimCg/EnderGuard/Plot5 以及 CutsceneClient 的 shot 表，段内清一色
 * {@code posA.lerp(posB, t)}（t 线性），段间硬切——视觉上是"机械滑轨 + 瞬间跳切"。
 * 早期规划的 DoomStar/Plot4 已有 smoothstep / 段间交叉混合，本类把这套能力抽出来供
 * 所有分镜复用，风格对齐，架构不变（仍是 Shot 表 + lerp，只是把线性 t 换成缓动 t）。</p>
 *
 * <p><b>两个入口</b>：
 * <ul>
 *   <li>{@link #ease(double)}：段内归一化进度 0→1 的 smootherstep（5 次多项式，
 *       一阶、二阶导在两端都为 0，比 smoothstep 更平滑的起停）；</li>
 *   <li>{@link #blendWeight(double, double, double)}：段边界附近的交叉混合权重，
 *       让相邻两段在边界处平滑过渡而非瞬间跳切。</li>
 * </ul>
 */
public final class CinematicEase {
    /** 段间交叉混合默认半宽（秒）——边界前后各这么多秒内做过渡。 */
    public static final double DEFAULT_BLEND = 0.45;

    private CinematicEase() {
    }

    /**
     * smootherstep（Ken Perlin）：6t⁵ − 15t⁴ + 10t³。
     * 输入先 clamp 到 [0,1]。两端一阶/二阶导均为 0——起停无突变，是电影推轨/摇臂的手感。
     */
    public static double ease(double t) {
        if (t <= 0.0) {
            return 0.0;
        }
        if (t >= 1.0) {
            return 1.0;
        }
        return t * t * t * (t * (t * 6.0 - 15.0) + 10.0);
    }

    /** float 重载，便于直接喂给 {@code Mth.lerp} / {@code Vec3.lerp} 的 float 上下文。 */
    public static float easef(double t) {
        return (float) ease(t);
    }

    /**
     * 段间交叉混合权重：给定时刻 {@code t} 与段边界 {@code boundary}、半宽 {@code halfWidth}，
     * 返回从边界前一段到后一段的过渡权重 0→1（smootherstep 缓动）。
     * <ul>
     *   <li>{@code t <= boundary - halfWidth} → 0（完全在前一段）；</li>
     *   <li>{@code t >= boundary + halfWidth} → 1（完全在后一段）；</li>
     *   <li>边界带内 → 平滑过渡。</li>
     * </ul>
     * 调用方据此处置 {@code pose = lerp(beforePose, afterPose, w)}，取代硬切。
     */
    public static double blendWeight(double t, double boundary, double halfWidth) {
        if (halfWidth <= 0.0) {
            return t >= boundary ? 1.0 : 0.0;
        }
        return ease((t - (boundary - halfWidth)) / (2.0 * halfWidth));
    }
}
