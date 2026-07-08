package sfmod.etbw2_core.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.sounds.SoundSource;
import sfmod.etbw2_core.init.ModSounds;

/**
 * BOSS 战斗背景音乐 SoundInstance。
 * <p>
 * 行为：
 * <ul>
 *   <li>初次播放（Boss 召唤）：立即全音量，无淡入</li>
 *   <li>后续循环：0.5 秒淡入，提前 1 秒从上一轮交叉过渡</li>
 *   <li>脱战/死亡时：调用 {@link #fadeOut()} 2 秒淡出并停止</li>
 * </ul>
 * <p>
 * 不启用原生 {@code looping=true}，改为手动循环 + 交叉淡入淡出。
 * 循环时机由 {@link #SOUND_DURATION_TICKS} 预估曲目时长控制。
 */
public class BossMusicSoundInstance extends AbstractSoundInstance implements TickableSoundInstance {

    /** 预估曲目时长（tick）。7.6MB OGG ≈ 180 秒 = 3600 tick */
    public static final int SOUND_DURATION_TICKS = 3600;

    /** 循环淡入时长：0.5 秒 = 10 tick */
    private static final int FADE_IN_TICKS = 10;

    /** 交叉淡出提前量：1 秒 = 20 tick（用于循环交叉过渡） */
    private static final int CROSSFADE_LEAD_TICKS = 20;

    /** 脱战/死亡淡出时长：2 秒 = 40 tick */
    private static final int FADE_OUT_TICKS = 40;

    private boolean stopped = false;
    private boolean fadingIn = false;
    private boolean fadingOut = false;
    private int fadeTimer = 0;
    private int elapsedTicks = 0;

    /** 淡出期间的淡出总时长 */
    private int fadeOutDuration = CROSSFADE_LEAD_TICKS;

    /** 以当前音量作为淡出基准 */
    private float baseVolume = 1.0f;

    /**
     * @param firstPlay true=初次播放（满音量，无淡入）；false=循环播放（0 音量起，0.5 秒淡入）
     */
    public BossMusicSoundInstance(boolean firstPlay) {
        super(ModSounds.BOSS_FIGHT_MUSIC.get(), SoundSource.MUSIC, SoundInstance.createUnseededRandom());
        this.looping = false; // 手动循环，不依赖原声引擎
        this.attenuation = SoundInstance.Attenuation.NONE;
        this.relative = true;
        if (firstPlay) {
            this.volume = 1.0f;
        } else {
            this.volume = 0.0f;
            this.fadingIn = true;
        }
    }

    @Override
    public void tick() {
        if (stopped) return;

        elapsedTicks++;

        // 淡入处理
        if (fadingIn) {
            fadeTimer++;
            this.volume = Math.min((float) fadeTimer / FADE_IN_TICKS, 1.0f);
            if (fadeTimer >= FADE_IN_TICKS) {
                fadingIn = false;
                this.volume = 1.0f;
            }
        }

        // 淡出处理
        if (fadingOut) {
            fadeTimer++;
            float progress = (float) fadeTimer / fadeOutDuration;
            this.volume = Math.max(0.0f, baseVolume * (1.0f - progress));
            if (fadeTimer >= fadeOutDuration) {
                this.stopped = true;
                this.volume = 0.0f;
                Minecraft.getInstance().getSoundManager().stop(this);
            }
        }

        // 提前 1 秒发起循环交叉淡入淡出（仅在未淡出状态下触发）
        if (!fadingOut && !stopped && elapsedTicks >= SOUND_DURATION_TICKS - CROSSFADE_LEAD_TICKS) {
            beginCrossfade();
        }
    }

    /** 开始交叉淡出并通知 Handler 准备下一轮播放 */
    private void beginCrossfade() {
        fadingOut = true;
        fadeTimer = 0;
        fadeOutDuration = CROSSFADE_LEAD_TICKS;
        baseVolume = this.volume;
        BossMusicHandler.scheduleNextLoop();
    }

    /** 脱战/死亡时调用：2 秒淡出 */
    public void fadeOut() {
        if (fadingOut || stopped) return;
        fadingIn = false;
        fadingOut = true;
        fadeTimer = 0;
        fadeOutDuration = FADE_OUT_TICKS;
        baseVolume = this.volume;
    }

    @Override
    public boolean isStopped() {
        return stopped;
    }
}
