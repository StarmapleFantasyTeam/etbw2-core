package sfmod.etbw2.narrative.network;

import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * 叙事过场的网络通道（服务端 → 客户端 + 跳过回传）。
 *
 * <ul>
 *   <li>{@link SubtitleTablePacket}：推送一条多语言字幕表（绝对时间轴），
 *       附带「原版音乐压制秒数」——过场期间由客户端持续压制原版 BGM；</li>
 *   <li>{@link SubtitleStopPacket}：终止指定字幕类型（或全部），并立即解除压制；</li>
 *   <li>{@link CutsceneStartPacket}：开始 plot1cg 内置演出（客户端驱动确定性时间轴）；</li>
 *   <li>{@link CutsceneAbortPacket}：服务端中止 plot1cg 演出（异常路径）；</li>
 *   <li>{@link ForestCutsceneStartPacket}：开始 forestcg 内置演出（暗影森林初见）；</li>
 *   <li>{@link ForestCutsceneAbortPacket}：服务端中止 forestcg 演出（异常路径）；</li>
 *   <li>{@link DoomStarCutsceneStartPacket}：开始 doomstarcg 内置演出（厄星初见 · 聚焦登场）；</li>
 *   <li>{@link DoomStarCutsceneAbortPacket}：服务端中止 doomstarcg 演出（异常路径）；</li>
 *   <li>{@link CutsceneTestStartPacket}：以当前坐标开始运镜测试（{@code /etbw2 play_cg}）；</li>
 *   <li>{@link CutsceneSkipPacket}（C→S）：玩家长按空格 5 秒请求跳过 / 结束运镜测试；</li>
 *   <li>{@link BossCombatPacket}（S→C）：BOSS 战状态起停（服务端权威检测）。</li>
 * </ul>
 *
 * <p> cinematic_subtitles（etbwmod）是纯客户端模组，没有任何服务端入口，
 * 因此过场字幕必须由服务端（KubeJS 剧情脚本）经本模组桥接触发。</p>
 */
public final class NarrativePackets {

    // v1.8.2：新增 CutsceneClientFinishedPacket 追加在注册表末尾，既有消息 id 不变，
    // 因此协议号保持 "5" —— 新旧 jar 混连时不会握手失败；旧客户端不发送该 C→S 包，
    // 服务端由墙钟兜底回收会话。若提升协议号，整合包内 core/all/standalone 任一处
    // 版本不同步就会直接断连，反而更危险。
    private static final String PROTOCOL = "5";

    public static final SimpleChannel INSTANCE = NetworkRegistry.newSimpleChannel(
            new net.minecraft.resources.ResourceLocation("etbw2_narrative", "main"),
            () -> PROTOCOL,
            PROTOCOL::equals,
            PROTOCOL::equals);

    private static int id = 0;

    private NarrativePackets() {
    }

    public static void register() {
        INSTANCE.registerMessage(id++, SubtitleTablePacket.class,
                SubtitleTablePacket::encode, SubtitleTablePacket::decode, SubtitleTablePacket::handle);
        INSTANCE.registerMessage(id++, SubtitleStopPacket.class,
                SubtitleStopPacket::encode, SubtitleStopPacket::decode, SubtitleStopPacket::handle);
        INSTANCE.registerMessage(id++, CutsceneStartPacket.class,
                CutsceneStartPacket::encode, CutsceneStartPacket::decode, CutsceneStartPacket::handle);
        INSTANCE.registerMessage(id++, CutsceneAbortPacket.class,
                CutsceneAbortPacket::encode, CutsceneAbortPacket::decode, CutsceneAbortPacket::handle);
        INSTANCE.registerMessage(id++, ForestCutsceneStartPacket.class,
                ForestCutsceneStartPacket::encode, ForestCutsceneStartPacket::decode, ForestCutsceneStartPacket::handle);
        INSTANCE.registerMessage(id++, ForestCutsceneAbortPacket.class,
                ForestCutsceneAbortPacket::encode, ForestCutsceneAbortPacket::decode, ForestCutsceneAbortPacket::handle);
        INSTANCE.registerMessage(id++, DoomStarCutsceneStartPacket.class,
                DoomStarCutsceneStartPacket::encode, DoomStarCutsceneStartPacket::decode, DoomStarCutsceneStartPacket::handle);
        INSTANCE.registerMessage(id++, DoomStarCutsceneAbortPacket.class,
                DoomStarCutsceneAbortPacket::encode, DoomStarCutsceneAbortPacket::decode, DoomStarCutsceneAbortPacket::handle);
        INSTANCE.registerMessage(id++, Plot2CutsceneStartPacket.class,
                Plot2CutsceneStartPacket::encode, Plot2CutsceneStartPacket::decode, Plot2CutsceneStartPacket::handle);
        INSTANCE.registerMessage(id++, Plot2CutsceneAbortPacket.class,
                Plot2CutsceneAbortPacket::encode, Plot2CutsceneAbortPacket::decode, Plot2CutsceneAbortPacket::handle);
        INSTANCE.registerMessage(id++, Plot2CutscenePreloadPacket.class,
                Plot2CutscenePreloadPacket::encode, Plot2CutscenePreloadPacket::decode, Plot2CutscenePreloadPacket::handle);
        INSTANCE.registerMessage(id++, Plot3CutsceneStartPacket.class,
                Plot3CutsceneStartPacket::encode, Plot3CutsceneStartPacket::decode, Plot3CutsceneStartPacket::handle);
        INSTANCE.registerMessage(id++, Plot3CutsceneAbortPacket.class,
                Plot3CutsceneAbortPacket::encode, Plot3CutsceneAbortPacket::decode, Plot3CutsceneAbortPacket::handle);
        INSTANCE.registerMessage(id++, Plot4CutsceneStartPacket.class,
                Plot4CutsceneStartPacket::encode, Plot4CutsceneStartPacket::decode, Plot4CutsceneStartPacket::handle);
        INSTANCE.registerMessage(id++, Plot4CutsceneAbortPacket.class,
                Plot4CutsceneAbortPacket::encode, Plot4CutsceneAbortPacket::decode, Plot4CutsceneAbortPacket::handle);
        INSTANCE.registerMessage(id++, HydeCutsceneStartPacket.class,
                HydeCutsceneStartPacket::encode, HydeCutsceneStartPacket::decode, HydeCutsceneStartPacket::handle);
        INSTANCE.registerMessage(id++, HydeCutsceneAbortPacket.class,
                HydeCutsceneAbortPacket::encode, HydeCutsceneAbortPacket::decode, HydeCutsceneAbortPacket::handle);
        INSTANCE.registerMessage(id++, RedKnightCutsceneStartPacket.class,
                RedKnightCutsceneStartPacket::encode, RedKnightCutsceneStartPacket::decode, RedKnightCutsceneStartPacket::handle);
        INSTANCE.registerMessage(id++, RedKnightCutsceneAbortPacket.class,
                RedKnightCutsceneAbortPacket::encode, RedKnightCutsceneAbortPacket::decode, RedKnightCutsceneAbortPacket::handle);
        INSTANCE.registerMessage(id++, CutsceneTestStartPacket.class,
                CutsceneTestStartPacket::encode, CutsceneTestStartPacket::decode, CutsceneTestStartPacket::handle);
        INSTANCE.registerMessage(id++, CutsceneSkipPacket.class,
                CutsceneSkipPacket::encode, CutsceneSkipPacket::decode, CutsceneSkipPacket::handle);
        INSTANCE.registerMessage(id++, BossCombatPacket.class,
                BossCombatPacket::encode, BossCombatPacket::decode, BossCombatPacket::handle);
        INSTANCE.registerMessage(id++, VillageVillagerPacket.class,
                VillageVillagerPacket::encode, VillageVillagerPacket::decode, VillageVillagerPacket::handle);
        INSTANCE.registerMessage(id++, CutscenePreloadPacket.class,
                CutscenePreloadPacket::encode, CutscenePreloadPacket::decode, CutscenePreloadPacket::handle);
        INSTANCE.registerMessage(id++, AmethystCrabPacket.class,
                AmethystCrabPacket::encode, AmethystCrabPacket::decode, AmethystCrabPacket::handle);
        // v1.8.2（C→S）：客户端 CG 自然播完主动上报，服务端立即回收运镜测试会话，
        // 消除「画面已恢复但仍判定演出进行中、新 CG 触发不了」的残留。追加在末尾，不改动既有 id。
        INSTANCE.registerMessage(id++, CutsceneClientFinishedPacket.class,
                CutsceneClientFinishedPacket::encode, CutsceneClientFinishedPacket::decode,
                CutsceneClientFinishedPacket::handle);
        // v1.8.6：plot4cg 机械损坏音效（爆点同步 SFX）与污秽群系实景切镜传送通知。
        // 追加在注册表末尾，既有消息 id 不变，协议号保持 "5"（与 v1.8.2 同理）。
        INSTANCE.registerMessage(id++, Plot4SfxPacket.class,
                Plot4SfxPacket::encode, Plot4SfxPacket::decode, Plot4SfxPacket::handle);
        INSTANCE.registerMessage(id++, Plot4SceneTeleportPacket.class,
                Plot4SceneTeleportPacket::encode, Plot4SceneTeleportPacket::decode,
                Plot4SceneTeleportPacket::handle);
        // 2.2.7 补全：plot4cg 测试实景完整模式的专属预布置通知（搜索/定位/兜底状态实时推送）。
        // 追加在注册表末尾，既有消息 id 不变，协议号保持 "5"。
        INSTANCE.registerMessage(id++, Plot4ScenePreloadPacket.class,
                Plot4ScenePreloadPacket::encode, Plot4ScenePreloadPacket::decode,
                Plot4ScenePreloadPacket::handle);
        // 2.2.7 地形渲染修复：plot1cg 村庄实景段的真实传送通知（连续运镜，无渐黑门控）。
        // 追加在注册表末尾，既有消息 id 不变，协议号保持 "5"。
        INSTANCE.registerMessage(id++, Plot1SceneTeleportPacket.class,
                Plot1SceneTeleportPacket::encode, Plot1SceneTeleportPacket::decode,
                Plot1SceneTeleportPacket::handle);
        // 2.2.8：plot1cg 凋零骷髅司令官引导段的演示实体就绪通知（实体 id + 落点，供镜头实时取景）。
        // 追加在注册表末尾，既有消息 id 不变，协议号保持 "5"。
        INSTANCE.registerMessage(id++, WitherCommanderPacket.class,
                WitherCommanderPacket::encode, WitherCommanderPacket::decode,
                WitherCommanderPacket::handle);
        // 2.2.8 第 2 轮：plot1cg 渊影巨魔跨维度召唤段的演示 BOSS 就绪通知（实体 id + 祭坛落点）。
        // 追加在注册表末尾，既有消息 id 不变，协议号保持 "5"。
        INSTANCE.registerMessage(id++, TrollBossPacket.class,
                TrollBossPacket::encode, TrollBossPacket::decode,
                TrollBossPacket::handle);
        // 2.2.8 第九轮：plot1cg 11.060~20.160s 暗影森林前瞻段的临时竞技场锚点通知
        // （场地中心 + 地表 Y，供客户端高空全貌镜头取景）。
        INSTANCE.registerMessage(id++, ForestArenaPacket.class,
                ForestArenaPacket::encode, ForestArenaPacket::decode,
                ForestArenaPacket::handle);
        // 2.2.8_pre2：plot1cg 预布置期暗影森林维度预热往返的客户端就绪回报（C→S），
        // 把首次跨维度的加载卡顿消化在 t=0 之前的黑屏期，避免正式演出时两套时钟脱钩。
        // 追加在注册表末尾，既有消息 id 不变，协议号保持 "5"（旧客户端不发本包时服务端超时兜底）。
        INSTANCE.registerMessage(id++, ForestWarmupReadyPacket.class,
                ForestWarmupReadyPacket::encode, ForestWarmupReadyPacket::decode,
                ForestWarmupReadyPacket::handle);
        // 2.2.8_pre8：plot1 跨维度「客户端主导传送 + 黑幕覆盖」握手（照抄 etbw4 build 14009）。
        // 服务端→客户端幕布指令 ENGAGE/LAND/ABORT。
        INSTANCE.registerMessage(id++, Plot1WarpPacket.class,
                Plot1WarpPacket::encode, Plot1WarpPacket::decode,
                Plot1WarpPacket::handle);
        // 2.2.8_pre8：客户端黑幕盖满后请求服务端执行真跨维度传送（C→S，token+stage 防串场）。
        // 追加在注册表末尾，既有消息 id 不变，协议号保持 "5"。
        INSTANCE.registerMessage(id++, Plot1WarpRequestPacket.class,
                Plot1WarpRequestPacket::encode, Plot1WarpRequestPacket::decode,
                Plot1WarpRequestPacket::handle);
        // 2.2.8_pre18：「不传送玩家 · mixin 热渲染」影子世界 P1 包组（S→C）。
        // Begin（会话参数）/ Chunk（区块完整序列化直达影子 Level）/ End（服务端权威收尾）。
        INSTANCE.registerMessage(id++, ShadowWorldPackets.ShadowWorldBeginPacket.class,
                ShadowWorldPackets.ShadowWorldBeginPacket::encode, ShadowWorldPackets.ShadowWorldBeginPacket::decode,
                ShadowWorldPackets.ShadowWorldBeginPacket::handle);
        INSTANCE.registerMessage(id++, ShadowWorldPackets.ShadowChunkPacket.class,
                ShadowWorldPackets.ShadowChunkPacket::encode, ShadowWorldPackets.ShadowChunkPacket::decode,
                ShadowWorldPackets.ShadowChunkPacket::handle);
        INSTANCE.registerMessage(id++, ShadowWorldPackets.ShadowWorldEndPacket.class,
                ShadowWorldPackets.ShadowWorldEndPacket::encode, ShadowWorldPackets.ShadowWorldEndPacket::decode,
                ShadowWorldPackets.ShadowWorldEndPacket::handle);
        // 2.3.0：客户端上报权威演出时钟（C→S）。追加末尾，既有消息 id 不变，协议号保持 "5"。
        // 旧客户端不发本包 → 服务端墙钟兜底；新旧 jar 混连不会握手失败。
        INSTANCE.registerMessage(id++, CutsceneClockSyncPacket.class,
                CutsceneClockSyncPacket::encode, CutsceneClockSyncPacket::decode,
                CutsceneClockSyncPacket::handle);
        // 悼亡者演示演出：毁灭者 → 悼亡者实体替换通知（S→C）。追加末尾，协议号保持 "5"。
        INSTANCE.registerMessage(id++, MournersBossSwapPacket.class,
                MournersBossSwapPacket::encode, MournersBossSwapPacket::decode,
                MournersBossSwapPacket::handle);
        // 2.4.7：打开视觉偏好设置屏（/etbw2 visual）。追加末尾，协议号保持 "5"。
        INSTANCE.registerMessage(id++, OpenVisualScreenPacket.class,
                OpenVisualScreenPacket::encode, OpenVisualScreenPacket::decode,
                OpenVisualScreenPacket::handle);
        // 2.5.2：快捷切换特效级别（/etbw2 effect_level）。追加末尾，协议号保持 "5"。
        INSTANCE.registerMessage(id++, SetEffectLevelPacket.class,
                SetEffectLevelPacket::encode, SetEffectLevelPacket::decode,
                SetEffectLevelPacket::handle);
        // 2.6.0：影子世界揭幕（S→C，空载荷）。Begin 只预注入区块，服务端在演出节点
        // 发 ENGAGE 才切渲染目标。追加末尾，协议号保持 "5"。
        INSTANCE.registerMessage(id++, ShadowWorldPackets.ShadowWorldEngagePacket.class,
                ShadowWorldPackets.ShadowWorldEngagePacket::encode, ShadowWorldPackets.ShadowWorldEngagePacket::decode,
                ShadowWorldPackets.ShadowWorldEngagePacket::handle);
        // 2.6.0：prologuecg（序章 · 最后一缕阳光）演出启停包（S→C）。追加末尾，既有消息 id
        // 不变，协议号保持 "5"。触发 = 玩家首次进入天境维度（aether:the_aether）。
        INSTANCE.registerMessage(id++, PrologueCutsceneStartPacket.class,
                PrologueCutsceneStartPacket::encode, PrologueCutsceneStartPacket::decode,
                PrologueCutsceneStartPacket::handle);
        INSTANCE.registerMessage(id++, PrologueCutsceneAbortPacket.class,
                PrologueCutsceneAbortPacket::encode, PrologueCutsceneAbortPacket::decode,
                PrologueCutsceneAbortPacket::handle);
        // 2.2.10：plot3cg 实景舞台状态包（S→C，锚点下发 + 跨维度相机换锚）。追加末尾，
        // 既有消息 id 不变，协议号保持 "5"。
        INSTANCE.registerMessage(id++, Plot3ScenePacket.class,
                Plot3ScenePacket::encode, Plot3ScenePacket::decode,
                Plot3ScenePacket::handle);
        // 2.6.4：影子世界演示实体下发 / 回收（S→C）。远程实拍段（plot1 渊影巨魔段）把
        // 服务端实体的客户端副本注入影子 ClientLevel。追加末尾，既有消息 id 不变，协议号保持 "5"。
        INSTANCE.registerMessage(id++, ShadowWorldPackets.ShadowEntityPacket.class,
                ShadowWorldPackets.ShadowEntityPacket::encode, ShadowWorldPackets.ShadowEntityPacket::decode,
                ShadowWorldPackets.ShadowEntityPacket::handle);
        // 2.7.4：plot1 战斗期静默预载（S→C begin/clear）+ 客户端就绪回报（C→S）。追加末尾，
        // 既有消息 id 不变，协议号保持 "5"。蜂后战斗期间后台预载剧情场景，预载完成前
        // 致命伤不掉血（无敌闸门），完成后下一击无缝开播——全程无加载画面。
        INSTANCE.registerMessage(id++, Plot1PreloadPacket.class,
                Plot1PreloadPacket::encode, Plot1PreloadPacket::decode,
                Plot1PreloadPacket::handle);
        INSTANCE.registerMessage(id++, Plot1PreloadReadyPacket.class,
                Plot1PreloadReadyPacket::encode, Plot1PreloadReadyPacket::decode,
                Plot1PreloadReadyPacket::handle);
        // 2.8.0（2026-12-11 实装批次）：维度首入 CG / 末影收尾 / plot5cg / 传送门轻演出。
        // 追加在注册表末尾，既有消息 id 不变，协议号保持 "5"。
        INSTANCE.registerMessage(id++, DimCgStartPacket.class,
                DimCgStartPacket::encode, DimCgStartPacket::decode, DimCgStartPacket::handle);
        INSTANCE.registerMessage(id++, DimCgAbortPacket.class,
                DimCgAbortPacket::encode, DimCgAbortPacket::decode, DimCgAbortPacket::handle);
        INSTANCE.registerMessage(id++, EnderGuardStartPacket.class,
                EnderGuardStartPacket::encode, EnderGuardStartPacket::decode, EnderGuardStartPacket::handle);
        INSTANCE.registerMessage(id++, EnderGuardAbortPacket.class,
                EnderGuardAbortPacket::encode, EnderGuardAbortPacket::decode, EnderGuardAbortPacket::handle);
        INSTANCE.registerMessage(id++, Plot5StartPacket.class,
                Plot5StartPacket::encode, Plot5StartPacket::decode, Plot5StartPacket::handle);
        INSTANCE.registerMessage(id++, Plot5AbortPacket.class,
                Plot5AbortPacket::encode, Plot5AbortPacket::decode, Plot5AbortPacket::handle);
        INSTANCE.registerMessage(id++, PortalFlashPacket.class,
                PortalFlashPacket::encode, PortalFlashPacket::decode, PortalFlashPacket::handle);
        // 2.8.8：跨维度渲染实验开关（S→C）。追加在注册表末尾，既有消息 id 不变，协议号保持 "5"。
        INSTANCE.registerMessage(id++, SetCrossDimExperimentPacket.class,
                SetCrossDimExperimentPacket::encode, SetCrossDimExperimentPacket::decode,
                SetCrossDimExperimentPacket::handle);
        // 2.8.11：光敏模式开关（S→C，/etbw2 strobe_light_reduce）。追加在注册表末尾，
        // 既有消息 id 不变，协议号保持 "5"（与 2.8.8 同理，新旧 jar 混连不握手失败）。
        INSTANCE.registerMessage(id++, SetPhotosensitivePacket.class,
                SetPhotosensitivePacket::encode, SetPhotosensitivePacket::decode,
                SetPhotosensitivePacket::handle);

        // 2026-12-18：ED 片尾演出（ENDING）启停包，追加末尾保持协议号 "5"。
        INSTANCE.registerMessage(id++, EdStartPacket.class,
                EdStartPacket::encode, EdStartPacket::decode, EdStartPacket::handle);
        INSTANCE.registerMessage(id++, EdAbortPacket.class,
                EdAbortPacket::encode, EdAbortPacket::decode, EdAbortPacket::handle);
        // 2.8.27：BOSS 对话双方面对面——玩家侧平滑转向指令（S→C）。追加末尾，协议号保持 "5"。
        INSTANCE.registerMessage(id++, BossDialogueFacingPacket.class,
                BossDialogueFacingPacket::encode, BossDialogueFacingPacket::decode,
                BossDialogueFacingPacket::handle);
    }
}
