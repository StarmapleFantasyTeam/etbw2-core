package sfmod.etbw2.narrative.client.ic;

import com.mojang.blaze3d.platform.GlStateManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * 2.8.9：Iris 光影字段级状态保存/恢复（移植自 ImmersiveCinematics 0.4.0 的 IrisLaneState）。
 *
 * <p>渲染跨维度独立 lane 前 capture：逐字段保存 Iris 的 pipeline 指针、gbuffer 矩阵、
 * fog、阴影/HUD/系统时钟等内部状态；渲染后 restore 全部还原，保证主画面光影不被污染。
 * 全部走 {@link IcShaderCompat} 反射，无 Iris 时 {@link #capture} 直接返回 null，
 * 调用方据此跳过——这正是 IC 在 Embeddium+Oculus / Sodium+Iris 下可用的关键机制。</p>
 */
final class IcIrisState {
    private static final String[] PIPELINE_FLAGS = {"isRenderingWorld", "isMainBound", "isBeforeTranslucent", "phase", "overridePhase"};
    private static final String[] CAPTURED_FIELDS = {"gbufferModelView", "gbufferProjection", "fogColor", "fogDensity",
            "darknessLightFactor", "tickDelta", "realTickDelta", "currentRenderedBlockEntity", "currentRenderedEntity",
            "currentRenderedItem", "currentAlphaTest", "cloudTime"};
    private static final String[] SHADOW_FIELDS = {"ACTIVE", "visibleBlockEntities", "renderDistance", "MODELVIEW", "PROJECTION", "FRUSTUM"};
    private static final String[] HAND_FIELDS = {"ACTIVE", "renderingSolid"};
    private static final String[] TIMER_FIELDS = {"frameTimeCounter", "lastFrameTime", "lastStartTime"};
    private static final String[] COUNTER_FIELDS = {"count"};

    private final Object manager;
    private final Field managerPipeline;
    private final Object previousPipeline;
    private final LevelRenderer renderer;
    private final Field rendererPipeline;
    private final Object previousRendererPipeline;
    private final Minecraft mc;
    private final boolean smartCull;
    private final SavedFields captured;
    private final SavedFields shadow;
    private final SavedFields hand;
    private final SavedFields counter;
    private final SavedFields timer;
    private SavedFields pipeline;

    static IcIrisState capture(LevelRenderer renderer, Minecraft mc) {
        Object manager = IcShaderCompat.manager();
        return manager == null ? null : new IcIrisState(manager, renderer, mc);
    }

    private IcIrisState(Object manager, LevelRenderer renderer, Minecraft mc) {
        this.manager = manager;
        this.renderer = renderer;
        this.mc = mc;
        this.smartCull = readSmartCull(mc);
        this.managerPipeline = IcShaderCompat.member(manager.getClass(), "pipeline");
        this.previousPipeline = IcShaderCompat.read(this.managerPipeline, manager);
        this.rendererPipeline = IcShaderCompat.member(LevelRenderer.class, "pipeline");
        this.previousRendererPipeline = IcShaderCompat.read(this.rendererPipeline, renderer);
        this.captured = SavedFields.instance(irisClass("uniforms.CapturedRenderingState"), "INSTANCE", CAPTURED_FIELDS);
        this.shadow = new SavedFields(irisClass("shadows.ShadowRenderer"), null, SHADOW_FIELDS);
        this.hand = SavedFields.instance(irisClass("pathways.HandRenderer"), "INSTANCE", HAND_FIELDS);
        this.counter = SavedFields.instance(irisClass("uniforms.SystemTimeUniforms"), "COUNTER", COUNTER_FIELDS);
        this.timer = SavedFields.instance(irisClass("uniforms.SystemTimeUniforms"), "TIMER", TIMER_FIELDS);
    }

    /** 渲染 lane 时把 pipeline 的渲染期标志临时改写，事后 restore。 */
    void bindPipeline(Object bound) {
        this.restoreTime();
        this.pipeline = bound == null ? null : new SavedFields(bound.getClass(), bound, PIPELINE_FLAGS);
    }

    void restoreTime() {
        this.counter.restore();
        this.timer.restore();
    }

    void restore(boolean rendered) {
        try {
            if (!rendered) {
                IcShaderCompat.invokeStatic(irisClass("gl.program.ProgramUniforms"), "clearActiveUniforms");
                IcShaderCompat.invokeStatic(irisClass("gl.program.ProgramSamplers"), "clearActiveSamplers");
                GlStateManager._glUseProgram(0);
            }
        } finally {
            if (this.pipeline != null) {
                this.pipeline.restore();
            }
            IcShaderCompat.write(this.rendererPipeline, this.renderer, this.previousRendererPipeline);
            IcShaderCompat.write(this.managerPipeline, this.manager, this.previousPipeline);
            this.captured.restore();
            this.shadow.restore();
            this.hand.restore();
            this.restoreTime();
            writeSmartCull(mc, smartCull);
        }
    }

    private static Class<?> irisClass(String name) {
        return IcShaderCompat.irisClass(name);
    }

    /** smartCull 字段在不同映射下名字不同，反射读（f_90980_ / smartCull），失败默认 true。 */
    private static boolean readSmartCull(Minecraft mc) {
        Boolean v = readBoolField(mc, "smartCull");
        return v == null || v;
    }

    private static void writeSmartCull(Minecraft mc, boolean value) {
        Field f = IcShaderCompat.member(Minecraft.class, "smartCull");
        if (f != null) {
            IcShaderCompat.write(f, mc, value);
        }
    }

    private static Boolean readBoolField(Minecraft mc, String name) {
        Field f = IcShaderCompat.member(Minecraft.class, name);
        Object v = IcShaderCompat.read(f, mc);
        return v instanceof Boolean ? (Boolean) v : null;
    }

    private static final class SavedFields {
        private final Class<?> type;
        private final Object owner;
        private final Field[] fields;
        private final Object[] values;

        static SavedFields instance(Class<?> type, String singleton, String[] names) {
            Object owner = type == null ? null : IcShaderCompat.staticField(type, singleton);
            return new SavedFields(owner == null ? null : owner.getClass(), owner, names);
        }

        SavedFields(Class<?> type, Object owner, String[] names) {
            this.type = type;
            this.owner = owner;
            this.fields = new Field[names.length];
            this.values = new Object[names.length];
            for (int i = 0; i < names.length; ++i) {
                this.fields[i] = IcShaderCompat.member(type, names[i]);
            }
            capture();
        }

        void capture() {
            for (int i = 0; i < fields.length; ++i) {
                values[i] = IcShaderCompat.read(fields[i], owner);
            }
        }

        void restore() {
            for (int i = 0; i < fields.length; ++i) {
                IcShaderCompat.write(fields[i], owner, values[i]);
            }
        }
    }
}
