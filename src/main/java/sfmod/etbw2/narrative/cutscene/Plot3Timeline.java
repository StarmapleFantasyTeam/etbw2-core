package sfmod.etbw2.narrative.cutscene;

/**
 * plot3cg（幽邃黑暗 · deeperdarker）共享时间轴 v2（2.2.10 穿插式实装，服务端与客户端共用，单位：秒）。
 *
 * <p>结构（对齐预览器 plot3cg 定稿）：4 剧情段（咒翼灵骸）↔ 4 穿插展示段（远古城市实景：
 * 搜寻/主街/坚守者剪影/传送门中景+坚守者演示掉深渊之心）+ ⑨ 跨维度特写（幽黯维度迷宫
 * 混沌刷怪笼近景正对）+ ⑩ 切回收尾（执念散去）。总长 160s 不变。</p>
 *
 * <p><b>无章节标题卡</b>——plot3 只是引导进入第二章幽匿篇章的过渡，非转章节点；
 * 正式「第二章 / 幽匿悄然蔓延」卡在 sculkcg。154s 渐黑 / 157 全黑 → 保持黑屏至 160 结束。</p>
 *
 * <p>运镜为「多机位时间切换」（影视分镜硬切），段边界零覆盖瞬切。</p>
 */
public final class Plot3Timeline {

    /** 对白起点（秒）。 */
    public static final double DIALOGUE_START = 3.0;
    /** 对白铺陈总时长（秒）。 */
    public static final double DIALOGUE_SPAN = 145.0;

    // ---- 段边界（穿插式，段边界零覆盖瞬切） ----
    /** ② 展示段起点：搜寻 → 远古城市入口（服务端把玩家切到城市取景点）。 */
    public static final double SEG2_TO_CITY = 12.0;
    /** ③ 剧情段起点：切回咒翼灵骸（面部特写）。 */
    public static final double SEG3_TO_STORY = 26.0;
    /** ④ 展示段起点：城市主街 / 尖啸器。 */
    public static final double SEG4_TO_CITY = 38.0;
    /** ⑤ 剧情段起点：环绕推进。 */
    public static final double SEG5_TO_STORY = 54.0;
    /** ⑥ 展示段起点：坚守者剪影 / 深渊之心特写（演示坚守者此时生成）。 */
    public static final double SEG6_TO_CITY = 66.0;
    /** ⑦ 剧情段起点：对话收尾。 */
    public static final double SEG7_TO_STORY = 80.0;
    /** ⑧ 展示段起点：传送门中景 + 坚守者演示（44s 长段）。 */
    public static final double SEG8_TO_CITY = 94.0;
    /** ⑨ 跨维度特写起点：切到幽黯维度迷宫混沌刷怪笼近景（真实跨维度传送）。 */
    public static final double SEG9_TO_LABYRINTH = 138.0;
    /** ⑩ 切回收尾起点：零覆盖瞬切回咒翼灵骸（执念散去 8s）。 */
    public static final double SEG10_TO_STORY = 146.0;

    // ---- 坚守者演示节点（⑧ 段内，服务端编排） ----
    /** 演示坚守者「入场」：瞬移到传送门前的演示位。 */
    public static final double WARDEN_ENTER = 108.0;
    /** 演示坚守者「击杀」：脚本击杀（正常掉落表 → deeperdarker 战利品修改器补深渊之心）。 */
    public static final double WARDEN_KILL = 120.0;
    /** 深渊之心「辉光特写」：追加一颗辉光演示掉落物（上升旋转），138s 段边界回收。 */
    public static final double HEART_GLOW = 126.0;

    // ---- BOSS 执念散去（⑩ 段） ----
    /** BOSS 开始上浮（配合幽匿魂火粒子）。 */
    public static final double OUTRO_START = 146.0;
    /** BOSS 渐隐（上浮末段）。 */
    public static final double OUTRO_INVISIBLE = 153.5;

    /** 主题曲（借用 deeperdarker 维度 BGM）起点。 */
    public static final double THEME = 0.0;

    /** 渐黑开始（运镜结束）。 */
    public static final double FADE_START = 154.0;
    /** 全黑。 */
    public static final double FULL_BLACK = 157.0;
    /** BOSS 真实击杀节点（黑屏窗口内，正常掉落与经验）。 */
    public static final double KILL_AT = 156.0;
    /** 操控恢复（黑屏内交还相机/UI；无渐亮揭幕，保持黑屏到结束）。 */
    public static final double RESTORE = 157.0;
    /** 演出彻底结束。 */
    public static final double TITLE_END = 160.0;
    public static final double TOTAL = 160.0;

    // ---- 跳过 ----
    /** 跳过落点（全黑窗口内，观感与自然播放一致）。 */
    public static final double SKIP_TARGET = 155.4;
    /** 渐黑后跳过失效。 */
    public static final double SKIP_LOCK = FADE_START;
    public static final double SKIP_HOLD_SECONDS = CgSharedParams.SKIP_HOLD_SECONDS; // 三秒制·全 CG 共用（单一真源见 CgSharedParams）
    public static final double HINT_VISIBLE_SECONDS = 5.0;

    // ---- 相机约束 ----
    /** 机位与玩家最大水平距离（格）——剧情段用；实景穿插段由服务端定位锚点旁路。 */
    public static final double CAMERA_MAX_DIST_PLAYER = 14.0;
    /** 机位不低于玩家脚底 + 该高度（格）：绝不往地下走。 */
    public static final double CAMERA_MIN_LIFT = 0.9;

    private Plot3Timeline() {
    }

    /** 秒 → tick（服务端调度用）。 */
    public static int ticks(double seconds) {
        return (int) Math.round(seconds * 20.0);
    }
}
