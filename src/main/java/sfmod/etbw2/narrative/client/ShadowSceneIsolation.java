package sfmod.etbw2.narrative.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 2.6.7：影子场景「不在场 + 实体隔离」渲染层（用户定案）。
 *
 * <p>原地覆盖期间（揭幕 → 收尾）：
 * <ul>
 *   <li><b>隐藏玩家本体</b>——保证三个片段的「不在场效果」，任何机位都不会拍到玩家；</li>
 *   <li><b>隐藏覆盖区域内的真实生物</b>——跨区域场景与当前区域的实体完全分离，
 *       真实区域的任何元素（生物）不进入场景画面；</li>
 *   <li><b>放行演示实体</b>——BOSS 副本 / 村庄村民 ghost 由
 *       {@link ShadowWorldManager#isDemoEntity(int)} 登记，是场景自身的演员。</li>
 * </ul>
 * 通过取消 {@code RenderLivingEvent.Pre}（生物渲染事件）实现，纯表现层、
 * 事件结束自动恢复：实体本身没有被改动、没有隐身标签残留、没有 AI/位置副作用，
 * 崩溃/强退也只是少渲染，零状态污染。</p>
 *
 * <p><b>窒息/碰撞问题（用户问）</b>：覆盖只改客户端区块缓存，服务端方块世界
 * 原封不动——服务端生物的碰撞、窒息、刷怪判定全部按真实方块进行，不受任何影响。
 * 客户端侧的生物在覆盖区域内的渲染被本类取消，其物理由服务端权威位置校正。</p>
 */
@Mod.EventBusSubscriber(modid = "etbw2_narrative", bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class ShadowSceneIsolation {
    private static final Logger LOGGER = LoggerFactory.getLogger("etbw2_narrative");

    private ShadowSceneIsolation() {
    }

    @SubscribeEvent
    public static void onRenderLiving(RenderLivingEvent.Pre<?, ?> event) {
        try {
            if (!ShadowWorldManager.isEngaged()) {
                return;
            }
            Entity entity = event.getEntity();
            if (entity == null) {
                return;
            }
            // 场景自身的演员（演示 BOSS / 村民 ghost）放行。
            if (ShadowWorldManager.isDemoEntity(entity.getId())) {
                return;
            }
            // 玩家本体：整个揭幕期间一律隐藏（不在场效果，与位置无关）。
            if (entity == Minecraft.getInstance().player) {
                event.setCanceled(true);
                return;
            }
            // 覆盖区域内的真实生物：隐藏（跨区域场景与当前区域实体完全分离）。
            Vec3 center = ShadowWorldManager.sceneCenter();
            if (center == null) {
                return;
            }
            double r = ShadowWorldManager.sceneRadiusBlocks() + 8.0;
            if (entity.distanceToSqr(center) <= r * r) {
                event.setCanceled(true);
            }
        } catch (Throwable t) {
            // 隔离失败按不隐藏处理，绝不影响正常渲染。
            LOGGER.trace("[shadoww] isolation check failed: {}", t.toString());
        }
    }
}
