package sfmod.etbw2_core.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 视听 / 性能级个性化配置中心（core 主模组权威，2.2.13 / 2026-12-16）。
 *
 * <p><b>职责归属</b>：把原本散在叙事模组（etbw2_narrative）的「视听 / 性能级个性化配置」
 * 收口到 core 主模组统一定义与维护，包含：三档预设 level、细调旋钮 knobs、光敏模式
 * （{@code photosensitive}）、配乐总开关 / 音量 / <b>各维度音乐开关</b>
 * （{@code music.dimensions}）。这些全是"个性化观看 / 性能"偏好的开关，与主模组已有的
 * {@code BOSS_VFX_*} 档位语义一致。</p>
 *
 * <p><b>不合并的内容</b>：触发条件类配置（BOSS 战斗检测半径 / 目标判定 / 扫描频率等
 * {@code BossCombatConfig}、plot 触发配置 {@code CutsceneConfig}）仍留在叙事模组——
 * 它们是"剧情 / 战斗何时触发"的服务端逻辑，不属于视听偏好。</p>
 *
 * <p><b>单一数据源</b>：所有字段仍以共享 JSON {@code config/etbw2_visual_config.json}
 * 为准，与叙事模组 {@code VisualConfig} 读写同一文件。两边对<strong>对方负责的字段原样透传</strong>：
 * 本类透传 {@code bossSummonCg} / {@code crossDimExperiment} 段（不解析、不改写），
 * 叙事侧透传本类负责的 {@code photosensitive} / {@code music} 段。这样无论玩家从哪个入口
 * （core 面板 / 叙事面板 / 指令）修改，都不会抹掉另一边的配置。</p>
 *
 * <p><b>光敏模式</b>：{@link #photosensitive()} 开启时，仅把"高频闪光"类特效锁到最低档
 * （{@link #effectiveKnobValue(String)} / {@link #flashSafeLevel()}），其余稳态特效
 * （粒子密度、BOSS 名牌、光束等）继续按各自的 {@code knobs} / {@code level} 参数处理，
 * 不做一刀切降档。</p>
 */
public final class ViewSettings {

    private static final Logger LOGGER = LoggerFactory.getLogger("ShadowLoom");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    // ===== 细调旋钮定义（与叙事 VisualConfig.KNOBS 完全对齐，共享 JSON 兼容）=====
    /** knob：key / 档位字符串（索引越大越省）。 */
    private static final class Knob {
        final String key;
        final String[] steps;
        final int[] byLevel; // ultra=0 / medium=1 / low=2 → 取第几档
        final boolean flashy; // 是否高频闪光类（光敏模式下强制最低档）

        Knob(String key, String[] steps, int[] byLevel, boolean flashy) {
            this.key = key;
            this.steps = steps;
            this.byLevel = byLevel;
            this.flashy = flashy;
        }
    }

    public static final Knob SHADER = new Knob("shader",
            new String[]{"full", "light", "off"}, new int[]{0, 1, 2}, true);
    public static final Knob PARTICLES = new Knob("particles",
            new String[]{"full", "reduced", "off"}, new int[]{0, 0, 1}, false);
    public static final Knob BOSS_TITLE = new Knob("boss_title",
            new String[]{"hud", "glow", "native"}, new int[]{0, 1, 2}, false);
    public static final Knob HUD_GLITCH = new Knob("hud_glitch",
            new String[]{"full", "light", "off"}, new int[]{0, 1, 1}, true);
    public static final Knob SUBTITLE_FX = new Knob("subtitle_fx",
            new String[]{"ultra", "medium", "low"}, new int[]{0, 1, 2}, true);

    private static final Knob[] KNOBS = {SHADER, PARTICLES, BOSS_TITLE, HUD_GLITCH, SUBTITLE_FX};

    /** 各维度音乐开关的默认展示顺序（dimId）；音色映射仍由叙事侧 dimensionMusicMappings 决定。 */
    public static final String[] DEFAULT_DIMENSIONS = {
            "deeperdarker:otherside",
            "arcanmira:arcanmira_dimension",
            "shadowlands:shadow_forest",
            "minecraft:the_end"
    };

    private static boolean loaded;
    private static JsonObject rawRoot = new JsonObject(); // 保留整份 JSON，透传他方字段

    private static EffectQuality level = EffectQuality.MEDIUM;
    private static boolean chosen = false;
    private static final Map<String, String> knobs = new LinkedHashMap<>();
    private static boolean photosensitive = false;
    private static boolean musicEnabled = true;
    private static double musicVolume = 1.0D;
    private static final Map<String, Boolean> dimensionMusic = new LinkedHashMap<>();

    private static FileTime cachedMtime = null;
    private static long cachedSize = -1L;
    private static boolean dirty = true;

    private ViewSettings() {
    }

    private static Path file() {
        String gameDir = System.getProperty("minecraft.gameDir");
        Path root = (gameDir == null || gameDir.isEmpty()) ? Path.of(".") : Path.of(gameDir);
        return root.resolve("config").resolve("etbw2_visual_config.json");
    }

    public static boolean fileExists() {
        return Files.isRegularFile(file());
    }

    /** mtime + size 变更检测：叙事面板改档位后 core 下一帧即可感知（无需重启）。 */
    private static void refreshIfNeeded() {
        Path path = file();
        try {
            if (!Files.isRegularFile(path)) {
                return; // 文件不存在：保持内存默认
            }
            FileTime mtime = Files.getLastModifiedTime(path);
            long size = Files.size(path);
            if (!dirty && !loaded && mtime.equals(cachedMtime) && size == cachedSize) {
                return;
            }
            if (!dirty && loaded && mtime.equals(cachedMtime) && size == cachedSize) {
                return;
            }
            readFrom(path, mtime, size);
        } catch (Exception ex) {
            LOGGER.warn("[view-settings] 读取共享视听配置失败，保留当前值：{}", ex.toString());
        }
    }

    private static void applyDefaults() {
        level = EffectQuality.MEDIUM;
        chosen = false;
        photosensitive = false;
        musicEnabled = true;
        musicVolume = 1.0D;
        knobs.clear();
        dimensionMusic.clear();
        for (String d : DEFAULT_DIMENSIONS) {
            dimensionMusic.put(d, true);
        }
    }

    private static void readFrom(Path path, FileTime mtime, long size) {
        JsonObject root;
        try (Reader r = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            root = GSON.fromJson(r, JsonObject.class);
        } catch (Exception ex) {
            LOGGER.warn("[view-settings] 共享视听配置解析失败，保留当前值：{}", ex.toString());
            return;
        }
        if (root == null) {
            return;
        }
        rawRoot = root; // 原样保留（含 bossSummonCg / crossDimExperiment 等他方字段）
        applyDefaults();
        if (root.has("level") && root.get("level").isJsonPrimitive()) {
            level = EffectQuality.fromId(root.get("level").getAsString());
        }
        if (root.has("chosen") && root.get("chosen").isJsonPrimitive()
                && root.get("chosen").getAsJsonPrimitive().isBoolean()) {
            chosen = root.get("chosen").getAsBoolean();
        }
        if (root.has("knobs") && root.get("knobs").isJsonObject()) {
            JsonObject ko = root.getAsJsonObject("knobs");
            for (Map.Entry<String, JsonElement> e : ko.entrySet()) {
                if (e.getValue().isJsonPrimitive()) {
                    knobs.put(e.getKey(), e.getValue().getAsString());
                }
            }
        }
        if (root.has("photosensitive") && root.get("photosensitive").isJsonPrimitive()
                && root.get("photosensitive").getAsJsonPrimitive().isBoolean()) {
            photosensitive = root.get("photosensitive").getAsBoolean();
        }
        if (root.has("music") && root.get("music").isJsonObject()) {
            JsonObject mo = root.getAsJsonObject("music");
            if (mo.has("enabled") && mo.get("enabled").isJsonPrimitive()
                    && mo.get("enabled").getAsJsonPrimitive().isBoolean()) {
                musicEnabled = mo.get("enabled").getAsBoolean();
            }
            if (mo.has("volume") && mo.get("volume").isJsonPrimitive()) {
                try {
                    musicVolume = Math.max(0.0D, Math.min(1.0D, mo.get("volume").getAsDouble()));
                } catch (RuntimeException ignored) {
                }
            }
            if (mo.has("dimensions") && mo.get("dimensions").isJsonObject()) {
                JsonObject dobj = mo.getAsJsonObject("dimensions");
                dimensionMusic.clear();
                for (Map.Entry<String, JsonElement> e : dobj.entrySet()) {
                    if (e.getValue().isJsonPrimitive() && e.getValue().getAsJsonPrimitive().isBoolean()) {
                        dimensionMusic.put(e.getKey(), e.getValue().getAsBoolean());
                    }
                }
            }
        }
        cachedMtime = mtime;
        cachedSize = size;
        dirty = false;
        loaded = true;
    }

    private static void ensureLoaded() {
        if (loaded || dirty) {
            refreshIfNeeded();
        }
        if (!loaded) {
            applyDefaults();
            loaded = true;
        }
    }

    /** 把内存状态写回共享 JSON；以 rawRoot 为底，只覆盖本类负责的字段，透传其余。 */
    public static void save() {
        ensureLoaded();
        JsonObject root = rawRoot != null ? rawRoot : new JsonObject();
        root.addProperty("level", level.id());
        root.addProperty("chosen", chosen);
        root.addProperty("photosensitive", photosensitive);
        JsonObject ko = new JsonObject();
        for (Knob k : KNOBS) {
            ko.addProperty(k.key, knobValue(k));
        }
        root.add("knobs", ko);
        JsonObject mo = new JsonObject();
        mo.addProperty("enabled", musicEnabled);
        mo.addProperty("volume", musicVolume);
        JsonObject dobj = new JsonObject();
        for (Map.Entry<String, Boolean> e : dimensionMusic.entrySet()) {
            dobj.addProperty(e.getKey(), e.getValue());
        }
        mo.add("dimensions", dobj);
        root.add("music", mo);
        if (!root.has("_note_core")) {
            root.addProperty("_note_core",
                    "视听/性能配置由 core 主模组定义（level/knobs/photosensitive/music）；"
                            + "bossSummonCg/crossDimExperiment 由叙事模组维护，改动请从对应面板操作。");
        }
        Path path = file();
        try {
            Files.createDirectories(path.getParent());
            try (BufferedWriter w = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
                GSON.toJson(root, w);
            }
            cachedMtime = Files.getLastModifiedTime(path);
            cachedSize = Files.size(path);
            dirty = false;
        } catch (Exception ex) {
            LOGGER.warn("[view-settings] 写入共享视听配置失败：{}", ex.toString());
        }
    }

    // ===== 档位 =====
    public static EffectQuality level() {
        ensureLoaded();
        return level;
    }

    public static void choose(EffectQuality q) {
        ensureLoaded();
        level = q;
        chosen = true;
        save();
    }

    public static boolean chosen() {
        ensureLoaded();
        return fileExists() && chosen;
    }

    // ===== 细调旋钮 =====
    private static String knobValue(Knob k) {
        String override = knobs.get(k.key);
        if (override != null) {
            for (String s : k.steps) {
                if (s.equalsIgnoreCase(override)) {
                    return override;
                }
            }
        }
        return k.steps[k.byLevel[level.ordinal()]];
    }

    /** 旋钮当前档位字符串（外部只读）。 */
    public static String knobValue(String key) {
        ensureLoaded();
        Knob k = knobByKey(key);
        return k == null ? "" : knobValue(k);
    }

    public static int knobIndex(String key) {
        ensureLoaded();
        Knob k = knobByKey(key);
        if (k == null) {
            return 0;
        }
        String v = knobValue(k);
        for (int i = 0; i < k.steps.length; i++) {
            if (k.steps[i].equalsIgnoreCase(v)) {
                return i;
            }
        }
        return 0;
    }

    public static int knobStepCount(String key) {
        Knob k = knobByKey(key);
        return k == null ? 0 : k.steps.length;
    }

    public static void setKnob(String key, int index) {
        ensureLoaded();
        Knob k = knobByKey(key);
        if (k == null) {
            return;
        }
        knobs.put(k.key, k.steps[Math.max(0, Math.min(k.steps.length - 1, index))]);
        chosen = true;
        save();
    }

    public static String[] knobKeys() {
        String[] keys = new String[KNOBS.length];
        for (int i = 0; i < KNOBS.length; i++) {
            keys[i] = KNOBS[i].key;
        }
        return keys;
    }

    private static Knob knobByKey(String key) {
        for (Knob k : KNOBS) {
            if (k.key.equals(key)) {
                return k;
            }
        }
        return null;
    }

    // ===== 光敏模式 =====
    public static boolean photosensitive() {
        ensureLoaded();
        return photosensitive;
    }

    public static void setPhotosensitive(boolean on) {
        ensureLoaded();
        photosensitive = on;
        chosen = true;
        save();
    }

    /** 某旋钮是否高频闪光类（光敏模式下需锁最低档）。 */
    public static boolean isFlashy(String key) {
        Knob k = knobByKey(key);
        return k != null && k.flashy;
    }

    /**
     * 光敏模式下的"有效旋钮档位"：闪光类旋钮强制取最低档（steps 末位），
     * 其余旋钮原样返回配置值。用于渲染 / 演出消费侧，不改动玩家已保存的配置。
     */
    public static String effectiveKnobValue(String key) {
        ensureLoaded();
        Knob k = knobByKey(key);
        if (k == null) {
            return "";
        }
        if (photosensitive && k.flashy) {
            return k.steps[k.steps.length - 1];
        }
        return knobValue(k);
    }

    /** 光敏模式下的"有效特效档位"：闪光类强制 LOW，否则用玩家档位。 */
    public static EffectQuality flashSafeLevel() {
        ensureLoaded();
        return photosensitive ? EffectQuality.LOW : level;
    }

    // ===== 配乐 / 各维度音乐开关 =====
    public static boolean musicEnabled() {
        ensureLoaded();
        return musicEnabled;
    }

    public static void setMusicEnabled(boolean on) {
        ensureLoaded();
        musicEnabled = on;
        chosen = true;
        save();
    }

    public static double musicVolume() {
        ensureLoaded();
        return musicVolume;
    }

    public static void setMusicVolume(double v) {
        ensureLoaded();
        musicVolume = Math.max(0.0D, Math.min(1.0D, v));
        chosen = true;
        save();
    }

    /** 某维度音乐是否开启（未在表中的维度默认开）。 */
    public static boolean dimensionMusicEnabled(String dimId) {
        ensureLoaded();
        if (dimId == null || dimId.isEmpty()) {
            return true;
        }
        return dimensionMusic.getOrDefault(dimId, Boolean.TRUE);
    }

    public static void setDimensionMusicEnabled(String dimId, boolean on) {
        ensureLoaded();
        if (dimId == null || dimId.isEmpty()) {
            return;
        }
        dimensionMusic.put(dimId, on);
        chosen = true;
        save();
    }

    /** 维度开关的只读快照（配置面板用）。 */
    public static Map<String, Boolean> dimensionMusicSnapshot() {
        ensureLoaded();
        Map<String, Boolean> out = new LinkedHashMap<>();
        for (String d : DEFAULT_DIMENSIONS) {
            out.put(d, dimensionMusic.getOrDefault(d, Boolean.TRUE));
        }
        for (Map.Entry<String, Boolean> e : dimensionMusic.entrySet()) {
            out.putIfAbsent(e.getKey(), e.getValue());
        }
        return Collections.unmodifiableMap(out);
    }

    /** 从磁盘强制重载（core 侧 command / 调试用）。 */
    public static void reload() {
        loaded = false;
        dirty = true;
        rawRoot = new JsonObject();
        applyDefaults();
        refreshIfNeeded();
    }

    /** 强制下次读取重新加载。 */
    public static void markDirty() {
        dirty = true;
    }
}
