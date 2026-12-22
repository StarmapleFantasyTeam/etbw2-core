package sfmod.etbw2.narrative.mixin;

import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * 2.8.9：暴露 Camera 的位姿 setter 给 IC 离屏 lane（{@code IcLaneRenderer}）使用。
 * 只在跨维度实验路径激活时调用；@Invoker 直连原版 protected 方法，无行为改写。
 */
@Mixin(Camera.class)
public interface IcCameraAccessor {
    @Invoker("setPosition")
    void ic$setPosition(double x, double y, double z);

    @Invoker("setRotation")
    void ic$setRotation(float yaw, float pitch);
}
