package sfmod.etbw2.narrative.client;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.cinematic_subtitles.api.SubtitleAPI;
import sfmod.cinematic_subtitles.parser.SfstParser;
import sfmod.cinematic_subtitles.parser.SrtParser;
import sfmod.cinematic_subtitles.subtitle.SubtitleEntry;
import sfmod.cinematic_subtitles.subtitle.SubtitleTable;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 过场字幕 SRT 资源加载器（2.2.4 阶段一）。
 *
 * <p>把台词从「代码内嵌」迁移到「资源包 SRT」：运行时从资源管理器读取
 * {@code assets/etbw2_narrative/subtitles/cg_ID/{lang}/{style}/NAME.srt}（cg_ID 形如 cg_plot4，
 * NAME 为角色分组名），用后端原生
 * {@link SrtParser} 解析后合并成一张 {@link SubtitleTable}，再走既有
 * {@link SubtitleAPI#trigger} 触发 —— 暂停 / 恢复 / 跳过渐隐 / 清场链路完全不变。</p>
 *
 * <p><b>目录约定</b>（namespace 固定 {@value #NAMESPACE}）：</p>
 * <pre>
 * assets/etbw2_narrative/subtitles/
 *   └─ cg_plot4/                 ← CG 分组（cgId）
 *      └─ zh_cn/                ← 当前游戏语言（ja_jp，非 jp_jp）
 *         └─ dialogue/          ← 一次字幕表触发（style）
 *            ├─ main.srt        ← 角色/样式分组，各自独立绝对时间轴
 *            ├─ system.srt      → 逐句 typeOverride = TYPE_SYSTEM_BROKEN
 *            └─ weak.srt        → 逐句 typeOverride = TYPE_DIALOGUE_WEAK
 * </pre>
 *
 * <p>分组文件名（不含 .srt）经 {@link #GROUP_TYPE_OVERRIDES} 映射为逐句样式覆盖；
 * 未登记的名字一律走表级默认类型（角色台词拆分用，阶段二接入专属配色）。</p>
 *
 * <p><b>热重载</b>：不缓存，每次触发实时从 {@link ResourceManager} 读取。
 * 改完 .srt 后 F3+T，下次播放即生效，无需重新编译。资源包同名路径优先级高于
 * jar 内置资源，因此独立字幕资源包可直接覆盖。</p>
 *
 * <p><b>兜底</b>：语言目录缺失、资源为空或解析异常时，回退到原有的代码内嵌表，
 * 保证任何情况下字幕都不会消失。仅做精确语言匹配，不跨语言回退（避免中文歌词
 * 串到英文/日文轨）。</p>
 */
@OnlyIn(Dist.CLIENT)
public final class SrtSubtitleLoader {

    private static final Logger LOGGER = LoggerFactory.getLogger("etbw2_narrative");

    /** SRT 资源所在命名空间。 */
    public static final String NAMESPACE = "etbw2_narrative";
    /** SRT 资源根目录（相对 assets/{@link #NAMESPACE}/）。 */
    public static final String ROOT = "subtitles";

    /**
     * 分组文件名 → 逐句字幕类型覆盖。
     * 未登记的名字返回 {@code null}（使用表级默认类型）。
     */
    private static final Map<String, String> GROUP_TYPE_OVERRIDES = new LinkedHashMap<>();

    static {
        GROUP_TYPE_OVERRIDES.put("system", CutsceneSubtitleClient.TYPE_SYSTEM_BROKEN);
        GROUP_TYPE_OVERRIDES.put("weak", CutsceneSubtitleClient.TYPE_DIALOGUE_WEAK);
        GROUP_TYPE_OVERRIDES.put("narrator", CutsceneSubtitleClient.TYPE_NARRATOR);
        GROUP_TYPE_OVERRIDES.put("player", CutsceneSubtitleClient.TYPE_DIALOGUE_PLAYER);
        GROUP_TYPE_OVERRIDES.put("soft", CutsceneSubtitleClient.TYPE_LYRIC_SOFT);
    }

    private SrtSubtitleLoader() {
    }

    /**
     * 触发一张 SRT 字幕表；资源不可用时回退到代码内嵌表。
     *
     * @param cgId         CG 分组名，如 {@code cg_plot4}
     * @param style        字幕样式组名（对应一次触发），如 {@code dialogue} / {@code lyric}
     * @param defaultType  表级默认字幕类型
     * @param fallback     代码内嵌表供应器（仅在 SRT 不可用或异常时求值）
     */
    public static void trigger(String cgId, String style, String defaultType,
                               Supplier<SubtitleTable> fallback) {
        SubtitleTable table = null;
        try {
            table = load(cgId, style, defaultType);
        } catch (Throwable t) {
            LOGGER.warn("[SRT] load '{} / {}' failed ({}: {}) — using built-in table",
                    cgId, style, t.getClass().getSimpleName(), String.valueOf(t.getMessage()));
        }

        if (table == null || table.getLineCount() == 0) {
            SubtitleTable builtIn = null;
            try {
                builtIn = fallback.get();
            } catch (Throwable t) {
                LOGGER.warn("[SRT] built-in table supplier failed for '{} / {}': {}",
                        cgId, style, t.toString());
            }
            if (builtIn == null) {
                LOGGER.warn("[SRT] '{} / {}' has neither SRT resources nor a usable built-in table",
                        cgId, style);
                return;
            }
            fire(cgId, style, defaultType, builtIn, false);
            return;
        }
        fire(cgId, style, defaultType, table, true);
    }

    private static void fire(String cgId, String style, String defaultType,
                             SubtitleTable table, boolean fromResource) {
        try {
            // 免疫 /subtitles reload 的清表：每次触发前重新注册全部样式（既有模式）
            CutsceneSubtitleClient.registerAllStyles();
            SubtitleAPI.trigger(defaultType, table);
            LOGGER.info("[SRT] triggered '{} / {}' from {} (type {}, {} line(s), lang {})",
                    cgId, style, fromResource ? "resource" : "built-in fallback",
                    defaultType, table.getLineCount(), currentLanguage());
        } catch (Throwable t) {
            LOGGER.warn("[SRT] trigger '{} / {}' failed: {}", cgId, style, t.toString());
        }
        // 2.7.3：剧情配音预留挂接（当前不发声）——plot1-4 角色台词触发点占位。
        // tableId 统一为 cgId_style（如 cg_plot4_dialogue），范围白名单在调度器内部判定；
        // 独立 try-catch，配音问题绝不冒泡到字幕触发主流程。
        try {
            VoiceScheduler.onTable(table, cgId + "_" + style);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 读取并合并一组字幕资源为一张字幕表。
     *
     * <p><b>格式优先级（2.2.5 阶段二试点）</b>：同一 {@code cgId/lang/style} 目录下若存在
     * {@code .sfst}，优先用 {@link SfstParser} 解析 —— SFST 每块首行的样式名已写入
     * {@link SubtitleEntry#getTypeOverride()}，因此<b>同一脚本内即可混排多样式</b>，不再依赖
     * 文件名到类型的映射；没有 {@code .sfst} 时回退到 2.2.4 阶段一的 {@code .srt} +
     * {@link #GROUP_TYPE_OVERRIDES} 逻辑。这样可按 CG 逐个迁移，旧资源包无需改动。</p>
     *
     * @return 合并后的表；资源不存在或没有有效字幕行时返回 {@code null}
     */
    @Nullable
    private static SubtitleTable load(String cgId, String style, String defaultType) throws IOException {
        Minecraft mc = Minecraft.getInstance();
        ResourceManager rm = mc.getResourceManager();
        String lang = currentLanguage();
        // v1.8.6 修复：listResources 的路径不能以 '/' 结尾——Forge 的 PathPackResources 对
        // 尾斜杠路径抛 IllegalArgumentException: Trailing slash in path，导致打包环境下
        // 所有 CG 的资源字幕从未真正加载、一直走内置兜底表。列目录改用无尾斜杠路径，
        // 过滤仍用带斜杠前缀（避免误匹配同前缀兄弟目录）。
        String dirPrefix = ROOT + "/" + cgId + "/" + lang + "/" + style + "/";
        String listPath = dirPrefix.substring(0, dirPrefix.length() - 1);

        // ── 优先 .sfst（新格式，样式名内置于脚本）──
        Map<ResourceLocation, Resource> sfstFound = rm.listResources(listPath,
                loc -> NAMESPACE.equals(loc.getNamespace())
                        && loc.getPath().startsWith(dirPrefix)
                        && loc.getPath().endsWith(".sfst"));
        if (!sfstFound.isEmpty()) {
            SubtitleTable sfstTable = merge(rm, dirPrefix, cgId, style, defaultType, lang, sfstFound, ".sfst");
            if (sfstTable != null) {
                return sfstTable;
            }
            // .sfst 存在但无有效 cue：落到内嵌表兜底，不再读取同目录 .srt（避免重复/串轨）
            return null;
        }

        // ── 回退 .srt（旧格式，靠文件名映射类型）──
        Map<ResourceLocation, Resource> srtFound = rm.listResources(listPath,
                loc -> NAMESPACE.equals(loc.getNamespace())
                        && loc.getPath().startsWith(dirPrefix)
                        && loc.getPath().endsWith(".srt"));
        if (srtFound.isEmpty()) {
            return null;
        }
        return merge(rm, dirPrefix, cgId, style, defaultType, lang, srtFound, ".srt");
    }

    /**
     * 把同目录的一组 {@code .sfst} / {@code .srt} 合并成一张字幕表。
     *
     * <p>{@code .sfst} 分支：逐句沿用 {@link SubtitleEntry#getTypeOverride()}（脚本首行样式名）；
     * {@code .srt} 分支：逐句套用 {@link #GROUP_TYPE_OVERRIDES} 里按文件名映射的类型。</p>
     */
    @Nullable
    private static SubtitleTable merge(ResourceManager rm, String prefix, String cgId, String style,
                                       String defaultType, String lang,
                                       Map<ResourceLocation, Resource> found, String extension) throws IOException {
        boolean sfst = ".sfst".equals(extension);
        List<Map.Entry<ResourceLocation, Resource>> files = new ArrayList<>(found.entrySet());
        files.sort(Comparator.comparing(e -> e.getKey().getPath()));

        SubtitleTable.Builder builder = SubtitleTable.builder()
                .id(cgId + "_" + style)
                .type(defaultType)
                .language(lang);

        int groups = 0;
        int lines = 0;
        for (Map.Entry<ResourceLocation, Resource> file : files) {
            String path = file.getKey().getPath();
            String fileName = path.substring(prefix.length());
            // 只取当前 style 目录直下的字幕文件；以下划线开头的文件保留作注释/元数据
            if (fileName.isEmpty() || fileName.contains("/") || fileName.startsWith("_")) {
                continue;
            }
            String group = fileName.substring(0, fileName.length() - extension.length());
            String content;
            try (InputStream in = file.getValue().open()) {
                content = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            String tableId = cgId + "_" + style + "_" + group;
            SubtitleTable parsed = sfst
                    ? SfstParser.parse(tableId, defaultType, content)
                    : SrtParser.parse(tableId, defaultType, content);
            String fileOverride = sfst ? null : GROUP_TYPE_OVERRIDES.get(group);
            for (SubtitleEntry entry : parsed.primaryEntries()) {
                String override = sfst ? entry.getTypeOverride() : fileOverride;
                builder.add(entry.getStart(), entry.getEnd(), entry.getText(), override);
                lines++;
            }
            groups++;
        }

        if (lines == 0) {
            LOGGER.warn("[SRT] '{} / {}' (lang {}) {} has {} group(s) but no valid cue; built-in table used",
                    cgId, style, lang, extension, groups);
            return null;
        }
        return builder.build();
    }

    /** 是否存在指定 CG/样式/当前语言的 .sfst 或 .srt 资源（诊断用）。 */
    public static boolean hasResources(String cgId, String style) {
        try {
            String lang = currentLanguage();
            String prefix = ROOT + "/" + cgId + "/" + lang + "/" + style + "/";
            // 与 load() 一致：listResources 路径不能以 '/' 结尾（Forge PathPackResources 会抛
            // Trailing slash in path）。列目录用无尾斜杠路径，过滤仍用带斜杠前缀。
            String listPath = prefix.substring(0, prefix.length() - 1);
            return !Minecraft.getInstance().getResourceManager()
                    .listResources(listPath, loc -> NAMESPACE.equals(loc.getNamespace())
                            && loc.getPath().startsWith(prefix)
                            && (loc.getPath().endsWith(".sfst") || loc.getPath().endsWith(".srt")))
                    .isEmpty();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 当前游戏语言代码，小写下划线形式（日文为 {@code ja_jp}）。 */
    private static String currentLanguage() {
        try {
            String selected = Minecraft.getInstance().getLanguageManager().getSelected();
            if (selected != null && !selected.isEmpty()) {
                return selected.toLowerCase(Locale.ROOT).replace('-', '_');
            }
        } catch (Throwable ignored) {
            // 语言管理器尚未就绪：退回英文
        }
        return "en_us";
    }
}
