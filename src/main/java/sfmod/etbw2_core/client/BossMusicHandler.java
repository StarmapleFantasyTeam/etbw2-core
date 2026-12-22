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
 * 监听 {@link BossMusicPacket.ClientBossMusicEvent} 控制播放/停止。
 * <p>
 * 行为：
 * <ul>
 *   <li>进入战斗（enterCombat）：若当前没有在播放则开始循环 BGM；已在播放则忽略，
 *       避免重复触发（如第二阶段、第二轮）导致 BGM 被重启/打断。</li>
 *   <li>脱战/死亡（stopMusic）：触发当前 BGM 2 秒淡出后停止。</li>
 * </ul>
 * BGM 由 {@link BossMusicSoundInstance} 内部以 {@code looping=true} 自行无缝循环，
 * 使用 {@code RECORDS} 音源，因此任何游戏音乐/环境音/怪物音效都无法压低或停止它。
 * <p>
 * <b>原版 BGM 重叠处理</b>：原版 {@code MusicManager} 只管理 {@code MUSIC} 音源，
 * 与战斗 BGM 的 {@code RECORDS} 音源互不干涉，若不处理两者会同时播放。
 * 这里在战斗期间（以及战斗 BGM 淡出完成前）每帧调用
 * {@code MusicManager.stopPlaying()} 强制原版 {@code MUSIC} 音源不发声，
 * 从而战斗时<b>只听得到专属战斗 BGM</b>，淡出结束后才放行原版音乐自然恢复。
 */
@Mod.EventBusSubscriber(modid = ShadowLoom.MODID, value = Dist.CLIENT)
public class BossMusicHandler {

    /** 当前正在播放的 BOSS BGM 实例（淡出完成后仍保留引用，待下次进入战斗时替换） */
    private static BossMusicSoundInstance currentMusic = null;

    /** 是否处于 BOSS 战斗（true 时战斗 BGM 正在循环） */
    private static boolean active = false;

    /** 是否屏蔽原版 MUSIC 音源音乐（战斗中 + 战斗 BGM 淡出未完期间保持） */
    private static boolean blockingOriginal = false;

    @SubscribeEvent
    public static void onBossMusicEvent(BossMusicPacket.ClientBossMusicEvent event) {
        if (event.enterCombat && !event.stopMusic) {
            // 进入战斗 → 播放 BGM（幂等：已在播放则不打断）
            startMusic();
        } else if (event.stopMusic && !event.enterCombat) {
            // 退出战斗/死亡 → 停止 BGM（带淡出）
            stopMusic();
        }
    }

    /**
     * 每帧客户端 tick：只要需要屏蔽原版音乐，就停掉 {@code MusicManager}
     * 正在播放的任何 MUSIC 音源音乐，使战斗期间只听得到专属战斗 BGM。
     * 直到战斗 BGM 完全淡出停止后才解除屏蔽，让原版音乐自然恢复。
     */
    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !blockingOriginal) {
            return;
        }
        Minecraft.getInstance().getMusicManager().stopPlaying();
        // 已脱战且战斗 BGM 完全停止 → 解除屏蔽，原版音乐恢复
        if (!active && currentMusic != null && currentMusic.isStopped()) {
            blockingOriginal = false;
        }
    }

    /** 开始播放：若已在播放则忽略，避免重复触发导致重启/被顶掉 */
    private static void startMusic() {
        if (currentMusic != null && !currentMusic.isStopped()) {
            return;
        }
        // 立即停掉任何正在播放的原版 BGM，避免与战斗 BGM 重叠
        Minecraft.getInstance().getMusicManager().stopPlaying();
        active = true;
        blockingOriginal = true;
        currentMusic = new BossMusicSoundInstance(true); // 初次满音量，无淡入
        Minecraft.getInstance().getSoundManager().play(currentMusic);
        ShadowLoom.LOGGER.debug("BOSS BGM 开始播放（循环），已屏蔽原版 BGM");
    }

    /** 停止 BGM（2 秒淡出）。淡出完成前继续屏蔽原版音乐，避免过渡重叠 */
    private static void stopMusic() {
        active = false; // 不再视为"战斗中"，但 blockingOriginal 保持到淡出结束
        if (currentMusic != null && !currentMusic.isStopped()) {
            currentMusic.fadeOut();
            ShadowLoom.LOGGER.debug("BOSS BGM 开始淡出（2秒），原版 BGM 保持屏蔽至淡出完成");
        } else {
            blockingOriginal = false;
        }
    }
}
