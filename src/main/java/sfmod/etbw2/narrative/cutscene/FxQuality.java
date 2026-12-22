package sfmod.etbw2.narrative.cutscene;

/**
 * 演出特效级别（2.5.0）：兼顾观感、性能与光敏的三档总控。
 *
 * <p>三档统一命名为 {@link #ULTRA} / {@link #MEDIUM} / {@link #LOW}；由客户端
 * {@code VisualConfig.level()}（独立 JSON）驱动，服务端（粒子）与客户端（shader / 字幕）
 * 均可读取，保证两侧分级一致：</p>
 * <ul>
 *   <li>{@link #ULTRA} 极致：完整屏幕 shader 后处理（所有故障阵）+ 幅度增强 +
 *       流星 / 故障字体等炫酷字幕特效；</li>
 *   <li>{@link #MEDIUM} 中配：仅重要场景用 shader、其余走 2D 故障层；高光字幕 +
 *       完整出入场动画；粒子正常；</li>
 *   <li>{@link #LOW} 轻量：不用 shader，仅 2D 精简故障层 + 减少粒子；
 *       字幕走原生 cinematic_subtitles 样式（仅颜色 / 简单淡入淡出）。</li>
 * </ul>
 */
public enum FxQuality {
    ULTRA(2, "ultra"),
    MEDIUM(1, "medium"),
    LOW(0, "low");

    private final int level;
    private final String id;

    FxQuality(int level, String id) {
        this.level = level;
        this.id = id;
    }

    public int level() {
        return level;
    }

    public String id() {
        return id;
    }

    /**
     * 当前档位。2.4.7 起等级统一由客户端 {@code VisualConfig.level()}（独立 JSON）驱动，
     * 本方法仅保留 API 兼容（返回默认中配），实际判定请走 VisualConfig。
     */
    public static FxQuality current() {
        return MEDIUM;
    }

    /**
     * 兼容新名 ultra/medium/low、旧名 balanced/lite、0/1/2 与中文写法；非法值回落到中配。
     * 旧配置文件里的 balanced/lite 会被平滑迁移到 MEDIUM/LOW。
     */
    public static FxQuality fromId(String raw) {
        if (raw == null) {
            return MEDIUM;
        }
        String s = raw.trim().toLowerCase();
        if ("2".equals(s) || "ultra".equals(s) || "extreme".equals(s)
                || "极致".equals(s) || "最高".equals(s)) {
            return ULTRA;
        }
        if ("0".equals(s) || "low".equals(s) || "lite".equals(s) || "light".equals(s)
                || "轻量".equals(s) || "最低".equals(s)) {
            return LOW;
        }
        // "1" / medium / 旧 balanced / 中配 → MEDIUM（默认分支）
        return MEDIUM;
    }

    /** 是否允许全屏 shader 后处理（GL framebuffer blit）。 */
    public boolean allowShader() {
        return this != LOW;
    }

    /** 极致：所有故障阵都走 shader 且幅度增强。 */
    public boolean shaderEverywhere() {
        return this == ULTRA;
    }

    /** 粒子密度倍率（轻量减半）。 */
    public float particleScale() {
        return this == LOW ? 0.5F : 1.0F;
    }

    /** 粒子间隔倍率（轻量拉大间隔）。 */
    public float particleIntervalScale() {
        return this == LOW ? 1.6F : 1.0F;
    }

    /** BOSS 名幕是否强制走原生 cinematic_subtitles 样式（轻量）。 */
    public boolean bossTitleNative() {
        return this == LOW;
    }

    /** 是否启用炫酷 HUD 标题字（极致）。 */
    public boolean fancyTitle() {
        return this == ULTRA;
    }
}
