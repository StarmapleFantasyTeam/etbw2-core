package sfmod.etbw2.narrative.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.cutscene.CgSharedParams;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.ModSounds;
import sfmod.etbw2.narrative.cutscene.Plot2Lines;
import sfmod.etbw2.narrative.cutscene.Plot2Timeline;
import sfmod.etbw2.narrative.network.CutsceneSkipPacket;
import sfmod.etbw2.narrative.network.NarrativePackets;
import sfmod.etbw2.narrative.network.CutsceneClientFinishedPacket;
import sfmod.etbw2.narrative.network.Plot2CutsceneStartPacket;

import javax.annotation.Nullable;
import java.util.List;

/**
 * plot2cg（灾变 · cataclysm）客户端演出驱动：以收到 {@link Plot2CutsceneStartPacket} 的时刻为 0 点，
 * 驱动确定性时间轴（主题曲《古老的诅咒剧情插曲》+ 五语言对白 / 多机位分镜硬切 / 中段黑场转场 / 跳过）。
 *
 * <p>运镜为<b>函数式机位</b>：每个分镜段按服务端下发的实体 id 实时取景（沙漠巨龙、被右键的暗影行者 NPC、
 * 尸壳、远古遗魂、遗忘宝珠、诅咒之线、光之水晶），逐帧跟踪其世界坐标做电影化拍摄——这正是
 * 「中途多次切换玩家 ↔ 暗影行者多机位特写」的实现方式。机位基准稳定不抖，绝不低于地面由
 * {@link CutsceneCameraController} 统一钳制。</p>
 *
 * <p>2.2.8 飞龙盘旋段（[3]~[5]）：采用「<b>固定机位 + 镜头视角追龙</b>」的电影级 pan——机位钉在
 * 盘旋圈外（距中心 ~15 格、抬高 5 格）只做极小幅漂移，注视点逐帧对准龙的实体实时位置；
 * 龙在画面里飞、镜头转着跟，而非旧版「机位随龙绕圈等距移动、镜头朝固定方向」的甩镜效果。</p>
 *
 * <p>本段剧情<b>无章节标题卡</b>。主题曲在 {@link Plot2Timeline#FADE_START} 处随渐黑收尾。测试模式
 * （{@code /etbw2 play_cg plot2cg}）以当前坐标播放整套演出，长按空格结束。</p>
 */
@OnlyIn(Dist.CLIENT)
public final class Plot2CutsceneClient {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);
    private static final Minecraft MC = Minecraft.getInstance();

    /** 会话视图（供覆盖层 / 输入锁 / 镜头控制器查询）。 */
    public static final CutsceneSession SESSION = new CutsceneSession() {
        @Override
        public boolean isActive() {
            return active;
        }

        @Override
        public double elapsedSeconds() {
            return Plot2CutsceneClient.elapsedSeconds();
        }

        @Override
        public boolean isHintVisible() {
            return Plot2CutsceneClient.hintVisible;
        }

        @Override
        public float hintAlpha() {
            return Plot2CutsceneClient.hintAlpha;
        }

        @Override
        public float holdProgress() {
            return Plot2CutsceneClient.holdProgress;
        }

        @Override
        public double restoreAt() {
            return Plot2Timeline.RESTORE;
        }

        @Override
        public double fadeStartAt() {
            return Plot2Timeline.FADE_START;
        }

        @Override
        public double fullBlackAt() {
            return Plot2Timeline.FULL_BLACK;
        }

        @Override
        public double endAt() {
            return Plot2Timeline.TOTAL;
        }

        @Override
        public double skipLockAt() {
            return Plot2Timeline.SKIP_LOCK;
        }

        @Override
        public double blackoutAt() {
            return Plot2Timeline.BLACKOUT_AT;
        }

        @Override
        public double blackoutFullAt() {
            return Plot2Timeline.CHAMBER_REVEAL;
        }

        @Override
        public double blackoutEndAt() {
            return Plot2Timeline.BLACKOUT_END;
        }

        @Override
        public CutsceneSession.CameraPose cameraPose(double t) {
            return Plot2CutsceneClient.cameraPose(t);
        }

        @Override
        public boolean isTestMode() {
            return testMode;
        }
    };

    // ---- v1.8.6 传送区块就绪门（2.2.7 补全）：服务端传送后黑幕保持到客户端区块真正
    //      到达（渲染距离内全就绪），杜绝「传送过去对着虚空慢慢加载」；
    //      v1.8.6b 改为进度停滞判定（20s 无变化放行）替代固定超时。 ----
    private static final long TRANSFER_GATE_MIN_MS = 1200L;
    /**
     * v1.8.6b：进度停滞判定——区块加载进度 20 秒无变化即强制放行（进度一旦恢复变化，
     * 停滞计时立即重置，下次停滞重新计时）。弱设备整体加载可以超过 20s，只要还在持续推进就不放行。
     */
    private static final long TRANSFER_GATE_STALL_MS = 20000L;
    private static Vec3 transferGatePos = Vec3.ZERO;
    private static long transferGateStartMillis;
    private static boolean transferGateBlack;
    private static boolean transferGateOpen;
    private static float transferGateAlpha;
    /** v1.8.6b：上一次采样到的已到区块数（-1 = 尚未采样）。 */
    private static int transferGateProgress = -1;
    /** v1.8.6b：进度最后一次发生变化的时间戳（停滞计时起点）。 */
    private static long transferGateProgressMillis;
    @Nullable
    private static Vec3 lastPlayerPos;

    private static volatile boolean active;
    private static boolean testMode;
    private static long startNanos;
    private static int cameraEntityId = -1;
    /** 入场朝向（弧度，锁定为整场运镜的前向基准 F）。 */
    private static float entryYaw;
    private static boolean cameraWarned;
    private static boolean restored;
    private static boolean finished;
    /** 预布置阶段（黑屏 + 「剧情加载中」），尚未进入正式时间轴。 */
    private static boolean preloading;

    // ---- 舞台实体 id（服务端 Plot2Stage 生成并下发）----
    private static int npcId = -1;
    private static int dragonId = -1;
    private static int huskId = -1;
    private static int remnantId = -1;
    private static int orbId = -1;
    private static int threadId = -1;
    private static int lightCrystalId = -1;

    // ---- v1.5.7 远端舞台锚点（服务端定位的真实结构旁地表；玩家不传送，机位基于锚点取景）----
    private static Vec3 stageAnchor = Vec3.ZERO;    // 诅咒金字塔旁
    private static Vec3 prisonAnchor = Vec3.ZERO;   // 寒苦监牢旁

    /** 前向 F / 右向 R（由入场朝向锁定，整场机位基准）。 */
    private static Vec3 fwd = Vec3.ZERO;
    private static Vec3 right = Vec3.ZERO;
    private static Vec3 playerRef = Vec3.ZERO;

    @Nullable
    private static CutsceneThemeInstance themeInstance;
    private static boolean themeStopped;

    // ---- 跳过提示 / 长按 ----
    private static boolean hintVisible;
    private static long hintShownAtMillis;
    private static float hintAlpha;
    private static boolean holding;
    private static long holdStartMillis;
    private static float holdProgress;

    private Plot2CutsceneClient() {
    }

    // ==================== 开始 / 中止 ====================

    public static void onStart(Plot2CutsceneStartPacket packet) {
        active = true;
        testMode = packet.testMode();
        finished = false;
        restored = false;
        preloading = false;
        themeStopped = false;
        transferGateBlack = false;
        transferGateOpen = false;
        transferGateAlpha = 0.0F;
        lastPlayerPos = null;
        cameraEntityId = packet.cameraEntityId();
        entryYaw = packet.entryYaw();
        npcId = packet.npcId();
        dragonId = packet.dragonId();
        huskId = packet.huskId();
        remnantId = packet.remnantId();
        orbId = packet.orbId();
        threadId = packet.threadId();
        lightCrystalId = packet.lightCrystalId();
        stageAnchor = new Vec3(packet.stageX(), packet.stageY(), packet.stageZ());
        prisonAnchor = new Vec3(packet.prisonX(), packet.prisonY(), packet.prisonZ());
        startNanos = CutsceneClock.nowNanos();
        computeBasis();
        showHint();
        CutsceneSubtitleClient.beginSuppression(packet.suppressSeconds());
        startTheme();
        try {
            CutsceneSubtitleClient.registerAllStyles();
            if (CutsceneSubtitleClient.isBackendAvailable()) {
                CutsceneSubtitleClient.terminateOwned();
                // 预布置阶段服务端已生成远古遗魂，BOSS 台词包可能先于本包到达；
                // 这里再清一次，避免残留的 etbw2_boss_dialogue 与剧情字幕重叠。
                CutsceneSubtitleClient.terminateTypes(CutsceneSubtitleClient.TYPE_BOSS_DIALOGUE);
                SrtSubtitleLoader.trigger("cg_plot2", "dialogue", CutsceneSubtitleClient.TYPE_DIALOGUE, Plot2Lines::dialogueTable);
            } else {
                LOGGER.warn("[plot2cg] cinematic_subtitles missing — cutscene subtitles unavailable");
            }
        } catch (Throwable t) {
            LOGGER.warn("[plot2cg] subtitle trigger failed: {}", t.toString());
        }
        LOGGER.info("[plot2cg] client cutscene started (camera={}, test={})", cameraEntityId, testMode);
    }

    /** 兼容旧测试入口（无舞台实体 id 时退化为仅玩家机位，仅供兜底；锚点=玩家当前位置）。 */
    public static void onTestStart(int cameraEntityId, int suppressSeconds, float entryYaw) {
        Vec3 p = (MC.player != null) ? MC.player.position() : Vec3.ZERO;
        onStart(new Plot2CutsceneStartPacket(cameraEntityId, suppressSeconds, entryYaw,
                -1, -1, -1, -1, -1, -1, -1, true,
                p.x, p.y, p.z, p.x, p.y, p.z));
    }

    /** 服务端进入预布置阶段（黑屏 + 「剧情加载中」），与 plot1cg 同构。 */
    public static void onPreload() {
        active = false;
        preloading = true;
        finished = false;
        restored = false;
        LOGGER.info("[plot2cg] preload stage entered (waiting for stage placement)");
    }

    /** 是否处于预布置阶段（供覆盖层渲染黑屏 + 加载提示）。 */
    public static boolean isPreloading() {
        return preloading;
    }

    /** 服务端中止（玩家死亡/掉线等）：立即还原。 */
    public static void onAbort() {
        if (!active) {
            return;
        }
        LOGGER.info("[plot2cg] client cutscene aborted by server");
        teardown();
    }

    private static void teardown() {
        active = false;
        holding = false;
        holdProgress = 0;
        hintVisible = false;
        preloading = false;
        transferGateBlack = false;
        transferGateOpen = false;
        transferGateAlpha = 0.0F;
        lastPlayerPos = null;
        stopTheme();
        CutsceneSubtitleClient.terminateTypes(
                CutsceneSubtitleClient.TYPE_DIALOGUE, CutsceneSubtitleClient.TYPE_BOSS_DIALOGUE);
        releaseCamera();
    }

    private static void showHint() {
        hintVisible = true;
        hintShownAtMillis = CutsceneClock.nowMillis();
        hintAlpha = 0.0F;
        holding = false;
        holdProgress = 0;
    }

    // ==================== 每客户端 tick ====================

    public static void tick() {
        if (!active) {
            return;
        }
        double t = elapsedSeconds();
        if (MC.player == null || !MC.player.isAlive() || MC.level == null) {
            onAbort();
            return;
        }

        // —— v1.8.6：检测服务端传送（位置突变）→ 开启区块就绪门，黑幕保持到区块真正到达 ——
        if (MC.player != null) {
            Vec3 nowPos = MC.player.position();
            if (lastPlayerPos != null && !transferGateOpen
                    && nowPos.distanceTo(lastPlayerPos) > 32.0) {
                transferGatePos = nowPos;
                transferGateStartMillis = CutsceneClock.nowMillis();
                transferGateBlack = true;
                transferGateOpen = false;
                transferGateProgress = -1;
                transferGateProgressMillis = transferGateStartMillis;
                LOGGER.info("[plot2cg] transfer detected — chunk gate engaged at {}", nowPos);
            }
            lastPlayerPos = nowPos;
        }
        tickTransferGate();

        // —— 相机跟随（服务端盔甲架锚点；机位由 cameraPose 计算）——
        if (!restored && cameraEntityId >= 0) {
            Entity cam = MC.level.getEntity(cameraEntityId);
            if (cam != null && MC.getCameraEntity() != cam) {
                MC.setCameraEntity(cam);
            } else if (cam == null && !cameraWarned && t < Plot2Timeline.FADE_START) {
                cameraWarned = true;
                LOGGER.warn("[plot2cg] camera entity not found; staying on player camera");
            }
        }

        // —— 主题曲随渐黑收尾（FADE_START 处停止）——
        if (!themeStopped && t >= Plot2Timeline.FADE_START) {
            stopTheme();
            themeStopped = true;
        }

        if (holding) {
            hintVisible = true;
        } else if (hintVisible
                && CutsceneClock.nowMillis() - hintShownAtMillis > Plot2Timeline.HINT_VISIBLE_SECONDS * 1000L) {
            hintVisible = false;
        }
        float alphaTarget = hintVisible ? 1.0F : 0.0F;
        hintAlpha += (alphaTarget - hintAlpha) * 0.2F;
        if (Math.abs(alphaTarget - hintAlpha) < 1.0E-3F) {
            hintAlpha = alphaTarget;
        }

        handleSkipInput(t);

        if (!restored && t >= Plot2Timeline.RESTORE) {
            restored = true;
            finished = true;   // v1.8.7：自然结束同样在转场起点关闭跳过（渐亮/收黑边不属于剧情内部画面）
            releaseCamera();
            LOGGER.info("[plot2cg] controls restored");
        }

        if (t >= Plot2Timeline.TOTAL + 2.0) {
            stopTheme();                              // 2.2.7：播完即停剧情配乐（RECORDS 独立声道，幂等）
            CutsceneSubtitleClient.endSuppression();  // 2.2.7：结束即清压制余量，外部 BGM 恢复
            active = false;
            // v1.8.2：自然播完主动通知服务端回收运镜测试会话，
            // 避免「画面已恢复但仍判定演出进行中、新 CG 触发不了」的残留。
            NarrativePackets.INSTANCE.sendToServer(
                    new CutsceneClientFinishedPacket(Etbw2Narrative.CG_PLOT2));
            LOGGER.info("[plot2cg] client cutscene finished");
        }
    }

    // ==================== v1.8.6 传送区块就绪门 ====================

    private static void tickTransferGate() {
        if (transferGateBlack && !transferGateOpen) {
            long now = CutsceneClock.nowMillis();
            long held = now - transferGateStartMillis;
            int r = transferGateRadius();
            int total = (2 * r + 1) * (2 * r + 1);
            int loaded = loadedChunksAround(transferGatePos);
            // v1.8.6b：进度采样——进度变化即重置停滞计时；停滞 20s 强制放行
            if (loaded != transferGateProgress) {
                transferGateProgress = loaded;
                transferGateProgressMillis = now;
            }
            boolean ready = loaded >= total;
            boolean stalled = now - transferGateProgressMillis >= TRANSFER_GATE_STALL_MS;
            if (held >= TRANSFER_GATE_MIN_MS && ready) {
                transferGateOpen = true;
                transferGateBlack = false;
                LOGGER.info("[plot2cg] chunk gate open after {} ms ({}/{} chunks)", held, loaded, total);
            } else if (stalled) {
                transferGateOpen = true;
                transferGateBlack = false;
                LOGGER.warn("[plot2cg] chunk gate STALLED {} ms without progress at {}/{} chunks — releasing anyway",
                        now - transferGateProgressMillis, loaded, total);
            }
        }
        float target = transferGateBlack ? 1.0F : 0.0F;
        transferGateAlpha += (target - transferGateAlpha) * 0.25F;
        if (Math.abs(target - transferGateAlpha) < 0.01F) {
            transferGateAlpha = target;
        }
    }

    /** 门控半径：玩家渲染距离（上限 8 区块）。 */
    private static int transferGateRadius() {
        return Math.min(MC.options.renderDistance().get(), 8);
    }

    /**
     * 目标点周围渲染距离内（上限 8 区块）已到达客户端的区块数。
     * v1.8.6b 由「是否全部就绪」改为返回计数，以支持进度停滞判定。
     */
    private static int loadedChunksAround(Vec3 pos) {
        if (MC.level == null) {
            return 0;
        }
        int r = transferGateRadius();
        int cx = Mth.floor(pos.x) >> 4;
        int cz = Mth.floor(pos.z) >> 4;
        int n = 0;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (MC.level.hasChunk(cx + dx, cz + dz)) {
                    n++;
                }
            }
        }
        return n;
    }

    /** 传送区块就绪门黑幕透明度（0~1，供覆盖层渲染；&gt;0 时全屏压黑 + 「剧情加载中」）。 */
    public static float transferGateAlpha() {
        return active ? transferGateAlpha : 0.0F;
    }

    // ==================== 跳过 ====================

    private static void handleSkipInput(double t) {
        if (finished || (!testMode && t >= Plot2Timeline.SKIP_LOCK) || t < 0.5) {
            holding = false;
            holdProgress = 0;
            return;
        }
        boolean down = InputConstants.isKeyDown(MC.getWindow().getWindow(), GLFW.GLFW_KEY_SPACE);
        long now = CutsceneClock.nowMillis();
        if (down && !holding) {
            holding = true;
            holdStartMillis = now;
            if (!hintVisible) {
                showHint();
            }
        }
        if (!down && holding) {
            holding = false;
            hintVisible = false;
        }
        holdProgress = holding
                ? (float) Math.min(1.0, (now - holdStartMillis) / (CgSharedParams.SKIP_HOLD_SECONDS * 1000))
                : 0.0F;
        if (holdProgress >= 1.0F) {
            doSkip();
        }
    }

    private static void doSkip() {
        LOGGER.info("[plot2cg] skip: {}", testMode ? "restore transition (test)" : "restore transition");
        holding = false;
        holdProgress = 0;
        hintVisible = false;
        transferGateBlack = false;
        transferGateOpen = true;
        lastPlayerPos = null;
        finished = true;   // v1.8.7：跳过触发瞬间立即禁用（渐亮转场期间不再响应空格）
        NarrativePackets.INSTANCE.sendToServer(new CutsceneSkipPacket());
        CutsceneSubtitleClient.terminateTypes(CutsceneSubtitleClient.TYPE_DIALOGUE);
        // 2.2.7：全模式统一退出过渡 —— 测试模式跳过不再瞬间 teardown（那样 active=false、
        // 覆盖层会话消失，「瞬黑→渐亮→收黑边」根本没机会渲染）。改为与正式模式一致地
        // 跳到 SKIP_TARGET(=RESTORE，渐亮起点)：覆盖层当帧全黑 → 1s 渐亮 + 同步收黑边，
        // RESTORE 门控同时移除相机锚点 / 切回玩家视角 / 恢复 UI 与自主操作。
        // finished=true 立即禁用长按空格跳过（按住中也会被中断）并让提示渐隐。
        // 服务端仍由 CutsceneSkipPacket 当帧回收会话、还原世界（时间 / 暗影之日）。
        stopTheme();                              // 2.2.7：跳过即停剧情配乐
        CutsceneSubtitleClient.endSuppression();  // 2.2.7：跳过即清压制余量，外部 BGM 恢复
        startNanos = CutsceneClock.nowNanos() - (long) (Plot2Timeline.SKIP_TARGET * 1.0E9);
    }

    // ==================== 状态查询 ====================

    public static boolean isActive() {
        return active;
    }

    public static boolean isTestMode() {
        return testMode;
    }

    public static boolean locksInput() {
        return active && elapsedSeconds() < Plot2Timeline.RESTORE;
    }

    public static boolean isHintVisible() {
        return hintVisible;
    }

    public static float hintAlpha() {
        return hintAlpha;
    }

    public static float holdProgress() {
        return holdProgress;
    }

    public static double elapsedSeconds() {
        return active ? (CutsceneClock.nowNanos() - startNanos) / 1.0E9 : 0.0;
    }

    private static void releaseCamera() {
        if (MC.player != null && MC.getCameraEntity() != MC.player) {
            MC.setCameraEntity(MC.player);
        }
    }

    private static void startTheme() {
        stopTheme();
        try {
            themeInstance = new CutsceneThemeInstance(ModSounds.PLOT2_THEME_SONG.get());
            MC.getSoundManager().play(themeInstance);
            LOGGER.info("[plot2cg] theme song started");
        } catch (Throwable th) {
            LOGGER.warn("[plot2cg] theme song failed to start: {}", th.toString());
        }
    }

    private static void stopTheme() {
        if (themeInstance != null) {
            try {
                MC.getSoundManager().stop(themeInstance);
            } catch (Throwable ignored) {
            }
            themeInstance = null;
        }
    }

    // ==================== 函数式机位（实时跟踪实体） ====================

    private static void computeBasis() {
        fwd = new Vec3(-Math.sin(entryYaw), 0, Math.cos(entryYaw));
        right = new Vec3(-fwd.z, 0, fwd.x);
        playerRef = (MC.player != null) ? MC.player.position() : Vec3.ZERO;
    }

    /** 当前时间轴对应的机位（多机位分镜：段间硬切，段内按实体实时取景）。
     *  v1.5.7 远端舞台：[1] 对话段拍真实玩家与 NPC（触发点）；[2] 起机位基于服务端下发的
     *  诅咒金字塔舞台锚点（实体实时位置优先）；[20]/[21] 彩蛋段基于寒苦监牢锚点。 */
    @Nullable
    public static CutsceneSession.CameraPose cameraPose(double t) {
        LocalPlayer player = MC.player;
        if (player == null || MC.level == null) {
            return null;
        }
        // 相机惰性接管：每帧若相机尚未绑定到占位实体（或包顺序导致实体晚到），重新绑定。
        // v1.6.0：占位实体始终随玩家传送而移动，必在跟踪范围内，绑定稳定。
        tryCameraEntity();
        Vec3 F = fwd;
        Vec3 R = right;
        Vec3 A = stageAnchor;

        Vec3 pEye = player.position().add(0, 1.4, 0);
        Vec3 npc = ePos(npcId, player.position().add(F.scale(3.0)));
        Vec3 npcEye = npc.add(0, 1.4, 0);
        // 固定盘旋中心（与服务端 startOrbit 中心 / 龙脚约 up*4 对齐）——仅用作机位锚点基准。
        // 2.2.8 飞龙段：机位固定在此中心外侧、只极小幅漂移；注视点逐帧取龙实体实时坐标，
        // 由「镜头 pan 追龙」替代旧版「机位随龙绕圈等距移动」，龙在画面里飞、背景不甩动。
        Vec3 orbitC = A.add(F.scale(16.0)).add(0, 4.0, 0);
        Vec3 hk = ePos(huskId, A.add(F.scale(16.0)).add(R.scale(4.0)));
        Vec3 hkEye = hk.add(0, 1.2, 0);
        Vec3 rm = ePos(remnantId, A.add(F.scale(16.0)).add(0, 1.6, 0));
        Vec3 rmEye = rm.add(0, 1.4, 0);
        Vec3 orb = ePos(orbId, A.add(F.scale(16.0)).add(R.scale(5.5)).add(0, 1.2, 0));
        Vec3 orbEye = orb.add(0, 0.6, 0);
        Vec3 th = ePos(threadId, hk.add(0, 1.0, 0));
        Vec3 thEye = th.add(0, 0.4, 0);
        Vec3 lc = ePos(lightCrystalId, A.add(F.scale(9.0)).add(0, 1.2, 0));
        // 寒苦监牢彩蛋锚点（服务端定位的真实监牢旁地表 + 墓碑）
        Vec3 prison = prisonAnchor;
        Vec3 tomb = prisonAnchor.add(0, 1.2, 0);

        // [1] 00:00–00:13 建立：玩家与暗影行者对话过肩（暖金沙海），缓慢推近
        if (t < Plot2Timeline.N1_END) {
            double p = clamp01(t / Plot2Timeline.N1_END);
            Vec3 behind = dir(player.position(), npc);
            return pose(pEye.add(behind.scale(0.6 - 0.2 * p)).add(R.scale(-0.5)), npcEye.add(0, 0.1 * p, 0));
        }
        // [2] 00:13–00:20 金字塔内景：石棺 + 光之水晶
        if (t < Plot2Timeline.N2_END) {
            return pose(at(lc, F, R, -1.5, 1.6, 2.0), lc.add(0, 0.4, 0));
        }
        // 2.2.8 [3]~[5] 飞龙跟拍（电影级 pan）：机位固定在盘旋范围外侧、只做极小幅漂移，
        // 注视点逐帧取龙实体实时位置 —— 龙在盘旋，是「镜头（视角）追着龙转」，而机位绝不
        // 随龙坐标绕圈/等距移动（那会把龙钉在画面中央、背景乱转，正是要避免的旧效果）。
        // 机位取「盘旋范围外侧 2.5 格」：盘旋范围按龙翼展半幅 ~12.5 格 + 余量 2.5 = 15 格，
        // 抬升 CAM_LIFT=5 格。若你指的是盘旋轨道半径 5 格外 2.5 格（=7.5），把 CAM_DISTANCE
        // 改成 7.5 即可；但那个距离对 ~25 格翼展的龙过近，翼尖容易扫过镜头穿模。
        // camAnchor 只依赖固定盘旋中心/入场基向量，与 dragonPos 完全无关 → 机位稳定不晃。
        final double CAM_DISTANCE = 15.0;
        final double CAM_LIFT = 5.0;
        Vec3 dragonPos = ePos(dragonId, orbitC);              // 龙脚实时坐标（实体缺失时退回盘旋中心）
        Vec3 dragonFocus = dragonPos.add(0, 2.0, 0);          // 注视龙身中心（脚上方 ~2 格）
        Vec3 camAnchor = at(orbitC, F, R, -CAM_DISTANCE, CAM_LIFT, 2.0); // 固定机位基准（玩家侧、略偏右）

        // [3] 19.71–27.74 低空盘旋：机位几乎不动（横向 ≤0.6 格极缓漂移），镜头 pan 追龙
        if (t < Plot2Timeline.N3_END) {
            double p = clamp01((t - Plot2Timeline.N2_END) / (Plot2Timeline.N3_END - Plot2Timeline.N2_END));
            return pose(camAnchor.add(R.scale(-0.6 * p)), dragonFocus);
        }
        // [4] 27.74–37.96 俯冲诅咒潮（变异爆发）：机位微推 ≤0.8 格，镜头继续追龙
        if (t < Plot2Timeline.N4_END) {
            double p = clamp01((t - Plot2Timeline.N3_END) / (Plot2Timeline.N4_END - Plot2Timeline.N3_END));
            return pose(camAnchor.add(F.scale(0.8 * p)), dragonFocus);
        }
        // [5] 37.96–55.52 巨龙降落沉睡：机位微沉 ≤0.6 格，镜头继续追龙（含降落下移）
        if (t < Plot2Timeline.N5_END) {
            double p = clamp01((t - Plot2Timeline.N4_END) / (Plot2Timeline.N5_END - Plot2Timeline.N4_END));
            return pose(camAnchor.add(0, -0.6 * p, 0), dragonFocus);
        }
        // [6] 00:56–01:00 黑屏转场 → 地底遗魂空间（全黑，机位就位）
        if (t < Plot2Timeline.N6_END) {
            return pose(at(rm, F, R, -6.0, 1.4, 0.0), rmEye);
        }
        // [7] 01:00–01:11 远古遗魂正面近景，缓推 3.0 格
        if (t < Plot2Timeline.N7_END) {
            double p = clamp01((t - Plot2Timeline.N6_END) / (Plot2Timeline.N7_END - Plot2Timeline.N6_END));
            double back = 6.0 - 3.0 * p;
            return pose(at(rm, F, R, -back, 1.0 + 0.3 * p, 0.0), rmEye);
        }
        // [8] 01:11–01:18 尸壳击杀演示（由舞台镜头拍摄，玩家本体不参与）
        if (t < Plot2Timeline.N8_END) {
            return pose(at(hk, F, R, -3.5, 1.6, -1.0), hkEye);
        }
        // [9] 01:18–01:22 诅咒之线掉落物特写（无台词）
        if (t < Plot2Timeline.N9_END) {
            return pose(at(th, F, R, -1.5, 0.8, 0.0), thEye);
        }
        // [10] 01:22–01:34 蒙太奇：发掘遗忘宝珠 → 宝珠与诅咒之线合举
        if (t < Plot2Timeline.N10_END) {
            double p = clamp01((t - Plot2Timeline.N9_END) / (Plot2Timeline.N10_END - Plot2Timeline.N9_END));
            if (p < 0.45) {
                return pose(at(orb, F, R, -2.0, 1.2, 1.2), orbEye);
            }
            return pose(at(orb, F, R, -5.0, 1.8, 0.0), thEye);
        }
        // [11] 01:34–01:41 项链嵌入遗魂残躯，法老怒吼（苏醒）
        if (t < Plot2Timeline.N11_END) {
            double p = clamp01((t - Plot2Timeline.N10_END) / (Plot2Timeline.N11_END - Plot2Timeline.N10_END));
            return pose(at(rm, F, R, -4.0 - 1.5 * p, 1.2 + 0.6 * p, 0.0), rmEye.add(0, 0.4 * p, 0));
        }
        // [12] 01:41–01:54 低角仰拍：遗魂头戴黄金头饰，无翼亡灵之躯缓缓直立
        if (t < Plot2Timeline.N12_END) {
            double p = clamp01((t - Plot2Timeline.N11_END) / (Plot2Timeline.N12_END - Plot2Timeline.N11_END));
            return pose(at(rm, F, R, -4.5, -0.6 + 1.6 * p, 1.5), rm.add(0, 1.8 + 0.6 * p, 0));
        }
        // [16] 01:54–02:09 遗魂盘踞，镜头缓慢环绕
        if (t < Plot2Timeline.N16_END) {
            double p = clamp01((t - Plot2Timeline.N12_END) / (Plot2Timeline.N16_END - Plot2Timeline.N12_END));
            double ang = p * Math.PI; // 半圈环绕
            Vec3 offset = new Vec3(Math.sin(ang) * 5.5, 1.6 + 0.4 * Math.sin(ang), Math.cos(ang) * 5.5);
            return pose(rm.add(offset), rm.add(0, 1.4, 0));
        }
        // [17] 02:09–02:22 拉远，遗魂俯视，画面渐暗
        if (t < Plot2Timeline.N17_END) {
            double p = clamp01((t - Plot2Timeline.N16_END) / (Plot2Timeline.N17_END - Plot2Timeline.N16_END));
            return pose(at(rm, F, R, -5.0 - 4.0 * p, 3.0 + 1.0 * p, 0.0), rm.add(0, 1.6, 0));
        }
        // [18] 02:22–02:34 推近遗骸下紫黑暗影裂隙
        if (t < Plot2Timeline.N18_END) {
            double p = clamp01((t - Plot2Timeline.N17_END) / (Plot2Timeline.N18_END - Plot2Timeline.N17_END));
            return pose(at(rm, F, R, -2.5 - 2.0 * p, 0.2 + 0.2 * p, 1.5), rm.add(0, 0.0, 0));
        }
        // [19] 02:34–02:51 沙面低沉共鸣，渐隐至黑
        if (t < Plot2Timeline.N19_END) {
            return pose(at(rm, F, R, -4.0, 1.2, 2.0), rm.add(0, 1.0, 0));
        }
        // [20] 02:51–02:57 冷蓝紫：风雪冻原，穿廊推进至寒苦监牢
        if (t < Plot2Timeline.N20_END) {
            double p = clamp01((t - Plot2Timeline.N19_END) / (Plot2Timeline.N20_END - Plot2Timeline.N19_END));
            return pose(prison.add(F.scale(-7.0 - 2.0 * p)).add(R.scale(2.0)).add(0, 1.8, 0), prison);
        }
        // [21] 02:57–03:04 被诅咒墓碑裂缝蔓延紫暗，定格切黑
        if (t < Plot2Timeline.N21_END) {
            double p = clamp01((t - Plot2Timeline.N20_END) / (Plot2Timeline.N21_END - Plot2Timeline.N20_END));
            return pose(at(tomb, F, R, -4.0 + 0.6 * p, 0.6, 0.0), tomb.add(0, 0.6, 0));
        }
        return null;
    }

    // ==================== 取景助手 ====================

    private static Vec3 ePos(int id, Vec3 fallback) {
        if (MC.level != null && id >= 0) {
            Entity e = MC.level.getEntity(id);
            if (e != null) {
                return e.position();
            }
        }
        return fallback;
    }

    /** 惰性把渲染相机绑定到服务端占位实体（包顺序导致实体晚到时每帧重试；成功一次即稳定）。 */
    private static void tryCameraEntity() {
        if (cameraEntityId < 0 || MC.level == null) {
            return;
        }
        Entity target = MC.level.getEntity(cameraEntityId);
        if (target == null) {
            return;
        }
        if (MC.cameraEntity != target) {
            try {
                MC.setCameraEntity(target);
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * 当前分镜是否应隐藏本地玩家渲染（v1.6.0：玩家真实传送到场景后，仅「玩家在场的镜头」才显示本体，
     * 其余（舞台/监牢演出）隐藏，杜绝画面里出现「站在场景中的玩家模型」破坏运镜）。
     * 对话段 [1]（t<N1_END）与收尾（t>=RESTORE，已传回触发点）显示玩家；中段全程隐藏。
     */
    public static boolean playerHiddenNow() {
        if (!active || preloading) {
            return false;
        }
        double t = (CutsceneClock.nowNanos() - startNanos) / 1_000_000_000.0;
        return t >= Plot2Timeline.N1_END && t < Plot2Timeline.RESTORE;
    }

    private static Vec3 at(Vec3 base, Vec3 F, Vec3 R, double fx, double fy, double fz) {
        return base.add(F.scale(fx)).add(R.scale(fz)).add(0, fy, 0);
    }

    private static Vec3 dir(Vec3 from, Vec3 to) {
        Vec3 d = to.subtract(from);
        double len = d.length();
        return len > 1.0E-5 ? d.scale(1.0 / len) : fwd;
    }

    private static double clamp01(double v) {
        return Math.max(0.0, Math.min(1.0, v));
    }

    private static CutsceneSession.CameraPose pose(Vec3 pos, Vec3 look) {
        return new CutsceneSession.CameraPose(pos, look);
    }
}
