package sfmod.etbw2.narrative.server;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Vec3i;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;
import com.mojang.datafixers.util.Pair;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.cutscene.CutsceneConfig;

import javax.annotation.Nullable;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

/**
 * 渊影巨魔 BOSS 跨维度召唤舞台（2.2.8 第 2 轮）：plot1cg 结尾「召唤并讨伐渊影巨魔」段
 * 把玩家<b>真实跨维度传送</b>到 {@code shadowlands:shadow_forest} 维度的
 * {@code etbw2:shadow_arena} 竞技场，定位到结构中心的 {@code etbw2:shadow_altar}（渊影祭坛），
 * 用主模组自带的仪式粒子 / 音效临时召唤一只 {@code etbw2:abyssal_shadow_troll}，供镜头
 * 低角度仰拍环绕。段末 discard 演示实体、释放强制加载区块，绝不改变真实世界结构 / 存档标记。
 *
 * <p><b>软依赖</b>：shadowlands 维度、主模组竞技场 / 祭坛方块 / BOSS 实体任一缺失，
 * {@link #stage} 返回 null，调用方整段优雅跳过（与紫水晶巨蟹 / 凋零骷髅司令官同口径）。</p>
 */
public final class ShadowArenaStage {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    /** 扫描竞技场中心祭坛的水平半径（格）——覆盖 jigsaw 起始碎片中心区，避免逐格全结构搜索。 */
    private static final int ALTAR_SCAN_RADIUS = 24;
    /** 祭坛扫描的垂直余量（结构按 WORLD_SURFACE_WG 投影，祭坛大约在地表附近）。 */
    private static final int ALTAR_SCAN_Y_ABOVE = 12;
    private static final int ALTAR_SCAN_Y_BELOW = 6;
    /** 玩家站位相对祭坛的水平距离（格）——留出能同时看到祭坛特效 + BOSS 全身的景深。 */
    private static final float STAND_DISTANCE = 9.0F;

    /** 一次布置的快照（含维度 / 竞技场中心 / 祭坛 / 落点 / 演示 BOSS / 保活区块；还原幂等）。 */
    public static final class Snapshot {
        final ServerLevel level;
        /** 临时竞技场场地中心（地表点，客户端高空全貌镜头锚点）。 */
        @Nullable Vec3 centerPos;
        /** 场地中心地表 Y（生成前的高度图值；客户端镜头按此推算高空机位）。 */
        int groundY;
        @Nullable Vec3 altarPos;
        @Nullable Vec3 landPos;    // 玩家站位（脚底，含 Y）
        @Nullable Vec3 bossPos;    // BOSS 脚下地面点（含 Y）
        int bossEntityId = -1;
        /** 桌上可见的「渊影之星」引子实体 id（软依赖；结束清除，-1 表示未生成）。 */
        int starItemId = -1;
        /** 群系搜索命中的红仙人掌林地表点——BOSS 段延迟落地竞技场时复用同一选址。 */
        @Nullable BlockPos sitePos;
        /** 竞技场结构是否已落地：开场森林前瞻段为 false（纯自然地形），BOSS 召唤段才置 true。 */
        boolean arenaPlaced;
        /** pre20：现成结构模式——结构由 worldgen 天然生成，placeArena 不再落地、restore 无方块还原。 */
        boolean prebuilt;
        /** pre19：落地前的原始地形快照（含空气），restore 时逐格还原，杜绝竞技场结构残留。 */
        @Nullable StructureTemplate terrainBackup;
        /** pre19：快照对应的放置原点（与 placeInWorld 的 placeOrigin 一致）。 */
        @Nullable BlockPos backupOrigin;
        /** pre19：快照尺寸。 */
        @Nullable Vec3i backupSize;
        final Set<ChunkPos> guarded = new HashSet<>();
        boolean restored;

        Snapshot(ServerLevel level) {
            this.level = level;
        }
    }

    private ShadowArenaStage() {
    }

    // ==================== pre20：现成结构优先 · 超时降级生成 ====================

    /** pre20：进行中的现成结构分帧搜索（null = 未启动 / 已消费）。 */
    @Nullable
    private static Plot2Sites.SiteSearch search;
    /** pre20：搜索 tick 上限（黑屏预布置期等太久则直接降级生成；SiteSearch 自身 60s 兜底再兜一层）。 */
    private static final int SEARCH_MAX_TICKS = 600;

    /**
     * 2.6.5：解析巨魔段影子维度（{@code CutsceneConfig.TROLL_DIMENSION_ID}）。
     * 供森林前瞻影子会话与登录预热独立使用——不再强依赖竞技场搜索产出。
     */
    @Nullable
    public static ServerLevel resolveShadowLevel(MinecraftServer server) {
        ResourceLocation dimRl = ResourceLocation.tryParse(CutsceneConfig.TROLL_DIMENSION_ID.get());
        if (dimRl == null || server == null) {
            return null;
        }
        return server.getLevel(ResourceKey.create(Registries.DIMENSION, dimRl));
    }

    /**
     * pre20：启动现成 {@code shadow_arena} 结构分帧搜索（黑屏预布置期调用）。
     * 后台网格扫描 + 主线程分帧校验，不阻塞主线程；失败返回 false（调用方直接走生成路径）。
     */
    public static boolean startSearch(MinecraftServer server, Vec3 seedHint) {
        search = null;
        ResourceLocation dimRl = ResourceLocation.tryParse(CutsceneConfig.TROLL_DIMENSION_ID.get());
        ResourceLocation structRl = ResourceLocation.tryParse(CutsceneConfig.TROLL_ARENA_STRUCTURE_ID.get());
        ResourceLocation biomeRl = ResourceLocation.tryParse(CutsceneConfig.TROLL_FOREST_BIOME_ID.get());
        if (dimRl == null || structRl == null || biomeRl == null) {
            return false;
        }
        ServerLevel shadow = server.getLevel(ResourceKey.create(Registries.DIMENSION, dimRl));
        if (shadow == null) {
            return false;
        }
        try {
            net.minecraft.world.level.biome.Biome fallbackBiome = shadow.registryAccess()
                    .registryOrThrow(Registries.BIOME)
                    .get(ResourceKey.create(Registries.BIOME, biomeRl));
            if (fallbackBiome == null) {
                return false;
            }
            Vec3 origin = new Vec3(seedHint.x, 64.0, seedHint.z);
            Vec3 dir = new Vec3(-Math.sin(0.0), 0.0, Math.cos(0.0));   // 固定 +Z 方向兜底
            search = Plot2Sites.SiteSearch.start(shadow, structRl, origin, dir, fallbackBiome);
            LOGGER.info("[plot1cg][troll] prebuilt arena search started for {} in {}", structRl, dimRl);
            return true;
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg][troll] arena search start failed — will fall back to generation: {}",
                    t.toString());
            search = null;
            return false;
        }
    }

    /**
     * pre20：每 tick 推进搜索。返回 true = 已完成（此后 {@link #stageFromSearch} 取结果）；
     * false = 仍在搜索（或从未启动，调用方直接走生成路径）。
     */
    public static boolean searchTick() {
        if (search == null) {
            return false;
        }
        if (!search.isDone()) {
            search.tick();
        }
        return search.isDone();
    }

    /**
     * pre20：搜索完成后产出快照。{@code site().real()} 为真 → 现成结构路径（无生成、无残留）；
     * 兜底点 / 搜索失败 / 现成结构不可用（扫不到祭坛）→ 降级走 {@link #stage} 生成路径
     * （pre19 快照还原兜底残留）。两条路径对上层完全透明。
     */
    @Nullable
    public static Snapshot stageFromSearch(MinecraftServer server, Vec3 seedHint) {
        Plot2Sites.SiteSearch done = search;
        search = null;
        if (done != null && done.isDone()) {
            Plot2Sites.Site site = done.site();
            if (site != null && site.real()) {
                Snapshot snap = stagePrebuilt(server, site.anchor());
                if (snap != null) {
                    LOGGER.info("[plot1cg][troll] prebuilt arena located at {} — NO generation needed",
                            site.anchor());
                    return snap;
                }
                LOGGER.info("[plot1cg][troll] prebuilt arena unusable (no altar?) — falling back to generation");
            } else {
                LOGGER.info("[plot1cg][troll] no real shadow_arena found (fallback site {}) — falling back to generation",
                        site != null ? site.anchor() : "n/a");
            }
        }
        return stage(server, seedHint);
    }

    /**
     * pre20：现成结构路径——以 SiteSearch 命中的真实结构锚点为中心，保活结构覆盖区块、
     * 扫渊影祭坛、算站位。不写任何方块；{@code prebuilt=true} 使 placeArena 空转、
     * restore 无方块还原（结构属于世界，演出后天然保留）。
     */
    @Nullable
    private static Snapshot stagePrebuilt(MinecraftServer server, Vec3 anchor) {
        ResourceLocation dimRl = ResourceLocation.tryParse(CutsceneConfig.TROLL_DIMENSION_ID.get());
        ResourceLocation altarRl = ResourceLocation.tryParse(CutsceneConfig.TROLL_ALTAR_BLOCK_ID.get());
        ResourceLocation tplRl = ResourceLocation.tryParse(CutsceneConfig.TROLL_ARENA_TEMPLATE_ID.get());
        if (dimRl == null || altarRl == null || tplRl == null) {
            return null;
        }
        ServerLevel shadow = server.getLevel(ResourceKey.create(Registries.DIMENSION, dimRl));
        if (shadow == null) {
            return null;
        }
        Block altarBlock = ForgeRegistries.BLOCKS.getValue(altarRl);
        if (altarBlock == null) {
            return null;
        }
        Snapshot snap = new Snapshot(shadow);
        try {
            int bx = (int) Math.floor(anchor.x);
            int bz = (int) Math.floor(anchor.z);
            int groundY = shadow.getHeight(Heightmap.Types.WORLD_SURFACE, bx, bz);
            // 保活结构覆盖区块：按模板尺寸精确圈定（与 stage() 的圈定口径一致）。
            Vec3i size = new Vec3i(64, 16, 64);
            try {
                size = server.getStructureManager().get(tplRl)
                        .map(StructureTemplate::getSize).orElse(size);
            } catch (Throwable ignored) {
            }
            BlockPos origin = new BlockPos(bx - (size.getX() >> 1), 0, bz - (size.getZ() >> 1));
            int minCx = origin.getX() >> 4;
            int maxCx = (origin.getX() + size.getX()) >> 4;
            int minCz = origin.getZ() >> 4;
            int maxCz = (origin.getZ() + size.getZ()) >> 4;
            int forced = 0;
            for (int cx2 = minCx; cx2 <= maxCx; ++cx2) {
                for (int cz2 = minCz; cz2 <= maxCz; ++cz2) {
                    ChunkPos cp = new ChunkPos(cx2, cz2);
                    if (!snap.guarded.contains(cp)) {
                        try {
                            if (shadow.setChunkForced(cx2, cz2, true)) {
                                snap.guarded.add(cp);
                                forced++;
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                    try {
                        shadow.getChunk(cx2, cz2, ChunkStatus.FULL, true);
                    } catch (Throwable ignored) {
                    }
                }
            }
            snap.sitePos = new BlockPos(bx, groundY, bz);
            snap.centerPos = new Vec3(bx + 0.5, groundY, bz + 0.5);
            snap.groundY = groundY;
            // 扫渊影祭坛（扫描窗口与 placeArena 一致）；扫不到视为现成结构不可用 → 降级。
            int yTop = Math.min(shadow.getMaxBuildHeight() - 2, groundY + size.getY() + 4);
            int yBottom = Math.max(shadow.getMinBuildHeight() + 2, groundY - 2);
            BlockPos altar = findAltar(shadow, snap.centerPos, altarBlock, yTop, yBottom);
            if (altar == null) {
                LOGGER.warn("[plot1cg][troll] prebuilt arena at {} has no {} — degraded to generation",
                        anchor, altarRl);
                restore(snap);
                return null;
            }
            snap.altarPos = new Vec3(altar.getX() + 0.5, altar.getY(), altar.getZ() + 0.5);
            snap.bossPos = new Vec3(altar.getX() + 0.5, altar.getY() + 1.0, altar.getZ() + 0.5);
            snap.landPos = findStand(shadow, altar);
            snap.prebuilt = true;
            snap.arenaPlaced = true;   // 结构已就绪（语义：无需再落地）
            LOGGER.info("[plot1cg][troll] prebuilt arena staged — anchor=({},{},{}) groundY={} altar={} stand={} ({} chunks guarded)",
                    bx, groundY, bz, groundY, altar.toShortString(), snap.landPos, forced);
            return snap;
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg][troll] stagePrebuilt failed: {}", t.toString());
            restore(snap);
            return null;
        }
    }

    /**
     * 预布置（黑屏期）：定位 shadow_forest 维度 + <b>红仙人掌林群系</b>（用户定案：临时竞技场
     * 只落在 {@code shadowlands:red_cactus_forest}）→ 用主模组结构模板 NBT
     * （{@code data/etbw2/structures/shadow_arena.nbt}，123×33×122）在群系内<b>临时生成</b>
     * 一座暗影竞技场 → 保活覆盖区块 → 扫出中心渊影祭坛 → 算出玩家站位 / BOSS 脚点。
     * <b>不生成 BOSS</b>——真正召唤（{@link #summonBoss}）在镜头窗前 {@code TROLL_DIM_ENTER} 才执行。
     *
     * <p><b>v2.2.8 第九轮重做</b>：不再做 {@code etbw2:shadow_arena} 网格结构定位（spacing=138
     * 区块，实测大半径扫描预算耗尽 → 整段跳过，跨维度"没效果"的根因）。群系搜索走
     * {@code findClosestBiome3d}（纯噪声采样，不生成区块），模板生成由本模组自己落地，
     * 与真实结构分布解耦。</p>
     *
     * @return 快照；任一软依赖缺失 / 群系搜索失败返回 null（调用方整段跳过）
     */
    @Nullable
    public static Snapshot stage(MinecraftServer server, Vec3 seedHint) {
        ResourceLocation dimRl = ResourceLocation.tryParse(CutsceneConfig.TROLL_DIMENSION_ID.get());
        ResourceLocation structRl = ResourceLocation.tryParse(CutsceneConfig.TROLL_ARENA_STRUCTURE_ID.get());
        ResourceLocation altarRl = ResourceLocation.tryParse(CutsceneConfig.TROLL_ALTAR_BLOCK_ID.get());
        ResourceLocation bossRl = ResourceLocation.tryParse(CutsceneConfig.TROLL_BOSS_ID.get());
        ResourceLocation biomeRl = ResourceLocation.tryParse(CutsceneConfig.TROLL_FOREST_BIOME_ID.get());
        ResourceLocation tplRl = ResourceLocation.tryParse(CutsceneConfig.TROLL_ARENA_TEMPLATE_ID.get());
        if (dimRl == null || structRl == null || altarRl == null || bossRl == null
                || biomeRl == null || tplRl == null) {
            LOGGER.warn("[plot1cg][troll] invalid config id (dim/struct/altar/boss/biome/template) — segment skipped");
            return null;
        }

        ServerLevel shadow = server.getLevel(ResourceKey.create(Registries.DIMENSION, dimRl));
        if (shadow == null) {
            LOGGER.info("[plot1cg][troll] dimension {} not loaded — segment skipped", dimRl);
            return null;
        }
        Block altarBlock = ForgeRegistries.BLOCKS.getValue(altarRl);
        EntityType<?> bossType = ForgeRegistries.ENTITY_TYPES.getValue(bossRl);
        if (altarBlock == null || bossType == null) {
            LOGGER.info("[plot1cg][troll] altar block / boss entity not registered — segment skipped");
            return null;
        }
        Optional<StructureTemplate> tplOpt;
        try {
            tplOpt = server.getStructureManager().get(tplRl);
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg][troll] template {} load failed: {}", tplRl, t.toString());
            return null;
        }
        if (tplOpt.isEmpty()) {
            LOGGER.info("[plot1cg][troll] template {} absent — segment skipped", tplRl);
            return null;
        }
        StructureTemplate template = tplOpt.get();

        Snapshot snap = new Snapshot(shadow);
        try {
            // [1] 搜红仙人掌林群系（纯噪声采样，零区块生成）。搜索中心用触发点 XZ 平移到
            // forest 维度（坐标无关联、仅作种子）。找不到红仙人掌林则退而求其次：
            // 任意 #shadowlands:is_shadow_forest 群系（保演出可用）。
            ResourceKey<net.minecraft.world.level.biome.Biome> biomeKey =
                    ResourceKey.create(Registries.BIOME, biomeRl);
            int radius = CutsceneConfig.TROLL_BIOME_SEARCH_RADIUS.get();
            BlockPos seed = BlockPos.containing(seedHint.x, 64.0, seedHint.z);
            BlockPos site = findBiomeSite(shadow, biomeKey, seed, radius);
            if (site == null) {
                TagKey<net.minecraft.world.level.biome.Biome> forestTag =
                        TagKey.create(Registries.BIOME, new ResourceLocation("shadowlands", "is_shadow_forest"));
                site = findBiomeSite(shadow, forestTag, seed, radius);
                if (site == null) {
                    LOGGER.info("[plot1cg][troll] no {} / is_shadow_forest within {} blocks — segment skipped",
                            biomeRl, radius);
                    return null;
                }
                LOGGER.info("[plot1cg][troll] {} not found — fell back to any is_shadow_forest biome at {}",
                        biomeRl, site.toShortString());
            }

            // [2] 保活模板实际覆盖范围的 FULL 区块（按 origin..origin+size 精确圈定，
            // 123×33×122 → 8×8=64 个区块；不用半径圈定以免 17×17=289 个区块的卡顿量级）。
            Vec3i size = template.getSize();
            BlockPos origin = new BlockPos(site.getX() - (size.getX() >> 1), 0, site.getZ() - (size.getZ() >> 1));
            int minCx = origin.getX() >> 4;
            int maxCx = (origin.getX() + size.getX()) >> 4;
            int minCz = origin.getZ() >> 4;
            int maxCz = (origin.getZ() + size.getZ()) >> 4;
            int forced = 0;
            for (int cx2 = minCx; cx2 <= maxCx; cx2++) {
                for (int cz2 = minCz; cz2 <= maxCz; cz2++) {
                    ChunkPos cp = new ChunkPos(cx2, cz2);
                    if (!snap.guarded.contains(cp)) {
                        try {
                            if (shadow.setChunkForced(cx2, cz2, true)) {
                                snap.guarded.add(cp);
                                forced++;
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                    // 2.6.5：删除原来的同步 getChunk(FULL, true) 循环——72 个区块同步生成
                    // 曾把服务端线程卡死 ~5s（实机日志铁证：t≈6→11s，时间轴压缩、节点连发）。
                    // 现只挂 force 票证，区块由原版区块系统在工作线程异步生成；
                    // placeArena（123s+ BOSS 段才执行）时区块早已就绪，直接落结构。
                }
            }
            LOGGER.info("[plot1cg][troll] arena chunk field forced: {} chunks ({}x{} covering template {}x{}) — async generation via tickets",
                    forced, maxCx - minCx + 1, maxCz - minCz + 1, size.getX(), size.getZ());

            // [3] 2.2.8_pre5 分镜语义修正：开场「暗影森林前瞻」段（11.060~20.160s，对上
            //     「…这场劫难源自与主世界相连的暗影森林 / 五百年前，这片大陆曾是一片乐土」两句）
            //     只展示【自然地形特写】，此处【不落地竞技场结构】。本阶段只记录选址与地表锚点：
            //     site 用于预热往返 + 开场自然特写；竞技场结构落地 / 祭坛扫描 / BOSS 召唤
            //     全部推迟到 BOSS 召唤段（「召唤并讨伐渊影巨魔」）的 placeArena() 执行。
            int cx = site.getX();
            int cz = site.getZ();
            int groundY = shadow.getHeight(Heightmap.Types.WORLD_SURFACE, cx, cz);
            snap.sitePos = site;
            snap.centerPos = new Vec3(cx + 0.5, groundY, cz + 0.5);
            snap.groundY = groundY;
            // 开场段的自然地表站位：在选址中心附近找一块可站地表（不依赖祭坛结构）。
            Vec3 naturalStand = findNaturalStand(shadow, cx, cz, groundY);
            snap.landPos = naturalStand;
            snap.arenaPlaced = false;

            LOGGER.info("[plot1cg][troll] natural forest site staged (NO arena yet) in {} — center={} groundY={} naturalStand={}",
                    dimRl, snap.centerPos, groundY, naturalStand);
            return snap;
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg][troll] stage failed: {}", t.toString());
            restore(snap);
            return null;
        }
    }

    /**
     * 开场森林段的自然地表站位：在群系选址中心附近逐环找一块可站地表。此时竞技场结构
     * 尚未落地，站位仅用于「暗影森林自然特写」段的玩家瞬移 / 相机锚点，与祭坛无关。
     * BOSS 段落地铁竞技场后，{@link #placeArena} 会用祭坛旁站位覆盖它。
     */
    private static Vec3 findNaturalStand(ServerLevel level, int cx, int cz, int groundY) {
        int[][] ring = {{0, 0}, {0, 1}, {1, 0}, {0, -1}, {-1, 0}, {1, 1}, {-1, -1}, {1, -1}, {-1, 1},
                {0, 2}, {2, 0}, {0, -2}, {-2, 0}, {2, 2}, {-2, -2}, {2, -2}, {-2, 2}};
        for (int[] d : ring) {
            int bx = cx + d[0];
            int bz = cz + d[1];
            int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, bx, bz);
            for (int y = top; y >= top - 3 && y > level.getMinBuildHeight(); y--) {
                BlockPos p = new BlockPos(bx, y, bz);
                BlockStateProbe probe = new BlockStateProbe(level, p);
                if (probe.standable() && probe.passable(p.above()) && probe.passable(p.above(2))) {
                    return new Vec3(bx + 0.5, y + 1.0, bz + 0.5);
                }
            }
        }
        return new Vec3(cx + 0.5, groundY + 1.0, cz + 0.5);
    }

    /**
     * 群系落点搜索：{@code findClosestBiome3d}（/locatebiome 同款，纯噪声采样不生成区块）。
     * 水平步长 32 / 垂直步长 8，radius 来自 config（默认 2048）。找不到返回 null。
     */
    @Nullable
    private static BlockPos findBiomeSite(ServerLevel level,
                                          ResourceKey<net.minecraft.world.level.biome.Biome> key,
                                          BlockPos seed, int radius) {
        try {
            Pair<BlockPos, Holder<net.minecraft.world.level.biome.Biome>> hit =
                    level.findClosestBiome3d(h -> h.is(key), seed, radius, 32, 8);
            return hit != null ? hit.getFirst() : null;
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg][troll] biome search for {} failed: {}", key.location(), t.toString());
            return null;
        }
    }

    @Nullable
    private static BlockPos findBiomeSite(ServerLevel level,
                                          TagKey<net.minecraft.world.level.biome.Biome> tag,
                                          BlockPos seed, int radius) {
        try {
            Pair<BlockPos, Holder<net.minecraft.world.level.biome.Biome>> hit =
                    level.findClosestBiome3d(h -> h.is(tag), seed, radius, 32, 8);
            return hit != null ? hit.getFirst() : null;
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg][troll] biome tag search failed: {}", t.toString());
            return null;
        }
    }

    /**
     * 2.2.8_pre5 分镜语义修正——BOSS 召唤段（「召唤并讨伐渊影巨魔」，{@code TROLL_DIM_ENTER}）
     * 才落地竞技场：在 {@link #stage} 预选的红仙人掌林 site 上临时生成 shadow_arena.nbt，
     * 扫出渊影祭坛、算 BOSS 脚点与玩家祭坛旁站位（覆盖开场段的自然地形站位）。
     *
     * <p>开场森林前瞻段（11.060~20.160s）只展示自然地形、不调用本方法，画面里没有结构；
     * 这样「第一次展示暗影森林环境」是纯环境特写，「暗影之星召唤渊影巨魔」才是结构 +
     * BOSS 的压迫感分镜。区块在 stage() 阶段已保活生成，落地是无加载屏的纯方块写入。
     * 幂等：重复调用只落地一次。失败时保留自然地形快照，BOSS 段仍可优雅降级。</p>
     *
     * @return 是否成功落地竞技场
     */
    public static boolean placeArena(@Nullable Snapshot snap) {
        if (snap == null || snap.restored || snap.arenaPlaced || snap.sitePos == null) {
            return snap != null && snap.arenaPlaced;
        }
        // pre20：现成结构模式——结构由 worldgen 天然存在，不写任何方块（零残留）。
        if (snap.prebuilt) {
            LOGGER.info("[plot1cg][troll] arena is prebuilt (worldgen) — skipping template placement");
            return true;
        }
        ServerLevel shadow = snap.level;
        try {
            ResourceLocation altarRl = ResourceLocation.tryParse(CutsceneConfig.TROLL_ALTAR_BLOCK_ID.get());
            ResourceLocation tplRl = ResourceLocation.tryParse(CutsceneConfig.TROLL_ARENA_TEMPLATE_ID.get());
            if (altarRl == null || tplRl == null) {
                return false;
            }
            Block altarBlock = ForgeRegistries.BLOCKS.getValue(altarRl);
            if (altarBlock == null) {
                return false;
            }
            Optional<StructureTemplate> tplOpt = shadow.getServer().getStructureManager().get(tplRl);
            if (tplOpt.isEmpty()) {
                return false;
            }
            StructureTemplate template = tplOpt.get();

            Vec3i size = template.getSize();
            BlockPos site = snap.sitePos;
            int groundY = snap.groundY;
            BlockPos origin = new BlockPos(site.getX() - (size.getX() >> 1), 0, site.getZ() - (size.getZ() >> 1));
            BlockPos placeOrigin = new BlockPos(origin.getX(), groundY, origin.getZ());
            StructurePlaceSettings ps = new StructurePlaceSettings()
                    .setMirror(net.minecraft.world.level.block.Mirror.NONE)
                    .setRotation(net.minecraft.world.level.block.Rotation.NONE)
                    .setIgnoreEntities(true);

            // pre19：落地前抓取原始地形快照（ignoreAir=false → 空气也记入，还原时能清掉竞技场方块）。
            // 只在首场（terrainBackup 为空）抓一次；还原后 restored=true 幂等，不会重复。
            if (snap.terrainBackup == null) {
                try {
                    StructureTemplate backup = new StructureTemplate();
                    backup.fillFromWorld(shadow, placeOrigin, size, false, null);
                    snap.terrainBackup = backup;
                    snap.backupOrigin = placeOrigin;
                    snap.backupSize = size;
                    LOGGER.info("[plot1cg][troll] terrain backup captured before arena placement at {} (size={}x{}x{})",
                            placeOrigin.toShortString(), size.getX(), size.getY(), size.getZ());
                } catch (Throwable t) {
                    LOGGER.warn("[plot1cg][troll] terrain backup failed (arena will still place, may persist until world reload): {}",
                            t.toString());
                    snap.terrainBackup = null;
                }
            }

            boolean placed = template.placeInWorld(shadow, placeOrigin, placeOrigin, ps, shadow.random, 2);

            // 扫出渊影祭坛（找不到则以场地中心兜底，BOSS 段仍可演出）。
            int yTop = Math.min(shadow.getMaxBuildHeight() - 2, groundY + size.getY() + 4);
            int yBottom = Math.max(shadow.getMinBuildHeight() + 2, groundY - 2);
            BlockPos altar = findAltar(shadow, snap.centerPos, altarBlock, yTop, yBottom);
            if (altar == null) {
                LOGGER.warn("[plot1cg][troll] placeArena: altar {} not found — fallback to site center", altarRl);
                altar = new BlockPos(site.getX(), groundY, site.getZ());
            }
            snap.altarPos = new Vec3(altar.getX() + 0.5, altar.getY(), altar.getZ() + 0.5);
            snap.bossPos = new Vec3(altar.getX() + 0.5, altar.getY() + 1.0, altar.getZ() + 0.5);
            // 祭坛旁站位（相机 / 玩家落点），覆盖开场段的自然地形站位。
            snap.landPos = findStand(shadow, altar);
            snap.arenaPlaced = true;
            LOGGER.info("[plot1cg][troll] arena PLACED at BOSS segment {} (size={}x{}x{}, groundY={}, placed={}) — altar={} stand={}",
                    placeOrigin.toShortString(), size.getX(), size.getY(), size.getZ(), groundY, placed,
                    altar.toShortString(), snap.landPos);
            return true;
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg][troll] placeArena failed: {}", t.toString());
            return false;
        }
    }

    /**
     * 镜头窗前召唤（{@code TROLL_DIM_ENTER}）：在祭坛上生成临时 BOSS（NoAI / 无敌 / 静音 /
     * 无重力悬停于祭坛上方），并播放主模组同款仪式粒子 + 音效。返回实体 id（失败 -1）。
     * 调用前须先 {@link #placeArena} 落地竞技场（内部对未落地状态做了兜底检查）。
     */
    public static int summonBoss(@Nullable Snapshot snap) {
        if (snap == null || snap.restored || snap.bossEntityId >= 0) {
            return snap != null ? snap.bossEntityId : -1;
        }
        // 兜底：若调用方尚未落地竞技场（bossPos 为空），先同步落地一次。幂等。
        if (snap.bossPos == null) {
            if (!placeArena(snap) || snap.bossPos == null) {
                return -1;
            }
        }
        ResourceLocation bossRl = ResourceLocation.tryParse(CutsceneConfig.TROLL_BOSS_ID.get());
        if (bossRl == null) {
            return -1;
        }
        try {
            EntityType<?> bossType = ForgeRegistries.ENTITY_TYPES.getValue(bossRl);
            if (bossType == null) {
                LOGGER.warn("[plot1cg][troll] boss {} not registered — summon skipped", bossRl);
                return -1;
            }
            Entity boss = bossType.create(snap.level);
            if (boss == null) {
                return -1;
            }
            Vec3 b = snap.bossPos;
            // 生成位置抬高到祭坛上方约 3.6 格：核心模组的 spawn 入场动画是从空中缓缓降下，
            // 低位生成会让「升起」穿进祭坛底座；抬高后正好完整展示下压/悬浮的压迫感。
            boss.moveTo(b.x, b.y + 3.6, b.z, 0.0F, 0.0F);
            if (boss instanceof Mob mob) {
                mob.setNoAi(true);
                mob.setPersistenceRequired();
            }
            boss.setInvulnerable(true);
            boss.setSilent(true);
            boss.setNoGravity(true);
            // 先静默：让 core 的 bossEvent 不弹全服 BOSS 血条，也不自动播 BOSS 战 BGM。
            silenceBossEvent(boss);
            // 强制 passive：即使长窗口越过 spawn 保护期也不会主动pickTarget/放技能/发全服消息。
            forcePassive(boss);
            snap.level.addFreshEntity(boss);
            snap.bossEntityId = boss.getId();

            // 完整 4s 出场动画：反射调用 core 的 setSpawning(true)（= beginSpawnEntrance，
            // 内部置 spawnGraceTicks=80 + 播放 GEO "spawn"）。这是用户要求「完整保留」的那段。
            triggerSpawnAnimation(boss);

            // 祭坛桌上放一枚可见的「渊影之星」引子（独立 ItemEntity，不会触发真实仪式）。
            spawnStarLure(snap);

            // 精简后的仪式氛围：起手 charge 音效 + 汇聚粒子；爆炸/下落对齐 spawn 动画收束。
            playRitualVfx(snap);
            LOGGER.info("[plot1cg][troll] boss summoned with full spawn anim (id={}) at {} — starLure={}",
                    boss.getId(), b, snap.starItemId);
            return boss.getId();
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg][troll] summonBoss failed: {}", t.toString());
            return -1;
        }
    }

    /** 反射隐藏 core BOSS 的事件血条（ServerBossEvent.setVisible(false)），避免全服 BOSS 条。 */
    private static void silenceBossEvent(Entity boss) {
        try {
            java.lang.reflect.Method getEvent = boss.getClass().getMethod("getBossEvent");
            Object event = getEvent.invoke(boss);
            if (event != null) {
                java.lang.reflect.Method setVisible = event.getClass().getMethod("setVisible", boolean.class);
                setVisible.invoke(event, false);
            }
        } catch (Throwable t) {
            LOGGER.debug("[plot1cg][troll] bossEvent hide skipped: {}", t.toString());
        }
    }

    /**
     * 反射把 core BOSS 的私有 {@code passive} 字段置 true。passive 下
     * {@code serverAiTick} 的 {@code combatTarget = passive ? null : pickTarget()} 恒为 null，
     * 因此不会追击/放技能/发全服台词；且 homePos 未设置（= ORIGIN），checkFullReset 直接早退，
     * 不会触发脱战/返还渊影之星。这样演示 BOSS 在长镜头里始终安静悬浮。
     */
    private static void forcePassive(Entity boss) {
        try {
            java.lang.reflect.Field f = findField(boss.getClass(), "passive");
            if (f != null) {
                f.setAccessible(true);
                f.setBoolean(boss, true);
            }
        } catch (Throwable t) {
            LOGGER.debug("[plot1cg][troll] passive set skipped: {}", t.toString());
        }
    }

    /** 反射调用 core BOSS 的 {@code setSpawning(true)}，播放完整 GEO spawn 入场动画 + 80tick 保护。 */
    private static void triggerSpawnAnimation(Entity boss) {
        try {
            java.lang.reflect.Method m = boss.getClass().getMethod("setSpawning", boolean.class);
            m.invoke(boss, true);
            LOGGER.info("[plot1cg][troll] core spawn animation triggered on demo boss");
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg][troll] spawn animation trigger failed (segment still plays): {}", t.toString());
        }
    }

    /** 递归查找字段（含父类），软依赖下按字段名反射。 */
    private static java.lang.reflect.Field findField(Class<?> cls, String name) {
        for (Class<?> c = cls; c != null; c = c.getSuperclass()) {
            try {
                return c.getDeclaredField(name);
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    /** 在祭坛桌上生成一枚可见的「渊影之星」作为召唤引子（软依赖，缺物品则跳过，绝不影响 BOSS 演出）。 */
    private static void spawnStarLure(Snapshot snap) {
        if (snap.altarPos == null) {
            return;
        }
        try {
            net.minecraft.world.item.Item star = ForgeRegistries.ITEMS.getValue(
                    new ResourceLocation("etbw2", "shadow_star"));
            if (star == null) {
                LOGGER.info("[plot1cg][troll] shadow_star item absent — lure skipped");
                return;
            }
            Vec3 a = snap.altarPos;
            net.minecraft.world.entity.item.ItemEntity lure = new net.minecraft.world.entity.item.ItemEntity(
                    snap.level, a.x, a.y + 1.2, a.z, new net.minecraft.world.item.ItemStack(star));
            lure.setUnlimitedLifetime();
            lure.setPickUpDelay(Short.MAX_VALUE);   // 永不被拾取
            lure.setNoGravity(true);                 // 悬停在祭坛上方
            lure.setInvulnerable(true);
            lure.setSilent(true);
            lure.setDeltaMovement(0.0, 0.0, 0.0);
            snap.level.addFreshEntity(lure);
            snap.starItemId = lure.getId();
        } catch (Throwable t) {
            LOGGER.debug("[plot1cg][troll] star lure skipped: {}", t.toString());
        }
    }

    /** 在竞技场锚点附近扫描目标祭坛方块，返回距锚点最近的一座（Y 扫描带由调用方给出）。 */
    @Nullable
    private static BlockPos findAltar(ServerLevel level, Vec3 arena, Block altarBlock, int yTop, int yBottom) {
        int ax = (int) Math.floor(arena.x);
        int az = (int) Math.floor(arena.z);
        int top = Math.min(level.getMaxBuildHeight() - 2, yTop);
        int bottom = Math.max(level.getMinBuildHeight() + 2, yBottom);
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (int dx = -ALTAR_SCAN_RADIUS; dx <= ALTAR_SCAN_RADIUS; dx++) {
            for (int dz = -ALTAR_SCAN_RADIUS; dz <= ALTAR_SCAN_RADIUS; dz++) {
                for (int y = top; y >= bottom; y--) {
                    BlockPos p = new BlockPos(ax + dx, y, az + dz);
                    if (!level.getBlockState(p).is(altarBlock)) {
                        continue;
                    }
                    double d = dx * dx + dz * dz;
                    if (d < bestDist) {
                        bestDist = d;
                        best = p;
                    }
                    break; // 同一柱体只取最上方那格
                }
            }
        }
        return best;
    }

    /** 玩家站位：祭坛水平前方 STAND_DISTANCE 格，落到可站地表（站不上则退到祭坛旁地面）。 */
    private static Vec3 findStand(ServerLevel level, BlockPos altar) {
        int ax = altar.getX();
        int az = altar.getZ();
        // 优先祭坛 +Z 方向（与祭坛面朝无关，只为取景稳定）；不通透则逐方向回退。
        int[][] dirs = {{0, 1}, {1, 0}, {0, -1}, {-1, 0}, {1, 1}, {-1, -1}, {1, -1}, {-1, 1}};
        for (int[] d : dirs) {
            int bx = ax + d[0] * (int) STAND_DISTANCE;
            int bz = az + d[1] * (int) STAND_DISTANCE;
            int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, bx, bz);
            for (int y = top; y >= top - 3 && y > level.getMinBuildHeight(); y--) {
                BlockPos p = new BlockPos(bx, y, bz);
                BlockStateProbe probe = new BlockStateProbe(level, p);
                if (probe.standable() && probe.passable(p.above()) && probe.passable(p.above(2))) {
                    return new Vec3(bx + 0.5, y + 1.0, bz + 0.5);
                }
            }
        }
        // 兜底：祭坛自身地表 +1（BOSS 附近的地面）。
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, ax, az);
        return new Vec3(ax + 0.5, top + 1.0, az + 0.5);
    }

    /**
     * 精简版仪式氛围（2.2.8 定案：视觉精简、出场动画完整保留）：
     * 起手一次「暗影能量汇聚」charge 音效 + 汇聚/冲击粒子，点燃爆发用 core 同款
     * ritual.explosion。真正的 4s 出场交给 {@link #triggerSpawnAnimation} 播放。
     * 软依赖，缺音效静默、缺粒子 api 不影响 BOSS 演出。
     */
    private static void playRitualVfx(Snapshot snap) {
        if (snap.altarPos == null) {
            return;
        }
        ServerLevel level = snap.level;
        Vec3 a = snap.altarPos;
        try {
            // 汇聚：围绕祭坛向上盘旋的暗影粒子（精简为两簇，保留观感）。
            for (int i = 0; i < 32; i++) {
                double ang = level.random.nextDouble() * Math.PI * 2.0;
                double r = 0.6 + level.random.nextDouble() * 1.8;
                level.sendParticles(ParticleTypes.PORTAL,
                        a.x + Math.cos(ang) * r, a.y + 0.6 + level.random.nextDouble() * 2.4,
                        a.z + Math.sin(ang) * r, 1, 0.0, 0.05, 0.0, 0.02);
            }
            for (int i = 0; i < 16; i++) {
                double ox = a.x + (level.random.nextDouble() - 0.5) * 3.0;
                double oz = a.z + (level.random.nextDouble() - 0.5) * 3.0;
                level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, ox, a.y + 0.2, oz,
                        1, 0.0, 0.02, 0.0, 0.01);
            }
            level.sendParticles(ParticleTypes.ENCHANT, a.x, a.y + 1.6, a.z,
                    12, 0.5, 0.5, 0.5, 0.02);
        } catch (Throwable ignored) {
        }
        try {
            BlockPos p = BlockPos.containing(a);
            net.minecraft.sounds.SoundEvent charge = ForgeRegistries.SOUND_EVENTS.getValue(
                    new ResourceLocation("etbw2", "ritual.charge"));
            net.minecraft.sounds.SoundEvent boom = ForgeRegistries.SOUND_EVENTS.getValue(
                    new ResourceLocation("etbw2", "ritual.explosion"));
            if (charge != null) {
                level.playSound(null, p, charge, SoundSource.HOSTILE, 2.0F, 0.8F);
            }
            if (boom != null) {
                level.playSound(null, p, boom, SoundSource.HOSTILE, 2.0F, 1.0F);
            }
        } catch (Throwable ignored) {
        }
    }

    /** 还原：discard 演示 BOSS + 释放保活区块（幂等）。 */
    public static void restore(@Nullable Snapshot snap) {
        if (snap == null || snap.restored) {
            return;
        }
        snap.restored = true;
        try {
            if (snap.bossEntityId >= 0) {
                Entity boss = snap.level.getEntity(snap.bossEntityId);
                if (boss != null && !boss.isRemoved()) {
                    boss.discard();
                }
            }
        } catch (Throwable ignored) {
        }
        // 清除祭坛上的「渊影之星」引子（独立 ItemEntity，discard 即消失，不留落物）。
        try {
            if (snap.starItemId >= 0) {
                Entity lure = snap.level.getEntity(snap.starItemId);
                if (lure != null && !lure.isRemoved()) {
                    lure.discard();
                }
            }
        } catch (Throwable ignored) {
        }

        // pre19：还原落地前的原始地形——用快照覆盖竞技场占据的体积（含空气清掉多余方块）。
        // 必须在释放强制加载区块之前执行，确保目标区块仍 loaded。
        if (snap.terrainBackup != null && snap.backupOrigin != null && snap.backupSize != null) {
            try {
                StructurePlaceSettings ps = new StructurePlaceSettings()
                        .setMirror(net.minecraft.world.level.block.Mirror.NONE)
                        .setRotation(net.minecraft.world.level.block.Rotation.NONE)
                        .setIgnoreEntities(true);
                snap.terrainBackup.placeInWorld(snap.level, snap.backupOrigin, snap.backupOrigin,
                        ps, snap.level.random, 2);
                LOGGER.info("[plot1cg][troll] terrain RESTORED from backup at {} — arena structure removed",
                        snap.backupOrigin.toShortString());
            } catch (Throwable t) {
                LOGGER.warn("[plot1cg][troll] terrain restore failed: {}", t.toString());
            }
            snap.terrainBackup = null;
            snap.backupOrigin = null;
            snap.backupSize = null;
        }

        CutsceneChunkGuard.release(snap.level, snap.guarded);
        LOGGER.info("[plot1cg][troll] restored (boss + star lure discarded, terrain reverted, chunks released)");
    }

    /** 轻量方块探测（避免重复引入 BlockTags 静态导入冲突）。 */
    private static final class BlockStateProbe {
        private final Level level;
        private final BlockPos pos;

        BlockStateProbe(Level level, BlockPos pos) {
            this.level = level;
            this.pos = pos;
        }

        boolean standable() {
            net.minecraft.world.level.block.state.BlockState st = level.getBlockState(pos);
            if (st.isAir() || !st.getFluidState().isEmpty()
                    || st.is(net.minecraft.tags.BlockTags.LEAVES)) {
                return false;
            }
            try {
                return !st.getCollisionShape(level, pos).isEmpty();
            } catch (Throwable t) {
                return true;
            }
        }

        boolean passable(BlockPos p) {
            net.minecraft.world.level.block.state.BlockState st = level.getBlockState(p);
            if (!st.getFluidState().isEmpty()) {
                return false;
            }
            if (st.isAir()) {
                return true;
            }
            try {
                return st.getCollisionShape(level, p).isEmpty();
            } catch (Throwable t) {
                return false;
            }
        }
    }
}
