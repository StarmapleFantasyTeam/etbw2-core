package sfmod.etbw2.narrative.server;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.network.PacketDistributor;
import sfmod.etbw2.narrative.network.BossDialogueFacingPacket;
import sfmod.etbw2.narrative.network.NarrativePackets;

import java.util.HashMap;
import java.util.Map;

/**
 * 通用 BOSS 对话「双方面对面」平滑转向（2.8.27）。
 *
 * <p><b>通用约束</b>：每个 BOSS 对话剧情强制 BOSS 朝向玩家、玩家朝向 BOSS，两者互相转向到
 * 面对面。转向方式参考魔之逆鳞的角色自动转向——<b>0.55s smootherstep 平滑曲线</b>，而非
 * 旧版 {@code faceTowards} 的瞬时 setYRot（那会在对话开篇瞬间"啪"地扭头）。</p>
 *
 * <p><b>权威分层</b>：</p>
 * <ul>
 *   <li><b>BOSS 侧（服务端权威）</b>：BOSS 是服务端实体，服务端每 tick 用平滑曲线逼近目标
 *       朝向，原版实体旋转同步包自动下发到所有客户端；</li>
 *   <li><b>玩家侧（包驱动 + 客户端本地平滑）</b>：本地玩家朝向被 {@code CutsceneInputLock}
 *       每帧钉死，服务端 setYRot 无效。本类在转向启动 / 目标显著变化时下发
 *       {@link BossDialogueFacingPacket}，客户端 InputLock 据此在 0.55s 内平滑转向并接管钉死值。</li>
 * </ul>
 *
 * <p><b>状态去重</b>：按实体 id 维护每实体的转向状态（起始朝向 + 目标 + 起始时刻）。目标变化
 * 超阈值（BOSS 移动 / 玩家被换到新舞台）才重启平滑并发包，避免 per-tick 发包风暴与反复重启。</p>
 */
public final class BossDialogueFacing {

    /** 转向时长（秒）——用户定案 0.55s 平滑曲线。 */
    public static final float TURN_SECONDS = 0.55F;

    /** 目标变化超过此角度（度）才重启平滑 + 重发包；抑制实体微小抖动导致的重启。 */
    private static final float RETARGET_DEG = 2.0F;

    private static final Map<Integer, TurnState> STATES = new HashMap<>();

    private static final class TurnState {
        float fromYaw;
        float fromPitch;
        float toYaw;
        float toPitch;
        long startNanos;
        boolean packetSent;

        TurnState(float fy, float fp, float ty, float tp, long now) {
            this.fromYaw = fy;
            this.fromPitch = fp;
            this.toYaw = ty;
            this.toPitch = tp;
            this.startNanos = now;
        }
    }

    private BossDialogueFacing() {
    }

    /**
     * 让 {@code from} 在 0.55s 平滑曲线内转向 {@code to}（水平朝向 + 头部 + 俯仰）。
     * 每 tick 调用即可；内部按实体 id 去重，仅在首次或目标显著变化时重启平滑。
     *
     * @param from  转向发起方（BOSS 或玩家）
     * @param to    面对的目标（玩家或 BOSS）
     */
    public static void faceTowards(Entity from, Entity to) {
        if (from == null || to == null || !from.isAlive()) {
            return;
        }
        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        float targetYaw = (float) (Math.atan2(dx, dz) * 180.0 / Math.PI);
        double dy = (to.getY() + to.getEyeHeight()) - (from.getY() + from.getEyeHeight());
        double horiz = Math.max(0.05, Math.sqrt(dx * dx + dz * dz));
        float targetPitch = Mth.clamp((float) (-Math.atan2(dy, horiz) * 180.0 / Math.PI), -60.0F, 60.0F);

        int key = from.getId();
        long now = System.nanoTime();
        TurnState st = STATES.get(key);
        if (st == null
                || Math.abs(Mth.wrapDegrees(targetYaw - st.toYaw)) > RETARGET_DEG
                || Math.abs(targetPitch - st.toPitch) > RETARGET_DEG) {
            st = new TurnState(from.getYRot(), from.getXRot(), targetYaw, targetPitch, now);
            STATES.put(key, st);
        }

        float k = Mth.clamp((float) ((now - st.startNanos) / (TURN_SECONDS * 1_000_000_000.0)), 0.0F, 1.0F);
        float eased = smootherstep(k);
        float yaw = st.fromYaw + Mth.wrapDegrees(st.toYaw - st.fromYaw) * eased;
        float pitch = Mth.lerp(eased, st.fromPitch, st.toPitch);
        from.setYRot(yaw);
        from.setXRot(pitch);
        from.setYHeadRot(yaw);
        if (from instanceof Mob mob) {
            mob.setYBodyRot(yaw);
        }

        // 玩家侧：本地玩家朝向被 InputLock 钉死，服务端 setYRot 无效 → 发包让客户端本地平滑。
        if (from instanceof ServerPlayer sp && !st.packetSent) {
            st.packetSent = true;
            NarrativePackets.INSTANCE.send(
                    PacketDistributor.PLAYER.with(() -> sp),
                    new BossDialogueFacingPacket(true, st.toYaw, st.toPitch));
        }
    }

    /** 演出结束：清该实体转向状态并通知客户端退出对话朝向模式（恢复 InputLock 入场朝向钉死）。 */
    public static void end(Entity from) {
        if (from == null) {
            return;
        }
        STATES.remove(from.getId());
        if (from instanceof ServerPlayer sp) {
            NarrativePackets.INSTANCE.send(
                    PacketDistributor.PLAYER.with(() -> sp),
                    new BossDialogueFacingPacket(false, 0.0F, 0.0F));
        }
    }

    /** 全局清理（服务端停机 / 会话回收）。 */
    public static void clear() {
        STATES.clear();
    }

    /** smootherstep（6t⁵ − 15t⁴ + 10t³）：两端一阶/二阶导为 0，起停无突变。 */
    private static float smootherstep(float t) {
        if (t <= 0.0F) {
            return 0.0F;
        }
        if (t >= 1.0F) {
            return 1.0F;
        }
        return t * t * t * (t * (t * 6.0F - 15.0F) + 10.0F);
    }
}
