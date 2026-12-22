package sfmod.etbw2.narrative.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import sfmod.etbw2.narrative.Etbw2Narrative;

/**
 * 可暂停的演出时钟（2.2.3 修复 → 低帧率修正）。
 *
 * <p>旧实现里 9 个过场客户端各自用 {@link System#nanoTime()} 作为时间轴基准，
 * 而 {@code cinematic_subtitles} 后端的 {@code SubtitleInstance} 同样用墙钟推进。
 * 玩家按 ESC 打开暂停菜单后，原版音乐会停、但墙钟照走，于是<b>运镜与字幕继续跑</b>：
 * 轻则恢复游戏时演出已跳段，重则字幕已全部播完（表现为「白字刚显示瞬间又消失」）。</p>
 *
 * <p><b>低帧率修正（本轮）</b>：上一版虽改成「每帧累加墙钟增量」，却对单帧增量设了
 * 100ms 上限（超过就按 16.67ms 一帧算）。在手机等低帧率设备上，每帧间隔常常
 * 远超 100ms，结果演出时钟只按真实时间的一小部分前进——<b>黑屏 / 亮屏转场、字幕、
 * 机位、长按空格跳过进度整条被拉长数倍</b>，甚至服务端测试会话已按 gametime 超时
 * 回收相机，客户端却还在演，出现「相机实体找不到、画面卡住几十秒」。</p>
 *
 * <p>本版把单帧上限提高到 {@value #STALL_THRESHOLD_NANOS} 纳秒（2 秒）：
 * 这个阈值<b>远高于任何可玩帧率下的帧间隔</b>（哪怕 2 FPS 也只有 500ms/帧），
 * 因此低帧率设备的每帧耗时会被<b>如实累加</b>，时间轴按真实墙钟推进，不再被拖慢；
 * 只有渲染循环真正停摆（窗口切后台 / 系统休眠 / 长挂起）时，才把那一大段
 * 按一帧计，避免恢复瞬间演出跳到结尾。只要不触发该上限，
 * {@code sum(每帧增量) = 总墙钟时间}，与帧率完全无关。</p>
 *
 * <p>暂停语义不变：{@code !paused} 时才累加，暂停菜单及其设置子界面期间整条时间轴
 * 冻结，关闭后从原处续播。</p>
 *
 * <p>同时负责两件与暂停相关的事：</p>
 * <ul>
 *   <li>暂停状态翻转时调 {@link CutsceneSubtitleClient#setPaused(boolean)}，
 *       对全部自有字幕类型执行 {@code SubtitleAPI.pause/resume}，冻结后端字幕实例；</li>
 *   <li>演出期间<b>按墙钟时间</b>（约 1s）低频自愈字幕样式——
 *       {@code StyleConfigLoader.reload()} 会 {@code SubtitleTypeRegistry.clear()}，
 *       资源重载 / 切换语言后若不补注册，字幕会回退到默认样式（底部横排白字）。
 *       按时间而非按帧节流，低帧率设备同样能及时补注册。</li>
 * </ul>
 *
 * <p>用 {@link TickEvent.RenderTickEvent} 采样：暂停菜单打开时渲染循环仍在跑，
 * 能可靠地持续采样并识别暂停状态翻转。</p>
 */
@Mod.EventBusSubscriber(modid = Etbw2Narrative.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class CutsceneClock {

    /** 渲染循环停摆阈值：超过 2 秒的单帧间隔视作切后台 / 挂起，只按一帧计。 */
    private static final long STALL_THRESHOLD_NANOS = 2_000_000_000L;
    /** 停摆帧的名义时长（约 60 FPS 一帧）。 */
    private static final long NOMINAL_FRAME_NANOS = 16_666_667L;
    /** 样式自愈间隔（纳秒）。 */
    private static final long HEAL_INTERVAL_NANOS = 1_000_000_000L;

    private static final Minecraft MC = Minecraft.getInstance();

    /** 上一次采样的墙钟纳秒；-1 表示尚未采样。 */
    private static long lastWallNanos = -1L;
    /** 演出时钟累计纳秒：单调，暂停时不前进。 */
    private static long clockNanos = 0L;
    /** 当前是否处于「演出进行中且游戏暂停」。 */
    private static boolean paused = false;
    /** 上次样式自愈的墙钟纳秒。 */
    private static long lastHealWallNanos = 0L;

    private CutsceneClock() {
    }

    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START) {
            return;
        }
        long wall = System.nanoTime();
        long delta = lastWallNanos < 0L ? 0L : wall - lastWallNanos;
        lastWallNanos = wall;
        if (delta < 0L) {
            delta = 0L;
        }
        // 2.2.8_pre11：停摆钳制只在窗口不活跃（切后台 / 系统挂起）时生效。
        // pre10 实机铁证：跨维度落地后地形生成/弱机把单帧拖过 2s，旧版一律按一帧计，
        // 演出时钟大量丢时间 → 运镜 t 从 1s/秒掉到远落后墙钟（t=6 时字幕已到 40s+），
        // BGM 守卫的 seek 目标（= 同一时钟）算出 4.3s，听感即「切维度后 BGM/运镜重头播」，
        // 而字幕走服务端时间轴不受影响——三者彻底失步。窗口活跃时的慢帧必须如实累加。
        if (delta > STALL_THRESHOLD_NANOS && !MC.isWindowActive()) {
            delta = NOMINAL_FRAME_NANOS;
        }

        boolean active = CutsceneSession.active() != null;
        boolean wantPause = active && isGamePaused();
        if (wantPause != paused) {
            paused = wantPause;
            CutsceneSubtitleClient.setPaused(paused);
        }
        if (!paused) {
            clockNanos += delta;
        }

        // 演出期间按墙钟时间节流自愈（不依赖帧数：低帧率设备同样能及时补注册样式）
        if (active && wall - lastHealWallNanos >= HEAL_INTERVAL_NANOS) {
            lastHealWallNanos = wall;
            CutsceneSubtitleClient.ensureStyles();
        }

        // 2.3.0：把权威演出时钟上报服务端，替代服务端墙钟驱动 plot1 节点。
        // 用游戏 tick 而非渲染帧节流（20Hz 足够，避免高刷屏每帧发包）；暂停/切后台时
        // 本方法仍在跑但 clockNanos 冻结，上报值恒定 → 服务端 t 冻结，节点不再偷跑。
        if (active) {
            long tick = MC.level != null ? MC.level.getGameTime() : -1L;
            if (tick != lastSyncTick) {
                lastSyncTick = tick;
                double elapsed = CutsceneSession.active().elapsedSeconds();
                sfmod.etbw2.narrative.network.NarrativePackets.INSTANCE.sendToServer(
                        (Object) new sfmod.etbw2.narrative.network.CutsceneClockSyncPacket(elapsed));
            }
        } else {
            lastSyncTick = Long.MIN_VALUE;
        }
    }

    /** 上次上报时钟的服务器 tick（节流用；-Long.MIN_VALUE = 尚未上报）。 */
    private static long lastSyncTick = Long.MIN_VALUE;

    /** 演出时钟（纳秒）。替代各客户端的 {@code System.nanoTime()}。 */
    public static long nowNanos() {
        return clockNanos;
    }

    /** 演出时钟（毫秒）。替代各客户端的 {@code System.currentTimeMillis()}。 */
    public static long nowMillis() {
        return clockNanos / 1_000_000L;
    }

    /** 是否处于「演出中 + 游戏暂停」——输入锁据此让位给暂停菜单。 */
    public static boolean isPaused() {
        return paused;
    }

    /**
     * 游戏是否暂停（2.8.24 收紧）。
     *
     * <p><b>删掉 {@code MC.isPaused()} 兜底</b>：单人下打开 R/Y/H 等模组界面时世界也会暂停，
     * 旧版据此冻结演出时钟 → 界面虽被拦截但仍可能在拦截前那一帧冻结一瞬，且与严格白名单
     * 口径不一致。现统一走 {@link CutsceneInputLock#isPauseChainScreen(Screen)}——只认
     * 暂停菜单链（含 slate 自研暂停屏、从暂停菜单点进去的设置 / 选项子界面）。真正的暂停
     * 菜单永远在链内，故「暂停菜单里演出冻结」语义不变。</p>
     */
    private static boolean isGamePaused() {
        return CutsceneInputLock.isPauseChainScreen(MC.screen);
    }
}
