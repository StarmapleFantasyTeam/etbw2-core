package sfmod.etbw2.narrative.mixin;

import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import sfmod.etbw2.narrative.client.ic.IcLaneRenderer;

/**
 * 2.8.12：IC 离屏路径「地形不渲染」根因修复（对齐 ImmersiveCinematics 的
 * {@code LevelRendererMixin.cameraSectionX/Y/Z}）。
 *
 * <p>{@code LevelRenderer.setupRender} 默认用 {@code minecraft.player.getX/Y/Z()}
 * （主世界玩家位置）计算 section 坐标并调用 {@code viewArea.repositionCamera(...)}
 * 重定位区块渲染网格。IC 独立视图的相机在跨维度中心、玩家本体仍在主世界，
 * 于是 viewArea 被重定位到玩家处 → 编译好的地形网格全错位、相机看到空区，
 * 只剩不依赖 viewArea 的天空（已换跨维度配色）和实体（猪等）——正是实测症状。</p>
 *
 * <p>本 mixin 用 {@link ModifyVariable} 在 {@code setupRender} 中
 * {@code LocalPlayer.getX/getY/getZ} 的 INVOKE_ASSIGN 处拦截，仅在
 * {@link IcLaneRenderer#isRenderingLane()}（离屏渲染那一帧内）为真时替换为
 * lane 相机坐标；其余任何时刻（含默认注入式路径）原样放行、零行为变化。</p>
 *
 * <p>用 {@code require = 0} 容错：不同 Forge 构建的参数局部号可能有差异，
 * 注入点缺失时安静跳过，绝不导致启动崩溃；即便某条未命中，最坏也只是
 * 该轴仍用玩家坐标（回到修复前状态），不会引入新故障。</p>
 */
@Mixin(LevelRenderer.class)
public abstract class IcLevelRendererMixin {

    @ModifyVariable(method = "setupRender",
            at = @At(value = "INVOKE_ASSIGN",
                    target = "Lnet/minecraft/client/player/LocalPlayer;getX()D"),
            require = 0)
    private double etbw2nar$icSectionX(double value) {
        double[] pose = IcLaneRenderer.currentLaneCameraPos();
        return pose != null ? pose[0] : value;
    }

    @ModifyVariable(method = "setupRender",
            at = @At(value = "INVOKE_ASSIGN",
                    target = "Lnet/minecraft/client/player/LocalPlayer;getY()D"),
            require = 0)
    private double etbw2nar$icSectionY(double value) {
        double[] pose = IcLaneRenderer.currentLaneCameraPos();
        return pose != null ? pose[1] : value;
    }

    @ModifyVariable(method = "setupRender",
            at = @At(value = "INVOKE_ASSIGN",
                    target = "Lnet/minecraft/client/player/LocalPlayer;getZ()D"),
            require = 0)
    private double etbw2nar$icSectionZ(double value) {
        double[] pose = IcLaneRenderer.currentLaneCameraPos();
        return pose != null ? pose[2] : value;
    }
}
