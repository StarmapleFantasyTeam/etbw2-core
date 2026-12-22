package sfmod.etbw2.narrative.server;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.ModDeps;
import sfmod.etbw2.narrative.cutscene.CutsceneConfig;
import sfmod.etbw2.narrative.cutscene.Plot3Timeline;
import sfmod.etbw2.narrative.network.NarrativePackets;
import sfmod.etbw2.narrative.network.Plot3CutsceneAbortPacket;
import sfmod.etbw2.narrative.network.Plot3CutsceneStartPacket;
import sfmod.etbw2.narrative.network.Plot3ScenePacket;

import javax.annotation.Nullable;

/**
 * plot3cg 服务端剧情处理器 v2（2.2.10 穿插式实装）：由 cataclysm BOSS
 * {@code cataclysm:maledictus}（咒翼灵骸，2.8.3 修正；旧默认 void_shadow 在灾变中不存在）
 * 被玩家击杀触发，叙述对象为 deeperdarker（幽邃黑暗）。
 *
 * <p><b>穿插式编排</b>（对齐预览器定稿）：剧情段（①③⑤⑦⑩，锚点 = 击杀点咒翼灵骸）↔
 * 展示段（②④⑥⑧，锚点 = {@link Plot3SceneStage} 定位的真实远古城市/回响传送门）交替，
 * 段边界零覆盖瞬切（服务端传送玩家 + 相机盔甲架，plot4 范式预热）；
 * ⑧ 段内服务端编排<b>演示坚守者</b>（隔离尖啸器连锁：noAI + silent + 不产生振动，
 * 108s 入场 → 120s 脚本击杀掉深渊之心 → 126s 辉光特写 → 138s 回收，演示掉落物演出后清除）；
 * ⑨ 段真实跨维度传送进幽黯维度迷宫 boss_room（数据包 etbw2-otherside-labyrinth 迁移的
 * 结构），近景正对混沌刷怪笼；⑩ 段切回击杀点，BOSS「执念散去」（上浮 + 幽匿魂火 + 渐隐），
 * 156s 黑屏窗口内真实击杀（正常掉落与经验），保持黑屏至 160 结束。</p>
 *
 * <p><b>触发</b>：{@code LivingHurtEvent}（致死伤拦截）由玩家造成时——取消伤害、冻结 BOSS、
 * 开始演出；每存档只播一次；中途异常中止不写标记、玩家传回原点、BOSS 解冻。</p>
 *
 * <p><b>软依赖两层</b>：deeperdarker 未加载 → 整章删减；cataclysm 缺失 → 实体不存在 → 不触发。
 * 实景段另有三级兜底：找不到远古城市 / 迷宫 → 客户端机位降级为剧情构图（{@code Plot3ScenePacket}）。</p>
 */
@Mod.EventBusSubscriber(modid = Etbw2Narrative.MOD_ID)
public final class Plot3CutsceneHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    @Nullable
    private static ActiveCutscene current;

    /** 演示坚守者实体注册名（原版，noAI + silent 隔离尖啸器连锁）。 */
    private static final ResourceLocation DEMO_WARDEN_ID = new ResourceLocation("minecraft", "warden");
    /** 深渊之心物品注册名（deeperdarker，软依赖缺失则跳过辉光特写）。 */
    private static final ResourceLocation HEART_ITEM_ID = new ResourceLocation("deeperdarker", "heart_of_the_deep");

    /** 一次进行中的演出（同一时刻最多一场，全存档共用）。 */
    private static final class ActiveCutscene {
        final ServerPlayer player;
        final Mob boss;
        final ServerLevel level;
        final float bossSavedYaw;
        final float bossSavedPitch;
        final CutsceneCameraRig camera = new CutsceneCameraRig();
        final Vec3 savedPlayerPos;
        final Plot3SceneStage stage;
        /** 演示坚守者（⑥ 生成 / ⑧ 演出 / 收尾清除）。 */
        @Nullable Mob demoWarden;
        /** 辉光深渊之心演示掉落物（126s 生成 / 138s 回收）。 */
        @Nullable ItemEntity demoHeart;
        /** 演出墙钟锚点（开播时刻）——节点按真实秒触发。 */
        long startWallMs;
        /** 段边界动作游标（SEG_TIMES 顺序推进）。 */
        int segCursor;
        /** BOSS 执念散去是否已启动（上浮阶段每 tick 推进）。 */
        boolean outroStarted;
        /** 玩家当前是否处于城市实景段。 */
        boolean cityActive;
        /** 玩家当前是否处于迷宫跨维度段。 */
        boolean labActive;
        /** ⑨ 段跨维度注入是否已预启动（迷宫就绪后、揭幕前一次）。 */
        boolean labOverlayPrepared;
        boolean killing;
        boolean finished;
        /** 安全点保护：玩家与 BOSS 周边 3×3 强制加载，finish/abort 才释放。 */
        final java.util.Set<net.minecraft.world.level.ChunkPos> guardedChunks = new java.util.HashSet<>();

        ActiveCutscene(ServerPlayer player, Mob boss, ServerLevel level, float yaw, float pitch) {
            this.player = player;
            this.boss = boss;
            this.level = level;
            this.bossSavedYaw = yaw;
            this.bossSavedPitch = pitch;
            this.savedPlayerPos = player.position();
            this.stage = new Plot3SceneStage(level, player, boss, camera, savedPlayerPos);
            CutsceneChunkGuard.forceAround(level, player.position(), 1, this.guardedChunks);
            CutsceneChunkGuard.forceAround(level, boss.position(), 1, this.guardedChunks);
        }

        /** 当前玩家钉位锚点：剧情段 = 原位；城市段 = 城市取景点；迷宫段 = 迷宫取景点。 */
        @Nullable
        Vec3 currentAnchor() {
            if (labActive && stage.getLabSpot() != null) {
                return stage.getLabSpot();
            }
            if (cityActive && stage.getCitySpot() != null) {
                return stage.getCitySpot();
            }
            return savedPlayerPos;
        }
    }

    private Plot3CutsceneHandler() {
    }

    // ==================== 触发：致死伤拦截 ====================

    @SubscribeEvent
    public static void onLivingHurt(LivingHurtEvent event) {
        if (event.getEntity().level().isClientSide()) {
            return;
        }
        LivingEntity entity = event.getEntity();

        // 演出中：冻结的 BOSS 免伤（击杀流程除外）
        if (current != null && entity == current.boss && !current.killing) {
            event.setCanceled(true);
            return;
        }
        // 演出中：其他实体按普通流程处理（同一时刻只有一场演出）
        if (current != null) {
            return;
        }
        if (!CutsceneConfig.PLOT3_CG_ENABLED.get()) {
            return;
        }
        // 软依赖：deeperdarker 未安装则整章删减
        if (!ModDeps.isDeeperDarkerLoaded()) {
            return;
        }
        if (!isTriggerBoss(entity) || !(entity instanceof Mob boss)) {
            return;
        }
        // 每存档只播一次
        if (entity.level().getServer() == null
                || Plot3CgState.get(entity.level().getServer()).isPlayed()) {
            return;
        }
        // 仅玩家造成的致死伤触发
        DamageSource source = event.getSource();
        Entity attacker = source.getEntity();
        if (!(attacker instanceof ServerPlayer player)) {
            return;
        }
        // 致死判定（LivingHurtEvent：health 为受伤前值，amount 为护甲后伤害）
        if (entity.getHealth() - event.getAmount() > 0.0F) {
            return;
        }
        if (!(entity.level() instanceof ServerLevel level)) {
            return;
        }
        // 防冲突：其他过场 / 运镜测试进行中时不拦截
        if (isBusy(player)) {
            return;
        }

        // 拦截致死伤，开始演出（BOSS 冻结，156s 黑屏窗口内真实击杀）
        event.setCanceled(true);
        // 2.3.8：预载闸门收尾——战斗期烘焙成果继续服务演出，区块保活由演出 stage 接管
        Plot3PreloadGate.deactivate("lethal hit -> cutscene started");
        startCutscene(player, boss, level);
    }

    // ==================== 开始 ====================

    private static void startCutscene(ServerPlayer player, Mob boss, ServerLevel level) {
        try {
            // 冻结 BOSS
            boss.setNoAi(true);
            boss.setSilent(true);
            boss.setTarget(null);
            boss.getNavigation().stop();
            boss.setDeltaMovement(Vec3.ZERO);

            current = new ActiveCutscene(player, boss, level, boss.getYRot(), boss.getXRot());
            ActiveCutscene cs = current;

            // 服务端相机装置（隐形盔甲架）
            int cameraId = cs.camera.spawn(level, player);

            // 剧情段构图轴：玩家→BOSS 水平单位向量
            Vec3 d = boss.position().subtract(player.position());
            Vec3 f = new Vec3(d.x, 0, d.z);
            if (f.lengthSqr() < 1.0E-6) {
                f = new Vec3(0, 0, 1);
            }
            f = f.normalize();

            NarrativePackets.INSTANCE.send(
                    PacketDistributor.PLAYER.with(() -> player),
                    new Plot3CutsceneStartPacket(cameraId,
                            CutsceneConfig.PLOT3_MUSIC_SUPPRESS_SECONDS.get(), player.getYRot(),
                            boss.getX(), boss.getY(), boss.getZ(), (float) f.x, (float) f.z));

            // 2.3.8：演出自身已 forceAround 玩家/BOSS 周边 3×3，释放预载 gate 的临时保活
            Plot3PreloadGate.releaseGuard();
            LOGGER.info("[plot3cg] cutscene started: player={} boss={} at {}",
                    player.getName().getString(), boss.getId(), boss.blockPosition().toShortString());
        } catch (Throwable t) {
            LOGGER.warn("[plot3cg] failed to start cutscene: {}", t.toString());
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
        // v1.8.7：墙钟时间轴——节点按真实秒触发（对齐客户端墙钟）。
        if (cs.startWallMs == 0L) {
            cs.startWallMs = System.currentTimeMillis();
        }
        double t = (System.currentTimeMillis() - cs.startWallMs) / 1000.0;
        int elapsedTicks = (int) (t * 20.0);

        // —— 异常中止检测 ——
        if (!cs.player.isAlive() || cs.player.hasDisconnected()
                || (cs.player.serverLevel() != cs.level && cs.player.serverLevel() != cs.stage.getLabLevel())) {
            LOGGER.info("[plot3cg] player lost/dead/left — aborting cutscene");
            abortCurrent();
            return;
        }
        if (!cs.killing && t < Plot3Timeline.KILL_AT - 2.0
                && (!cs.boss.isAlive() || cs.boss.isRemoved())) {
            LOGGER.info("[plot3cg] boss lost — aborting cutscene");
            abortCurrent();
            return;
        }

        // —— 实景舞台推进（分帧选址 / 异步预载） ——
        cs.stage.tick(elapsedTicks);

        // —— ⑨ 段跨维度注入预启动：迷宫就绪后、揭幕前 5s 后台预注入区块（零覆盖、不占剧情时间） ——
        if (!cs.labOverlayPrepared && cs.stage.isLabReady()
                && t >= Plot3Timeline.SEG9_TO_LABYRINTH - 5.0) {
            cs.stage.prepareLabyrinthOverlay();
            cs.labOverlayPrepared = true;
        }

        // —— 玩家钉位（分级纠正，防远端镜头窗口内客户端坠落） ——
        try {
            Vec3 anchor = cs.currentAnchor();
            if (anchor != null) {
                CutscenePlayerPin.pin(cs.player, anchor);
            }
        } catch (Throwable ignored) {
        }

        // —— 段边界动作（按墙钟顺序推进） ——
        runSegmentActions(cs, t);

        // —— 面向强制：BOSS 面对玩家、玩家面对 BOSS（仅剧情段且同维度近距离） ——
        if (cs.boss.isAlive() && !cs.killing && !cs.labActive) {
            if (cs.player.serverLevel() == cs.level
                    && cs.player.position().distanceTo(cs.boss.position()) < 32.0) {
                faceTowards(cs.boss, cs.player);
                faceTowards(cs.player, cs.boss);
            }
        }

        // —— BOSS 执念散去（⑩ 段 146–153.5：上浮 + 幽匿魂火 → 渐隐） ——
        tickOutro(cs, t);

        // —— 结尾真实击杀（黑屏窗口内，正常掉落与经验） ——
        if (!cs.killing && t >= Plot3Timeline.KILL_AT) {
            killBoss(cs);
        }
        // —— 安全超时（客户端异常未走完时间轴时强制收尾） ——
        if (t > Plot3Timeline.TOTAL + 10.0) {
            LOGGER.warn("[plot3cg] timeline stalled — force finishing");
            finishCutscene(cs, true);
        }
    }

    // ==================== 段边界动作 ====================

    private static void runSegmentActions(ActiveCutscene cs, double t) {
        while (cs.segCursor < SEG_TIMES.length && t >= SEG_TIMES[cs.segCursor]) {
            try {
                runSegmentAction(cs, cs.segCursor);
                // ⑥ 段（idx=4）：切到城市后同步生成演示坚守者（剪影）
                if (cs.segCursor == 4) {
                    spawnDemoWarden(cs);
                }
            } catch (Throwable th) {
                LOGGER.warn("[plot3cg] segment action {} failed: {}", cs.segCursor, th.toString());
            }
            cs.segCursor++;
        }
    }

    /** 段边界时刻表（升序，与 runSegmentAction 的分支一一对应）。 */
    private static final double[] SEG_TIMES = {
            Plot3Timeline.SEG2_TO_CITY,      // 0: 切城市（②）
            Plot3Timeline.SEG3_TO_STORY,     // 1: 切剧情（③）
            Plot3Timeline.SEG4_TO_CITY,      // 2: 切城市（④）
            Plot3Timeline.SEG5_TO_STORY,     // 3: 切剧情（⑤）
            Plot3Timeline.SEG6_TO_CITY,      // 4: 切城市（⑥）+ 生成演示坚守者
            Plot3Timeline.SEG7_TO_STORY,     // 5: 切剧情（⑦）+ 隐匿坚守者
            Plot3Timeline.SEG8_TO_CITY,      // 6: 切城市（⑧）
            Plot3Timeline.WARDEN_ENTER,      // 7: 坚守者入场
            Plot3Timeline.WARDEN_KILL,       // 8: 坚守者击杀（掉深渊之心）
            Plot3Timeline.HEART_GLOW,        // 9: 辉光深渊之心特写
            Plot3Timeline.SEG9_TO_LABYRINTH, // 10: 跨维度 → 迷宫（⑨）
            Plot3Timeline.SEG10_TO_STORY,    // 11: 切回剧情 + BOSS 执念散去（⑩）
    };

    private static void runSegmentAction(ActiveCutscene cs, int idx) {
        LOGGER.info("[plot3cg] segment action {} @ {}s", idx,
                String.format("%.1f", SEG_TIMES[idx]));
        switch (idx) {
            case 0, 2, 4, 6 -> {
                // 切城市实景
                if (cs.stage.isCityReady() && cs.stage.toCity()) {
                    cs.cityActive = true;
                    cs.labActive = false;
                } else {
                    cs.cityActive = false;
                }
                cs.stage.pushScenePacket();
            }
            case 1, 3 -> {
                // 切回剧情
                cs.stage.toStory();
                cs.cityActive = false;
                cs.labActive = false;
            }
            case 5 -> {
                // 切回剧情 + 坚守者渐隐（80–108 不可见，108 入场）
                cs.stage.toStory();
                cs.cityActive = false;
                if (cs.demoWarden != null && cs.demoWarden.isAlive()) {
                    cs.demoWarden.setInvisible(true);
                }
            }
            case 7 -> {
                // 坚守者入场：可见 + 挪到传送门前演示位
                if (cs.demoWarden != null && cs.demoWarden.isAlive()) {
                    cs.demoWarden.setInvisible(false);
                    Vec3 target = demoEnterSpot(cs);
                    if (target != null) {
                        cs.demoWarden.getNavigation().stop();
                        cs.demoWarden.moveTo(target.x, target.y, target.z,
                                cs.demoWarden.getYRot(), cs.demoWarden.getXRot());
                    }
                }
            }
            case 8 -> {
                // 坚守者脚本击杀：恢复正常可伤后 kill（掉落表 → deeperdarker 修改器补深渊之心）
                if (cs.demoWarden != null && cs.demoWarden.isAlive()) {
                    Mob w = cs.demoWarden;
                    w.setInvulnerable(false);
                    w.setNoAi(false);
                    w.kill();
                    LOGGER.info("[plot3cg] demo warden killed (heart drop via loot)");
                }
            }
            case 9 -> spawnGlowHeart(cs);
            case 10 -> {
                // ⑨ 跨维度 → 迷宫 boss_room
                if (cs.stage.isLabReady()) {
                    int camId = cs.stage.toLabyrinth();
                    if (camId > 0) {
                        cs.labActive = true;
                        cs.cityActive = false;
                        cs.stage.pushScenePacket(camId, 9);
                    } else {
                        cs.labActive = false;
                        cs.stage.pushScenePacket(); // 降级：留在城市
                    }
                } else {
                    cs.labActive = false;
                    cs.stage.pushScenePacket();
                }
            }
            case 11 -> {
                // ⑩ 跨维度切回剧情 + BOSS 执念散去
                if (cs.labActive) {
                    int camId = cs.stage.backToStoryCross();
                    cs.labActive = false;
                    cs.stage.pushScenePacket(camId, 10);
                }
                cs.cityActive = false;
                cs.outroStarted = true;
                clearDemoHeart(cs); // 138 段边界回收辉光演示掉落物
            }
            default -> {
            }
        }
    }

    // ==================== 演示坚守者 / 深渊之心 ====================

    /** ⑥ 段生成演示坚守者（剪影）：noAI + silent + invulnerable，隔离尖啸器连锁。 */
    private static void spawnDemoWarden(ActiveCutscene cs) {
        if (cs.demoWarden != null) {
            return;
        }
        try {
            Vec3 spot = demoSpot(cs);
            if (spot == null) {
                return;
            }
            EntityType<?> type = ForgeRegistries.ENTITY_TYPES.getValue(DEMO_WARDEN_ID);
            if (type == null) {
                return;
            }
            Entity e = type.create(cs.level);
            if (!(e instanceof Mob w)) {
                return;
            }
            w.moveTo(spot.x, spot.y, spot.z, 0.0F, 0.0F);
            w.setNoAi(true);           // 冻结：不寻路、不产生振动事件
            w.setSilent(true);         // 杜绝「尖啸 → 愤怒 → 连锁召唤」
            w.setInvulnerable(true);
            w.setPersistenceRequired();
            w.setTarget(null);
            cs.level.addFreshEntity(w);
            cs.demoWarden = w;
            LOGGER.info("[plot3cg] demo warden spawned at {}", spot);
        } catch (Throwable t) {
            LOGGER.warn("[plot3cg] demo warden spawn failed: {}", t.toString());
        }
    }

    /** 剪影/演示位：传送门朝城市内部反方向 2.5 格（预览器 plot3demo 场景位）。 */
    @Nullable
    private static Vec3 demoSpot(ActiveCutscene cs) {
        Vec3 portal = cs.stage.getPortalAnchor();
        Vec3 center = cs.stage.getCityCenter();
        if (portal == null || center == null) {
            return null;
        }
        Vec3 dir = new Vec3(center.x - portal.x, 0, center.z - portal.z);
        if (dir.lengthSqr() < 1.0E-6) {
            dir = new Vec3(0, 0, 1);
        }
        dir = dir.normalize();
        return groundSpot(cs.level, portal.subtract(dir.scale(2.5)));
    }

    /** 入场位：传送门前 1.5 格。 */
    @Nullable
    private static Vec3 demoEnterSpot(ActiveCutscene cs) {
        Vec3 portal = cs.stage.getPortalAnchor();
        Vec3 center = cs.stage.getCityCenter();
        if (portal == null || center == null) {
            return null;
        }
        Vec3 dir = new Vec3(center.x - portal.x, 0, center.z - portal.z);
        if (dir.lengthSqr() < 1.0E-6) {
            dir = new Vec3(0, 0, 1);
        }
        dir = dir.normalize();
        return groundSpot(cs.level, portal.subtract(dir.scale(1.5)));
    }

    /** 找「下方实心 + 2 格空气」的落点（演示实体站位）。 */
    @Nullable
    private static Vec3 groundSpot(ServerLevel level, Vec3 want) {
        net.minecraft.core.BlockPos w = net.minecraft.core.BlockPos.containing(want);
        for (int dy = 6; dy >= -8; dy--) {
            net.minecraft.core.BlockPos p = w.offset(0, dy, 0);
            if (level.getBlockState(p).isSolidRender(level, p)
                    && level.getBlockState(p.above()).isAir()
                    && level.getBlockState(p.above(2)).isAir()) {
                return new Vec3(p.getX() + 0.5, p.getY() + 1.0, p.getZ() + 0.5);
            }
        }
        return null;
    }

    /** 126s：追加一颗辉光深渊之心演示掉落物（发光；138 段边界回收，不可拾取）。 */
    private static void spawnGlowHeart(ActiveCutscene cs) {
        if (cs.demoHeart != null) {
            return;
        }
        try {
            net.minecraft.world.item.Item heart = ForgeRegistries.ITEMS.getValue(HEART_ITEM_ID);
            if (heart == null) {
                return; // 软依赖缺失：跳过辉光特写（120s 脚本击杀掉落仍走战利品链）
            }
            Vec3 spot = demoEnterSpot(cs);
            if (spot == null) {
                return;
            }
            ItemEntity item = new ItemEntity(cs.level, spot.x, spot.y + 0.6, spot.z,
                    new ItemStack(heart));
            item.setGlowingTag(true);
            item.setPickUpDelay(32767); // 演示掉落不可拾取，收尾统一清除
            cs.level.addFreshEntity(item);
            cs.demoHeart = item;
            LOGGER.info("[plot3cg] glow heart spawned at {}", spot);
        } catch (Throwable t) {
            LOGGER.warn("[plot3cg] glow heart spawn failed: {}", t.toString());
        }
    }

    private static void clearDemoHeart(ActiveCutscene cs) {
        if (cs.demoHeart != null) {
            try {
                cs.demoHeart.discard();
            } catch (Throwable ignored) {
            }
            cs.demoHeart = null;
        }
    }

    /** 收尾/中止：回收演示实体 + 清除演示掉落（含坚守者脚本击杀的原版掉落物，防白嫖）。 */
    private static void clearDemoEntities(ActiveCutscene cs) {
        if (cs.demoWarden != null) {
            try {
                if (cs.demoWarden.isAlive()) {
                    cs.demoWarden.discard();
                }
            } catch (Throwable ignored) {
            }
            cs.demoWarden = null;
        }
        clearDemoHeart(cs);
        try {
            Vec3 portal = cs.stage.getPortalAnchor();
            if (portal != null) {
                for (ItemEntity it : cs.level.getEntitiesOfClass(ItemEntity.class,
                        new AABB(portal.x - 6, portal.y - 6, portal.z - 6,
                                portal.x + 6, portal.y + 6, portal.z + 6))) {
                    it.discard();
                }
            }
        } catch (Throwable ignored) {
        }
    }

    // ==================== BOSS 执念散去 ====================

    private static void tickOutro(ActiveCutscene cs, double t) {
        if (!cs.outroStarted || !cs.boss.isAlive() || cs.killing) {
            return;
        }
        // 上浮（每 tick ~0.011 格 → 8s 约 1.8 格）+ 幽匿魂火
        try {
            cs.boss.setDeltaMovement(Vec3.ZERO);
            cs.boss.setPos(cs.boss.getX(), cs.boss.getY() + 0.011, cs.boss.getZ());
            if ((cs.boss.getId() + (int) (t * 20)) % 4 == 0) {
                cs.level.sendParticles(ParticleTypes.SCULK_SOUL,
                        cs.boss.getX(), cs.boss.getY() + cs.boss.getBbHeight() * 0.5, cs.boss.getZ(),
                        2, cs.boss.getBbWidth() * 0.4, cs.boss.getBbHeight() * 0.4, cs.boss.getBbWidth() * 0.4, 0.02);
            }
            if (t >= Plot3Timeline.OUTRO_INVISIBLE) {
                cs.boss.setInvisible(true);
            }
        } catch (Throwable ignored) {
        }
    }

    // ==================== 击杀 / 收尾 / 中止 ====================

    /** BOSS 真正死亡（156s 黑屏窗口内）：正常掉落与经验。 */
    private static void killBoss(ActiveCutscene cs) {
        if (cs.killing || !cs.boss.isAlive()) {
            return;
        }
        cs.killing = true;
        cs.boss.setNoAi(false);
        cs.boss.setSilent(false);
        cs.boss.kill();
        LOGGER.info("[plot3cg] boss defeated in blackout window");
    }

    /**
     * 收尾：回收相机盔甲架 + 演示实体 +（成功时）写每存档标记 + 玩家送回原点。
     *
     * @param grantReward true = 正常完成或跳过（写标记）；false = 异常中止（不写标记，解冻 BOSS）
     */
    private static void finishCutscene(ActiveCutscene cs, boolean grantReward) {
        if (cs.finished) {
            return;
        }
        cs.finished = true;

        // ⑨ 段跨维度注入：确保恢复真实世界渲染（幂等；正常⑩段已 finish，此处兜底异常中止）。
        try {
            if (ShadowWorldServer.isRunning()) {
                ShadowWorldServer.finish("plot3 cleanup");
            }
        } catch (Throwable ignored) {
        }

        // 玩家送回原点（跨维度中止时必须）
        try {
            if (cs.player.serverLevel() != cs.level) {
                cs.player.teleportTo(cs.level, cs.savedPlayerPos.x, cs.savedPlayerPos.y,
                        cs.savedPlayerPos.z, cs.player.getYRot(), 0.0F);
            } else {
                CutscenePlayerPin.pin(cs.player, cs.savedPlayerPos);
            }
        } catch (Throwable ignored) {
        }

        cs.camera.discard();
        clearDemoEntities(cs);
        cs.stage.release();
        CutsceneChunkGuard.release(cs.level, cs.guardedChunks);

        // 异常中止且 BOSS 仍存活 → 解冻还原，使其可继续战斗
        if (!grantReward && cs.boss.isAlive()) {
            cs.boss.setNoAi(false);
            cs.boss.setSilent(false);
            cs.boss.setInvisible(false);
            cs.boss.setYRot(cs.bossSavedYaw);
            cs.boss.setXRot(cs.bossSavedPitch);
            cs.boss.setYHeadRot(cs.bossSavedYaw);
        }

        if (grantReward) {
            Plot3CgState.get(cs.level.getServer()).markPlayed();
            LOGGER.info("[plot3cg] cutscene completed by {}", cs.player.getName().getString());
        } else {
            LOGGER.info("[plot3cg] cutscene aborted; boss unfrozen, nothing granted");
        }
        // 2.8.27：清理 BOSS 对话双向面向状态 + 通知客户端退出对话朝向模式
        BossDialogueFacing.end(cs.player);
        current = null;
    }

    /** 异常中止（玩家死亡/掉线）：通知客户端立即还原。 */
    private static void abortCurrent() {
        ActiveCutscene cs = current;
        if (cs == null) {
            return;
        }
        finishCutscene(cs, false);
        if (cs.player.connection != null) {
            NarrativePackets.INSTANCE.send(
                    PacketDistributor.PLAYER.with(() -> cs.player),
                    new Plot3CutsceneAbortPacket());
        }
    }

    // ==================== 跳过（C→S） ====================

    /**
     * 客户端长按空格 5 秒触发；渐黑开始后（{@code SKIP_LOCK}）跳过失效。
     *
     * @return true = 请求已被本处理器消费（无论是否接受跳过）
     */
    public static boolean handleSkipRequest(ServerPlayer player) {
        ActiveCutscene cs = current;
        if (cs == null || cs.player != player) {
            return false;
        }
        if (cs.finished) {
            return true;
        }
        // 墙钟判定：渐黑段内跳过失效
        if (cs.startWallMs != 0L
                && (System.currentTimeMillis() - cs.startWallMs) / 1000.0 >= Plot3Timeline.SKIP_LOCK) {
            return true; // 渐黑段内跳过失效
        }
        LOGGER.info("[plot3cg] skip requested by {}", player.getName().getString());
        killBoss(cs);
        finishCutscene(cs, true);
        return true;
    }

    // ==================== 玩家死亡 / 掉线 ====================

    @SubscribeEvent
    public static void onPlayerDeath(LivingDeathEvent event) {
        if (current != null && event.getEntity() == current.player) {
            LOGGER.info("[plot3cg] player died mid-cutscene — aborting");
            abortCurrent();
        }
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (current != null && event.getEntity() == current.player) {
            LOGGER.info("[plot3cg] player logged out mid-cutscene — aborting");
            abortCurrent();
        }
    }

    // ==================== 工具 ====================

    /**
     * 该实体是否为 plot3 触发 BOSS（咒翼灵骸）。
     *
     * <p>2.8.3：配置默认已从无效的 {@code cataclysm:void_shadow} 修正为
     * {@code cataclysm:maledictus}。但老存档的 config 文件里仍是旧值（Forge 默认值只对新
     * 生成的配置生效），故这里在配置值之外硬编码兜底接受 {@code cataclysm:maledictus}——
     * 只要实体确实是咒翼灵骸，无论配置串是否已更新都能触发正式演出，避免老包无演出。</p>
     */
    private static final ResourceLocation PLOT3_BOSS_MALADICTUS =
            new ResourceLocation("cataclysm", "maledictus");

    private static boolean isTriggerBoss(LivingEntity entity) {
        ResourceLocation key = ForgeRegistries.ENTITY_TYPES.getKey(entity.getType());
        if (key == null) {
            return false;
        }
        ResourceLocation expected = ResourceLocation.tryParse(CutsceneConfig.PLOT3_TRIGGER_BOSS_ID.get());
        return key.equals(expected) || key.equals(PLOT3_BOSS_MALADICTUS);
    }

    /** 该玩家是否处于任意过场演出 / 运镜测试中（防冲突）。 */
    private static boolean isBusy(ServerPlayer player) {
        return QueenBeeCutsceneHandler.isRunningFor(player)
                || ForestCutsceneHandler.isRunningFor(player)
                || DoomStarCutsceneHandler.isRunningFor(player)
                || Plot2CutsceneHandler.isRunningFor(player)
                || Plot4CutsceneHandler.isRunningFor(player)
                || HydeCutsceneHandler.isRunningFor(player)
                || RedKnightCutsceneHandler.isRunningFor(player)
                || PrologueCutsceneHandler.isRunningFor(player)
                || UnifiedCgHandler.isRunningFor(player)|| CutsceneTestManager.isActive(player);
    }

    /** 强制 from 面向 to（水平朝向 + 头部朝向 + 俯仰）。 */
    /**
     * 2.8.27：统一委托 {@link BossDialogueFacing}——0.55s smootherstep 平滑转向面对面，
     * 替代旧版瞬时 setYRot（BOSS 服务端权威 + 玩家侧包驱动客户端本地平滑）。
     */
    private static void faceTowards(Entity from, Entity to) {
        BossDialogueFacing.faceTowards(from, to);
    }

    /** 仅供调试：当前是否有进行中的演出。 */
    public static boolean isRunning() {
        return current != null;
    }

    /** 该玩家是否是当前演出的主角（指令防冲突用）。 */
    public static boolean isRunningFor(ServerPlayer player) {
        return current != null && current.player == player && !current.finished;
    }
}
