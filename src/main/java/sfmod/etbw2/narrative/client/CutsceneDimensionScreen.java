/*
 * 跨维度转场「拦屏」——四代 build 14009 机制 + Pojav/多模组环境兜底（2.2.8_pre7）。
 *
 * 两层保险，缺一不可：
 *
 *  (1) onScreenOpening（HIGHEST + receiveCanceled=true）：演出/预热窗口内无条件
 *      setCanceled(true) 一切 Screen（含 ProgressScreen / ReceivingLevelScreen /
 *      LevelLoadingScreen / slate 加载层），仅放行暂停链。这是四代 build 14009 的现成机制。
 *      receiveCanceled=true 是关键——Pojav/多模组下 Opening 事件可能在传播链里被别的
 *      监听器先 cancel，默认 receiveCanceled=false 会让我们那一帧收不到事件（pre6 的漏洞）。
 *
 *  (2) onRenderTick 兜底：跨维度 respawn 时，原版在 ClientboundRespawnPacket 处理里直接
 *      Minecraft.setScreen(new ProgressScreen())，这条路径在 Pojav + Xaero 等 mod 下可能
 *      绕过事件传播，Opening 拦截收不到。故每渲染帧检查 MC.screen：窗口内只要是加载屏类，
 *      直接 setScreen(null) 掐掉。不依赖任何事件传播，是最后一道闸。
 *
 * 只清「加载屏」类，绝不动暂停菜单 / 聊天 / 设置等玩家主动界面。
 * 转场表现用剧情时间轴黑场（CutsceneOverlayRenderer），无白屏 / 紫条 / 独立幕布。
 */
package sfmod.etbw2.narrative.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.ProgressScreen;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Mod.EventBusSubscriber(modid="etbw2_narrative", bus=Mod.EventBusSubscriber.Bus.FORGE, value={Dist.CLIENT})
public final class CutsceneDimensionScreen {
    private static final Logger LOGGER = LoggerFactory.getLogger((String)"etbw2_narrative");
    private static final Minecraft MC = Minecraft.getInstance();
    /** 兜底清除日志节流：同一类名两次日志至少间隔 1500ms。 */
    private static long lastClearMillis = 0L;
    private static String lastClearName = null;

    private CutsceneDimensionScreen() {
    }

    /**
     * 第一层（四代同款）：HIGHEST + receiveCanceled=true，演出/预热窗口内无条件取消一切 Screen，
     * 仅放行暂停链。receiveCanceled=true 保证即使事件被别的监听器先 cancel 我们仍能收到。
     */
    @SubscribeEvent(priority=EventPriority.HIGHEST, receiveCanceled=true)
    public static void onScreenOpening(ScreenEvent.Opening event) {
        if (!inCinematicWindow()) {
            return;
        }
        // 2.2.8_pre10 修复：null 目标 = 关闭当前界面（ESC 关暂停菜单 / 保存退出流程的
        // setScreen(null)），取消它会让玩家永卡暂停界面——一律放行。
        if (event.getNewScreen() == null) {
            return;
        }
        // 2.2.8_pre10 修复：玩家已处于暂停菜单上下文（按过 ESC）→ 一切后续界面放行，
        // 否则「保存并退出」打开的原版 Saving world（GenericDirtMessageScreen）会被
        // 加载屏判定拦掉，玩家卡在暂停界面无法存档退出（pre9 实机日志铁证）。
        if (MC.isPaused() || CutsceneInputLock.isPauseChainScreen(MC.screen)) {
            return;
        }
        Screen incoming = event.getNewScreen();
        // 2.8.24：系统重载界面（切资源包 / 语言 → 原版 ProgressScreen 等）必须放行——
        // 它是「重载让路」信号，硬拦会让原版卡在重载中途。这些界面同时属于 isLoadingScreen，
        // 故必须在加载屏拦截「之前」排除。重载中止由 CutsceneInputLock.onScreenOpening 处理，
        // 这里只负责不抢先 cancel（本处理器 HIGHEST，先于 CutsceneInputLock 默认优先级）。
        if (isSystemReloadScreen(incoming)) {
            LOGGER.info("[plot1cg] system reload screen ALLOWED (cutscene will abort) \u2014 {}",
                    (Object)incoming.getClass().getSimpleName());
            return;
        }
        // 2.2.8_pre9 关键修复：加载屏判定必须放在暂停链判定「之前」。
        // 原版 Screen.isPauseScreen() 默认返回 true，ProgressScreen（Joining world）没有
        // 覆盖它 → isPauseChainScreen 把它误判成「暂停链」放行 → 弹出 → 游戏暂停
        // （音乐停 / 世界停 tick / 加载不推进 / 永卡 Joining world）。pre8 实机日志铁证：
        // ReceivingLevelScreen（override false）被拦，ProgressScreen（默认 true）漏过。
        if (isLoadingScreen(incoming)) {
            event.setCanceled(true);
            LOGGER.info("[plot1cg] dimension loading screen CANCELLED \u2014 {}",
                    (Object)incoming.getClass().getSimpleName());
            return;
        }
        if (CutsceneInputLock.isPauseChainScreen(incoming)) {
            return; // 暂停链放行，保住 ESC 剧情暂停 UI
        }
        // 2.2.8_pre11：兜底无条件取消收窄为「仅跨维度黑幕期间」。pre10 实机铁证：
        // 跳过/演出后段会话残留时，保存退出流程的 TitleScreen 走到这里被取消
        // （"CANCELLED — TitleScreen"）→ screen 保持 null → Minecraft.tick 每帧进
        // handleKeybinds → player=null 的 isUsingItem() 无判空 → NPE 崩溃。
        // 非加载屏、非暂停链的玩家界面（标题/聊天/各类菜单）一律放行；
        // 黑幕期间（跨维度落地段）仍保持 etbw4 的一拦到底。
        if (CutsceneClient.warpCurtainActive()) {
            event.setCanceled(true);
            LOGGER.info("[plot1cg] warp curtain screen CANCELLED \u2014 {}",
                    (Object)incoming.getClass().getSimpleName());
        }
    }

    /**
     * 第二层（Pojav/多模组兜底）：每渲染帧检查当前 Screen。跨维度 respawn 路径
     * （ClientboundRespawnPacket → Minecraft.setScreen(ProgressScreen)）在复杂环境下可能
     * 绕过 Opening 事件传播；这里不依赖事件，直接把加载屏 setScreen(null) 掐掉。
     */
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START) {
            return;
        }
        if (!inCinematicWindow()) {
            return;
        }
        Screen screen = MC.screen;
        if (screen == null) {
            return;
        }
        // 2.2.8_pre10：暂停上下文（玩家按过 ESC / 保存退出进行中）不清屏——
        // 否则「保存并退出」的 Saving world 会被这里掐掉，永卡暂停界面。
        if (MC.isPaused() || CutsceneInputLock.isPauseChainScreen(screen)) {
            return;
        }
        // 2.8.24：系统重载界面不掐（切资源包 / 语言触发，硬掐会让原版重载卡死）。
        if (isSystemReloadScreen(screen)) {
            return;
        }
        // 2.2.8_pre9：加载屏判定在暂停链之前（同 onScreenOpening，ProgressScreen 的
        // isPauseScreen() 默认 true，先查暂停链会把加载屏漏掉）。
        if (!isLoadingScreen(screen)) {
            return;
        }
        String name = screen.getClass().getSimpleName();
        MC.setScreen((Screen)null);
        long now = System.currentTimeMillis();
        if (!name.equals(lastClearName) || now - lastClearMillis >= 1500L) {
            lastClearName = name;
            lastClearMillis = now;
            LOGGER.info("[plot1cg] screen guard CLEARED \u2014 {}", (Object)name);
        }
    }

    /** 是否处于需要拦屏的窗口：plot1/plot2 预热中，或任一演出会话进行中。 */
    private static boolean inCinematicWindow() {
        // 2.2.8_pre11：玩家已下线 / 已退出世界（保存退出、断线、退到标题）→ 一切拦截立即
        // 停止。pre10 实机铁证：保存退出后 player=null，但会话残留使拦截窗口仍为 true，
        // 守卫继续掐屏并在空 player 上下文里触发 handleKeybinds NPE 崩溃。
        // 注意：跨维度 respawn 帧 level/player 短暂为 null 的场景由 warpCurtainActive
        // 的幕布状态机覆盖——但那时 Level 交换不会把 MC.level 置 null（respawn 不清 level），
        // 只有真正 disconnect 才为 null，判定安全。
        if (MC.level == null || MC.player == null) {
            return false;
        }
        if (CutsceneClient.isPreloading() || Plot2CutsceneClient.isPreloading()) {
            return true;
        }
        // pre8：跨维度黑幕活跃时（等价 etbw4 lockInput），即使 respawn 帧 session 短暂为 null
        // 也要继续拦屏——黑幕期间一切 Screen 无条件取消。
        if (CutsceneClient.warpCurtainActive()) {
            return true;
        }
        return CutsceneSession.active() != null;
    }

    /** 是否是需要掐掉的原版加载屏（instanceof + 类名兜底，跨 mod 换屏仍能识别）。
     *  2.2.8_pre11：GenericDirtMessageScreen 从清单移除——它只在保存退出 / 资源重载 /
     *  断开连接流程出现（"保存世界中"），从不在跨维度出现；pre10 实机铁证：会话残留时
     *  它被帧守卫 setScreen(null) 掐掉，保存期间 screen=null → handleKeybinds NPE 崩溃。 */
    public static boolean isLoadingScreen(Screen s) {
        if (s instanceof ProgressScreen || s instanceof ReceivingLevelScreen
                || s instanceof LevelLoadingScreen) {
            return true;
        }
        String name = s.getClass().getName();
        return name.contains("ProgressScreen")
                || name.contains("ReceivingLevelScreen")
                || name.contains("LevelLoadingScreen");
    }

    /**
     * 2.8.24：系统重载界面（资源包 / 语言切换触发原版 reload）。与
     * {@link CutsceneInputLock#isSystemReloadScreen(Screen)} 同口径；命中即放行重载、
     * 由输入锁侧中止演出。用类名兜底跨 mod 换屏仍可识别。
     */
    public static boolean isSystemReloadScreen(Screen s) {
        if (s == null) {
            return false;
        }
        String name = s.getClass().getName().toLowerCase(java.util.Locale.ROOT);
        return name.contains("progressscreen")
                || name.contains("genericdirtmessagescreen")
                || name.contains("datapackloadfailurescreen")
                || name.contains("receivinglevelscreen")
                || name.contains("disconnectedscreen")
                || name.contains("errscreen")
                || name.contains("outofmemoryscreen");
    }
}
