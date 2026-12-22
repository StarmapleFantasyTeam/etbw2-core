package sfmod.etbw2_core;

import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2_core.compat.goety.GoetyCompat;
import sfmod.etbw2_core.curios.Etbw2Curios;
import sfmod.etbw2_core.config.ModConfigs;
import sfmod.etbw2_core.event.FocusSpellHandler;
import sfmod.etbw2_core.event.ModEvents;
import sfmod.etbw2_core.event.SummonRitualHandler;
import sfmod.etbw2_core.event.BossProgressTracker;
import sfmod.etbw2_core.event.ShadowEnergyHandler;
import sfmod.etbw2_core.event.ShadowStaffHandler;
import sfmod.etbw2_core.init.*;
import sfmod.etbw2_core.network.ModNetwork;
import sfmod.etbw2_core.ritual.ShadowEnergyRitualRegistry;
import software.bernie.geckolib.GeckoLib;

@Mod(ShadowLoom.MODID)
public class ShadowLoom {

    public static final String MODID = "etbw2";
    public static final Logger LOGGER = LoggerFactory.getLogger("ShadowLoom");

    public ShadowLoom() {
        var modBus = FMLJavaModLoadingContext.get().getModEventBus();
        var forgeBus = MinecraftForge.EVENT_BUS;

        GeckoLib.initialize();

        // 核心注册（不依赖 Goety）
        ModItems.ITEMS.register(modBus);
        ModBlocks.BLOCKS.register(modBus);
        ModBlockEntities.BLOCK_ENTITIES.register(modBus);
        ModEntities.ENTITY_TYPES.register(modBus);
        ModEffects.EFFECTS.register(modBus);
        ModMenuTypes.MENU_TYPES.register(modBus);
        ModSounds.SOUND_EVENTS.register(modBus);
        ModCreativeTabs.TABS.register(modBus);

        // 原 etbw2_curios 饰品内容整体并入 core（2.2.15）：饰品物品/配置/事件统一归主模组注册
        Etbw2Curios.init(modBus, forgeBus);

        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, ModConfigs.SPEC);

        // 核心事件（不依赖 Goety）
        forgeBus.register(new ModEvents());
        forgeBus.register(new ShadowEnergyHandler());
        forgeBus.register(new ShadowStaffHandler());
        forgeBus.register(new FocusSpellHandler());
        // 暗影竞技场结构：完全由内置数据包驱动（minecraft:jigsaw + template_pool），
        // 原版世界生成直接放置模板，/locate structure etbw2:shadow_arena 坐标即真实位置；
        // 结构内自然刷怪由结构 JSON 的 spawn_overrides 屏蔽（刷怪笼与玩家带入生物不受影响）。
        forgeBus.register(new BossProgressTracker());
        // 暗影之星召唤仪式：丢弃暗影之星 → 投掷暗影能量场引燃 → 仪式爆炸（屏幕震动）→ 生成 BOSS
        forgeBus.register(new SummonRitualHandler());

        // 自研暗影仪式共用逻辑：影能值耐久式合成事务框架。
        // 无条件初始化（不依赖 Goety），仅填充内存配方表、不注册任何 Forge 全局对象、不写 Mixin。
        // 合成表未定稿前保持空表，保证零注册风险；后续正式实装只需在 register(...) 逐条补配方。
        ShadowEnergyRitualRegistry.bootstrap();
        LOGGER.info("[ETBW2] 自研暗影仪式·影能事务框架已加载（内存配方 {} 条，合成表待定稿）",
                ShadowEnergyRitualRegistry.size());

        // Goety 联动（仅当 Goety 已安装）
        if (ModList.get().isLoaded("goety")) {
            GoetyCompat.init(modBus, forgeBus);
        }

        ModNetwork.init();

        // AttributeFix 缺失告警：原版 RangedAttribute 把 MAX_HEALTH 上限钳制在 1024，
        // BOSS 最大生命 2600 会被静默截断（战斗手感与阶段阈值全部失真）。
        if (!ModList.get().isLoaded("attributefix")) {
            LOGGER.warn("[ETBW2] 未检测到 AttributeFix —— 原版属性上限（MAX_HEALTH 1024）会钳制 BOSS 血量，"
                    + "强烈建议随包安装 AttributeFix。");
        }
        // Born in Chaos 现为强依赖（mods.toml mandatory=true）：二阶段暗影漩涡与梦魇护身符的固有前置。
        // 若仍缺失（例如强制跳过依赖加载），明确告警——此时技能4漩涡召唤将安全跳过、梦魇护身符不注册。
        if (!ModList.get().isLoaded("born_in_chaos_v1")) {
            LOGGER.warn("[ETBW2] 未检测到 born_in_chaos_v1（本模组已强依赖）—— 二阶段暗影漩涡召唤将跳过、梦魇护身符不注册。");
        }

        LOGGER.info("Shadow Cataclysm — 渊影降临，此界终将腐灭。");
    }

    public static ResourceLocation loc(String path) {
        return new ResourceLocation(MODID, path);
    }

}
