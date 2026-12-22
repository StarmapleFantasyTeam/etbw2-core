package sfmod.etbw2.narrative.client;

import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.cinematic_subtitles.subtitle.SubtitleEntry;
import sfmod.cinematic_subtitles.subtitle.SubtitleTable;
import sfmod.cinematic_subtitles.subtitle.SubtitleText;
import sfmod.etbw2.narrative.network.SubtitleTablePacket;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 剧情配音调度器（<b>2.7.3 预留骨架，当前不发声</b>）。
 *
 * <p>2.7.1/2.7.2 曾以 MC「复述」同款系统 TTS 朗读台词；<b>2.7.3 起 TTS 后端已整体移除</b>
 * （{@code VoiceNarrator} / {@code VoiceStatusNotice} 删除），改为预留骨架：保留时间轴排队、
 * 暂停/恢复、清场、熔断等触发链路，但 {@link #playAudioCue(double, String)} 当前为空占位，
 * 不产生任何声音。等真正配音素材（音频文件）确定后，只需在该占位点按台词触发点播放对应音频，
 * 不必再引入任何 TTS / 辅助功能依赖。</p>
 *
 * <p><b>覆盖范围（硬性白名单）</b>：仅 plot1-4（字幕表 id 前缀 {@code cg_plot1_}~{@code cg_plot4_}）
 * 的<b>纯角色讲述层</b>——{@link CutsceneSubtitleClient#TYPE_DIALOGUE}（plot1/2/3）与
 * {@link CutsceneSubtitleClient#TYPE_DIALOGUE_PLOT4}（plot4）。<b>玩家对话段</b>
 * （{@link CutsceneSubtitleClient#TYPE_DIALOGUE_PLAYER}）明确排除，另议；其他章节（forest/hyde/
 * doomstar/redknight/prologue/mourners、plot5/6）与旁白/歌词/标题/BOSS/系统故障层一律不排队。</p>
 *
 * <p><b>触发模型</b>：字幕表以绝对时间轴一次性下发，表到达即 t=0；调度器在该时刻把白名单内台词
 * 按 start 排序入队，每 client tick 用经过秒数（扣除暂停）驱动，越过某句 start 即触发一次
 * {@link #playAudioCue(double, String)}。</p>
 *
 * <p><b>保底</b>：调度器内部任何异常都熔断停用（{@link #disabled}），且各集成点另有 try-catch，
 * 配音问题绝不冒泡到 CG 字幕 / 演出主流程。配置默认关闭，关闭时零开销。</p>
 */
public final class VoiceScheduler {

    private static final Logger LOGGER = LoggerFactory.getLogger("etbw2_narrative");
    private static final Minecraft MC = Minecraft.getInstance();

    /** § 颜色/格式码 + cinematic_subtitles 行内样式标记 {@code {...}}。 */
    private static final Pattern COLOR_CODE = Pattern.compile("§.");
    private static final Pattern INLINE_STYLE = Pattern.compile("\\{[^}]*\\}");

    /** 预留范围：仅 plot1-4 的字幕表前缀。 */
    private static final String[] SCOPE_PREFIXES = {
            "cg_plot1_", "cg_plot2_", "cg_plot3_", "cg_plot4_"
    };

    /** 统一后的单句台词（屏蔽两种字幕表类型的差异）。 */
    private static final class Cue {
        final double start;
        final String text;
        final String type;

        Cue(double start, String text, String type) {
            this.start = start;
            this.text = text;
            this.type = type;
        }
    }

    /** 单句排队项。 */
    private static final class Line {
        final double start;
        final String text;

        Line(double start, String text) {
            this.start = start;
            this.text = text;
        }
    }

    /** 当前队列（按 start 升序）。 */
    private static final List<Line> QUEUE = new ArrayList<>();
    private static int cursor;

    /** 计时锚点（纳秒）。 */
    private static long anchorNanos;
    /** 累计暂停时长（纳秒）。 */
    private static long pausedAccumNanos;
    /** 当前暂停起点（0 = 未暂停）。 */
    private static long pauseStartNanos;
    private static boolean paused;

    /** 当前表 id（日志/调试）。 */
    private static String currentTableId = "";

    /** 过期台词补触发窗口（秒）：切场景/卡顿后 start 已过去太久的句子不再触发。 */
    private static final double STALE_WINDOW_SEC = 6.0;

    /** 熔断标志：任何内部异常都停用本模块，绝不让配音问题冒泡到 CG 主流程。 */
    private static boolean disabled;

    private VoiceScheduler() {
    }

    /**
     * 范围判定：仅 plot1-4 前缀 + 纯角色讲述层。玩家对话层与其他类型一律 false。
     */
    private static boolean inScope(String tableId, String type) {
        if (tableId == null || type == null) {
            return false;
        }
        boolean plot = false;
        for (String prefix : SCOPE_PREFIXES) {
            if (tableId.startsWith(prefix)) {
                plot = true;
                break;
            }
        }
        if (!plot) {
            return false;
        }
        // 只留角色讲述层；玩家对话段（TYPE_DIALOGUE_PLAYER）明确排除，另议。
        return CutsceneSubtitleClient.TYPE_DIALOGUE.equals(type)
                || CutsceneSubtitleClient.TYPE_DIALOGUE_PLOT4.equals(type);
    }

    /**
     * 网络字幕表到达（命令包 / forest 的两个 packet 路径）。
     * 由 {@link CutsceneSubtitleClient#handleTable} 驱动。
     */
    public static void onTable(SubtitleTablePacket packet) {
        if (disabled || packet == null || !VoiceConfig.enabled()) {
            return;
        }
        try {
            List<SubtitleTablePacket.Entry> track = pickTrack(packet.tracks());
            if (track == null || track.isEmpty()) {
                return;
            }
            List<Cue> cues = new ArrayList<>();
            for (SubtitleTablePacket.Entry e : track) {
                String type = e.typeOverride() != null ? e.typeOverride() : packet.defaultType();
                cues.add(new Cue(e.start(), e.text(), type));
            }
            enqueue(packet.tableId(), cues);
        } catch (Throwable t) {
            trip("onTable(packet)", t);
        }
    }

    /**
     * SRT 字幕表到达（plot1-4 的真实播放路径）。由 {@link SrtSubtitleLoader#fire} 预留挂接。
     *
     * @param table 已按当前语言加载好的字幕表
     */
    public static void onTable(SubtitleTable table) {
        onTable(table, table != null ? table.getTableId() : null);
    }

    /**
     * SRT 字幕表到达（带显式 tableId，避免内置 fallback 表 id 不统一导致范围判定失效）。
     * tableId 约定为 {@code cgId + "_" + style}，如 {@code cg_plot4_dialogue}。
     */
    public static void onTable(SubtitleTable table, String tableId) {
        if (disabled || table == null || !VoiceConfig.enabled()) {
            return;
        }
        try {
            List<SubtitleEntry> entries = table.primaryEntries();
            if (entries == null || entries.isEmpty()) {
                return;
            }
            List<Cue> cues = new ArrayList<>();
            for (SubtitleEntry e : entries) {
                String type = e.getTypeOverride() != null ? e.getTypeOverride() : table.getDefaultType();
                SubtitleText text = e.getText();
                String raw = text != null ? text.raw() : null;
                cues.add(new Cue(e.getStart(), raw, type));
            }
            enqueue(tableId != null ? tableId : table.getTableId(), cues);
        } catch (Throwable t) {
            trip("onTable(SRT)", t);
        }
    }

    /** 把统一台词列表按白名单过滤后入队；不在范围则不动现有队列。 */
    private static void enqueue(String tableId, List<Cue> cues) {
        String id = tableId == null ? "" : tableId;
        List<Line> staged = new ArrayList<>();
        for (Cue c : cues) {
            if (!inScope(id, c.type)) {
                continue;
            }
            String text = clean(c.text);
            if (text.isEmpty()) {
                continue;
            }
            staged.add(new Line(c.start, text));
        }
        if (staged.isEmpty()) {
            // 非预留范围（plot5/6、forest、旁白/歌词等）：不动当前队列。
            return;
        }

        QUEUE.clear();
        QUEUE.addAll(staged);
        QUEUE.sort((a, b) -> Double.compare(a.start, b.start));
        cursor = 0;
        currentTableId = id;
        anchorNanos = System.nanoTime();
        pausedAccumNanos = 0L;
        pauseStartNanos = 0L;
        paused = false;

        if (LOGGER.isInfoEnabled()) {
            LOGGER.info("[voice-reserved] table '{}' queued {} plot dialogue line(s) (no audio backend)",
                    currentTableId, QUEUE.size());
        }
    }

    /** 每 client tick 驱动（由 {@link NarrativeClientEvents#onClientTick} 调用）。 */
    public static void tick() {
        if (disabled) {
            return;
        }
        try {
            if (!VoiceConfig.enabled() || paused || QUEUE.isEmpty() || cursor >= QUEUE.size()) {
                return;
            }
            double elapsed = elapsedSeconds();
            while (cursor < QUEUE.size()) {
                Line line = QUEUE.get(cursor);
                if (elapsed < line.start) {
                    break; // 未到触发点
                }
                if (elapsed - line.start <= STALE_WINDOW_SEC) {
                    playAudioCue(line.start, line.text);
                }
                cursor++;
            }
            if (cursor >= QUEUE.size()) {
                QUEUE.clear();
                cursor = 0;
            }
        } catch (Throwable t) {
            trip("tick", t);
        }
    }

    /**
     * <b>配音播放占位点（2.7.3 预留，当前不发声）</b>。
     *
     * <p>当前实现仅 debug 记录将来要念的台词，不播放任何声音。等配音素材确定后，
     * 在此按 {@code start} 触发点播放对应音频（例如以 {@code tableId + 行号} 映射到
     * 资源包里的 .ogg），无需再引入 TTS 或辅助功能依赖。</p>
     */
    private static void playAudioCue(double start, String text) {
        if (LOGGER.isDebugEnabled()) {
            LOGGER.debug("[voice-reserved] cue @{}s: {}", String.format(Locale.ROOT, "%.2f", start), text);
        }
    }

    /** 暂停 / 恢复（由 {@link CutsceneSubtitleClient#setPaused} 同步）。 */
    public static void setPaused(boolean value) {
        if (disabled) {
            return;
        }
        try {
            if (value == paused) {
                return;
            }
            if (value) {
                pauseStartNanos = System.nanoTime();
            } else if (pauseStartNanos != 0L) {
                pausedAccumNanos += System.nanoTime() - pauseStartNanos;
                pauseStartNanos = 0L;
            }
            paused = value;
        } catch (Throwable t) {
            trip("setPaused", t);
        }
    }

    /** 清场（过场结束 / 跳过 / 登出）：清空队列。 */
    public static void clear() {
        try {
            QUEUE.clear();
            cursor = 0;
            paused = false;
            pauseStartNanos = 0L;
            currentTableId = "";
        } catch (Throwable ignored) {
            // 清场也不能抛异常到 CG 主流程。
        }
    }

    /** 配置变更（热重载）：关闭时立即清场。 */
    public static void onConfigChanged() {
        try {
            if (!VoiceConfig.enabled()) {
                clear();
            }
        } catch (Throwable ignored) {
        }
    }

    /** 熔断：记录一次报警、清空状态、停用本模块（CG 字幕完全不受影响）。 */
    private static void trip(String where, Throwable t) {
        disabled = true;
        QUEUE.clear();
        cursor = 0;
        paused = false;
        pauseStartNanos = 0L;
        LOGGER.warn("[voice-reserved] scheduler disabled after {} error: {} — cutscene subtitles unaffected",
                where, t.toString());
    }

    /** 当前经过秒数（扣除累计暂停时长）。 */
    private static double elapsedSeconds() {
        long now = System.nanoTime();
        long effective = now - anchorNanos - pausedAccumNanos;
        return effective / 1_000_000_000.0;
    }

    /** 清洗 § 格式码与行内样式标记。 */
    private static String clean(String s) {
        if (s == null) {
            return "";
        }
        String t = COLOR_CODE.matcher(s).replaceAll("");
        t = INLINE_STYLE.matcher(t).replaceAll("");
        return t.trim();
    }

    /** 玩家当前语言轨：精确 → 同语种前缀 → 首轨。 */
    private static List<SubtitleTablePacket.Entry> pickTrack(Map<String, List<SubtitleTablePacket.Entry>> tracks) {
        if (tracks == null || tracks.isEmpty()) {
            return null;
        }
        String lang = currentLanguage();
        List<SubtitleTablePacket.Entry> exact = tracks.get(lang);
        if (exact != null && !exact.isEmpty()) {
            return exact;
        }
        String prefix = lang.contains("_") ? lang.substring(0, lang.indexOf('_')) : lang;
        for (Map.Entry<String, List<SubtitleTablePacket.Entry>> e : tracks.entrySet()) {
            String key = e.getKey();
            String keyPrefix = key.contains("_") ? key.substring(0, key.indexOf('_')) : key;
            if (keyPrefix.equalsIgnoreCase(prefix) && !e.getValue().isEmpty()) {
                return e.getValue();
            }
        }
        return tracks.values().iterator().next();
    }

    private static String currentLanguage() {
        try {
            return MC.getLanguageManager().getSelected().toLowerCase(Locale.ROOT);
        } catch (Throwable ignored) {
            return "zh_cn";
        }
    }
}
