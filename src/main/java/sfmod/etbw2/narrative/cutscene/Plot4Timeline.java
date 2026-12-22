package sfmod.etbw2.narrative.cutscene;

/**
 * plot4cg（《污秽之源》· 先驱者濒死过场）共享时间轴（服务端与客户端共用，单位：秒）。
 *
 * <p><b>2.3.4 分镜重构</b>：三类画面轮替——先驱者第一人称（FP 幕布：系统边框 + GL 故障 +
 * 上部系统弹窗）→ 污秽之地实时机位（SCENE 幕布，不传送玩家）→ 切回 FP 收束。</p>
 *
 * <ul>
 *   <li>0.0s 击杀瞬间<b>直切</b>先驱者第一人称（无开场渐黑），红字 FATAL 致命信号；</li>
 *   <li>口述台词 5s/句、系统行 2~2.5s/句（双轨并行，见 {@code Plot4Lines} 排期）；</li>
 *   <li>系统行只绑定 FP 幕布（{@code SubtitleAPI.bindTypeToScreen}），SCENE 段不渲染；</li>
 *   <li>SCENE 段由服务端后台线程搜索污秽群系 + 分帧预生成 + CinematicRelay 强推地形，
 *       到点<b>硬切</b>远程机位，绝不等渲染、绝不传送玩家（2.3.2 硬切口径延续）；</li>
 *   <li><b>2.3.7 结尾·死亡演出（与跳过分离）</b>：64.0s 最后一句口述起 FP 画面最大信号丢失
 *       模糊 → 64.0~65.5s 缓缓抬头（64.6s 击杀瞬间仍在第一人称内）→ 65.6s 硬切
 *       <b>死亡运镜</b>（固定机位中景，朝向跟踪先驱者）→ 复用灾变模组先驱者<b>原生死亡动画</b>
 *       → 死亡动画结束、BOSS 实体清除瞬间（客户端实测判定，非硬编码时长）→ 爆炸瞬间
 *       0.5s 全屏闪白 → 1.0s 渐黑 → 恢复操作 → CG 结束。</li>
 * </ul>
 *
 * <p>跳过（{@code <= SKIP_LOCK} 可跳）：过渡动画切回游戏 + 服务端立即补杀（真实击杀）；
 * 死亡节点之后跳过锁定——已补杀则不再重复补杀，死亡动画全程不可跳。</p>
 *
 * <p>plot4 由 cataclysm 先驱者（{@code cataclysm:the_harbinger}）被玩家造成致死伤时触发：
 * 服务端拦截伤害、冻结 BOSS，播放本段演出；每存档只播一次。</p>
 */
public final class Plot4Timeline {

    // ---- 2.3.8 三态视角分镜窗口 ----
    // FP 真第一人称（先驱者屏幕内视角：隐藏实体 + 边框 + 日志 + 偶发故障，机位=先驱者眼位）
    // ↔ 对话特写（纯相机固定机位拍先驱者本体，实体可见，无系统元素）
    // ↔ 环境回放（复用 SCENE 运镜机位拍污秽之地，叠加先驱者视角图层）。
    // 全程纯相机运镜：不依赖先驱者动画骨骼（其仰首只是死亡动画动作，旁观视角绑不上）。
    /** 环境回放（污秽之地，复用 SCENE 机位）开始 / FP1 结束：硬切时刻。 */
    public static final double SCENE_OUT_AT = 24.5;
    /** 环境回放结束 / 回到先驱者视角：硬切时刻。 */
    public static final double SCENE_BACK_AT = 40.5;

    /**
     * 2.3.8 对话特写窗口（纯相机固定机位拍先驱者，先驱者实体可见；4 个关键节点）：
     * 各窗口外均为先驱者屏幕内视角（FP）或环境回放（SCENE）。对话特写段不叠加系统元素。
     */
    public static final double[][] TALK_WINDOWS = {
            {11.0, 17.0},   // 对话特写①：半清醒自白（「我还……没……结束」「我记得主人」）
            {44.0, 50.0},   // 对话特写②：「他已经不是主人了」「悼亡者力量深不可测」
            {53.5, 59.5},   // 对话特写③：暗影能量溢出 / 时间扭曲、击败他得新线索
    };
    // 注：对话特写只落在 FP 段内（0~24.5 / 40.5~65.6），环境回放段（24.5~40.5）保持
    // 完整环境展示；结尾 62s 起故障段与 64~65.5s 抬头段不插特写，确保先驱者视角收尾完整。
    /**
     * 系统崩坏收尾段起点：62.0~65.6s 全屏高频高幅度故障（马赛克 + 扭曲波），
     * 叠加在最后一句口述与 64~65.5s 缓缓抬头特写上，直到 65.6s 硬切死亡运镜。
     */
    public static final double BLUR_START = 62.0;
    /** 快速抬头起点：63.6s 第一人称缓缓仰首（2.3.9 起提前 0.4s 起抬给 2s 时长让位）。 */
    public static final double HEAD_TILT_AT = 63.6;
    /** 抬头动作时长（2.3.9：1.5s → 2.0s，到 65.6s 到位即硬切）。 */
    public static final double HEAD_TILT_DUR = 2.0;
    /** FP 段结束 = 死亡运镜切入：硬切出第一人称（65.6s，抬头刚到位即切）。 */
    public static final double FP_END = 65.6;
    /**
     * 2.4.3 崩坏最终阶段起点（FP 段最后 5 秒 = 60.6s）：BOSS 濒死前系统崩坏到最终阶段。
     * 故障阵密度极高（0.25~0.5s 短脉冲串）；60.6~62.0s 为过渡档（底噪 0.55 + 密集脉冲），
     * 62.0s（{@link #BLUR_START}）起进入最高档持续底噪 0.9F，直到 65.6s 硬切死亡运镜。
     */
    public static final double FINAL_FIVE_AT = FP_END - 5.0;
    public static final double DEATH_CUT_AT = FP_END;

    /**
     * 2.8.6 结尾崩坏包络锚点（逐帧连续，取代旧的"阵发性模糊"）：
     * 最后一句口述台词起点 59.0s 起画面<b>连续渐模糊</b>；抬头口述句起点 62.6s 起
     * 叠加<b>老电视信号中断式收缩折叠</b>（画面压成中间横带 + 边缘信号波），
     * 到 {@link #FP_END} 65.6s 折叠到最大即硬切死亡运镜。
     */
    /** 渐模糊起点（最后一句台词 59.0s）。 */
    public static final double ENDING_BLUR_START = 59.0;
    /** 收缩折叠起点（抬头口述句 62.6s）。 */
    public static final double ENDING_FOLD_START = 62.6;

    // ---- 收尾·死亡演出（2.3.6：以「死亡动画结束、BOSS 实体清除」实测瞬间为基准） ----
    /**
     * 服务端真正击杀先驱者（64.6s，仍在第一人称视角内）：原生死亡动画由此开始。
     * 实测确认灾变实体死亡期间不脱绑摄像机（Minecraft.cameraEntity 只在断线置 null），
     * 且 FP 机位取实体对象而非 isAlive——击杀瞬间视角内留 1s 仰首特写是安全的。
     * 复用灾变模组原生死亡动画（144 tick≈7.2s）。
     */
    public static final double KILL_AT = 64.6;
    /** 实体清除兜底时刻（死亡动画时长 + 余量；客户端优先实测判定，仅兜底用）。 */
    public static final double EXPLOSION_FALLBACK = KILL_AT + 7.7;
    /** 爆炸瞬间 → 白屏淡入时长（0.5s 全屏闪白）。 */
    public static final double WHITE_IN = 0.5;
    /** 2.3.9：白屏满后渐隐时长（与渐黑交叉过渡；跳过路径白屏由此自动归零）。 */
    public static final double WHITE_OUT = 1.0;
    /** 白屏完成 → 黑屏渐入起点（相对爆炸节点的偏移；白屏 0.5s 满后保持 0.05s 再压黑）。 */
    public static final double BLACK_AT_OFFSET = 0.55;
    /** 全黑（1.0s 渐黑完成）偏移。 */
    public static final double FULL_BLACK_OFFSET = 1.55;
    /** 恢复操作 / 黑边收起 / 渐亮回游戏偏移。 */
    public static final double RESTORE_OFFSET = 5.0;
    /** 演出彻底结束偏移。 */
    public static final double END_OFFSET = 6.5;
    /** 服务端安全超时基准（兜底爆炸 + 结束 + 余量）。 */
    public static final double TOTAL = EXPLOSION_FALLBACK + END_OFFSET;

    // ---- 跳过 ----
    /** 跳过落到渐亮起点（= 兜底爆炸节点 + RESTORE_OFFSET）。 */
    public static final double SKIP_TARGET = EXPLOSION_FALLBACK + RESTORE_OFFSET;
    /** 死亡节点后跳过锁定（死亡运镜切入即不可跳；已补杀不再重复补杀）。 */
    public static final double SKIP_LOCK = DEATH_CUT_AT;
    public static final double SKIP_HOLD_SECONDS = CgSharedParams.SKIP_HOLD_SECONDS; // 三秒制·全 CG 共用（单一真源见 CgSharedParams）
    public static final double HINT_VISIBLE_SECONDS = 5.0;

    // ---- 相机约束（SCENE 远程机位不受此限；FP 机位随 BOSS 实体） ----
    /** 第三人称机位与玩家最大水平距离（格）（FP/SCENE 以外的兜底分镜仍适用）。 */
    public static final double CAMERA_MAX_DIST_PLAYER = 14.0;
    /** 机位不低于玩家脚底 + 该高度（格）：绝不往地下走。 */
    public static final double CAMERA_MIN_LIFT = 0.9;

    private Plot4Timeline() {
    }

    /** 秒 → tick（服务端调度用）。 */
    public static int ticks(double seconds) {
        return (int) Math.round(seconds * 20.0);
    }
}
