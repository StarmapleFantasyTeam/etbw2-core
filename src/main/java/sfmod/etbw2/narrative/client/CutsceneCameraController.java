package sfmod.etbw2.narrative.client;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import sfmod.etbw2.narrative.Etbw2Narrative;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.ComputeFovModifierEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.Nullable;
import java.lang.reflect.Method;

/**
 * 电影镜头执行器（真·多机位第三人称运镜的反射应用层）。
 *
 * <p>演出期间由服务端生成隐形盔甲架作「相机分离锚点」（客户端 {@code setCameraEntity}
 * 跟随，使玩家本体在分镜中可见并脱离第一人称），本类再在
 * {@code ViewportEvent.ComputeCameraAngles} 中<b>逐帧反射</b>操控 {@link Camera} 的位置与朝向，
 * 机位由当前会话（{@link CutsceneSession#cameraPose}）计算——这才是「多机位拍摄」。</p>
 *
 * <p>安全钳制：机位永不低于玩家脚底（各演出机位均相对玩家/ BOSS 上抬，从结构上保证
 * 不往地下走、不穿墙）。</p>
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = Etbw2Narrative.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class CutsceneCameraController {

    private static final Logger LOGGER = LoggerFactory.getLogger("etbw2_narrative");
    private static final Minecraft MC = Minecraft.getInstance();

    /** v1.8.7 诊断：每秒输出一条相机姿态，供「日志+代码」坐实旋转是否被真正应用。 */
    public static final boolean DIAG_ENABLED = true;
    private static int lastDiagSec = -1;

    /** Camera.setPosition(DDD)（SRG m_90584_）：把相机摆到指定眼位。 */
    private static Method setPosition;
    /** Camera.setRotation(FF)（SRG m_90572_）：yRot, xRot。 */
    private static Method setRotation;

    private CutsceneCameraController() {
    }

    /** 装配期缓存反射方法（缺失则降级为现有第一人称相机）。 */
    public static void init() {
        // 生产 jar 经 reobf 后 Camera 方法名为 SRG（m_90584_/m_90572_）；
        // 开发环境为反混淆名（setPosition/setRotation）。两种都尝试以保证双环境可用。
        setPosition = findCameraMethod(
                new Class[]{double.class, double.class, double.class}, "setPosition", "m_90584_");
        setRotation = findCameraMethod(
                new Class[]{float.class, float.class}, "setRotation", "m_90572_");
        if (setPosition == null || setRotation == null) {
            LOGGER.warn("[CutsceneCamera] 未能解析 Camera 反射方法（setPosition/setRotation）；"
                    + " 电影化多机位运镜将降级为静态相机");
        } else {
            LOGGER.info("[CutsceneCamera] 相机反射方法已就绪（多机位运镜可用）");
        }
    }

    /** 按候选名顺序查找 Camera 的私有方法（含 SRG 名），返回首个可用者。 */
    private static Method findCameraMethod(Class<?>[] params, String... names) {
        for (String name : names) {
            try {
                Method m = Camera.class.getDeclaredMethod(name, params);
                m.setAccessible(true);
                return m;
            } catch (Throwable ignored) {
                // 尝试下一个候选名
            }
        }
        return null;
    }

    /** 该时刻是否应干预相机（会话激活且未到「恢复操作」）。 */
    public static boolean applies(CutsceneSession session, double t) {
        return session != null && session.isActive() && t < session.restoreAt();
    }

    /**
     * 把相机摆到会话机位（位置 + 朝向 look-at）。
     * 调用方应在 {@code ViewportEvent.ComputeCameraAngles} 中、相机 setup 之后执行。
     *
     * <p><b>v1.8.6c 朝向修复</b>：Forge 1.20.1 在本事件返回后会执行
     * {@code camera.setAnglesInternal(event.getYaw(), event.getPitch())}——用<b>事件对象</b>里的
     * yaw/pitch 强行覆盖相机旋转（事件字段默认取相机实体的旋转，即触发瞬间玩家的视角）。
     * 此前只反射改 Camera 本体，旋转每帧被打回，表现为「运镜朝向一直跟随玩家触发时的视角」。
     * 现把计算出的 yaw/pitch 返回给调用方，由调用方写回事件（{@code event.setYaw/setPitch}）。</p>
     *
     * @return 本次机位的 {@code [yaw, pitch]}（度）；反射不可用 / 无机位 / 无玩家时返回 {@code null}
     *        （调用方不触碰事件，保持原相机）。
     */
    @Nullable
    public static float[] applyTo(Camera camera, CutsceneSession session, double t) {
        if (setPosition == null || setRotation == null) {
            return null; // 反射不可用：保持原相机（玩家或盔甲架），演出降级但仍可看字幕
        }
        // 2.2.7 补全：CAMERA_END 之后多数 CG 的 cameraPose 返回 null，若放任不干预，
        // 相机会在渐黑前回落到盔甲架 / 玩家头位（用户反馈的「最后一帧突然切到玩家头内」）。
        // 统一层沿用最后一个有效机位，让渐黑稳定发生在电影机位上；到 restoreAt() 相机
        // 控制器不再 applies，各 CG 再 releaseCamera() 交还第一人称。
        CutsceneSession.CameraPose pose = CutsceneCameraFrozen.resolve(session, t, session.cameraPose(t));
        if (pose == null) {
            return null;
        }
        LocalPlayer player = MC.player;
        if (player == null) {
            return null;
        }
        Vec3 pos = clampAboveGround(pose.pos(), player);

        double dx = pose.look().x - pos.x;
        double dy = pose.look().y - pos.y;
        double dz = pose.look().z - pos.z;
        double horiz = Math.max(0.05, Math.sqrt(dx * dx + dz * dz));
        // pre23 修复：Minecraft yaw 约定为「面朝方向 = (-sin yaw, cos yaw)」，
        // 因此由方向向量反推 yaw 必须用 atan2(-dx, dz)。旧公式 atan2(dx, dz) 把
        // 水平朝向沿南北轴镜像——特写镜头越近、越变焦，偏移越致命（村民特写
        // 被甩到画面边缘 45° 处，即用户截图中的「摄像机偏移」）。与
        // ShadowWorldManager / 原版 Entity#lookAt 的 atan2(dz, dx) - 90° 等价。
        float yaw = (float) (Math.atan2(-dx, dz) * 180.0 / Math.PI);
        float rawPitch = (float) (-Math.atan2(dy, horiz) * 180.0 / Math.PI);
        // v1.8.7 诊断 + 安全钳制：俯角硬上限 45°（所有正常分镜俯角均 ≤16°，仰拍紫日达 -88°；
        // 收在 45° 既杜绝任何几何/回退异常导致的近垂直俯视，又不伤任何正常镜头）。
        // 同时保留 rawPitch 供日志坐实真实俯角来源。
        float pitch = Math.max(-89.0F, Math.min(45.0F, rawPitch));

        if (DIAG_ENABLED) {
            int sec = (int) t;
            if (sec != lastDiagSec) {
                lastDiagSec = sec;
                Vec3 rp = pose.pos();
                Vec3 lk = pose.look();
                LOGGER.info("[CutsceneCamera][diag] t={} camEnt={} rawPos=({},{},{}) clampPos=({},{},{}) look=({},{},{}) horiz={} yaw={} rawPitch={} pitch={} reflect={}",
                        sec,
                        (MC.getCameraEntity() != null ? MC.getCameraEntity().getClass().getSimpleName() : "null"),
                        rp.x, rp.y, rp.z,
                        pos.x, pos.y, pos.z,
                        lk.x, lk.y, lk.z,
                        horiz, yaw, rawPitch, pitch,
                        (setPosition != null && setRotation != null));
            }
        }

        try {
            setPosition.invoke(camera, pos.x, pos.y, pos.z);
            setRotation.invoke(camera, yaw, pitch);
        } catch (Throwable ignored) {
            // 单帧失败不影响整体
        }
        return new float[]{yaw, pitch};
    }

    /**
     * 机位永不低于其所在 XZ 的本地地面 + 0.9 格（绝不往地下走）。
     *
     * <p>v1.5.2 改为按<b>相机所在 XZ 的本地地形</b>钳制（而非玩家 Y），使飞抵远处村庄的
     * 变异特写也能正确落在村庄地面，不受玩家所在位置高程影响；区块尚未加载到本地时
     * 退化为不钳制（使用分镜给定的高度），待区块加载后自然贴合。</p>
     */
    private static Vec3 clampAboveGround(Vec3 pos, LocalPlayer player) {
        // v2.2.7：地下实景态（紫水晶巨蟹巢穴）旁路——WORLD_SURFACE 高度图是地表，
        // 地下机位会被整段顶到地表，实景段拍不到巨蟹。实景段玩家已隐藏、无坠机风险。
        // 第 26 轮：村民镜头段同样旁路——机位是服务端在真实村庄内选出的绝对坐标，
        // 已校验「自身通透 + 视线无遮挡 + 该 XZ 高度图≈地面」；再按 WORLD_SURFACE 钳制
        // 反而可能因客户端侧树叶/屋檐高度图差异把相机顶到建筑上方，从墙外拍不到村民。
        if (CutsceneClient.undergroundSceneActive() || CutsceneClient.villagerShotClampBypassed()) {
            return pos;
        }
        double floor = pos.y - 1000.0; // 默认不钳制，除非找到本地地面
        try {
            net.minecraft.world.level.Level lvl = MC.level;
            if (lvl != null) {
                int gx = (int) Math.floor(pos.x);
                int gz = (int) Math.floor(pos.z);
                if (lvl.hasChunk(gx >> 4, gz >> 4)) {
                    double ground = lvl.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, gx, gz) + 0.9;
                    if (ground > floor) {
                        floor = ground;
                    }
                }
            }
        } catch (Throwable ignored) {
            // 本地地形不可用：退化为不钳制
        }
        return pos.y < floor ? new Vec3(pos.x, floor, pos.z) : pos;
    }

    /**
     * 电影化 FOV 变焦（仅渲染期，不影响实际游戏视角 {@code options.fov}）。
     *
     * <p>由 {@link CutsceneClient#getCinematicFov()} 驱动：特定镜头段（暗影之日紫日特写、
     * 变异特写）置 {@code <1} 放大画面；其余为 {@code 1.0}（原样）。通过
     * {@link ComputeFovModifierEvent} 修改当帧 FOV，玩家退出演出即恢复原视野。</p>
     */
    @SubscribeEvent
    public static void onComputeFov(ComputeFovModifierEvent event) {
        // 2026-12-11：opening_ender_portal 轻演出短特写——FOV 缓推拉近（门框/眼嵌槽特写），
        // 仅渲染期变焦，不触碰实际视野设置；与演出会话互斥时演出优先。
        if (PortalFlashClient.isActive() && !CutsceneClient.isActive()) {
            event.setNewFovModifier(event.getNewFovModifier() * PortalFlashClient.fovModifier());
            return;
        }
        if (!CutsceneClient.isActive() || CutsceneClient.isPreloading()) {
            return;
        }
        // 2.8.25：plot1 跨维度段由 ShadowWorldManager.storyboardPose 驱动（相让位、cinematicFov
        // 不再反映该段），其段内 fov（高空航拍缓缓拉宽 → 抬高横移稳定）优先在此生效。
        float storyFov = sfmod.etbw2.narrative.client.ShadowWorldManager.getStoryboardFov();
        if (storyFov != 1.0F) {
            event.setNewFovModifier(event.getNewFovModifier() * storyFov);
            return;
        }
        float fov = CutsceneClient.getCinematicFov();
        if (fov != 1.0F) {
            event.setNewFovModifier(event.getNewFovModifier() * fov);
        }
    }
}
