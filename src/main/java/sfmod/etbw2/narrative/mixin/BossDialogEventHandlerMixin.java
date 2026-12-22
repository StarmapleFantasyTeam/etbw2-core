package sfmod.etbw2.narrative.mixin;

import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import sfmod.etbw2.narrative.server.NarrativeCinematicGate;
import sfmod.etbw2.narrative.server.SummonCgGate;

/**
 * 2.5.5：叙事演出期间<b>在源头取消</b> {@code etbw2_boss_dialogs}（BOSS 台词系统）的
 * 全部台词触发事件。
 *
 * <p><b>动机</b>：boss_dialogs（≤1.4.1）的 narrative 闸口只反射 plot1 的
 * {@code QueenBeeCutsceneHandler.isRunning()}——plot4 演出中击杀先驱者时，死亡台词
 * （"祝你好运"）、测试模式入场台词会与 CG 台词层（两者都锚在 actionbar + 4.8% 屏高
 * 同一位置）完全重叠。与其等台词包发出来再清（有 1 帧闪烁窗口），不如在事件层直接取消：
 * 台词根本不会生成、不会发包、不会进字幕队列。</p>
 *
 * <p><b>注入点</b>：{@code BossDialogEventHandler} 的四个 FORGE 总线事件处理器 HEAD
 * （入场 {@code onEntityJoin} / 死亡 {@code onDeath} / 技能 {@code onDamage} /
 * 阶段与轮播 {@code onTick}），任意一个被取消即台词静默。只取消 boss_dialogs 的
 * 处理器方法，<b>不取消</b>原版事件本身（{@code LivingDeathEvent} 等照常传播，
 * 不影响死亡 / 刷怪 / 伤害的游戏逻辑）。</p>
 *
 * <p><b>适用门槛</b>：由 {@link NarrativeMixinPlugin} 守门——{@code etbw2_boss_dialogs}
 * 未安装时本 mixin 不应用（避免目标类缺失报错）；已安装时无论其版本新旧都生效
 * （旧版闸口缺口由此补齐，新版全局闸口与本 mixin 双保险、语义一致）。
 * 判定统一走 {@link NarrativeCinematicGate#anyRunning()}（覆盖 plot1/2/3/4、
 * forest、doomstar、红骑士、海德与全部运镜测试会话）。</p>
 *
 * <p><b>2.6.3 修复</b>：目标类四个事件处理器在 boss-dialogs 全版本中均为
 * {@code static}（1.3.0/1.3.1/1.4.0 反编译验证一致），mixin handler 的
 * static 修饰符必须与目标一致，此前写成实例方法会在 PREINJECT 阶段炸出
 * {@code InvalidInjectionException: 'static' modifier of handler method does not
 * match target}——core 2.2.10 起 boss-dialogs 以 jarjar 内置常驻，mixin 必然应用，
 * 导致启动即崩。四个 handler 已全部改为 static。</p>
 */
@Mixin(targets = "sfmod.etbw2.boss_lines.events.BossDialogEventHandler")
public abstract class BossDialogEventHandlerMixin {

    /**
     * 入场台词（实体加入世界时的一次性宣告）。
     * 2.8.7：A 类演出照旧压制；B 类召唤 BOSS 过场（{@link SummonCgGate} 登记的 BOSS）
     * 保留出场台词——名牌与 entrance.0 同框是演出的一部分，不在源头取消。
     */
    @Inject(method = "onEntityJoin", at = @At("HEAD"), cancellable = true, remap = false)
    private static void etbw2nar$suppressEntrance(EntityJoinLevelEvent event, CallbackInfo ci) {
        if (NarrativeCinematicGate.entranceSuppressedFor(event.getEntity())) {
            ci.cancel();
        }
    }

    /** 死亡台词（plot4 击杀先驱者的"祝你好运"案例）。 */
    @Inject(method = "onDeath", at = @At("HEAD"), cancellable = true, remap = false)
    private static void etbw2nar$suppressDeath(LivingDeathEvent event, CallbackInfo ci) {
        if (NarrativeCinematicGate.anyRunning()) {
            ci.cancel();
        }
    }

    /** 技能台词（按伤害归属链触发）。 */
    @Inject(method = "onDamage", at = @At("HEAD"), cancellable = true, remap = false)
    private static void etbw2nar$suppressSkill(LivingDamageEvent event, CallbackInfo ci) {
        if (NarrativeCinematicGate.anyRunning()) {
            ci.cancel();
        }
    }

    /** 阶段切换 / 轮播 / 交锋台词（每 tick 驱动）。 */
    @Inject(method = "onTick", at = @At("HEAD"), cancellable = true, remap = false)
    private static void etbw2nar$suppressCarousel(LivingEvent.LivingTickEvent event, CallbackInfo ci) {
        if (NarrativeCinematicGate.anyRunning()) {
            ci.cancel();
        }
    }
}
