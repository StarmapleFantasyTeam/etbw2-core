package sfmod.etbw2.narrative;

import net.minecraftforge.fml.ModList;

/**
 * 软依赖探测（核心叙事三体 + 配套模组）。
 *
 * <p>本模组（etbw2_narrative，即「暗影之地 / shadowlands」叙事体验层）把剧情拆成多章，
 * 其中 plot2 依赖 {@code cataclysm}（灾变）、plot3 依赖 {@code deeperdarker}（幽邃黑暗）。
 * 这些模组在整合包内已预配置，故在整合包中剧情是<b>完整</b>的；若单独运行则对应章节
 * 按<b>软依赖</b>逻辑<b>删减</b>（不触发完整演出），绝不因缺失而崩溃。</p>
 *
 * <p>全部基于 {@link ModList#isLoaded(String)} 探测，无硬依赖、无反射。</p>
 */
public final class ModDeps {

    /** 灾变（L_Ender's Cataclysm）—— plot2 依赖它（触发/演出）。 */
    public static final String CATACLYSM = "cataclysm";
    /** 幽邃黑暗（Deeper and Darker）—— plot3 依赖它（维度 BGM / 叙述对象）。 */
    public static final String DEEPERDARKER = "deeperdarker";
    /** 暗影之地（Shadowlands）—— 本叙事层的主舞台维度来源。 */
    public static final String SHADOWLANDS = "shadowlands";
    /** 奥术秘境（Arcanmira）—— hydecg 海德对话依赖它（海德实体来源）。 */
    public static final String ARCANMIRA = "arcanmira";
    /** 帕秋莉手册（Patchouli）—— 《暗影图鉴》怪物百科的可选渲染依赖。 */
    public static final String PATCHOULI = "patchouli";

    private ModDeps() {
    }

    /** cataclysm（灾变）是否已加载。 */
    public static boolean isCataclysmLoaded() {
        return ModList.get().isLoaded(CATACLYSM);
    }

    /** deeperdarker（幽邃黑暗）是否已加载。 */
    public static boolean isDeeperDarkerLoaded() {
        return ModList.get().isLoaded(DEEPERDARKER);
    }

    /** shadowlands（暗影之地）是否已加载。 */
    public static boolean isShadowlandsLoaded() {
        return ModList.get().isLoaded(SHADOWLANDS);
    }

    /** arcanmira（奥术秘境）是否已加载——hydecg 海德对话依赖它。 */
    public static boolean isArcanmiraLoaded() {
        return ModList.get().isLoaded(ARCANMIRA);
    }

    /** patchouli（帕秋莉手册）是否已加载——《暗影图鉴》内容阅览依赖它。 */
    public static boolean isPatchouliLoaded() {
        return ModList.get().isLoaded(PATCHOULI);
    }
}
