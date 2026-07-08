package sfmod.etbw2_core.block;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;
import sfmod.etbw2_core.init.ModBlockEntities;
import sfmod.etbw2_core.init.ModItems;

public class ShadowAltarBlock extends BaseEntityBlock {

    private static final ResourceLocation SHADOW_FOREST = new ResourceLocation("shadowlands", "shadow_forest");

    public ShadowAltarBlock() {
        super(BlockBehaviour.Properties.of()
                .mapColor(MapColor.COLOR_PURPLE)
                .strength(5.0f, 1200.0f)
                .sound(SoundType.DEEPSLATE)
                .requiresCorrectToolForDrops()
                .lightLevel(s -> s.getValue(ShadowAltarBlockEntity.CHARGING) ? 10 : 3));
        registerDefaultState(stateDefinition.any().setValue(ShadowAltarBlockEntity.CHARGING, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(ShadowAltarBlockEntity.CHARGING);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ShadowAltarBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return createTickerHelper(type, ModBlockEntities.SHADOW_ALTAR.get(),
                level.isClientSide() ? ShadowAltarBlockEntity::clientTick : ShadowAltarBlockEntity::serverTick);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                  InteractionHand hand, BlockHitResult hit) {
        ItemStack held = player.getItemInHand(hand);

        if (!held.is(ModItems.SHADOW_STAR.get())) return InteractionResult.PASS;

        if (!level.dimension().location().equals(SHADOW_FOREST)) {
            if (!level.isClientSide()) {
                player.sendSystemMessage(Component.translatable("message.etbw2.ritual.wrong_dimension")
                        .withStyle(s -> s.withColor(0xFF5555)));
            }
            return InteractionResult.FAIL;
        }

        if (level.isClientSide()) return InteractionResult.SUCCESS;

        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof ShadowAltarBlockEntity altar) {
            if (altar.startRitual(pos)) {
                if (!player.isCreative()) held.shrink(1);
                return InteractionResult.CONSUME;
            }
        }

        return InteractionResult.PASS;
    }
}
