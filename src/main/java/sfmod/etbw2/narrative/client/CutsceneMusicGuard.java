package sfmod.etbw2.narrative.client;

import com.google.common.collect.Multimap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.sounds.SoundSource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * 剧情配乐「全量压制」（2.2.7 补全）：演出压制期内阻断一切非本 CG 主题曲的音乐类声音。
 *
 * <p><b>旧实现的盲区</b>：{@link BossMusicManager} 压制期只有两招 ——
 * {@code MC.getMusicManager().stopPlaying()}（压原版 MusicManager 单轨）与停掉本模组自有
 * {@code activeInstance}。但大量模组的专属 BGM（暗影之日、灾变系几乎所有 BOSS、最终 BOSS、
 * 蜂后剧情触发的暗影之日事件等）都是直接 {@code SoundManager.play(SoundInstance)} 播放的
 * 循环实例，根本不走原版 MusicManager，于是与剧情主题曲《暗影笼罩》等同时播放、互相重叠。</p>
 *
 * <p><b>本类两层覆盖</b>：</p>
 * <ol>
 *   <li>{@link #onPlaySound(PlaySoundEvent)}：压制期内，凡 {@code SoundSource.MUSIC / RECORDS}
 *       且非 {@link CutsceneThemeInstance}（本 CG 主题曲白名单）的实例，一律
 *       {@code event.setSound(null)} 阻止其<b>起播</b> —— 覆盖「剧情进行中才触发」的
 *       暗影之日 / BOSS BGM。Forge 的 PlaySoundEvent 非 Cancelable，但允许 setSound(null)。</li>
 *   <li>{@link #stopActiveMusic()}：在压制开始瞬间，反射遍历 {@code SoundEngine}
 *       {@code instanceBySource} 里 {@code MUSIC} 源的<b>已起播</b>实例，逐个
 *       {@code SoundManager.stop(...)} —— 覆盖「剧情开始前就在响」的暗影之日 / 维度 BGM。
 *       反射用「按字段类型匹配」而非字段名，天然兼容开发环境名与生产 SRG 名。</li>
 * </ol>
 *
 * <p>非音乐源（MASTER 的 plot4 机械损坏 SFX、玩家 / 方块 / 天气音效）一律放行；
 * 压制结束（{@link CutsceneSubtitleClient#isSuppressing()} 为 false）后所有声音自动放行。</p>
 *
 * <p><b>2.2.7 补全</b>：压制解除时反射复位 shadow_fog {@code BGMHandler.bgmPlaying}——
 * 压制期内其暗影之日 BGM 起播被 {@code setSound(null)} 拦截，但其状态机仍置
 * {@code bgmPlaying=true}，若暗影之日事件跨演出持续，解除压制后它会「以为自己在播」
 * 而永不重播；复位后其状态机下一 tick 重新 {@code playBgm()}，即
 * 「剧情结束后恢复相应 BGM」（状态驱动的 BGM 恢复；一次性事件 BGM 无通用机制不补播）。</p>
 */
@Mod.EventBusSubscriber(modid = Etbw2Narrative.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class CutsceneMusicGuard {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);
    private static final Minecraft MC = Minecraft.getInstance();

    private CutsceneMusicGuard() {
    }

    /**
     * 压制是否生效：字幕压制计时进行中，或当前激活会话要求压制外部音乐。
     *
     * <p>后者覆盖 plot1 这类「压制秒数配置（105s）短于演出总时长（198s）」的场景，
     * 保证整场演出不漏压；而 hydecg / doomstarcg 把 {@link CutsceneSession#suppressForeignMusic()}
     * 覆盖为 {@code false}，此处即返回 false，维度环境曲自然延续。</p>
     */
    private static boolean suppressionActive() {
        if (CutsceneSubtitleClient.isSuppressing()) {
            return true;
        }
        CutsceneSession session = CutsceneSession.active();
        return session != null && session.suppressForeignMusic();
    }

    /** 压制状态边沿记忆（上一 tick 是否处于压制）。 */
    private static boolean suppressionPrev;

    /**
     * 剧情配乐白名单标签（2.2.7 独立标签机制）：只有本模组 {@link CutsceneThemeInstance}
     * 在压制期放行（RECORDS 独立声道，免疫外部模组 {@code stop(null, MUSIC)} 一刀切）。
     */
    private static boolean isCutsceneMusic(SoundInstance sound) {
        return sound instanceof CutsceneThemeInstance;
    }

    /**
     * 每 tick 检测压制 true→false 下降沿（由 {@link CutsceneSubtitleClient#onClientTick()}
     * 驱动）。下降沿瞬间执行外部 BGM 恢复兜底：复位 shadow_fog BGM 状态机。
     */
    public static void tickSuppressionEdge() {
        boolean active = suppressionActive();
        if (suppressionPrev && !active) {
            resetShadowFogBgmState();
        }
        suppressionPrev = active;
    }

    /**
     * 反射复位 shadow_fog {@code BGMHandler.bgmPlaying}（best-effort）。
     * shadow_fog 缺席 / 类或字段变更时静默跳过，绝不影响正常流程。
     */
    private static void resetShadowFogBgmState() {
        try {
            Class<?> handler = Class.forName("sfmod.etbw2_addon.shadow_fog.client.BGMHandler");
            Field f = handler.getDeclaredField("bgmPlaying");
            f.setAccessible(true);
            if (f.getBoolean(null)) {
                f.setBoolean(null, false);
                LOGGER.info("[Cutscene] shadow_fog BGM state reset (bgmPlaying=false) — event BGM can resume");
            }
        } catch (Throwable ignored) {
            // shadow_fog 未安装：无 BGM 需要恢复，静默跳过
        }
    }

    @SubscribeEvent
    public static void onPlaySound(PlaySoundEvent event) {
        if (!suppressionActive()) {
            return;
        }
        SoundInstance sound = event.getSound();
        if (sound == null) {
            return;
        }
        SoundSource source = sound.getSource();
        if (source != SoundSource.MUSIC && source != SoundSource.RECORDS) {
            return; // 只管音乐类：MASTER 的机械损坏 SFX 与所有游戏音效放行
        }
        if (isCutsceneMusic(sound)) {
            return; // 本 CG 主题曲白名单（独立标签：plot1/forest/plot2/plot3 及借用 BGM 均用此类）
        }
        // 暗影之日 / 灾变 BOSS / 最终 BOSS / 蜂后暗影之日等模组 BGM，以及原版 MusicManager
        // 轨道：压制期一律阻止起播，杜绝与剧情主题曲重叠。
        event.setSound(null);
    }

    /**
     * 压制开始时调用：主动停掉「起播于压制之前」的模组 / 原版音乐实例。
     * PlaySoundEvent 只能拦新起播，已在响的循环 BGM 需要这一步兜底。
     */
    public static void stopActiveMusic() {
        // hydecg / doomstarcg 等「不压制」会话不参与主动停曲，保留其维度环境 BGM。
        if (!suppressionActive()) {
            return;
        }
        try {
            SoundManager manager = MC.getSoundManager();
            if (manager == null) {
                return;
            }
            SoundEngine engine = findSoundEngine(manager);
            if (engine == null) {
                return;
            }
            Multimap<SoundSource, SoundInstance> bySource = findBySource(engine);
            if (bySource == null) {
                return;
            }
            // 2.2.7：MUSIC（原版 MusicManager / 大多数模组 BGM）+ RECORDS（唱片机声道，
            // 含借用该声道的模组 BGM）双声道兜底；主题曲白名单按实例类型放行。
            List<SoundInstance> victims = new ArrayList<>();
            for (SoundInstance s : bySource.get(SoundSource.MUSIC)) {
                if (s != null && !isCutsceneMusic(s)) {
                    victims.add(s);
                }
            }
            for (SoundInstance s : bySource.get(SoundSource.RECORDS)) {
                if (s != null && !isCutsceneMusic(s)) {
                    victims.add(s);
                }
            }
            for (SoundInstance s : victims) {
                manager.stop(s);
            }
            if (!victims.isEmpty()) {
                LOGGER.info("[Cutscene] stopped {} pre-existing music instance(s) for cutscene playback",
                        victims.size());
            }
        } catch (Throwable t) {
            // 反射不可用只是退化到「仅靠 PlaySoundEvent 拦新起播」，绝不影响演出本身
            LOGGER.debug("[Cutscene] stopActiveMusic reflection unavailable: {}", t.toString());
        }
    }

    /** 按字段类型取 SoundManager 持有的 SoundEngine（规避 SRG / 反混淆名差异）。 */
    public static SoundEngine findSoundEngine(SoundManager manager) {
        for (Field f : SoundManager.class.getDeclaredFields()) {
            if (f.getType() == SoundEngine.class) {
                try {
                    f.setAccessible(true);
                    Object v = f.get(manager);
                    if (v instanceof SoundEngine e) {
                        return e;
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return null;
    }

    /** 按字段类型取 SoundEngine 的 instanceBySource（Multimap 类型字段唯一）。 */
    @SuppressWarnings("unchecked")
    private static Multimap<SoundSource, SoundInstance> findBySource(SoundEngine engine) {
        for (Field f : SoundEngine.class.getDeclaredFields()) {
            if (Multimap.class.isAssignableFrom(f.getType())) {
                try {
                    f.setAccessible(true);
                    Object v = f.get(engine);
                    if (v instanceof Multimap<?, ?> m) {
                        return (Multimap<SoundSource, SoundInstance>) m;
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return null;
    }
}
