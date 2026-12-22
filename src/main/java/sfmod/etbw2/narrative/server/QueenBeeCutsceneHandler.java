package sfmod.etbw2.narrative.server;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.cutscene.CutsceneConfig;
import sfmod.etbw2.narrative.cutscene.CutsceneTimeline;
import sfmod.etbw2.narrative.server.Plot2Sites;
import sfmod.etbw2.narrative.network.CutsceneAbortPacket;
import sfmod.etbw2.narrative.network.ShadowWorldPackets;
import sfmod.etbw2.narrative.network.CutsceneSkipPacket;
import sfmod.etbw2.narrative.network.CutsceneStartPacket;
import sfmod.etbw2.narrative.network.NarrativePackets;
import sfmod.etbw2.narrative.network.AmethystCrabPacket;
import sfmod.etbw2.narrative.network.VillageVillagerPacket;
import sfmod.etbw2.narrative.network.Plot1SceneTeleportPacket;
import sfmod.etbw2.narrative.network.WitherCommanderPacket;
import sfmod.etbw2.narrative.network.ForestArenaPacket;
import sfmod.etbw2.narrative.network.Plot1WarpPacket;
import sfmod.etbw2.narrative.cutscene.CutsceneTimeline;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * plot1cg 服务端剧情处理器：蜂后（{@code queen_bee:queen_bee}）击杀拦截 → 冻结演出 → 收尾。
 *
 * <p><b>触发</b>：{@code LivingHurtEvent}（LivingHurtEvent 在伤害落血前触发，
 * {@code health - amount <= 0} 即致死判定）由玩家造成时——取消伤害、冻结蜂后、
 * 开始演出。演出期间蜂后全程存活，仅在第 192 秒由服务端真正击杀。</p>
 *
 * <p><b>每存档一次</b>：成功完成（含跳过）后写入主世界 persistentData 标记
 * {@code etbw2.plot1cg_played}；再次击杀按普通死亡处理。演出中途异常中止不写标记，
 * 可重新触发。</p>
 *
 * <p><b>v1.4.3</b>：过场总长 3:18（198 秒），蜂后对白按 3:10（190 秒）节奏逐段字幕铺陈，
 * 配乐《暗影启示录》仍于客户端 t=0 起播；主题曲《暗影笼罩》与章节标题卡仍在 forestcg。</p>
 *
 * <p><b>服务端时间轴</b>（秒，与客户端 {@code CutsceneTimeline} 对齐）：
 * 65 切【正午 6000 刻】（抬头镜前 1 秒，显式时间包同步客户端）→ 74 临时平原村庄 →
 * 78 仅激活暗影之日状态（shadow_fog 桥接；主题曲已迁 RECORDS 独立声道不被殃及）→
 * 192 击杀 + 渐黑 → 194.5 收尾（还原一切 + 奖励 + 写标记）。</p>
 */
@Mod.EventBusSubscriber(modid = Etbw2Narrative.MOD_ID)
public final class QueenBeeCutsceneHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    /** 每个存档只播一次的标记（主世界 persistentData）。 */
    public static final String PLOT_FLAG = "etbw2.plot1cg_played";

    /** 2.6.4：开播前等待寻村后台结果的上限（tick）——超时按「无村庄」降级，绝不长等。 */
    private static final int VILLAGE_WAIT_MAX_TICKS = 40;

    @Nullable
    private static ActiveCutscene current;
    /** 2.7.4：无敌闸门「吸收致命伤」日志节流（≥5s 一条，避免战斗中刷屏）。 */
    private static long lastGateLogMs;

    /**
     * 2.3.8：渊影巨魔跨维度召唤实景段（157.380~169.073s）总开关——代码级强制关闭。
     * 用户定案：这段没有巨魔特写需求、末尾那段已不需要，先整段关闭；字幕 #39/#40 照常播，
     * 客户端镜头自动降级为剧情构图/蜂后特写，不留黑屏空白。配置文件的 trollboss.enabled
     * 对老存档无效（Forge 默认值只对新配置生效），故用本常量统一门控，改回 false 即可恢复。
     */
    private static final boolean TROLL_SEGMENT_DISABLED = true;

    /** 一次进行中的演出（同一时刻最多一场）。 */
    private static final class ActiveCutscene {
        final ServerPlayer player;
        final Mob boss;
        final ServerLevel level;
        final long savedDayTime;
        final boolean savedDaylight;
        /** 村庄方向（水平单位向量，玩家-蜂后轴线的垂直方向，按 BOSS UUID 确定左右）。 */
        final Vec3 villageDir;
        float bossSavedYaw;
        float bossSavedPitch;
        int tick;
        boolean killing;
        boolean finished;
        @Nullable VillageStage.Snapshot village;
        @Nullable ShadowFogBridge.ShadowSession shadowSession;
        boolean timeOverridden;
        /** 65s 正午预置是否已执行（一次性；≥ 门槛防服务端卡顿丢节点）。 */
        boolean noonPreset;
        /** 78s 暗影之日状态是否已激活（一次性；≥ 门槛防服务端卡顿丢节点）。 */
        boolean shadowSunActivated;
        /** 变异特写：演示村民 AI 禁用 + 面朝锁定是否已执行（一次性；≥ 门槛防丢节点）。 */
        boolean villagerLocked;
        /** 变异特写：强制替换为暗影村民是否已执行（一次性；≥ 门槛防丢节点）。 */
        boolean mutated;
        /** 发送给客户端的村庄锚点（XZ，用于暗影之日机位取景）。 */
        Vec3 villageAnchor = Vec3.ZERO;
        /** 是否启用村庄舞台（配置开启 且 找到真实村庄）。 */
        boolean villageEnabled;
        /** 找到的最近村庄中心（地表）。 */
        @Nullable Vec3 villageCenter;
        /** 演示村民实体 id（生成后赋值；变异后更新为暗影村民 id）。 */
        int villagerEntityId = -1;
        /** 玩家/蜂后演出前原始位置与朝向（收尾还原用）。 */
        Vec3 playerSavedPos;
        Vec3 bossSavedPos;
        float playerSavedYaw, playerSavedPitch;
        /** 玩家演出前免伤状态（演出期间置 true，收尾还原）。 */
        boolean playerInvulnSaved;
        // —— 2.2.7 水体触发保护（用户定案）——
        /** 触发点本体在水中（水下触发）：演出期间氧气逐 tick 补满；结束还原改传液面顶端。 */
        boolean triggeredInWater;
        /** 触发柱地表为液体（海面/湖面/熔岩面触发）：演出期间玩家入水时同样补氧气。 */
        boolean triggeredOverWater;
        /** 预布置阶段计时（达到阈值后发送正式 Start）。 */
        int preloadTicks;
        /** 是否已发送正式 Start（进入时间轴）。 */
        boolean started;
        /** 相机盔甲架实体 id（客户端 setCameraEntity 用）。 */
        int cameraEntityId = -1;
        final CutsceneCameraRig camera = new CutsceneCameraRig();
        // —— v1.5.7 远端村庄舞台：玩家不传送，村庄区块/演示村民经投递器下发 ——
        @Nullable CinematicRelay villageRelay;
        /** 村庄舞台（演示村民）是否已生成（区块加载后）。 */
        boolean villageStaged;
        /** 村庄投递是否已开始（镜头切往村庄时刻）。 */
        boolean villageStreamed;
        /** ENTER 后延迟重发村民 spawn 包的时间点（秒；-1 = 已完成/未启用）。
         *  实测根因：spawn 包在客户端村庄区块编译前到达时实体被渲染循环跳过
         *  （LevelRenderer isChunkCompiled 检查），区块编译后也不会补渲染——
         *  必须等玩家传送到位、客户端编译完成（~6s）后重发 spawn 包。 */
        double villagerResyncAt = -1;
        /** 村庄投递是否已归还（变异特写结束后切回玩家视野）。 */
        boolean villageRestored;
        /** 2.2.7 第 27 轮：蜂后对话特写段是否已回传触发点（一次性；≥ 门槛防丢节点）。 */
        boolean queenDialogueReturned;
        /** 回传触发点后再补发一次 7×7 地形的时间点（秒；-1 = 已完成/未启用）。 */
        double queenTerrainResendAt = -1;

        // —— 2.6.5：影子会话布置标志（森林前瞻 / 村庄远程，与竞技场搜索解耦）——
        /** 森林前瞻影子会话是否已布置（t≈0.3 一次性）。 */
        boolean forestSessionArmed;
        /** 村庄远程影子会话是否已布置（t≈55s 一次性）。 */
        boolean villageSessionArmed;

        // —— 2.2.7 地形渲染修复：村庄实景段的真实传送（plot4 范式）——
        /** 玩家当前是否已真实传送到村庄（away 期间不得按触发点钉位 / 强制面向）。 */
        boolean villagePlayerAway;
        /** 本次实景段使用的村庄地表锚点（脚底 Y；日志与收尾用）。 */
        @Nullable Vec3 villageSceneAnchor;
        /**
         * 玩家离开触发点后，蜂后所在区块会因无玩家而卸载 → 强制加载保活；
         * 否则收尾前的「BOSS 丢失」检测会误判为异常中止。回传后归还。
         */
        final List<ChunkPos> bossForced = new ArrayList<>();
        /** 2.2.7 安全点保护：触发点（玩家出发点）3×3，开局即保活，finish 统一释放。 */
        final java.util.Set<net.minecraft.world.level.ChunkPos> guardedChunks = new java.util.HashSet<>();

        // —— v1.8.7：墙钟时间轴与节点一次性标志 ——
        /** 演出墙钟锚点（首个演出 tick 时刻）：服务端 tick 在弱设备卡顿时严重滞后，
         *  tick 计数使所有节点晚于客户端真实时间触发；客户端 elapsedSeconds 本就是墙钟。 */
        long startWallMs;

        // —— 2.3.0：客户端权威演出时钟（替代墙钟，暂停/切后台不偷跑）——
        /** 客户端上报的演出进度（秒）；负值 = 尚未收到（走墙钟兜底）。单调取最大值。 */
        double clientClockSec = -1.0;
        /** 最近一次上报距离上次递增的墙钟纳秒，仅用于日志诊断，不参与节点判定。 */
        long lastClientClockWallNs = 0L;

        /** DEATH / RESTORE / VILLAGE_PLACE 节点一次性标志（墙钟下不再用 tick 精确相等）。 */
        boolean deathTriggered;
        boolean restoreDone;
        boolean villagePlaced;

        // —— v1.6.0 紫水晶巨蟹彩蛋段；v2.2.7 改实景：真实传送进 cataclysm amethyst_nest 巢穴，
        //    对场景内真实巨蟹实体拍摄（用户定案：不用演示实体）——
        /** 是否启用紫水晶巨蟹彩蛋段（配置开启 且 世界中存在 cataclysm:amethyst_nest 结构）。 */
        boolean amethystEnabled;
        /** 找到的紫水晶巨蟹巢穴结构点（xz + y=0；实景传送目标区）。 */
        @Nullable Vec3 amethystAnchor;
        /** 巨蟹实体 id（布置后赋值；实景段结束后回收并置 -1）。 */
        int crabEntityId = -1;
        /** 巨蟹是否已布置（巢穴区块加载完 + 巨蟹就位）。 */
        boolean amethystStaged;
        /** 巨蟹是本模组为演出生成的（true=收尾时回收）还是巢穴内自然生成的（保留原样）。 */
        boolean crabSpawned;
        /** 巨蟹（与玩家）实景锚点：巢穴内地面点（含 Y）。 */
        @Nullable Vec3 crabSpot;
        /** 玩家当前是否已真实传送进巢穴（away 期间不按触发点钉位 / 强制面向）。 */
        boolean crabPlayerAway;
        /** 实景段是否已结束（祝福语句传回触发点；幂等守卫）。 */
        boolean crabSceneLeft;
        /**
         * 巢穴投递器：强制加载巢穴区块（保活 + 巨蟹 AI tick）+ 巨蟹手动同步
         * （实测原版跟踪对预传送实体不可靠，与村庄演示村民同款双保险）；
         * passthrough 模式——玩家真实传送后地形由原版流送接管。
         */
        @Nullable CinematicRelay crabRelay;

        // —— 2.2.8：凋零骷髅司令官引导段（shadowlands:wither_skeleton_commander，软依赖）——
        /** 司令官舞台快照（环形落点 / 全海域临时平台 / 实体 id）；段末或收尾回收。 */
        @Nullable WitherCommanderStage.Snapshot commander;
        /** 司令官是否已布置（一次性；≥ 门槛防丢节点）。 */
        boolean commanderStaged;
        /** 司令官是否已清理（一次性；156.610s 或收尾，幂等守卫）。 */
        boolean commanderCleared;

        // —— 2.2.8 第 2 轮：渊影巨魔跨维度召唤段（shadow_forest · 暗影竞技场 · 渊影祭坛）——
        /** 竞技场舞台快照（shadow_forest 维度 / 祭坛 / 站位 / 演示 BOSS）；预布置期定位，段末回收。 */
        @Nullable ShadowArenaStage.Snapshot arena;
        /** 竞技场是否已在预布置期定位（一次性；成功与否都不重试）。 */
        boolean arenaLocated;
        /** 是否已跨维度传送进竞技场并召唤 BOSS（一次性）。 */
        boolean trollEntered;
        /** 是否已从竞技场传回主世界触发点并回收 BOSS（一次性；幂等守卫）。 */
        boolean trollLeft;
        /** 玩家当前是否在 shadow_forest 竞技场（away 期间不按触发点钉位/面向/中止判定）。 */
        boolean trollPlayerAway;

        // —— 2.2.8 第九轮：11.060~20.160s 暗影森林前瞻段（临时竞技场高空全貌，非玩家出境）——
        /** 是否已进入森林前瞻段（11.060s 传送进 shadow_forest，一次性）。 */
        boolean forestEntered;
        /** 是否已从森林前瞻段传回主世界（20.160s，一次性；幂等守卫）。 */
        boolean forestReturned;
        /** 玩家当前是否在森林前瞻段（away 期间不按触发点钉位/面向/中止判定）。 */
        boolean forestPlayerAway;
        /** pre20：影子森林渲染会话是否已启动（玩家不传送，仅客户端渲染切影子世界）。 */
        boolean shadowForestRunning;
        /** pre20：竞技场现成结构搜索进行中（预布置期分帧驱动；完成消费后置 false）。 */
        boolean arenaSearchPending;
        /** pre20：搜索已推进的 tick 数（超 SEARCH_MAX_TICKS 直接降级生成，防黑屏期久等）。 */
        int arenaSearchTicks;
        /** 2.6.4：寻村后台线程结果（开播前消费完成；不再有黑屏预布置与加载屏）。 */
        @Nullable java.util.concurrent.CompletableFuture<Vec3> villageFuture;
        /** 2.6.4：巨蟹巢穴结构后台搜索结果（时间轴内随时消费，175s 前完成即可）。 */
        @Nullable java.util.concurrent.CompletableFuture<Vec3> amethystFuture;
        /** 2.6.4：巨魔段影子会话是否已布置（123.0s，一次性）。 */
        boolean trollSessionArmed;
        /** 2.6.4：影子世界演示 BOSS 的实体 id（客户端副本回收用；-1 = 未召唤）。 */
        int trollBossId = -1;
        /** 2.6.0：影子世界会话是否已提前布置（预注入模式，森林段揭幕时刻只发 ENGAGE）。 */
        boolean shadowSessionArmed;

        // —— 2.2.8_pre2：预布置期暗影森林维度预热往返 ——
        /** 预热阶段：0=未开始（需 warmth-enabled 且 arena 就绪才触发）, 1=已进 shadow 等客户端就绪, 2=完成/跳过。 */
        int warmPhase;
        /** 本次预热的 token（防上一场迟到回报串场）。 */
        int warmToken;
        /** 预热等待开始的服务端 tick（超时兜底）。 */
        int warmWaitTick;
        /** 客户端是否已回报预热就绪（enqueueWork 主线程置位，tick 消费）。 */
        boolean warmReadyReport;

        // —— 2.2.8_pre8：跨维度客户端主导传送（照抄 etbw4 build 14009 握手）——
        /** 本场跨维度握手 token（防串场）；startCutscene 生成。 */
        int warpToken;
        /** 已挂幕的阶段位掩码（bit by STAGE_*，防每 tick 重发 ENGAGE）。 */
        int warpArmMask;
        /** 当前挂幕、等待客户端 C2S 请求的阶段（0=无）；收到请求/超时后清零。 */
        int warpPendingStage;
        /** 挂幕时刻（System.currentTimeMillis），请求 15s 超时兜底锚点。 */
        long warpPendingSinceMs;

        ActiveCutscene(ServerPlayer player, Mob boss, ServerLevel level, Vec3 villageDir,
                       long savedDayTime, boolean savedDaylight, float bossYaw, float bossPitch, int dist) {
            this.player = player;
            this.boss = boss;
            this.level = level;
            this.villageDir = villageDir;
            this.savedDayTime = savedDayTime;
            this.savedDaylight = savedDaylight;
            this.bossSavedYaw = bossYaw;
            this.bossSavedPitch = bossPitch;
        }
    }

    private QueenBeeCutsceneHandler() {
    }

    // ==================== 触发：致死伤拦截 ====================

    @SubscribeEvent
    public static void onLivingHurt(LivingHurtEvent event) {
        if (event.getEntity().level().isClientSide()) {
            return;
        }
        net.minecraft.world.entity.LivingEntity entity = event.getEntity();

        // 演出中：冻结的蜂后免伤（击杀流程除外）
        if (current != null && entity == current.boss && !current.killing) {
            event.setCanceled(true);
            return;
        }
        // 演出中：其他蜂后按普通死亡处理（同一时刻只有一场演出）
        if (current != null) {
            return;
        }
        if (!CutsceneConfig.ENABLED.get()) {
            return;
        }
        if (!isQueenBee(entity) || !(entity instanceof Mob boss)) {
            return;
        }
        // 每存档只播一次
        if (entity.level().getServer() == null
                || Plot1cgState.get(entity.level().getServer()).isPlayed()) {
            return;
        }
        // 2.7.4 战斗期静默预载：蜂后受任何伤害（含非玩家）都刷新 60s 无伤害计时
        if (entity.level() instanceof ServerLevel gateLvl) {
            Plot1PreloadGate.noteBossHurt(entity, gateLvl);
        }
        // 仅玩家造成的致死伤触发
        DamageSource source = event.getSource();
        Entity attacker = source.getEntity();
        if (!(attacker instanceof ServerPlayer player)) {
            return;
        }
        // 2.7.4 战斗驱动：玩家正在打蜂后 → 确保后台静默预载已启动（闸门空闲时），
        // 预载进行中蜂后无敌（见下方闸门），完成后下一记致命伤直接无缝开播
        if (current == null && entity.level() instanceof ServerLevel preLvl) {
            Plot1PreloadGate.ensurePreload(player, boss, preLvl);
        }
        // 致死判定（LivingHurtEvent：health 为受伤前值，amount 为护甲后伤害）
        if (entity.getHealth() - event.getAmount() > 0.0F) {
            return;
        }
        // 2.3.8 修复「作弊秒杀不触发」：致命伤一律直接开播，不再「预载未完成就吸收、等下一击」。
        // 实测日志铁证：致命伤被闸门吸收后（boss stays at 99.18 HP），2ms 内 boss 经另一条
        // 伤害途径死亡 → LivingDeathEvent → Plot1PreloadGate.onBossDeath → 预载被清空 →
        // 演出永远等不到「下一记致命伤」，彻底卡死。作弊一击秒杀 / 高伤连击时尤其必现。
        // 新策略：致命伤到达即拦截开播；预载已就绪则成果直接服务演出，未就绪也无妨——
        // 开播 CG 的 begin 会自行 arm 补余量（Plot1Preloader 的 fail-open 本就不该无限期
        // 拦着玩家）。这样「击杀蜂后 → 立即开播」稳定触发，同时保留战斗期静默预载的无缝收益。
        if (!(entity.level() instanceof ServerLevel level)) {
            return;
        }
        event.setCanceled(true);
        Plot1PreloadGate.deactivate("lethal hit -> cutscene started");
        startCutscene(player, boss, level);
    }

    // ==================== 开始 ====================

    private static void startCutscene(ServerPlayer player, Mob boss, ServerLevel level) {
        try {
            // 村庄方向：玩家-蜂后轴线的垂直方向（按 BOSS UUID 奇偶定左右，确定性）
            Vec3 axis = new Vec3(player.getX() - boss.getX(), 0, player.getZ() - boss.getZ());
            if (axis.lengthSqr() < 1.0E-4) {
                axis = new Vec3(1, 0, 0);
            }
            axis = axis.normalize();
            Vec3 perp = new Vec3(-axis.z, 0, axis.x);
            boolean flip = (boss.getUUID().getLeastSignificantBits() & 1) == 0;
            Vec3 villageDir = flip ? perp : perp.scale(-1);

            // 保存玩家 / 蜂后原始位置与朝向（收尾还原）
            // 2.2.7 用户定案：玩家本体<b>绝不因落地修复被传送</b>（创造可无限飞、生存有
            // 无敌+氧气兜底）——空中/水上触发的画面问题改由客户端<b>偏移渲染锚点</b>解决
            // （见 CutsceneClient.offsetRenderAnchor，只动机位不动人）。
            // 地下触发同理不传送（洞穴实景直接沿用）。
            Vec3 playerSaved = new Vec3(player.getX(), player.getY(), player.getZ());
            float pYaw = player.getYRot(), pPitch = player.getXRot();
            Vec3 bossSaved = new Vec3(boss.getX(), boss.getY(), boss.getZ());
            float bYaw = boss.getYRot(), bPitch = boss.getXRot();

            // 2.4.0 用户定案：蜂后在整个「濒死对话」剧情期间必须保持存活姿态站着说话，
            // 直到主题曲结尾 DEATH 节点由 killBoss() 统一真实补杀（掉落/经验正常）。
            // 击杀瞬间那一记致命伤虽被 onLivingHurt setCanceled 拦截，但客户端可能已收到
            // 伤害包播放倒地动作；这里无条件把血量钉到「存活但濒死」的 1 点并清死亡标记，
            // 演出期间 boss 免伤（上方 onLivingHurt 拦截 + 看门狗只看 isRemoved），
            // 杜绝「先倒下卡住、等一会才进演出」的观感。
            if (!boss.isRemoved()) {
                if (!(boss.getHealth() > 0.0F)) {
                    boss.setHealth(1.0F);
                }
                // 濒死对话血量：钉到 1 点，视觉上是受过重伤但仍站立存活。
                boss.setHealth(Math.min(boss.getHealth(), 1.0F));
            }
            // 冻结蜂后 AI（击杀瞬间立即冻结，杜绝死亡动画/游走/攻击）
            boss.setNoAi(true);
            boss.setSilent(true);
            boss.setTarget(null);
            boss.getNavigation().stop();
            boss.setDeltaMovement(Vec3.ZERO);
            boss.setHealth(1.0F);

            // 保存时间状态
            long savedDayTime = level.getDayTime();
            boolean savedDaylight = level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT);

            // —— 2.6.4（用户定案）：取消「剧情加载中」——不再发 PreloadPacket，
            // 演出在致死一击后立刻开演（仅等寻村后台线程结果 ≤2s，见 onServerTick 开播门）。
            // 寻村 / 寻巢穴等重活全部转后台线程，竞技场搜索本就分帧后台推进，
            // 各就绪门控改挂在时间轴对应节点上（70.56s 村庄 / 11.06s 森林前瞻 / 123s 巨魔段），
            // 预载与对白并行，不占剧情时间。区块加载用票证（原版区块系统在工作线程异步生成）。

            int dist = CutsceneConfig.VILLAGE_DISTANCE.get();
            boolean villageEnabled = CutsceneConfig.VILLAGE_ENABLED.get();
            // 兜底锚点：寻村失败时按旧口径下发（蜂后侧向 dist 格），客户端仅作机位取景基准
            Vec3 packetVillage = new Vec3(boss.getX() + villageDir.x * dist, 0, boss.getZ() + villageDir.z * dist);

            current = new ActiveCutscene(player, boss, level, villageDir,
                    savedDayTime, savedDaylight, boss.getYRot(), boss.getXRot(), dist);
            current.villageEnabled = villageEnabled;
            current.villageCenter = null;
            current.villageAnchor = packetVillage;
            current.playerSavedPos = playerSaved;
            current.playerSavedYaw = pYaw;
            current.playerSavedPitch = pPitch;
            // pre21：登记触发点快照——登出中止会清空会话，但写 NBT 在其后发生，
            // 需靠这份跨会话快照让存档回原位（单人游戏 mixin 此前还在 server 数组未生效）。
            SaveRestoreBridge.noteOrigin(player,
                    new SaveRestoreBridge.SaveOrigin(playerSaved, pYaw, pPitch, level.dimension()));
            current.bossSavedPos = bossSaved;
            current.bossSavedYaw = bYaw;
            current.bossSavedPitch = bPitch;
            // 2.2.7 安全点保护（plot4 范式，用户定案）：触发点 3×3 开局即强制加载，
            // 与蜂后 3×3、村庄 7×7 一起保持到 finishCutscene（正式结束/跳过/中止）统一清理。
            CutsceneChunkGuard.forceAround(level, playerSaved, 1, current.guardedChunks);

            // —— 2.6.4：重活后台化（取代原黑屏预布置）——
            // [1] 寻村（原 v1.5.2 同步搜索 → 后台线程）：结果在开播门消费（≤2s），
            //     成功时即时构造村庄投递器（passthrough，7×7 服务端预生成）。
            // [2] 巨蟹巢穴搜索（原 ≤6s 受限同步搜索 → 后台线程）：时间轴内随时消费（175s 前即可）。
            // 2.4.0 场景查找前移：优先取走「进范围时已启动」的寻村/寻巢穴后台任务——
            // 正常击杀时它们早已算完，开播零等待、一击即开播；只有作弊式一击秒杀
            //（未经过进范围预载）缓存为空，才在此现查，边等边载（用户认可的无所谓情形）。
            java.util.concurrent.CompletableFuture<Vec3> preVillage = Plot1PreloadGate.takeVillageFuture();
            if (villageEnabled) {
                if (preVillage != null) {
                    current.villageFuture = preVillage;
                    LOGGER.info("[plot1cg] village search reused from pre-find (zero wait)");
                } else {
                    final ServerLevel lvlForSearch = level;
                    final Vec3 seedForVillage = boss.position();
                    current.villageFuture = java.util.concurrent.CompletableFuture.supplyAsync(
                            () -> VillageStage.findNearestVillage(lvlForSearch, seedForVillage),
                            net.minecraft.Util.backgroundExecutor());
                }
            }
            java.util.concurrent.CompletableFuture<Vec3> preAmethyst = Plot1PreloadGate.takeAmethystFuture();
            if (CutsceneConfig.AMETHYST_ENABLED.get()) {
                if (preAmethyst != null) {
                    current.amethystFuture = preAmethyst;
                    LOGGER.info("[plot1cg] amethyst search reused from pre-find (zero wait)");
                } else {
                    final ServerLevel lvlForSearch = level;
                    final Vec3 seedForCrab = playerSaved;
                    current.amethystFuture = java.util.concurrent.CompletableFuture.supplyAsync(
                            () -> Plot2Sites.findStructureLimited(lvlForSearch,
                                    new ResourceLocation("cataclysm", "amethyst_nest"), seedForCrab),
                            net.minecraft.Util.backgroundExecutor());
                }
            }
            // [3] 竞技场分帧搜索照旧启动（后台网格扫描，不卡主线程）；消费移入时间轴
            //     （森林前瞻段 11.06s 与巨魔段 123s 按就绪状态揭幕，不再阻塞开播）。
            if (!TROLL_SEGMENT_DISABLED && CutsceneConfig.TROLL_BOSS_ENABLED.get()) {
                MinecraftServer server = level.getServer();
                if (server != null) {
                    current.arenaSearchPending = ShadowArenaStage.startSearch(server, playerSaved);
                    current.arenaSearchTicks = 0;
                    current.arenaLocated = false;
                }
            }

            // 演出期间玩家免伤（防止被村庄 / 暗影之日生物误伤导致异常中止）
            current.playerInvulnSaved = player.isInvulnerable();
            player.setInvulnerable(true);

            // —— 2.2.7 水体触发保护（用户定案）：空中/水上/水下触发一律不传送玩家 ——
            // 水上触发：无敌（防坠水/摔落）+ 入水即补氧气（不消耗），不需要找陆地；
            // 水下触发：同上，且结束还原改传液面顶端（不留在海底）。
            // 创造模式本就不掉氧/不摔伤，补氧气为幂等空转，统一走同一逻辑无副作用。
            current.triggeredInWater = CutscenePlayerPin.isUnderwater(level, playerSaved);
            current.triggeredOverWater = CutscenePlayerPin.isOverWater(level, playerSaved);
            if (current.triggeredInWater || current.triggeredOverWater) {
                LOGGER.info("[plot1cg] trigger point {} inWater={} overWater={} — player stays put (invuln + oxygen refresh), restore target = {}",
                        playerSaved, current.triggeredInWater, current.triggeredOverWater,
                        current.triggeredInWater ? "liquid surface" : "trigger point");
            }

            // —— 2.6.4：紫水晶巨蟹巢穴搜索已转后台线程（见上方重活后台化），
            // 结果由 consumeAmethystFuture 在时间轴内消费（175s 前完成即可，不阻塞开播）。

            // —— 2.2.8 第 2 轮：竞技场定位启动（见上方重活后台化 [3]）——

            // 服务端相机装置（隐形盔甲架），生成于玩家眼位（玩家原地，正常跟踪）
            int cameraId = current.camera.spawn(level, player);
            current.cameraEntityId = cameraId;

            // 玩家面朝蜂后：同位置 6 参传送把旋转同步到客户端（坐标不变）
            try {
                player.teleportTo(level, player.getX(), player.getY(), player.getZ(),
                        player.getYRot(), 0.0F);
            } catch (Throwable ignored) {
            }

            // —— 2.2.8_pre8：跨维度客户端主导传送握手 token（森林前瞻段回程仍用）——
            current.warpToken = (int) (System.currentTimeMillis() & 0x7FFFFFFF);
            current.warpArmMask = 0;
            current.warpPendingStage = 0;
            current.warpPendingSinceMs = 0L;

            // —— 2.6.4：维度预热往返废除（无黑屏期可藏，也无维度切换需要预热——
            // 影子会话不换维度，Begin/区块流送/ENGAGE 全部静默发生在演出对白期间）。
            current.warmPhase = 2;

            // 2.4.0：击杀瞬间立即开播——场景已在进范围阶段预载/预查找完毕，无需再等下一 tick
            //的开播门。就地消费已缓存的寻村/寻巢穴结果并发送 StartPacket，客户端当 tick 即锁输入、
            //起运镜、播主题曲，杜绝「击杀瞬间还能操作、蜂后倒下卡住、等一会才进演出」的空窗。
            // 作弊秒杀（未预载）时 future 可能未完成：consume 非阻塞跳过，用兜底锚点先开播，
            // 结果在时间轴内由下方 onServerTick 的 consume 兜底补做（用户认可的无所谓情形）。
            current.tick = 0;
            current.preloadTicks = 0;
            current.startWallMs = System.currentTimeMillis();
            current.started = true;
            consumeVillageFuture(current);
            consumeAmethystFuture(current);
            NarrativePackets.INSTANCE.send(
                    net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> current.player),
                    new CutsceneStartPacket(current.boss.getId(), current.cameraEntityId,
                            CutsceneConfig.MUSIC_SUPPRESS_SECONDS.get(),
                            current.villageEnabled, current.villageAnchor.x, current.villageAnchor.z));
            LOGGER.info("[plot1cg] cutscene started INSTANTLY on lethal hit (no wait): player={} cameraId={} village={}",
                    player.getName().getString(), cameraId, current.villageEnabled);
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg] failed to start cutscene: {}", t.toString());
            abortCurrent();
        }
    }

    // ==================== 服务端状态机 ====================

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || current == null) {
            return;
        }
        ActiveCutscene cs = current;
        MinecraftServer server = cs.level.getServer();
        if (server == null || !server.isRunning()) {
            return;
        }
        cs.tick++;
        // v1.8.7：墙钟时间轴——首个演出 tick 锚定墙钟，节点按真实秒触发（对齐客户端）。
        if (cs.startWallMs == 0L) {
            cs.startWallMs = System.currentTimeMillis();
        }
        // 2.3.0：优先用客户端权威演出时钟（暂停 / 切后台冻结），单调取 max 防抖动回退；
        // 未收到过上报（旧客户端 / 起始帧）时回退墙钟，保持协议兼容。
        double wallT = (System.currentTimeMillis() - cs.startWallMs) / 1000.0;
        double t = cs.clientClockSec >= 0.0 ? Math.max(cs.clientClockSec, 0.0) : wallT;

        // —— 2.6.5：开播门（瞬时开演版）——
        // 致死一击后<b>立刻</b>开演，不再等任何搜索（2.6.4 的 ≤2s 寻村门实测被服务端线程
        // 冻结放大成 7.2s——原版 ensureStructuresGenerated 首调懒加载 7s，服务端 tick 全停，
        // waited=1 ticks 铁证）。寻村 / 寻巢穴结果由 consumeVillageFuture /
        // consumeAmethystFuture 在时间轴内随时消费；村庄坐标随后经 villagerPacket 下发，
        // 客户端 onVillageVillager 支持中途接收并重建镜头。登录预热已把结构位置缓存的
        // 懒加载藏进世界加载屏，后台搜索毫秒级出结果。
        if (!cs.started) {
            consumeVillageFuture(cs);      // 可能已就绪（预热后搜索毫秒级）；未就绪不等待
            consumeAmethystFuture(cs);
            cs.tick = 0;                   // 重置时间轴，使 t=0 对齐正式开始
            cs.startWallMs = 0L;           // 开播瞬间重新锚定墙钟
            cs.started = true;
            NarrativePackets.INSTANCE.send(
                    net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> cs.player),
                    new CutsceneStartPacket(cs.boss.getId(), cs.cameraEntityId,
                            CutsceneConfig.MUSIC_SUPPRESS_SECONDS.get(),
                            cs.villageEnabled, cs.villageAnchor.x, cs.villageAnchor.z));
            LOGGER.info("[plot1cg] cutscene started instantly (no loading screen, no search gate, village={})",
                    cs.villageEnabled);
            return;
        }

        // —— 2.6.5：森林前瞻影子会话提前布置（与竞技场搜索彻底解耦）——
        // 2.6.4 的布置门挂在 arenaLocated 上：现成竞技场搜索（网格扫描 7.4s）+ 降级同步
        // 生成（72 区块 5s）把布置拖到 t≈11s，ENGAGE 时刻区块只到货 4/169（实机铁证）。
        // 森林前瞻段只拍自然地形，根本不需要竞技场——现在 t≈0.3 就按触发点 XZ 布置影子
        // 会话，区块流送在开场对白期间静默完成，11.06s 揭幕时早已全部就位。
        if (!cs.forestSessionArmed && t >= 0.3) {
            cs.forestSessionArmed = true;
            armShadowForestSession(cs);
        }

        // —— 2.6.4：竞技场现成结构搜索分帧消费（供 123s 巨魔段选址；与森林会话无关）——
        if (!cs.arenaLocated) {
            boolean searchDone = !cs.arenaSearchPending;
            if (cs.arenaSearchPending) {
                cs.arenaSearchTicks++;
                searchDone = ShadowArenaStage.searchTick();
                if (!searchDone && cs.arenaSearchTicks >= 600) {
                    // 搜索超时（30s）：放弃搜索直接降级生成。
                    LOGGER.warn("[plot1cg] arena search timed out after {} ticks — falling back to generation",
                            cs.arenaSearchTicks);
                    searchDone = true;
                }
            }
            if (searchDone) {
                cs.arena = ShadowArenaStage.stageFromSearch(server, cs.playerSavedPos);
                cs.arenaLocated = true;
                LOGGER.info("[plot1cg] arena located (t={}s, arena={}) — for troll segment staging",
                        String.format("%.1f", t), cs.arena != null);
            }
        }
        // 2.6.5：原「森林前瞻段超窗跳过」已删除——森林段现在与竞技场搜索完全解耦
        //（会话 t≈0.3 即布置），不再存在「搜索未完成被迫跳段」的路径。

        // —— 2.2.7 地形渲染修复：村庄实景段 = 真实传送玩家 + 相机锚点（plot4 范式）——
        // 旧 CinematicRelay.startStream() 只下发 SetChunkCacheCenter（改客户端两个 int），
        // 不会让 LevelRenderer / ViewArea 按远端相机重建渲染网格：日志 pending=0 只能证明
        // 区块包发完，不能证明方块进入渲染视锥 → 实测村庄整片纯紫虚空、村民悬空。
        // 改为真实传送：原版区块流送跟随服务端玩家位置，客户端渲染网格按玩家附近重建。
        // 66s 紫日仰拍镜头朝天看，触发点地形被挤出缓存几乎不可见，村庄获得 ~20s 下发提前量。
        if (!cs.villageRestored) {
            // —— 2.6.4：村庄投递就绪后随时生成演示村民（原预布置期逻辑移入时间轴）——
            // relay 手动同步（AddEntity + 逐 tick 位置/朝向跟随）与原版跟踪双保险，
            // 弱设备实测原版跟踪不把村民下发到客户端，手动同步稳定可见。
            if (cs.villageEnabled && !cs.villageStaged && cs.villageRelay != null
                    && cs.villageRelay.chunksLoaded()) {
                cs.village = VillageStage.stageVillage(cs.level, toBlockPos(cs.villageCenter), cs.player);
                if (cs.village != null) {
                    cs.villagerEntityId = cs.village.demoVillagerId;
                    Entity v = cs.level.getEntity(cs.villagerEntityId);
                    if (v != null) {
                        cs.villageRelay.track(v);
                        // 村民刚生成即可回传机位包（镜头切到村庄前客户端就有取景数据）
                        NarrativePackets.INSTANCE.send(
                                net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> cs.player),
                                VillageStage.villagerPacket(cs.village, cs.villagerEntityId,
                                        cs.village.spawnPos.x, cs.village.spawnPos.y, cs.village.spawnPos.z,
                                        "minecraft:villager",
                                        cs.village.villageCenter.x, cs.village.villageCenter.z));
                    }
                }
                cs.villageStaged = cs.village != null;
                LOGGER.info("[plot1cg] village staged (t={}s, villager={})",
                        String.format("%.1f", t), cs.villagerEntityId);
            }
            if (cs.villageRelay != null) {
                cs.villageRelay.tick();   // passthrough 下仅实体同步空转
            }
            // —— 2.6.5：村庄远程影子会话提前布置（t≥55s，揭幕 70.56s 前留 15s 区块流送）——
            // 以 minecraft:overworld 维度 + 村庄中心建影子会话（camMode=3 相机透传），
            // 村庄区块在后续对白期间静默注入客户端影子世界，揭幕瞬间已是成品村庄。
            // 玩家全程留在触发点：蜂后始终在实体跟踪半径内，看门狗绝不误杀
            //（2.6.4 实测铁证：真实传送后 0.15s「boss lost on client」误中止整场）。
            if (!cs.villageSessionArmed && cs.villageEnabled && cs.village != null
                    && t >= CutsceneTimeline.VILLAGE_STREAM_START - 15.0) {
                cs.villageSessionArmed = true;
                armVillageShadowSession(cs);
            }

            // 70.56s 进入村庄实景段：等投递区块就绪（预载与对白并行，通常早已就绪）；
            // 兜底 +12s 强制进入（区块生成异常时也不无限等，原版流送接管兜底）。
            boolean villageReady = !cs.villageEnabled
                    || (cs.villageStaged && cs.villageRelay != null && cs.villageRelay.chunksLoaded());
            if (!cs.villageStreamed && t >= CutsceneTimeline.VILLAGE_STREAM_START
                    && (villageReady || t >= CutsceneTimeline.VILLAGE_STREAM_START + 12.0)) {
                cs.villageStreamed = true;
                if (ShadowWorldServer.isRunning()) {
                    enterVillageScene(cs);
                } else {
                    // 会话未就绪（布置失败/被中止）：跳过影子揭幕，镜头留在蜂后对话取景，
                    // 绝不回退旧真实传送（那会触发看门狗误杀）。段落时间轴照常推进。
                    LOGGER.warn("[plot1cg] village shadow session unavailable — remote ENTER skipped, camera stays on queen");
                }
                // 村庄影子副本建立后给客户端 ~3s 完成网格编译，随后开始周期重发。
                cs.villagerResyncAt = t + 3.0;
            }
            // 2.2.7 第 26 轮：不再只赌「固定 6 秒一次」。原版 LevelRenderer 对「区块编译前
            // 注入」的实体永不补渲染，弱设备实测落后 40 tick，单次 resync 常常仍落在编译
            // 完成前，之后再不重发 → 村民整段不可见（用户「替换后没任何变化」的技术根因）。
            // 现从 ENTER 后到村民镜头窗结束，每 1.5s 重发一次 spawn 包；变异换 id 后
            // cs.villagerEntityId 已指向暗影村民，track 过的新实体同样会被周期重发。
            if (cs.villagerResyncAt > 0 && t >= cs.villagerResyncAt) {
                Entity demoVillager = cs.villagerEntityId >= 0 ? cs.level.getEntity(cs.villagerEntityId) : null;
                if (cs.villageRelay != null && demoVillager != null && !demoVillager.isRemoved()) {
                    cs.villageRelay.resync(demoVillager);
                    LOGGER.info("[plot1cg] villager spawn periodic resync (t={}, id={})",
                            String.format("%.1f", t), cs.villagerEntityId);
                }
                cs.villagerResyncAt = (t < CutsceneTimeline.VILLAGE_VILLAGER_SHOT_END + 1.0)
                        ? t + 1.5 : -1.0;
            }
            if (cs.villageRelay != null) {
                cs.villageRelay.tick();   // passthrough 下仅空转（无 tracked 实体、无区块下发）
            }
            // 2.2.7 第 25 轮：取消 t≈104s 的中途回传跳变。
            // 旧逻辑在此把玩家从村庄（实测距触发点 669 格）真实传回触发点，客户端区块缓存
            // 整体重建；弱设备（Mali-G57，实测落后 40 tick）十几秒补不回来，「这些可怜虫」~
            // 「蓝苹果」整段只剩纯紫天空色。更根本的是静态分镜仍按触发点坐标取景，与留在
            // 村庄的玩家不同步，从「但它的每一次出现」起就已经是纯紫。
            // 现改为：玩家留在村庄，静态镜头由客户端 villageShotOffset 平移到村庄锚点，
            // 与玩家同处一片已编译地形；村庄 / 蜂后强制加载区块按用户定案保活到
            // finishCutscene 统一释放。玩家只在正式结束 / 跳过（或巨蟹 LEAVE 切回蜂后特写）
            // 才由 leaveVillageScene / leaveCrabScene 传回触发点。
            if (cs.villageStreamed && t >= CutsceneTimeline.VILLAGE_MUTATION_SHOT_END + 1.0) {
                cs.villageRestored = true;
                LOGGER.info("[plot1cg] village scene HELD — player stays in compiled village until crab/finish (no mid-cutscene teleport)");
            }
        }

        // —— 2.2.7 第 27 轮：回归蜂后对话特写段，玩家与镜头真实传回触发点 ——
        // 字幕 #30~#36（123.380~144.704s）要拍「触发点 + 蜂后 + 玩家」的多机位对话特写。
        // 第 25/26 轮为修纯紫取消了中途回传，玩家从 70.56s 一直留在村庄，静态分镜由
        // villageShotOffset 平移到村庄锚点——而蜂后与玩家本体都在触发点，等于对着村庄一片
        // 空地取景。本节点在村民镜头窗结束（121.6s）后执行：复用 leaveVillageScene 发 LEAVE
        // 包（客户端清 villageShotOffset、恢复玩家渲染）+ 真实传送玩家/相机回触发点 +
        // 补发触发点周边 7×7 地形，使「镜头 / 玩家 / 蜂后」重新同处一片已编译地形。
        // 注意与第 25 轮取消的 104s 回传不同：那次发生在村民变异特写进行中且静态镜头仍按
        // 触发点取景（两者错位 → 纯紫）；本次在村民段完整结束后、且镜头与玩家同步回原点。
        // 保活区块按用户定案不中途释放，仍由 finishCutscene 统一清理。
        if (!cs.queenDialogueReturned && cs.villageStreamed
                && t >= CutsceneTimeline.QUEEN_DIALOGUE_RETURN) {
            cs.queenDialogueReturned = true;
            leaveVillageScene(cs);
            // 弱设备（实测 40 tick behind）兜底：字幕「切记——」起播前再补发一次地形，
            // 缩短客户端区块缓存整体重建的空窗。
            cs.queenTerrainResendAt = t + 1.0;
            LOGGER.info("[plot1cg] queen dialogue — returned to trigger point {} (villageShotOffset cleared)",
                    cs.playerSavedPos);
        }
        if (cs.queenTerrainResendAt > 0 && t >= cs.queenTerrainResendAt) {
            cs.queenTerrainResendAt = -1;
            Vec3 back = cs.playerSavedPos;
            if (back != null) {
                CinematicRelay.pushTerrainAround(cs.player, new ChunkPos(
                        new BlockPos((int) Math.floor(back.x), (int) Math.floor(back.y),
                                (int) Math.floor(back.z))), 3);
                LOGGER.info("[plot1cg] queen dialogue — trigger-point terrain re-pushed (7x7)");
            }
        }

        // —— 2.2.8 凋零骷髅司令官引导段：就近环形落点 → 生成实体 → 客户端下发取景包 ——
        // 玩家此时已在触发点（121.6s 回传），以触发点为圆心朝向玩家触发时 yaw 扫描 20 格内
        // 最远可站陆地；全海域则造 10×10 临时平台。shadowlands 缺失则 stage() 返回 null 优雅跳过。
        if (!cs.commanderStaged && t >= CutsceneTimeline.WITHER_COMMANDER_STAGE) {
            cs.commanderStaged = true;   // 一次性：无论成功与否都不再重试
            Vec3 anchor = cs.playerSavedPos != null ? cs.playerSavedPos : cs.player.position();
            cs.commander = WitherCommanderStage.stage(cs.level, anchor, cs.playerSavedYaw);
            if (cs.commander != null && cs.commander.entityId >= 0 && cs.commander.landing != null) {
                // 保活落点周边 3×3（弱设备防卸载；与触发点保活一起由 finishCutscene 统一释放）
                CutsceneChunkGuard.forceAround(cs.level, cs.commander.landing, 1, cs.guardedChunks);
                Vec3 lp = cs.commander.landing;
                NarrativePackets.INSTANCE.send(
                        net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> cs.player),
                        new WitherCommanderPacket(cs.commander.entityId, lp.x, lp.y, lp.z));
                LOGGER.info("[plot1cg] wither commander guide packet sent (id={}, landing={})",
                        cs.commander.entityId, lp);
            }
        }
        // 引导段结束后回收（拆临时平台 + 丢弃实体）；收尾 finishCutscene 亦有幂等兜底
        if (!cs.commanderCleared && cs.commanderStaged && t >= CutsceneTimeline.WITHER_COMMANDER_CLEAR) {
            cs.commanderCleared = true;
            WitherCommanderStage.restore(cs.commander);
        }

        // —— 2.6.0（2.6.4 调整）：森林前瞻影子会话布置改在竞技场搜索完成的消费点
        // （见上方 onServerTick 开头）；此处只保留揭幕/回程节点 ——
        // pre20：暗影森林前瞻段（11.060~20.160s）：玩家本体全程留在主世界（不传送），
        // 用影子世界渲染 shadow_forest 自然森林，相机在触发点 XZ / shadow 地表 +10 俯瞰。
        if (!cs.forestEntered && !cs.forestReturned
                && t >= CutsceneTimeline.FOREST_DIM_ENTER && t < CutsceneTimeline.FOREST_DIM_LEAVE) {
            cs.forestEntered = true;
            startShadowForest(cs);
        }
        // 回程：段落内 7.9s（绝对 18.96s）挂幕，1.2s 缓慢渐黑 → 9.1s（20.16s）盖满切回主世界。
        if (cs.forestEntered && !cs.forestReturned
                && t >= CutsceneTimeline.FOREST_DIM_ENTER + 7.9) {
            cs.forestReturned = true;
            armWarp(cs, Plot1WarpPacket.STAGE_FOREST_LEAVE, cs.playerSavedPos);
        }

        // —— 2.6.4：渊影巨魔「竞技场远程实拍」段（跨维度真实传送已删除，用户定案）——
        // 123.0s 起预布置：落地竞技场（幂等）+ 影子会话 Begin 预注入竞技场周边区块
        // （画面零影响，区块在对白期间静默流送）。157.380s 揭幕：影子会话 ENGAGE
        // （渲染目标瞬切到 shadow_forest 竞技场）+ 祭坛召唤演示 BOSS + 影子实体下发。
        // 169.073s 收束：discard 演示 BOSS + 影子会话 End（渲染切回真实世界蜂后特写）。
        // 玩家全程不传送、无黑幕、无加载屏。
        if (TROLL_SEGMENT_DISABLED) {
            // 2.3.8：巨魔跨维度召唤段整段关闭（用户定案）——不布置、不召唤、不注入；
            // 字幕照常播，客户端镜头自动降级为剧情构图/蜂后特写，不留黑屏。
            // 三个标记直接置位，避免后续 finishCutscene 的兜底清理误判为「段进行中」。
            cs.trollSessionArmed = true;
            cs.trollEntered = true;
            cs.trollLeft = true;
        } else {
            if (!cs.trollSessionArmed && cs.arenaLocated && cs.arena != null && cs.arena.level != null
                    && t >= CutsceneTimeline.TROLL_SESSION_PREP) {
                cs.trollSessionArmed = true;
                armTrollShadowSession(cs);
            }
            if (!cs.trollEntered && cs.trollSessionArmed
                    && t >= CutsceneTimeline.TROLL_BOSS_SHOT_START) {
                cs.trollEntered = true;
                summonTrollRemote(cs);
            }
            // 镜头窗结束：回收演示 BOSS、影子会话 End（幂等；finishCutscene 亦兜底）。
            if (!cs.trollLeft && cs.trollEntered && t >= CutsceneTimeline.TROLL_DIM_LEAVE) {
                leaveTrollRemote(cs);
            }
        }

        // 请求超时兜底：挂幕后 15s 仍无 C2S 请求（客户端卡死/旧客户端），服务端强制推进。
        // 此时黑幕早已盖满，强推 teleportTo 不会露出加载屏。
        if (cs.warpPendingStage != 0 && System.currentTimeMillis() - cs.warpPendingSinceMs > 15000L) {
            LOGGER.warn("[plot1cg] warp request timeout stage={} \u2014 forcing execute", cs.warpPendingStage);
            executeWarpStage(cs, cs.warpPendingStage, true);
        }

        // —— 异常中止检测 ——
        // 巨魔段 / 森林前瞻段玩家被真实传送到 shadow_forest：away 期间
        // player.serverLevel() != cs.level 属正常，不能据此中止；玩家死亡 / 掉线仍是硬中止。
        if (!cs.player.isAlive() || cs.player.hasDisconnected()
                || (!(cs.trollPlayerAway || cs.forestPlayerAway) && cs.player.serverLevel() != cs.level)) {
            LOGGER.info("[plot1cg] player lost/dead — aborting cutscene");
            abortCurrent();
            return;
        }
        // 2.3.9：plot1 由「击杀蜂后」触发，boss 被引擎判定死亡（一击秒杀 / 高伤连击）
        // 是预期结果，不再是异常丢失。旧看门狗见 !isAlive() 就 abort，导致
        // 「音乐响了、运镜被掐断」（实测 19:03:35 日志铁证）。这里只在中止真正异常：
        // boss 实体被彻底移除且从未走过正常击杀流程（如区块卸载 / 外部强删实体）。
        // 血量<=0 但实体仍在——交给 killBoss() 在主题曲结尾统一真实击杀，演出照常推进。
        if (!cs.killing && t < CutsceneTimeline.DEATH - 2.0
                && cs.boss.isRemoved()) {
            LOGGER.info("[plot1cg] boss entity removed — aborting cutscene");
            abortCurrent();
            return;
        }

        // —— 玩家原地锁定（v1.5.9 兜底）：非实景段把玩家钉在真实出发点（含 Y 高度）——
        // 2.2.7：村庄实景段 / 巨蟹实景段玩家已被真实传送，绝不能按触发点钉回去，
        // 否则每 tick 都会硬传送回原点，把「真实传送 + 原版流送」彻底抵消。
        if (!cs.villagePlayerAway && !cs.crabPlayerAway && !cs.trollPlayerAway && !cs.forestPlayerAway) {
            CutscenePlayerPin.pin(cs.player, cs.playerSavedPos);
        }

        // —— 2.2.7 水体触发保护：入水即补满氧气（不消耗；创造模式幂等空转）——
        // 覆盖「海面触发坠水 / 水下触发钉在水下 / 未来水中镜头临时入水」三种情形，
        // 杜绝「剧情结束氧气耗尽开始掉血」的悲剧。备用水中镜头沿用同一逻辑。
        if ((cs.triggeredInWater || cs.triggeredOverWater) && cs.player.isInWater()) {
            cs.player.setAirSupply(cs.player.getMaxAirSupply());
            cs.player.fallDistance = 0.0F;
        }

        // —— 面向强制：蜂后面对玩家、玩家面对蜂后 ——
        if (cs.boss.isAlive() && !cs.killing && !(cs.trollPlayerAway || cs.forestPlayerAway)) {
            faceTowards(cs.boss, cs.player);
        }
        // 实景段玩家在村庄 / 巢穴 / shadow_forest 竞技场，不要把他强制扭向几百格外的蜂后（相机已分离）。
        if (cs.player.isAlive() && !cs.villagePlayerAway && !cs.crabPlayerAway
                && !cs.trollPlayerAway && !cs.forestPlayerAway
                && t < CutsceneTimeline.RESTORE) {
            faceTowards(cs.player, cs.boss);
        }

        // —— 相机摆位：由客户端 CutsceneCameraController 反射操控（多机位第三人称运镜）——
        // 服务端仅负责生成「相机分离锚点」（隐形盔甲架），不再逐 tick 摆位。

        // —— 定时节点 ——
        // 临时村庄 / 演示村民（v1.5.7：预布置阶段区块就绪后已生成；此处仅作兜底）
        if (!cs.villagePlaced && t >= CutsceneTimeline.VILLAGE_PLACE && cs.villageEnabled) {
            cs.villagePlaced = true;
            if (cs.village == null && cs.villageCenter != null) {
                cs.village = VillageStage.stageVillage(cs.level, toBlockPos(cs.villageCenter), cs.player);
                if (cs.village != null) {
                    cs.villagerEntityId = cs.village.demoVillagerId;
                    // 2.2.7：不再 track —— 实景段玩家真实传送到村民旁，原版自动同步实体。
                    NarrativePackets.INSTANCE.send(
                            net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> cs.player),
                            VillageStage.villagerPacket(cs.village, cs.villagerEntityId,
                                    cs.village.spawnPos.x, cs.village.spawnPos.y, cs.village.spawnPos.z,
                                    "minecraft:villager",
                                    cs.village.villageCenter.x, cs.village.villageCenter.z));
                    LOGGER.info("[plot1cg] demo villager staged (fallback, id={})", cs.villagerEntityId);
                }
            }
        }
        // 镜头切到演示村民的瞬间：禁用其 AI 并锁定面朝方向（变异特写）
        // 2.2.7 第四批：精确 == 改 ≥ + 一次性布尔，服务端卡顿丢 tick 也不会漏触发。
        if (!cs.villagerLocked && t >= CutsceneTimeline.VILLAGE_MUTATION_SHOT_START
                && cs.villagerEntityId >= 0) {
            cs.villagerLocked = true;
            Entity v = cs.level.getEntity(cs.villagerEntityId);
            if (v instanceof Mob mv) {
                // pre22：特写机位按出生点绝对坐标取景——先把村民钉回出生点再锁 AI，
                // 杜绝锁定前游走导致「村民跑到镜头外」。变异换体继承同坐标。
                Vec3 spawn = (cs.village != null) ? cs.village.stagedSpawnPos() : null;
                if (spawn != null && mv.isAlive()) {
                    mv.getNavigation().stop();
                    mv.moveTo(spawn.x, spawn.y, spawn.z, mv.getYRot(), mv.getXRot());
                }
                mv.setNoAi(true);
                // 2.2.7 第 26 轮：锁定为「面朝已校验机位」，不再面朝站在旁边的玩家。
                // 旧逻辑把村民扭向 0.5 格外的玩家，yaw 近似随机，客户端按 yaw 硬推的
                // 机位很容易穿墙 / 被建筑挡住变异特写。
                float yaw = (cs.village != null) ? cs.village.facingYaw()
                        : (float) (Math.atan2(-(cs.player.getX() - v.getX()),
                                cs.player.getZ() - v.getZ()) * 180.0 / Math.PI);
                mv.setYRot(yaw);
                mv.setYHeadRot(yaw);
                mv.setXRot(0.0F);
                LOGGER.info("[plot1cg] demo villager AI disabled + facing locked to validated camera (yaw={})",
                        yaw);
            }
        }
        // 变异句末 2.1 秒：强制变异为暗影村民
        if (!cs.mutated && t >= CutsceneTimeline.VILLAGE_FORCE_MUTATE
                && cs.villagerEntityId >= 0) {
            cs.mutated = true;
            mutateVillager(cs);
        }
        // —— 2.2.7：65.0 节点——shot 5（抬头镜）开始前 1 秒先切【正午 6000 刻】——
        // 太阳升至天顶，镜头切过去就是白日晴空、抬头即见太阳；台词说到「暗影之日」
        // （78s）时星星消失、月亮变紫日，时序合理。≥ 门槛 + 一次性布尔：服务端卡顿
        // 丢 tick 也不会漏触发。显式时间包：RULE_DAYLIGHT=false 后原版周期广播不可靠，
        // 客户端天空需立即对齐 6000 刻（tickDayTime=false = 客户端固定时间不推进）。
        if (!cs.noonPreset && t >= CutsceneTimeline.NOON_PRESET
                && CutsceneConfig.SHADOW_SUN_ENABLED.get()) {
            cs.noonPreset = true;
            long day = cs.savedDayTime / 24000L;
            cs.level.setDayTime(day * 24000L + 6000L);
            cs.level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
            cs.timeOverridden = true;
            try {
                cs.player.connection.send(new ClientboundSetTimePacket(
                        cs.level.getGameTime(), cs.level.getDayTime(), false));
            } catch (Throwable ignored) {
            }
            LOGGER.info("[plot1cg] noon preset at {}s (dayTime=6000, client time packet sent)",
                    CutsceneTimeline.NOON_PRESET);
        }
        // —— 2.2.7：78.0 节点——「暗影之日」台词只切暗影之日状态（紫日 / 雾 / debuff），
        // 不再动时间。主题曲已迁 RECORDS 独立声道，shadow_fog 的 stop(null, MUSIC)
        // 一刀切不再殃及剧情配乐（独立标签机制）。随机事件判定 100% 保留：暗影之日
        // 本身随机到当日时照常激活，无需延迟到剧情后。
        if (!cs.shadowSunActivated && t >= CutsceneTimeline.SHADOW_SUN
                && CutsceneConfig.SHADOW_SUN_ENABLED.get()) {
            cs.shadowSunActivated = true;
            cs.shadowSession = ShadowFogBridge.activate(cs.level);
            LOGGER.info("[plot1cg] Shadow Sun activated at {}s (state only)",
                    CutsceneTimeline.SHADOW_SUN);
        }
        // 过场配乐《暗影启示录》由客户端在 t=0 直接播放（与字幕同步，无需服务端命令）
        if (!cs.deathTriggered && t >= CutsceneTimeline.DEATH) {
            cs.deathTriggered = true;
            killBoss(cs);
        }

        // —— 2.6.4：巨蟹巢穴后台搜索结果随时消费（每 tick 轻量 isDone 检查；
        // 未完成时巨蟹段自然延后，超窗则由 amethystEnabled=false 优雅跳过）——
        consumeAmethystFuture(cs);

        // —— v2.2.7 紫水晶巨蟹实景段：巢穴布置 → 真实传送进洞 → 祝福语传回（用户定案）——
        // 镜头窗 [AMETHYST_SHOT_START, AMETHYST_SHOT_END=187.03 祝福语句] 对场景内真实巨蟹拍摄。
        if (cs.amethystEnabled && !cs.crabSceneLeft) {
            if (!cs.amethystStaged && t >= CutsceneTimeline.AMETHYST_STAGE_START) {
                stageCrabScene(cs);
            }
            if (cs.amethystStaged && !cs.crabPlayerAway && t >= CutsceneTimeline.AMETHYST_SCENE_TELEPORT) {
                enterCrabScene(cs);
            }
            if (cs.crabPlayerAway && t >= CutsceneTimeline.AMETHYST_SHOT_END) {
                leaveCrabScene(cs);
            }
        }

        if (!cs.restoreDone && t >= CutsceneTimeline.RESTORE) {
            cs.restoreDone = true;
            finishCutscene(cs, true);
        }
    }

    // ==================== 击杀 / 收尾 / 中止 ====================

    /** 蜂后真正死亡（主题曲结束 / 跳过）。 */
    private static void killBoss(ActiveCutscene cs) {
        if (cs.killing || !cs.boss.isAlive()) {
            return;
        }
        cs.killing = true;
        cs.boss.setNoAi(false);
        cs.boss.setSilent(false);
        cs.boss.kill();   // 真实死亡：正常掉落与经验，死亡动画由演出相机拍摄
        LOGGER.info("[plot1cg] Queen Bee defeated at song end");
    }

    /** 演示村民 → 暗影村民（shadow_fog:shadow_villager，软依赖；缺失则优雅跳过）。 */
    private static void mutateVillager(ActiveCutscene cs) {
        Entity e = cs.level.getEntity(cs.villagerEntityId);
        if (!(e instanceof Villager) || !e.isAlive()) {
            return;
        }
        int newId = VillageStage.mutateToShadowVillager(cs.level, cs.villagerEntityId);
        if (newId < 0) {
            LOGGER.warn("[plot1cg] shadow_fog:shadow_villager unavailable — forced mutation skipped");
            return;
        }
        cs.villagerEntityId = newId;
        VillageStage.markMutated(cs.village, cs.villagerEntityId);
        // 2.2.7 复核：实测原版跟踪未把新实体同步到客户端（村庄段全程无村民渲染），
        // 与预布置期同口径——把变异出的暗影村民注册进 relay 手动同步（AddEntity +
        // 逐 tick 跟随）；旧村民随 discard 由 relay 发 RemoveEntitiesPacket 清掉。
        if (cs.villageRelay != null) {
            cs.villageRelay.track(cs.level.getEntity(cs.villagerEntityId));
        }
        // 2.2.7 实测修复：客户端镜头锚点（dynamicVillagerPose 的 villagerEntityId）
        // 还停在旧村民 id 上，旧实体移除后镜头退回出生点兜底——若村民曾乱走，
        // 镜头与实体错位表现为「看不到村民」。重发村民信息包，把镜头锚点切到暗影村民。
        Entity shadow = cs.level.getEntity(cs.villagerEntityId);
        if (shadow != null) {
            // 2.2.7 第 26 轮：变异换 id 后机位不变（暗影村民同坐标、同朝向），
            // 仍通过工厂带上绝对机位，避免镜头退回旧的相对取景算法。
            NarrativePackets.INSTANCE.send(
                    net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> cs.player),
                    VillageStage.villagerPacket(cs.village, cs.villagerEntityId,
                            shadow.getX(), shadow.getY(), shadow.getZ(),
                            net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES
                                    .getKey(shadow.getType()).toString(),
                            shadow.getX(), shadow.getZ()));
        }
        LOGGER.info("[plot1cg] demo villager force-mutated into shadow villager (id={})", cs.villagerEntityId);
    }

    // ==================== v2.2.7 紫水晶巨蟹实景段（用户定案：场景内实拍真实巨蟹） ====================

    /**
     * 实景段布置（镜头窗前 6s，{@link CutsceneTimeline#AMETHYST_STAGE_START}）：
     * <ol>
     *   <li>构造巢穴投递器（passthrough）：强制加载巢穴周边 5×5 区块（保活 + 让巨蟹 AI
     *       所在区块进入 entity-ticking），并作为巨蟹手动同步通道；</li>
     *   <li>巢穴区块全部 FULL 后确定巢穴内地面锚点（自上而下找「实心方块 + 上方两格空气」
     *       的洞内地面），优先复用巢穴内<b>自然生成</b>的巨蟹；没有（灾变结构内巨蟹靠怪物
     *       生成周期，实景常常没有）则按同参数生成一只演出巨蟹（NoAI / 无敌 / 静音）；</li>
     *   <li>巨蟹注册进投递器手动同步（实测原版跟踪对预传送实体不可靠，与演示村民同款），
     *       并向客户端下发实体 id 供镜头取景。</li>
     * </ol>
     * 幂等：每 tick 重入直到 {@link #amethystStaged} 置位。
     */
    private static void stageCrabScene(ActiveCutscene cs) {
        if (cs.amethystAnchor == null) {
            return;
        }
        // [1] 投递器（构造即强制加载巢穴区块）
        if (cs.crabRelay == null) {
            BlockPos nest = new BlockPos((int) Math.floor(cs.amethystAnchor.x), 0,
                    (int) Math.floor(cs.amethystAnchor.z));
            cs.crabRelay = new CinematicRelay(cs.player, cs.level, nest, 2);
            cs.crabRelay.begin();
            cs.crabRelay.beginPassthrough();
            LOGGER.info("[plot1cg] crab scene staged — nest chunks force-loading at {}", nest);
            return;   // 区块生成是异步的：下一 tick 再检查
        }
        // [2] 巢穴区块就绪后确定地面锚点 + 确保巨蟹在场
        if (!cs.crabRelay.chunksLoaded()) {
            return;
        }
        Vec3 spot = findNestFloor(cs.level, cs.amethystAnchor);
        if (spot == null) {
            LOGGER.warn("[plot1cg] crab nest floor not found — crab segment skipped");
            cs.crabSceneLeft = true;
            return;
        }
        cs.crabSpot = spot;
        Entity crab = findExistingCrab(cs.level, spot);
        if (crab == null) {
            crab = spawnCrab(cs.level, spot);
            cs.crabSpawned = crab != null;
        }
        if (crab == null) {
            LOGGER.warn("[plot1cg] cataclysm:amethyst_crab unavailable — crab segment skipped");
            cs.crabSceneLeft = true;
            return;
        }
        cs.crabEntityId = crab.getId();
        cs.crabRelay.track(crab);
        cs.amethystStaged = true;
        NarrativePackets.INSTANCE.send(
                net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> cs.player),
                new AmethystCrabPacket(cs.crabEntityId, spot.x, spot.y, spot.z));
        LOGGER.info("[plot1cg] crab ready (id={}, spawned={}) at {} — live scene armed",
                cs.crabEntityId, cs.crabSpawned, spot);
    }

    /**
     * 进入实景段（镜头窗起点前 2s，{@link CutsceneTimeline#AMETHYST_SCENE_TELEPORT}）：
     * 先通知客户端进入地下实景态（隐藏玩家 + 旁路贴地钳制），再把玩家与相机锚点
     * 真实传送到巨蟹旁——原版流送随即把巢穴洞穴推进客户端渲染网格。
     */
    private static void enterCrabScene(ActiveCutscene cs) {
        if (cs.crabSpot == null) {
            return;
        }
        NarrativePackets.INSTANCE.send(
                net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> cs.player),
                new Plot1SceneTeleportPacket(true, cs.crabSpot.x, cs.crabSpot.y, cs.crabSpot.z, true));
        cs.player.setDeltaMovement(Vec3.ZERO);
        cs.player.fallDistance = 0.0F;
        cs.player.teleportTo(cs.level, cs.crabSpot.x, cs.crabSpot.y, cs.crabSpot.z,
                cs.player.getYRot(), 0.0F);
        cs.camera.teleportTo(cs.level, cs.crabSpot.x, cs.crabSpot.y, cs.crabSpot.z);
        cs.crabPlayerAway = true;
        LOGGER.info("[plot1cg] crab scene ENTER — player+camera teleported underground to {}", cs.crabSpot);
    }

    /**
     * 退出实景段（祝福语句起点 = {@link CutsceneTimeline#AMETHYST_SHOT_END}，镜头切回蜂后特写）：
     * 通知客户端退出地下实景态并传回触发点；为演出生成的巨蟹随即回收（自然巨蟹保留）。
     * 幂等；供正常时间轴、跳过、异常中止共用。
     */
    private static void leaveCrabScene(ActiveCutscene cs) {
        if (cs.crabSceneLeft) {
            return;
        }
        cs.crabSceneLeft = true;
        if (cs.crabPlayerAway) {
            Vec3 back = cs.playerSavedPos;
            if (back != null) {
                NarrativePackets.INSTANCE.send(
                        net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> cs.player),
                        new Plot1SceneTeleportPacket(false, back.x, back.y, back.z));
                cs.player.setDeltaMovement(Vec3.ZERO);
                cs.player.fallDistance = 0.0F;
                cs.player.teleportTo(cs.level, back.x, back.y, back.z,
                        cs.player.getYRot(), cs.player.getXRot());
                cs.camera.teleportTo(cs.level, back.x, back.y, back.z);
                // 与村庄实景段同口径：传回同一 tick 补发触发点周边 7×7 地形，缩短重建空窗。
                CinematicRelay.pushTerrainAround(cs.player, new ChunkPos(
                        new BlockPos((int) Math.floor(back.x), (int) Math.floor(back.y), (int) Math.floor(back.z))), 3);
            }
            cs.crabPlayerAway = false;
            LOGGER.info("[plot1cg] crab scene LEAVE — player returned to trigger point {}", back);
        }
        // 回收演出巨蟹（自然巨蟹保留原样）；投递器在 finishCutscene 统一 restore（释放强制加载）
        if (cs.crabSpawned && cs.crabEntityId >= 0) {
            Entity e = cs.level.getEntity(cs.crabEntityId);
            if (e != null && !e.isRemoved()) {
                e.discard();
            }
            LOGGER.info("[plot1cg] spawned crab discarded (id={})", cs.crabEntityId);
        }
        cs.crabEntityId = -1;
    }

    // ==================== 2.2.8 第九轮：暗影森林前瞻段（11.060~20.160s） ====================

    /**
     * 进入森林前瞻段（{@link CutsceneTimeline#FOREST_DIM_ENTER}）：把玩家<b>真实跨维度传送</b>
     * 到 shadow_forest 红仙人掌林内临时生成的暗影竞技场场地（站位在祭坛旁地面），本段
     * <b>非玩家出境 → 玩家隐身</b>；镜头由客户端按 {@link ForestArenaPacket} 锚点在
     * 约 地表+100 格高空呈现竞技场全貌。
     */
    // ==================== 2.6.4：后台搜索结果消费（取代黑屏预布置与维度预热） ====================

    /**
     * 消费寻村后台线程结果。返回 true = 已消费（或无需寻村）；false = 尚未完成（开播门等待）。
     * 成功：记录村庄中心 + 即时构造村庄投递器（passthrough：服务端 7×7 预生成 +
     * 实体手动同步，客户端渲染由 70.56s 真实传送后的原版流送接管）。
     * 失败 / 超时降级：villageEnabled=false，客户端按无村庄口径取景（兜底锚点已在 Start 包下发）。
     */
    private static boolean consumeVillageFuture(ActiveCutscene cs) {
        if (!cs.villageEnabled || cs.villageFuture == null) {
            return true;
        }
        if (!cs.villageFuture.isDone()) {
            return false;
        }
        java.util.concurrent.CompletableFuture<Vec3> future = cs.villageFuture;
        cs.villageFuture = null;
        Vec3 found = null;
        try {
            found = future.join();
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg] village search thread failed: {}", t.toString());
        }
        if (found == null) {
            cs.villageEnabled = false;
            LOGGER.info("[plot1cg] village staging disabled (no village found)");
            return true;
        }
        cs.villageCenter = found;
        cs.villageAnchor = found;
        try {
            // 半径 3（7×7=49 块）：手机端实测半径 8（289 块）会把服务端卡死 ~85s。
            // 只用于服务端预生成（票证异步，区块系统在工作线程生成），不承担客户端区块下发。
            cs.villageRelay = new CinematicRelay(cs.player, cs.level, toBlockPos(found), 3);
            cs.villageRelay.begin();
            cs.villageRelay.beginPassthrough();
            LOGGER.info("[plot1cg] village found at {} — relay armed (async)", found);
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg] village relay arm failed: {} — village staging disabled", t.toString());
            cs.villageEnabled = false;
            cs.villageRelay = null;
        }
        return true;
    }

    /**
     * 消费巨蟹巢穴后台搜索结果（非阻塞；每 tick isDone 轻量检查，175s 前完成即可）。
     */
    private static void consumeAmethystFuture(ActiveCutscene cs) {
        if (cs.amethystFuture == null || !cs.amethystFuture.isDone()) {
            return;
        }
        java.util.concurrent.CompletableFuture<Vec3> future = cs.amethystFuture;
        cs.amethystFuture = null;
        try {
            Vec3 nestPos = future.join();
            if (nestPos != null) {
                cs.amethystEnabled = true;
                cs.amethystAnchor = nestPos;
                LOGGER.info("[plot1cg] amethyst_nest located at {} — crab live-scene segment enabled", nestPos);
            } else {
                LOGGER.info("[plot1cg] amethyst_nest not located — crab live-scene segment disabled");
            }
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg] amethyst search failed: {}", t.toString());
        }
    }

    /** 客户端回报「shadow 竞技场周围区块已就绪」（C→S，enqueueWork 主线程）。 */
    public static void onForestWarmupReady(ServerPlayer sender, int token) {
        ActiveCutscene cs = current;
        if (cs == null || cs.player != sender || cs.warmPhase != 1) {
            return;   // 无预热会话 / 非本人 / 非等待阶段：忽略迟到或串场回报
        }
        // token 目前仅记录便于诊断；每存档演出一次 + warmPhase 门控已足够防串场。
        cs.warmReadyReport = true;
        LOGGER.info("[plot1cg] forest warmup READY report received (token={}, client={}, serverToken={})",
                token, sender.getName().getString(), cs.warmToken);
    }

    // ===== 2.2.8_pre8：跨维度客户端主导传送握手（照抄 etbw4 CinematicWarpPacket）=====

    /** 客户端黑幕盖满后请求执行真跨维度传送（C2S 入口）。校验本场 token / 玩家 / 挂幕阶段。 */
    public static void onWarpRequest(ServerPlayer sender, int token, int stage) {
        ActiveCutscene cs = current;
        if (cs == null || cs.player != sender || cs.finished || cs.warpToken != token) {
            LOGGER.warn("[plot1cg] warp REQUEST ignored: no session / not owner / finished / token mismatch (stage={}, got={}, want={})",
                    stage, token, cs != null ? cs.warpToken : -1);
            return;
        }
        if (cs.warpPendingStage != stage) {
            LOGGER.warn("[plot1cg] warp REQUEST ignored: stage not pending (got={}, pending={})", stage, cs.warpPendingStage);
            return;
        }
        LOGGER.info("[plot1cg] warp REQUEST accepted stage={} token={}", stage, token);
        executeWarpStage(cs, stage, false);
    }

    /** 挂幕：置 pending + 发 ENGAGE（每阶段只发一次）。客户端据此盖幕→发请求。 */
    private static void armWarp(ActiveCutscene cs, int stage, Vec3 landing) {
        int bit = 1 << stage;
        if ((cs.warpArmMask & bit) != 0) {
            return;
        }
        cs.warpArmMask |= bit;
        cs.warpPendingStage = stage;
        cs.warpPendingSinceMs = System.currentTimeMillis();
        sendWarpPacket(cs, Plot1WarpPacket.ACTION_ENGAGE, stage, landing != null ? landing : Vec3.ZERO);
        LOGGER.info("[plot1cg] warp ARMED stage={} token={} t-armed", stage, cs.warpToken);
    }

    /** 执行挂幕阶段的真跨维度传送（C2S 请求到达或 15s 超时触发）。幂等由进入标志保证。 */
    private static void executeWarpStage(ActiveCutscene cs, int stage, boolean forced) {
        Vec3 land = Vec3.ZERO;
        switch (stage) {
            case Plot1WarpPacket.STAGE_FOREST_LEAVE:
                // pre20：森林段回程——客户端黑幕盖满后请求到达，关闭影子渲染并 LAND 渐亮。
                // 2.6.4：巨魔段已改「竞技场远程实拍」（无跨维度传送），STAGE_TROLL_ENTER
                // 握手整体废除，幕布机制仅剩森林前瞻段回程。
                leaveShadowForest(cs);
                land = cs.playerSavedPos != null ? cs.playerSavedPos : Vec3.ZERO;
                break;
            default:
                cs.warpPendingStage = 0;
                return;
        }
        cs.warpPendingStage = 0;
        // LAND 由各执行体内部发送（紧接 teleportTo 之后）；这里仅记录强制推进诊断。
        if (forced) {
            LOGGER.warn("[plot1cg] warp execute FORCED stage={} (no client request)", stage);
        }
    }

    /** 发送幕布指令包给本场玩家。 */
    static void sendWarpPacket(ActiveCutscene cs, byte action, int stage, Vec3 pos) {
        sendWarpPacket(cs, action, stage, pos, -1);
    }

    /** pre12：LAND 时可携带新维度相机锚点 id（去程跨维度重建后同步客户端）。 */
    static void sendWarpPacket(ActiveCutscene cs, byte action, int stage, Vec3 pos, int cameraEntityId) {
        sendWarpPacket(cs, action, stage, pos, cameraEntityId, null);
    }

    /** 2.3.1：LAND 携带目标维度 id——客户端揭幕前校验 respawn 已切到该维度（零渲染干预）。 */
    static void sendWarpPacket(ActiveCutscene cs, byte action, int stage, Vec3 pos,
                               int cameraEntityId, String dimensionId) {
        if (cs.player == null || cs.player.connection == null) {
            return;
        }
        NarrativePackets.INSTANCE.send(
                net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> cs.player),
                new Plot1WarpPacket(action, cs.warpToken, stage, pos.x, pos.y, pos.z, cameraEntityId, dimensionId));
    }

    /**
     * 2.6.0：提前布置影子世界会话（竞技场搜索完成后一次性调用）。
     * 立即下发 Begin 包（客户端预注入影子世界，画面不受影响）并开始区块流送；
     * 森林段揭幕时刻由 {@link #startShadowForest} 调 {@code ShadowWorldServer.engage}。
     */
    private static void armShadowForestSession(ActiveCutscene cs) {
        if (cs.playerSavedPos == null) {
            return;
        }
        try {
            // 2.6.5：直接解析影子维度——不再强依赖竞技场搜索产出（森林前瞻段只拍自然地形）。
            ServerLevel shadow = ShadowArenaStage.resolveShadowLevel(cs.level.getServer());
            if (shadow == null) {
                LOGGER.info("[plot1cg] shadow forest session skipped — shadow dimension {} unavailable",
                        CutsceneConfig.TROLL_DIMENSION_ID.get());
                return;
            }
            int bx = (int) Math.floor(cs.playerSavedPos.x);
            int bz = (int) Math.floor(cs.playerSavedPos.z);
            // 2.6.4 关键修复（实机日志铁证：center=(-27.5,-64.0,12.5) → mesh compile 0/49）：
            // 旧版直接对未生成区块 getHeight，返回维度最低 Y（-64）→ 影子世界以虚空为中心搭建。
            // getHeight 内部按需同步生成 HEIGHTMAP 状态区块（单区块、轻量），再取真实地表 Y；
            // 仍失败则用地表近似值兜底，绝不把会话架在虚空。
            int groundY = shadow.getHeight(Heightmap.Types.WORLD_SURFACE, bx, bz);
            if (groundY <= shadow.getMinBuildHeight()) {
                groundY = shadow.getMinBuildHeight() + 72;   // 常规地表近似（红仙人掌林 ~y72）
                LOGGER.warn("[plot1cg] shadow ground Y unavailable at ({},{}) — fallback to {}",
                        bx, bz, groundY);
            }
            net.minecraft.resources.ResourceLocation dimRl = shadow.dimension().location();
            int durSec = (int) Math.ceil(CutsceneTimeline.FOREST_DIM_LEAVE - CutsceneTimeline.FOREST_DIM_ENTER) + 2;
            ShadowWorldServer.start(cs.player, dimRl, bx + 0.5, groundY, bz + 0.5,
                    durSec, 6, true, 1, cs.playerSavedYaw);
            LOGGER.info("[plot1cg] shadow forest ARMED (pre-inject) dim={} xz=({},{}) groundY={} — "
                    + "engage at FOREST_DIM_ENTER", dimRl, bx, bz, groundY);
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg] shadow forest ARM failed: {}", t.toString());
        }
    }

    /**
     * pre20：启动暗影森林影子俯瞰段（2.6.0 改为揭幕）。
     * 会话已在 t≥1.0s 提前布置并完成区块注入；此处在演出节点发 ENGAGE，
     * 客户端切换渲染目标并揭幕。会话若因异常路径已结束，则现启现揭（兜底）。
     */
    private static void startShadowForest(ActiveCutscene cs) {
        if (cs.playerSavedPos == null) {
            return;
        }
        try {
            if (!ShadowWorldServer.isRunning()) {
                // 兜底：提前布置被 abort（异常路径），现启现揭——End 会由回程节点正常收尾
                armShadowForestSession(cs);
            }
            ShadowWorldServer.engage("plot1 forest enter (11.060s)");
            cs.shadowForestRunning = true;
            LOGGER.info("[plot1cg] shadow forest ENGAGE — player stays in overworld");
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg] shadow forest ENGAGE failed: {}", t.toString());
            cs.shadowForestRunning = false;
        }
    }

    /** pre20：关闭暗影森林影子俯瞰段（幂等）。切回真实世界渲染由客户端 End 包完成。 */
    private static void leaveShadowForest(ActiveCutscene cs) {
        if (!cs.shadowForestRunning) {
            return;
        }
        cs.shadowForestRunning = false;
        try {
            ShadowWorldServer.finish("plot1 forest leave");
            LOGGER.info("[plot1cg] shadow forest LEAVE — shadow session finished, render returns to real world");
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg] shadow forest LEAVE failed: {}", t.toString());
        }
    }

    private static void enterForestSegment(ActiveCutscene cs) {
        ShadowArenaStage.Snapshot arena = cs.arena;
        if (arena == null || arena.level == null || arena.landPos == null) {
            return;
        }
        ServerLevel shadow = arena.level;
        Vec3 stand = arena.landPos;
        try {
            // 剧情传送进 shadow_forest——抑制 forestcg 首次进入触发（一次性）。
            ForestCutsceneHandler.suppressNextEntry(cs.player.getUUID());
            // 先发竞技场锚点（客户端高空全貌镜头用），再发实景态 ENTER（隐藏玩家 + 旁路钳制）。
            NarrativePackets.INSTANCE.send(
                    net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> cs.player),
                    new ForestArenaPacket(arena.centerPos != null ? arena.centerPos.x : stand.x,
                            arena.centerPos != null ? arena.centerPos.y : stand.y,
                            arena.centerPos != null ? arena.centerPos.z : stand.z,
                            arena.groundY));
            NarrativePackets.INSTANCE.send(
                    net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> cs.player),
                    new Plot1SceneTeleportPacket(true, stand.x, stand.y, stand.z));
            cs.player.setDeltaMovement(Vec3.ZERO);
            cs.player.fallDistance = 0.0F;
            cs.player.teleportTo(shadow, stand.x, stand.y, stand.z, cs.player.getYRot(), 0.0F);
            // pre12：相机锚点在新维度重建（跨维度 teleportTo 会换 id 且旧引用失效），
            // 新 id 通过 LAND 包同步客户端，避免回退 LocalPlayer 视角（「变回第一镜」）。
            int forestCamId = cs.camera.respawnAcrossDimension(shadow, stand.x, stand.y, stand.z, cs.player.getYRot());
            if (forestCamId > 0) {
                cs.cameraEntityId = forestCamId;
            }
            // 非玩家出境段：玩家服务端隐身（客户端另有 villageScene 隐藏兜底）。
            cs.player.setInvisible(true);
            CinematicRelay.pushTerrainAround(cs.player, new ChunkPos(
                    new BlockPos((int) Math.floor(stand.x), (int) Math.floor(stand.y),
                            (int) Math.floor(stand.z))), 3);
            cs.forestPlayerAway = true;
            LOGGER.info("[plot1cg] forest segment ENTER — player cross-dimension to {} {} (hidden, arena view, warp LAND sent)",
                    shadow.dimension().location(), stand);
            // pre8：teleportTo 完成后立即发 LAND——客户端据此从"满幕等地形"进入"区块就绪→渐亮"。
            // 2.3.1：LAND 携带目标维度，客户端揭幕前校验 respawn 已切维度（杜绝揭幕后仍见旧维度）。
            sendWarpPacket(cs, Plot1WarpPacket.ACTION_LAND, Plot1WarpPacket.STAGE_FOREST_ENTER, stand,
                    cs.cameraEntityId, shadow.dimension().location().toString());
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg] forest segment ENTER failed: {}", t.toString());
            sendWarpPacket(cs, Plot1WarpPacket.ACTION_ABORT, Plot1WarpPacket.STAGE_FOREST_ENTER, Vec3.ZERO);
            try {
                cs.player.teleportTo(cs.level, cs.playerSavedPos.x, cs.playerSavedPos.y,
                        cs.playerSavedPos.z, cs.player.getYRot(), cs.player.getXRot());
                cs.player.setInvisible(false);
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * 退出森林前瞻段（{@link CutsceneTimeline#FOREST_DIM_LEAVE}）：玩家传回主世界触发点、
     * 恢复可见、清客户端实景态。幂等；收尾 {@code finishCutscene} 亦兜底。
     */
    private static void leaveForestSegment(ActiveCutscene cs) {
        if (!cs.forestPlayerAway) {
            return;
        }
        cs.forestPlayerAway = false;
        try {
            Vec3 back = cs.playerSavedPos;
            if (back != null) {
                NarrativePackets.INSTANCE.send(
                        net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> cs.player),
                        new Plot1SceneTeleportPacket(false, back.x, back.y, back.z));
                cs.player.setDeltaMovement(Vec3.ZERO);
                cs.player.fallDistance = 0.0F;
                cs.player.teleportTo(cs.level, back.x, back.y, back.z,
                        cs.player.getYRot(), cs.player.getXRot());
                // pre12：相机锚点随玩家回主世界（去程已跨到 shadow，不传回则滞留旧维度）。
                cs.camera.teleportTo(cs.level, back.x, back.y, back.z);
                CinematicRelay.pushTerrainAround(cs.player, new ChunkPos(
                        new BlockPos((int) Math.floor(back.x), (int) Math.floor(back.y),
                                (int) Math.floor(back.z))), 3);
            }
            cs.player.setInvisible(false);
            LOGGER.info("[plot1cg] forest segment LEAVE — player returned to {} (visible again)", back);
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg] forest segment LEAVE failed: {}", t.toString());
            cs.player.setInvisible(false);
        }
    }

    // ==================== 2.6.4：渊影巨魔「竞技场远程实拍」段（跨维度传送已删） ====================

    /**
     * 预布置（{@link CutsceneTimeline#TROLL_SESSION_PREP}=123.0s，玩家在触发点蜂后对话中）：
     * <ol>
     *   <li>{@link ShadowArenaStage#placeArena} 落地竞技场结构（幂等；现成结构模式空转）；</li>
     *   <li>以渊影祭坛为中心启动影子会话（{@code camMode=2} 低角度仰拍环绕运镜、
     *       {@code manualEnd=true} 延迟揭幕）——Begin 预注入 + 区块流送在此后 34s 的对白期间
     *       静默完成，揭幕瞬间已是成品世界。</li>
     * </ol>
     * 玩家<b>全程不传送</b>：跨维度真实传送段按用户定案删除，改为影子世界远程实拍。
     */
    private static void armTrollShadowSession(ActiveCutscene cs) {
        ShadowArenaStage.Snapshot arena = cs.arena;
        if (arena == null || arena.level == null) {
            return;
        }
        try {
            ShadowArenaStage.placeArena(arena);
            Vec3 anchor = arena.altarPos != null ? arena.altarPos
                    : (arena.landPos != null ? arena.landPos
                    : (arena.centerPos != null ? arena.centerPos : null));
            if (anchor == null) {
                LOGGER.warn("[plot1cg] troll remote session skipped — no arena anchor");
                return;
            }
            int durSec = (int) Math.ceil(CutsceneTimeline.TROLL_DIM_LEAVE - CutsceneTimeline.TROLL_SESSION_PREP) + 2;
            ShadowWorldServer.start(cs.player, arena.level.dimension().location(),
                    anchor.x, anchor.y, anchor.z, durSec, 5, true, 2, cs.playerSavedYaw);
            LOGGER.info("[plot1cg] troll REMOTE session ARMED — anchor={} (altar) — engage at {}s",
                    anchor, CutsceneTimeline.TROLL_BOSS_SHOT_START);
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg] troll remote session arm failed: {}", t.toString());
        }
    }

    /**
     * 揭幕 + 召唤（{@link CutsceneTimeline#TROLL_BOSS_SHOT_START}=157.380s）：
     * 影子会话 ENGAGE（客户端渲染目标瞬切到 shadow_forest 竞技场）+ 祭坛召唤演示 BOSS
     * （NoAI / 无敌 / 静音，完整 4s spawn 入场动画）+ 影子实体下发（客户端在影子世界
     * 生成演示 BOSS 副本，随影子地形一并渲染）。
     */
    private static void summonTrollRemote(ActiveCutscene cs) {
        ShadowArenaStage.Snapshot arena = cs.arena;
        if (arena == null || arena.level == null) {
            return;
        }
        try {
            int bossId = ShadowArenaStage.summonBoss(arena);
            cs.trollBossId = bossId;
            if (bossId >= 0) {
                Entity boss = arena.level.getEntity(bossId);
                if (boss != null) {
                    String type = net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES
                            .getKey(boss.getType()).toString();
                    NarrativePackets.INSTANCE.send(
                            net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> cs.player),
                            new ShadowWorldPackets.ShadowEntityPacket(bossId, type,
                                    boss.getX(), boss.getY(), boss.getZ(), boss.getYRot(), false));
                }
            } else {
                LOGGER.warn("[plot1cg] troll boss summon failed — shadow engage continues (empty arena shot)");
            }
            ShadowWorldServer.engage("plot1 troll enter (157.380s remote)");
            LOGGER.info("[plot1cg] troll REMOTE summon — bossId={} (player stays in overworld)", bossId);
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg] troll remote summon failed: {} — ending shadow session", t.toString());
            try {
                ShadowWorldServer.finish("plot1 troll summon failed");
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * 收束（{@link CutsceneTimeline#TROLL_DIM_LEAVE}=169.073s）：回收演示 BOSS（discard +
     * 降级模式地形还原）+ 影子实体回收包 + 影子会话 End（客户端渲染切回真实世界蜂后特写）。
     * 幂等；供正常时间轴 / 跳过 / 异常中止共用。玩家从未离开主世界，无需传送还原。
     */
    private static void leaveTrollRemote(ActiveCutscene cs) {
        if (cs.trollLeft) {
            return;
        }
        cs.trollLeft = true;
        // 先回收客户端影子副本（End 包到达即丢影子世界，remove 包须先发）
        if (cs.trollBossId >= 0) {
            try {
                NarrativePackets.INSTANCE.send(
                        net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> cs.player),
                        new ShadowWorldPackets.ShadowEntityPacket(cs.trollBossId, "", 0, 0, 0, 0.0F, true));
            } catch (Throwable ignored) {
            }
            cs.trollBossId = -1;
        }
        // 回收服务端演示 BOSS + 星引子 +（降级模式）竞技场地形还原
        try {
            ShadowArenaStage.restore(cs.arena);
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg] troll arena restore failed: {}", t.toString());
        }
        // 影子会话 End：客户端渲染目标切回真实世界（蜂后特写继续）
        try {
            ShadowWorldServer.finish("plot1 troll leave (remote)");
        } catch (Throwable ignored) {
        }
        LOGGER.info("[plot1cg] troll REMOTE LEAVE — boss released, shadow session ended (player never left overworld)");
    }

    /** 巢穴地面锚点：自上而下（y≈48 → 最低层）找「实心方块 + 上方两格空气」的洞内地面。 */
    @Nullable
    static Vec3 findNestFloor(ServerLevel level, Vec3 nestAnchor) {
        int bx = (int) Math.floor(nestAnchor.x);
        int bz = (int) Math.floor(nestAnchor.z);
        int top = Math.min(level.getMaxBuildHeight() - 2, 48);
        int bottom = level.getMinBuildHeight() + 2;
        // 中心列优先，找不到再扩 2/4 格环
        int[] offsets = {0, 2, -2, 4, -4};
        for (int dx : offsets) {
            for (int dz : offsets) {
                for (int y = top; y >= bottom; y--) {
                    BlockPos p = new BlockPos(bx + dx, y, bz + dz);
                    if (!level.getBlockState(p).isSolidRender(level, p)) {
                        continue;
                    }
                    if (level.getBlockState(p.above()).isAir() && level.getBlockState(p.above(2)).isAir()) {
                        return new Vec3(p.getX() + 0.5, p.getY() + 1.0, p.getZ() + 0.5);
                    }
                }
            }
        }
        return null;
    }

    /** 在巢穴锚点附近找自然生成的巨蟹（灾变结构内的巨蟹靠怪物生成周期，实景常常没有）。 */
    @Nullable
    static Entity findExistingCrab(ServerLevel level, Vec3 spot) {
        try {
            EntityType<?> crabType = ForgeRegistries.ENTITY_TYPES.getValue(
                    new ResourceLocation("cataclysm", "amethyst_crab"));
            if (crabType == null) {
                return null;
            }
            net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(
                    spot.x - 24, spot.y - 12, spot.z - 24, spot.x + 24, spot.y + 16, spot.z + 24);
            List<Entity> found = level.getEntities((EntityType<Entity>) (EntityType<?>) crabType, box, Entity::isAlive);
            return found.isEmpty() ? null : found.get(0);
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg] findExistingCrab failed: {}", t.toString());
            return null;
        }
    }

    /** 生成一只演出巨蟹（NoAI / 无敌 / 静音；不掉落、不攻击），成功返回实体。 */
    @Nullable
    static Entity spawnCrab(ServerLevel level, Vec3 spot) {
        try {
            EntityType<?> crabType = ForgeRegistries.ENTITY_TYPES.getValue(
                    new ResourceLocation("cataclysm", "amethyst_crab"));
            if (crabType == null) {
                return null;
            }
            Entity crab = crabType.create(level);
            if (crab == null) {
                return null;
            }
            crab.moveTo(spot.x, spot.y + 0.2, spot.z, 0.0F, 0.0F);
            if (crab instanceof Mob mob) {
                mob.setNoAi(true);
                mob.setNoGravity(false);
            }
            crab.setSilent(true);
            crab.setInvulnerable(true);
            level.addFreshEntity(crab);
            return crab;
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg] spawnCrab failed: {}", t.toString());
            return null;
        }
    }

    private static BlockPos toBlockPos(Vec3 v) {
        return new BlockPos((int) Math.floor(v.x), (int) Math.floor(v.y), (int) Math.floor(v.z));
    }

    // ==================== 2.2.7：村庄实景段真实传送（plot4 范式） ====================

    /**
     * 2.6.5：布置村庄远程影子会话（t≥55s 一次性，揭幕 70.56s）。
     * 维度 = 主世界（{@code minecraft:overworld}），中心 = 村庄地表锚点，
     * {@code camMode=3} 相机透传（机位由既有 camClose / camWide / villageShotOffset 驱动）。
     * {@code manualEnd=true}：由 QUEEN_DIALOGUE_RETURN（121.6s）节点显式收束。
     */
    private static void armVillageShadowSession(ActiveCutscene cs) {
        if (cs.village == null || cs.villageCenter == null) {
            return;
        }
        try {
            double vy = cs.village.spawnPos != null ? cs.village.spawnPos.y : 64.0;
            int durSec = (int) Math.ceil(CutsceneTimeline.QUEEN_DIALOGUE_RETURN
                    - CutsceneTimeline.VILLAGE_STREAM_START) + 3;
            ShadowWorldServer.start(cs.player,
                    new ResourceLocation("minecraft", "overworld"),
                    cs.villageCenter.x, vy, cs.villageCenter.z, durSec, 5, true, 3, cs.playerSavedYaw);
            LOGGER.info("[plot1cg] village REMOTE session ARMED — center=({},{},{}) overworld camMode=3 — engage at {}s",
                    String.format("%.1f", cs.villageCenter.x), vy,
                    String.format("%.1f", cs.villageCenter.z), CutsceneTimeline.VILLAGE_STREAM_START);
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg] village remote session arm failed: {}", t.toString());
        }
    }

    /**
     * 进入村庄实景段（{@link CutsceneTimeline#VILLAGE_STREAM_START}=70.56s）。
     * 2.6.5 远程实拍：<b>不再真实传送玩家</b>——影子会话已在 55s 布置（区块静默注入），
     * 此处只发 ENGAGE 揭幕 + 演示村民影子副本下发 + 客户端镜头偏移状态包。
     * 蜂后与玩家同处触发点，实体跟踪半径内，看门狗安全。
     */
    private static void enterVillageScene(ActiveCutscene cs) {
        Vec3 anchor = VillageStage.sceneAnchor(cs.level, cs.village, cs.villageCenter);
        if (anchor == null) {
            LOGGER.warn("[plot1cg] village scene anchor unavailable — remote ENTER skipped");
            return;
        }
        cs.villageSceneAnchor = anchor;
        forceBossChunks(cs);
        // 揭幕：客户端把渲染目标切到影子世界（门控：区块达量后帧边界切入）
        ShadowWorldServer.engage("village enter (70.56s remote)");
        // 演示村民影子副本：原版实体跟踪只覆盖玩家所在位置的 ClientLevel，
        // 影子世界里的村庄是独立的 ClientLevel——村民必须手动注入副本才会被渲染。
        Entity v = cs.villagerEntityId >= 0 ? cs.level.getEntity(cs.villagerEntityId) : null;
        if (v != null) {
            String type = net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES
                    .getKey(v.getType()).toString();
            NarrativePackets.INSTANCE.send(
                    net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> cs.player),
                    new ShadowWorldPackets.ShadowEntityPacket(v.getId(), type,
                            v.getX(), v.getY(), v.getZ(), v.getYRot(), false));
        }
        // 客户端镜头偏移状态（villageShotOffset 切到村庄锚点）；不再传送玩家本体。
        NarrativePackets.INSTANCE.send(
                net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> cs.player),
                new Plot1SceneTeleportPacket(true, anchor.x, anchor.y, anchor.z));
        cs.villagePlayerAway = true;
        LOGGER.info("[plot1cg] village scene ENTER — remote engage at {}, villager shadow injected={} (player stays at trigger)",
                anchor, v != null);
    }

    /**
     * 退出村庄实景段：先通知客户端恢复玩家渲染与正常雾处理，再把玩家与相机锚点传回
     * 演出前触发点。幂等（{@code villagePlayerAway} 短路），供三处调用：
     * <ol>
     *   <li>第 27 轮：121.6s 村民镜头段结束、回归蜂后对话特写时由时间轴中途调用；</li>
     *   <li>{@code finishCutscene}（正式结束 / 跳过 / 异常中止）收口；</li>
     *   <li>第 25 轮取消的 104s 中途回传已移除（那次与仍按触发点取景的镜头错位导致纯紫）。</li>
     * </ol>
     * 与巨蟹段的关系：本方法在 121.6s 执行后 {@code villagePlayerAway=false}；175.18s
     * {@code enterCrabScene} 仍照常传送玩家进巢穴，187.03s {@code leaveCrabScene} 传回触发点，
     * 收尾再调本方法会被 {@code villagePlayerAway=false} 直接幂等返回，不会重复传送。
     * 强制加载区块一律不在本方法释放（用户定案：只在 finishCutscene 统一清理）。
     */
    private static void leaveVillageScene(ActiveCutscene cs) {
        if (!cs.villagePlayerAway) {
            return;
        }
        // 2.2.7 第 25 轮：巨蟹段 LEAVE（187s 祝福语句）已把玩家传回触发点并清空地下实景态，
        // 此时村庄实景态同样结束，只收口状态位即可——不重复发 LEAVE 包 / 不重复传送，
        // 避免弱设备多收一次位置同步包引发镜头抖动。玩家最终由 finishCutscene 的
        // VillageStage.teleport 统一回原点。
        if (cs.crabSceneLeft) {
            cs.villagePlayerAway = false;
            return;
        }
        Vec3 back = cs.playerSavedPos;
        if (back != null) {
            // 2.6.5 远程实拍：只清客户端镜头偏移——玩家从未离开触发点，无需传送。
            NarrativePackets.INSTANCE.send(
                    net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> cs.player),
                    new Plot1SceneTeleportPacket(false, back.x, back.y, back.z));
        }
        // 收束村庄影子会话：客户端渲染目标切回真实世界（触发点地形全程在位，秒回）。
        if (ShadowWorldServer.isRunning()) {
            try {
                ShadowWorldServer.finish("village leave (121.6s remote)");
                } catch (Throwable t) {
                LOGGER.warn("[plot1cg] village shadow session finish failed: {}", t.toString());
            }
        }
        cs.villagePlayerAway = false;
        LOGGER.info("[plot1cg] village scene LEAVE — remote session finished, camera returns to trigger point {}", back);
        // 2.2.7 安全点保护：蜂后 3×3 保活不在 LEAVE 释放（避免中途卸载），留给 finishCutscene 统一清理。
    }

    /** 玩家在村庄期间保活蜂后所在 3×3 区块，避免实体卸载触发「BOSS 丢失」误判中止。 */
    private static void forceBossChunks(ActiveCutscene cs) {
        if (cs.boss == null || !cs.boss.isAlive()) {
            return;
        }
        ChunkPos c = new ChunkPos(cs.boss.blockPosition());
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                ChunkPos cp = new ChunkPos(c.x + dx, c.z + dz);
                try {
                    cs.level.setChunkForced(cp.x, cp.z, true);
                    cs.bossForced.add(cp);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /** 归还保活区块（幂等）。 */
    private static void releaseBossChunks(ActiveCutscene cs) {
        for (ChunkPos cp : cs.bossForced) {
            try {
                cs.level.setChunkForced(cp.x, cp.z, false);
            } catch (Throwable ignored) {
            }
        }
        cs.bossForced.clear();
    }

    /**
     * 收尾：还原一切 + （成功时）奖励与每存档标记。
     *
     * @param grantReward true = 正常完成或跳过（写标记）；false = 异常中止（不写标记）
     */
    private static void finishCutscene(ActiveCutscene cs, boolean grantReward) {
        if (cs.finished) {
            return;
        }
        cs.finished = true;

        // 暗影之日还原
        ShadowFogBridge.deactivate(cs.level, cs.shadowSession);

        // 2.2.7：正常完成 / 跳过 / 异常中止时，若玩家仍在村庄实景段（弱设备丢节点、
        // 或实景段内直接跳过），先退出实景态并传回触发点，客户端隐藏玩家 / 雾压制一并解除。
        // 必须早于下方的玩家还原传送，避免收尾包与还原包顺序错乱。
        leaveVillageScene(cs);
        // v2.2.7：巨蟹实景段被中途跳过 / 异常中止时，先传回触发点并通知客户端退出地下实景态，
        // 再走下方统一还原（避免收尾包与还原包顺序错乱）。
        leaveCrabScene(cs);
        // pre20：影子森林渲染会话若仍开着（跳过 / 中止 / 保存退出），无条件兜底关闭，
        // 避免客户端渲染滞留影子世界；避免玩家本体从未传送、无所谓传回。
        leaveShadowForest(cs);
        // 2.2.8 第九轮：森林前瞻段历史兜底（真传送路径，pre20 起 forestPlayerAway 恒 false，幂等空转）。
        leaveForestSegment(cs);
        // 2.6.4：巨魔远程段若仍在影子实拍中被跳过 / 中止：回收演示 BOSS + 影子会话 End
        // （玩家从未离开主世界，无需传送还原）。
        leaveTrollRemote(cs);
        // 2.6.5：村庄远程影子会话兜底——布置后未走到 ENTER 的跳过 / 中止路径也要收束，
        // 避免客户端渲染滞留影子世界。
        if (ShadowWorldServer.isRunning()) {
            try {
                ShadowWorldServer.finish("plot1 finish cleanup");
            } catch (Throwable ignored) {
            }
        }
        releaseBossChunks(cs);
        // 2.2.7 安全点保护：统一释放触发点保活（唯一收口在 finishCutscene）
        CutsceneChunkGuard.release(cs.level, cs.guardedChunks);

        // 村庄投递归还（幂等；若变异特写未触发过则在此兜底解除强制加载）
        if (cs.villageRelay != null) {
            try {
                cs.villageRelay.restore();
            } catch (Throwable ignored) {
            }
        }
        // 巨蟹巢穴投递归还（幂等；释放巢穴强制加载区块——2.2.7 安全点保护：保活到正式结束/跳过统一清理）
        if (cs.crabRelay != null) {
            try {
                cs.crabRelay.restore();
            } catch (Throwable ignored) {
            }
        }

        // 时间还原（从演出起点自然顺延）
        if (cs.timeOverridden) {
            cs.level.setDayTime(cs.savedDayTime + cs.tick);
            cs.level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(cs.savedDaylight, cs.level.getServer());
            // 2.2.7：显式时间包让客户端天空立即回到真实时间（tickDayTime=true 恢复客户端推进）
            try {
                cs.player.connection.send(new ClientboundSetTimePacket(
                        cs.level.getGameTime(), cs.level.getDayTime(), true));
            } catch (Throwable ignored) {
            }
        }

        // 相机装置移除
        cs.camera.discard();

        // 临时村庄还原
        VillageStage.restore(cs.village);

        // 2.2.8 司令官引导段还原（跳过 / 中止时可能未走到 CLEAR 节点，这里幂等兜底：
        // 丢弃实体 + 逐格恢复临时平台原方块；保活区块已在上方 guardedChunks 统一释放）
        if (cs.commander != null && !cs.commanderCleared) {
            WitherCommanderStage.restore(cs.commander);
            cs.commanderCleared = true;
        }

        // 蜂后还原（异常中止且仍存活时解冻并送回演出前位置）
        if (!grantReward && cs.boss.isAlive()) {
            cs.boss.setNoAi(false);
            cs.boss.setSilent(false);
            cs.boss.setYRot(cs.bossSavedYaw);
            cs.boss.setXRot(cs.bossSavedPitch);
            cs.boss.setYHeadRot(cs.bossSavedYaw);
            if (cs.bossSavedPos != null) {
                VillageStage.teleport(cs.boss, cs.level, cs.bossSavedPos, cs.bossSavedYaw, cs.bossSavedPitch);
            }
        }

        // 玩家还原到演出前位置 / 朝向 / 免伤状态（预布置阶段被传送到村庄）
        // 2.2.7 水体触发（用户定案）：水下触发的结束<b>立刻传回液面顶端</b>而不是留在
        // 海底（免伤还原后水下会开始溺水掉血）；其他触发（含水上空中）传回触发点。
        if (cs.playerSavedPos != null && cs.player.isAlive()) {
            Vec3 back = cs.triggeredInWater
                    ? CutscenePlayerPin.liquidSurface(cs.level, cs.playerSavedPos)
                    : cs.playerSavedPos;
            VillageStage.teleport(cs.player, cs.level, back, cs.playerSavedYaw, cs.playerSavedPitch);
        }
        cs.player.setInvulnerable(cs.playerInvulnSaved);

        // pre8：若跳过/中止发生在去程黑幕中，收尾传送已全部完成——补发 LAND(SKIP)
        // 告知客户端可以渐亮撤幕，避免黑屏卡死。仅在玩家仍在线时发。
        if (cs.warpArmMask != 0 && cs.player.connection != null) {
            Vec3 back = cs.playerSavedPos != null ? cs.playerSavedPos : Vec3.ZERO;
            sendWarpPacket(cs, Plot1WarpPacket.ACTION_LAND, Plot1WarpPacket.STAGE_SKIP, back);
            LOGGER.info("[plot1cg] warp LAND(SKIP) sent on finish — curtain may release");
        }

        if (grantReward) {
            // 每存档只播一次标记
            Plot1cgState.get(cs.level.getServer()).markPlayed();
            LOGGER.info("[plot1cg] cutscene completed by {}", cs.player.getName().getString());
        } else {
            LOGGER.info("[plot1cg] cutscene aborted; boss unfrozen, nothing granted");
        }
        // 2.8.27：清理 BOSS 对话双向面向状态 + 通知客户端退出对话朝向模式
        BossDialogueFacing.end(cs.player);
        if (cs.boss != null) {
            BossDialogueFacing.end(cs.boss);
        }

        current = null;
    }

    /** 异常中止（玩家死亡/掉线/BOSS 丢失）。 */
    private static void abortCurrent() {
        ActiveCutscene cs = current;
        if (cs == null) {
            return;
        }
        finishCutscene(cs, false);
        if (cs.player.connection != null) {
            NarrativePackets.INSTANCE.send(
                    net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> cs.player),
                    new CutsceneAbortPacket());
        }
    }

    // ==================== 客户端演出时钟同步（C→S，2.3.0） ====================

    /**
     * 客户端每 tick 上报的权威演出进度。仅当上报者正是当前演出玩家才采纳；
     * 单调取最大值防网络乱序回退。一旦收到就永久以此驱动节点时间轴（暂停/切后台冻结）。
     *
     * @return 是否已采纳（供网络层判断路由）
     */
    public static boolean handleClockSync(ServerPlayer sender, double elapsedSeconds) {
        ActiveCutscene cs = current;
        if (cs == null || cs.player != sender || cs.finished || elapsedSeconds < 0.0
                || !Double.isFinite(elapsedSeconds)) {
            return false;
        }
        if (elapsedSeconds > cs.clientClockSec) {
            cs.clientClockSec = elapsedSeconds;
            cs.lastClientClockWallNs = System.nanoTime();
        }
        return true;
    }

    // ==================== 跳过（C→S） ====================

    /** 客户端长按空格 5 秒触发；标题框架内（歌曲结束后）失效。 */
    public static void handleSkipRequest(ServerPlayer player) {
        ActiveCutscene cs = current;
        if (cs == null || cs.player != player || cs.finished || cs.killing) {
            return;
        }
        double skipT = cs.clientClockSec >= 0.0
                ? cs.clientClockSec
                : (cs.startWallMs != 0L ? (System.currentTimeMillis() - cs.startWallMs) / 1000.0 : 0.0);
        if (skipT >= CutsceneTimeline.SKIP_LOCK) {
            return; // 标题框架内跳过失效
        }
        LOGGER.info("[plot1cg] skip requested by {}", player.getName().getString());
        killBoss(cs);
        finishCutscene(cs, true);
    }

    // ==================== 玩家死亡 / 掉线 ====================

    @SubscribeEvent
    public static void onPlayerDeath(LivingDeathEvent event) {
        if (current != null && event.getEntity() == current.player) {
            LOGGER.info("[plot1cg] player died mid-cutscene — aborting");
            abortCurrent();
        }
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (current != null && event.getEntity() == current.player) {
            LOGGER.info("[plot1cg] player logged out mid-cutscene — aborting");
            abortCurrent();
        }
    }

    /**
     * pre21：玩家再次登录时清除「剧情中保存回原位」的触发点快照。
     * 登出保存已经落盘，若不清，之后玩家正常走动再保存会被错误改写回旧触发点。
     */
    @SubscribeEvent
    public static void onPlayerLoginCleanup(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer sp) {
            SaveRestoreBridge.clearOrigin(sp);
            prewarmStructureCaches(sp);
        }
    }

    /**
     * 2.6.5：登录时预热原版结构位置缓存（{@code ChunkGeneratorStructureState
     * .ensureStructuresGenerated()}）。2.6.4 实机日志铁证：该懒加载缓存首调约 7s
     * （村庄用同心环结构放置 + 群系采样），此前由寻村后台线程在世界内首次触发，
     * 与服务端线程竞态 → 服务端 tick 全停 7.2s（"waited=1 ticks"）→ 开播被卡成
     * 「剧情加载中」体感。预热藏在登录加载屏之后，玩家无感；此后所有结构搜索
     * （寻村 / plot2 网格扫描 / 巨魔竞技场）均为毫秒级纯数学。
     * 主世界 + 巨魔影子维度两套各预热一次。
     */
    private static void prewarmStructureCaches(net.minecraft.server.level.ServerPlayer sp) {
        MinecraftServer server = sp.getServer();
        if (server == null) {
            return;
        }
        try {
            long start = System.currentTimeMillis();
            server.overworld().getChunkSource().getGeneratorState().ensureStructuresGenerated();
            ServerLevel shadow = ShadowArenaStage.resolveShadowLevel(server);
            if (shadow != null) {
                shadow.getChunkSource().getGeneratorState().ensureStructuresGenerated();
            }
            LOGGER.info("[plot1cg] structure placement caches prewarmed at login ({}ms)",
                    System.currentTimeMillis() - start);
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg] structure cache prewarm failed: {}", t.toString());
        }
    }

    // ==================== 工具 ====================

    private static boolean isQueenBee(Entity entity) {
        String id = CutsceneConfig.QUEEN_BEE_ID.get();
        ResourceLocation expected = ResourceLocation.tryParse(id);
        return expected != null && net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES
                .getKey(entity.getType()).equals(expected);
    }

    /**
     * 2.8.27：强制 from 面向 to（水平朝向 + 头部朝向 + 俯仰）。
     * 统一委托 {@link BossDialogueFacing}——0.55s smootherstep 平滑（魔之逆鳞式角色自动转向），
     * 替代旧版瞬时 setYRot；BOSS 侧服务端权威、玩家侧包驱动客户端本地平滑。
     * 包内可见：plot2cg 复用同一面向逻辑。
     */
    static void faceTowards(Entity from, Entity to) {
        BossDialogueFacing.faceTowards(from, to);
    }

    /**
     * 供 boss-dialogs 反射的「叙事演出静默闸口」：正式演出或 test 运镜任一在进行中即返回 true，
     * 使渊影巨魔等 BOSS 的入场/阶段/技能/死亡台词在 plot1 召唤演出期间全部静默。
     *
     * <p>pre14 修复：此前只回报 {@code current != null}（正式蜂后演出），
     * 但用户实测走的是 {@code /etbw2 play_cg} 测试模式（CutsceneTestManager），
     * 该方法恒为 false → BOSS 台词照常播。现兼容 test 会话。</p>
     */
    public static boolean isRunning() {
        if (current != null) {
            return true;
        }
        try {
            return CutsceneTestManager.isActiveAny();
        } catch (Throwable t) {
            return false;
        }
    }

    /** 该玩家是否是当前演出的主角（指令防冲突用）。 */
    public static boolean isRunningFor(ServerPlayer player) {
        return current != null && current.player == player && !current.finished;
    }

    /**
     * pre19：剧情中保存回原位——返回该玩家触发演出时的原始位姿（含触发维度）。
     * 仅在正式演出进行中（且触发点齐全）返回；非演出态 / 已结束返回 null。
     */
    @Nullable
    public static SaveRestoreBridge.SaveOrigin getSaveOrigin(ServerPlayer player) {
        ActiveCutscene cs = current;
        if (cs == null || cs.player != player || cs.finished || cs.playerSavedPos == null || cs.level == null) {
            return null;
        }
        return new SaveRestoreBridge.SaveOrigin(cs.playerSavedPos,
                cs.playerSavedYaw, cs.playerSavedPitch, cs.level.dimension());
    }
}
