package sfmod.etbw2.narrative.server;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Set;

/**
 * 2.2.7 安全点保护（plot4 范式，用户定案）：<b>所有剧情的核心场景</b>（触发点 / BOSS / 对话
 * NPC 所在区块）一律 {@code setChunkForced} 强制加载，<b>避免演出中途被区块系统卸载</b>；
 * 只有剧情正式结束、被跳过、异常中止、掉线或超时回收时才统一取消保护清理。
 *
 * <p>远端舞台剧情（plot1 村庄、plot2 污秽舞台、plot4 污秽实景）已有各自的强制加载管理；
 * 本类供<b>原地拍摄</b>剧情（forest / doomstar / plot3 / hyde / redknight）与测试模式
 * 的通用保活使用——这些剧情玩家全程在现场，玩家 ticket 本就保活核心区块，强制加载是
 * 额外保险（服务端卡顿、客户端边界情况、未来加入传送镜头时不再裸奔）。</p>
 *
 * <p>用法：演出开始时 {@link #forceAround} 记录返回的区块集合；收尾（finish / abort /
 * 超时回收）时 {@link #release} 统一归还。幂等、异常吞并，不影响演出主流程。</p>
 */
public final class CutsceneChunkGuard {

    private static final Logger LOGGER = LoggerFactory.getLogger("etbw2-narrative");

    private CutsceneChunkGuard() {
    }

    /**
     * 以 {@code center} 为中心强制加载 {@code radius}（切比雪夫距离）范围区块，
     * 记入 {@code out}；返回实际成功强制的数量。重复调用幂等（已在集合内的跳过）。
     */
    public static int forceAround(ServerLevel level, Vec3 center, int radius, Set<ChunkPos> out) {
        if (level == null || center == null || out == null) {
            return 0;
        }
        ChunkPos c = new ChunkPos(new BlockPos(
                (int) Math.floor(center.x), (int) Math.floor(center.y), (int) Math.floor(center.z)));
        return forceAround(level, c, radius, out);
    }

    /** 区块坐标重载，语义同上。 */
    public static int forceAround(ServerLevel level, ChunkPos c, int radius, Set<ChunkPos> out) {
        if (level == null || c == null || out == null) {
            return 0;
        }
        int n = 0;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                ChunkPos cp = new ChunkPos(c.x + dx, c.z + dz);
                if (out.contains(cp)) {
                    continue;
                }
                try {
                    if (level.setChunkForced(cp.x, cp.z, true)) {
                        out.add(cp);
                        n++;
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        if (n > 0) {
            LOGGER.info("[chunk-guard] forced {} chunks around {} (r={}, total={})",
                    n, c, radius, out.size());
        }
        return n;
    }

    /** 统一归还保活区块（幂等；收尾 / 超时 / 掉线时调用）。 */
    public static void release(ServerLevel level, Set<ChunkPos> guarded) {
        if (level == null || guarded == null || guarded.isEmpty()) {
            return;
        }
        for (ChunkPos cp : guarded) {
            try {
                level.setChunkForced(cp.x, cp.z, false);
            } catch (Throwable ignored) {
            }
        }
        LOGGER.info("[chunk-guard] released {} guarded chunks", guarded.size());
        guarded.clear();
    }
}
