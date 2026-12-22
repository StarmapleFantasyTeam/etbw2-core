package sfmod.etbw2.narrative.cutscene;

import net.minecraftforge.common.ForgeConfigSpec;

/**
 * 过场演出配置（COMMON，服务端为主）：
 * <ul>
 *   <li>{@code cutscene}：plot1cg 蜂后过场（第一章对白 + 暗影之日 + 死亡特写）；</li>
 *   <li>{@code forestcg}：暗影森林初见 CG（前行 8 格 + 运镜 + 主题曲 + 章节标题卡）；</li>
 *   <li>{@code doomstar}：厄星击杀奖励 + 台词。</li>
 *   <li>{@code doomstarcg}：厄星击杀过场 · 玩家叙事（击杀厄星后触发）。</li>
 *   <li>{@code plot2cg}：灾变（cataclysm）剧情过场——软依赖 cataclysm，未安装则删减。</li>
 *   <li>{@code plot3cg}：幽邃黑暗（deeperdarker）剧情过场——软依赖 deeperdarker，未安装则删减；
 *       由 cataclysm BOSS 击杀触发，叙述对象为 deeperdarker 维度。</li>
 *   <li>{@code plot4cg}：《污秽之源》先驱者濒死过场——拦截先驱者的致死一击，
 *       播放濒死 CG（故障粒子 + 机械断语），结尾真正击杀。</li>
 * </ul>
 */
public final class CutsceneConfig {

    public static final ForgeConfigSpec SPEC;

    /** 过场演出总开关。 */
    public static final ForgeConfigSpec.BooleanValue ENABLED;
    /** 蜂后实体注册名。 */
    public static final ForgeConfigSpec.ConfigValue<String> QUEEN_BEE_ID;
    /** 临时平原村庄与 BOSS 的水平距离（格）。 */
    public static final ForgeConfigSpec.IntValue VILLAGE_DISTANCE;
    /** 暗影之日演出（需安装探光·暗影雾霾机制 shadow_fog；未安装时自动跳过该环节）。 */
    public static final ForgeConfigSpec.BooleanValue SHADOW_SUN_ENABLED;
    /** 临时平原村庄演出开关。 */
    public static final ForgeConfigSpec.BooleanValue VILLAGE_ENABLED;
    /** 演出期间原版音乐压制时长（秒，覆盖整个过场 + 余量）。 */
    public static final ForgeConfigSpec.IntValue MUSIC_SUPPRESS_SECONDS;

    /** plot1 战斗期静默预载总开关（关闭 = 闸门直接放行，保持旧行为击杀即播）。 */
    public static final ForgeConfigSpec.BooleanValue PLOT1_PRELOAD_ENABLED;
    /** 战斗期静默预载的清理判定半径（格）——「无玩家在此半径内」是清理条件之一。 */
    public static final ForgeConfigSpec.IntValue PLOT1_PRELOAD_RANGE;
    /** 蜂后连续多少秒未受到任何伤害才允许清理（还需同时满足半径外条件）。 */
    public static final ForgeConfigSpec.IntValue PLOT1_PRELOAD_IDLE_SECONDS;

    /** forestcg 总开关。 */
    public static final ForgeConfigSpec.BooleanValue FOREST_CG_ENABLED;
    /** 触发 forestcg 的维度注册名。 */
    public static final ForgeConfigSpec.ConfigValue<String> FOREST_DIMENSION_ID;
    /** forestcg 期间原版音乐压制时长（秒）。 */
    public static final ForgeConfigSpec.IntValue FOREST_MUSIC_SUPPRESS_SECONDS;

    /** 厄星击杀奖励 + 台词总开关。 */
    public static final ForgeConfigSpec.BooleanValue DOOM_STAR_KILL_ENABLED;
    /** 厄星实体注册名。 */
    public static final ForgeConfigSpec.ConfigValue<String> DOOM_STAR_ID;
    /** 击杀奖励物品注册名（留空 = 不发放）。 */
    public static final ForgeConfigSpec.ConfigValue<String> DOOM_STAR_REWARD_ITEM;
    /** 击杀后三句玩家台词开关。 */
    public static final ForgeConfigSpec.BooleanValue DOOM_STAR_KILL_DIALOGUE;

    /** 厄星击杀过场（doomstarcg）总开关。 */
    public static final ForgeConfigSpec.BooleanValue DOOM_STAR_CG_ENABLED;
    /** doomstarcg 期间原版音乐压制时长（秒）。 */
    public static final ForgeConfigSpec.IntValue DOOM_STAR_CG_MUSIC_SUPPRESS_SECONDS;

    /** plot2cg（灾变）总开关——软依赖 cataclysm，未安装则剧情删减。 */
    public static final ForgeConfigSpec.BooleanValue PLOT2_CG_ENABLED;
    /** plot2cg 期间原版音乐压制时长（秒，覆盖整个过场 + 余量）。 */
    public static final ForgeConfigSpec.IntValue PLOT2_MUSIC_SUPPRESS_SECONDS;

    /** plot3cg（幽邃黑暗）总开关——软依赖 deeperdarker，未安装则剧情删减。 */
    public static final ForgeConfigSpec.BooleanValue PLOT3_CG_ENABLED;
    /** 触发 plot3cg 的 cataclysm BOSS 实体注册名（击杀该 BOSS 后触发）。 */
    public static final ForgeConfigSpec.ConfigValue<String> PLOT3_TRIGGER_BOSS_ID;
    /** plot3cg 期间原版音乐压制时长（秒，覆盖整个过场 + 余量）。 */
    public static final ForgeConfigSpec.IntValue PLOT3_MUSIC_SUPPRESS_SECONDS;
    /** plot3cg ⑨ 段跨维度特写的迷宫所在维度（数据包 etbw2-otherside-labyrinth 迁移目标）。 */
    public static final ForgeConfigSpec.ConfigValue<String> PLOT3_LABYRINTH_DIMENSION_ID;

    /** plot4cg（先驱者濒死过场）总开关。 */
    public static final ForgeConfigSpec.BooleanValue PLOT4_CG_ENABLED;
    /** 触发 plot4cg 的先驱者实体注册名（对该 BOSS 造成致死伤时触发）。 */
    public static final ForgeConfigSpec.ConfigValue<String> PLOT4_TRIGGER_BOSS_ID;
    /** plot4cg 期间原版音乐压制时长（秒，覆盖整个过场 + 余量）。 */
    public static final ForgeConfigSpec.IntValue PLOT4_MUSIC_SUPPRESS_SECONDS;
    /** plot4cg 故障爆点音效开关（机械损坏 SFX，跟随爆炸粒子爆点）。 */
    public static final ForgeConfigSpec.BooleanValue PLOT4_SFX_ENABLED;
    /** plot4cg 故障爆点音效音量（0~2）。 */
    public static final ForgeConfigSpec.DoubleValue PLOT4_SFX_VOLUME;
    /** plot4cg 污秽群系实景切镜总开关（软依赖 defiledlands；未装/找不到群系自动降级）。 */
    public static final ForgeConfigSpec.BooleanValue PLOT4_DEFILED_SCENE_ENABLED;
    /** 污秽群系搜索半径（格）。 */
    public static final ForgeConfigSpec.IntValue PLOT4_DEFILED_SEARCH_RADIUS;

    /** hydecg（海德对话）总开关——软依赖 arcanmira，未安装则整段休眠。 */
    public static final ForgeConfigSpec.BooleanValue HYDE_CG_ENABLED;
    /** 触发 hydecg 的海德实体注册名（右键触发）。 */
    public static final ForgeConfigSpec.ConfigValue<String> HYDE_NPC_ID;
    /** hydecg 期间原版音乐压制时长（秒；默认 0 = 不压制，让奥术秘境维度曲自然延续）。 */
    public static final ForgeConfigSpec.IntValue HYDE_MUSIC_SUPPRESS_SECONDS;

    /** redknightcg（血红骑士真身对话）总开关——软依赖 shadowlands，未安装则整段休眠。 */
    public static final ForgeConfigSpec.BooleanValue REDKNIGHT_CG_ENABLED;
    /** 血红骑士（假身）实体注册名（玩家击杀后在原地生成真身 NPC）。 */
    public static final ForgeConfigSpec.ConfigValue<String> REDKNIGHT_BOSS_ID;
    /** redknightcg 期间原版音乐压制时长（秒）。 */
    public static final ForgeConfigSpec.IntValue REDKNIGHT_MUSIC_SUPPRESS_SECONDS;

    /** prologuecg（序章）开关。 */
    public static final ForgeConfigSpec.BooleanValue PROLOGUE_CG_ENABLED;
    /** 触发 prologuecg 的天境维度注册名（玩家首次进入该维度时触发）。 */
    public static final ForgeConfigSpec.ConfigValue<String> PROLOGUE_DIMENSION_ID;
    /** prologuecg 期间原版音乐压制时长（秒）——序章无自带 BGM，默认 0 延续天境维度曲。 */
    public static final ForgeConfigSpec.IntValue PROLOGUE_MUSIC_SUPPRESS_SECONDS;

    /** plot1cg 结尾紫水晶巨蟹彩蛋段开关——软依赖 cataclysm（amethyst_nest / amethyst_crab），缺失则跳过。 */
    public static final ForgeConfigSpec.BooleanValue AMETHYST_ENABLED;
    /** 紫水晶巨蟹在玩家身前生成的水平距离（格，仅作运镜取景的「幻视」实体，不真实位于地下巢穴）。 */
    public static final ForgeConfigSpec.IntValue AMETHYST_SPAWN_DISTANCE;

    /** plot1cg 渊影巨魔 BOSS 跨维度召唤段开关——软依赖 shadowlands + 主模组（shadow_arena / shadow_altar / abyssal_shadow_troll），缺失则跳过。 */
    public static final ForgeConfigSpec.BooleanValue TROLL_BOSS_ENABLED;
    /** 暗影森林维度注册名（BOSS 竞技场所在维度）。 */
    public static final ForgeConfigSpec.ConfigValue<String> TROLL_DIMENSION_ID;
    /** 暗影竞技场结构注册名（内含中心渊影祭坛）。 */
    public static final ForgeConfigSpec.ConfigValue<String> TROLL_ARENA_STRUCTURE_ID;
    /** 渊影祭坛方块注册名（竞技场中心，自带召唤特效）。 */
    public static final ForgeConfigSpec.ConfigValue<String> TROLL_ALTAR_BLOCK_ID;
    /** 渊影·黯噬巨魔 BOSS 实体注册名（主模组来源）。 */
    public static final ForgeConfigSpec.ConfigValue<String> TROLL_BOSS_ID;
    public static final ForgeConfigSpec.ConfigValue<String> TROLL_FOREST_BIOME_ID;
    public static final ForgeConfigSpec.ConfigValue<String> TROLL_ARENA_TEMPLATE_ID;
    public static final ForgeConfigSpec.IntValue TROLL_BIOME_SEARCH_RADIUS;
    /** 2.2.8_pre2：预布置期暗影森林维度预热往返开关——把首次跨维度加载卡顿消化在黑屏期，避免演出中两套时钟脱钩。 */
    public static final ForgeConfigSpec.BooleanValue FOREST_WARMUP_ENABLED;
    /** 预热往返等待客户端就绪回报的超时（tick，20Hz）；超时后强行继续，防止单客户端卡死整场。 */
    public static final ForgeConfigSpec.IntValue FOREST_WARMUP_TIMEOUT_TICKS;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        b.comment("plot1cg cutscene (Queen Bee · Chapter 1) / 蜂后过场演出（第一章）").push("cutscene");
        ENABLED = b.comment("Enable the plot1cg cutscene / 启用 plot1cg 过场演出")
                .define("enabled", true);
        QUEEN_BEE_ID = b.comment("Queen Bee entity registry id / 蜂后实体注册名")
                .define("queenBeeId", "queen_bee:queen_bee");
        VILLAGE_DISTANCE = b.comment("Horizontal distance of the temporary plains village from the boss (blocks) / 临时平原村庄与 BOSS 的距离")
                .defineInRange("villageDistance", 52, 32, 128);
        SHADOW_SUN_ENABLED = b.comment("Shadow Sun staging (requires optional shadow_fog mod; skipped when absent) / 暗影之日演出")
                .define("shadowSunStaging", true);
        VILLAGE_ENABLED = b.comment("Temporary plains village staging / 临时平原村庄演出")
                .define("villageStaging", true);
        MUSIC_SUPPRESS_SECONDS = b.comment("Vanilla music suppression duration for the cutscene (seconds) / 过场期间原版音乐压制秒数")
                .defineInRange("musicSuppressSeconds", 105, 30, 600);
        b.pop();

        b.comment("plot1 battle-time silent preload & kill gate (2.7.4) / plot1 战斗期静默预载与击杀闸门").push("plot1Preload");
        PLOT1_PRELOAD_ENABLED = b.comment("Silently preload the cutscene scenes during the Queen Bee fight; while preload is incomplete, lethal hits are absorbed (no HP loss) and the gate only opens once preload finishes, so the killing blow plays the cutscene seamlessly with no loading screen / 蜂后战斗期间后台静默预载剧情场景；预载未完成时致命伤被吸收（不掉血），预载完成后闸门打开，下一击直接无缝开播，全程无加载画面。关闭时闸门直接放行（旧行为：击杀即播）")
                .define("enabled", true);
        PLOT1_PRELOAD_RANGE = b.comment("Cleanup check radius around the boss (blocks): preload is only cleared on 60s-of-no-damage + no player within this radius, or on player logout / 清理判定半径（格）：仅「超时无伤害 且 无玩家在此半径内」或玩家退档时清理，玩家死亡不清理（留窗口回来补刀）")
                .defineInRange("range", 100, 16, 512);
        PLOT1_PRELOAD_IDLE_SECONDS = b.comment("Seconds without any damage to the boss before cleanup is considered (must ALSO be no player within range) / 蜂后连续多少秒未受任何伤害才允许清理（还须同时无玩家在半径内）")
                .defineInRange("idleTimeoutSeconds", 60, 10, 600);
        b.pop();

        b.comment("forestcg first-entry cutscene (Shadow Forest · Chapter 1 title card) / 暗影森林初见过场（第一章标题卡）").push("forestcg");
        FOREST_CG_ENABLED = b.comment("Enable the forestcg cutscene (plays once per save on first entering the dimension) / 启用 forestcg（每存档首次进入该维度播放一次）")
                .define("enabled", true);
        FOREST_DIMENSION_ID = b.comment("Dimension registry id that triggers the forestcg / 触发 forestcg 的维度注册名")
                .define("dimensionId", "shadowlands:shadow_forest");
        FOREST_MUSIC_SUPPRESS_SECONDS = b.comment("Vanilla music suppression duration for the forest cutscene (seconds) / 森林过场原版音乐压制秒数")
                .defineInRange("musicSuppressSeconds", 70, 30, 600);
        b.pop();

        b.comment("Doom Star kill reward & dialogue / 厄星击杀奖励与台词").push("doomstar");
        DOOM_STAR_KILL_ENABLED = b.comment("Enable the Doom Star kill reward + dialogue / 启用厄星击杀奖励与台词")
                .define("killEnabled", true);
        DOOM_STAR_ID = b.comment("Doom Star entity registry id / 厄星实体注册名")
                .define("bossId", "shadowlands:doom_star");
        DOOM_STAR_REWARD_ITEM = b.comment("Reward item registry id (empty = none) / 击杀奖励物品注册名（留空不发放）")
                .define("rewardItem", "etbw2:shadow_star");
        DOOM_STAR_KILL_DIALOGUE = b.comment("Show the 3 player lines after the kill / 击杀后播放三句玩家台词")
                .define("killDialogue", true);
        b.pop();

        b.comment("doomstarcg kill cutscene (Doom Star defeated · player narrative) / 厄星击杀过场（玩家叙事）").push("doomstarcg");
        DOOM_STAR_CG_ENABLED = b.comment("Enable the doomstarcg cutscene (plays once per save after the player first kills the Doom Star) / 启用 doomstarcg（每存档首次击杀厄星后播放一次）")
                .define("enabled", true);
        DOOM_STAR_CG_MUSIC_SUPPRESS_SECONDS = b.comment("Vanilla music suppression duration for the Doom Star cutscene (seconds) / 厄星过场原版音乐压制秒数")
                .defineInRange("musicSuppressSeconds", 50, 30, 600);
        b.pop();

        b.comment("plot2cg cataclysm cutscene (soft-depends on cataclysm; trimmed when absent) / plot2cg 灾变剧情过场（软依赖 cataclysm，缺失时删减）").push("plot2cg");
        PLOT2_CG_ENABLED = b.comment("Enable the plot2cg cutscene (requires cataclysm loaded; skipped when absent) / 启用 plot2cg（需 cataclysm 已加载，缺失则跳过）")
                .define("enabled", true);
        PLOT2_MUSIC_SUPPRESS_SECONDS = b.comment("Vanilla music suppression duration for the plot2 cutscene (seconds) / plot2 过场原版音乐压制秒数")
                .defineInRange("musicSuppressSeconds", 200, 30, 600);
        b.pop();

        b.comment("plot3cg deeperdarker cutscene (soft-depends on deeperdarker; trimmed when absent) / plot3cg 幽邃黑暗剧情过场（软依赖 deeperdarker，缺失时删减）").push("plot3cg");
        PLOT3_CG_ENABLED = b.comment("Enable the plot3cg cutscene (requires deeperdarker loaded; skipped when absent) / 启用 plot3cg（需 deeperdarker 已加载，缺失则跳过）")
                .define("enabled", true);
        // 2.8.3：灾变（Cataclysm 3.29+）中咒翼灵骸的实体注册名是 maledictus；
        // 旧默认 void_shadow 在灾变里并不存在，导致 plot3 正式演出永远无法触发。
        PLOT3_TRIGGER_BOSS_ID = b.comment("Cataclysm boss entity registry id that triggers plot3cg on kill / 击杀后触发 plot3cg 的 cataclysm BOSS 实体注册名 (Maledictus = cataclysm:maledictus)")
                .define("triggerBossId", "cataclysm:maledictus");
        PLOT3_MUSIC_SUPPRESS_SECONDS = b.comment("Vanilla music suppression duration for the plot3 cutscene (seconds) / plot3 过场原版音乐压制秒数")
                .defineInRange("musicSuppressSeconds", 180, 30, 600);
        PLOT3_LABYRINTH_DIMENSION_ID = b.comment("Dimension id hosting the DNL labyrinth for the plot3 cross-dimension close-up / plot3 跨维度特写的迷宫所在维度（etbw2-otherside-labyrinth 数据包迁移目标）")
                .define("labyrinthDimensionId", "deeperdarker:otherside");
        b.pop();

        b.comment("plot4cg harbinger near-death cutscene (Harbinger · Source of Filth) / plot4cg 先驱者濒死过场（污秽之源）").push("plot4cg");
        PLOT4_CG_ENABLED = b.comment("Enable the plot4cg cutscene (intercepts the killing blow on the Harbinger, plays the near-death cutscene, then truly kills it) / 启用 plot4cg（拦截对先驱者的致死一击，播放濒死过场，结尾真正击杀）")
                .define("enabled", true);
        PLOT4_TRIGGER_BOSS_ID = b.comment("Harbinger entity registry id that triggers plot4cg on lethal damage / 触发 plot4cg 的先驱者实体注册名")
                .define("triggerBossId", "cataclysm:harbinger");
        PLOT4_MUSIC_SUPPRESS_SECONDS = b.comment("Vanilla music suppression duration for the plot4 cutscene (seconds) / plot4 过场原版音乐压制秒数")
                .defineInRange("musicSuppressSeconds", 60, 30, 600);
        PLOT4_SFX_ENABLED = b.comment("Play the one-shot mechanical damage SFX on each malfunction explosion burst of the plot4 cutscene (2D, master category) / plot4 故障爆炸爆点播放一次性机械损坏音效（2D，master 分类）")
                .define("malfunctionSfxEnabled", true);
        PLOT4_SFX_VOLUME = b.comment("Volume of the malfunction SFX (0~2) / 机械损坏音效音量")
                .defineInRange("malfunctionSfxVolume", 1.0, 0.0, 2.0);
        PLOT4_DEFILED_SCENE_ENABLED = b.comment("Enable the live-scene camera detour to the nearest defiled biome during the plot4 cutscene dialogue (soft-depends on defiledlands; gracefully falls back to the original 6-camera rig when the mod is absent or no biome is found in range) / 启用 plot4 台词段的污秽群系实景切镜（软依赖 defiledlands；模组缺失或范围内找不到群系时自动降级回原 6 机位）")
                .define("defiledSceneEnabled", true);
        PLOT4_DEFILED_SEARCH_RADIUS = b.comment("Search radius (blocks) for the nearest defiled biome / 污秽群系搜索半径（格）")
                .defineInRange("defiledSearchRadius", 1024, 256, 8192);
        b.pop();

        b.comment("prologuecg prologue cutscene (triggers once per save on first entering the Aether dimension) / prologuecg 序章过场（玩家首次进入天境维度时触发，每存档一次）").push("prologuecg");
        PROLOGUE_CG_ENABLED = b.comment("Enable the prologuecg cutscene (pure camera showcase, no dialogue; title card at the end) / 启用 prologuecg（纯运镜无台词，结尾序章标题卡）")
                .define("enabled", true);
        PROLOGUE_DIMENSION_ID = b.comment("Dimension registry id that triggers prologuecg on first entry / 首次进入时触发 prologuecg 的维度注册名")
                .define("dimensionId", "aether:the_aether");
        PROLOGUE_MUSIC_SUPPRESS_SECONDS = b.comment("Vanilla music suppression duration for the prologue cutscene (seconds; 0 = keep the Aether dimension music playing) / 序章过场原版音乐压制秒数（0 = 不压制，延续天境维度曲）")
                .defineInRange("musicSuppressSeconds", 0, 0, 600);
        b.pop();

        b.comment("hydecg Hyde dialogue cutscene (soft-depends on arcanmira; dormant when absent) / hydecg 海德对话过场（软依赖 arcanmira，缺失时休眠）").push("hydecg");
        HYDE_CG_ENABLED = b.comment("Enable the hydecg cutscene (plays once per save on right-clicking the Hyde NPC) / 启用 hydecg（每存档右键海德触发一次）")
                .define("enabled", true);
        HYDE_NPC_ID = b.comment("Hyde NPC entity registry id (right-click to trigger) / 触发 hydecg 的海德实体注册名")
                .define("npcId", "arcanmira:serene_hyde");
        HYDE_MUSIC_SUPPRESS_SECONDS = b.comment("Vanilla music suppression duration for the hyde cutscene (seconds; 0 = keep the arcanmira dimension music playing) / 海德过场原版音乐压制秒数（0 = 不压制，延续维度曲）")
                .defineInRange("musicSuppressSeconds", 0, 0, 600);
        b.pop();

        b.comment("redknightcg Red Knight truth-dialogue cutscene (soft-depends on shadowlands; dormant when absent) / redknightcg 血红骑士真身对话过场（软依赖 shadowlands，缺失时休眠）").push("redknightcg");
        REDKNIGHT_CG_ENABLED = b.comment("Enable the redknightcg flow (kill the fake knight -> a no-AI truth NPC spawns on the spot -> right-click it to play the dialogue once per save -> the NPC is removed at the end) / 启用 redknightcg 全流程（击杀假身 → 原地生成无 AI 真身 NPC → 右键播放对话（每存档一次）→ 结束移除 NPC）")
                .define("enabled", true);
        REDKNIGHT_BOSS_ID = b.comment("Red Knight (fake) entity registry id that spawns the truth NPC on kill / 击杀后生成真身 NPC 的血红骑士（假身）实体注册名")
                .define("bossId", "shadowlands:the_red_knight");
        REDKNIGHT_MUSIC_SUPPRESS_SECONDS = b.comment("Vanilla music suppression duration for the redknight cutscene (seconds) / 真身过场原版音乐压制秒数")
                .defineInRange("musicSuppressSeconds", 60, 0, 600);
        b.pop();

        b.comment("plot1cg amethyst crab easter-egg segment (soft-depends on cataclysm; trimmed when absent) / plot1cg 紫水晶巨蟹彩蛋段（软依赖 cataclysm，缺失时跳过）").push("amethyst");
        AMETHYST_ENABLED = b.comment("Enable the amethyst crab (cataclysm:amethyst_crab) easter-egg shot at the end of plot1cg (requires cataclysm loaded; skipped when absent) / 启用紫水晶巨蟹彩蛋镜头（需 cataclysm 已加载，缺失则跳过）")
                .define("enabled", true);
        AMETHYST_SPAWN_DISTANCE = b.comment("Horizontal distance in front of the player where the amethyst crab vision-entity is spawned for the camera shot (blocks) / 紫水晶巨蟹幻视实体的生成距离（格）")
                .defineInRange("spawnDistance", 7, 3, 16);
        b.pop();

        b.comment("plot1cg Abyssal Shadow Troll cross-dimension summon segment (soft-depends on shadowlands + main mod; trimmed when absent) / plot1cg 渊影巨魔跨维度召唤段（软依赖 shadowlands + 主模组，缺失则跳过）").push("trollboss");
        TROLL_BOSS_ENABLED = b.comment("Enable the cross-dimension Shadow Arena + Abyssal Shadow Troll summon shot / 启用跨维度暗影竞技场 + 渊影巨魔召唤镜头")
                .define("enabled", true);
        TROLL_DIMENSION_ID = b.comment("Shadow Forest dimension id hosting the arena / 竞技场所在的暗影森林维度注册名")
                .define("dimensionId", "shadowlands:shadow_forest");
        TROLL_ARENA_STRUCTURE_ID = b.comment("Shadow Arena structure id (center holds the abyssal altar) / 暗影竞技场结构注册名（中心为渊影祭坛）")
                .define("arenaStructureId", "etbw2:shadow_arena");
        TROLL_ALTAR_BLOCK_ID = b.comment("Abyssal altar block id at the arena center (has built-in summon VFX) / 竞技场中心的渊影祭坛方块注册名（自带召唤特效）")
                .define("altarBlockId", "etbw2:shadow_altar");
        TROLL_BOSS_ID = b.comment("Abyssal Shadow Troll entity id (from the main mod) / 渊影·黯噬巨魔实体注册名（主模组来源）")
                .define("bossId", "etbw2:abyssal_shadow_troll");
        TROLL_FOREST_BIOME_ID = b.comment("Biome to search for the temporary Shadow Arena site (red cactus forest, a member of #shadowlands:is_shadow_forest) / 临时暗影竞技场的落点群系（红仙人掌林，属 #shadowlands:is_shadow_forest 家族）")
                .define("forestBiomeId", "shadowlands:red_cactus_forest");
        TROLL_ARENA_TEMPLATE_ID = b.comment("Structure template NBT id used to temporarily generate the arena (data/<ns>/structures/<path>.nbt from the main mod) / 临时生成竞技场用的结构模板 NBT（主模组 data/<ns>/structures/<path>.nbt）")
                .define("arenaTemplateId", "etbw2:shadow_arena");
        TROLL_BIOME_SEARCH_RADIUS = b.comment("Horizontal search radius (blocks) for the forest biome when staging the temporary arena / 预布置期搜索落点群系的水平半径（格）")
                .defineInRange("biomeSearchRadius", 2048, 256, 16384);
        FOREST_WARMUP_ENABLED = b.comment("Warm up the shadow dimension during the pre-staging black screen (cross-dimension once, let client cache chunks, return, then start) — removes loading stall mid-cutscene / 预布置黑屏期先跨维度预热 shadow 缓存区块再开演，消除演出中加载卡顿导致的时钟脱钩")
                .define("forestWarmup", true);
        FOREST_WARMUP_TIMEOUT_TICKS = b.comment("Server-side timeout (ticks, 20Hz) waiting for the client warmup-ready report; continues anyway on timeout / 等待客户端预热就绪回报的超时（tick），超时强行继续防卡死")
                .defineInRange("forestWarmupTimeoutTicks", 600, 100, 2400);
        b.pop();

        SPEC = b.build();
    }

    private CutsceneConfig() {
    }
}
