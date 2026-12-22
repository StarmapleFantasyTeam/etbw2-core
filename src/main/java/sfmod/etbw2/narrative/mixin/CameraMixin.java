package sfmod.etbw2.narrative.mixin;

import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import sfmod.etbw2.narrative.client.ShadowWorldManager;

/**
 * 2.2.8_pre18：「不传送玩家 · 热渲染」P1 相机自由化。
 *
 * <p>影子世界演出期，{@link Camera#setup} 尾部（原版已完成按玩家实体定位）直接覆盖
 * position / rotation 为影子世界的环绕运镜位姿——相机不再依赖玩家实体或跨维度相机锚点，
 * 玩家本体可以留在原维度纹丝不动。</p>
 *
 * <p>注入走 TAIL 而非 HEAD+cancel：保留原版对 frustum / 视线判断的全部副作用，
 * 只覆盖最终位姿，与 {@code ViewportEvent.ComputeCameraAngles}（Forge 正规运镜通道）互不冲突。
 * 判定失败（异常）直接返回原版位姿，绝不破坏相机系统。</p>
 */
@Mixin(Camera.class)
public abstract class CameraMixin {

    @Shadow
    protected abstract void setPosition(double x, double y, double z);

    @Shadow
    protected abstract void setRotation(float yaw, float pitch);

    @Inject(method = "setup", at = @At("TAIL"))
    private void etbw2nar$shadowPose(BlockGetter level, Entity entity, boolean detached,
            boolean mirrored, float partialTick, CallbackInfo ci) {
        double[] pose;
        try {
            pose = ShadowWorldManager.cameraPose();
        } catch (Throwable t) {
            return;
        }
        if (pose == null) {
            return;
        }
        this.setPosition(pose[0], pose[1], pose[2]);
        this.setRotation((float) pose[3], (float) pose[4]);
    }
}
