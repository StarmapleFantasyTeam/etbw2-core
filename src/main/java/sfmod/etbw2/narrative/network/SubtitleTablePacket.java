package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.CutsceneSubtitleClient;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 服务端 → 客户端：一条完整的多语言字幕表。
 *
 * <p>负载结构与 {@code /etbw2narrative subtitle play} 命令的 base64 JSON 一一对应：</p>
 * <pre>
 * {
 *   "id":  "qb_plot1_dialogue",                 // 字幕表 id（仅日志/调试用）
 *   "type":"etbw2_narrative_dialogue",          // 默认字幕类型（块级布局取自该类型样式）
 *   "tracks": {
 *     "zh_cn": [ {"s":3.4,"e":7.6,"t":"……","o":"etbw2_narrative_narrator"}, ... ],
 *     "en_us": [ ... ]
 *   }
 * }
 * </pre>
 * 字段 {@code o}（可选）= 该句的逐句样式覆盖类型（用于旁白灰字等）。
 *
 * <p>{@code suppressSeconds}：从本包到达时刻起，客户端在指定秒数内持续压制原版音乐
 * 轨道、并暂停本模组自身的 BOSS/维度配乐调度——过场动画期间不让任何音乐抢戏。</p>
 */
public final class SubtitleTablePacket {

    /** 字幕表 id（日志/调试）。 */
    private final String tableId;
    /** 默认字幕类型。 */
    private final String defaultType;
    /** 语言 → 字幕条目（绝对时间轴，秒）。 */
    private final Map<String, List<Entry>> tracks;
    /** 原版音乐压制时长（秒），0 = 不压制。 */
    private final int suppressSeconds;

    public SubtitleTablePacket(String tableId, String defaultType,
                               Map<String, List<Entry>> tracks, int suppressSeconds) {
        this.tableId = tableId;
        this.defaultType = defaultType;
        this.tracks = tracks;
        this.suppressSeconds = Math.max(0, suppressSeconds);
    }

    public String tableId() {
        return tableId;
    }

    public String defaultType() {
        return defaultType;
    }

    public Map<String, List<Entry>> tracks() {
        return tracks;
    }

    public int suppressSeconds() {
        return suppressSeconds;
    }

    // ------------------------------------------------------------------
    // 编解码
    // ------------------------------------------------------------------

    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(tableId, 128);
        buf.writeUtf(defaultType, 64);
        buf.writeVarInt(tracks.size());
        for (Map.Entry<String, List<Entry>> track : tracks.entrySet()) {
            buf.writeUtf(track.getKey(), 32);
            List<Entry> entries = track.getValue();
            buf.writeVarInt(entries.size());
            for (Entry e : entries) {
                e.encode(buf);
            }
        }
        buf.writeVarInt(suppressSeconds);
    }

    public static SubtitleTablePacket decode(FriendlyByteBuf buf) {
        String tableId = buf.readUtf(128);
        String defaultType = buf.readUtf(64);
        int trackCount = buf.readVarInt();
        Map<String, List<Entry>> tracks = new LinkedHashMap<>();
        for (int i = 0; i < trackCount; i++) {
            String lang = buf.readUtf(32);
            int entryCount = buf.readVarInt();
            List<Entry> entries = new ArrayList<>(entryCount);
            for (int j = 0; j < entryCount; j++) {
                entries.add(Entry.decode(buf));
            }
            tracks.put(lang, entries);
        }
        int suppressSeconds = buf.readVarInt();
        return new SubtitleTablePacket(tableId, defaultType, tracks, suppressSeconds);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> CutsceneSubtitleClient.handleTable(this)));
        ctx.get().setPacketHandled(true);
    }

    // ------------------------------------------------------------------

    /** 一条字幕：绝对区间 [start, end]（秒）+ 文本 + 可选逐句样式覆盖。 */
    public static final class Entry {
        private final double start;
        private final double end;
        private final String text;
        private final String typeOverride;

        public Entry(double start, double end, String text, String typeOverride) {
            this.start = start;
            this.end = end;
            this.text = text == null ? "" : text;
            this.typeOverride = (typeOverride == null || typeOverride.isEmpty()) ? null : typeOverride;
        }

        public double start() {
            return start;
        }

        public double end() {
            return end;
        }

        public String text() {
            return text;
        }

        public String typeOverride() {
            return typeOverride;
        }

        void encode(FriendlyByteBuf buf) {
            buf.writeDouble(start);
            buf.writeDouble(end);
            buf.writeUtf(text, 65535);
            boolean hasOverride = typeOverride != null;
            buf.writeBoolean(hasOverride);
            if (hasOverride) {
                buf.writeUtf(typeOverride, 64);
            }
        }

        static Entry decode(FriendlyByteBuf buf) {
            double start = buf.readDouble();
            double end = buf.readDouble();
            String text = buf.readUtf(65535);
            String override = buf.readBoolean() ? buf.readUtf(64) : null;
            return new Entry(start, end, text, override);
        }
    }
}
