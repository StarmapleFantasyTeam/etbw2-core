package sfmod.etbw2.narrative.client;

import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.cinematic_subtitles.api.SubtitleAPI;
import sfmod.cinematic_subtitles.config.Anchor;
import sfmod.cinematic_subtitles.config.AnimationConfig;
import sfmod.cinematic_subtitles.config.FontConfig;
import sfmod.cinematic_subtitles.config.FontSource;
import sfmod.cinematic_subtitles.config.IdleAnimationConfig;
import sfmod.cinematic_subtitles.config.LayoutConfig;
import sfmod.cinematic_subtitles.config.SubtitleStyleConfig;
import sfmod.cinematic_subtitles.subtitle.SubtitleEntry;
import sfmod.cinematic_subtitles.subtitle.SubtitleTable;
import sfmod.cinematic_subtitles.subtitle.SubtitleText;
import sfmod.etbw2.narrative.network.SubtitleStopPacket;
import sfmod.etbw2.narrative.network.SubtitleTablePacket;
import sfmod.etbw2.narrative.client.SubtitleFxBridge;
import sfmod.etbw2.narrative.client.VisualConfig;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 过场字幕客户端（v1.4.0）：把服务端推送的字幕表渲染到 cinematic_subtitles 字幕层。
 *
 * <p><b>八个字幕层（类型）</b>——因 cinematic_subtitles 的块级布局（锚点 / 偏移）取自
 * 实例的基础样式，不同位置的层必须使用不同字幕类型：</p>
 * <ul>
 *   <li>{@value #TYPE_TITLE}：章节标题卡，屏幕居中、14px、金色；</li>
 *   <li>{@value #TYPE_DIALOGUE}：角色台词，底部 actionbar 位置上移 4.8% 屏高、9px、金色；</li>
 *   <li>{@value #TYPE_DIALOGUE_PLAYER}：玩家台词，与台词同位置、白色（「厄星」经行内
 *       {@code §d§l} 格式码渲染为亮紫粗体，vanilla drawString 原生解析）；</li>
 *   <li>{@value #TYPE_NARRATOR}：旁白，与台词同位置、灰色（经逐句 {@code typeOverride}
 *       切入，仅换字体颜色，不改布局）；</li>
 *   <li>{@value #TYPE_LYRIC}：主题曲歌词，屏幕左缘垂直居中竖排、15px、白字蓝阴影（1.6.8 调整）。</li>
 * </ul>
 *
 * <p><b>样式注册时机</b>：cinematic_subtitles 的 {@code /subtitles reload} 会清空样式注册表，
 * 因此本类在<b>每次触发前</b>都重新注册全部样式（与 etbw2-boss-dialogs 同一模式），
 * 对正在播放的实例无影响（实例在触发时已捕获样式对象）。</p>
 *
 * <p><b>音乐压制</b>：字幕包可携带 {@code suppressSeconds}——自包到达起，客户端在
 * 指定秒数内每 tick 调用 {@code MusicManager.stopPlaying()} 压制原版 BGM，
 * {@link BossMusicManager} 同时暂停自身配乐调度，过场结束后自动恢复。</p>
 *
 * <p><b>后端依赖</b>：自 2.2.8 起 cinematic_subtitles 为强依赖（{@code mandatory=true}，
 * {@code versionRange=[0.2.5,)}）——后端缺失或版本过低时由 Forge 在加载期直接拒绝启动，
 * 原 actionbar 降级调度器已移除，字幕一律走电影级后端。</p>
 */
@OnlyIn(Dist.CLIENT)
public final class CutsceneSubtitleClient {

    private static final Logger LOGGER = LoggerFactory.getLogger("etbw2_narrative");

    /** 章节标题卡（居中、金色、14px）。 */
    public static final String TYPE_TITLE = "etbw2_narrative_title";
    /** 角色台词（actionbar +4.8% 屏高、金色、9px）。 */
    public static final String TYPE_DIALOGUE = "etbw2_narrative_dialogue";
    /** 玩家台词（与台词同位置、白色、9px；「厄星」行内亮紫粗体）。 */
    public static final String TYPE_DIALOGUE_PLAYER = "etbw2_narrative_dialogue_player";
    /** 旁白（与台词同位置、灰色、9px）。 */
    public static final String TYPE_NARRATOR = "etbw2_narrative_narrator";
    /** 主题曲歌词（左侧竖排·垂直居中、白字蓝阴影、15px）。 */
    public static final String TYPE_LYRIC = "etbw2_narrative_lyric";
    /** 歌词·轻调（末两句，更小更淡 13px）。 */
    public static final String TYPE_LYRIC_SOFT = "etbw2_narrative_lyric_soft";
    /** plot1cg 主标题（顶部26%、金色、32px）。 */
    public static final String TYPE_TITLE_MAIN = "etbw2_narrative_title_main";
    /** plot1cg 副标题·章节名（屏幕正中、白色、26px = 主标题 -20% 上下取整）。 */
    public static final String TYPE_TITLE_NAME = "etbw2_narrative_title_name";
    /** plot1cg 虚弱台词（与台词同位置、暗金、8px、加字距）。 */
    public static final String TYPE_DIALOGUE_WEAK = "etbw2_narrative_dialogue_weak";
    /** plot4cg 故障系统行（与台词同位置、青色发光 #8BE9FD、glitch 抖动）。 */
    public static final String TYPE_SYSTEM_BROKEN = "etbw2_narrative_system_broken";
    /**
     * plot4cg 先驱者锚点台词（与台词同位置、9px、蓝灰 #B8C4E3）。
     *
     * <p>2.2.5：先驱者濒死过场专用色，符合机械感（其战斗逻辑被暗影篡改，故不用血红骑士的红）。
     * <b>不动全局</b> {@link #TYPE_DIALOGUE} 的金色 #FFD45C —— 其它 CG 台词保持原配色。
     * 本样式同时是行内 {@code {-end}} 还原的整句基础色，因此锚点高亮
     * {@code {#924EC7}词{-end}} 能正确落回蓝灰而不是金色。</p>
     */
    public static final String TYPE_DIALOGUE_PLOT4 = "etbw2_narrative_dialogue_plot4";
    /**
     * 维度标题卡（2026-12-11 新规）：维度初始 CG <b>开头</b>叠加——与画面同步渐亮 →
     * 屏幕正中满显 3 秒 → 渐隐；<b>无发光、无投影</b>，颜色按维度单定（触发前重注册样式）。
     * 字号沿用章节主标题规格 26px。
     */
    public static final String TYPE_DIM_CARD = "etbw2_narrative_dim_card";
    /** etbw2_boss_dialogs 的 BOSS 台词层（非本模组注册；仅用于 plot2 演出期间清理重叠台词）。 */
    public static final String TYPE_BOSS_DIALOGUE = "etbw2_boss_dialogue";

    private static final Minecraft MC = Minecraft.getInstance();

    /** cinematic_subtitles（etbwmod）modId。 */
    static final String BACKEND_MODID = "cinematic_subtitles";

    /** actionbar 文本底边距屏幕底边的距离（1.20.1 原版 actionbar 文本底边 = 63px）。 */
    private static final int ACTIONBAR_TEXT_BOTTOM = 63;
    /** 台词层在 actionbar 位置上移的屏高比例。 */
    private static final float ACTIONBAR_LIFT_RATIO = 0.048f;
    /** 歌词层在台词层上方再抬升的像素。 */
    private static final int LYRIC_EXTRA_LIFT = 18;

    /**
     * 安全的「白色」：不能用 {@code "#FFFFFF"}。
     *
     * <p>cinematic_subtitles 后端的 {@code FontConfig.parseColor} 把 6 位十六进制
     * 解析成 {@code 0xFF000000 | rgb}，因此 {@code "#FFFFFF"} 恰好是 {@code 0xFFFFFFFF}，
     * 即 Java {@code int -1}；而 {@code TextPainter.draw} 把 {@code -1} 当作
     * 「透明 / 跳过绘制」的哨兵值（{@code color == -1 → return}）。淡入动画期间 alpha&lt;1
     * 时 {@code applyAlpha} 结果不是 -1 还能画出来，alpha 一到 1 就变回 -1 整行消失 ——
     * 表现为「白字出现一瞬间又没了」。改用 {@code #FFFFFE}（解析后 -2），视觉上与纯白
     * 无差别，但不会撞上哨兵值。所有需要白色的样式都必须用这个常量。</p>
     */
    static final String WHITE_SAFE = "#FFFFFE";

    /** 剩余压制 tick 数（0 = 未在压制）。 */
    private static int suppressTicks;
    /** 剩余压制秒数（日志用）。 */
    private static int suppressSecondsLeft;

    private CutsceneSubtitleClient() {
    }

    // ------------------------------------------------------------------
    // 客户端 tick（由 NarrativeClientEvents 驱动，先于 BossMusicManager）
    // ------------------------------------------------------------------

    @OnlyIn(Dist.CLIENT)
    public static void onClientTick() {
        // 2.2.7：压制下降沿检测——压制解除（自然倒数归零 / stop 包 / endSuppression）
        // 瞬间恢复外部 BGM 状态（shadow_fog bgmPlaying 复位等），逻辑内聚在 Guard。
        CutsceneMusicGuard.tickSuppressionEdge();
        if (suppressTicks > 0) {
            suppressTicks--;
            if (suppressTicks % 20 == 0 && suppressTicks > 0) {
                suppressSecondsLeft = suppressTicks / 20;
            }
            if (suppressTicks == 0) {
                LOGGER.info("[Cutscene] vanilla music suppression released; normal music scheduling resumes");
            }
        }
    }

    /** 过场压制是否进行中（BossMusicManager 每 tick 查询）。 */
    public static boolean isSuppressing() {
        return suppressTicks > 0;
    }

    /**
     * 剧情配乐随演出结束 / 跳过立即终止（2.2.7）：清零压制计时。
     * 与自然倒数到 0 不同，跳过时压制余量可能还剩几十秒（如 forestcg 70s 压制在 8s
     * 跳过后仍余 62s）——不清零则「渐亮→收黑边」过渡期间外部 BGM 仍被压住。
     * 压制下降沿由 {@link CutsceneMusicGuard#tickSuppressionEdge()} 统一检测并恢复外部 BGM。
     */
    @OnlyIn(Dist.CLIENT)
    public static void endSuppression() {
        if (suppressTicks > 0) {
            suppressTicks = 0;
            LOGGER.info("[Cutscene] vanilla music suppression ended with the cutscene (finish/skip)");
        }
    }

    // ------------------------------------------------------------------
    // 包处理
    // ------------------------------------------------------------------

    @OnlyIn(Dist.CLIENT)
    public static void handleTable(SubtitleTablePacket packet) {
        // 2.8.10：传送门激活类 CG 并入 B 类但"不配字幕"——按 tableId 门控字幕表。
        if (!sfmod.etbw2.narrative.cutscene.PortalActivationCg.subtitlesFor(packet.tableId())) {
            LOGGER.info("[Cutscene] portal-activation CG '{}' skips subtitles (no-subtitle contract)",
                    packet.tableId());
            return;
        }
        if (packet.suppressSeconds() > 0) {
            startSuppression(packet.suppressSeconds());
        }

        SubtitleTable table = buildTable(packet);
        if (table == null || table.getTracks().isEmpty()) {
            LOGGER.warn("[Cutscene] subtitle table '{}' has no track; ignored", packet.tableId());
            return;
        }

        // 2.2.8：cinematic_subtitles 为强依赖（>=0.2.5），后端必然可用；
        // 原「缺后端 / 触发失败 → actionbar 降级」链路已移除。
        try {
            registerAllStyles();
            SubtitleAPI.trigger(table.getDefaultType(), table);
            LOGGER.info("[Cutscene] triggered subtitle table '{}' (type {}, {} track(s), {} line(s), suppress {}s)",
                    packet.tableId(), table.getDefaultType(), table.getTracks().size(),
                    table.getLineCount(), packet.suppressSeconds());
        } catch (Throwable t) {
            // 强依赖后端却触发失败属于异常态：记录错误，不再静默降级到 actionbar。
            LOGGER.error("[Cutscene] cinematic_subtitles trigger failed ({}: {})",
                    t.getClass().getSimpleName(), String.valueOf(t.getMessage()));
        }
        // 2.7.2：配音与字幕触发彻底解耦——配音模块任何异常都冒泡不到字幕主流程。
        try {
            VoiceScheduler.onTable(packet);
        } catch (Throwable ignored) {
        }
    }

    @OnlyIn(Dist.CLIENT)
    public static void handleStop(SubtitleStopPacket packet) {
        try {
            if (SubtitleStopPacket.ALL.equalsIgnoreCase(packet.type())) {
                SubtitleAPI.terminateAll();
            } else {
                SubtitleAPI.terminate(packet.type());
            }
        } catch (Throwable t) {
            LOGGER.warn("[Cutscene] terminate '{}' failed: {}", packet.type(), t.toString());
        }
        if (suppressTicks > 0) {
            suppressTicks = 0;
            LOGGER.info("[Cutscene] vanilla music suppression released by stop packet");
        }
        // 2.7.2：配音清场兜底——配音异常绝不影响字幕 stop 流程。
        try { VoiceScheduler.clear(); } catch (Throwable ignored) {}
    }

    /** 过场压制开始：立即停掉本模组自身配乐（交还音乐槽位给压制逻辑）。 */
    @OnlyIn(Dist.CLIENT)
    public static void beginSuppression(int seconds) {
        startSuppression(seconds);
    }

    /** 终止若干字幕类型（过场跳过/中止时清理）。 */
    @OnlyIn(Dist.CLIENT)
    public static void terminateTypes(String... types) {
        try {
            for (String type : types) {
                SubtitleAPI.terminate(type);
            }
        } catch (Throwable t) {
            LOGGER.warn("[Cutscene] terminate failed: {}", t.toString());
        }
    }

    /** 本模组注册的全部字幕类型（触发新过场前统一清理，避免上一场残留造成叠加/重复）。 */
    private static final String[] OWNED_TYPES = {
            TYPE_TITLE, TYPE_DIALOGUE, TYPE_DIALOGUE_PLAYER, TYPE_NARRATOR,
            TYPE_LYRIC, TYPE_LYRIC_SOFT, TYPE_TITLE_MAIN, TYPE_TITLE_NAME, TYPE_DIALOGUE_WEAK,
            TYPE_SYSTEM_BROKEN, TYPE_DIALOGUE_PLOT4, TYPE_DIM_CARD
    };

    /** 终止本模组全部字幕类型（立即移除，无淡出）——用于新过场开场前清场。 */
    @OnlyIn(Dist.CLIENT)
    public static void terminateOwned() {
        try {
            for (String type : OWNED_TYPES) {
                SubtitleAPI.terminate(type);
            }
        } catch (Throwable t) {
            LOGGER.warn("[Cutscene] terminateOwned failed: {}", t.toString());
        }
        // 2.7.2：过场清场时同步停掉配音朗读（兜底）
        try { VoiceScheduler.clear(); } catch (Throwable ignored) {}
    }

    /**
     * 暂停 / 恢复全部自有字幕实例（2.2.3 修复）。
     *
     * <p>{@code cinematic_subtitles} 后端的 {@code SubtitleInstance} 用
     * {@code System.nanoTime()} 自行推进，玩家打开暂停菜单后仍会继续跑完。
     * 这里对全部类型调用 {@link SubtitleAPI#pause(String)} / {@link SubtitleAPI#resume(String)}：
     * 暂停时把当前进度 {@code accumulate()} 进 PAUSED 状态，恢复时重设锚点，
     * 字幕与运镜一起冻结 / 一起续播。</p>
     *
     * <p>对没有活动实例的类型调用是空操作，安全。</p>
     */
    @OnlyIn(Dist.CLIENT)
    static void setPaused(boolean paused) {
        try {
            for (String type : OWNED_TYPES) {
                if (paused) {
                    SubtitleAPI.pause(type);
                } else {
                    SubtitleAPI.resume(type);
                }
            }
        } catch (Throwable t) {
            LOGGER.warn("[Cutscene] setPaused({}) failed: {}", paused, t.toString());
        }
        // 2.7.2：字幕与配音一起冻结/续播（兜底）
        try { VoiceScheduler.setPaused(paused); } catch (Throwable ignored) {}
    }

    /**
     * 样式自愈（2.2.3 修复）：{@code StyleConfigLoader.reload()} 会先
     * {@code SubtitleTypeRegistry.clear()}，只要演出期间发生资源重载 / 切换语言，
     * 本模组代码注册的竖排歌词等样式就会消失、字幕回退默认样式（底部横排白字）。
     * 每 20 帧检查主对白样式是否仍在，缺失即整体补注册；幂等、无活动时零开销。
     */
    @OnlyIn(Dist.CLIENT)
    static void ensureStyles() {
        try {
            if (!SubtitleAPI.hasStyle(TYPE_DIALOGUE)) {
                registerAllStyles();
            }
        } catch (Throwable ignored) {
            // 后端缺席 / 尚未初始化：下一次自愈再试，绝不影响演出
        }
    }

    /** 过场压制开始：立即停掉本模组自身配乐（交还音乐槽位给压制逻辑）。 */
    @OnlyIn(Dist.CLIENT)
    private static void startSuppression(int seconds) {
        BossMusicManager.stopForCutscene();
        suppressTicks = Math.max(suppressTicks, seconds * 20);
        suppressSecondsLeft = seconds;
        // 2.2.7 补全：PlaySoundEvent 只能拦「压制开始后才起播」的模组 BGM；压制前就在响的
        // 暗影之日 / 维度 / BOSS 循环 BGM 需主动停一次（反射遍历 SoundEngine 已起播实例）。
        // 判据内聚在 CutsceneMusicGuard：hydecg/doomstarcg 等「不压制」会话自动跳过。
        CutsceneMusicGuard.stopActiveMusic();
        LOGGER.info("[Cutscene] suppressing vanilla music for {}s (cutscene playback)", seconds);
    }

    // ------------------------------------------------------------------
    // 字幕表构建（包 → cinematic_subtitles 模型）
    // ------------------------------------------------------------------

    @Nullable
    private static SubtitleTable buildTable(SubtitleTablePacket packet) {
        Map<String, List<SubtitleEntry>> tracks = new LinkedHashMap<>();
        for (Map.Entry<String, List<SubtitleTablePacket.Entry>> track : packet.tracks().entrySet()) {
            List<SubtitleEntry> entries = new ArrayList<>(track.getValue().size());
            for (SubtitleTablePacket.Entry e : track.getValue()) {
                entries.add(new SubtitleEntry(e.start(), e.end(),
                        SubtitleText.literal(e.text()), e.typeOverride()));
            }
            // 保持插入序：回退链（精确 → default → 同语种前缀 → 首轨）依赖顺序
            tracks.put(track.getKey(), entries);
        }
        if (tracks.isEmpty()) {
            return null;
        }
        return new SubtitleTable(packet.tableId(), packet.defaultType(), tracks);
    }

    // ------------------------------------------------------------------
    // 样式（每次触发前重新注册，免疫 /subtitles reload 的清表）
    // ------------------------------------------------------------------

    @OnlyIn(Dist.CLIENT)
    static void registerAllStyles() {
        SubtitleAPI.registerStyle(titleStyle());
        SubtitleAPI.registerStyle(dialogueStyle(TYPE_DIALOGUE, "#FFD45C"));
        SubtitleAPI.registerStyle(dialogueStyle(TYPE_DIALOGUE_PLAYER, WHITE_SAFE));
        SubtitleAPI.registerStyle(dialogueStyle(TYPE_NARRATOR, "#A8A8A8"));
        SubtitleAPI.registerStyle(dialogueWeakStyle());
        SubtitleAPI.registerStyle(dialoguePlot4Style());   // 2.2.5 plot4 先驱者蓝灰
        SubtitleAPI.registerStyle(systemBrokenStyle());
        SubtitleAPI.registerStyle(lyricSoftStyle());
        SubtitleAPI.registerStyle(lyricStyle());
        // 2.2.7：章节标题去重——两个标题样式一律「立即清除」中断模式。后端 terminate()/
        // trigger() 对旧实例在 FADE_OUT 下会转入 fadingInstances 继续渲染（叠加新实例 +
        // glow 8 向描边 = 白色噪点/多层重影）；IMMEDIATE_CLEAR 让旧实例直接 TERMINATED
        // 且快照为空，不进退场列表，同类型永远只有一份在画。
        SubtitleStyleConfig mainTitle = titleMainStyle();
        mainTitle.setInterruptMode(SubtitleStyleConfig.InterruptMode.IMMEDIATE_CLEAR);
        SubtitleAPI.registerStyle(mainTitle);
        SubtitleStyleConfig nameTitle = titleNameStyle();
        nameTitle.setInterruptMode(SubtitleStyleConfig.InterruptMode.IMMEDIATE_CLEAR);
        SubtitleAPI.registerStyle(nameTitle);
        // 维度卡默认注册一次安全白（各 CG 触发前会以专属颜色重注册，实例捕获触发时的样式对象）。
        SubtitleAPI.registerStyle(dimCardStyle(WHITE_SAFE));
    }

    /**
     * 维度标题卡样式：屏幕正中、26px（章节主标题规格）、<b>无发光、无投影</b>
     * （2026-12-11 定案：维度卡一律无发光，颜色按维度单定）。
     * 0.5s 淡入 / 0.6s 淡出；IMMEDIATE_CLEAR 防连播残影。
     *
     * <p>颜色在触发前经 {@link #registerDimCardStyle(String)} 重注册（实例在触发时
     * 捕获样式对象，互不影响）。</p>
     */
    @OnlyIn(Dist.CLIENT)
    static SubtitleStyleConfig dimCardStyle(String color) {
        SubtitleStyleConfig style = new SubtitleStyleConfig();
        style.setType(TYPE_DIM_CARD);
        FontConfig font = style.getFont();
        font.setSource(FontSource.GAME_NATIVE);
        font.setSize(26);
        font.setColor(color);
        font.setGlow(false);
        font.setShadow(false);

        LayoutConfig layout = style.getLayout();
        layout.setAnchor(Anchor.CENTER);
        layout.setOffsetX(0);
        layout.setOffsetY(0);
        layout.setLineSpacing(8);

        AnimationConfig entry = style.getEntryAnimation();
        entry.setPreset("fade_in");
        entry.setDuration(500);
        AnimationConfig exit = style.getExitAnimation();
        exit.setPreset("fade_out");
        exit.setDuration(600);

        style.setPerLineDuration(0);
        style.setInterruptMode(SubtitleStyleConfig.InterruptMode.IMMEDIATE_CLEAR);
        return style;
    }

    /**
     * 以专属颜色重注册维度卡样式（各维度 CG 触发维度卡前调用）。
     * 同一时刻只有一场维度 CG 在播，实例已捕获样式对象，重注册互不影响。
     */
    @OnlyIn(Dist.CLIENT)
    static void registerDimCardStyle(String color) {
        try {
            SubtitleAPI.registerStyle(dimCardStyle(color));
        } catch (Throwable t) {
            LOGGER.warn("[Cutscene] register dim card style failed: {}", t.toString());
        }
    }

    /** 章节标题卡：屏幕居中，14px 金色，0.9s 淡入 / 0.9s 淡出。 */
    @OnlyIn(Dist.CLIENT)
    static SubtitleStyleConfig titleStyle() {
        SubtitleStyleConfig style = new SubtitleStyleConfig();
        style.setType(TYPE_TITLE);
        FontConfig font = style.getFont();
        font.setSource(FontSource.GAME_NATIVE);
        font.setSize(14);
        // 章节标题卡只保留辉光（glow），去掉原生投影（shadow）：
        // 原生 drawString(shadow=true) 会把整行文字再偏移 (1,1) 画一遍深色副本，
        // 与 glow 的彩色光晕叠加后产生「重影 / 双重字」；去掉 shadow 后仅剩辉光描边，干净无重影。
        font.setColor("#FFD45C");
        font.setGlow(true);
        font.setGlowColor("#FFD45C");
        font.setGlowRadius(3);

        LayoutConfig layout = style.getLayout();
        layout.setAnchor(Anchor.CENTER);
        layout.setOffsetX(0);
        layout.setOffsetY(0);
        layout.setLineSpacing(6);

        AnimationConfig entry = style.getEntryAnimation();
        entry.setPreset("fade_in");
        entry.setDuration(900);
        AnimationConfig exit = style.getExitAnimation();
        exit.setPreset("fade_out");
        exit.setDuration(900);

        style.setPerLineDuration(0);
        style.setInterruptMode(SubtitleStyleConfig.InterruptMode.FADE_OUT);
        return style;
    }

    /**
     * 台词 / 旁白层：底部 actionbar 位置上移 4.8% 屏高，9px，0.6s 上浮入场 / 1.2s 淡出。
     * 台词与旁白仅颜色不同，布局完全一致（旁白经逐句 typeOverride 切入）。
     */
    @OnlyIn(Dist.CLIENT)
    static SubtitleStyleConfig dialogueStyle(String type, String color) {
        SubtitleStyleConfig style = new SubtitleStyleConfig();
        style.setType(type);
        FontConfig font = style.getFont();
        font.setSource(FontSource.GAME_NATIVE);
        font.setSize(9);
        font.setColor(color);
        font.setShadow(true);

        LayoutConfig layout = style.getLayout();
        layout.setAnchor(Anchor.BOTTOM_CENTER);
        layout.setOffsetY(actionbarOffsetY());
        layout.setLineSpacing(4);

        // 纯淡入（不做位移），避免「出现时上跳一下」的闪动；退场短促，避免相邻字幕重叠成重影。
        AnimationConfig entry = style.getEntryAnimation();
        entry.setPreset("fade_in");
        entry.setDuration(250);
        AnimationConfig exit = style.getExitAnimation();
        exit.setPreset("fade_out");
        exit.setDuration(220);

        style.setPerLineDuration(0);
        style.setInterruptMode(SubtitleStyleConfig.InterruptMode.FADE_OUT);
        return style;
    }

    /** 歌词层（左侧竖排·垂直居中）：安全白正文蓝阴影，15px，0.6s 淡入 / 0.9s 淡出。 */
    @OnlyIn(Dist.CLIENT)
    static SubtitleStyleConfig lyricStyle() {
        return lyricStyle(TYPE_LYRIC, 15, WHITE_SAFE, 4);
    }

    /**
     * 歌词层通用构建：左侧竖排（VERTICAL_LEFT + CENTER_LEFT），letterSpacing 为竖排字间距。
     * 字体使用 GAME_NATIVE（与对话层同源，竖排逐字绘制稳定可靠；早期版本用 BUILTIN TTF 在
     * VERTICAL_LEFT 下逐字绘制异常导致整列不显示，故改回原生字体）。
     *
     * <p>类型由参数显式指定，不再由颜色字符串反推：旧实现用
     * {@code color.equals("#FFFFFF") ? TYPE_LYRIC : TYPE_LYRIC_SOFT} 区分主歌词与轻调，
     * 一旦把主歌词白色换成 {@link #WHITE_SAFE} 就会把所有歌词都注册成 soft 类型，导致
     * TYPE_LYRIC 样式缺失、歌词轨整体回退默认白字。</p>
     */
    @OnlyIn(Dist.CLIENT)
    static SubtitleStyleConfig lyricStyle(String type, int size, String color, int letterSpacing) {
        SubtitleStyleConfig style = new SubtitleStyleConfig();
        style.setType(type);
        FontConfig font = style.getFont();
        font.setSource(FontSource.GAME_NATIVE);
        font.setSize(size);
        font.setColor(color);
        font.setShadow(true);

        LayoutConfig layout = style.getLayout();
        layout.setMode(sfmod.cinematic_subtitles.config.LayoutMode.VERTICAL_LEFT);
        // 竖排文字以 CENTER_LEFT 垂直居中：整列在屏幕左缘垂直居中显示，长句上下均分溢出，
        // 不会再从固定 y=80 一路垂到屏幕底边（1.6.8 修复：原 TOP_LEFT+offsetY=80 在手机横屏
        // GUI 高度 ~250 时，11 字长句整列直接贴底、与触控按键重叠）。
        layout.setAnchor(Anchor.CENTER_LEFT);
        layout.setOffsetX(24);
        layout.setOffsetY(0);
        layout.setLineSpacing(6);        // 列间距（多行同时出现时的第二列位置）
        layout.setCharSpacing(letterSpacing);

        AnimationConfig entry = style.getEntryAnimation();
        entry.setPreset("fade_in");
        entry.setDuration(600);
        AnimationConfig exit = style.getExitAnimation();
        exit.setPreset("fade_out");
        exit.setDuration(900);

        style.setPerLineDuration(0);
        style.setInterruptMode(SubtitleStyleConfig.InterruptMode.FADE_OUT);
        return style;
    }

    /** 歌词·轻调：更小（13px）略淡（#D6DCFF），字间距略松。浅蓝非纯白，不受 -1 哨兵影响。 */
    @OnlyIn(Dist.CLIENT)
    static SubtitleStyleConfig lyricSoftStyle() {
        return lyricStyle(TYPE_LYRIC_SOFT, 13, "#D6DCFF", 5);
    }

    /** plot1cg 主标题：顶部 26% 处居中，32px 金色 + 辉光，1s 淡入 / 2s 淡出（117.4→119.4 渐隐）。 */
    @OnlyIn(Dist.CLIENT)
    static SubtitleStyleConfig titleMainStyle() {
        SubtitleStyleConfig style = new SubtitleStyleConfig();
        style.setType(TYPE_TITLE_MAIN);
        FontConfig font = style.getFont();
        font.setSource(FontSource.GAME_NATIVE);
        font.setSize(32);
        // 章节主标题：去掉原生投影（同 titleStyle 说明），保留辉光
        font.setColor("#FFD45C");
        font.setGlow(true);
        font.setGlowColor("#FFD45C");
        font.setGlowRadius(4);

        LayoutConfig layout = style.getLayout();
        layout.setAnchor(Anchor.CENTER);
        layout.setOffsetX(0);
        // 垂直居中再上移 24% 屏高 → 文本块落在顶部 26% 附近
        layout.setOffsetY(-(int) Math.round(MC.getWindow().getGuiScaledHeight() * 0.24));
        layout.setLineSpacing(8);

        AnimationConfig entry = style.getEntryAnimation();
        entry.setPreset("fade_in");
        entry.setDuration(1000);
        AnimationConfig exit = style.getExitAnimation();
        exit.setPreset("fade_out");
        exit.setDuration(2000);

        style.setPerLineDuration(0);
        style.setInterruptMode(SubtitleStyleConfig.InterruptMode.FADE_OUT);
        applyFxTier(style, FxKind.TITLE);
        return style;
    }

    /**
     * plot1cg 副标题·章节名 / BOSS 名幕：屏幕正中。
     * 2.4.7 按视觉偏好 boss_title 旋钮分三态：
     * hud=炫酷 HUD（34px、宽字距、青蓝强辉光，借鉴 The Shooting Star 的放大+包络观感）、
     * glow=标准（26px 白字辉光，原样）、native=原生（26px 白字、无 glow/无描边）。
     */
    @OnlyIn(Dist.CLIENT)
    static SubtitleStyleConfig titleNameStyle() {
        SubtitleStyleConfig style = new SubtitleStyleConfig();
        style.setType(TYPE_TITLE_NAME);
        FontConfig font = style.getFont();
        font.setSource(FontSource.GAME_NATIVE);
        // 2.5.0：subtitle_fx 优先决定基础态——ultra 炫酷底 / low 原生纯色 /
        // medium 沿用 boss_title 细调旋钮（保留玩家已设的 hud/glow/native）。
        // 2.8.10：光敏模式下字幕 FX 固定 low（仅颜色 / 低频淡入淡出，无流星/故障闪烁）。
        String fx = VisualConfig.effectiveSubtitleFx();
        boolean fxUltra = "ultra".equalsIgnoreCase(fx);
        boolean fxLow = "low".equalsIgnoreCase(fx);
        String titleMode = VisualConfig.knobValue(VisualConfig.BOSS_TITLE);
        boolean hud = "hud".equalsIgnoreCase(titleMode);
        boolean nativeMode = "native".equalsIgnoreCase(titleMode);

        if (fxLow || (nativeMode && !fxUltra)) {
            // 轻量 / 原生：纯色无辉光
            font.setSize(26);
            font.setColor(WHITE_SAFE);
            font.setGlow(false);
            font.setShadow(false);
        } else if (fxUltra || hud) {
            // 极致 / HUD：青蓝强辉光大字号（fx 段还会叠流星 + 呼吸辉光）
            font.setSize(34);
            font.setColor("#DFF1FF");
            font.setGlow(true);
            font.setGlowColor("#8BE9FD");
            font.setGlowRadius(5);
        } else {
            font.setSize(26);
            font.setColor(WHITE_SAFE);
            font.setGlow(true);
            font.setGlowColor(WHITE_SAFE);
            font.setGlowRadius(3);
        }

        LayoutConfig layout = style.getLayout();
        layout.setAnchor(Anchor.CENTER);
        layout.setOffsetX(0);
        layout.setOffsetY(0);
        layout.setLineSpacing(8);
        // 炫酷 HUD 态加宽字距（QuasarHud.spaced 观感），其余保持标准
        layout.setCharSpacing((fxUltra || hud) ? 4 : 0);

        AnimationConfig entry = style.getEntryAnimation();
        entry.setPreset("fade_in");
        entry.setDuration(1000);
        AnimationConfig exit = style.getExitAnimation();
        exit.setPreset("fade_out");
        exit.setDuration(2000);

        style.setPerLineDuration(0);
        style.setInterruptMode(SubtitleStyleConfig.InterruptMode.FADE_OUT);
        applyFxTier(style, FxKind.BOSS);
        return style;
    }

    /** plot1cg 虚弱台词：与台词同位置，8px 暗金（#E3C063）、加字距。 */
    @OnlyIn(Dist.CLIENT)
    static SubtitleStyleConfig dialogueWeakStyle() {
        SubtitleStyleConfig style = dialogueStyle(TYPE_DIALOGUE_WEAK, "#E3C063");
        style.getFont().setSize(8);
        style.getLayout().setCharSpacing(1);
        return style;
    }

    /**
     * plot4cg 先驱者锚点台词：布局与全局台词完全一致，仅基础色改为蓝灰 {@code #B8C4E3}。
     *
     * <p>基础色即行内 {@code {-end}} 的还原目标：main.sfst 里的
     * {@code {#924EC7}招魂坛{-end}} 高亮结束后会落回蓝灰，而不是全局金色。
     * 系统故障行 / 弱断语走各自的 {@link #systemBrokenStyle()} / {@link #dialogueWeakStyle()}，
     * 不受本样式影响。</p>
     */
    @OnlyIn(Dist.CLIENT)
    static SubtitleStyleConfig dialoguePlot4Style() {
        return dialogueStyle(TYPE_DIALOGUE_PLOT4, "#B8C4E3");
    }

    /**
     * plot4cg 故障系统行（2.3.4 重构：<b>上部系统弹窗位</b>）：
     * 2.4.6：顶部居中下移约 18% 屏高（原 14%，再往下挪一点），字号在 18px 基础上
     * 缩小 10% → 16px（字距同比例收回）。青色发光（#8BE9FD），入场 / 退场均为
     * {@code glitch} 抖动（机械日志 / 乱码专用），并叠加<b>常驻震动</b>直到该句消失。
     *
     * <p>2.3.4 起本类型<b>只绑定先驱者第一人称幕布</b>（{@code SubtitleAPI.bindTypeToScreen}），
     * 污秽之地实景段等其他幕布不渲染系统弹窗，切回 FP 段无缝接上。</p>
     *
     * <p>后端 0.2.3 起支持 {@code idle_animation}：整句停留期间以 elapsed 为输入逐帧求值
     * 偏移，与 entry / exit 相互独立。二者叠加 = 进出 glitch + 全程持续抖动。</p>
     */
    @OnlyIn(Dist.CLIENT)
    static SubtitleStyleConfig systemBrokenStyle() {
        SubtitleStyleConfig style = dialogueStyle(TYPE_SYSTEM_BROKEN, "#8BE9FD");
        style.getFont().setGlow(true);
        style.getFont().setGlowColor("#8BE9FD");
        style.getFont().setGlowRadius(2);
        // 2.4.6：字号 18px 缩小 10% → 16px，字距同比例收回
        style.getFont().setSize(16);
        style.getLayout().setCharSpacing(1);
        // 2.4.6：位置从底部台词位改到上部弹窗位——顶部居中、向下约 18% 屏高（原 14%）
        style.getLayout().setAnchor(Anchor.TOP_CENTER);
        style.getLayout().setOffsetX(0);
        style.getLayout().setOffsetY(
                Math.round(MC.getWindow().getGuiScaledHeight() * 0.18F));
        AnimationConfig entry = style.getEntryAnimation();
        entry.setPreset("glitch");
        entry.setDuration(350);
        AnimationConfig exit = style.getExitAnimation();
        exit.setPreset("glitch");
        exit.setDuration(300);

        // 2.2.8：后端为强依赖（>=0.2.5），IdleAnimationConfig 必然存在，直接使用持续抖动。
        IdleAnimationConfig idle = new IdleAnimationConfig();
        idle.setPreset(IdleAnimationConfig.Preset.SHAKE);
        idle.setAmplitudeX(2.5F);   // 16px 字体：按比例放大，幅度过大仍会糊成一片
        idle.setAmplitudeY(1.2F);
        idle.setSpeed(9.0F);        // 每秒 9 个抖动周期，机械乱码感
        style.setIdleAnimation(idle);

        // 2.4.9：glow 及以上档，系统故障行叠加后端现成的 shader 版故障字体特效。
        // 轻量档(plain) sed 保持基础 glitch 出入场+抖动，不挂 fontFx。
        applyFxTier(style, FxKind.SYSTEM);
        return style;
    }

    // ==================== 2.4.9 字幕特效分级 ====================

    /** 特效应用目标：主标题 / BOSS 名幕 / 系统故障行。 */
    private enum FxKind { TITLE, BOSS, SYSTEM }

    /**
     * 按 subtitle_fx 旋钮 + 后端能力探测给样式叠加字体特效。
     * 全部走 {@link SubtitleFxBridge} 反射；后端不支持（旧 1.0.2）时全部 no-op，
     * 样式保持调用前的 2.4.8 基础状态。
     *
     * @param style 目标样式（调用前已设好 glow / 出入场 / idle 等基础字段）
     * @param kind  目标类别，决定挂哪种 fontFx
     */
    @OnlyIn(Dist.CLIENT)
    private static void applyFxTier(SubtitleStyleConfig style, FxKind kind) {
        if (!SubtitleFxBridge.available()) {
            return; // 旧后端：保持基础效果，什么都不加
        }
        // 2.8.10：光敏模式下字幕 FX 固定 low（仅颜色 / 低频淡入淡出，无流星/故障闪烁）。
        String fx = VisualConfig.effectiveSubtitleFx();
        boolean ultra = "ultra".equalsIgnoreCase(fx);
        boolean medium = "medium".equalsIgnoreCase(fx);

        if (ultra) {
            if (kind == FxKind.SYSTEM) {
                // 系统故障行：shader 故障字体 + 稀疏噪点粒子（字幕层，非世界 framebuffer）
                SubtitleFxBridge.setFontFx(style, "glitch_shift_shader");
                SubtitleFxBridge.setParticles(style, "#8BE9FD", 6, 1.6, true);
            } else if (kind == FxKind.BOSS) {
                // BOSS 名幕：金色流星划入 + 青蓝呼吸辉光 + 放大回弹包络
                SubtitleFxBridge.setFontFx(style, "shooting_star_gold");
                SubtitleFxBridge.setGlowEffect(style, "#8BE9FD", 6, 1.6, 1600, 0.55, 1.15);
                SubtitleFxBridge.setKeyframes(style,
                        "0@0,0,0.72,0,0;0.55@0,0,1.12,0,1;1@0,0,1,0,1");
            } else {
                // 主标题：流星划入（默认角度）+ 金色呼吸辉光 + 轻微放大包络
                SubtitleFxBridge.setFontFx(style, "shooting_star");
                SubtitleFxBridge.setGlowEffect(style, "#FFD45C", 5, 1.4, 1800, 0.6, 1.1);
                SubtitleFxBridge.setKeyframes(style,
                        "0@0,0,0.8,0,0;0.5@0,0,1.08,0,1;1@0,0,1,0,1");
            }
        } else if (medium && kind == FxKind.SYSTEM) {
            // 中配：系统故障行也享受 shader 故障字体（用户确认 medium 及以上），但不加粒子
            SubtitleFxBridge.setFontFx(style, "glitch_shift_mild");
        }
        // low / 其余：不加 fontFx，保持调用前的基础 glow + 出入场动画
    }

    /**
     * 底部锚点 offsetY（负值 = 向上）：字幕块底边落在 actionbar 文本底边，
     * 再上移 4.8% 屏高（与 GUI 缩放无关的比例偏移）。
     */
    @OnlyIn(Dist.CLIENT)
    private static int actionbarOffsetY() {
        int guiScaledHeight = MC.getWindow().getGuiScaledHeight();
        int lift = Math.round(ACTIONBAR_LIFT_RATIO * guiScaledHeight);
        return -(ACTIONBAR_TEXT_BOTTOM + lift);
    }

    private static String currentLanguage() {
        try {
            return MC.getLanguageManager().getSelected();
        } catch (Throwable ignored) {
            return "en_us";
        }
    }

    /** 显示主题曲歌词字幕的语言（中文系）。英文、日文等非中文版本以英文主题曲播放，不叠加歌词字幕。 */
    private static final Set<String> LYRIC_LANGUAGES = Set.of("zh_cn", "zh_tw", "lzh");

    /** 中文系语言（简体/繁体/文言文及其 zh_* 变体）——使用中文版主题曲 + 中文竖排歌词。 */
    static boolean isChineseFamilyLanguage() {
        String lang = currentLanguage();
        if (LYRIC_LANGUAGES.contains(lang)) {
            return true;
        }
        int u = lang.indexOf('_');
        return u > 0 && LYRIC_LANGUAGES.contains(lang.substring(0, u));
    }

    /**
     * 是否显示主题曲歌词字幕。
     *
     * <p>仅中文系语言（zh_cn / zh_tw / lzh）随《暗影笼罩》中文版显示中文歌词；
     * 英文、日文等非中文语言版本按设计<b>不叠加歌词字幕</b>（玩家对白台词字幕仍由各自语言轨正常显示）。</p>
     */
    public static boolean shouldShowLyrics() {
        return isChineseFamilyLanguage();
    }

    /**
     * 后端（cinematic_subtitles）是否可用。
     *
     * <p>2.2.8：后端为强依赖（{@code mandatory=true, versionRange=[0.2.5,)}），缺失或版本过低
     * 时 Forge 在加载期直接拒绝启动，运行到此必然可用。保留本方法（恒 {@code true}）仅为兼容
     * 各 CutsceneClient 现有调用点，源码无需改动；原探测缓存与 actionbar 降级均已移除。</p>
     */
    static boolean isBackendAvailable() {
        return true;
    }
}
