/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  net.minecraft.client.Camera
 *  net.minecraft.client.Minecraft
 *  net.minecraftforge.api.distmarker.Dist
 *  net.minecraftforge.client.event.RenderGuiOverlayEvent$Pre
 *  net.minecraftforge.client.event.RenderHandEvent
 *  net.minecraftforge.client.event.ViewportEvent$ComputeCameraAngles
 *  net.minecraftforge.event.TickEvent$ClientTickEvent
 *  net.minecraftforge.event.TickEvent$Phase
 *  net.minecraftforge.event.TickEvent$RenderTickEvent
 *  net.minecraftforge.eventbus.api.SubscribeEvent
 *  net.minecraftforge.fml.ModList
 *  net.minecraftforge.fml.common.Mod$EventBusSubscriber
 *  net.minecraftforge.fml.common.Mod$EventBusSubscriber$Bus
 *  org.slf4j.Logger
 *  org.slf4j.LoggerFactory
 */
package sfmod.etbw2.narrative.client;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.client.BossMusicManager;
import sfmod.etbw2.narrative.client.CutsceneCameraController;
import sfmod.etbw2.narrative.client.CutsceneClient;
import sfmod.etbw2.narrative.client.CutsceneSession;
import sfmod.etbw2.narrative.client.CutsceneSubtitleClient;
import sfmod.etbw2.narrative.client.DoomStarCutsceneClient;
import sfmod.etbw2.narrative.client.ForestCutsceneClient;
import sfmod.etbw2.narrative.client.HydeCutsceneClient;
import sfmod.etbw2.narrative.client.JadeCompat;
import sfmod.etbw2.narrative.client.MournersCutsceneClient;
import sfmod.etbw2.narrative.client.Plot2CutsceneClient;
import sfmod.etbw2.narrative.client.Plot3CutsceneClient;
import sfmod.etbw2.narrative.client.Plot4CutsceneClient;
import sfmod.etbw2.narrative.client.PlotStubCutsceneClient;
import sfmod.etbw2.narrative.client.RedKnightCutsceneClient;
import sfmod.etbw2.narrative.client.SlateCompat;
import sfmod.etbw2.narrative.client.TravelersTitlesCompat;

@Mod.EventBusSubscriber(modid="etbw2_narrative", bus=Mod.EventBusSubscriber.Bus.FORGE, value={Dist.CLIENT})
public final class NarrativeClientEvents {
    private static final Logger NLOGGER = LoggerFactory.getLogger((String)"etbw2_narrative");
    private static int lastDiagSec2 = -1;
    private static boolean jadeTried;
    private static boolean ttTried;
    private static boolean ttLoaded;
    private static boolean slateTried;

    private NarrativeClientEvents() {
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) {
            return;
        }
        if (!jadeTried && ModList.get().isLoaded("jade")) {
            jadeTried = true;
            JadeCompat.tryInit();
        }
        if (!ttTried) {
            ttTried = true;
            if (ModList.get().isLoaded("travelerstitles")) {
                ttLoaded = true;
                TravelersTitlesCompat.tryInit();
            }
        }
        if (!slateTried) {
            slateTried = true;
            if (ModList.get().isLoaded("slate")) {
                SlateCompat.tryInit();
            }
        }
        // 2.7.0：自适应性能观测 + 光影维度欺骗滞后 + section 预烘焙。
        // 三者都在演出分镜之前跑，且预算受 AdaptivePerf 闸门控制——
        // 性能吃紧时烘焙预算归零，主线程只跑演出，绝不因预载掉帧/过载。
        AdaptivePerf.sample();
        ShaderWorldSpoof.tick();
        SectionPrewarm.tick();
        // 2.7.4：plot1 战斗期静默预载收敛回报（内部有 fail-open，绝不阻塞战斗帧）
        try { Plot1Preloader.tick(); } catch (Throwable ignored) {}
        // 2.7.3：剧情配音预留骨架（当前不发声，plot1-4 角色台词触发点占位）。
        // 配音模块内部已全链路熔断兜底，这里再包一层，确保任何异常都冒泡不到 CG 演出主流程。
        try { VoiceScheduler.tick(); } catch (Throwable ignored) {}
        CutsceneSubtitleClient.onClientTick();
        CutsceneClient.warmupTick();
        CutsceneClient.tick();
        ForestCutsceneClient.tick();
        DoomStarCutsceneClient.tick();
        Plot2CutsceneClient.tick();
        Plot3CutsceneClient.tick();
        Plot4CutsceneClient.tick();
        HydeCutsceneClient.tick();
        RedKnightCutsceneClient.tick();
        PrologueCutsceneClient.tick();
        PlotStubCutsceneClient.tick();
        MournersCutsceneClient.tick();
        DimCgCutsceneClient.tick();
        EnderGuardCutsceneClient.tick();
        Plot5CutsceneClient.tick();
        PortalFlashClient.tick();
        EdCutsceneClient.tick();
        BossMusicManager.onClientTick(event);
    }

    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !ttLoaded) {
            return;
        }
        TravelersTitlesCompat.onRenderTick();
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        // 2.7.4 手机端修复：仅当影子运镜「真正接管」相机时才让位。
        // 预注入期（active=true, engaged=false）cameraPose() 返回 null、影子不碰相机，
        // 旧代码用 isActive() 让位导致相机无人驱动、停在玩家眼位盔甲架（画面进头里、运镜不动）。
        // 森林/巨魔 engaged 段仍由 CameraMixin 唯一决定，让位行为与 PC 端一致。
        if (ShadowWorldManager.controlsCamera()) {
            return;
        }
        CutsceneSession session = CutsceneSession.active();
        double t = session != null ? session.elapsedSeconds() : -1.0;
        boolean applied = session != null && CutsceneCameraController.applies(session, t);
        int sec = (int)t;
        if (sec != lastDiagSec2) {
            lastDiagSec2 = sec;
            NLOGGER.info("[plot1cg][diag-cam] t={} session={} applied={} camEnt={}", new Object[]{sec, session != null ? session.getClass().getSimpleName() : "null", applied, Minecraft.getInstance().getCameraEntity() != null ? Minecraft.getInstance().getCameraEntity().getClass().getSimpleName() : "null"});
        }
        if (session == null) {
            return;
        }
        if (!applied) {
            return;
        }
        Camera camera = event.getCamera();
        float[] angles = CutsceneCameraController.applyTo(camera, session, t);
        if (angles != null) {
            event.setYaw(angles[0]);
            event.setPitch(angles[1]);
            event.setRoll(0.0f);
        }
    }

    @SubscribeEvent
    public static void onGuiOverlayPre(RenderGuiOverlayEvent.Pre event) {
        // pre17：判定统一收口到 shouldHideVanillaHud()（覆盖预加载黑屏 / 跨维度幕布 /
        // 演出 restore 窗口）。原实现只判 session != null——预加载期（play_cg 预布置阶段）
        // session 尚不存在，导致快捷栏 / 准星 / 聊天面板等 vanilla overlay 全部放行，
        // 透过黑幕残留。取消单个 overlay 是 Forge 官方 API，可靠且不影响 RenderGuiEvent.Post
        // 上挂的黑幕 / letterbox / 字幕渲染。
        if (CutsceneClient.shouldHideVanillaHud() || PortalFlashClient.isActive()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        // pre17：与 onGuiOverlayPre 同源判定，预加载 / 幕布期一并隐藏第一人称手部。
        if (CutsceneClient.shouldHideVanillaHud() || PortalFlashClient.isActive()) {
            event.setCanceled(true);
        }
    }

    /**
     * pre21：存档退出 / 掉线时强制清空所有剧情客户端状态。
     *
     * <p>此前客户端没有 LoggingOut 清理，剧情会话 / 跨维度黑幕 / 主题曲 / 影子渲染跨存档
     * 存活：重进世界后旧会话每帧接管相机、旧幕布全黑、音乐续播，画面永久卡黑屏，且
     * ProgressScreen 被当成剧情加载屏拦掉（区块进度条消失）。这里统一收口清理。</p>
     */
    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        NLOGGER.info("[narrative] client logging out — force cleanup all cutscene client state");
        abortAllLocal();
    }

    /**
     * 统一「中止本地全部演出客户端状态」（2.8.24）。
     *
     * <p>供两处复用：① 存档退出 / 掉线（{@link #onClientLogout}）；② 演出期间切资源包 / 语言
     * 触发原版重载时由 {@link CutsceneInputLock#abortForReload()} 调用——重载不可硬拦，
     * 演出必须先让路、本地 teardown 干净，再发服务端 skip 包还原世界。</p>
     *
     * <p>逐个 try-catch 隔离：单个客户端 teardown 失败不影响其余。配音 / 影子世界 / 预载缓存
     * 一并清理，杜绝会话残留跨重载存活。</p>
     */
    public static void abortAllLocal() {
        CutsceneClient.forceCleanupOnDisconnect();
        try { ForestCutsceneClient.onAbort(); } catch (Throwable ignored) {}
        try { DoomStarCutsceneClient.onAbort(); } catch (Throwable ignored) {}
        try { Plot2CutsceneClient.onAbort(); } catch (Throwable ignored) {}
        try { Plot3CutsceneClient.onAbort(); } catch (Throwable ignored) {}
        try { Plot4CutsceneClient.onAbort(); } catch (Throwable ignored) {}
        try { HydeCutsceneClient.onAbort(); } catch (Throwable ignored) {}
        try { RedKnightCutsceneClient.onAbort(); } catch (Throwable ignored) {}
        try { PrologueCutsceneClient.onAbort(); } catch (Throwable ignored) {}
        try { MournersCutsceneClient.onAbort(); } catch (Throwable ignored) {}
        try { DimCgCutsceneClient.onAbort(); } catch (Throwable ignored) {}
        try { EnderGuardCutsceneClient.onAbort(); } catch (Throwable ignored) {}
        try { Plot5CutsceneClient.onAbort(); } catch (Throwable ignored) {}
        try { EdCutsceneClient.onAbort(); } catch (Throwable ignored) {}
        try { VoiceScheduler.clear(); } catch (Throwable ignored) {}   // 2.7.1：登出停掉配音朗读
        try { ShadowWorldManager.onClientLogout(); } catch (Throwable ignored) {}
        try { Plot1Preloader.clear("client logout"); } catch (Throwable ignored) {}   // 2.7.4：退档清预载缓存
    }
}
