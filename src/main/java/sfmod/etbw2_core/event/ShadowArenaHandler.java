package sfmod.etbw2_core.event;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import sfmod.etbw2_core.ShadowLoom;

import java.util.HashSet;
import java.util.Set;

/**
 * 暗影竞技场固定生成处理器
 * <p>
 * 在暗影森林维度（shadowlands:shadow_forest）的地表 (0,0) 坐标处放置竞技场结构。
 * 每个世界仅放置一次。
 */
public class ShadowArenaHandler {

    private static final ResourceLocation SHADOW_FOREST = new ResourceLocation("shadowlands", "shadow_forest");
    private static final ResourceLocation ARENA_STRUCTURE = ShadowLoom.loc("shadow_arena");

    /** 已放置竞技场的维度集合（静态，防止重复生成） */
    private static final Set<ResourceLocation> placedDimensions = new HashSet<>();

    @SubscribeEvent
    public void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (event.level.isClientSide()) return;
        if (!(event.level instanceof ServerLevel sl)) return;
        if (!sl.dimension().location().equals(SHADOW_FOREST)) return;
        if (placedDimensions.contains(sl.dimension().location())) return;

        // 确保目标区块已加载再放置
        if (!sl.isPositionEntityTicking(new BlockPos(0, 64, 0))) return;

        // 先标记防止重入，再放置
        placedDimensions.add(sl.dimension().location());

        try {
            placeArenaAtOrigin(sl);
        } catch (Exception e) {
            placedDimensions.remove(sl.dimension().location());
            ShadowLoom.LOGGER.error("Failed to place shadow arena at (0,0): {}", e.toString());
        }
    }

    private void placeArenaAtOrigin(ServerLevel level) {
        StructureTemplate template = level.getStructureManager()
                .get(ARENA_STRUCTURE).orElse(null);
        if (template == null) {
            ShadowLoom.LOGGER.error("Shadow arena structure not found: {}", ARENA_STRUCTURE);
            return;
        }

        // 强制加载目标区块
        level.setChunkForced(0, 0, true);

        // 获取地表高度
        int surfaceY = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE_WG, 0, 0);
        BlockPos origin = new BlockPos(0, surfaceY, 0);

        StructurePlaceSettings settings = new StructurePlaceSettings()
                .setRotation(Rotation.NONE)
                .setIgnoreEntities(false);

        template.placeInWorld(level, origin, origin, settings, level.random, 2);

        ShadowLoom.LOGGER.info("Shadow arena placed at (0, {}, 0) in {}", surfaceY, level.dimension().location());
    }

    /** 服务器停止时清除记录 */
    @SubscribeEvent
    public void onServerStopped(ServerStoppedEvent event) {
        placedDimensions.clear();
    }
}
