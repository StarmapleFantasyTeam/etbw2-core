package sfmod.etbw2_core.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;

/**
 * 主模组侧对「演出 / BOSS 特效档位」的只读桥接。
 *
 * <p>档位权威值存于 <b>共享 JSON</b> {@code config/etbw2_visual_config.json}，该文件由
 * 叙事模组（etbw2_narrative）的设置界面 / {@code /etbw2 visual} 写入。主模组只读取，
 * 不写盘，双方共用同一档位源，保证 BOSS 召唤特效与演出 / 激光特效同步。</p>
 *
 * <p><b>实时同步</b>：以文件最后修改时间 + 大小做变更检测，玩家在游戏内切换档位后，
 * 主模组下一次读取即可感知，无需重启。文件不存在 / 解析异常时保守回落到中配 + 全量粒子，
 * 绝不影响战斗。</p>
 *
 * <p>粒子旋钮语义与叙事保持一致：{@code particles} = full(1.0) / reduced(0.5) / off(0.0)；
 * 未显式细调时按预设：ultra=full、medium=full、low=reduced。</p>
 */
public final class VisualConfigBridge {

    private static final Logger LOGGER = LoggerFactory.getLogger("ShadowLoom");
    private static final Gson GSON = new GsonBuilder().create();

    private static EffectQuality cachedLevel = EffectQuality.MEDIUM;
    private static float cachedParticleScale = 1.0F;
    private static FileTime cachedMtime = null;
    private static long cachedSize = -1L;
    private static boolean dirty = true; // 首次强制读取

    private VisualConfigBridge() {
    }

    private static Path file() {
        String gameDir = System.getProperty("minecraft.gameDir");
        Path root = (gameDir == null || gameDir.isEmpty()) ? Path.of(".") : Path.of(gameDir);
        return root.resolve("config").resolve("etbw2_visual_config.json");
    }

    /** 回落：从主模组 ModConfigs 读取档位与粒子旋钮（core 独立安装时使用）。 */
    private static void applyModConfigLevel() {
        try {
            cachedLevel = EffectQuality.fromId(ModConfigs.BOSS_VFX_LEVEL.get());
            String p = ModConfigs.BOSS_VFX_PARTICLES.get().toLowerCase();
            if ("off".equals(p)) {
                cachedParticleScale = 0.0F;
            } else if ("reduced".equals(p)) {
                cachedParticleScale = 0.5F;
            } else {
                cachedParticleScale = 1.0F;
            }
        } catch (Throwable t) {
            // 配置尚未就绪时保守回落中配全量
            cachedLevel = EffectQuality.MEDIUM;
            cachedParticleScale = 1.0F;
        }
    }

    /** 检测共享配置是否变更；变更则重新读取。 */
    private static void refreshIfNeeded() {
        Path path = file();
        try {
            if (!Files.isRegularFile(path)) {
                // 共享 JSON 不存在（未装 narrative / 玩家只用 core）：回落到主模组 ModConfigs 档位
                if (dirty) {
                    applyModConfigLevel();
                    dirty = false;
                }
                return;
            }
            FileTime mtime = Files.getLastModifiedTime(path);
            long size = Files.size(path);
            if (!dirty && mtime.equals(cachedMtime) && size == cachedSize) {
                return;
            }
            readFrom(path, mtime, size);
        } catch (Exception ex) {
            // 读取异常：保守用全量，不影响战斗
            cachedLevel = EffectQuality.MEDIUM;
            cachedParticleScale = 1.0F;
        }
    }

    private static void readFrom(Path path, FileTime mtime, long size) {
        JsonObject root;
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            root = GSON.fromJson(reader, JsonObject.class);
        } catch (Exception ex) {
            LOGGER.warn("[etbw2/boss-vfx] 共享档位配置读取失败，回落默认：{}", ex.toString());
            cachedLevel = EffectQuality.MEDIUM;
            cachedParticleScale = 1.0F;
            cachedMtime = mtime;
            cachedSize = size;
            dirty = false;
            return;
        }
        if (root == null) {
            cachedLevel = EffectQuality.MEDIUM;
            cachedParticleScale = 1.0F;
            cachedMtime = mtime;
            cachedSize = size;
            dirty = false;
            return;
        }

        EffectQuality level = EffectQuality.MEDIUM;
        if (root.has("level") && root.get("level").isJsonPrimitive()) {
            level = EffectQuality.fromId(root.get("level").getAsString());
        }

        // 粒子旋钮：优先显式覆盖，否则用预设默认（low→reduced，其余→full）
        String particles = null;
        if (root.has("knobs") && root.get("knobs").isJsonObject()) {
            JsonObject knobs = root.getAsJsonObject("knobs");
            JsonElement e = knobs.get("particles");
            if (e != null && e.isJsonPrimitive()) {
                particles = e.getAsString();
            }
        }
        if (particles == null) {
            particles = (level == EffectQuality.LOW) ? "reduced" : "full";
        }
        String p = particles.toLowerCase();
        if ("off".equals(p)) {
            cachedParticleScale = 0.0F;
        } else if ("reduced".equals(p)) {
            cachedParticleScale = 0.5F;
        } else {
            cachedParticleScale = 1.0F;
        }

        cachedLevel = level;
        cachedMtime = mtime;
        cachedSize = size;
        dirty = false;
    }

    /** 当前档位（实时）。 */
    public static EffectQuality level() {
        refreshIfNeeded();
        return cachedLevel;
    }

    /** 当前粒子密度倍率（实时）：full=1.0 / reduced=0.5 / off=0.0。 */
    public static float particleScale() {
        refreshIfNeeded();
        return cachedParticleScale;
    }

    /** 按当前档位缩放粒子数量（至少 0）。 */
    public static int scaleCount(int base) {
        return Math.max(0, Math.round(base * particleScale()));
    }

    /** 强制下次读取时重新加载（调试 / 命令用）。 */
    public static void markDirty() {
        dirty = true;
    }

    // ===== 2.2.13：光敏模式（视听配置收口到 core 后，core 侧直接读权威 ViewSettings） =====

    /**
     * 光敏模式是否开启。开启后 core 侧的"高频闪光"类特效（光束脉冲/边缘粒子爆发等）
     * 应强制走最低档；稳态特效仍按各自配置。权威值在共享 JSON 的 photosensitive 段。
     */
    public static boolean photosensitive() {
        try {
            return ViewSettings.photosensitive();
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 光敏模式下的"有效特效档位"：光敏开启固定返回 LOW，否则返回当前档位。
     * 供 core 的光束 / 粒子特效渲染消费——光敏时自动降为低闪光强度。
     */
    public static EffectQuality flashSafeLevel() {
        try {
            return ViewSettings.flashSafeLevel();
        } catch (Throwable t) {
            return level();
        }
    }
}
