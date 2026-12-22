package sfmod.etbw2_core.compat.goety;

import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;

/**
 * Goety 法术事件注册 — 桥接暗影聚焦与 Goety 法术系统
 */
public class GoetySpellEvents {

    @SubscribeEvent
    public void onCommonSetup(FMLCommonSetupEvent event) {
        // Goety 法术注册在新线程执行
        event.enqueueWork(() -> {
            // 暗影法术注册逻辑由 Goety 的 ISpell/IFocus API 完成
        });
    }
}
