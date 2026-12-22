package sfmod.etbw2.narrative.cutscene;

import sfmod.cinematic_subtitles.subtitle.SubtitleTable;
import sfmod.cinematic_subtitles.subtitle.SubtitleText;
import sfmod.etbw2.narrative.client.CutsceneSubtitleClient;

import java.util.List;

/**
 * doomstarcg（厄星击杀过场 · 玩家叙事）字幕表（五语言：zh_cn 主 / zh_tw / lzh / en_us / ja_jp）。
 *
 * <p>厄星被玩家击杀后播放：以玩家为叙事角色，三句台词为白色台词层
 * （{@code etbw2_narrative_dialogue_player}），<b>无名称前缀</b>——
 * 文案与厄星击杀台词一致（{@code CutsceneLinesForest} 的击杀三句）。</p>
 */
public final class DoomStarLines {

    private DoomStarLines() {
    }

    /** 一句台词的五语言文本 + 时间。 */
    private record Line(double s, double e, String zh, String tw, String lzh, String en, String jp) {
    }

    // ---- 击杀后 · 玩家叙事三句 ----
    private static final List<Line> DIALOGUE = List.of(
            new Line(0.5, 7.5,
                    "暗影之星到手——不过唤醒渊影巨魔似乎并没有我想象中的那么轻松——",
                    "暗影之星到手——不過喚醒淵影巨魔似乎並沒有我想像中的那麼輕鬆——",
                    "暗影之星既獲——然喚淵影巨魔，殊非臆想之易——",
                    "The Shadow Star is mine—but waking the Abyssal Shadow Troll isn't as easy as I imagined—",
                    "影の星は手に入った——だが淵影の巨魔を呼び覚ますには、想像ほど容易ではないようだ——"),
            new Line(8.5, 13.5,
                    "它似乎没有任何能量唤醒渊影巨魔。",
                    "它似乎沒有任何能量喚醒淵影巨魔。",
                    "未覺其有喚巨魔之力。",
                    "It doesn't seem to hold any energy to wake the Abyssal Shadow Troll.",
                    "淵影の巨魔を覚ますエネルギーが、何も宿っていない。"),
            new Line(16.5, 22.5,
                    "算了，再探索一下这里，看看还有没有其他的指引...",
                    "算了，再探索一下這裡，看看還有沒有其他的指引...",
                    "罷，且窮此林，更覓他導……",
                    "Forget it... let me explore a bit more, and see if there's any other guidance...",
                    "よし……もう少しこの辺りを探索して、他の手がかりがあるか確かめてみよう……"));

    /**
     * 厄星击杀过场玩家叙事表（类型 {@code etbw2_narrative_dialogue_player}，白色，无前缀）。
     * 时间与 {@link DoomStarTimeline} 对齐。
     */
    public static SubtitleTable dialogueTable() {
        SubtitleTable.Builder b = SubtitleTable.builder()
                .id("doomstarcg_dialogue")
                .type(CutsceneSubtitleClient.TYPE_DIALOGUE_PLAYER);
        b.language("zh_cn");
        for (Line ln : DIALOGUE) {
            b.add(ln.s(), ln.e(), SubtitleText.literal(ln.zh()), null);
        }
        b.language("zh_tw");
        for (Line ln : DIALOGUE) {
            b.add(ln.s(), ln.e(), SubtitleText.literal(ln.tw()), null);
        }
        b.language("lzh");
        for (Line ln : DIALOGUE) {
            b.add(ln.s(), ln.e(), SubtitleText.literal(ln.lzh()), null);
        }
        b.language("en_us");
        for (Line ln : DIALOGUE) {
            b.add(ln.s(), ln.e(), SubtitleText.literal(ln.en()), null);
        }
        b.language("ja_jp");
        for (Line ln : DIALOGUE) {
            b.add(ln.s(), ln.e(), SubtitleText.literal(ln.jp()), null);
        }
        return b.build();
    }
}
