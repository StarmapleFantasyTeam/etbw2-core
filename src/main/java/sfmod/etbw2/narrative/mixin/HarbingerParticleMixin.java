package sfmod.etbw2.narrative.mixin;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import sfmod.etbw2.narrative.client.Plot4CutsceneClient;

/**
 * 2.8.6：plot4「先驱者第一人称视角」期间屏蔽先驱者本体自带的粒子特效。
 *
 * <p><b>症状</b>：{@link HarbingerRenderMixin} 只隐藏了先驱者的实体模型，但它自带的
 * 红色粒子是灾变在实体 tick 里 {@code level.addParticle} 生成、由粒子引擎独立渲染的，
 * 不经过 {@code renderEntity}——于是 FP 视角下模型藏了、粒子还在本体位置继续喷，
 * 玩家看到"远处凭空一团红光"。所有客户端粒子生成都汇聚到
 * {@link ClientLevel#addParticle}，本 mixin 在 HEAD 按<b>生成点与先驱者本体的距离</b>
 * 精准取消（判定见 {@link Plot4CutsceneClient#shouldSuppressHarbingerParticle}）。</p>
 *
 * <p><b>为何安全</b>：判定只在 plot4 FP 段生效、只针对本体附近 12 格内的粒子，
 * 场景环境粒子不受影响，切出 FP 立即恢复；判定失败一律放行，绝不全局关闭粒子。
 * 注入两个重载（带/不带 overrideLimiter），覆盖灾变实体与同步包两条来源路径。</p>
 */
@Mixin(ClientLevel.class)
public abstract class HarbingerParticleMixin {

    /** 六 double 重载：{@code addParticle(options, x,y,z, vx,vy,vz)}。 */
    @Inject(method = "addParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V",
            at = @At("HEAD"), cancellable = true)
    private void etbw2nar$suppressHarbingerParticle6(ParticleOptions options,
                                                     double x, double y, double z,
                                                     double vx, double vy, double vz,
                                                     CallbackInfo ci) {
        try {
            if (Plot4CutsceneClient.shouldSuppressHarbingerParticle(x, y, z)) {
                ci.cancel();
            }
        } catch (Throwable ignored) {
            // 判定异常一律放行粒子，绝不打断渲染
        }
    }

    /** 带 overrideLimiter 的重载：{@code addParticle(options, overrideLimiter, x6)}。 */
    @Inject(method = "addParticle(Lnet/minecraft/core/particles/ParticleOptions;ZDDDDDD)V",
            at = @At("HEAD"), cancellable = true)
    private void etbw2nar$suppressHarbingerParticle8(ParticleOptions options,
                                                     boolean overrideLimiter,
                                                     double x, double y, double z,
                                                     double vx, double vy, double vz,
                                                     CallbackInfo ci) {
        try {
            if (Plot4CutsceneClient.shouldSuppressHarbingerParticle(x, y, z)) {
                ci.cancel();
            }
        } catch (Throwable ignored) {
            // 判定失败绝不打断渲染
        }
    }
}
