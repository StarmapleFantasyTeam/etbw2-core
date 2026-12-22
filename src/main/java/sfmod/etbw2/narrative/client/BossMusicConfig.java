package sfmod.etbw2.narrative.client;

import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import sfmod.etbw2.narrative.Etbw2Narrative;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 叙事配乐系统配置（客户端）。
 *
 * <p>BOSS 战斗 BGM 的「注册名映射 / 触发半径 / 目标判定 / 扫描频率」已移至服务端
 * 通用配置 {@link sfmod.etbw2.narrative.BossCombatConfig}（客户端无法读取
 * {@code Mob#getTarget()}，检测必须服务端权威）。本类仅保留客户端侧：总开关、
 * 配乐音量缩放、维度环境 BGM 映射。</p>
 */
@Mod.EventBusSubscriber(modid = Etbw2Narrative.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class BossMusicConfig {

    /** 总开关：关闭后任何 BOSS / 维度都不会触发配乐，也不压制原版音乐。 */
    public static final ForgeConfigSpec.BooleanValue ENABLED;
    /** 配乐音量（0.0 ~ 1.0），在游戏内「音乐」音量之外再缩放一次。 */
    public static final ForgeConfigSpec.DoubleValue MUSIC_VOLUME;
    /**
     * 维度注册名 → 维度环境 BGM 音效 的映射表。
     *
     * <p>格式：{@code <维度注册名>=<音效注册名>}，每行一条，按先后顺序决定优先级。
     * 玩家位于该维度时循环播放对应 BGM 并压制原版音乐，离开维度即恢复。默认：</p>
     * <pre>
     *   deeperdarker:otherside=etbw2_narrative:otherside_dimension_music
     *   arcanmira:arcanmira_dimension=etbw2_narrative:arcanmira_dimension_music
     * </pre>
     * 维度模组未安装时玩家不可能身处该维度，该行永不命中。
     * BOSS 战斗 BGM（服务端权威检测）优先级高于维度 BGM。
     */
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> DIMENSION_MUSIC_MAPPINGS;

    public static final ForgeConfigSpec SPEC;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();

        builder.comment("叙事配乐系统：维度环境 BGM + 总开关（BOSS 战斗检测见服务端通用配置）")
                .push("general");

        ENABLED = builder
                .comment("启用配乐系统 / Enable the narrative music system.")
                .define("enabled", true);

        MUSIC_VOLUME = builder
                .comment("配乐音量缩放（0.0 ~ 1.0），在游戏内「音乐」音量之上再缩放。",
                        "Extra volume scale (0..1) applied on top of the in-game Music volume.")
                .defineInRange("musicVolume", 1.0D, 0.0D, 1.0D);

        DIMENSION_MUSIC_MAPPINGS = builder
                .comment("维度注册名 = 维度环境 BGM 音效注册名（每行一条，靠前优先级高）。",
                        "玩家身处该维度时循环播放；BOSS 战斗 BGM 优先级更高。",
                        "Dimension registry name = ambient music sound event id, one per line, earlier = higher priority.",
                        "Plays while the player is inside that dimension; boss battle music still takes precedence.")
                .defineList("dimensionMusicMappings", Arrays.asList(
                                "deeperdarker:otherside=etbw2_narrative:otherside_dimension_music",
                                "arcanmira:arcanmira_dimension=etbw2_narrative:arcanmira_dimension_music"),
                        o -> o instanceof String s && s.contains("="));

        builder.pop();

        SPEC = builder.build();
    }

    /** 解析后的维度映射表缓存（配置内容变化时重建）。 */
    private static volatile Map<String, net.minecraft.resources.ResourceLocation> resolvedDimension;
    private static volatile List<String> rawSnapshotDimension;

    private BossMusicConfig() {
    }

    /** 取得「维度注册名 → 音效 ID」映射（保持配置顺序）。 */
    public static Map<String, net.minecraft.resources.ResourceLocation> dimensionMappings() {
        List<String> snapshot = List.copyOf(DIMENSION_MUSIC_MAPPINGS.get());
        Map<String, net.minecraft.resources.ResourceLocation> cached = resolvedDimension;
        if (cached == null || !snapshot.equals(rawSnapshotDimension)) {
            cached = rebuild(snapshot);
            resolvedDimension = cached;
            rawSnapshotDimension = snapshot;
        }
        return cached;
    }

    private static Map<String, net.minecraft.resources.ResourceLocation> rebuild(List<? extends String> entries) {
        Map<String, net.minecraft.resources.ResourceLocation> map = new LinkedHashMap<>();
        for (String entry : entries) {
            int eq = entry.indexOf('=');
            if (eq <= 0 || eq == entry.length() - 1) {
                continue;
            }
            String key = entry.substring(0, eq).trim();
            String soundId = entry.substring(eq + 1).trim();
            net.minecraft.resources.ResourceLocation k = net.minecraft.resources.ResourceLocation.tryParse(key);
            net.minecraft.resources.ResourceLocation sound = net.minecraft.resources.ResourceLocation.tryParse(soundId);
            if (k != null && sound != null) {
                map.putIfAbsent(k.toString(), sound);
            }
        }
        return Collections.unmodifiableMap(map);
    }

    @SubscribeEvent
    public static void onConfigLoad(ModConfigEvent event) {
        if (event.getConfig().getSpec() == SPEC) {
            resolvedDimension = null; // 配置已热重载，下一帧重新解析
        }
    }
}
