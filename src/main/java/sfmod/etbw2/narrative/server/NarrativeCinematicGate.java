package sfmod.etbw2.narrative.server;

/**
 * 2.5.5 全局叙事演出闸口——任意 narrative 演出（含运镜测试会话）进行中返回 {@code true}。
 *
 * <p><b>为什么需要它</b>：{@code etbw2_boss_dialogs}（BOSS 台词系统）此前通过反射
 * 软依赖检查 {@code QueenBeeCutsceneHandler.isRunning()}（plot1 单点闸口）来决定
 * 入场 / 阶段 / 技能 / 死亡台词是否静默。plot2 起的其它演出不在这个检查里，
 * 于是 plot4 演出中击杀先驱者时，boss_dialogs 的死亡台词（"祝你好运"等）与
 * narrative 的 CG 台词层（两者都锚在 actionbar + 4.8% 屏高的同一位置）完全重叠。
 * 本类把全部演出的运行态收拢到一个反射入口，供外部模组统一检查。</p>
 *
 * <p><b>覆盖范围</b>：plot1cg（蜂后）/ forestcg（暗影森林）/ doomstarcg（厄星击杀）/
 * plot2cg（灭世）/ plot3cg / plot4cg（先驱者濒死）/ 红骑士 / 海德，以及
 * {@link CutsceneTestManager} 的全部运镜测试会话（含悼亡者、plot4 实景测试等）。</p>
 *
 * <p>本类不加载任何客户端类，专用服务端可用；对未在运行的演出全部短路返回，
 * 每 BOSS tick 调用的开销可忽略（与既有 {@code CutsceneCommandGuard} 同源）。</p>
 */
public final class NarrativeCinematicGate {

    private NarrativeCinematicGate() {
    }

    /** 是否有任意叙事演出（含运镜测试）进行中。 */
    public static boolean anyRunning() {
        return QueenBeeCutsceneHandler.isRunning()
                || ForestCutsceneHandler.isRunning()
                || DoomStarCutsceneHandler.isRunning()
                || Plot2CutsceneHandler.isRunning()
                || Plot3CutsceneHandler.isRunning()
                || Plot4CutsceneHandler.isRunning()
                || RedKnightCutsceneHandler.isRunning()
                || HydeCutsceneHandler.isRunning()
                || PrologueCutsceneHandler.isRunning()
                || UnifiedCgHandler.isRunning()
                || CutsceneTestManager.isActiveAny();
    }

    /**
     * 2.8.7：入场台词是否应压制。A 类演出照旧压制；但 B 类召唤 BOSS 过场
     * （{@link SummonCgGate} 登记的 BOSS）要求保留出场台词，返回 false。
     * 仅在 boss_dialogs 的 onEntityJoin 处理器使用，其余三类台词仍走 {@link #anyRunning()}。
     */
    public static boolean entranceSuppressedFor(net.minecraft.world.entity.Entity entity) {
        if (entity == null) {
            return anyRunning();
        }
        net.minecraft.resources.ResourceLocation id =
                net.minecraft.world.entity.EntityType.getKey(entity.getType());
        String bossId = id == null ? "" : id.toString();
        if (SummonCgGate.keepsEntrance(bossId)) {
            return false;
        }
        return anyRunning();
    }
}
