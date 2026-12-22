package sfmod.etbw2_core.client;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import sfmod.etbw2_core.ShadowLoom;

/**
 * 每帧把当前活跃的 {@link CameraShakeManager} 抖动叠加到相机上。
 *
 * <p>订阅在 Forge 事件总线（客户端）上，因此会在世界渲染期间运行。
 * 抖动是在游戏计算出的相机角度之上额外叠加的，所以是瞬时的——它永远不会永久改变玩家的视角。
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = ShadowLoom.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class CameraShakeEventHandler {

    private CameraShakeEventHandler() {
    }

    @SubscribeEvent
    public static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        float[] j = CameraShakeManager.getInstance().sample(event.getPartialTick());
        if (j[0] == 0f && j[1] == 0f && j[2] == 0f) return;
        event.setYaw(event.getYaw() + j[0]);
        event.setPitch(event.getPitch() + j[1]);
        event.setRoll(event.getRoll() + j[2]);
    }
}
