package sfmod.etbw2.narrative.cutscene;

import sfmod.cinematic_subtitles.subtitle.SubtitleTable;
import sfmod.cinematic_subtitles.subtitle.SubtitleText;
import sfmod.etbw2.narrative.client.CutsceneSubtitleClient;

import java.util.ArrayList;
import java.util.List;

/**
 * plot1cg 蜂后对白字幕表（五语言：zh_cn 主 / zh_tw / lzh / en_us / ja_jp）。
 *
 * <p><b>v1.8.3：简体中文主轨改为「人工编排的静态时间码表」</b>（44 段，来源
 * {@code plot1cg_dialogue.zh_cn.srt}）：按阅读用时与分镜需求逐段定起止，<b>段间留白、不连续衔接</b>。
 * 中文台词也是一份新剧本（含「影子在虚空深渊中交融」「天堂能量失去了支撑」等旧版没有的句子），
 * 逐字照录、不改写。其余四种语言暂沿用五语言原文 {@link #PAGES} + 自动排程（内容与节奏不变）。</p>
 *
 * <p>本表为 <b>1.8.3 最终台词表</b>（采用微调版 SRT）：仅末 4 段（#41~#44）按阅读节奏微调
 * <b>时间码</b>，44 段台词文本一字未动；末条结束 190.480s，距
 * {@link CutsceneTimeline#DEATH}=192.0 留 1.52s 空白；#43/#44 之间自带 1.470s 留白。</p>
 *
 * <p>旧模式（v1.4.3~1.8.2，现仅其余语言使用）：对白即剧情书 plot1 全文 10 页，按
 * 「。！？——…（含中文省略号 …… 与三连点 ...）」及换行符拆分为多段，顺序播放；
 * 每语言按「阅读时长（字符数 × 系数）+ 段末情绪停顿」计算自然时长，再整体缩放精确铺满
 * {@link CutsceneTimeline#dialogueSpan()}（190 秒），段与段首尾相接。</p>
 *
 * <p>对白表在过场开始时以<b>绝对时间轴</b>一次性触发，之后由 cinematic_subtitles 自主推进。</p>
 */
public final class CutsceneLines {

    /** 语言键顺序（与 {@link #PAGES} 第一维一致）。 */
    private static final String[] LANG_KEYS = {"zh_cn", "zh_tw", "lzh", "en_us", "ja_jp"};

    /**
     * plot1 全文 10 页（五语言，与剧情书原文一致）。v1.8.3 起 <b>仅供 zh_cn 以外的四种语言</b>
     * 自动排程使用；zh_cn 主轨已由 {@link #ZH_CN_LINES} 的新剧本静态表取代。
     */
    private static final String[][] PAGES = {
            // ===================== zh_cn =====================
            {
                    "寻光勇士，感谢你终结我的痛苦……这场劫难源自与主世界相连的暗影森林。五百年前，这片大陆曾是一片乐土。",
                    "然而后来，名为渊影的黯噬巨魔降临于此。它散播暗影能量，将丰饶之地化作了如今的荒芜。此后，我们便称它为——渊影巨魔。",
                    "在你击败天境的烈阳巨灵后，失控的暗影能量不仅腐化了我，更令无数生灵发生了不可逆的畸变。",
                    "最令人不安的是，这股力量会撕裂苍穹。每逢「暗影之日」降临，暗紫色的太阳将取代烈阳，白昼如夜，万物在虚假的永夜中挣扎。",
                    "无人能预知它的下一次来临。但它的每一次出现，村庄都需付出惨痛代价：被暗影感染的村民，往往在诅咒消散前便化为了「暗影村民」。",
                    "这些可怜虫虽不会攻击同类，却会残忍地袭击其他和平生物。若想拯救他们，唯有在灾变结束后喂以蓝苹果，方能驱散诅咒。",
                    "切记，在「暗影之日」的笼罩下，他们根本无法咽下蓝苹果，只能任由诅咒彻底吞噬其身躯。唯有熬过永夜，才有救赎之机。",
                    "欲平息黑暗，须先寻得暗影石以开启维度之门，击败镇守关隘的凋零骷髅司令官，踏入暗影森林。",
                    "深入林地，合成暗影之星，召唤并讨伐渊影巨魔，方能拯救这危在旦夕的世界……",
                    "此外，暗影能量已与灾变裂隙勾结，繁茂洞穴中潜伏着身披紫甲的变异巨蟹！\n\n愿你此行顺遂，寻光勇士……"
            },
            // ===================== zh_tw =====================
            {
                    "尋光勇士，感謝你終結了我的痛苦……這場劫難源自與主世界相連的暗影森林。五百年前，這片大陸曾是一片樂土。",
                    "然而後來，名為淵影的黯噬巨魔降臨於此。它散播暗影能量，將豐饒之地化作了如今的荒蕪。此後，我們便稱它為——淵影巨魔。",
                    "在你擊敗天境的烈陽巨靈後，失控的暗影能量不僅腐化了我，更令無數生靈發生了不可逆的畸變。",
                    "最令人不安的是，這股力量會撕裂蒼穹。每逢「暗影之日」降臨，暗紫色的太陽將取代烈陽，白晝如夜，萬物在虛假的永夜中掙扎。",
                    "無人能預知它的下一次來臨。但它的每一次出現，村莊都需付出慘痛代價：被暗影感染的村民，往往在詛咒消散前便化為了「暗影村民」。",
                    "這些可憐蟲雖不攻擊同類，卻會殘忍地襲擊其他和平生物。若想拯救他們，唯有在災變結束後餵以藍蘋果，方能驅散詛咒。",
                    "切記，在「暗影之日」的籠罩下，他們根本無法嚥下藍蘋果，只能任由詛咒徹底吞噬其身躯。唯有熬過永夜，才有救贖之機。",
                    "欲平息黑暗，須先尋得暗影石以開啟維度之門，擊敗鎮守關隘的凋零骷髏司令官，踏入暗影森林。",
                    "深入林地，合成暗影之星，召喚並討伐淵影巨魔，方能拯救這危在旦夕的世界……",
                    "切記，暗影能量已與災變裂隙勾結，繁茂洞穴中潛伏著身披紫甲的變異巨蟹！\n\n願你此行順遂，尋光勇士……"
            },
            // ===================== lzh =====================
            {
                    "尋光之士，謝子解吾之厄……此禍起乎通主界之暗影林。五百載前，斯壤實為樂土。",
                    "厥後，黯噬之巨魔曰「淵影」者現。播暗影之氣，致沃野化為焦土。由是眾稱之曰——淵影巨魔。",
                    "子戮天境烈陽巨靈，暗影之氣乃逸而難馭，既染於吾，復令群生異變，不可復逆。",
                    "尤可怖者，其力能裂蒼昊。每遇「暗影之日」，紫日代曜靈，晝晦如夜，萬類掙扎於偽冥之中。",
                    "莫有能測其再臨之期。然每至，村墟必償以痛。村民染於暗影者，未待咒消，輒化為「暗影村民」。",
                    "彼雖不害同類，然常虐及諸平和之屬。欲救之，唯待災息，飼以藍蘋果，乃可祛邪。",
                    "切記，值「暗影之日」，彼輩斷不能食藍蘋果，唯任咒蝕肌骨。須度永夜，方有更生之理。",
                    "欲弭茲暗，當先獲暗影之石以啟界門，破守隘之凋零骷髏帥，乃得入暗影之林。",
                    "既入，窮其林藪，合暗影之星，召而誅淵影巨魔，以拯將傾之世……",
                    "慎之！暗影之氣已通災變之隙，繁茂之穴有紫甲異蟹伏焉。\n\n願子嘉運，尋光之士……"
            },
            // ===================== en_us =====================
            {
                    "Light-seeker, thank you for ending my torment... This calamity flows from the Shadow Forest, linked to the Overworld. Five hundred years past, this land was a paradise.",
                    "Then came the Abyssal Shadow Troll. It bled darkness into the soil, twisting this haven into a barren wasteland. We now know it only as the Shadow Troll.",
                    "When you felled the Solar Titan of the Celestial Realm, the surge of wild shadow-energy corrupted me, and warped countless creatures beyond repair.",
                    "Most disturbing is its ability to tear the very sky. When the \"Shadow Sun\" rises, it replaces the true sun; day turns to night, and all life struggles under a false eternity of darkness.",
                    "No one can predict its next arrival. Yet every time it emerges, the villagers will be corrupted by the shadows and gradually turn into shadow villagers.",
                    "These wretches will not harm their own kind, but they turn viciously on other peaceful creatures. They can only be saved by being fed a Blue Apple once the event ends.",
                    "Beware: During the \"Shadow Sun,\" they are utterly unable to swallow the Blue Apple, leaving them helpless as the curse consumes them completely. Only after the false night ends can redemption begin.",
                    "To halt the dark, find the Shadow Stone to unlock the gateway. Strike down the Wither Skeleton Commander guarding the threshold, and cross into the Shadow Forest.",
                    "Venture deep into the woods. Forge the Shadow Star. Summon and destroy the Abyssal Shadow Troll to save this dying world...",
                    "Beware—shadow magic now festers within the Cataclysm Rifts. In the Lush Caves, monstrous crabs clad in violet shells lie in wait!\n\nMay fortune favor you, brave light-seeker..."
            },
            // ===================== ja_jp =====================
            {
                    "光を求めし勇者よ、我が苦悩を断ち切ってくれたこと、感謝する……この災厄は主世界と繋がる『暗影の森』にその源がある。五百年の昔、この地は楽園と呼ばれていた。",
                    "だがその後、『淵影トロール』が現れ、自らの暗影の力で万物を蝕み、豊穰の地を荒廃へと変貌させた。今では単に『淵影』と呼ばれている。",
                    "そなたが天境の烈陽巨霊を討った後、暴走する暗影エネルギーは我を穢すのみならず、数多の命を不可逆な変異へと導いた。",
                    "最も憂うべきは、その力が天を裂くことだ。「暗い太陽」が昇れば、真の太陽は隠され、昼が夜と化し、万物は偽りの永夜に喘ぐこととなる。",
                    "その再臨を予測できる者はいない。だが一度訪れるごとに、村々は必ず代償を払う。暗影に感染した村人は、呪いが消える前に『影の村人』へと変貌してしまうのじゃ。",
                    "彼らは同族を襲うことはないが、他の平和な生物には容赦なく牙を剥く。救済するには、災厄終了後に『ブルーアップル』を与えるしかない。",
                    "忘るるなかれ。「暗い太陽」の下では、彼らはブルーアップルを決して飲み込むことができぬ。呪いに身を任せるしかないのじゃ。偽りの夜が明けてこそ、救いの道が開かれる。",
                    "この闇を鎮めるには、まず『暗影石』を見つけ出し次元の門を開かねばならぬ。門を護る『凋零の髑髏司令官』を討ち、暗影の森へと足を踏み入れるのだ。",
                    "森の奥深く分け入り、『暗影の星』を鍛え上げよ。淵影トロールを召喚し、この危うき世界を救うのじゃ……",
                    "留意せよ。暗影の気は既に『災厄の裂け目』と通じ、繁茂せる洞窟には紫殻の変異蟹が潜んでおるぞ！\n\nさらば、健闘を祈る。光を求めし勇者よ……"
            }
    };

    /**
     * <b>v1.8.3 · zh_cn 主轨（最终台词表）</b>：44 段<b>人工编排的绝对时间码</b>（来源：交付的
     * {@code plot1cg_dialogue.zh_cn.srt}）。
     *
     * <p>与旧的自动排程（{@link #schedule}：按标点拆分 + 情绪停顿 + 整体缩放铺满 190s，
     * 段与段<b>首尾相接</b>）不同，本表按「阅读用时 + 分镜需求」逐段定起止：
     * 长句给足阅读时间、句与句之间留白、留白落在镜头切换/空镜处。因此<b>不连续衔接</b>，
     * 字幕之间允许 0.045~8.867 秒的间隔（如 #40→#41 留 8.867s 给蜂后陨落前的空镜）。</p>
     *
     * <p>时间码以 {@link CutsceneTimeline#DIALOGUE_START}=2.0 为基准，末条结束 190.480s，
     * 距 {@link CutsceneTimeline#DEATH}=192.0 留 1.52s 空白；与
     * {@link CutsceneTimeline#VILLAGE_MUTATION_END} / {@link CutsceneTimeline#AMETHYST_SENTENCE_END}
     * 两个分镜锚点同源（由 {@link #mutationSentenceEndTime()} / {@link #amethystSentenceEndTime()}
     * 从本表反查）。末 4 段时间码按微调版 SRT 定稿：村庄变异锚点（#25 结束 101.830s）不变；
     * 巨蟹锚点由 #42 结束 181.380s → 183.180s，特写镜头窗
     * [175.380, 182.880] → [177.180, 184.680]，整体后移 1.8s。</p>
     *
     * <p>其余四种语言暂沿用 {@link #PAGES} 原文 + 自动排程（内容与节奏不变、不擅自改写译文）；
     * 后续任一语言只需给出「时间槽 → 文本」数组即可切到同款静态模式，
     * 与 {@code Plot4Lines.TIMES / LINES_*} 是同一套结构。</p>
     */
    private static final double[][] ZH_CN_TIMES = {
            {2.060, 7.306},
            {9.746, 13.830},
            {16.747, 20.160},
            {22.894, 24.740},
            {24.740, 27.370},
            {27.370, 30.340},
            {32.280, 35.883},
            {35.883, 39.740},
            {40.380, 42.270},
            {42.270, 44.070},
            {47.040, 50.108},
            {50.108, 52.700},
            {52.700, 56.160},
            {56.160, 58.810},
            {61.206, 64.338},
            {64.383, 68.130},
            {70.560, 73.803},
            {74.940, 77.660},
            {77.660, 80.294},
            {80.600, 84.490},
            {86.100, 88.720},
            {89.240, 94.180},
            {94.830, 96.640},
            {96.640, 100.030},
            {100.030, 101.830},
            {103.920, 106.800},
            {106.800, 110.504},
            {113.180, 115.480},
            {115.480, 121.106},
            {123.380, 124.270},
            {124.740, 127.280},
            {127.280, 129.400},
            {129.400, 134.260},
            {134.260, 137.820},
            {140.278, 141.780},
            {141.780, 144.704},
            {145.140, 151.380},
            {153.187, 155.610},
            {157.380, 160.407},
            {160.407, 164.073},
            {172.940, 177.278},
            {179.014, 183.180},
            {184.030, 185.560},
            {187.030, 190.480}
    };

    /** 与 {@link #ZH_CN_TIMES} 一一对应的 44 段简体中文台词（新剧本，逐字照录交付 SRT）。 */
    private static final String[] ZH_CN_LINES = {
            "寻光勇士，感谢你终结我的痛苦……",
            "…这场劫难源自与主世界相连的暗影森林。",
            "五百年前，这片大陆曾是一片乐土。",
            "然而后来——",
            "影子在虚空深渊中交融",
            "逐渐融合成了黯噬巨魔",
            "它吞噬光明，散播暗影能量",
            "将这片丰饶之地化作了如今的荒芜。",
            "此后，我们便称它为——",
            "—渊影巨魔。",
            "在你击败天境的烈阳巨灵后",
            "天堂能量失去了支撑",
            "暗影能量便开始迅速向主世界传播",
            "让这世界变成了这副模样",
            "失控的暗影能量不仅腐化了我",
            "更令无数生灵发生了不可逆的畸变",
            "最令人不安的是，这股力量会撕裂苍穹",
            "每逢「暗影之日」降临",
            "暗紫色的太阳将取代烈阳",
            "白昼如夜，万物在虚假的永夜中挣扎",
            "无人能预知它的下一次来临",
            "但它的每一次出现，村庄都需付出惨痛代价：",
            "被暗影感染的村民——",
            "往往在诅咒消散前便化为了",
            "「暗影村民」",
            "这些可怜虫虽不会攻击同类",
            "却会残忍地袭击其他和平生物",
            "若想拯救他们",
            "唯有在灾变结束后喂以蓝苹果，方能驱散诅咒",
            "切记——",
            "在「暗影之日」的笼罩下，",
            "他们根本无法咽下蓝苹果",
            "只能任由诅咒彻底吞噬自己的身躯。",
            "唯有熬过永夜，才有救赎之机。",
            "欲平息黑暗",
            "须先寻得暗影石以开启维度之门",
            "击败镇守关隘的凋零骷髅司令官，然后踏入暗影森林——",
            "深入林地，合成暗影之星",
            "召唤并讨伐渊影巨魔",
            "方能拯救这危在旦夕的世界………",
            "此外，暗影能量已与灾变裂隙勾结",
            "繁茂洞穴中潜伏着身披紫甲的变异巨蟹",
            "请务必小心！",
            "愿你此行顺遂，寻光勇士………"
    };

    // ---- 节奏系数（仅其余 4 语言的自动排程使用；zh_cn 已改为静态表）----
    /** 每字符阅读时长系数（秒/字符）。 */
    private static final double CHAR_TIME = 0.16;
    /** 段末句号停顿（最短）。 */
    private static final double PAUSE_PERIOD = 0.9;
    /** 段末感叹号停顿。 */
    private static final double PAUSE_EXCLAIM = 1.4;
    /** 段末问号停顿。 */
    private static final double PAUSE_QUERY = 1.4;
    /** 段末破折号停顿（中长）。 */
    private static final double PAUSE_DASH = 1.6;
    /** 段末省略号停顿（最长， lingering）。 */
    private static final double PAUSE_ELLIPSIS = 1.8;

    private CutsceneLines() {
    }

    /** 在 zh_cn 静态主轨中查找含指定关键词的<b>最后一段</b>的结束秒数。 */
    private static double zhCnSentenceEnd(String keyword) {
        for (int i = ZH_CN_LINES.length - 1; i >= 0; i--) {
            if (ZH_CN_LINES[i].contains(keyword)) {
                return ZH_CN_TIMES[i][1];
            }
        }
        return CutsceneTimeline.DIALOGUE_START + CutsceneTimeline.dialogueSpan();
    }

    /** 在 zh_cn 静态主轨中查找含指定关键词的<b>最后一段</b>的起始秒数。 */
    private static double zhCnSentenceStart(String keyword) {
        for (int i = ZH_CN_LINES.length - 1; i >= 0; i--) {
            if (ZH_CN_LINES[i].contains(keyword)) {
                return ZH_CN_TIMES[i][0];
            }
        }
        return CutsceneTimeline.DIALOGUE_START;
    }

    /**
     * 变异句（「……化为了「暗影村民」。」）在 zh_cn 主轨的结束秒数。
     * 服务端据此计算「句末 − 2.1s」的强制变异时刻，客户端据此对齐变异特写镜头窗；
     * v1.8.3 起直接反查静态表（#25「「暗影村民」」结束于 101.830s）。
     */
    public static double mutationSentenceEndTime() {
        return zhCnSentenceEnd("暗影村民");
    }

    /**
     * 「最令人不安的是，这股力量会撕裂苍穹」句在 zh_cn 主轨的起始秒数（70.560s）。
     * v2.2.7：按用户定案，服务端切正午、紫日仰拍镜头、村庄实景段（玩家真实传送）
     * 三个节点<b>同步</b>到本句起点（此前正午 60s 先切、66s 才抬头）。
     */
    public static double ripSkySentenceStartTime() {
        return zhCnSentenceStart("撕裂苍穹");
    }

    /**
     * 结尾祝福语（「愿你此行顺遂，寻光勇士………」）句在 zh_cn 主轨的起始秒数（187.030s）。
     * v2.2.7：巨蟹实景段在该句起点切回蜂后特写（用户定案）。
     */
    public static double blessingSentenceStartTime() {
        return zhCnSentenceStart("愿你此行顺遂");
    }

    /**
     * 紫水晶巨蟹句（「……身披紫甲的变异巨蟹」）在 zh_cn 主轨的结束秒数。
     * 客户端据此对齐巨蟹特写镜头窗；v1.8.3 起直接反查静态表（#42 结束于 183.180s）。
     */
    public static double amethystSentenceEndTime() {
        return zhCnSentenceEnd("变异巨蟹");
    }

    /**
     * 紫水晶巨蟹句（「……身披紫甲的变异巨蟹」）在 zh_cn 主轨的<b>起点</b>秒数。
     * 2.2.8 定案：「灾变裂隙勾结」句保持蜂后特写，巨蟹特写窗改从本句起点切入。
     */
    public static double amethystSentenceStartTime() {
        return zhCnSentenceStart("变异巨蟹");
    }

    /**
     * 「灾变裂隙勾结」句（暗影能量已与灾变裂隙勾结）结束秒数——巨蟹实景传送不得早于此刻，
     * 否则该句会被地下巢穴镜头打断（2.2.8 定案：该句保持蜂后特写）。
     */
    public static double calamityRiftSentenceEndTime() {
        return zhCnSentenceEnd("灾变裂隙勾结");
    }

    /**
     * 对白表（类型 {@code etbw2_narrative_dialogue}）。
     *
     * <p>v1.8.3：zh_cn 走 {@link #ZH_CN_TIMES}/{@link #ZH_CN_LINES} 静态时间轴（44 段、段间留白）；
     * 其余语言仍按 {@link #PAGES} 自动排程铺满 {@link CutsceneTimeline#dialogueSpan()}。
     * 各语言是独立轨，玩家只会看到自己语言的那一条，互不干扰。</p>
     */
    public static SubtitleTable dialogueTable() {
        SubtitleTable.Builder b = SubtitleTable.builder()
                .id("plot1cg_dialogue")
                .type(CutsceneSubtitleClient.TYPE_DIALOGUE);
        final double start = CutsceneTimeline.DIALOGUE_START;
        final double span = CutsceneTimeline.dialogueSpan();
        for (int li = 0; li < LANG_KEYS.length; li++) {
            b.language(LANG_KEYS[li]);
            if (li == 0) {
                // zh_cn：人工编排的绝对时间轴（不连续衔接）
                for (int k = 0; k < ZH_CN_LINES.length; k++) {
                    b.add(ZH_CN_TIMES[k][0], ZH_CN_TIMES[k][1],
                            SubtitleText.literal(ZH_CN_LINES[k]), null);
                }
                continue;
            }
            List<String> segs = new ArrayList<>();
            for (String page : PAGES[li]) {
                segs.addAll(splitSegments(page));
            }
            double[][] sch = schedule(segs, start, span);
            for (int k = 0; k < segs.size(); k++) {
                b.add(sch[k][0], sch[k][1], SubtitleText.literal(segs.get(k)), null);
            }
        }
        return b.build();
    }

    /**
     * 将一段文本按标点/换行拆分为多段字幕（仅供其余 4 语言的自动排程使用）。
     * 每段<b>包含</b>其末尾的分隔标点（。！？——… 以及三连点 ...、中文省略号 ……）。
     */
    private static List<String> splitSegments(String text) {
        List<String> segs = new ArrayList<>();
        StringBuilder buf = new StringBuilder();
        int n = text.length();
        for (int i = 0; i < n; i++) {
            char c = text.charAt(i);
            buf.append(c);
            if (c == '。' || c == '！' || c == '？' || c == '.' || c == '!' || c == '?') {
                if (c == '.' && i + 2 < n && text.charAt(i + 1) == '.' && text.charAt(i + 2) == '.') {
                    buf.append(text.charAt(i + 1)).append(text.charAt(i + 2));
                    segs.add(buf.toString());
                    buf.setLength(0);
                    i += 2;
                    continue;
                }
                segs.add(buf.toString());
                buf.setLength(0);
                continue;
            }
            if (c == '—' && i + 1 < n && text.charAt(i + 1) == '—') {
                buf.append(text.charAt(i + 1));
                segs.add(buf.toString());
                buf.setLength(0);
                i++;
                continue;
            }
            if (c == '…' && i + 1 < n && text.charAt(i + 1) == '…') {
                buf.append(text.charAt(i + 1));
                segs.add(buf.toString());
                buf.setLength(0);
                i++;
                continue;
            }
            if (c == '\n') {
                if (buf.length() > 1) {
                    segs.add(buf.substring(0, buf.length() - 1));
                }
                buf.setLength(0);
                continue;
            }
        }
        if (buf.length() > 0) {
            String s = buf.toString().trim();
            if (!s.isEmpty()) {
                segs.add(s);
            }
        }
        return segs;
    }

    /** 依据段末标点返回情绪停顿（秒）。 */
    private static double pauseFor(String s) {
        int len = s.length();
        if (len >= 3 && s.endsWith("...")) {
            return PAUSE_ELLIPSIS;
        }
        if (len >= 2) {
            String t2 = s.substring(len - 2);
            if (t2.equals("……")) {
                return PAUSE_ELLIPSIS;
            }
            if (t2.equals("——")) {
                return PAUSE_DASH;
            }
        }
        char last = s.charAt(len - 1);
        if (last == '！' || last == '!') {
            return PAUSE_EXCLAIM;
        }
        if (last == '？' || last == '?') {
            return PAUSE_QUERY;
        }
        if (last == '。' || last == '.') {
            return PAUSE_PERIOD;
        }
        if (last == '—' || last == '…') {
            return last == '—' ? PAUSE_DASH : PAUSE_ELLIPSIS;
        }
        return PAUSE_PERIOD;
    }

    /**
     * 计算顺序字幕时间轴（其余 4 语言用）：natural = 阅读时长 + 段末情绪停顿，
     * 整体缩放使总时长 = {@code span}，各段首尾相接。
     */
    private static double[][] schedule(List<String> segs, double start, double span) {
        int n = segs.size();
        double[] nat = new double[n];
        double total = 0;
        for (int i = 0; i < n; i++) {
            String s = segs.get(i);
            double read = CHAR_TIME * s.length();
            double pause = pauseFor(s);
            nat[i] = read + pause;
            total += nat[i];
        }
        double scale = total > 0 ? span / total : 1.0;
        double[][] res = new double[n][2];
        double t = start;
        for (int i = 0; i < n; i++) {
            double dur = nat[i] * scale;
            res[i][0] = t;
            res[i][1] = t + dur;
            t += dur;
        }
        return res;
    }

    /** 金色主标题（第一章/Chapter 1）——由 forestcg 结尾触发（表内时间相对标题起点）。 */
    public static SubtitleTable titleChapterTable() {
        SubtitleTable.Builder b = SubtitleTable.builder()
                .id("forestcg_title_ch")
                .type(CutsceneSubtitleClient.TYPE_TITLE_MAIN);
        b.language("zh_cn");
        b.add(0.0, 3.0, SubtitleText.literal("第一章"), null);
        b.language("zh_tw");
        b.add(0.0, 3.0, SubtitleText.literal("第一章"), null);
        b.language("lzh");
        b.add(0.0, 3.0, SubtitleText.literal("第一章"), null);
        b.language("en_us");
        b.add(0.0, 3.0, SubtitleText.literal("Chapter 1"), null);
        b.language("ja_jp");
        b.add(0.0, 3.0, SubtitleText.literal("第一章"), null);
        return b.build();
    }

    /** 白色副标题·章节名（-20% 字号）——由 forestcg 结尾触发。 */
    public static SubtitleTable titleNameTable() {
        SubtitleTable.Builder b = SubtitleTable.builder()
                .id("forestcg_title_name")
                .type(CutsceneSubtitleClient.TYPE_TITLE_NAME);
        b.language("zh_cn");
        b.add(0.0, 3.0, SubtitleText.literal("黑暗再次降临"), null);
        b.language("zh_tw");
        b.add(0.0, 3.0, SubtitleText.literal("黑暗再次降臨"), null);
        b.language("lzh");
        b.add(0.0, 3.0, SubtitleText.literal("黑暗復臨"), null);
        b.language("en_us");
        b.add(0.0, 3.0, SubtitleText.literal("Darkness falls again"), null);
        b.language("ja_jp");
        b.add(0.0, 3.0, SubtitleText.literal("再び暗闇が訪れる"), null);
        return b.build();
    }
}
