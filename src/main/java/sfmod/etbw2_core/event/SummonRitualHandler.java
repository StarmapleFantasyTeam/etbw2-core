package sfmod.etbw2_core.event;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.item.ItemTossEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.config.VisualConfigBridge;
import sfmod.etbw2_core.entity.AbyssalShadowTroll;
import sfmod.etbw2_core.init.ModEntities;
import sfmod.etbw2_core.init.ModItems;
import sfmod.etbw2_core.init.ModSounds;
import sfmod.etbw2_core.network.ModNetwork;

import javax.annotation.Nullable;
import java.util.*;

/**
 * BOSS召唤仪式处理器
 * 流程：玩家丢弃暗影之星（ItemEntity）→ 激活 → 投掷暗影能量场（ThrownShadowEnergyField）→ 仪式启动 → BOSS生成
 */
public class SummonRitualHandler {

    private static final Map<UUID, ActiveRitual> activeRituals = new HashMap<>();
    private static final List<ScheduledRitual> scheduledRituals = new ArrayList<>();
    private static final ResourceLocation SHADOW_FOREST = new ResourceLocation("shadowlands", "shadow_forest");

    /** 仪式爆炸视觉特效参数 */
    private static final double RITUAL_SHAKE_AMPLITUDE = 14.0;  // 起始震幅（度），明显
    private static final double RITUAL_SHAKE_DURATION = 3.5;    // 持续秒数，其后线性降到 0 停止
    private static final double RITUAL_KNOCKBACK = 10.0;        // 击退强度（约 10 格）
    private static final double RITUAL_EFFECT_RADIUS = 16.0;    // 击退作用半径（格）
    private static final double RITUAL_SHAKE_RADIUS = 64.0;     // 相机震动作用半径（格），覆盖整个竞技场

    /** 激活的暗影之星数据 */
    public static class ActiveRitual {
        public final BlockPos pos;
        public final ServerLevel level;
        public boolean ignited = false;

        ActiveRitual(BlockPos pos, ServerLevel level) {
            this.pos = pos;
            this.level = level;
        }
    }

    /** 已排期的仪式（用于粒子效果和延迟生成） */
    private static class ScheduledRitual {
        final ServerLevel level;
        final BlockPos pos;
        int tick = 0;

        ScheduledRitual(ServerLevel level, BlockPos pos) {
            this.level = level;
            this.pos = pos;
        }
    }

    /** 玩家丢弃暗影之星到地面 */
    @SubscribeEvent
    public static void onItemDrop(ItemTossEvent event) {
        var entity = event.getEntity();
        var stack = entity.getItem();
        var level = entity.level();
        if (!(level instanceof ServerLevel sl)) return;
        if (!stack.is(ModItems.SHADOW_STAR.get())) return;

        // 维度检查
        if (!level.dimension().location().equals(SHADOW_FOREST)) {
            if (event.getPlayer() != null) {
                event.getPlayer().sendSystemMessage(
                        net.minecraft.network.chat.Component.translatable("message.etbw2.ritual.wrong_dimension")
                                .withStyle(net.minecraft.network.chat.Style.EMPTY.withColor(0xFF5555)));
            }
            return;
        }

        activeRituals.put(entity.getUUID(), new ActiveRitual(entity.blockPosition(), sl));
        ShadowLoom.LOGGER.info("暗影之星已激活 at {}", entity.blockPosition());
    }

    /**
     * 供 ThrownShadowEnergyField 调用的公共方法
     * 暗影能量场投射物命中时尝试引燃附近的激活暗影之星
     */
    public static void tryIgniteRitual(Level level, BlockPos impactPos, @Nullable Entity thrower) {
        if (!(level instanceof ServerLevel sl)) return;

        // 寻找3格内的激活暗影之星
        UUID targetUuid = null;
        ActiveRitual target = null;
        for (var entry : activeRituals.entrySet()) {
            var ritual = entry.getValue();
            if (ritual.pos.closerThan(impactPos, 3) && !ritual.ignited && ritual.level == sl) {
                targetUuid = entry.getKey();
                target = ritual;
                break;
            }
        }

        if (target == null) return;
        target.ignited = true;
        scheduledRituals.add(new ScheduledRitual(sl, target.pos));
        ShadowLoom.LOGGER.info("暗影仪式启动 at {}", target.pos);

        // 清理所有过期暗影之星
        activeRituals.entrySet().removeIf(e -> e.getValue().level == sl);
    }

    /**
     * 每 tick（服务端、每个 Level 一次）推进仪式进度（粒子 → 爆炸 → BOSS生成）。
     * 用 LevelTickEvent 而非 LivingTickEvent，保证仪式计时严格按游戏 tick 推进，
     * 不会被同 tick 内大量实体重复累加，从而正确保持 5 秒蓄力节奏。
     */
    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (!(event.level instanceof ServerLevel sl)) return;
        if (scheduledRituals.isEmpty()) return;

        var it = scheduledRituals.iterator();
        while (it.hasNext()) {
            var ritual = it.next();
            if (ritual.level != sl) continue; // 只处理本维度的仪式
            ritual.tick++;

            BlockPos pos = ritual.pos;

            // 前100tick（5秒）：能量汇聚粒子；后 2 秒叠加逐级增强的相机震动（蓄压感）
            if (ritual.tick <= 100) {
                if (ritual.tick % 5 == 0) {
                    double r = 3.0 + Math.sin(ritual.tick * 0.1) * 1.5;
                    // 演出 / BOSS 特效档位同步：粒子数随共享档位缩放（full / reduced / off）
                    int gatherCount = VisualConfigBridge.scaleCount(8);
                    for (int p = 0; p < gatherCount; p++) {
                        double angle = sl.random.nextDouble() * Math.PI * 2;
                        sl.sendParticles(ParticleTypes.REVERSE_PORTAL,
                                pos.getX() + 0.5 + Math.cos(angle) * r,
                                pos.getY() + sl.random.nextDouble() * 4,
                                pos.getZ() + 0.5 + Math.sin(angle) * r,
                                1, 0, -0.1, 0, 0.05);
                    }
                }
                if (ritual.tick > 60 && ritual.tick % 20 == 0) {
                    double ramp = (ritual.tick - 60) / 40.0; // 0 → 1
                    ModNetwork.sendShakeToNear(sl, pos, RITUAL_SHAKE_RADIUS,
                            1.0 + 3.0 * ramp, 0.4);
                }
            }

            // 101tick：假爆炸（仅视觉）+ 击退 + 屏幕震动 + BOSS生成
            if (ritual.tick == 101) {
                // 假爆炸：无方块破坏、无伤害，仅触发音效与视觉
                sl.explode(null, pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5,
                        0.1f, false, Level.ExplosionInteraction.NONE);
                sl.playSound(null, pos, ModSounds.RITUAL_EXPLOSION.get(),
                        SoundSource.HOSTILE, 3f, 1f);

                // 假爆炸本身没有粒子，这里手动补上视觉爆炸
                spawnRitualExplosionParticles(sl, pos);

                // 10 格击退：把附近生物向外推开
                applyRitualKnockback(sl, pos);

                // 屏幕震动：14 度起步，3.5 秒内线性降到 0 后停止（原生实现，不依赖 boss-dialogs）
                // 半径用更大的 RITUAL_SHAKE_RADIUS，确保整个竞技场的玩家都能感受到
                ModNetwork.sendShakeToNear(sl, pos, RITUAL_SHAKE_RADIUS,
                        RITUAL_SHAKE_AMPLITUDE, RITUAL_SHAKE_DURATION);

                // 生成BOSS
                var troll = ModEntities.ABYSSAL_SHADOW_TROLL.get().create(sl);
                if (troll != null) {
                    troll.setPos(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5);
                    troll.setHomePos(pos);
                    AbyssalShadowTroll.registerActive(troll);
                    sl.addFreshEntity(troll);
                    // 入场演出（降临动画 + 无敌窗口 + 出场台词）由 setSpawning(true) 触发，
                    // 必须在 addFreshEntity 之后再置位，确保同步数据能广播给客户端
                    troll.setSpawning(true);

                    sl.playSound(null, pos, ModSounds.BOSS_FIGHT_MUSIC.get(),
                            SoundSource.MUSIC, 1f, 1f);
                    ShadowLoom.LOGGER.info("渊影·黯噬巨魔 降临于 {}", pos);
                }
                it.remove();
            }
        }
    }

    /** 假爆炸没有自带粒子，这里手动生成一圈爆炸视觉粒子（数量随共享演出档位缩放） */
    private static void spawnRitualExplosionParticles(ServerLevel sl, BlockPos pos) {
        double cx = pos.getX() + 0.5, cy = pos.getY() + 1.0, cz = pos.getZ() + 0.5;
        // 演出 / BOSS 特效档位同步：与汇聚粒子、激光特效共用同一档位源
        int burstCount = VisualConfigBridge.scaleCount(60);
        for (int i = 0; i < burstCount; i++) {
            double a = sl.random.nextDouble() * Math.PI * 2;
            double r = 1.0 + sl.random.nextDouble() * 4.0;
            double h = sl.random.nextDouble() * 5.0;
            sl.sendParticles(ParticleTypes.EXPLOSION,
                    cx + Math.cos(a) * r, cy + h, cz + Math.sin(a) * r,
                    1, 0, 0, 0, 0);
        }
        // EXPLOSION_EMITTER 只发 1 个（off 档时跳过），避免轻量档仍冒烟
        int emitterCount = VisualConfigBridge.scaleCount(1);
        if (emitterCount > 0) {
            sl.sendParticles(ParticleTypes.EXPLOSION_EMITTER, cx, cy, cz, emitterCount, 0, 0, 0, 0);
        }
        int smokeCount = VisualConfigBridge.scaleCount(12);
        if (smokeCount > 0) {
            sl.sendParticles(ParticleTypes.LARGE_SMOKE, cx, cy, cz, smokeCount, 1.5, 2.0, 1.5, 0.1);
        }
        int portalCount = VisualConfigBridge.scaleCount(30);
        if (portalCount > 0) {
            sl.sendParticles(ParticleTypes.REVERSE_PORTAL, cx, cy, cz, portalCount, 2.0, 3.0, 2.0, 0.2);
        }
    }

    /** 把爆炸中心附近（RITUAL_EFFECT_RADIUS 内）的所有生物向外击退约 10 格 */
    private static void applyRitualKnockback(ServerLevel sl, BlockPos pos) {
        double cx = pos.getX() + 0.5, cy = pos.getY() + 0.5, cz = pos.getZ() + 0.5;
        double r = RITUAL_EFFECT_RADIUS;
        AABB aabb = new AABB(cx - r, cy - r, cz - r, cx + r, cy + r, cz + r);
        for (LivingEntity e : sl.getEntitiesOfClass(LivingEntity.class, aabb)) {
            double dx = e.getX() - cx;
            double dz = e.getZ() - cz;
            double d = Math.sqrt(dx * dx + dz * dz);
            if (d > 0.001) {
                e.knockback(RITUAL_KNOCKBACK, dx / d, dz / d);
            } else {
                e.knockback(RITUAL_KNOCKBACK, sl.random.nextDouble() - 0.5, sl.random.nextDouble() - 0.5);
            }
        }
    }
}
