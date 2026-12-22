package sfmod.etbw2.narrative.server;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.cutscene.MournersTimeline;
import sfmod.etbw2.narrative.network.MournersBossSwapPacket;
import sfmod.etbw2.narrative.network.NarrativePackets;
import net.minecraftforge.network.PacketDistributor;

/**
 * 悼亡者时间扭曲出场（{@code mourners_boss_spawn}，v3 #16）<b>测试模式</b>服务端状态机。
 *
 * <p>由 {@link CutsceneTestManager} 在 {@code /etbw2 play_cg mourners_boss_spawn} 时创建，
 * 逐 tick 按 {@link MournersTimeline} 驱动：演示毁灭者初始态（NoAi + 无敌）→ 时间加速到
 * 次日正午 6000 tick → 暗影之日 → 毁灭者散发暗紫光束（末影龙死亡光效配色，改用暗影紫）
 * → 爆炸清除毁灭者并在原地生成演示悼亡者 → 名幕 → 演完 {@code /kill} 演示悼亡者便于调试。</p>
 *
 * <p><b>正式触发链仅预留、当前不实装</b>（状态保持 {@code ~}）：本类只服务于测试模式，
 * 不监听真实击杀毁灭者事件，也不改动 defiledlands / bosses-enhance 的原版仪式。</p>
 */
public final class MournersTestStage {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    private static final ResourceLocation DESTROYER_ID = new ResourceLocation("defiledlands", "the_destroyer");
    private static final ResourceLocation MOURNER_ID = new ResourceLocation("defiledlands", "the_mourner");

    private final ServerPlayer player;
    private final ServerLevel level;
    private final Vec3 anchor;
    private final float yaw;

    /** 演示实体：先毁灭者（初始态），爆炸后替换为悼亡者。 */
    private Mob destroyer;
    private Mob mourner;

    // ---- 阶段门控状态机（2026-12-18 重构 · 用户权威规格 §8.12.2）----
    /**
     * 仪式演出阶段（严格按用户给定时序，服务端 tick 驱动，非固定演出时间轴）：
     * <ol>
     *   <li>{@link #TIME_RUSH}：每 tick dayTime += 50，正向推进到下一个正午 6000；</li>
     *   <li>{@link #LOCKED_WAIT}：门控＝时间到 6000，锁昼夜 + 5s 暗影之日强制触发计时器；</li>
     *   <li>{@link #SHADOW_SUN}：5s 到，强制触发暗影之日；</li>
     *   <li>{@link #SUMMON}：暗影之日触发瞬间 despawn 毁灭者 + 召唤悼亡者（原版仪式特效）；</li>
     *   <li>{@link #DONE}：召唤完成，等待名幕结束。</li>
     * </ol>
     */
    private enum RitualPhase { TIME_RUSH, LOCKED_WAIT, SHADOW_SUN, SUMMON, DONE }

    private RitualPhase phase = RitualPhase.TIME_RUSH;
    private long targetNoon;             // 下一个正午 6000（>= savedDayTime，杜绝倒流）
    private int lockedWaitTicks;         // 锁时间后的 5s 计时器
    private boolean shadowDone;
    private boolean exploded;
    private boolean mournerKilled;
    private long savedDayTime;
    private boolean savedDaylight;
    private boolean timeOverridden;
    private ShadowFogBridge.ShadowSession shadowSession;

    /** 光束粒子发射的下一 tick（服务端 tick 计数）。 */
    private int nextBeamTick;

    public MournersTestStage(ServerPlayer player, Vec3 anchor, float yaw) {
        this.player = player;
        this.level = player.serverLevel();
        this.anchor = anchor;
        this.yaw = yaw;
    }

    /** 布置演示实体（毁灭者初始态，NoAi + 无敌 + 静音）。失败时返回 false，测试仍可播放运镜。 */
    public boolean start() {
        try {
            savedDayTime = level.getDayTime();
            savedDaylight = level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DAYLIGHT);
            // 目标＝下一个正午 6000（始终 >= 起点，杜绝时间倒流）
            targetNoon = MournersTimeline.nextNoon6000(savedDayTime);
            phase = RitualPhase.TIME_RUSH;
            lockedWaitTicks = 0;
            destroyer = spawnBoss(DESTROYER_ID, anchor);
            if (destroyer != null) {
                LOGGER.info("[mourners][test] demo destroyer spawned (id={}, pos={})",
                        destroyer.getId(), destroyer.position());
            } else {
                LOGGER.warn("[mourners][test] defiledlands:the_destroyer unavailable — 运镜用兜底坐标");
            }
            return true;
        } catch (Throwable t) {
            LOGGER.warn("[mourners][test] stage start failed: {}", t.toString());
            return false;
        }
    }

    /** 当前演示 BOSS 实体 id（起始包下发给客户端取机位坐标；0 = 无）。 */
    public int currentBossEntityId() {
        if (mourner != null && mourner.isAlive()) {
            return mourner.getId();
        }
        if (destroyer != null && destroyer.isAlive()) {
            return destroyer.getId();
        }
        return 0;
    }

    /** 世界坐标锚点（兜底：实体生成失败时给客户端一个确定坐标）。 */
    public Vec3 anchor() {
        return anchor;
    }

    /**
     * 逐 tick 驱动（serverTick = 服务端 tick 计数；t = 客户端演出秒，仅用于光束粒子/收尾，不再驱动时间门控）。
     *
     * <p>阶段门控严格按用户 §8.12.2 规格：TIME_RUSH（每 tick +50 到 6000）→ LOCKED_WAIT（锁时间+5s）
     * → SHADOW_SUN（强制暗影之日）→ SUMMON（despawn 毁灭者 + 召唤悼亡者）。世界时间不再按演出秒插值，
     * 杜绝倒流与固定时长限速。</p>
     */
    public void tick(double t, int serverTick) {
        try {
            switch (phase) {
                case TIME_RUSH -> tickTimeRush();
                case LOCKED_WAIT -> tickLockedWait();
                case SHADOW_SUN -> tickShadowSun();
                case SUMMON -> {
                    // 召唤完成：后续光束/爆炸/名幕由客户端演出秒轴驱动（纯视觉），本阶段仅推进粒子
                    tickSummonVisuals(t, serverTick);
                }
                case DONE -> {
                    // 演完立即 /kill 演示悼亡者（测试模式专属，正式链不击杀）
                    if (!mournerKilled && t >= MournersTimeline.TITLE_END) {
                        mournerKilled = true;
                        killMourner();
                    }
                }
                default -> { }
            }
        } catch (Throwable t2) {
            LOGGER.warn("[mourners][test] stage tick failed: {}", t2.toString());
        }
    }

    /** 阶段①：每 tick dayTime +50（50 倍速），正向推进到下一个正午 6000；到点锁昼夜。 */
    private void tickTimeRush() {
        if (!timeOverridden) {
            level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT)
                    .set(false, level.getServer());
            timeOverridden = true;
            LOGGER.info("[mourners][test] time rush started (daylight off, savedDayTime={}, targetNoon={}, +{} /tick)",
                    savedDayTime, targetNoon, MournersTimeline.DAYTIME_PER_TICK);
        }
        long cur = level.getDayTime();
        long next = Math.min(targetNoon, cur + MournersTimeline.DAYTIME_PER_TICK);
        level.setDayTime(next);
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetTimePacket(
                level.getGameTime(), next, false));
        if (next >= targetNoon) {
            // 门控＝时间已走到 6000 → 锁时间（daylight 已 off，dayTime 钉死 6000）+ 5s 计时器
            level.setDayTime(targetNoon);
            player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetTimePacket(
                    level.getGameTime(), targetNoon, false));
            lockedWaitTicks = MournersTimeline.SHADOW_FORCE_DELAY_TICKS;
            phase = RitualPhase.LOCKED_WAIT;
            LOGGER.info("[mourners][test] time gate reached 6000 — locked, wait {} ticks for shadow sun",
                    lockedWaitTicks);
        }
    }

    /** 阶段②：锁时间后倒计 5s，到点强制触发暗影之日。 */
    private void tickLockedWait() {
        if (lockedWaitTicks > 0) {
            lockedWaitTicks--;
            return;
        }
        phase = RitualPhase.SHADOW_SUN;
        LOGGER.info("[mourners][test] 5s lock elapsed — forcing shadow sun");
    }

    /** 阶段③：强制触发暗影之日；触发瞬间进入召唤阶段，但实体替换推迟到 EXPLODE_AT（与白屏同步）。 */
    private void tickShadowSun() {
        if (!shadowDone) {
            shadowDone = true;
            level.setDayTime(targetNoon);
            shadowSession = ShadowFogBridge.activate(level);
            LOGGER.info("[mourners][test] shadow sun activated (shadowSun={})", shadowSession != null);
        }
        // 2026-12-19：不再在暗影之日触发瞬间就换实体。毁灭者保留到 EXPLODE_AT，
        // 与客户端满白峰值同帧替换——杜绝「先变悼亡者、运镜结束后才渐白」的错位。
        phase = RitualPhase.SUMMON;
    }

    /** 阶段④：暗紫光束汇聚 → 到 EXPLODE_AT 在满白遮罩下换实体（纯视觉，按权威演出秒轴）。 */
    private void tickSummonVisuals(double t, int serverTick) {
        // 暗紫光束汇聚（BEAM_START → EXPLODE_AT）：毁灭者仍在，白幕同步渐白
        if (nextBeamTick == 0 && t >= MournersTimeline.BEAM_START) {
            nextBeamTick = serverTick;
        }
        if (!exploded && t < MournersTimeline.EXPLODE_AT && nextBeamTick > 0) {
            emitBeamParticles(serverTick);
        }
        if (!exploded && t >= MournersTimeline.EXPLODE_AT) {
            // 满白峰值：此刻 despawn 毁灭者 + 召唤悼亡者，切换被白屏遮住。
            // t 来自客户端权威演出时钟（单调 max、抗回退），与 whiteFlashAlpha 同一基准。
            exploded = true;
            doExplodeAndSwap();
            phase = RitualPhase.DONE;
        }
    }

    /** 暗紫光束：毁灭者本体向上汇聚的暗紫色粒子柱（末影龙死亡光效的暗影紫配色）。 */
    private void emitBeamParticles(int serverTick) {
        if (nextBeamTick > serverTick) {
            return;
        }
        nextBeamTick = serverTick + 2;  // 每 2 tick 一束，避免过密
        Mob boss = (mourner != null && mourner.isAlive()) ? mourner : destroyer;
        if (boss == null || !boss.isAlive()) {
            return;
        }
        double x = boss.getX();
        double y = boss.getY();
        double z = boss.getZ();
        // 暗影紫系：PORTAL（暗紫）作主色 + ENCHANT / DRAGON_BREATH 作上升流光
        level.sendParticles(ParticleTypes.PORTAL, x, y + 0.5, z, 6, 0.5, 0.8, 0.5, 0.02);
        level.sendParticles(ParticleTypes.ENCHANT, x, y + 0.3, z, 4, 0.7, 1.4, 0.7, 0.01);
        level.sendParticles(ParticleTypes.DRAGON_BREATH, x, y + 0.2, z, 2, 0.3, 1.8, 0.3, 0.005);
        for (int i = 1; i <= 6; i++) {
            level.sendParticles(ParticleTypes.PORTAL, x, y + i * 0.9, z, 2, 0.28, 0.18, 0.28, 0.0);
        }
    }

    /** 爆炸：清除毁灭者 → 原地生成悼亡者 → 紫粒子爆发 + 爆炸音效 → 通知客户端换机位目标。 */
    private void doExplodeAndSwap() {
        double x = anchor.x;
        double y = anchor.y;
        double z = anchor.z;
        if (destroyer != null && destroyer.isAlive()) {
            x = destroyer.getX();
            y = destroyer.getY();
            z = destroyer.getZ();
            destroyer.discard();
        }
        // 紫色粒子大爆发
        level.sendParticles(ParticleTypes.EXPLOSION, x, y + 1.0, z, 3, 0.6, 0.6, 0.6, 1.0);
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, x, y + 1.0, z, 1, 0.0, 0.0, 0.0, 1.0);
        level.sendParticles(ParticleTypes.PORTAL, x, y + 1.0, z, 40, 1.6, 2.2, 1.6, 0.08);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, x, y + 1.0, z, 12, 1.2, 1.0, 1.2, 0.05);
        level.playSound(null, x, y + 1.0, z, SoundEvents.GENERIC_EXPLODE, SoundSource.HOSTILE, 2.0F, 0.8F);

        // 原地生成演示悼亡者（NoAi + 静音；保留存活供名幕拍摄，演完 kill）
        mourner = spawnBoss(MOURNER_ID, new Vec3(x, y, z));
        if (mourner != null) {
            mourner.setNoAi(true);
            mourner.setInvulnerable(true);
            mourner.setSilent(true);
        }
        // 通知客户端切换机位目标（毁灭者 id → 悼亡者 id）+ 坐标
        NarrativePackets.INSTANCE.send(PacketDistributor.PLAYER.with(() -> player),
                new MournersBossSwapPacket(currentBossEntityId(), x, y + 1.0, z));
        LOGGER.info("[mourners][test] exploded & swapped to mourner (id={}, pos={})",
                mourner != null ? mourner.getId() : 0, new Vec3(x, y, z));
    }

    /** 演完立即 /kill 演示悼亡者（测试模式便于调试；正式链不击杀）。 */
    private void killMourner() {
        if (mourner != null && mourner.isAlive()) {
            mourner.setInvulnerable(false);
            mourner.kill();
            LOGGER.info("[mourners][test] demo mourner killed at end (test-only, id={})", mourner.getId());
        }
    }

    /** 通用 BOSS 生成（软依赖 defiledlands，NoAi + 无敌 + 满血 + 静音 + 面朝玩家）。 */
    private Mob spawnBoss(ResourceLocation id, Vec3 pos) {
        try {
            if (!ModList.get().isLoaded("defiledlands")) {
                return null;
            }
            EntityType<?> type = ForgeRegistries.ENTITY_TYPES.getValue(id);
            if (type == null) {
                return null;
            }
            Entity raw = type.create(level);
            if (!(raw instanceof Mob boss)) {
                return null;
            }
            boss.moveTo(pos.x, pos.y, pos.z, yaw, 0.0F);
            boss.setNoAi(true);
            boss.setInvulnerable(true);
            boss.setHealth(boss.getMaxHealth());
            boss.setSilent(true);
            level.addFreshEntity(boss);
            return boss;
        } catch (Throwable t) {
            LOGGER.warn("[mourners][test] spawn {} failed: {}", id, t.toString());
            return null;
        }
    }

    /** 清理：还原世界时间 / 暗影之日 + 丢弃演示实体。所有结束路径统一调用，幂等。 */
    public void restore() {
        try {
            if (timeOverridden) {
                level.setDayTime(savedDayTime);
                level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT)
                        .set(savedDaylight, level.getServer());
                player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetTimePacket(
                        level.getGameTime(), level.getDayTime(), true));
                timeOverridden = false;
            }
            if (shadowSession != null || shadowDone) {
                ShadowFogBridge.deactivate(level, shadowSession);
                shadowSession = null;
            }
        } catch (Throwable ignored) {
        }
        if (destroyer != null) {
            try { destroyer.discard(); } catch (Throwable ignored) {}
            destroyer = null;
        }
        if (mourner != null) {
            try { mourner.discard(); } catch (Throwable ignored) {}
            mourner = null;
        }
        LOGGER.info("[mourners][test] stage restored (time/shadow/boss cleaned)");
    }
}
