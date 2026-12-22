package sfmod.etbw2.narrative.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.ModSounds;

import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.util.Map;

/**
 * 叙事配乐调度核心（仅客户端）：BOSS 战斗 BGM + 维度环境 BGM。
 *
 * <p>工作方式（每 tick，Phase.START）：</p>
 * <ol>
 *   <li>解析当前应播放的配乐：<b>BOSS 战斗 BGM 优先</b>（由服务端检测的
 *       {@link #remoteBossId} 驱动），其次为玩家当前所在维度映射的维度环境 BGM；</li>
 *   <li>BOSS 侧不再在客户端扫描 {@code Mob#getTarget()}（目标不同步到客户端、恒为 null），
 *       改为接收服务端 {@code BossCombatPacket} 通知——见 {@link #onBossCombatUpdate}；</li>
 *   <li>维度侧：玩家所处维度的注册名命中 {@code dimensionMusicMappings} 即播放
 *       （离开维度 / BOSS 战接管 / 关闭配置时让位）；</li>
 *   <li>命中后播放对应的循环配乐，并<b>每 tick</b> 调用
 *       {@link net.minecraft.client.sounds.MusicManager#stopPlaying()} 以最高优先级
 *       压制原版音乐；</li>
 *   <li>配乐条件消失时停止配乐并立即切回原版 BGM 轨道。</li>
 * </ol>
 */
public final class BossMusicManager {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    private static final Minecraft MC = Minecraft.getInstance();

    /** 当前战斗 BGM 对应的 BOSS 注册名（null = 未在播放战斗 BGM）。 */
    private static @Nullable ResourceLocation activeBossId;
    /** 当前维度 BGM 对应的维度注册名（null = 未在播放维度 BGM）。 */
    private static @Nullable ResourceLocation activeDimensionId;
    /** 当前播放的音效注册名。 */
    private static @Nullable ResourceLocation activeSoundId;
    /** 当前播放中的声音实例。 */
    private static @Nullable BossMusicInstance activeInstance;
    /** 下一帧需要校验实例是否真正起播。 */
    private static boolean pendingSoundCheck;
    /** 维度注册表探测是否已在本轮世界会话中执行过（离开世界后重置）。 */
    private static boolean dimensionProbeDone;

    // ---- 服务端权威的 BOSS 战状态（由 BossCombatPacket 驱动）----
    private static @Nullable ResourceLocation remoteBossId;
    private static @Nullable ResourceLocation remoteBossSound;

    private BossMusicManager() {
    }

    /**
     * 服务端 BOSS 战状态起停通知（由 {@code BossCombatPacket} 在客户端主线程调用）。
     *
     * @param start   true = 进入战斗；false = 脱战
     * @param bossId  BOSS 注册名（如 {@code shadowlands:doom_star}）
     * @param soundId 对应战斗 BGM 音效注册名
     */
    public static void onBossCombatUpdate(boolean start, String bossId, String soundId) {
        ResourceLocation bId = ResourceLocation.tryParse(bossId);
        ResourceLocation sId = ResourceLocation.tryParse(soundId);
        if (bId == null) {
            return;
        }
        if (start) {
            remoteBossId = bId;
            remoteBossSound = sId;
            LOGGER.info("[BossMusic] server reports combat with {} -> {}", bId, sId);
        } else {
            if (bId.equals(remoteBossId)) {
                remoteBossId = null;
                remoteBossSound = null;
                LOGGER.info("[BossMusic] server reports disengage from {}", bId);
            }
        }
    }

    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) {
            return;
        }

        // —— 离开世界 / 断线：彻底清理 ——
        if (MC.level == null || MC.player == null) {
            if (activeInstance != null) {
                shutdown(false);
            }
            dimensionProbeDone = false;
            remoteBossId = null;
            remoteBossSound = null;
            return;
        }

        // —— 首次进入世界：惰性探测维度注册名 ——
        if (!dimensionProbeDone) {
            dimensionProbeDone = true;
            Registry<LevelStem> stems = MC.level.registryAccess().registry(Registries.LEVEL_STEM).orElse(null);
            ModSounds.probeDimensionRegistry(stems);
        }

        // —— 过场字幕压制期：停掉自有配乐、每 tick 压制原版音乐 ——
        if (CutsceneSubtitleClient.isSuppressing()) {
            if (activeInstance != null) {
                MC.getSoundManager().stop(activeInstance);
                activeInstance = null;
                activeBossId = null;
                activeDimensionId = null;
                activeSoundId = null;
                pendingSoundCheck = false;
            }
            MC.getMusicManager().stopPlaying();
            return;
        }

        // —— 播放中：每 tick 压制原版音乐轨道（最高优先级）——
        if (activeInstance != null) {
            MC.getMusicManager().stopPlaying();
        }

        // —— 安全网：未真正播起来则释放槽位 ——
        if (pendingSoundCheck) {
            pendingSoundCheck = false;
            if (activeInstance != null && !MC.getSoundManager().isActive(activeInstance)) {
                LOGGER.warn("[Music] sound event {} did not start (missing resource?); releasing the music slot",
                        activeSoundId);
                shutdown(true);
            }
        }

        // 2.8.10：配乐总开关收口到 core 主模组（视听/性能配置），叙事侧只读镜像。
        if (!VisualConfig.musicEnabled()) {
            if (activeInstance != null) {
                shutdown(true);
            }
            return;
        }

        // —— 解析当前应播放的配乐：BOSS 战斗 BGM 优先，其次维度环境 BGM ——
        ResourceLocation boss = remoteBossId;
        ResourceLocation track = boss;
        boolean bossTrack = true;
        if (track == null) {
            track = findActiveDimension();
            bossTrack = false;
        }

        if (track != null) {
            boolean sameTrack = bossTrack
                    ? track.equals(activeBossId)
                    : track.equals(activeDimensionId);
            if (!sameTrack) {
                startTrack(track, bossTrack);
            } else if (activeInstance != null && !MC.getSoundManager().isActive(activeInstance)) {
                LOGGER.debug("[Music] track {} went inactive; restarting it", activeSoundId);
                MC.getSoundManager().play(activeInstance);
            }
        } else if (activeInstance != null) {
            LOGGER.info("[Music] {} ended ({}); restoring vanilla music",
                    activeBossId != null ? "combat with " + activeBossId : "stay in " + activeDimensionId,
                    describeEndReason());
            shutdown(true);
        }
    }

    /**
     * 查找玩家当前所在维度是否命中维度配乐映射，返回维度注册名。
     */
    private static @Nullable ResourceLocation findActiveDimension() {
        LocalPlayer player = MC.player;
        if (player == null || MC.level == null) {
            return null;
        }
        Map<String, ResourceLocation> mappings = BossMusicConfig.dimensionMappings();
        if (mappings.isEmpty()) {
            return null;
        }
        String current = MC.level.dimension().location().toString();
        for (String dimId : mappings.keySet()) {
            // 2.8.10：各维度音乐开关（core 权威）——关闭的维度跳过其环境 BGM。
            if (current.equals(dimId) && VisualConfig.dimensionMusicEnabled(dimId)) {
                return ResourceLocation.tryParse(dimId);
            }
        }
        return null;
    }

    /**
     * 开始播放某条配乐（立即掐断原版当前曲目）。
     */
    private static void startTrack(ResourceLocation trackId, boolean bossTrack) {
        ResourceLocation soundId = bossTrack
                ? remoteBossSound
                : BossMusicConfig.dimensionMappings().get(trackId.toString());
        if (soundId == null) {
            return;
        }
        SoundEvent event = ForgeRegistries.SOUND_EVENTS.getValue(soundId);
        if (event == null) {
            LOGGER.warn("[Music] {} {} maps to unknown sound event {}; skipping",
                    bossTrack ? "boss" : "dimension", trackId, soundId);
            return;
        }

        // 换曲目时先停掉上一条
        if (activeInstance != null) {
            MC.getSoundManager().stop(activeInstance);
            activeInstance = null;
        }
        MC.getMusicManager().stopPlaying();

        // 2.8.10：配乐音量收口到 core 主模组（视听/性能配置），叙事侧只读镜像。
        float volume = (float) VisualConfig.musicVolume();
        BossMusicInstance instance = new BossMusicInstance(event, volume);
        MC.getSoundManager().play(instance);

        activeInstance = instance;
        activeBossId = bossTrack ? trackId : null;
        activeDimensionId = bossTrack ? null : trackId;
        activeSoundId = soundId;
        pendingSoundCheck = true;

        if (bossTrack) {
            LOGGER.info("[BossMusic] looping battle music {} (volume {})", soundId, volume);
        } else {
            LOGGER.info("[DimensionMusic] entering dimension {} -> looping ambient music {} (volume {})",
                    trackId, soundId, volume);
        }
    }

    private static void shutdown(boolean restoreVanilla) {
        if (activeInstance != null) {
            MC.getSoundManager().stop(activeInstance);
            activeInstance = null;
        }
        activeBossId = null;
        activeDimensionId = null;
        activeSoundId = null;
        pendingSoundCheck = false;

        if (restoreVanilla) {
            restoreVanillaMusic();
        }
    }

    private static void restoreVanillaMusic() {
        net.minecraft.client.sounds.MusicManager vanilla = MC.getMusicManager();
        vanilla.stopPlaying();
        try {
            net.minecraft.sounds.Music situational = MC.getSituationalMusic();
            if (situational != null) {
                vanilla.startPlaying(situational);
                return;
            }
        } catch (Throwable t) {
            LOGGER.debug("[Music] startPlaying(situational) failed, falling back", t);
        }
        if (!resetVanillaDelay()) {
            LOGGER.debug("[Music] could not reset vanilla nextSongDelay; vanilla music will resume on its own");
        }
    }

    private static boolean resetVanillaDelay() {
        try {
            ObfuscationReflectionHelper.setPrivateValue(
                    net.minecraft.client.sounds.MusicManager.class,
                    MC.getMusicManager(),
                    0,
                    "nextSongDelay");
            return true;
        } catch (Throwable ignored) {
        }
        for (String name : new String[]{"nextSongDelay", "f_120180_"}) {
            try {
                Field field = net.minecraft.client.sounds.MusicManager.class.getDeclaredField(name);
                field.setAccessible(true);
                field.setInt(MC.getMusicManager(), 0);
                return true;
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    private static String describeEndReason() {
        return "killed / disengaged / left the dimension / out of range / retargeted";
    }

    public static boolean isPlayingBossMusic() {
        return activeInstance != null;
    }

    /**
     * 过场压制开始：立即静默停掉自身配乐。
     */
    public static void stopForCutscene() {
        if (activeInstance != null) {
            MC.getSoundManager().stop(activeInstance);
            activeInstance = null;
            activeBossId = null;
            activeDimensionId = null;
            activeSoundId = null;
            pendingSoundCheck = false;
            LOGGER.info("[Music] own track stopped for cutscene playback");
        }
    }

    public static @Nullable ResourceLocation activeBoss() {
        return activeBossId;
    }

    public static @Nullable ResourceLocation activeDimension() {
        return activeDimensionId;
    }

    public static void debugReset() {
        shutdown(false);
    }
}
