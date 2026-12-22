package sfmod.etbw2.narrative.cutscene;

import sfmod.etbw2.narrative.Etbw2Narrative;

/**
 * 过场 CG 模板分类（2.8.7 / 2026-12-15 定案）：全部过场拆成两套<b>独立模板</b>，
 * 判定以 cgId 为准，各模板的宽幕 / 黑幕 / 跳过 / 台词行为互不串用。
 *
 * <p><b>A 类 · {@link #PLOT_DIALOGUE}（剧情对话式）</b>：plot1~plot6、维度首入 CG、
 * forest/doomstar/prologue、hyde/redknight 对话，以及<b>奥术领主相关 CG、末影守卫
 * 这类剧情对话式 BOSS 出场 CG</b>（本轮暂归此类，可跳过对话）。沿用既有机制：
 * letterbox 缓滑入 / 缓滑出、渐黑渐亮转场、长按空格可跳、boss_dialogs 台词在
 * 演出期由全局闸口压制（末影守卫等由客户端在 CG 段回放补上）。</p>
 *
 * <p><b>B 类 · {@link #SUMMON_WIDESCREEN}（召唤 BOSS 顺切宽幕）</b>：其余召唤 BOSS
 * 触发的出场 / 死亡过场。统一新规则——顺切宽幕（letterbox 一帧开满，无滑入滑出）、
 * 出场 / 入场固定渐黑渐亮、分镜切换用独立黑幕节点硬切进出（无黑幕滑入）、全程
 * 不可跳过、逐 BOSS 可在客户端视觉 JSON 单独关闭出场 / 死亡过场、保留出场台词、
 * 附带 BOSS 名牌字幕接口。</p>
 *
 * <p><b>判定保守原则</b>：只认显式名单；未知 cgId 一律回落 A 类（零回归），
 * 后续每接一个 B 类召唤 BOSS CG，把它的 cgId 注册进 {@link #SUMMON_IDS} 即可。</p>
 *
 * <p><b>2.8.10：传送门激活类 CG 并入 B 类</b>——{@code sculkcg}（幽匿传送门）与
 * {@code opening_ender_portal}（末地传送门激活）统一归入 B 类模板体系统一管理
 * （顺切宽幕 / 不可跳过 / 渐黑渐亮的规则口径），但它们<b>不配字幕</b>：无 BOSS 名牌、
 * 无出场台词字幕。以 {@link #PORTAL_ACTIVATION_IDS} 单独标记，见
 * {@link PortalActivationCg}。</p>
 */
public enum CgTemplateKind {

    /** A 类：剧情 / 对话式（可跳过）。 */
    PLOT_DIALOGUE,
    /** B 类：召唤 BOSS 顺切宽幕（不可跳过）。 */
    SUMMON_WIDESCREEN;

    public boolean isSummon() {
        return this == SUMMON_WIDESCREEN;
    }

    public boolean isPlotDialogue() {
        return this == PLOT_DIALOGUE;
    }

    /**
     * A 类显式名单：plot 系 + 维度展示 + 剧情对话式出场。
     * 注意：奥术领主相关（arcanmira 维度首入 / hydecg 海德）与末影守卫
     * （{@code ender_guarder_spawn}）按 2026-12-15 定案暂归本类。
     */
    private static final String[] PLOT_DIALOGUE_IDS = {
            Etbw2Narrative.CG_PLOT1,
            Etbw2Narrative.CG_PLOT2,
            Etbw2Narrative.CG_PLOT3,
            Etbw2Narrative.CG_PLOT4,
            Etbw2Narrative.CG_PLOT5,
            Etbw2Narrative.CG_PLOT6,
            Etbw2Narrative.CG_FOREST,
            Etbw2Narrative.CG_DOOMSTAR,
            Etbw2Narrative.CG_PROLOGUE,
            Etbw2Narrative.CG_HYDE,
            Etbw2Narrative.CG_REDKNIGHT,
            Etbw2Narrative.CG_END,
            Etbw2Narrative.CG_GLOWSHROOM,
            Etbw2Narrative.CG_SCULK,
            Etbw2Narrative.CG_ARCANMIRA,
            Etbw2Narrative.CG_OVERLORD,
            Etbw2Narrative.CG_OVERLORD_EXIT,
            Etbw2Narrative.CG_ENDER_GUARDER_SPAWN,
            Etbw2Narrative.CG_MOURNERS_SPAWN,
            Etbw2Narrative.CG_SHADOW_TROLL_SPAWN
    };

    /**
     * B 类显式名单：召唤 BOSS 顺切宽幕过场。
     * 本轮只搭框架；后续每接一个召唤 BOSS CG 在此注册其 cgId。
     * 悔恨：悼亡者 / 渊影巨魔召唤段按 v2 规则虽有"纯出场"性质，但 2026-12-15
     * 定案中剧情仪式型与末影守卫一并暂留 A 类，故不在此列。
     */
    private static final String[] SUMMON_IDS = {
            // 后续新增：Etbw2Narrative.CG_XXX_SUMMON
    };

    /**
     * 2.8.10：传送门激活类 CG（并入 B 类体系，但不配字幕）。
     * sculkcg = 幽匿传送门激活 / opening_ender_portal = 末地传送门激活。
     */
    private static final String[] PORTAL_ACTIVATION_IDS = {
            Etbw2Narrative.CG_SCULK,
            Etbw2Narrative.CG_OPENING_ENDER_PORTAL
    };

    private static boolean in(String cgId, String[] ids) {
        if (cgId == null || cgId.isEmpty()) {
            return false;
        }
        for (String id : ids) {
            if (cgId.equalsIgnoreCase(id)) {
                return true;
            }
        }
        return false;
    }

    /** 按 cgId 判定模板；未知 cgId 保守回落 A 类。传送门激活类归 B 类。 */
    public static CgTemplateKind of(String cgId) {
        if (in(cgId, SUMMON_IDS) || isPortalActivation(cgId)) {
            return SUMMON_WIDESCREEN;
        }
        return PLOT_DIALOGUE;
    }

    public static boolean isSummonCg(String cgId) {
        return in(cgId, SUMMON_IDS) || isPortalActivation(cgId);
    }

    /** 是否为传送门激活类 CG（B 类子型，不配字幕）。 */
    public static boolean isPortalActivation(String cgId) {
        return in(cgId, PORTAL_ACTIVATION_IDS);
    }

    public static boolean isPlotDialogue(String cgId) {
        return !isSummonCg(cgId);
    }
}
