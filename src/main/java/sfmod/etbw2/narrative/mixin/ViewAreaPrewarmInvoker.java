package sfmod.etbw2.narrative.mixin;

import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.ChunkRenderDispatcher;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * 2.7.0：暴露 ViewArea.getRenderChunkAt(BlockPos) 供 section 预烘焙定位目标 RenderChunk。
 * 1.20.1 官方名 getRenderChunkAt（1.21 改叫 getRenderSectionAt）——mixin 自动 remap。
 */
@Mixin(ViewArea.class)
public interface ViewAreaPrewarmInvoker {
    @Invoker("getRenderChunkAt")
    ChunkRenderDispatcher.RenderChunk etbw2nar$getRenderChunkAt(BlockPos pos);
}
