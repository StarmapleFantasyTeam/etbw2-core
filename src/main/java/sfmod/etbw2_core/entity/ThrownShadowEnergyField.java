package sfmod.etbw2_core.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkHooks;
import sfmod.etbw2_core.event.SummonRitualHandler;
import sfmod.etbw2_core.init.ModEntities;
import sfmod.etbw2_core.init.ModItems;

/**
 * 暗影能量场投掷物——投掷到已激活的暗影之星上方可触发召唤仪式
 */
public class ThrownShadowEnergyField extends ThrowableItemProjectile {

    public ThrownShadowEnergyField(EntityType<? extends ThrownShadowEnergyField> type, Level level) {
        super(type, level);
    }

    public ThrownShadowEnergyField(Level level, LivingEntity thrower) {
        super(ModEntities.THROWN_SHADOW_ENERGY_FIELD.get(), thrower, level);
    }

    @Override
    protected Item getDefaultItem() {
        return ModItems.SHADOW_ENERGY_FIELD.get();
    }

    @Override
    public void tick() {
        super.tick();
        // 飞行动画——紫色粒子尾迹
        if (this.level().isClientSide()) {
            for (int i = 0; i < 3; i++) {
                this.level().addParticle(ParticleTypes.PORTAL,
                        this.getX() + (random.nextDouble() - 0.5) * 0.3,
                        this.getY() + 0.1,
                        this.getZ() + (random.nextDouble() - 0.5) * 0.3,
                        0, 0, 0);
            }
        }
    }

    @Override
    protected void onHitBlock(BlockHitResult result) {
        super.onHitBlock(result);
        if (!this.level().isClientSide()) {
            BlockPos pos = result.getBlockPos();
            SummonRitualHandler.tryIgniteRitual(this.level(), pos, this.getOwner());
            this.discard();
        }
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        super.onHitEntity(result);
        if (!this.level().isClientSide()) {
            SummonRitualHandler.tryIgniteRitual(this.level(), result.getEntity().blockPosition(), this.getOwner());
            this.discard();
        }
    }

    @Override
    public Packet<ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }
}
