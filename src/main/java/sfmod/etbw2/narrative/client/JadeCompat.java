package sfmod.etbw2.narrative.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;

/**
 * Jade（WAILA 类信息框）兼容桥：剧情演出期间隐藏 Jade 的目标信息框
 * （截图里的 "giu" 小白框即 Jade 绘制的物种名信息），CG 结束自动恢复。
 *
 * <p><b>实现</b>：Jade 11.x 的公开渲染前回调 {@code JadeBeforeRenderCallback}
 * （经 {@code WailaClientRegistration.instance().addBeforeRenderCallback} 注册）
 * 返回 {@code true} 即中断整个信息框渲染。回调在每次渲染时查询当前会话状态——
 * 任一演出激活（含预布置黑屏 / 测试模式）即隐藏。</p>
 *
 * <p><b>类加载安全</b>：本类仅在 Jade 实际存在时（{@code ModList.isLoaded("jade")}）
 * 才被调用加载；Jade 缺席时本类不加载、零开销。注册动作幂等（tryInit 只生效一次），
 * 注册失败（Jade 版本差异）仅告警，不影响演出本体。</p>
 */
public final class JadeCompat {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);
    private static boolean registered;

    private JadeCompat() {
    }

    /** 幂等注册（仅当 Jade 已加载时由客户端首 tick 调用）。 */
    public static void tryInit() {
        if (registered) {
            return;
        }
        registered = true;
        try {
            var reg = snownee.jade.impl.WailaClientRegistration.instance();
            reg.addBeforeRenderCallback(0,
                    (tooltip, rect, guiGraphics, accessor, colorSetting) -> shouldHide());
            // 关键：Jade 的回调容器经 PriorityStore 缓存排序结果（getSortedList 返回
            // 初始化时构建的 ImmutableList），注册后必须重新 sort() 才会生效——
            // 否则回调永远不会被调用（v1.5.7 的教训）。
            java.lang.reflect.Field f =
                    snownee.jade.impl.WailaClientRegistration.class.getDeclaredField("beforeRenderCallback");
            f.setAccessible(true);
            Object container = f.get(reg);
            container.getClass().getMethod("sort").invoke(container);
            LOGGER.info("[jade-compat] Jade overlay hide-while-cutscene registered (sorted)");
        } catch (Throwable t) {
            LOGGER.warn("[jade-compat] Jade compatibility unavailable ({}): {}", t.toString(), t.getMessage());
        }
    }

    /** 演出期间（含预布置黑屏与测试模式）隐藏 Jade 信息框。 */
    private static boolean shouldHide() {
        if (CutsceneClient.isPreloading() || Plot2CutsceneClient.isPreloading()) {
            return true;
        }
        return CutsceneSession.active() != null;
    }
}
