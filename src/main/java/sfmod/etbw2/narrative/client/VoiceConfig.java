package sfmod.etbw2.narrative.client;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import sfmod.etbw2.narrative.Etbw2Narrative;

/**
 * 剧情配音配置（CLIENT）——<b>2.7.3 起为预留配置，默认关闭、当前不发声</b>。
 *
 * <p>历史：2.7.1 建立配音临时框架，2.7.2 加固系统 TTS 的环境保底；2.7.3 按需求
 * <b>整体移除系统 TTS</b>（{@code VoiceNarrator} / {@code VoiceStatusNotice} 删除），
 * 只保留本配置与 {@link VoiceScheduler} 触发骨架。等真正配音素材（音频文件）确定后，
 * 直接在 {@code VoiceScheduler.playAudioCue()} 占位点播放对应音频即可，不再引入 TTS。</p>
 *
 * <p><b>预留覆盖范围</b>：仅 plot1-4 的纯角色讲述层。玩家对话段（{@link
 * CutsceneSubtitleClient#TYPE_DIALOGUE_PLAYER}）明确排除、另议；其他章节一律不排队。</p>
 */
@Mod.EventBusSubscriber(modid = Etbw2Narrative.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class VoiceConfig {

    public static final ForgeConfigSpec SPEC;

    /** 剧情配音预留开关——默认关闭。将来接入音频素材后启用即生效。 */
    public static final ForgeConfigSpec.BooleanValue ENABLED;
    /** 预留：将来是否一并处理玩家台词层（当前玩家对话段已排除、不生效）。 */
    public static final ForgeConfigSpec.BooleanValue PLAYER_LINES;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        b.comment("剧情配音预留配置（当前不发声，默认关闭）",
                "Story voice-over RESERVED config (silent for now, OFF by default)")
                .push("voice");

        ENABLED = b.comment(
                "剧情配音预留开关——当前版本不发声。将来接入音频配音素材后开启即在 plot1-4 角色台词触发点播放。",
                "系统 TTS 复述方案已移除；无需再依赖 MC 辅助功能「复述」。",
                "Reserved switch. Silent in this build; when audio assets are added, enabling plays them at plot1-4 dialogue cues.",
                "System-TTS narration has been removed; no reliance on Minecraft Narrator.")
                .define("enabled", false);

        PLAYER_LINES = b.comment(
                "预留：将来是否一并处理玩家台词层。当前玩家对话段已明确排除，此项暂不生效。",
                "Reserved: whether to include player-line layer in the future. Currently the player dialogue layer is excluded.")
                .define("playerLines", false);

        b.pop();
        SPEC = b.build();
    }

    private VoiceConfig() {
    }

    public static boolean enabled() {
        return ENABLED.get();
    }

    @SubscribeEvent
    public static void onConfigLoad(ModConfigEvent event) {
        if (event.getConfig().getSpec() == SPEC) {
            try {
                VoiceScheduler.onConfigChanged();
            } catch (Throwable ignored) {
            }
        }
    }
}
