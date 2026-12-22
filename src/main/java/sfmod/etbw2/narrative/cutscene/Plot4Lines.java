package sfmod.etbw2.narrative.cutscene;

import sfmod.cinematic_subtitles.subtitle.SubtitleTable;
import sfmod.cinematic_subtitles.subtitle.SubtitleText;
import sfmod.etbw2.narrative.client.CutsceneSubtitleClient;

/**
 * plot4cg（《污秽之源》· 先驱者濒死过场）对白字幕表（2.3.4 分镜重构版）。
 *
 * <p><b>双轨并行</b>：系统行（{@link CutsceneSubtitleClient#TYPE_SYSTEM_BROKEN}
 * 青色 glitch 弹窗，2.3.4 起置于<b>上部系统弹窗位</b>、去掉 [SYS] 前缀、去重复句首标识）
 * 与口述台词（表级默认 {@link CutsceneSubtitleClient#TYPE_DIALOGUE_PLOT4} 蓝灰底部）
 * 位置不同、<b>同屏并行</b>；半清醒断语（原 WEAK）2.3.4 起并入蓝灰口述。</p>
 *
 * <p><b>幕布绑定</b>：系统行只绑定先驱者第一人称幕布（{@code harbinger_fp}）——
 * 其他分镜（污秽之地实景机位等）不渲染系统弹窗，切回 FP 段时字幕无缝接上
 * （{@code SubtitleAPI.bindTypeToScreen}）。因此系统行时间必须完全落在 FP 分镜窗口内。</p>
 *
 * <p>开场 0.0s 红字 FATAL 直切（击杀瞬间）；口述句 5s/句；总长 75s（FP1 0–24.5 /
 * SCENE 24.5–40.5 / FP2 40.5–69 / 渐黑 69 / 章节名 71 / 真击杀 73 / 收尾 74.5）。</p>
 *
 * <p>本文件由 {@code /workspace/build_plot4.py} 统一生成，与 5 语言 .sfst / .srt 资源
 * 的文本与时间轴<b>完全一致</b>，请勿手工编辑；改动请改构建器后重跑。</p>
 */
public final class Plot4Lines {

    /** 逐句轨标记（null = 表级默认 TYPE_DIALOGUE_PLOT4 蓝灰口述）。 */
    private static final String SYSTEM = CutsceneSubtitleClient.TYPE_SYSTEM_BROKEN;
    private static final String DIALOGUE = null;

    private static final String[] LANG_KEYS = {"zh_cn", "zh_tw", "en_us", "ja_jp", "lzh"};

    /** 合并行时间轴（按 start 排序；系统行与口述可并行重叠）。 */
    private static final double[][] TIMES = {
            {0.0, 3.0}, {3.0, 8.0}, {8.0, 13.0}, {15.0, 20.0},
            {20.0, 25.0}, {25.0, 30.0}, {30.0, 35.0}, {35.0, 40.0},
            {40.5, 43.5}, {41.0, 46.0}, {46.0, 51.0}, {51.0, 56.0},
            {59.0, 64.0}, {62.6, 65.6}, {64.0, 69.0},
    };

    private static final String[][] LINES_ZH_CN = {
            {SYSTEM, "{mc:c}FATAL 致命信号！"},
            {DIALOGUE, "……我……还……没……%x……结……束……"},
            {DIALOGUE, "不……对……我……记……得……▓▒……主……人……"},
            {DIALOGUE, "……听……着……寻光……勇士……"},
            {DIALOGUE, "我……的……主……人……还……%……在……"},
            {DIALOGUE, "暗紫的……{#924EC7}污秽群系{-end}……还在……蔓延……"},
            {DIALOGUE, "去……找……{#924EC7}招魂坛{-end}……"},
            {DIALOGUE, "用……{#924EC7}悲伤人偶{-end}……唤……醒……他……"},
            {SYSTEM, "{#ecc720}[GEO] §kX§r0x… 坐标…丢失…… / 招…魂……坛……"},
            {DIALOGUE, "但……他……已经……不是……主人……了……"},
            {DIALOGUE, "是{#924EC7}「悼亡者」{-end}……力量……深不可测……小……心……"},
            {DIALOGUE, "他……{#924EC7}暗影能量{-end}……溢出……{#924EC7}时间{-end}……会……被……{#924EC7}扭曲{-end}……"},
            {DIALOGUE, "击败他……你……会……得到……新的……线索……"},
            {SYSTEM, "[CORE] …POWER…OFF"},
            {DIALOGUE, "祝……你……好……运……"},
    };

    private static final String[][] LINES_ZH_TW = {
            {SYSTEM, "{mc:c}FATAL 致命訊號！"},
            {DIALOGUE, "……我……還……沒……%x……結……束……"},
            {DIALOGUE, "不……對……我……記……得……▓▒……主……人……"},
            {DIALOGUE, "……聽……著……尋光……勇士……"},
            {DIALOGUE, "我……的……主……人……還……%……在……"},
            {DIALOGUE, "暗紫的……{#924EC7}污穢群系{-end}……還在……蔓延……"},
            {DIALOGUE, "去……找……{#924EC7}招魂壇{-end}……"},
            {DIALOGUE, "用……{#924EC7}悲傷人偶{-end}……喚……醒……他……"},
            {SYSTEM, "{#ecc720}[GEO] §kX§r0x… 座標…丟失…… / 招…魂……壇……"},
            {DIALOGUE, "但……他……已經……不是……主人……了……"},
            {DIALOGUE, "是{#924EC7}「悼亡者」{-end}……力量……深不可測……小……心……"},
            {DIALOGUE, "他……{#924EC7}暗影能量{-end}……溢出……{#924EC7}時間{-end}……會……被……{#924EC7}扭曲{-end}……"},
            {DIALOGUE, "擊敗他……你……會……得到……新的……線索……"},
            {SYSTEM, "[CORE] …POWER…OFF"},
            {DIALOGUE, "祝……你……好……運……"},
    };

    private static final String[][] LINES_EN_US = {
            {SYSTEM, "{mc:c}FATAL — LETHAL SIGNAL!"},
            {DIALOGUE, "…I…am…not…%x…fin…ished…"},
            {DIALOGUE, "no…wait…I…re…mem…ber…▓▒…mas…ter…"},
            {DIALOGUE, "…lis…ten… light-seeking…warrior…"},
            {DIALOGUE, "my…mas…ter…is…still…%…here…"},
            {DIALOGUE, "The dark purple {#924EC7}blight{-end}… still… spreads…"},
            {DIALOGUE, "Find… the {#924EC7}Altar of Summoning{-end}…"},
            {DIALOGUE, "Use… the {#924EC7}Doll of Sorrow{-end}… to a…wake… him…"},
            {SYSTEM, "{#ecc720}[GEO] §kX§r0x… coordinates…lost… / Altar…of…Sum…mo…ning…"},
            {DIALOGUE, "But… he… is… no longer… my… mas…ter…"},
            {DIALOGUE, "He is the {#924EC7}Mourner{-end} now… power unfathomable… be…ware…"},
            {DIALOGUE, "His… {#924EC7}Shadow Energy{-end}… spills… {#924EC7}Time{-end}… will… be… {#924EC7}distorted{-end}…"},
            {DIALOGUE, "Defeat him… and new truths… may… be revealed…"},
            {SYSTEM, "[CORE] …POWER…OFF"},
            {DIALOGUE, "Good… luck…"},
    };

    private static final String[][] LINES_JA_JP = {
            {SYSTEM, "{mc:c}FATAL 致命的信号！"},
            {DIALOGUE, "……ま……だ……%x……終……わ……っ……て……な……い……"},
            {DIALOGUE, "い……や……覚……え……て……い……る……▓▒……主……人……"},
            {DIALOGUE, "……聞……こ……え……る……か…光…求…め…る…勇…者……"},
            {DIALOGUE, "私……の……主……人……は……ま……だ……%…………"},
            {DIALOGUE, "暗紫の……{#924EC7}穢れの群系{-end}……まだ……広……が……る……"},
            {DIALOGUE, "{#924EC7}召魂の祭壇{-end}……を……探……せ……"},
            {DIALOGUE, "{#924EC7}悲しみの人形{-end}……で……彼……を……呼…び…覚…ま…せ……"},
            {SYSTEM, "{#ecc720}[GEO] §kX§r0x… 座標…消失…… / 召…魂…の…祭…壇……"},
            {DIALOGUE, "だ……が……彼……は……も……う……主……人……で……は……な……い……"},
            {DIALOGUE, "{#924EC7}「悼う者」{-end}……力……計……り……知……れ……ず……注……意……"},
            {DIALOGUE, "彼……{#924EC7}影の力{-end}……溢……れ……{#924EC7}時{-end}……は……{#924EC7}歪{-end}……む……"},
            {DIALOGUE, "彼……を……倒……せ……ば……新……た……な……手……が……か……り……"},
            {SYSTEM, "[CORE] …POWER…OFF"},
            {DIALOGUE, "幸……運……を……祈……る……"},
    };

    private static final String[][] LINES_LZH = {
            {SYSTEM, "{mc:c}FATAL 死訊至矣！"},
            {DIALOGUE, "……吾……事……未……%x……終……也……"},
            {DIALOGUE, "非……也……吾……猶……記……▓▒……其……主……"},
            {DIALOGUE, "……聽……吾……言……尋光之勇者……"},
            {DIALOGUE, "吾……主……猶……%……在……世……"},
            {DIALOGUE, "暗紫之……{#924EC7}穢土{-end}……延……蔓……未……止……"},
            {DIALOGUE, "往……尋……{#924EC7}召魂之壇{-end}……"},
            {DIALOGUE, "以……{#924EC7}悲傷人偶{-end}……喚……醒……其……主……"},
            {SYSTEM, "{#ecc720}[GEO] §kX§r0x… 方位…失…… / 召…魂…之…壇……"},
            {DIALOGUE, "然……其……已……非……吾……主……矣……"},
            {DIALOGUE, "是為{#924EC7}「悼亡者」{-end}……其力……深不可測……慎……之……"},
            {DIALOGUE, "其……{#924EC7}影之力{-end}……溢……{#924EC7}時{-end}……將……{#924EC7}歪{-end}……"},
            {DIALOGUE, "誅之……則……得……新……之……線……索……"},
            {SYSTEM, "[CORE] …POWER…OFF"},
            {DIALOGUE, "願……君……好……運……"},
    };

    private static final String[][][] ALL_LINES = {
            LINES_ZH_CN, LINES_ZH_TW, LINES_EN_US, LINES_JA_JP, LINES_LZH
    };

    private Plot4Lines() {
    }

    /** 对白表（默认台词轨；系统行 / 口述经逐句覆盖分流，可并行显示）。 */
    public static SubtitleTable dialogueTable() {
        SubtitleTable.Builder b = SubtitleTable.builder()
                .id("plot4cg_dialogue")
                .type(CutsceneSubtitleClient.TYPE_DIALOGUE_PLOT4);
        for (int li = 0; li < LANG_KEYS.length; li++) {
            b.language(LANG_KEYS[li]);
            String[][] lines = ALL_LINES[li];
            for (int i = 0; i < lines.length; i++) {
                double s = TIMES[i][0];
                double e = TIMES[i][1];
                b.add(s, e, SubtitleText.literal(lines[i][1]), lines[i][0]);
            }
        }
        return b.build();
    }
}
