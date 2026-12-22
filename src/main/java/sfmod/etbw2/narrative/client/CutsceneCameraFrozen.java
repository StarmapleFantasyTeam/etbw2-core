package sfmod.etbw2.narrative.client;

import javax.annotation.Nullable;

/**
 * 渐黑 / 全黑段「冻结最后机位」（2.2.7 补全）。
 *
 * <p>多数 CG 客户端的 {@link CutsceneSession#cameraPose(double)} 在运镜结束（CAMERA_END）
 * 之后返回 {@code null}，而相机分离锚点（隐形盔甲架）要到 {@code restoreAt()} 才被
 * {@code releaseCamera()} 交还。这中间 1~2 秒若放任相机不干预，相机实体会回落到玩家头位，
 * 观众在渐黑前的最后一帧看到「突然切到玩家头里面」，随后才渐黑 —— 即用户反复反馈的收尾瑕疵。</p>
 *
 * <p>本类在统一层缓存最后一个有效机位：演出进行中一旦 {@code cameraPose} 返回 {@code null}，
 * 就继续套用上一次的有效机位，让渐黑发生在一个稳定的电影机位上；到 {@code restoreAt()}
 * 判定结束、相机控制器不再 {@code applies}，各 CG 再 {@code releaseCamera()} 切回玩家第一人称，
 * 画面随即从黑幕渐亮、黑边收起、UI 与自主操作恢复。</p>
 *
 * <p>缓存按「会话对象 + 时间轴单调」判定失效：切换演出（不同 SESSION 常量）或时间轴回退
 * （重播 / 测试重启把 startNanos 重置为 0）时自动清空，绝不沿用上一场的镜头。</p>
 */
public final class CutsceneCameraFrozen {

    private static CutsceneSession session;
    private static double atT = -1.0;
    @Nullable
    private static CutsceneSession.CameraPose pose;

    private CutsceneCameraFrozen() {
    }

    /**
     * 每帧解析实际机位。
     *
     * @param s       当前会话
     * @param t       演出已进行秒数
     * @param current 本帧 {@code cameraPose(t)} 的结果（可能为 null）
     * @return 非空则缓存并返回 {@code current}；为空则返回上一个有效机位（也可能仍为 null，
     *         表示演出刚开始尚无有效机位，此时维持原相机）
     */
    @Nullable
    public static CutsceneSession.CameraPose resolve(CutsceneSession s, double t,
                                                     @Nullable CutsceneSession.CameraPose current) {
        if (session != s || t < atT) {
            pose = null;
            session = s;
        }
        atT = t;
        if (current != null) {
            pose = current;
            return current;
        }
        return pose;
    }
}
