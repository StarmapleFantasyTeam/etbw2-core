package sfmod.etbw2.narrative.cutscene;

/**
 * plot2cg（灾变 · cataclysm）《古老的诅咒》共享时间轴（服务端与客户端共用，单位：秒）。
 * 演出总长 <b>184.0 秒（3 分 04 秒）</b>，随主题曲《古老的诅咒剧情插曲》时长（实测约 184 秒）放映，
 * 覆盖剧情书第二段全六节（节点 [1]–[21]，含苏醒 / 交锋 / 寒苦监牢彩蛋），对应《古老的诅咒_电影级分镜 (3)》全量分镜。
 *
 * <p>结构（与分镜表节点 [序号] 一一对齐，累计时间轴由「分镜时长速览」表精确配平，sum = 184.0）：</p>
 * <pre>
 * [1]  00:00–00:13   玩家与暗影行者对话过肩（暖金沙海）
 * [2]  00:13–00:20   金字塔内景：石棺 + 光之水晶（金光骤亮渗紫暗）
 * [3]  00:20–00:28   广角俯拍：沙漠巨龙低空盘旋
 * [4]  00:28–00:38   俯冲诅咒潮（变异爆发，巨龙坍缩为远古遗魂）
 * [5]  00:38–00:56   巨龙降落沉睡（初变期，仍保有双翼，17.56s 最长）
 * [6]  00:56–01:00   黑屏 1.0s → 地底遗魂空间 2s 渐亮（无台词）
 * [7]  01:00–01:11   远古遗魂正面近景缓推 3.0 格
 * [8]  01:11–01:18   玩家传送 + 挥击击杀尸壳（掉诅咒之线）
 * [9]  01:18–01:22   诅咒之线掉落物特写（无台词）
 * [10] 01:22–01:34   蒙太奇：发掘遗忘宝珠 + 与诅咒之线合举
 * [11] 01:34–01:41   沙漠项链嵌入遗魂残躯，法老怒吼（苏醒）
 * [12] 01:41–01:54   低角仰拍：遗魂头戴黄金头饰，无翼亡灵之躯缓缓直立（苏醒）
 * [16] 01:54–02:09   金字塔深处，遗魂盘踞，镜头缓慢环绕（交锋）
 * [17] 02:09–02:22   镜头拉远，遗魂俯视，画面渐暗（交锋）
 * [18] 02:22–02:34   推近遗骸下紫黑暗影裂隙（交锋）
 * [19] 02:34–02:51   沙面低沉共鸣，画面渐隐至黑（交锋）
 * [20] 02:51–02:57   冷蓝紫：风雪冻原，穿廊推进至寒苦监牢（彩蛋）
 * [21] 02:57–03:04   被诅咒墓碑裂缝蔓延紫暗，白眸闪光，定格切黑（彩蛋）
 * </pre>
 *
 * <p>主题曲《古老的诅咒剧情插曲》自 0.0 起播，{@link #FADE_START}（[21] 起始）处随渐黑收尾。
 * 本段剧情<b>无章节标题卡</b>。对白采用<b>绝对时间轴</b>（{@link Plot2Lines}，五语言 × 16 节拍），
 * 服务端编排（{@code Plot2Stage}）与客户端运镜（{@code Plot2CutsceneClient}）共用本文件编舞常量。</p>
 */
public final class Plot2Timeline {

    // ================= 节点累计边界（秒，与分镜表时间码一致）=================
    /** [1] 对话过肩段结束。 */
    public static final double N1_END = 13.14;
    /** [2] 石棺 + 光之水晶段结束。 */
    public static final double N2_END = 19.71;
    /** [3] 巨龙盘旋段结束。 */
    public static final double N3_END = 27.74;
    /** [4] 俯冲诅咒潮（变异爆发）段结束。 */
    public static final double N4_END = 37.96;
    /** [5] 巨龙降落沉睡段结束（= 黑屏起点）。 */
    public static final double N5_END = 55.52;
    /** [6] 黑屏转场地底段结束（= 遗魂空间渐亮完成）。 */
    public static final double N6_END = 59.90;
    /** [7] 遗魂正面近景缓推段结束。 */
    public static final double N7_END = 70.85;
    /** [8] 尸壳击杀演示段结束。 */
    public static final double N8_END = 78.15;
    /** [9] 诅咒之线特写段结束。 */
    public static final double N9_END = 81.80;
    /** [10] 蒙太奇：发掘宝珠 + 合举段结束。 */
    public static final double N10_END = 93.48;
    /** [11] 项链嵌入 / 法老怒吼段结束（苏醒）。 */
    public static final double N11_END = 100.78;
    /** [12] 遗魂直立段结束（苏醒）。 */
    public static final double N12_END = 113.92;
    /** [16] 遗魂盘踞环绕段结束（交锋）。 */
    public static final double N16_END = 128.52;
    /** [17] 拉远渐暗段结束（交锋）。 */
    public static final double N17_END = 141.66;
    /** [18] 推近暗影裂隙段结束（交锋）。 */
    public static final double N18_END = 153.34;
    /** [19] 渐隐至黑段结束（交锋）。 */
    public static final double N19_END = 170.86;
    /** [20] 寒苦监牢穿廊段结束（彩蛋）。 */
    public static final double N20_END = 176.70;
    /** [21] 墓碑定格切黑段结束（彩蛋）。 */
    public static final double N21_END = 184.00;

    // ================= 运镜节点（与分镜表 [序号] 一致）=================
    /** [0] 建立镜头时长（= [1] 对话段）。 */
    public static final double ESTABLISH_END = N1_END;
    /** [2] 石棺 + 光之水晶。 */
    public static final double SARCOPHAGUS_END = N2_END;
    /** [3] 广角俯拍巨龙盘旋。 */
    public static final double CIRCLING_END = N3_END;
    /** [4] 俯冲诅咒潮（含变异爆发）。 */
    public static final double DIVE_END = N4_END;
    /** [5] 巨龙降落沉睡。 */
    public static final double LANDING_END = N5_END;
    /** [7] 遗魂正面近景缓推（3.0 格）。 */
    public static final double WRAITH_CLOSEUP_END = N7_END;
    /** [8] 尸壳击杀演示。 */
    public static final double HUSK_KILL_END = N8_END;
    /** [9] 诅咒之线特写。 */
    public static final double THREAD_CLOSEUP_END = N9_END;
    /** [10] 蒙太奇：发掘遗忘宝珠。 */
    public static final double ORB_END = N10_END;
    /** [10] 双人合举宝珠与诅咒之线。 */
    public static final double HOLD_END = N10_END;

    // ================= 中段黑场转场（节点 [6]）=================
    /** 黑屏开始（= [5] 结束 / [6] 起点）。 */
    public static final double BLACKOUT_AT = N5_END;
    /** 全黑点（黑屏 1.0s 后）。 */
    public static final double CHAMBER_REVEAL = 56.52;
    /** 地底遗魂空间渐亮完成（= [6] 结束）。 */
    public static final double BLACKOUT_END = N6_END;

    // ================= 服务端编舞时刻（Plot2Stage 用）=================
    /** [4] 变异爆发时刻：诅咒潮顶点（巨龙坍缩为远古遗魂）。 */
    public static final double TRANSFORM_AT = 34.0;
    /** [5] 巨龙开始降落沉睡。 */
    public static final double LANDING_AT = N4_END;
    /** [8] 玩家传送至尸壳面前。 */
    public static final double TELEPORT_AT = N7_END;
    /** [8] 玩家挥击。 */
    public static final double SWING_AT = 71.60;
    /** [8] 尸壳被击杀（掉落诅咒之线）。 */
    public static final double KILL_AT = 72.20;
    /** [10] 玩家发掘遗忘宝珠（宝珠显形）。 */
    public static final double ORB_AT = N9_END;
    /** [10] 双人合举宝珠与诅咒之线。 */
    public static final double HOLD_AT = N10_END;

    // ================= 收尾 =================
    /** 主题曲起点（CG 开始即起播）。 */
    public static final double THEME = 0.0;
    /** 主题曲长度（秒，plot2_theme_song.ogg 实测约 184 秒；演出取全曲 184s）。 */
    public static final double SONG_LENGTH = 184.0;
    /** 渐黑开始（[21] 起始，运镜与主题曲收尾）。 */
    public static final double FADE_START = N20_END;
    /** 全黑（黑边收起完成）。 */
    public static final double FULL_BLACK = 180.0;
    /** 玩家视角亮起 / 恢复操作。 */
    public static final double RESTORE = 181.0;
    /** 演出彻底结束（卸载会话）。 */
    public static final double END = 182.0;
    public static final double TOTAL = 184.0;

    // ---- 跳过 ----
    public static final double SKIP_TARGET = RESTORE;  // 2.2.7：跳过落到渐亮起点（瞬切黑屏→渐亮→收黑边）
    public static final double SKIP_LOCK = FADE_START;     // 渐黑后跳过失效
    public static final double SKIP_HOLD_SECONDS = CgSharedParams.SKIP_HOLD_SECONDS; // 三秒制·全 CG 共用（单一真源见 CgSharedParams）
    public static final double HINT_VISIBLE_SECONDS = 5.0;

    // ---- 相机约束 ----
    /** 机位与玩家最大水平距离（格）。 */
    public static final double CAMERA_MAX_DIST_PLAYER = 14.0;
    /** 机位不低于玩家脚底 + 该高度（格）：绝不往地下走。 */
    public static final double CAMERA_MIN_LIFT = 0.9;

    private Plot2Timeline() {
    }

    /** 秒 → tick（服务端调度用）。 */
    public static int ticks(double seconds) {
        return (int) Math.round(seconds * 20.0);
    }
}
