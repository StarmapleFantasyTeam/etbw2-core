package sfmod.etbw2.narrative.server;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.Util;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.Map;

/**
 * plot2cg 舞台选址：在真实世界里定位 cataclysm 的<b>诅咒金字塔</b>
 * （{@code cataclysm:cursed_pyramid}，远古遗魂竞技场 · 沙漠）与<b>寒苦监牢</b>
 * （{@code cataclysm:frosted_prison}，咒翼灵骸竞技场 · 雪原），把演出舞台真正放到
 * 对应结构旁的地表——而不是在玩家周边临时召唤。
 *
 * <p><b>v1.6.3 关键修复（卡死根因）</b>：v1.6.2 及之前的 {@code spiralFind} 在<b>服务器主线程
 * 的单个 tick 内</b>对 750 区块半径逐区块做结构判定，并对每个网格命中点同步生成
 * STRUCTURE_STARTS 区块（数百个 × ~100ms ≈ 数十秒），随后兜底点又同步生成 FULL 区块、
 * 传送再同步触发目标区块生成——服务器主线程累计无响应超过两分钟，客户端永远停在
 * 「剧情加载中」，保存退出无响应直至崩溃。现改为：</p>
 * <ul>
 *   <li><b>网格扫描后台化</b>：{@code isStructureChunk} 是纯函数（只读 seed 与放置参数），
 *       2.25M 次判定放后台线程约 0.2~1s，主线程零阻塞；</li>
 *   <li><b>候选校验分帧</b>：每个候选的 STRUCTURE_STARTS 区块生成（~100ms）在主线程
 *       每 tick 最多做 {@value #CHECKS_PER_TICK} 个，卡顿摊平；</li>
 *   <li><b>限时兜底</b>：总超时 {@value #TOTAL_TIMEOUT_SECONDS}s，超时立即走群系/远点兜底，
 *       演出必能开播；</li>
 *   <li><b>地表探测分帧</b>：锚点地表取样（隐式 FULL 区块生成）每 tick 1 个。</li>
 * </ul>
 *
 * <p>找不到（cataclysm 结构校验失败 / 世界太大）时降级：先找同群系远处地表，
 * 再兜底玩家前方远点，保证演出总能进行（画面仍为真实地形，只是非结构本体）。</p>
 */
public final class Plot2Sites {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    /** 诅咒金字塔结构 ID（cataclysm · 远古遗魂竞技场）。 */
    public static final ResourceLocation CURSED_PYRAMID =
            new ResourceLocation("cataclysm", "cursed_pyramid");
    /** 寒苦监牢结构 ID（cataclysm · 咒翼灵骸竞技场）。 */
    public static final ResourceLocation FROSTED_PRISON =
            new ResourceLocation("cataclysm", "frosted_prison");

    /** 结构网格扫描半径（区块，后台线程纯计算）：750 区块 ≈ 12000 格，覆盖 cataclysm 大间距结构。 */
    public static final int SEARCH_RADIUS_CHUNKS = 750;
    /** 主线程每 tick 最多校验的候选区块数（每个候选需同步生成 STRUCTURE_STARTS，~100ms）。 */
    private static final int CHECKS_PER_TICK = 2;
    /** 主线程每 tick 最多探测的地表点数（每个探测点可能隐式生成 FULL 区块，~100-300ms）。 */
    private static final int GROUND_PROBES_PER_TICK = 1;
    /** 后台网格扫描的等待上限（秒）：超时直接降级兜底。 */
    private static final long SCAN_TIMEOUT_SECONDS = 10L;
    /** 搜索总超时（秒）：超时立即走群系/远点兜底，绝不让 preload 无限等待。
     *  v2.2.8 提到 60s——群系预过滤后每秒能校验远多于之前的候选，正常数秒内命中。 */
    private static final long TOTAL_TIMEOUT_SECONDS = 60L;
    /**
     * 降级选点与玩家的最小距离（格）：舞台绝不允许落在玩家脚下。
     * v2.2.8 第 3 轮：256 → 64——2026-11-16 日志实证，唯一的目标群系候选点因「太近」被拒后，
     * DISTANT 单方向探测全灭、把舞台落进海洋；真实群系地表哪怕几十格外也远好于非群系远点。
     */
    private static final double MIN_FALLBACK_DISTANCE = 64.0;
    /** 舞台相对结构点的取样距离（格）：找结构旁的自然地面，避免卡进结构体内。 */
    private static final int GROUND_PROBE_DISTANCE = 28;
    /** 兜底远点距离（格）。 */
    private static final double DISTANT_FALLBACK_DISTANCE = 640.0;

    // —— 受限同步搜索（plot1 紫水晶彩蛋 / 巨魔竞技场用；找不到即禁用环节，允许有限卡顿）——
    /** 受限搜索默认半径（区块）：amethyst_nest spacing=32，128 半径覆盖足够近的巢穴。 */
    private static final int LIMITED_RADIUS_CHUNKS = 128;
    /** 受限搜索默认最多校验的候选数（40 × ~100ms ≈ 4s 上限）。 */
    private static final int LIMITED_MAX_CANDIDATES = 40;
    /** 受限搜索默认总超时（秒）。 */
    private static final long LIMITED_TIMEOUT_SECONDS = 6L;
    /**
     * v2.2.8 大间距结构（如 {@code etbw2:shadow_arena}，spacing=138）专用预算：
     * 128 区块半径下该结构只有 ~4 个候选、且还要过群系校验，全灭即整段跳过
     * （2026-11-16 日志实证）。扩到 640 区块半径 + 群系预过滤后，实际需要
     * 生成区块校验的候选极少，预算放宽到 64 候选 / 20s。
     */
    public static final int ARENA_RADIUS_CHUNKS = 640;
    /** v2.2.8 第 3 轮：85 个候选（radius=640）曾因预算 64 在首轮就耗尽——提到 96 覆盖全量候选。 */
    public static final int ARENA_MAX_CANDIDATES = 96;
    public static final long ARENA_TIMEOUT_SECONDS = 20L;

    /** 一处舞台选址：地表锚点 + 是否为真实结构。 */
    public record Site(Vec3 anchor, boolean real) {
    }

    /** 一个结构候选区块：放置器 + 区块坐标（网格判定命中的位置）。 */
    private record Candidate(ChunkPos pos, StructurePlacement placement) {
    }

    private Plot2Sites() {
    }

    // ==================== plot2：分帧异步搜索器 ====================

    /**
     * 分帧结构搜索器（一次选址一个实例）。{@link #start} 在后台线程做纯网格扫描，
     * 主线程每 tick 调 {@link #tick()} 推进；流程
     * {@code SCAN → CHECK → GROUND → DONE}，失败/超时走 {@code BIOME → DISTANT} 兜底。
     * {@link #isDone()} 为 true 后 {@link #site()} 保证非 null（最终兜底必成功）。
     */
    public static final class SiteSearch {

        private enum Phase {SCAN, CHECK, GROUND, BIOME, DISTANT, DONE}

        private final ServerLevel level;
        private final ResourceLocation structureId;
        private final Structure structure;
        private final List<StructurePlacement> placements;
        private final ChunkGeneratorStructureState generatorState;
        private final ChunkPos originChunk;
        private final Vec3 origin;
        private final Vec3 fallbackDir;
        private final net.minecraft.world.level.biome.Biome fallbackBiome;
        private final long startNanos = System.nanoTime();
        private final long deadlineNanos = startNanos + TimeUnit.SECONDS.toNanos(TOTAL_TIMEOUT_SECONDS);

        private Phase phase = Phase.SCAN;
        private CompletableFuture<List<Candidate>> scanFuture;
        private List<Candidate> candidates = List.of();
        private int cursor;
        @Nullable
        private Vec3 structurePos;
        private boolean real;
        // v2.2.8 第 3 轮：群系预过滤从「硬剔除」改为「两轮优先级队列」
        private boolean partitioned;
        private List<Candidate> primaryQueue = List.of();     // 群系匹配的候选，优先校验
        private List<Candidate> secondaryQueue = List.of();   // 群系不匹配的候选，延后仍逐个校验
        private boolean checkingSecondary;
        private int checkCursor;
        // GROUND 阶段状态：待探测点队列 + 已找到的最低地表
        private List<long[]> probes = List.of();   // {x, z}
        private int probeCursor;
        /** v1.8.6 DISTANT 分帧探测游标。 */
        private int distantCursor;
        /** v2.2.8 第 3 轮：环形探测参数——12 方向 × 4 环距 = 48 远点（原单射线 16 点）。 */
        private static final int DISTANT_DIRECTIONS = 12;
        private static final int DISTANT_RINGS = 4;
        private static final int DISTANT_PROBE_STEP = 192;   // 环距：640 / 832 / 1024 / 1216
        private static final int DISTANT_MAX_PROBES = DISTANT_DIRECTIONS * DISTANT_RINGS;
        /** 次优收录：第一块探到的陆地远点（目标群系全灭时用，绝不落海）。 */
        @Nullable
        private Vec3 bestLand;
        private int bestX, bestZ;
        private long bestY = Long.MAX_VALUE;
        private boolean probeIsStructure;
        @Nullable
        private Site result;

        private SiteSearch(ServerLevel level, ResourceLocation structureId, Structure structure,
                           List<StructurePlacement> placements, ChunkGeneratorStructureState generatorState,
                           Vec3 origin, Vec3 fallbackDir,
                           net.minecraft.world.level.biome.Biome fallbackBiome) {
            this.level = level;
            this.structureId = structureId;
            this.structure = structure;
            this.placements = placements;
            this.generatorState = generatorState;
            this.originChunk = new ChunkPos(BlockPos.containing(origin));
            this.origin = origin;
            this.fallbackDir = fallbackDir;
            this.fallbackBiome = fallbackBiome;
        }

        /**
         * 启动一次分帧搜索（后台网格扫描立即提交）。
         *
         * @param fallbackDir  兜底远点方向（水平单位向量；两次搜索建议取不同方向避免兜底点重叠）
         */
        public static SiteSearch start(ServerLevel level, ResourceLocation structureId,
                                       Vec3 origin, Vec3 fallbackDir,
                                       net.minecraft.world.level.biome.Biome fallbackBiome) {
            Structure structure = null;
            List<StructurePlacement> placements = List.of();
            ChunkGeneratorStructureState state = level.getChunkSource().getGeneratorState();
            try {
                Registry<Structure> registry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
                structure = registry.get(structureId);
                if (structure != null) {
                    Holder<Structure> holder = registry.getHolderOrThrow(
                            ResourceKey.create(Registries.STRUCTURE, structureId));
                    placements = List.copyOf(state.getPlacementsForStructure(holder));
                }
            } catch (Throwable t) {
                LOGGER.warn("[plot2cg][site] resolve {} failed: {}", structureId, t.toString());
            }
            SiteSearch search = new SiteSearch(level, structureId, structure == null
                    ? registryFallback(level, structureId) : structure,
                    placements, state, origin, fallbackDir, fallbackBiome);
            if (search.structure != null && !placements.isEmpty()) {
                // 后台纯计算网格扫描：isStructureChunk 只读 seed 与放置参数，线程安全
                final Structure st = search.structure;
                final ChunkGeneratorStructureState stState = state;
                final ChunkPos oc = search.originChunk;
                final List<StructurePlacement> pl = placements;
                search.scanFuture = CompletableFuture.supplyAsync(() -> gridScan(pl, stState, oc,
                        SEARCH_RADIUS_CHUNKS), Util.backgroundExecutor());
                LOGGER.info("[plot2cg][site] background grid scan started for {} (radius={} chunks)",
                        structureId, SEARCH_RADIUS_CHUNKS);
            } else {
                LOGGER.info("[plot2cg][site] structure {} unavailable — skip to fallback", structureId);
                search.phase = Phase.BIOME;   // 直接走兜底
            }
            return search;
        }

        @Nullable
        private static Structure registryFallback(ServerLevel level, ResourceLocation id) {
            try {
                return level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(id);
            } catch (Throwable t) {
                return null;
            }
        }

        /** 主线程每 tick 推进（调用方保证演出未中止、维度未变）。 */
        public void tick() {
            if (phase == Phase.DONE) {
                return;
            }
            try {
                switch (phase) {
                    case SCAN -> tickScan();
                    case CHECK -> tickCheck();
                    case GROUND -> tickGround();
                    case BIOME -> tickBiome();
                    case DISTANT -> tickDistant();
                    default -> {
                    }
                }
            } catch (Throwable t) {
                LOGGER.warn("[plot2cg][site] search tick {} failed: {}", structureId, t.toString());
                if (phase == Phase.CHECK || phase == Phase.SCAN) {
                    enterBiome();
                } else {
                    enterDistant();
                }
            }
        }

        public boolean isDone() {
            return phase == Phase.DONE;
        }

        /** 搜索结果（仅 {@link #isDone()} 后有效；保证非 null）。 */
        public Site site() {
            return result;
        }

        // —— SCAN：等待后台网格扫描（不阻塞主线程） ——
        private void tickScan() {
            if (!scanFuture.isDone()) {
                if (System.nanoTime() - startNanos > TimeUnit.SECONDS.toNanos(SCAN_TIMEOUT_SECONDS)) {
                    LOGGER.warn("[plot2cg][site] {} grid scan exceeded {}s — falling back",
                            structureId, SCAN_TIMEOUT_SECONDS);
                    scanFuture.cancel(true);
                    enterBiome();
                }
                return;
            }
            try {
                candidates = scanFuture.join();
            } catch (Throwable t) {
                LOGGER.warn("[plot2cg][site] {} grid scan failed: {} — falling back",
                        structureId, t.toString());
                enterBiome();
                return;
            }
            LOGGER.info("[plot2cg][site] {} grid scan done: {} candidate chunks ({}ms)",
                    structureId, candidates.size(), (System.nanoTime() - startNanos) / 1_000_000L);
            phase = Phase.CHECK;
        }

        // —— CHECK：主线程分帧校验候选（每 tick CHECKS_PER_TICK 个 STRUCTURE_STARTS 生成） ——
        // v2.2.8 第 3 轮：群系预过滤改为「两轮队列」——地下结构（amethyst_nest 要求繁茂洞穴）
        // 在地表采样必然不匹配，硬剔除曾把 63/64 个真实候选错杀（巨蟹特写整段消失，日志实证）。
        // 现在群系匹配的候选先查（快），未匹配的延后仍逐个生成校验（不漏）。
        private void tickCheck() {
            if (System.nanoTime() > deadlineNanos) {
                LOGGER.warn("[plot2cg][site] {} search timeout ({}s, checked {}/{}) — falling back",
                        structureId, TOTAL_TIMEOUT_SECONDS, cursor, candidates.size());
                enterBiome();
                return;
            }
            if (!partitioned) {
                partitioned = true;
                List<Candidate> ok = new ArrayList<>();
                List<Candidate> rest = new ArrayList<>();
                for (Candidate c : candidates) {
                    BlockPos probe = c.placement().getLocatePos(c.pos());
                    (biomeMatches(structure, level, probe) ? ok : rest).add(c);
                }
                primaryQueue = ok;
                secondaryQueue = rest;
                LOGGER.info("[plot2cg][site] {} candidate split: {} biome-priority + {} deferred ({} total)",
                        structureId, ok.size(), rest.size(), candidates.size());
            }
            List<Candidate> queue = checkingSecondary ? secondaryQueue : primaryQueue;
            int done = 0;
            while (checkCursor < queue.size() && done < CHECKS_PER_TICK) {
                Candidate c = queue.get(checkCursor++);
                cursor++;
                done++;
                if (verifyStart(c)) {
                    BlockPos at = c.placement().getLocatePos(c.pos());
                    structurePos = new Vec3(at.getX() + 0.5, 0, at.getZ() + 0.5);
                    real = true;
                    LOGGER.info("[plot2cg][site] {} FOUND at {} (checked {}/{}, queue={})",
                            structureId, structurePos, cursor, candidates.size(),
                            checkingSecondary ? "deferred" : "biome-priority");
                    beginGroundProbes(structurePos, true);
                    phase = Phase.GROUND;
                    return;
                }
                if (cursor % 64 == 0) {
                    LOGGER.info("[plot2cg][site] {} checking... {}/{} candidates ({}ms)",
                            structureId, cursor, candidates.size(),
                            (System.nanoTime() - startNanos) / 1_000_000L);
                }
            }
            if (checkCursor >= queue.size()) {
                if (!checkingSecondary && !secondaryQueue.isEmpty()) {
                    checkingSecondary = true;
                    checkCursor = 0;
                    return;
                }
                LOGGER.info("[plot2cg][site] {} no valid structure in {} candidates — falling back",
                        structureId, candidates.size());
                enterBiome();
            }
        }

        // —— GROUND：分帧地表探测（每 tick 1 个 getHeight，可能隐式生成 FULL 区块） ——
        private void tickGround() {
            if (probeCursor < probes.size()) {
                long[] p = probes.get(probeCursor++);
                int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, (int) p[0], (int) p[1]);
                if (y > 0 && y < bestY) {
                    bestY = y;
                    bestX = (int) p[0];
                    bestZ = (int) p[1];
                }
                return;
            }
            double y = (bestY == Long.MAX_VALUE) ? origin.y : bestY + 1.0;
            result = new Site(new Vec3(bestX + 0.5, y, bestZ + 0.5), real);
            LOGGER.info("[plot2cg][site] {} ground ready: {} (real={})", structureId, result.anchor(), real);
            phase = Phase.DONE;
        }

        // —— BIOME：群系降级（一次性，实测 ~25ms） ——
        private void tickBiome() {
            Vec3 biomePos = findBiome(level, fallbackBiome, origin, 768);
            if (biomePos != null && biomePos.distanceTo(origin) >= MIN_FALLBACK_DISTANCE) {
                LOGGER.info("[plot2cg][site] {} fallback biome at {}", structureId, biomePos);
                beginGroundProbes(biomePos, false);
                phase = Phase.GROUND;
                return;
            }
            if (biomePos != null) {
                LOGGER.info("[plot2cg][site] {} biome fallback too close ({}) — rejected", structureId, biomePos);
            }
            enterDistant();
        }

        // —— DISTANT：远点兜底；优先寻找目标群系（金字塔→沙漠 / 监牢→雪原），其次退而求其次
        //    收录陆地远点，最后才 defaultDistant。
        //    v1.8.6 修复：先生成区块 FULL 再取地表（避免 y=-63 黑屏）；分帧每 tick 一个远点。
        //    v2.2.8 第 3 轮：单方向线性探测（16 点全在同一射线上）改为<b>12 方向 × 4 环距</b>
        //    环形探测——日志实证射线落入海洋时 16 个远点全灭，defaultDistant 把舞台建到海面
        //    （截图：金字塔台词配海景）。另：只收陆地（地表高于海平面）远点，绝不落海。 ——
        private void tickDistant() {
            if (distantCursor >= DISTANT_MAX_PROBES) {
                finishDistant(bestLand != null ? bestLand : defaultDistant());
                return;
            }
            int ring = distantCursor / DISTANT_DIRECTIONS;
            int dirIdx = distantCursor % DISTANT_DIRECTIONS;
            distantCursor++;
            Vec3 base = fallbackDir;
            if (base.lengthSqr() < 1.0E-6) {
                base = new Vec3(1, 0, 0);
            }
            double ang = Math.atan2(base.x, base.z)
                    + Math.PI * 2.0 * dirIdx / DISTANT_DIRECTIONS;
            int dist = (int) DISTANT_FALLBACK_DISTANCE + ring * DISTANT_PROBE_STEP;
            int x = (int) Math.floor(origin.x + Math.sin(ang) * dist);
            int z = (int) Math.floor(origin.z + Math.cos(ang) * dist);
            try {
                level.getChunk(x >> 4, z >> 4, ChunkStatus.FULL, true);
                int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
                if (y > level.getSeaLevel()) {
                    Vec3 cand = new Vec3(x + 0.5, y + 1.0, z + 0.5);
                    if (isTargetBiomeAt(x, z)) {
                        finishDistant(cand);
                        return;
                    }
                    if (bestLand == null) {
                        bestLand = cand;   // 次优：至少是陆地远点
                    }
                }
            } catch (Throwable ignored) {
            }
            // 本 tick 未命中（非目标群系 / 无效地表）→ 下 tick 探测下一个远点
        }

        private void finishDistant(Vec3 chosen) {
            result = new Site(chosen, false);
            LOGGER.info("[plot2cg][site] {} using distant surface {} (biome-aware={})",
                    structureId, result.anchor(), isTargetBiomeAt((int) chosen.x, (int) chosen.z));
            phase = Phase.DONE;
        }

        /** 全部远点探测完毕仍未命中目标群系 → 沿方向取最远点兜底（同样先生成区块再取地表）。 */
        private Vec3 defaultDistant() {
            Vec3 dir = fallbackDir;
            if (dir.lengthSqr() < 1.0E-6) {
                dir = new Vec3(1, 0, 0);
            }
            dir = dir.normalize();
            int x = (int) Math.floor(origin.x + dir.x * DISTANT_FALLBACK_DISTANCE);
            int z = (int) Math.floor(origin.z + dir.z * DISTANT_FALLBACK_DISTANCE);
            try {
                level.getChunk(x >> 4, z >> 4, ChunkStatus.FULL, true);
            } catch (Throwable ignored) {
            }
            int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
            if (y <= level.getMinBuildHeight()) {
                y = level.getSeaLevel();
            }
            return new Vec3(x + 0.5, y + 1.0, z + 0.5);
        }

        /** 落点是否为目标兜底群系（金字塔→沙漠 / 监牢→雪原）；用同一注册表实例的引用相等比对。 */
        private boolean isTargetBiomeAt(int x, int z) {
            try {
                net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> h =
                        level.getBiome(net.minecraft.core.BlockPos.containing(
                                x, level.getMinBuildHeight() + 64, z));
                return h.value() == fallbackBiome;
            } catch (Throwable t) {
                return false;
            }
        }

        private void enterBiome() {
            phase = Phase.BIOME;
        }

        private void enterDistant() {
            phase = Phase.DISTANT;
        }

        /** 结构旁 / 兜底点的地表探测点集（结构：八方向 × 2 距离；兜底：单点）。 */
        private void beginGroundProbes(Vec3 center, boolean isStructure) {
            this.real = isStructure;
            this.probeIsStructure = isStructure;
            bestX = (int) Math.floor(center.x);
            bestZ = (int) Math.floor(center.z);
            bestY = Long.MAX_VALUE;
            List<long[]> list = new ArrayList<>();
            if (isStructure) {
                for (int dist : new int[]{GROUND_PROBE_DISTANCE, GROUND_PROBE_DISTANCE + 12}) {
                    for (int i = 0; i < 8; i++) {
                        double ang = Math.PI / 4.0 * i;
                        list.add(new long[]{
                                bestX + (int) Math.round(Math.cos(ang) * dist),
                                bestZ + (int) Math.round(Math.sin(ang) * dist)});
                    }
                }
            } else {
                list.add(new long[]{bestX, bestZ});
            }
            this.probes = list;
            this.probeCursor = 0;
        }

        /**
         * v2.2.8 第 3 轮（plot2 金字塔从未命中的根因修复）：改判「放置区块里是否创建了本结构的
         * 有效起点」。
         *
         * <p>旧实现生成 {@code getLocatePos()} 指向的<b>定位区块</b>，再用
         * {@code getStructureWithPieceAt(probe)} 做「起点存在 + 包围盒包含 probe」双重校验——
         * 对带偏移的放置器（如 cataclysm 的 {@code cursed_pyramid}），结构起点存放在<b>放置
         * 区块</b>而非定位区块；且 LocatePos 的 Y 通常为 0，而地下结构（金字塔/巢穴）的包围盒
         * 远在 Y0 之外。两个因素叠加导致每个候选都被误判无效——2026-11-16 日志：355 个候选
         * 全查完仍然零命中。而结构起点一旦在放置区块的 STRUCTURE_STARTS 阶段成功创建，
         * 就意味着群系等前置条件已由原版生成逻辑校验通过——直接读起点表即为真判定。</p>
         */
        private boolean verifyStart(Candidate c) {
            return chunkHasValidStart(level, c.pos(), structure);
        }
    }

    /**
     * 通用真判定（v2.2.8 第 3 轮）：生成放置区块到 STRUCTURE_STARTS，读取该区块的本结构起点。
     * 起点成功创建即代表原版生成逻辑已校验过群系等前置条件 → 结构真实存在。
     * 优先 {@code getStartForStructure}（1.20.1 StructureAccess），异常时退 {@code getAllStarts()}。
     */
    private static boolean chunkHasValidStart(ServerLevel level, ChunkPos pos, Structure structure) {
        try {
            ChunkAccess chunk = level.getChunk(pos.x, pos.z, ChunkStatus.STRUCTURE_STARTS, true);
            StructureStart start = null;
            try {
                start = chunk.getStartForStructure(structure);
            } catch (Throwable ignored) {
            }
            if (start == null) {
                Map<Structure, StructureStart> all = chunk.getAllStarts();
                start = all.get(structure);
            }
            return start != null && start.isValid();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 后台网格扫描（纯计算，线程安全）：收集全部放置区块命中并按距离排序。 */
    private static List<Candidate> gridScan(List<StructurePlacement> placements,
                                            ChunkGeneratorStructureState state,
                                            ChunkPos origin, int radius) {
        List<Candidate> hits = new ArrayList<>();
        for (StructurePlacement placement : placements) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    int cx = origin.x + dx;
                    int cz = origin.z + dz;
                    if (placement.isStructureChunk(state, cx, cz)) {
                        hits.add(new Candidate(new ChunkPos(cx, cz), placement));
                    }
                }
            }
        }
        hits.sort(Comparator.comparingInt(c -> Math.max(
                Math.abs(c.pos().x - origin.x), Math.abs(c.pos().z - origin.z))));
        return hits;
    }

    // ==================== plot1：受限同步搜索（紫水晶彩蛋） ====================

    /**
     * 受限同步结构定位（plot1 紫水晶巨蟹彩蛋 / 巨魔竞技场）：小半径 + 候选上限 + 限时，
     * 最坏卡主线程约数秒（找不到即禁用环节，可接受）。
     *
     * @return 结构位置（xz + y=0），未找到返回 null
     */
    @Nullable
    public static Vec3 findStructureLimited(ServerLevel level, ResourceLocation structureId, Vec3 origin) {
        return findStructureLimited(level, structureId, origin,
                LIMITED_RADIUS_CHUNKS, LIMITED_MAX_CANDIDATES, LIMITED_TIMEOUT_SECONDS);
    }

    /**
     * v2.2.8：带预算参数的受限定位 + <b>群系预过滤</b>。
     *
     * <p><b>为什么必须加群系预过滤</b>（2026-11-16 plot1 日志实证）：{@code etbw2:shadow_arena}
     * 要求群系 {@code #shadowlands:is_shadow_forest}，但该维度有十余种群系、且结构网格间距
     * 高达 138 区块——半径 128 只扫到 4 个候选、逐个生成区块校验后全部因群系不符而无效，
     * 整段巨魔演出被跳过。现在先用生成器群系源在<b>不生成区块</b>的前提下采样候选点群系，
     * 只有群系匹配的候选才做区块生成校验——几乎零成本剔除绝大多数无效候选，
     * 从而可以把半径安全放大到 640 区块。</p>
     *
     * @param radiusChunks   网格扫描半径（区块）
     * @param maxCandidates  最多做区块生成校验的候选数
     * @param timeoutSeconds 总超时（秒）
     * @return 结构位置（xz + y=0），未找到返回 null
     */
    @Nullable
    public static Vec3 findStructureLimited(ServerLevel level, ResourceLocation structureId, Vec3 origin,
                                            int radiusChunks, int maxCandidates, long timeoutSeconds) {
        try {
            Registry<Structure> registry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
            Structure structure = registry.get(structureId);
            if (structure == null) {
                LOGGER.info("[plot1cg][site] structure {} not registered (mod missing?)", structureId);
                return null;
            }
            Holder<Structure> holder = registry.getHolderOrThrow(
                    ResourceKey.create(Registries.STRUCTURE, structureId));
            ChunkGeneratorStructureState state = level.getChunkSource().getGeneratorState();
            ChunkPos originChunk = new ChunkPos(BlockPos.containing(origin));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds);

            for (StructurePlacement placement : state.getPlacementsForStructure(holder)) {
                List<Candidate> hits = gridScan(List.of(placement), state, originChunk, radiusChunks);
                LOGGER.info("[plot1cg][site] {} limited scan: {} candidates (radius={})",
                        structureId, hits.size(), radiusChunks);
                int checked = 0;
                int biomeSkipped = 0;
                List<Candidate> deferred = new ArrayList<>();
                // 第一轮：群系匹配的候选优先（地表采样不生成区块，几乎零成本）
                for (Candidate c : hits) {
                    if (checked >= maxCandidates || System.nanoTime() > deadline) {
                        LOGGER.info("[plot1cg][site] {} limited search budget exhausted (checked={}, biomeSkipped={})",
                                structureId, checked, biomeSkipped);
                        return null;
                    }
                    BlockPos at = placement.getLocatePos(c.pos());
                    if (!biomeMatches(structure, level, at)) {
                        biomeSkipped++;
                        deferred.add(c);
                        continue;
                    }
                    checked++;
                    if (chunkHasValidStart(level, c.pos(), structure)) {
                        LOGGER.info("[plot1cg][site] {} FOUND at {} (checked={}, biomeSkipped={})",
                                structureId, at.toShortString(), checked, biomeSkipped);
                        return new Vec3(at.getX() + 0.5, 0, at.getZ() + 0.5);
                    }
                }
                // 第二轮：被群系预过滤延后的候选仍逐个生成校验——地下结构（如 amethyst_nest
                // 要求繁茂洞穴群系）在地表采样必然不匹配，v2.2.8 初版硬剔除曾错杀 63/64 个
                // 真实候选，巨蟹特写整段消失（2026-11-16 日志实证：checked=1, biomeSkipped=63）。
                if (!deferred.isEmpty()) {
                    LOGGER.info("[plot1cg][site] {} second pass over {} biome-deferred candidates",
                            structureId, deferred.size());
                }
                for (Candidate c : deferred) {
                    if (checked >= maxCandidates || System.nanoTime() > deadline) {
                        LOGGER.info("[plot1cg][site] {} limited search budget exhausted (checked={}, biomeSkipped={})",
                                structureId, checked, biomeSkipped);
                        return null;
                    }
                    BlockPos at = placement.getLocatePos(c.pos());
                    checked++;
                    if (chunkHasValidStart(level, c.pos(), structure)) {
                        LOGGER.info("[plot1cg][site] {} FOUND at {} (checked={}, biomeSkipped={}, second-pass)",
                                structureId, at.toShortString(), checked, biomeSkipped);
                        return new Vec3(at.getX() + 0.5, 0, at.getZ() + 0.5);
                    }
                }
                LOGGER.info("[plot1cg][site] {} no valid structure (checked={}, biomeSkipped={})",
                        structureId, checked, biomeSkipped);
            }
            return null;
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg][site] locate {} failed: {}", structureId, t.toString());
            return null;
        }
    }

    // ==================== 通用工具 ====================

    /**
     * 群系预过滤（v2.2.8）：候选点是否落在结构要求的群系内。
     * 用生成器群系源在<b>纯采样</b>（不生成区块）下取候选点群系，
     * 与 {@link Structure#biomes()} 的群系集比对；采样异常时放行（回退逐个生成校验）。
     */
    private static boolean biomeMatches(Structure structure, ServerLevel level, BlockPos probe) {
        try {
            net.minecraft.world.level.levelgen.RandomState randomState =
                    level.getChunkSource().getGeneratorState().randomState();
            net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> h =
                    level.getChunkSource().getGenerator().getBiomeSource().getNoiseBiome(
                            net.minecraft.core.QuartPos.fromBlock(probe.getX()),
                            net.minecraft.core.QuartPos.fromBlock(64),
                            net.minecraft.core.QuartPos.fromBlock(probe.getZ()),
                            randomState.sampler());
            return h != null && structure.biomes().contains(h);
        } catch (Throwable t) {
            return true;   // 预过滤失败不拦截——宁可多生成几个区块也不能漏掉真结构
        }
    }

    /** 群系降级搜索（远距，实测 ~25ms）。 */
    @Nullable
    private static Vec3 findBiome(ServerLevel level, net.minecraft.world.level.biome.Biome biome,
                                  Vec3 origin, int radiusBlocks) {
        try {
            var holder = level.registryAccess()
                    .registryOrThrow(net.minecraft.core.registries.Registries.BIOME)
                    .getResourceKey(biome);
            if (holder.isEmpty()) {
                return null;
            }
            var found = level.findClosestBiome3d(
                    h -> h.is(holder.get()),
                    BlockPos.containing(origin.x, origin.y, origin.z),
                    radiusBlocks, 32, 16);
            if (found != null && found.getFirst() != null) {
                BlockPos p = found.getFirst();
                LOGGER.info("[plot2cg][site] fallback biome {} at {}", holder.get().location(), p.toShortString());
                return new Vec3(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
            }
        } catch (Throwable t) {
            LOGGER.warn("[plot2cg][site] biome search failed: {}", t.toString());
        }
        return null;
    }

    /** 常用降级群系引用（供调用方传参）。 */
    public static net.minecraft.world.level.biome.Biome desertBiome(ServerLevel level) {
        return level.registryAccess()
                .registryOrThrow(net.minecraft.core.registries.Registries.BIOME)
                .getOrThrow(Biomes.DESERT);
    }

    public static net.minecraft.world.level.biome.Biome snowyBiome(ServerLevel level) {
        return level.registryAccess()
                .registryOrThrow(net.minecraft.core.registries.Registries.BIOME)
                .getOrThrow(Biomes.SNOWY_PLAINS);
    }
}
