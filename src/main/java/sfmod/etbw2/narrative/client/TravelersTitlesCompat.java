/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  org.slf4j.Logger
 *  org.slf4j.LoggerFactory
 */
package sfmod.etbw2.narrative.client;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.client.CutsceneClient;
import sfmod.etbw2.narrative.client.CutsceneSession;
import sfmod.etbw2.narrative.client.Plot2CutsceneClient;

public final class TravelersTitlesCompat {
    private static final Logger LOGGER = LoggerFactory.getLogger((String)"etbw2_narrative");
    private static final String TT_COMMON = "com.yungnickyoung.minecraft.travelerstitles.TravelersTitlesCommon";
    private static final String TT_RENDERER = "com.yungnickyoung.minecraft.travelerstitles.render.TitleRenderer";
    private static final String TT_SERVICES = "com.yungnickyoung.minecraft.travelerstitles.services.Services";
    private static boolean ready;
    private static boolean failed;
    private static final List<Object> RENDERERS;
    private static Method clearTimer;

    private TravelersTitlesCompat() {
    }

    public static void tryInit() {
        if (ready || failed) {
            return;
        }
        try {
            Class<?> rendererCls = Class.forName(TT_RENDERER);
            clearTimer = rendererCls.getMethod("clearTimer", new Class[0]);
            Class<?> common = Class.forName(TT_COMMON);
            Field tm = common.getDeclaredField("titleManager");
            tm.setAccessible(true);
            Object manager = tm.get(null);
            if (manager != null) {
                TravelersTitlesCompat.collectRenderers(manager, rendererCls);
            }
            try {
                Class<?> services = Class.forName(TT_SERVICES);
                Field wf = services.getDeclaredField("WAYSTONES");
                wf.setAccessible(true);
                Object waystones = wf.get(null);
                if (waystones != null) {
                    TravelersTitlesCompat.collectRenderers(waystones, rendererCls);
                }
            }
            catch (Throwable throwable) {
                // empty catch block
            }
            if (RENDERERS.isEmpty()) {
                throw new IllegalStateException("no TitleRenderer fields discovered");
            }
            ready = true;
            LOGGER.info("[tt-compat] Traveler's Titles hide-while-cutscene registered ({} renderer(s))", (Object)RENDERERS.size());
        }
        catch (Throwable t) {
            failed = true;
            RENDERERS.clear();
            clearTimer = null;
            LOGGER.warn("[tt-compat] Traveler's Titles compatibility unavailable ({}): {}", (Object)t.getClass().getSimpleName(), (Object)t.getMessage());
        }
    }

    private static void collectRenderers(Object holder, Class<?> rendererCls) throws IllegalAccessException {
        for (Field f : holder.getClass().getDeclaredFields()) {
            if (!rendererCls.isAssignableFrom(f.getType())) continue;
            f.setAccessible(true);
            Object v = f.get(holder);
            if (v == null || RENDERERS.contains(v)) continue;
            RENDERERS.add(v);
        }
    }

    public static void onRenderTick() {
        if (!ready || !TravelersTitlesCompat.shouldHide()) {
            return;
        }
        try {
            for (Object r : RENDERERS) {
                clearTimer.invoke(r, new Object[0]);
            }
        }
        catch (Throwable t) {
            ready = false;
            failed = true;
            RENDERERS.clear();
            clearTimer = null;
            LOGGER.warn("[tt-compat] suppressing failed, disabled: {}", (Object)t.toString());
        }
    }

    private static boolean shouldHide() {
        if (CutsceneClient.isPreloading() || Plot2CutsceneClient.isPreloading()) {
            return true;
        }
        return CutsceneSession.active() != null;
    }

    public static void forceClear() {
        if (!ready) {
            return;
        }
        try {
            for (Object r : RENDERERS) {
                clearTimer.invoke(r, new Object[0]);
            }
        }
        catch (Throwable t) {
            ready = false;
            failed = true;
            RENDERERS.clear();
            clearTimer = null;
            LOGGER.warn("[tt-compat] forceClear failed, disabled: {}", (Object)t.toString());
        }
    }

    static {
        RENDERERS = new ArrayList<Object>();
    }
}
