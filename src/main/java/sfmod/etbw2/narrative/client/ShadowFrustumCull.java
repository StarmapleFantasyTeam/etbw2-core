package sfmod.etbw2.narrative.client;

import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

/**
 * 2.3.1：跨维度场景替换的<strong>视锥剔除</strong>工具。
 *
 * <p>用途：ENGAGE 揭幕后，不再把服务端发来的所有区块（正方形范围）逐帧注入，
 * 而是以<strong>预算的影子运镜机位</strong>为准，只注入真实画幅覆盖的区块——
 * 画幅内（哪怕边缘一个像素）同步替换，画幅外（含电影宽幕黑边）一律忽略，
 * 低性能优先。这正是用户反复强调的「视野内同步替换 + 画幅外忽略」口径。</p>
 *
 * <p><b>为什么不用 MC 的 Frustum</b>：揭幕当帧真实相机尚未切到影子机位
 * （CameraMixin 在 ENGAGE 后才接管），读取当前相机矩阵会拿到错误视锥。
 * 这里改用「运镜机位 + 朝向 + FOV」的解析法向量判定，纯数学、无副作用，
 * 可对任意预算时刻求值。</p>
 *
 * <p><b>判定模型</b>：把每个区块近似为一个以中心为球心、半径 = 区块对角线一半
 * 的球，做「球是否与视锥相交」判定。视锥由相机位置、forward/right/up 基、水平
 * 与垂直半角张成。区块球只要与视锥任一区域相交即视为可见（保证边缘一个方块
 * 进入画幅就替换，绝不漏块）。电影黑边通过收窄垂直半角体现（letterbox）。</p>
 */
public final class ShadowFrustumCull {

    /** 视锥参数（由预算机位构造，一次构造多次判定）。 */
    public static final class FrustumSpec {
        final Vec3 eye;
        final Vec3 forward;
        final Vec3 right;
        final Vec3 up;
        final double tanHalfHFov;
        final double tanHalfVFov;
        final double farSq;

        private FrustumSpec(Vec3 eye, Vec3 forward, Vec3 right, Vec3 up,
                            double tanHalfHFov, double tanHalfVFov, double farBlocks) {
            this.eye = eye;
            this.forward = forward;
            this.right = right;
            this.up = up;
            this.tanHalfHFov = tanHalfHFov;
            this.tanHalfVFov = tanHalfVFov;
            this.farSq = farBlocks * farBlocks;
        }
    }

    /**
     * 2.3.4：由真实运镜位姿构造视锥（{@code cameraPose()} 的 {x,y,z,yaw,pitch}）。
     *
     * <p><b>为什么必须用真实朝向而非 eye→center</b>：2.8.25 两段式电影镜头后半段
     * 「视角稍微缓缓抬高（pitch 40°→32°，更接近平视）」是<b>刻意抬头</b>的，
     * 相机并不始终看向 center。两点法在该段与真实相机朝向偏差达 11° 以上，
     * 导致真实画幅内远处区块被误剔除、露出主世界地形（录屏 t=20s 实证）。</p>
     *
     * <p>工程内已验证的 yaw/pitch 约定（与 {@code DialogueCameraTemplates}、
     * {@code ShadowWorldManager.cameraPose()} 一致）：
     * <ul>
     *   <li>yaw=0 朝 +Z，yaw 增大朝 -X → {@code forward_xz = (-sin(yaw), 0, cos(yaw))}；</li>
     *   <li>pitch 正 = 低头俯视，负 = 抬头仰拍 → {@code forward_y = -sin(pitch)}。</li>
     * </ul>
     * 基向量：{@code right = forward × (0,1,0)}（forward 朝 +Z 时 right = -X，符合 MC 屏幕右方），
     * {@code up = right × forward}。</p>
     */
    public static FrustumSpec fromPose(double[] pose, double hFovDeg, double vFovDeg, double farBlocks) {
        Vec3 eye = new Vec3(pose[0], pose[1], pose[2]);
        double yaw = Math.toRadians(pose[3]);
        double pitch = Math.toRadians(pose[4]);
        double cp = Math.cos(pitch);
        Vec3 forward = new Vec3(
                -Math.sin(yaw) * cp,
                -Math.sin(pitch),
                Math.cos(yaw) * cp).normalize();
        Vec3 right = forward.cross(new Vec3(0, 1, 0));
        if (right.lengthSqr() < 1.0E-6) {
            right = new Vec3(1, 0, 0);
        }
        right = right.normalize();
        Vec3 up = right.cross(forward).normalize();
        return new FrustumSpec(eye, forward, right, up,
                Math.tan(Math.toRadians(hFovDeg) * 0.5) * EDGE_FOV_MARGIN,
                Math.tan(Math.toRadians(vFovDeg) * 0.5) * EDGE_FOV_MARGIN,
                farBlocks);
    }

    /**
     * 由「机位 + 注视点」构造视锥（两点法，仅作兜底；运镜用 {@link #fromPose}）。
     *
     * <p>刻意不用 yaw/pitch→forward 换算：本工程里 camMode 0/1/2 的运镜都注视场景中心
     * {@code center}（源码中 dx=center.x-x 等即证据），直接用 {@code normalize(target-eye)}
     * 得到 forward，完全绕开 yaw/pitch 正负语义歧义，保证视锥方向与真实渲染一致。</p>
     *
     * @param eye       机位世界坐标
     * @param target    注视点（场景中心）
     * @param hFovDeg   水平视场角（度）
     * @param vFovDeg   垂直视场角（度，已含电影黑边收窄）
     * @param farBlocks 远裁剪距离（格）
     */
    public static FrustumSpec fromLookAt(Vec3 eye, Vec3 target, double hFovDeg, double vFovDeg, double farBlocks) {
        Vec3 forward = target.subtract(eye);
        if (forward.lengthSqr() < 1.0E-6) {
            forward = new Vec3(0, 0, 1);
        }
        forward = forward.normalize();
        // right = forward × globalUp（globalUp=(0,1,0)），degenerate 时兜底 +X。
        Vec3 right = forward.cross(new Vec3(0, 1, 0));
        if (right.lengthSqr() < 1.0E-6) {
            right = new Vec3(1, 0, 0);
        }
        right = right.normalize();
        // up = right × forward。
        Vec3 up = right.cross(forward).normalize();
        return new FrustumSpec(eye, forward, right, up,
                Math.tan(Math.toRadians(hFovDeg) * 0.5),
                Math.tan(Math.toRadians(vFovDeg) * 0.5),
                farBlocks);
    }

    /**
     * 区块是否落在视锥内（含边缘余量）。用「区块 AABB 中心球 vs 视锥」判定：
     * 球心到相机的方向在水平/垂直半角内，或球的角半径补足后仍与视锥边界相交 → 可见。
     *
     * @param spec      视锥
     * @param chunkX    区块 X
     * @param chunkZ    区块 Z
     * @param centerY   场景地表高度（区块垂直方向用固定高度带近似，见下方 Y_HALF）
     */
    public static boolean chunkVisible(FrustumSpec spec, int chunkX, int chunkZ, double centerY) {
        double cx = chunkX * 16.0 + 8.0;
        double cz = chunkZ * 16.0 + 8.0;
        double cy = centerY;
        double dx = cx - spec.eye.x;
        double dy = cy - spec.eye.y;
        double dz = cz - spec.eye.z;

        double depth = dx * spec.forward.x + dy * spec.forward.y + dz * spec.forward.z;
        // 2.3.3：地形起伏容差——不同区块地表高度可能比 centerY 高/低数十格，
        // 在 forward/up 轴上的投影误差分别为 ΔY*|forward.y| 与 ΔY*|up.y|。
        double depthTol = Y_TOLERANCE * Math.abs(spec.forward.y);
        // 相机后方（含区块半径 + 地形起伏回退）：不可见。
        if (depth < -(BLOCK_RADIUS + depthTol)) {
            return false;
        }
        double horiz = dx * spec.right.x + dy * spec.right.y + dz * spec.right.z;
        double vert = dx * spec.up.x + dy * spec.up.y + dz * spec.up.z;

        // 距离上限（远裁剪）：球心距离平方 - 半径 > far² 才剔除。
        double distSq = dx * dx + dy * dy + dz * dz;
        if (distSq - BLOCK_RADIUS_SQ > spec.farSq) {
            return false;
        }

        // 视锥半宽随深度线性增长；区块半径 + 地形起伏容差作为角度余量加进来
        //（保证起伏地形下边缘一个方块进入画幅即替换，绝不漏块）。
        // 2.3.6：黏土山高地形相对 centerY 的 ΔY 不仅影响 vert/up，也会通过 forward.y
        // 改变 depth，进而缩小 allowedH —— 水平方向必须同样补 Y_TOLERANCE*|forward.y|。
        double allowedH = Math.max(0.0, depth) * spec.tanHalfHFov + BLOCK_RADIUS
                + Y_TOLERANCE * Math.abs(spec.forward.y);
        double allowedV = Math.max(0.0, depth) * spec.tanHalfVFov + BLOCK_RADIUS
                + Y_TOLERANCE * Math.abs(spec.up.y);
        return Math.abs(horiz) <= allowedH && Math.abs(vert) <= allowedV;
    }

    /**
     * 2.3.5：画幅边缘安全余量（tan 半角乘数）。
     * 抵消 FOV 乘数（storyboardFov）、21:9 黑边渐入与窗口尺寸读取误差，
     * 确保「半个方块 / 一个像素进入画幅即替换」——实测右上角橙色主世界小块即边缘误剔。
     */
    private static final double EDGE_FOV_MARGIN = 1.08;
    /** 区块中心球半径：水平半对角 8√2≈11.3，取 18 格（2.3.5 放宽，保证角落进入即替换）。 */
    private static final double BLOCK_RADIUS = 18.0;
    private static final double BLOCK_RADIUS_SQ = BLOCK_RADIUS * BLOCK_RADIUS;
    /** 地表高度起伏容差（格）：主世界黏土山/山地相对 centerY 可高数十格（配合真实高度采样使用）。 */
    private static final double Y_TOLERANCE = 48.0;

    /**
     * 电影宽幕黑边收窄后的垂直 FOV。
     *
     * <p>21:9 画幅在 16:9 屏幕上，黑边高度各占约 (1 - (9/21)/(9/16))/2 ≈ 11.9%。
     * 黑边区域按用户口径属于「画幅外」，不替换。这里把垂直 FOV 按可见比例收窄：
     * 有效垂直角 = 原始垂直角 × (画幅内容高度 / 屏幕高度)。
     * 若非宽幕演出（letterboxFactor≈0）则原样返回。</p>
     *
     * @param vFovDeg        原始垂直 FOV（度）
     * @param letterboxFrac  黑边占屏幕高度比例（0~0.5，单侧），0=无黑边
     */
    public static double applyLetterbox(double vFovDeg, double letterboxFrac) {
        if (letterboxFrac <= 0.0) {
            return vFovDeg;
        }
        double visible = Math.max(0.1, 1.0 - 2.0 * Math.min(0.49, letterboxFrac));
        // 用 tan 缩放保持边缘透视一致：tan(new/2) = tan(old/2) * visible。
        double half = Math.atan(Math.tan(Math.toRadians(vFovDeg) * 0.5) * visible);
        return Math.toDegrees(half * 2.0);
    }

    private ShadowFrustumCull() {
    }
}
