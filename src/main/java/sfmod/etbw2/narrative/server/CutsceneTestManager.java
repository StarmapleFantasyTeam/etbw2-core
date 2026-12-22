package sfmod.etbw2.narrative.server;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.cutscene.CutsceneTimeline;
import sfmod.etbw2.narrative.cutscene.DoomStarTimeline;
import sfmod.etbw2.narrative.cutscene.ForestTimeline;
import sfmod.etbw2.narrative.cutscene.Plot2Timeline;
import sfmod.etbw2.narrative.cutscene.Plot3Timeline;
import sfmod.etbw2.narrative.cutscene.Plot4Timeline;
import sfmod.etbw2.narrative.network.CutscenePreloadPacket;
import sfmod.etbw2.narrative.network.CutsceneTestStartPacket;
import sfmod.etbw2.narrative.network.NarrativePackets;
import sfmod.etbw2.narrative.network.Plot2CutscenePreloadPacket;
import sfmod.etbw2.narrative.network.Plot2CutsceneStartPacket;
import sfmod.etbw2.narrative.network.Plot4ScenePreloadPacket;
import sfmod.etbw2.narrative.network.Plot1SceneTeleportPacket;
import sfmod.etbw2.narrative.network.VillageVillagerPacket;
import sfmod.etbw2.narrative.network.WitherCommanderPacket;
import sfmod.etbw2.narrative.network.TrollBossPacket;
import sfmod.etbw2.narrative.network.ForestArenaPacket;
import sfmod.etbw2.narrative.network.Plot1WarpPacket;
import net.minecraftforge.network.PacketDistributor;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 运镜测试会话管理（{@code /etbw2 play_cg <cg>}）：以当前坐标触发一场纯客户端演出。
 *
 * <p><b>2.2.7 双模式</b>：{@code quick=true}（默认）为纯运镜预览——不初始化、
 * 不选远端场景、不预载、不改世界时间、不执行任何正式演出脚本，指令下发即开播；
 * {@code quick=false} 为正式演出的可达测试入口，按剧情需要执行初始化（plot1
 * 村庄选址 + 正午/暗影之日脚本、plot2 真实结构舞台、plot4 污秽群系实景），并统一采用
 * plot4 范式：先显示「剧情加载中」，播放前把远端区块预载并常驻，中途硬切零等待。</p>
 *
 * <p>测试会话始终不击杀 / 不写存档标记 / 不放奖励；服务端负责生成相机盔甲架、
 * 发 {@link CutsceneTestStartPacket}、在「长按空格结束 / 超时 / 玩家死亡掉线」时
 * 回收盔甲架，并还原 false 完整模式临时改动的世界状态（时间 / 昼夜循环 / 暗影之日）。</p>
 *
 * <p>客户端的运镜 / 字幕 / 主题曲 / 标题卡与正式演出完全一致（forestcg 测试同样
 * 执行「自动向前走 8 格」，由客户端按入场朝向驱动），仅提示文案与结束方式不同：
 * 右下角常驻「长按 [空格] 结束运镜测试」，长按即刻结束。</p>
 */
@Mod.EventBusSubscriber(modid = Etbw2Narrative.MOD_ID)
public final class CutsceneTestManager {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    /** 测试会话的存活上限（秒）：正式演出总长 + 余量，超时强制回收盔甲架。 */
    private static final double LIFETIME_FOREST = ForestTimeline.TOTAL + 15.0;
    private static final double LIFETIME_PLOT1 = CutsceneTimeline.TOTAL + 15.0;
    private static final double LIFETIME_DOOMSTAR = DoomStarTimeline.TOTAL + 15.0;
    private static final double LIFETIME_PLOT2 = Plot2Timeline.TOTAL + 15.0;
    private static final double LIFETIME_PLOT3 = Plot3Timeline.TOTAL + 15.0;
    /** prologuecg（序章 · 最后一缕阳光，30.6 秒）。 */
    private static final double LIFETIME_PROLOGUE = sfmod.etbw2.narrative.cutscene.PrologueTimeline.TOTAL + 15.0;
    /** plot4cg（先驱者濒死过场，45 秒）。 */
    private static final double LIFETIME_PLOT4 = Plot4Timeline.TOTAL + 15.0;
    /** hydecg（海德对话，46 秒）。 */
    private static final double LIFETIME_HYDE = sfmod.etbw2.narrative.cutscene.HydeTimeline.TOTAL + 15.0;
    /** redknightcg（血红骑士真身对话，48 秒）。 */
    private static final double LIFETIME_REDKNIGHT = sfmod.etbw2.narrative.cutscene.RedKnightTimeline.TOTAL + 15.0;
    /** plot5/6 占位 CG（共享 30 秒时间轴）。 */
    private static final double LIFETIME_PLOT_STUB = sfmod.etbw2.narrative.cutscene.PlotStubTimeline.TOTAL + 15.0;
    // 2026-12-11 实装批次：维度首入 CG / 末影收尾 / plot5cg 正式分镜的测试会话生命周期。
    private static final double LIFETIME_DIM_END = sfmod.etbw2.narrative.cutscene.DimCgSpecs.specOf(sfmod.etbw2.narrative.cutscene.DimCgSpecs.CG_END).end() + 15.0;
    private static final double LIFETIME_ENDER_GUARD = sfmod.etbw2.narrative.cutscene.EnderGuardTimeline.TOTAL + 15.0;
    private static final double LIFETIME_PLOT5 = sfmod.etbw2.narrative.cutscene.Plot5Timeline.TOTAL + 15.0;
    /** 预布置最短等待（tick）：防「剧情加载中」一闪而过；开播以村庄区块就绪为准（动态门控）。 */
    private static final int PRELOAD_TICKS = 12;
    /** 预布置最长等待（tick，安全阀）：远端区块生成可能较慢。 */
    private static final int PRELOAD_MAX_TICKS = 600;
    /** 2.2.7 补全 v2：plot4 实景完整模式预布置最长等待（tick，150s）——远程全新区域
     *  依赖原版异步管线生成，实测可达 1~2 分钟；超时后照常开播（实景自动降级跳过）。 */
    private static final int PRELOAD_MAX_TICKS_PLOT4 = 3000;
    /** 2.2.7 补全：plot1 false 完整模式预布置最长等待（tick，150s）——远端村庄选址 +
     *  relay 区块异步生成/下发可能较慢；超时后照常开播（地形由 relay 继续补发）。 */
    private static final int PRELOAD_MAX_TICKS_PLOT1 = 3000;
    /** plot1 false 完整模式预布置最短展示（tick）：避免「剧情加载中」一闪而过。 */
    private static final int PRELOAD_TICKS_PLOT1 = 12;
    /** plot2 完整模式预布置最短展示（tick）：避免「剧情加载中」一闪而过。 */
    private static final int PRELOAD_TICKS_PLOT2 = 12;
    // v1.8.6 补全：complete 模式区块预生成参数（与正式演出 Plot2CutsceneHandler 同口径）
    private static final int PREGEN_RADIUS_CHUNKS = 8;
    private static final int PREGEN_CHUNKS_PER_TICK = 2;
    private static final long PREGEN_TIMEOUT_SECONDS = 60L;

    /** 两锚点周围半径 {@value #PREGEN_RADIUS_CHUNKS} 区块（圆形，去重）的预生成队列。 */
    private static java.util.List<net.minecraft.world.level.ChunkPos> buildPlot2PregenQueue(
            Vec3 pyramid, Vec3 prison) {
        java.util.LinkedHashSet<net.minecraft.world.level.ChunkPos> set = new java.util.LinkedHashSet<>();
        java.util.List<Vec3> anchors = new java.util.ArrayList<>();
        if (pyramid != null) {
            anchors.add(pyramid);
        }
        if (prison != null) {
            anchors.add(prison);
        }
        for (Vec3 a : anchors) {
            net.minecraft.world.level.ChunkPos center = new net.minecraft.world.level.ChunkPos(
                    net.minecraft.core.BlockPos.containing(a));
            for (int dx = -PREGEN_RADIUS_CHUNKS; dx <= PREGEN_RADIUS_CHUNKS; dx++) {
                for (int dz = -PREGEN_RADIUS_CHUNKS; dz <= PREGEN_RADIUS_CHUNKS; dz++) {
                    if (dx * dx + dz * dz <= PREGEN_RADIUS_CHUNKS * PREGEN_RADIUS_CHUNKS + 1) {
                        set.add(new net.minecraft.world.level.ChunkPos(center.x + dx, center.z + dz));
                    }
                }
            }
        }
        return new java.util.ArrayList<>(set);
    }
    /** plot2 完整模式预布置最长等待（tick，安全阀）：结构搜索内部 40s 兜底 + 余量。 */
    private static final int PRELOAD_MAX_TICKS_PLOT2 = 1400;

    /** 玩家 UUID → 测试会话（同一玩家同一时刻最多一场测试）。 */
    private static final Map<UUID, TestSession> SESSIONS = new ConcurrentHashMap<>();

    private static final class TestSession {
        final String cgId;
        final ServerPlayer player;
        final CutsceneCameraRig camera;
        final long expireAtTick;
        int cameraId = -1;
        int suppressSeconds;
        Vec3 playerSavedPos;
        boolean playerInvulnSaved;
        /** 2.2.7 安全点保护：测试剧情核心场景（玩家出发点 3×3）强制加载，restoreSession 统一释放。 */
        final java.util.Set<net.minecraft.world.level.ChunkPos> guardedChunks = new java.util.HashSet<>();
        int preloadTicks;
        boolean started;
        /** plot1 测试已进入预布置（黑屏+剧情加载中），等待客户端区块就绪后发正式 TestStart。 */
        boolean preloading;
        @javax.annotation.Nullable
        VillageStage.Snapshot village;
        /** v1.5.7 远端村庄投递（测试同样不传送玩家）。 */
        @javax.annotation.Nullable
        CinematicRelay villageRelay;
        /** 村庄投递锚点（与 villageRelay 配套，供区块就绪后生成演示村民取地表）。 */
        @javax.annotation.Nullable
        Vec3 villageRelayAnchor;
        boolean villageStaged;
        @javax.annotation.Nullable
        Plot2Stage plot2Stage;
        int tick;
        // —— plot2 完整模式（分帧寻找真实结构 + 在真实结构旁搭建舞台）——
        boolean plot2Complete;
        @javax.annotation.Nullable
        Plot2Sites.SiteSearch plot2PyramidSearch;
        @javax.annotation.Nullable
        Plot2Sites.SiteSearch plot2PrisonSearch;
        @javax.annotation.Nullable
        Vec3 plot2PyramidAnchor;
        @javax.annotation.Nullable
        Vec3 plot2PrisonAnchor;
        boolean plot2TransferredToPyramid;
        boolean plot2TransferredToPrison;
        // v1.8.6 补全：complete 模式此前完全没有区块预生成，传送后全靠原版流送，
        // 弱设备上看的是虚空。与正式演出同款：舞台建成后分帧预生成两锚点周边区块。
        java.util.List<net.minecraft.world.level.ChunkPos> plot2PregenQueue;
        int plot2PregenCursor;
        long plot2PregenStartNanos;
        boolean plot2PregenDone;
        // —— v2.2.7 plot2 舞台实体手动同步（修复「plot2 没巨龙模型」回归）——
        // v1.6.0 废弃 relay 后舞台实体全赌原版实体跟踪，实测与 plot1 村民同根因：
        // 真实传送后预生成的舞台实体（巨龙等）不会自动下发到客户端。恢复 passthrough
        // relay 手动同步（AddEntity + 逐 tick 跟随），并顺带强制加载舞台核心区块
        // （巨龙编舞 AI 需要 entity-ticking 区块）。只有剧情正式结束 / 跳过才统一清理。
        final List<CinematicRelay> plot2Relays = new ArrayList<>();
        /** 2.3.1：plot2 舞台实体周期重发 spawn 包的下一次时刻（秒；-1=未启动）。 */
        double plot2StageResyncAt = -1;
        // —— 2.2.7 补全：plot4 实景完整模式（quick=false；寻找污秽群系 → 预载 → 台词段真实切出/切回）——
        @javax.annotation.Nullable
        Plot4DefiledStage plot4Scene;
        boolean plot4Complete;
        /** 2.3.5：测试完整模式的演示先驱者（cataclysm:the_harbinger，NoAI+无敌；restoreSession 统一回收）。 */
        Mob plot4DemoBoss;
        /** 2.3.6：测试完整模式 KILL_AT 真实击杀一次性门。 */
        boolean plot4Killed;
        /** 2.3.6：死亡动画结束（实体清除）爆炸特效一次性门。 */
        boolean plot4ExplosionFired;
        /** 悼亡者时间扭曲出场（v3 #16，测试模式专用）：服务端状态机（保持 ~ 未实装正式链）。 */
        @javax.annotation.Nullable
        MournersTestStage mournersStage;
        // —— 2.2.7 补全：plot1 false 完整模式（正式演出脚本的可达测试入口）——
        boolean plot1Complete;
        /** 0=黑屏已下发待选址 / 1=已选址待地形就绪 / 2=已开播。 */
        int plot1Stage;
        @javax.annotation.Nullable
        Vec3 plot1VillageCenter;
        boolean plot1Streamed;
        /** plot1 村庄 ENTER 后延迟重发村民 spawn 包的时间点（秒；-1 = 已完成）。同正式路径。 */
        double plot1ResyncAt = -1;
        /** v1.8.7：演出墙钟锚点（开播时刻）——服务端 tick 在手机端卡顿时严重滞后（实测 15s behind），
         *  tick 计数使所有节点晚于客户端真实时间触发；客户端 elapsedSeconds 本就是墙钟，服务端对齐之。 */
        long plot1StartWallMs;

        // —— 2.3.0：客户端权威演出时钟（替代墙钟，暂停/切后台不偷跑）——
        /** 客户端上报的演出进度（秒）；负值 = 尚未收到（走墙钟兜底）。单调取最大值。 */
        double clientClockSec = -1.0;

        /** v1.8.7：plot2 测试墙钟锚点（开播时刻）——预布置（结构搜索）不再计入时间轴。 */
        long plot2WallMs;
        /** v1.8.7：plot4 实景测试墙钟锚点（开播时刻）。 */
        long plot4WallMs;
        /** v1.8.7：变异窗结束后村庄投递是否已归还玩家视野。测试端此前缺失此步：中心一直停在村庄，
         *  而 shot 6~11 回到竞技场拍摄——「后面突然远处本来已渲染的地形突然消失」（后段近 90s 虚空）。 */
        boolean plot1RelayRestored;
        /** 2.2.7 第 27 轮：蜂后对话特写段是否已回传触发点（一次性；≥ 门槛防丢节点）。 */
        boolean plot1QueenReturned;
        /** 回传触发点后再补发一次 7×7 地形的时间点（秒；-1 = 已完成/未启用）。 */
        double plot1QueenTerrainResendAt = -1;
        // —— 2.2.8 凋零骷髅司令官引导段（shadowlands:wither_skeleton_commander，软依赖）——
        /** 司令官舞台快照（环形落点 / 全海域临时平台 / 实体 id）。 */
        @javax.annotation.Nullable
        WitherCommanderStage.Snapshot plot1Commander;
        /** 司令官是否已布置（一次性；≥ 门槛防丢节点）。 */
        boolean plot1CommanderStaged;
        /** 司令官是否已清理（一次性；段末 / restoreSession 幂等）。 */
        boolean plot1CommanderCleared;
        /** 玩家触发时的朝向（司令官环形落点优先正前方；plot1 false 完整模式记录）。 */
        float plot1SavedYaw;
        // —— 2.2.8 渊影巨魔跨维度召唤段（测试路径，与正式演出同口径）——
        /** 竞技场舞台快照（shadow_forest 维度 / 祭坛 / 站位 / 临时 BOSS）。 */
        @javax.annotation.Nullable
        ShadowArenaStage.Snapshot plot1Arena;
        /** 竞技场是否已定位（预布置期一次性）。 */
        boolean plot1ArenaLocated;
        /** 2.3.1：暗影维度区块预生成游标/完成标志（预布置期分帧推进，开播门控）。 */
        int plot1ShadowPregenCursor;
        boolean plot1ShadowPregenDone;
        /** 2.6.0：影子世界会话是否已提前布置（预注入模式，森林段节点只发 ENGAGE）。 */
        boolean plot1ShadowArmed;
        /** 是否已跨维度进入竞技场并召唤 BOSS（一次性；≥ 门槛防丢节点）。 */
        boolean plot1TrollEntered;
        /** 是否已传回主世界并回收 BOSS（一次性；幂等）。 */
        boolean plot1TrollLeft;
        /** 玩家当前是否在 shadow_forest 竞技场（away 期间不按触发点钉位）。 */
        boolean plot1TrollPlayerAway;
        /** 触发时的主世界维度（跨维度回程用；玩家在 shadow_forest 时 serverLevel() 已非此值）。 */
        @javax.annotation.Nullable
        net.minecraft.server.level.ServerLevel plot1TrollHomeLevel;
        // —— 2.2.8 第九轮：11.060~20.160s 暗影森林前瞻段（测试路径，与正式演出同口径）——
        /** 是否已进入森林前瞻段（11.060s 传送进 shadow_forest，一次性）。 */
        boolean plot1ForestEntered;
        /** 是否已从森林前瞻段传回主世界（20.160s，一次性；幂等）。 */
        boolean plot1ForestLeft;
        /** 玩家当前是否在森林前瞻段（away 期间不按触发点钉位）。 */
        boolean plot1ForestPlayerAway;
        // —— 2.2.8_pre8：跨维度客户端主导传送握手（测试路径，与正式演出同口径）——
        int plot1WarpToken;
        int plot1WarpArmMask;
        int plot1WarpPendingStage;
        long plot1WarpPendingSinceMs;
        // —— 2.2.7 地形渲染修复：plot1 false 完整模式的村庄实景段真实传送（与正式演出同款）——
        /** 玩家当前是否已真实传送到村庄（away 期间不得按触发点钉位）。 */
        boolean plot1PlayerAway;
        /** 本次实景段的村庄地表锚点（脚底 Y）。 */
        @javax.annotation.Nullable
        Vec3 plot1SceneAnchor;
        /** 玩家离开触发点期间保活触发点 3×3 区块（实体 / 相机锚点不因卸载而丢失）。 */
        final List<ChunkPos> plot1BossForced = new ArrayList<>();
        /** 正式演出世界脚本状态（正午 6000 + 暗影之日），仅 false 完整模式写入。 */
        long savedDayTime;
        boolean savedDaylight;
        boolean timeOverridden;
        /**
         * pre22：执行正午/暗影之日脚本的维度快照（世界状态还原的唯一依据）。
         * 旧实现还原时取 {@code player.serverLevel()}——玩家若已被演出传到其他维度，
         * 还原会落到错维度（跨维度错位，暗影之日/时间锁残留的根因之一）。
         */
        net.minecraft.server.level.ServerLevel worldLevel;
        /** 65s 正午节点是否已执行（一次性；与正式演出同口径）。 */
        boolean plot1NoonDone;
        /** 78s 暗影之日节点是否已执行（一次性；与正式演出同口径）。 */
        boolean plot1ShadowDone;
        /** 演示村民实体 id（staging 后赋值；变异后更新为暗影村民 id）。 */
        int villagerEntityId = -1;
        // —— v2.2.7 紫水晶巨蟹实景段（与正式 Handler 完全同口径：真实传送进巢穴实拍）——
        /** 是否启用巨蟹实景段（配置开启 且 世界存在 cataclysm:amethyst_nest）。 */
        boolean plot1AmethystEnabled;
        /** 找到的巢穴结构点（xz + y=0）。 */
        @javax.annotation.Nullable
        Vec3 plot1AmethystAnchor;
        /** 巢穴投递器（强制加载巢穴区块 + 巨蟹手动同步；passthrough）。 */
        @javax.annotation.Nullable
        CinematicRelay crabRelay;
        /** 巨蟹（与玩家）实景锚点：巢穴内地面点（含 Y）。 */
        @javax.annotation.Nullable
        Vec3 crabSpot;
        /** 巨蟹实体 id（布置后赋值）。 */
        int crabEntityId = -1;
        /** 巨蟹是本模组生成的（收尾回收）还是自然生成的（保留）。 */
        boolean crabSpawned;
        /** 巨蟹是否已布置（区块就绪 + 巨蟹就位 + 实体 id 已下发）。 */
        boolean crabStaged;
        /** 玩家当前是否已真实传送进巢穴（away 期间不按触发点钉位）。 */
        boolean crabPlayerAway;
        /** 实景段是否已结束（祝福语句传回；幂等守卫）。 */
        boolean crabSceneLeft;
        /** 变异特写镜头窗的 AI 禁用 + 朝向锁定是否已执行。 */
        boolean plot1VillagerLocked;
        /** 「暗影村民」台词强制变异是否已执行。 */
        boolean plot1Mutated;
        @javax.annotation.Nullable
        ShadowFogBridge.ShadowSession shadowSession;

        /** pre19：存档回原位专用触发锚点（构造即时记录，独立于各 CG 内部 playerSavedPos 赋值时序）。 */
        net.minecraft.world.phys.Vec3 saveOriginPos;
        float saveOriginYaw, saveOriginPitch;
        net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> saveOriginDim;

        TestSession(String cgId, ServerPlayer player, CutsceneCameraRig camera, int cameraId,
                   int suppressSeconds, long expireAtTick) {
            this.cgId = cgId;
            this.player = player;
            this.camera = camera;
            this.cameraId = cameraId;
            this.suppressSeconds = suppressSeconds;
            this.expireAtTick = expireAtTick;
            this.saveOriginPos = player.position();
            this.saveOriginYaw = player.getYRot();
            this.saveOriginPitch = player.getXRot();
            this.saveOriginDim = player.serverLevel().dimension();
        }
    }

    private CutsceneTestManager() {
    }

    /** 维度首入 CG 的测试会话生命周期（按各 CG 时长 + 15s 余量）。 */
    private static double dimLifetime(String cgId) {
        sfmod.etbw2.narrative.cutscene.DimCgSpecs.Spec spec = sfmod.etbw2.narrative.cutscene.DimCgSpecs.specOf(cgId);
        return (spec != null ? spec.end() : 30.0) + 15.0;
    }

    // ==================== 开始 ====================

    /**
     * 为玩家开始一场运镜测试（由 {@code /etbw2 play_cg} 调用，调用方需先确认玩家
     * 不在任何演出中）。
     *
     * @param suppressSeconds 客户端原版音乐压制秒数
     * @return true = 已开始；false = 玩家已有测试会话（拒绝重复）
     */
    public static boolean start(ServerPlayer player, String cgId, int suppressSeconds, boolean quick) {
        if (SESSIONS.containsKey(player.getUUID())) {
            return false;
        }
        double lifetime = Etbw2Narrative.CG_FOREST.equals(cgId) ? LIFETIME_FOREST
                : Etbw2Narrative.CG_DOOMSTAR.equals(cgId) ? LIFETIME_DOOMSTAR
                : Etbw2Narrative.CG_PLOT2.equals(cgId) ? LIFETIME_PLOT2
                : Etbw2Narrative.CG_PLOT3.equals(cgId) ? LIFETIME_PLOT3
                : Etbw2Narrative.CG_PROLOGUE.equals(cgId) ? LIFETIME_PROLOGUE
                : Etbw2Narrative.CG_PLOT4.equals(cgId) ? LIFETIME_PLOT4
                : Etbw2Narrative.CG_HYDE.equals(cgId) ? LIFETIME_HYDE
                : Etbw2Narrative.CG_REDKNIGHT.equals(cgId) ? LIFETIME_REDKNIGHT
                : Etbw2Narrative.CG_PLOT5.equals(cgId) ? LIFETIME_PLOT5
                : Etbw2Narrative.CG_PLOT6.equals(cgId) ? LIFETIME_PLOT_STUB
                : Etbw2Narrative.CG_ENDER_GUARDER_SPAWN.equals(cgId) ? LIFETIME_ENDER_GUARD
                // 2026-12-18：传送门是 2.6s FOV 轻特写（PortalFlashClient.DURATION），原 10s 会话空转过长 → 对齐到 4s（特写+余量）
                : Etbw2Narrative.CG_OPENING_ENDER_PORTAL.equals(cgId) ? 4.0
                : Etbw2Narrative.CG_END.equals(cgId) ? LIFETIME_DIM_END
                : sfmod.etbw2.narrative.cutscene.DimCgSpecs.isDimCg(cgId) ? dimLifetime(cgId)
                : Etbw2Narrative.isStubCg(cgId) ? LIFETIME_PLOT_STUB
                : LIFETIME_PLOT1;
        // plot2 完整模式（quick=false）：预留结构搜索（≤40s）+ 锚点传送的额外时间，避免尚未开播就触发超时回收
        boolean plot2Complete = Etbw2Narrative.CG_PLOT2.equals(cgId) && !quick;
        if (plot2Complete) {
            lifetime += 60.0;
        }
        // 2.2.7 补全：plot1 false 完整模式——要执行正式演出脚本（村庄选址 / 正午 / 暗影之日）
        // + plot4 范式预载（黑屏优先 → 分帧选址 → 异步常驻 → 就绪门控），额外预留 150s。
        boolean plot1Complete = Etbw2Narrative.CG_PLOT1.equals(cgId) && !quick;
        if (plot1Complete) {
            lifetime += 150.0;
        }
        // 2.2.7 补全：plot4 实景完整模式（quick=false）——实景选址/预载（专属加载界面）额外预留；
        // v2.2.7 补全 v2：预载改为常驻+原版异步生成，远程全新区域可能 1~2 分钟才就绪，
        // 30s 太紧（实测远程触发下预布置 3.5 分钟），放宽到 +150s
        boolean plot4SceneComplete = Etbw2Narrative.CG_PLOT4.equals(cgId) && !quick;
        if (plot4SceneComplete) {
            lifetime += 150.0;
        }
        long expireAtTick = player.serverLevel().getGameTime() + (long) (lifetime * 20.0);

        CutsceneCameraRig rig = new CutsceneCameraRig();
        int cameraId = rig.spawn(player.serverLevel(), player);
        if (cameraId < 0) {
            return false; // 盔甲架生成失败：不开始测试（客户端无相机锚点）
        }

        TestSession ts = new TestSession(cgId, player, rig, cameraId, suppressSeconds, expireAtTick);
        // pre21：登记触发点快照（登出中止清空会话后写盘仍需此快照回原位）。
        SaveRestoreBridge.noteOrigin(player,
                new SaveRestoreBridge.SaveOrigin(ts.saveOriginPos, ts.saveOriginYaw,
                        ts.saveOriginPitch, ts.saveOriginDim));
        // 2.2.7 安全点保护（plot4 范式，用户定案）：所有测试剧情的核心场景（玩家出发点
        // 3×3）一律强制加载，避免演出中途被区块系统卸载；restoreSession（正常结束 /
        // 跳过 / 掉线 / 超时统一收口）才释放。远端舞台另有各自的强制加载管理。
        CutsceneChunkGuard.forceAround(player.serverLevel(), player.position(), 1, ts.guardedChunks);
        // v2.2.3：不再使用绝对墙钟兜底——墙钟在玩家暂停时照走，恢复瞬间会把仍在演出的
        // 会话误判为超时回收（拆相机 / 还原舞台 / 传回玩家），破坏「暂停保持、继续续播」。
        // 超时一律以 gametime 为准（单人暂停时 gametime 冻结）；正常播完由客户端
        // CutsceneClientFinishedPacket 主动上报即时回收。
        SESSIONS.put(player.getUUID(), ts);

        // 2.2.7 补全：plot1 只有 false 完整模式才初始化 / 执行正式演出脚本；
        // 快速模式（quick=true，默认）落到下方兜底，纯运镜预览、零初始化。
        if (plot1Complete) {
            try {
                // 【黑屏优先】不等任何选址 / 区块重活，指令下发即显示「剧情加载中」。
                // 选址 / 预载进度只写服务端日志，游戏内一律只显示这一句。
                NarrativePackets.INSTANCE.send(
                        PacketDistributor.PLAYER.with(() -> player),
                        new CutscenePreloadPacket(false, 0, 0));
                ts.playerSavedPos = new Vec3(player.getX(), player.getY(), player.getZ());
                ts.plot1SavedYaw = player.getYRot();   // 2.2.8 司令官环形落点优先正前方
                ts.playerInvulnSaved = player.isInvulnerable();
                player.setInvulnerable(true);
                // 保存世界时间状态（false 完整模式稍后要执行正午 + 暗影之日脚本并还原）
                ts.savedDayTime = player.serverLevel().getDayTime();
                ts.savedDaylight = player.serverLevel().getGameRules()
                        .getBoolean(net.minecraft.world.level.GameRules.RULE_DAYLIGHT);
                ts.worldLevel = player.serverLevel();   // pre22：记录世界状态所在维度，还原唯一依据
                ts.plot1Complete = true;
                ts.plot1Stage = 0;
                ts.started = false;
                ts.preloading = true;
                ts.preloadTicks = 0;
                LOGGER.info("[camera-test] plot1 complete preload stage started (player={}, camera={}) — loading screen sent first",
                        player.getName().getString(), ts.cameraId);
                return true;
            } catch (Throwable t) {
                LOGGER.warn("[camera-test] plot1 complete preload setup failed: {}", t.toString());
                // 兜底：还原标记走快速预览路径，绝不留下半初始化会话
                ts.plot1Complete = false;
                ts.preloading = false;
            }
        }

        // plot2cg 测试：分「快速模式」（quick=true，默认；跳过寻找场景，始终在玩家周围运镜，
        // 不显示加载提示、直接黑边滑入播放运镜）与「完整模式」（quick=false；走现场定位模式，
        // 保持寻找真实结构，分帧定位诅咒金字塔/寒苦监牢，先切入剧情加载界面布置场景，在真实结构旁
        // 搭建舞台并真实传送玩家，期间保持右下角「剧情加载中」提示）。
        if (Etbw2Narrative.CG_PLOT2.equals(cgId)) {
            boolean complete = !quick;
            if (complete) {
                // —— 完整模式：预布置（黑屏 + 剧情加载中）→ 分帧寻找真实结构 → 真实传送舞台 ——
                try {
                    // 保存玩家原位置 + 演出期间免伤
                    ts.playerSavedPos = new Vec3(player.getX(), player.getY(), player.getZ());
                    ts.playerInvulnSaved = player.isInvulnerable();
                    player.setInvulnerable(true);
                    // 进入预布置（黑屏 + 剧情加载中），与正式 plot2 同构
                    NarrativePackets.INSTANCE.send(
                            PacketDistributor.PLAYER.with(() -> player),
                            new Plot2CutscenePreloadPacket());
                    // 启动两路分帧选址（金字塔向前、监牢向侧，兜底方向错开避免重叠）
                    Vec3 origin = ts.playerSavedPos;
                    Vec3 fwd = new Vec3(-Math.sin(player.getYRot()), 0, Math.cos(player.getYRot()));
                    Vec3 side = new Vec3(-fwd.z, 0, fwd.x);
                    ts.plot2PyramidSearch = Plot2Sites.SiteSearch.start(player.serverLevel(),
                            Plot2Sites.CURSED_PYRAMID, origin, fwd, Plot2Sites.desertBiome(player.serverLevel()));
                    ts.plot2PrisonSearch = Plot2Sites.SiteSearch.start(player.serverLevel(),
                            Plot2Sites.FROSTED_PRISON, origin, side, Plot2Sites.snowyBiome(player.serverLevel()));
                    ts.plot2Complete = true;
                    ts.started = false;
                    ts.preloading = true;
                    ts.preloadTicks = 0;
                    ts.plot2TransferredToPyramid = false;
                    ts.plot2TransferredToPrison = false;
                    LOGGER.info("[camera-test] plot2 complete preload stage started (player={}, camera={})",
                            player.getName().getString(), ts.cameraId);
                    return true;
                } catch (Throwable t) {
                    LOGGER.warn("[camera-test] plot2 complete preload failed, falling back to quick: {}", t.toString());
                    // 兜底：走快速模式（下方）
                }
            }
            // —— 快速模式（默认）：以玩家当前位置为舞台锚点搭建整套舞台（跳过结构搜索，本地取景）——
            try {
                Vec3 anchor = player.position();
                Plot2Stage stage = new Plot2Stage(player, player.serverLevel(),
                        player.getYRot(), anchor, anchor);
                stage.build();
                ts.plot2Stage = stage;
                NarrativePackets.INSTANCE.send(
                        PacketDistributor.PLAYER.with(() -> player),
                        new Plot2CutsceneStartPacket(ts.cameraId, suppressSeconds, player.getYRot(),
                                -1, stage.dragonId, stage.huskId, stage.remnantId,
                                stage.orbId, stage.threadId, stage.lightCrystalId, true,
                                anchor.x, anchor.y, anchor.z, anchor.x, anchor.y, anchor.z));
                LOGGER.info("[camera-test] plot2 (quick) stage spawned for {} (camera={})",
                        player.getName().getString(), ts.cameraId);
                return true;
            } catch (Throwable t) {
                LOGGER.warn("[camera-test] plot2 quick stage failed: {}", t.toString());
                return false;
            }
        }

        // 2.2.7 补全：plot4cg 测试完整模式（quick=false）——实测污秽群系实景切镜全流程。
        // 与正式演出同一套 Plot4DefiledStage 状态机（SEARCH→PREPARE→切出→切回），差异仅在于：
        // 无 BOSS（跳过保活）、调试模式（未装 defiledlands / 找不到群系时用调试取景点兜底）、
        // 选址/预载阶段先行走专属加载界面（搜索半径实时推送），就绪后才发正式 TestStart 开播。
        if (plot4SceneComplete) {
            try {
                // 保存玩家原位置 + 演出期间免伤
                ts.playerSavedPos = new Vec3(player.getX(), player.getY(), player.getZ());
                ts.playerInvulnSaved = player.isInvulnerable();
                player.setInvulnerable(true);
                ts.plot4Complete = true;
                // 2.3.4：预布置/专属加载屏已废除——搜索与预生成全部转入演出中后台进行
                //（Plot4DefiledStage 后台状态机：分帧搜索 → 常驻预生成 → CinematicRelay 强推地形），
                // 玩家不传送，客户端按时间轴 24.5s 硬切实景机位。直接开播。
                ts.started = true;
                ts.preloading = false;
                // 2.3.5：现场生成演示先驱者（对照 cataclysm the_harbinger 注册名，软依赖）——
                // FP 幕布获得真实 BOSS 实体坐标与模型；生成失败时客户端用虚拟先驱者坐标兜底，
                // 边框 / 弹窗 / GL 故障等视觉元素全套保留。
                ts.plot4DemoBoss = spawnDemoHarbinger(player);
                ts.plot4Scene = new Plot4DefiledStage(player.serverLevel(), player, ts.plot4DemoBoss,
                        ts.camera, ts.playerSavedPos, true, null);
                ts.plot4Scene.start();
                NarrativePackets.INSTANCE.send(
                        PacketDistributor.PLAYER.with(() -> player),
                        new CutsceneTestStartPacket(cgId, ts.cameraId, suppressSeconds, player.getYRot(),
                                ts.plot4DemoBoss != null ? ts.plot4DemoBoss.getId() : 0));
                LOGGER.info("[camera-test] plot4 scene-complete test started immediately (scene search runs in background)");
                return true;
            } catch (Throwable t) {
                LOGGER.warn("[camera-test] plot4 scene-complete start failed, falling back to quick: {}", t.toString());
                // 兜底：还原标记走普通测试路径（下方）
                ts.plot4Complete = false;
                ts.preloading = false;
                ts.plot4Scene = null;
            }
        }

        // 悼亡者时间扭曲出场（v3 #16）：测试模式专用完整流程（保持 ~，正式链仅预留）。
        // 以演示毁灭者初始态作为演示实体，按同逻辑走：时间扭曲→暗紫光束→爆炸替换悼亡者→名幕→kill。
        if (Etbw2Narrative.CG_MOURNERS_SPAWN.equals(cgId)) {
            try {
                ts.playerSavedPos = new Vec3(player.getX(), player.getY(), player.getZ());
                ts.playerInvulnSaved = player.isInvulnerable();
                player.setInvulnerable(true);
                ts.mournersStage = new MournersTestStage(player, ts.playerSavedPos, player.getYRot());
                ts.mournersStage.start();
                ts.started = true;
                ts.preloading = false;
                NarrativePackets.INSTANCE.send(
                        PacketDistributor.PLAYER.with(() -> player),
                        new CutsceneTestStartPacket(cgId, ts.cameraId, suppressSeconds,
                                player.getYRot(), ts.mournersStage.currentBossEntityId()));
                LOGGER.info("[camera-test] mourners_boss_spawn test started (demo destroyer, camera={})", ts.cameraId);
                return true;
            } catch (Throwable t) {
                LOGGER.warn("[camera-test] mourners stage start failed, falling back to plain test: {}", t.toString());
                if (ts.mournersStage != null) {
                    ts.mournersStage.restore();
                    ts.mournersStage = null;
                }
                player.setInvulnerable(ts.playerInvulnSaved);
            }
        }

        // 其他 CG / 兜底：直接开始（原逻辑）
        NarrativePackets.INSTANCE.send(
                PacketDistributor.PLAYER.with(() -> player),
                new CutsceneTestStartPacket(cgId, ts.cameraId, suppressSeconds, player.getYRot()));
        if (Etbw2Narrative.CG_PLOT1.equals(cgId) && ts.village != null) {
            // 2.2.7 第 26 轮：附带服务端校验过的近景/中景绝对机位（室外、视线无遮挡）。
            NarrativePackets.INSTANCE.send(
                    PacketDistributor.PLAYER.with(() -> player),
                    VillageStage.villagerPacket(ts.village, ts.village.demoVillagerId,
                            ts.village.spawnPos.x, ts.village.spawnPos.y, ts.village.spawnPos.z,
                            "minecraft:villager",
                            ts.village.villageCenter.x, ts.village.villageCenter.z));
        }

        LOGGER.info("[camera-test] started for {} (cg={}, camera={}, lifetime={}s)",
                player.getName().getString(), cgId, ts.cameraId, (int) lifetime);
        return true;
    }

    // ==================== 查询 / 结束 ====================

    public static boolean isActive(ServerPlayer player) {
        purgeExpired();
        return SESSIONS.containsKey(player.getUUID());
    }

    /** 是否有任意玩家的运镜测试会话（命令守卫用）。 */
    public static boolean isActiveAny() {
        purgeExpired();
        return !SESSIONS.isEmpty();
    }

    /** pre19：剧情中保存回原位——返回该玩家测试会话的触发点原始位姿；非测试态返回 null。 */
    @javax.annotation.Nullable
    public static SaveRestoreBridge.SaveOrigin getSaveOrigin(ServerPlayer player) {
        if (player == null) {
            return null;
        }
        TestSession ts = SESSIONS.get(player.getUUID());
        if (ts == null || ts.saveOriginPos == null || ts.saveOriginDim == null) {
            return null;
        }
        return new SaveRestoreBridge.SaveOrigin(ts.saveOriginPos,
                ts.saveOriginYaw, ts.saveOriginPitch, ts.saveOriginDim);
    }

    /**
     * v1.8.2：客户端一场 CG 自然播放完毕后主动上报，服务端立即回收该玩家的测试会话。
     * 携带 cgId 仅用于比对，避免上一场迟到包误杀下一场新开的测试（若会话 cgId 不匹配则忽略）。
     * 玩家当前没有测试会话时为空操作（正式演出由各自 Handler 收尾，不受影响）。
     */
    public static void onClientFinished(ServerPlayer player, String cgId) {
        UUID uuid = player.getUUID();
        TestSession session = SESSIONS.get(uuid);
        if (session == null) {
            return;
        }
        if (cgId != null && !cgId.isEmpty() && !cgId.equalsIgnoreCase(session.cgId)) {
            LOGGER.info("[camera-test] ignore stale finished packet (cg={}, current={})", cgId, session.cgId);
            return;
        }
        endSilently(uuid);
        LOGGER.info("[camera-test] session released on client finish (cg={})", session.cgId);
    }

    /**
     * v2.2.3 惰性清理：所有守卫入口（{@link #isActive} / {@link #isActiveAny}）会先调用一次，
     * 回收 gametime 已超时或已掉线 / 死亡的会话。
     *
     * <p>刻意<b>不再使用绝对墙钟</b>：玩家打开暂停菜单期间，客户端 {@code CutsceneClock}
     * 已把运镜 / 字幕冻结，此刻若服务端仍按墙钟到期回收，恢复游戏的第一帧就会拆掉相机
     * 盔甲架与舞台并传回玩家，演出被拦腰截断——与「暂停期间保持运镜状态」直接冲突。
     * {@code getGameTime()} 在单人暂停时不推进，因此超时判定天然随暂停一起冻结、
     * 恢复后继续，语义与客户端完全一致。正常播完由 {@link #onClientFinished} 即时回收，
     * 客户端崩溃 / 丢包等收不到上报的情况，则在恢复游戏后由 gametime 超时兜底。</p>
     */
    private static void purgeExpired() {
        if (SESSIONS.isEmpty()) {
            return;
        }
        long now = -1L;
        for (Map.Entry<UUID, TestSession> entry : SESSIONS.entrySet()) {
            TestSession session = entry.getValue();
            ServerPlayer player = session.player;
            boolean lost = player.hasDisconnected() || !player.isAlive() || player.serverLevel() == null;
            if (now < 0L && player.serverLevel() != null) {
                now = player.serverLevel().getGameTime();
            }
            if (lost || (now >= 0L && now >= session.expireAtTick)) {
                LOGGER.info("[camera-test] recycling camera for {} (expired, gametime={}, lost={})",
                        player.getName().getString(), now, lost);
                endSilently(entry.getKey());
            }
        }
    }

    /**
     * 玩家长按空格结束测试（客户端已本地收尾，这里仅回收服务端相机）。
     *
     * @return true = 该玩家确实有测试会话并已结束
     */
    /**
     * 2.3.0：客户端权威演出时钟上报（C→S）。仅采纳本玩家自己的进行中会话，单调取最大值。
     * 一旦收到，plot1 节点时间轴 wt 即改用该时钟（暂停/切后台冻结）。
     *
     * @return 是否已采纳
     */
    public static boolean handleClockSync(ServerPlayer sender, double elapsedSeconds) {
        if (elapsedSeconds < 0.0 || !Double.isFinite(elapsedSeconds)) {
            return false;
        }
        TestSession session = SESSIONS.get(sender.getUUID());
        if (session == null || !session.started) {
            return false;
        }
        if (elapsedSeconds > session.clientClockSec) {
            session.clientClockSec = elapsedSeconds;
        }
        return true;
    }

    public static boolean handleSkip(ServerPlayer player) {
        TestSession session = SESSIONS.remove(player.getUUID());
        if (session == null) {
            return false;
        }
        restoreSession(session);
        LOGGER.info("[camera-test] ended by player {} (cg={})",
                player.getName().getString(), session.cgId);
        return true;
    }

    /** 结束指定玩家的测试会话（回收相机，不通知客户端）。 */
    private static void endSilently(UUID playerId) {
        TestSession session = SESSIONS.remove(playerId);
        if (session != null) {
            restoreSession(session);
        }
    }

    /** 回收测试会话：还原村庄、相机、玩家位置与免伤状态。 */
    /**
     * 2.3.5：plot4 测试完整模式的演示先驱者——对照灾变模组 {@code cataclysm:the_harbinger}
     * 注册名按类型现场生成（软依赖，未装/失败均返回 null）。NoAI + 无敌 + 静音，
     * 仅供 FP 幕布取真实实体坐标与模型展示，不参与任何 AI / 战斗逻辑。
     */
    private static Mob spawnDemoHarbinger(ServerPlayer player) {
        try {
            if (!net.minecraftforge.fml.ModList.get().isLoaded("cataclysm")) {
                return null;
            }
            net.minecraft.world.entity.EntityType<?> type = net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES
                    .getValue(new net.minecraft.resources.ResourceLocation("cataclysm", "the_harbinger"));
            if (type == null) {
                return null;
            }
            net.minecraft.world.entity.Entity raw = type.create(player.serverLevel());
            if (!(raw instanceof Mob boss)) {
                return null;
            }
            Vec3 look = player.getLookAngle();
            Vec3 horiz = new Vec3(look.x, 0, look.z);
            if (horiz.lengthSqr() < 1.0e-4) {
                horiz = new Vec3(1, 0, 0);
            }
            horiz = horiz.normalize();
            Vec3 pos = player.position().add(horiz.scale(4.5));
            boss.moveTo(pos.x, pos.y, pos.z, player.getYRot(), 0.0F);
            boss.setNoAi(true);
            boss.setInvulnerable(true);
            boss.setHealth(boss.getMaxHealth());
            boss.setSilent(true);
            player.serverLevel().addFreshEntity(boss);
            LOGGER.info("[camera-test] plot4 demo harbinger spawned (id={}, pos=({}, {}, {}))",
                    boss.getId(), pos.x, pos.y, pos.z);
            return boss;
        } catch (Throwable t) {
            LOGGER.warn("[camera-test] plot4 demo harbinger spawn failed: {}", t.toString());
            return null;
        }
    }

    private static void restoreSession(TestSession session) {
        // 2.3.3：演出被跳过/中断/超时时，若森林影子世界仍在投递，必须显式关闭，
        // 否则客户端渲染目标滞留 shadow ClientLevel（天空/地形错乱）。finish 幂等。
        try {
            if (ShadowWorldServer.isRunning()) {
                ShadowWorldServer.finish("session restore");
            }
        } catch (Throwable ignored) {
        }
        // 2.2.7 补全：plot1 false 完整模式执行过正式演出世界脚本（正午 + 暗影之日），
        // 回收时必须一并还原，否则世界时间被永久改动 / 暗影之日 BGM 与雾残留。
        // 测试模式还原到 savedDayTime 本身（不留痕、不推进世界时间；演出期间 daylight
        // 已关闭，getDayTime 本就不增长）；正式演出 Handler 则按 savedDayTime + tick
        // 自然顺延，两者语义各自自洽。
        if (session.timeOverridden) {
            try {
                // pre22：用会话记录的维度还原（旧实现取 player.serverLevel()，跨维度时还原落错维度）
                net.minecraft.server.level.ServerLevel lv = session.worldLevel != null
                        ? session.worldLevel : session.player.serverLevel();
                if (lv == null) {
                    LOGGER.warn("[camera-test] world level unavailable — time restore skipped");
                } else {
                    lv.setDayTime(session.savedDayTime);
                    lv.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT)
                            .set(session.savedDaylight, lv.getServer());
                    // 2.2.7：显式时间包让客户端天空立即回到真实时间（tickDayTime=true 恢复推进）
                    try {
                        session.player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetTimePacket(
                                lv.getGameTime(), lv.getDayTime(), true));
                    } catch (Throwable ignored) {
                    }
                    LOGGER.info("[camera-test] plot1 noon + shadow sun restored (dim={})", lv.dimension().location());
                }
                if (lv != null) {
                    ShadowFogBridge.deactivate(lv, session.shadowSession);
                }
                session.timeOverridden = false;
            } catch (Throwable ignored) {
            }
        }
        // 2.2.7 补全：plot4 实景完整模式在<b>预布置期</b>被回收（掉线/死亡/超时/lost）——
        // 客户端还停在实景专属加载黑屏上，必须发中止包让它退出，否则黑屏卡死、
        // 操作却已恢复（实测：远程预载拖慢服务端 → keepalive 超时判 lost → 黑屏永挂）。
        if (session.plot4Complete && session.preloading && !session.started) {
            try {
                NarrativePackets.INSTANCE.send(PacketDistributor.PLAYER.with(() -> session.player),
                        new Plot4ScenePreloadPacket(false, Plot4DefiledStage.STATUS_ABORT, 0));
            } catch (Throwable ignored) {
            }
        }
        // 2.2.7 补全：plot4 实景完整模式——玩家若仍在实景段立即传回 + 归还常驻区块
        if (session.plot4Scene != null) {
            try {
                session.plot4Scene.abortOnFinish();
            } catch (Throwable ignored) {
            }
        }
        // 2.3.5：演示先驱者统一回收（结束 / 跳过 / 掉线 / 超时全走本方法）
        if (session.plot4DemoBoss != null) {
            try {
                session.plot4DemoBoss.discard();
            } catch (Throwable ignored) {
            }
            session.plot4DemoBoss = null;
        }
        // 悼亡者演示状态机统一收口（结束 / 跳过 / 掉线 / 超时）：还原时间 / 暗影之日 + 丢弃演示实体
        if (session.mournersStage != null) {
            try {
                session.mournersStage.restore();
            } catch (Throwable ignored) {
            }
            session.mournersStage = null;
        }
        // 2.2.7：plot1 false 完整模式若在村庄实景段被回收（跳过 / 掉线 / 超时），
        // 必须显式通知客户端退出实景态，否则「隐藏玩家 + 压制削视距雾」会残留到演出之外。
        // 玩家位置由下方 VillageStage.teleport 统一传回触发点，这里只发状态包 + 归还保活区块。
        boolean plot1WasAway = session.plot1PlayerAway;
        if (session.plot1PlayerAway) {
            try {
                Vec3 back = session.playerSavedPos;
                if (back != null) {
                    NarrativePackets.INSTANCE.send(PacketDistributor.PLAYER.with(() -> session.player),
                            new Plot1SceneTeleportPacket(false, back.x, back.y, back.z));
                }
            } catch (Throwable ignored) {
            }
            session.plot1PlayerAway = false;
            releasePlot1OriginChunks(session);
        }
        if (session.villageRelay != null) {
            try {
                session.villageRelay.restore();
            } catch (Throwable ignored) {
            }
        }
        // 2.2.8 司令官引导段兜底还原（跳过 / 掉线 / 超时时可能未走到 CLEAR 节点：
        // 丢弃实体 + 逐格恢复临时平台；落点保活区块加入 guardedChunks，由本方法末尾统一释放）。
        if (session.plot1Commander != null && !session.plot1CommanderCleared) {
            WitherCommanderStage.restore(session.plot1Commander);
            session.plot1CommanderCleared = true;
        }
        // 2.2.8 第九轮：森林前瞻段兜底还原（跳过 / 掉线 / 超时）：玩家若在 shadow_forest
        // 必须先传回触发维度并恢复可见（幂等；早于下方其他还原，避免收尾包顺序错乱）。
        if (session.plot1ForestPlayerAway) {
            leaveForestSegmentTest(session, session.player);
        }
        // 2.2.8 巨魔跨维度段兜底还原（跳过 / 掉线 / 超时）：玩家若在 shadow_forest 必须先
        // 传回触发维度（否则滞留异界），再回收演示 BOSS + 星引子；幂等。
        if (session.plot1TrollEntered && !session.plot1TrollLeft) {
            try {
                leaveTrollArenaTest(session, session.player);
            } catch (Throwable ignored) {
                ShadowArenaStage.restore(session.plot1Arena);
                session.plot1TrollLeft = true;
            }
        } else if (session.plot1Arena != null) {
            ShadowArenaStage.restore(session.plot1Arena);
        }
        // 2.2.7：巨蟹实景段被中途回收（跳过 / 掉线 / 超时）——先通知客户端退出地下
        // 实景态（玩家位置由下方统一传回触发点）；演出巨蟹回收、巢穴保活区块释放。
        if (session.crabPlayerAway) {
            try {
                Vec3 back = session.playerSavedPos;
                if (back != null) {
                    NarrativePackets.INSTANCE.send(PacketDistributor.PLAYER.with(() -> session.player),
                            new Plot1SceneTeleportPacket(false, back.x, back.y, back.z));
                }
            } catch (Throwable ignored) {
            }
            session.crabPlayerAway = false;
        }
        if (session.crabSpawned && session.crabEntityId >= 0) {
            try {
                net.minecraft.world.entity.Entity e =
                        session.player.serverLevel().getEntity(session.crabEntityId);
                if (e != null && !e.isRemoved()) {
                    e.discard();
                }
            } catch (Throwable ignored) {
            }
        }
        if (session.crabRelay != null) {
            try {
                session.crabRelay.restore();
            } catch (Throwable ignored) {
            }
        }
        if (session.plot2Stage != null) {
            session.plot2Stage.restore();
        }
        // 2.2.7：plot2 手动同步投递器统一收口
        for (CinematicRelay relay : session.plot2Relays) {
            try {
                relay.restore();
            } catch (Throwable ignored) {
            }
        }
        session.plot2Relays.clear();
        if (session.village != null) {
            VillageStage.restore(session.village);
        }
        if (session.playerSavedPos != null && session.player.isAlive()) {
            // 2.2.7 水体触发（与正式路径同口径）：水下触发的结束立刻传回液面顶端，
            // 不留在海底；其他触发（含水上空中）传回触发点。
            Vec3 back = session.playerSavedPos;
            if (CutscenePlayerPin.isUnderwater(session.player.serverLevel(), back)) {
                back = CutscenePlayerPin.liquidSurface(session.player.serverLevel(), back);
            }
            VillageStage.teleport(session.player, session.player.serverLevel(),
                    back, session.player.getYRot(), session.player.getXRot());
            // 2.2.7：实景段被中途回收时同样补发触发点周边地形，缩短客户端重建空窗。
            if (plot1WasAway) {
                CinematicRelay.pushTerrainAround(session.player, new ChunkPos(
                        new net.minecraft.core.BlockPos((int) Math.floor(session.playerSavedPos.x),
                                (int) Math.floor(session.playerSavedPos.y),
                                (int) Math.floor(session.playerSavedPos.z))), 3);
            }
        }
        session.player.setInvulnerable(session.playerInvulnSaved);
        // 2.2.7 安全点保护：统一释放（restoreSession 是结束 / 跳过 / 掉线 / 超时的唯一收口）
        try {
            CutsceneChunkGuard.release(session.player.serverLevel(), session.guardedChunks);
        } catch (Throwable ignored) {
        }
        session.camera.discard();
        // pre8：跳过/中止发生在去程黑幕中时补发 LAND(SKIP)，客户端据此渐亮撤幕，避免黑屏卡死。
        if (session.plot1WarpArmMask != 0 && session.player.connection != null) {
            Vec3 back = session.playerSavedPos != null ? session.playerSavedPos : Vec3.ZERO;
            sendWarpPacketTest(session, session.player, Plot1WarpPacket.ACTION_LAND, Plot1WarpPacket.STAGE_SKIP, back);
            LOGGER.info("[plot1cg][test] warp LAND(SKIP) sent on restore — curtain may release");
        }
    }

    /**
     * plot2 完整模式：把玩家真实传送到舞台锚点（地形/实体/相机随原版正常流送）。
     * 6 参 {@code teleportTo} 向客户端下发位置同步包，玩家身边的舞台地形随之加载；
     * 相机锚点盔甲架一并跟随传送（始终留在玩家跟踪范围内，保证 {@code setCameraEntity} 不失效）。
     */
    private static void transferPlayer(TestSession session, Vec3 anchor, boolean registerStageEntities) {
        try {
            ServerPlayer p = session.player;
            p.setDeltaMovement(Vec3.ZERO);
            p.fallDistance = 0.0F;
            double x = anchor.x, y = anchor.y + 1.0, z = anchor.z;
            p.teleportTo(p.serverLevel(), x, y, z, p.getYRot(), 0.0F);
            session.camera.teleportTo(p.serverLevel(), x, y, z);
        } catch (Throwable ignored) {
        }
        // 2.2.7 实测修复（与正式路径同口径）：plot2 舞台实体（巨龙 / 尸壳 / 遗魂等）
        // 预布置期生成、玩家后才传送到位，原版跟踪不可靠——注册进投递器手动同步。
        // 仅 plot2 传送调用（plot1 村庄 ENTER 共用本方法，不注册）。
        if (registerStageEntities) {
            try {
                CinematicRelay relay = new CinematicRelay(session.player, session.player.serverLevel(),
                        new net.minecraft.core.BlockPos(
                                (int) Math.floor(anchor.x), (int) Math.floor(anchor.y), (int) Math.floor(anchor.z)),
                        2);
                relay.begin();
                relay.beginPassthrough();
                if (session.plot2Stage != null) {
                    session.plot2Stage.forEachStageEntity(relay::track);
                }
                session.plot2Relays.add(relay);
                LOGGER.info("[camera-test] plot2 stage entities registered for manual sync at {}", anchor);
            } catch (Throwable t) {
                LOGGER.warn("[camera-test] plot2 stage entity sync registration failed: {}", t.toString());
            }
        }
    }

    // ==================== v2.2.7 巨蟹实景段（测试路径，复用正式演出辅助方法） ====================

    /** 实景段布置：巢穴投递器强制加载 → 洞内地面锚点 → 确保巨蟹在场 → 下发实体 id。 */
    private static void stageCrabSceneTest(TestSession session, ServerPlayer player) {
        net.minecraft.server.level.ServerLevel lv = player.serverLevel();
        if (session.plot1AmethystAnchor == null) {
            return;
        }
        if (session.crabRelay == null) {
            net.minecraft.core.BlockPos nest = new net.minecraft.core.BlockPos(
                    (int) Math.floor(session.plot1AmethystAnchor.x), 0,
                    (int) Math.floor(session.plot1AmethystAnchor.z));
            session.crabRelay = new CinematicRelay(player, lv, nest, 2);
            session.crabRelay.begin();
            session.crabRelay.beginPassthrough();
            LOGGER.info("[camera-test] plot1 crab scene staged — nest chunks force-loading at {}", nest);
            return;   // 区块生成是异步的：下一 tick 再检查
        }
        if (!session.crabRelay.chunksLoaded()) {
            return;
        }
        Vec3 spot = QueenBeeCutsceneHandler.findNestFloor(lv, session.plot1AmethystAnchor);
        if (spot == null) {
            LOGGER.warn("[camera-test] plot1 crab nest floor not found — crab segment skipped");
            session.crabSceneLeft = true;
            return;
        }
        session.crabSpot = spot;
        net.minecraft.world.entity.Entity crab = QueenBeeCutsceneHandler.findExistingCrab(lv, spot);
        if (crab == null) {
            crab = QueenBeeCutsceneHandler.spawnCrab(lv, spot);
            session.crabSpawned = crab != null;
        }
        if (crab == null) {
            LOGGER.warn("[camera-test] plot1 cataclysm:amethyst_crab unavailable — crab segment skipped");
            session.crabSceneLeft = true;
            return;
        }
        session.crabEntityId = crab.getId();
        session.crabRelay.track(crab);
        session.crabStaged = true;
        NarrativePackets.INSTANCE.send(
                PacketDistributor.PLAYER.with(() -> player),
                new sfmod.etbw2.narrative.network.AmethystCrabPacket(
                        session.crabEntityId, spot.x, spot.y, spot.z));
        LOGGER.info("[camera-test] plot1 crab ready (id={}, spawned={}) at {} — live scene armed",
                session.crabEntityId, session.crabSpawned, spot);
    }

    /** 进入实景段：通知客户端进入地下实景态（隐藏玩家 + 旁路贴地钳制）后真实传送进巢穴。 */
    private static void enterCrabSceneTest(TestSession session, ServerPlayer player) {
        if (session.crabSpot == null) {
            return;
        }
        NarrativePackets.INSTANCE.send(
                PacketDistributor.PLAYER.with(() -> player),
                new Plot1SceneTeleportPacket(true, session.crabSpot.x, session.crabSpot.y,
                        session.crabSpot.z, true));
        player.setDeltaMovement(Vec3.ZERO);
        player.fallDistance = 0.0F;
        player.teleportTo(player.serverLevel(), session.crabSpot.x, session.crabSpot.y,
                session.crabSpot.z, player.getYRot(), 0.0F);
        session.camera.teleportTo(player.serverLevel(), session.crabSpot.x,
                session.crabSpot.y, session.crabSpot.z);
        session.crabPlayerAway = true;
        LOGGER.info("[camera-test] plot1 crab scene ENTER — player teleported underground to {}",
                session.crabSpot);
    }

    /** 退出实景段（祝福语句起点）：传回触发点 + 回收演出巨蟹（自然巨蟹保留）。幂等。 */
    private static void leaveCrabSceneTest(TestSession session, ServerPlayer player) {
        if (session.crabSceneLeft) {
            return;
        }
        session.crabSceneLeft = true;
        if (session.crabPlayerAway) {
            Vec3 back = session.playerSavedPos;
            if (back != null) {
                NarrativePackets.INSTANCE.send(
                        PacketDistributor.PLAYER.with(() -> player),
                        new Plot1SceneTeleportPacket(false, back.x, back.y, back.z));
                player.setDeltaMovement(Vec3.ZERO);
                player.fallDistance = 0.0F;
                player.teleportTo(player.serverLevel(), back.x, back.y, back.z,
                        player.getYRot(), player.getXRot());
                session.camera.teleportTo(player.serverLevel(), back.x, back.y, back.z);
                CinematicRelay.pushTerrainAround(player, new ChunkPos(
                        new net.minecraft.core.BlockPos((int) Math.floor(back.x),
                                (int) Math.floor(back.y), (int) Math.floor(back.z))), 3);
            }
            session.crabPlayerAway = false;
            LOGGER.info("[camera-test] plot1 crab scene LEAVE — player returned to {}",
                    session.playerSavedPos);
        }
        if (session.crabSpawned && session.crabEntityId >= 0) {
            net.minecraft.world.entity.Entity e = player.serverLevel().getEntity(session.crabEntityId);
            if (e != null && !e.isRemoved()) {
                e.discard();
            }
            LOGGER.info("[camera-test] plot1 spawned crab discarded (id={})", session.crabEntityId);
        }
        session.crabEntityId = -1;
    }

    // ===== 2.2.8_pre8：跨维度客户端主导传送握手（测试路径，与正式演出同口径）=====

    /** 客户端黑幕盖满后请求传送（C2S 路由入口）。返回 true 表示已处理。 */
    public static boolean onWarpRequest(ServerPlayer sender, int token, int stage) {
        TestSession session = SESSIONS.get(sender.getUUID());
        if (session == null || !session.started || session.plot1WarpToken != token) {
            return false;
        }
        if (session.plot1WarpPendingStage != stage) {
            LOGGER.warn("[plot1cg][test] warp REQUEST ignored: stage not pending (got={}, pending={})", stage, session.plot1WarpPendingStage);
            return true;
        }
        LOGGER.info("[plot1cg][test] warp REQUEST accepted stage={} token={}", stage, token);
        executeWarpStageTest(session, sender, stage, false);
        return true;
    }

    /**
     * 2.3.1：预布置期分帧预生成暗影维度落点周边区块（与正式 Handler 同口径）。
     * 每 tick 最多 {@code perTick} 块，避免单 tick 世界生成卡顿。
     *
     * @return true = 全部生成完成
     */
    private static boolean pregenShadowChunksTest(net.minecraft.server.level.ServerLevel level, Vec3 center,
                                                  int radius, int perTick, TestSession session) {
        int ccx = ((int) Math.floor(center.x)) >> 4;
        int ccz = ((int) Math.floor(center.z)) >> 4;
        int span = 2 * radius + 1;
        int total = span * span;
        for (int i = 0; i < perTick && session.plot1ShadowPregenCursor < total; i++, session.plot1ShadowPregenCursor++) {
            int idx = session.plot1ShadowPregenCursor;
            int dx = idx % span - radius;
            int dz = idx / span - radius;
            try {
                level.getChunk(ccx + dx, ccz + dz, ChunkStatus.FULL, true);
            } catch (Throwable t) {
                LOGGER.warn("[camera-test] shadow pregen chunk failed ({},{}): {}",
                        ccx + dx, ccz + dz, String.valueOf(t));
            }
        }
        if (session.plot1ShadowPregenCursor >= total) {
            LOGGER.info("[camera-test] shadow dimension pregen done ({} chunks around {})", total, center);
            return true;
        }
        return false;
    }

    private static void armWarpTest(TestSession session, ServerPlayer player, int stage, Vec3 landing) {
        int bit = 1 << stage;
        if ((session.plot1WarpArmMask & bit) != 0) {
            return;
        }
        session.plot1WarpArmMask |= bit;
        session.plot1WarpPendingStage = stage;
        session.plot1WarpPendingSinceMs = System.currentTimeMillis();
        sendWarpPacketTest(session, player, Plot1WarpPacket.ACTION_ENGAGE, stage,
                landing != null ? landing : Vec3.ZERO);
        LOGGER.info("[plot1cg][test] warp ARMED stage={} token={}", stage, session.plot1WarpToken);
    }

    private static void executeWarpStageTest(TestSession session, ServerPlayer player, int stage, boolean forced) {
        switch (stage) {
            case Plot1WarpPacket.STAGE_FOREST_ENTER:
                if (session.plot1ForestEntered) { session.plot1WarpPendingStage = 0; return; }
                session.plot1ForestEntered = true;
                enterForestSegmentTest(session, player);
                break;
            case Plot1WarpPacket.STAGE_TROLL_ENTER:
                if (session.plot1TrollEntered) { session.plot1WarpPendingStage = 0; return; }
                session.plot1TrollEntered = true;
                enterTrollArenaTest(session, player);
                break;
            default:
                session.plot1WarpPendingStage = 0;
                return;
        }
        session.plot1WarpPendingStage = 0;
        if (forced) {
            LOGGER.warn("[plot1cg][test] warp execute FORCED stage={} (no client request)", stage);
        }
    }

    private static void sendWarpPacketTest(TestSession session, ServerPlayer player, byte action, int stage, Vec3 pos) {
        sendWarpPacketTest(session, player, action, stage, pos, -1);
    }

    /** pre12：LAND 时携带新维度相机锚点 id（跨维度重建后同步客户端）。 */
    private static void sendWarpPacketTest(TestSession session, ServerPlayer player, byte action, int stage, Vec3 pos, int cameraId) {
        sendWarpPacketTest(session, player, action, stage, pos, cameraId, null);
    }

    /** 2.3.1：LAND 携带目标维度 id——客户端揭幕前校验 respawn 已切到该维度（零渲染干预）。 */
    private static void sendWarpPacketTest(TestSession session, ServerPlayer player, byte action, int stage,
                                           Vec3 pos, int cameraId, String dimensionId) {
        if (player == null || player.connection == null) {
            return;
        }
        NarrativePackets.INSTANCE.send(PacketDistributor.PLAYER.with(() -> player),
                new Plot1WarpPacket(action, session.plot1WarpToken, stage, pos.x, pos.y, pos.z, cameraId, dimensionId));
    }

    /** 2.2.8 第九轮 测试路径：11.060s 跨维度传送进 shadow_forest 临时竞技场（玩家隐身，非玩家出境段）。 */
    /**
     * 2.3.3：森林前瞻段测试路径改为影子世界渲染（对齐正式 Handler 的 startShadowForest）。
     * 玩家本体全程留主世界、绝不真实跨维度传送（杜绝存档坐标被写进 shadow 场景 → 免作弊漏洞）；
     * 客户端另建真正的 shadow ClientLevel（带维度专属黑天），服务端投递区块注入其 chunk cache，
     * 2.3.3 起 setLevel 统一在 ClientTick 帧边界执行，规避 Embeddium GL arena 崩溃。
     * 机位由 ShadowWorldManager.cameraPose（camMode=1 剧情俯瞰）接管。
     */
    /**
     * 2.6.0：提前布置影子世界会话（测试路径，竞技场定位后 wt≥1.0s 一次性调用）。
     * 立即下发 Begin 包（客户端预注入影子世界，画面零影响）并开始区块流送；
     * 森林段揭幕由 {@link #enterForestSegmentTest} 发 ENGAGE。零覆盖：预注入期
     * 不加任何屏幕效果。
     */
    private static void armShadowForestSessionTest(TestSession session, ServerPlayer player) {
        ShadowArenaStage.Snapshot arena = session.plot1Arena;
        if (arena == null || arena.level == null || arena.landPos == null) {
            return;
        }
        try {
            net.minecraft.server.level.ServerLevel shadow = arena.level;
            // 影子俯瞰 center 必须与预生成中心（arena.landPos，见 pregenShadowChunksTest）一致，
            // 否则投递的区块落在预生成范围外 → 画面地形空。半径同为 6。
            double cx = arena.landPos.x;
            double cz = arena.landPos.z;
            int groundY = shadow.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE,
                    (int) Math.floor(cx), (int) Math.floor(cz));
            net.minecraft.resources.ResourceLocation dimRl = shadow.dimension().location();
            int durSec = (int) Math.ceil(CutsceneTimeline.FOREST_DIM_LEAVE - CutsceneTimeline.FOREST_DIM_ENTER) + 2;
            // manualEnd=true：由回程节点显式 finish；camMode=1 剧情俯瞰；yaw=触发朝向。
            ShadowWorldServer.start(player, dimRl, cx + 0.5, groundY, cz + 0.5,
                    durSec, 6, true, 1, player.getYRot());
            LOGGER.info("[camera-test][shadoww] plot1 forest session ARMED (pre-inject) dim={} "
                    + "center=({}, {}, {}) groundY={}", dimRl, cx, groundY, cz, groundY);
        } catch (Throwable t) {
            LOGGER.warn("[camera-test][shadoww] plot1 forest session ARM failed: {}", t.toString());
        }
    }

    private static void enterForestSegmentTest(TestSession session, ServerPlayer player) {
        ShadowArenaStage.Snapshot arena = session.plot1Arena;
        if (arena == null || arena.level == null || arena.landPos == null) {
            return;
        }
        net.minecraft.server.level.ServerLevel shadow = arena.level;
        Vec3 stand = arena.landPos;
        try {
            // 抑制 forestcg 首次进入触发（虽然本次玩家不传送，仍幂等抑制以防其他路径误触）。
            ForestCutsceneHandler.suppressNextEntry(player.getUUID());
            // 竞技场锚点下发：客户端 forestArenaCenter 供分镜/让位判定使用（相机实际由影子世界接管）。
            NarrativePackets.INSTANCE.send(PacketDistributor.PLAYER.with(() -> player),
                    new ForestArenaPacket(arena.centerPos != null ? arena.centerPos.x : stand.x,
                            arena.centerPos != null ? arena.centerPos.y : stand.y,
                            arena.centerPos != null ? arena.centerPos.z : stand.z,
                            arena.groundY));
            // 2.6.0：揭幕——会话已在 wt≥1.0s 提前布置并完成区块注入（预注入），
            // 此刻只发 ENGAGE，客户端渲染直接瞬切成品世界；会话若因异常已结束则现启现揭。
            if (!ShadowWorldServer.isRunning()) {
                armShadowForestSessionTest(session, player);
            }
            ShadowWorldServer.engage("plot1 forest enter (test)");
            session.plot1ForestPlayerAway = true;
            LOGGER.info("[camera-test][shadoww] plot1 forest segment ENTER (ENGAGE, instant cut) — "
                    + "player STAYS in overworld");
        } catch (Throwable t) {
            LOGGER.warn("[camera-test][shadoww] plot1 forest segment ENTER failed: {}", t.toString());
            try { ShadowWorldServer.abort("forest enter failed"); } catch (Throwable ignored) {}
            session.plot1ForestPlayerAway = false;
        }
    }

    /**
     * 2.3.3：森林段回程——玩家本体从未离开主世界，无需传送；只需关闭影子世界渲染
     * （ShadowWorldServer.finish 发 End 包 → 客户端在 ClientTick 帧边界把渲染目标切回真实世界）。
     */
    private static void leaveForestSegmentTest(TestSession session, ServerPlayer player) {
        if (!session.plot1ForestPlayerAway) {
            return;
        }
        session.plot1ForestPlayerAway = false;
        try {
            ShadowWorldServer.finish("plot1 forest leave (test)");
            LOGGER.info("[camera-test][shadoww] plot1 forest segment LEAVE — shadow session finished, "
                    + "player never left overworld");
        } catch (Throwable t) {
            LOGGER.warn("[camera-test][shadoww] plot1 forest segment LEAVE failed: {}", t.toString());
        }
    }

    /** 2.2.8 测试路径：真实跨维度传送进 shadow_forest 竞技场 + 召唤演示 BOSS + 下发取景包。 */
    private static void enterTrollArenaTest(TestSession session, ServerPlayer player) {
        ShadowArenaStage.Snapshot arena = session.plot1Arena;
        if (arena == null || arena.level == null || arena.landPos == null) {
            return;
        }
        net.minecraft.server.level.ServerLevel shadow = arena.level;
        // 2.2.8_pre5：BOSS 召唤段才落地竞技场结构；落地后 landPos 更新为祭坛旁站位。
        ShadowArenaStage.placeArena(arena);
        Vec3 stand = arena.landPos;
        // 跨维度前记下触发维度，供回程 teleportTo 用（此刻 player.serverLevel() 还是主世界）。
        session.plot1TrollHomeLevel = player.serverLevel();
        try {
            // 抑制 forestcg 首次进入触发（此次进入 shadow_forest 是剧情演出）。
            ForestCutsceneHandler.suppressNextEntry(player.getUUID());
            NarrativePackets.INSTANCE.send(PacketDistributor.PLAYER.with(() -> player),
                    new Plot1SceneTeleportPacket(true, stand.x, stand.y, stand.z));
            player.setDeltaMovement(Vec3.ZERO);
            player.fallDistance = 0.0F;
            player.teleportTo(shadow, stand.x, stand.y, stand.z, player.getYRot(), 0.0F);
            // pre12：相机锚点在新维度重建，新 id 随 LAND 包同步（详见森林段说明）。
            int tCam = session.camera.respawnAcrossDimension(shadow, stand.x, stand.y, stand.z, player.getYRot());
            if (tCam > 0) session.cameraId = tCam;
            CinematicRelay.pushTerrainAround(player, new ChunkPos(
                    new net.minecraft.core.BlockPos((int) Math.floor(stand.x),
                            (int) Math.floor(stand.y), (int) Math.floor(stand.z))), 3);
            int bossId = ShadowArenaStage.summonBoss(arena);
            Vec3 altar = arena.altarPos != null ? arena.altarPos : stand;
            NarrativePackets.INSTANCE.send(PacketDistributor.PLAYER.with(() -> player),
                    new TrollBossPacket(bossId, altar.x, altar.y, altar.z));
            session.plot1TrollPlayerAway = true;
            LOGGER.info("[camera-test] plot1 troll arena ENTER — player cross-dimension to {} {}, bossId={} (warp LAND sent)",
                    shadow.dimension().location(), stand, bossId);
            sendWarpPacketTest(session, player, Plot1WarpPacket.ACTION_LAND, Plot1WarpPacket.STAGE_TROLL_ENTER,
                    stand, session.cameraId, shadow.dimension().location().toString());
        } catch (Throwable t) {
            LOGGER.warn("[camera-test] plot1 troll arena ENTER failed: {}", t.toString());
            sendWarpPacketTest(session, player, Plot1WarpPacket.ACTION_ABORT, Plot1WarpPacket.STAGE_TROLL_ENTER, Vec3.ZERO);
            if (session.plot1TrollPlayerAway) {
                leaveTrollArenaTest(session, player);
            }
        }
    }

    /** 2.2.8 测试路径：从竞技场传回主世界触发点，回收演示 BOSS + 星引子。 */
    private static void leaveTrollArenaTest(TestSession session, ServerPlayer player) {
        if (session.plot1TrollLeft) {
            return;
        }
        session.plot1TrollLeft = true;
        ShadowArenaStage.restore(session.plot1Arena);
        if (!session.plot1TrollPlayerAway) {
            return;
        }
        Vec3 back = session.playerSavedPos;
        net.minecraft.server.level.ServerLevel home = session.plot1TrollHomeLevel;
        if (back != null && home != null) {
            NarrativePackets.INSTANCE.send(PacketDistributor.PLAYER.with(() -> player),
                    new Plot1SceneTeleportPacket(false, back.x, back.y, back.z));
            player.setDeltaMovement(Vec3.ZERO);
            player.fallDistance = 0.0F;
            // 真跨维度回程：必须用触发维度 home，而非 player.serverLevel()（此刻=shadow_forest）。
            player.teleportTo(home, back.x, back.y, back.z,
                    player.getYRot(), player.getXRot());
            session.camera.teleportTo(home, back.x, back.y, back.z);
            CinematicRelay.pushTerrainAround(player, new ChunkPos(
                    new net.minecraft.core.BlockPos((int) Math.floor(back.x),
                            (int) Math.floor(back.y), (int) Math.floor(back.z))), 3);
        } else if (back != null) {
            // 兜底：home 未记下则按同维度处理（正常路径不会发生）。
            player.teleportTo(player.serverLevel(), back.x, back.y, back.z,
                    player.getYRot(), player.getXRot());
            session.camera.teleportTo(player.serverLevel(), back.x, back.y, back.z);
        }
        session.plot1TrollPlayerAway = false;
        LOGGER.info("[camera-test] plot1 troll arena LEAVE — player returned to {}", back);
    }

    /** 2.2.7：玩家真实传送到村庄期间保活触发点 3×3 区块（相机锚点 / 虚拟 BOSS 点不丢）。 */    private static void forcePlot1OriginChunks(TestSession session) {
        if (session.playerSavedPos == null) {
            return;
        }
        try {
            net.minecraft.server.level.ServerLevel lv = session.player.serverLevel();
            ChunkPos c = new ChunkPos(
                    (int) Math.floor(session.playerSavedPos.x) >> 4,
                    (int) Math.floor(session.playerSavedPos.z) >> 4);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    ChunkPos cp = new ChunkPos(c.x + dx, c.z + dz);
                    lv.setChunkForced(cp.x, cp.z, true);
                    session.plot1BossForced.add(cp);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /** 归还 plot1 触发点保活区块（幂等）。 */
    private static void releasePlot1OriginChunks(TestSession session) {
        try {
            net.minecraft.server.level.ServerLevel lv = session.player.serverLevel();
            for (ChunkPos cp : session.plot1BossForced) {
                lv.setChunkForced(cp.x, cp.z, false);
            }
        } catch (Throwable ignored) {
        }
        session.plot1BossForced.clear();
    }

    // ==================== 服务端 tick：超时 / 掉线回收 ====================

    /**
     * pre22：测试会话玩家<b>中途登出</b>兜底还原。旧实现只依赖 purgeExpired 的守卫入口——
     * 单人游戏「保存并退出」时服务端随即关停，世界存档先于任何回收落盘，
     * 正午时间锁（daylight=false, dayTime=6000）与暗影之日渲染状态被原样写进存档，
     * 重进即「常驻正午 + 暗影之日」。PlayerLoggedOutEvent 在玩家移除时触发，
     * 早于存档写盘，此时 endSilently 强制还原世界状态即可杜绝残留。
     */
    @SubscribeEvent
    public static void onTestPlayerLogout(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        if (!SESSIONS.isEmpty() && SESSIONS.containsKey(event.getEntity().getUUID())) {
            LOGGER.info("[camera-test] player {} logged out mid-cutscene — force restore", event.getEntity().getName().getString());
            endSilently(event.getEntity().getUUID());
        }
    }

    /**
     * pre22：服务端停机兜底还原（含单人「保存并退出」、专用服关停）。
     * 幂等——会话被登出处理器先回收后这里自然空转。
     */
    @SubscribeEvent
    public static void onServerStopping(net.minecraftforge.event.server.ServerStoppingEvent event) {
        if (SESSIONS.isEmpty()) {
            return;
        }
        LOGGER.info("[camera-test] server stopping — force restoring {} session(s)", SESSIONS.size());
        for (UUID id : new java.util.ArrayList<>(SESSIONS.keySet())) {
            endSilently(id);
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || SESSIONS.isEmpty()) {
            return;
        }
        MinecraftServer server = event.getServer();
        long now = server.overworld().getGameTime();
        for (Map.Entry<UUID, TestSession> entry : SESSIONS.entrySet()) {
            TestSession session = entry.getValue();
            ServerPlayer player = session.player;
            // plot2cg 测试：逐 tick 驱动舞台编舞（完整模式还会分段传送玩家到真实舞台）
            if (session.plot2Stage != null) {
                // v1.8.7：墙钟时间轴 + 预布置期冻结——此前 t 按 tick 自舞台搭建（预布置期）
                // 起算，结构搜索的几十秒被计入时间轴：编舞/传送节点全部提前，加载黑屏期间
                // 就可能把玩家传去舞台（与预布置钉位打架）。改为开播瞬间锚定墙钟、预布置期 t=0。
                double t;
                if (session.started) {
                    if (session.plot2WallMs == 0L) {
                        session.plot2WallMs = System.currentTimeMillis();
                    }
                    t = (System.currentTimeMillis() - session.plot2WallMs) / 1000.0;
                } else {
                    t = 0.0;
                }
                try {
                    session.plot2Stage.choreograph(t);
                } catch (Throwable ignored) {
                }
                // 2.2.7：手动同步投递器逐 tick 推进
                for (CinematicRelay relay : session.plot2Relays) {
                    relay.tick();
                }
                // —— 2.3.1：舞台实体周期重发 spawn 包（plot1 村民同款；与正式 Handler 同口径）——
                // 区块编译前注入的实体原版渲染器永不补渲染（巨龙只见粒子不见本体），
                // 传送后每 1.5s 重发一次 spawn 包，编译完成后必落窗口内。
                if (!session.plot2Relays.isEmpty() && session.plot2Stage != null) {
                    if (session.plot2StageResyncAt < 0) {
                        session.plot2StageResyncAt = t + 3.0;
                    } else if (t >= session.plot2StageResyncAt) {
                        for (CinematicRelay relay : session.plot2Relays) {
                            session.plot2Stage.forEachStageEntity(relay::resync);
                        }
                        session.plot2StageResyncAt = t + 1.5;
                    }
                }
                // 完整模式：玩家真实传送到舞台锚点（地形随原版流送），先金字塔后监牢
                if (session.plot2Complete && session.started) {
                    if (!session.plot2TransferredToPyramid && t >= Plot2Timeline.N1_END) {
                        session.plot2TransferredToPyramid = true;
                        if (session.plot2PyramidAnchor != null) {
                            transferPlayer(session, session.plot2PyramidAnchor, true);
                            LOGGER.info("[camera-test] plot2 complete: player teleported to pyramid stage {}",
                                    session.plot2PyramidAnchor);
                        }
                    }
                    if (!session.plot2TransferredToPrison && t >= Plot2Timeline.N19_END) {
                        session.plot2TransferredToPrison = true;
                        if (session.plot2PrisonAnchor != null) {
                            transferPlayer(session, session.plot2PrisonAnchor, true);
                            LOGGER.info("[camera-test] plot2 complete: player teleported to frosted prison stage {}",
                                    session.plot2PrisonAnchor);
                        }
                    }
                }
            }
            // —— 2.2.7 补全：plot4 实景切镜状态机（预布置期 t=0 推进选址/预载；开播后按演出
            //     时钟推进切出(24.5s)/切回(41.5s)，与正式演出同一套 Plot4DefiledStage）——
            if (session.plot4Scene != null) {
                // v1.8.7：墙钟——此前 tick 计数含预布置期，切出(24.5s)/切回(41.5s)节点提前触发；
                // 改为开播瞬间锚定墙钟（对齐客户端演出时钟）。
                double sceneT;
                if (session.started) {
                    if (session.plot4WallMs == 0L) {
                        session.plot4WallMs = System.currentTimeMillis();
                    }
                    sceneT = (System.currentTimeMillis() - session.plot4WallMs) / 1000.0;
                } else {
                    sceneT = 0.0;
                }
                try {
                    session.plot4Scene.tick(sceneT);
                } catch (Throwable ignored) {
                }
                // —— 2.3.6：测试完整模式与正式演出对齐——KILL_AT 真实击杀演示先驱者
                //    （灾变原生死亡动画由死亡运镜拍摄）；实体清除瞬间补爆炸特效（与客户端
                //    白屏同帧判定）。会话回收处 discard 演示 BOSS 的旧逻辑保持兜底。
                if (session.started && session.plot4DemoBoss != null) {
                    Mob db = session.plot4DemoBoss;
                    if (!session.plot4Killed && db.isAlive() && sceneT >= Plot4Timeline.KILL_AT) {
                        session.plot4Killed = true;
                        db.setNoAi(false);
                        db.setSilent(false);
                        db.kill();
                        LOGGER.info("[camera-test] plot4 demo harbinger killed at KILL_AT (native death animation)");
                    }
                    if (session.plot4Killed && !session.plot4ExplosionFired && db.isRemoved()) {
                        session.plot4ExplosionFired = true;
                        double bx = db.getX(), by = db.getY() + db.getBbHeight() * 0.5, bz = db.getZ();
                        player.serverLevel().sendParticles(ParticleTypes.EXPLOSION, bx, by, bz, 3, 0.6, 0.6, 0.6, 1.0);
                        player.serverLevel().sendParticles(ParticleTypes.EXPLOSION_EMITTER, bx, by, bz, 1, 0.0, 0.0, 0.0, 1.0);
                        player.serverLevel().sendParticles(ParticleTypes.LARGE_SMOKE, bx, by, bz, 12, 1.2, 1.0, 1.2, 0.05);
                        player.serverLevel().playSound(null, bx, by, bz,
                                SoundEvents.GENERIC_EXPLODE, SoundSource.HOSTILE, 2.0F, 0.8F);
                        LOGGER.info("[camera-test] plot4 demo harbinger death animation finished — explosion FX fired");
                    }
                }
            }
            // —— 悼亡者时间扭曲出场（测试模式）：逐 tick 驱动服务端流程状态机——
            // 时间轴优先用客户端权威演出时钟（暂停/切后台冻结），未上报回退 tick 计数。
            if (session.mournersStage != null && session.started) {
                double mt = session.clientClockSec >= 0.0
                        ? session.clientClockSec : session.tick / 20.0;
                try {
                    session.mournersStage.tick(mt, (int) now);
                } catch (Throwable ignored) {
                }
            }
            // 掉线/死亡：任何阶段都直接回收（含预加载中）
            boolean lost = player.hasDisconnected() || !player.isAlive() || player.serverLevel() == null;
            if (lost) {
                LOGGER.info("[camera-test] recycling camera for {} (lost during {} stage)",
                        player.getName().getString(), session.preloading ? "preload" : "active");
                endSilently(entry.getKey());
                continue;
            }
            // —— 玩家原地锁定（v1.5.9 兜底，与正式演出同款）：运镜测试同样不传送玩家，
            // 远端镜头窗口内防止客户端坠落虚空。完整模式（真实传送舞台）不在此钉位，
            // 否则会与下方分段传送互相打架，破坏「寻找结构现场切换场景」效果；
            // plot4 实景完整模式同理——预布置期由下方门控钉位，实景段由状态机真实传送 ——
            // 2.2.7：plot1 村庄实景段玩家已真实传送，同样必须排除，否则每 tick 硬传送回原点
            // 会把「真实传送 + 原版流送」彻底抵消（与正式 Handler 的 villagePlayerAway 同款）。
            // 2.2.8_pre9 关键修复：森林/BOSS 跨维度段同用 plot1ForestPlayerAway/plot1TrollPlayerAway，
            // pre8 实机日志铁证——跨维度传送后下一 tick 钉位器按主世界锚点硬拉回
            // （[cutscene-pin] deviated 45.3 blocks，恰为两维度落点距离），玩家被拉回主世界，
            // 演出背景永远黑屏、暗影森林地形不出现。守卫必须包含全部三个 away 标志。
            if (!session.plot2Complete && !session.plot4Complete && !session.plot1PlayerAway
                    && !session.plot1ForestPlayerAway && !session.plot1TrollPlayerAway
                    && session.playerSavedPos != null) {
                CutscenePlayerPin.pin(player, session.playerSavedPos);
            }
            // —— plot2 完整模式预加载门控：分帧寻找真实结构 → 在真实结构旁搭建舞台 → 发正式 Start ——
            if (session.plot2Complete && !session.started) {
                session.preloadTicks++;
                // 驱动两路分帧选址（后台网格扫描 + 主线程分帧校验 + 限时兜底）
                if (session.plot2PyramidSearch != null) {
                    session.plot2PyramidSearch.tick();
                }
                if (session.plot2PrisonSearch != null) {
                    session.plot2PrisonSearch.tick();
                }
                // 预加载黑屏期间把玩家钉在起始点（避免坠落虚空；真实传送在开播后分段进行）
                if (session.playerSavedPos != null) {
                    CutscenePlayerPin.pin(player, session.playerSavedPos);
                }
                // 两路选址完成 → 记录锚点 + 构建舞台实体
                if (session.plot2Stage == null && session.plot2PyramidSearch != null
                        && session.plot2PrisonSearch != null
                        && session.plot2PyramidSearch.isDone() && session.plot2PrisonSearch.isDone()) {
                    try {
                        session.plot2PyramidAnchor = session.plot2PyramidSearch.site().anchor();
                        session.plot2PrisonAnchor = session.plot2PrisonSearch.site().anchor();
                        Plot2Stage stage = new Plot2Stage(session.player, session.player.serverLevel(),
                                session.player.getYRot(), session.plot2PyramidAnchor, session.plot2PrisonAnchor);
                        stage.build();
                        session.plot2Stage = stage;
                        session.plot2PregenQueue = buildPlot2PregenQueue(
                                session.plot2PyramidAnchor, session.plot2PrisonAnchor);
                        session.plot2PregenCursor = 0;
                        session.plot2PregenStartNanos = System.nanoTime();
                        session.plot2PregenDone = false;
                        LOGGER.info("[camera-test] plot2 complete stage built (pyramid={}, prison={}) — pregen {} chunks",
                                session.plot2PyramidAnchor, session.plot2PrisonAnchor, session.plot2PregenQueue.size());
                    } catch (Throwable t) {
                        LOGGER.warn("[camera-test] plot2 complete stage build failed: {}", t.toString());
                    }
                }
                // v1.8.6 补全：分帧预生成两锚点周边区块（每 tick 限量；超时放行，其余交给
                // 客户端传送就绪门兜底），开播前至少核心区已在服务端加载完毕。
                if (session.plot2Stage != null && !session.plot2PregenDone) {
                    int done = 0;
                    while (session.plot2PregenCursor < session.plot2PregenQueue.size() && done < PREGEN_CHUNKS_PER_TICK) {
                        net.minecraft.world.level.ChunkPos c =
                                session.plot2PregenQueue.get(session.plot2PregenCursor++);
                        done++;
                        try {
                            session.player.serverLevel().getChunk(c.x, c.z, net.minecraft.world.level.chunk.ChunkStatus.FULL, true);
                        } catch (Throwable ignored) {
                        }
                    }
                    boolean pregenTimeout = System.nanoTime() - session.plot2PregenStartNanos
                            > java.util.concurrent.TimeUnit.SECONDS.toNanos(PREGEN_TIMEOUT_SECONDS);
                    if (session.plot2PregenCursor >= session.plot2PregenQueue.size() || pregenTimeout) {
                        session.plot2PregenDone = true;
                        LOGGER.info("[camera-test] plot2 complete pregen finished: {}/{} chunks ({}s){}",
                                session.plot2PregenCursor, session.plot2PregenQueue.size(),
                                (System.nanoTime() - session.plot2PregenStartNanos) / 1_000_000_000L,
                                pregenTimeout ? " [timeout — releasing early]" : "");
                    }
                }
                // 开播门控：舞台就绪（含全部实体生成存活）+ 区块预生成完成 + 最短展示时长
                boolean ready = session.plot2Stage != null && session.plot2Stage.isReady()
                        && session.plot2PregenDone
                        && session.preloadTicks >= PRELOAD_TICKS_PLOT2;
                boolean timeout = session.preloadTicks >= PRELOAD_MAX_TICKS_PLOT2;
                if ((ready || timeout) && session.plot2Stage != null) {
                    session.started = true;
                    session.preloading = false;
                    NarrativePackets.INSTANCE.send(
                            PacketDistributor.PLAYER.with(() -> session.player),
                            new Plot2CutsceneStartPacket(session.cameraId, session.suppressSeconds,
                                    session.player.getYRot(), -1,
                                    session.plot2Stage.dragonId, session.plot2Stage.huskId,
                                    session.plot2Stage.remnantId, session.plot2Stage.orbId,
                                    session.plot2Stage.threadId, session.plot2Stage.lightCrystalId, true,
                                    session.plot2PyramidAnchor.x, session.plot2PyramidAnchor.y, session.plot2PyramidAnchor.z,
                                    session.plot2PrisonAnchor.x, session.plot2PrisonAnchor.y, session.plot2PrisonAnchor.z));
                    LOGGER.info("[camera-test] plot2 complete preload done, test started (camera={}, ticks={})",
                            session.cameraId, session.preloadTicks);
                } else if (timeout && session.plot2Stage == null) {
                    // 极端情况：结构搜索始终未完成且舞台未就绪 → 干净结束，绝不发残缺 Start
                    LOGGER.warn("[camera-test] plot2 complete preload timeout with no stage — ending cleanly");
                    endSilently(entry.getKey());
                }
                continue;
            }
            // —— 2.2.7 补全：plot4 实景完整模式预加载门控：选址/预载就绪 → 发正式 TestStart 开播 ——
            if (session.plot4Complete && !session.started) {
                session.preloadTicks++;
                // 预加载黑屏期间把玩家钉在起始点（选址/预载阶段不移动玩家）
                if (session.playerSavedPos != null) {
                    CutscenePlayerPin.pin(player, session.playerSavedPos);
                }
                boolean ready = session.plot4Scene == null || session.plot4Scene.readyForCutscene();
                boolean timeout = session.preloadTicks >= PRELOAD_MAX_TICKS_PLOT4;
                if ((ready && session.preloadTicks >= PRELOAD_TICKS) || timeout) {
                    session.started = true;
                    session.preloading = false;
                    // 收起实景专属加载界面 → 正式开播
                    NarrativePackets.INSTANCE.send(
                            PacketDistributor.PLAYER.with(() -> session.player),
                            new Plot4ScenePreloadPacket(false, 0, 0));
                    NarrativePackets.INSTANCE.send(
                            PacketDistributor.PLAYER.with(() -> session.player),
                            new CutsceneTestStartPacket(session.cgId, session.cameraId,
                                    session.suppressSeconds, session.player.getYRot()));
                    LOGGER.info("[camera-test] plot4 scene-complete preload done, test started (camera={}, ticks={}, sceneReady={})",
                            session.cameraId, session.preloadTicks,
                            session.plot4Scene != null && session.plot4Scene.readyForCutscene());
                }
                continue;
            }
            // —— 2.2.7 补全：plot1 false 完整模式预载门控（plot4 范式）——
            //     黑屏已先下发 → 分帧选址 → relay 常驻 + 异步 FULL → 开播前把村庄区块
            //     全部下发到客户端（消除「切了场景但虚空」）→ 才开播，中途硬切零等待。
            if (session.plot1Complete && session.started) {
                session.tick++;   // 供日志 / 时间还原用
                // v1.8.7：墙钟时间轴——服务端 tick 卡顿时严重滞后，所有节点晚触发；对齐客户端墙钟。
                // 2.3.0：优先用客户端权威演出时钟（暂停/切后台冻结），单调取 max 防抖动回退；
                // 未收到上报时回退原墙钟，保持协议兼容。
                double wallWt = session.plot1StartWallMs == 0L
                        ? session.tick / 20.0
                        : (System.currentTimeMillis() - session.plot1StartWallMs) / 1000.0;
                double wt = session.clientClockSec >= 0.0 ? Math.max(session.clientClockSec, 0.0) : wallWt;
                // —— 2.2.7：plot1 false 完整模式世界脚本节点化（与 QueenBeeCutsceneHandler 同口径）——
                if (!session.plot1NoonDone
                        && wt >= CutsceneTimeline.NOON_PRESET) {
                    session.plot1NoonDone = true;
                    net.minecraft.server.level.ServerLevel nlv = player.serverLevel();
                    long day = session.savedDayTime / 24000L;
                    nlv.setDayTime(day * 24000L + 6000L);
                    nlv.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT)
                            .set(false, nlv.getServer());
                    session.timeOverridden = true;
                    session.worldLevel = nlv;   // pre22：正午落在哪，还原就还原哪
                    try {
                        session.player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetTimePacket(
                                nlv.getGameTime(), nlv.getDayTime(), false));
                    } catch (Throwable ignored) {
                    }
                    LOGGER.info("[camera-test] plot1 noon preset at {}s (dayTime=6000, client time packet sent)",
                            CutsceneTimeline.NOON_PRESET);
                }
                if (!session.plot1ShadowDone
                        && wt >= CutsceneTimeline.SHADOW_SUN) {
                    session.plot1ShadowDone = true;
                    net.minecraft.server.level.ServerLevel nlv = player.serverLevel();
                    session.shadowSession = ShadowFogBridge.activate(nlv);
                    LOGGER.info("[camera-test] plot1 shadow sun activated at {}s (state only, shadowSun={})",
                            CutsceneTimeline.SHADOW_SUN, session.shadowSession != null);
                }
                // —— 2.2.7 地形渲染修复：66s 真实传送玩家到村庄（与正式演出完全同口径）——
                // 旧的 startStream() 只搬客户端 chunk cache center，不重建 ViewArea 渲染网格，
                // 实测村庄整片纯紫虚空。改为 plot4 范式：玩家与相机锚点真实传送，
                // 原版流送跟随玩家位置重建网格；66s 紫日朝天镜头给村庄 ~20s 下发提前量。
                if (!session.plot1Streamed
                        && wt >= CutsceneTimeline.VILLAGE_STREAM_START) {
                    session.plot1Streamed = true;
                    Vec3 anchor = VillageStage.sceneAnchor(player.serverLevel(),
                            session.village, session.plot1VillageCenter);
                    if (anchor != null) {
                        session.plot1SceneAnchor = anchor;
                        // 先通知客户端进入实景态：隐藏本地玩家 + 压制 shadow_fog 削减视距迷雾
                        NarrativePackets.INSTANCE.send(
                                PacketDistributor.PLAYER.with(() -> player),
                                new Plot1SceneTeleportPacket(true, anchor.x, anchor.y, anchor.z));
                        forcePlot1OriginChunks(session);
                        transferPlayer(session, anchor, false);
                        session.plot1PlayerAway = true;
                        // 玩家传送到位：给客户端 ~3s 完成村庄区块加载与编译，随后开始周期重发。
                        session.plot1ResyncAt = wt + 3.0;
                        LOGGER.info("[camera-test] plot1 village scene ENTER — player teleported to {} (vanilla streaming)",
                                anchor);
                    } else {
                        LOGGER.warn("[camera-test] plot1 village scene anchor unavailable — real teleport skipped");
                    }
                }

                // —— 2.2.7 第 26 轮：村民 spawn 周期重发（与正式 Handler 完全同口径）——
                // 原版 LevelRenderer 对「区块编译前注入」的实体永不补渲染，弱设备实测落后
                // 40 tick；固定 6 秒单次 resync 常常仍落在编译完成前，之后再不重发。现从
                // ENTER 后到村民镜头窗结束，每 1.5s 重发一次；变异换 id 后自动指向暗影村民。
                if (session.plot1ResyncAt > 0 && wt >= session.plot1ResyncAt) {
                    net.minecraft.world.entity.Entity demoVillager =
                            session.villagerEntityId >= 0
                                    ? player.serverLevel().getEntity(session.villagerEntityId) : null;
                    if (session.villageRelay != null && demoVillager != null && !demoVillager.isRemoved()) {
                        session.villageRelay.resync(demoVillager);
                        LOGGER.info("[camera-test] plot1 villager spawn periodic resync (t={}, id={})",
                                String.format("%.1f", wt), session.villagerEntityId);
                    }
                    session.plot1ResyncAt = (wt < CutsceneTimeline.VILLAGE_VILLAGER_SHOT_END + 1.0)
                            ? wt + 1.5 : -1.0;
                }

                // —— 2.2.7 第三批：变异特写节点（与正式 Handler 完全同口径）——
                // 镜头切到演示村民的瞬间：禁用 AI 并锁定面朝方向
                if (!session.plot1VillagerLocked && session.villagerEntityId >= 0
                        && wt >= CutsceneTimeline.VILLAGE_MUTATION_SHOT_START) {
                    session.plot1VillagerLocked = true;
                    net.minecraft.world.entity.Entity v =
                            player.serverLevel().getEntity(session.villagerEntityId);
                    if (v instanceof net.minecraft.world.entity.Mob mv) {
                        // pre22：特写机位按出生点绝对坐标取景——先钉回出生点再锁 AI（与正式演出同口径）
                        Vec3 spawn = (session.village != null) ? session.village.stagedSpawnPos() : null;
                        if (spawn != null && mv.isAlive()) {
                            mv.getNavigation().stop();
                            mv.moveTo(spawn.x, spawn.y, spawn.z, mv.getYRot(), mv.getXRot());
                        }
                        mv.setNoAi(true);
                        // 2.2.7 第 26 轮：锁定为「面朝已校验机位」，不再面朝站在旁边的玩家。
                        float yaw = (session.village != null) ? session.village.facingYaw()
                                : (float) (Math.atan2(-(player.getX() - v.getX()),
                                        player.getZ() - v.getZ()) * 180.0 / Math.PI);
                        mv.setYRot(yaw);
                        mv.setYHeadRot(yaw);
                        mv.setXRot(0.0F);
                        LOGGER.info("[camera-test] plot1 demo villager AI disabled + facing locked to validated camera (yaw={})",
                                yaw);
                    }
                }
                // 变异句末 2.1 秒：强制变异为暗影村民（用户定案「暗影村民那句强制替换」）
                if (!session.plot1Mutated && session.villagerEntityId >= 0
                        && wt >= CutsceneTimeline.VILLAGE_FORCE_MUTATE) {
                    session.plot1Mutated = true;
                    int newId = VillageStage.mutateToShadowVillager(
                            player.serverLevel(), session.villagerEntityId);
                    if (newId >= 0) {
                        session.villagerEntityId = newId;
                        VillageStage.markMutated(session.village, newId);
                        // 2.2.7 复核：实测原版跟踪未把新实体同步到客户端，与正式演出同口径
                        // 注册进 relay 手动同步（AddEntity + 逐 tick 跟随）。
                        if (session.villageRelay != null) {
                            session.villageRelay.track(player.serverLevel().getEntity(newId));
                        }
                        // 2.2.7 实测修复（与正式路径同口径）：客户端镜头锚点还停在旧村民 id，
                        // 旧实体移除后镜头退回出生点兜底——重发村民信息包切到暗影村民。
                        net.minecraft.world.entity.Entity shadow = player.serverLevel().getEntity(newId);
                        if (shadow != null) {
                            // 2.2.7 第 26 轮：变异换 id 后机位不变，仍带上绝对机位。
                            NarrativePackets.INSTANCE.send(
                                    PacketDistributor.PLAYER.with(() -> player),
                                    VillageStage.villagerPacket(session.village, newId,
                                            shadow.getX(), shadow.getY(), shadow.getZ(),
                                            net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES
                                                    .getKey(shadow.getType()).toString(),
                                            shadow.getX(), shadow.getZ()));
                        }
                        LOGGER.info("[camera-test] plot1 demo villager force-mutated into shadow villager (id={})", newId);
                    } else {
                        LOGGER.info("[camera-test] plot1 shadow_fog unavailable — mutation skipped");
                    }
                }
                // 2.2.7 第 25 轮：取消 t≈104s 的中途回传跳变（与正式 Handler 同口径）。
                // 旧逻辑把玩家从村庄（距触发点 669 格）真实传回触发点，客户端区块缓存整体
                // 重建，弱设备十几秒补不回来，「这些可怜虫」~「蓝苹果」整段纯紫；且静态分镜
                // 仍按触发点坐标取景，与留在村庄的玩家不同步。现改为玩家留在村庄，客户端
                // 静态镜头由 villageShotOffset 平移到村庄锚点。
                // 原点 3×3 与村庄 7×7 强制加载区块按用户定案保活到 restoreSession（结束 /
                // 跳过 / 掉线 / 超时）统一清理：届时 plot1PlayerAway 仍为 true，LEAVE 状态包、
                // 保活释放与触发点周边地形补发都会照常发出，玩家由 VillageStage.teleport 回原点。
                if (!session.plot1RelayRestored && session.plot1Streamed
                        && wt >= CutsceneTimeline.VILLAGE_MUTATION_SHOT_END + 1.0) {
                    session.plot1RelayRestored = true;
                    LOGGER.info("[camera-test] plot1 village scene HELD — player stays in compiled village until crab/finish (no mid-cutscene teleport)");
                }
                // —— 2.2.7 第 27 轮：回归蜂后对话特写段，玩家与镜头真实传回触发点 ——
                // 与正式 Handler 完全同口径：字幕 #30~#36（123.380~144.704s）要拍「触发点 +
                // 蜂后 + 玩家」的多机位对话特写。村民镜头窗结束（121.6s）后发 LEAVE 包
                // （客户端清 villageShotOffset、恢复玩家渲染）+ 真实传送玩家/相机回触发点 +
                // 补发触发点周边 7×7 地形，使镜头 / 玩家 / 蜂后重新同处一片已编译地形。
                // 注意：plot1PlayerAway 保持 true 到 restoreSession 统一收口——用户定案「只有
                // 剧情正式结束或被跳过后才取消保护清理」，3×3 强制加载不在此释放；巨蟹段
                // 仍按 crabPlayerAway 独立状态机照常 ENTER / LEAVE。
                if (!session.plot1QueenReturned && session.plot1Streamed
                        && wt >= CutsceneTimeline.QUEEN_DIALOGUE_RETURN) {
                    session.plot1QueenReturned = true;
                    Vec3 back = session.playerSavedPos;
                    if (back != null) {
                        NarrativePackets.INSTANCE.send(
                                PacketDistributor.PLAYER.with(() -> player),
                                new Plot1SceneTeleportPacket(false, back.x, back.y, back.z));
                        player.setDeltaMovement(Vec3.ZERO);
                        player.fallDistance = 0.0F;
                        player.teleportTo(player.serverLevel(), back.x, back.y, back.z,
                                player.getYRot(), player.getXRot());
                        session.camera.teleportTo(player.serverLevel(), back.x, back.y, back.z);
                        CinematicRelay.pushTerrainAround(player, new ChunkPos(
                                new net.minecraft.core.BlockPos((int) Math.floor(back.x),
                                        (int) Math.floor(back.y), (int) Math.floor(back.z))), 3);
                        LOGGER.info("[camera-test] plot1 queen dialogue — returned to trigger point {} (villageShotOffset cleared)",
                                back);
                    }
                    session.plot1QueenTerrainResendAt = wt + 1.0;
                }
                if (session.plot1QueenTerrainResendAt > 0 && wt >= session.plot1QueenTerrainResendAt) {
                    session.plot1QueenTerrainResendAt = -1;
                    Vec3 back = session.playerSavedPos;
                    if (back != null) {
                        CinematicRelay.pushTerrainAround(player, new ChunkPos(
                                new net.minecraft.core.BlockPos((int) Math.floor(back.x),
                                        (int) Math.floor(back.y), (int) Math.floor(back.z))), 3);
                        LOGGER.info("[camera-test] plot1 queen dialogue — trigger-point terrain re-pushed (7x7)");
                    }
                }
                // —— 2.2.8 凋零骷髅司令官引导段（测试路径，与正式演出同口径）——
                // 玩家已在触发点（121.6s 回传），以触发点为圆心 + 触发时 yaw 环形扫描 20 格内
                // 最远可站陆地；全海域造 10×10 临时平台。shadowlands 缺失则优雅跳过。
                if (!session.plot1CommanderStaged && wt >= CutsceneTimeline.WITHER_COMMANDER_STAGE) {
                    session.plot1CommanderStaged = true;
                    Vec3 anchor = session.playerSavedPos != null ? session.playerSavedPos : player.position();
                    session.plot1Commander = WitherCommanderStage.stage(
                            player.serverLevel(), anchor, session.plot1SavedYaw);
                    if (session.plot1Commander != null && session.plot1Commander.entityId >= 0
                            && session.plot1Commander.landing != null) {
                        CutsceneChunkGuard.forceAround(player.serverLevel(),
                                session.plot1Commander.landing, 1, session.guardedChunks);
                        Vec3 lp = session.plot1Commander.landing;
                        NarrativePackets.INSTANCE.send(
                                PacketDistributor.PLAYER.with(() -> player),
                                new WitherCommanderPacket(session.plot1Commander.entityId, lp.x, lp.y, lp.z));
                        LOGGER.info("[camera-test] plot1 wither commander guide packet sent (id={}, landing={})",
                                session.plot1Commander.entityId, lp);
                    }
                }
                if (!session.plot1CommanderCleared && session.plot1CommanderStaged
                        && wt >= CutsceneTimeline.WITHER_COMMANDER_CLEAR) {
                    session.plot1CommanderCleared = true;
                    WitherCommanderStage.restore(session.plot1Commander);
                }
                // —— 2.2.8 第九轮：暗影森林前瞻段（测试路径，与正式演出同口径）——
                // 11.060s 跨维度传送进 shadow_forest 临时竞技场（玩家隐身、非玩家出境段），
                // 客户端按 ForestArenaPacket 锚点在 ~地表+100 高空呈现全貌；20.160s 传回主世界。
                // 2.2.8_pre8：两个去程改客户端主导（挂幕 ENGAGE → 满幕 C2S 请求 → 才 teleportTo）
                // —— 2.6.0：影子会话提前布置（预注入，Unbound StarJump 范式）——
                // 竞技场定位完成后即开影子会话：区块在开场段后台静默注入（零覆盖），
                // 森林段揭幕时渲染直接瞬切成品世界。
                if (!session.plot1ShadowArmed && session.plot1Arena != null
                        && session.plot1Arena.landPos != null && wt >= 1.0) {
                    session.plot1ShadowArmed = true;
                    armShadowForestSessionTest(session, player);
                }
                if (!session.plot1ForestEntered && session.plot1Arena != null
                        && session.plot1Arena.landPos != null
                        && wt >= CutsceneTimeline.FOREST_DIM_ENTER - 0.45
                        && wt < CutsceneTimeline.FOREST_DIM_LEAVE) {
                    armWarpTest(session, player, Plot1WarpPacket.STAGE_FOREST_ENTER, session.plot1Arena.landPos);
                }
                if (session.plot1ForestEntered && !session.plot1ForestLeft
                        && wt >= CutsceneTimeline.FOREST_DIM_LEAVE) {
                    session.plot1ForestLeft = true;
                    leaveForestSegmentTest(session, player);
                }
                // —— 2.2.8 渊影巨魔跨维度召唤段（测试路径，pre8 改客户端主导去程）——
                if (!session.plot1TrollEntered && session.plot1Arena != null
                        && session.plot1Arena.landPos != null
                        && wt >= CutsceneTimeline.TROLL_DIM_ENTER - 0.45) {
                    armWarpTest(session, player, Plot1WarpPacket.STAGE_TROLL_ENTER, session.plot1Arena.landPos);
                }
                if (!session.plot1TrollLeft && session.plot1TrollEntered
                        && wt >= CutsceneTimeline.TROLL_DIM_LEAVE) {
                    leaveTrollArenaTest(session, player);
                }
                // 请求超时兜底：挂幕后 15s 无 C2S 则强制推进（幕已盖满，强推不露加载屏）。
                if (session.plot1WarpPendingStage != 0
                        && System.currentTimeMillis() - session.plot1WarpPendingSinceMs > 15000L) {
                    LOGGER.warn("[plot1cg][test] warp request timeout stage={} \u2014 forcing", session.plot1WarpPendingStage);
                    executeWarpStageTest(session, player, session.plot1WarpPendingStage, true);
                }
                // v2.2.7 巨蟹实景段节点（测试路径，与正式演出完全同口径）：布置巢穴（强制
                // 加载 + 确保巨蟹）→ 真实传送玩家进巢穴（地下实景态）→ 祝福语句起点传回
                // 触发点（镜头切回蜂后特写）。
                if (session.plot1AmethystEnabled && !session.crabSceneLeft) {
                    if (!session.crabStaged && wt >= CutsceneTimeline.AMETHYST_STAGE_START) {
                        stageCrabSceneTest(session, player);
                    }
                    if (session.crabStaged && !session.crabPlayerAway
                            && wt >= CutsceneTimeline.AMETHYST_SCENE_TELEPORT) {
                        enterCrabSceneTest(session, player);
                    }
                    if (session.crabPlayerAway && wt >= CutsceneTimeline.AMETHYST_SHOT_END) {
                        leaveCrabSceneTest(session, player);
                    }
                }
                // 投递器逐 tick 推进（passthrough 下为空转：无区块下发、无 tracked 实体）
                if (session.villageRelay != null) {
                    session.villageRelay.tick();
                }
                // 巨蟹实景投递器同步推进（巢穴实体 / 演出巨蟹手动同步）
                if (session.crabRelay != null && session.crabStaged) {
                    session.crabRelay.tick();
                }
            }
            if (session.plot1Complete && !session.started) {
                session.preloadTicks++;
                if (!session.plot1PlayerAway && session.playerSavedPos != null) {
                    CutscenePlayerPin.pin(player, session.playerSavedPos);
                }
                net.minecraft.server.level.ServerLevel lv = player.serverLevel();

                // —— 2.3.1：暗影维度区块预生成（分帧 8 区块/tick；与正式 Handler 同口径）——
                // 跨维度落地后服务端区块包立即可发，客户端揭幕只等「维度切换 + 首区块」。
                if (session.plot1ArenaLocated && !session.plot1ShadowPregenDone) {
                    if (session.plot1Arena == null || session.plot1Arena.level == null
                            || session.plot1Arena.landPos == null) {
                        session.plot1ShadowPregenDone = true; // 竞技场降级失败：不阻塞开播
                    } else {
                        session.plot1ShadowPregenDone = pregenShadowChunksTest(
                                session.plot1Arena.level, session.plot1Arena.landPos, 6, 8, session);
                    }
                }

                // 阶段 0：黑屏已显示，这里才做一次性结构选址（不再卡在 start() 主线程无反馈）
                if (session.plot1Stage == 0 && session.preloadTicks >= PRELOAD_TICKS_PLOT1) {
                    Vec3 center = VillageStage.findNearestVillage(lv, session.playerSavedPos);
                    if (center == null) {
                        center = session.playerSavedPos;
                        LOGGER.info("[camera-test] plot1 no village found — using player position as stage");
                    }
                    session.plot1VillageCenter = center;
                    session.villageRelayAnchor = center;
                    // v2.2.7 巨蟹实景段：与正式演出同口径——预布置期同步定位 cataclysm amethyst_nest
                    //（受限同步搜索 ≤6s；找不到即禁用该段，不影响演出）。
                    if (sfmod.etbw2.narrative.cutscene.CutsceneConfig.AMETHYST_ENABLED.get()) {
                        Vec3 nestPos = Plot2Sites.findStructureLimited(lv,
                                new net.minecraft.resources.ResourceLocation("cataclysm", "amethyst_nest"),
                                session.playerSavedPos);
                        if (nestPos != null) {
                            session.plot1AmethystEnabled = true;
                            session.plot1AmethystAnchor = nestPos;
                            LOGGER.info("[camera-test] plot1 amethyst_nest located at {} — crab live-scene enabled", nestPos);
                        } else {
                            LOGGER.info("[camera-test] plot1 amethyst_nest not located — crab live-scene disabled");
                        }
                    }
                    // 2.2.8 渊影巨魔跨维度召唤段：预布置期（黑屏中）同步定位 shadow_forest 暗影竞技场
                    // + 渊影祭坛 + 保活区块（与正式 Handler 同口径）。软依赖缺一即跳过该段。
                    if (sfmod.etbw2.narrative.cutscene.CutsceneConfig.TROLL_BOSS_ENABLED.get()
                            && session.player.getServer() != null) {
                        session.plot1Arena = ShadowArenaStage.stage(
                                session.player.getServer(), session.playerSavedPos);
                        session.plot1ArenaLocated = true;
                        if (session.plot1Arena != null) {
                            LOGGER.info("[camera-test] plot1 shadow arena located — troll summon segment enabled");
                        }
                    }
                    // 2.2.7 第四批：投递半径回退 8 → 3（与正式演出同口径，消除卡死回归）。
                    // 第三批半径 8（289 块）在手机端把服务端卡死 ~85s，村庄区块来不及下发、
                    // 触发点地形也被挤成虚空；且本批把区块中心迁移推迟到变异镜头前，触发点
                    // 地形（玩家原生加载）全程可见。
                    session.villageRelay = new CinematicRelay(player, lv,
                            new net.minecraft.core.BlockPos(
                                    (int) Math.floor(center.x), (int) Math.floor(center.y), (int) Math.floor(center.z)),
                            3);
                    session.villageRelay.begin();
                    // 2.2.7 地形渲染修复：与正式演出同款——relay 只负责服务端强制加载 / 就绪门控，
                    // 不再搬客户端 chunk cache center；实景段改为真实传送玩家，由原版流送接管地形。
                    session.villageRelay.beginPassthrough();
                    session.plot1Stage = 1;
                    LOGGER.info("[camera-test] plot1 village located at {} — preloading chunks (async, passthrough)", center);
                }

                // 阶段 1：等中心 3×3 锚点 FULL → 生成演示村民 → 开播前下发完村庄区块
                if (session.plot1Stage == 1 && session.villageRelay != null) {
                    if (!session.villageStaged && session.villageRelay.anchorChunksLoaded()
                            && session.villageRelayAnchor != null) {
                        VillageStage.Snapshot vs = VillageStage.stageVillage(lv,
                                new net.minecraft.core.BlockPos(
                                        (int) Math.floor(session.villageRelayAnchor.x),
                                        (int) Math.floor(session.villageRelayAnchor.y),
                                        (int) Math.floor(session.villageRelayAnchor.z)), player);
                        if (vs != null) {
                            session.village = vs;
                            session.villagerEntityId = vs.demoVillagerId;
                            // 2.2.7 复核：实测原版实体跟踪未把村民下发到客户端（村庄段全程
                            // 无村民渲染）——恢复 relay 手动同步（AddEntity + 逐 tick 跟随），
                            // 与正式演出同口径双保险。
                            net.minecraft.world.entity.Entity v = lv.getEntity(vs.demoVillagerId);
                            if (v != null) {
                                session.villageRelay.track(v);
                            }
                        }
                        session.villageStaged = session.village != null;
                        LOGGER.info("[camera-test] plot1 village staged (ticks={})", session.preloadTicks);
                    }
                    // 2.2.7 第四批：不再于预布置期把区块中心迁到村庄（否则触发点地形被挤出缓存、
                    // 镜头还在蜂后竞技场时整片虚空）。区块中心迁移推迟到变异镜头前（见 started 分支）。
                    session.villageRelay.tick();   // streaming 尚未开启，此处为 no-op，保持结构一致

                    // 2.2.7 第四批：村庄区块改为「变异镜头前才流式下发」，故不再等全部下发完；
                    // 只要村庄生成就绪即满足开播条件（地形会在变异特写窗陆续到达）。
                    // v1.8.7（plot4 范式）：村庄 7×7 全部区块 FULL 才开播（超时阀兜底）——
                    // 此前只等锚点 3×3，其余区块开播后才继续生成，服务端卡顿时下发滞后，
                    // 镜头抵达村庄时地形仍在路上（虚空/村民悬空）。
                    boolean terrainReady = session.villageStaged
                            && session.villageRelay != null && session.villageRelay.chunksLoaded();
                    boolean timeout = session.preloadTicks >= PRELOAD_MAX_TICKS_PLOT1;
                    if (terrainReady || timeout) {
                        // —— 2.2.7：世界脚本改为节点化触发（与 QueenBeeCutsceneHandler 完全同口径）——
                        //     65s 切正午 6000 刻（抬头镜前 1 秒，显式时间包同步客户端）、78s 仅激活
                        //     暗影之日状态；由下方 started 分支按演出时钟推进。不再开播前预置：
                        //     测试路径与真实游玩路径时序一致；quick=true 快速模式零初始化不受影响。
                        session.started = true;
                        session.preloading = false;
                        session.plot1StartWallMs = System.currentTimeMillis();   // v1.8.7 墙钟锚点
                        // 2.2.8_pre8：跨维度客户端主导传送握手 token（两去程共用）
                        session.plot1WarpToken = (int) (System.currentTimeMillis() & 0x7FFFFFFF);
                        session.plot1WarpArmMask = 0;
                        session.plot1WarpPendingStage = 0;
                        session.plot1WarpPendingSinceMs = 0L;
                        // v2.2.8 第 5 轮：TestStart 包改带「触发瞬间」捕获的 plot1SavedYaw——
                        // 旧实现现读 player.getYRot()，预布置的 2~3s 里玩家一旦转了视角，
                        // 客户端按服务端下发朝向建系就会与触发时意图整体旋转（机位全偏）。
                        NarrativePackets.INSTANCE.send(
                                PacketDistributor.PLAYER.with(() -> player),
                                new CutsceneTestStartPacket(session.cgId, session.cameraId,
                                        session.suppressSeconds, session.plot1SavedYaw));
                        if (session.village != null) {
                            NarrativePackets.INSTANCE.send(
                                    PacketDistributor.PLAYER.with(() -> player),
                                    VillageStage.villagerPacket(session.village,
                                            session.village.demoVillagerId,
                                            session.village.spawnPos.x, session.village.spawnPos.y,
                                            session.village.spawnPos.z, "minecraft:villager",
                                            session.village.villageCenter.x,
                                            session.village.villageCenter.z));
                        }
                        LOGGER.info("[camera-test] plot1 complete preload done, test started (camera={}, ticks={}, terrainReady={}{})",
                                session.cameraId, session.preloadTicks, terrainReady,
                                timeout && !terrainReady ? " [timeout]" : "");
                    }
                }
                continue;
            }
            // —— 超时回收（v2.2.3：仅 gametime；暂停时冻结、恢复后继续，不再用墙钟）——
            boolean expired = now >= session.expireAtTick;
            if (expired) {
                LOGGER.info("[camera-test] recycling camera for {} (expired)",
                        player.getName().getString());
                endSilently(entry.getKey());
            }
        }
    }
}
