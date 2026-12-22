package sfmod.etbw2.narrative.cutscene;

import sfmod.cinematic_subtitles.subtitle.SubtitleTable;
import sfmod.cinematic_subtitles.subtitle.SubtitleText;
import sfmod.etbw2.narrative.client.CutsceneSubtitleClient;
import sfmod.etbw2.narrative.network.SubtitleTablePacket;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * forestcg（暗影森林初见）字幕表 + 厄星击杀台词表（五语言：zh_cn 主 / zh_tw / lzh / en_us / ja_jp）。
 *
 * <ul>
 *   <li>{@link #dialogueTable()}：五句玩家台词（白色台词层，「厄星」经行内 § 格式码
 *       渲染为亮紫粗体 {@code §d§l厄星§r}，台词层 charSpacing=0 且淡入无 dissolve，
 *       格式码由 vanilla drawString 原生解析）；</li>
 *   <li>{@link #lyricTable()}：主题曲《暗影笼罩》歌词（仅 zh_cn 轨，英文显式空轨），
 *       时间相对 CG 起点（主题曲 t=0 起播）；</li>
 *   <li>{@link #doomStarKillPacket()}：击杀厄星后三句台词（无运镜， gameplay 中字幕，
 *       服务端安全视图，可直接 {@code SubtitleTablePacket} 发送）。</li>
 * </ul>
 */
public final class CutsceneLinesForest {

    /** 行内格式：亮紫粗体开始（§d + §l）。 */
    public static final String HL_START = "§d§l";
    /** 行内格式：恢复正常（回到台词层基础色）。 */
    public static final String HL_END = "§r";

    private CutsceneLinesForest() {
    }

    /** 一句台词的五语言文本 + 时间。 */
    private record Line(double s, double e, String zh, String tw, String lzh, String en, String jp) {
    }

    // ---- 森林初见 · 五句玩家台词 ----
    private static final List<Line> DIALOGUE = List.of(
            new Line(3.5, 7.5,
                    "这里就是暗影的源头吗？",
                    "這裡就是暗影的源頭嗎？",
                    "此即暗影之源歟？",
                    "So this is the source of the shadows?",
                    "ここが暗影の源なのか……？"),
            new Line(9.0, 15.5,
                    "原来这个森林已经被暗影腐蚀成了这种鬼样子——",
                    "原來這座森林已經被暗影腐蝕成了這種鬼樣子——",
                    "然此林已為暗影所蝕，淪為鬼域矣——",
                    "So this forest has already been corroded by the shadows into something like this—",
                    "この森はもう暗影に蝕まれて、こんな化物の様相を呈していたとは——"),
            new Line(17.0, 22.5,
                    "我现在要想办法找到暗影之星召唤巨魔——",
                    "我現在要想辦法找到暗影之星召喚巨魔——",
                    "今當求暗影之星，以召巨魔——",
                    "Now I need to find the Shadow Star to summon the troll—",
                    "今から影の星を探し、巨魔を召喚せねば——"),
            new Line(24.5, 30.5,
                    "等等——听说这里好像有一种叫做" + HL_START + "厄星" + HL_END + "的生物。",
                    "等等——聽說這裡好像有一種叫做" + HL_START + "厄星" + HL_END + "的生物。",
                    "且慢——聞此地有獸，名曰" + HL_START + "厄星" + HL_END + "。",
                    "Wait—I heard there's a creature here called the " + HL_START + "Doom Star" + HL_END + ".",
                    "待て——この地に『" + HL_START + "厄星" + HL_END + "』と呼ばれる生物がいるという話だったな。"),
            new Line(32.0, 38.0,
                    HL_START + "厄星" + HL_END + "，打败它或许我就能得到暗影之星了。",
                    HL_START + "厄星" + HL_END + "，打敗它或許我就能得到暗影之星了。",
                    HL_START + "厄星" + HL_END + "，勝之或可得暗影之星。",
                    "The " + HL_START + "Doom Star" + HL_END + ". Defeating it might just earn me the Shadow Star.",
                    "『" + HL_START + "厄星" + HL_END + "』だ。倒せば影の星が手に入るかもしれない。"));

    // ---- 击杀厄星后 · 三句台词 ----
    private static final List<Line> DOOM_STAR_KILL = List.of(
            new Line(0.5, 5.5,
                    "暗影之星到手——不过唤醒渊影巨魔似乎并没有我想象中的那么轻松——",
                    "暗影之星到手——不過喚醒淵影巨魔似乎並沒有我想像中的那麼輕鬆——",
                    "暗影之星既獲——然喚淵影巨魔，殊非臆想之易——",
                    "The Shadow Star is mine—but waking the Abyssal Shadow Troll isn't as easy as I imagined—",
                    "影の星は手に入った——だが淵影の巨魔を呼び覚ますには、想像ほど容易ではないようだ——"),
            new Line(6.5, 10.5,
                    "它似乎没有任何能量唤醒渊影巨魔。",
                    "它似乎沒有任何能量喚醒淵影巨魔。",
                    "未覺其有喚巨魔之力。",
                    "It doesn't seem to hold any energy to wake the Abyssal Shadow Troll.",
                    "淵影の巨魔を覚ますエネルギーが、何も宿っていない。"),
            new Line(11.5, 16.5,
                    "算了，再探索一下这里，看看还有没有其他的指引...",
                    "算了，再探索一下這裡，看看還有沒有其他的指引...",
                    "罷，且窮此林，更覓他導……",
            "Forget it... let me explore a bit more, and see if there's any other guidance...",
            "よし……もう少しこの辺りを探索して、他の手がかりがあるか確かめてみよう……"));

    // ---- 暗影行者指引 · 初次空手右击触发（五语言）----
    // 纯文本指引对话：寻找厄星祭坛 / 虚空宝珠召唤 / 暗影之星掉落 /
    // 暗影能量激活 / 暗影之星唤醒 / 虚空升级核心 + plot2 指引。全程不涉及环境搜寻。
    private static final List<Line> GUIDANCE = List.of(
            new Line(0.5, 6.0,
                    "对了——这片暗影森林深处，藏着一座「厄星祭坛」。",
                    "對了——這片暗影森林深處，藏著一座「厄星祭壇」。",
                    "且慢——此暗影森林深處，藏有「厄星祭壇」一座。",
                    "Ah—deep within this Shadow Forest lies a \"Doom Star Altar.\"",
                    "そうだ——この暗影の森の奥深くに、『厄星の祭壇』が眠っている。"),
            new Line(6.5, 12.5,
                    "手持「虚空宝珠」，便能将那祭坛自虚空中召唤而出。",
                    "手持「虛空寶珠」，便能將那祭壇自虛空中召喚而出。",
                    "執「虛空寶珠」於手，可自虛空召其祭壇。",
                    "Hold the \"Void Orb,\" and you can summon that altar forth from the void.",
                    "『虚空の宝珠』を手にすれば、その祭壇を虚空から召喚できる。"),
            new Line(13.0, 19.0,
                    "击破祭坛，或许能夺得传说中的「暗影之星」。",
                    "擊破祭壇，或許能奪得傳說中的「暗影之星」。",
                    "破其祭壇，或可得傳說之「暗影之星」。",
                    "Break the altar, and you may claim the legendary \"Shadow Star.\"",
                    "祭壇を破れば、伝説の『シャドウスター』を手にできるかもしれぬ。"),
            new Line(19.5, 26.0,
                    "但祭坛并非随手可启——你须先注入足够的「暗影能量」将它激活，",
                    "但祭壇並非隨手可啟——你須先注入足夠的「暗影能量」將它激活，",
                    "然祭壇非徒手可啟——必先注以足夠「暗影能量」以活化之，",
                    "But the altar won't simply open—you must first pour in enough \"Shadow Energy\" to awaken it,",
                    "だが祭壇はそう簡単には開かぬ——まず十分な『暗影エネルギー』を注ぎ込み、活性化させねばならぬ。"),
            new Line(26.5, 32.5,
                    "待能量充盈，方能以「暗影之星」真正将它唤醒。",
                    "待能量充盈，方能以「暗影之星」真正將它喚醒。",
                    "俟其充盈，乃可以「暗影之星」真箇喚醒之。",
                    "and only when it's charged can you use the \"Shadow Star\" to truly rouse it.",
                    "エネルギーが満ちてこそ、『シャドウスター』を用いて真に目覚めさせることができる。"),
            new Line(33.0, 41.0,
                    "至于「虚空升级核心」……待你手握它再来寻我，我便为你开启那段早已写就的往事（plot2）。",
                    "至於「虛空升級核心」……待你手握它再來尋我，我便為你開啟那段早已寫就的往事（plot2）。",
                    "至若「虛空升級核心」……俟汝執之而來，吾當為汝啟那段宿構之往事（plot2）。",
                    "As for the \"Void Upgrade Core\"… bring it in hand and seek me again, and I will open for you that long-written memory (plot2).",
                    "『虚空アップグレードコア』については……それを手に再び訪ねてくれれば、我がその昔の記憶（plot2）を開こう。"));

    /**
     * 森林初见玩家台词表（类型 {@code etbw2_narrative_dialogue_player}，白色）。
     * 「厄星」/「Doom Star」为行内亮紫粗体（{@code §d§l...§r}）。
     */
    public static SubtitleTable dialogueTable() {
        SubtitleTable.Builder b = SubtitleTable.builder()
                .id("forestcg_dialogue")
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

    /**
     * 歌词表（类型 {@code etbw2_narrative_lyric}，左侧竖排，仅中文系语言轨）。
     * 时间相对 CG 起点（主题曲 t=0 起播，曲长 49.4s）。
     * 最后两句轻调经逐句覆盖切入 soft 样式。
     *
     * <p>英文（en_us）/ 日文（ja_jp）轨为<b>显式空轨</b>：英文版主题曲《暗影笼罩》不叠加歌词字幕；
     * 实际触发时 {@code ForestCutsceneClient} 还会按语言门控，仅中文系语言才触发本表。</p>
     */
    public static SubtitleTable lyricTable() {
        Map<String, List<sfmod.cinematic_subtitles.subtitle.SubtitleEntry>> tracks = new LinkedHashMap<>();
        List<sfmod.cinematic_subtitles.subtitle.SubtitleEntry> zh = List.of(
                entry(0.38, 7.73, "暗影笼罩 也挡不住我", null),
                entry(7.73, 12.26, "翻过群山 穿过怒海", null),
                entry(13.48, 19.98, "暗影笼罩 也困不住我", null),
                entry(19.98, 26.10, "我会赶到 把它斩开", null),
                entry(29.94, 36.20, "暗影笼罩 我偏要向前走", CutsceneSubtitleClient.TYPE_LYRIC_SOFT),
                entry(36.20, 43.38, "终结这场 黑色洪流", CutsceneSubtitleClient.TYPE_LYRIC_SOFT));
        tracks.put("zh_cn", zh);
        tracks.put("zh_tw", zh);   // 繁体同样沿用中文歌词
        tracks.put("lzh", zh);     // 文言同样沿用中文歌词
        tracks.put("en_us", List.of()); // 显式空轨 = 英文版不显示歌词
        tracks.put("ja_jp", List.of()); // 显式空轨 = 日文版不显示歌词（英文主题曲）
        return new SubtitleTable("forestcg_lyrics", CutsceneSubtitleClient.TYPE_LYRIC, tracks);
    }

    /**
     * 玩家台词字幕类型字面量（与 {@code CutsceneSubtitleClient.TYPE_DIALOGUE_PLAYER} 一致）。
     * 独立定义是为了让服务端构建字幕包时无需加载客户端类。
     */
    public static final String TYPE_DIALOGUE_PLAYER_LITERAL = "etbw2_narrative_dialogue_player";

    /**
     * 击杀厄星后台词的<b>服务端安全视图</b>：直接构建可发送的
     * {@link SubtitleTablePacket}（不触碰 cinematic_subtitles 的任何类，
     * 专用服务器 / 未装字幕后端的整合包均可加载本方法）。
     *
     * <p>由 {@code DoomStarKillHandler} 在厄星被玩家击杀时发送；客户端经既有
     * {@code SubtitleTablePacket} 通道渲染（无后端时自动降级 actionbar）。</p>
     */
    public static SubtitleTablePacket doomStarKillPacket() {
        Map<String, List<SubtitleTablePacket.Entry>> tracks = new LinkedHashMap<>();
        tracks.put("zh_cn", killEntries(0));
        tracks.put("zh_tw", killEntries(1));
        tracks.put("lzh", killEntries(2));
        tracks.put("en_us", killEntries(3));
        tracks.put("ja_jp", killEntries(4));
        return new SubtitleTablePacket("doomstar_kill_dialogue",
                TYPE_DIALOGUE_PLAYER_LITERAL, tracks, 0);
    }

    /** 取某一语言轨的击杀台词条目（0=zh_cn 1=zh_tw 2=lzh 3=en_us 4=ja_jp）。 */
    private static List<SubtitleTablePacket.Entry> killEntries(int lang) {
        List<SubtitleTablePacket.Entry> entries = new ArrayList<>(DOOM_STAR_KILL.size());
        for (Line ln : DOOM_STAR_KILL) {
            String text = switch (lang) {
                case 1 -> ln.tw();
                case 2 -> ln.lzh();
                case 3 -> ln.en();
                case 4 -> ln.jp();
                default -> ln.zh();
            };
            entries.add(new SubtitleTablePacket.Entry(ln.s(), ln.e(), text, null));
        }
        return entries;
    }

    /**
     * 暗影行者指引对话的<b>服务端安全视图</b>：复刻 {@link #doomStarKillPacket()} 模式，
     * 直接构建可发送的 {@link SubtitleTablePacket}。由首次空手右击暗影行者时发送，纯文本、
     * 不涉及任何环境搜寻；客户端经既有 {@code SubtitleTablePacket} 通道渲染（无后端降级 actionbar）。
     */
    public static SubtitleTablePacket guidancePacket() {
        Map<String, List<SubtitleTablePacket.Entry>> tracks = new LinkedHashMap<>();
        tracks.put("zh_cn", guidanceEntries(0));
        tracks.put("zh_tw", guidanceEntries(1));
        tracks.put("lzh", guidanceEntries(2));
        tracks.put("en_us", guidanceEntries(3));
        tracks.put("ja_jp", guidanceEntries(4));
        return new SubtitleTablePacket("shadow_walker_guidance",
                TYPE_DIALOGUE_PLAYER_LITERAL, tracks, 0);
    }

    /** 取某一语言轨的指引台词条目（0=zh_cn 1=zh_tw 2=lzh 3=en_us 4=ja_jp）。 */
    private static List<SubtitleTablePacket.Entry> guidanceEntries(int lang) {
        List<SubtitleTablePacket.Entry> entries = new ArrayList<>(GUIDANCE.size());
        for (Line ln : GUIDANCE) {
            String text = switch (lang) {
                case 1 -> ln.tw();
                case 2 -> ln.lzh();
                case 3 -> ln.en();
                case 4 -> ln.jp();
                default -> ln.zh();
            };
            entries.add(new SubtitleTablePacket.Entry(ln.s(), ln.e(), text, null));
        }
        return entries;
    }

    private static sfmod.cinematic_subtitles.subtitle.SubtitleEntry entry(
            double s, double e, String text, String override) {
        return new sfmod.cinematic_subtitles.subtitle.SubtitleEntry(
                s, e, SubtitleText.literal(text), override);
    }
}
