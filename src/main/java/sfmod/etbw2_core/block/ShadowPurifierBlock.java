package sfmod.etbw2_core.block;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;

public class ShadowPurifierBlock extends Block {

    public ShadowPurifierBlock() {
        super(BlockBehaviour.Properties.of()
                .strength(3.0F, 6.0F)
                .sound(SoundType.STONE)
                .requiresCorrectToolForDrops()
                // 模型中段为 shadow_glass（含全透明像素）：必须关闭遮挡判定，
                // 否则方块被当作不透明立方体，既不渲染透明面也会把相邻面剔除
                .noOcclusion()
                .isViewBlocking((state, level, pos) -> false));
    }
}
