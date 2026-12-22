package sfmod.etbw2.narrative.client;

import net.minecraft.world.phys.Vec3;
import sfmod.etbw2.narrative.client.CutsceneSession.CameraPose;

/**
 * 通用 BOSS 对话特写机位模板（2.8.27）。
 *
 * <p><b>通用约束</b>：BOSS 对话特写默认用以下三类机位——
 * <ol>
 *   <li>{@link #overShoulder}：玩家越肩 + BOSS 同框（默认首选，交代双方站位与对峙关系）；</li>
 *   <li>{@link #bossFront}：BOSS 正面近景（台词重音 / 情绪特写）；</li>
 *   <li>{@link #headCloseUp}：头部对话特写（收尾强调）。</li>
 * </ol>
 * 三类可按对话节拍轮换（越肩 → 正面 → 头部），段内用 {@link CinematicEase} 缓动消除匀速滑轨感。</p>
 *
 * <p><b>适用范围</b>：仅"对话特写"镜头。场景 / 内容演示保持各演出既有分镜不动。
 * 只有用户明确为某段对话指定专属分镜时（如 plot1 女王 8 段、plot4 先驱者 4 窗已指定过，
 * 保留其专属机位），才不用本模板；未指定的对话段一律走本模板。</p>
 *
 * <p>机位全部相对双方实时坐标构建，双方已由 {@code BossDialogueFacing} 转向面对面，因此
 * 相机始终架在 BOSS 面朝一侧 / 玩家肩后，保证"同框 + 正面"构图稳定。</p>
 */
public final class DialogueCameraTemplates {

    private DialogueCameraTemplates() {
    }

    /**
     * ① 玩家越肩 + BOSS 同框：相机架在玩家肩后偏上，越过玩家肩膀看向 BOSS 上半身。
     *
     * @param playerPos 玩家眼位或脚底参考点（内部 +1.6 抬到视高）
     * @param playerYaw 玩家朝向（度，面向 BOSS）
     * @param bossPos   BOSS 参考点（脚底）
     */
    public static CameraPose overShoulder(Vec3 playerPos, float playerYaw, Vec3 bossPos) {
        double yawRad = Math.toRadians(playerYaw);
        // 玩家面朝方向 fwd = (-sin(yaw), 0, cos(yaw))；右向 right = (fwd.z, 0, -fwd.x)
        double fx = -Math.sin(yawRad);
        double fz = Math.cos(yawRad);
        double rx = fz;
        double rz = -fx;
        Vec3 cam = playerPos
                .add(-fx * 2.3, 2.15, -fz * 2.3)   // 玩家后上方
                .add(rx * 0.75, 0.0, rz * 0.75);    // 肩侧偏移
        Vec3 look = bossPos.add(0.0, 1.5, 0.0);      // BOSS 上半身
        return new CameraPose(cam, look);
    }

    /**
     * ② BOSS 正面近景：相机架在 BOSS 面朝方向前方 3 格，正对 BOSS 头胸。
     *
     * @param bossPos BOSS 参考点（脚底）
     * @param bossYaw BOSS 朝向（度，面向玩家）
     */
    public static CameraPose bossFront(Vec3 bossPos, float bossYaw) {
        double yawRad = Math.toRadians(bossYaw);
        double fx = -Math.sin(yawRad);
        double fz = Math.cos(yawRad);
        Vec3 cam = bossPos.add(fx * 3.0, 1.95, fz * 3.0);
        Vec3 look = bossPos.add(0.0, 1.55, 0.0);
        return new CameraPose(cam, look);
    }

    /**
     * ③ 头部对话特写：相机贴近 BOSS 面朝方向前方 1.7 格，注视头部。
     *
     * @param bossPos BOSS 参考点（脚底）
     * @param bossYaw BOSS 朝向（度，面向玩家）
     */
    public static CameraPose headCloseUp(Vec3 bossPos, float bossYaw) {
        double yawRad = Math.toRadians(bossYaw);
        double fx = -Math.sin(yawRad);
        double fz = Math.cos(yawRad);
        Vec3 cam = bossPos.add(fx * 1.7, 1.85, fz * 1.7);
        Vec3 look = bossPos.add(0.0, 1.7, 0.0);
        return new CameraPose(cam, look);
    }
}
