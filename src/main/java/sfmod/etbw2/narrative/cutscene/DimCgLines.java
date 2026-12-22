package sfmod.etbw2.narrative.cutscene;

import sfmod.cinematic_subtitles.subtitle.SubtitleTable;
import sfmod.cinematic_subtitles.subtitle.SubtitleText;
import sfmod.etbw2.narrative.client.CutsceneSubtitleClient;

/**
 * 维度首入 CG 的维度标题卡内嵌兜底表（资源缺失时使用）。
 *
 * <p>资源优先：{@code assets/etbw2_narrative/subtitles/cg_{cgId}/{lang}/dimcard/main.srt}；
 * 当前四条 CG 与 forestcg 均由内嵌表兜底（五语言维度名，无发光、颜色按维度单定）。</p>
 */
public final class DimCgLines {

    private DimCgLines() {
    }

    /** 维度标题卡表（五语言轨，时间轴 {@code 0 → DIM_CARD_END}）。 */
    public static SubtitleTable cardTable(DimCgSpecs.DimCard card) {
        SubtitleTable.Builder b = SubtitleTable.builder()
                .id("dim_card")
                .type(CutsceneSubtitleClient.TYPE_DIM_CARD);
        for (String[] entry : card.text()) {
            b.language(entry[0]);
            b.add(DimCgSpecs.DIM_CARD_START, DimCgSpecs.DIM_CARD_END,
                    SubtitleText.literal(entry[1]), null);
        }
        return b.build();
    }
}
