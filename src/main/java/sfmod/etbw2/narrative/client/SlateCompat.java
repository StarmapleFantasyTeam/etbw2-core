package sfmod.etbw2.narrative.client;

import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.gui.screens.Screen;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;

import java.lang.reflect.Method;
import java.util.function.Predicate;

/**
 * 深板岩 UI（slate）兼容桥：剧情跨维度转场期间，让 slate 的加载屏改写层
 * "让给其他模组"（leave to other），从而露出我们自己的 {@link CutsceneDimensionScreen}
 * 全黑遮罩，而不是 slate 画的 "加入世界中 / 按键提示 / 背景变暗" 层。
 *
 * <p><b>根因</b>：slate-menu 用 {@code @Inject(method="render", at=HEAD, cancellable)}
 * 注入原版 {@code ReceivingLevelScreen.render} / {@code LevelLoadingScreen.render}：
 * 只要 {@code LoadingScreens.active()} 为 true 就 cancel 原版、改画 slate 的加载层。
 * 而 {@code active() = (布局槽非 VANILLA) && !Reskin.leftToOther(Minecraft.screen)}。
 * 换屏（ScreenEvent.Opening）躲不掉这个渲染层注入——这正是"原版能覆盖、slate 关不掉"的原因。</p>
 *
 * <p><b>方案</b>：slate-core 的 {@code dev.fallingcloud.slate.core.screen.Reskin} 提供官方
 * 对外接口 {@code leaveTo(Predicate<Screen>)}：注册一个谓词，命中当前屏幕时
 * {@code leftToOther(screen)} 返回 true → {@code LoadingScreens.active()} 变 false →
 * slate 加载层不再 cancel，让出渲染。用 slate 自己的接口，不和它的 mixin 硬碰，
 * 也不硬依赖 slate 类名（全反射 + ModList 门禁），避免重演暂停屏那类类名硬编码冲突。</p>
 *
 * <p><b>谓词范围</b>：仅当"演出激活 且 当前屏是加载屏类（含我们的遮罩子类）"时命中，
 * 不误伤暂停菜单等其他 slate 屏。全局只注册一次，谓词内部动态判断演出状态，
 * 故跨维度发生前（首 tick）注册即可，无需反复注册。</p>
 *
 * <p><b>缓存</b>：{@code Reskin.leftToOther} 内部有 {@code cachedScreen/cachedResult} 缓存，
 * 故在遮罩接管成功当帧调 {@link #onScreenTakenOver()} → 反射 {@code invalidate()} 清缓存，
 * 保证谓词结果当帧生效、不延迟一帧露馅。</p>
 *
 * <p><b>类加载安全</b>：全反射，源码中无 slate 编译期类型；仅当
 * {@code ModList.isLoaded("slate")} 且方法解析成功时才生效，slate 缺席 / 版本差异时
 * 完全静默、零开销；失败永久停用、只告警一次，不影响原版流程。</p>
 */
public final class SlateCompat {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    private static final String RESKIN = "dev.fallingcloud.slate.core.screen.Reskin";

    /** 解析成功且已注册谓词。 */
    private static boolean ready;
    /** 一旦失败即永久停用，避免反复刷日志。 */
    private static boolean failed;

    private static Method leaveTo;
    private static Method invalidate;

    private SlateCompat() {
    }

    /** 幂等解析（仅当 slate 已加载时由客户端首 tick 调用）。 */
    public static void tryInit() {
        if (ready || failed) {
            return;
        }
        try {
            Class<?> reskin = Class.forName(RESKIN);
            leaveTo = reskin.getMethod("leaveTo", Predicate.class);
            invalidate = reskin.getMethod("invalidate");

            Predicate<Screen> predicate = SlateCompat::shouldLeaveTo;
            leaveTo.invoke(null, predicate);

            ready = true;
            LOGGER.info("[slate-compat] registered loading-screen leave-to predicate");
        } catch (Throwable t) {
            failed = true;
            leaveTo = null;
            invalidate = null;
            LOGGER.warn("[slate-compat] compatibility unavailable ({}): {}",
                    t.getClass().getSimpleName(), t.getMessage());
        }
    }

    /**
     * 谓词：演出激活 且 当前屏是加载屏类时，让 slate 让出渲染。
     * 用 instanceof + 类名字符串兜底（跨类加载器 / slate 换屏后类名判定）。
     */
    private static boolean shouldLeaveTo(Screen screen) {
        if (screen == null || !cutsceneActive()) {
            return false;
        }
        if (screen instanceof ReceivingLevelScreen || screen instanceof LevelLoadingScreen) {
            return true;
        }
        String name = screen.getClass().getName();
        return name.contains("ReceivingLevelScreen")
                || name.contains("LevelLoadingScreen")
                || name.contains("CinematicDimensionScreen");
    }

    /** 演出期间（含预布置黑屏与测试模式）——与 TravelersTitlesCompat.shouldHide 同口径。 */
    private static boolean cutsceneActive() {
        if (CutsceneClient.isPreloading() || Plot2CutsceneClient.isPreloading()) {
            return true;
        }
        return CutsceneSession.active() != null;
    }

    /**
     * 遮罩接管成功当帧调用：清掉 slate 的 leftToOther 缓存，使谓词结果当帧生效。
     * slate 缺席 / 未初始化时为空操作。
     */
    public static void onScreenTakenOver() {
        if (!ready || invalidate == null) {
            return;
        }
        try {
            invalidate.invoke(null);
        } catch (Throwable t) {
            LOGGER.warn("[slate-compat] invalidate failed, disabled: {}", t.toString());
            ready = false;
            failed = true;
        }
    }
}
