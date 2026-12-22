package sfmod.etbw2.narrative.cutscene;

/**
 * plot1cg（蜂后过场）共享时间轴（服务端与客户端共用，单位：秒）。
 *
 * <p>v1.4.3：过场总时长改为 3:18（198 秒），蜂后对白按 3:10（190 秒）节奏匀速铺陈，
 * 单条对白按「。！？——…（……/...）」与换行拆分为多段字幕顺序播放，段间停顿随末尾标点
 * （情绪）变化（句号最短、感叹/疑问居中、破折号/省略号最长）。移除 v1.4.1 的死亡特写三机位与
 * 两句虚弱尾述——对白即剧情全文 10 页，播毕即蜂后陨落。</p>
 *
 * <p><b>v1.8.3</b>：简体中文主轨改为人工编排的 44 段静态时间码（见
 * {@link CutsceneLines#ZH_CN_TIMES}），按阅读用时与分镜需求定起止、<b>段间留白不连续衔接</b>，
 * 末条结束 188.730s；其余语言仍按 190s 匀速铺陈。两个分镜锚点
 * （{@link #VILLAGE_MUTATION_END} / {@link #AMETHYST_SENTENCE_END}）由对白表反查，
 * 换表后镜头窗漂移 &lt; 1 秒。</p>
 * <pre>
 *   0.0    21:9 黑边滑入 / HUD 隐藏 / 跳过提示出现 / 配乐《暗影启示录》起播（客户端）
 *   2.0    对白开始（蜂后全程存活，10 页剧情正文逐段字幕顺序播放，约 190 秒）
 *  70.56  「撕裂苍穹」句：切【正午 6000 刻】+ 紫日仰拍镜头起 + 玩家真实传送至村庄（三节点同步）
 *  74.0    服务端：附近地表临时生成平原村庄（暗影之日演出舞台）
 *  78.0    服务端：仅触发暗影之日状态（月亮变紫日 / 天色雾效），剧情配乐不受影响
 * 192.0   对白正文结束 / 蜂后真正死亡（服务端 kill）+ 渐黑开始
 * 193.2   全黑
 * 194.5   玩家视角亮起 / 黑边收起 / 恢复操作（服务端：还原 + 奖励 + 写标记）
 * 198.0   演出彻底结束
 * </pre>
 */
public final class CutsceneTimeline {

    // ---- 对白段（zh_cn 走静态时间码表；其余语言按 3:10 = 190s 匀速铺陈）----
    public static final double DIALOGUE_START = 2.0;

    // ---- 服务端演出节点 ----
    /**
     * 2.2.8 第九轮（用户定案）：开场「暗影森林前瞻」跨维度实景段窗口。
     * <p>11.060s 把玩家真实传送进 {@code shadowlands:shadow_forest} 维度
     * 红仙人掌林中的临时暗影竞技场，镜头用触发点相对坐标映射到森林地表、
     * 在约地表 +100 格高空呈现竞技场全貌（本段非玩家出境 → 玩家隐身）；
     * 20.160s 段末传回主世界触发点，继续后续分镜。</p>
     */
    public static final double FOREST_DIM_ENTER = 11.060;
    public static final double FOREST_DIM_LEAVE = 20.160;

    /**
     * v2.2.7：「这股力量会撕裂苍穹」句起点（70.560s）。按用户定案，<b>切正午与抬头镜头
     * 同一时刻</b>发生（旧版 60s 先切白天、66s 才抬头），且抬头段对齐本句台词。
     * 服务端与客户端均按墙钟调度（v1.8.7），同一时刻触发无需漂移容差。
     */
    public static final double SKY_REND_START = CutsceneLines.ripSkySentenceStartTime();
    public static final double NOON_PRESET = SKY_REND_START;  // 切【正午 6000 刻】与抬头镜头同步
    public static final double VILLAGE_PLACE = 74.0;   // 临时平原村庄生成（暗影之日舞台）
    public static final double SHADOW_SUN = 78.0;      // 「暗影之日」台词：仅激活暗影之日状态
    /**
     * 村庄实景段节点（= 紫日仰拍镜头起点 = 正午切换时刻，均对齐「撕裂苍穹」句）。
     * 此刻服务端把玩家真实传送到村庄地表，原版流送跟随玩家下发村庄区块；
     * 变异特写窗（~85.8s）前有 ~15s 下发提前量。
     */
    public static final double VILLAGE_STREAM_START = SKY_REND_START;

    // ---- 结尾框架（无标题卡：渐黑 → 全黑 → 玩家视角亮起）----
    public static final double DEATH = 192.0;           // 服务端 kill 时刻 / 对白正文结束 / 渐黑开始
    public static final double FADE_START = 192.0;      // 渐黑开始
    public static final double TITLE = 193.2;           // 全黑
    public static final double RESTORE = 194.5;         // 玩家视角亮起/黑边消失/恢复操作/给奖励
    public static final double TITLE_END = 198.0;       // 演出彻底结束
    public static final double TOTAL = 198.0;

    // ---- 村庄·暗影村民变异演出（v1.5.2 新增：寻找最近村庄 + 演示村民 + 变异特写）----
    // 变异句（「……化为了「暗影村民」。」）在 zh_cn 时间轴的结束秒数（由对白表同源计算）。
    public static final double VILLAGE_MUTATION_END = CutsceneLines.mutationSentenceEndTime();
    // 镜头切到演示村民、同时禁用其 AI 的时刻（变异句起点附近；句末 −2.1s 触发强制变异）。
    public static final double VILLAGE_MUTATION_SHOT_START = VILLAGE_MUTATION_END - 16.0;
    // 变异特写镜头窗结束（句末 + 余量，之后镜头仍是村民，但拉成中景）。
    public static final double VILLAGE_MUTATION_SHOT_END = VILLAGE_MUTATION_END + 1.5;
    /**
     * 2.2.7 第 26 轮（方案 B）：村庄台词段的<b>村民中景镜头窗终点</b>。
     * zh_cn 字幕「唯有在灾变结束后喂以蓝苹果，方能驱散诅咒」句末 121.106s + 0.5 余量。
     * 覆盖用户反馈的「这些可怜虫虽不会攻击同类」「若想拯救他们」「蓝苹果」等段——
     * 旧版这些句子走 shot 6~11，注视的是蜂后 / 玩家（都不在村庄），表现为「村庄渲染了
     * 但画面里没有村民」。窗内机位与注视点全部改用服务端下发的村民绝对坐标。
     * 窗后恢复静态分镜（蜂后 / 玩家），仍由 villageShotOffset 平移到村庄锚点保证有地形。
     */
    public static final double VILLAGE_VILLAGER_SHOT_END = 121.6;
    // 强制变异时刻：变异句最后 2.1 秒（demo 村民 → 暗影村民）。
    public static final double VILLAGE_FORCE_MUTATE = Math.max(VILLAGE_MUTATION_END - 2.1, SHADOW_SUN + 1.0);

    // ---- 2.2.7 第 27 轮：回归蜂后对话特写段（字幕 #30~#36，「切记——」~「开启维度之门」）----
    /**
     * 玩家与相机从村庄实景段<b>真实传回触发点</b>的时刻 = 村民镜头窗终点 121.6s。
     *
     * <p>用户定案：字幕 00:02:03,380~00:02:24,704 这几句要「回到触发点与蜂后的多机位
     * 玩家和蜂后之间的对话特写」。第 25/26 轮为修纯紫取消了中途回传，玩家从 70.56s 起
     * 一直留在村庄，静态分镜由 {@code villageShotOffset} 平移到村庄锚点——而蜂后与玩家
     * 本体都在触发点，等于对着村庄一片空地取景。本节点让镜头与玩家重新同处触发点：
     * 服务端发 LEAVE 包（客户端清 {@code villageShotOffset}）+ 真实传送 + 补发触发点周边
     * 地形；保活区块按用户定案<b>不在中途释放</b>，仍由 finishCutscene / restoreSession 统一清理。</p>
     */
    public static final double QUEEN_DIALOGUE_RETURN = VILLAGE_VILLAGER_SHOT_END;
    /** 对话特写多机位窗起点 = 字幕「切记——」起点 00:02:03,380。 */
    public static final double QUEEN_DIALOGUE_SHOT_START = 123.380;
    /**
     * 对话特写多机位窗终点 = 字幕「须先寻得暗影石以开启维度之门」句末 00:02:24,704
     * （+0.436 余量，衔接下一段台词起点 145.140）。
     *
     * <p>145.140~155.610 的凋零骷髅司令官引导段（WITHER_COMMANDER_*）与
     * 157.380~164.073 的渊影巨魔跨维度召唤实景段（TROLL_BOSS_*，含
     * {@code shadowlands:shadow_forest} 跨维度与加载界面剧情接管）均已于 2.2.8 实现。</p>
     */
    public static final double QUEEN_DIALOGUE_SHOT_END = 145.140;

    // ---- 2.2.8：凋零骷髅司令官引导段（shadowlands:wither_skeleton_commander）----
    /** 引导段起点 = 字幕 #37「击败镇守关隘的凋零骷髅司令官，然后踏入暗影森林——」起点 00:02:25,140。 */
    public static final double WITHER_COMMANDER_SHOT_START = 145.140;
    /** 引导段终点 = 字幕 #38「深入林地，合成暗影之星」句末 00:02:35,610（+0.39 余量至 155.610）。 */
    public static final double WITHER_COMMANDER_SHOT_END = 155.610;
    /** 司令官实体布置节点（镜头窗前 3s）：召唤 + 下发实体包，给客户端跟踪/渲染留余量。 */
    public static final double WITHER_COMMANDER_STAGE = WITHER_COMMANDER_SHOT_START - 3.0;
    /** 司令官回收节点（窗口终点后 1s）：discard 演示实体、清客户端跟踪。 */
    public static final double WITHER_COMMANDER_CLEAR = WITHER_COMMANDER_SHOT_END + 1.0;

    // ---- 2.2.8 第 2 轮：渊影巨魔 BOSS 跨维度召唤实景段（阴影竞技场 · 渊影祭坛）----
    /**
     * 巨魔段镜头窗起点 = 字幕 #39 起点 00:02:37,380「召唤并讨伐渊影巨魔」。
     * 此刻玩家已被真实跨维度传送到 {@code shadowlands:shadow_forest} 的
     * {@code etbw2:shadow_arena} 竞技场，站在中心 {@code etbw2:shadow_altar}（渊影祭坛）旁，
     * 镜头以低角度仰拍环绕正在被仪式唤醒的 BOSS（{@code etbw2:abyssal_shadow_troll}）。
     */
    public static final double TROLL_BOSS_SHOT_START = 157.380;
    /** 巨魔段台词句末 = 字幕 #40 句末 00:02:44,073「方能拯救这危在旦夕的世界………」。 */
    public static final double TROLL_BOSS_SHOT_END = 164.073;
    /**
     * BOSS 压迫感保持终点（2.2.8 定案）：台词结束后额外留 5s 完整保留最终 BOSS 的出场压迫感，
     * 镜头继续低角度仰拍 BOSS（此时核心模组 4s spawn 入场动画 + 仪式余韵正在收束）。
     * 回程即在此刻执行——台词后 164.073 → 169.073，共 5s hold。
     */
    public static final double TROLL_BOSS_HOLD_END = TROLL_BOSS_SHOT_END + 5.0; // 169.073
    /**
     * 跨维度布置节点（镜头窗前 1.5s）：把玩家/相机锚点真实传送进 shadow_forest 竞技场、
     * 在渊影祭坛上临时启动仪式效果并召唤演示 BOSS。略晚于司令官回收（156.610s）。
     *
     * @deprecated 2.6.4 跨维度真实传送已删除（用户定案改「竞技场远程实拍」）。
     *             本常量仅保留语义占位；实际节点见 {@link #TROLL_SESSION_PREP}。
     */
    @Deprecated
    public static final double TROLL_DIM_ENTER = TROLL_BOSS_SHOT_START - 1.5; // 155.880
    /**
     * 2.6.4：巨魔远程段影子会话预布置节点（蜂后对话特写中）——落地竞技场 +
     * 影子会话 Begin 预注入，区块在对白期间静默流送；揭幕/召唤在 157.380s。
     */
    public static final double TROLL_SESSION_PREP = 123.0;
    /** 回程节点（= 压迫感保持终点 169.073s）：discard 演示 BOSS、影子会话 End。 */
    public static final double TROLL_DIM_LEAVE = TROLL_BOSS_HOLD_END;         // 169.073

    // ---- 紫水晶巨蟹彩蛋段（v1.6.0 新增；v2.2.7 改实景：真实传送进 cataclysm amethyst_nest 巢穴，
    //      从场景内对真实巨蟹实体拍摄，不用演示实体——用户定案）----
    // 巨蟹句（「……潜伏着身披紫甲的变异巨蟹！」）在 zh_cn 时间轴的结束秒数（与对白表同源计算）。
    public static final double AMETHYST_SENTENCE_END = CutsceneLines.amethystSentenceEndTime();
    // 巨蟹句起点（2.2.8 定案）：巨蟹特写窗从「变异巨蟹」句起点切入，前一句「灾变裂隙勾结」
    // 保持蜂后特写，不再提前到句末 −6s（那会把「灾变裂隙勾结」句误切成地下巢穴镜头）。
    public static final double AMETHYST_SENTENCE_START = CutsceneLines.amethystSentenceStartTime();
    /** 「灾变裂隙勾结」句末：巨蟹实景传送不得早于此刻，保证该句全程蜂后特写。 */
    public static final double CALAMITY_RIFT_SENTENCE_END = CutsceneLines.calamityRiftSentenceEndTime();
    // 巨蟹实景镜头窗起点 = 巨蟹句起点 179.014s（但该句起点已远晚于村庄变异段，无需 max 兜底）。
    public static final double AMETHYST_SHOT_START = Math.max(VILLAGE_MUTATION_SHOT_END, AMETHYST_SENTENCE_START);
    /**
     * 巨蟹实景镜头窗终点 = 结尾祝福语（「愿你此行顺遂，寻光勇士………」）句起点 187.030s。
     * v2.2.7 用户定案：巨蟹实景拍到祝福语响起才切回蜂后特写（覆盖「请务必小心！」句），
     * 不再是句末 +1.5s（184.68s）。
     */
    public static final double AMETHYST_SHOT_END = CutsceneLines.blessingSentenceStartTime();
    /** 巨蟹实景段：开始布置巢穴（强制加载区块 + 确保巨蟹在场）的节点（镜头窗前 6s）。 */
    public static final double AMETHYST_STAGE_START = AMETHYST_SHOT_START - 6.0;
    /**
     * 巨蟹实景段：把玩家真实传送进巢穴的节点（镜头窗起点前 2s，给客户端重建窗口留余量）。
     * 2.2.8 定案：不得早于「灾变裂隙勾结」句末（177.278s）——否则该句会被地下镜头打断；
     * 巨蟹句起点 179.014 − 2s = 177.014 < 177.278，故 clamp 到句末，留约 1.7s 过渡窗。
     */
    public static final double AMETHYST_SCENE_TELEPORT = Math.max(
            AMETHYST_SHOT_START - 2.0, CALAMITY_RIFT_SENTENCE_END);

    // ---- 跳过 ----
    public static final double SKIP_TARGET = RESTORE;  // 2.2.7：跳过落到渐亮起点（瞬切黑屏→渐亮→收黑边）
    public static final double SKIP_LOCK = DEATH;       // 死亡/渐黑后跳过失效起点
    public static final double SKIP_HOLD_SECONDS = CgSharedParams.SKIP_HOLD_SECONDS; // 三秒制·全 CG 共用（单一真源见 CgSharedParams）
    public static final double HINT_VISIBLE_SECONDS = 5.0; // 提示显示 5 秒后渐隐

    // ---- 客户端相机 ----
    public static final double CAMERA_MAX_DIST_BOSS = 30.0; // 蜂后特写机位不脱离 BOSS 中心 30 格

    private CutsceneTimeline() {
    }

    /** 秒 → tick（服务端调度用）。 */
    public static int ticks(double seconds) {
        return (int) Math.round(seconds * 20.0);
    }

    /** 对白铺陈总时长（秒）= 死亡时刻 − 对白起点 = 190。 */
    public static double dialogueSpan() {
        return DEATH - DIALOGUE_START;
    }
}
