package sfmod.etbw2.narrative;

import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import sfmod.etbw2.narrative.BossCombatConfig;
import sfmod.etbw2.narrative.client.BossMusicConfig;
import sfmod.etbw2.narrative.client.VoiceConfig;
import sfmod.etbw2.narrative.cutscene.CutsceneConfig;
import sfmod.etbw2.narrative.network.NarrativePackets;

/**
 * 暗影笼罩 · 叙事体验（Etbw2 Narrative Experience）。
 *
 * <p>v1.0.0：战斗 BGM 配乐系统；v1.1.0 追加「维度环境 BGM」与「过场字幕桥接」；v1.2.0 追加「plot1cg 蜂后过场演出」；v1.2.1 为歌词层接入专属 TTF 字体并收紧竖排字距；v1.3.1 修复厄星 BOSS 战 BGM 检测（改为服务端权威）、主题曲同步播放、歌词圆体斜体 + ED 同款样式，并把 plot1cg 运镜升级为真正的多机位第三人称镜头（HUD / 手持隐藏）；v1.4.0 剧情结构大调整：</p>
 * <ul>
 *   <li><b>forestcg（新增）</b>：主题曲《暗影笼罩》+ 章节标题卡迁至「存档首次进入
 *       {@code shadowlands:shadow_forest}」时播放——玩家沿面朝方向自动前行 8 格，
 *       随后 53 秒小幅度第三人称运镜展示维度环境（越肩视角，绝不往地下走 / 不穿墙），
 *       全程主题曲 + 竖排歌词 + 五句玩家台词（「厄星」亮紫粗体），结尾章节标题卡；</li>
 *   <li><b>厄星击杀</b>：击杀 {@code shadowlands:doom_star} 不再有死亡特写——直接
 *       发放暗影之星 + 三句台词后回到游戏；</li>
 *   <li><b>plot1cg</b>：蜂后对白完整恢复（五语言，官方术语），主题曲 / 标题卡移除，
 *       剧情书自动发放全量移除（原 {@code rewardCommand} / {@code rewardItem} 配置项及执行代码一并删除）；</li>
 *   <li><b>测试指令</b>：{@code /etbw2 play_cg <plot1cg|forestcg|doomstarcg>} 以当前坐标触发
 *       运镜测试，长按空格结束（右下角常驻测试提示）；</li>
 *   <li><b>doomstarcg（新增）</b>：存档首次接近 {@code shadowlands:doom_star} 实体时触发
 *       「厄星初见 · 聚焦登场」过场——玩家原地驻足，相机环绕 / 推近聚焦厄星并播放主题曲
 *       《暗影笼罩》+ 玩家反应台词 + 「厄星」标题卡；每存档只播一次，不干扰后续战斗。</li>
 * </ul>
 * <p>既有能力：战斗 BGM（厄星之战 / 对抗孢子，服务端权威检测）、维度环境 BGM、
 * 过场字幕桥接（{@code /etbw2narrative subtitle play/stop} + cinematic_subtitles
 * 可选后端，缺失时降级 actionbar）均保持不变。</p>
 */
@Mod(Etbw2Narrative.MOD_ID)
public class Etbw2Narrative {

    public static final String MOD_ID = "etbw2_narrative";

    /** plot1cg（蜂后过场）注册名：{@code /etbw2 play_cg plot1cg}。 */
    public static final String CG_PLOT1 = "plot1cg";
    /** forestcg（暗影森林初见）注册名：{@code /etbw2 play_cg forestcg}。 */
    public static final String CG_FOREST = "forestcg";
    /** doomstarcg（厄星初见 · 聚焦登场）注册名：{@code /etbw2 play_cg doomstarcg}。 */
    public static final String CG_DOOMSTAR = "doomstarcg";
    /** plot2cg（灾变 · cataclysm）注册名：{@code /etbw2 play_cg plot2cg}（软依赖 cataclysm）。 */
    public static final String CG_PLOT2 = "plot2cg";
    /** plot3cg（幽邃黑暗 · deeperdarker）注册名：{@code /etbw2 play_cg plot3cg}（软依赖 deeperdarker）。 */
    public static final String CG_PLOT3 = "plot3cg";
    /** plot4cg（污秽之源）注册名：{@code /etbw2 play_cg plot4cg}（30 秒占位，运镜/触发待扩充）。 */
    public static final String CG_PLOT4 = "plot4cg";
    /** plot5cg（虚空回响）注册名：{@code /etbw2 play_cg plot5cg}（30 秒占位，运镜/触发待扩充）。 */
    public static final String CG_PLOT5 = "plot5cg";
    /** plot6cg（血色蔓延）注册名：{@code /etbw2 play_cg plot6cg}（30 秒占位，运镜/触发待扩充）。 */
    public static final String CG_PLOT6 = "plot6cg";
    /** hydecg（海德对话）注册名：{@code /etbw2 play_cg hydecg}（软依赖 arcanmira）。 */
    public static final String CG_HYDE = "hydecg";
    /** redknightcg（血红骑士真身 · 终局真相对话）注册名：{@code /etbw2 play_cg redknightcg}（软依赖 shadowlands）。 */
    public static final String CG_REDKNIGHT = "redknightcg";
    /** prologuecg（序章 · 最后一缕阳光）注册名：{@code /etbw2 play_cg prologuecg}（触发 = 首次进入天境维度）。 */
    public static final String CG_PROLOGUE = "prologuecg";
    /** ED 片尾演出（演出类型 ENDING）注册名：{@code /etbw2 play_ed @目标选择器}。 */
    public static final String CG_ED = "ed";

    // ---- v3 分镜表占位 CG（#9~#19，除 plot5/plot6）；复用 PlotStub 30 秒占位镜 ----
    // 文档保留 ~ 标记作为未实装标记，仅游戏内先接入占位；运镜规划确定后再替换为正式演出。
    /** sculkcg（幽匿本源，v3 #10/#14）占位注册名。 */
    public static final String CG_SCULK = "sculkcg";
    /** arcanmiracg（初探奥术秘境，v3 #11）占位注册名。 */
    public static final String CG_ARCANMIRA = "arcanmiracg";
    /** overlordcg（奥术领主 B 段，v3 #12）占位注册名。 */
    public static final String CG_OVERLORD = "overlordcg";
    /** overlordexitcg（奥术领主 C 段，v3 #13）占位注册名。 */
    public static final String CG_OVERLORD_EXIT = "overlordexitcg";
    /** destroyer_boss_spawn（毁灭者出场，v3 #15）占位注册名。 */
    public static final String CG_DESTROYER_SPAWN = "destroyer_boss_spawn";
    /** mourners_boss_spawn（悼亡者出场/时间扭曲，v3 #16）占位注册名。 */
    public static final String CG_MOURNERS_SPAWN = "mourners_boss_spawn";
    /** ender_guarder_spawn（末影守卫出场，v3 #17）占位注册名。 */
    public static final String CG_ENDER_GUARDER_SPAWN = "ender_guarder_spawn";
    /** opening_ender_portal（末地创世传送门，v3 #18）占位注册名。 */
    public static final String CG_OPENING_ENDER_PORTAL = "opening_ender_portal";
    /** shadow_troll_spawn（渊影巨魔出场，v3 #19）占位注册名。 */
    public static final String CG_SHADOW_TROLL_SPAWN = "shadow_troll_spawn";

    // ---- 2026-12-11 实装批次：正式分镜 CG（维度首入） ----
    /** endcg（末地初见）注册名：{@code /etbw2 play_cg endcg}。触发 = 首次进入末地。 */
    public static final String CG_END = "endcg";
    /** glowshroomcg（辉光蘑菇森林初见）注册名。触发 = 首次进入 glowshroom_forest。 */
    public static final String CG_GLOWSHROOM = "glowshroomcg";

    /**
     * v3 新增占位 CG 注册名集合（2026-12-11 实装后瘦身：sculkcg / arcanmiracg 升级为
     * 正式分镜（DimCgCutsceneClient）；ender_guarder_spawn 恢复完整叙事 CG；
     * opening_ender_portal 轻演出化——四者不再复用 PlotStub 占位镜）。
     * 用于命令建议/校验与各分发点统一判定，避免多处硬编码遗漏。
     */
    public static final String[] CG_V3_STUBS = {
            CG_OVERLORD, CG_OVERLORD_EXIT,
            CG_DESTROYER_SPAWN, CG_MOURNERS_SPAWN, CG_SHADOW_TROLL_SPAWN
    };

    /** 是否为复用 PlotStub 占位镜的 CG（plot5 + C 类轻演出占位；不含 plot6=redknight）。 */
    public static boolean isStubCg(String cg) {
        if (CG_PLOT5.equals(cg)) {
            return true;
        }
        for (String s : CG_V3_STUBS) {
            if (s.equals(cg)) {
                return true;
            }
        }
        return false;
    }

    public Etbw2Narrative() {
        IEventBus modEventBus = FMLJavaModLoadingContext.get().getModEventBus();

        // 音效注册（SOUND_EVENT 属于注册表，必须走模组事件总线）
        ModSounds.register(modEventBus);

        // 叙事实体注册（etbw2_narrative:desert_dragon 沙漠巨龙，plot2cg 叙事专用）
        ModEntities.register(modEventBus);

        // 物品注册已整体迁出：V1.6.7《暗影手册》→ 核心模组；2.2.10 三颗叙事之眼
        // （暗影/剧毒/悼亡）→ 核心模组 etbw2（ModItems.SHADOW_EYE 等，etbw2:shadow_eye）。
        // 本模组不再注册任何物品。

        // 客户端配置：总开关 / 配乐音量 / 维度-音乐映射表
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, BossMusicConfig.SPEC);

        // 2.7.3：剧情配音预留配置（当前不发声，默认关闭；将来接入音频素材后启用）——独立文件名避免冲突。
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, VoiceConfig.SPEC,
                "etbw2_narrative-voice.toml");

        // BOSS 战斗 BGM 检测配置（COMMON：服务端权威）：BOSS-音乐映射表 / 触发半径 / 目标判定 / 扫描频率
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, BossCombatConfig.SPEC);

        // 过场演出配置（COMMON）：plot1cg / forestcg / 厄星击杀
        // 注意：必须指定独立文件名，否则与 BossCombatConfig 的默认
        // etbw2_narrative-common.toml 冲突，导致「Config conflict detected!」。
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, CutsceneConfig.SPEC,
                "etbw2_narrative-cutscene.toml");

        // 过场字幕网络通道（服务端 → 客户端）。两侧均注册，包只在客户端处理。
        NarrativePackets.register();

        // 客户端 tick 逻辑（BOSS 扫描 + 音乐压制/恢复 + 过场字幕推进）由
        // NarrativeClientEvents 上的 @Mod.EventBusSubscriber(value = Dist.CLIENT)
        // 自动注册，专用服务器不加载。
        ModSounds.logRegistrySummary();
    }
}
