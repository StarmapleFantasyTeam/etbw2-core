package sfmod.etbw2_core.event;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import sfmod.etbw2_core.ShadowLoom;

import java.util.HashSet;
import java.util.Set;

/**
 * 全局 BOSS 击杀进度追踪器（SavedData）。
 * <p>
 * 追踪当前存档中已击杀的 etbw2:shadow_boss 标签内全部实体类型。
 * 召唤渊影·黯噬巨魔前需要验证所有 shadow_boss 已被击败至少一次。
 */
public class BossProgressTracker extends SavedData {

    private static final String NAME = "etbw2_boss_progress";
    private static final TagKey<EntityType<?>> SHADOW_BOSS_TAG = 
            TagKey.create(BuiltInRegistries.ENTITY_TYPE.key(), ShadowLoom.loc("shadow_boss"));

    private final Set<ResourceLocation> killedBossIds = new HashSet<>();

    // ==================== Singleton ====================

    public static BossProgressTracker get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage()
                .computeIfAbsent(BossProgressTracker::load, BossProgressTracker::new, NAME);
    }

    // ==================== NBT ====================

    public static BossProgressTracker load(CompoundTag tag) {
        BossProgressTracker tracker = new BossProgressTracker();
        ListTag list = tag.getList("KilledBosses", Tag.TAG_STRING);
        for (int i = 0; i < list.size(); i++) {
            ResourceLocation id = ResourceLocation.tryParse(list.getString(i));
            if (id != null) {
                tracker.killedBossIds.add(id);
            }
        }
        return tracker;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (ResourceLocation id : killedBossIds) {
            list.add(StringTag.valueOf(id.toString()));
        }
        tag.put("KilledBosses", list);
        return tag;
    }

    // ==================== 业务逻辑 ====================

    /** 判断是否所有 shadow_boss 标签内实体都已被击杀 */
    public boolean allShadowBossesKilled() {
        var tag = BuiltInRegistries.ENTITY_TYPE.getTag(SHADOW_BOSS_TAG);
        if (tag.isEmpty()) {
            // 标签为空或未注册 → 允许无条件召唤（避免卡进度）
            return true;
        }
        for (var holder : tag.get()) {
            ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(holder.value());
            if (!killedBossIds.contains(id)) {
                return false;
            }
        }
        return true;
    }

    /** 判断指定实体类型是否需要被追踪（属于 shadow_boss 标签） */
    public static boolean isShadowBoss(EntityType<?> type) {
        return type.is(SHADOW_BOSS_TAG);
    }

    /** 标记某个实体类型已击杀 */
    public void markKilled(ResourceLocation entityId) {
        if (killedBossIds.add(entityId)) {
            setDirty();
        }
    }

    /** 获取已击杀 BOSS 数量（调试用） */
    public int getKilledCount() {
        return killedBossIds.size();
    }

    // ==================== 事件监听 ====================

    /**
     * 监听实体死亡事件，自动记录带 shadow_boss 标签的实体击杀。
     * 任意玩家击杀均可触发，不限于单人。
     */
    @SubscribeEvent
    public static void onEntityDeath(LivingDeathEvent event) {
        if (!(event.getEntity().level() instanceof ServerLevel sl)) return;
        LivingEntity entity = event.getEntity();
        EntityType<?> type = entity.getType();

        if (!isShadowBoss(type)) return;

        ResourceLocation entityId = BuiltInRegistries.ENTITY_TYPE.getKey(type);
        BossProgressTracker tracker = get(sl);
        tracker.markKilled(entityId);
        ShadowLoom.LOGGER.info("已记录 shadow_boss 击杀: {} (总进度: {})", 
                entityId, tracker.getKilledCount());
    }
}
