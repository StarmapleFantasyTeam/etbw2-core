package sfmod.etbw2.narrative.server;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 2.2.8_pre19：「剧情中保存 · 玩家回原位」存档桥接器。
 *
 * <p><b>背景 / 用户实测问题</b>：plot1 蜂后演出走的是「真实跨维度传送玩家本体」方案——
 * 森林暖机段 / 巨魔竞技场段会把玩家 {@code teleportTo} 到 {@code shadow_forest} 维度。
 * 玩家若在此期间按 Esc「保存并退出」，原版 {@code Entity.saveWithoutId} 会把玩家
 * <b>当前场景坐标</b>写进 {@code Pos}、{@code ServerPlayer.addAdditionalSaveData} 会把
 * <b>当前场景维度</b>写进 {@code Dimension}。重进存档玩家就直接落在场景里——
 * 等于把演出临时位置持久化成了常驻位置（用户称「约等于作弊传送」）。</p>
 *
 * <p><b>修复</b>：{@link sfmod.etbw2.narrative.mixin.ServerPlayerSaveMixin} 在
 * {@code ServerPlayer.addAdditionalSaveData} 尾部调用本桥。若该玩家正处于任一叙事演出
 * （正式蜂后演出 / 测试运镜），且触发点信息齐全，就用触发点覆盖 NBT 的
 * Pos / Rotation / Dimension——<b>只改写入磁盘的 NBT，不动内存中的玩家实体</b>，
 * 演出中的真实传送与运镜完全不受影响。演出结束后的正常保存不受影响（会话已清空）。</p>
 *
 * <p>正式演出与测试会话各自实现查询，本桥只做汇总；两类会话都为空时返回 null
 * （=非演出态，不做任何改写）。</p>
 */
public final class SaveRestoreBridge {

    /**
     * pre21：跨登出保存存活的触发点快照。
     *
     * <p>原版 {@code PlayerList.remove} 字节码顺序是「先 firePlayerLoggedOut（我们的中止链
     * 在此清空演出会话）→ 再 save(player) 写 NBT」。pre19 的 {@code resolveSaveOrigin} 只在
     * 会话仍活着时返回触发点，登出保存时会话已被清空 → 竞技场坐标原样落盘（用户实测重进
     * 卡在 shadow_forest 竞技场站位）。为此在演出开始时把触发点写入本 map，登出中止不移除，
     * 只在实际写盘时由 mixin 读取；玩家再次登录时清除（此时存档已写完，避免污染后续正常保存）。</p>
     */
    private static final Map<UUID, SaveOrigin> PENDING_ORIGINS = new ConcurrentHashMap<>();

    /** 演出开始：登记该玩家的触发点快照（覆盖旧值）。 */
    public static void noteOrigin(ServerPlayer player, SaveOrigin origin) {
        if (player != null && origin != null && origin.valid()) {
            PENDING_ORIGINS.put(player.getUUID(), origin);
        }
    }

    /** 玩家再次登录：存档已落盘，清除残留快照，避免污染之后的正常保存。 */
    public static void clearOrigin(ServerPlayer player) {
        if (player != null) {
            PENDING_ORIGINS.remove(player.getUUID());
        }
    }

    private SaveRestoreBridge() {
    }

    /** 玩家触发演出时的原始位姿（写入存档用）。dimension 为触发点所在维度。 */
    public static final class SaveOrigin {
        public final Vec3 pos;
        public final float yaw;
        public final float pitch;
        public final ResourceKey<Level> dimension;

        public SaveOrigin(Vec3 pos, float yaw, float pitch, ResourceKey<Level> dimension) {
            this.pos = pos;
            this.yaw = yaw;
            this.pitch = pitch;
            this.dimension = dimension;
        }

        public boolean valid() {
            return pos != null && dimension != null;
        }
    }

    /**
     * 若玩家正处于叙事演出且可解析触发点，返回应写入存档的原始位姿；否则 null。
     * 正式演出优先，其次测试会话。
     */
    @Nullable
    public static SaveOrigin resolveSaveOrigin(ServerPlayer player) {
        if (player == null) {
            return null;
        }
        // pre21 优先：跨登出保存存活的快照（登出中止已清空会话时仅此可用）。
        SaveOrigin pending = PENDING_ORIGINS.get(player.getUUID());
        if (pending != null && pending.valid()) {
            return pending;
        }
        try {
            SaveOrigin o = QueenBeeCutsceneHandler.getSaveOrigin(player);
            if (o != null && o.valid()) {
                return o;
            }
        } catch (Throwable ignored) {
        }
        try {
            SaveOrigin o = CutsceneTestManager.getSaveOrigin(player);
            if (o != null && o.valid()) {
                return o;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
}
