package sfmod.etbw2.narrative.mixin;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * 2.5.5 mixin 配置插件：按目标模组是否在场，逐条决定 mixin 是否应用。
 *
 * <p>{@link BossDialogEventHandlerMixin} 注入的是 {@code etbw2_boss_dialogs} 的类——
 * 该模组未安装时目标类不存在，若仍然应用 mixin 会在启动期报"目标类找不到"。
 * 这里在 mixin 配置装载阶段用 Forge 的 LoadingModList 探测，缺失时跳过该条，
 * 其余 mixin（原版目标）不受影响。</p>
 */
public final class NarrativeMixinPlugin implements IMixinConfigPlugin {

    /** BossDialogEventHandlerMixin 的简单类名。 */
    private static final String BOSS_DIALOG_MIXIN = "BossDialogEventHandlerMixin";
    /** 2.7.0：光影维度欺骗 mixin（针对 1.20.1 Forge Oculus 的 net.coderbot.iris 包名）。 */
    private static final String IRIS_MIXIN = "IrisCurrentDimensionMixin";
    /** 2.8.13：IC 离屏地形修复 mixin（原版 player→camera 坐标替换），Sodium 系渲染器在场时跳过。 */
    private static final String IC_LEVEL_MIXIN = "IcLevelRendererMixin";
    /** 与 IcLevelRendererMixin 冲突的 Sodium 系 WorldRendererMixin（冲突根源类）。 */
    private static final String SODIUM_WORLD_RENDERER_MIXIN =
            "me.jellysquid.mods.sodium.mixin.core.render.world.WorldRendererMixin";

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.endsWith(BOSS_DIALOG_MIXIN)) {
            boolean loaded = net.minecraftforge.fml.loading.FMLLoader.getLoadingModList()
                    .getModFileById("etbw2_boss_dialogs") != null;
            if (!loaded) {
                System.out.println("[etbw2_narrative][mixin] etbw2_boss_dialogs not installed — skipping "
                        + BOSS_DIALOG_MIXIN);
            }
            return loaded;
        }
        // 2.7.0：光影维度欺骗 mixin 只在 Oculus/Iris 目标类确实存在时应用。
        // 1.20.1 Forge Oculus = net.coderbot.iris.Iris（旧包名）。
        // 目标类不存在时跳过，避免启动期 "target class not found" 崩溃。
        if (mixinClassName.endsWith(IRIS_MIXIN)) {
            return classExists("net.coderbot.iris.Iris", IRIS_MIXIN);
        }
        // 2.8.13：IC 离屏地形修复只在原版渲染管线需要。Sodium/Embeddium/Oculus 会用
        // camera 位置组织区块网格（IC 离屏时 camera 已摆到 lane 坐标，地形本就正确），
        // 且其 WorldRendererMixin 同样改 setupRender 的 LocalPlayer.getX/Y/Z——
        // 同优先级(1000)合并注入会抛 InvalidInjectionException 导致启动崩溃。
        // 因此这类渲染优化在场时跳过本 mixin：既避开冲突，又不损失功能。
        if (mixinClassName.endsWith(IC_LEVEL_MIXIN)) {
            // 三道判据任一命中即跳过：mod id（Connector 下 Embeddium/Oculus/Sodium 均以这些 id 注册）、
            // 冲突根源类 WorldRendererMixin、Sodium 客户端主类。
            boolean sodiumFamily = isModLoaded("embeddium") || isModLoaded("sodium")
                    || isModLoaded("oculus") || isModLoaded("sodiumextras")
                    || renderOptimizerLoaded()
                    || classExistsQuiet(SODIUM_WORLD_RENDERER_MIXIN)
                    || classExistsQuiet("me.jellysquid.mods.sodium.client.SodiumClientMod")
                    || classExistsQuiet("net.coderbot.iris.Iris");
            if (sodiumFamily) {
                System.out.println("[etbw2_narrative][mixin] Sodium/Embeddium/Iris renderer present — skipping "
                        + IC_LEVEL_MIXIN + " (camera-driven chunk grid already handles IC lane)");
                return false;
            }
            return true;
        }
        return true;
    }

    private static boolean isModLoaded(String modId) {
        try {
            return net.minecraftforge.fml.loading.FMLLoader.getLoadingModList()
                    .getModFileById(modId) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 兜底：遍历已加载 mod 的 id/名称，命中任一渲染优化关键词即视为 Sodium 系在场。 */
    private static boolean renderOptimizerLoaded() {
        try {
            for (net.minecraftforge.forgespi.language.IModInfo info
                    : net.minecraftforge.fml.loading.FMLLoader.getLoadingModList().getMods()) {
                String text = (info.getModId() + " " + info.getDisplayName()).toLowerCase(java.util.Locale.ROOT);
                if (text.contains("sodium") || text.contains("embeddium") || text.contains("oculus")
                        || text.contains("rubidium") || text.contains("iris")) {
                    return true;
                }
            }
        } catch (Throwable t) {
            // 遍历失败时不擅自跳过，交给其余判据决定
        }
        return false;
    }

    private static boolean classExistsQuiet(String className) {
        try {
            Class.forName(className, false, NarrativeMixinPlugin.class.getClassLoader());
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean classExists(String className, String mixinName) {
        try {
            Class.forName(className, false, NarrativeMixinPlugin.class.getClassLoader());
            System.out.println("[etbw2_narrative][mixin] " + className + " found — applying " + mixinName);
            return true;
        } catch (Throwable t) {
            System.out.println("[etbw2_narrative][mixin] " + className + " absent — skipping " + mixinName);
            return false;
        }
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
