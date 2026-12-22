package sfmod.etbw2.narrative.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 2.7.0：在 Oculus/Iris 的 {@code Iris.getCurrentDimension()} RETURN 处注入，
 * 返回 {@link sfmod.etbw2.narrative.client.ShaderWorldSpoof#irisOverride()} 伪造的
 * 目标维度（DimensionId.NETHER/END），让光影用另一维度的天空/雾/光照渲染当前画面。
 *
 * <p>两个 mixin 类分别针对新旧包名（1.20.1 Oculus = net.coderbot.iris，
 * 1.21.1 Iris = net.irisshaders.iris），由 {@link NarrativeMixinPlugin} 按实际
 * 在场的模组只启用命中那个，缺失的目标类不会导致启动崩溃。</p>
 *
 * <p>用 targets 字符串 + remap=false（编译期无需 Oculus 依赖），与既有
 * {@link BossDialogEventHandlerMixin} 同范式。</p>
 */
@Mixin(targets = "net.coderbot.iris.Iris", remap = false)
public abstract class IrisCurrentDimensionMixin {

    @Inject(method = "getCurrentDimension", at = @At("RETURN"),
            cancellable = true, remap = false, require = 0)
    private static void etbw2nar$spoofDimension(CallbackInfoReturnable<Object> cir) {
        Object override = sfmod.etbw2.narrative.client.ShaderWorldSpoof.irisOverride();
        if (override != null) {
            cir.setReturnValue(override);
        }
    }
}
