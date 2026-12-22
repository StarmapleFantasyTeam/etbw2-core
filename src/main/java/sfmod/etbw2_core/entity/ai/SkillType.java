package sfmod.etbw2_core.entity.ai;

/**
 * BOSS技能类型枚举（对齐 bossmod 最新大招池：一阶 8 技 / 二阶 10 技）。
 * <p>
 * 枚举名即「台词模组」的技能键：{@code etbw2-boss-dialogs} 通过反射
 * {@code sfmod.etbw2_core.entity.AbyssalShadowTroll#getCurrentSkill()} 取得本枚举后调用
 * {@code toString()}，因此枚举常量名必须与台词表中的 key 完全一致，不可随意改名。
 * <p>
 * 近战双轨（普通攻击 4/6、黯影挥爪 6/10）不属于大招池，由 BOSS 距离判定直接触发，
 * 二者共用 {@code attack} 动画与 3 秒共享冷却。
 */
public enum SkillType {
    /** 腐墟践踏 — 移动路径残留暗影污染区 */
    ROTTEN_STOMP,
    /** 幽黯囚笼 — 大范围囚禁场 + 周期伤害 */
    GLOOM_CAGE,
    /** 殛蚀冲撞 — 蓄力后高速直线冲撞，撞碎方块 */
    DOOM_SPRINT,
    /** 冥影召役 — 召唤暗影仆从（每阶段仅一次） */
    SHADOW_SUMMON,
    /** 黯魂射线 — 前摇后按固定朝向扫射（二阶三束 ±20°） */
    GLOOM_BEAM,
    /** 黯影挥爪 — 近战轨衔接挥爪（击飞 + 二阶腐蚀） */
    ABYSSAL_CLAW,
    /** 震地拍击 — 正前 ±20° 扇形物理伤害 + 相机震动 */
    GROUND_SMASH,
    /** 渊影牵引 — 锁足拖拽目标 */
    ABYSSAL_PULL,
    /** 冲爪连偕 — 增强冲撞 + 概率衔接挥爪（仅二阶） */
    skill_combo_smash,
    /** 渊影球追击 — 发射追踪弹（不占用大招轮） */
    ABYSSAL_ORB,
    /** 黯影旋爪 — 原地旋转能量场，吸收 4 点伤害（仅二阶） */
    WHIRLWIND_CLAW
}
