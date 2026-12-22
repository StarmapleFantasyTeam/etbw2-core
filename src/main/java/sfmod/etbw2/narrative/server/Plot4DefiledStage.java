package sfmod.etbw2.narrative.server;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.network.PacketDistributor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.cutscene.CutsceneConfig;
import sfmod.etbw2.narrative.cutscene.Plot4Timeline;
import sfmod.etbw2.narrative.network.NarrativePackets;
import sfmod.etbw2.narrative.network.Plot4SceneTeleportPacket;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * plot4cg 污秽群系实景切镜（2.2.7 新增，软依赖 defiledlands）。
 *
 * <p>台词 24.5~41.5s 是「暗紫的污秽群系 / 招魂坛 / 悲伤人偶 / 悼亡者」——原本是
 * 空想台词配「扫向地平线」的空镜；本类把这段切到<b>真实存在的污秽群系</b>实拍。
 * 针对「传送过去满屏虚空慢慢加载」的实测痛点（低性能设备区块流送慢），完整复用
 * plot2cg v1.5.8 起验证过的范式：</p>
 *
 * <ol>
 *   <li><b>演出开始即选址</b>：渐进式 {@code findClosestBiome3d} 搜索最近的
 *       {@code #defiledlands:is_defiled} 群系（半径 256 → 512 → 配置值，分帧尝试
 *       不卡主线程，前两档结果被区块缓存复用）；</li>
 *   <li><b>初始化阶段全量预载 + 常驻保护（2.2.7 补全定案）</b>：找到选址后立即对
 *       取景点 3×3 与触发点/BOSS 侧 3×3 {@code setChunkForced} 常驻，并把半径 8
 *       （17×17）区块预生成到 FULL——全部在开播前的「加载中」阶段完成；</li>
 *   <li><b>中途硬切、零等待（2.2.7 补全定案）</b>：切出/切回不再有黑幕等待——
 *       区块数据已被服务端缓存+常驻，传送后即时下发流送，客户端硬切机位、
 *       恢复渲染即成画面（{@link Plot4Timeline#SCENE_OUT_DEADLINE} 底线仅防服务端异常）；
 *       镜头语言级别的黑幕由配置方单独点名，默认不加；</li>
 *   <li><b>兜底降级</b>：未装 defiledlands / 找不到群系 / 底线前区块仍未就绪 →
 *       整段实景自动放弃，沿用原 6 机位，演出完整性不受影响；</li>
 *   <li><b>BOSS 保活</b>：玩家离场期间对 BOSS 所在 3×3 区块常驻加载，防止区块卸载
 *       令 {@code boss.isRemoved()} 误判为「BOSS 丢失」而中止演出；收尾/跳过/异常中止
 *       一律先把玩家传回触发点（含退出切镜黑幕的通知包）。</li>
 * </ol>
 */
public final class Plot4DefiledStage {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    // ---- 选址/预载状态码（2.2.7 补全：供测试管理器转发客户端实景专属加载界面；
    //      public static final 编译期内联，客户端引用零运行时依赖）----
    /** 搜索中（arg = 当前搜索半径，格）。 */
    public static final int STATUS_SEARCH = 1;
    /** 已定位污秽群系，预载中。 */
    public static final int STATUS_LOCATED = 2;
    /** 2.2.7 补全（仅测试调试模式）：范围内找不到污秽群系，改用调试取景点走完全流程。 */
    public static final int STATUS_FALLBACK = 4;
    /** 2.2.7 补全：预布置中止（超时/玩家丢失/异常回收），客户端据此退出加载黑屏。 */
    public static final int STATUS_ABORT = 8;

    /**
     * 选址/预载状态回调（2.2.7 补全，仅测试完整模式由 CutsceneTestManager 注入，
     * 正式演出为 null）：把 SEARCH / LOCATED / FALLBACK 转发给客户端实景专属加载界面。
     */
    interface StatusListener {
        void onStatus(int code, int arg);
    }

    /** defiledlands 自带的污秽群系标签（data/defiledlands/tags/worldgen/biome/is_defiled.json，7 个群系）。 */
    private static final TagKey<Biome> DEFILED_TAG =
            TagKey.create(Registries.BIOME, new ResourceLocation("defiledlands", "is_defiled"));

    /** 取景点常驻加载半径（区块，3×3）：保证切出时脚下/机位周边必然就绪。 */
    private static final int ANCHOR_FORCE_RADIUS = 1;
    /**
     * 预载范围（区块半径 8，17×17 圆形）：全部 {@code setChunkForced} 常驻、由原版
     * 区块管线<b>异步</b>生成到 FULL（v2.2.7 补全 v2：不再主线程同步生成——远程全新
     * 区域单块可耗 1~2s，同步逐块生成曾把服务端 tick 拖死 3 分钟以上）。
     */
    private static final int PREPARE_RADIUS_CHUNKS = 8;
    /** 切出时等待取景点区块 FULL 的上限（tick，12s；超时放弃实景段）。 */
    private static final int OUT_WAIT_MAX_TICKS = 240;
    /** 渐进式搜索：两次尝试的间隔（tick）与各档半径上限（最大档取配置值）。 */
    private static final int SEARCH_ATTEMPT_INTERVAL_TICKS = 6;
    private static final int[] SEARCH_RADIUS_STEPS = {256, 512, Integer.MAX_VALUE};

    private enum Phase {SEARCH, PREPARE, MONITOR, FAILED, DONE}

    private final ServerLevel level;
    private final ServerPlayer player;
    /** 触发 BOSS（2.2.7 补全：测试完整模式无 BOSS，可为 null——跳过 BOSS 保活）。 */
    @Nullable
    private final Mob boss;
    private final CutsceneCameraRig camera;
    private final Vec3 savedPlayerPos;
    private final int searchRadius;
    /** 2.2.7 补全：调试模式（测试完整模式）——跳过启用检查，找不到群系时用调试取景点兜底。 */
    private final boolean debug;
    @Nullable
    private final StatusListener status;

    private Phase phase = Phase.SEARCH;
    private int searchCooldown;
    private int searchAttempt;

    @Nullable
    private Vec3 anchor;
    private ChunkPos anchorChunkPos = new ChunkPos(0, 0);
    private final List<ChunkPos> prepareQueue = new ArrayList<>();
    private int prepareCursor;
    /** 预载进度快照（锚点 3×3 已到 FULL 的块数，变化才推送，避免每 tick 刷包）。 */
    private int preloadProgress = -1;
    /** 已 setChunkForced 的区块（取景点预生成 + BOSS 保活），收尾统一归还。 */
    private final List<ChunkPos> forcedChunks = new ArrayList<>();
    /** 2.3.4 监控段：地形强推计数（MONITOR_PUSH_INTERVAL_TICKS 间隔）。 */
    private int monitorTicks;
    /** 2.3.9：SCENE 硬切前 2s 已把客户端区块缓存中心挪到实景区（一次性）。 */
    private boolean centerShifted;
    /** 2.3.9：客户端区块缓存中心已归还玩家（一次性；归还后不再向实景区推送）。 */
    private boolean centerRestored;
    /** 2.3.4：监控段地形强推间隔（tick，约 2s）。 */
    private static final int MONITOR_PUSH_INTERVAL_TICKS = 40;
    /** 2.3.4：CinematicRelay 强推半径（区块）——覆盖 SCENE 三分镜取景范围。 */
    private static final int PREPARE_RELAY_RADIUS = 5;

    Plot4DefiledStage(ServerLevel level, ServerPlayer player, Mob boss,
                      CutsceneCameraRig camera, Vec3 savedPlayerPos) {
        this(level, player, boss, camera, savedPlayerPos, false, null);
    }

    /** 2.2.7 补全：测试完整模式构造（boss 可为 null；debug=true 启用调试兜底与状态回调）。 */
    Plot4DefiledStage(ServerLevel level, ServerPlayer player, @Nullable Mob boss,
                      CutsceneCameraRig camera, Vec3 savedPlayerPos,
                      boolean debug, @Nullable StatusListener status) {
        this.level = level;
        this.player = player;
        this.boss = boss;
        this.camera = camera;
        this.savedPlayerPos = savedPlayerPos;
        this.debug = debug;
        this.status = status;
        int r = 1024;
        try {
            r = CutsceneConfig.PLOT4_DEFILED_SEARCH_RADIUS.get();
        } catch (Throwable ignored) {
        }
        this.searchRadius = r;
    }

    /** 启动（构造后调用一次）：未启用 / 未装 defiledlands 时直接降级（调试模式跳过检查）。 */
    void start() {
        if (!enabled() && !debug) {
            phase = Phase.FAILED;
            LOGGER.info("[plot4cg][scene] defiled scene detour disabled or defiledlands absent — original rig kept");
        }
    }

    /** 是否启用实景段（配置开关 + defiledlands 已安装）。 */
    private boolean enabled() {
        try {
            return CutsceneConfig.PLOT4_DEFILED_SCENE_ENABLED.get()
                    && ModList.get().isLoaded("defiledlands");
        } catch (Throwable t) {
            return false;
        }
    }

    /** 2.3.4：预布置等待已取消——测试模式直接开播，搜索/预生成全部转入演出中后台进行。 */
    boolean readyForCutscene() {
        return true;
    }

    private void notifyStatus(int code, int arg) {
        if (status == null) {
            return;
        }
        try {
            status.onStatus(code, arg);
        } catch (Throwable ignored) {
        }
    }

    // ==================== 每 tick 状态机 ====================

    void tick(double t) {
        switch (phase) {
            case SEARCH -> tickSearch();
            case PREPARE -> tickPrepare();
            case MONITOR -> tickMonitor(t);
            default -> {
            }
        }
    }

    /** 渐进式搜索：分帧尝试，逐档放大半径（BIOMES 状态区块缓存使重扫成本低）。 */
    private void tickSearch() {
        if (searchCooldown-- > 0) {
            return;
        }
        searchCooldown = SEARCH_ATTEMPT_INTERVAL_TICKS;
        int step = Math.min(searchAttempt, SEARCH_RADIUS_STEPS.length - 1);
        int radius = Math.min(searchRadius, SEARCH_RADIUS_STEPS[step]);
        searchAttempt++;
        notifyStatus(STATUS_SEARCH, radius);
        try {
            var found = level.findClosestBiome3d(h -> h.is(DEFILED_TAG),
                    BlockPos.containing(savedPlayerPos), radius, 32, 16);
            if (found != null && found.getFirst() != null) {
                BlockPos p = found.getFirst();
                // 2.2.7 补全：先把锚点区块生成到 FULL（单块一次性同步，亚秒级），杜绝
                // 「对未生成区块调 getHeight 返回 -64（minBuildHeight）→ 传送落虚空」
                // （实测：远程 tp 后触发，ground 被识别成 -64，切出即掉虚空/掉出世界）。
                try {
                    level.getChunk(p.getX() >> 4, p.getZ() >> 4, ChunkStatus.FULL, true);
                } catch (Throwable ignored) {
                }
                int ground = level.getHeight(Heightmap.Types.WORLD_SURFACE, p.getX(), p.getZ());
                if (ground <= level.getMinBuildHeight()) {
                    ground = p.getY();
                }
                anchor = new Vec3(p.getX() + 0.5, ground, p.getZ() + 0.5);
                anchorChunkPos = new ChunkPos(p.getX() >> 4, p.getZ() >> 4);
                forceAround(anchorChunkPos, ANCHOR_FORCE_RADIUS);
                protectHomeChunks();
                buildPrepareQueue();
                phase = Phase.PREPARE;
                notifyStatus(STATUS_LOCATED, 0);
                LOGGER.info("[plot4cg][scene] defiled biome located at {} (ground y={}) — preloading chunks (async)",
                        anchor.toString(), ground);
                return;
            }
            if (searchAttempt >= SEARCH_RADIUS_STEPS.length) {
                // 2.2.7 补全：调试模式（测试完整模式）找不到群系时改用调试取景点，
                // 让选址→预载→切出→切回全流程在无 defiledlands 群系的测试档也能完整演练。
                if (debug) {
                    Vec3 fb = debugFallbackAnchor();
                    if (fb != null) {
                        anchor = fb;
                        anchorChunkPos = new ChunkPos((int) Math.floor(fb.x) >> 4, (int) Math.floor(fb.z) >> 4);
                        forceAround(anchorChunkPos, ANCHOR_FORCE_RADIUS);
                        protectHomeChunks();
                        buildPrepareQueue();
                        phase = Phase.PREPARE;
                        notifyStatus(STATUS_FALLBACK, 0);
                        LOGGER.info("[plot4cg][scene] DEBUG fallback anchor at {} — preloading chunks (async)", fb);
                        return;
                    }
                }
                LOGGER.info("[plot4cg][scene] no defiled biome within {} blocks — scene detour skipped, original rig kept",
                        searchRadius);
                phase = Phase.FAILED;
            } else {
                LOGGER.info("[plot4cg][scene] defiled biome not found within {} blocks — widening search", radius);
            }
        } catch (Throwable tt) {
            LOGGER.warn("[plot4cg][scene] biome search failed: {}", tt.toString());
            phase = Phase.FAILED;
        }
    }

    /**
     * 2.2.7 补全：预载期一次性保护两侧「重要区块」——
     * <ul>
     *   <li>触发点（切回点）3×3 常驻：实景段期间触发点区块不卸载，41.5s 切回时
     *       服务端即时发送、零等待（此前只在切出时保护 BOSS，切回点靠玩家身影续命）；</li>
     *   <li>BOSS 所在 3×3 常驻（正式演出）：提前到预载期而非切出时，保护语义统一。</li>
     * </ul>
     * 开场加载阶段即完成全部服务端预载与保护，播放中途切出/切回不再有服务端等待。
     */
    private void protectHomeChunks() {
        forceAround(new ChunkPos((int) Math.floor(savedPlayerPos.x) >> 4,
                (int) Math.floor(savedPlayerPos.z) >> 4), ANCHOR_FORCE_RADIUS);
        if (boss != null) {
            forceAround(new ChunkPos(boss.blockPosition()), ANCHOR_FORCE_RADIUS);
        }
    }

    /**
     * 2.2.7 补全（调试模式专用）：以触发点为基准、面朝方向 128 格外地表作为调试取景点，
     * 让实景切镜全流程（预载/黑幕门/三分镜/切回）在没有污秽群系的测试档也能验证。
     */
    @Nullable
    private Vec3 debugFallbackAnchor() {
        try {
            double dx = -Math.sin(Math.toRadians(player.getYRot()));
            double dz = Math.cos(Math.toRadians(player.getYRot()));
            int x = (int) Math.floor(savedPlayerPos.x + dx * 128.0);
            int z = (int) Math.floor(savedPlayerPos.z + dz * 128.0);
            int ground;
            try {
                // 同上：先生成该区块再取地表，杜绝 -64 误报
                level.getChunk(x >> 4, z >> 4, ChunkStatus.FULL, true);
                ground = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
            } catch (Throwable inner) {
                ground = (int) Math.floor(savedPlayerPos.y);
            }
            if (ground <= level.getMinBuildHeight()) {
                ground = (int) Math.floor(savedPlayerPos.y);
            }
            return new Vec3(x + 0.5, ground, z + 0.5);
        } catch (Throwable t) {
            LOGGER.warn("[plot4cg][scene] debug fallback anchor probe failed: {}", t.toString());
            return new Vec3(savedPlayerPos.x + 128.0, savedPlayerPos.y, savedPlayerPos.z);
        }
    }

    /**
     * 预载（2.2.7 补全 v2 重做）：此前每 tick 2 块<b>主线程同步</b> {@code getChunk(FULL)}
     * ——对远程全新区域单块可耗 1~2s，实测 200 块把服务端 tick 拖死 3 分钟以上，
     * 客户端 keepalive 超时断线、会话被「lost」误回收，加载界面卡死。
     * 现改为：半径 8（17×17）区块全部 {@code setChunkForced} 常驻，由原版区块管线
     * <b>异步</b>推进到 FULL（worker 线程并行，主线程零阻塞）；每 tick 非阻塞抽查
     * 锚点 3×3 已到 FULL 的块数推送进度（0~9），9/9 就绪才放行开播——保证切出落地
     * 必有地面，周边区块由常驻+异步管线在演出前半段继续补齐。
     */
    private void tickPrepare() {
        for (ChunkPos c : prepareQueue) {
            if (!forcedChunks.contains(c)) {
                try {
                    level.setChunkForced(c.x, c.z, true);
                    forcedChunks.add(c);
                } catch (Throwable ignored) {
                }
            }
        }
        int ready = countFullAround(anchorChunkPos, 1);
        if (ready != preloadProgress) {
            preloadProgress = ready;
            notifyStatus(STATUS_LOCATED, ready);
        }
        if (ready >= 9) {
            // 2.3.4：锚点 3×3 到 FULL 即通知客户端远程机位锚点（**不传送玩家**）。
            // 客户端按时间轴 24.5s 硬切实景机位（SCENE_OUT_AT），节点绝不等渲染；
            // 其余区块由常驻+异步管线继续补齐，MONITOR 周期强推到客户端。
            pushSceneAnchorToClient();
            LOGGER.info("[plot4cg][scene] anchor chunks ready (9/9 FULL) — scene anchor sent (player stays),"
                    + " async preloading + terrain push continues");
            phase = Phase.MONITOR;
        }
    }

    /** 2.3.4：把实景机位锚点发给客户端（纯通知包，客户端据此刻画远程实时分镜）。 */
    private void pushSceneAnchorToClient() {
        try {
            NarrativePackets.INSTANCE.send(PacketDistributor.PLAYER.with(() -> player),
                    new Plot4SceneTeleportPacket(true, anchor.x, anchor.y, anchor.z));
        } catch (Throwable t) {
            LOGGER.warn("[plot4cg][scene] scene anchor notify failed: {}", t.toString());
        }
    }

    /**
     * 2.3.4 监控段：每 2s 用 CinematicRelay（plot1 同款 mixin 注入式强制渲染）把
     * 锚点周边区块地形直接推到客户端，保证 24.5s 硬切实景机位时地形已在渲染缓存；
     * 同时保活 BOSS 侧区块。玩家全程不传送。
     *
     * <p><b>2.3.9 关键修复（区块缓存中心时序）</b>：{@code pushTerrainAround} 每次都会把
     * <b>客户端区块缓存中心（SetChunkCacheCenter）挪到实景区</b>——中心一旦离开玩家，
     * 原版客户端会按视距把玩家周边区块全部卸载：本地区块停止渲染（实测从对话特写①起
     * 画面变「透视」）且先驱者实体随区块卸载被客户端移除（全程不可见）。因此：</p>
     * <ul>
     *   <li>中心挪入推迟到 SCENE 硬切前 2s——对话特写①（11s 起）与 FP1 全程本地地形完好；</li>
     *   <li>SCENE 窗口结束（SCENE_BACK）立即归还中心 + 重推玩家周边地形——特写②③ / FP2 /
     *       死亡运镜全部恢复本地渲染；</li>
     *   <li>收尾（完成 / 跳过 / 中止）兜底归还——实测跳过路径归还缺失导致玩家
     *       「卡在透视画面无法移动、只能 kill 重生」。</li>
     * </ul>
     */
    private void tickMonitor(double t) {
        if (!centerShifted && t >= Plot4Timeline.SCENE_OUT_AT - 2.0) {
            centerShifted = true;
            monitorTicks = 0;
            try {
                CinematicRelay.pushTerrainAround(player, anchorChunkPos, PREPARE_RELAY_RADIUS);
            } catch (Throwable tt) {
                LOGGER.warn("[plot4cg][scene] terrain push failed: {}", tt.toString());
            }
        }
        if (centerShifted && !centerRestored && t >= Plot4Timeline.SCENE_BACK_AT) {
            restoreClientCenter();
        }
        if (centerShifted && !centerRestored && ++monitorTicks >= MONITOR_PUSH_INTERVAL_TICKS) {
            monitorTicks = 0;
            try {
                CinematicRelay.pushTerrainAround(player, anchorChunkPos, PREPARE_RELAY_RADIUS);
            } catch (Throwable tt) {
                LOGGER.warn("[plot4cg][scene] terrain push failed: {}", tt.toString());
            }
        }
        if (boss != null) {
            forceAround(new ChunkPos(boss.blockPosition()), ANCHOR_FORCE_RADIUS);
        }
    }

    /** 2.3.9：把客户端区块缓存中心归还到玩家所在区块，并重推 7×7 本地地形让世界立即回渲染。 */
    private void restoreClientCenter() {
        if (centerRestored) {
            return;
        }
        centerRestored = true;
        try {
            CinematicRelay.pushTerrainAround(player,
                    new ChunkPos(player.blockPosition()), 3);
            LOGGER.info("[plot4cg][scene] client chunk-cache center restored to player (local terrain re-pushed)");
        } catch (Throwable tt) {
            LOGGER.warn("[plot4cg][scene] center restore failed: {}", tt.toString());
        }
    }

    /** 锚点周围 (2r+1)² 区块中已到达 FULL 的数量（非阻塞缓存查询，不触发生成）。 */
    private int countFullAround(ChunkPos center, int r) {
        int n = 0;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (isFull(center.x + dx, center.z + dz)) {
                    n++;
                }
            }
        }
        return n;
    }

    /** 该区块是否已到 FULL（非阻塞查询，绝不触发生成）。 */
    private boolean isFull(int x, int z) {
        try {
            return level.getChunk(x, z, ChunkStatus.FULL, false) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 收尾（正常完成 / 跳过 / 异常中止）：2.3.4 玩家全程不传送，只需归还全部常驻区块。
     */
    void abortOnFinish() {
        releaseForced();
        // 2.3.9：无论完成 / 跳过 / 中止，都把客户端区块缓存中心归还玩家并重推本地地形——
        // 实测缺失归还时客户端中心滞留实景区，玩家周边区块永久不渲染（「透视」卡死，只能重生恢复）。
        restoreClientCenter();
        phase = Phase.DONE;
    }

    /** 2.3.4：玩家全程留主世界触发点（不传送），恒 false——面向强制 / 爆点音效不再跳过。 */
    boolean isPlayerAway() {
        return false;
    }

    // ==================== 工具 ====================

    private void forceAround(ChunkPos center, int r) {
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                ChunkPos c = new ChunkPos(center.x + dx, center.z + dz);
                if (forcedChunks.contains(c)) {
                    continue;   // 2.2.7 补全：去重，避免重复常驻/重复归还
                }
                try {
                    level.setChunkForced(c.x, c.z, true);
                    forcedChunks.add(c);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private void releaseForced() {
        for (ChunkPos c : forcedChunks) {
            try {
                level.setChunkForced(c.x, c.z, false);
            } catch (Throwable ignored) {
            }
        }
        forcedChunks.clear();
    }

    /** 预生成队列：取景点周围半径 3 圆形区块，按与取景点的距离由近及远排序。 */
    private void buildPrepareQueue() {
        prepareQueue.clear();
        prepareCursor = 0;
        int r = PREPARE_RADIUS_CHUNKS;
        List<ChunkPos> list = new ArrayList<>();
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (dx * dx + dz * dz <= r * r + 1) {
                    list.add(new ChunkPos(anchorChunkPos.x + dx, anchorChunkPos.z + dz));
                }
            }
        }
        Vec3 a = anchor;
        list.sort((p, q) -> Double.compare(dist2(p, a), dist2(q, a)));
        prepareQueue.addAll(list);
    }

    private static double dist2(ChunkPos c, Vec3 a) {
        double mx = (c.x << 4) + 8 - a.x;
        double mz = (c.z << 4) + 8 - a.z;
        return mx * mx + mz * mz;
    }

    /** 取景点 3×3 区块是否已全部到达 FULL（2.3.4：仅 tickPrepare 就绪判定使用计数版，本方法保留给调试）。 */
    @SuppressWarnings("unused")
    private boolean chunksReady(ChunkPos center) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                try {
                    if (level.getChunk(center.x + dx, center.z + dz, ChunkStatus.FULL, false) == null) {
                        return false;
                    }
                } catch (Throwable t) {
                    return false;
                }
            }
        }
        return true;
    }
}
