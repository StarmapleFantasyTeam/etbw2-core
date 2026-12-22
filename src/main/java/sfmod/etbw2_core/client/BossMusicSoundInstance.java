package sfmod.etbw2_core.client;

import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import sfmod.etbw2_core.init.ModSounds;

/**
 * BOSS 战斗 BGM 实例。
 * <p>
 * 使用 {@link SoundSource#RECORDS} 音源，原版 MusicManager 只管理 MUSIC 音源，
 * 因此任何游戏音乐、环境音都无法停止或压低本 BGM（叠加于任何音乐之上且不可被覆盖）。
 * <p>
 * 采用原生 {@code looping=true} 实现无缝循环；进入战斗时若 {@code immediate=true}
 * 则直接满音量，否则从 0 淡入；脱战时调用 {@link #fadeOut()} 进行 2 秒淡出。
 */
public class BossMusicSoundInstance extends AbstractTickableSoundInstance {

    /** 单次淡入/淡出时长（秒） */
    public static final float FADE_SECONDS = 2.0f;

    private final float targetVolume = 1.0f;
    private Phase phase = Phase.FADE_IN;

    public BossMusicSoundInstance(boolean immediate) {
        super(ModSounds.BOSS_FIGHT_MUSIC.get(), SoundSource.RECORDS, RandomSource.create());
        this.attenuation = SoundInstance.Attenuation.NONE;
        this.relative = true;
        this.looping = true;
        this.volume = immediate ? targetVolume : 0.0f;
    }

    /** 触发淡出（2 秒后自然停止） */
    public void fadeOut() {
        phase = Phase.FADE_OUT;
    }

    @Override
    public void tick() {
        if (phase == Phase.DONE) return;

        float step = targetVolume / (FADE_SECONDS * 20f);
        switch (phase) {
            case FADE_IN:
                this.volume = Math.min(targetVolume, this.volume + step);
                if (this.volume >= targetVolume) {
                    this.volume = targetVolume;
                    phase = Phase.PLAYING;
                }
                break;
            case PLAYING:
                break;
            case FADE_OUT:
                this.volume -= step;
                if (this.volume <= 0.001f) {
                    this.volume = 0.0f;
                    phase = Phase.DONE;
                }
                break;
        }
    }

    @Override
    public boolean isStopped() {
        return phase == Phase.DONE;
    }

    private enum Phase { FADE_IN, PLAYING, FADE_OUT, DONE }
}
