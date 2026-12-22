package sfmod.etbw2.narrative.client;

import sfmod.cinematic_subtitles.subtitle.SubtitleTable;
import sfmod.etbw2.narrative.cutscene.BossSummonCg;

import java.util.function.Supplier;

/**
 * B 类「召唤 BOSS 顺切宽幕过场」的 BOSS 名牌字幕统一触发桥（2.8.7）。
 *
 * <p>把散落在各 CG 客户端类里的名牌触发逻辑（注册样式 → SRT 优先 → 内嵌兜底 →
 * TYPE_TITLE_NAME）收敛成一个入口。后续每个召唤 BOSS 接入时，只需在名幕节点调用
 * {@link #show(String, Supplier)}，不必各自重写一遍、也不会漏掉 FX 分级。</p>
 *
 * <p>名牌数据由调用方以 {@link Supplier} 传入（通常 method reference，如
 * {@code XxxLines::bossNameTable}），与既有 {@code MournersLines.bossNameTable()} 同构。</p>
 */
public final class BossNameplateBridge {

    private BossNameplateBridge() {
    }

    /**
     * 显示一次 BOSS 名牌（以 {@code TYPE_TITLE_NAME} 样式）。
     *
     * @param cgId      CG 分组名，用于 SRT 资源定位（如 {@code cg_xxx_summon}）
     * @param fallback  内嵌名牌表供应器（SRT 不可用 / 缺行时兜底）
     */
    public static void show(String cgId, Supplier<SubtitleTable> fallback) {
        // 2.8.10：传送门激活类 CG 并入 B 类但"不配字幕"——名牌在源头短路。
        if (!sfmod.etbw2.narrative.cutscene.PortalActivationCg.subtitlesFor(cgId)) {
            return;
        }
        if (!CutsceneSubtitleClient.isBackendAvailable()) {
            return;
        }
        try {
            CutsceneSubtitleClient.registerAllStyles();
            SrtSubtitleLoader.trigger(cgId, "title_name",
                    CutsceneSubtitleClient.TYPE_TITLE_NAME, fallback);
        } catch (Throwable t) {
            org.slf4j.LoggerFactory.getLogger("etbw2_narrative")
                    .warn("[summon_cg] BOSS nameplate trigger failed for {}: {}", cgId, t.toString());
        }
    }

    /**
     * 从 {@link BossSummonCg} 规格触发名牌（取 cgId + 名牌供应器）。
     * 便于 B 类会话在名幕节点一行调用：{@code BossNameplateBridge.show(spec)}。
     */
    public static void show(BossSummonCg spec) {
        if (spec == null) {
            return;
        }
        show(spec.cgId(), spec.nameplateTable());
    }
}
