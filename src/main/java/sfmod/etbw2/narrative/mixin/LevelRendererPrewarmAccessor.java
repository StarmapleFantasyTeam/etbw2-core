package sfmod.etbw2.narrative.mixin;

import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.ChunkRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * 2.7.0：暴露 LevelRenderer 的 viewArea / chunkRenderDispatcher 供 section 预烘焙用。
 * mixin 编译期自动 remap（dev 官方名 / prod SRG 名双环境有效），比反射可靠。
 */
@Mixin(LevelRenderer.class)
public interface LevelRendererPrewarmAccessor {
    @Accessor("viewArea")
    ViewArea etbw2nar$viewArea();

    @Accessor("chunkRenderDispatcher")
    ChunkRenderDispatcher etbw2nar$chunkRenderDispatcher();
}
