package sfmod.etbw2.narrative.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import sfmod.etbw2.narrative.client.ic.IcLaneRenderer;

/**
 * 2.8.9：IC 实验路径的渲染注入点（对齐 IC 的 LaneRendererMixin）。
 *
 * <p>在 {@code GameRenderer.renderLevel} 返回尾部（主世界已渲染完、HUD 之前）调用
 * {@link IcLaneRenderer#render}：若当前处于跨维度实验会话，则把独立视图离屏渲染后
 * 全屏合成回主画面；否则该方法立即返回，<b>默认路径零开销、零行为变化</b>。</p>
 */
@Mixin(GameRenderer.class)
public abstract class IcGameRendererMixin {

    @Inject(method = "renderLevel", at = @At("RETURN"))
    private void etbw2nar$icRenderLane(float partialTick, long nanoTime, PoseStack poseStack, CallbackInfo ci) {
        if (!IcLaneRenderer.INSTANCE.isActive()) {
            return;
        }
        try {
            IcLaneRenderer.INSTANCE.render(Minecraft.getInstance(), partialTick, nanoTime);
        } catch (Throwable ignored) {
            // 双保险：即便 IcLaneRenderer 内部漏异常，也绝不外泄到渲染循环
        }
    }

    @Inject(method = "resize", at = @At("RETURN"))
    private void etbw2nar$icResize(int width, int height, CallbackInfo ci) {
        try {
            IcLaneRenderer.INSTANCE.resize(width, height);
        } catch (Throwable ignored) {
        }
    }
}
