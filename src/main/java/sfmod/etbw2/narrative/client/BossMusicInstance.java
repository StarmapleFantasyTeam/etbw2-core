package sfmod.etbw2.narrative.client;

import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;

/**
 * 战斗 BGM 的声音实例——无缝循环的关键。
 *
 * <p>参数与 vanilla 背景音乐保持一致（音乐源、相对定位、无衰减、音调 1.0），
 * 但把 {@code looping} 置为 true 且 {@code delay = 0}：SoundEngine 据此走
 * {@code shouldLoopAutomatically}（isLooping &amp;&amp; delay &lt;= 0）分支，
 * 由 OpenAL 在缓冲区末端自动回到开头，实现无空隙循环，也无需任何手动重排。</p>
 *
 * <p>SoundSource 取 MUSIC，因此战斗 BGM 直接受游戏内「音乐」音量滑块控制，
 * 与 vanilla 音乐轨道的优先级一致，不会串到别的音量分类。</p>
 */
public class BossMusicInstance extends AbstractSoundInstance {

    public BossMusicInstance(SoundEvent soundEvent, float volume) {
        super(soundEvent, SoundSource.MUSIC, RandomSource.create());
        this.volume = volume;
        this.pitch = 1.0F;
        // —— 无缝循环三要素 ——
        this.looping = true;
        this.delay = 0;
        // —— 与 vanilla 音乐一致的定位/衰减 ——
        this.relative = true;
        this.attenuation = SoundInstance.Attenuation.NONE;
        this.x = 0.0D;
        this.y = 0.0D;
        this.z = 0.0D;
    }

    @Override
    public boolean isLooping() {
        return true;
    }

    /** 覆写 toString 便于在日志/sound 调试面板里区分原版音乐与战斗 BGM。 */
    @Override
    public String toString() {
        return "BossMusicInstance[" + this.getLocation() + "]";
    }
}
