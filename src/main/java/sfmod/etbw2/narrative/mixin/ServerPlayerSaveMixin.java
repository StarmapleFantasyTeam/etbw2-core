package sfmod.etbw2.narrative.mixin;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import sfmod.etbw2.narrative.server.SaveRestoreBridge;

/**
 * 2.2.8_pre19：「剧情中保存 · 玩家回原位」存档层修复。
 *
 * <p>原版存档在 {@code Entity.saveWithoutId} 写 {@code Pos}/{@code Rotation}、
 * {@code ServerPlayer.addAdditionalSaveData} 写 {@code Dimension}（取自当前 level）。
 * plot1 演出把玩家真实传送到 shadow_forest 后若玩家按 Esc 保存，就会把场景坐标 + 场景维度
 * 写进存档，重进直接落在场景里（用户实测「作弊传送」）。</p>
 *
 * <p>本 mixin 在 {@code addAdditionalSaveData} 尾部，若该玩家正处于叙事演出，
 * 用触发点覆盖这三个字段——<b>仅改磁盘 NBT，不动内存实体</b>，演出中的传送/运镜照常。
 * 非演出态（会话已清空）返回 null，完全不改写。</p>
 */
@Mixin(ServerPlayer.class)
public abstract class ServerPlayerSaveMixin {

    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
    private void etbw2nar$restoreSaveOrigin(CompoundTag tag, CallbackInfo ci) {
        SaveRestoreBridge.SaveOrigin origin;
        try {
            origin = SaveRestoreBridge.resolveSaveOrigin((ServerPlayer) (Object) this);
        } catch (Throwable t) {
            return;
        }
        if (origin == null || !origin.valid()) {
            return;
        }

        // Pos: [x, y, z]
        ListTag pos = new ListTag();
        pos.add(DoubleTag.valueOf(origin.pos.x));
        pos.add(DoubleTag.valueOf(origin.pos.y));
        pos.add(DoubleTag.valueOf(origin.pos.z));
        tag.put("Pos", pos);

        // Rotation: [yaw, pitch]
        ListTag rot = new ListTag();
        rot.add(FloatTag.valueOf(origin.yaw));
        rot.add(FloatTag.valueOf(origin.pitch));
        tag.put("Rotation", rot);

        // Dimension: 触发点维度 id
        try {
            tag.putString("Dimension", origin.dimension.location().toString());
        } catch (Throwable ignored) {
        }
    }
}
