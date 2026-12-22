package sfmod.etbw2.narrative.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.network.CutsceneSkipPacket;
import sfmod.etbw2.narrative.network.NarrativePackets;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * 过场输入锁定（全演出通用）。剧情期间玩家处于「听角色讲故事」的受控状态：
 * <ul>
 *   <li>移动 / 跳跃 / 潜行输入清零（{@link MovementInputUpdateEvent}）；</li>
 *   <li><b>鼠标转向锁定</b>：滑动鼠标不再转动玩家本体（每客户端 tick 把玩家旋转
 *       重置为演出开始时服务端面向对话者的朝向；演出相机本就与玩家分离）；</li>
 *   <li><b>GUI 拦截（2.8.24 严格白名单制，照搬魔之逆鳞）</b>：演出期间默认拒绝一切界面
 *       （{@link ScreenEvent.Opening} 取消，F2 截图不经过 Screen 天然保留）；唯一放行路径是
 *       <b>从 ESC 暂停菜单层层点进去</b>的界面——动态白名单 {@link #menuScreens} 以暂停菜单
 *       为链根，只有「当前屏在链内」时新屏才被纳入，因此 R/Y/H 等快捷键直接弹出的界面
 *       （keybindtool 环形菜单 / Xaero 小地图设置 / Create Mobile Packages 玩家网络）不在链内
 *       被拦截；光影切换界面从暂停菜单→选项→视频设置进入，属链内可切换；</li>
 *   <li><b>触发即关 UI</b>：演出开始的第一个 tick 主动 {@code setScreen(null)} 关掉任何已开界面
 *       （暂停除外）——避免触发前开着的界面在演出中残留；</li>
 *   <li><b>重载让路（2.8.24）</b>：玩家在暂停菜单内切资源包 / 语言会触发原版资源重载，
 *       检测到系统重载界面（ProgressScreen / GenericDirtMessageScreen 等）时<b>中止演出</b>
 *       （本地 teardown + 发 {@link CutsceneSkipPacket} 让服务端还原世界），放行重载——
 *       不硬拦（硬拦会让原版卡在重载中途），与魔之逆鳞 release 同策略；</li>
 *   <li><b>按键排空</b>：背包 / 聊天 / 命令 / 副手交换 / 丢弃 / 选取 / 数字快捷栏 /
 *       视角切换等按键被提前消费，对应功能全部失效；</li>
 *   <li><b>手持锁定</b>：快捷栏选中槽位每 tick 还原为演出开始时的槽位。</li>
 *   <li><b>物理冻结（v1.5.9）</b>：输入锁只锁输入不锁物理——远端舞台镜头窗口内
 *       客户端触发点地形被卸载，玩家会在客户端持续坠落（实测 168 秒坠到 Y=-11834）。
 *       演出期间客户端玩家冻结为「无碰撞 + 零动量 + 硬钉触发点」，并临时隐藏本体渲染；
 *       解锁后进入宽限门：等玩家脚下区块回到客户端（服务端收尾已归还区块中心与视野）
 *       才恢复物理，杜绝「操控已恢复但脚下没有地面」的坠落窗口。</li>
 * </ul>
 * 预布置阶段（黑屏「剧情加载中」）同样全程锁定。
 */
@Mod.EventBusSubscriber(modid = Etbw2Narrative.MOD_ID, value = Dist.CLIENT)
public final class CutsceneInputLock {

    private static final Minecraft MC = Minecraft.getInstance();

    private static boolean engaged;
    private static float lockYaw;
    private static float lockPitch;
    private static int lockSlot;

    // ==================== BOSS 对话面对面：玩家侧平滑转向（2.8.27） ====================
    /** 服务端发包激活的对话朝向平滑：从接受时的当前朝向 0.55s smootherstep 转到目标。 */
    private static boolean dialogueFacingActive;
    private static float dialogueFromYaw;
    private static float dialogueFromPitch;
    private static float dialogueTargetYaw;
    private static float dialogueTargetPitch;
    private static long dialogueStartNanos;
    private static final long DIALOGUE_TURN_NANOS = 550_000_000L; // 0.55s

    // ==================== GUI 严格白名单（2.8.24，照搬魔之逆鳞） ====================

    /**
     * 演出期间放行的界面白名单（身份引用，非 equals）。以 ESC 暂停菜单为链根：
     * 打开 PauseScreen 时清空并加入它；此后只有「当前屏在链内」时新屏才被纳入——
     * 因此从暂停菜单层层点进去的设置 / 选项 / 视频设置 / 光影 / 语言 / 资源包全部放行，
     * 而 R/Y/H 等快捷键在游玩中直接弹出的界面（无链根）被拦。资源包 / 语言切换触发
     * 原版重载时由 {@link #isSystemReloadScreen(Screen)} 识别并中止演出放行。
     */
    private static final Set<Screen> menuScreens =
            Collections.newSetFromMap(new IdentityHashMap<>());

    /** 演出开始第一个 tick 是否已执行「触发即关 UI」。 */
    private static boolean screenGuardInitialized;

    /** 本次演出是否已因重载中止（避免同一重载流程重复发 skip 包）。 */
    private static boolean reloadAbortSent;

    // ==================== 物理冻结（v1.5.9） ====================

    /** 解锁后宽限上限（tick）：等脚下区块回流最多等 10 秒，超时强制恢复物理。 */
    private static final int GRACE_MAX_TICKS = 200;
    /** 服务端位置纠正的采纳阈值（平方距离，≥8 格视为服务端硬传送而非坠落位移）。 */
    private static final double SERVER_TELEPORT_SQR = 64.0;

    private static boolean frozen;
    private static boolean savedNoPhysics;
    private static double frozenX;
    private static double frozenY;
    private static double frozenZ;
    private static int graceTicks;

    private CutsceneInputLock() {
    }

    // ==================== BOSS 对话面对面：玩家侧平滑转向（2.8.27） ====================

    /**
     * 服务端 {@code BossDialogueFacing} 下发的玩家侧朝向目标（S→C）。
     * enable=true 时以"收到包瞬间的玩家朝向"为起点，0.55s smootherstep 平滑转到目标；
     * 已激活且目标未变（&lt;2°）时忽略，抑制服务端 per-tick 重复包导致的反复重启。
     * enable=false 时关闭对话朝向，恢复固定入场朝向钉死。
     */
    public static void onDialogueFacingPacket(boolean enable, float targetYaw, float targetPitch) {
        if (!enable) {
            dialogueFacingActive = false;
            return;
        }
        LocalPlayer player = MC.player;
        if (player == null) {
            return;
        }
        if (dialogueFacingActive
                && Math.abs(net.minecraft.util.Mth.wrapDegrees(targetYaw - dialogueTargetYaw)) < 2.0F
                && Math.abs(targetPitch - dialogueTargetPitch) < 2.0F) {
            return;
        }
        dialogueFromYaw = player.getYRot();
        dialogueFromPitch = player.getXRot();
        dialogueTargetYaw = targetYaw;
        dialogueTargetPitch = targetPitch;
        dialogueStartNanos = System.nanoTime();
        dialogueFacingActive = true;
    }

    /**
     * 当前应钉死的玩家 yaw（度）。对话朝向激活时返回平滑插值值，否则返回固定入场朝向。
     * 单一写入点：tick 端与渲染帧端都调本方法，杜绝"服务端朝向 / 本地钉死"两处抢写导致的抽搐。
     */
    private static float currentLockYaw() {
        if (!dialogueFacingActive) {
            return lockYaw;
        }
        float k = (float) Math.max(0.0, Math.min(1.0,
                (System.nanoTime() - dialogueStartNanos) / (double) DIALOGUE_TURN_NANOS));
        float eased = CinematicEase.easef(k);
        return dialogueFromYaw + net.minecraft.util.Mth.wrapDegrees(dialogueTargetYaw - dialogueFromYaw) * eased;
    }

    /** 当前应钉死的玩家 pitch（度），与 {@link #currentLockYaw()} 同口径。 */
    private static float currentLockPitch() {
        if (!dialogueFacingActive) {
            return lockPitch;
        }
        float k = (float) Math.max(0.0, Math.min(1.0,
                (System.nanoTime() - dialogueStartNanos) / (double) DIALOGUE_TURN_NANOS));
        float eased = CinematicEase.easef(k);
        return dialogueFromPitch + (dialogueTargetPitch - dialogueFromPitch) * eased;
    }

    /** 当前是否处于输入锁定（任一演出进行中或预布置中，且未到「恢复操作」）。 */
    private static boolean locked() {
        if (CutsceneClient.isPreloading() || Plot2CutsceneClient.isPreloading()) {
            return true;
        }
        CutsceneSession session = CutsceneSession.active();
        if (session == null) {
            return false;
        }
        return session.elapsedSeconds() < session.restoreAt();
    }

    /**
     * 演出进行中、且玩家已打开暂停菜单（含从暂停菜单层层点进去的设置 / 选项子界面）。
     *
     * <p><b>2.8.24 重写</b>：旧实现用 {@code MC.isPaused()} 判定——漏洞在于单人下打开
     * <b>任何</b>界面（R 环形菜单 / Y 小地图设置 / H 玩家网络）世界都会暂停，于是输入锁
     * 误让位，界面开成、演出冻结、音乐独立声道续播（三合一症状）。现改为<b>严格白名单</b>：
     * 只有当当前屏确实在 {@link #menuScreens} 暂停链内（或就是暂停菜单本身）才算暂停上下文。
     * 物理冻结（{@link #onClientTickEnd}）不在此列，仍保留以免暂停期间玩家被解除钉住后坠落。</p>
     */
    private static boolean menuPaused() {
        if (!locked()) {
            return false;
        }
        if (CutsceneClock.isPaused()) {
            return true;
        }
        Screen s = MC.screen;
        return s != null && isPauseChainScreen(s);
    }

    /**
     * 「暂停链屏幕」严格判定（2.8.24 重写，照搬魔之逆鳞 isControlScreen 语义）。
     *
     * <p><b>核心修复</b>：删掉原版 {@code s.isPauseScreen()} 兜底——它默认返回 {@code true}，
     * 导致几乎所有第三方模组界面（Xaero / keybindtool / Create Mobile Packages…）被误判成
     * 暂停链放行，这正是 R/Y/H 穿透的根因。现只认三类：① 白名单 {@link #menuScreens} 内的屏
     * （从暂停菜单层层点进去的）；② {@link PauseScreen} 子类；③ 类名含 "pause" 的 UI 模组
     * 自研暂停屏（slate 等）。加载屏明确排除。</p>
     *
     * <p>本方法同时被 {@link CutsceneClock}（演出时钟冻结判定）与
     * {@link CutsceneDimensionScreen}（拦屏放行判定）复用，保证三侧口径一致。</p>
     */
    public static boolean isPauseChainScreen(@Nullable Screen s) {
        if (s == null) {
            return false;
        }
        // 加载屏绝不属于暂停链（先于一切判定排除）。
        if (CutsceneDimensionScreen.isLoadingScreen(s)) {
            return false;
        }
        // ① 白名单内（从暂停菜单进入的设置 / 选项 / 视频设置 / 光影等子界面）
        if (menuScreens.contains(s)) {
            return true;
        }
        // ② 原版暂停菜单
        if (s instanceof PauseScreen) {
            return true;
        }
        // ③ UI 模组自研暂停屏（slate 等类名含 pause）
        String name = s.getClass().getSimpleName().toLowerCase(java.util.Locale.ROOT);
        return name.contains("pause");
    }

    /**
     * 是否原版「系统重载 / 断开」界面——玩家在暂停菜单里切资源包 / 语言时原版弹出的进度屏。
     * 照搬魔之逆鳞 isSystemScreen 清单中<b>与资源重载相关</b>的几类；命中即中止演出、放行重载，
     * 不硬拦（硬拦会让原版卡在重载中途）。用 instanceof + 类名兜底跨 mod 换屏仍可识别。
     */
    private static boolean isSystemReloadScreen(@Nullable Screen s) {
        if (s == null) {
            return false;
        }
        // 资源重载进度屏 / 数据包重载失败 / 通用闷屏（"保存/重载中"）/ 断线屏
        String name = s.getClass().getName().toLowerCase(java.util.Locale.ROOT);
        return name.contains("progressscreen")
                || name.contains("genericdirtmessagescreen")
                || name.contains("datapackloadfailurescreen")
                || name.contains("receivinglevelscreen")
                || name.contains("disconnectedscreen")
                || name.contains("errscreen")
                || name.contains("outofmemoryscreen");
    }

    /** 演出开始时重置白名单与守卫标志。 */
    private static void resetUiGuard() {
        menuScreens.clear();
        screenGuardInitialized = false;
        reloadAbortSent = false;
    }

    /**
     * 因资源重载中止当前演出：本地 teardown 全部客户端 + 发通用 skip 包让服务端还原世界，
     * 并清空白名单。照搬魔之逆鳞「系统界面出现即 release」策略——重载不可硬拦，
     * 演出让路，代价是本段演出中断（用户 2.8.24 拍板）。
     */
    private static void abortForReload() {
        if (reloadAbortSent) {
            return;
        }
        reloadAbortSent = true;
        LOGGER_INFO("[narrative] resource/language reload detected — aborting cutscene to let reload proceed");
        try {
            NarrativeClientEvents.abortAllLocal();
        } catch (Throwable t) {
            // 兜底：即使某客户端 teardown 失败，也尽力发服务端包
        }
        try {
            NarrativePackets.INSTANCE.sendToServer((Object) new CutsceneSkipPacket());
        } catch (Throwable t) {
            // 单人/集成服发包失败不致命
        }
        menuScreens.clear();
    }

    private static void LOGGER_INFO(String msg) {
        org.slf4j.LoggerFactory.getLogger("etbw2_narrative").info(msg);
    }

    // ==================== 每 tick：锁转向 / 锁槽位 / 排空按键 ====================

    @SubscribeEvent
    public static void onClientTickStart(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) {
            return;
        }
        boolean lock = locked();
        if (!lock) {
            engaged = false;
            screenGuardInitialized = false;
            reloadAbortSent = false;
            menuScreens.clear();
            return;
        }
        // 2.8.24「触发即关 UI」：演出第一个 tick 主动关掉任何已开界面（暂停除外）。
        // 避免触发前开着的地图 / 环形菜单在演出中残留、干扰取景与判定。
        if (!screenGuardInitialized) {
            screenGuardInitialized = true;
            menuScreens.clear();
            reloadAbortSent = false;
            Screen cur = MC.screen;
            if (cur != null && !isPauseChainScreen(cur)) {
                MC.setScreen((Screen) null);
            }
        }
        if (menuPaused()) {
            return; // 暂停上下文：不排空按键，暂停菜单 / 设置界面正常响应
        }
        // —— 按键排空：把这些功能键在本 tick 内消费掉，对应行为不再触发 ——
        try {
            var o = MC.options;
            o.keyInventory.consumeClick();
            o.keyChat.consumeClick();
            o.keyCommand.consumeClick();
            o.keySocialInteractions.consumeClick();
            o.keySwapOffhand.consumeClick();
            o.keyDrop.consumeClick();
            o.keyPickItem.consumeClick();
            o.keyTogglePerspective.consumeClick();
            for (var key : o.keyHotbarSlots) {
                key.consumeClick();
            }
        } catch (Throwable ignored) {
        }
    }

    @SubscribeEvent
    public static void onClientTickEnd(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        boolean lock = locked();
        LocalPlayer player = MC.player;
        if (!lock) {
            engaged = false;
            dialogueFacingActive = false;
            if (frozen) {
                // —— 解锁后的宽限门：脚下区块回到客户端才恢复物理（防「操控已恢复但
                // 脚下没有地面」的坠落窗口；服务端收尾已先归还区块中心与 5×5 视野）——
                if (player == null || !player.isAlive()
                        || graceTicks++ >= GRACE_MAX_TICKS || chunkUnderPlayerLoaded()) {
                    unfreeze(player);
                } else {
                    // 宽限期不钉位置：接受服务端收尾的位置还原包；仅维持无碰撞 + 零动量
                    player.noPhysics = true;
                    player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
                }
            }
            return;
        }
        if (player == null || !player.isAlive()) {
            engaged = false;
            unfreeze(null);
            return;
        }
        if (!engaged) {
            // 锁定基准：演出开始时服务端已面向对话者（同位置传送同步过旋转）
            engaged = true;
            lockYaw = player.getYRot();
            lockPitch = player.getXRot();
            lockSlot = player.getInventory().selected;
        }
        if (!frozen) {
            frozen = true;
            graceTicks = 0;
            savedNoPhysics = player.noPhysics;
            frozenX = player.getX();
            frozenY = player.getY();
            frozenZ = player.getZ();
        }
        // —— 物理冻结：无碰撞 + 零动量 + 硬钉位置（客户端不再坠落；区块未加载时
        //    位置逐 tick 回钉，单 tick 重力位移 ~0.08 格不积累）——
        player.noPhysics = true;
        player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        player.fallDistance = 0.0F;
        double ddx = player.getX() - frozenX;
        double ddy = player.getY() - frozenY;
        double ddz = player.getZ() - frozenZ;
        double dd2 = ddx * ddx + ddy * ddy + ddz * ddz;
        if (dd2 > SERVER_TELEPORT_SQR) {
            // 服务端位置纠正（≥8 格的硬传送）到达：采纳新坐标作为冻结锚点
            frozenX = player.getX();
            frozenY = player.getY();
            frozenZ = player.getZ();
        } else {
            player.absMoveTo(frozenX, frozenY, frozenZ, player.getYRot(), player.getXRot());
        }
        if (menuPaused()) {
            // 暂停上下文：上面的物理冻结照常保留（防止解除钉住后坠落），
            // 但锁转向 / 锁槽位让位——暂停菜单及其子界面的鼠标点击、键盘操作不受干预
            return;
        }
        // —— 鼠标转向锁定：每 tick 重置玩家旋转（滑动鼠标不再转向）——
        // 2.8.27：BOSS 对话期间改为钉到"平滑转向 BOSS"的插值朝向（服务端包驱动），
        // 非对话段仍钉到固定入场朝向。tick 端与渲染帧端同口径，单一写入点防抽搐。
        float yawNow = currentLockYaw();
        float pitchNow = currentLockPitch();
        player.setYRot(yawNow);
        player.setXRot(pitchNow);
        player.yHeadRot = yawNow;
        // —— 手持锁定：快捷栏选中槽位还原 ——
        try {
            player.getInventory().selected = lockSlot;
        } catch (Throwable ignored) {
        }
    }

    /**
     * 渲染帧级转向钉死（v2.2.8 第 7 批）——加载界面 / 跨维度加载屏「视角能转又弹回」根因修复。
     *
     * <p>{@link #onClientTickEnd} 只在每 tick（20Hz）把玩家旋转钉回锁定值，而鼠标转向
     * （{@code MouseHandler.turnPlayer}）是<b>每渲染帧</b>（60Hz+）发生的。帧间隙里鼠标
     * 改动玩家 yaw → 透过未被黑幕盖住的聊天栏区域能看到视角跟着鼠标转；下一 tick 到来
     * 时又被钉回触发朝向 → 表现为「转的同时瞬间弹回」。预加载黑屏、跨维度加载屏、演出
     * 全程都存在这个帧间隙窗口。</p>
     *
     * <p>这里在渲染帧最前（{@link TickEvent.RenderTickEvent#PRE}）再钉一次，确保每帧渲染
     * 用的都是锁定的触发朝向，视角彻底不随鼠标转动。捕获基准与 {@link #onClientTickEnd}
     * 同口径（首次 locked 时的玩家朝向）；暂停上下文让位。纯客户端输入层改动，不触碰
     * 任何机位 / 时间轴 / 分镜逻辑。</p>
     */
    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START) {
            return;
        }
        if (!locked() || menuPaused()) {
            return;
        }
        LocalPlayer player = MC.player;
        if (player == null || !player.isAlive()) {
            return;
        }
        if (!engaged) {
            // 与 tick 端同口径：锁定基准 = 进入演出瞬间的玩家朝向
            engaged = true;
            lockYaw = player.getYRot();
            lockPitch = player.getXRot();
            lockSlot = player.getInventory().selected;
        }
        // 每渲染帧钉死朝向：鼠标 delta 在本帧 handleMouseInput 里改过的 yaw 立即被覆盖，
        // 渲染用的始终是"对话平滑朝向"或触发瞬间视角（与 tick 端同口径，防两处抢写抽搐）
        float yawNow = currentLockYaw();
        float pitchNow = currentLockPitch();
        player.setYRot(yawNow);
        player.setXRot(pitchNow);
        player.yHeadRot = yawNow;
    }

    /** 玩家脚下区块是否已在客户端加载（未加载 = 远端镜头窗口 / 区块回流中）。 */
    private static boolean chunkUnderPlayerLoaded() {
        try {
            if (MC.level == null || MC.player == null) {
                return true;
            }
            int cx = MC.player.blockPosition().getX() >> 4;
            int cz = MC.player.blockPosition().getZ() >> 4;
            return MC.level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false) != null;
        } catch (Throwable t) {
            return true;
        }
    }

    private static void unfreeze(@Nullable LocalPlayer player) {
        frozen = false;
        graceTicks = 0;
        if (player != null) {
            try {
                player.noPhysics = savedNoPhysics;
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * 冻结且<b>脚下区块未加载</b>（远端镜头窗口）时隐藏本地玩家渲染（v1.5.9 方案 A）：
     * 此窗口内相机在远端舞台，玩家不在画面中，隐藏可杜绝任何视角下出现「坠落中的玩家模型」；
     * 开场对话等本地镜头（脚下区块已加载）正常显示玩家。宽限门通过、物理恢复后自动恢复显示。
     */
    @SubscribeEvent
    public static void onRenderPlayer(RenderPlayerEvent.Pre event) {
        if (event.getEntity() != MC.player) {
            return;
        }
        // v1.6.0：plot2 中段（玩家已传送到场景，非对话/收尾镜头）按分镜隐藏玩家本体
        if (Plot2CutsceneClient.isActive() && Plot2CutsceneClient.playerHiddenNow()) {
            event.setCanceled(true);
            return;
        }
        // 2.2.7：plot4 污秽群系实景段（玩家传送至群系取景点，不出镜）隐藏本地玩家渲染
        if (Plot4CutsceneClient.sceneHidesPlayer()) {
            event.setCanceled(true);
            return;
        }
        // 2.2.7 地形渲染修复：plot1 村庄实景段（玩家真实传送到村庄，不出镜）——
        // 复用 plot4 的隐藏方案。此窗口内相机在村庄拍演示村民，玩家本体不应出现在画面里。
        if (CutsceneClient.villageSceneHidesPlayer()) {
            event.setCanceled(true);
            return;
        }
        // v1.5.9 兜底：冻结且脚下区块未加载（远端镜头窗口）时隐藏，防坠空中玩家模型出现
        if (frozen && !chunkUnderPlayerLoaded()) {
            event.setCanceled(true);
        }
    }

    // ==================== plot1 村庄实景段：压制 shadow_fog 削减视距迷雾 ====================

    /** 同一渲染帧内暂存的「被削减前」原版视锥距离。 */
    private static float sceneFogFar;
    private static float sceneFogNear;

    /**
     * HIGHEST：在 shadow_fog 的 {@code FogHandler.onRenderFog}（默认优先级）之前记录
     * 原版 far/near。只在 plot1 暗影之日活跃期（含村庄实景段）生效，
     * 其他演出 / 正常游戏完全不干预。
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderFogCapture(ViewportEvent.RenderFog event) {
        if (!CutsceneClient.fogCullSuppressed()) {
            return;
        }
        sceneFogFar = event.getFarPlaneDistance();
        sceneFogNear = event.getNearPlaneDistance();
    }

    /**
     * LOWEST + {@code receiveCanceled}：shadow_fog 的 {@code FogHandler.onRenderFog} 在
     * {@code fogEnabled=true} 且玩家未穿全套暗影甲时把 far plane 压到
     * {@code fogStart + fogRange}（默认约 60）并 {@code setCanceled(true)}。这会把
     * 村庄实景段的村庄方块、以及实景段结束后触发点的远处地形整片裁掉，只留纯紫雾色
     * （用户实测「纯紫背景、方块不渲染」「远处本来已渲染的地形突然消失」）。
     *
     * <p>这里把 far/near 恢复成原版值：紫日雾色 / 天空 / 边框 / BGM 全部保留
     * （服务端 {@code fogEnabled} 不动，{@code isShadowSunActive()} 仍为 true），只让
     * 村庄方块重新进入渲染视锥。不改 {@link CutsceneClock}，不碰客户端逐帧时钟换算。</p>
     */
    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onRenderFogRestore(ViewportEvent.RenderFog event) {
        if (!CutsceneClient.fogCullSuppressed() || !event.isCanceled()) {
            return;
        }
        event.setFarPlaneDistance(sceneFogFar);
        event.setNearPlaneDistance(sceneFogNear);
    }

    // ==================== 移动输入清零 ====================

    @SubscribeEvent
    public static void onMovementInput(MovementInputUpdateEvent event) {
        if (!locked() || menuPaused()) {
            return;
        }
        Input input = event.getInput();
        input.forwardImpulse = 0.0F;
        input.leftImpulse = 0.0F;
        input.up = false;
        input.down = false;
        input.left = false;
        input.right = false;
        input.jumping = false;
        input.shiftKeyDown = false;
    }

    // ==================== 攻击 / 使用拦截 ====================

    /**
     * 过场期间拦截攻击 / 使用输入。
     * 否则玩家左键会命中并试图攻击相机分离锚点（隐形盔甲架），
     * 触发服务端 {@code Player ... tried to attack an invalid entity} 告警。
     */
    @SubscribeEvent
    public static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        if (!locked() || menuPaused()) {
            return;
        }
        if (event.isAttack() || event.isUseItem()) {
            event.setCanceled(true);
        }
    }

    // ==================== GUI 严格白名单拦截（2.8.24，照搬魔之逆鳞） ====================

    /**
     * 演出期间的界面准入（严格白名单制）。
     *
     * <p><b>判定顺序</b>：</p>
     * <ol>
     *   <li>非演出 / 目标为 null（关界面）→ 放行；</li>
     *   <li><b>系统重载界面</b>（切资源包 / 语言触发的 ProgressScreen 等）→ 中止演出 +
     *       放行重载（不硬拦，否则原版卡死）；</li>
     *   <li>已在暂停链上下文（白名单非空）→ 新屏纳入白名单、放行（暂停菜单内功能一律可走，
     *       含光影切换）；</li>
     *   <li>目标是暂停菜单本身（ESC）→ 清空白名单、设为链根、放行；</li>
     *   <li>其余一律拦截——R/Y/H 等快捷键直接弹出的界面因无链根全部落此分支。</li>
     * </ol>
     *
     * <p>关键区别于旧版：删掉了 {@code isPauseScreen()} 兜底与 {@code MC.isPaused()} 让位，
     * 不再「任何界面一开世界就暂停 → 输入锁整体让位」。现在只有从暂停菜单进入的界面链放行。</p>
     */
    @SubscribeEvent
    public static void onScreenOpening(ScreenEvent.Opening event) {
        if (!locked()) {
            return;
        }
        Screen next = event.getNewScreen();
        if (next == null) {
            return; // 关闭界面（ESC 关暂停菜单 / 保存退出）一律放行
        }
        // ① 系统重载界面：中止演出、放行重载（切资源包 / 语言）
        if (isSystemReloadScreen(next)) {
            abortForReload();
            return;
        }
        // ② 已在暂停链上下文（白名单非空）：后续界面纳入白名单、放行
        //    —— 暂停菜单内功能一律可走（设置 / 选项 / 视频设置 / 光影 / 语言 / 资源包）
        if (!menuScreens.isEmpty()) {
            menuScreens.add(next);
            return;
        }
        // ③ 暂停菜单本身：设为链根
        if (next instanceof PauseScreen) {
            menuScreens.clear();
            menuScreens.add(next);
            return;
        }
        // ④ 其余一律拦截（R 环形菜单 / Y 小地图设置 / H 玩家网络 / 物品栏 / 聊天等）
        event.setCanceled(true);
    }
}
