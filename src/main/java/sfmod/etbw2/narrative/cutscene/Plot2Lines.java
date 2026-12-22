package sfmod.etbw2.narrative.cutscene;

import sfmod.cinematic_subtitles.subtitle.SubtitleTable;
import sfmod.cinematic_subtitles.subtitle.SubtitleText;
import sfmod.etbw2.narrative.client.CutsceneSubtitleClient;

import java.util.List;

/**
 * plot2cg《古老的诅咒》对白字幕表（五语言：zh_cn 主 / zh_tw / lzh / en_us / ja_jp）。
 *
 * <p>文案取自剧情书《古老的诅咒》第二段全六节（分镜节点 [1]–[21]），五语言原文节拍化：
 * 每节拍对应分镜表的一个台词节点，[3]→[4]、[7]→[8]、[18]→[19] 为同一句台词的内切镜
 * （字幕连续播放、画面硬切，不让台词断句）。节点 [6]（黑屏转场）与 [9]（物品特写）为氛围/展示镜头，无台词。
 * <b>本段剧情无章节标题卡</b>，故不提供标题表。</p>
 *
 * <p>时间轴为<b>绝对时间</b>（见 {@link Plot2Timeline} 节点累计边界），各语言同构同时长，
 * 不随文本长度缩放——运镜按主轨时间硬切，字幕只是跟着画面走。全片 184 秒、17 段对白
 * （原 16 段，v1.6.0 起将结尾寒苦监牢彩蛋长句拆为 [21a]/[21b] 两波），相对旧 41 秒版本字幕出场
 * 频率大幅降低（平均每 ~11 秒一出）。</p>
 *
 * <p><b>v1.6.0 自动换行</b>：每条台词经 {@link SubtitleWrap#wrap(String)} 处理，在 30 字上限内
 * 于自然断点（句读 / 空格）处自动分段，避免长句超出屏宽（不再硬截断）。</p>
 */
public final class Plot2Lines {

    /** 语言键顺序（与 {@link #BEATS} 第一维一致）。 */
    private static final String[] LANG_KEYS = {"zh_cn", "zh_tw", "lzh", "en_us", "ja_jp"};

    /**
     * 十七节拍绝对时间 {@code [start, end]}（秒），与 {@link Plot2Timeline} 节点边界对齐：
     * <pre>
     * b1  [1]   0.00–13.14   对话过肩
     * b2  [2]   13.14–19.71   石棺 + 光之水晶
     * b3  [3]   19.71–27.74   巨龙盘旋
     * b4  [4]   27.74–37.96   俯冲诅咒潮（变异爆发）
     * b5  [5]   37.96–55.52   巨龙降落沉睡
     * b6  [7]   59.90–70.85   遗魂正面近景
     * b7  [8]   70.85–78.15   尸壳击杀演示
     * b8  [10]  81.80–93.48   发掘宝珠 + 合举
     * b9  [11]  93.48–100.78  项链嵌入 / 法老怒吼（苏醒）
     * b10 [12]  100.78–113.92 遗魂直立（苏醒）
     * b11 [16]  113.92–128.52 遗魂盘踞环绕（交锋）
     * b12 [17]  128.52–141.66 拉远渐暗（交锋）
     * b13 [18]  141.66–153.34 推近暗影裂隙（交锋）
     * b14 [19]  153.34–170.86 渐隐至黑（交锋）
     * b15 [20]  170.86–176.70 寒苦监牢穿廊（彩蛋）
     * b16 [21a] 176.70–180.35 寒苦监牢·上（彩蛋，分两波）
     * b17 [21b] 180.35–184.00 寒苦监牢·下（彩蛋，分两波）
     * </pre>
     * 节点 [6]（00:56–01:00，黑屏转场）与 [9]（01:18–01:22，物品特写）无台词，故跳过不计入节拍。
     */
    private static final double[][] BEAT_TIMES = {
            {0.00, 13.14},
            {13.14, 19.71},
            {19.71, 27.74},
            {27.74, 37.96},
            {37.96, 55.52},
            {59.90, 70.85},
            {70.85, 78.15},
            {81.80, 93.48},
            {93.48, 100.78},
            {100.78, 113.92},
            {113.92, 128.52},
            {128.52, 141.66},
            {141.66, 153.34},
            {153.34, 170.86},
            {170.86, 176.70},
            {176.70, 180.35},
            {180.35, 184.00},
    };

    /** 五语言 × 十七节拍对白（顺序与 {@link #BEAT_TIMES} 一致）。 */
    private static final String[][] BEATS = {
            // ===================== zh_cn =====================
            {
                    "五百年前，栖息在沙漠中的巨龙，并未真正消失……",
                    "……在你击败法老王、将光之水晶放入石棺的那一刻——",
                    "——法老的诅咒，便彻底侵蚀了整片沙漠，",
                    "……将那些巨龙，化作了如今的远古遗魂。",
                    "它们如今栖息于诅咒金字塔的地底深处，等待着被唤醒。",
                    "你必须击败尸壳，获取缠绕在他身上的……",
                    "……诅咒之线——",
                    "——并在沙漠金字塔的遗迹中发掘遗忘宝珠。以此二者，唤醒沉睡的远古遗魂。",
                    "当沙漠项链嵌入遗魂残躯的那一刻，塔底响起法老般的怒吼——",
                    "它头戴黄金头饰，亡灵之躯……在沙暴中，缓缓直立。",
                    "你终将与苏醒的远古遗魂，正面交锋。",
                    "击败它，平息法老遗留的古老诅咒——",
                    "——你将从它的遗骸中获得一条通往真相的线索，",
                    "……关于这片沙漠之下，究竟还封印着什么。",
                    "遗魂虽已沉寂，它苏醒时逸散的暗影能量却未随之消散……",
                    "……在那座寒苦监牢之下，同样的诅咒正在啃噬一具昔日传奇的骸骨。",
                    "沙漠的诅咒只是开端——真正的凛冬之刑，才刚刚封印完成。",
            },
            // ===================== zh_tw =====================
            {
                    "五百年前，棲息在沙漠中的巨龍，並未真正消失……",
                    "……在你擊敗法老王、將光之水晶放入棺椁的那一刻——",
                    "——法老的詛咒，便徹底侵蝕了整片沙漠，",
                    "……將那些巨龍，化作了如今的遠古遺魂。",
                    "它們如今蟄伏於詛咒金字塔的地底深處，等待著被喚醒。",
                    "你必須擊敗屍殼，取得纏繞在他身上的……",
                    "……詛咒之線——",
                    "——並在沙漠金字塔的遺跡中發掘遺忘寶珠。以此二者，喚醒沉睡的遠古遺魂。",
                    "當沙漠項鍊嵌入遺魂殘軀的那一刻，塔底響起法老般的怒吼——",
                    "它頭戴黃金頭飾，亡靈之軀……在沙暴中，緩緩直立。",
                    "你終將與蘇醒的遠古遺魂，正面交鋒。",
                    "擊敗它，平息法老遺留的古老詛咒——",
                    "——你將從它的遺骸中獲得一條通往真相的線索，",
                    "……關於這片沙漠之下，究竟還封印著什麼。",
                    "遺魂雖已沉寂，它蘇醒時逸散的暗影能量卻未隨之消散……",
                    "……在那座寒苦監牢之下，同樣的詛咒正在啃噬一具昔日傳奇的骸骨。",
                    "沙漠的詛咒只是開端——真正的凜冬之刑，才剛剛封印完成。",
            },
            // ===================== lzh =====================
            {
                    "五百載前，沙漠所棲巨龍，實未盡逝……",
                    "……汝敗法老，納光晶於棺椁的那一刻——",
                    "——法老之咒，便盡蝕全漠，",
                    "……群龍盡化為今之遠古遺魂。",
                    "今其蟄於詛咒金字塔之深底，待復甦。",
                    "汝須破屍殼，得其身所纏之……",
                    "……咒之線——",
                    "——並於沙漠金字塔之遺跡發掘遺忘寶珠。以此二物，喚沉睡之遺魂。",
                    "沙漠之鍊入遺魂殘軀時，塔底起法老之怒吼——",
                    "其頂黃金之飾，亡靈之軀……於沙暴之中，緩緩而立。",
                    "汝終當與甦醒之遠古遺魂，正面交鋒。",
                    "破之，以息法老所遺之古咒——",
                    "——汝將自其遺骸中，得一道通達真相之線索，",
                    "……關乎此沙之下，究竟尚封印何物。",
                    "遺魂雖已寂，其甦時逸散之暗影之力，未隨之消散……",
                    "……於彼苦寒之囚之下，同咒方噬一昔之傳奇骸骨。",
                    "沙之咒唯始端耳——真凜冬之刑，方始封竟。",
            },
            // ===================== en_us =====================
            {
                    "Five hundred years ago, the dragons dwelling in the desert did not truly vanish...",
                    "...the moment you felled the Pharaoh and laid the Light Crystal in the sarcophagus—",
                    "—the Pharaoh's curse wholly corrupted the entire desert,",
                    "...transforming those dragons into the Ancient Wraiths they are now.",
                    "They now slumber in the deepest depths of the Cursed Pyramid, awaiting awakening.",
                    "You must fell Husks to claim the Thread of Curse entwined about them...",
                    "...the Thread of Curse—",
                    "—and excavate the Forgotten Orb from the ruins of the desert pyramid. With these two, rouse the sleeping Ancient Wraith.",
                    "The moment the desert necklace sank into the wraith's broken husk, a pharaoh's roar echoed from the base of the tower—",
                    "Crowned in gilded regalia, its undead form… slowly rises amid the sandstorm.",
                    "You will at last face the awakened Ancient Wraith, eye to eye.",
                    "Defeat it, and lay the ancient curse left by the Pharaoh to rest—",
                    "—from its remains you will glean a thread leading to the truth,",
                    "...of what still lies sealed beneath this desert.",
                    "Though the wraith has fallen silent, the shadow-energy it loosed upon waking has not faded with it...",
                    "...beneath that freezing prison, the same curse now gnaws at the bones of a legendary warrior of old.",
                    "The desert's curse was only the beginning—the true punishment of eternal winter has only just been sealed.",
            },
            // ===================== ja_jp =====================
            {
                    "五百年前、砂漠に棲んでいた龍たちは、本当に消え去ったわけではない……",
                    "……汝が法老を倒し、光の水晶を石棺に納めたその瞬間——",
                    "——法老の呪いが砂漠全体を蝕み、",
                    "……その龍たちを、今の「遠古の遺魂」へと変えてしまったのだ。",
                    "彼らは今、呪われしピラミッドの深淵に眠り、目覚めの時を待っている。",
                    "汝は屍殻を倒し、その身に巻き付いた呪いの糸を取らねばならない……",
                    "……呪いの糸——",
                    "——そして砂漠のピラミッド遺跡から「忘却の宝珠」を掘り起こせ。この二つを用いて、眠れる遺魂を目覚めさせよ。",
                    "砂漠の首飾りが遺魂の残躯に沈み込んだその瞬間、塔の底から法老のような咆哮が響いた——",
                    "黄金の装飾を頂き、亡霊の躯よ……砂嵐の中、ゆっくりと立ち上がる。",
                    "汝は遂に、目覚めし遠古の遺魂と、正面から相対することになる。",
                    "これを討ち、法老が遺した古き呪いを鎮めよ——",
                    "——その遺骸から、真実へと通じる手がかりを一つ得るだろう、",
                    "……この砂漠の下に、いったい何が封印されているのかということについて。",
                    "遺魂はもはや静まり返ったが、それが目覚めた際に放った暗影の力は、ともに消え去ることはなかった……",
                    "……あの苦寒の牢獄の下で、同じ呪いがかつての伝説の骸骨を今まさに蝕んでいる。",
                    "砂漠の呪いはただの始まりに過ぎぬ——真の凜冬の刑罰が、今まさに封印され終えたのだ。",
            },
    };

    private Plot2Lines() {
    }

    /** 对白表（类型 {@code etbw2_narrative_dialogue}）：多语言分轨，十七节拍绝对时间排程，自动换行。 */
    public static SubtitleTable dialogueTable() {
        SubtitleTable.Builder b = SubtitleTable.builder()
                .id("plot2cg_dialogue")
                .type(CutsceneSubtitleClient.TYPE_DIALOGUE);
        for (int li = 0; li < LANG_KEYS.length; li++) {
            b.language(LANG_KEYS[li]);
            List<String> segs = List.of(BEATS[li]);
            if (segs.size() != BEAT_TIMES.length) {
                throw new IllegalStateException("Plot2Lines: 语言 " + LANG_KEYS[li]
                        + " 节拍数 " + segs.size() + " != 时间轴节拍数 " + BEAT_TIMES.length);
            }
            for (int k = 0; k < segs.size(); k++) {
                // v1.6.0：自动换行（自然断点，不硬截断），避免长句超出屏宽
                b.add(BEAT_TIMES[k][0], BEAT_TIMES[k][1],
                        SubtitleText.literal(SubtitleWrap.wrap(segs.get(k))), null);
            }
        }
        return b.build();
    }
}
