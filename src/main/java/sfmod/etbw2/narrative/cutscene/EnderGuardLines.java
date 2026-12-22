package sfmod.etbw2.narrative.cutscene;

import sfmod.cinematic_subtitles.subtitle.SubtitleTable;
import sfmod.cinematic_subtitles.subtitle.SubtitleText;
import sfmod.etbw2.narrative.client.CutsceneSubtitleClient;

/**
 * 末影收尾（{@code ender_guarder_spawn}）字幕表（代码内嵌兜底表）。
 *
 * <p><b>八段对话</b>（追加在 CG 最后，18–46s）：旁白（{@code TYPE_NARRATOR}）与
 * 玩家（{@code TYPE_DIALOGUE_PLAYER}）交替，情绪递进：旁观 → 试探 → 对峙 → 挑战；
 * 末句「让我看看，末地的意志有多坚硬」直接衔接 BOSS dialog 出场台词
 * 「末地的意志尚未熄灭，我便是最后的壁垒！」（语义闭环后开战）。</p>
 *
 * <p><b>BOSS dialog 出场台词回放</b>：{@link #entranceTable()}——服务端在 CG 期间经
 * 全局闸口压制了 boss_dialogs 的入场台词（{@code onEntityJoin}），CG 渐黑段由客户端
 * 回放同一条台词（优先借用 boss_dialogs 已注册的 {@code etbw2_boss_dialogue} 样式，
 * 缺失时回退本模组台词样式）。</p>
 *
 * <p><b>语言</b>：当前内嵌 zh_cn / en_us 两版；zh_tw / lzh / ja_jp 待补
 * （后端回退链：精确语言 → 同语种前缀 → 首轨，其余语言暂落 zh_cn 轨）。</p>
 */
public final class EnderGuardLines {

    /** 八段对话：{start, end, isNarrator, text}（zh_cn）。 */
    private static final Object[][] ZH = {
            {18.0, 21.5, true, "（末地外岛的尽头，虚空壁垒静静矗立……）"},
            {21.5, 25.0, false, "海德说，打败它，就能拿到血钥匙。"},
            {25.0, 28.5, true, "（空气中传来低沉的嗡鸣，整片末地仿佛都在屏息。）"},
            {28.5, 32.0, false, "出来吧。末地的守卫——我知道你在看着我。"},
            {32.0, 35.5, true, "（黑曜石柱的阴影里，一道高大的轮廓缓缓凝聚。）"},
            {35.5, 39.0, false, "这就是……最后的壁垒？"},
            {39.0, 42.5, true, "（它抬起头，紫色的目光穿透虚空，落在你身上。）"},
            {42.5, 46.0, false, "动手吧。让我看看，末地的意志有多坚硬。"}
    };

    /** 八段对话（en_us）。 */
    private static final Object[][] EN = {
            {18.0, 21.5, true, "(At the edge of the End's outer isles, the Bulwark of the Void stands silent...)"},
            {21.5, 25.0, false, "Hyde said — defeat it, and the Blood Key is mine."},
            {25.0, 28.5, true, "(A low hum rolls through the air; the whole End seems to hold its breath.)"},
            {28.5, 32.0, false, "Come out. Guardian of the End — I know you're watching me."},
            {32.0, 35.5, true, "(Within the shadow of an obsidian pillar, a tall silhouette slowly takes shape.)"},
            {35.5, 39.0, false, "So this is... the last bulwark?"},
            {39.0, 42.5, true, "(It raises its head; violet eyes pierce the void and settle on you.)"},
            {42.5, 46.0, false, "Then come. Let me see how hard the will of the End truly is."}
    };

    /** BOSS dialog 出场台词（entrance.0），显示 4 秒。 */
    private static final double ENTRANCE_DURATION = 4.0;

    private EnderGuardLines() {
    }

    /** 八段对话表（玩家/旁白交替，逐句 typeOverride 切旁白）。 */
    public static SubtitleTable dialogueTable() {
        SubtitleTable.Builder b = SubtitleTable.builder()
                .id("cg_ender_guard_dialogue")
                .type(CutsceneSubtitleClient.TYPE_DIALOGUE_PLAYER);
        for (Object[] row : ZH) {
            b.language("zh_cn");
            b.add((Double) row[0], (Double) row[1], SubtitleText.literal((String) row[3]),
                    (Boolean) row[2] ? CutsceneSubtitleClient.TYPE_NARRATOR : null);
        }
        for (Object[] row : EN) {
            b.language("en_us");
            b.add((Double) row[0], (Double) row[1], SubtitleText.literal((String) row[3]),
                    (Boolean) row[2] ? CutsceneSubtitleClient.TYPE_NARRATOR : null);
        }
        return b.build();
    }

    /** BOSS dialog 出场台词回放表（entrance.0，逐语言轨）。 */
    public static SubtitleTable entranceTable() {
        SubtitleTable.Builder b = SubtitleTable.builder()
                .id("cg_ender_guard_entrance")
                .type(CutsceneSubtitleClient.TYPE_BOSS_DIALOGUE);
        b.language("zh_cn");
        b.add(0.0, ENTRANCE_DURATION, SubtitleText.literal("末地的意志尚未熄灭，我便是最后的壁垒！"), null);
        b.language("zh_tw");
        b.add(0.0, ENTRANCE_DURATION, SubtitleText.literal("末地的意志尚未熄滅，我便是最後的壁壘！"), null);
        b.language("lzh");
        b.add(0.0, ENTRANCE_DURATION, SubtitleText.literal("末地之志未熄，吾乃最後之壁壘！"), null);
        b.language("en_us");
        b.add(0.0, ENTRANCE_DURATION,
                SubtitleText.literal("The will of the End is not yet extinguished; I am its final bulwark!"), null);
        b.language("ja_jp");
        b.add(0.0, ENTRANCE_DURATION, SubtitleText.literal("エンドの意志はまだ消えていない。我こそが最後の防壁だ！"), null);
        return b.build();
    }
}
