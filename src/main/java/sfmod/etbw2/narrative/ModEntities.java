package sfmod.etbw2.narrative;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import sfmod.etbw2.narrative.entity.DesertDragonEntity;

/**
 * 叙事实体的注册表（plot2cg 沙漠巨龙）。
 *
 * <p><b>etbw2_narrative:desert_dragon</b>：灾变剧情「古老的诅咒」中的沙漠巨龙——
 * 本模组独立注册的叙事专用实体：1 点血、无 AI、无掉落，仅在过场演出中由
 * {@code Plot2Stage} 召唤（初变期保有双翼的沙漠风骨架），围绕召唤点盘旋 /
 * 降落沉睡，演出结束后即丢弃，不影响任何世界生成。</p>
 *
 * <p>注册名与整合包 KubeJS / 分镜脚本对齐：{@code etbw2:desert_dragon} 由剧情层注册，
 * 其余生物（远古遗魂 / 尸壳 / 沙漠项链 / 诅咒金字塔）一律沿用灾变 / 原版现成实体。</p>
 */
public final class ModEntities {

    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, Etbw2Narrative.MOD_ID);

    /**
     * 沙漠巨龙（叙事专用）：无 AI、1 血、不可自然生成、不可保存（仅存于演出期间）。
     *
     * <p>尺寸取视觉主体（躯干+颈部）的包围量级；真实模型比命中箱大得多（翼展 / 尾长），
     * 与末影龙等同级「叙事巨物」一致。clientTrackingRange 取较大值保证远景盘旋也同步。</p>
     */
    public static final RegistryObject<EntityType<DesertDragonEntity>> DESERT_DRAGON =
            ENTITY_TYPES.register("desert_dragon", () -> EntityType.Builder
                    .<DesertDragonEntity>of(DesertDragonEntity::new, MobCategory.MONSTER)
                    .sized(2.6F, 2.2F)
                    .clientTrackingRange(10)
                    .noSummon()
                    .noSave()
                    .build("desert_dragon"));

    private ModEntities() {
    }

    public static void register(IEventBus modEventBus) {
        ENTITY_TYPES.register(modEventBus);
    }

    /**
     * 实体属性装配（模组事件总线）：沙漠巨龙 1 点血、高抗击退、低感知——
     * 它是纯叙事布景，任何误伤都只会让它静默消失（不掉落、无经验）。
     */
    @Mod.EventBusSubscriber(modid = Etbw2Narrative.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class DragonAttributes {
        private DragonAttributes() {
        }

        @SubscribeEvent
        public static void onCreateAttributes(EntityAttributeCreationEvent event) {
            event.put(ModEntities.DESERT_DRAGON.get(),
                    DesertDragonEntity.createAttributes().build());
        }
    }
}
