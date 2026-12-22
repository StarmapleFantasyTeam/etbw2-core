package sfmod.etbw2.narrative.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.minecraft.client.sounds.SoundManager;

import sfmod.etbw2.narrative.client.CutsceneClient;

/**
 * 跨维度演出 BGM 无缝——在音源被销毁的源头拦住原版 {@code SoundManager.stop()}。
 *
 * <p><b>根因（pre14 定性）</b>：原版 {@code Minecraft.clearLevel}（跨维度 respawn 必经）
 * 无条件调用 {@code soundManager.stop()} → {@code SoundEngine.stopAll()} → 释放主题曲的
 * OpenAL source。pre9~pre13 的「检测死亡 → 重播 + AL_SAMPLE_OFFSET seek」无论静态/流式
 * 都会产生可听的停顿（音源销毁→重建），听感就是「停一下再从断点续」——跨维度四次就停四次。</p>
 *
 * <p><b>为什么 pre12/pre13 的 Mixin 从未生效</b>：{@code etbw2_narrative.mixins.json}
 * 缺少 {@code "refmap"} 字段，运行时 Mixin 无法加载 pre12 生成的 refmap，
 * {@code @Inject(method="stop")} 的源码名无法映射到 SRG 名 {@code m_120405_}，注入被静默
 * 跳过（游戏不崩，诊断日志一次都没打）。pre14 补上 refmap 声明，注入真正生效。</p>
 *
 * <p><b>判定</b>：演出期间（{@code active && hasThemeInstance}）一律拦下全量 stop()，
 * 主题曲 source 全程保活——这是「不会被切断」的首选方案，seek/replay 仅留作兜底。
 * 退出 / 保存 / 跳过后 teardown 把 active 置 false，注入立即放行，正常停音不受影响。</p>
 */
@Mixin(SoundManager.class)
public abstract class SoundManagerMixin {
    private static final Logger NAR_LOGGER = LoggerFactory.getLogger("etbw2_narrative");
    private static int diagCount = 0;

    @Inject(method = "stop", at = @At("HEAD"), cancellable = true)
    private void etbw2nar$keepThemeAcrossDimension(CallbackInfo ci) {
        boolean active;
        boolean curtain;
        boolean theme;
        try {
            active = CutsceneClient.isActive();
            curtain = CutsceneClient.warpCurtainActive();
            theme = CutsceneClient.hasThemeInstance();
        } catch (Throwable t) {
            return; // 判定链路任何异常都放行原版，绝不破坏音频系统
        }
        // 诊断：演出期间头几次 stop() 调用打印判定值，便于从日志确认注入生效。
        if (active && diagCount < 12) {
            diagCount++;
            NAR_LOGGER.info("[plot1cg][mixin] SoundManager.stop() hooked -> active={} curtain={} theme={}",
                    active, curtain, theme);
        }
        // 演出期间只要主题曲实例存在就拦截全量 stop()——不依赖 curtain 时序（黑幕可能尚未置位）。
        if (active && theme) {
            NAR_LOGGER.info("[plot1cg][mixin] CANCELLED full-stop — theme source kept alive (curtain={})",
                    curtain);
            ci.cancel();
        }
    }
}
