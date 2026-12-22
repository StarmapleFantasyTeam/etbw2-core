package sfmod.etbw2.narrative.server;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;

import javax.annotation.Nullable;

/**
 * 过场相机装置（服务端权威）：隐形盔甲架实体作「相机分离锚点」。
 *
 * <p><b>为什么放服务端</b>：客户端 {@code ClientLevel.addEntity} 为私有，无法在客户端
 * 本地生成相机实体；服务端真实实体让客户端 {@code setCameraEntity} 得以脱离第一人称、
 * 在分镜中保留玩家本体可见。</p>
 *
 * <p><b>v1.4.0 起机位计算全部在客户端</b>：{@code CutsceneCameraController} 在
 * {@code ViewportEvent.ComputeCameraAngles} 中逐帧反射操控 {@code Camera} 的位置与朝向
 * （机位由各演出的 {@code CutsceneSession#cameraPose} 按实时轴线计算），本类只负责
 * 生成 / 回收锚点实体，不再逐 tick 摆位。</p>
 */
public final class CutsceneCameraRig {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    @Nullable
    private ArmorStand stand;

    /** 生成隐形盔甲架，返回实体 id（客户端 setCameraEntity 用）；失败返回 -1。 */
    public int spawn(ServerLevel level, ServerPlayer player) {
        try {
            ArmorStand s = EntityType.ARMOR_STAND.create(level);
            if (s == null) {
                return -1;
            }
            s.setInvisible(true);
            s.setSilent(true);
            s.setInvulnerable(true);
            s.setNoGravity(true);
            Vec3 eye = player.getEyePosition();
            // v1.8.6c：俯仰角固定为 0——装置旋转只作降级兜底（反射不可用时保持第一人称），
            // 正常路径机位朝向由 ComputeCameraAngles 逐帧写回，不应继承触发玩家的俯仰（朝天触发→全程朝天）。
            s.moveTo(eye.x, eye.y - s.getEyeHeight(), eye.z, player.getYRot(), 0.0F);
            level.addFreshEntity(s);
            stand = s;
            LOGGER.info("[cutscene] camera stand spawned (id={})", s.getId());
            return s.getId();
        } catch (Throwable t) {
            LOGGER.warn("[cutscene] camera stand spawn failed: {}", t.toString());
            stand = null;
            return -1;
        }
    }

    /**
     * pre12：跨维度后在新维度重建相机锚点，返回新实体 id。
     *
     * <p>不能用 {@code Entity.teleportTo(ServerLevel,...)} 跨维度：原版对非玩家实体会
     * create 新实体 + restoreFrom(saveWithoutId) + setRemoved，
     * <b>实体 id 会变且旧引用失效</b>，客户端拿旧 id 就找不到相机，回退玩家第一人称。
     * 这里显式 discard 旧实体、在新维度 addFreshEntity 一个新锚点，服务端明确持有新实体引用，
     * 由调用方把新 id 通过 LAND 包同步给客户端，形成闭环。</p>
     */
    public int respawnAcrossDimension(ServerLevel level, double x, double y, double z, float yRot) {
        discard();
        try {
            ArmorStand s = EntityType.ARMOR_STAND.create(level);
            if (s == null) {
                return -1;
            }
            s.setInvisible(true);
            s.setSilent(true);
            s.setInvulnerable(true);
            s.setNoGravity(true);
            s.moveTo(x, y - s.getEyeHeight(), z, yRot, 0.0F);
            level.addFreshEntity(s);
            stand = s;
            LOGGER.info("[cutscene] camera stand RESPAWNED across dimension (new id={}, dim={})",
                    s.getId(), level.dimension().location());
            return s.getId();
        } catch (Throwable t) {
            LOGGER.warn("[cutscene] camera stand respawn failed: {}", t.toString());
            stand = null;
            return -1;
        }
    }

    public void discard() {
        if (stand != null) {
            try {
                stand.discard();
            } catch (Throwable ignored) {
            }
            stand = null;
        }
    }

    /** 当前相机锚点实体 id（跨维度重建后调用方需重新读取并同步客户端）；无实体返回 -1。 */
    public int currentId() {
        return stand != null && stand.isAlive() ? stand.getId() : -1;
    }

    public boolean isAlive() {
        return stand != null && stand.isAlive();
    }

    /** 将相机锚点实体瞬时传送（玩家切换舞台时一并跟随，保证始终在玩家跟踪范围内）。 */
    public void teleportTo(ServerLevel level, double x, double y, double z) {
        if (stand != null && stand.isAlive()) {
            try {
                // Entity.teleportTo 7 参版本：绝对坐标传送并立即向客户端下发位置同步包，
                // 保留当前朝向（yRot/xRot）；RelativeMovement 传空集表示全部按绝对坐标处理。
                stand.teleportTo(level, x, y, z, java.util.EnumSet.noneOf(net.minecraft.world.entity.RelativeMovement.class), stand.getYRot(), stand.getXRot());
                stand.setNoGravity(true);
            } catch (Throwable ignored) {
            }
        }
    }
}
