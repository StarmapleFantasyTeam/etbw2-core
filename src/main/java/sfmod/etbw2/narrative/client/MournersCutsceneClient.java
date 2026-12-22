package sfmod.etbw2.narrative.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.cutscene.CgSharedParams;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.cutscene.MournersLines;
import sfmod.etbw2.narrative.cutscene.MournersTimeline;
import sfmod.etbw2.narrative.network.CutsceneSkipPacket;
import sfmod.etbw2.narrative.network.CutsceneClientFinishedPacket;
import sfmod.etbw2.narrative.network.NarrativePackets;

import javax.annotation.Nullable;

/**
 * 悼亡者时间扭曲出场（{@code mourners_boss_spawn}，v3 #16）测试模式客户端演出驱动。
 *
 * <p><b>仅为测试模式演示</b>（{@code /etbw2 play_cg mourners_boss_spawn}）：击杀毁灭者瞬间
 * 直切 → 时间加速到次日正午 6000 tick（服务端驱动世界时间 + 暗影之日）→ 毁灭者散发暗紫
 * 光束 → 爆炸替换成悼亡者 → 白闪 → 白幕渐隐 → BOSS 名幕（同框、机位压低仰视、停留 3 秒）。
 * 全程无对白、纯视觉；演完立即 {@code /kill} 演示悼亡者便于反复调试。正式触发链仅预留、
 * 当前不实装（状态保持 {@code ~}）。</p>
 *
 * <p>会话框架复用 {@link CutsceneSession} 统一查询面（覆盖层 / 输入锁 / 镜头控制器 /
 * 音乐守卫自动接管），与占位镜互斥但独立，不影响其余占位 CG。</p>
 */
@OnlyIn(Dist.CLIENT)
public final class MournersCutsceneClient {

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
            return MournersCutsceneClient.elapsedSeconds();
        }

        @Override
        public boolean isHintVisible() {
            return MournersCutsceneClient.hintVisible;
        }

        @Override
        public float hintAlpha() {
            return MournersCutsceneClient.hintAlpha;
        }

        @Override
        public float holdProgress() {
            return MournersCutsceneClient.holdProgress;
        }

        @Override
        public double restoreAt() {
            return MournersTimeline.RESTORE;
        }

        @Override
        public double fadeStartAt() {
            return MournersTimeline.FADE_START;
        }

        @Override
        public double fullBlackAt() {
            return MournersTimeline.TITLE;
        }

        @Override
        public double endAt() {
            return MournersTimeline.TITLE_END;
        }

        @Override
        public double skipLockAt() {
            return MournersTimeline.SKIP_LOCK;
        }

        @Override
        public CutsceneSession.CameraPose cameraPose(double t) {
            return MournersCutsceneClient.cameraPose(t);
        }

        @Override
        public boolean isTestMode() {
            return true;
        }

        @Override
        public boolean hardCutOpening() {
            return true;   // 击杀瞬间直切，无开场渐黑
        }

        @Override
        public boolean suppressForeignMusic() {
            return false;  // 无 BGM，让原版 / 维度曲自然延续
        }
    };

    private static volatile boolean active;
    private static long startNanos;
    private static int cameraEntityId = -1;
    private static float entryYaw;
    private static boolean cameraWarned;
    private static String cgId = Etbw2Narrative.CG_MOURNERS_SPAWN;

    /** 演示 BOSS 世界坐标（服务端随起始包下发 / 按实体 id 实时取）：机位据此对准毁灭者 / 悼亡者。 */
    private static Vec3 bossPos = null;
    /** 演示 BOSS 实体 id（毁灭者→悼亡者替换后由服务端包更新为悼亡者 id）。 */
    private static int bossEntityId = 0;

    private static boolean restored;
    private static boolean finished;
    private static boolean nameCardTriggered;
    /** 时间加速阶段提示轨「时间正在被扭曲，暗影能量正在爆发」只触发一次。 */
    private static boolean timeRushHintTriggered;

    // ---- 跳过提示 / 长按 ----
    private static boolean hintVisible;
    private static long hintShownAtMillis;
    private static float hintAlpha;
    private static boolean holding;
    private static long holdStartMillis;
    private static float holdProgress;

    private MournersCutsceneClient() {
    }

    // ==================== 开始 / 中止 ====================

    /**
     * 测试模式开始：以当前坐标播放整套悼亡者演出。
     *
     * @param realCgId   真实注册名（用于结束上报）
     * @param bossId     演示毁灭者 / 悼亡者实体 id（客户端据其取坐标，0 = 用玩家前方兜底）
     */
    public static void onTestStart(String realCgId, int cameraEntityId, int suppressSeconds,
                                   float entryYaw, int bossId) {
        active = true;
        finished = false;
        restored = false;
        nameCardTriggered = false;
        timeRushHintTriggered = false;
        cameraWarned = false;
        cgId = (realCgId == null || realCgId.isEmpty()) ? Etbw2Narrative.CG_MOURNERS_SPAWN : realCgId;
        MournersCutsceneClient.cameraEntityId = cameraEntityId;
        MournersCutsceneClient.entryYaw = entryYaw;
        MournersCutsceneClient.bossEntityId = bossId;
        bossPos = resolveBossPos(bossId);
        startNanos = CutsceneClock.nowNanos();
        showHint();
        LOGGER.info("[mourners][test] cutscene started (cg={}, camera={}, boss={}, yaw={})",
                cgId, cameraEntityId, bossId, entryYaw);
    }

    /** 客户端本地中止（玩家死亡 / 世界丢失 / 退出）：立即还原。 */
    public static void onAbort() {
        if (!active) {
            return;
        }
        LOGGER.info("[mourners] client cutscene aborted");
        teardown();
    }

    private static void teardown() {
        active = false;
        holding = false;
        holdProgress = 0;
        hintVisible = false;
        nameCardTriggered = false;
        timeRushHintTriggered = false;
        CutsceneSubtitleClient.terminateTypes(
                CutsceneSubtitleClient.TYPE_TITLE_NAME,
                CutsceneSubtitleClient.TYPE_DIALOGUE,
                CutsceneSubtitleClient.TYPE_NARRATOR);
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

        // —— 相机跟随（服务端盔甲架锚点；机位由 cameraPose 计算）——
        if (!restored && cameraEntityId >= 0) {
            Entity cam = MC.level.getEntity(cameraEntityId);
            if (cam != null && MC.getCameraEntity() != cam) {
                MC.setCameraEntity(cam);
            } else if (cam == null && !cameraWarned && t < MournersTimeline.FADE_START) {
                cameraWarned = true;
                LOGGER.warn("[mourners] camera entity not found; staying on player camera");
            }
        }

        // BOSS 坐标随实体更新（演示毁灭者被替换为悼亡者时坐标取新实体，或沿用同一锚点）
        if (t < MournersTimeline.NAME_CARD_AT) {
            Vec3 live = liveBossPos();
            if (live != null) {
                bossPos = live;
            }
        }

        if (holding) {
            hintVisible = true;
        } else if (hintVisible
                && CutsceneClock.nowMillis() - hintShownAtMillis > MournersTimeline.HINT_VISIBLE_SECONDS * 1000L) {
            hintVisible = false;
        }
        float alphaTarget = hintVisible ? 1.0F : 0.0F;
        hintAlpha += (alphaTarget - hintAlpha) * 0.2F;
        if (Math.abs(alphaTarget - hintAlpha) < 1.0E-3F) {
            hintAlpha = alphaTarget;
        }

        handleSkipInput(t);

        // —— 阶段①时间加速提示轨（用户规格 §8.12.2，演出开场触发一次）——
        if (!timeRushHintTriggered && t >= MournersTimeline.TIME_RUSH_START) {
            timeRushHintTriggered = true;
            triggerTimeRushHint();
        }

        // —— BOSS 名幕（名幕段触发一次，停留 3 秒）——
        if (!nameCardTriggered && t >= MournersTimeline.NAME_CARD_AT) {
            nameCardTriggered = true;
            triggerBossName();
        }

        if (!restored && t >= MournersTimeline.RESTORE) {
            restored = true;
            finished = true;
            releaseCamera();
            LOGGER.info("[mourners] controls restored");
        }

        if (t >= MournersTimeline.TITLE_END + 2.0) {
            CutsceneSubtitleClient.endSuppression();
            active = false;
            NarrativePackets.INSTANCE.sendToServer(new CutsceneClientFinishedPacket(cgId));
            LOGGER.info("[{}] client cutscene finished", cgId);
        }
    }

    private static void triggerBossName() {
        try {
            CutsceneSubtitleClient.registerAllStyles();
            SrtSubtitleLoader.trigger(cgId, "title_name",
                    CutsceneSubtitleClient.TYPE_TITLE_NAME, MournersLines::bossNameTable);
        } catch (Throwable t) {
            LOGGER.warn("[mourners] boss name trigger failed: {}", t.toString());
        }
    }

    /** 阶段①时间加速提示轨：资源优先，缺资源走内嵌表（§8.12.2）。 */
    private static void triggerTimeRushHint() {
        try {
            CutsceneSubtitleClient.registerAllStyles();
            SrtSubtitleLoader.trigger(cgId, "time_rush",
                    CutsceneSubtitleClient.TYPE_NARRATOR, MournersLines::timeRushTable);
            LOGGER.info("[mourners] time-rush hint triggered");
        } catch (Throwable t) {
            LOGGER.warn("[mourners] time-rush hint failed: {}", t.toString());
        }
    }

    // ==================== 跳过 ====================

    private static void handleSkipInput(double t) {
        if (finished || t >= MournersTimeline.SKIP_LOCK || t < 0.5) {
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
        LOGGER.info("[mourners] skip: restore transition (test)");
        holding = false;
        holdProgress = 0;
        hintVisible = false;
        finished = true;
        NarrativePackets.INSTANCE.sendToServer(new CutsceneSkipPacket());
        CutsceneSubtitleClient.terminateTypes(CutsceneSubtitleClient.TYPE_DIALOGUE);
        CutsceneSubtitleClient.endSuppression();
        startNanos = CutsceneClock.nowNanos() - (long) (MournersTimeline.SKIP_TARGET * 1.0E9);
    }

    // ==================== 状态查询 ====================

    public static boolean isActive() {
        return active;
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

    /**
     * 白屏 alpha（2026-12-19 重写·与实体切换同步）——
     * 切换前 {@link MournersTimeline#WHITE_RISE_LEAD} 秒开始渐白（毁灭者仍在、光束收尾），
     * 恰在 {@link MournersTimeline#EXPLODE_AT} 达到满白：服务端此刻把毁灭者换成悼亡者，
     * 切换被满白遮住；满白保持 {@link MournersTimeline#WHITE_HOLD} 秒后渐隐
     * {@link MournersTimeline#WHITE_FALL} 秒，白屏褪尽时画面即为悼亡者，随后才出 BOSS 名牌。
     * 与本类机位/名牌同用权威演出秒 t，服务端 doExplodeAndSwap 也锚定 EXPLODE_AT，三者同步。
     */
    public static float whiteFlashAlpha(double t) {
        if (!active) {
            return 0.0F;
        }
        final double riseStart = MournersTimeline.EXPLODE_AT - MournersTimeline.WHITE_RISE_LEAD;
        final double fullStart = MournersTimeline.EXPLODE_AT;
        final double fallStart = fullStart + MournersTimeline.WHITE_HOLD;
        final double fallEnd = fallStart + MournersTimeline.WHITE_FALL;
        if (t < riseStart || t >= fallEnd) {
            return 0.0F;
        }
        if (t < fullStart) {
            // 渐白：毁灭者仍在，光束收尾，白幕从 0 升到满
            return (float) ((t - riseStart) / MournersTimeline.WHITE_RISE_LEAD);
        }
        if (t < fallStart) {
            // 满白保持：实体切换在此窗口内发生，被白幕遮住
            return 1.0F;
        }
        // 渐隐：白幕褪去，露出已就位的悼亡者
        return (float) Math.max(0.0, 1.0 - (t - fallStart) / MournersTimeline.WHITE_FALL);
    }

    private static void releaseCamera() {
        if (MC.player != null && MC.getCameraEntity() != MC.player) {
            MC.setCameraEntity(MC.player);
        }
    }

    // ==================== 机位 ====================

    /**
     * 演示 BOSS 坐标：优先用服务端下发的实体 id 实时取；实体已被替换 / 移除时沿用上次坐标。
     */
    @Nullable
    private static Vec3 liveBossPos() {
        if (MC.level == null || bossEntityId <= 0) {
            return null;
        }
        Entity e = MC.level.getEntity(bossEntityId);
        return e != null ? e.position() : null;
    }

    /** 由网络包回调更新演示 BOSS 实体 id（爆炸替换：毁灭者 id → 悼亡者 id）。 */
    public static void updateBossEntityId(int id) {
        bossEntityId = id;
        if (MC.level != null && id > 0) {
            Entity e = MC.level.getEntity(id);
            if (e != null) {
                bossPos = e.position();
            }
        }
    }

    /** 由网络包回调直接更新演示 BOSS 坐标（实体尚未同步到客户端时的兜底）。 */
    public static void updateBossPos(double x, double y, double z) {
        bossPos = new Vec3(x, y, z);
    }

    private static Vec3 resolveBossPos(int bossId) {
        if (MC.level != null && bossId > 0) {
            Entity e = MC.level.getEntity(bossId);
            if (e != null) {
                return e.position();
            }
        }
        // 兜底：玩家前方 6 格
        Vec3 look = MC.player != null ? MC.player.getLookAngle() : new Vec3(0, 0, 1);
        Vec3 horiz = new Vec3(look.x, 0, look.z);
        if (horiz.lengthSqr() < 1.0E-4) {
            horiz = new Vec3(1, 0, 0);
        }
        horiz = horiz.normalize();
        Vec3 base = MC.player != null ? MC.player.position() : Vec3.ZERO;
        return base.add(horiz.scale(6.0));
    }

    /**
     * 机位分镜（段间硬切、段内缓动）：
     * <ol>
     *   <li>时间飞逝 0–8s：低位广角、注视点上抬（模拟 30° 仰头看天）；</li>
     *   <li>抬头到顶 8–15s：位置不动、注视点继续上抬到接近正上方；</li>
     *   <li>暗影之日 15–18s：高位俯角看天空与 BOSS 轮廓；</li>
     *   <li>紫光/光束 18–22s：视线从天空下压，对准毁灭者实体；</li>
     *   <li>爆炸/白闪 22–25s：贴近 BOSS 的正面中景；</li>
     *   <li>名幕 25–28.5s：机位压低、略仰视悼亡者实体（同框、名字在旁）。</li>
     * </ol>
     */
    @Nullable
    public static CutsceneSession.CameraPose cameraPose(double t) {
        if (!active || MC.player == null || MC.level == null || bossPos == null) {
            return null;
        }
        if (t >= MournersTimeline.FADE_START) {
            return null;
        }
        LocalPlayer player = MC.player;
        Vec3 f = new Vec3(-Math.sin(entryYaw), 0, Math.cos(entryYaw));
        Vec3 r = new Vec3(-f.z, 0, f.x);
        Vec3 P = player.position();
        Vec3 B = bossPos;
        double eye = P.y + 1.62;

        CutsceneSession.CameraPose pose;
        if (t < MournersTimeline.LOOK_UP_AT) {
            // ① 仰头约 30° 看天空：低位机位，注视点大幅上抬
            double k = t / MournersTimeline.LOOK_UP_AT;
            Vec3 pos = P.add(f.scale(-3.0)).add(r.scale(2.2)).add(0, 0.4 + k * 0.6, 0);
            Vec3 look = P.add(f.scale(5.0)).add(0, 7.0 + k * 9.0, 0);
            pose = new CutsceneSession.CameraPose(pos, look);
        } else if (t < MournersTimeline.SHADOW_SUN_AT) {
            // ② 抬头到正上方：注视点接近头顶正上方
            double k = (t - MournersTimeline.LOOK_UP_AT)
                    / (MournersTimeline.SHADOW_SUN_AT - MournersTimeline.LOOK_UP_AT);
            Vec3 pos = P.add(f.scale(-2.6)).add(r.scale(1.8)).add(0, 1.0, 0);
            Vec3 look = new Vec3(P.x, eye + 24.0 + k * 8.0, P.z);
            pose = new CutsceneSession.CameraPose(pos, look);
        } else if (t < MournersTimeline.BEAM_START) {
            // ③ 暗影之日降临：高位看天空，BOSS 轮廓在画面下方
            Vec3 pos = P.add(f.scale(-4.0)).add(r.scale(-2.0)).add(0, 3.2, 0);
            Vec3 look = B.add(0, 6.0, 0);
            pose = new CutsceneSession.CameraPose(pos, look);
        } else if (t < MournersTimeline.EXPLODE_AT) {
            // ④ 紫光成型 / 暗紫光束汇聚：视线对准毁灭者本体
            double k = (t - MournersTimeline.BEAM_START)
                    / (MournersTimeline.EXPLODE_AT - MournersTimeline.BEAM_START);
            Vec3 pos = B.add(f.scale(-5.5 + k * 1.0)).add(r.scale(2.0)).add(0, 2.4, 0);
            Vec3 look = B.add(0, 1.6 + k * 1.2, 0);
            pose = new CutsceneSession.CameraPose(pos, look);
        } else if (t < MournersTimeline.NAME_CARD_AT) {
            // ⑤ 爆炸 / 白闪：贴近 BOSS 的正面中景
            Vec3 pos = B.add(f.scale(-4.2)).add(r.scale(0.9)).add(0, 2.0, 0);
            Vec3 look = B.add(0, 1.5, 0);
            pose = new CutsceneSession.CameraPose(pos, look);
        } else {
            // ⑥ BOSS 名幕：机位压低、略仰视悼亡者（同框构图，名字显示在旁边）
            Vec3 pos = B.add(f.scale(-3.6)).add(r.scale(1.4)).add(0, 0.9, 0);
            Vec3 look = B.add(0, 2.6, 0);
            pose = new CutsceneSession.CameraPose(pos, look);
        }
        return pose;
    }
}
