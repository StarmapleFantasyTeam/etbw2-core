package sfmod.etbw2_core.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkHooks;
import sfmod.etbw2_core.effect.ShadowCorrosionEffect;
import sfmod.etbw2_core.init.ModEntities;
import sfmod.etbw2_core.init.ModItems;
import sfmod.etbw2_core.init.ModSounds;
import sfmod.etbw2_core.network.ModNetwork;

import java.util.UUID;

/**
 * 渊影球（Abyssal Orb）—— BOSS「渊影·黯噬巨魔」渊影球技能释放的追踪弹（2.2.1 调整版）。
 * <p>
 * 行为（详见 dkks.md / KubeJS 设计）：
 * <ul>
 *   <li><b>目标由 NBT 属性 {@code TargetUUID} 驱动，且只允许设置一个目标</b>：
 *       BOSS 主动召唤时通过 {@link #setTarget(LivingEntity)} 自带目标；
 *       指令召唤可附带 NBT 选取目标（{@code /summon etbw2:abyssal_orb ~ ~ ~ {TargetUUID:"<uuid>"}}，
 *       亦接受 {@code [I;a,b,c,d]} 整型数组形式的 UUID）。</li>
 *   <li><b>无目标时像原版潜影弹一样静止悬浮</b>：不移动、不爆炸，仅保留纹理（及尾迹粒子）停在那；
 *       目标失效（死亡/离线）后同样静止，若目标重新可用则继续追踪。</li>
 *   <li>追踪飞行速度为 2.2.0 版的 0.5 倍（0.275 格/tick），接近潜影弹手感。</li>
 *   <li>命中目标：4 点伤害 + 暗影腐蚀 II（6 秒）。</li>
 *   <li>撞击方块：以撞击点为中心半径 10 格内对玩家与和平生物造成 6 点伤害，并摧毁范围内可破坏方块。</li>
 *   <li><b>拦截：只有「暗影凋灵剑」攻击可摧毁渊影球；其他任何剑/来源均无法摧毁，渊影球将继续追踪目标。</b></li>
 * </ul>
 */
public class AbyssalOrbProjectile extends Projectile {

    private static final double SPEED = 0.275D;          // 追踪飞行速度（格/tick）＝ 2.2.0 版（0.55）的 0.5 倍，接近潜影弹
    private static final double HIT_RADIUS = 1.6D;       // 命中玩家的判定距离
    private static final int MAX_LIFE = 20 * 30;         // 最长存续 30 秒
    private static final int EXPLOSION_RADIUS = 10;      // 撞击破坏半径
    private static final float HIT_DAMAGE = 4.0F;        // 命中玩家伤害
    private static final float BLAST_DAMAGE = 6.0F;      // 撞击范围伤害

    private UUID targetUUID;
    private int life = 0;

    public AbyssalOrbProjectile(EntityType<? extends AbyssalOrbProjectile> type, Level level) {
        super(type, level);
        this.setNoGravity(true);
    }

    public AbyssalOrbProjectile(Level level, LivingEntity owner) {
        this(ModEntities.ABYSSAL_ORB.get(), level);
        this.setOwner(owner);
    }

    /** 设定追踪目标（BOSS 召唤时主动选定；目标由 NBT 属性 TargetUUID 驱动，仅允许一个） */
    public void setTarget(LivingEntity target) {
        this.targetUUID = target.getUUID();
    }

    @Override
    protected void defineSynchedData() {
        // 该实体无需同步数据，留空
    }

    @Override
    public void tick() {
        if (this.level().isClientSide()) {
            spawnTrail();
            super.tick();
            return;
        }
        super.tick();
        life++;
        if (life > MAX_LIFE || this.getY() < -64) {
            this.discard();
            return;
        }

        LivingEntity target = resolveTarget();
        if (target == null) {
            // 无目标：像原版潜影弹一样静止悬浮——不移动、不爆炸，仅保留纹理（尾迹粒子由客户端每刻生成）
            this.setDeltaMovement(Vec3.ZERO);
            return;
        }

        Vec3 from = this.position();
        Vec3 to = target.getEyePosition();
        Vec3 delta = to.subtract(from);
        double dist = delta.length();
        if (dist < HIT_RADIUS) {
            hitTarget(target);
            return;
        }

        Vec3 dir = delta.normalize().scale(SPEED);
        this.setDeltaMovement(dir);
        this.move(MoverType.SELF, dir);

        // 撞击方块检测（碰撞标志或命中方块）
        boolean hitBlock = this.horizontalCollision || this.verticalCollision || isInsideSolid();
        if (hitBlock) {
            explode();
        }
    }

    private boolean isInsideSolid() {
        BlockPos bp = BlockPos.containing(this.getX(), this.getY(), this.getZ());
        BlockState st = this.level().getBlockState(bp);
        return !st.isAir() && st.isSolid();
    }

    private void spawnTrail() {
        for (int i = 0; i < 4; i++) {
            this.level().addParticle(ParticleTypes.REVERSE_PORTAL,
                    this.getX() + (random.nextDouble() - 0.5) * 0.35,
                    this.getY() + (random.nextDouble() - 0.5) * 0.35,
                    this.getZ() + (random.nextDouble() - 0.5) * 0.35,
                    0, 0, 0);
        }
    }

    /**
     * 解析追踪目标：<b>纯 NBT 驱动（{@code TargetUUID}），只认这一个目标，不自动锁定他人</b>。
     * 目标失效（死亡/离线/未加载）返回 null，弹体静止等待；目标恢复后继续追踪。
     */
    private LivingEntity resolveTarget() {
        if (targetUUID == null) return null;
        if (this.level() instanceof ServerLevel sl) {
            return sl.getEntity(targetUUID) instanceof LivingEntity le && le.isAlive() ? le : null;
        }
        // 客户端侧仅按玩家兜底用于渲染辅助
        Player p = this.level().getPlayerByUUID(targetUUID);
        return p != null && p.isAlive() ? p : null;
    }

    private void hitTarget(LivingEntity target) {
        Entity src = getOwner() != null ? getOwner() : this;
        target.hurt(this.damageSources().indirectMagic(this, src), HIT_DAMAGE);
        target.addEffect(ShadowCorrosionEffect.createInstance(1, 6 * 20));
        impactFx();
        this.discard();
    }

    private void explode() {
        Vec3 center = this.position();
        AABB area = new AABB(center, center).inflate(EXPLOSION_RADIUS);
        // 范围伤害（玩家与和平生物）
        for (LivingEntity e : this.level().getEntitiesOfClass(LivingEntity.class, area)) {
            if (e instanceof Player || e.getType().getCategory() == MobCategory.CREATURE) {
                if (Math.sqrt(e.distanceToSqr(center)) <= EXPLOSION_RADIUS) {
                    Entity src = getOwner() != null ? getOwner() : this;
                    e.hurt(this.damageSources().indirectMagic(this, src), BLAST_DAMAGE);
                }
            }
        }
        // 摧毁可破坏方块
        BlockPos center2 = BlockPos.containing(center);
        int r = EXPLOSION_RADIUS;
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (dx * dx + dy * dy + dz * dz > r * r) continue;
                    BlockPos pos = center2.offset(dx, dy, dz);
                    BlockState st = this.level().getBlockState(pos);
                    if (st.isAir()) continue;
                    if (st.getDestroySpeed(this.level(), pos) < 0) continue; // 不可破坏（基岩等）
                    if (st.getBlock() == Blocks.BEDROCK) continue;
                    this.level().destroyBlock(pos, false);
                }
            }
        }
        impactFx();
        if (this.level() instanceof ServerLevel sl) {
            ModNetwork.sendShakeToNear(sl, blockPosition(), (double) EXPLOSION_RADIUS, 0.6D, 0.8D);
        }
        this.discard();
    }

    private void impactFx() {
        this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                ModSounds.TROLL_GROUND_SMASH.get(), SoundSource.HOSTILE, 1.5F, 0.6F);
    }

    /**
     * 拦截逻辑：只有合并后的「暗影凋灵剑」（etbw2:shadow_witherite_sword）攻击可摧毁渊影球；
     * 其他任何来源（含其它剑、怪物、爆炸）均返回 false，渊影球将继续追踪。
     */
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (this.level().isClientSide()) return false;
        Entity attacker = source.getEntity();
        if (attacker instanceof Player player) {
            if (player.getMainHandItem().is(ModItems.SHADOW_WITHERITE_SWORD.get())
                    || player.getOffhandItem().is(ModItems.SHADOW_WITHERITE_SWORD.get())) {
                this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                        ModSounds.TROLL_GROUND_SMASH.get(), SoundSource.PLAYERS, 1.0F, 1.2F);
                for (int i = 0; i < 12; i++) {
                    this.level().addParticle(ParticleTypes.REVERSE_PORTAL,
                            this.getX(), this.getY(), this.getZ(),
                            (random.nextDouble() - 0.5), (random.nextDouble() - 0.5), (random.nextDouble() - 0.5));
                }
                this.discard();
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean isAttackable() {
        return true; // 允许玩家用暗影凋灵剑近战拦截
    }

    @Override
    public boolean isPickable() {
        return true;
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        if (targetUUID != null) tag.putUUID("TargetUUID", targetUUID);
        tag.putInt("Life", life);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        // 目标 NBT 兼容两种写法：UUID 整型数组（putUUID 原生）与字符串形式（便于指令/数据包书写）
        if (tag.hasUUID("TargetUUID")) {
            targetUUID = tag.getUUID("TargetUUID");
        } else if (tag.contains("TargetUUID", Tag.TAG_STRING)) {
            try {
                targetUUID = UUID.fromString(tag.getString("TargetUUID"));
            } catch (IllegalArgumentException ignored) {
                targetUUID = null;
            }
        }
        life = tag.getInt("Life");
    }

    @Override
    public Packet<ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }
}
