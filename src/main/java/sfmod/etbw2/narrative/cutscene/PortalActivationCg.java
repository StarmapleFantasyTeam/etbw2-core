package sfmod.etbw2.narrative.cutscene;

import sfmod.cinematic_subtitles.subtitle.SubtitleTable;

import java.util.function.Supplier;

/**
 * 传送门激活类 CG 规格（2.8.10 / 2026-12-16）：并入 B 类召唤 CG 模板体系统一管理
 * （顺切宽幕 / 不可跳过 / 渐黑渐亮），但<b>不配字幕</b>——既无 BOSS 名牌，也无台词字幕。
 *
 * <p>当前并入的传送门激活段：</p>
 * <ul>
 *   <li>{@code sculkcg}：幽匿本源 / 幽匿传送门激活；</li>
 *   <li>{@code opening_ender_portal}：奥术之眼激活末地传送门。</li>
 * </ul>
 *
 * <p>这些 CG 现有实现是"短特效级演出"（见 {@code PortalFlashClient} / {@code DimCgCutsceneClient}），
 * 本类只定义<strong>模板契约</strong>：字幕关闭 + 不保留出场台词；真正的 OST / 宽幕沿用各自
 * 演出驱动，字幕门控由 {@code BossNameplateBridge} / {@code CutsceneSubtitleClient} 按 cgId 执行。</p>
 */
public final class PortalActivationCg extends BossSummonCg {

    private final String cgId;
    private final String portalId;

    public PortalActivationCg(String cgId) {
        this.cgId = cgId;
        this.portalId = "portal:" + (cgId == null ? "unknown" : cgId);
    }

    @Override
    public String bossId() {
        return portalId;
    }

    @Override
    public String cgId() {
        return cgId;
    }

    @Override
    public Supplier<SubtitleTable> nameplateTable() {
        // 传送门类不配字幕：名牌供应器返回 null，调用侧在 subtitlesEnabled()=false 时不会用到。
        return () -> null;
    }

    @Override
    public boolean subtitlesEnabled() {
        return false;
    }

    @Override
    public boolean preserveEntranceLine() {
        return false;
    }

    /** helper：按 cgId 直接判断该不该配字幕（未注册的 CG 默认配）。 */
    public static boolean subtitlesFor(String cgId) {
        return !CgTemplateKind.isPortalActivation(cgId);
    }
}
