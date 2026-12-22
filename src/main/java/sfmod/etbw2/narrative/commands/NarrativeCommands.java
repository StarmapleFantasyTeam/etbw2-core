package sfmod.etbw2.narrative.commands;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.cutscene.CutsceneConfig;
import sfmod.etbw2.narrative.cutscene.DoomStarTimeline;
import sfmod.etbw2.narrative.cutscene.FxQuality;
import sfmod.etbw2.narrative.cutscene.Plot2Timeline;
import sfmod.etbw2.narrative.cutscene.Plot3Timeline;
import sfmod.etbw2.narrative.network.EdAbortPacket;
import sfmod.etbw2.narrative.network.EdStartPacket;
import sfmod.etbw2.narrative.network.NarrativePackets;
import sfmod.etbw2.narrative.network.OpenVisualScreenPacket;
import sfmod.etbw2.narrative.network.SetEffectLevelPacket;
import sfmod.etbw2.narrative.network.SetCrossDimExperimentPacket;
import sfmod.etbw2.narrative.network.SetPhotosensitivePacket;
import sfmod.etbw2.narrative.network.SubtitleStopPacket;
import sfmod.etbw2.narrative.network.SubtitleTablePacket;
import sfmod.etbw2.narrative.server.CutsceneTestManager;
import sfmod.etbw2.narrative.server.DoomStarCgState;
import sfmod.etbw2.narrative.server.DoomStarCutsceneHandler;
import sfmod.etbw2.narrative.server.ForestCgState;
import sfmod.etbw2.narrative.server.ForestCutsceneHandler;
import sfmod.etbw2.narrative.server.Plot1cgState;
import sfmod.etbw2.narrative.server.Plot2CgState;
import sfmod.etbw2.narrative.server.Plot2CutsceneHandler;
import sfmod.etbw2.narrative.server.ShadowWalkerGuidanceState;
import sfmod.etbw2.narrative.server.Plot3CgState;
import sfmod.etbw2.narrative.server.Plot3CutsceneHandler;
import sfmod.etbw2.narrative.server.QueenBeeCutsceneHandler;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.annotation.Nullable;

/**
 * 叙事过场命令（服务端）：
 *
 * <pre>
 * /etbw2narrative subtitle play &lt;targets&gt; &lt;base64Payload&gt; &lt;suppressSeconds&gt;
 * /etbw2narrative subtitle stop &lt;targets&gt; &lt;type|all&gt;
 * /etbw2 play_cg &lt;plot1cg|forestcg&gt;
 * /etbw2 strobe_light_reduce &lt;true|false&gt;   (2.8.11 光敏模式：削减高频闪烁)
 * </pre>
 *
 * <p>cinematic_subtitles 是纯客户端模组、没有任何服务端命令入口，KubeJS 剧情脚本
 * （如蜂后 plot1 过场）通过本命令把多语言字幕表推送到指定玩家：</p>
 * <ul>
 *   <li>{@code base64Payload}：base64 编码的 JSON 字幕表（JSON 里的引号/反斜杠会被
 *       Brigadier 转义损坏，base64 是唯一可靠传输方式）；</li>
 *   <li>{@code suppressSeconds}：客户端在该秒数内压制原版 BGM 并暂停本模组配乐调度。</li>
 * </ul>
 *
 * <p>{@code /etbw2 play_cg}：触发一场运镜测试，用于验证分镜运镜与字幕效果。
 * <b>2.8.1 起默认 {@code quick=false}</b>——测试走真实选址 / 传送 / 正式脚本，
 * 分镜与布景与正式演出对齐（此前只有显式传 {@code false} 才走该路径）；
 * 显式 {@code true} 则以当前坐标做纯运镜快速预览。长按空格即刻结束（右下角常驻
 * 测试提示）。玩家已在演出 / 测试中时拒绝执行。</p>
 *
 * <p>payload JSON 结构：</p>
 * <pre>
 * {
 *   "id": "qb_plot1_dialogue",
 *   "type": "etbw2_narrative_dialogue",
 *   "tracks": {
 *     "zh_cn": [ {"s": 3.4, "e": 7.6, "t": "台词文本", "o": "etbw2_narrative_narrator"} ]
 *   }
 * }
 * </pre>
 * 其中 {@code o}（可选）为该句的逐句样式覆盖类型。
 */
@Mod.EventBusSubscriber(modid = Etbw2Narrative.MOD_ID)
public final class NarrativeCommands {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    /** payload 缺失 type 时的兜底字幕类型。 */
    private static final String DEFAULT_TYPE = "etbw2_narrative_dialogue";

    private static final int MAX_SUPPRESS_SECONDS = 600;

    private NarrativeCommands() {
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        // 2.5.2：etbw2narrative 与 etbw2 双前缀通用——公共子树（play_cg / reset_cg(=remove_cg)
        // / visual / effect_level）抽成独立节点方法，两根各自拿全新实例注册，
        // 与整合包主模组可能存在的 /etbw2 根指令共用字面量（Brigadier 自动合并子节点）。
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("etbw2narrative")
                .requires(src -> src.hasPermission(2))
                .then(Commands.literal("subtitle")
                        .then(Commands.literal("play")
                                .then(Commands.argument("targets", EntityArgument.players())
                                        .then(Commands.argument("payload", StringArgumentType.string())
                                                .then(Commands.argument("suppress", IntegerArgumentType.integer(0, MAX_SUPPRESS_SECONDS))
                                                        .executes(ctx -> {
                                                            int suppress = IntegerArgumentType.getInteger(ctx, "suppress");
                                                            String payload = StringArgumentType.getString(ctx, "payload");
                                                            SubtitleTablePacket packet = parsePayload(payload, suppress);
                                                            if (packet == null) {
                                                                ctx.getSource().sendFailure(
                                                                        Component.literal("[etbw2_narrative] invalid subtitle payload (bad base64 / JSON / structure)"));
                                                                return 0;
                                                            }
                                                            for (ServerPlayer player : EntityArgument.getPlayers(ctx, "targets")) {
                                                                NarrativePackets.INSTANCE.send(
                                                                        PacketDistributor.PLAYER.with(() -> player), packet);
                                                            }
                                                            return 1;
                                                        })))))
                        .then(Commands.literal("stop")
                                .then(Commands.argument("targets", EntityArgument.players())
                                        .then(Commands.argument("type", StringArgumentType.word())
                                                .executes(ctx -> {
                                                    String type = StringArgumentType.getString(ctx, "type");
                                                    SubtitleStopPacket packet = new SubtitleStopPacket(type);
                                                    for (ServerPlayer player : EntityArgument.getPlayers(ctx, "targets")) {
                                                        NarrativePackets.INSTANCE.send(
                                                                PacketDistributor.PLAYER.with(() -> player), packet);
                                                    }
                                                    return 1;
                                                })))));
        root.then(playCgNode());
        root.then(playEdNode());
        root.then(resetCgNode("reset_cg"));
        root.then(resetCgNode("remove_cg"));   // 2.5.2：remove_cg 别名（同一处理器）
        root.then(visualNode());
        root.then(effectLevelNode());
        root.then(crossDimNode());
        root.then(strobeLightReduceNode());
        event.getDispatcher().register(root);

        try {
            LiteralArgumentBuilder<CommandSourceStack> etbw2Root = Commands.literal("etbw2")
                    .requires(src -> src.hasPermission(2));
            etbw2Root.then(playCgNode());
            etbw2Root.then(playEdNode());
            etbw2Root.then(resetCgNode("reset_cg"));
            etbw2Root.then(resetCgNode("remove_cg"));
            etbw2Root.then(visualNode());
            etbw2Root.then(effectLevelNode());
            etbw2Root.then(crossDimNode());
            etbw2Root.then(strobeLightReduceNode());
            event.getDispatcher().register(etbw2Root);
        } catch (Throwable t) {
            LOGGER.warn("[play_cg] command registration skipped (conflict?): {}", t.toString());
        }
    }

    // ------------------------------------------------------------------
    // 2.5.2：公共命令子树（etbw2 / etbw2narrative 双前缀共享）
    // 每次调用都返回全新 builder 实例——同一个 Brigadier 节点不能挂在两棵树上。
    // ------------------------------------------------------------------

    /** {@code play_cg <cg> [quick]}：以当前坐标触发运镜测试。 */
    private static LiteralArgumentBuilder<CommandSourceStack> playCgNode() {
        return Commands.literal("play_cg")
                .then(Commands.argument("cg", StringArgumentType.word())
                        .suggests((ctx, builder) -> {
                            builder.suggest(Etbw2Narrative.CG_PLOT1);
                            builder.suggest(Etbw2Narrative.CG_FOREST);
                            builder.suggest(Etbw2Narrative.CG_DOOMSTAR);
                            builder.suggest(Etbw2Narrative.CG_PLOT2);
                            builder.suggest(Etbw2Narrative.CG_PLOT3);
                            builder.suggest(Etbw2Narrative.CG_PROLOGUE);
                            builder.suggest(Etbw2Narrative.CG_PLOT4);
                            builder.suggest(Etbw2Narrative.CG_HYDE);
                            builder.suggest(Etbw2Narrative.CG_REDKNIGHT);
                            builder.suggest(Etbw2Narrative.CG_PLOT5);
                            builder.suggest(Etbw2Narrative.CG_PLOT6);
                            builder.suggest(Etbw2Narrative.CG_END);
                            builder.suggest(Etbw2Narrative.CG_GLOWSHROOM);
                            builder.suggest(Etbw2Narrative.CG_SCULK);
                            builder.suggest(Etbw2Narrative.CG_ARCANMIRA);
                            builder.suggest(Etbw2Narrative.CG_ENDER_GUARDER_SPAWN);
                            builder.suggest(Etbw2Narrative.CG_OPENING_ENDER_PORTAL);
                            for (String s : Etbw2Narrative.CG_V3_STUBS) {
                                builder.suggest(s);  // v3 占位 CG（2026-12-11 实装后为 C 类轻演出占位）
                            }
                            return builder.buildFuture();
                        })
                        .executes(ctx -> playCg(
                                ctx.getSource(),
                                StringArgumentType.getString(ctx, "cg"),
                                false))
                        .then(Commands.argument("quick", BoolArgumentType.bool())
                                .suggests((ctx, builder) -> {
                                    builder.suggest("true");
                                    builder.suggest("false");
                                    return builder.buildFuture();
                                })
                                .executes(ctx -> playCg(
                                        ctx.getSource(),
                                        StringArgumentType.getString(ctx, "cg"),
                                        BoolArgumentType.getBool(ctx, "quick")))));
    }

    /**
     * {@code play_ed <targets> [novideo]}：按目标选择器给一名/多名玩家触发 ED 片尾演出。
     * 片尾演出（ENDING）独立架构：宽幕瞬黑直上、字幕轨按语言加载、模组双语配乐。
     * 另提供 {@code play_ed stop <targets>} 中止。
     */
    private static LiteralArgumentBuilder<CommandSourceStack> playEdNode() {
        LiteralArgumentBuilder<CommandSourceStack> play = Commands.literal("play_ed")
                .then(Commands.argument("targets", EntityArgument.players())
                        .executes(ctx -> playEd(ctx.getSource(),
                                EntityArgument.getPlayers(ctx, "targets"), true))
                        .then(Commands.literal("novideo")
                                .executes(ctx -> playEd(ctx.getSource(),
                                        EntityArgument.getPlayers(ctx, "targets"), false))));
        return play.then(Commands.literal("stop")
                .then(Commands.argument("targets", EntityArgument.players())
                        .executes(ctx -> {
                            java.util.Collection<ServerPlayer> targets =
                                    EntityArgument.getPlayers(ctx, "targets");
                            for (ServerPlayer player : targets) {
                                NarrativePackets.INSTANCE.send(
                                        PacketDistributor.PLAYER.with(() -> player),
                                        new EdAbortPacket());
                            }
                            int count = targets.size();
                            ctx.getSource().sendSuccess(() -> Component.literal(
                                    "[etbw2] 已中止 " + count + " 名玩家的 ED 演出"), true);
                            return 1;
                        })));
    }

    private static int playEd(CommandSourceStack source, java.util.Collection<ServerPlayer> targets,
                              boolean video) {
        if (targets.isEmpty()) {
            source.sendFailure(Component.literal("[etbw2] 未选中任何玩家"));
            return 0;
        }
        EdStartPacket packet = new EdStartPacket(video);
        for (ServerPlayer player : targets) {
            NarrativePackets.INSTANCE.send(
                    PacketDistributor.PLAYER.with(() -> player), packet);
        }
        source.sendSuccess(() -> Component.literal(
                "[etbw2] ED 片尾演出已下发给 " + targets.size() + " 名玩家（长按 [空格] 跳过）"), true);
        LOGGER.info("[play_ed] sent to {} player(s), video={}", targets.size(), video);
        return 1;
    }

    /** {@code reset_cg / remove_cg <target>}：重置指定 CG 的「已播放」标记（两写法同一处理器）。 */
    private static LiteralArgumentBuilder<CommandSourceStack> resetCgNode(String literal) {
        return Commands.literal(literal)
                .then(Commands.argument("target", StringArgumentType.word())
                        .suggests((ctx, builder) -> {
                            builder.suggest(Etbw2Narrative.CG_PLOT1);
                            builder.suggest(Etbw2Narrative.CG_FOREST);
                            builder.suggest(Etbw2Narrative.CG_DOOMSTAR);
                            builder.suggest(Etbw2Narrative.CG_PLOT2);
                            builder.suggest(Etbw2Narrative.CG_PLOT3);
                            builder.suggest(Etbw2Narrative.CG_PROLOGUE);
                            builder.suggest(Etbw2Narrative.CG_PLOT4);
                            builder.suggest(Etbw2Narrative.CG_HYDE);
                            builder.suggest(Etbw2Narrative.CG_REDKNIGHT);
                            builder.suggest("all");
                            return builder.buildFuture();
                        })
                        .executes(ctx -> resetCg(
                                ctx.getSource(),
                                StringArgumentType.getString(ctx, "target"))));
    }

    /** {@code visual}：打开视觉偏好设置屏。 */
    private static LiteralArgumentBuilder<CommandSourceStack> visualNode() {
        return Commands.literal("visual")
                .executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    NarrativePackets.INSTANCE.send(
                            PacketDistributor.PLAYER.with(() -> player),
                            new OpenVisualScreenPacket());
                    ctx.getSource().sendSuccess(() -> Component.literal(
                            "[etbw2] 已打开视觉偏好设置"), true);
                    return 1;
                });
    }

    /**
     * {@code crossdim <on|off|ack|status>}：跨维度渲染实验开关（2.8.8）。
     * on/off/ack 发包给执行玩家写客户端配置；status 回命令说明（开关状态为客户端本地，
     * 由客户端会话日志 [crossdim-exp] 体现）。仅玩家可执行。
     */
    private static LiteralArgumentBuilder<CommandSourceStack> crossDimNode() {
        return Commands.literal("crossdim")
                .then(Commands.literal("on").executes(ctx -> crossDimToggle(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> crossDimToggle(ctx.getSource(), false)))
                .then(Commands.literal("ack").executes(ctx -> {
                    if (!(ctx.getSource().getEntity() instanceof ServerPlayer player)) {
                        ctx.getSource().sendFailure(Component.literal(
                                "[etbw2_narrative] crossdim ack 只能由玩家执行"));
                        return 0;
                    }
                    NarrativePackets.INSTANCE.send(
                            PacketDistributor.PLAYER.with(() -> player), SetCrossDimExperimentPacket.ack());
                    ctx.getSource().sendSuccess(() -> Component.literal(
                            "[etbw2_narrative] 已确认跨维度实验警告。"), true);
                    return 1;
                }))
                .then(Commands.literal("status").executes(ctx -> {
                    ctx.getSource().sendSuccess(() -> Component.literal(
                            "[etbw2_narrative] crossdim：实验开关为客户端本地配置，默认关闭。"
                                    + " on=开启（弹安全警告）/ off=关闭 / ack=确认警告。"
                                    + " 光影环境自动回退注入式；实际采用路径见客户端日志 [crossdim-exp]。"
                                    + " 当前值也可查看 config/etbw2_visual_config.json 的 crossDimExperiment 段。"), false);
                    return 1;
                }))
                .executes(ctx -> {
                    ctx.getSource().sendSuccess(() -> Component.literal(
                            "[etbw2_narrative] /etbw2 crossdim <on|off|ack|status> —— 跨维度渲染实验开关（危险，默认关）"), false);
                    return 1;
                });
    }

    /** crossdim on/off 处理器。 */
    private static int crossDimToggle(CommandSourceStack source, boolean on) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.literal(
                    "[etbw2_narrative] crossdim 只能由玩家执行（实验开关是客户端视觉配置）"));
            return 0;
        }
        NarrativePackets.INSTANCE.send(
                PacketDistributor.PLAYER.with(() -> player), new SetCrossDimExperimentPacket(on));
        source.sendSuccess(() -> Component.literal(
                "[etbw2_narrative] 跨维度实验开关已" + (on ? "开启（注意安全警告）" : "关闭")
                        + "；写入 config/etbw2_visual_config.json。"), true);
        LOGGER.info("[crossdim-exp] toggled to {} by {}", on, source.getTextName());
        return 1;
    }

    /**
     * 2.8.11：{@code strobe_light_reduce <true|false>} —— 光敏模式开关（削减高频闪烁）。
     *
     * <p>光敏模式权威字段定义在 core（{@code ViewSettings.photosensitive}），但 {@code /etbw2}
     * 命令根注册在叙事模组，故由叙事侧发包给执行玩家，客户端 VisualConfig.setPhotosensitive()
     * 写共享 JSON 并即时生效：叙事侧高频闪光类演出（GL 故障 / HUD 故障 / 字幕 FX / 结尾信号波 /
     * 白屏）按既有光敏分支降级；core 侧经 mtime 检测下一帧重载同一字段，光束边缘爆发等同步削减。
     * 稳态特效（粒子密度 / BOSS 名牌 / 光束本体 / 非闪光配乐）不受影响。</p>
     *
     * <p>与 {@code crossdim} / {@code effect_level} 一样是客户端视觉配置，仅玩家可执行；
     * 挂 {@code etbw2} / {@code etbw2narrative} 双根。省略布尔参数时回显用法与当前值提示。</p>
     */
    private static LiteralArgumentBuilder<CommandSourceStack> strobeLightReduceNode() {
        return Commands.literal("strobe_light_reduce")
                .then(Commands.argument("enabled", BoolArgumentType.bool())
                        .suggests((ctx, builder) -> {
                            builder.suggest("true");
                            builder.suggest("false");
                            return builder.buildFuture();
                        })
                        .executes(ctx -> strobeLightReduce(
                                ctx.getSource(), BoolArgumentType.getBool(ctx, "enabled"))))
                .executes(ctx -> {
                    ctx.getSource().sendSuccess(() -> Component.literal(
                            "[etbw2_narrative] /etbw2 strobe_light_reduce <true|false> —— 光敏模式"
                                    + "（削减高频闪烁：GL/HUD 故障、字幕 FX、信号波、白屏闪光、光束边缘爆发）。"
                                    + " true=开启 / false=关闭；当前值见 config/etbw2_visual_config.json 的 photosensitive 段。"), false);
                    return 1;
                });
    }

    /** strobe_light_reduce 处理器：发包给执行玩家写光敏模式，服务端仅回执（视觉配置为客户端本地）。 */
    private static int strobeLightReduce(CommandSourceStack source, boolean on) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.literal(
                    "[etbw2_narrative] strobe_light_reduce 只能由玩家执行（光敏模式是客户端视觉配置）"));
            return 0;
        }
        NarrativePackets.INSTANCE.send(
                PacketDistributor.PLAYER.with(() -> player), new SetPhotosensitivePacket(on));
        source.sendSuccess(() -> Component.literal(
                "[etbw2_narrative] 光敏模式已" + (on ? "开启（削减高频闪烁）" : "关闭（恢复完整特效）")
                        + "；已写入 config/etbw2_visual_config.json。"), true);
        LOGGER.info("[strobe_light_reduce] set to {} by {}", on, source.getTextName());
        return 1;
    }

    /**
     * {@code effect_level <ultra|medium|low>}：快捷切换特效级别（2.5.2 新增）。
     * 服务端校验后发 {@link SetEffectLevelPacket} 给执行玩家，客户端写盘并即时生效；
     * 单机/局域网下服务端粒子分级同步更新。兼容旧写法 balanced/lite/0/1/2/中文。
     */
    private static LiteralArgumentBuilder<CommandSourceStack> effectLevelNode() {
        return Commands.literal("effect_level")
                .then(Commands.argument("level", StringArgumentType.word())
                        .suggests((ctx, builder) -> {
                            builder.suggest("ultra");
                            builder.suggest("medium");
                            builder.suggest("low");
                            return builder.buildFuture();
                        })
                        .executes(ctx -> effectLevel(
                                ctx.getSource(),
                                StringArgumentType.getString(ctx, "level"))));
    }

    /** {@code effect_level} 处理器：严格校验三档名（含兼容别名），发包给客户端执行。 */
    private static int effectLevel(CommandSourceStack source, String raw) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.literal(
                    "[etbw2_narrative] effect_level 只能由玩家执行（特效级别是客户端视觉配置）"));
            return 0;
        }
        String s = raw.trim().toLowerCase(Locale.ROOT);
        FxQuality q;
        switch (s) {
            case "ultra", "extreme", "2", "极致" -> q = FxQuality.ULTRA;
            case "medium", "balanced", "1", "中配" -> q = FxQuality.MEDIUM;
            case "low", "lite", "light", "0", "轻量" -> q = FxQuality.LOW;
            default -> {
                source.sendFailure(Component.literal(
                        "[etbw2_narrative] 未知特效级别：'" + raw + "'（可选：ultra / medium / low）"));
                return 0;
            }
        }
        NarrativePackets.INSTANCE.send(
                PacketDistributor.PLAYER.with(() -> player), new SetEffectLevelPacket(q.id()));
        source.sendSuccess(() -> Component.literal(
                "[etbw2_narrative] 特效级别已切换为 " + q.id().toUpperCase(Locale.ROOT)
                        + "（已写入 config/etbw2_visual_config.json）"), true);
        LOGGER.info("[effect_level] switched to {} by {}", q.id(), source.getTextName());
        return 1;
    }

    /**
     * {@code /etbw2 play_cg <cg> [quick]}：以当前坐标触发一场运镜测试。
     * <p><b>2.8.1 起 {@code quick} 默认 {@code false}（完整模式）</b>：测试分镜/布景与正式
     * 演出对齐——默认即走真实选址、真实传送、正式脚本，避免 quick 虚拟点导致的画面错乱；
     * 需要纯运镜快速预览时显式传 {@code true}。</p>
     * <ul>
     *   <li>plot1cg：默认（false）走正式演出脚本——村庄选址 + 正午/暗影之日 + 预载门控；
     *       {@code true} 为纯运镜预览（虚拟点、零初始化）。</li>
     *   <li>plot2cg：默认（false）走现场定位模式——先切入剧情加载界面、寻找真实结构并真实
     *       传送玩家；{@code true} 跳过寻找、始终在玩家周围运镜、不显示加载提示。</li>
     *   <li>plot4cg：默认（false）走<b>实景完整模式</b>——实景专属加载界面（实时显示搜索
     *       污秽群系的半径/定位/预载进度），就绪后开播，台词段 24.5s 真实切出、41.5s 切回
     *       （与正式演出同一套状态机；无污秽群系的存档自动改用调试取景点兜底）；{@code true}
     *       为不带实景切镜的纯运镜预览。</li>
     * </ul>
     * 其他 CG 忽略此参数。
     *
     * @return Brigadier 结果码（1 = 成功，0 = 失败）
     */
    private static int playCg(CommandSourceStack source, String cgId, boolean quick) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.translatable("etbw2_narrative.command.play_cg.player_only"));
            return 0;
        }
        String cg = cgId.toLowerCase(Locale.ROOT);
        if (!Etbw2Narrative.CG_PLOT1.equals(cg)
                && !Etbw2Narrative.CG_FOREST.equals(cg)
                && !Etbw2Narrative.CG_DOOMSTAR.equals(cg)
                && !Etbw2Narrative.CG_PLOT2.equals(cg)
                && !Etbw2Narrative.CG_PLOT3.equals(cg)
                && !Etbw2Narrative.CG_PROLOGUE.equals(cg)
                && !Etbw2Narrative.CG_PLOT4.equals(cg)
                && !Etbw2Narrative.CG_HYDE.equals(cg)
                && !Etbw2Narrative.CG_REDKNIGHT.equals(cg)
                && !Etbw2Narrative.CG_PLOT5.equals(cg)
                && !Etbw2Narrative.CG_PLOT6.equals(cg)
                // 2.8.21：补齐「已实装正式客户端、但此前漏进校验白名单」的维度/守卫 CG。
                // 这些 CG 在 suggests 列表与客户端 CutsceneTestStartPacket 分发里都有专门
                // 实现（DimCg / EnderGuard / PortalActivation），此前仅因本校验遗漏被误判
                // "未知指令"（详见 §8.10）。isStubCg 仍覆盖纯占位 CG。
                && !Etbw2Narrative.CG_END.equals(cg)
                && !Etbw2Narrative.CG_GLOWSHROOM.equals(cg)
                && !Etbw2Narrative.CG_SCULK.equals(cg)
                && !Etbw2Narrative.CG_ARCANMIRA.equals(cg)
                && !Etbw2Narrative.CG_ENDER_GUARDER_SPAWN.equals(cg)
                && !Etbw2Narrative.CG_OPENING_ENDER_PORTAL.equals(cg)
                && !Etbw2Narrative.isStubCg(cg)) {
            source.sendFailure(Component.translatable("etbw2_narrative.command.play_cg.unknown", cgId));
            return 0;
        }
        if (QueenBeeCutsceneHandler.isRunningFor(player)
                || ForestCutsceneHandler.isRunningFor(player)
                || DoomStarCutsceneHandler.isRunningFor(player)
                || Plot2CutsceneHandler.isRunningFor(player)
                || Plot3CutsceneHandler.isRunningFor(player)
                || sfmod.etbw2.narrative.server.PrologueCutsceneHandler.isRunningFor(player)
                || sfmod.etbw2.narrative.server.Plot4CutsceneHandler.isRunningFor(player)
                || sfmod.etbw2.narrative.server.HydeCutsceneHandler.isRunningFor(player)
                || sfmod.etbw2.narrative.server.RedKnightCutsceneHandler.isRunningFor(player)
                || CutsceneTestManager.isActive(player)) {
            source.sendFailure(Component.translatable("etbw2_narrative.command.play_cg.already_active"));
            return 0;
        }
        int suppress;
        if (Etbw2Narrative.CG_FOREST.equals(cg)) {
            suppress = CutsceneConfig.FOREST_MUSIC_SUPPRESS_SECONDS.get();
        } else if (Etbw2Narrative.CG_DOOMSTAR.equals(cg)) {
            suppress = CutsceneConfig.DOOM_STAR_CG_MUSIC_SUPPRESS_SECONDS.get();
        } else if (Etbw2Narrative.CG_PLOT2.equals(cg)) {
            suppress = CutsceneConfig.PLOT2_MUSIC_SUPPRESS_SECONDS.get();
        } else if (Etbw2Narrative.CG_PLOT3.equals(cg)) {
            suppress = CutsceneConfig.PLOT3_MUSIC_SUPPRESS_SECONDS.get();
        } else if (Etbw2Narrative.CG_PROLOGUE.equals(cg)) {
            suppress = CutsceneConfig.PROLOGUE_MUSIC_SUPPRESS_SECONDS.get();
        } else if (Etbw2Narrative.CG_PLOT4.equals(cg)) {
            suppress = CutsceneConfig.PLOT4_MUSIC_SUPPRESS_SECONDS.get();
        } else if (Etbw2Narrative.CG_HYDE.equals(cg)) {
            suppress = CutsceneConfig.HYDE_MUSIC_SUPPRESS_SECONDS.get();
        } else if (Etbw2Narrative.CG_REDKNIGHT.equals(cg)) {
            suppress = CutsceneConfig.REDKNIGHT_MUSIC_SUPPRESS_SECONDS.get();
        } else if (Etbw2Narrative.CG_PLOT5.equals(cg)
                || Etbw2Narrative.CG_PLOT6.equals(cg)
                || Etbw2Narrative.isStubCg(cg)) {
            suppress = 0; // 占位 CG（含 v3 #10~#19）无自定义 BGM，不压制原版音乐
        } else {
            suppress = CutsceneConfig.MUSIC_SUPPRESS_SECONDS.get();
        }
        if (!CutsceneTestManager.start(player, cg, suppress, quick)) {
            source.sendFailure(Component.translatable("etbw2_narrative.command.play_cg.failed"));
            return 0;
        }
        source.sendSuccess(
                () -> Component.translatable("etbw2_narrative.command.play_cg.started", cg), false);
        return 1;
    }

    /**
     * {@code /etbw2 reset_cg <plot1cg|forestcg|doomstarcg|plot2cg|plot3cg|all>}：重置指定 CG 的
     * 「已播放」标记。被重置的 CG 在当前存档内的记录失效，下次同一存档到达同一节点可重新触发一次。
     * {@code all} 重置全部五类 CG。
     *
     * @return Brigadier 结果码（1 = 成功，0 = 失败）
     */
    private static int resetCg(CommandSourceStack source, String targetRaw) {
        MinecraftServer server = source.getServer();
        String target = targetRaw.toLowerCase(Locale.ROOT);

        if ("all".equals(target)) {
            Plot1cgState.get(server).reset();
            ForestCgState.get(server).reset();
            DoomStarCgState.get(server).reset();
            Plot2CgState.get(server).reset();
            Plot3CgState.get(server).reset();
            sfmod.etbw2.narrative.server.PrologueCgState.get(server).reset();
            sfmod.etbw2.narrative.server.Plot4CgState.get(server).reset();
            sfmod.etbw2.narrative.server.HydeCgState.get(server).reset();
            sfmod.etbw2.narrative.server.RedKnightCutsceneHandler.removeExistingNpc(server);
            sfmod.etbw2.narrative.server.RedKnightTruthCgState.get(server).reset();
            sfmod.etbw2.narrative.server.DimCgState.get(server).reset("all");
            source.sendSuccess(() -> Component.literal(
                    "[etbw2_narrative] 已重置全部 CG 的播放记录（下次到达节点可重新触发）"), true);
            LOGGER.info("[reset_cg] all CG flags reset by {}", source.getTextName());
            return 1;
        }

        Runnable reset = switch (target) {
            case Etbw2Narrative.CG_PLOT1 -> () -> Plot1cgState.get(server).reset();
            case Etbw2Narrative.CG_FOREST -> () -> ForestCgState.get(server).reset();
            case Etbw2Narrative.CG_DOOMSTAR -> () -> DoomStarCgState.get(server).reset();
            case Etbw2Narrative.CG_PLOT2 -> () -> Plot2CgState.get(server).reset();
            case Etbw2Narrative.CG_PLOT3 -> () -> Plot3CgState.get(server).reset();
            case Etbw2Narrative.CG_PROLOGUE -> () -> sfmod.etbw2.narrative.server.PrologueCgState.get(server).reset();
            case Etbw2Narrative.CG_PLOT4 -> () -> sfmod.etbw2.narrative.server.Plot4CgState.get(server).reset();
            case Etbw2Narrative.CG_HYDE -> () -> sfmod.etbw2.narrative.server.HydeCgState.get(server).reset();
            case Etbw2Narrative.CG_REDKNIGHT -> () -> {
                sfmod.etbw2.narrative.server.RedKnightCutsceneHandler.removeExistingNpc(server);
                sfmod.etbw2.narrative.server.RedKnightTruthCgState.get(server).reset();
            };
            case "swguidance" -> () -> ShadowWalkerGuidanceState.get(server).reset();
            // 2026-12-11 实装批次：维度首入 CG / 末影收尾 / plot5cg（DimCgState 统一存储）
            case Etbw2Narrative.CG_END, Etbw2Narrative.CG_GLOWSHROOM,
                 Etbw2Narrative.CG_SCULK, Etbw2Narrative.CG_ARCANMIRA,
                 Etbw2Narrative.CG_ENDER_GUARDER_SPAWN, Etbw2Narrative.CG_PLOT5 ->
                    () -> sfmod.etbw2.narrative.server.DimCgState.get(server).reset(target);
            default -> null;
        };

        if (reset == null) {
            source.sendFailure(Component.literal(
                    "[etbw2_narrative] 未知的 CG 注册名：'" + targetRaw
                            + "'（可选：plot1cg / forestcg / doomstarcg / plot2cg / plot3cg / plot4cg / hydecg / redknightcg / swguidance / all）"));
            return 0;
        }
        reset.run();        source.sendSuccess(() -> Component.literal(
                "[etbw2_narrative] 已重置 " + targetRaw + " 的播放记录（下次到达节点可重新触发）"), true);
        LOGGER.info("[reset_cg] {} flag reset by {}", target, source.getTextName());
        return 1;
    }

    /**
     * 解析 base64 JSON 字幕表；结构不合法时返回 null（命令报错，不发送任何包）。
     */
    @Nullable
    private static SubtitleTablePacket parsePayload(String base64, int suppressSeconds) {
        try {
            byte[] bytes = Base64.getDecoder().decode(base64.trim());
            String json = new String(bytes, StandardCharsets.UTF_8);
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();

            String tableId = optString(root, "id", "inline");
            String defaultType = optString(root, "type", DEFAULT_TYPE);

            JsonElement tracksEl = root.get("tracks");
            if (tracksEl == null || !tracksEl.isJsonObject()) {
                return null;
            }
            JsonObject tracksObj = tracksEl.getAsJsonObject();
            if (tracksObj.size() == 0) {
                return null;
            }

            Map<String, List<SubtitleTablePacket.Entry>> tracks = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> track : tracksObj.entrySet()) {
                String lang = track.getKey();
                JsonElement entriesEl = track.getValue();
                if (!entriesEl.isJsonArray()) {
                    return null;
                }
                JsonArray entriesArr = entriesEl.getAsJsonArray();
                List<SubtitleTablePacket.Entry> entries = new ArrayList<>(entriesArr.size());
                for (JsonElement entryEl : entriesArr) {
                    if (!entryEl.isJsonObject()) {
                        return null;
                    }
                    JsonObject entry = entryEl.getAsJsonObject();
                    double start = entry.has("s") ? entry.get("s").getAsDouble() : 0.0;
                    double end = entry.has("e") ? entry.get("e").getAsDouble() : start + 3.0;
                    String text = entry.has("t") ? entry.get("t").getAsString() : "";
                    String override = entry.has("o") && !entry.get("o").isJsonNull()
                            ? entry.get("o").getAsString() : null;
                    if (end < start) {
                        end = start;
                    }
                    entries.add(new SubtitleTablePacket.Entry(start, end, text, override));
                }
                // 显式保留空轨（如英文歌词轨为空 = 英文版不显示歌词）
                tracks.put(lang, entries);
            }

            return new SubtitleTablePacket(tableId, defaultType, tracks, suppressSeconds);
        } catch (Throwable t) {
            return null;
        }
    }

    private static String optString(JsonObject obj, String key, String fallback) {
        if (obj.has(key) && obj.get(key).isJsonPrimitive()) {
            return obj.get(key).getAsString();
        }
        return fallback;
    }
}
