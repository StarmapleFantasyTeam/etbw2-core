package sfmod.etbw2.narrative.client;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.cinematic_subtitles.api.SubtitleAPI;

/**
 * 模组事件总线（MOD bus）的客户端入口：客户端装配时预注册过场字幕样式。
 *
 * <p>仅物理客户端加载（{@code value = Dist.CLIENT}），专用服务器不会触及本类，
 * 因此可以直接引用 cinematic_subtitles 的 API 类。</p>
 */
@Mod.EventBusSubscriber(modid = Etbw2Narrative.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class NarrativeModClientEvents {

    private NarrativeModClientEvents() {
    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        // 缓存电影镜头所需的反射方法（Camera.setPosition / setRotation）
        CutsceneCameraController.init();

        // 2.3.0 合并：视听/性能配置面板统一收口到 core 的 ViewSettingsScreen（带选项卡、UI 更好）。
        // narrative 的「配置」按钮改为打开 core 面板；功能与配置文件（etbw2_visual_config.json）不变。
        // 用 core 的 modid 注册，避免与 core 自己的 ConfigScreenFactory 扩展点重复注册到同一容器。
        // （core 侧 ClientSetup 已注册，此处不再重复注册，保留逻辑仅作兼容注释。）
        // 若保留 narrative 容器的入口，则统一指向 core 面板：
        ModList.get().getModContainerById(Etbw2Narrative.MOD_ID).ifPresent(container -> {
            try {
                container.registerExtensionPoint(
                        ConfigScreenHandler.ConfigScreenFactory.class,
                        () -> new ConfigScreenHandler.ConfigScreenFactory(
                                (mc, parent) -> new sfmod.etbw2_core.client.screen.ViewSettingsScreen(parent)));
            } catch (Throwable t) {
                // 扩展点注册失败不影响 core 面板入口（Alt+H / core mod 配置按钮）。
            }
        });

        // 2.2.8：cinematic_subtitles 为强依赖（>=0.2.5），装配期后端必然可用，
        // 原「缺后端直接 return」分支已移除，直接预注册全部过场字幕层。
        try {
            // 预注册全部过场字幕层；触发前 CutsceneSubtitleClient 还会再注册一次
            // （cinematic_subtitles 的 /subtitles reload 会清空样式注册表）。
            SubtitleAPI.registerStyle(CutsceneSubtitleClient.titleStyle());
            SubtitleAPI.registerStyle(CutsceneSubtitleClient.dialogueStyle(
                    CutsceneSubtitleClient.TYPE_DIALOGUE, "#FFD45C"));
            // 玩家白色台词层：此前预注册遗漏，样式表被 /subtitles reload 清空后会短暂
            // 回退到后端兜底样式（20px 纯白 #FFFFFF = -1，同样会被当透明跳过）。
            SubtitleAPI.registerStyle(CutsceneSubtitleClient.dialogueStyle(
                    CutsceneSubtitleClient.TYPE_DIALOGUE_PLAYER, CutsceneSubtitleClient.WHITE_SAFE));
            SubtitleAPI.registerStyle(CutsceneSubtitleClient.dialogueStyle(
                    CutsceneSubtitleClient.TYPE_NARRATOR, "#A8A8A8"));
            SubtitleAPI.registerStyle(CutsceneSubtitleClient.lyricStyle());
            SubtitleAPI.registerStyle(CutsceneSubtitleClient.lyricSoftStyle());
            SubtitleAPI.registerStyle(CutsceneSubtitleClient.titleMainStyle());
            SubtitleAPI.registerStyle(CutsceneSubtitleClient.titleNameStyle());
            SubtitleAPI.registerStyle(CutsceneSubtitleClient.dialogueWeakStyle());
            SubtitleAPI.registerStyle(CutsceneSubtitleClient.systemBrokenStyle());
        } catch (Throwable t) {
            // 预注册失败不影响其余功能；真正触发前还会再注册一次（self-heal）
        }
    }
}
