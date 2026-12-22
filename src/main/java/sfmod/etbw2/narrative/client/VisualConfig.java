package sfmod.etbw2.narrative.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.cutscene.FxQuality;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 2.4.7 视觉偏好配置（客户端，GSON JSON）——参考 unbound-forge 的 {@code ModSettings}
 * 架构：三档预设 + 可细调 knob + "是否已选择"标记，存于
 * {@code config/etbw2_visual_config.json}。
 *
 * <p><b>首次弹出语义</b>：配置文件不存在（或 {@code chosen=false}）时视为"初次游玩"，
 * 由 {@link VisualSetupScreen} 在进入主菜单前弹出一次；选择后写盘，之后不再自动弹出。
 * 玩家可随时通过 {@code /etbw2 visual} 指令或模组配置入口重新打开。</p>
 *
 * <p><b>2.5.3 损坏重置语义</b>：文件解析失败（损坏 / 空 / 非 JSON 对象）视为不合规配置，
 * 自动备份旧文件并重新生成默认配置，选择面板随主菜单重新弹出；字段级未知值不触发重置，
 * 宽容回落 medium / 预设默认（{@link #recoverCorrupt}）。</p>
 *
 * <p><b>细调参数（未来逐步扩充）</b>：{@link #KNOBS} 定义可调旋钮，每个旋钮有若干档位字符串；
 * {@code knobs} 段里写了就用覆盖值，没写就用当前预设档的默认值。现版本放
 * shader / particles / boss_title / hud_glitch / subtitle_fx 五项，后续按演出需要增加即可。</p>
 */
public final class VisualConfig {

    private static final Logger LOGGER = LoggerFactory.getLogger("etbw2_narrative");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** 可调旋钮定义：(key -> [档位字符串...], 索引=0..n-1)。未来扩充直接加这里。 */
    public static final class Knob {
        public final String key;
        public final String[] steps;
        /** 三档预设分别取第几档（0=ultra / 1=medium / 2=low）。 */
        public final int[] byLevel;

        Knob(String key, String[] steps, int[] byLevel) {
            this.key = key;
            this.steps = steps;
            this.byLevel = byLevel;
        }

        public String step(int i) {
            return steps[Math.max(0, Math.min(steps.length - 1, i))];
        }

        public int indexOf(String s) {
            if (s == null) {
                return -1;
            }
            for (int i = 0; i < steps.length; i++) {
                if (steps[i].equalsIgnoreCase(s)) {
                    return i;
                }
            }
            return -1;
        }
    }

    public static final Knob SHADER = new Knob("shader",
            new String[]{"full", "light", "off"}, new int[]{0, 1, 2});
    public static final Knob PARTICLES = new Knob("particles",
            new String[]{"full", "reduced", "off"}, new int[]{0, 0, 1});
    public static final Knob BOSS_TITLE = new Knob("boss_title",
            new String[]{"hud", "glow", "native"}, new int[]{0, 1, 2});
    public static final Knob HUD_GLITCH = new Knob("hud_glitch",
            new String[]{"full", "light", "off"}, new int[]{0, 1, 1});
    /** 2.5.0 字幕特效分级（统一命名）：ultra=真 fontFx(流星/故障shader/bloom) / medium=高光+动画 / low=仅颜色。 */
    public static final Knob SUBTITLE_FX = new Knob("subtitle_fx",
            new String[]{"ultra", "medium", "low"}, new int[]{0, 1, 2});
    public static final Knob[] KNOBS = {SHADER, PARTICLES, BOSS_TITLE, HUD_GLITCH, SUBTITLE_FX};

    private static boolean loaded;
    private static boolean chosen;
    private static FxQuality level = FxQuality.MEDIUM;
    private static final Map<String, String> knobs = new LinkedHashMap<>();

    /**
     * 2.8.7：逐 BOSS 召唤过场开关（B 类顺切宽幕模板）。key = BOSS 实体注册名
     * （如 {@code cataclysm:maledictus}），缺键默认 {@code true}（开）。
     * 出场 / 死亡两段独立，客户端视觉 JSON 段 {@code bossSummonCg.entrance/.death}。
     */
    private static final Map<String, Boolean> bossEntranceCg = new LinkedHashMap<>();
    private static final Map<String, Boolean> bossDeathCg = new LinkedHashMap<>();

    /**
     * 2.8.8：跨维度渲染实验开关（IC 同款独立 ClientLevel 视图）。**默认关闭**。
     * 段 {@code crossDimExperiment.enabled}：开启仅表示"愿意尝试实验路径"，真正是否采用
     * 还须 {@link sfmod.etbw2.narrative.client.CrossDimExperiment} 的环境判定（光影下强制回退）。
     * {@code acknowledged}：玩家是否已确认过警告文案（启动提示只弹一次）。
     */
    private static boolean crossDimExperimentEnabled = false;
    private static boolean crossDimExperimentAck = false;

    /**
     * 2.8.10：视听/性能配置已收口到 core 主模组（{@code sfmod.etbw2_core.config.ViewSettings}）。
     * 以下字段是 core 权威值的<strong>本地镜像</strong>——叙事侧只读消费（光敏模式、各维度音乐开关），
     * 并在本类 save() 时原样透传，避免叙事面板改档位时抹掉 core 的配置段。
     * 权威定义在 core；叙事侧不写这些字段，只回读。
     */
    private static boolean photosensitive = false;
    private static boolean musicEnabled = true;
    private static double musicVolume = 1.0D;
    private static final Map<String, Boolean> dimensionMusic = new LinkedHashMap<>();

    /**
     * 2.8.10：传送门激活类 CG 的逐 CG 开关（B 类模板配置）。key = cgId
     * （{@code sculkcg} / {@code opening_ender_portal}），缺键默认开。
     */
    private static final Map<String, Boolean> portalCg = new LinkedHashMap<>();

    private VisualConfig() {
    }

    /**
     * 配置文件路径：优先用系统属性 {@code minecraft.gameDir}（Forge 启动器会设置），
     * 否则回退到当前工作目录。这样客户端与专用服务端都能定位到同一份 config 文件，
     * 单机/局域网下服务端粒子分级与客户端视觉分级读同一份配置。
     */
    private static Path file() {
        String gameDir = System.getProperty("minecraft.gameDir");
        Path root = (gameDir == null || gameDir.isEmpty())
                ? Path.of(".") : Path.of(gameDir);
        return root.resolve("config").resolve("etbw2_visual_config.json");
    }

    /** 配置文件是否已存在（决定首次弹出）。 */
    public static boolean fileExists() {
        return Files.isRegularFile(file());
    }

    public static void load() {
        loaded = true;
        Path path = file();
        if (!Files.isRegularFile(path)) {
            return;
        }
        JsonObject root;
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            root = GSON.fromJson(reader, JsonObject.class);
        } catch (Exception ex) {
            // 2.5.3：JSON 解析失败（损坏/非对象）= 不合规配置 → 备份旧文件、
            // 重新生成一份默认配置，并在下次打开主菜单时重新弹出选择面板。
            recoverCorrupt(path, ex);
            return;
        }
        if (root == null) {
            // 空文件（或纯 null）同样视为解析失败，走重新初始化。
            recoverCorrupt(path, new IllegalStateException("empty config"));
            return;
        }
        // 字段级宽容：未知 level / 未知旋钮值不重置，统一回落 medium / 预设默认。
        if (root.has("level") && root.get("level").isJsonPrimitive()) {
            level = FxQuality.fromId(root.get("level").getAsString());
        }
        if (root.has("chosen") && root.get("chosen").isJsonPrimitive()) {
            chosen = root.get("chosen").getAsBoolean();
        }
        if (root.has("knobs") && root.get("knobs").isJsonObject()) {
            JsonObject obj = root.getAsJsonObject("knobs");
            knobs.clear();
            for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
                if (e.getValue().isJsonPrimitive()) {
                    String key = e.getKey();
                    String val = e.getValue().getAsString();
                    // 2.5.0 旧配置平滑迁移：字幕分级的 glow→medium、plain→low
                    if ("subtitle_fx".equals(key)) {
                        if ("glow".equalsIgnoreCase(val)) {
                            val = "medium";
                        } else if ("plain".equalsIgnoreCase(val)) {
                            val = "low";
                        }
                    }
                    knobs.put(key, val);
                }
            }
        }
        // 2.8.7：逐 BOSS 召唤过场开关（字段级宽容：未知键忽略、缺键默认开）。
        bossEntranceCg.clear();
        bossDeathCg.clear();
        if (root.has("bossSummonCg") && root.get("bossSummonCg").isJsonObject()) {
            JsonObject cg = root.getAsJsonObject("bossSummonCg");
            readBossSwitch(cg, "entrance", bossEntranceCg);
            readBossSwitch(cg, "death", bossDeathCg);
        }
        // 2.8.8：跨维度实验开关（字段级宽容：缺键 = 关闭）。
        crossDimExperimentEnabled = false;
        crossDimExperimentAck = false;
        if (root.has("crossDimExperiment") && root.get("crossDimExperiment").isJsonObject()) {
            JsonObject exp = root.getAsJsonObject("crossDimExperiment");
            if (exp.has("enabled") && exp.get("enabled").isJsonPrimitive()
                    && exp.get("enabled").getAsJsonPrimitive().isBoolean()) {
                crossDimExperimentEnabled = exp.get("enabled").getAsBoolean();
            }
            if (exp.has("acknowledged") && exp.get("acknowledged").isJsonPrimitive()
                    && exp.get("acknowledged").getAsJsonPrimitive().isBoolean()) {
                crossDimExperimentAck = exp.get("acknowledged").getAsBoolean();
            }
        }
        // 2.8.10：core 权威的视听/性能字段（光敏 / 配乐 / 各维度音乐开关）——只读镜像。
        photosensitive = false;
        musicEnabled = true;
        musicVolume = 1.0D;
        dimensionMusic.clear();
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
                for (Map.Entry<String, JsonElement> e : dobj.entrySet()) {
                    if (e.getValue().isJsonPrimitive() && e.getValue().getAsJsonPrimitive().isBoolean()) {
                        dimensionMusic.put(e.getKey(), e.getValue().getAsBoolean());
                    }
                }
            }
        }
        // 2.8.10：传送门激活类 CG 开关（逐 CG，{cgId: bool}，缺键默认开）。
        portalCg.clear();
        if (root.has("portalCg") && root.get("portalCg").isJsonObject()) {
            JsonObject po = root.getAsJsonObject("portalCg");
            for (Map.Entry<String, JsonElement> e : po.entrySet()) {
                if (e.getValue().isJsonPrimitive() && e.getValue().getAsJsonPrimitive().isBoolean()) {
                    portalCg.put(e.getKey(), e.getValue().getAsBoolean());
                }
            }
        }
    }

    /** 读取一个 bossSummonCg 子段（entrance / death）里的布尔开关表。 */
    private static void readBossSwitch(JsonObject parent, String key, Map<String, Boolean> out) {
        if (!parent.has(key) || !parent.get(key).isJsonObject()) {
            return;
        }
        JsonObject obj = parent.getAsJsonObject(key);
        for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
            if (e.getValue().isJsonPrimitive() && e.getValue().getAsJsonPrimitive().isBoolean()) {
                out.put(e.getKey(), e.getValue().getAsBoolean());
            }
        }
    }

    /**
     * 2.5.3：配置文件解析失败（损坏 / 空文件 / 非 JSON 对象）时的重新初始化流程——
     * <ol>
     *   <li>把旧文件改名为 {@code etbw2_visual_config.json.corrupt-<时间戳>.bak} 留档；</li>
     *   <li>内存状态重置为默认（medium），{@code chosen=false}；</li>
     *   <li>立即写盘重新生成一份全新默认配置；</li>
     *   <li>因 {@code chosen()} 为 false，下次打开主菜单时 {@link VisualSetupScreen}
     *       会自动重新弹出（与首次游玩同一入口）。</li>
     * </ol>
     * 字段级未知值不触发本流程（宽容回落 medium / 预设默认）。
     */
    private static void recoverCorrupt(Path path, Exception cause) {
        LOGGER.warn("[visual] 视觉配置文件解析失败（{}），准备重新初始化：{}", cause.toString(), path);
        level = FxQuality.MEDIUM;
        chosen = false;
        knobs.clear();
        bossEntranceCg.clear();
        bossDeathCg.clear();
        crossDimExperimentEnabled = false;
        crossDimExperimentAck = false;
        photosensitive = false;
        musicEnabled = true;
        musicVolume = 1.0D;
        dimensionMusic.clear();
        portalCg.clear();
        try {
            String stamp = java.time.LocalDateTime.now()
                    .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
            Path backup = path.resolveSibling(
                    path.getFileName().toString() + ".corrupt-" + stamp + ".bak");
            Files.move(path, backup, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            LOGGER.warn("[visual] 旧配置已备份为：{}", backup.getFileName());
        } catch (Exception moveEx) {
            LOGGER.warn("[visual] 备份旧配置失败（将直接覆盖重写）：{}", moveEx.toString());
        }
        // 重新生成一份合规的默认配置（chosen=false，选择面板仍会自动弹出）。
        save();
    }

    private static void ensureLoaded() {
        if (!loaded) {
            load();
        }
    }

    public static void save() {
        JsonObject root = new JsonObject();
        root.addProperty("level", level.id());
        root.addProperty("chosen", chosen);
        JsonObject knobObj = new JsonObject();
        // 写出全部旋钮当前值（预设默认或显式覆盖），方便玩家直接编辑细调。
        for (Knob knob : KNOBS) {
            knobObj.addProperty(knob.key, knobValue(knob));
        }
        root.add("knobs", knobObj);
        // 2.8.7：逐 BOSS 召唤过场开关段（B 类模板）。
        JsonObject cgObj = new JsonObject();
        JsonObject entObj = new JsonObject();
        for (Map.Entry<String, Boolean> e : bossEntranceCg.entrySet()) {
            entObj.addProperty(e.getKey(), e.getValue());
        }
        JsonObject deathObj = new JsonObject();
        for (Map.Entry<String, Boolean> e : bossDeathCg.entrySet()) {
            deathObj.addProperty(e.getKey(), e.getValue());
        }
        cgObj.add("entrance", entObj);
        cgObj.add("death", deathObj);
        root.add("bossSummonCg", cgObj);
        // 2.8.8：跨维度渲染实验开关段。
        JsonObject expObj = new JsonObject();
        expObj.addProperty("enabled", crossDimExperimentEnabled);
        expObj.addProperty("acknowledged", crossDimExperimentAck);
        root.add("crossDimExperiment", expObj);
        // 2.8.10：透传 core 权威的视听/性能字段（光敏 / 配乐 / 各维度音乐开关）。
        // 叙事侧从不主动写这些值，只把 load() 读到的镜像值原样写回，避免改档位时抹掉 core 配置。
        root.addProperty("photosensitive", photosensitive);
        JsonObject musicObj = new JsonObject();
        musicObj.addProperty("enabled", musicEnabled);
        musicObj.addProperty("volume", musicVolume);
        JsonObject dimObj = new JsonObject();
        for (Map.Entry<String, Boolean> e : dimensionMusic.entrySet()) {
            dimObj.addProperty(e.getKey(), e.getValue());
        }
        musicObj.add("dimensions", dimObj);
        root.add("music", musicObj);
        // 2.8.10：传送门激活类 CG 开关段（逐 CG，并入 B 类模板，不配字幕）。
        JsonObject portalObj = new JsonObject();
        for (Map.Entry<String, Boolean> e : portalCg.entrySet()) {
            portalObj.addProperty(e.getKey(), e.getValue());
        }
        root.add("portalCg", portalObj);
        root.addProperty("_note", "level: ultra/medium/low；knobs 可单独细调；bossSummonCg.entrance/.death 逐 BOSS 出场/死亡过场开关（缺键默认开）；portalCg 传送门激活 CG 开关（并入B类、不配字幕、缺键默认开）；crossDimExperiment 跨维度实验开关（默认关、光影下自动回退注入式，危险）；photosensitive/music 由 core 主模组定义；改后重启或执行 /etbw2 visual reload 生效");
        Path path = file();
        try {
            Files.createDirectories(path.getParent());
            try (BufferedWriter w = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
                GSON.toJson(root, w);
            }
        } catch (Exception ex) {
            LOGGER.warn("[visual] 写入视觉配置失败：{}", ex.toString());
        }
    }

    /** 某旋钮当前档位字符串：优先显式覆盖，否则取当前预设档的默认值。 */
    public static String knobValue(Knob knob) {
        ensureLoaded();
        String override = knobs.get(knob.key);
        if (override != null && knob.indexOf(override) >= 0) {
            return override;
        }
        return knob.step(knob.byLevel[level.ordinal()]);
    }

    /** 某旋钮当前档位索引（0..n-1）。 */
    public static int knobIndex(Knob knob) {
        return Math.max(0, knob.indexOf(knobValue(knob)));
    }

    /** 是否已做过首次选择。文件不存在或 chosen=false 都算未选择。 */
    public static boolean chosen() {
        ensureLoaded();
        return fileExists() && chosen;
    }

    /** 当前特效级别。 */
    public static FxQuality level() {
        ensureLoaded();
        return level;
    }

    /** 选择预设档并保存（含首次选择）。清空细调覆盖，让旋钮回到该预设默认值。 */
    public static void choose(FxQuality q) {
        ensureLoaded();
        level = q;
        chosen = true;
        knobs.clear();
        save();
    }

    /** 细调单个旋钮并保存。 */
    public static void setKnob(Knob knob, int index) {
        ensureLoaded();
        knobs.put(knob.key, knob.step(index));
        chosen = true;
        save();
    }

    /** 重新从磁盘读取（/etbw2 visual reload）。 */
    public static void reload() {
        loaded = false;
        knobs.clear();
        bossEntranceCg.clear();
        bossDeathCg.clear();
        crossDimExperimentEnabled = false;
        crossDimExperimentAck = false;
        dimensionMusic.clear();
        portalCg.clear();
        load();
    }

    // ==================== 2.8.8 跨维度渲染实验开关 ====================

    /** 跨维度实验开关是否已由玩家开启（仅为"愿意尝试"，非最终采用判定）。默认关闭。 */
    public static boolean crossDimExperimentEnabled() {
        ensureLoaded();
        return crossDimExperimentEnabled;
    }

    /** 玩家是否已在启动警告中确认过（确认后不再重复弹警告）。 */
    public static boolean crossDimExperimentAck() {
        ensureLoaded();
        return crossDimExperimentAck;
    }

    /** 设置实验开关并写盘。 */
    public static void setCrossDimExperiment(boolean enabled) {
        ensureLoaded();
        crossDimExperimentEnabled = enabled;
        chosen = true;
        save();
    }

    /** 标记警告已确认并写盘。 */
    public static void ackCrossDimExperiment() {
        ensureLoaded();
        crossDimExperimentAck = true;
        save();
    }

    // ==================== 2.8.7 逐 BOSS 召唤过场开关（B 类模板） ====================

    /** 某 BOSS 的「出场过场」是否开启（缺键 / 未加载 = 开）。 */
    public static boolean bossEntranceEnabled(String bossId) {
        ensureLoaded();
        if (bossId == null || bossId.isEmpty()) {
            return true;
        }
        return bossEntranceCg.getOrDefault(bossId, Boolean.TRUE);
    }

    /** 某 BOSS 的「死亡过场」是否开启（缺键 / 未加载 = 开）。 */
    public static boolean bossDeathEnabled(String bossId) {
        ensureLoaded();
        if (bossId == null || bossId.isEmpty()) {
            return true;
        }
        return bossDeathCg.getOrDefault(bossId, Boolean.TRUE);
    }

    /** 设置某 BOSS 的出场过场开关并写盘（供配置面板 / 指令调用）。 */
    public static void setBossEntrance(String bossId, boolean enabled) {
        ensureLoaded();
        if (bossId == null || bossId.isEmpty()) {
            return;
        }
        bossEntranceCg.put(bossId, enabled);
        chosen = true;
        save();
    }

    /** 设置某 BOSS 的死亡过场开关并写盘。 */
    public static void setBossDeath(String bossId, boolean enabled) {
        ensureLoaded();
        if (bossId == null || bossId.isEmpty()) {
            return;
        }
        bossDeathCg.put(bossId, enabled);
        chosen = true;
        save();
    }

    /** 当前所有出场过场开关的只读快照（配置面板渲染用）。 */
    public static Map<String, Boolean> bossEntranceSnapshot() {
        ensureLoaded();
        return java.util.Collections.unmodifiableMap(new LinkedHashMap<>(bossEntranceCg));
    }

    /** 当前所有死亡过场开关的只读快照（配置面板渲染用）。 */
    public static Map<String, Boolean> bossDeathSnapshot() {
        ensureLoaded();
        return java.util.Collections.unmodifiableMap(new LinkedHashMap<>(bossDeathCg));
    }

    // ==================== 2.8.10 core 权威视听/性能配置的只读镜像 ====================

    /** 光敏模式是否开启（权威定义在 core，叙事侧镜像读；命令入口可代写）。 */
    public static boolean photosensitive() {
        ensureLoaded();
        return photosensitive;
    }

    /**
     * 2.8.11：设置光敏模式并写盘（{@code /etbw2 strobe_light_reduce <true|false>} 命令入口）。
     *
     * <p>权威字段定义在 core（{@code ViewSettings.photosensitive}），但 {@code /etbw2} 命令根
     * 注册在叙事模组，故由叙事侧作为代写入口：把值写进双方共享的
     * {@code config/etbw2_visual_config.json}，core 通过 mtime + size 检测在下一帧自动重载。
     * 与 {@link #setCrossDimExperiment(boolean)} 同构——先 ensureLoaded 拿到完整镜像，
     * 只改本字段后 save()，其余 core 权威字段（music 等）原样透传不丢失。</p>
     */
    public static void setPhotosensitive(boolean on) {
        ensureLoaded();
        photosensitive = on;
        chosen = true;
        save();
    }

    /**
     * 叙事侧"有效特效档位"：光敏开启时高频闪光类演出强制 LOW；
     * 字幕 FX 等具体特效再按各自 knob 处理（见 {@link #effectiveSubtitleFx()}）。
     */
    public static FxQuality flashSafeLevel() {
        ensureLoaded();
        return photosensitive ? FxQuality.LOW : level;
    }

    /** 配乐系统总开关（core 权威）。 */
    public static boolean musicEnabled() {
        ensureLoaded();
        return musicEnabled;
    }

    /** 配乐音量缩放（core 权威）。 */
    public static double musicVolume() {
        ensureLoaded();
        return musicVolume;
    }

    /** 某维度音乐是否开启（core 权威，未列出的维度默认开）。 */
    public static boolean dimensionMusicEnabled(String dimId) {
        ensureLoaded();
        if (dimId == null || dimId.isEmpty()) {
            return true;
        }
        return dimensionMusic.getOrDefault(dimId, Boolean.TRUE);
    }

    /**
     * 光敏模式下的"有效字幕特效"：光敏开启时字幕 FX 固定 low（仅颜色，无流星/故障闪烁）；
     * 否则按玩家配置的 subtitle_fx knob。低频的颜色字幕不属于高频闪光，予以保留。
     */
    public static String effectiveSubtitleFx() {
        ensureLoaded();
        if (photosensitive) {
            return "low";
        }
        return knobValue(SUBTITLE_FX);
    }

    // ==================== 2.8.10 传送门激活类 CG 开关（B 类模板） ====================

    /** 某传送门激活 CG 是否开启（缺键 / 未加载 = 开）。 */
    public static boolean portalCgEnabled(String cgId) {
        ensureLoaded();
        if (cgId == null || cgId.isEmpty()) {
            return true;
        }
        return portalCg.getOrDefault(cgId, Boolean.TRUE);
    }

    /** 设置某传送门激活 CG 开关并写盘。 */
    public static void setPortalCg(String cgId, boolean enabled) {
        ensureLoaded();
        if (cgId == null || cgId.isEmpty()) {
            return;
        }
        portalCg.put(cgId, enabled);
        chosen = true;
        save();
    }

    /** 传送门 CG 开关只读快照。 */
    public static Map<String, Boolean> portalCgSnapshot() {
        ensureLoaded();
        return java.util.Collections.unmodifiableMap(new LinkedHashMap<>(portalCg));
    }
}
