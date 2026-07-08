package sfmod.etbw2_core.client;

import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.network.packets.BossMusicPacket;

/**
 * BOSS BGM 客户端处理器。
 * <p>
 * 监听 {@link BossMusicPacket.ClientBossMusicEvent} 控制播放/停止，
 * 通过 {@link TickEvent.ClientTickEvent} 调度循环交叉淡入淡出。
 * <p>
 * 交叉淡入淡出时序（手动循环模式）：
 * <ul>
 *   <li>曲目结束前 1 秒：当前实例开始淡出（1 秒）→ 触发 {@link #scheduleNextLoop()}</li>
 *   <li>下一 tick：创建新实例，从 0 音量起 0.5 秒淡入</li>
 *   <li>两实例在 1 秒窗口内交叉过渡</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = ShadowLoom.MODID, value = Dist.CLIENT)
public class BossMusicHandler {

    /** 当前正在播放的 BOSS BGM 实例 */
    private static BossMusicSoundInstance currentMusic = null;

    /** 是否等待在下一 tick 创建交叉过渡的新实例 */
    private static volatile boolean pendingNextLoop = false;

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return; // END 阶段执行

        if (pendingNextLoop) {
            pendingNextLoop = false;
            startLoopInstance();
        }
    }

    @SubscribeEvent
    public static void onBossMusicEvent(BossMusicPacket.ClientBossMusicEvent event) {
        if (event.enterCombat && !event.stopMusic) {
            // 进入战斗 → 播放 BGM（初次无淡入）
            startFirstPlay();
        } else if (event.stopMusic && !event.enterCombat) {
            // 退出战斗/死亡 → 停止 BGM（带淡出）
            stopMusic();
        }
    }

    /** 初次播放：满音量，无淡入 */
    private static void startFirstPlay() {
        if (currentMusic != null) {
            Minecraft.getInstance().getSoundManager().stop(currentMusic);
            currentMusic = null;
        }
        pendingNextLoop = false;
        currentMusic = new BossMusicSoundInstance(true); // firstPlay=true
        Minecraft.getInstance().getSoundManager().play(currentMusic);
        ShadowLoom.LOGGER.debug("BOSS BGM 初次播放（无淡入）");
    }

    /** 循环播放：0.5 秒淡入（由 BossMusicSoundInstance 内部控制） */
    private static void startLoopInstance() {
        currentMusic = new BossMusicSoundInstance(false); // firstPlay=false
        Minecraft.getInstance().getSoundManager().play(currentMusic);
        ShadowLoom.LOGGER.debug("BOSS BGM 循环交叉淡入");
    }

    /** 停止 BGM（2 秒淡出） */
    private static void stopMusic() {
        pendingNextLoop = false; // 取消待定的下一轮
        if (currentMusic != null) {
            currentMusic.fadeOut();
            ShadowLoom.LOGGER.debug("BOSS BGM 开始淡出（2秒）");
            currentMusic = null;
        }
    }

    /** 由 BossMusicSoundInstance 在交叉淡入淡出点时调用 */
    public static void scheduleNextLoop() {
        pendingNextLoop = true;
    }
}
