package sfmod.etbw2.narrative.cutscene;

import sfmod.cinematic_subtitles.subtitle.SubtitleTable;
import sfmod.cinematic_subtitles.subtitle.SubtitleText;
import sfmod.etbw2.narrative.client.CutsceneSubtitleClient;

/**
 * redknightcg（血红骑士真身 · 终局真相对话 CG）对白字幕表（13 句 × 5 语言，同构同时长）。
 *
 * <p>三类字幕轨共用一张表，靠<b>逐句样式覆盖</b>（{@code typeOverride}）分流：</p>
 * <ul>
 *   <li>旁白 → {@link CutsceneSubtitleClient#TYPE_NARRATOR} 灰斜体；</li>
 *   <li>玩家台词 → {@link CutsceneSubtitleClient#TYPE_DIALOGUE_PLAYER} 白色（全段仅一句）；</li>
 *   <li>真身台词 → 默认 {@link CutsceneSubtitleClient#TYPE_DIALOGUE} 台词轨 +
 *       行内 {@code §7§o}（灰斜体，疲惫断续语体）。</li>
 * </ul>
 *
 * <p>官方锚点 A / B（#2 / #3）与锚点 C（#13，含「交出 plot6」）原样保留；真身只说
 * 「记得 / 不记得」，不评价假身、不问玩家是谁、不控诉。全段无 glitch、无乱码、无宣告。</p>
 */
public final class RedKnightLines {

    private static final String NARRATOR = CutsceneSubtitleClient.TYPE_NARRATOR;
    private static final String PLAYER = CutsceneSubtitleClient.TYPE_DIALOGUE_PLAYER;
    private static final String KNIGHT = null; // 表级默认台词轨 + 行内 §7§o

    private static final String[] LANG_KEYS = {"zh_cn", "zh_tw", "en_us", "ja_jp", "lzh"};

    /** 每行 = {start, end, override, text}，五语言同构（索引对齐）。 */
    private static final Object[][] TIMES = {
            {3.5, 6.5, NARRATOR}, {6.5, 9.0, KNIGHT}, {9.0, 11.5, KNIGHT},
            {12.0, 15.0, PLAYER}, {16.0, 19.5, KNIGHT}, {19.5, 22.5, KNIGHT},
            {23.5, 27.0, KNIGHT}, {27.0, 30.0, KNIGHT}, {30.5, 34.0, KNIGHT},
            {34.0, 37.0, KNIGHT}, {37.5, 40.0, KNIGHT}, {40.0, 43.0, KNIGHT},
            {43.0, 47.0, KNIGHT},
    };

    private static final String[][] LINES_ZH_CN = {
            {KNIGHT, "（祭坛旁站着一个人。甲上的血色已经褪尽，没有雾，也没有拖尾。）"},
            {KNIGHT, "§7§o……我睡了多久？"},
            {KNIGHT, "§7§o这身盔甲，怎么全是铁锈味。"},
            {PLAYER, "……刚才倒下的，不是你？"},
            {KNIGHT, "§7§o不是。那是它借我这具身体，捏出来的一层壳。"},
            {KNIGHT, "§7§o有血肉，有我的记性，会说话……里面没有人。"},
            {KNIGHT, "§7§o是我自己走进暗影的。可它没改掉我——我只是被压在底下。"},
            {KNIGHT, "§7§o一直压在这祭坛底下。直到那层壳碎了，我才……醒过来。"},
            {KNIGHT, "§7§o你还得往前走。打败昇星，会落下暗影能量场。"},
            {KNIGHT, "§7§o把它带到渊影祭坛……能量够了，门后那个就会醒。"},
            {KNIGHT, "§7§o渊影·黯噬巨魔。它不能被杀死——只能打完之后，净化掉。"},
            {KNIGHT, "§7§o我记得……它心口那点暗紫的光，挡不住。别离祭坛太远。"},
            {KNIGHT, "§7§o……我睡了太久。往林子深处走，血色的根还在下面。这册书，那不是我写的——是它借我的手写的。拿着吧。"},
    };

    private static final String[][] LINES_ZH_TW = {
            {KNIGHT, "（祭壇旁站著一個人。甲上的血色已經褪盡，沒有霧，也沒有拖尾。）"},
            {KNIGHT, "§7§o……我睡了多久？"},
            {KNIGHT, "§7§o這身盔甲，怎麼全是鐵鏽味。"},
            {PLAYER, "……剛才倒下的，不是你？"},
            {KNIGHT, "§7§o不是。那是牠借我這具身體，捏出來的一層殼。"},
            {KNIGHT, "§7§o有血肉，有我的記性，會說話……裡面沒有人。"},
            {KNIGHT, "§7§o是我自己走進暗影的。可牠沒改掉我——我只是被壓在底下。"},
            {KNIGHT, "§7§o一直壓在這祭壇底下。直到那層殼碎了，我才……醒過來。"},
            {KNIGHT, "§7§o你還得往前走。打敗昇星，會落下暗影能量場。"},
            {KNIGHT, "§7§o把牠帶到淵影祭壇……能量夠了，門後那個就會醒。"},
            {KNIGHT, "§7§o淵影·黯噬巨魔。牠不能被殺死——只能打完之後，淨化掉。"},
            {KNIGHT, "§7§o我記得……牠心口那點暗紫的光，擋不住。別離祭壇太遠。"},
            {KNIGHT, "§7§o……我睡了太久。往林子深處走，血色的根還在下面。這冊書，那不是我寫的——是牠借我的手寫的。拿著吧。"},
    };

    private static final String[][] LINES_EN_US = {
            {KNIGHT, "(A figure stands beside the altar. The blood has faded from the armor — no mist, no trail.)"},
            {KNIGHT, "§7§o…How long have I slept?"},
            {KNIGHT, "§7§oThis armor… why does it smell so of rust."},
            {PLAYER, "…The one that fell just now — that wasn't you?"},
            {KNIGHT, "§7§oNo. It borrowed this body of mine and shaped a shell."},
            {KNIGHT, "§7§oFlesh, my memories, a voice to speak with… and no one inside."},
            {KNIGHT, "§7§oI walked into the shadow myself. But it never changed me — I was only pressed down beneath it."},
            {KNIGHT, "§7§oUnder this altar, all that time. Until that shell broke, I… woke."},
            {KNIGHT, "§7§oYou still have to go on. Best the Ascendant Star, and a Shadow Energy Field will fall."},
            {KNIGHT, "§7§oBring it to the Abyssal Altar… once there is enough energy, the one behind the gate will wake."},
            {KNIGHT, "§7§oAbyssal Shadow Troll. It cannot be killed — only, after the battle, cleansed away."},
            {KNIGHT, "§7§oI remember… that dim violet light in its chest cannot be hidden. Do not stray far from the altar."},
            {KNIGHT, "§7§o…I have slept too long. Go deeper into the woods; the blood-red roots are still below. This book — I did not write it. It wrote with my hand. Take it."},
    };

    private static final String[][] LINES_JA_JP = {
            {KNIGHT, "（祭壇の傍に一人立っている。鎧の血色は褪せ果て、霧も、痕もない。）"},
            {KNIGHT, "§7§o……どれほど眠っていたのだろう。"},
            {KNIGHT, "§7§oこの鎧……なぜこんなに錆の匂いがする。"},
            {PLAYER, "……今倒れたのは、きみでは、なかったのか？"},
            {KNIGHT, "§7§oいや。あれは奴がこの体を借りて、こしらえた抜け殻だ。"},
            {KNIGHT, "§7§o血肉も、記憶も、声もある……だが中には誰もいない。"},
            {KNIGHT, "§7§o自分から影に歩み寄った。だが奴は俺を変えなかった——ただ押さえ込まれていただけだ。"},
            {KNIGHT, "§7§oずっとこの祭壇の下で。あの殻が砕けて、ようやく……目を覚ました。"},
            {KNIGHT, "§7§oまだ先へ進まねばならない。昇星を倒せば、影のエネルギー場が落ちる。"},
            {KNIGHT, "§7§oそれを淵影の祭壇に捧げよ……力が満ちれば、扉の奥の奴が目覚める。"},
            {KNIGHT, "§7§o淵影・闇喰らいの巨魔。奴は殺せない——戦ののち、浄化するしかない。"},
            {KNIGHT, "§7§o覚えている……奴の胸の淡紫の光は、防げない。祭壇から離れるな。"},
            {KNIGHT, "§7§o……眠りすぎた。森の奥へ進め、血色の根はまだ下にある。この書は、俺の書いたものではない——奴が俺の手を借りて書いた。受け取れ。"},
    };

    private static final String[][] LINES_LZH = {
            {KNIGHT, "（壇側立一人。甲上血色褪盡，無霧，亦無痕。）"},
            {KNIGHT, "§7§o……吾臥幾何？"},
            {KNIGHT, "§7§o此甲也，何鐵鏽之氣盈之。"},
            {PLAYER, "……適所仆者，非汝乎？"},
            {KNIGHT, "§7§o非也。彼假吾軀，塑為空殼。"},
            {KNIGHT, "§7§o有血肉，有吾憶，能言……其中無人。"},
            {KNIGHT, "§7§o吾自入暗影。然彼未改吾——惟壓吾於下耳。"},
            {KNIGHT, "§7§o久壓此壇之下。殼碎，吾方……醒。"},
            {KNIGHT, "§7§o汝尚須前行。誅昇星，則落暗影能量場。"},
            {KNIGHT, "§7§o攜之詣淵影之壇……力足，則門後之獸醒。"},
            {KNIGHT, "§7§o淵影·黯噬巨魔。不可誅——戰罷，惟淨化之。"},
            {KNIGHT, "§7§o吾猶記……其胸暗紫之光，不可禦。毋遠離祭壇。"},
            {KNIGHT, "§7§o……臥久矣。往林之深處，血色之根猶在下。此冊非吾所書——彼假吾手書之。受之。"},
    };

    private static final String[][][] ALL_LINES = {
            LINES_ZH_CN, LINES_ZH_TW, LINES_EN_US, LINES_JA_JP, LINES_LZH
    };

    private RedKnightLines() {
    }

    /** 对白表（默认台词轨；旁白 / 玩家句经逐句覆盖分流，真身句行内 §7§o）。 */
    public static SubtitleTable dialogueTable() {
        SubtitleTable.Builder b = SubtitleTable.builder()
                .id("redknightcg_dialogue")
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
