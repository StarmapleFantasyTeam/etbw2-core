package sfmod.etbw2.narrative.server;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import sfmod.etbw2.narrative.Etbw2Narrative;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 过场玩家钉位器（全演出通用，v1.5.9）。
 *
 * <p><b>为什么需要它</b>：远端舞台镜头窗口内，客户端区块中心被切到舞台区域，
 * 触发点地形在<b>客户端</b>被卸载；客户端玩家物理照常运行（输入锁只锁输入不锁物理），
 * 玩家会在客户端持续坠落（实测 168 秒坠到 Y=-11834 后被服务端 void 判定击杀）。</p>
 *
 * <p><b>分级纠正</b>（避免位置同步包风暴；阈值与客户端采纳阈值对齐为 8 格）：</p>
 * <ul>
 *   <li>偏差 &le; 0.5 格：不处理（正常站位抖动，零开销）；</li>
 *   <li>0.5 &lt; 偏差 &le; 8 格：服务端静默 {@code setPos} 拉回（不发位置包——
 *       客户端本就被客户端侧冻结钉在同一位置，无需同步）；</li>
 *   <li>偏差 &gt; 8 格：6 参 {@code teleportTo} 硬传送（向客户端下发
 *       {@code ClientboundPlayerPositionPacket} 强制同步）——只应在客户端冻结失效时触发，
 *       客户端侧对 ≥8 格的坐标突变会采纳为新的冻结锚点，不会与钉位拉锯。</li>
 * </ul>
 *
 * <p>锚点坐标 = 演出开始时保存的<b>真实出发点（含 Y 高度）</b>，直到演出完成、
 * 玩家被移回原点后才随会话对象一起清除（v1.5.9 方案 C）。</p>
 */
public final class CutscenePlayerPin {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    private CutscenePlayerPin() {
    }

    /**
     * 把玩家钉回锚点（仅位置；朝向保持当前值，由 {@code faceTowards} 单独控制）。
     * 每次调用同时清零摔落距离，杜绝摔落伤害积累。
     */
    public static void pin(ServerPlayer player, Vec3 anchor) {
        if (player == null || anchor == null || !player.isAlive()) {
            return;
        }
        try {
            double dx = player.getX() - anchor.x;
            double dy = player.getY() - anchor.y;
            double dz = player.getZ() - anchor.z;
            double d2 = dx * dx + dy * dy + dz * dz;
            if (d2 > 64.0) {
                // 大偏差（客户端坠落 / 漂移失控）：硬传送回锚点（含位置同步包）
                LOGGER.warn("[cutscene-pin] player deviated {} blocks from anchor — hard teleporting back",
                        String.format("%.1f", Math.sqrt(d2)));
                player.teleportTo(player.serverLevel(), anchor.x, anchor.y, anchor.z,
                        player.getYRot(), player.getXRot());
            } else if (d2 > 0.25) {
                // 小偏差：服务端静默拉回（不发位置包）
                player.setPos(anchor.x, anchor.y, anchor.z);
            }
            player.fallDistance = 0.0F;
        } catch (Throwable ignored) {
        }
    }

    /**
     * 触发柱地表（WORLD_SURFACE 顶块）是否为液体（海面 / 湖面 / 熔岩面）。
     * 2.2.7 用户定案：海面触发<b>不找陆地</b>，玩家无敌 + 不耗氧气兜底，
     * 机位基准由客户端下压到海面高度取景。
     */
    public static boolean isOverWater(ServerLevel level, Vec3 anchor) {
        if (level == null || anchor == null) {
            return false;
        }
        try {
            int bx = (int) Math.floor(anchor.x);
            int bz = (int) Math.floor(anchor.z);
            int hy = level.getHeight(Heightmap.Types.WORLD_SURFACE, bx, bz);
            return !level.getBlockState(new net.minecraft.core.BlockPos(bx, hy, bz))
                    .getFluidState().isEmpty();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * 触发点本体是否位于水中（水下触发：剧情期间玩家钉在水下，需无敌 + 不耗氧气；
     * 结束还原时改传<b>液面顶端</b>而不是留在海底）。
     */
    public static boolean isUnderwater(ServerLevel level, Vec3 anchor) {
        if (level == null || anchor == null) {
            return false;
        }
        try {
            return !level.getBlockState(net.minecraft.core.BlockPos.containing(anchor))
                    .getFluidState().isEmpty();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * 触发柱液面（WORLD_SURFACE 顶块）上方 1 格——水中触发的演出结束还原目标
     * （「结束时应立刻传回海平面而不是保持海底」）。
     */
    public static Vec3 liquidSurface(ServerLevel level, Vec3 anchor) {
        int bx = (int) Math.floor(anchor.x);
        int bz = (int) Math.floor(anchor.z);
        int gy = level.getHeight(Heightmap.Types.WORLD_SURFACE, bx, bz) + 1;
        return new Vec3(anchor.x, gy, anchor.z);
    }
}
