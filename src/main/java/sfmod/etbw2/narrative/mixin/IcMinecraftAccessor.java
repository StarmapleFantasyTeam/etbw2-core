package sfmod.etbw2.narrative.mixin;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * 2.8.9：暴露 Minecraft 的主 RenderTarget / LevelRenderer 可写字段（IC 同款）。
 * 仅在 IC 离屏 lane 渲染期临时改写并立即恢复；默认路径完全不触发。
 */
@Mixin(Minecraft.class)
public interface IcMinecraftAccessor {
    @Accessor("mainRenderTarget")
    @Mutable
    void ic$setMainRenderTarget(RenderTarget target);

    @Accessor("levelRenderer")
    @Mutable
    void ic$setLevelRenderer(LevelRenderer renderer);
}
