# Shadow Loom (etbw2) 更新日志

## v2.1.0 (2026-09-30)
### 合并 · 暗影凋灵剑 / 暗影凋零剑
- 将原「暗影凋灵剑」(`shadow_wither_sword`) 与「暗影凋零剑」(`shadow_witherite_sword`) 合并为**单一物品** `etbw2:shadow_witherite_sword`，命名统一为「暗影凋灵剑」。
- 保留两版剑的**全部能力**（无削弱、无遗漏）：
  - 渊影球拦截：唯一可摧毁 BOSS「渊影球」的武器（主手/副手生效，逻辑位于 `AbyssalOrbProjectile#hurt`）。
  - 暗影之日加成：暗影之日下攻击怪物额外附加魔法伤害（`sword_shadow_day_bonus`）。
  - 击杀回血：`sword_kill_heal`。
  - 击杀修复：击杀 `etbw2:shadow_mobs` 标签怪物修复耐久 `sword_kill_repair`（可叠加）。
  - 击杀反伤：概率反噬暗影伤害 `sword_reflect_damage`（穿着完整暗影甲壳套装免疫）。
  - 套装联动：穿全套暗影甲壳攻击时附加 10 秒暗影腐蚀 + 按伤害 1/2 回血。
- 合并后数值（用户指定）：基础攻击伤害 **12**，最大耐久 **3800**，攻击速度 -2.4、品质 EPIC、修复材料 暗影凋零晶。
- 移除原 `shadow_wither_sword` 物品注册、独立 Java 类、创造标签页条目、孤立模型文件；同步更新全部语言文件与配置注释。

## v1.6.1 (2026-08-02)
### 修复 · 启动崩溃
- 修复 `ShadowCorrosionEffect` 在 `addAttributeModifier` 中将字符串 `"shadow_corrosion_slow"` 当作 UUID 传入，导致 `UUID.fromString` 抛出 `IllegalArgumentException`、模组注册中断、游戏回滚至 VANILLA 并崩溃的问题。现改用已声明的 `SLOW_UUID`（`a1b2c3d4-0000-4000-8000-00000000000c`），匹配 Forge 47.x 的四参 `addAttributeModifier(Attribute, UUID, double, Operation)` 签名。

## v1.6.0 (2026-08-02)
### 最终 BOSS · 渊影·黯噬巨魔 V7 技能（已全部实现）
根据 `最终BOSS·渊影·黯噬巨魔_V7更新设定.md`，最终 BOSS 的全部 9 个技能已在 `AbyssalShadowTroll` 中实现并接入配置/音效/台词/动画/护甲联动：
1. **腐墟践踏 (ROTTEN_STOMP)** — 范围暗影污染区 + 减速，额外消耗护甲耐久。
2. **幽黯囚笼 (GLOOM_CAGE)** — 半径 20 暗影伤害圆形区，命中施加「暗影腐蚀」并扣除护甲耐久。
3. **殛蚀冲撞 (DOOM_SPRINT)** — 高速冲刺 + 沿途破坏方块，碰撞造成伤害。
4. **冥影召役 (SHADOW_SUMMON)** — 召唤暗影织咒者，二阶段攻击加成，存活时间到/掉落数上限后衰减消失。
5. **黯魂射线 (GLOOM_BEAM)** — 锁定/持续/扫射三模式激光，按阶级选箭矢数量与伤害。
6. **黯影挥爪 (ABYSSAL_CLAW)** — 击飞挥爪，一阶单爪 / 二阶双爪（伤害取自 `ABYSSAL_CLAW_DAMAGE_1/2`）。
7. **震地拍击 (GROUND_SMASH)** — 落地触发正前 ±20° 扇形物理伤害 + 客户端相机震动（振幅/时长取自 `GROUND_SMASH_SHAKE_*`），BOSS 短暂无敌。
8. **渊影牵引 (ABYSSAL_PULL)** — 拉拽最近仇恨玩家，高阶暗影护身符（≥`AMULET_EXEMPT_LEVEL`）或远距离可挣脱，衔接普攻（距离/速度/上限取自 `ABYSSAL_PULL_*`）。
9. **冲爪连偕 (skill_combo_smash)** — 蓄力冲撞 + 衔接双爪，蓄力时长/伤害取自 `COMBO_SMASH_*`。
- 二阶段（`PHASE_TWO_THRESHOLD` 以下）自动切换并播放 `TROLL_STAGE_TWO` 音效；技能伤害统一经 `ShadowArmorHelper.getSkillScale` 受暗影护身符/暗影甲壳等级缩放。
- 全部技能台词（message.etbw2.troll.*）与音效（`TROLL_GROUND_SMASH` / `TROLL_STAGE_TWO`）已就绪。

### 构建 / 依赖修复
- 三个外部编译依赖（Goety、FTB Quests、Curios API）由绝对路径改为项目内相对 `libs/` 路径，构建不再依赖 `D:/pcl/...` 外部目录，依赖全部位于工作区内。
- `ShadowCorrosionEffect` 适配 Forge 47.3.0 的四参 `addAttributeModifier(Attribute, String, double, Operation)` 签名。
- 版本号 1.6.0（沿用 1.5.5 的暗影凋零剑 + 全套暗影甲壳联动能力）。

## v1.5.5 (2026-08-02)
### 新增
- **渊影球渲染就绪**：新增 `AbyssalOrbRenderer`，渊影球投掷物实体（`abyssal_orb`）使用「暗影能量场」物品材质（`textures/item/shadow_energy_field.png`）渲染，并在 `ClientSetup` 注册实体渲染器。渊影球投掷物此前已注册（`MobCategory.MISC`，仅暗影凋灵剑可拦截），现在可在世界中正常显示。
- **暗影凋零剑 + 全套暗影甲壳 联动能力**：穿着全套暗影甲壳护甲时，使用暗影凋零剑攻击任意生物，会为被攻击者附加 10 秒「暗影腐蚀」效果（I 级），并同时按本次造成伤害量的 1/2 比例为玩家回复一次生命。该回血与吸血类附魔的回血机制相互独立、可叠加。
  - 实现：`ModEvents.onWitheriteSwordLinkage`（订阅 `LivingHurtEvent`）。

## v1.5.1 (2026-08-02)

### 修复
- **修复打开物品栏/创造模式界面崩溃**：`ShadowShellArmorItem.getDefaultAttributeModifiers` 直接对 `super.getDefaultAttributeModifiers(slot)` 返回的不可变 `Multimap`（`ImmutableMultimap`）调用 `.put(...)`，在 Forge + Sinytra Connector 环境下触发 `java.lang.UnsupportedOperationException`，导致打开背包即崩溃。
  - 修正为先用 `HashMultimap.create(super.getDefaultAttributeModifiers(slot))` 复制为可变多重映射，再 `put` 暗影壳护甲的「韧性（Armor Toughness）」与「击退抗性（Knockback Resistance）」属性修饰符，最后返回。

### 触发场景
崩溃报告 `crash-2026-08-01_11.50.15-client.txt`：游戏构建物品搜索树（createSearchTrees）时遍历到暗影甲壳护甲并调用 `getAttributeModifiers`，立即抛出 `UnsupportedOperationException`。

---

## v1.5.0
- 新增渊影祭坛 BOSS 召唤仪式、暗影精华、暗影凋灵剑、渊影球弹体及拦截机制。
- 新增暗影甲壳护甲 `ShadowShellArmorItem`（逐件叠加韧性与击退抗性）。
