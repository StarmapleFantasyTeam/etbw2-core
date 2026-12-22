package sfmod.etbw2.narrative.client;

import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;

/**
 * 奥术之眼激活末地传送门 · 轻演出短特写（{@code opening_ender_portal} 轻演出化定案）。
 *
 * <p>2026-12-11 定案：奥术之眼激活末地传送门的动作<b>移除完整 CG 模式</b>（原 20s 占位镜作废），
 * 动作直接触发<b>秒级短特写运镜</b>——仅隐藏 HUD、无宽幕黑边、无输入锁定、无跳过、
 * 不建锁定 {@link CutsceneSession}（与 sculkcg「传送门激活段并入首入展示」同口径）。</p>
 *
 * <p>轻量实现：客户端本地状态机（约 2.6s）——FOV 缓推拉近（门框/眼嵌槽特写观感）+
 * HUD 隐藏（{@code NarrativeClientEvents} 挂钩），不接管相机实体、不锁操作；
 * 结束自动还原。玩家在特写期间仍可自由移动（动作级轻演出，不打断操作节奏）。</p>
 */
@OnlyIn(Dist.CLIENT)
public final class PortalFlashClient {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    /** 特写总时长（秒）：0.3 渐入 → 2.3 峰值 → 2.6 还原。 */
    public static final double DURATION = 2.6;

    private static volatile boolean active;
    private static long startMillis;

    private PortalFlashClient() {
    }

    /** 触发短特写（已在播放中则忽略，不叠加）。 */
    public static void trigger(boolean test) {
        if (active) {
            return;
        }
        active = true;
        startMillis = CutsceneClock.nowMillis();
        LOGGER.info("[opening_ender_portal] portal flash started{}", test ? " (test)" : "");
    }

    /**
     * 传送门激活开始包（{@link sfmod.etbw2.narrative.network.PortalActivationBeginPacket}）的客户端入口。
     * 兼容重载：参数用于将来按 portalKind/axis 细化机位，当前统一触发短特写。
     */
    public static void onActivationBegin(int portalKind, net.minecraft.core.BlockPos center,
                                         float durationSeconds, int axis) {
        LOGGER.info("[opening_ender_portal] activation begin (kind={}, center={}, dur={}s, axis={})",
                portalKind, center, durationSeconds, axis);
        trigger(false);
    }

    /** 每客户端 tick 推进状态机（自然结束自动还原）。 */
    public static void tick() {
        if (!active) {
            return;
        }
        double t = elapsedSeconds();
        if (t >= DURATION
                || Minecraft.getInstance().player == null
                || Minecraft.getInstance().level == null) {
            active = false;
            LOGGER.info("[opening_ender_portal] portal flash ended");
        }
    }

    /** 短特写是否进行中（HUD 隐藏判定）。 */
    public static boolean isActive() {
        return active;
    }

    public static double elapsedSeconds() {
        return active ? (CutsceneClock.nowMillis() - startMillis) / 1000.0 : 0.0;
    }

    /** FOV 收窄倍率（fov modifier，<1 拉近）：广角 1.0 → 0.80 的「推近特写」观感。 */
    public static final float FOV_MODIFIER_MIN = 0.80F;

    /**
     * 当前 FOV 倍率（fov modifier）：0.3s 渐入 → 2.3s 满幅 → 0.3s 渐出，smoothstep 包络。
     * 由 {@code CutsceneCameraController.onComputeFov}（{@link net.minecraftforge.client.event.ComputeFovModifierEvent}）
     * 应用——仅渲染期变焦，玩家退出特写即恢复原视野。
     */
    public static float fovModifier() {
        if (!active) {
            return 1.0F;
        }
        double t = elapsedSeconds();
        double in = clamp01(t / 0.3);
        double out = clamp01((DURATION - t) / 0.3);
        double k = smooth(Math.min(in, out));
        return (float) (1.0 - (1.0 - FOV_MODIFIER_MIN) * k);
    }

    private static double clamp01(double v) {
        return Math.max(0.0, Math.min(1.0, v));
    }

    private static double smooth(double p) {
        p = clamp01(p);
        return p * p * (3.0 - 2.0 * p);
    }
}
