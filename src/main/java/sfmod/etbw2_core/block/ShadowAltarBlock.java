package sfmod.etbw2_core.block;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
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
import sfmod.etbw2_core.event.BossProgressTracker;
import sfmod.etbw2_core.init.ModBlockEntities;
import sfmod.etbw2_core.init.ModEntities;
import sfmod.etbw2_core.init.ModItems;
import sfmod.etbw2_core.init.ModSounds;

public class ShadowAltarBlock extends BaseEntityBlock {

    private static final ResourceLocation SHADOW_FOREST = new ResourceLocation("shadowlands", "shadow_forest");

    public ShadowAltarBlock() {
        super(BlockBehaviour.Properties.of()
                .mapColor(MapColor.COLOR_PURPLE)
                .strength(5.0f, 1200.0f)
                .sound(SoundType.DEEPSLATE)
                .requiresCorrectToolForDrops()
                .lightLevel(s -> {
                    if (s.getValue(ShadowAltarBlockEntity.CHARGING)) return 10;
                    // V9.5：已激活祭坛常亮微弱能量光（3 → 6）
                    return s.getValue(ShadowAltarBlockEntity.ACTIVATED) ? 6 : 3;
                }));
        registerDefaultState(stateDefinition.any()
                .setValue(ShadowAltarBlockEntity.CHARGING, false)
                .setValue(ShadowAltarBlockEntity.ACTIVATED, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(ShadowAltarBlockEntity.CHARGING, ShadowAltarBlockEntity.ACTIVATED);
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

    /**
     * V9.5 两步式召唤：
     * <ol>
     *   <li>手持「暗影能量场」右键未激活祭坛 → 消耗物品并永久激活（NBT 持久化）；</li>
     *   <li>手持「暗影之星」右键已激活祭坛 → 启动召唤仪式（未激活时拦截并提示能量不足）。</li>
     * </ol>
     */
    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                  InteractionHand hand, BlockHitResult hit) {
        ItemStack held = player.getItemInHand(hand);
        if (held.isEmpty()) return InteractionResult.PASS;

        // ===== 步骤一：暗影能量场 → 激活祭坛 =====
        if (held.is(ModItems.SHADOW_ENERGY_FIELD.get())) {
            return handleActivation(level, pos, player, held);
        }

        // ===== 步骤二：暗影之星 → 召唤 BOSS =====
        if (held.is(ModItems.SHADOW_STAR.get())) {
            return handleSummon(level, pos, player, held);
        }

        // 其它道具（暗影魔能核心等）右键未激活祭坛：提示需要暗影能量场
        if (!level.isClientSide() && !isAltarActivated(level, pos)) {
            player.sendSystemMessage(Component.translatable("message.etbw2.altar.needs_energy_field")
                    .withStyle(s -> s.withColor(0xAA55FF)));
        }
        return InteractionResult.PASS;
    }

    /** 步骤一：消耗暗影能量场，永久激活祭坛 */
    private InteractionResult handleActivation(Level level, BlockPos pos, Player player, ItemStack held) {
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof ShadowAltarBlockEntity altar)) return InteractionResult.PASS;

        if (level.isClientSide()) {
            // 客户端：仅未激活时消耗动作，避免重复触发投掷等副动作
            return altar.isActivated() ? InteractionResult.PASS : InteractionResult.SUCCESS;
        }

        if (altar.isActivated()) {
            player.sendSystemMessage(Component.translatable("message.etbw2.altar.already_activated")
                    .withStyle(s -> s.withColor(0xAA55FF)));
            return InteractionResult.FAIL;
        }

        altar.setActivated(true);
        if (!player.isCreative()) held.shrink(1);

        level.playSound(null, pos, ModSounds.RITUAL_CHARGE.get(),
                net.minecraft.sounds.SoundSource.HOSTILE, 1.5f, 0.7f);
        if (level instanceof ServerLevel sl) {
            for (int i = 0; i < 24; i++) {
                double a = sl.random.nextDouble() * Math.PI * 2;
                double r = 0.6 + sl.random.nextDouble() * 1.2;
                sl.sendParticles(net.minecraft.core.particles.ParticleTypes.REVERSE_PORTAL,
                        pos.getX() + 0.5 + Math.cos(a) * r,
                        pos.getY() + 0.9 + sl.random.nextDouble() * 0.8,
                        pos.getZ() + 0.5 + Math.sin(a) * r,
                        1, 0, 0.03, 0, 0.03);
            }
        }
        player.sendSystemMessage(Component.translatable("message.etbw2.altar.activated")
                .withStyle(s -> s.withColor(0xAA55FF)));
        return InteractionResult.CONSUME;
    }

    /** 步骤二：暗影之星召唤（祭坛未激活时拦截） */
    private InteractionResult handleSummon(Level level, BlockPos pos, Player player, ItemStack held) {
        if (!level.dimension().location().equals(SHADOW_FOREST)) {
            if (!level.isClientSide()) {
                player.sendSystemMessage(Component.translatable("message.etbw2.ritual.wrong_dimension")
                        .withStyle(s -> s.withColor(0xFF5555)));
            }
            return InteractionResult.FAIL;
        }

        if (level.isClientSide()) return InteractionResult.SUCCESS;

        // 召唤前置进度校验：击杀全部 shadow_boss 标签实体，或完成 FTB Quests 解锁任务 (163331BCFD9A80AF)
        if (level instanceof ServerLevel sl) {
            BossProgressTracker tracker = BossProgressTracker.get(sl);
            boolean progressOk = tracker.allShadowBossesKilled();
            boolean questOk = progressOk || (net.minecraftforge.fml.ModList.get().isLoaded("ftbquests")
                    && sfmod.etbw2_core.compat.ftbquests.FTBQuestsCompat.isBossSummonUnlocked(player));
            if (!questOk) {
                player.displayClientMessage(
                        Component.translatable("message.etbw2.ritual.insufficient_progress"),
                        true);
                return InteractionResult.FAIL;
            }
        }

        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof ShadowAltarBlockEntity altar)) return InteractionResult.PASS;

        // V9.5：未激活的祭坛无法响应暗影之星，聊天栏提示（BOSS 名实时映射当前注册名）
        if (!altar.isActivated()) {
            MutableComponent bossName = Component.translatable(
                    ModEntities.ABYSSAL_SHADOW_TROLL.get().getDescriptionId());
            player.sendSystemMessage(Component.translatable("message.etbw2.altar.not_activated", bossName)
                    .withStyle(s -> s.withColor(0xFF5555)));
            return InteractionResult.FAIL;
        }

        if (altar.startRitual(pos)) {
            if (!player.isCreative()) held.shrink(1);
            return InteractionResult.CONSUME;
        }
        return InteractionResult.PASS;
    }

    private boolean isAltarActivated(Level level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof ShadowAltarBlockEntity altar && altar.isActivated();
    }
}
