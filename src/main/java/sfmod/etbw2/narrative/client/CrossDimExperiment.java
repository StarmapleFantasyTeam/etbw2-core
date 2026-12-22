package sfmod.etbw2.narrative.client;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 2.8.8 → 2.8.9：跨维度渲染「实验开关」判定中心 —— ImmersiveCinematics（sanzi）同款
 * 独立 ClientLevel 视图的试验入口，2.8.9 起<strong>已接入真实离屏渲染</strong>。
 *
 * <p><b>背景与历史教训</b>：本项目 plot1/plot3 当前走「把目标维度区块注入当前
 * ClientLevel」的注入式方案（见 {@link ShadowWorldManager} 类注释）。该方案是在
 * 2.6.5/2.6.6 用过 IC 同款「影子 ClientLevel + LevelRenderer.setLevel」后，因三条
 * 实机铁证（① setLevel 重建 GL arena 与在途网格上传竞争→崩溃 "Handle is not valid"；
 * ② Embeddium 不认手工维度→mesh compile 0/49 紫雾；③ 区块+arena 重建叠加→
 * GL_OUT_OF_MEMORY ×20）才换掉的。</p>
 *
 * <p><b>2.8.9 实装</b>：把 IC 的离屏 FBO + lane 合成 + IrisLaneState 字段级状态保存
 * 精简移植为 {@code client.ic.IcLaneRenderer} / {@code IcDimensionView}，开启实验开关
 * 且环境允许时 plot1/plot3 跨维度段改用独立视图离屏渲染；默认（开关关）仍走注入式，
 * 零行为变化。任何渲染失败（FBO 不完整 / GL 错误 / 连续异常）自动回退注入式。</p>
 *
 * <p><b>光影边界（2026-12-15 更正，推翻旧的光影硬回退）</b>：IC 作者实测在 Forge
 * Embeddium+Oculus / Fabric Sodium+Iris 光影下均可渲染独立 lane，配套 IrisLaneState
 * 逐字段保存恢复；{@code DimensionViews.acquire} 的拦截条件实为 {@code graphicsMode==FABULOUS}
 * （MC 原生"华丽"画质档，非 Iris/Oculus 光影）或试玩版。故本版策略：<strong>光影下走 IC
 * + IrisLaneState 保存恢复；仅当原生 FABULOUS 画质档时才回退注入式</strong>，不再因
 * "光影"二字一律回退（否则永远走不到 IC 路径，白费兼容机制）。{@link #isShadersActive()}
 * 保留用于状态展示（提示光影下已启用字段级保存恢复）。</p>
 */
public final class CrossDimExperiment {
    private static final Logger LOGGER = LoggerFactory.getLogger("etbw2_narrative");
    private static boolean warnedThisSession = false;

    private CrossDimExperiment() {
    }

    /** 玩家是否已开启实验开关（默认关闭）。 */
    public static boolean enabled() {
        return VisualConfig.crossDimExperimentEnabled();
    }

    /**
     * 当前是否处于光影 / FABULOUS 链路（IC 独立视图不support 的环境）。
     * 复用 {@link ShaderWorldSpoof#spoofAvailable()} 探测 Iris/Oculus（双包名反射、全容错），
     * 再补原版 FABULOUS 画质检测（同样用反射取 GraphicssStatus，避免映射名编译期耦合）。
     */
    public static boolean isShadersActive() {
        try {
            if (ShaderWorldSpoof.spoofAvailable()) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.options != null) {
                // 官方映射 graphicsMode() / srg m_232060_() → OptionInstance，再 .get() 取 GraphicsStatus。
                Object modeInstance = null;
                try {
                    modeInstance = mc.options.getClass().getMethod("graphicsMode").invoke(mc.options);
                } catch (NoSuchMethodException nsme) {
                    modeInstance = mc.options.getClass().getMethod("m_232060_").invoke(mc.options);
                }
                Object status = modeInstance == null ? null
                        : modeInstance.getClass().getMethod("get").invoke(modeInstance);
                return status != null && "FABULOUS".equalsIgnoreCase(status.toString());
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /**
     * 2.8.15：是否装载 Sodium 系渲染优化（Embeddium / Sodium / Rubidium / sodium-extras）。
     *
     * <p><b>为何要据此回退 IC 离屏路径</b>：Embeddium 的 {@code WorldRendererMixin}
     * 用 {@code @Overwrite} 整体重写了 {@code LevelRenderer.setupRender}，地形网格
     * 完全交给它自己 {@code setWorld} 绑定的 {@code SodiumWorldRenderer}。而 IC 的
     * 独立视图是手工 {@code new LevelRenderer + new ClientLevel}——这套渲染器不认领
     * 手工世界，区块虽喂进去了却编译不出网格（mesh compile 0 → 只有天空/实体，
     * 地形消失），正是本项目 2.6.6 实机踩过的老坑（见 ShadowWorldManager 类注释）。
     * 且 {@code IcLevelRendererMixin} 想注入的 {@code LocalPlayer.getX/Y/Z} 注入点在
     * Embeddium 重写后的 setupRender 里根本不存在，无法靠优先级修复。</p>
     *
     * <p>因此这类环境统一回退到 2.6.7+ 已验证的「注入式」：跨维度区块覆盖到玩家当前
     * ClientLevel，Embeddium 认领、地形正常、会话结束恢复干净。用 ModList 探测，
     * Connector 环境下 Embeddium 仍以这些 mod id 注册；全容错，探测失败不影响判定。</p>
     */
    private static boolean sodiumRendererPresent() {
        try {
            net.minecraftforge.fml.ModList mods = net.minecraftforge.fml.ModList.get();
            return mods.isLoaded("embeddium") || mods.isLoaded("sodium")
                    || mods.isLoaded("rubidium") || mods.isLoaded("sodiumextras");
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 当前是否为 MC 原生「华丽」画质档（FABULOUS）——IC 的 DimensionViews.acquire
     * 唯一真正会 fail 的配置边界。注意这与 Iris/Oculus 光影无关（光影下 graphicsMode
     * 通常保持 FANCY，不触发拦截）。
     */
    public static boolean isFabulousOnly() {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.options != null) {
                Object modeInstance = null;
                try {
                    modeInstance = mc.options.getClass().getMethod("graphicsMode").invoke(mc.options);
                } catch (NoSuchMethodException nsme) {
                    modeInstance = mc.options.getClass().getMethod("m_232060_").invoke(mc.options);
                }
                Object status = modeInstance == null ? null
                        : modeInstance.getClass().getMethod("get").invoke(modeInstance);
                return status != null && "FABULOUS".equalsIgnoreCase(status.toString());
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /**
     * 最终是否采用 IC 同款实验路径（2.8.9 起为真实渲染切换）。
     *
     * <p>开启实验开关即进入 IC 独立视图离屏渲染；<strong>光影下照常走 IC</strong>
     * （{@code IcIrisState} 字段级保存恢复保证主画面光影不被污染），仅当原生
     * FABULOUS 画质档（IC acquire 真正 fail 的边界）时回退注入式。</p>
     */
    public static boolean useIcStyle() {
        if (!enabled()) {
            return false;
        }
        // 2.8.15：原生 FABULOUS 档，或 Sodium 系渲染器在场（独立视图地形不被认领）→ 回退注入式。
        if (isFabulousOnly() || sodiumRendererPresent()) {
            return false;
        }
        return true;
    }

    /** 人类可读的当前判定理由（命令 status / 日志用）。 */
    public static String reason() {
        if (!enabled()) {
            return "实验开关关闭 → 使用现有注入式（默认、稳定）";
        }
        if (isFabulousOnly()) {
            return "已开启实验，但当前为原生 FABULOUS 画质档（IC acquire 不支持）→ 回退注入式";
        }
        if (sodiumRendererPresent()) {
            return "已开启实验，但检测到 Sodium/Embeddium 渲染器（重写 setupRender，独立视图地形不被认领）"
                    + "→ 自动回退注入式（地形正常、会话结束恢复干净）";
        }
        if (isShadersActive()) {
            return "已开启实验 + 光影环境 → 走 IC 独立视图离屏渲染（已启用 IrisLaneState 字段级保存恢复）";
        }
        return "已开启实验且无光影 → 走 IC 独立视图离屏渲染（实验路径）";
    }

    /** 实验开关的警告文案（开启时 / 会话首次进入时展示）。 */
    public static String warningText() {
        return "§e[ETBW2 实验功能] §f跨维度实验开关已开启：plot1/plot3 跨维度段将改用 IC 同款"
                + "独立视图离屏渲染（已移植 IrisLaneState 光影兼容）。此为本期前期测试特性，"
                + "本项目 2.6.6 曾因手工 setLevel 出现崩溃/紫雾/显存溢出，新路径为离屏 FBO 临时切换+逐字段恢复，"
                + "且连续失败会自动回退注入式。原生 FABULOUS 画质档、或装载 Embeddium/Sodium 时自动回退"
                + "（这类渲染器不认领独立视图、地形无法编译）。"
                + "若出现异常请用 §e/etbw2 crossdim off §f关闭。";
    }

    /**
     * 会话开始（{@link ShadowWorldManager#begin}）时记录一次实际采用的渲染路径。
     * 只在实验开启时输出，避免污染默认日志。2.8.9 起 IC 为真实渲染切换。
     */
    public static void onCrossDimSessionBegin(String dimId) {
        if (!enabled()) {
            return;
        }
        boolean ic = useIcStyle();
        LOGGER.info("[crossdim-exp] 跨维度会话开始 dim={} 采用={} 光影={} 判定={}",
                dimId, ic ? "IC独立视图离屏(实验)" : "注入式(回退)", isShadersActive(), reason());
        maybeWarn();
    }

    /**
     * 玩家开启警告：命令开启时立即提示一次；之后每个会话首次进入再提示一次，
     * 直到玩家用命令确认（acknowledged）。避免刷屏。
     */
    public static void maybeWarn() {
        if (!enabled()) {
            return;
        }
        if (VisualConfig.crossDimExperimentAck()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null) {
            return;
        }
        if (warnedThisSession) {
            return;
        }
        warnedThisSession = true;
        mc.player.sendSystemMessage(Component.literal(warningText()));
    }

    /** 玩家切换开关时复位"本会话已警告"标记，保证重新开启会再提示一次。 */
    public static void onToggle() {
        warnedThisSession = false;
    }

    /**
     * IC 同款独立视图的判定数据结构（2.8.8 契约 → 2.8.9 已由 client.ic 包实装）。
     *
     * <p>保留本类供命令/日志判定使用；真实渲染见 {@code IcDimensionView} /
     * {@code IcLaneRenderer} / {@code IcIrisState}。下列清单记录移植时对齐的四项能力。</p>
     */
    public static final class IcViewPlan {
        /** 目标维度 id（如 deeperdarker:otherside / shadowlands:shadow_forest）。 */
        public final String dimension;
        /** 视图中心（世界坐标）。 */
        public final net.minecraft.world.phys.Vec3 center;
        /** 视图半径（区块）。 */
        public final int radiusChunks;
        /** 是否允许在当前环境启用（已含光影回退判定）。 */
        public final boolean allowed;

        public IcViewPlan(String dimension, net.minecraft.world.phys.Vec3 center, int radiusChunks) {
            this.dimension = dimension;
            this.center = center;
            this.radiusChunks = radiusChunks;
            this.allowed = useIcStyle();
        }

        /**
         * 移植清单（IC 源码对照）：
         * <ol>
         *   <li>{@code DimensionViews.acquire}：为目标维度建独立 ClientLevel + LevelRenderer + LightTexture，按 dimId 缓存；</li>
         *   <li>服务端 {@code CameraViewManager} 下发目标维度原版 chunk 包喂给独立视图（本项目 ShadowWorldServer 已同源）；</li>
         *   <li>离屏 FBO 渲染 + {@code ic_lane_blit} 掩码合成回主画面（缺 shader 宁可跳过也不露底）；</li>
         *   <li>{@code IrisLaneState} 字段级保存/恢复 + {@code TransitionMode} 三态转场 + fov/zoom 双通道变焦。</li>
         * </ol>
         */
        public String migrationChecklist() {
            return "1) DimensionViews.acquire 独立视图; 2) 服务端下发维度区块包; "
                    + "3) 离屏 FBO + ic_lane_blit 合成; 4) IrisLaneState 字段级保存/恢复 + fov/zoom 变焦";
        }
    }
}
