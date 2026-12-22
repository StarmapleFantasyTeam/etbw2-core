package sfmod.etbw2.narrative.cutscene;

/**
 * 四个维度首入 CG（{@code endcg} / {@code glowshroomcg} / {@code sculkcg} / {@code arcanmiracg}）
 * 的实装级分镜规格（2026-12-11 定案，来源《ETBW2维度CG实装分镜表.md》）。
 *
 * <p>每条 CG 的数据结构：</p>
 * <ul>
 *   <li>时间轴常量（TOTAL / CAMERA_END / FADE_START / FULL_BLACK / RESTORE / END）；</li>
 *   <li>分镜表：{@code double[]{at, dur, posFx, posFy, posFz, lookFx, lookFy, lookFz}}——
 *       机位与注视点均为「相对锚点（玩家入场脚底位置）」的偏移，
 *       {@code fx}=前向偏移、{@code fy}=脚底高度、{@code fz}=右向偏移（单位格），
 *       与分镜表文档的 {@code rel(P,F,R, fx, fy, fz)} 约定一致；段间硬切、段内 lerp 呼吸感；</li>
 *   <li>维度标题卡：开头叠加（与画面同步渐亮 → 正中满显 3 秒 → 渐隐），无发光。</li>
 * </ul>
 *
 * <p>均为纯环境展示：无台词、无角色演出、不压制原版音乐（维度环境曲自然延续）、
 * A 类宽幕（21:9 letterbox 开）、可跳过、CG 期间锁定玩家自主操作。</p>
 */
public final class DimCgSpecs {

    // ==================== cgId 常量（与 Etbw2Narrative 一致） ====================
    public static final String CG_END = "endcg";
    public static final String CG_GLOWSHROOM = "glowshroomcg";
    public static final String CG_SCULK = "sculkcg";
    public static final String CG_ARCANMIRA = "arcanmiracg";

    /** 四条 CG 的注册名（服务端首入检测 / 测试指令校验用，保持声明序）。 */
    public static final String[] IDS = {CG_END, CG_GLOWSHROOM, CG_SCULK, CG_ARCANMIRA};

    /** 相机与玩家最大水平距离（格）——沿用 PlotStub 约束。 */
    public static final double CAMERA_MAX_DIST_PLAYER = 14.0;
    /** 机位不低于玩家脚底 + 该高度（格）：绝不入地。 */
    public static final double CAMERA_MIN_LIFT = 0.9;

    // ==================== 维度标题卡（统一规格：开头叠加） ====================
    /** 维度卡时间轴：0 与画面揭幕同步渐入 → 正中满显 3 秒 → 渐隐，4.1s 完全消失。 */
    public static final double DIM_CARD_START = 0.0;
    public static final double DIM_CARD_END = 4.1;

    private DimCgSpecs() {
    }

    /** 是否为本组维度 CG。 */
    public static boolean isDimCg(String cgId) {
        for (String id : IDS) {
            if (id.equals(cgId)) {
                return true;
            }
        }
        return false;
    }

    // ==================== 触发维度 ====================

    /** 首入触发维度注册名。 */
    public static String dimensionOf(String cgId) {
        return switch (cgId) {
            case CG_END -> "minecraft:the_end";
            case CG_GLOWSHROOM -> "shadowlands:glowshroom_forest";
            case CG_SCULK -> "deeperdarker:otherside";
            case CG_ARCANMIRA -> "arcanmira:arcanmira_dimension";
            default -> "";
        };
    }

    // ==================== 分镜行 ====================

    /**
     * 单条 CG 的完整规格。{@code shots} 每行 14 个 double：
     * {@code at, dur, posA.fx, posA.fy, posA.fz, lookA.fx, lookA.fy, lookA.fz,
     * posB.fx, posB.fy, posB.fz, lookB.fx, lookB.fy, lookB.fz}——
     * A/B 为段首/段末机位与注视点（段内 lerp 呼吸感，段间硬切）。
     */
    public record Spec(String cgId, double total, double cameraEnd, double fadeStart,
                       double fullBlack, double restore, double end,
                       double[][] shots, DimCard card) {
    }

    /** 维度标题卡（五语言文本 + 颜色；无发光）。 */
    public record DimCard(String[][] text, String color) {
    }

    /** 按 cgId 取规格。 */
    public static Spec specOf(String cgId) {
        return switch (cgId) {
            case CG_END -> END;
            case CG_GLOWSHROOM -> GLOWSHROOM;
            case CG_SCULK -> SCULK;
            case CG_ARCANMIRA -> ARCANMIRA;
            default -> null;
        };
    }

    // ==================== endcg · 末地初见（30s / 5 运镜段） ====================

    /**
     * 收尾时序：运镜至 27.0s；27→28 渐黑 / 28.5 全黑 / 29.0 恢复操作 / 30.0 结束。
     * 叙事线：落地定场 → 岛链横扫 → 末影龙剪影（远焦不逼近）→ 生态近景 → 全景俯瞰 → 渐黑。
     */
    private static final Spec END = new Spec(CG_END,
            30.0, 27.0, 27.0, 28.5, 29.0, 30.0,
            new double[][]{
                    // ① 0–5 渐显开场·定场：越肩低角仰拍黑曜石柱群，缓推
                    {0, 5, -2.5, 1.0, 0, 8, 4.2, 0, -1.5, 1.2, 1.5, 8, 4.2, 0},
                    // ② 5–11 摇镜扫景·环境全貌：右 -6 → +6 横扫外岛轮廓
                    {5, 6, 0, 2.4, -6, 10, 2.0, 0, 0, 2.4, 6, 10, 2.0, 0},
                    // ③ 11–17 仰拍神圣·远焦剪影：末影龙天际剪影（固定 + 微仰，不逼近）
                    {11, 6, 3, 1.4, 0, 14, 9.5, 0, 3, 1.4, 0, 14, 9.5, 0},
                    // ④ 17–23 移轴虚化·生态特写：末地城与紫颂植物，缓推
                    {17, 6, 4, 0.95, -1.5, 7.5, 1.2, 0, 6, 1.1, -0.5, 7.5, 1.2, 0},
                    // ⑤ 23–27 俯拍众生·大场面：升高拉远，岛链沉入虚空纵深
                    {23, 4, -6, 8.0, 0, 6, 0.5, 0, -2, 11.0, 0, 6, 0.5, 0},
            },
            new DimCard(new String[][]{
                    {"zh_cn", "末地"}, {"zh_tw", "末地"}, {"lzh", "末地"},
                    {"en_us", "The End"}, {"ja_jp", "エンド"}
            }, "#FFFFFE"));

    // ==================== glowshroomcg · 辉光蘑菇森林初见（25s / 5 镜） ====================

    /**
     * 收尾时序：末镜机位推进贯穿至结束（渐黑期间机位继续缓动）；
     * 22→23 渐黑 / 23.5 全黑 / 24.0 恢复 / 25.0 结束。
     * 叙事线：落地定场 → 巨伞仰视 → 荧光低掠 → 林间环绕 → 林冠俯瞰渐黑。
     */
    private static final Spec GLOWSHROOM = new Spec(CG_GLOWSHROOM,
            25.0, 25.0, 22.0, 23.5, 24.0, 25.0,
            new double[][]{
                    // ① 0–5 渐显开场·定场：低角越肩（传送门框与林线同框），缓推
                    {0, 5, -2.8, 1.0, 0.5, 6, 2.5, 0, -1.8, 1.15, 0.3, 6, 2.5, 0},
                    // ② 5–10 仰拍神圣·巨物崇高：巨型发光蘑菇仰视（固定 + 仰角）
                    {5, 5, 3, 0.95, 0, 4, 8.0, 0, 3, 0.95, 0, 4, 8.0, 0},
                    // ③ 10–15 推轨跟拍·低掠：沿地面掠过菌盖与孢子微粒
                    {10, 5, 1, 0.95, -2, 7, 1.3, 0, 6, 0.95, -2, 7, 1.3, 0},
                    // ④ 15–20 摇镜扫景·环绕：林间穿行，明暗交替
                    {15, 5, 2, 1.6, -5, 5, 2.0, 0, 2, 1.6, 5, 5, 2.0, 0},
                    // ⑤ 20–25 渐隐收尾·林冠俯瞰：升高俯瞰（渐黑期间机位继续缓动）
                    {20, 5, -3, 2.0, 0, 5, 0.5, 0, -3, 7.0, 0, 5, 0.5, 0},
            },
            new DimCard(new String[][]{
                    {"zh_cn", "辉光蘑菇森林"}, {"zh_tw", "輝光蘑菇森林"}, {"lzh", "輝光蘑菇之林"},
                    {"en_us", "Glowshroom Forest"}, {"ja_jp", "輝光キノコの森"}
            }, "#FFFFFE"));

    // ==================== sculkcg · 幽邃黑暗维度初见（25s / 6 镜） ====================

    /**
     * 收尾时序：末镜机位推进贯穿至结束；22→23 渐黑 / 23.5 全黑 / 24.0 恢复 / 25.0 结束。
     * 叙事线：穿门落地 → 城市仰扫 → 迷宫近景（呼应 plot3 ⑨）→ 脉络脉动 → 坚守者剪影 → 后拉渐黑。
     */
    private static final Spec SCULK = new Spec(CG_SCULK,
            25.0, 25.0, 22.0, 23.5, 24.0, 25.0,
            new double[][]{
                    // ① 0–4 渐显开场·定场：门后越肩（蓝黑虚空 + 幽匿脉络微光），缓推
                    {0, 4, -2.5, 1.0, 0, 7, 2.0, 0, -1.6, 1.15, 0.4, 7, 2.0, 0},
                    // ② 4–8 仰拍神圣·城市轮廓：环绕抬头扫过幽匿城市结构
                    {4, 4, 2, 0.95, 0, 6, 9.0, 0, 2, 0.95, 0, 6, 9.0, 0},
                    // ③ 8–13 焦点转换·信息揭示：迷宫中心近景正对走廊幽蓝辉光，缓推
                    {8, 5, 5, 1.1, 0, 9, 1.4, 0, 6.5, 1.25, 0, 9, 1.4, 0},
                    // ④ 13–17 移轴虚化·生态特写：幽匿脉络脉动、幽蓝粒子（固定微推）
                    {13, 4, 3, 0.95, 1.5, 4.5, 0.9, 0, 3.5, 0.95, 1.2, 4.5, 0.9, 0},
                    // ⑤ 17–21 夜景氛围·剪影：坚守者远景剪影（不惊动），侧移
                    {17, 4, 0, 1.8, -4, 11, 1.6, 3, 2, 1.8, -4, 11, 1.6, 3},
                    // ⑥ 21–25 渐隐收尾·后拉升高：后拉升高（渐黑期间机位继续缓动）
                    {21, 4, -5, 3.0, 0, 6, 0.8, 0, -7, 7.0, 0, 6, 0.8, 0},
            },
            new DimCard(new String[][]{
                    {"zh_cn", "幽邃黑暗维度"}, {"zh_tw", "幽邃黑暗維度"}, {"lzh", "幽邃黑暗之界"},
                    {"en_us", "Otherside"}, {"ja_jp", "幽邃の暗黒"}
            }, "#FFFFFE"));

    // ==================== arcanmiracg · 奥术秘境初见（28s / 5 运镜段） ====================

    /**
     * 收尾时序：运镜至 26.0s；26→27 渐黑 / 27.0 全黑 / 27.5 恢复 / 28.0 结束。
     * 叙事线：入域定场 → 浮岛横扫 → 蓝苹果林 → 符文建筑仰拍 → 升高远眺 → 渐黑。
     */
    private static final Spec ARCANMIRA = new Spec(CG_ARCANMIRA,
            28.0, 26.0, 26.0, 27.0, 27.5, 28.0,
            new double[][]{
                    // ① 0–5 渐显开场·定场：门框紫水晶质感（秘境天光初现），缓推
                    {0, 5, -2.6, 1.0, 0, 6, 3.0, 0, -1.6, 1.2, 1.2, 6, 3.0, 0},
                    // ② 5–11 摇镜扫景·环境全貌：悬浮奥术岛屿与魔法水晶群，右 -6 → +6
                    {5, 6, 1, 2.6, -6, 12, 3.5, 0, 1, 2.6, 6, 12, 3.5, 0},
                    // ③ 11–17 焦点转换·核心物品：蓝苹果树林特写，缓推
                    {11, 6, 4, 1.0, -1, 7, 1.5, 0, 5.5, 1.25, -0.5, 7, 1.5, 0},
                    // ④ 17–23 仰拍神圣·符文威严：奥术建筑全景，符文微光脉动（固定 + 仰）
                    {17, 6, 3, 0.95, 0, 8, 10.0, 0, 3, 0.95, 0, 8, 10.0, 0},
                    // ⑤ 23–26 俯拍众生·全局纵深：升高远眺秘境纵深
                    {23, 3, -4, 4.0, 0, 8, 1.0, 0, -4, 8.0, 0, 8, 1.0, 0},
            },
            new DimCard(new String[][]{
                    {"zh_cn", "奥术秘境"}, {"zh_tw", "奧術秘境"}, {"lzh", "奧術秘境"},
                    {"en_us", "Arcane Realm"}, {"ja_jp", "奥術の秘境"}
            }, "#FFFFFE"));
}
