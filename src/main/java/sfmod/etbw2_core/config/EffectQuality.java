package sfmod.etbw2_core.config;

/**
 * 主模组侧的演出 / BOSS 特效档位枚举，与叙事模组 {@code FxQuality} 一一对应
 * （ultra / medium / low）。档位权威值存于共享 JSON
 * {@code config/etbw2_visual_config.json}，由叙事模组的设置界面 / {@code /etbw2 visual}
 * 写入；主模组只读该文件，双方共用同一档位源，保证 BOSS 召唤特效与演出/激光特效同步。
 */
public enum EffectQuality {
    ULTRA(2, "ultra"),
    MEDIUM(1, "medium"),
    LOW(0, "low");

    private final int level;
    private final String id;

    EffectQuality(int level, String id) {
        this.level = level;
        this.id = id;
    }

    public int level() {
        return level;
    }

    public String id() {
        return id;
    }

    /** 粒子密度倍率（轻量减半），对齐叙事 FxQuality.particleScale()。 */
    public float particleScale() {
        return this == LOW ? 0.5F : 1.0F;
    }

    /** 兼容 ultra/medium/low、旧名 balanced/lite、0/1/2 与中文写法；非法值回落中配。 */
    public static EffectQuality fromId(String raw) {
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
        return MEDIUM;
    }
}
