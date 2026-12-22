package sfmod.etbw2.narrative.client;

import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;

/**
 * 主题曲《暗影笼罩》的声音实例——一次性播放（非循环），唱片机声道（RECORDS）、
 * 相对定位、无衰减，与客户端字幕时间轴严格同步（在 {@code CutsceneTimeline.THEME}
 * 时刻由 CutsceneClient 起播）。
 *
 * <p><b>2.2.7 独立标签机制</b>：Forge 1.20.1 不允许新增 {@code SoundSource} 枚举值，
 * 因此「剧情配乐独立标签」落地为<b>独立声道 + 实例类型白名单</b>——主题曲挂
 * {@code SoundSource.RECORDS} 而非 {@code MUSIC}。关键收益：shadow_fog 等外部模组的
 * BGM 状态机（如 {@code BGMHandler.playBgm()}）会调用
 * {@code SoundManager.stop(null, SoundSource.MUSIC)} 按 MUSIC 声道一刀切停曲，
 * 剧情演出中激活暗影之日的瞬间会连带杀掉剧情配乐；迁移到 RECORDS 后此类停曲
 * 调用不再殃及主题曲（{@link CutsceneMusicGuard} 的压制白名单按实例类型放行）。
 * 注意：主题曲音量此后跟随「唱片机/自动点唱机」滑块而非「音乐」滑块。</p>
 */
public class CutsceneThemeInstance extends AbstractSoundInstance {

    public CutsceneThemeInstance(SoundEvent soundEvent) {
        super(soundEvent, SoundSource.RECORDS, RandomSource.create());
        this.volume = 1.0F;
        this.pitch = 1.0F;
        this.looping = false;
        this.delay = 0;
        this.relative = true;
        this.attenuation = SoundInstance.Attenuation.NONE;
        this.x = 0.0D;
        this.y = 0.0D;
        this.z = 0.0D;
    }

    @Override
    public boolean isLooping() {
        return false;
    }

    @Override
    public String toString() {
        return "CutsceneThemeInstance[" + this.getLocation() + "]";
    }
}
