package sfmod.etbw2.narrative.server;

import com.mojang.brigadier.ParseResults;
import net.minecraftforge.event.CommandEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;

/**
 * 过场命令守卫：任意叙事演出进行期间（plot1cg / plot2cg / forestcg / doomstarcg /
 * plot3cg / 运镜测试），取消一切<b>第三方触发的世界命令</b>（其他模组脚本、自动化工具、
 * 遗留命令方块等），直到演出结束——避免演出中被外部命令改变世界 / 传送 / 刷实体。
 *
 * <p>本模组自身命令（{@code /etbw2 …}、{@code /etbw2narrative …}，含 play_cg 测试、
 * reset、subtitle 桥接）不受影响；玩家手动输入的命令同样会被拦下（演出期间玩家
 * 本就应专注观看，聊天栏已被客户端锁定）。</p>
 */
@Mod.EventBusSubscriber(modid = Etbw2Narrative.MOD_ID)
public final class CutsceneCommandGuard {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    private CutsceneCommandGuard() {
    }

    @SubscribeEvent
    public static void onCommand(CommandEvent event) {
        if (!anyCinematicRunning()) {
            return;
        }
        String raw;
        ParseResults<?> parse = event.getParseResults();
        try {
            raw = parse.getReader().getString();
        } catch (Throwable t) {
            raw = "";
        }
        String cmd = raw.startsWith("/") ? raw.substring(1) : raw;
        String lower = cmd.toLowerCase();
        // 本模组命令放行（etbw2 / etbw2narrative 命名空间，含 play_cg / reset / subtitle）
        if (lower.startsWith("etbw2")) {
            return;
        }
        event.setCanceled(true);
        LOGGER.info("[cutscene-guard] command cancelled during cutscene: '{}'", raw);
    }

    /**
     * 是否有任意叙事演出进行中。2.5.5 起委托给 {@link NarrativeCinematicGate}
     * （补齐 plot4 / 红骑士 / 海德），与外部模组的反射闸口共用同一份判断。
     */
    static boolean anyCinematicRunning() {
        return NarrativeCinematicGate.anyRunning();
    }}
