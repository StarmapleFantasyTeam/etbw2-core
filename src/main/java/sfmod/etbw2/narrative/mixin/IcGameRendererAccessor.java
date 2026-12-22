package sfmod.etbw2.narrative.mixin;

import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * 2.8.9：暴露 GameRenderer 的 getFov / getProjectionMatrix / lightTexture（IC 同款）。
 * 供 IC 离屏 lane 渲染期计算投影与临时替换光照纹理；@Invoker/@Accessor 直连原版成员。
 */
@Mixin(GameRenderer.class)
public interface IcGameRendererAccessor {
    @Invoker("getProjectionMatrix")
    Matrix4f ic$getProjectionMatrix(double fov);

    @Invoker("getFov")
    double ic$getFov(Camera camera, float partialTick, boolean useFOVSetting);

    @Accessor("lightTexture")
    @Mutable
    void ic$setLightTexture(LightTexture lightTexture);
}
