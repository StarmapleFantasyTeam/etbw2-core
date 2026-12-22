package sfmod.etbw2.narrative.cutscene;

import sfmod.cinematic_subtitles.subtitle.SubtitleTable;
import sfmod.cinematic_subtitles.subtitle.SubtitleText;
import sfmod.etbw2.narrative.client.CutsceneSubtitleClient;

/**
 * prologuecg（序章 · 最后一缕阳光）标题字幕表（代码内嵌兜底表）。
 *
 * <p>prologuecg 纯运镜无台词，唯一的文字演出是结尾序章标题卡：
 * 金色主标题「序章 / Prologue」+ 白色章节名「最后一缕阳光 / The Latest Sunlight」。</p>
 *
 * <p><b>资源优先</b>：若后续补充 {@code assets/etbw2_narrative/subtitles/cg_prologue/{lang}/title_chapter|title_name/main.sfst}
 * 则以资源为准；资源缺失时（当前状态）由 {@link SrtSubtitleLoader} 的 fallback 机制使用本表。
 * 与 forestcg 章节卡同构：金色主标题（title_chapter 样式）+ 白色副标题（title_name 样式）。</p>
 */
public final class PrologueLines {

    /** 金色主标题显示时长（秒）：28.4 → 30.6。 */
    private static final double TITLE_CH_DURATION = 2.2;
    /** 白色章节名显示时长（秒）：29.0 → 30.6。 */
    private static final double TITLE_NM_DURATION = 1.6;

    private PrologueLines() {
    }

    /** 金色主标题·序章（prologuecg 结尾触发）。 */
    public static SubtitleTable titleChapterTable() {
        SubtitleTable.Builder b = SubtitleTable.builder()
                .id("prologuecg_title_ch")
                .type(CutsceneSubtitleClient.TYPE_TITLE_MAIN);
        b.language("zh_cn");
        b.add(0.0, TITLE_CH_DURATION, SubtitleText.literal("序章"), null);
        b.language("zh_tw");
        b.add(0.0, TITLE_CH_DURATION, SubtitleText.literal("序章"), null);
        b.language("lzh");
        b.add(0.0, TITLE_CH_DURATION, SubtitleText.literal("序章"), null);
        b.language("en_us");
        b.add(0.0, TITLE_CH_DURATION, SubtitleText.literal("Prologue"), null);
        b.language("ja_jp");
        b.add(0.0, TITLE_CH_DURATION, SubtitleText.literal("序章"), null);
        return b.build();
    }

    /** 白色副标题·章节名（-20% 字号）——由 prologuecg 结尾触发。 */
    public static SubtitleTable titleNameTable() {
        SubtitleTable.Builder b = SubtitleTable.builder()
                .id("prologuecg_title_name")
                .type(CutsceneSubtitleClient.TYPE_TITLE_NAME);
        b.language("zh_cn");
        b.add(0.0, TITLE_NM_DURATION, SubtitleText.literal("最后一缕阳光"), null);
        b.language("zh_tw");
        b.add(0.0, TITLE_NM_DURATION, SubtitleText.literal("最後一縷陽光"), null);
        b.language("lzh");
        b.add(0.0, TITLE_NM_DURATION, SubtitleText.literal("殘暉一縷"), null);
        b.language("en_us");
        b.add(0.0, TITLE_NM_DURATION, SubtitleText.literal("The Latest Sunlight"), null);
        b.language("ja_jp");
        b.add(0.0, TITLE_NM_DURATION, SubtitleText.literal("最後の陽光"), null);
        return b.build();
    }
}
