package sfmod.etbw2.narrative;

import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.config.ModConfigEvent;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * BOSS 战斗 BGM 检测配置（COMMON：服务端权威，客户端读取不到也无妨）。
 *
 * <p>战斗检测改为<b>服务端权威</b>：客户端无法直接读取 {@code Mob#getTarget()}
 * （目标不被同步到客户端，恒为 null）。因此由服务端在每个玩家附近扫描正在与
 * 该玩家战斗的 BOSS，再通过网络包通知客户端起停 BGM。服务端需要自己的
 * 「BOSS 注册名 → 音乐」映射与检测参数——本类承载这些。</p>
 *
 * <p>所有条目都会出现在游戏内「Mod 配置 → 通用配置」界面中。</p>
 */
@Mod.EventBusSubscriber(modid = Etbw2Narrative.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class BossCombatConfig {

    /**
     * BOSS 注册名 → 战斗 BGM 音效 的映射表（服务端与客户端共用同一组默认条目）。
     *
     * <p>格式：{@code <boss实体注册名>=<音效注册名>}，每行一条，靠前者优先级高：</p>
     * <pre>
     *   shadowlands:doom_star=etbw2_narrative:doom_star_battle_music
     *   shadowlands:sporeking=etbw2_narrative:spore_king_battle_music
     *   shadowlands:spore_king=etbw2_narrative:spore_king_battle_music
     * </pre>
     */
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> BOSS_MUSIC_MAPPINGS;
    /** 触发半径（格）。 */
    public static final ForgeConfigSpec.DoubleValue TRIGGER_RADIUS;
    /** 要求 BOSS 当前目标必须是该玩家（true = 仅当 BOSS 正在攻击该玩家时播放）。 */
    public static final ForgeConfigSpec.BooleanValue REQUIRE_PLAYER_TARGET;
    /** 扫描间隔（tick）。 */
    public static final ForgeConfigSpec.IntValue SCAN_INTERVAL_TICKS;

    public static final ForgeConfigSpec SPEC;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        builder.comment("叙事配乐 · BOSS 战斗 BGM 检测（服务端权威）").push("bossCombat");

        BOSS_MUSIC_MAPPINGS = builder
                .comment("BOSS 注册名 = 战斗 BGM 音效注册名（每行一条，靠前优先级高）。",
                        "模组本体不依赖任何 BOSS 模组；BOSS 模组未安装时注册表里没有该实体，永不命中。",
                        "shadowlands 的厄星为多阶段实体 ascendant_star_stage_1~5，各阶段都需显式映射。")
                .defineList("bossMusicMappings", Arrays.asList(
                                "shadowlands:doom_star=etbw2_narrative:doom_star_battle_music",
                                "shadowlands:ascendant_star_stage_1=etbw2_narrative:doom_star_battle_music",
                                "shadowlands:ascendant_star_stage_2=etbw2_narrative:doom_star_battle_music",
                                "shadowlands:ascendant_star_stage_3=etbw2_narrative:doom_star_battle_music",
                                "shadowlands:ascendant_star_stage_4=etbw2_narrative:doom_star_battle_music",
                                "shadowlands:ascendant_star_stage_5=etbw2_narrative:doom_star_battle_music",
                                "shadowlands:sporeking=etbw2_narrative:spore_king_battle_music",
                                "shadowlands:spore_king=etbw2_narrative:spore_king_battle_music"),
                        o -> o instanceof String s && s.contains("="));

        TRIGGER_RADIUS = builder
                .comment("触发半径（格）：BOSS 与玩家距离小于该值时才进行战斗检测。")
                .defineInRange("triggerRadius", 48.0D, 8.0D, 256.0D);

        REQUIRE_PLAYER_TARGET = builder
                .comment("要求 BOSS 当前目标为该玩家。true = 仅当 BOSS 正在攻击该玩家时播放；",
                        "false = BOSS 与任何目标战斗即播放（检测范围广播给附近所有玩家）。")
                .define("requirePlayerTarget", true);

        SCAN_INTERVAL_TICKS = builder
                .comment("扫描间隔（游戏刻）：1 = 每 tick 扫描；10 = 0.5 秒一次。")
                .defineInRange("scanIntervalTicks", 10, 1, 100);

        builder.pop();
        SPEC = builder.build();
    }

    /** 解析后的映射表缓存。 */
    private static volatile Map<String, net.minecraft.resources.ResourceLocation> resolvedBoss;
    private static volatile List<String> rawSnapshot;

    private BossCombatConfig() {
    }

    public static Map<String, net.minecraft.resources.ResourceLocation> mappings() {
        List<String> snapshot = List.copyOf(BOSS_MUSIC_MAPPINGS.get());
        Map<String, net.minecraft.resources.ResourceLocation> cached = resolvedBoss;
        if (cached == null || !snapshot.equals(rawSnapshot)) {
            cached = rebuild(snapshot);
            resolvedBoss = cached;
            rawSnapshot = snapshot;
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
            resolvedBoss = null;
        }
    }
}
