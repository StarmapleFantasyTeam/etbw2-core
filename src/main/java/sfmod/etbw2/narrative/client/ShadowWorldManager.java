package sfmod.etbw2.narrative.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.netty.buffer.Unpooled;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import sfmod.etbw2.narrative.mixin.ClientLevelAccessor;
import sfmod.etbw2.narrative.network.ShadowWorldPackets.ShadowWorldBeginPacket;
import sfmod.etbw2.narrative.client.ic.IcDimensionView;
import sfmod.etbw2.narrative.client.ic.IcLaneRenderer;

/**
 * 2.6.7：「不传送玩家 · <b>原地区块覆盖</b>」影子世界客户端（替代 2.6.6 及之前的
 * 「影子 ClientLevel + {@code LevelRenderer.setLevel}」方案）。
 *
 * <p><b>为什么换实现</b>（2.6.5/2.6.6 实机日志铁证）：手工 ClientLevel + setLevel 与
 * Embeddium/Oculus 环境架构级冲突——①{@code setLevel} 每次销毁重建 GL buffer arena，
 * 与在途网格上传竞争（20:11 崩溃 "Handle is not valid"）；②手工注入的影子世界
 * Embeddium 根本不认，{@code setSectionDirtyWithNeighbors} 只走原版队列，
 * mesh compile 全程 0/49（紫雾画面）；③影子世界持有整套区块 + arena 重建叠加
 * 显存峰值（GL_OUT_OF_MEMORY ×20）。</p>
 *
 * <p><b>新原理</b>：玩家实体、{@code MC.level}（所在维度）、渲染器全程不动。
 * 服务端把目标区域区块（chunk+光照完整序列化）送达后，客户端把它们
 * <b>直接注入玩家当前世界的 ClientChunkCache</b>——完整复刻原版
 * {@code handleLevelChunkWithLight} 三步（replaceWithPacketData + onChunkLoaded +
 * 全节 setSectionDirtyWithNeighbors）。因为注入的就是渲染器正在工作的那个世界，
 * Embeddium 的 RenderSectionManager 走它最熟悉的正常区块更新路径：
 * 网格必然编译、无 setLevel、无 arena 重建，三个根因同时消失。</p>
 *
 * <p><b>时序</b>：Begin 只记录参数并按需扩容客户端区块视窗（覆盖区域可能在
 * 玩家视窗之外，{@link ClientChunkCacheAccessor} 保证只扩不缩）；预注入期区块
 * 数据进缓冲（不碰画面）；ENGAGE 揭幕后按离中心距离从近到远逐 tick 注入
 * （12 块/tick，中心一带几帧内就绪，随后镜头瞬切接管，无渐进弹出）。
 * 会话结束服务端下发 {@code restore=true} 的真实维度区块：覆盖前本地原有的
 * 区块回注真实数据、原本没有的丢弃清场，现场零残留。</p>
 *
 * <p><b>实体隔离</b>（2.6.7 用户定案）：演示实体（BOSS/村民客户端副本）注入
 * {@code MC.level}（id 映射为负数，与服务端 id 空间隔离）；真实玩家模型与
 * 覆盖区域内的真实生物在揭幕期间由 {@link ShadowSceneIsolation} 按事件取消渲染，
 * 两套场景完全分离；会话结束自动恢复。覆盖只改客户端缓存——服务端方块、
 * 碰撞、刷怪、窒息判定一律不受影响。</p>
 */
@Mod.EventBusSubscriber(modid = "etbw2_narrative", bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class ShadowWorldManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("etbw2_narrative");
    private static final Minecraft MC = Minecraft.getInstance();

    /** 揭幕后每 tick 注入区块数（169 块 ≈ 14 tick ≈ 0.7s 全部就绪，中心一带先出）。 */
    private static final int INJECT_PER_TICK = 12;
    /** 揭幕切换门控所需最小区块数（半径 5~6 会话 ≈ 81~169 块）。 */
    private static final int MIN_ENGAGE_CHUNKS = 32;

    private static boolean active;
    private static boolean engaged;
    private static Vec3 center;
    private static int durationSec;
    private static long startMs;
    private static long engageMs;
    private static int shadowRadius;
    /** pre20：相机模式（0=命令环绕，1=剧情俯瞰，2=巨魔仰拍，3=村庄透传）与触发朝向 yaw。 */
    private static int camMode;
    private static float camYaw;
    /** 2.3.2：影子场景渲染锚点平移量（区块单位），用于演示实体坐标同步平移。 */
    private static int renderOffsetX;
    private static int renderOffsetZ;
    /** 诊断日志节流。 */
    private static long lastGateLogMs;

    // ===== 2.3.1：视锥剔除 =====
    /** 当前会话的视锥（由预算运镜机位构造，ENGAGE 时生成，运镜转动时按需重建）。 */
    private static ShadowFrustumCull.FrustumSpec activeFrustum;
    /** 视锥上次重建的时刻（秒）；运镜缓慢转动，按间隔重建以覆盖新进入画幅的区块。 */
    private static long frustumRebuildMs = -1L;

    /** 2.8.9：本会话是否走 IC 独立视图离屏路径（实验开关开启且环境允许）。 */
    private static boolean icMode;
    /** 2.8.9：IC 目标维度场景中心（供运镜/离屏视图共享）。 */
    private static Vec3 icCenter;

    /** 预注入期缓冲（ENGAGE 前只收数据不碰画面）：chunkPos key → 原始包字节。 */
    private static final Map<Long, byte[]> bufferedChunks = new HashMap<>();
    /** 覆盖前本地原本就有该区块？（restore 阶段决定回注 or 丢弃。） */
    private static final Map<Long, Boolean> restoreHadOriginal = new HashMap<>();
    /**
     * 2.3.6：预注入期（画面仍是主世界时）记录每个区块的<b>真实地表最高高度</b>。
     * 黏土山群系比场景中心高数十格，若视锥判定一律按 center.y 代表区块高度，
     * 高处主世界地形会被误算成画幅外而漏替；按实际高度判定即可精确覆盖。
     */
    private static final Map<Long, Double> chunkSurfaceY = new HashMap<>();
    /** 揭幕后按距离排序的注入队列（key）。 */
    private static List<Long> injectQueue;
    /** 2.3.3：运镜全程视锥并集样本（ENGAGE 队列与迟到区块共用，保证判定一致）。 */
    private static ShadowFrustumCull.FrustumSpec[] storyboardSamples;
    /** 已注入覆盖的区块（诊断）。 */
    private static int injectedCount;
    /** 视窗是否被本次会话扩容过。 */
    private static boolean radiusExpanded;
    private static int baseRadius;
    /** 扩容所属的世界（防跨会话/跨世界误缩回）。 */
    private static ClientLevel expandedLevel;

    /** 演示实体 id 集合（BOSS 副本负数 id / 村民 ghost id），渲染隔离时放行。 */
    private static final Set<Integer> demoEntityIds = new HashSet<>();

    /** 影子会话进行中（CameraMixin / 覆盖层据此接管）。 */
    public static boolean isActive() {
        return active;
    }

    /** 揭幕（ENGAGE 后）：相机接管 / 实体隔离 / 外部让位判断一律以此为准。 */
    public static boolean isEngaged() {
        return active && engaged;
    }

    /**
     * 影子运镜是否<b>真正接管</b>了相机——外部（onCameraAngles / CutsceneClient 机位）
     * 应据此决定是否让位，而不是用 {@link #isActive()}。
     *
     * <p>2.7.4 手机端修复：预注入期（active=true, engaged=false）{@link #cameraPose()}
     * 返回 null、影子根本不碰相机，此时若外部也让位，相机就无人驱动、停在锚点盔甲架
     * （玩家眼位）→ 画面进玩家头、运镜不动。camMode=3 村庄段同理（透传给剧情相机）。
     * 只有 engaged 且 camMode 确为影子运镜时，外部才让位。</p>
     */
    public static boolean controlsCamera() {
        return active && engaged && center != null && camMode != 3;
    }

    /** 场景中心（覆盖区域坐标），供实体隔离距离判定；未揭幕返回 null。 */
    public static Vec3 sceneCenter() {
        return engaged ? center : null;
    }

    /** 场景半径（格）。 */
    public static int sceneRadiusBlocks() {
        return Math.max(1, shadowRadius) * 16;
    }

    /** 该 id 是否为本系统下发的演示实体（隔离渲染时放行）。 */
    public static boolean isDemoEntity(int entityId) {
        return demoEntityIds.contains(entityId);
    }

    /** 供其他模块登记演示实体（如村庄村民 ghost）以豁免隔离渲染。 */
    public static void registerDemoEntity(int entityId) {
        if (entityId != 0) {
            demoEntityIds.add(entityId);
        }
    }

    /** 供其他模块注销演示实体。 */
    public static void unregisterDemoEntity(int entityId) {
        demoEntityIds.remove(entityId);
    }

    /** 服务端 Begin 包到达（主线程）。 */
    public static void begin(ShadowWorldBeginPacket msg) {
        end();
        try {
            if (MC.level == null || MC.player == null) {
                LOGGER.warn("[shadoww] begin ignored — not in world");
                return;
            }
            center = new Vec3(msg.cx, msg.cy, msg.cz);
            shadowRadius = Math.max(3, msg.radiusChunks);
            durationSec = Math.max(5, msg.durationSec);
            camMode = msg.camMode;
            camYaw = msg.camYaw;
            renderOffsetX = msg.offsetX;
            renderOffsetZ = msg.offsetZ;
            active = true;
            engaged = false;
            storyboardFov = 1.0F;
            engageMs = 0L;
            startMs = System.currentTimeMillis();
            injectedCount = 0;
            activeFrustum = null; // 2.3.1：视锥按会话重建，避免跨会话残留。
            storyboardSamples = null;
            frustumRebuildMs = -1L;
            bufferedChunks.clear();
            chunkSurfaceY.clear();
            injectQueue = null;
            ensureViewRange(msg.cx, msg.cz, shadowRadius);
            // 2.7.0：会话开始即预热光影管线 + 圈定 section 预烘焙 + 重置性能闸门。
            // 全部后台静默（无加载屏），预算走 AdaptivePerf，绝不占剧情时间。
            AdaptivePerf.reset();
            ShaderWorldSpoof.prewarmPipelines();
            SectionPrewarm.arm(msg.cx, msg.cy, msg.cz);
            // 目标维度 → 光影 spoof（影林地狱天幕）；村庄段（camMode 3, overworld）保持主世界光影。
            try {
                String dim = msg.dimId == null ? "" : msg.dimId.toLowerCase();
                if (dim.contains("nether") || dim.contains("shadow") || dim.contains("the_nether")) {
                    ShaderWorldSpoof.setReporting(ShaderWorldSpoof.World.NETHER);
                } else if (dim.contains("end")) {
                    ShaderWorldSpoof.setReporting(ShaderWorldSpoof.World.END);
                } else {
                    ShaderWorldSpoof.setReporting(ShaderWorldSpoof.World.OVERWORLD);
                }
            } catch (Throwable ignored) {
            }
            // 2.8.8/2.8.9：跨维度实验开关判定 → 本会话采用路径。
            // 2.8.9 起 IC 为真实渲染切换：开启实验且非 FABULOUS → 创建独立视图走离屏渲染；
            // 否则维持 2.6.7+ 注入式（默认）。IC 视图创建失败 / 连续渲染失败会自动回退注入式。
            CrossDimExperiment.onCrossDimSessionBegin(msg.dimId);
            icMode = false;
            icCenter = center;
            IcLaneRenderer.INSTANCE.end();
            if (CrossDimExperiment.useIcStyle()) {
                IcDimensionView icView = IcDimensionView.create(MC, msg.dimId, msg.dimTypeId, center);
                if (icView != null && !icView.isMain()) {
                    icMode = true;
                    IcLaneRenderer.INSTANCE.setFallbackHook(ShadowWorldManager::icFallbackToInjection);
                    IcLaneRenderer.INSTANCE.begin(icView, center);
                    LOGGER.info("[shadoww] begin dim={} → IC 独立视图离屏渲染（实验路径）", msg.dimId);
                } else {
                    LOGGER.warn("[shadoww] IC 视图创建失败 → 本会话回退注入式 dim={}", msg.dimId);
                }
            }
            // 2.3.7：记录客户端真实视窗半径，便于区分「视锥剔除」与「客户端视距 > 服务端覆盖」。
            Integer dbgRadius = null;
            try {
                dbgRadius = currentChunkRadius(MC.level != null ? MC.level.getChunkSource() : null);
            } catch (Throwable ignored) {
            }
            LOGGER.info("[shadoww] begin dim={} center=({},{},{}) radius={} duration={}s camMode={} clientViewRadius={} path={}",
                    msg.dimId, msg.cx, msg.cy, msg.cz, shadowRadius, durationSec, camMode, dbgRadius,
                    icMode ? "IC离屏(实验)" : "in-place overlay(注入式)");
        } catch (Throwable t) {
            LOGGER.error("[shadoww] begin failed", t);
            end();
        }
    }

    /**
     * 2.6.7：按需扩容客户端区块视窗（只扩不缩）。覆盖区域可能在玩家视窗之外——
     * 原版 {@code replaceWithPacketData} 对视窗外区块报 "not in the view range" 静默丢弃。
     * 扩容走原版 {@code updateViewRadius}（重建 storage，只丢新半径之外的块——
     * 新半径更大，已加载区块零损失）；缩回发生在覆盖恢复完成之后。
     * 当前半径读自 {@code ClientChunkCache$Storage.chunkRadius}（包私有内部类，
     * 经 ObfuscationReflectionHelper 反射，SRG 名开发/生产双环境有效）。
     */
    private static void ensureViewRange(double cx, double cz, int radius) {
        try {
            if (radiusExpanded || MC.level == null || MC.player == null) {
                return;
            }
            int pcx = MC.player.chunkPosition().x;
            int pcz = MC.player.chunkPosition().z;
            int ccx = ((int) cx) >> 4;
            int ccz = ((int) cz) >> 4;
            int need = Math.max(Math.abs(ccx - pcx), Math.abs(ccz - pcz)) + radius + 2;
            ClientChunkCache src = MC.level.getChunkSource();
            Integer cur = currentChunkRadius(src);
            if (cur == null) {
                LOGGER.warn("[shadoww] view radius read failed — skip expand (chunks outside window will be dropped)");
                return;
            }
            // 2.3.2：仅当缺口显著时才扩容。小幅扩容（13→14/15）会重建 ClientChunkCache
            // storage 并扰动 Embeddium 的区块追踪，而平移后的视锥内区块基本都在原视距内；
            // 留 2 块容差可彻底避免绝大多数会话触发扩容。
            if (need > cur + 2) {
                src.updateViewRadius(need);
                radiusExpanded = true;
                baseRadius = cur;
                expandedLevel = MC.level;
                LOGGER.info("[shadoww] client chunk view radius expanded {} -> {} (overlay region outside view window)", cur, need);
            }
        } catch (Throwable t) {
            LOGGER.warn("[shadoww] view range expand skipped: {}", t.toString());
        }
    }

    /** 反射读 {@code ClientChunkCache$Storage.chunkRadius}（f_104410_ / f_104467_）。 */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Integer currentChunkRadius(ClientChunkCache src) {
        try {
            Object storage = net.minecraftforge.fml.util.ObfuscationReflectionHelper
                    .getPrivateValue(ClientChunkCache.class, src, "f_104410_");
            if (storage == null) {
                return null;
            }
            return (Integer) net.minecraftforge.fml.util.ObfuscationReflectionHelper
                    .getPrivateValue((Class) storage.getClass(), storage, "f_104467_");
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 2.8.9：IC 离屏路径连续失败 → 自动回退注入式。停掉 IC lane，
     * 保留已缓冲的服务端区块字节继续走注入式（bufferedChunks / injectQueue 不受影响）。
     */
    private static void icFallbackToInjection() {
        if (!icMode) {
            return;
        }
        icMode = false;
        IcLaneRenderer.INSTANCE.end();
        LOGGER.warn("[shadoww] IC 离屏路径失败 → 已回退注入式（本会话剩余部分由注入式渲染）");
        // 注入式需要视窗扩容：IC 模式此前未扩容，此刻补做（目标区块已在 bufferedChunks 中）。
        if (center != null) {
            ensureViewRange(center.x, center.z, shadowRadius);
        }
    }

    /** 会话结束（服务端 End 包 / 时长兜底）：停止覆盖，演示实体回收；现场恢复由服务端 restore 区块流完成。 */
    public static void end() {
        if (!active && bufferedChunks.isEmpty()) {
            return;
        }
        active = false;
        engaged = false;
        storyboardFov = 1.0F;
        bufferedChunks.clear();
        chunkSurfaceY.clear();
        injectQueue = null;
        activeFrustum = null; // 2.3.1：视锥随会话结束清空。
        storyboardSamples = null;
        // 2.8.9：IC 离屏路径收束——释放独立视图 + 离屏缓冲，清零 IC 标志。
        if (icMode || IcLaneRenderer.INSTANCE.isActive()) {
            IcLaneRenderer.INSTANCE.end();
        }
        icMode = false;
        icCenter = null;
        // 2.7.0：收束——光影复位主世界 + 停预烘焙（跳过/强退也走这里，零残留）。
        ShaderWorldSpoof.reset();
        SectionPrewarm.reset();
        // 演示实体回收（BOSS 副本）。村民 ghost 由 CutsceneClient 自管理。
        removeInjectedGhosts();
        LOGGER.info("[shadoww] ended (injected = {}, prewarmed = {})",
                injectedCount, SectionPrewarm.bakedCount());
        maybeShrinkViewRadius();
    }

    /** 客户端登出：世界即将销毁，restore 跟踪全部作废（新世界重新开窗）。 */
    public static void onClientLogout() {
        end();
        restoreHadOriginal.clear();
        radiusExpanded = false;
        baseRadius = 0;
        expandedLevel = null;
        demoEntityIds.clear();
    }

    /** 恢复跟踪清空后缩回视窗（仅限扩容时的同一个世界，防止误伤新世界视窗）。 */
    private static void maybeShrinkViewRadius() {
        if (radiusExpanded && restoreHadOriginal.isEmpty()
                && MC.level != null && MC.level == expandedLevel) {
            try {
                MC.level.getChunkSource().updateViewRadius(baseRadius);
                LOGGER.info("[shadoww] client chunk view radius restored -> {}", baseRadius);
            } catch (Throwable ignored) {
            }
            radiusExpanded = false;
            expandedLevel = null;
        }
    }

    // ==================== 区块通道 ====================

    /**
     * 影子区块通道（主线程）。
     *
     * @param restore false=场景覆盖区块（预注入缓冲 / 揭幕后直注）；
     *                true=会话结束后的现场恢复区块（数据来自玩家真实维度，回注 or 丢弃）。
     */
    public static void onShadowChunk(int x, int z, byte[] raw, boolean restore) {
        try {
            if (icMode) {
                // IC 离屏路径：区块字节直接喂给独立视图的 ClientChunkCache；
                // 主世界从未被覆盖，restore 包无需处理， ENGAGE 也不改数据流。
                if (!restore) {
                    IcLaneRenderer.INSTANCE.feedChunk(x, z, raw);
                }
                return;
            }
            if (restore) {
                handleRestoreChunk(x, z, raw);
                return;
            }
            if (!active) {
                return;
            }
            Long key = ChunkPos.asLong(x, z);
            if (!engaged) {
                // 预注入期：只缓冲，绝不碰当前世界的画面（画面属于演出前状态）。
                // 2.3.1：在【注入前】记录该区块「原本是否存在」——此时画面仍是主世界，
                // 读到的就是原始状态。视锥剔除后画幅外的区块不会注入，但 restore 阶段
                // 仍会收到它们的真实区块，靠这条记录决定「回注 or 丢弃」，避免误删真实地形（虚空）。
                restoreHadOriginal.putIfAbsent(key,
                        Boolean.TRUE.equals(getHadOriginalNow(x, z)));
                // 2.3.6：此刻画面仍是主世界，采样该区块真实最高地表高度供视锥精确判定。
                chunkSurfaceY.putIfAbsent(key, sampleMaxSurfaceY(x, z));
                bufferedChunks.put(key, raw);
            } else {
                // 2.3.7：迟到区块（ENGAGE 后到货）无条件注入——与 ENGAGE 队列一致。
                // 实测 2.3.6 视锥只放行 393/729，主世界黏土山/水面整块残留；
                // 注入仅替换客户端已加载 chunk 的内存数据，不增加渲染范围（Embeddium
                // 仍只编译画幅内 mesh），故全量替换既彻底又不增渲染负载。
                injectChunk(x, z, raw, true);
            }
        } catch (Throwable t) {
            LOGGER.error("[shadoww] chunk {},{} import failed", x, z, t);
        }
    }

    private static void handleRestoreChunk(int x, int z, byte[] raw) {
        Boolean had = restoreHadOriginal.remove(ChunkPos.asLong(x, z));
        if (had != null && had) {
            injectChunk(x, z, raw, false);
        } else {
            // 原本没有的区块：丢弃清场（覆盖期残留），不再持有数据。
            dropChunk(x, z);
        }
        maybeShrinkViewRadius();
    }

    /**
     * 把区块注入<b>玩家当前世界</b>：完整复刻原版 handleLevelChunkWithLight 三步。
     * 因为注入的就是 Embeddium 正在渲染的世界，网格必然进入编译队列——
     * 2.6.6 之前 "mesh compile 恒 0" 的根因（影子世界不被 Embeddium 认领）不存在了。
     */
    private static void injectChunk(int x, int z, byte[] raw, boolean recordOriginal) {
        ClientLevel lvl = MC.level;
        if (lvl == null) {
            return;
        }
        net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket pkt =
                new net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket(
                        new FriendlyByteBuf(Unpooled.wrappedBuffer(raw)));
        net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData cd = pkt.getChunkData();
        LevelChunk chunk = lvl.getChunkSource().replaceWithPacketData(x, z,
                cd.getReadBuffer(), cd.getHeightmaps(), cd.getBlockEntitiesTagsConsumer(x, z));
        if (chunk == null) {
            LOGGER.warn("[shadoww] chunk {},{} outside client view range — dropped", x, z);
            return;
        }
        if (recordOriginal) {
            // 2.3.1：原始状态已在【收到区块时/注入前】记录（见 onShadowChunk）。
            // 此处若再 put 会读到已被覆盖的当前状态、污染记录 → 只补缺失项，绝不覆盖。
            restoreHadOriginal.putIfAbsent(ChunkPos.asLong(x, z),
                    Boolean.TRUE.equals(getHadOriginalNow(x, z)));
        }
        applyLightData(lvl, x, z, pkt.getLightData());
        lvl.onChunkLoaded(new ChunkPos(x, z));
        for (int sy = lvl.getMinSection(); sy < lvl.getMaxSection(); sy++) {
            lvl.setSectionDirtyWithNeighbors(x, sy, z);
        }
        injectedCount++;
    }

    private static Boolean getHadOriginalNow(int x, int z) {
        try {
            return MC.level.getChunkSource().getChunkNow(x, z) != null;
        } catch (Throwable t) {
            return Boolean.FALSE;
        }
    }

    /**
     * 2.3.6：采样主世界区块真实最高地表高度（WORLD_SURFACE，中心 + 四角内缩 2 格取最大）。
     * 读不到时按「场景中心 + 48 格高地形」保守兜底，绝不低估黏土山。
     */
    private static double sampleMaxSurfaceY(int cx, int cz) {
        double fallback = (center != null ? center.y : 64.0) + 48.0;
        try {
            net.minecraft.world.level.chunk.LevelChunk lc =
                    MC.level.getChunkSource().getChunkNow(cx, cz);
            if (lc == null) {
                return fallback;
            }
            net.minecraft.world.level.levelgen.Heightmap.Types type =
                    net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE;
            int bx = cx << 4;
            int bz = cz << 4;
            int maxY = lc.getHeight(type, bx + 8, bz + 8);
            maxY = Math.max(maxY, lc.getHeight(type, bx + 2, bz + 2));
            maxY = Math.max(maxY, lc.getHeight(type, bx + 13, bz + 2));
            maxY = Math.max(maxY, lc.getHeight(type, bx + 2, bz + 13));
            maxY = Math.max(maxY, lc.getHeight(type, bx + 13, bz + 13));
            return (double) maxY + 1.0;
        } catch (Throwable t) {
            return fallback;
        }
    }

    private static void dropChunk(int x, int z) {
        ClientLevel lvl = MC.level;
        if (lvl == null) {
            return;
        }
        try {
            lvl.getChunkSource().drop(x, z);
            for (int sy = lvl.getMinSection(); sy < lvl.getMaxSection(); sy++) {
                lvl.setSectionDirtyWithNeighbors(x, sy, z);
            }
        } catch (Throwable ignored) {
        }
    }

    /** 复刻 ClientPacketListener.applyLightData + applyLightLayer（1.20.1 同构），作用于指定世界。 */
    private static void applyLightData(ClientLevel lvl, int x, int z,
            net.minecraft.network.protocol.game.ClientboundLightUpdatePacketData ld) {
        LevelLightEngine le = lvl.getChunkSource().getLightEngine();
        applyLayer(lvl, le, LightLayer.SKY, x, z, ld.getSkyYMask(), ld.getEmptySkyYMask(), ld.getSkyUpdates().iterator());
        applyLayer(lvl, le, LightLayer.BLOCK, x, z, ld.getBlockYMask(), ld.getEmptyBlockYMask(), ld.getBlockUpdates().iterator());
        le.setLightEnabled(new ChunkPos(x, z), true);
    }

    /**
     * 2.8.3 plot1 渲染修复（纯黑面 / 方块接缝）：
     * 影子维度（shadowlands:shadow_forest，无天光）区块被注入到主世界 ClientLevel（有天光）。
     * 服务端序列化的光照里，SKY 层对这些 section 既无数据也非空标记（!has && !empty），
     * 原版此处直接 continue → 客户端光照引擎判定 lightOnInSection=false →
     * 该 section 以 0 光照渲染，表现为「个别方块表面纯黑」；相邻 section 亮度突变则形成「小接缝」。
     *
     * <p>修复：不再跳过这类 section，而是主动 queue 一层 DataLayer——
     * SKY 层填「满天空光」（每格 15，2048 字节全 0xFF，对应主世界默认明度，消除纯黑/接缝，
     * 且 Oculus 仍按 spoof 的地狱管线重新着色，氛围不变）；BLOCK 层无数据时填 0（真实光源
     * 仍由 has 分支承载）。has 分支照旧消费迭代器的真实数据。
     */
    private static void applyLayer(ClientLevel lvl, LevelLightEngine le, LightLayer layer, int x, int z,
            java.util.BitSet mask, java.util.BitSet emptyMask, Iterator<byte[]> it) {
        for (int i = 0; i < le.getLightSectionCount(); ++i) {
            int y = le.getMinLightSection() + i;
            boolean has = mask.get(i);
            boolean empty = emptyMask.get(i);
            DataLayer data;
            if (has) {
                // 真实光照数据（服务端正常算出的 section）：照旧消费迭代器。
                data = new DataLayer(it.next().clone());
            } else if (empty) {
                // 服务端显式标记「空光照」：保留空层（仍 queue，保证 lightOnInSection=true）。
                data = new DataLayer();
            } else {
                // 2.8.3：!has && !empty = 服务端根本没有该 section 的光照数据（无天光影子维度
                // 注入主世界时最常见）。原版此处 continue → lightOnInSection=false →
                // 整段以 0 光照渲染成纯黑面，与相邻 section 的亮度差形成「小接缝」。
                // 补一层满天空光：既有 DataLayer（判定为已点亮），表面明度与主世界一致，
                // Oculus 仍按 spoof 的地狱管线重新着色，暗影氛围不变。
                data = (layer == LightLayer.SKY) ? fullSkyLayer() : new DataLayer();
            }
            le.queueSectionData(layer, SectionPos.of(x, y, z), data);
            lvl.setSectionDirtyWithNeighbors(x, y, z);
        }
    }

    /** 2.8.3：满天空光 DataLayer（16×16×16 共 4096 格，双格/字节 → 2048 字节 × 0xFF = 每格 15）。 */
    private static DataLayer fullSkyLayer() {
        byte[] full = new byte[2048];
        java.util.Arrays.fill(full, (byte) 0xFF);
        return new DataLayer(full);
    }

    // ==================== 揭幕 ====================

    /**
     * 揭幕（ENGAGE 包到达）：把预注入缓冲按「离中心从近到远」排成注入队列，
     * 由 {@link #onClientTick} 从下一 tick 起逐帧注入（中心一带几帧内编译就绪，
     * 镜头随即瞬切接管）。2.6.6 之前的 setLevel 门控/黑幕机制整体作废——
     * 原地覆盖不存在 arena 重建，无需帧边界特殊化。
     */
    public static void engage() {
        if (!active || engaged) {
            return;
        }
        engaged = true;
        engageMs = System.currentTimeMillis();
        startMs = engageMs;
        buildFrustum(0.0);
        // 运镜会旋转/横移：用「全程视锥并集」剔除，保证运镜转过去后画幅内也已是暗影地形。
        storyboardSamples = buildStoryboardSamples();
        ShadowFrustumCull.FrustumSpec[] samples = storyboardSamples;

        // 2.3.7：取消 ENGAGE 视锥剔除，已缓冲的 729 块全量排入注入队列。
        // 实测 2.3.6 日志：729 块全部送达，但视锥只放行 393 块，其余 336 块仍为主世界数据，
        // 导致画幅内出现大片主世界黏土山（高山、山体、水面连地表一起残留）。
        // 关键事实：注入 = 替换客户端已加载 chunk 的内存数据，并不扩大渲染范围；
        // Embeddium/原版仍只编译画幅内 mesh，画幅外 chunk 不产生渲染开销。
        // 因此「全量替换 + 分帧预算注入」既彻底消灭主世界残留，又不违反低性能优先，
        // 也避免 2.8.28 式同帧全量卡死与视锥误判漏块。restoreHadOriginal 已在收到时记录，
        // 会话结束 restore 时按原有记录回注/丢弃，绝不误删真实地形（虚空根治）。
        int ccx = ((int) center.x) >> 4;
        int ccz = ((int) center.z) >> 4;
        List<Long> keys = new ArrayList<>(bufferedChunks.keySet());
        // 排序：离场景中心近的先注入，镜头一带优先编译（近→远，编译更稳）。
        keys.sort((a, b) -> {
            int ax = ChunkPos.getX(a) - ccx;
            int az = ChunkPos.getZ(a) - ccz;
            int bx = ChunkPos.getX(b) - ccx;
            int bz = ChunkPos.getZ(b) - ccz;
            return Long.compare((long) ax * ax + (long) az * az, (long) bx * bx + (long) bz * bz);
        });
        injectQueue = keys;
        LOGGER.info("[shadoww] engage received — full overlay {} / {} buffered chunks (min = {}, samples = {})",
                keys.size(), bufferedChunks.size(), MIN_ENGAGE_CHUNKS,
                samples == null ? 0 : samples.length);
    }

    // ==================== 相机 ====================

    /**
     * 相机位姿（{@code CameraMixin} 每帧调用）。
     * 返回 {@code {x, y, z, yaw, pitch}}；{@code null} = 不接管。
     * 运镜数学与 2.6.6 相同（原地覆盖不改变任何机位逻辑）。
     */
    public static double[] cameraPose() {
        if (!active || !engaged || center == null) {
            return null;
        }
        double t = (System.currentTimeMillis() - startMs) / 1000.0;
        if (camMode == 1) {
            return storyboardPose(t);
        }
        if (camMode == 3) {
            // 村庄段相机透传（既有演出机位驱动）。
            return null;
        }
        if (camMode == 2) {
            // 渊影巨魔段低角度仰拍环绕。
            double frac = Math.max(0.0, Math.min(1.0, t / 6.693));
            double angle = Math.PI / 2.0 - frac * 0.75;
            double dist = 11.0 - 1.6 * frac;
            double px = center.x + Math.cos(angle) * dist;
            double pz = center.z + Math.sin(angle) * dist;
            double py = center.y + 1.4 + 0.9 * frac;
            double lookY = center.y + Math.min(6.0 * 0.85, 2.6 + 2.2 * frac);
            double dx = center.x - px;
            double dy = lookY - py;
            double dz = center.z - pz;
            float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
            float pitch = (float) Math.toDegrees(-Math.atan2(dy, Math.max(0.05, Math.hypot(dx, dz))));
            return new double[]{px, py, pz, yaw, pitch};
        }
        // 命令演示模式：环绕运镜。
        double ang = Math.toRadians(t * 16.0);
        double R = 48.0;
        double H = center.y + 22.0;
        double x = center.x + R * Math.cos(ang);
        double z = center.z + R * Math.sin(ang);
        double y = H;
        double dx = center.x - x;
        double dy = (center.y + 2.0) - y;
        double dz = center.z - z;
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float pitch = (float) Math.toDegrees(-Math.atan2(dy, Math.hypot(dx, dz)));
        return new double[]{x, y, z, yaw, pitch};
    }

    // ==================== 2.3.1：视锥剔除 ====================

    /**
     * 以预算运镜机位构造视锥。FOV 取客户端真实设置（换算为水平/垂直角），
     * 电影黑边按 21:9 画幅收窄垂直角（黑边区域属画幅外，不替换）。
     *
     * <p>运镜机位来自 {@link #cameraPose(double)}——它在 ENGAGE 后随时间推进，
     * 这里用「当前时刻」的 pose 预算，纯数学、不读真实相机矩阵（揭幕当帧真实相机
     * 尚未切到影子机位，读它会拿到错误视锥）。</p>
     *
     * @param tSec 运镜时刻（秒）；0=揭幕瞬间
     */
    private static void buildFrustum(double tSec) {
        try {
            double[] pose = poseAt(tSec);
            if (pose == null) {
                // camMode=3（透传）/ 无有效机位：不做视锥剔除，标记 null=全放行。
                activeFrustum = null;
                return;
            }
            // 客户端实际 FOV（度）。MC 的 fov 选项是垂直 FOV 基准。
            float fovDeg = MC.options != null ? (float) MC.options.fov().get() : 70.0F;
            // 横纵比（宽/高），用于由垂直 FOV 推水平 FOV。
            int w = MC.getWindow() != null ? MC.getWindow().getWidth() : 1920;
            int h = MC.getWindow() != null ? MC.getWindow().getHeight() : 1080;
            double aspect = Math.max(0.5, (double) w / Math.max(1.0, h));
            // 电影黑边：21:9 内容画幅。若屏幕比 21:9 更宽则无黑边；否则上下黑边各占
            // (1 - (w/h)/(21/9)) / 2 —— 与 CutsceneOverlayRenderer 的 barH 计算同源。
            double letterboxFrac = 0.0;
            if (camMode == 1 && aspect < 21.0 / 9.0) {
                letterboxFrac = Math.max(0.0, (1.0 - aspect / (21.0 / 9.0)) * 0.5);
            }
            double vFov = ShadowFrustumCull.applyLetterbox(fovDeg, letterboxFrac);
            double hFov = 2.0 * Math.toDegrees(Math.atan(Math.tan(Math.toRadians(vFov) * 0.5) * aspect));
            double far = Math.max(64.0, shadowRadius * 16.0 * 2.0);
            // 2.3.4：用真实运镜朝向（含抬头段 pitch），不再用 eye→center 两点法。
            activeFrustum = ShadowFrustumCull.fromPose(pose, hFov, vFov, far);
            frustumRebuildMs = System.currentTimeMillis();
        } catch (Throwable t) {
            activeFrustum = null; // 构造失败：退回全放行，绝不让画面变虚空。
        }
    }

    /** 某区块是否在当前视锥内（activeFrustum==null 表示无有效机位→全放行，绝不漏块）。 */
    private static boolean chunkInCurrentFrustum(int chunkX, int chunkZ) {
        if (activeFrustum == null || center == null || isHighTerrainChunk(chunkX, chunkZ)) {
            return true;
        }
        return ShadowFrustumCull.chunkVisible(activeFrustum, chunkX, chunkZ,
                surfaceYForCull(chunkX, chunkZ));
    }

    /** 2.3.6：取区块真实地表高度用于视锥判定；无记录时按高地形保守兜底，绝不低估黏土山。 */
    private static double surfaceYForCull(int chunkX, int chunkZ) {
        Double y = chunkSurfaceY.get(ChunkPos.asLong(chunkX, chunkZ));
        if (y != null) {
            return y;
        }
        return (center != null ? center.y : 64.0) + 48.0;
    }

    /**
     * 2.3.7：主世界高地形（黏土山/高山）免视锥剔除。
     *
     * <p>实测日志证明 ENGAGE 时 729 块已全部送达但视锥只放行 393 块；
     * 高于暗影地表 12 格以上的主世界黏土山哪怕只有山顶一角进入画幅，
     * 也必须整块注入暗影数据，否则「地表换了、高山还在」。</p>
     */
    private static boolean isHighTerrainChunk(int chunkX, int chunkZ) {
        return center != null && surfaceYForCull(chunkX, chunkZ) >= center.y + 12.0;
    }

    /**
     * 区块是否落在「运镜全程视锥并集」内（ENGAGE 剔除用）。运镜会旋转/横移，
     * 单取 t=0 视锥会在运镜转过去后露出未替换区块；这里采样多个时刻求并集，
     * 区块只要在任一采样视锥内就保留——保证「视野内全程同步替换」。
     * 无有效机位（camMode=3）时全放行。
     */
    private static boolean chunkInStoryboardUnion(int chunkX, int chunkZ,
                                                   ShadowFrustumCull.FrustumSpec[] samples) {
        if (samples == null || samples.length == 0 || center == null || isHighTerrainChunk(chunkX, chunkZ)) {
            return true; // 无有效机位 / 主世界黏土山高地形 → 全放行，绝不漏块。
        }
        double surfaceY = surfaceYForCull(chunkX, chunkZ);
        for (ShadowFrustumCull.FrustumSpec f : samples) {
            if (f != null && ShadowFrustumCull.chunkVisible(f, chunkX, chunkZ, surfaceY)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 构造运镜全程视锥采样数组（0s 到演出时长，均匀采样若干时刻）。
     * 采样数受限（≤10），纯数学、开销可忽略。
     */
    private static ShadowFrustumCull.FrustumSpec[] buildStoryboardSamples() {
        if (camMode == 3 || center == null) {
            return null; // 透传机位无影子视锥。
        }
        try {
            float fovDeg = MC.options != null ? (float) MC.options.fov().get() : 70.0F;
            int w = MC.getWindow() != null ? MC.getWindow().getWidth() : 1920;
            int h = MC.getWindow() != null ? MC.getWindow().getHeight() : 1080;
            double aspect = Math.max(0.5, (double) w / Math.max(1.0, h));
            double letterboxFrac = 0.0;
            if (camMode == 1 && aspect < 21.0 / 9.0) {
                letterboxFrac = Math.max(0.0, (1.0 - aspect / (21.0 / 9.0)) * 0.5);
            }
            double vFov = ShadowFrustumCull.applyLetterbox(fovDeg, letterboxFrac);
            double hFov = 2.0 * Math.toDegrees(
                    Math.atan(Math.tan(Math.toRadians(vFov) * 0.5) * aspect));
            double far = Math.max(64.0, shadowRadius * 16.0 * 2.0);
            double span = Math.max(2.0, Math.min(14.0, durationSec));
            // 2.3.5：每 0.6s 一帧采样（≤20），密集覆盖抬头横移段与画幅角落；
            // fromPose 用真实 yaw/pitch，并带 8% 边缘安全余量。
            int n = Math.min(20, Math.max(5, (int) Math.ceil(span / 0.6) + 1));
            ShadowFrustumCull.FrustumSpec[] arr = new ShadowFrustumCull.FrustumSpec[n];
            for (int i = 0; i < n; i++) {
                double t = span * i / (double) (n - 1);
                double[] pose = poseAt(t);
                arr[i] = pose == null ? null : ShadowFrustumCull.fromPose(pose, hFov, vFov, far);
            }
            // storyboardPose 有设置 storyboardFov 的副作用（采样到末时刻 fov≈0.96）；
            // 采样结束复位，交给实时 cameraPose 每帧重设，避免揭幕首帧 FOV 跳到末值。
            storyboardFov = 1.0F;
            return arr;
        } catch (Throwable t) {
            return null; // 构造失败 → 全放行，绝不虚空。
        }
    }

    /**
     * 取指定时刻的预算机位（{@code cameraPose} 的时间参数化版本）。
     * 抽出来是为了视锥剔除能在任意时刻预算，而不改 cameraPose 每帧实时行为。
     */
    private static double[] poseAt(double tSec) {
        if (!active || center == null || !engaged) {
            return null;
        }
        if (camMode == 3) {
            return null; // 透传机位：无影子视锥，全放行。
        }
        // 与 cameraPose() 同数学，仅把 now-based 的 t 换成传入 tSec。
        if (camMode == 1) {
            return storyboardPose(tSec);
        }
        if (camMode == 2) {
            double frac = Math.max(0.0, Math.min(1.0, tSec / 6.693));
            double angle = Math.PI / 2.0 - frac * 0.75;
            double dist = 11.0 - 1.6 * frac;
            double px = center.x + Math.cos(angle) * dist;
            double pz = center.z + Math.sin(angle) * dist;
            double py = center.y + 1.4 + 0.9 * frac;
            double lookY = center.y + Math.min(6.0 * 0.85, 2.6 + 2.2 * frac);
            double dx = center.x - px, dy = lookY - py, dz = center.z - pz;
            float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
            float pitch = (float) Math.toDegrees(-Math.atan2(dy, Math.max(0.05, Math.hypot(dx, dz))));
            return new double[]{px, py, pz, yaw, pitch};
        }
        // camMode=0 命令环绕。
        double ang = Math.toRadians(tSec * 16.0);
        double R = 48.0, H = center.y + 22.0;
        double x = center.x + R * Math.cos(ang), z = center.z + R * Math.sin(ang), y = H;
        double dx = center.x - x, dy = (center.y + 2.0) - y, dz = center.z - z;
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float pitch = (float) Math.toDegrees(-Math.atan2(dy, Math.hypot(dx, dz)));
        return new double[]{x, y, z, yaw, pitch};
    }

    /**
     * 2.8.25 plot1 跨维度运镜重做（以玩家当前相对坐标 {@link #center} 为取景点，不再另找群系/结构）。
     *
     * <p><b>两段式电影镜头</b>（段长 5s + 剩余 4.1s，对应 11.06~20.16s）：
     * <ol>
     *   <li><b>0~5s 高空航拍</b>：相机在高处（地表 +26~+30）绕中心缓缓旋转约 50°，
     *       视线俯视中心全貌（pitch 约 58°），fov 由 0.78 缓缓拉宽到 0.96——
     *       展示维度附近全貌，起停走 smootherstep，无匀速滑轨感；</li>
     *   <li><b>5~9.1s 抬高 + 横移</b>：视角稍微缓缓抬高（pitch 58°→48°，更接近平视），
     *       相机沿侧向缓缓横向平移（地表横移感），高度与 fov 基本保持，收尾稳定。</li>
     * </ol>
     * 所有段内进度走 {@link CinematicEase#ease(double)}（smootherstep，两端一二阶导为 0），
     * 杜绝"匀速直线 + 瞬间切下一段"的机械感。取景点恒为 {@link #center}（玩家保存位置对应的
     * 影子场景中心），不做群系/结构搜寻。</p>
     */
    private static double[] storyboardPose(double t) {
        double yawRad = Math.toRadians(camYaw);
        double rightX = Math.cos(yawRad + Math.PI / 2.0);
        double rightZ = -Math.sin(yawRad + Math.PI / 2.0);

        double x;
        double z;
        double y;
        double pitchDeg;
        double fov;
        final double phase1 = 5.0;   // 高空航拍段
        final double radius = 30.0;  // 航拍半径
        if (t < phase1) {
            double k = CinematicEase.ease(t / phase1);           // 0→1 缓入缓出
            double orbit = -0.44 + 0.88 * k;                      // 绕中心缓缓旋转约 50°
            x = center.x + Math.cos(yawRad + orbit) * radius;
            z = center.z + Math.sin(yawRad + orbit) * radius;
            y = center.y + 26.0 + 4.0 * k;                        // 高空，略微抬升
            pitchDeg = 44.0 - 4.0 * k;                            // 俯视中心全貌，略抬
            fov = 0.78 + 0.18 * k;                                // 缓缓拉宽到 0.96
        } else {
            double k = CinematicEase.ease((t - phase1) / 4.1);    // 剩余段
            double lateral = 13.0 * k;                            // 沿侧向缓缓横移（地表横移感）
            double orbit = 0.44;                                  // 承接首段末角，避免瞬间跳切
            x = center.x + Math.cos(yawRad + orbit) * radius + rightX * lateral;
            z = center.z + Math.sin(yawRad + orbit) * radius + rightZ * lateral;
            y = center.y + 30.0 + 1.0 * k;                        // 高度基本保持，略抬
            pitchDeg = 40.0 - 8.0 * k;                            // 视角稍微缓缓抬高（更接近平视）
            fov = 0.96;                                           // fov 稳定
        }
        // 相机始终看向中心（航拍展示维度全貌；横移段随位置自然产生地表平移），
        // yaw 由「相机→中心」向量反算（同命令演示模式），不可用固定 camYaw，否则朝向不随位置转。
        double dx = center.x - x;
        double dz = center.z - z;
        float lookYaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        storyboardFov = (float) fov;
        return new double[]{x, y, z, lookYaw, pitchDeg};
    }

    /** 2.8.25：跨维度运镜段内 fov（由 CameraMixin 之外的 FOV 事件读取；默认 1.0 不影响其他段）。 */
    private static volatile float storyboardFov = 1.0F;

    public static float getStoryboardFov() {
        return active && engaged ? storyboardFov : 1.0F;
    }

    // ==================== 演示实体 ====================

    /**
     * 演示实体注入 / 回收（{@code ShadowEntityPacket} 主线程回调）。
     * 2.6.7：副本注入 {@code MC.level}（当前世界），本地 id 映射为 <b>负数</b>
     * （服务端实体 id 恒为正，绝不与真实跟踪实体冲突）；隔离渲染按 id 放行。
     */
    public static void onShadowEntity(sfmod.etbw2.narrative.network.ShadowWorldPackets.ShadowEntityPacket msg) {
        if (MC.level == null) {
            return;
        }
        if (icMode) {
            // IC 离屏路径：演示实体注入独立视图 level，随离屏画面一并渲染。
            IcLaneRenderer.INSTANCE.feedEntity(msg.entityId, msg.entityType, msg.x, msg.y, msg.z, msg.yaw, msg.remove);
            return;
        }
        try {
            int localId = -Math.abs(msg.entityId);
            if (msg.remove) {
                demoEntityIds.remove(localId);
                Entity old = MC.level.getEntity(localId);
                if (old != null) {
                    MC.level.removeEntity(localId, Entity.RemovalReason.DISCARDED);
                }
                return;
            }
            Entity prev = MC.level.getEntity(localId);
            if (prev != null) {
                MC.level.removeEntity(localId, Entity.RemovalReason.DISCARDED);
            }
            net.minecraft.world.entity.EntityType<?> type = net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES
                    .getValue(new net.minecraft.resources.ResourceLocation(msg.entityType));
            if (type == null) {
                LOGGER.warn("[shadoww] shadow entity {} unknown — ghost skipped", msg.entityType);
                return;
            }
            Entity ghost = type.create(MC.level);
            if (ghost == null) {
                return;
            }
            // 2.3.2：服务端影子实体坐标基于 arena 源坐标，按渲染锚点平移量同步平移，
            // 确保 BOSS 副本出现在已平移的暗影地形中（与相机取景一致）。
            double ex = msg.x - renderOffsetX * 16.0;
            double ez = msg.z - renderOffsetZ * 16.0;
            ghost.setId(localId);
            ghost.moveTo(ex, msg.y, ez, msg.yaw, 0.0F);
            ghost.setNoGravity(true);
            ghost.setSilent(true);
            ghost.setInvulnerable(true);
            if (ghost instanceof net.minecraft.world.entity.Mob mob) {
                mob.setNoAi(true);
            }
            try {
                java.lang.reflect.Method spawn = ghost.getClass().getMethod("setSpawning", boolean.class);
                spawn.invoke(ghost, true);
            } catch (Throwable ignored) {
            }
            ((ClientLevelAccessor) MC.level).etbw2nar$invokeAddEntity(localId, ghost);
            demoEntityIds.add(localId);
            LOGGER.info("[shadoww] shadow entity injected (serverId={} localId={} type={} at {},{},{})",
                    msg.entityId, localId, msg.entityType,
                    String.format("%.1f", ex), String.format("%.1f", msg.y), String.format("%.1f", ez));
        } catch (Throwable t) {
            LOGGER.error("[shadoww] shadow entity inject failed", t);
        }
    }

    private static void removeInjectedGhosts() {
        if (MC.level == null || demoEntityIds.isEmpty()) {
            return;
        }
        for (Integer id : new HashSet<>(demoEntityIds)) {
            if (id < 0) {
                try {
                    MC.level.removeEntity(id, Entity.RemovalReason.DISCARDED);
                } catch (Throwable ignored) {
                }
            }
        }
        demoEntityIds.clear();
    }

    // ==================== 客户端 tick ====================

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) {
            return;
        }
        // 2.8.9：IC 离屏路径——驱动独立视图实体 tick + 每帧同步运镜位姿给 lane。
        // 不走主世界注入队列（区块已在 onShadowChunk 直接喂入独立视图）。
        if (icMode) {
            if (active) {
                IcLaneRenderer.INSTANCE.tickEntities();
                double[] pose = cameraPose();
                if (pose != null) {
                    IcLaneRenderer.INSTANCE.setLanePose(pose);
                }
            }
            if (!active) {
                return;
            }
            long icNow = System.currentTimeMillis();
            double icElapsed = (icNow - startMs) / 1000.0;
            if (engaged && (icElapsed >= durationSec + 5.0 || icElapsed > 90.0)) {
                end();
            }
            return;
        }
        // 揭幕后逐帧注入（含 ENGAGE 时序内陆续到货的区块）。
        if (active && engaged && MC.level != null && injectQueue != null && !injectQueue.isEmpty()) {
            // 2.7.0：自适应预算——性能吃紧时注入降速，主线程优先演出分镜。
            // 2.8.23 方案 A：揭幕期地形注入改用保底档位（cap=0 时仍注入 6 块/tick），
            // 杜绝光影 prewarm 顶高帧时 injected 恒 0、天空出而地形全无的回归。
            int budget = AdaptivePerf.chunkInjectBudgetCinematic();
            Iterator<Long> it = injectQueue.iterator();
            while (it.hasNext() && budget > 0) {
                Long key = it.next();
                byte[] raw = bufferedChunks.get(key);
                it.remove();
                if (raw == null) {
                    continue;
                }
                injectChunk(ChunkPos.getX(key), ChunkPos.getZ(key), raw, true);
                budget--;
            }
            if (injectQueue.isEmpty()) {
                bufferedChunks.clear();
            }
        }
        if (!active) {
            return;
        }
        long now = System.currentTimeMillis();
        double elapsed = (now - startMs) / 1000.0;
        if (!engaged) {
            // 预注入期兜底上限（正常路径：服务端在节点时刻发 ENGAGE）。
            if (elapsed > 120.0) {
                end();
            }
            return;
        }
        // 揭幕后网格编译诊断（每 500ms，前 4.5s）。
        double sinceEngage = (now - engageMs) / 1000.0;
        if (sinceEngage >= 0.5 && sinceEngage <= 4.5 && now - lastGateLogMs >= 500L) {
            lastGateLogMs = now;
            int[] stat = compiledStats();
            LOGGER.info("[shadoww] post-engage mesh compile {}/{} ({}s since engage, injected = {})",
                    stat[0], stat[1], String.format("%.1f", sinceEngage), injectedCount);
        }
        // 时长兜底（正常路径：服务端 End 包）。揭幕后不再有 "stuck 5s 切回"——
        // 2.6.6 误判根因（预注入完成后 lastChunkMs 陈旧恒真）随该逻辑整体移除。
        if (elapsed >= durationSec + 5.0 || elapsed > 90.0) {
            end();
        }
    }

    /** 编译进度诊断采样：覆盖窗口内采样点已编译网格占比。 */
    private static int[] compiledStats() {
        if (MC.level == null || MC.levelRenderer == null || center == null) {
            return new int[]{0, 0};
        }
        int r = Math.max(2, shadowRadius);
        int total = 0;
        int ok = 0;
        for (int dx = -r; dx <= r; dx += 2) {
            for (int dz = -r; dz <= r; dz += 2) {
                total++;
                BlockPos bp = BlockPos.containing(
                        center.x + dx * 16 + 8, center.y + 1.0, center.z + dz * 16 + 8);
                try {
                    if (MC.levelRenderer.isChunkCompiled(bp)) {
                        ok++;
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return new int[]{ok, total};
    }

    /** 防止未使用导入告警的引用锚点。 */
    @SuppressWarnings("unused")
    private static void refs() {
        Supplier<?> s = () -> null;
        ClientChunkCache cc = null;
    }
}
