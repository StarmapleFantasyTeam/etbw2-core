package sfmod.etbw2.narrative.client;

import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

import sfmod.etbw2.narrative.client.CutsceneClient;
import sfmod.etbw2.narrative.client.DoomStarCutsceneClient;
import sfmod.etbw2.narrative.client.ForestCutsceneClient;
import sfmod.etbw2.narrative.client.Plot2CutsceneClient;
import sfmod.etbw2.narrative.client.Plot3CutsceneClient;
import sfmod.etbw2.narrative.cutscene.CgSharedParams;

/**
 * 过场演出会话抽象：一场电影化演出（plot1cg 蜂后过场 / forestcg 暗影森林初见 /
 * doomstarcg 厄星初见）对覆盖层渲染、输入锁、HUD 隐藏与镜头控制器暴露的统一查询面。
 *
 * <p>各场演出互斥（同一时刻最多一场），各客户端类持有一个 {@code SESSION} 常量，
 * 公共组件通过 {@link #active()} 取得当前会话后按各自时间轴参数驱动。</p>
 */
public interface CutsceneSession {

    /** 当前激活的演出会话（无则返回 null；各场演出互斥）。 */
    @Nullable
    static CutsceneSession active() {
        if (CutsceneClient.isActive()) {
            return CutsceneClient.SESSION;
        }
        if (ForestCutsceneClient.isActive()) {
            return ForestCutsceneClient.SESSION;
        }
        if (DoomStarCutsceneClient.isActive()) {
            return DoomStarCutsceneClient.SESSION;
        }
        if (Plot2CutsceneClient.isActive()) {
            return Plot2CutsceneClient.SESSION;
        }
        if (Plot3CutsceneClient.isActive()) {
            return Plot3CutsceneClient.SESSION;
        }
        if (Plot4CutsceneClient.isActive()) {
            return Plot4CutsceneClient.SESSION;
        }
        if (HydeCutsceneClient.isActive()) {
            return HydeCutsceneClient.SESSION;
        }
        if (RedKnightCutsceneClient.isActive()) {
            return RedKnightCutsceneClient.SESSION;
        }
        if (PrologueCutsceneClient.isActive()) {
            return PrologueCutsceneClient.SESSION;
        }
        if (MournersCutsceneClient.isActive()) {
            return MournersCutsceneClient.SESSION;
        }
        if (PlotStubCutsceneClient.isActive()) {
            return PlotStubCutsceneClient.SESSION;
        }
        if (DimCgCutsceneClient.isActive()) {
            return DimCgCutsceneClient.SESSION;
        }
        if (EnderGuardCutsceneClient.isActive()) {
            return EnderGuardCutsceneClient.SESSION;
        }
        if (Plot5CutsceneClient.isActive()) {
            return Plot5CutsceneClient.SESSION;
        }
        if (EdCutsceneClient.isActive()) {
            return EdCutsceneClient.SESSION;
        }
        return null;
    }

    /**
     * 本场演出所属类型（2026-12-18 按演出类型分组共享参数定案）。
     * 默认 ROLE（plot 系 / 对话类剧情）；仪式演出覆写 CEREMONY；ED 覆写 ENDING。
     */
    default CgSharedParams.Type cgType() {
        return CgSharedParams.Type.ROLE;
    }

    /** 本场演出类型对应的共享参数组。 */
    default CgSharedParams.Params cgParams() {
        return CgSharedParams.of(cgType());
    }

    /** 演出是否进行中。 */
    boolean isActive();

    /** 演出已进行的秒数（以收到起始包为 0 点）。 */
    double elapsedSeconds();

    /** 跳过提示是否可见。 */
    boolean isHintVisible();

    /** 跳过提示当前透明度（0~1），供覆盖层做渐入/渐隐。 */
    default float hintAlpha() {
        return isHintVisible() ? 1.0F : 0.0F;
    }

    /** 长按空格跳过进度（0~1）。 */
    float holdProgress();

    /** 输入锁定 / 机位 / HUD 隐藏截止时刻（「恢复操作」）。 */
    double restoreAt();

    /** 渐黑开始时刻。 */
    double fadeStartAt();

    /** 全黑时刻（蜂后新版 = 渐黑完成；森林 CG = 章节标题框架起点）。 */
    double fullBlackAt();

    /**
     * 中段黑场起点（plot2cg《古老的诅咒》55.52s 黑屏转场用）。
     * 默认 -1 表示本场无中段黑场；覆盖层据此在 {@code [blackoutAt, blackoutFullAt]} 渐黑、
     * {@code [blackoutFullAt, blackoutEndAt]} 渐亮揭示下一空间。
     */
    default double blackoutAt() {
        return -1;
    }

    /** 中段黑场最暗时刻（渐黑完成 / 渐亮起点）。 */
    default double blackoutFullAt() {
        return -1;
    }

    /** 中段黑场结束时刻（下一空间已完全揭示）。 */
    default double blackoutEndAt() {
        return -1;
    }

    /** 演出彻底结束时刻（恢复提示消失）。 */
    double endAt();

    /** 跳过失效起点（标题框架内 / 死亡后）。 */
    double skipLockAt();

    /** 当前电影机位（位置 + 注视点）；返回 null = 不干预相机。 */
    @Nullable
    CameraPose cameraPose(double t);

    /** 是否为测试模式（{@code /etbw2 play_cg} 触发）：提示常驻 + 文案不同。 */
    default boolean isTestMode() {
        return false;
    }

    /**
     * 本场演出是否要求「压制其它模组 / 非原版 BGM」（2.2.7 补全）。
     *
     * <p>默认 {@code true}：绝大多数 CG 都有自己的主题曲，必须由
     * {@link CutsceneMusicGuard} 独占音乐轨。hydecg 等「无 BGM、刻意让维度环境曲
     * 自然延续」的场次覆盖为 {@code false}，避免把本就该放的音乐一并掐掉。</p>
     */
    /**
     * 2.3.4：开场是否「直切」——true 时覆盖层跳过开场的 0.8s 从黑渐亮
     * （plot4 击杀瞬间直切先驱者第一人称，绝无黑帧）。
     */
    default boolean hardCutOpening() {
        return false;
    }

    default boolean suppressForeignMusic() {
        return true;
    }

    /**
     * 本场演出是否启用 21:9 宽幕 letterbox（2026-12-11 CG 模式分级定案）。
     *
     * <p>默认 {@code true}（A/B 类：plot 系、维度展示系、doomstarcg、hydecg、悼亡者转场）；
     * C 类轻演出系（overlordcg / overlordexitcg / destroyer_boss_spawn / shadow_troll_spawn
     * 等召唤系占位）覆写为 {@code false}——全程无黑边，仅保留 HUD 隐藏与运镜。
     * 轻演出短特写（opening_ender_portal）不建会话，不经过本判定。</p>
     */
    default boolean widescreen() {
        return true;
    }

    // ==================== 2.8.7 A/B 模板行为钩子（默认 = A 类，零回归） ====================

    /** 本场演出的模板分类，默认 A 类剧情对话式。B 类召唤 BOSS 会话覆写为 SUMMON_WIDESCREEN。 */
    default sfmod.etbw2.narrative.cutscene.CgTemplateKind templateKind() {
        return sfmod.etbw2.narrative.cutscene.CgTemplateKind.PLOT_DIALOGUE;
    }

    /**
     * 宽幕是否顺切（一帧开满 / 一帧收，无滑入滑出）。A 类默认 false（沿用缓滑）；
     * B 类召唤 BOSS 过场覆写 true。
     */
    default boolean seamlessLetterbox() {
        return false;
    }

    /**
     * 中段黑幕是否硬切进出（无渐黑渐亮滑入）。A 类默认 false（沿用 fadeFactor 渐变）；
     * B 类覆写 true。
     */
    default boolean hardCutBlackout() {
        return false;
    }

    /** 是否全程禁止跳过。A 类默认 false（长按空格可跳）；B 类覆写 true。 */
    default boolean skipLocked() {
        return false;
    }

    /** 电影机位：相机眼位 + 注视点（世界坐标）。 */
    record CameraPose(Vec3 pos, Vec3 look) {
    }
}
