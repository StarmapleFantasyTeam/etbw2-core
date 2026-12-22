package sfmod.etbw2.narrative.cutscene;

import sfmod.cinematic_subtitles.subtitle.SubtitleTable;
import sfmod.cinematic_subtitles.subtitle.SubtitleText;
import sfmod.etbw2.narrative.client.CutsceneSubtitleClient;

/**
 * 悼亡者时间扭曲出场（{@code mourners_boss_spawn}，v3 #16）测试演示字幕表。
 *
 * <p>正式演出全程无对白、纯视觉，唯一文字元素是结尾的 <b>BOSS 名幕</b>（悼亡者 /
 * The Mourner），同框低机位仰视、停留 3 秒。测试模式额外在右下角由覆盖层渲染
 * 「长按空格结束运镜测试」提示（不走本表）。</p>
 */
public final class MournersLines {

    /** BOSS 名幕（白色辉光，TYPE_TITLE_NAME），名幕段触发、停留 3 秒。 */
    public static SubtitleTable bossNameTable() {
        SubtitleTable.Builder b = SubtitleTable.builder()
                .id("mourners_boss_name")
                .type(CutsceneSubtitleClient.TYPE_TITLE_NAME);
        b.language("zh_cn");
        b.add(0.0, MournersTimeline.NAME_CARD_HOLD, SubtitleText.literal("悼亡者"), null);
        b.language("zh_tw");
        b.add(0.0, MournersTimeline.NAME_CARD_HOLD, SubtitleText.literal("悼亡者"), null);
        b.language("lzh");
        b.add(0.0, MournersTimeline.NAME_CARD_HOLD, SubtitleText.literal("悼亡者"), null);
        b.language("en_us");
        b.add(0.0, MournersTimeline.NAME_CARD_HOLD, SubtitleText.literal("The Mourner"), null);
        b.language("ja_jp");
        b.add(0.0, MournersTimeline.NAME_CARD_HOLD, SubtitleText.literal("哀悼者"), null);
        return b.build();
    }

    /**
     * 阶段①时间加速提示轨（2026-12-18 用户规格 §8.12.2）：「时间正在被扭曲，暗影能量正在爆发」。
     * 由客户端在时间扭曲阶段开始时触发一次，显示 {@link MournersTimeline#TIME_RUSH_HINT_SECONDS} 秒。
     * 用旁白样式（TYPE_NARRATOR），与纯视觉演出、结尾名幕区分。
     */
    public static SubtitleTable timeRushTable() {
        double dur = MournersTimeline.TIME_RUSH_HINT_SECONDS;
        String[] langs = {"zh_cn", "zh_tw", "lzh", "en_us", "ja_jp"};
        String[] texts = {
                "时间正在被扭曲，暗影能量正在爆发",
                "時間正在被扭曲，暗影能量正在爆發",
                "時正在被扭，暗影之能方興",
                "Time is being distorted — dark energy erupts",
                "時が歪み、闇のエネルギーが噴出する"
        };
        SubtitleTable.Builder b = SubtitleTable.builder()
                .id("mourners_time_rush")
                .type(CutsceneSubtitleClient.TYPE_NARRATOR);
        for (int i = 0; i < langs.length; i++) {
            b.language(langs[i]);
            b.add(0.0, dur, SubtitleText.literal(texts[i]), null);
        }
        return b.build();
    }

    private MournersLines() {
    }
}
