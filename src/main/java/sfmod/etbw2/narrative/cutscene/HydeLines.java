package sfmod.etbw2.narrative.cutscene;

import sfmod.cinematic_subtitles.subtitle.SubtitleTable;
import sfmod.cinematic_subtitles.subtitle.SubtitleText;
import sfmod.etbw2.narrative.client.CutsceneSubtitleClient;

/**
 * hydecg（海德对话 CG）对白字幕表（13 句 × 5 语言，同构同时长）。
 *
 * <p>三类字幕轨共用一张表，靠<b>逐句样式覆盖</b>（{@code typeOverride}）分流：</p>
 * <ul>
 *   <li>旁白 → {@link CutsceneSubtitleClient#TYPE_NARRATOR} 灰斜体；</li>
 *   <li>玩家台词 → {@link CutsceneSubtitleClient#TYPE_DIALOGUE_PLAYER} 白色；</li>
 *   <li>海德台词 → 默认 {@link CutsceneSubtitleClient#TYPE_DIALOGUE} 台词轨 +
 *       行内 {@code §3§o}（深青斜体，村庄原住民语体）。</li>
 * </ul>
 *
 * <p>档案 v4 的 3 句官方锚点（#6 / #9 / #12）原样保留，只做外围扩写；全段无 glitch、
 * 无乱码、无悲壮语。</p>
 */
public final class HydeLines {

    private static final String NARRATOR = CutsceneSubtitleClient.TYPE_NARRATOR;
    private static final String PLAYER = CutsceneSubtitleClient.TYPE_DIALOGUE_PLAYER;
    private static final String HYDE = null; // 表级默认台词轨 + 行内 §3§o

    private static final String[] LANG_KEYS = {"zh_cn", "zh_tw", "en_us", "ja_jp", "lzh"};

    /** 每行 = {start, end, override, text}，五语言同构（索引对齐）。 */
    private static final Object[][] TIMES = {
            {2.0, 5.0, NARRATOR}, {5.5, 9.0, PLAYER}, {9.0, 11.0, HYDE},
            {11.5, 14.0, PLAYER}, {14.0, 16.5, HYDE}, {17.0, 22.5, HYDE},
            {22.5, 24.5, PLAYER}, {24.5, 26.0, HYDE}, {26.0, 31.5, HYDE},
            {31.5, 33.5, PLAYER}, {33.5, 36.0, HYDE}, {36.0, 40.0, HYDE},
            {40.0, 42.0, NARRATOR},
    };

    private static final String[][] LINES_ZH_CN = {
            {HYDE, "（这里的空气，干净得有些不真实。）"},
            {PLAYER, "你……没有被侵蚀？"},
            {HYDE, "§3§o暗影没往这边来。我照旧做我的买卖。"},
            {PLAYER, "我在找去血色森林的路。"},
            {HYDE, "§3§o哦，那位啊。你先听我说完。"},
            {HYDE, "§3§o那片森林被血雾占了——血雾聚成了人形，落在一个骑士身上。"},
            {PLAYER, "一个……骑士？"},
            {HYDE, "§3§o别急着问那个。路我只会说一遍。"},
            {HYDE, "§3§o想去那里，先去末地外岛打败末影守卫，拿到血钥匙；在那之前，还得找奥术领主取最后一枚眼睛。"},
            {PLAYER, "末影守卫……然后呢？"},
            {HYDE, "§3§o没有然后。他不问来路，只验实力。"},
            {HYDE, "§3§o剩下的路，你自己走。祝你好运，寻光勇士！"},
            {HYDE, "（他没有回头，又低头摆弄起那些碎裂的碎片。）"},
    };

    private static final String[][] LINES_ZH_TW = {
            {HYDE, "（這裡的空氣，乾淨得有些不真實。）"},
            {PLAYER, "你……沒有被侵蝕？"},
            {HYDE, "§3§o暗影沒往這邊來。我照舊做我的買賣。"},
            {PLAYER, "我在找去血色森林的路。"},
            {HYDE, "§3§o哦，那位啊。你先聽我說完。"},
            {HYDE, "§3§o那片森林被血霧佔了——血霧聚成了人形，落在一個騎士身上。"},
            {PLAYER, "一個……騎士？"},
            {HYDE, "§3§o別急著問那個。路我只會說一遍。"},
            {HYDE, "§3§o想去那裡，先去末地外島打敗終界守衛，拿到血鑰匙；在那之前，還得找奧術領主取最後一枚眼睛。"},
            {PLAYER, "終界守衛……然後呢？"},
            {HYDE, "§3§o沒有然後。他不問來路，只驗實力。"},
            {HYDE, "§3§o剩下的路，你自己走。祝你好運，尋光勇士！"},
            {HYDE, "（他沒有回頭，又低頭擺弄起那些碎裂的碎片。）"},
    };

    private static final String[][] LINES_EN_US = {
            {HYDE, "(The air here is almost unnaturally clean.)"},
            {PLAYER, "You… weren't touched by it?"},
            {HYDE, "§3§oThe shadow never came this way. I keep my shop, same as always."},
            {PLAYER, "I'm looking for the road to the blood-red forest."},
            {HYDE, "§3§oAh, that place. Hear me out first."},
            {HYDE, "§3§oThat forest is taken by the blood-mist — it gathered into a shape, and settled on a knight."},
            {PLAYER, "A… knight?"},
            {HYDE, "§3§oDon't ask about that yet. I'll say the road once."},
            {HYDE, "§3§oTo get there, first defeat the End Guardian on the outer islands and take the Blood Key; before that, you must find the Arcane Overlord for the last eye."},
            {PLAYER, "The End Guardian… and then?"},
            {HYDE, "§3§oThere is no \"and then\". He asks no names. Only how strong you are."},
            {HYDE, "§3§oThe rest of the road is yours. Good luck, light-seeking warrior!"},
            {HYDE, "(He doesn't look back; he returns to fiddling with those broken shards.)"},
    };

    private static final String[][] LINES_JA_JP = {
            {HYDE, "（ここの空気は、不自然なほど清浄だ。）"},
            {PLAYER, "きみ……侵されて、いないのか？"},
            {HYDE, "§3§o影はこの方へは来なかった。私は相変わらず商売をしているだけだ。"},
            {PLAYER, "血色の森への道を探している。"},
            {HYDE, "§3§oおや、あそこか。まず私の話を聞いてくれ。"},
            {HYDE, "§3§oあの森は血霧に占拠された——血霧は人のかたちに凝り、一人の騎士に宿った。"},
            {PLAYER, "一人の……騎士？"},
            {HYDE, "§3§oまだそのことは訊くな。道は一度しか言わない。"},
            {HYDE, "§3§oそこへ行くには、まず外島でエンドガーディアンを倒し血の鍵を手にせよ。その前に、最後の目を求めてオーバーロードに会わねばならない。"},
            {PLAYER, "エンドガーディアン……それから？"},
            {HYDE, "§3§oそれから、はない。奴は名を問わず、実力だけを試す。"},
            {HYDE, "§3§o残りの道は、きみ自身で歩むことだ。幸運を祈る、光求める勇者よ！"},
            {HYDE, "（彼は振り返らず、また砕けた欠片を弄り始めた。）"},
    };

    private static final String[][] LINES_LZH = {
            {HYDE, "（此地空氣，清而近偽。）"},
            {PLAYER, "汝……未被蝕邪？"},
            {HYDE, "§3§o影未至此。吾市如故。"},
            {PLAYER, "吾覓往血色林之道。"},
            {HYDE, "§3§o哦，彼處乎。且聽吾一言。"},
            {HYDE, "§3§o彼林為血霧所據——霧聚人形，附於一騎。"},
            {PLAYER, "一……騎士乎？"},
            {HYDE, "§3§o毋急問此。路惟一言。"},
            {HYDE, "§3§o欲往彼處，先誅外島終界之衛，取血鑰；又謁奧術領主，取末枚之目。"},
            {PLAYER, "終界之衛……既而何如？"},
            {HYDE, "§3§o無既而。彼不問來路，惟驗其力。"},
            {HYDE, "§3§o餘路自行。勉之，尋光之勇士！"},
            {HYDE, "（彼不顧，復理其碎屑。）"},
    };

    private static final String[][][] ALL_LINES = {
            LINES_ZH_CN, LINES_ZH_TW, LINES_EN_US, LINES_JA_JP, LINES_LZH
    };

    private HydeLines() {
    }

    /** 对白表（默认台词轨；旁白 / 玩家句经逐句覆盖分流，海德句行内 §3§o）。 */
    public static SubtitleTable dialogueTable() {
        SubtitleTable.Builder b = SubtitleTable.builder()
                .id("hydecg_dialogue")
                .type(CutsceneSubtitleClient.TYPE_DIALOGUE);
        for (int li = 0; li < LANG_KEYS.length; li++) {
            b.language(LANG_KEYS[li]);
            String[][] lines = ALL_LINES[li];
            for (int i = 0; i < lines.length; i++) {
                double s = (Double) TIMES[i][0];
                double e = (Double) TIMES[i][1];
                String override = (String) TIMES[i][2];
                b.add(s, e, SubtitleText.literal(lines[i][1]), override);
            }
        }
        return b.build();
    }
}
