package sfmod.etbw2.narrative.cutscene;

import sfmod.cinematic_subtitles.subtitle.SubtitleTable;
import sfmod.cinematic_subtitles.subtitle.SubtitleText;
import sfmod.etbw2.narrative.client.CutsceneSubtitleClient;

/**
 * plot4cg / plot5cg / plot6cg 共享字幕表（占位）。
 *
 * <p><b>预留占位</b>：对白区整段显示「当前CG尚未完成，敬请期待」提示（五语言轨）；
 * 章节标题卡采用正式命名（来源：整合包剧情脚本）：
 * 第四章「污秽之源 / Source of Filth」、第五章「虚空回响 / Echoes of the Void」、
 * 第六章「血色蔓延 / Spread of Blood」。正式对白脚本就绪后替换本类即可。</p>
 */
public final class PlotStubLines {

    /** 提示字幕五语言轨（与整合包书本五语言约定一致：zh_cn / zh_tw / lzh / en_us / ja_jp）。 */
    private static final String[][] NOTICE = {
            {"zh_cn", "当前剧情CG尚未完成，敬请期待。"},
            {"zh_tw", "當前劇情CG尚未完成，敬請期待。"},
            {"lzh",   "斯CG未竣，靜候後續。"},
            {"en_us", "This cutscene is not yet finished — stay tuned."},
            {"ja_jp", "このCGはまだ制作中です。ご期待ください。"}
    };

    /** 章节序号（中文 / 英文），下标 0~2 对应 plot4 / plot5 / plot6。 */
    private static final String[] CHAPTER_ZH = {"第四章", "第五章", "第六章"};
    private static final String[] CHAPTER_EN = {"Chapter 4", "Chapter 5", "Chapter 6"};

    /** 章节名（中文 / 英文），取自整合包剧情脚本的正式命名。 */
    private static final String[][] NAME_ZH = {
            {"污秽之源", "Source of Filth"},
            {"虚空回响", "Echoes of the Void"},
            {"血色蔓延", "Spread of Blood"}
    };

    private PlotStubLines() {
    }

    /**
     * 提示字幕表（类型 {@code etbw2_narrative_dialogue}）：五语言分轨，
     * 整段铺满 {@link PlotStubTimeline#DIALOGUE_SPAN}。
     */
    public static SubtitleTable dialogueTable() {
        SubtitleTable.Builder b = SubtitleTable.builder()
                .id("plot_stub_dialogue")
                .type(CutsceneSubtitleClient.TYPE_DIALOGUE);
        final double start = PlotStubTimeline.DIALOGUE_START;
        final double end = start + PlotStubTimeline.DIALOGUE_SPAN;
        for (String[] entry : NOTICE) {
            b.language(entry[0]);
            b.add(start, end, SubtitleText.literal(entry[1]), null);
        }
        return b.build();
    }

    private static int slotIndex(int slot) {
        return Math.max(4, Math.min(6, slot)) - 4;
    }
}
