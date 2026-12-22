package sfmod.etbw2.narrative.mixin;

import net.minecraft.client.Options;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.ChatComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import sfmod.etbw2.narrative.client.CutsceneClient;

/**
 * pre14 / pre15：演出 / 跨维度黑幕期彻底隐藏原版 HUD（聊天栏、快捷栏、准星、Boss 血条等）。
 *
 * <p><b>症状</b>：聊天栏文字背景透过黑幕看到游戏画面、快捷栏物品材质未隐藏——
 * 这是 HUD 覆盖层渲染顺序问题：{@code RenderGuiOverlayEvent.Pre} 取消后 chat/hotbar
 * 个别层仍残留在黑幕之上（更新说明 7.3 遗留项）。</p>
 *
 * <p><b>方案</b>：原版 {@code Gui.render} 用一个 {@code if (!options.hideGui)} 包住
 * 快捷栏 / 准星 / Boss 血条等 HUD 渲染。这里用 {@code @Redirect} 在演出期把这三处
 * {@code hideGui} 读取强制返回 {@code true}，使 vanilla HUD 整体跳过。<b>不修改字段本身</b>
 * （无 F1 副作用），且 Forge 挂在 render 尾部的 {@code RenderGuiEvent.Post} 仍照常触发——
 * 我们的全屏黑幕、letterbox、跳过提示、字幕都画在其上，不受影响。</p>
 *
 * <p><b>pre15 补充</b>：反编译确认 {@code ChatComponent.render}（聊天栏消息）在
 * {@code Gui.render} 里是<b>无条件调用</b>、不受 {@code hideGui} 门控（F1 下聊天栏照样显示）——
 * 所以单靠 hideGui 拦不住截图里那些「Saved screenshot as ...」的聊天背景。这里再
 * {@code @Redirect} 掉 render 内对 {@code ChatComponent.render} 的调用：演出期直接跳过，
 * 非演出期原样转发。</p>
 */
@Mixin(Gui.class)
public abstract class GuiHudMixin {
    private static final Logger NAR_LOGGER = LoggerFactory.getLogger("etbw2_narrative");
    private static int hudDiagCount = 0;

    @Redirect(
            method = "render",
            at = @At(
                    value = "FIELD",
                    target = "Lnet/minecraft/client/Options;hideGui:Z",
                    opcode = Opcodes.GETFIELD
            )
    )
    private boolean etbw2nar$hideHudDuringCutscene(Options options) {
        boolean hide;
        try {
            hide = CutsceneClient.shouldHideVanillaHud();
        } catch (Throwable t) {
            return options.hideGui;
        }
        // pre17 诊断：无条件限流（启动后前 5 次调用无论判定值都打印）——
        // 若日志里连这行都没有，说明 mixin 注入根本没生效（mods 目录版本冲突等）；
        // 若有日志且 hidden=false，则说明判定值有时序问题，能直接定位。
        if (hudDiagCount < 5) {
            hudDiagCount++;
            NAR_LOGGER.info("[plot1cg][hudmix] redirect hit #{} -> hidden={} curtain={} preload={}",
                    hudDiagCount, hide, CutsceneClient.warpCurtainActive(), CutsceneClient.isPreloading());
        }
        return hide || options.hideGui;
    }

    @Redirect(
            method = "render",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/components/ChatComponent;render(Lnet/minecraft/client/gui/GuiGraphics;III)V"
            )
    )
    private void etbw2nar$hideChatDuringCutscene(ChatComponent chat, GuiGraphics graphics, int a, int b, int c) {
        if (CutsceneClient.shouldHideVanillaHud()) {
            return;
        }
        chat.render(graphics, a, b, c);
    }
}
