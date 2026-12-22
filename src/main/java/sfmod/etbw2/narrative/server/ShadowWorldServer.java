package sfmod.etbw2.narrative.server;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.netty.buffer.Unpooled;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import sfmod.etbw2.narrative.network.NarrativePackets;
import sfmod.etbw2.narrative.network.ShadowWorldPackets.ShadowChunkPacket;
import sfmod.etbw2.narrative.network.ShadowWorldPackets.ShadowWorldBeginPacket;
import sfmod.etbw2.narrative.network.ShadowWorldPackets.ShadowWorldEngagePacket;
import sfmod.etbw2.narrative.network.ShadowWorldPackets.ShadowWorldEndPacket;

/**
 * 2.2.8_pre18：「不传送玩家 · 热渲染」P1 服务端。
 *
 * <p>{@code /shadowworld <dim> <x> <y> <z> [duration] [radius]}：
 * 玩家原地不动，服务端在目标维度对运镜范围强制保活区块，就绪一个发送一个
 * （每 tick 限流 4 个，防止网络洪峰）；全部送达后按演出时长结束并通知客户端收尾。</p>
 *
 * <p>2.6.0 两阶段（参考 Unbound StarJump 的「预热 → 白爆盖满才切」门控）：
 * {@link #start} 只下发 Begin 包 + 静默流送区块（客户端预注入影子世界，画面不受影响），
 * 演出节点时刻调用 {@link #engage} 才下发 ENGAGE 包（客户端切渲染目标 + 揭幕）。
 * 命令模式（非剧情）保持旧语义：Begin 与 Engage 同 tick 连发。</p>
 */
@Mod.EventBusSubscriber(modid = "etbw2_narrative", bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ShadowWorldServer {
    private static final Logger LOGGER = LoggerFactory.getLogger("etbw2_narrative");
    /**
     * 投递速率。2.3.1：为覆盖视锥远端，剧情航拍段覆盖半径提升到 12（625 块）；
     * 流式速率 4→24（625 块 ≈ 26 tick ≈ 1.3s 就绪），仍分散在多 tick（非同帧洪峰），
     * 避免 2.8.28「同帧全量注入卡死主线程」的回归。预注入期画面仍是主世界，速率提升不影响观感。
     */
    private static final int CHUNKS_PER_TICK = 24;
    private static final long TIMEOUT_TICKS = 90L * 20L;
    /** 2.3.1：视锥可覆盖的半径上限（按 camMode 动态取，见 coverageRadius）。 */
    /** 2.3.3：覆盖上限对齐客户端实际视距 13（729 块），不触发 ensureViewRange 扩容。 */
    private static final int MAX_COVER_RADIUS = 13;

    private static ServerPlayer player;
    private static ServerLevel level;
    /** 2.3.2：客户端渲染锚点（已平移到玩家所在 chunk 附近，供 restore 与日志）。 */
    private static Vec3 center;
    /** 2.3.2：影子维度源坐标（arena 实际位置，供 CutsceneChunkGuard 强制加载真实区块）。 */
    private static Vec3 sourceCenter;
    /** 2.3.2：源坐标 → 渲染锚点的区块平移量（渲染坐标 = 源坐标 + offset*16）。 */
    private static int offsetX;
    private static int offsetZ;
    private static int radiusChunks;
    private static long durationTicks;
    private static long startTick;
    private static int sentChunks;
    private static Deque<ChunkPos> pending;
    private static final Set<ChunkPos> guarded = new HashSet<>();
    /** pre20：剧情驱动模式——true 时本服务端不因 duration 自行结束，完全由 plot1 节点 start/finish 控制。 */
    private static boolean manualEnd;
    /** pre20：相机模式（0=命令环绕，1=剧情俯瞰）与触发朝向 yaw，透传给客户端 Begin 包。 */
    private static int camMode;
    private static float camYaw;
    /** 2.6.0：揭幕状态——false 时只预注入区块，ENGAGE 包未发；由 {@link #engage} 触发。 */
    private static boolean engaged;
    /** 2.6.0：延迟揭幕模式（剧情模式 true，命令模式 false）。 */
    private static boolean deferEngage;

    private ShadowWorldServer() {
    }

    public static boolean isRunning() {
        return level != null;
    }

    /** 2.6.0：会话已揭幕（ENGAGE 已发）。提前注入期返回 false。 */
    public static boolean isEngaged() {
        return engaged;
    }

    /** 命令通道原签名（环绕运镜、自动时长结束）。 */
    public static void start(ServerPlayer p, ResourceLocation dimRl, double cx, double cy, double cz,
            int durationSec, int radius) {
        start(p, dimRl, cx, cy, cz, durationSec, radius, false, 0, 0.0F);
    }

    /**
     * pre20：剧情驱动入口。{@code manualEnd=true} 时不自行按 duration 结束，由 plot1 节点显式 finish；
     * {@code camMode/camYaw} 透传客户端决定俯瞰运镜与横向平移基准。
     */
    public static void start(ServerPlayer p, ResourceLocation dimRl, double cx, double cy, double cz,
            int durationSec, int radius, boolean manualEnd, int camMode, float camYaw) {
        MinecraftServer server = p.getServer();
        if (server == null) {
            return;
        }
        ServerLevel lvl = server.getLevel(ResourceKey.create(Registries.DIMENSION, dimRl));
        if (lvl == null) {
            p.sendSystemMessage(Component.literal("[shadoww] dimension not loaded: " + dimRl));
            return;
        }
        if (isRunning()) {
            finish("restarted");
        }
        ResourceLocation dtId = lvl.dimensionTypeRegistration().unwrapKey()
                .map(ResourceKey::location)
                .orElseGet(() -> ResourceLocation.tryParse("minecraft:overworld"));
        player = p;
        level = lvl;
        // 2.3.2：渲染锚点平移——影子维度 arena 常与主世界玩家相距数十区块（实测 46 chunk），
        // 若把影子区块原坐标注入主世界 ClientChunkCache，客户端必须把视窗从 13 扩到 60，
        // 但 Embeddium/LevelRenderer 的渲染区块列表仍以玩家周围原视距构建 → 注入区块
        // 一个都不编译（mesh compile 0/169）→ 虚空。
        // 修正：服务端在发送前把 arena 区块整体平移到玩家所在 chunk，Begin 包同步下发
        // 平移后的 center；玩家本体不传送、防作弊不变，客户端视窗无需扩容，视锥剔除照常。
        int cX = ((int) cx) >> 4;
        int cZ = ((int) cz) >> 4;
        int pX = p.chunkPosition().x;
        int pZ = p.chunkPosition().z;
        offsetX = pX - cX;
        offsetZ = pZ - cZ;
        double renderCx = cx + offsetX * 16.0;
        double renderCz = cz + offsetZ * 16.0;
        sourceCenter = new Vec3(cx, cy, cz);
        center = new Vec3(renderCx, cy, renderCz);
        // 2.3.1：按运镜模式决定服务端覆盖半径——视锥智能渲染需要「视锥可能扫到的远端」
        // 也有区块数据，否则客户端剔除时无米下锅、远处仍暴露主世界。
        // 上限 MAX_COVER_RADIUS=13（729 块），精确对齐客户端实际视距 13——
        // 2.3.2 实测 radius=12 时最外一圈（12~13 环，104 块）无暗影数据，运镜某一段
        // 视锥远端扫到该环即露出主世界地形（黏土山红沙）。13 恰好在 ensureViewRange
        // 的 2 块容差内（need=15=13+2），不会触发视窗扩容扰动 Embeddium，也不似
        // 2.8.28 的 32（4225 块）卡死。客户端视锥剔除（只注入画幅内）+ 流式发送 24/tick。
        radiusChunks = coverageRadius(radius, manualEnd, camMode);
        durationTicks = Math.max(5L, durationSec) * 20L;
        startTick = lvl.getGameTime();
        sentChunks = 0;
        ShadowWorldServer.manualEnd = manualEnd;
        ShadowWorldServer.camMode = camMode;
        ShadowWorldServer.camYaw = camYaw;
        guarded.clear();
        // 2.3.2：pending 存【源坐标】（供从影子维度读区块），按离中心近→远排序——
        // 修复旧 dx/dz 扫描线顺序导致前 144 块全在西北角、视锥剔除后 0 块的问题。
        java.util.List<ChunkPos> ordered = new java.util.ArrayList<>();
        for (int dx = -radiusChunks; dx <= radiusChunks; ++dx) {
            for (int dz = -radiusChunks; dz <= radiusChunks; ++dz) {
                ordered.add(new ChunkPos(cX + dx, cZ + dz));
            }
        }
        ordered.sort((a, b) -> {
            int adx = a.x - cX, adz = a.z - cZ;
            int bdx = b.x - cX, bdz = b.z - cZ;
            return Long.compare((long) adx * adx + (long) adz * adz,
                    (long) bdx * bdx + (long) bdz * bdz);
        });
        pending = new ArrayDeque<>(ordered);
        NarrativePackets.INSTANCE.send(PacketDistributor.PLAYER.with(() -> p),
                new ShadowWorldBeginPacket(dimRl.toString(), dtId.toString(), renderCx, cy, renderCz,
                        radiusChunks, (int) (durationTicks / 20L), camMode, camYaw, offsetX, offsetZ));
        // 2.6.0：剧情模式（manualEnd）延迟揭幕——只预注入区块，等演出节点 engage()；
        // 2.6.4 扩展：不再限定 camMode==1（巨魔远程段 camMode=2 同样走预注入→节点揭幕）；
        // 命令模式保持旧语义：Begin 与 Engage 同 tick 连发，行为与 2.3.3 一致。
        deferEngage = manualEnd;
        engaged = !deferEngage;
        if (!deferEngage) {
            NarrativePackets.INSTANCE.send(PacketDistributor.PLAYER.with(() -> p),
                    new ShadowWorldEngagePacket());
        }
        LOGGER.info("[shadoww][server] begin player={} dim={} source=({},{},{}) renderCenter=({},{},{}) offset=({},{}) pending={} duration={}s deferEngage={}",
                p.getName().getString(), dimRl, cx, cy, cz, renderCx, cy, renderCz,
                offsetX, offsetZ, pending.size(), durationTicks / 20L, deferEngage);
    }

    /**
     * 2.3.1：按运镜模式推算服务端需覆盖的区块半径（正方形半边长）。
     *
     * <p>原则：覆盖到客户端实际视距边界（13 块），不盲目扩大到 2.8.28 的 32。
     * 命令模式保留调用方半径；剧情模式航拍 camMode=1 与透传 camMode=3（全放行）
     * 取 13 块与视距对齐，仰拍 camMode=2 机位近取 10 块。一律夹在 [3, MAX_COVER_RADIUS]。
     * 真正的「画幅外不替换」由客户端视锥剔除完成，这里只保证视距内视锥数据可得。</p>
     */
    private static int coverageRadius(int requested, boolean manual, int mode) {
        int base = Math.max(3, requested);
        if (!manual) {
            return Math.min(MAX_COVER_RADIUS, base); // 命令模式：尊重调用方（3~13）
        }
        int story;
        if (mode == 1 || mode == 3) {
            story = 13; // 航拍 / 透传：对齐客户端视距，覆盖最外一圈防边缘露主世界
        } else if (mode == 2) {
            story = 10; // 仰拍：机位近、视线朝上，地面覆盖 10 块足够
        } else {
            story = base;
        }
        return Math.min(MAX_COVER_RADIUS, Math.max(base, story));
    }

    /**
     * 2.6.0（2.6.5 加门控）：揭幕——在演出节点时刻调用（幂等）。客户端收到 ENGAGE 包后
     * 把渲染目标切到影子世界并锚定运镜时钟；此前 Begin 期间的区块流送对画面零影响。
     *
     * <p>2.6.5 门控：ENGAGE 时刻区块可能仅送出寥寥数个（2.6.4 实测 4/169，客户端切过去
     * 纯黑 + 逐块弹出）。区块不足时推迟下发，由 tick 循环在流送量达标或 5s 宽限超时后补发。</p>
     */
    public static void engage(String reason) {
        if (level == null || player == null || player.hasDisconnected() || engaged) {
            return;
        }
        if (sentChunks < MIN_ENGAGE_CHUNKS) {
            engageRequested = true;
            engageReason = reason;
            engageRequestTick = level.getGameTime();
            LOGGER.info("[shadoww][server] ENGAGE deferred ({}) — only {} chunks sent, streaming (min={}, grace={} ticks)",
                    reason, sentChunks, MIN_ENGAGE_CHUNKS, ENGAGE_GRACE_TICKS);
            return;
        }
        doEngage(reason);
    }

    /** 2.6.5：实际下发 ENGAGE（门控通过 / 宽限超时）。 */
    private static void doEngage(String reason) {
        engaged = true;
        NarrativePackets.INSTANCE.send(PacketDistributor.PLAYER.with(() -> player),
                new ShadowWorldEngagePacket());
        LOGGER.info("[shadoww][server] ENGAGE ({}) — chunks sent so far = {}", reason, sentChunks);
    }

    /** 2.6.5：揭幕门控最低区块量（客户端另有 32 块切换门控，此值保证先到货）。 */
    private static final int MIN_ENGAGE_CHUNKS = 40;
    /** 2.6.5：揭幕宽限（tick）——区块迟迟不来时超时强揭，防段落黑屏过久。 */
    private static final long ENGAGE_GRACE_TICKS = 100L;
    private static boolean engageRequested;
    private static String engageReason;
    private static long engageRequestTick;

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        // 2.6.7：现场恢复流（独立于会话，finish 后仍持续数秒）。
        tickRestore();
        if (level == null) {
            return;
        }
        try {
            // 每 tick 保活（运镜范围 + 边缘一格）：用影子维度【源坐标】force-load 真实区块。
            CutsceneChunkGuard.forceAround(level, sourceCenter != null ? sourceCenter : center,
                    radiusChunks + 1, guarded);
            int budget = CHUNKS_PER_TICK;
            Iterator<ChunkPos> it = pending.iterator();
            while (it.hasNext() && budget > 0) {
                ChunkPos cp = it.next();
                ChunkAccess ca = level.getChunkSource().getChunkNow(cp.x, cp.z);
                if (!(ca instanceof LevelChunk chunk)) {
                    continue;
                }
                it.remove();
                if (sendChunk(player, cp, chunk, false)) {
                    budget--;
                    sentChunks++;
                }
            }
            long elapsed = level.getGameTime() - startTick;
            // 2.6.5：揭幕门控推进——流送量达标或宽限超时后补发 ENGAGE。
            if (engageRequested && (sentChunks >= MIN_ENGAGE_CHUNKS
                    || level.getGameTime() - engageRequestTick >= ENGAGE_GRACE_TICKS)) {
                String rsn = engageReason;
                engageRequested = false;
                engageReason = null;
                doEngage(rsn);
            }
            if (elapsed > TIMEOUT_TICKS) {
                finish("timeout");
            } else if (!engaged && deferEngage && pending.isEmpty() && sentChunks > 0 && elapsed >= 10L * 20L) {
                // 2.6.0 兜底：延迟揭幕会话区块早已全部送达但节点仍未调 engage（时间轴异常），
                // 10s 后自动揭幕，避免影子会话静默过期（plot1 正常路径 11.06s 节点先于此触发）。
                engage("auto fallback (all chunks delivered)");
            } else if (engaged && !manualEnd && pending.isEmpty() && sentChunks > 0 && elapsed >= durationTicks) {
                finish("duration reached");
            }
        } catch (Throwable t) {
            LOGGER.error("[shadoww][server] tick failed — aborting session", t);
            finish("error");
        }
    }

    private static boolean sendChunk(ServerPlayer target, ChunkPos cp, LevelChunk chunk, boolean restore) {
        if (target == null || target.hasDisconnected()) {
            return false;
        }
        try {
            ServerLevel srcLevel = restore
                    ? (restoreLevel != null ? restoreLevel : target.serverLevel())
                    : level;
            if (srcLevel == null) {
                return false;
            }
            ClientboundLevelChunkWithLightPacket pkt =
                    new ClientboundLevelChunkWithLightPacket(chunk, srcLevel.getLightEngine(), null, null);
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            pkt.write(buf);
            byte[] data = new byte[buf.readableBytes()];
            buf.readBytes(data);
            // 2.3.2：影子区块按渲染锚点平移后下发；restore 数据来自玩家真实维度，坐标无需平移。
            int sendX = restore ? cp.x : cp.x + offsetX;
            int sendZ = restore ? cp.z : cp.z + offsetZ;
            NarrativePackets.INSTANCE.send(PacketDistributor.PLAYER.with(() -> target),
                    new ShadowChunkPacket(sendX, sendZ, data, restore));
            return true;
        } catch (Throwable t) {
            LOGGER.error("[shadoww][server] chunk {},{} serialize failed", cp.x, cp.z, t);
            return false;
        }
    }

    /** pre20：供 plot1 演出中止/跳过/掉线主动停演（幂等，语义同 finish）。 */
    public static void abort(String reason) {
        finish(reason);
    }

    /** pre20：改为 public，供 plot1 段落节点显式结束（manualEnd 模式）。 */
    public static void finish(String reason) {
        if (level == null) {
            return;
        }
        // 2.6.7：现场恢复——覆盖改了客户端缓存（原地覆盖方案），会话结束后必须用
        // 玩家<b>真实维度</b>的区块回发 restore 包，客户端按「覆盖前本地是否有该块」
        // 决定回注或丢弃。强制加载的区块推迟到恢复流完毕才释放（序列化需要区块在线）。
        boolean restoreArmed = false;
        if (player != null && !player.hasDisconnected() && center != null) {
            restorePlayer = player;
            restoreLevel = player.serverLevel();
            restoreCenter = center;
            restoreRadius = radiusChunks;
            int cX = ((int) center.x) >> 4;
            int cZ = ((int) center.z) >> 4;
            // 2.8.3：恢复队列改为「离镜头中心近→远」，镜头焦点一带最先复原。
            // 旧的 dx/dz 扫描线顺序 + 4 块/tick 是「一排排切走」的直接观感来源。
            java.util.List<ChunkPos> restoreList = new java.util.ArrayList<>();
            for (int dx = -radiusChunks; dx <= radiusChunks; ++dx) {
                for (int dz = -radiusChunks; dz <= radiusChunks; ++dz) {
                    restoreList.add(new ChunkPos(cX + dx, cZ + dz));
                }
            }
            restoreList.sort((a, b) -> {
                int adx = a.x - cX, adz = a.z - cZ;
                int bdx = b.x - cX, bdz = b.z - cZ;
                return Long.compare((long) adx * adx + (long) adz * adz,
                        (long) bdx * bdx + (long) bdz * bdz);
            });
            restoreQueue.addAll(restoreList);
            restoreGuard.addAll(guarded);
            restoreArmed = !restoreQueue.isEmpty();
            LOGGER.info("[shadoww][server] restore armed ({} chunks from player dimension {}, guard deferred)",
                    restoreQueue.size(), restoreLevel.dimension().location());
        }
        if (!restoreArmed) {
            // 无恢复需求（异常路径/掉线）：立即释放强制加载。
            try {
                CutsceneChunkGuard.release(level, guarded);
            } catch (Throwable t) {
                LOGGER.warn("[shadoww][server] release guarded chunks failed: {}", t.toString());
            }
        }
        if (player != null && !player.hasDisconnected() && !manualEnd) {
            // 命令模式保留系统提示；剧情模式静默（避免污染演出画面/聊天）。
            NarrativePackets.INSTANCE.send(PacketDistributor.PLAYER.with(() -> player),
                    new ShadowWorldEndPacket(reason));
            player.sendSystemMessage(Component.literal(
                    "[shadoww] session finished (" + reason + "), chunks sent = " + sentChunks));
        } else if (player != null && !player.hasDisconnected()) {
            // 剧情模式仍需发 End 包让客户端结束覆盖，但不发系统提示。
            NarrativePackets.INSTANCE.send(PacketDistributor.PLAYER.with(() -> player),
                    new ShadowWorldEndPacket(reason));
        }
        LOGGER.info("[shadoww][server] finish ({}) — chunks sent = {}", reason, sentChunks);
        player = null;
        level = null;
        center = null;
        sourceCenter = null;
        offsetX = 0;
        offsetZ = 0;
        pending = null;
        sentChunks = 0;
        manualEnd = false;
        camMode = 0;
        camYaw = 0.0F;
        engaged = false;
        deferEngage = false;
        engageRequested = false;
        engageReason = null;
        guarded.clear();
    }

    // ==================== 2.6.7：现场恢复流（独立于会话生命周期） ====================

    private static ServerPlayer restorePlayer;
    private static ServerLevel restoreLevel;
    private static Vec3 restoreCenter;
    private static int restoreRadius;
    private static final Deque<ChunkPos> restoreQueue = new ArrayDeque<>();
    private static final Set<ChunkPos> restoreGuard = new HashSet<>();
    /**
     * 2.8.3 plot1 渲染修复（回主世界「一排排切走」）：
     * 旧值 4 块/tick、按 Z 扫描线顺序恢复 → 切镜期间 169 块要 ~2s 逐排翻回真实地形，
     * 肉眼看是「一排排切走」。这里提到 64 块/tick（169 块约 3 tick ≈ 0.15s 完成，
     * 视觉上接近一帧切镜），并在 {@link #finish} 里把恢复队列改为「离场景中心近→远」
     * 排序，让镜头焦点一带最先复原、边缘随后，配合一镜到底无门控。
     * 一次性洪峰约数百 KB，仅此一次，演出节点网络可接受；区块未就绪仍走重试。
     */
    private static final int RESTORE_CHUNKS_PER_TICK = 64;
    /** 区块就绪重试上限（防未加载区块无限重排队）。 */
    private static final int RESTORE_MAX_RETRY = 200;
    /** 恢复流整体超时（服务器 tick 数，30s）。 */
    private static long restoreDeadlineTick;

    private static void tickRestore() {
        if (restorePlayer == null) {
            return;
        }
        if (restorePlayer.hasDisconnected() || restoreLevel == null) {
            clearRestore("player offline");
            return;
        }
        // 30s 超时兜底：个别区块始终无法就绪时放弃，释放 force-load 不泄漏。
        long now = restoreLevel.getServer() != null ? restoreLevel.getServer().getTickCount() : 0L;
        if (restoreDeadlineTick == 0L) {
            restoreDeadlineTick = now + 600L;
        }
        if (now > restoreDeadlineTick) {
            clearRestore("timeout");
            return;
        }
        try {
            CutsceneChunkGuard.forceAround(restoreLevel, restoreCenter, restoreRadius + 1, restoreGuard);
        } catch (Throwable ignored) {
        }
        int budget = RESTORE_CHUNKS_PER_TICK;
        Iterator<ChunkPos> it = restoreQueue.iterator();
        int retry = 0;
        while (it.hasNext() && budget > 0) {
            ChunkPos cp = it.next();
            ChunkAccess ca = restoreLevel.getChunkSource().getChunkNow(cp.x, cp.z);
            if (!(ca instanceof LevelChunk chunk)) {
                // 尚未就绪：先跳过，稍后重试（区块可能仍在异步加载）。
                if (++retry > RESTORE_MAX_RETRY) {
                    it.remove();
                }
                continue;
            }
            it.remove();
            if (sendChunk(restorePlayer, cp, chunk, true)) {
                budget--;
            }
        }
        if (restoreQueue.isEmpty()) {
            clearRestore("done");
        }
    }

    private static void clearRestore(String why) {
        if (restoreLevel != null && !restoreGuard.isEmpty()) {
            try {
                CutsceneChunkGuard.release(restoreLevel, restoreGuard);
            } catch (Throwable t) {
                LOGGER.warn("[shadoww][server] release restore guard failed: {}", t.toString());
            }
        }
        restoreQueue.clear();
        restoreGuard.clear();
        restoreDeadlineTick = 0L;
        LOGGER.info("[shadoww][server] restore {} (player={})", why,
                restorePlayer != null ? restorePlayer.getName().getString() : "null");
        restorePlayer = null;
        restoreLevel = null;
        restoreCenter = null;
    }
}
