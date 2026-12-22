package sfmod.etbw2.narrative.server;

import net.minecraft.server.level.ServerLevel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * 探光 · 暗影雾霾机制（shadow_fog）反射桥接：为 plot1cg 演出临时激活/还原「暗影之日」。
 *
 * <p>shadow_fog 是<b>可选依赖</b>——本桥接全程反射，模组未安装时 {@link #isAvailable()}
 * 返回 false，演出自动跳过暗影之日环节，其余流程不受影响。</p>
 *
 * <p>激活逻辑与 shadow_fog 自身的指令路径（{@code /shadow_fog shadow_sun start}）等价，
 * 但有两点演出特化：</p>
 * <ul>
 *   <li>{@code noonSpawnTriggered} 直接置位 → 抑制正午怪物生成（含 Born in Chaos
 *       梦魇追踪者），保证演出期间没有敌对生物干扰；</li>
 *   <li>{@code debuffEnabled} 临时关闭 → 演出期间不给玩家叠加虚弱/缓慢/挖掘疲劳。</li>
 * </ul>
 *
 * <p>时间窗口：暗影之日活跃期间 {@code handleDuringShadowSun} 要求时间处于
 * 窗口内（22800→次日12600），演出在【正午 6000 刻】（窗口内）+ 白昼锁定下进行，
 * 稳定不中断；6000 刻太阳升至天顶，plot1 的朝上机位才能真正把紫日拍进画面。</p>
 */
public final class ShadowFogBridge {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    private static final String MOD_ID = "shadow_fog";
    private static volatile boolean probed;
    private static volatile boolean available;
    private static Throwable failure;

    private static Method mGetOrCreateData;      // ShadowEffectMod.getOrCreateDimensionData(ServerLevel)
    private static Method mForceStop;            // ShadowSunEventHandler.forceStopShadowSun(ServerLevel)
    private static Method mIsActive;             // DimensionShadowData.isShadowSunActive()
    private static Method mIsFog, mSetFog;
    private static Method mIsDebuff, mSetDebuff;
    private static Method mSetActive, mSetNoonSpawn, mSetDailyTrigger, mSetLastCheckedDay, mSetCommandQueued;
    private static Method mSetStalkerSpawned;    // DimensionShadowData.setNightmareStalkerSpawned(boolean)（可选）
    private static Method mSetStalkerTick;       // DimensionShadowData.setNightmareStalkerSpawnTick(long)（可选）
    private static Method mRestoreGamerule;      // ShadowSunEventHandler.restoreSpiritSunsetGamerule(ServerLevel)（可选）
    private static Method mSendToAll;            // PacketHandler.sendToAll(Object)
    private static Constructor<?> cSunPacket;    // new ShadowSunPacket(boolean active, boolean silent)——v2.2.8 起用静默双参构造，杜绝聊天栏「暗影之日降临/消散」提示

    // —— v2.2.8 pre22：纯渲染预览路径（shadow_fog 1.3.3+，根治世界状态污染）——
    // ShadowRenderAPI.startPreview/stopPreview 只发渲染包驱动客户端紫日/雾/BGM，
    // 绝不写 SavedData（存档）、不触发真实村民感染/正午刷怪/DEBUFF。
    private static Class<?> clsRenderAPI;        // sfmod.etbw2_addon.shadow_fog.api.ShadowRenderAPI
    private static Method mStartPreview;         // ShadowRenderAPI.startPreview(ServerLevel)
    private static Method mStopPreview;          // ShadowRenderAPI.stopPreview(ServerLevel)

    /** 一次激活会话的还原信息。 */
    public static final class ShadowSession {
        public final boolean fogWasEnabled;
        public final boolean debuffWasEnabled;
        /** true = 纯渲染预览模式（未触碰 SavedData）；false = 旧版 shadow_fog 的真实激活兜底。 */
        public final boolean previewMode;

        ShadowSession(boolean fogWasEnabled, boolean debuffWasEnabled) {
            this(fogWasEnabled, debuffWasEnabled, false);
        }

        ShadowSession(boolean fogWasEnabled, boolean debuffWasEnabled, boolean previewMode) {
            this.fogWasEnabled = fogWasEnabled;
            this.debuffWasEnabled = debuffWasEnabled;
            this.previewMode = previewMode;
        }
    }

    private ShadowFogBridge() {
    }

    public static boolean isAvailable() {
        ensureProbe();
        return available;
    }

    public static String unavailableReason() {
        ensureProbe();
        return available ? "available" : String.valueOf(failure);
    }

    private static void ensureProbe() {
        if (probed) {
            return;
        }
        synchronized (ShadowFogBridge.class) {
            if (probed) {
                return;
            }
            try {
                if (!net.minecraftforge.fml.ModList.get().isLoaded(MOD_ID)) {
                    throw new IllegalStateException("shadow_fog not installed");
                }
                ClassLoader cl = ShadowFogBridge.class.getClassLoader();
                Class<?> clsMod = Class.forName("sfmod.etbw2_addon.shadow_fog.ShadowEffectMod", false, cl);
                Class<?> clsHandler = Class.forName("sfmod.etbw2_addon.shadow_fog.event.ShadowSunEventHandler", false, cl);
                Class<?> clsData = Class.forName(
                        "sfmod.etbw2_addon.shadow_fog.event.ShadowSunEventHandler$DimensionShadowData", false, cl);
                Class<?> clsPackets = Class.forName("sfmod.etbw2_addon.shadow_fog.network.PacketHandler", false, cl);
                Class<?> clsSunPacket = Class.forName("sfmod.etbw2_addon.shadow_fog.network.ShadowSunPacket", false, cl);

                mGetOrCreateData = clsMod.getMethod("getOrCreateDimensionData", ServerLevel.class);
                mForceStop = clsHandler.getMethod("forceStopShadowSun", ServerLevel.class);
                mIsActive = clsData.getMethod("isShadowSunActive");
                mIsFog = clsData.getMethod("isFogEnabled");
                mSetFog = clsData.getMethod("setFogEnabled", boolean.class);
                mIsDebuff = clsData.getMethod("isDebuffEnabled");
                mSetDebuff = clsData.getMethod("setDebuffEnabled", boolean.class);
                mSetActive = clsData.getMethod("setShadowSunActive", boolean.class);
                mSetNoonSpawn = clsData.getMethod("setNoonSpawnTriggered", boolean.class);
                mSetDailyTrigger = clsData.getMethod("setDailyShouldTrigger", boolean.class);
                mSetLastCheckedDay = clsData.getMethod("setLastCheckedDay", long.class);
                mSetCommandQueued = clsData.getMethod("setCommandQueued", boolean.class);
                // v2.2.8 可选探测：1.3.2 新增字段/工具（缺失不影响主流程，仅收尾略欠精细）。
                try {
                    mSetStalkerSpawned = clsData.getMethod("setNightmareStalkerSpawned", boolean.class);
                } catch (Throwable ignored) {
                }
                try {
                    mSetStalkerTick = clsData.getMethod("setNightmareStalkerSpawnTick", long.class);
                } catch (Throwable ignored) {
                }
                try {
                    mRestoreGamerule = clsHandler.getMethod("restoreSpiritSunsetGamerule", ServerLevel.class);
                } catch (Throwable ignored) {
                }
                mSendToAll = clsPackets.getMethod("sendToAll", Object.class);
                cSunPacket = clsSunPacket.getConstructor(boolean.class, boolean.class);

                // v2.2.8 pre22：可选探测纯渲染预览 API（shadow_fog 1.3.3+）。
                // 存在则演出一律走预览路径（零存档污染）；缺失则退回旧真实激活路径。
                try {
                    clsRenderAPI = Class.forName(
                            "sfmod.etbw2_addon.shadow_fog.api.ShadowRenderAPI", false, cl);
                    mStartPreview = clsRenderAPI.getMethod("startPreview", ServerLevel.class);
                    mStopPreview = clsRenderAPI.getMethod("stopPreview", ServerLevel.class);
                } catch (Throwable ignored) {
                    clsRenderAPI = null;
                    mStartPreview = null;
                    mStopPreview = null;
                }
                available = true;
                LOGGER.info("[plot1cg] shadow_fog bridge ready — Shadow Sun staging available");
            } catch (Throwable t) {
                available = false;
                failure = t;
                LOGGER.info("[plot1cg] shadow_fog bridge unavailable ({}): {}",
                        t.getClass().getSimpleName(), String.valueOf(t.getMessage()));
            }
            probed = true;
        }
    }

    /**
     * 激活暗影之日（含演出特化：抑制正午刷怪 + 关闭玩家 DEBUFF）。
     *
     * <p><b>v2.2.8 pre22</b>：shadow_fog 1.3.3+ 走 {@code ShadowRenderAPI.startPreview}
     * <b>纯渲染预览</b>——只发渲染包驱动客户端紫日/雾/BGM，绝不写 SavedData（存档）、
     * 不触发真实村民感染、正午刷怪、玩家 DEBUFF；时间锁由演出侧自管并在所有结束路径还原。
     * 旧版 shadow_fog（无预览 API）退回原真实激活路径。</p>
     *
     * @return 会话对象（还原时传回 {@link #deactivate}）；模组缺失/异常时返回 null
     */
    public static ShadowSession activate(ServerLevel level) {
        if (!isAvailable()) {
            return null;
        }
        // —— 首选：纯渲染预览（零存档写入）——
        if (mStartPreview != null) {
            try {
                mStartPreview.invoke(null, level);
                LOGGER.info("[plot1cg] Shadow Sun PREVIEW activated for the cutscene "
                        + "(render-only, no savedata, no infection)");
                return new ShadowSession(true, true, true);
            } catch (Throwable t) {
                LOGGER.warn("[plot1cg] Shadow Sun preview activation failed, falling back: {}", t.toString());
            }
        }
        // —— 兜底：旧版 shadow_fog 真实激活路径（写 SavedData；deactivate 负责还原）——
        try {
            Object data = mGetOrCreateData.invoke(null, level);
            boolean fogWas = (Boolean) mIsFog.invoke(data);
            boolean debuffWas = (Boolean) mIsDebuff.invoke(data);

            if (!fogWas) {
                mSetFog.invoke(data, true);   // 机制前提：fogEnabled=true（结束后还原）
            }
            mSetDebuff.invoke(data, false);   // 演出期间不给玩家上 DEBUFF

            long day = level.getDayTime() / 24000L;
            mSetCommandQueued.invoke(data, false);
            mSetLastCheckedDay.invoke(data, day);
            mSetDailyTrigger.invoke(data, true);
            mSetNoonSpawn.invoke(data, true);   // 关键：抑制正午怪物生成
            mSetActive.invoke(data, true);

            Object packet = cSunPacket.newInstance(true, true);   // v2.2.8：silent=true——剧情里不弹「暗影之日降临」聊天提示
            mSendToAll.invoke(null, packet);    // 通知全部客户端（太阳/天色/雾/BGM 切换）

            LOGGER.info("[plot1cg] Shadow Sun activated for the cutscene (legacy real path, noon spawns suppressed, debuffs off)");
            return new ShadowSession(fogWas, debuffWas, false);
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg] Shadow Sun activation failed: {}", t.toString());
            return null;
        }
    }

    /**
     * 还原暗影之日状态（终止事件 + 恢复 fog/debuff 原值）。
     *
     * <p><b>v2.2.8</b>：不再走 {@code forceStopShadowSun}——它内部经 {@code endShadowSun}
     * 以<b>非静默</b>包广播 {@code new ShadowSunPacket(false)}，客户端会弹出
     * 「暗影之日消散」聊天提示，破坏剧情结尾。这里按 {@code endShadowSun} 语义
     * 复刻状态清理，改发 <b>silent</b> 包，客户端天色/BGM 照常还原但零聊天输出。</p>
     */
    public static void deactivate(ServerLevel level, ShadowSession session) {
        if (!isAvailable() || session == null) {
            return;
        }
        // —— 首选：纯渲染预览关闭（幂等；只发渲染包，未触碰 SavedData 无需还原）——
        if (session.previewMode && mStopPreview != null) {
            try {
                mStopPreview.invoke(null, level);
                LOGGER.info("[plot1cg] Shadow Sun PREVIEW deactivated (render-only)");
            } catch (Throwable t) {
                LOGGER.warn("[plot1cg] Shadow Sun preview deactivation failed: {}", t.toString());
            }
            return;
        }
        try {
            Object data = mGetOrCreateData.invoke(null, level);
            boolean wasActive = mIsActive != null && (Boolean) mIsActive.invoke(data);
            if (wasActive) {
                mSetLastCheckedDay.invoke(data, level.getDayTime() / 24000L);
            }
            mSetActive.invoke(data, false);
            mSetNoonSpawn.invoke(data, false);
            mSetDailyTrigger.invoke(data, false);
            mSetCommandQueued.invoke(data, false);
            if (mSetStalkerSpawned != null) {
                mSetStalkerSpawned.invoke(data, false);
            }
            if (mSetStalkerTick != null) {
                mSetStalkerTick.invoke(data, -1L);
            }
            if (mRestoreGamerule != null) {
                mRestoreGamerule.invoke(null, level);
            }
            Object packet = cSunPacket.newInstance(false, true);   // silent=true——不弹「暗影之日消散」
            mSendToAll.invoke(null, packet);
            if (!session.fogWasEnabled) {
                mSetFog.invoke(data, false);
            }
            mSetDebuff.invoke(data, session.debuffWasEnabled);
            LOGGER.info("[plot1cg] Shadow Sun deactivated silently; fog/debuff flags restored");
        } catch (Throwable t) {
            LOGGER.warn("[plot1cg] Shadow Sun deactivation failed: {}", t.toString());
        }
    }
}
