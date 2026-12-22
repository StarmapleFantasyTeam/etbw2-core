package sfmod.etbw2.narrative.server;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;

/**
 * 过场虚空伤害守卫（v1.5.9 兜底层）。
 *
 * <p><b>背景</b>：演出期间玩家被 {@code setInvulnerable(true)} 保护，但原版的
 * 虚空击杀（掉出世界 → {@code kill()} → {@code generic_kill}，以及
 * {@code fell_out_of_world}）属于 {@code bypasses_invulnerability} 标签——
 * <b>免伤状态拦不住虚空</b>。一旦客户端坠落穿透了前两层防线（客户端物理冻结 +
 * 服务端钉位），这里直接取消虚空类伤害，保证剧情期间玩家<b>绝不会死</b>。</p>
 *
 * <p>覆盖全部演出：plot1cg / plot2cg / forestcg / doomstarcg / plot3cg / 运镜测试。</p>
 */
@Mod.EventBusSubscriber(modid = Etbw2Narrative.MOD_ID)
public final class CutsceneVoidGuard {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    private CutsceneVoidGuard() {
    }

    @SubscribeEvent
    public static void onHurt(LivingHurtEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (!inAnyCinematic(player)) {
            return;
        }
        var src = event.getSource();
        boolean voidKill = src.is(DamageTypes.FELL_OUT_OF_WORLD)
                || src.is(DamageTypes.GENERIC_KILL);
        if (voidKill) {
            event.setCanceled(true);
            LOGGER.info("[cutscene-guard] void damage suppressed for {} (cutscene active)",
                    player.getName().getString());
        }
    }

    /** 该玩家是否处于任意叙事演出 / 运镜测试中。 */
    static boolean inAnyCinematic(ServerPlayer player) {
        return QueenBeeCutsceneHandler.isRunningFor(player)
                || ForestCutsceneHandler.isRunningFor(player)
                || DoomStarCutsceneHandler.isRunningFor(player)
                || Plot2CutsceneHandler.isRunningFor(player)
                || Plot3CutsceneHandler.isRunningFor(player)
                || sfmod.etbw2.narrative.server.PrologueCutsceneHandler.isRunningFor(player)
                || UnifiedCgHandler.isRunningFor(player)
                || CutsceneTestManager.isActive(player);
    }
}
