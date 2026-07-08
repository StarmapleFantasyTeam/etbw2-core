package sfmod.etbw2_core.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.init.ModBlockEntities;
import sfmod.etbw2_core.init.ModEntities;
import sfmod.etbw2_core.init.ModSounds;
import sfmod.etbw2_core.network.ModNetwork;
import sfmod.etbw2_core.network.packets.BossMusicPacket;

import java.util.HashMap;

public class ShadowAltarBlockEntity extends BlockEntity {

    /** 方块状态：是否正在充能 */
    public static final BooleanProperty CHARGING = BooleanProperty.create("charging");

    public static final int RITUAL_DURATION = 100;

    private int ritualTick = 0;
    private boolean ritualActive = false;
    private BlockPos spawnPos = BlockPos.ZERO;

    /** 供渲染器查询当前仪式进度 (0~100) */
    public int getRitualTick() { return ritualTick; }

    /** 供渲染器查询仪式是否激活 */
    public boolean isRitualActive() { return ritualActive; }

    /** 获取仪式进度 (0.0 ~ 1.0) */
    public float getRitualProgress() {
        return ritualActive ? Math.min(ritualTick / (float) RITUAL_DURATION, 1.0f) : 0f;
    }

    public ShadowAltarBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.SHADOW_ALTAR.get(), pos, state);
    }

    /** 开始仪式，返回 true 表示成功 */
    public boolean startRitual(BlockPos altarPos) {
        if (ritualActive) return false;
        if (!(level instanceof ServerLevel sl)) return false;

        this.ritualActive = true;
        this.ritualTick = 0;
        this.spawnPos = altarPos.above();
        setChanged();

        sl.setBlock(worldPosition, getBlockState().setValue(CHARGING, true), 3);
        sl.playSound(null, worldPosition, ModSounds.RITUAL_CHARGE.get(),
                SoundSource.HOSTILE, 2f, 0.8f);
        ShadowLoom.LOGGER.info("渊影祭坛仪式启动 at {}", altarPos);

        return true;
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, ShadowAltarBlockEntity be) {
        if (!be.ritualActive) return;
        if (!(level instanceof ServerLevel sl)) return;

        be.ritualTick++;

        // 前100 tick (5秒) 动画
        if (be.ritualTick <= 100) {
            be.spawnRitualParticles(sl, pos);

            // 暗影之星悬浮视觉效果
            if (be.ritualTick % 10 == 0) {
                sl.sendParticles(ParticleTypes.PORTAL,
                        pos.getX() + 0.5, pos.getY() + 1.5, pos.getZ() + 0.5,
                        3, 0.3, 0.3, 0.3, 0.01);
                sl.sendParticles(ParticleTypes.REVERSE_PORTAL,
                        pos.getX() + 0.5, pos.getY() + 1.5, pos.getZ() + 0.5,
                        2, 0.2, 0.2, 0.2, 0.02);
            }
        }

        // 100 tick = 5秒后生成BOSS
        if (be.ritualTick >= 101) {
            be.spawnBoss(sl, pos);
            // spawnBoss 会破坏祭坛方块本身，BE 已失效
            // 如果 BE 仍存在（例如祭坛没被破坏），清理状态
            var newBe = level.getBlockEntity(pos);
            if (newBe instanceof ShadowAltarBlockEntity altar) {
                altar.ritualTick = 0;
                BlockState currentState = level.getBlockState(pos);
                if (currentState.hasProperty(CHARGING)) {
                    level.setBlock(pos, currentState.setValue(CHARGING, false), 3);
                }
            }
        }
    }

    public static void clientTick(Level level, BlockPos pos, BlockState state, ShadowAltarBlockEntity be) {
        // 通过方块状态同步仪式激活状态
        boolean charging = state.getValue(CHARGING);

        if (charging && !be.ritualActive) {
            be.ritualActive = true;
            be.ritualTick = 0;
        }
        if (!charging && be.ritualActive) {
            be.ritualActive = false;
            be.ritualTick = 0;
        }

        if (!be.ritualActive) return;

        be.ritualTick++;
        if (be.ritualTick <= 100) {
            be.spawnRitualParticles(level, pos);
            // 暗影之星粒子
            if (be.ritualTick % 8 == 0) {
                level.addParticle(ParticleTypes.PORTAL,
                        pos.getX() + 0.5, pos.getY() + 1.5, pos.getZ() + 0.5,
                        0, 0.02, 0);
            }
        }
        if (be.ritualTick >= 100) {
            be.ritualActive = false;
            be.ritualTick = 0;
        }
    }

    private void spawnRitualParticles(Level level, BlockPos pos) {
        // 螺旋上升粒子
        double radius = 1.5;
        for (int i = 0; i < 4; i++) {
            double angle = (ritualTick * 0.1 + i * Math.PI / 2) % (Math.PI * 2);
            double x = pos.getX() + 0.5 + Math.cos(angle) * radius;
            double y = pos.getY() + 0.3 + (ritualTick / 100.0) * 3.0;
            double z = pos.getZ() + 0.5 + Math.sin(angle) * radius;
            level.addParticle(ParticleTypes.REVERSE_PORTAL, x, y, z, 0, 0.05, 0);
        }
        // 底部暗影粒子
        for (int i = 0; i < 3; i++) {
            double ox = pos.getX() + 0.5 + (level.random.nextDouble() - 0.5) * 2.0;
            double oz = pos.getZ() + 0.5 + (level.random.nextDouble() - 0.5) * 2.0;
            level.addParticle(ParticleTypes.LARGE_SMOKE, ox, pos.getY() + 0.1, oz, 0, 0.01, 0);
            level.addParticle(ParticleTypes.SOUL_FIRE_FLAME, ox, pos.getY() + 0.1, oz, 0, 0.02, 0);
        }
    }

    private void spawnBoss(ServerLevel sl, BlockPos pos) {
        // 强制破坏正方形区域：以祭坛为中心，17x17平面（半径8），高10格
        // 包括祭坛自身也破坏，所有原始状态发给Boss实体用于恢复
        int radius = 8;
        var air = Blocks.AIR.defaultBlockState();
        var blocksToRestore = new HashMap<BlockPos, BlockState>();

        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dy = 0; dy < 10; dy++) {
                    BlockPos target = pos.offset(dx, dy, dz);
                    var state = sl.getBlockState(target);
                    if (!state.isAir() && !state.is(Blocks.BEDROCK)) {
                        blocksToRestore.put(target, state);
                        sl.setBlock(target, air, 3);
                    }
                }
            }
        }

        // 保存祭坛方块自身状态（CHARGING 强制为 false，恢复后可直接用）
        var altarState = getBlockState().setValue(CHARGING, false);
        blocksToRestore.put(pos, altarState);

        // 爆炸效果
        sl.explode(null, pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5,
                0.2f, false, Level.ExplosionInteraction.NONE);

        // 大范围粒子爆发
        for (int i = 0; i < 60; i++) {
            double angle = sl.random.nextDouble() * Math.PI * 2;
            double dist = sl.random.nextDouble() * 4;
            sl.sendParticles(ParticleTypes.REVERSE_PORTAL,
                    pos.getX() + 0.5 + Math.cos(angle) * dist,
                    pos.getY() + sl.random.nextDouble() * 5,
                    pos.getZ() + 0.5 + Math.sin(angle) * dist,
                    1, 0, 0.1, 0, 0.1);
        }

        sl.playSound(null, pos, ModSounds.RITUAL_EXPLOSION.get(),
                SoundSource.HOSTILE, 3f, 1f);

        // 生成BOSS
        var troll = ModEntities.ABYSSAL_SHADOW_TROLL.get().create(sl);
        if (troll != null) {
            troll.setPos(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5);
            troll.setHomePos(pos);
            troll.setSpawning(true);
            troll.setSavedBlocks(blocksToRestore);
            sl.addFreshEntity(troll);

            // 全局消息 + BGM 启动
            for (var player : sl.players()) {
                if (pos.closerThan(player.blockPosition(), 200)) {
                    player.sendSystemMessage(
                            net.minecraft.network.chat.Component.translatable("message.etbw2.boss.summoned")
                                    .withStyle(s -> s.withColor(0xAA44FF).withBold(true)));
                    ModNetwork.sendToPlayer(player, new BossMusicPacket(true, false));
                }
            }

            ShadowLoom.LOGGER.info("渊影·黯噬巨魔 降临于 {}，保存 {} 个待恢复方块", pos, blocksToRestore.size());
        }

        ritualActive = false;
    }


    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
    }
}
