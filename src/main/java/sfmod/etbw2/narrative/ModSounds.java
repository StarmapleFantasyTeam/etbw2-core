package sfmod.etbw2.narrative;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * 叙事配乐的音效注册。
 *
 * <p>可变音域（variable range）音乐事件，sound 资源位于
 * {@code assets/etbw2_narrative/sounds/}，由 sounds.json 以 {@code stream: true}
 * 方式加载（长音频走磁盘流，避免整首载入内存）。</p>
 */
public final class ModSounds {

    public static final DeferredRegister<SoundEvent> SOUND_EVENTS =
            DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, Etbw2Narrative.MOD_ID);

    /** 厄星之战——厄星 BOSS（shadowlands:doom_star）战斗 BGM。 */
    public static final RegistryObject<SoundEvent> DOOM_STAR_BATTLE_MUSIC =
            SOUND_EVENTS.register("doom_star_battle_music",
                    () -> SoundEvent.createVariableRangeEvent(
                            new ResourceLocation(Etbw2Narrative.MOD_ID, "doom_star_battle_music")));

    /** 对抗孢子——孢子之王 BOSS（shadowlands:spore_king / shadowlands:sporeking）战斗 BGM。 */
    public static final RegistryObject<SoundEvent> SPORE_KING_BATTLE_MUSIC =
            SOUND_EVENTS.register("spore_king_battle_music",
                    () -> SoundEvent.createVariableRangeEvent(
                            new ResourceLocation(Etbw2Narrative.MOD_ID, "spore_king_battle_music")));

    /** 幽黯之渊——幽邃黑暗维度（deeperdarker:otherside）环境 BGM。 */
    public static final RegistryObject<SoundEvent> OTHERSIDE_DIMENSION_MUSIC =
            SOUND_EVENTS.register("otherside_dimension_music",
                    () -> SoundEvent.createVariableRangeEvent(
                            new ResourceLocation(Etbw2Narrative.MOD_ID, "otherside_dimension_music")));

    /** 奥术秘境——奥术秘境维度（arcanmira:arcanmira_dimension）环境 BGM。 */
    public static final RegistryObject<SoundEvent> ARCANMIRA_DIMENSION_MUSIC =
            SOUND_EVENTS.register("arcanmira_dimension_music",
                    () -> SoundEvent.createVariableRangeEvent(
                            new ResourceLocation(Etbw2Narrative.MOD_ID, "arcanmira_dimension_music")));

    /**
     * 《暗影笼罩》主题曲 —— 中文版（中文系语言播放，配合中文竖排歌词；曲长约 49.4s）。
     *
     * <p>音频资源 {@code chapter1_theme_song_cn.ogg}；未打包该文件时客户端会自动
     * 回退到 {@link #CHAPTER1_THEME_SONG_EN}（英文翻唱版），保证始终有配乐。</p>
     */
    public static final RegistryObject<SoundEvent> CHAPTER1_THEME_SONG_CN =
            SOUND_EVENTS.register("chapter1_theme_song_cn",
                    () -> SoundEvent.createVariableRangeEvent(
                            new ResourceLocation(Etbw2Narrative.MOD_ID, "chapter1_theme_song_cn")));

    /**
     * 《暗影笼罩》主题曲 —— 英文翻唱版（英语 / 日语等非中文语言播放，不叠加歌词字幕；曲长约 45.2s）。
     *
     * <p>音频资源 {@code chapter1_theme_song_en.ogg}（由用户提供的英文翻唱版视频提取）。</p>
     */
    public static final RegistryObject<SoundEvent> CHAPTER1_THEME_SONG_EN =
            SOUND_EVENTS.register("chapter1_theme_song_en",
                    () -> SoundEvent.createVariableRangeEvent(
                            new ResourceLocation(Etbw2Narrative.MOD_ID, "chapter1_theme_song_en")));

    /**
     * 《暗影启示录》——蜂后 plot1cg 过场专属配乐（约 189.6 秒，带词）。
     *
     * <p>由客户端 {@code CutsceneClient} 在过场 t=0 直接播放（与字幕同步），
     * 演出结束 / 跳过 / 中止时停止。</p>
     */
    public static final RegistryObject<SoundEvent> PLOT1_THEME_SONG =
            SOUND_EVENTS.register("plot1_theme_song",
                    () -> SoundEvent.createVariableRangeEvent(
                            new ResourceLocation(Etbw2Narrative.MOD_ID, "plot1_theme_song")));

    /**
     * 《古老的诅咒》——plot2cg（灾变 · cataclysm）过场专属配乐（约 3:11，带词）。
     *
     * <p>由客户端 {@code Plot2CutsceneClient} 在过场 t=0 直接播放（与字幕同步）。
     * 音频源文件 {@code plot2_theme_song.ogg} 由用户提供，已注册于 sounds.json。</p>
     */
    public static final RegistryObject<SoundEvent> PLOT2_THEME_SONG =
            SOUND_EVENTS.register("plot2_theme_song",
                    () -> SoundEvent.createVariableRangeEvent(
                            new ResourceLocation(Etbw2Narrative.MOD_ID, "plot2_theme_song")));

    /**
     * 《机械损坏》—— plot4cg 故障爆点同步音效（约 0.68s，一次性 SFX，非 BGM，2.2.7 新增）。
     *
     * <p>音频资源 {@code plot4_mechanical_damage.ogg}（用户提供，OGG Vorbis 44.1kHz 立体声）。
     * 服务端在先驱者故障爆炸粒子爆点处经 {@code Plot4SfxPacket} 通知客户端，以 2D 相对声像
     * （master 分类、无衰减、非流式）播放，不受运镜相机距离与原版音乐压制影响；
     * BGM 基调保持「机械静默」不变。</p>
     */
    public static final RegistryObject<SoundEvent> PLOT4_MALFUNCTION_SFX =
            SOUND_EVENTS.register("plot4_mechanical_damage",
                    () -> SoundEvent.createVariableRangeEvent(
                            new ResourceLocation(Etbw2Narrative.MOD_ID, "plot4_mechanical_damage")));

    /**
     * ED 片尾曲《曙光重现》—— 中文演唱版（中文系语言播放，配合后续竖排歌词轨）。
     *
     * <p>音频资源 {@code ed_theme_cn.ogg}（由《视频模板+中文配乐.mp4》提取，205s）。
     * 未打包时客户端回退到 {@link #ED_THEME_EN}。走 RECORDS 白名单声道
     * （{@link net.minecraft.client.resources.sounds.SoundInstance} 子类 CutsceneThemeInstance），
     * 演出期由 CutsceneMusicGuard 放行、压制其它 BGM。</p>
     */
    public static final RegistryObject<SoundEvent> ED_THEME_CN =
            SOUND_EVENTS.register("ed_theme_cn",
                    () -> SoundEvent.createVariableRangeEvent(
                            new ResourceLocation(Etbw2Narrative.MOD_ID, "ed_theme_cn")));

    /** ED 片尾曲《曙光重现》—— 英文翻唱版（非中文语言播放，不叠加中文竖排歌词）。 */
    public static final RegistryObject<SoundEvent> ED_THEME_EN =
            SOUND_EVENTS.register("ed_theme_en",
                    () -> SoundEvent.createVariableRangeEvent(
                            new ResourceLocation(Etbw2Narrative.MOD_ID, "ed_theme_en")));

    private ModSounds() {
    }

    public static void register(IEventBus modEventBus) {
        SOUND_EVENTS.register(modEventBus);
    }

    /**
     * 启动时打印一次注册摘要，便于在日志中确认 BOSS 注册名 / 维度注册名与实际存在的
     * 注册表项是否对得上（无任何硬依赖，仅按注册名探测）。
     */
    public static void logRegistrySummary() {
        org.slf4j.Logger logger = org.slf4j.LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);
        logger.info("[BossMusic] registered sound events: {} , {} , {} , {} , {} , {} , {}",
                DOOM_STAR_BATTLE_MUSIC.getId(), SPORE_KING_BATTLE_MUSIC.getId(),
                OTHERSIDE_DIMENSION_MUSIC.getId(), ARCANMIRA_DIMENSION_MUSIC.getId(),
                CHAPTER1_THEME_SONG_CN.getId(), CHAPTER1_THEME_SONG_EN.getId(),
                PLOT1_THEME_SONG.getId());
        for (String bossId : new String[]{
                "shadowlands:doom_star",
                "shadowlands:ascendant_star_stage_1",
                "shadowlands:ascendant_star_stage_2",
                "shadowlands:ascendant_star_stage_3",
                "shadowlands:ascendant_star_stage_4",
                "shadowlands:ascendant_star_stage_5",
                "shadowlands:spore_king",
                "shadowlands:sporeking"}) {
            ResourceLocation id = ResourceLocation.tryParse(bossId);
            boolean present = id != null && ForgeRegistries.ENTITY_TYPES.containsKey(id);
            logger.info("[BossMusic] boss registry name {} -> entity type {}",
                    bossId, present ? "PRESENT" : "absent (stays dormant until that mod is installed)");
        }
        logger.info("[DimensionMusic] dimension registry names are probed lazily on first world join "
                + "(LEVEL_STEM registry is only available with a world loaded): {}",
                "deeperdarker:otherside, arcanmira:arcanmira_dimension");
    }

    /**
     * 首次进入世界时探测维度注册名是否真实存在（LEVEL_STEM 注册表仅在
     * 世界加载后可用，故在客户端 tick 中惰性执行，仅打印一次）。
     *
     * @param levelStemRegistry LEVEL_STEM 注册表（可能为 null）
     */
    public static void probeDimensionRegistry(net.minecraft.core.Registry<LevelStem> levelStemRegistry) {
        org.slf4j.Logger logger = org.slf4j.LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);
        for (String dimId : new String[]{"deeperdarker:otherside", "arcanmira:arcanmira_dimension"}) {
            ResourceLocation id = ResourceLocation.tryParse(dimId);
            boolean present = false;
            if (id != null && levelStemRegistry != null) {
                ResourceKey<LevelStem> key = ResourceKey.create(Registries.LEVEL_STEM, id);
                present = levelStemRegistry.containsKey(key);
            }
            logger.info("[DimensionMusic] dimension registry name {} -> level stem {}",
                    dimId, present ? "PRESENT" : "absent (stays dormant until that mod is installed)");
        }
    }
}
