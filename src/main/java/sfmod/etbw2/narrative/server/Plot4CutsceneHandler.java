package sfmod.etbw2.narrative.server;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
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
import sfmod.etbw2.narrative.client.VisualConfig;
import sfmod.etbw2.narrative.cutscene.CutsceneConfig;
import sfmod.etbw2.narrative.cutscene.Plot4Timeline;
import sfmod.etbw2.narrative.network.NarrativePackets;
import sfmod.etbw2.narrative.network.Plot4CutsceneAbortPacket;
import sfmod.etbw2.narrative.network.Plot4CutsceneStartPacket;
import sfmod.etbw2.narrative.network.Plot4SfxPacket;

import javax.annotation.Nullable;
import java.util.concurrent.ThreadLocalRandom;

/**
 * plot4cg（《污秽之源》· 先驱者濒死过场）服务端剧情处理器：由 cataclysm 先驱者
 * （默认 {@code cataclysm:harbinger}）被玩家造成致死伤时触发——拦截死亡、冻结 BOSS、
 * 开始演出。
 *
 * <p><b>触发</b>：{@code LivingHurtEvent}（{@code health - amount <= 0}）由玩家造成时——
 * 取消伤害、冻结 BOSS、开始演出；演出期间 BOSS 全程<b>存活不死</b>，机身随机迸出
 * <b>偶发爆炸粒子 + 少量烟雾粒子</b>表现核心故障态（剧情的一部分）；仅在结尾
 * （{@code Plot4Timeline.KILL_AT}）由服务端真正击杀（真死，正常掉落与经验；原生死亡动画由死亡运镜拍摄）。
 * 每存档只播一次，已播放则按普通死亡处理（不再拦截）；中途异常中止不写标记，可重新触发。</p>
 */
@Mod.EventBusSubscriber(modid = Etbw2Narrative.MOD_ID)
public final class Plot4CutsceneHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    /** 故障粒子：爆炸爆点的最大随机间隔（tick）。 */
    private static final int PARTICLE_EXPLOSION_MAX_INTERVAL = 100;
    /** 故障粒子：烟雾絮片的最小/最大随机间隔（tick）。 */
    private static final int PARTICLE_SMOKE_MIN_INTERVAL = 8;
    private static final int PARTICLE_SMOKE_MAX_INTERVAL = 24;

    @Nullable
    private static ActiveCutscene current;

    /** 一次进行中的演出（同一时刻最多一场，全存档共用）。 */
    private static final class ActiveCutscene {
        final ServerPlayer player;
        final Mob boss;
        final ServerLevel level;
        final float bossSavedYaw;
        final float bossSavedPitch;
        final CutsceneCameraRig camera = new CutsceneCameraRig();
        int tick;
        /** v1.8.7：演出墙钟锚点（开播时刻）——节点按真实秒触发，服务端 tick 卡顿不再拖慢节点。 */
        long startWallMs;
        /** v1.8.7：击杀收尾节点一次性门（墙钟下不再用 tick 精确相等）。 */
        boolean restoreFired;
        int nextExplosionTick;
        int nextSmokeTick;
        boolean killing;
        boolean finished;
        /** 2.3.9：演出前玩家无敌标志存档（finish 还原）——演出期间玩家被环境/BGM 群系效果
         * 持续扣血 → 受伤晃动（bobHurt）叠加在电影机位上 = 实测的「疯狂抽搐」，且跳过 14s 后
         * 仍有玩家掉血死亡的实测案例。与蜂后 CG 同款模式。 */
        boolean playerInvulnSaved;
        /** 2.3.6：死亡动画结束（实体清除）瞬间爆炸特效一次性门。 */
        boolean explosionFired;
        /** 2.2.7：污秽群系实景切镜状态机（未装 defiledlands / 降级时全程休眠）。 */
        final Plot4DefiledStage sceneStage;

        ActiveCutscene(ServerPlayer player, Mob boss, ServerLevel level, float yaw, float pitch) {
            this.player = player;
            this.boss = boss;
            this.level = level;
            this.bossSavedYaw = yaw;
            this.bossSavedPitch = pitch;
            this.sceneStage = new Plot4DefiledStage(level, player, boss, camera, player.position());
        }
    }

    private Plot4CutsceneHandler() {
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
        if (!CutsceneConfig.PLOT4_CG_ENABLED.get()) {
            return;
        }
        if (!isTriggerBoss(entity) || !(entity instanceof Mob boss)) {
            return;
        }
        // 每存档只播一次
        if (entity.level().getServer() == null
                || Plot4CgState.get(entity.level().getServer()).isPlayed()) {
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

        // 拦截致死伤，开始演出（BOSS 冻结，结尾真实击杀）
        event.setCanceled(true);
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

            ThreadLocalRandom rnd = ThreadLocalRandom.current();
            current = new ActiveCutscene(player, boss, level, boss.getYRot(), boss.getXRot());
            // 2.3.9：演出期玩家无敌（防环境扣血 → 受伤晃动污染电影机位 / 演出后意外死亡）
            current.playerInvulnSaved = player.isInvulnerable();
            player.setInvulnerable(true);
            current.sceneStage.start();
            current.nextExplosionTick = Plot4Timeline.ticks(1.5) + rnd.nextInt(PARTICLE_EXPLOSION_MAX_INTERVAL);
            current.nextSmokeTick = Plot4Timeline.ticks(1.5) + rnd.nextInt(PARTICLE_SMOKE_MAX_INTERVAL);

            // 服务端相机装置（隐形盔甲架）
            int cameraId = current.camera.spawn(level, player);

            NarrativePackets.INSTANCE.send(
                    PacketDistributor.PLAYER.with(() -> player),
                    new Plot4CutsceneStartPacket(cameraId,
                            CutsceneConfig.PLOT4_MUSIC_SUPPRESS_SECONDS.get(), player.getYRot(),
                            boss.getId()));

            LOGGER.info("[plot4cg] cutscene started: player={} boss={} at {}",
                    player.getName().getString(), boss.getId(), boss.blockPosition().toShortString());
        } catch (Throwable t) {
            LOGGER.warn("[plot4cg] failed to start cutscene: {}", t.toString());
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
        // v1.8.7：墙钟时间轴——服务端 tick 在手机端卡顿时严重滞后（实测 15s behind），
        // 所有节点晚触发；首个演出 tick 锚定墙钟、节点按真实秒触发（对齐客户端墙钟）。
        if (cs.startWallMs == 0L) {
            cs.startWallMs = System.currentTimeMillis();
        }
        double t = (System.currentTimeMillis() - cs.startWallMs) / 1000.0;

        // —— 2.2.7 污秽群系实景切镜状态机（选址/预载/切出/切回；可能传送玩家，
        //     必须在面向强制与粒子调度之前执行）——
        try {
            cs.sceneStage.tick(t);
        } catch (Throwable tt) {
            LOGGER.warn("[plot4cg][scene] stage tick failed: {}", tt.toString());
        }
        boolean away = cs.sceneStage.isPlayerAway();

        // —— 异常中止检测 ——
        if (!cs.player.isAlive() || cs.player.hasDisconnected() || cs.player.serverLevel() != cs.level) {
            LOGGER.info("[plot4cg] player lost/dead/left — aborting cutscene");
            abortCurrent();
            return;
        }
        if (!cs.killing && t < Plot4Timeline.KILL_AT
                && (!cs.boss.isAlive() || cs.boss.isRemoved() || cs.boss.level() != cs.level)) {
            LOGGER.info("[plot4cg] boss lost — aborting cutscene");
            abortCurrent();
            return;
        }

        // —— 面向强制：BOSS 面对玩家、玩家面对 BOSS（死亡运镜段与死亡动画期间停用）——
        if (!away) {
            if (cs.boss.isAlive() && !cs.killing) {
                faceTowards(cs.boss, cs.player);
            }
            if (cs.player.isAlive() && t < Plot4Timeline.KILL_AT + 1.0) {
                faceTowards(cs.player, cs.boss);
            }
        }

        // —— 故障态粒子（剧情演出的一部分）：偶发爆炸 + 少量烟雾 ——
        if (cs.boss.isAlive() && !cs.killing && t >= 1.5 && t < Plot4Timeline.KILL_AT) {
            spawnMalfunctionParticles(cs);
        }

        // —— 2.3.6 结尾真实击杀（KILL_AT：先驱者原生死亡动画由此开始，由死亡运镜拍摄）——
        if (!cs.restoreFired && t >= Plot4Timeline.KILL_AT && !away) {
            cs.restoreFired = true;
            killBoss(cs);
        }
        // —— 2.3.6 死亡动画结束（实体被清除）瞬间：爆炸特效（与客户端白屏同帧）——
        // 客户端同样以实体清除瞬间触发白屏，双侧判定对齐。
        if (cs.killing && !cs.explosionFired && cs.boss.isRemoved()) {
            cs.explosionFired = true;
            double bx = cs.boss.getX();
            double by = cs.boss.getY() + cs.boss.getBbHeight() * 0.5;
            double bz = cs.boss.getZ();
            float ps = particleScale();
            cs.level.sendParticles(ParticleTypes.EXPLOSION, bx, by, bz, scaleCount(3, ps), 0.6, 0.6, 0.6, 1.0);
            cs.level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, bx, by, bz, scaleCount(1, ps), 0.0, 0.0, 0.0, 1.0);
            cs.level.sendParticles(ParticleTypes.LARGE_SMOKE, bx, by, bz,
                    scaleCount(12, ps), 1.2, 1.0, 1.2, 0.05);
            cs.level.playSound(null, bx, by, bz,
                    SoundEvents.GENERIC_EXPLODE, SoundSource.HOSTILE, 2.0F, 0.8F);
            LOGGER.info("[plot4cg] harbinger death animation finished — explosion FX fired");
        }
        // —— 安全超时（客户端异常未走完时间轴时强制收尾）——
        if (t > Plot4Timeline.TOTAL + 10.0) {
            LOGGER.warn("[plot4cg] timeline stalled — force finishing");
            finishCutscene(cs, true);
        }
    }

    /** 2.4.7 粒子倍率：从视觉偏好 particles 旋钮读（full=1 / reduced=0.5 / off=0）。 */
    private static float particleScale() {
        try {
            String mode = VisualConfig.knobValue(VisualConfig.PARTICLES);
            if ("off".equalsIgnoreCase(mode)) {
                return 0.0F;
            }
            if ("reduced".equalsIgnoreCase(mode)) {
                return 0.5F;
            }
            return 1.0F;
        } catch (Throwable t) {
            return 1.0F;  // 配置读取异常时保守用全量，绝不影响剧情
        }
    }

    /** 按倍率缩放粒子数量，至少 0（纯视觉节点可被轻量档完全关掉）。 */
    private static int scaleCount(int base, float scale) {
        return Math.round(base * scale);
    }

    /** 故障态粒子：随机间隔的爆炸爆点 + 稀疏烟雾絮片（围绕 BOSS 本体）。 */
    private static void spawnMalfunctionParticles(ActiveCutscene cs) {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        double x = cs.boss.getX();
        double y = cs.boss.getY() + cs.boss.getBbHeight() * 0.5;
        double z = cs.boss.getZ();
        float ps = particleScale();
        if (ps <= 0.0F) {
            return;  // 轻量档关闭纯视觉粒子节点
        }

        if (cs.tick >= cs.nextExplosionTick) {
            cs.nextExplosionTick = cs.tick + rnd.nextInt(PARTICLE_EXPLOSION_MAX_INTERVAL / 2,
                    PARTICLE_EXPLOSION_MAX_INTERVAL);
            // 爆点：本体随机偏移处一枚爆炸 + 环绕 4~6 粒烟雾
            double ex = x + rnd.nextDouble(-1.2, 1.2);
            double ey = y + rnd.nextDouble(-0.6, 1.0);
            double ez = z + rnd.nextDouble(-1.2, 1.2);
            cs.level.sendParticles(ParticleTypes.EXPLOSION, ex, ey, ez, Math.max(1, scaleCount(1, ps)), 0.0, 0.0, 0.0, 1.0);
            cs.level.sendParticles(ParticleTypes.LARGE_SMOKE, ex, ey, ez,
                    Math.max(1, scaleCount(4 + rnd.nextInt(3), ps)), 0.4, 0.4, 0.4, 0.02);
            // 2.2.7：爆点同步机械损坏音效（2D SFX；实景段玩家远离 BOSS，不播）
            if (CutsceneConfig.PLOT4_SFX_ENABLED.get() && !cs.sceneStage.isPlayerAway()) {
                NarrativePackets.INSTANCE.send(PacketDistributor.PLAYER.with(() -> cs.player),
                        new Plot4SfxPacket());
            }
        }

        if (cs.tick >= cs.nextSmokeTick) {
            cs.nextSmokeTick = cs.tick + rnd.nextInt(PARTICLE_SMOKE_MIN_INTERVAL, PARTICLE_SMOKE_MAX_INTERVAL);
            // 稀疏烟雾：机身缝隙逸出 1~2 粒
            cs.level.sendParticles(ParticleTypes.SMOKE, x, y + 0.2, z,
                    Math.max(1, scaleCount(1 + rnd.nextInt(2), ps)),
                    cs.boss.getBbWidth() * 0.4, 0.3, cs.boss.getBbWidth() * 0.4, 0.01);
        }
    }

    // ==================== 击杀 / 收尾 / 中止 ====================

    /** BOSS 真正死亡（CG 结尾）：正常掉落与经验，死亡动画由演出相机拍摄。 */
    private static void killBoss(ActiveCutscene cs) {
        if (cs.killing || !cs.boss.isAlive()) {
            return;
        }
        cs.killing = true;
        cs.boss.setNoAi(false);
        cs.boss.setSilent(false);
        cs.boss.kill();
        LOGGER.info("[plot4cg] harbinger defeated at cutscene end");
    }

    /**
     * 收尾：回收相机盔甲架 +（成功时）写每存档标记。
     *
     * @param grantReward true = 正常完成或跳过（写标记）；false = 异常中止（不写标记，解冻 BOSS）
     */
    private static void finishCutscene(ActiveCutscene cs, boolean grantReward) {
        if (cs.finished) {
            return;
        }
        cs.finished = true;
        // 2.3.9：还原玩家无敌标志（无论完成/跳过/中止）
        cs.player.setInvulnerable(cs.playerInvulnSaved);
        // 2.2.7：实景段收尾——玩家若仍在群系立即传回 + 通知客户端退出切镜黑幕
        try {
            cs.sceneStage.abortOnFinish();
        } catch (Throwable tt) {
            LOGGER.warn("[plot4cg][scene] stage finish failed: {}", tt.toString());
        }
        cs.camera.discard();

        // 异常中止且 BOSS 仍存活 → 解冻还原，使其可继续战斗
        if (!grantReward && cs.boss.isAlive()) {
            cs.boss.setNoAi(false);
            cs.boss.setSilent(false);
            cs.boss.setYRot(cs.bossSavedYaw);
            cs.boss.setXRot(cs.bossSavedPitch);
            cs.boss.setYHeadRot(cs.bossSavedYaw);
        }

        if (grantReward) {
            Plot4CgState.get(cs.level.getServer()).markPlayed();
            LOGGER.info("[plot4cg] cutscene completed by {}", cs.player.getName().getString());
        } else {
            LOGGER.info("[plot4cg] cutscene aborted; boss unfrozen, nothing granted");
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
                    new Plot4CutsceneAbortPacket());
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
        // v1.8.7：墙钟判定（handleSkipRequest 无 t 变量，直接按锚点换算真实秒）
        if (cs.startWallMs != 0L
                && (System.currentTimeMillis() - cs.startWallMs) / 1000.0 >= Plot4Timeline.SKIP_LOCK) {
            return true; // 渐黑段内跳过失效
        }
        LOGGER.info("[plot4cg] skip requested by {}", player.getName().getString());
        killBoss(cs);
        finishCutscene(cs, true);
        return true;
    }

    // ==================== 玩家死亡 / 掉线 ====================

    @SubscribeEvent
    public static void onPlayerDeath(LivingDeathEvent event) {
        if (current != null && event.getEntity() == current.player) {
            LOGGER.info("[plot4cg] player died mid-cutscene — aborting");
            abortCurrent();
        }
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (current != null && event.getEntity() == current.player) {
            LOGGER.info("[plot4cg] player logged out mid-cutscene — aborting");
            abortCurrent();
        }
    }

    // ==================== 工具 ====================

    /** 该实体是否为配置的触发 BOSS（默认 cataclysm:harbinger）。 */
    private static boolean isTriggerBoss(LivingEntity entity) {
        ResourceLocation expected = ResourceLocation.tryParse(CutsceneConfig.PLOT4_TRIGGER_BOSS_ID.get());
        return expected != null && ForgeRegistries.ENTITY_TYPES
                .getKey(entity.getType()).equals(expected);
    }

    /** 该玩家是否处于任意过场演出 / 运镜测试中（防冲突）。 */
    private static boolean isBusy(ServerPlayer player) {
        return QueenBeeCutsceneHandler.isRunningFor(player)
                || ForestCutsceneHandler.isRunningFor(player)
                || DoomStarCutsceneHandler.isRunningFor(player)
                || Plot2CutsceneHandler.isRunningFor(player)
                || Plot3CutsceneHandler.isRunningFor(player)
                || Plot4CutsceneHandler.isRunningFor(player)
                || HydeCutsceneHandler.isRunningFor(player)
                || RedKnightCutsceneHandler.isRunningFor(player)
                || sfmod.etbw2.narrative.server.PrologueCutsceneHandler.isRunningFor(player)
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
