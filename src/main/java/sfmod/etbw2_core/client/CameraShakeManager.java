package sfmod.etbw2_core.client;

import net.minecraft.Util;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * 客户端相机震动状态。
 *
 * <p>震动是一段高幅度的旋转抖动（yaw / pitch / roll），在固定时长内线性衰减到 0。
 * 幅度的峰值在触发瞬间达到最高，然后线性下降，在时长结束时恰好为 0 —— 即
 * "高幅起步 → 缓缓降低 → N 秒后归 0 → 停止"。
 *
 * <p>时间以真实毫秒（{@link Util#getMillis()}）推进，因此衰减平滑且与帧率无关，
 * 也不会因为 {@code partialTick} 是「每 tick 复位的插值系数（0~1）」而卡死成静态倾斜。
 * 这也是与灾变 Cataclysm 思路一致的关键点：用连续时间驱动振荡，而不是把 partialTick 累加当秒数。
 */
@OnlyIn(Dist.CLIENT)
public final class CameraShakeManager {

    private static final CameraShakeManager INSTANCE = new CameraShakeManager();
    private static final float[] ZERO = {0f, 0f, 0f};

    public static CameraShakeManager getInstance() {
        return INSTANCE;
    }

    /** 峰值抖动（度，震动刚开始时）。 */
    private double peakAmplitude = 0;
    /** 震动总时长（秒）。 */
    private double durationSec = 3.0;
    /** 震动开始的真实毫秒时刻（用 {@link Util#getMillis()} 记录）。 */
    private long startMillis = 0;
    private boolean active = false;
    /** 每次震动的随机相位，避免叠加震动看起来一模一样。 */
    private double seed = Math.random() * 1000.0;

    private CameraShakeManager() {
    }

    /**
     * 启动（或刷新）一次震动。
     *
     * @param amplitudeDegrees 峰值抖动（度）
     * @param durationSeconds  幅值降到 0 所需的秒数
     */
    public void trigger(double amplitudeDegrees, double durationSeconds) {
        double dur = Math.max(durationSeconds, 0.1);
        long now = Util.getMillis();
        if (active) {
            // 若已有震动在跑，仅当新震动此刻更强时才覆盖——更大的爆炸可以打断将熄的小震动
            double elapsed = (now - startMillis) / 1000.0;
            double remaining = peakAmplitude * (1.0 - Math.min(elapsed / durationSec, 1.0));
            if (amplitudeDegrees > remaining) {
                peakAmplitude = amplitudeDegrees;
                durationSec = dur;
                startMillis = now;
                seed = Math.random() * 1000.0;
            }
        } else {
            peakAmplitude = amplitudeDegrees;
            durationSec = dur;
            startMillis = now;
            seed = Math.random() * 1000.0;
        }
        active = true;
    }

    /**
     * 返回当前 [yaw, pitch, roll] 抖动（度）。
     * 每帧调用一次（在相机角度计算事件中）。
     */
    public float[] sample(double partialTick) {
        if (!active) return ZERO;
        double elapsedSec = (Util.getMillis() - startMillis) / 1000.0;
        double progress = elapsedSec / durationSec;
        if (progress >= 1.0) {
            active = false;
            return ZERO;
        }
        // 线性渐出：progress=0 时满幅，progress=1 时为 0
        double amp = peakAmplitude * (1.0 - progress);
        double t = elapsedSec;
        // 低频大幅摆动（约 2~2.2Hz）——提供"沉重撞击"的主体体感
        double lfYaw = Math.sin(t * 14.0 + seed);
        double lfPitch = Math.sin(t * 11.0 + seed * 1.7 + 1.3);
        // 高频微抖（约 7Hz）——提供"碎裂/余震"的细节，让震动更明显
        double hf = Math.sin(t * 44.0 + seed * 2.3 + 2.1);
        float yaw = (float) (amp * (0.55 * lfYaw + 0.18 * hf));
        float pitch = (float) (amp * (0.55 * lfPitch + 0.15 * hf));
        float roll = (float) (amp * 0.40 * Math.sin(t * 9.0 + seed * 2.3 + 2.1));
        return new float[]{yaw, pitch, roll};
    }

    public boolean isActive() {
        return active;
    }
}
