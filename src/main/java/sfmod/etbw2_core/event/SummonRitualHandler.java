package sfmod.etbw2_core.event;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.entity.item.ItemTossEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import sfmod.etbw2_core.ShadowLoom;
import sfmod.etbw2_core.entity.AbyssalShadowTroll;
import sfmod.etbw2_core.init.ModEntities;
import sfmod.etbw2_core.init.ModItems;
import sfmod.etbw2_core.init.ModSounds;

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
     * 每tick处理仪式进度（粒子 → 爆炸 → BOSS生成）
     */
    @SubscribeEvent
    public void onLivingTick(LivingEvent.LivingTickEvent event) {
        if (scheduledRituals.isEmpty()) return;
        if (!(event.getEntity().level() instanceof ServerLevel)) return;

        var it = scheduledRituals.iterator();
        while (it.hasNext()) {
            var ritual = it.next();
            ritual.tick++;

            BlockPos pos = ritual.pos;
            ServerLevel sl = ritual.level;

            // 前100tick（5秒）：能量汇聚粒子
            if (ritual.tick <= 100 && ritual.tick % 5 == 0) {
                double r = 3.0 + Math.sin(ritual.tick * 0.1) * 1.5;
                for (int p = 0; p < 8; p++) {
                    double angle = sl.random.nextDouble() * Math.PI * 2;
                    sl.sendParticles(ParticleTypes.REVERSE_PORTAL,
                            pos.getX() + 0.5 + Math.cos(angle) * r,
                            pos.getY() + sl.random.nextDouble() * 4,
                            pos.getZ() + 0.5 + Math.sin(angle) * r,
                            1, 0, -0.1, 0, 0.05);
                }
            }

            // 101tick：爆炸 + BOSS生成
            if (ritual.tick == 101) {
                sl.explode(null, pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5,
                        0.1f, false, Level.ExplosionInteraction.NONE);
                sl.playSound(null, pos, ModSounds.RITUAL_EXPLOSION.get(),
                        SoundSource.HOSTILE, 3f, 1f);

                // 生成BOSS
                var troll = ModEntities.ABYSSAL_SHADOW_TROLL.get().create(sl);
                if (troll != null) {
                    troll.setPos(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5);
                    troll.setHomePos(pos);
                    troll.setSpawning(true);
                    sl.addFreshEntity(troll);

                    sl.playSound(null, pos, ModSounds.BOSS_FIGHT_MUSIC.get(),
                            SoundSource.MUSIC, 1f, 1f);
                    ShadowLoom.LOGGER.info("渊影·黯噬巨魔 降临于 {}", pos);
                }
                it.remove();
            }
        }
    }
}
