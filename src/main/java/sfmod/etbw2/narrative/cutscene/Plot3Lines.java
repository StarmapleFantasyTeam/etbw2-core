package sfmod.etbw2.narrative.cutscene;

import sfmod.cinematic_subtitles.subtitle.SubtitleTable;
import sfmod.cinematic_subtitles.subtitle.SubtitleText;
import sfmod.etbw2.narrative.client.CutsceneSubtitleClient;

/**
 * plot3cg（幽邃黑暗 · deeperdarker）对白字幕表（2.2.6 正式脚本 · 17 条台词）。
 *
 * <p><b>资源优先</b>：游戏内实际显示以
 * {@code assets/etbw2_narrative/subtitles/cg_plot3/{lang}/dialogue/main.sfst} 为准（SrtSubtitleLoader 优先读
 * .sfst）。本类是资源缺失时的兜底表，必须与 sfst / srt 的台词与绝对时间轴<b>完全一致</b>。</p>
 *
 * <p>台词主线：暗影行者托付真相 → 幽黯洞穴（深蓝脉搏 / 安静 / 幸存者）→ 远古地下城市研究所
 * 被幽匿苔藓侵染 → 击败坚守者得深渊之心 → 破坏传送门苔藓并激活 → 摧毁混沌刷怪笼破除诅咒。</p>
 *
 * <p>本文件与 cg_plot3 的语言 .sfst / .srt 由构建脚本同源生成，请勿手工编辑；
 * 改动请改资源后同步此表。</p>
 */
public final class Plot3Lines {

    private static final String[] LANG_KEYS = {"zh_cn", "en_us"};

    /** 逐句 typeOverride：null = 表级默认 TYPE_DIALOGUE（对应 sfst 首行 etbw2_narrative_dialogue）。 */
    private static final String D = null;

    /** 17 条绝对时间轴（秒），与 main.sfst / main.srt 逐条一致；第 5 条起点沿用原稿 31.033s。 */
    private static final double[][] TIMES = {
            {3.000, 8.373}, {10.560, 16.620}, {16.620, 23.208},
            {26.033, 31.308}, {31.033, 36.670}, {36.670, 43.380},
            {44.207, 49.020}, {49.020, 53.300}, {64.380, 72.067},
            {73.084, 80.206}, {82.407, 87.160}, {90.308, 98.140},
            {98.140, 102.660}, {104.830, 110.180}, {121.160, 129.240},
            {129.240, 136.180}, {138.130, 143.808}
    };

    private static final String[][] LINES_ZH_CN = {
            {D, "（地底深处的幽匿还在疯狂蔓延...）"},
            {D, "你击败的并非终点。他——暗影行者，在变异前将幽邃洞穴的真相托付于我"},
            {D, "他曾是森林被暗影侵腐前的守卫者，如今只余一缕未散的执念"},
            {D, "在某些洞穴的深处，暗藏着深蓝色的脉搏"},
            {D, "那里异常安静，几乎走进那里的人，都没能安全返回..."},
            {D, "唯有一些像小偷一样听不到脚步声的人成功幸存下来了——"},
            {D, "就连暗影行者自己在那里也不敢发出任何声音"},
            {D, "因此我们管那里叫——幽黯洞穴"},
            {D, "据说在在某些山脉的底下，原本是一座非常古老的地下城市"},
            {D, "那里的人们也在研究那些生物们超级强大的听觉"},
            {D, "可到了后来，那里一切都变样了——"},
            {D, "幽黯的苔藓迅速覆盖了那座研究所"},
            {D, "而那些幽匿生物也逐渐入侵占领那片领地"},
            {D, "于是就变成了这副模样..."},
            {D, "而你，需要击败坚守者，获得深渊之心"},
            {D, "然后破坏传送门框架上布满的苔藓，然后用深渊之心激活传送门"},
            {D, "摧毁暗藏在那里的混沌刷怪笼，破除诅咒，便能阻止幽匿继续蔓延"}
    };

    private static final String[][] LINES_EN_US = {
            {D, "(The sculk deep beneath the earth is still spreading wildly...)"},
            {D, "What you defeated was not the end. He — the Shadow Walker — entrusted the truth of the Deeper Dark caverns to me before his corruption."},
            {D, "He was once a guardian of the forest before the shadow blighted it; now only a faint, unyielding will remains."},
            {D, "Deep within certain caverns lies a pulsing vein of deep blue."},
            {D, "It is unnaturally quiet there — almost no one who walks in ever returns safely..."},
            {D, "Only those who move silently, like thieves, have managed to survive —"},
            {D, "Even the Shadow Walker himself dared not make a sound there."},
            {D, "That is why we call it — the Gloomy Cavern."},
            {D, "It is said that beneath some mountains once stood a very ancient underground city."},
            {D, "There, people also studied the astonishingly powerful hearing of those creatures."},
            {D, "But in time, everything there changed —"},
            {D, "Gloomy moss swiftly blanketed the research station."},
            {D, "And the sculk creatures gradually invaded and seized that land."},
            {D, "Until it became the sight you see now..."},
            {D, "And you must defeat the Warden to obtain the Heart of the Deep."},
            {D, "Then clear the moss coating the portal frame, and use the Heart of the Deep to activate the portal."},
            {D, "Destroy the Chaos Spawner hidden there, break the curse — and the sculk's spread can be stopped."}
    };

    private static final String[][][] ALL_LINES = {LINES_ZH_CN, LINES_EN_US};

    private Plot3Lines() {
    }

    /** 对白表（默认台词轨）：17 条绝对时间轴，多语言分轨。 */
    public static SubtitleTable dialogueTable() {
        SubtitleTable.Builder b = SubtitleTable.builder()
                .id("plot3cg_dialogue")
                .type(CutsceneSubtitleClient.TYPE_DIALOGUE);
        for (int li = 0; li < LANG_KEYS.length; li++) {
            b.language(LANG_KEYS[li]);
            String[][] lines = ALL_LINES[li];
            for (int i = 0; i < lines.length; i++) {
                double s = TIMES[i][0];
                double e = TIMES[i][1];
                b.add(s, e, SubtitleText.literal(lines[i][1]), lines[i][0]);
            }
        }
        return b.build();
    }
}
