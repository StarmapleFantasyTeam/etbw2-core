package sfmod.etbw2.narrative.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.cinematic_subtitles.config.FontConfig;
import sfmod.cinematic_subtitles.config.SubtitleStyleConfig;

import java.lang.reflect.Method;

/**
 * 2.4.9：字幕后端 1.0.2(新)/1.0.4 新字体特效（fontFx / GlowConfig / Keyframe /
 * Particle / oversample）的<b>反射桥接 + 能力探测</b>。
 *
 * <p><b>为什么用能力探测而不是版本号</b>：新版特效（ShootingStarFx 等）实际是 1.0.2
 * 引入的，而 1.0.4 只是补了两个内部类；同时存在"旧 1.0.2（无 fontfx）"与
 * "新 1.0.2（有 fontfx）"同版本号但能力不同的情况。因此按版本号判断会误判。
 * 这里直接反射检测 {@code SubtitleStyleConfig.setFontFx(String)} 是否存在——存在即
 * 代表后端支持全套特效，无论它自称 1.0.2 还是 1.0.4。</p>
 *
 * <p>编译期依赖仍是 libs 里的旧 1.0.2（无这些 API），新 API 一律反射调用：后端不支持时
 * {@link #available()} 返回 false，所有方法静默 no-op，字幕退回 2.4.8 现有基础效果
 * （glow / fade / glitch / SHAKE），绝不会 NoSuchMethodError 崩溃。</p>
 */
public final class SubtitleFxBridge {

    private static final Logger LOGGER = LoggerFactory.getLogger("etbw2_narrative");
    private static Boolean availableCache;

    private SubtitleFxBridge() {
    }

    /** 运行时字幕后端是否支持新字体特效（能力探测，不看版本号）。 */
    public static boolean available() {
        if (availableCache != null) {
            return availableCache;
        }
        boolean ok = false;
        try {
            // 主判据：setFontFx 方法真实存在
            ok = methodExists(SubtitleStyleConfig.class, "setFontFx", String.class);
            // 辅判据：ShootingStarFx 类可加载（防止只有方法壳、无实现）
            if (ok) {
                try {
                    Class.forName("sfmod.cinematic_subtitles.fontfx.ShootingStarFx");
                } catch (Throwable t) {
                    ok = false;
                }
            }
        } catch (Throwable ignored) {
            ok = false;
        }
        availableCache = ok;
        return ok;
    }

    private static boolean methodExists(Class<?> cls, String name, Class<?>... params) {
        try {
            cls.getMethod(name, params);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    // ==================== 特效应用（全部反射 + 能力门控） ====================

    /** 挂字体特效 id（如 shooting_star_gold / glitch_shift_shader / bloom_intense）。 */
    public static void setFontFx(SubtitleStyleConfig style, String id) {
        if (!available()) {
            return;
        }
        invokeOn(style, "setFontFx", String.class, id);
    }

    /** 呼吸辉光：color/radius/intensity + pulsePeriod(ms)/pulseMin/pulseMax。 */
    public static void setGlowEffect(SubtitleStyleConfig style, String color, int radius,
                                     double intensity, int pulsePeriod, double pulseMin, double pulseMax) {
        if (!available()) {
            return;
        }
        try {
            Class<?> gc = Class.forName("sfmod.cinematic_subtitles.config.GlowConfig");
            Object inst = gc.getDeclaredConstructor().newInstance();
            call(gc, inst, "setColor", String.class, color);
            call(gc, inst, "setRadius", int.class, radius);
            call(gc, inst, "setIntensity", double.class, intensity);
            call(gc, inst, "setPulsePeriod", int.class, pulsePeriod);
            call(gc, inst, "setPulseMin", double.class, pulseMin);
            call(gc, inst, "setPulseMax", double.class, pulseMax);
            SubtitleStyleConfig.class.getMethod("setGlowEffect", gc).invoke(style, inst);
        } catch (Throwable t) {
            LOGGER.debug("[subtitlefx] setGlowEffect 跳过：{}", t.toString());
        }
    }

    /** 关键帧包络：紧凑串 {@code 0@dx,dy,scale,rot,alpha;0.8@0,0,1,0,1}。 */
    public static void setKeyframes(SubtitleStyleConfig style, String compact) {
        if (!available() || compact == null || compact.isEmpty()) {
            return;
        }
        try {
            Class<?> kt = Class.forName("sfmod.cinematic_subtitles.config.KeyframeTrack");
            Object inst = kt.getMethod("parseCompact", String.class).invoke(null, compact);
            if (inst == null) {
                return;
            }
            SubtitleStyleConfig.class.getMethod("setKeyframes", kt).invoke(style, inst);
        } catch (Throwable t) {
            LOGGER.debug("[subtitlefx] setKeyframes 跳过：{}", t.toString());
        }
    }

    /** 字幕粒子：tint/count/size/additive/loop。 */
    public static void setParticles(SubtitleStyleConfig style, String tint, int count,
                                    double size, boolean additive) {
        if (!available()) {
            return;
        }
        try {
            Class<?> pc = Class.forName("sfmod.cinematic_subtitles.config.ParticleConfig");
            Object inst = pc.getDeclaredConstructor().newInstance();
            call(pc, inst, "setTint", String.class, tint);
            call(pc, inst, "setCount", int.class, count);
            call(pc, inst, "setSize", double.class, size);
            call(pc, inst, "setAdditive", boolean.class, additive);
            call(pc, inst, "setLoop", boolean.class, true);
            SubtitleStyleConfig.class.getMethod("setParticles", pc).invoke(style, inst);
        } catch (Throwable t) {
            LOGGER.debug("[subtitlefx] setParticles 跳过：{}", t.toString());
        }
    }

    /** 字体高清化 oversample（仅后端支持时；旧版无此方法则静默跳过）。 */
    public static void setOversample(FontConfig font, float v) {
        if (!available()) {
            return;
        }
        try {
            Method m = FontConfig.class.getMethod("setOversample", float.class);
            m.invoke(font, v);
        } catch (Throwable t) {
            LOGGER.debug("[subtitlefx] setOversample 跳过：{}", t.toString());
        }
    }

    private static void invokeOn(Object target, String name, Class<?> param, Object value) {
        try {
            target.getClass().getMethod(name, param).invoke(target, value);
        } catch (Throwable t) {
            LOGGER.debug("[subtitlefx] {} 跳过：{}", name, t.toString());
        }
    }

    private static void call(Class<?> cls, Object inst, String name, Class<?> param, Object value) {
        try {
            cls.getMethod(name, param).invoke(inst, value);
        } catch (Throwable ignored) {
            // 单字段失败不影响整体
        }
    }
}
