package sfmod.etbw2.narrative.entity;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;

import javax.annotation.Nullable;

/**
 * 沙漠巨龙（plot2cg「古老的诅咒」叙事专用实体，注册名 {@code etbw2_narrative:desert_dragon}）。
 *
 * <p><b>定位</b>：本模组独立注册的纯叙事布景——1 点血、无 AI、无掉落、不可自然生成。
 * 由 {@code Plot2Stage} 在过场演出中召唤，围绕召唤点盘旋（{@link #startOrbit}）→
 * 被诅咒侵蚀（{@link #setNarrative} 拉升暗影参数）→ 降落蜷伏沉睡（{@link #startLanding}），
 * 演出结束后整只丢弃，世界零残留。</p>
 *
 * <p><b>同步数据参数</b>（服务端权威，客户端渲染/动画读取）：</p>
 * <ul>
 *   <li>{@link #DATA_WING_FOLD} 0=双翼展开 / 1=收拢贴背；</li>
 *   <li>{@link #DATA_POSE} 0=飞行 / 1=蜷伏沉睡；</li>
 *   <li>{@link #DATA_SHADOW} 0=沙漠浅黄原色 / 1=侵蚀完成（焦褐沙尘自鳞甲渗出）。</li>
 * </ul>
 *
 * <p>本体配色为<b>沙漠浅黄 / 沙金</b>（代表沙漠，不使用暗影紫系，v1.8.2）。
 * 运动全部由本类在服务端 tick 中按 {@code moveTo} 直接摆位（不依赖寻路 / 重力 /
 * 碰撞），客户端按 20Hz 位置更新插值渲染——「低空缓慢盘旋」即
 * {@link #startOrbit} 的圆周运动（v1.8.2 起角速度大幅放缓，避免镜头跟随晃晕）。</p>
 */
public class DesertDragonEntity extends Monster {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    /** 双翼收拢度（0 展开 → 1 收拢贴背）。 */
    public static final EntityDataAccessor<Float> DATA_WING_FOLD =
            SynchedEntityData.defineId(DesertDragonEntity.class, EntityDataSerializers.FLOAT);
    /** 躯体姿态（0 飞行 → 1 蜷伏沉睡）。 */
    public static final EntityDataAccessor<Float> DATA_POSE =
            SynchedEntityData.defineId(DesertDragonEntity.class, EntityDataSerializers.FLOAT);
    /** 暗影侵蚀度（0 沙漠浅黄原色 → 1 焦褐完成）。 */
    public static final EntityDataAccessor<Float> DATA_SHADOW =
            SynchedEntityData.defineId(DesertDragonEntity.class, EntityDataSerializers.FLOAT);

    /** 焦褐沙尘粒子色（鳞缝渗出用；v1.8.2 由暗影紫改为沙褐，统一沙漠基调）。 */
    private static final DustParticleOptions SHADOW_DUST =
            new DustParticleOptions(new Vector3f(0.62F, 0.44F, 0.20F), 1.3F);
    /** 沙暴诅咒潮粒子色（侵蚀爆发用；v1.8.2 由紫黑改为暗沙金）。 */
    private static final DustParticleOptions CURSE_DUST =
            new DustParticleOptions(new Vector3f(0.52F, 0.34F, 0.12F), 1.8F);

    // ---- 叙事运动状态（仅服务端使用）----
    @Nullable
    private Vec3 orbitCenter;
    private double orbitRadius;
    private double orbitAltitude;
    private double orbitAngle;
    private double orbitSpeed;
    @Nullable
    private Vec3 landTarget;
    private double descendSpeed;
    /** 定点粒子接收者（v1.5.7 远端舞台：广播粒子按距离过滤会丢失，改定向推送）。 */
    @Nullable
    private net.minecraft.server.level.ServerPlayer castViewer;

    /** 由舞台设置粒子定点接收者（演出玩家；远端投递场景必设）。 */
    public void setCastViewer(@Nullable net.minecraft.server.level.ServerPlayer viewer) {
        this.castViewer = viewer;
    }

    public DesertDragonEntity(EntityType<? extends DesertDragonEntity> type, Level level) {
        super(type, level);
        this.setPersistenceRequired();
        this.setSilent(true);
        this.setNoAi(true);
        this.setNoGravity(true);
        this.xpReward = 0;
    }

    /** 沙漠巨龙的属性：1 血、高抗击退、低感知（纯叙事布景，任何误伤只让其静默消失）。 */
    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 1.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.10D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0D)
                .add(Attributes.FOLLOW_RANGE, 8.0D)
                .add(Attributes.ATTACK_DAMAGE, 0.0D);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(DATA_WING_FOLD, 0.0F);
        this.entityData.define(DATA_POSE, 0.0F);
        this.entityData.define(DATA_SHADOW, 0.0F);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        // 叙事实体不持久化（noSave）；仅防御性写下动画参数，避免 NBT 读警告。
        tag.putFloat("WingFold", getWingFold());
        tag.putFloat("Pose", getBodyPose());
        tag.putFloat("Shadow", getShadow());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("WingFold")) {
            this.entityData.set(DATA_WING_FOLD, tag.getFloat("WingFold"));
        }
        if (tag.contains("Pose")) {
            this.entityData.set(DATA_POSE, tag.getFloat("Pose"));
        }
        if (tag.contains("Shadow")) {
            this.entityData.set(DATA_SHADOW, tag.getFloat("Shadow"));
        }
    }

    @Override
    public int getExperienceReward() {
        return 0;
    }

    public boolean isPushable() {
        return false;
    }

    public boolean canBeLeashed() {
        return false;
    }

    // ==================== 同步数据读写 ====================

    public float getWingFold() {
        return this.entityData.get(DATA_WING_FOLD);
    }

    /** 躯体姿态（0=飞行 / 1=蜷伏沉睡）。注意勿与 {@link net.minecraft.world.entity.Entity#getPose()} 混淆。 */
    public float getBodyPose() {
        return this.entityData.get(DATA_POSE);
    }

    public float getShadow() {
        return this.entityData.get(DATA_SHADOW);
    }

    /**
     * 由舞台（服务端）设置叙事动画参数（自动同步到客户端）。
     *
     * @param wingFold 双翼收拢度 0~1
     * @param pose     躯体姿态 0=飞行 1=沉睡
     * @param shadow   暗影侵蚀度 0~1
     */
    public void setNarrative(float wingFold, float pose, float shadow) {
        this.entityData.set(DATA_WING_FOLD, clamp01(wingFold));
        this.entityData.set(DATA_POSE, clamp01(pose));
        this.entityData.set(DATA_SHADOW, clamp01(shadow));
    }

    // ==================== 叙事运动（服务端权威摆位） ====================

    /**
     * 开始围绕指定点盘旋（「召唤点反复盘旋」）。
     *
     * @param center   盘旋中心（世界坐标）
     * @param radius   水平半径（格）
     * @param altitude 相对中心的高度（格）
     * @param speed    角速度（弧度/tick）
     */
    public void startOrbit(Vec3 center, double radius, double altitude, double speed) {
        this.orbitCenter = center;
        this.orbitRadius = radius;
        this.orbitAltitude = altitude;
        this.orbitAngle = this.random.nextDouble() * Math.PI * 2.0;
        this.orbitSpeed = speed;
        this.landTarget = null;
    }

    /** 停止一切叙事运动（原地定格）。 */
    public void stopMotion() {
        this.orbitCenter = null;
        this.landTarget = null;
        this.setDeltaMovement(Vec3.ZERO);
    }

    /**
     * 开始降落到目标点（缓降 + 水平靠近，到位后定格进入沉睡姿态）。
     *
     * @param target 降落点（世界坐标，通常为地表）
     * @param speed  每 tick 最大步长（格）
     */
    public void startLanding(Vec3 target, double speed) {
        this.orbitCenter = null;
        this.landTarget = target;
        this.descendSpeed = speed;
    }

    /** 是否已降落到位（沉睡定格）。 */
    public boolean isLanded() {
        return this.orbitCenter == null && this.landTarget == null;
    }

    // ==================== tick ====================

    @Override
    public void tick() {
        super.tick();
        if (this.level().isClientSide) {
            return;
        }
        tickNarrative();
        // 叙事摆位：清掉一切原版运动累加，保证 20Hz 确定性
        this.setDeltaMovement(Vec3.ZERO);
    }

    private void tickNarrative() {
        if (this.orbitCenter != null) {
            this.orbitAngle += this.orbitSpeed;
            double x = this.orbitCenter.x + Math.cos(this.orbitAngle) * this.orbitRadius;
            double z = this.orbitCenter.z + Math.sin(this.orbitAngle) * this.orbitRadius;
            double y = this.orbitCenter.y + this.orbitAltitude + Math.sin(this.orbitAngle * 2.3) * 0.35;
            faceTowards(x, z);
            this.moveTo(x, y, z, this.getYRot(), 0.0F);
        } else if (this.landTarget != null) {
            Vec3 cur = this.position();
            Vec3 to = this.landTarget.subtract(cur);
            double len = to.length();
            if (len <= 0.22) {
                faceTowards(this.landTarget.x - cur.x, this.landTarget.z - cur.z);
                this.moveTo(this.landTarget.x, this.landTarget.y, this.landTarget.z, this.getYRot(), 0.0F);
                this.landTarget = null;
            } else {
                double step = Math.min(len, this.descendSpeed);
                Vec3 next = cur.add(to.scale(step / len));
                faceTowards(to.x, to.z);
                this.moveTo(next.x, next.y, next.z, this.getYRot(), 0.0F);
            }
        }
        tickShadowParticles();
    }

    /** 面朝水平移动方向（切线朝向，盘旋时像在「巡航」）。 */
    private void faceTowards(double dx, double dz) {
        if (dx * dx + dz * dz < 1.0E-4) {
            return;
        }
        float yaw = (float) (Math.atan2(dx, dz) * 180.0 / Math.PI);
        this.setYRot(yaw);
        this.setYHeadRot(yaw);
    }

    /** 侵蚀粒子：焦褐沙尘自鳞甲缝隙渗出（仅服务端广播，客户端即可见）。 */
    private void tickShadowParticles() {
        float shadow = getShadow();
        if (shadow <= 0.02F || this.level() == null) {
            return;
        }
        if (!(this.level() instanceof net.minecraft.server.level.ServerLevel serverLevel)) {
            return;
        }
        if (this.tickCount % 3 != 0) {
            return;
        }
        Vec3 p = this.position();
        int count = (int) (1 + shadow * 3);
        if (this.castViewer != null && this.castViewer.isAlive()) {
            // 远端舞台：广播粒子按接收者距离过滤会丢失，改定点推送给演出玩家
            serverLevel.sendParticles(this.castViewer, SHADOW_DUST, false,
                    p.x + (this.random.nextDouble() - 0.5) * 2.4,
                    p.y + 0.8 + this.random.nextDouble() * 1.8,
                    p.z + (this.random.nextDouble() - 0.5) * 3.2,
                    count, 0.25, 0.35, 0.25, 0.01);
        } else {
            serverLevel.sendParticles(SHADOW_DUST,
                    p.x + (this.random.nextDouble() - 0.5) * 2.4,
                    p.y + 0.8 + this.random.nextDouble() * 1.8,
                    p.z + (this.random.nextDouble() - 0.5) * 3.2,
                    count, 0.25, 0.35, 0.25, 0.01);
        }
    }

    /**
     * 诅咒侵蚀爆发（节点 [4] 变异瞬间由舞台调用）：龙躯位置炸开一圈暗沙金诅咒潮粒子。
     */
    public void burstCurseParticles() {
        if (this.level() instanceof net.minecraft.server.level.ServerLevel serverLevel) {
            Vec3 p = this.position();
            if (this.castViewer != null && this.castViewer.isAlive()) {
                serverLevel.sendParticles(this.castViewer, CURSE_DUST, false, p.x, p.y + 1.6, p.z, 90, 1.8, 1.4, 1.8, 0.06);
                serverLevel.sendParticles(this.castViewer, ParticleTypes.PORTAL, false, p.x, p.y + 1.6, p.z, 40, 2.0, 1.6, 2.0, 0.4);
            } else {
                serverLevel.sendParticles(CURSE_DUST, p.x, p.y + 1.6, p.z, 90, 1.8, 1.4, 1.8, 0.06);
                serverLevel.sendParticles(ParticleTypes.PORTAL, p.x, p.y + 1.6, p.z, 40, 2.0, 1.6, 2.0, 0.4);
            }
        }
    }

    private static float clamp01(float v) {
        return v < 0.0F ? 0.0F : (v > 1.0F ? 1.0F : v);
    }
}
