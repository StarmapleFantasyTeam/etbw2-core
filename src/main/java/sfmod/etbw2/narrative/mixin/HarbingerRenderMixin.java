package sfmod.etbw2.narrative.mixin;

import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import sfmod.etbw2.narrative.client.Plot4CutsceneClient;

/**
 * 2.3.8：plot4「先驱者屏幕内视角」期间隐藏先驱者实体模型。
 *
 * <p><b>为何用 mixin 而非 setInvisible</b>：服务端 {@code setInvisible} 经实体同步包广播，
 * 客户端切镜瞬间新旧状态跨帧到达，会闪出模型/延迟消失；而本 mixin 在
 * {@code LevelRenderer.renderEntity} 的 HEAD 按<b>客户端本地同帧状态</b>判定——
 * 与 {@code cameraPose} 共用 {@code elapsedSeconds()}（同一帧 nowNanos），渲染阶段读到的
 * 就是当前视角窗口的最新值，切出特写时实体当帧出现、切入 FP 时当帧消失，零跳帧。</p>
 *
 * <p>Forge 1.20.1 无 {@code RenderEntityEvent}（1.21+ 才有），故走 mixin。
 * {@code renderEntity} 第一参数即目标实体，HEAD 注入 cancel 即可跳过该实体本帧渲染，
 * 不影响任何其他实体 / 非演出期行为。</p>
 */
@Mixin(LevelRenderer.class)
public abstract class HarbingerRenderMixin {

    @Inject(method = "renderEntity", at = @At("HEAD"), cancellable = true)
    private void etbw2nar$hideHarbingerInFp(Entity entity, double x, double y, double z,
                                            float partialTick, com.mojang.blaze3d.vertex.PoseStack poseStack,
                                            net.minecraft.client.renderer.MultiBufferSource buffers,
                                            CallbackInfo ci) {
        try {
            if (Plot4CutsceneClient.shouldHideHarbingerModel(entity)) {
                ci.cancel();
            }
        } catch (Throwable ignored) {
            // 判定失败绝不打断渲染
        }
    }
}
