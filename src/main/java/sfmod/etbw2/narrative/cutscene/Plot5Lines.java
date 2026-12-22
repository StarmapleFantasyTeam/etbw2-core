package sfmod.etbw2.narrative.cutscene;

import sfmod.cinematic_subtitles.subtitle.SubtitleTable;
import sfmod.cinematic_subtitles.subtitle.SubtitleText;
import sfmod.etbw2.narrative.client.CutsceneSubtitleClient;

/**
 * {@code plot5cg}（虚空回响）字幕表（代码内嵌兜底表）。
 *
 * <p>悼亡者「虚空回响」五语言 × 9 页（KJS {@code all_plots_player.js} 原文）按
 * 《ETBW2维度CG实装分镜表.md》§6.2 时间轴拆为 21 条字幕（页9 留白不计）。
 * 说话人均为悼亡者（独白，{@code TYPE_DIALOGUE}）；页9 为旁白式动作描写
 * （{@code TYPE_NARRATOR}，逐句 typeOverride）。</p>
 *
 * <p>资源优先：若补充 {@code assets/etbw2_narrative/subtitles/cg_plot5/{lang}/dialogue/main.srt}
 * 则以资源为准；缺失时走本内嵌表。</p>
 */
public final class Plot5Lines {

    /**
     * 21 条字幕 × 5 语言。外层每行：{start, end, isNarrator}，
     * 文本按语言顺序 zh_cn / zh_tw / lzh / en_us / ja_jp 取自同行数组。
     */
    private static final Object[][] ROWS = {
            // 页1（0–15s 空镜 + 濒死特写）
            {4.0, 8.0, false, "……是…你吗……", "……是…你嗎……", "……是…汝乎……", "\"...Is... that you...\"", "……お前か……"},
            {8.0, 13.0, false, "…我的…齿轮……", "…我的…齒輪……", "…吾之…齒輪……", "\"my... gear...\"", "……私の……歯車……"},
            // 页2（15–29s 主观视角）
            {15.0, 21.0, false, "先驱者的执念…终于…", "先驅者的執念…終於…", "先驅者之執念…終於…", "The obsession of the Pioneer... finally...", "先駆者の執念……ついに……"},
            {21.0, 29.0, false, "随着我的消亡…散去了吗……", "隨著我的消亡…散去了嗎……", "隨吾之消亡…散去乎……", "dissipated with my demise...", "私の消滅とともに……散ったのか……"},
            // 页3（29–44s 长叹 + 毒之警告）
            {29.0, 33.0, false, "哎——（长叹一口气）听着…寻光勇士，", "唉——（長嘆一口氣）聽著…尋光勇士，", "噫——（長嘆）聽之…尋光勇士，", "Sigh— (a long sigh) Listen... Light-seeker,", "ふう——聞け……光を求む者よ、"},
            {33.0, 38.0, false, "暗影的毒…不仅腐蚀了血肉…", "暗影的毒…不僅腐蝕了血肉…", "暗影之毒…非唯蝕血肉…", "the poison of shadow... not only corrodes flesh...", "暗影の毒は……血肉を蝕むだけでなく……"},
            {38.0, 44.0, false, "更污染了维度的根基……", "更污染了維度的根基……", "更污維度之基……", "but also taints the very foundation of the dimensions...", "次元の根底すら汚染する……"},
            // 页4（44–58s 奥术秘境指引）
            {44.0, 49.0, false, "前往奥术秘境…那里藏着…", "前往奧術秘境…那裡藏著…", "往奧術秘境…其間藏…", "Go to the Arcane Secret Realm... there lies...", "奥義の秘境へ向かえ……そこには……"},
            {49.0, 54.0, false, "未被污染的魔法回响…", "未被污染的魔法回響…", "未污之魔法回響…", "the untainted echo of magic...", "汚されていない魔法の残響が眠る……"},
            {54.0, 58.0, false, "它能净化你的双眼，看清末地的真相……", "它能淨化你的雙眼，看清終界的真相……", "可淨汝目，明末地之真相……", "it can cleanse your eyes, to see the truth of the End...", "それがお前の目を清め、エンドの真実を見抜かせる……"},
            // 页5（58–72s 末地指引）
            {58.0, 63.0, false, "然后，你便要去到末地…那虚空之境…", "然後，你便要去到終界…那虛空之境…", "然後，汝當赴末地…彼虛空之境…", "Then, you must journey to the End... that void realm...", "そして、お前はエンドへ行かねばならない……あの虚空の境……"},
            {63.0, 67.0, false, "是一切暗影的源头…", "是一切暗影的源頭…", "乃諸暗影之源…", "the very source of all shadow...", "全ての暗影の源であり……"},
            {67.0, 72.0, false, "也是…我最终沉睡的地方……", "也是…我最終沉睡的地方……", "亦…吾終眠之所……", "and also... where I finally slumber...", "また……私が最後に眠る場所でもある……"},
            // 页6（72–86s 虚空壁垒）
            {72.0, 78.0, false, "在末地城的尽头…驻守着虚空的壁垒…", "在終界城的盡頭…駐守著虛空的壁壘…", "末地城之盡頭…駐虛空之壁壘…", "At the edge of the End City... stands the Bulwark of the Void...", "エンドシティの果て……虚空の壁が立ち塞がる……"},
            {78.0, 86.0, false, "打败它，拿走它的印记……", "打敗它，拿走它的印記……", "破之，取其印記……", "defeat it, and take its sigil...", "それを討ち、その印を奪え……"},
            // 页7（86–100s 血色森林）
            {86.0, 92.0, false, "只有那样…你才能踏入那片…", "只有那樣…你才能踏入那片…", "唯如是…汝方得入…", "Only then... can you step into...", "そうして初めて……お前は……"},
            {92.0, 100.0, false, "血色的森林…直面真正的黑暗……", "血色的森林…直面真正的黑暗……", "血色之林…直面真暗……", "that crimson forest... and face the true darkness...", "血色の森へ踏み入り……真の闇に立ち向かえる……"},
            // 页8（100–115s 濒死致歉）
            {100.0, 105.0, false, "我很抱歉…让你背负了这一切…", "我很抱歉…讓你背負了這一切…", "吾甚愧…使汝負此重…", "I am sorry... for burdening you with all this...", "すまない……こんな重荷をお前に負わせて……"},
            {105.0, 115.0, false, "但，光明…需要一个…新的开始……", "但，光明…需要一個…新的開始……", "然，光明…需…新始……", "but, light... needs a... new beginning...", "しかし、光には……新たな……始まりが必要なのだ……"},
            // 页9（115–126s 紫烟旁白，typeOverride = narrator）
            {115.0, 121.0, true, "（声音逐渐消散，化作点点紫烟，", "（聲音逐漸消散，化作點點紫煙，", "（聲漸消散，化為紫煙點點，", "(The voice fades into wisps of violet smoke,", "（声は次第に消え、紫色の煙となって漂い、"},
            {121.0, 126.0, true, "飘散在被暗影侵蚀的污秽大陆上…）", "飄散在被暗影侵蝕的污穢大陸上…）", "散於此被暗影所蝕之污穢大陸……）", "drifting over this corrupted land...)", "暗影に蝕まれたこの穢れた大地に散っていく……）"}
    };

    private static final String[] LANGS = {"zh_cn", "zh_tw", "lzh", "en_us", "ja_jp"};

    private Plot5Lines() {
    }

    /** plot5cg 21 条字幕表（悼亡者独白；页9 旁白 typeOverride）。 */
    public static SubtitleTable dialogueTable() {
        SubtitleTable.Builder b = SubtitleTable.builder()
                .id("cg_plot5_dialogue")
                .type(CutsceneSubtitleClient.TYPE_DIALOGUE);
        for (Object[] row : ROWS) {
            for (int i = 0; i < LANGS.length; i++) {
                b.language(LANGS[i]);
                b.add((Double) row[0], (Double) row[1], SubtitleText.literal((String) row[3 + i]),
                        (Boolean) row[2] ? CutsceneSubtitleClient.TYPE_NARRATOR : null);
            }
        }
        return b.build();
    }
}
