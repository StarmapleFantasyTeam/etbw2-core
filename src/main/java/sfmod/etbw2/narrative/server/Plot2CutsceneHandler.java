package sfmod.etbw2.narrative.server;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.ModDeps;
import sfmod.etbw2.narrative.cutscene.CutsceneConfig;
import sfmod.etbw2.narrative.cutscene.CutsceneLinesForest;
import sfmod.etbw2.narrative.cutscene.Plot2Timeline;
import sfmod.etbw2.narrative.network.NarrativePackets;
import sfmod.etbw2.narrative.network.Plot2CutsceneAbortPacket;
import sfmod.etbw2.narrative.network.Plot2CutscenePreloadPacket;
import sfmod.etbw2.narrative.network.Plot2CutsceneStartPacket;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * plot2cg 服务端剧情处理器（灾变 · cataclysm）。
 *
 * <p><b>触发</b>：玩家右键 {@code shadowlands:shadow_walker}（暗影行者）即开始一场「写标记」的正式演出；
 * 被右键的暗影行者 NPC 全程冻结 AI（{@code setNoAi(true)}），直到 CG 结束才解冻。此外部触发亦可被
 * KubeJS / 未来触发器通过 {@link #tryStart(ServerPlayer, ServerLevel, Entity)} 复用。</p>
 *
 * <p><b>v1.5.7 远端真实舞台</b>：玩家<b>全程不传送</b>——留在触发点面对暗影行者听故事。
 * 服务端在预布置阶段定位<b>诅咒金字塔</b>与<b>寒苦监牢</b>（cataclysm 真实结构），在金字塔旁
 * 地表搭建整套舞台实体，两处区块经 {@link CinematicRelay} 强制加载；正式时间轴中镜头切往
 * 舞台的时刻（[2] 13.14s / [20] 170.86s）把客户端区块中心切过去并流式下发地形；收尾
 * {@code finishCutscene} 归还区块视野、传回触发点（维度/坐标/朝向还原）并面朝暗影行者。</p>
 *
 * <p><b>软依赖</b>：plot2 依赖 cataclysm（未安装则整章删减）。cataclysm 缺失时 {@link #tryStart} 直接拒绝。</p>
 */
@Mod.EventBusSubscriber(modid = Etbw2Narrative.MOD_ID)
public final class Plot2CutsceneHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    /** 暗影行者（shadowlands:shadow_walker）——右键触发对象。 */
    private static final ResourceLocation SHADOW_WALKER = new ResourceLocation("shadowlands", "shadow_walker");
    /** 虚空升级核心（shadowlands:void_upgrade_core）——手持它右键暗影行者才触发 plot2；plot2 完成 also 发放。 */
    private static final ResourceLocation VOID_UPGRADE_CORE = new ResourceLocation("shadowlands", "void_upgrade_core");

    /** 预布置最短展示时长（tick）：仅作下限，避免「剧情加载中」一闪而过；真正开播以场景布置就绪为准。 */
    private static final int PRELOAD_MIN_TICKS = 12;
    /** 预布置最长等待（tick，安全阀）：选址（≤40s）+ 预生成（≤30s）+ 余量，放宽到 120 秒。 */
    private static final int PRELOAD_MAX_TICKS = 2400;
    /** 传送前预生成的舞台核心区块半径（区块）：核心地面就位即可传送，其余区块由原版异步流送。 */
    private static final int PREGEN_RADIUS_CHUNKS = 8;
    /** 每 tick 预生成的区块数（每个 FULL 区块 ~100-300ms，摊平卡顿）。 */
    private static final int PREGEN_CHUNKS_PER_TICK = 2;
    /** 预生成阶段超时（秒）：超时立即开播，剩余区块交给原版传送后的异步流送。 */
    private static final long PREGEN_TIMEOUT_SECONDS = 30L;

    @Nullable
    private static ActiveCutscene current;

    /** 一次进行中的演出（同一时刻最多一场，全存档共用）。 */
    private static final class ActiveCutscene {
        final ServerPlayer player;
        final ServerLevel level;
        final CutsceneCameraRig camera = new CutsceneCameraRig();
        @Nullable
        final Entity npc;
        /** 触发点 → 暗影行者 的朝向（收尾传回触发点后玩家即以此朝向面对对话者）。 */
        final float triggerYaw;
        /** 暗影行者 → 玩家 的朝向（收尾解冻前让 NPC 仍面对玩家）。 */
        final float npcYaw;
        final Vec3 playerSavedPos;
        /** 2.2.7 安全点保护：触发点 3×3 强制加载，finish 统一释放。 */
        final java.util.Set<net.minecraft.world.level.ChunkPos> guardedChunks = new java.util.HashSet<>();
        final float playerSavedYaw;
        final float playerSavedPitch;
        final boolean playerInvulnSaved;
        // —— v1.5.8：以下全部延迟到预加载阶段构建（黑屏先于一切重活）——
        @Nullable
        Plot2Stage stage;
        @Nullable
        Vec3 pyramidAnchor;
        @Nullable
        Vec3 prisonAnchor;
        // v1.6.0：废弃远端区块投递（CinematicRelay），改为玩家真实传送到舞台——
        // 地形/实体/相机全部走原版正常流送，根除「远端区块被客户端卸载 + 玩家坠虚空」。
        /** 是否已把玩家（与相机锚点）传送到金字塔舞台。 */
        boolean transferredToPyramid;
        /** 是否已把玩家传送到寒苦监牢舞台。 */
        boolean transferredToPrison;
        // 2.2.7 实测修复（与 plot1 村民同根因）：舞台实体在预布置期生成、玩家后才传送
        // 到位，原版实体跟踪对「先生成、后传送」的实体不可靠（实测巨龙等舞台实体不渲染）。
        // 传送到位的同一 tick 把全部舞台实体注册进投递器手动同步；收尾统一 restore。
        /** 两段舞台（金字塔 / 寒苦监牢）各自的手动同步投递器。 */
        final java.util.List<CinematicRelay> stageRelays = new ArrayList<>();
        // —— v1.6.3 卡死修复：选址异步分帧 + 传送前分帧预生成 ——
        /** 分帧选址器（后台网格扫描 + 主线程分帧校验，限时 40s）。 */
        @Nullable
        Plot2Sites.SiteSearch pyramidSearch;
        @Nullable
        Plot2Sites.SiteSearch prisonSearch;
        /** 是否已启动分帧选址。 */
        boolean searchesStarted;
        /** 传送前预生成队列（两舞台核心区块）。 */
        List<net.minecraft.world.level.ChunkPos> pregenQueue = List.of();
        int pregenCursor;
        long pregenStartNanos;
        /** 预生成是否完成（含超时放行）。 */
        boolean pregenDone;
        int tick;
        /** v1.8.7：演出墙钟锚点（开播时刻）——节点按真实秒触发，服务端 tick 卡顿不再拖慢节点。 */
        long startWallMs;
        boolean finished;
        /** 服务端相机盔甲架实体 id（预布置阶段生成，正式 Start 时下发客户端）。 */
        int cameraEntityId = -1;
        /** 预布置阶段计时（达到阈值后发送正式 Start）。 */
        int preloadTicks;
        /** 是否已发送正式 Start（进入时间轴）。 */
        boolean started;
        /** 是否已将玩家朝向调整为尸壳（击杀演示段，避免玩家背对尸壳）。 */
        boolean huskFacingSet;
        // ---- 时间轴内的投递切换守卫 ----
        boolean pyramidStreamed;
        boolean prisonStreamed;
        /** 2.3.1：舞台实体周期重发 spawn 包的下一次时刻（秒；-1=未启动）。plot1 村民同款。 */
        double stageResyncAt = -1;

        ActiveCutscene(ServerPlayer player, ServerLevel level, @Nullable Entity npc) {
            this.player = player;
            this.level = level;
            this.npc = npc;
            this.playerSavedPos = player.position();
            this.playerSavedYaw = player.getYRot();
            this.playerSavedPitch = player.getXRot();
            this.playerInvulnSaved = player.isInvulnerable();
            // 2.2.7 安全点保护（plot4 范式，用户定案）：触发点 3×3 强制加载——玩家传送
            // 到污秽舞台演出期间原点无玩家 ticket，保活到 finish 传回时地形即时可用；
            // finishCutscene（正式结束/跳过/中止）统一释放。
            CutsceneChunkGuard.forceAround(level, this.playerSavedPos, 1, this.guardedChunks);
            // 触发点 → NPC 朝向（玩家面朝对话者）；NPC → 玩家 朝向
            if (npc != null) {
                double dx = npc.getX() - player.getX();
                double dz = npc.getZ() - player.getZ();
                this.triggerYaw = (float) (Math.atan2(dx, dz) * 180.0 / Math.PI);
                double ndx = player.getX() - npc.getX();
                double ndz = player.getZ() - npc.getZ();
                this.npcYaw = (float) (Math.atan2(ndx, ndz) * 180.0 / Math.PI);
            } else {
                this.triggerYaw = player.getYRot();
                this.npcYaw = player.getYRot() + 180.0F;
            }
        }
    }

    private Plot2CutsceneHandler() {
    }

    // ==================== 右键暗影行者触发 ====================

    @SubscribeEvent
    public static void onInteract(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        // 仅响应主手交互（避免主手/副手各触发一次）
        if (event.getHand() != InteractionHand.MAIN_HAND) {
            return;
        }
        Entity target = event.getTarget();
        if (target == null || !target.isAlive()) {
            return;
        }
        // 仅响应右键 shadowlands:shadow_walker（暗影行者）
        net.minecraft.world.entity.EntityType<?> swType = ForgeRegistries.ENTITY_TYPES.getValue(SHADOW_WALKER);
        if (swType == null || target.getType() != swType) {
            return;
        }
        // —— 分支 1：手持「虚空升级核心」右键暗影行者 → 触发 plot2（v1.6.5：可借核心重复触发）——
        if (isHoldingVoidUpgradeCore(player)) {
            if (tryStart(player, player.serverLevel(), target)) {
                LOGGER.info("[plot2cg] triggered by right-clicking shadow walker with void upgrade core (player={}, npc={})",
                        player.getName().getString(), target.getId());
            }
            return;
        }
        // —— 分支 2：空手 + 主题曲 CG 已播 + 指引未展示 → 首次指引对话（纯文本，不涉及环境搜寻）——
        if (player.getMainHandItem().isEmpty()
                && isForestCgPlayed(player)
                && !ShadowWalkerGuidanceState.get(player.serverLevel().getServer()).isShown()) {
            NarrativePackets.INSTANCE.send(
                    PacketDistributor.PLAYER.with(() -> player),
                    CutsceneLinesForest.guidancePacket());
            ShadowWalkerGuidanceState.get(player.serverLevel().getServer()).markShown();
            LOGGER.info("[plot2cg] shadow walker guidance shown to {}", player.getName().getString());
        }
    }

    /** 玩家主手是否持有 shadowlands:void_upgrade_core（shadowlands 缺失时为 false）。 */
    private static boolean isHoldingVoidUpgradeCore(ServerPlayer player) {
        Item core = ForgeRegistries.ITEMS.getValue(VOID_UPGRADE_CORE);
        return core != null && player.getMainHandItem().is(core);
    }

    /** 主题曲 CG（forestcg）是否已播过（暗影森林初见）。 */
    private static boolean isForestCgPlayed(ServerPlayer player) {
        return ForestCgState.get(player.serverLevel().getServer()).isPlayed();
    }

    // ==================== 开始（由触发器 / 外部脚本调用） ====================

    /**
     * 开始一场 plot2cg 正式演出（写存档标记）。
     *
     * @return true = 已开始；false = 被门控拒绝（未启用 / cataclysm 缺失 / 已播放 / 冲突 / NPC 非法）
     */
    public static boolean tryStart(ServerPlayer player, ServerLevel level, @Nullable Entity npc) {
        if (current != null) {
            return false;
        }
        if (!CutsceneConfig.PLOT2_CG_ENABLED.get()) {
            return false;
        }
        // 软依赖：cataclysm 未安装则整章删减
        if (!ModDeps.isCataclysmLoaded()) {
            return false;
        }
        if (!player.isAlive() || isBusy(player)) {
            return false;
        }
        // v1.6.5：移除「每存档仅一次」门控——plot2 改为「手持虚空升级核心右键暗影行者」可重复触发，
        // 完成即发放该核心（作为回放 / 后续钥匙）。首次获得核心前需先走 shadowlands 祭坛链（指引对话已说明）。
        start(player, level, npc);
        return true;
    }

    private static void start(ServerPlayer player, ServerLevel level, @Nullable Entity npc) {
        try {
            // 冻结被右键的暗影行者 NPC（全程暂停 AI，CG 结束再解冻）
            if (npc instanceof Mob mob) {
                mob.setNoAi(true);
            }
            // 触发瞬间：玩家自动面向暗影行者、NPC 自动面向玩家（布置舞台环节的动作 AI）
            float entryYaw = player.getYRot();
            if (npc != null) {
                QueenBeeCutsceneHandler.faceTowards(player, npc);
                QueenBeeCutsceneHandler.faceTowards(npc, player);
                entryYaw = player.getYRot();
            }

            current = new ActiveCutscene(player, level, npc);
            int cameraId = current.camera.spawn(level, player);
            current.cameraEntityId = cameraId;

            // 演出期间玩家免伤（构造器已保存原状态）
            player.setInvulnerable(true);

            // —— 玩家面朝暗影行者：同位置 6 参传送同步旋转到客户端（本坐标不变）——
            try {
                player.teleportTo(level, player.getX(), player.getY(), player.getZ(),
                        player.getYRot(), 0.0F);
            } catch (Throwable ignored) {
            }

            // —— v1.5.8 触发流程：黑屏先行 ——
            // 触发瞬间立即让客户端进入「剧情加载中」（黑屏 + 锁操作 + 关 UI）；
            // 选址（结构定位很重）、常驻加载、舞台搭建全部推迟到预加载循环里做，
            // 玩家看到的顺序 = 黑屏锁定 → （加载）→ 全部就绪后渐亮开场。
            NarrativePackets.INSTANCE.send(
                    PacketDistributor.PLAYER.with(() -> player),
                    new Plot2CutscenePreloadPacket());
            current.started = false;
            current.preloadTicks = 0;
            LOGGER.info("[plot2cg] preload stage started: player={} (camera={})",
                    player.getName().getString(), cameraId);
        } catch (Throwable t) {
            LOGGER.warn("[plot2cg] failed to start cutscene: {}", t.toString());
            if (npc instanceof Mob mob) {
                mob.setNoAi(false);
            }
            abortCurrent();
        }
    }

    /**
     * v1.6.3 启动分帧选址：金字塔与寒苦监牢两路 {@link Plot2Sites.SiteSearch}（后台网格扫描 +
     * 主线程分帧校验 + 限时兜底）。监狱的兜底远点方向取侧向，避免两处兜底点重叠。
     */
    private static void startSiteSearches(ActiveCutscene cs) {
        Vec3 origin = cs.playerSavedPos;
        Vec3 fwd = new Vec3(-Math.sin(cs.triggerYaw), 0, Math.cos(cs.triggerYaw));
        Vec3 side = new Vec3(-fwd.z, 0, fwd.x);   // 右侧：监狱兜底方向与金字塔错开
        cs.pyramidSearch = Plot2Sites.SiteSearch.start(cs.level, Plot2Sites.CURSED_PYRAMID,
                origin, fwd, Plot2Sites.desertBiome(cs.level));
        cs.prisonSearch = Plot2Sites.SiteSearch.start(cs.level, Plot2Sites.FROSTED_PRISON,
                origin, side, Plot2Sites.snowyBiome(cs.level));
        cs.searchesStarted = true;
        LOGGER.info("[plot2cg] async site searches started (background scan + framed checks)");
    }

    /**
     * v1.6.3 预生成队列：两舞台锚点周围半径 {@value #PREGEN_RADIUS_CHUNKS} 区块（圆形，去重）。
     * 核心地面就位即保证传送瞬间不悬空；其余区块由原版传送后的异步流送渐进加载（不阻塞主线程）。
     */
    private static List<ChunkPos> buildPregenQueue(ActiveCutscene cs) {
        LinkedHashSet<ChunkPos> set = new LinkedHashSet<>();
        List<Vec3> anchors = new ArrayList<>();
        if (cs.pyramidAnchor != null) {
            anchors.add(cs.pyramidAnchor);
        }
        if (cs.prisonAnchor != null) {
            anchors.add(cs.prisonAnchor);
        }
        int r = PREGEN_RADIUS_CHUNKS;
        for (Vec3 a : anchors) {
            ChunkPos center = new ChunkPos(BlockPos.containing(a));
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (dx * dx + dz * dz <= r * r + 1) {
                        set.add(new ChunkPos(center.x + dx, center.z + dz));
                    }
                }
            }
        }
        return new ArrayList<>(set);
    }

    /** 预布置结束后：向客户端发送正式 Start（含舞台锚点 + 舞台实体 id），进入确定性时间轴。 */
    private static void sendStart(ActiveCutscene cs) {
        int cameraId = cs.cameraEntityId;
        NarrativePackets.INSTANCE.send(
                PacketDistributor.PLAYER.with(() -> cs.player),
                new Plot2CutsceneStartPacket(cameraId,
                        CutsceneConfig.PLOT2_MUSIC_SUPPRESS_SECONDS.get(), cs.player.getYRot(),
                        cs.npc != null ? cs.npc.getId() : -1,
                        cs.stage.dragonId, cs.stage.huskId, cs.stage.remnantId,
                        cs.stage.orbId, cs.stage.threadId, cs.stage.lightCrystalId, false,
                        cs.pyramidAnchor.x, cs.pyramidAnchor.y, cs.pyramidAnchor.z,
                        cs.prisonAnchor.x, cs.prisonAnchor.y, cs.prisonAnchor.z));
        LOGGER.info("[plot2cg] cutscene started after preload: player={} (camera={})",
                cs.player.getName().getString(), cameraId);
    }

    // ==================== 服务端状态机 ====================

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || current == null) {
            return;
        }
        ActiveCutscene cs = current;
        MinecraftServer server = cs.level.getServer();
        if (server == null || !server.isRunning()) {
            return;
        }
        cs.tick++;
        double t;
        if (!cs.started) {
            t = cs.tick / 20.0;   // 预布置期占位（t 不参与节点判定，开播后由墙钟接管）
        } else {
            // v1.8.7：墙钟时间轴——首个演出 tick 锚定墙钟，预布置（结构搜索可达数十秒）
            // 不再计入时间轴；节点按真实秒触发，对齐客户端演出时钟。
            if (cs.startWallMs == 0L) {
                cs.startWallMs = System.currentTimeMillis();
            }
            t = (System.currentTimeMillis() - cs.startWallMs) / 1000.0;
        }

        // —— 异常中止检测 ——
        if (!cs.player.isAlive() || cs.player.hasDisconnected() || cs.player.serverLevel() != cs.level) {
            LOGGER.info("[plot2cg] player lost/dead/left — aborting cutscene");
            abortCurrent();
            return;
        }

        // —— 预布置阶段：等待「场景布置就绪」后开播（黑屏 + 剧情加载中）——
        // v1.6.3 分帧状态机：后台网格扫描 → 主线程分帧校验候选 → 分帧地表探测 →
        // 舞台搭建 → 分帧预生成传送核心区块 → 开播。每一步都有进度日志与超时兜底，
        // 任何一步都不允许阻塞主线程超过数百毫秒（v1.6.2 曾在单 tick 内卡死 65 秒+）。
        if (!cs.started) {
            cs.preloadTicks++;
            // 第一步：启动分帧选址（仅一次；黑屏后客户端已在「剧情加载中」）
            if (!cs.searchesStarted) {
                try {
                    startSiteSearches(cs);
                } catch (Throwable ex) {
                    LOGGER.warn("[plot2cg] site search failed to start: {}", ex.toString());
                    abortCurrent();
                    return;
                }
            }
            // 第二步：驱动选址（后台扫描轮询 / 每 tick 限量校验与地表探测）
            if (cs.pyramidSearch != null) {
                cs.pyramidSearch.tick();
            }
            if (cs.prisonSearch != null) {
                cs.prisonSearch.tick();
            }
            // 玩家原地锁定（仅位置；朝向由 faceTowards 单独控制）：预加载黑屏期间玩家留在触发点
            pinPlayer(cs);
            // 布置舞台环节：玩家与暗影行者互相面对（自动转向对话者的动作 AI）
            if (cs.npc != null && cs.npc.isAlive()) {
                QueenBeeCutsceneHandler.faceTowards(cs.player, cs.npc);
                QueenBeeCutsceneHandler.faceTowards(cs.npc, cs.player);
            }

            // 第三步：两路选址完成后 → 记录锚点 + 构建舞台实体 + 生成预生成队列
            if (cs.stage == null && cs.pyramidSearch != null && cs.prisonSearch != null
                    && cs.pyramidSearch.isDone() && cs.prisonSearch.isDone()) {
                try {
                    cs.pyramidAnchor = cs.pyramidSearch.site().anchor();
                    cs.prisonAnchor = cs.prisonSearch.site().anchor();
                    cs.stage = new Plot2Stage(cs.player, cs.level, cs.player.getYRot(),
                            cs.pyramidAnchor, cs.prisonAnchor);
                    cs.stage.build();
                    cs.pregenQueue = buildPregenQueue(cs);
                    cs.pregenStartNanos = System.nanoTime();
                    LOGGER.info("[plot2cg] stage built during preload (ticks={}) — pregen {} chunks; "
                                    + "pyramid={}, prison={}",
                            cs.preloadTicks, cs.pregenQueue.size(), cs.pyramidAnchor, cs.prisonAnchor);
                } catch (Throwable ex) {
                    LOGGER.warn("[plot2cg] stage build failed: {}", ex.toString());
                    abortCurrent();
                    return;
                }
            }

            // 第四步：分帧预生成两舞台核心区块（每 tick 限量；超时放行，其余交给原版异步流送）
            if (cs.stage != null && !cs.pregenDone) {
                int done = 0;
                while (cs.pregenCursor < cs.pregenQueue.size() && done < PREGEN_CHUNKS_PER_TICK) {
                    ChunkPos c = cs.pregenQueue.get(cs.pregenCursor++);
                    done++;
                    try {
                        cs.level.getChunk(c.x, c.z, ChunkStatus.FULL, true);
                    } catch (Throwable ignored) {
                    }
                }
                boolean pregenTimeout = System.nanoTime() - cs.pregenStartNanos
                        > TimeUnit.SECONDS.toNanos(PREGEN_TIMEOUT_SECONDS);
                if (cs.pregenCursor >= cs.pregenQueue.size() || pregenTimeout) {
                    cs.pregenDone = true;
                    LOGGER.info("[plot2cg] pregen finished: {}/{} chunks ({}s){}",
                            cs.pregenCursor, cs.pregenQueue.size(),
                            (System.nanoTime() - cs.pregenStartNanos) / 1_000_000_000L,
                            pregenTimeout ? " [timeout — releasing early]" : "");
                }
            }

            // 心跳日志：每 100 ticks 打一次预布置进度（出问题时日志可直接定位卡点）
            if (cs.preloadTicks % 100 == 0) {
                LOGGER.info("[plot2cg] preload heartbeat: ticks={}, searchesStarted={} "
                                + "pyramidDone={} prisonDone={} stageBuilt={} pregen={}/{}",
                        cs.preloadTicks, cs.searchesStarted,
                        cs.pyramidSearch != null && cs.pyramidSearch.isDone(),
                        cs.prisonSearch != null && cs.prisonSearch.isDone(),
                        cs.stage != null, cs.pregenCursor, cs.pregenQueue.size());
            }

            boolean ready = cs.stage != null && cs.stage.isReady() && cs.pregenDone
                    && cs.preloadTicks >= PRELOAD_MIN_TICKS;
            boolean timeout = cs.preloadTicks >= PRELOAD_MAX_TICKS;
            if (ready || timeout) {
                if (timeout && !ready) {
                    if (cs.stage == null) {
                        // 保险：极端情况下选址始终未完成 → 干净中止（可重新触发），绝不发残缺 Start
                        LOGGER.warn("[plot2cg] preload timeout with no stage — aborting cutscene cleanly");
                        abortCurrent();
                        return;
                    }
                    LOGGER.warn("[plot2cg] preload exceeded max wait — starting anyway (some stage elements may be missing)");
                }
                cs.tick = 0;            // 重置时间轴，使 t=0 对齐正式开始
                cs.startWallMs = 0L;    // v1.8.7：开播瞬间重新锚定墙钟（预布置期锚点作废）
                cs.started = true;
                sendStart(cs);
                LOGGER.info("[plot2cg] preload complete (ticks={}, ready={})", cs.preloadTicks, ready);
            }
            return;
        }

        // —— v1.6.0：玩家已真实传送到舞台，地形/物理走原版正常流送，不再服务端钉位
        // （v1.5.8/1.5.9 的 pinPlayer 会把玩家拉回触发点，与真实传送冲突，故移除）——
        if (cs.player.fallDistance > 0.0F) {
            cs.player.fallDistance = 0.0F;
        }

        // —— 自动面向对话者：演出开场至尸壳击杀演示前，玩家持续面对暗影行者 ——
        if (t < Plot2Timeline.TELEPORT_AT) {
            if (cs.npc != null && cs.npc.isAlive()) {
                QueenBeeCutsceneHandler.faceTowards(cs.player, cs.npc);
                QueenBeeCutsceneHandler.faceTowards(cs.npc, cs.player);
            }
        } else if (!cs.huskFacingSet) {
            cs.huskFacingSet = true;   // 击杀演示由舞台镜头拍摄，玩家本体保持面向 NPC
        }

        // —— v1.6.0 玩家真实传送（替代远端区块投递）：地形/实体/相机走原版正常流送 ——
        // [1] 对话段（t < N1_END）：玩家留在触发点面对暗影行者，相机拍对话，玩家本体可见。
        // 对话结束后（黑幕转场）把玩家 6 参传送到金字塔舞台旁，相机锚点一并跟随；
        // 玩家身边的区块随传送正常加载，地形/实体自然渲染。中段（N19_END）再传送到寒苦监牢。
        // 收尾（RESTORE）传回真实触发点（含 Y 高度、朝向，保存于 playerSavedPos）。
        if (!cs.transferredToPyramid && t >= Plot2Timeline.N1_END) {
            cs.transferredToPyramid = true;
            if (cs.pyramidAnchor != null) {
                transferPlayer(cs, cs.pyramidAnchor);
                LOGGER.info("[plot2cg] player teleported to pyramid stage {}", cs.pyramidAnchor);
            }
        }
        if (!cs.transferredToPrison && t >= Plot2Timeline.N19_END) {
            cs.transferredToPrison = true;
            if (cs.prisonAnchor != null) {
                transferPlayer(cs, cs.prisonAnchor);
                LOGGER.info("[plot2cg] player teleported to frosted prison stage {}", cs.prisonAnchor);
            }
        }

        // —— 舞台编舞（巨龙盘旋 / 降落 / 遗魂显形 / 尸壳击杀 / 宝珠发掘 …）——
        try {
            cs.stage.choreograph(t);
        } catch (Throwable th) {
            LOGGER.warn("[plot2cg] choreography tick failed: {}", th.toString());
        }
        // 2.2.7：手动同步投递器逐 tick 推进（实体位置 / 朝向 / 元数据 20Hz 推送）
        for (CinematicRelay relay : cs.stageRelays) {
            relay.tick();
        }
        // —— 2.3.1：舞台实体周期重发 spawn 包（plot1 演示村民同款）——
        // 根因：玩家传送前实体已生成，spawn 包随手动同步下发时客户端所在区块尚未
        // 编译渲染——原版 LevelRenderer 对「区块编译前注入」的实体一律跳过渲染，
        // 且区块后来编译也不会补渲染（实测巨龙只见粒子不见本体）。传送后每 1.5s
        // 重发一次 spawn 包，区块编译完成后必落在下一次重发窗口内，实体即走
        // 100% 原版渲染路径出现。
        if (!cs.stageRelays.isEmpty() && cs.stage != null) {
            if (cs.stageResyncAt < 0) {
                cs.stageResyncAt = t + 3.0;   // 传送后给客户端 ~3s 区块加载与编译
            } else if (t >= cs.stageResyncAt) {
                for (CinematicRelay relay : cs.stageRelays) {
                    cs.stage.forEachStageEntity(relay::resync);
                }
                cs.stageResyncAt = t + 1.5;
            }
        }

        // —— 收尾（写存档标记 + 回收相机 + 归还区块视野 / 解冻 NPC）——
        if (t >= Plot2Timeline.RESTORE) {
            finishCutscene(cs, true);
            return;
        }
        // —— 安全超时（客户端异常未走完时间轴时强制收尾）——
        if (t > Plot2Timeline.TOTAL + 10.0) {
            LOGGER.warn("[plot2cg] timeline stalled — force finishing");
            finishCutscene(cs, true);
        }
    }

    // ==================== 收尾 / 中止 ====================

    /**
     * 收尾：回收相机盔甲架 + 舞台实体 + 投递器（区块视野归还客户端），解冻 NPC，
     * 还原玩家位姿与免伤状态；（成功时）写每存档标记。
     *
     * @param grantReward true = 正常完成或跳过（写标记）；false = 异常中止（不写标记）
     */
    private static void finishCutscene(ActiveCutscene cs, boolean grantReward) {
        if (cs.finished) {
            return;
        }
        cs.finished = true;
        try {
            cs.stage.restore();
            // 2.2.7：手动同步投递器统一收口（移除同步实体 + 释放强制加载区块）
            for (CinematicRelay relay : cs.stageRelays) {
                try {
                    relay.restore();
                } catch (Throwable ignored) {
                }
            }
            cs.stageRelays.clear();
            CutsceneChunkGuard.release(cs.level, cs.guardedChunks);
        } catch (Throwable ignored) {
        }
        // v1.6.0：无远端投递器需归还（玩家真实传送，地形随原版流送自然回收）。
        // 解冻暗影行者前：让 NPC 仍面对玩家（对话者朝向一致）
        if (cs.npc instanceof Mob mob && cs.npc.isAlive()) {
            mob.setYRot(cs.npcYaw);
            mob.setYHeadRot(cs.npcYaw);
            mob.setNoAi(false);     // 解冻暗影行者
        }
        // 还原玩家位姿与免伤：传回触发点，并以「面朝暗影行者」的朝向落地
        // v1.5.9：先清零动量与摔落距离；6 参 teleportTo 会向客户端下发位置同步包，
        // 硬性把客户端拉回真实出发点（含 Y 高度）——收尾兜底。
        try {
            cs.player.setDeltaMovement(Vec3.ZERO);
            cs.player.fallDistance = 0.0F;
            cs.player.setInvulnerable(cs.playerInvulnSaved);
            cs.player.teleportTo(cs.level, cs.playerSavedPos.x, cs.playerSavedPos.y,
                    cs.playerSavedPos.z, cs.triggerYaw, cs.playerSavedPitch);
        } catch (Throwable ignored) {
        }
        cs.camera.discard();
        if (grantReward) {
            Plot2CgState.get(cs.level.getServer()).markPlayed();
            grantVoidUpgradeCore(cs.player);
            LOGGER.info("[plot2cg] cutscene completed by {} (returned to trigger point, facing shadow walker)",
                    cs.player.getName().getString());
        } else {
            LOGGER.info("[plot2cg] cutscene aborted; flag not written");
        }
        // 2.8.27：清理 BOSS 对话双向面向状态 + 通知客户端退出对话朝向模式
        BossDialogueFacing.end(cs.player);
        current = null;
    }

    /** plot2 完成奖励：发放 1x shadowlands:void_upgrade_core（作为回放 / 后续钥匙）。shadowlands 缺失则跳过。 */
    private static void grantVoidUpgradeCore(ServerPlayer player) {
        Item core = ForgeRegistries.ITEMS.getValue(VOID_UPGRADE_CORE);
        if (core == null) {
            LOGGER.warn("[plot2cg] void_upgrade_core not in registry (shadowlands missing?) — skip reward");
            return;
        }
        ItemStack stack = new ItemStack(core);
        if (!player.getInventory().add(stack)) {
            player.drop(stack, false); // 背包满：掉在脚下而非吞掉
        }
        player.sendSystemMessage(
                Component.translatable("etbw2_narrative.plot2.void_core_reward", stack.getHoverName()));
    }

    /** 异常中止（玩家死亡/掉线）：通知客户端立即还原。 */
    private static void abortCurrent() {
        ActiveCutscene cs = current;
        if (cs == null) {
            return;
        }
        finishCutscene(cs, false);
        if (cs.player.connection != null) {
            NarrativePackets.INSTANCE.send(
                    PacketDistributor.PLAYER.with(() -> cs.player),
                    new Plot2CutsceneAbortPacket());
        }
    }

    // ==================== 跳过（C→S） ====================

    /**
     * 客户端长按空格 5 秒触发；渐黑开始后（{@code SKIP_LOCK}）跳过失效。
     *
     * @return true = 请求已被本处理器消费（无论是否接受跳过）
     */
    public static boolean handleSkipRequest(ServerPlayer player) {
        ActiveCutscene cs = current;
        if (cs == null || cs.player != player) {
            return false;
        }
        if (cs.finished) {
            return true;
        }
        // v1.8.7：墙钟判定（handleSkipRequest 无 t 变量，直接按锚点换算真实秒）
        if (cs.startWallMs != 0L
                && (System.currentTimeMillis() - cs.startWallMs) / 1000.0 >= Plot2Timeline.SKIP_LOCK) {
            return true; // 渐黑段内跳过失效
        }
        LOGGER.info("[plot2cg] skip requested by {}", player.getName().getString());
        finishCutscene(cs, true);
        return true;
    }

    // ==================== 工具 ====================

    /**
     * 演出期间把玩家钉在触发点（仅位置；朝向由 {@code faceTowards} 单独控制），
     * 防止远端区块卸载（镜头切往舞台时玩家周边区块被挤出缓存）导致客户端判定玩家坠落虚空（-10000 层死亡）。
     * v1.5.9：分级纠正——小偏差服务端静默拉回，大偏差（客户端冻结失效坠落）硬传送同步客户端；
     * 详见 {@link CutscenePlayerPin}。
     */
    private static void pinPlayer(ActiveCutscene cs) {
        CutscenePlayerPin.pin(cs.player, cs.playerSavedPos);
    }

    /**
     * v1.6.0 玩家真实传送到舞台锚点（替代远端区块投递）。
     * 6 参 {@code teleportTo} 向客户端下发位置同步包，玩家身边地形随原版正常流送加载，
     * 地形/实体/相机全部自然渲染；相机锚点实体一并跟随传送（始终留在玩家跟踪范围内，
     * 保证 {@code setCameraEntity} 不失效）。玩家此时在画面外（客户端按分镜隐藏本体）。
     */
    private static void transferPlayer(ActiveCutscene cs, Vec3 anchor) {
        try {
            cs.player.setDeltaMovement(Vec3.ZERO);
            cs.player.fallDistance = 0.0F;
            double x = anchor.x, y = anchor.y + 1.0, z = anchor.z;
            cs.player.teleportTo(cs.level, x, y, z, cs.player.getYRot(), 0.0F);
            cs.camera.teleportTo(cs.level, x, y, z);
        } catch (Throwable ignored) {
        }
        // 2.2.7 实测修复：传送到位的同一 tick 把 NPC + 全部舞台实体（巨龙 / 尸壳 /
        // 遗魂 / 宝珠 / 丝线 / 光晶）注册进投递器手动同步——原版跟踪对预生成实体
        // 不可靠，与 plot1 演示村民同款双保险。passthrough：只同步实体，不搬区块缓存。
        try {
            CinematicRelay relay = new CinematicRelay(cs.player, cs.level,
                    BlockPos.containing(anchor), 2);
            relay.begin();
            relay.beginPassthrough();
            if (cs.npc != null && cs.npc.isAlive()) {
                relay.track(cs.npc);
            }
            if (cs.stage != null) {
                cs.stage.forEachStageEntity(relay::track);
            }
            cs.stageRelays.add(relay);
            LOGGER.info("[plot2cg] stage entities registered for manual sync at {}", anchor);
        } catch (Throwable t) {
            LOGGER.warn("[plot2cg] stage entity sync registration failed: {}", t.toString());
        }
    }

    /** 该玩家是否处于任意过场演出 / 运镜测试中（防冲突）。 */
    private static boolean isBusy(ServerPlayer player) {
        return QueenBeeCutsceneHandler.isRunningFor(player)
                || ForestCutsceneHandler.isRunningFor(player)
                || DoomStarCutsceneHandler.isRunningFor(player)
                || Plot3CutsceneHandler.isRunningFor(player)
                || sfmod.etbw2.narrative.server.PrologueCutsceneHandler.isRunningFor(player)
                || UnifiedCgHandler.isRunningFor(player)|| CutsceneTestManager.isActive(player);
    }

    /** 仅供调试：当前是否有进行中的演出。 */
    public static boolean isRunning() {
        return current != null;
    }

    /** 该玩家是否是当前演出的主角（指令防冲突用）。 */
    public static boolean isRunningFor(ServerPlayer player) {
        return current != null && current.player == player && !current.finished;
    }
}
