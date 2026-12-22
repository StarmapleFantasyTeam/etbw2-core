# Task Plan — Shadow Loom / 暗影灾变（生态本体 mod，Forge 1.20.1）

> 规划文件（磁盘工作记忆）。配套：`findings.md`（技术口径 / bossmod 对齐映射）、`progress.md`（会话日志）。
> 工程：`d:/tanguang/boss01/shadow-loom`（mod_id `etbw2`，mod_name `Shadow Cataclysm Core Mod`，forge 47.3.0，parchment 2023.09.03-1.20.1 映射，Java 17，gradle wrapper 8.6）
> 参考实现（唯一 AI / 技能行为基准）：`d:/tanguang/bossmod`（独立 MDK 工程，同源 BOSS，包名同为 `sfmod.etbw2_core`）
> 需求文档：`../暗影笼罩模组诡厄巫法扩展需求V3.md`、`../渊影黯噬巨魔与诡厄巫法扩展_五步渐进式开发文档.md`、`../最终BOSS·渊影·黯噬巨魔_V7更新设定.md`
> 台词模组：`../etbw2-boss-dialogs`（mod_id `etbw2_boss_dialogs`，反射读取 BOSS 当前技能键）

## 目标声明

**boss01 与 bossmod 是同一 BOSS（渊影·黯噬巨魔）的两条实现分支**：

| 分支 | 定位 | 取舍 |
|------|------|------|
| **boss01（本工程）** | 整合包已上线的生态本体 mod。自带暗影甲壳套装 / 暗影护身符（Curios）/ 渊影祭坛 / 99×99 竞技场 / 参战脱战与被动待战 / BGM / 台词模组联动 / 相机震动 | 玩法生态完整，但 BOSS AI 与技能动画老旧（内联帧驱动、动画不重播、BOSS 易站桩） |
| **bossmod** | 独立 MDK 参考实现，AI / 技能 / 动画为最新（会话 1~15 持续迭代） | 无 boss01 的物品/祭坛/竞技场生态，不可直接替换 |

**当前目标（2026-09-09 已完成代码 + build）**：以 bossmod 最新代码为基准**重做 boss01 的 BOSS 实体 AI 与全部技能动画**；
**唯一例外**：召唤仪式保留 boss01 自有特效（5 秒紫涡蓄能 → 假爆炸 + 60 爆炸粒子 + 10 格击退），并**叠加**本模组现有的相机震动机制。
其余 boss01 自有体系（竞技场参战/脱战/被动回血、祭坛复原、渊影之星返还、暗影甲壳伤害缩放、暗影腐蚀、BGM、台词）全部保留。

产物：`build/libs/etbw2-1.8.5.jar`（2026-09-10 13:14，8353362B，含决策 20 死亡动画修复 + 决策 21 净化器透明），`gradle.properties` 的 `mod_version=1.8.5`（整合包版本线，内容即 v2.2.0）。**实机冒烟未做**。
> ⚠️ `build/libs/` 下仍留有历史产物 `etbw2-2.0.0/2.1.0/2.2.0.jar`，勿误取。

## 阶段总表

| 阶段 | 内容 | 状态 | 产物要点 |
|------|------|------|---------|
| A 召唤与场地 | 渊影祭坛两步召唤（能量场激活 → 暗影之星）、99×99 竞技场、参战/脱战/被动待战 | ✅ 保留不动 | `ShadowAltarBlockEntity` / `SummonRitualHandler` |
| B BOSS AI 重做 | 幻翼式低空追击、全程追压、大招轮洗牌袋、近战双轨、仇恨过期 | ✅ complete | `AbyssalShadowTroll`（幻翼 MoveControl + serverAiTick） |
| C 技能施放器 | 10 技能独立状态机（对齐 bossmod `SkillCaster`） | ✅ complete | `entity/ai/SkillCaster`（新增） |
| D 技能动画 | 13 段动画序号驱动 + 窗口表 + MOVING/IDLE 旗标 | ✅ complete | `DATA_ANIM_SERIAL` / `geoWindowTicks` |
| E 召唤仪式特效 | 保留本模组爆炸粒子 + 击退，叠加相机震动（蓄能递增 + 爆发） | ✅ complete | `SummonRitualHandler` |
| F 兼容与回归 | 台词模组反射契约、瞬移道具联动、护身符挣脱牵引、五语词条 | ✅ complete | `SkillType` / `ModEvents` / lang×5 |
| G 依赖与仪式重构 | `death` 保持播放、AttributeFix + Born in Chaos 依赖、能量 NBT 迁移至魔能核心、祭坛仪式震动 | ✅ complete | `ShadowMagicCoreItem` / `mods.toml` / `ShadowAltarBlockEntity` |
| I 构建与资源修正 | 1.8.0 版本线、`processResources` 输入声明、净化器 cutout 透明、精华贴图核对 | ✅ complete | `gradle.properties` / `build.gradle` / `ShadowPurifierBlock` / `ClientSetup` |
| H 实机冒烟 | 追击/自动跳跃/十技能动画/牵引手感/死亡演出/道具链路/依赖表现 | ⏳ 待做 | 见下方待办 |

## 决策记录（改前必读）

1. **召唤仪式不动 + 叠加震动**：保留 boss01 原有 5 秒紫涡蓄能、假爆炸（无破坏无伤害）、60 爆炸粒子、10 格击退；相机震动为**两段叠加**——蓄能最后 2 秒（tick>60，每 20 刻一次，1°→4°/0.4s）营造蓄压感，爆发瞬间 `RITUAL_SHAKE_AMPLITUDE=14.0 / DURATION=3.5 / RADIUS=64`。入口：`ModNetwork.sendShakeToNear` → `RitualShakePacket` → `CameraShakeManager`（Cataclysm 式：峰值起振、时长内线性归零、按距离平方衰减）。
2. **技能枚举以「台词键」为准**：`SkillType` 常量名 == `etbw2-boss-dialogs` 台词表 `bossdialog.boss.etbw2_abyssal_shadow_troll.skill.<KEY>`，不可随意改名。本次补齐 `ABYSSAL_ORB`、`WHIRLWIND_CLAW`（台词表无对应键：ORB 返回 `null` 不播报；WHIRL 复用 `ABYSSAL_CLAW`）。
3. **`getCurrentSkill()` 返回类型改为 `String`**（返回台词键），新增 `getCurrentSkillType()` 供 `ModEvents` 使用。原因：台词模组反射 `getCurrentSkill()` 后 `toString()`；而枚举 `SkillType.WHIRLWIND_CLAW` 等新键无台词，需映射。
4. **黯影挥爪（ABYSSAL_CLAW）退出大招池**，归入近战双轨（与 bossmod 一致）；大招池补 `ABYSSAL_ORB`（渊影球）+ `WHIRLWIND_CLAW`（黯影旋爪）→ 一阶 8 技 / 二阶 10 技。
5. **近战判定 = 半宽 + 3 格余量**（本工程 6 宽体 → 6.0 格，与旧 `dist<=6` 手感一致）。bossmod 的 `MELEE_RANGE=3.0` 是为其 11.7 宽碰撞箱写的硬编码，直接照搬会让宽体 BOSS 永远打不到人；同理冲撞命中 / 旋爪 / 践踏半径均改为「半宽 + 常量」。
6. **冲撞期间一律 `stopChase()`**（bossmod 只在蓄力段停，dash 段幻翼追击仍在跑 → 与 dash 位移叠加成双倍）。蓄力段 IDLE 姿态、冲刺段 MOVING 姿态。
7. **技能结束清空当前技能**：bossmod 的 `currentSkill` 不复位 → 一旦放过 DOOM_SPRINT，后续所有攻击都会命中 `ModEvents` 里「冲撞不减半」分支。修复：busy 归零时 `caster.clearCurrentSkill()` + `setCurrentSkillData(null)`。
8. **死亡演出不设 `setNoAi(true)`**（bossmod 用了，存在 `aiStep()` 被跳过导致演出卡死的风险）：改用 `deathFinal` 标志 + 每刻 `stopChase()` / `setDeltaMovement(ZERO)` / `setNoGravity(true)` 锁死位移；`die()` 首次调用转入演出（不调 super），演出收尾 `finishDeathRitual()` 调 `super.die()` 交还原版流程（战利品表 + 600 经验 + `LivingDeathEvent`）。
9. **场域（践踏污染区 / 囚笼场）用本工程自持的 `FieldZone`**：bossmod 依赖 `PollutionZone` / `CageField`（本工程无此资产），改为 SkillCaster 内维护的轻量场域列表（半径 / 寿命 / 伤害间隔 / 腐蚀等级 / 是否可被套装完全免疫）。
10. **数值对齐 bossmod**：`maxHealth 3600→2600`、`phaseTwoThreshold 1800→1300`、`skillCooldownSeconds 20→15`（大招轮）、`abyssalPullSpeed 8.3→0.6` 格/秒（BOSS 全程追击补足接近距离）、额外固定减伤由「仅二阶段」改为**全阶段**生效（默认 1/3.5 ≈ 28.57%，先乘后走原版护甲结算）。
11. **技能动画复用方案**（覆盖 bossmod 当前的「践踏/囚笼无动画」回退，采用其会话 10 的复用方案）：践踏 → `skill_slam`（跺地）、囚笼 → `skill_summon`（抬手）、渊影球 → `skill_beam`（前推）；其余 7 技各自独立动画。用户明确要求「各技能动画可见」。
12. **召唤入口统一**：`SummonRitualHandler` 与 `ShadowAltarBlockEntity` 均改为「先 `registerActive()` + `addFreshEntity()`，后 `setSpawning(true)`」，由 `setSpawning(true)` 触发 `beginSpawnEntrance()`（降临动画 80 刻 + 无敌 + 出场台词），确保同步数据能广播到客户端。
13. **保留 boss01 独有的护身符挣脱牵引**：bossmod 无此机制；本工程在 `startPull` 起手判定「距离 > `ABYSSAL_PULL_EXEMPT_DISTANCE` 且护身符等级 ≥ `AMULET_EXEMPT_LEVEL`」→ 直接挣脱并提示 `message.etbw2.troll.pull_escaped`。
14. **瞬移道具联动改写**：`AbyssalShadowTroll.isTeleportBlocked(UUID)` → `onTeleportItemUsed(ServerPlayer)`；二阶封锁（`SkillCaster.onPlayerTeleportAttempt` 返回 true 取消使用），一阶放行并中断牵引（`breakActivePull()`）。牵引拖拽速度比 bossmod 慢，但 BOSS 全程追击，实际接近速度远高于 0.6 格/秒。
15. **死亡动画直达 GeckoLib `death`**（2026-09-10）：`DEATH` 在动画控制器中改为**保持型**——不做窗口回落、恒定 `setAndContinue(GEO_DEATH)`；控制器首行加 `isDeadOrDying()` 优先判定，保证收尾 `super.die()` 后尸体阶段仍播 `death` 而非回 `idle`。演出时序不变（61 刻 + 下沉 + 战利品表 + 600 经验）。
16. **前置依赖新增**（2026-09-10）：`attributefix`（≥21，`mandatory=false`）与 `born_in_chaos_v1`（≥1.5，`mandatory=false`）。AttributeFix 解除原版属性上限（MAX_HEALTH 被钳制在 1024，BOSS 2600 血必须依赖它）；Born in Chaos 提供二阶段暗影漩涡 `born_in_chaos_v1:dark_vortex`。两者缺失均可在日志中明确看到（WARN / INFO），功能安全降级。
17. **仪式关键道具职责重划**（2026-09-10，用户要求）：暗影能量场的**全部 NBT 属性（能量上限/仪式消耗/击杀恢复/能量条）迁移至「渊影魔能核心」**（新类 `ShadowMagicCoreItem`，NBT 键沿用 `ShadowEnergy` 以兼容旧档）；暗影能量场（`ShadowEnergyFieldItem`）降级为**一次性祭坛激活道具**（无 NBT、堆叠 1→16）。暗影储存器槽位与诡厄巫法仪式供能全部改由核心承担。
18. **召唤震动补做到真正的祭坛链路**（2026-09-10）：排查发现 `SummonRitualHandler`（丢弃暗影之星 + 投掷能量场引燃）实际不可达——`ThrownShadowEnergyField` 全工程从未实例化（能量场无投掷逻辑），玩家真正走的是 `ShadowAltarBlock` → `ShadowAltarBlockEntity` 5 秒仪式。故在祭坛仪式上补做两段震动：蓄能后 2 秒递增 1°→4°/0.4s；爆发 11.2°/3.0s/半径 64。粒子与音效保持原样。
19. **构建字符集加固**：`processResources.filteringCharset = 'UTF-8'`（防平台默认 GBK 破坏 `mods.toml` 中文）；新增注释一律 ASCII，双保险。
20. **死亡演出优先于二阶段变身**（2026-09-10 复核修复）：致命一击时 `super.hurt()` **内部**已调用 `die()` → `startDeathRitual()`（血量被设为 1），随后 `hurt()` 继续执行的 `maybeEnterStageTwo()` 会误判「血量 ≤ 1300」而触发二阶段变身，`playTrollAnim(STAGE_TWO)` 覆盖 death 动画 → **一阶段被击杀时看不到死亡动画**（二阶段击杀因为 `stage != 1` 提前返回反而正常）。修复：`maybeEnterStageTwo()` 首行加 `deathStarted || deathRitualTicks >= 0 || deathFinal || isDeadOrDying()` 守卫。**通用教训：任何「按当前血量判断状态推进」的逻辑，都必须先把「本 tick 刚死亡」排除掉。**
21. **暗影净化器透明（2026-09-10）**：模型中段用 `etbw2:block/shadow_glass`（实测 alpha 仅 0/255 的二值贴图）→ 必须两处同时改：`ShadowPurifierBlock` 加 `.noOcclusion()` + `.isViewBlocking(→false)`（否则按不透明立方体参与遮挡剔除），`ClientSetup` 登记 `ItemBlockRenderTypes.setRenderLayer(SHADOW_PURIFIER, RenderType.cutout())`（二值 alpha 用 cutout 而非 translucent）。**通用规则：只要模型里混入含透明像素的贴图，方块属性与渲染层必须一起改，只改其中一个仍会实心。**
22. **`processResources` 必须声明输入属性**（2026-09-10，1.8.0 构建时发现）：只改 `gradle.properties` 时该任务命中 UP-TO-DATE，`expand project.properties` 不重跑 → 「jar 文件名已是新版本、jar 内 mods.toml 仍是旧版本」。已在 `build.gradle` 加 `inputs.properties([...])`；**每次改版本号后解包校验 `mods.toml` 的 `version` 是否一致**。

## 遇到的错误（防重犯）

| 错误 | 次数 | 解决方案 |
|------|------|---------|
| `Entity#isDead()` 不存在于 1.20.1 mojmap | 1 | 改用私有 `deathFinal` 布尔标志判断死亡演出是否收尾 |
| `ResourceLocation.fromNamespaceAndPath(ns, path)` 不存在（1.21 API 记忆污染） | 1 | 1.20.1 用 `new ResourceLocation("shadowlands", "shadow")` |
| 跨包调用包级私有方法（`registerMinion` / `trackPull` / `untrackPull` / `breakActivePull` / `pullTargetUuid`） | 1 | 全部改 `public`（`SkillCaster` 在 `entity.ai` 包，实体在 `entity` 包） |
| 跨包赋值 `boss.yHeadRot` | 1 | 删除该赋值，头部朝向统一由 `serverAiTick` 每刻 `faceTarget()` 驱动 |
| `gradlew.bat` 报 “JAVA_HOME is not set and no 'java' command could be found in your PATH” | 2 | Gradle 8.x 的 `gradlew.bat` 先探测 PATH 中的 `java`；**PATH 不跨工具调用保留** → 必须在同一条命令内 `$env:PATH='D:\mod\jdk-17.0.20.1+1\bin;'+$env:PATH` 后再 `.\gradlew.bat`（`JAVA_HOME` 单独设置无效） |
| `SkillCaster` 自带 `summonDone` 门控吞掉二阶段召役 | 1 | 门控上移到 BOSS 侧大招池（每阶段 `summonDone` 重置），caster 不再持有该标志 |
| 首次 `compileJava` 触发 MCP 环境重建，耗时 11 分钟 | 1 | 已缓存；后续 build 约 12~15 秒 |
| `Copy-Item` 拷贝含 `[ ]` 的文件名被 PowerShell 当通配符 → 静默未拷贝 | 1 | 改用 `Copy-Item -LiteralPath` |
| 震动只做到不可达链路（`SummonRitualHandler`）而非真实祭坛仪式 | 1 | 排查 `ThrownShadowEnergyField` 无实例化 → 改到 `ShadowAltarBlockEntity` |
| `mods.toml` 中文注释在 GBK 平台可能被破坏 | 1 | `processResources.filteringCharset='UTF-8'` + 新增注释改 ASCII |
| 一阶段被击杀时 death 动画被二阶段变身顶掉：`super.hurt()` 内部先触发 `die()`（血量→1），外层 `hurt()` 之后再跑 `maybeEnterStageTwo()` 误判血量触发变身 | 1 | `maybeEnterStageTwo()` 加 `deathStarted/deathRitualTicks/deathFinal/isDeadOrDying()` 守卫（决策 20） |

## 待办（下次会话入口）

- [ ] **【最优先】实机冒烟**：`etbw2-2.2.0.jar` 装入整合包 → 竞技场召唤 → 逐项验证：
  - 出场 4 秒降临动画 + 无敌；出场后 3.24 格/秒（一阶）低空追击，遇 1~2 格墙自动跳跃（峰值离地 3 格）
  - 近战 6 格判定、3 秒共享冷却、普攻/挥爪动画完整播放（不再被重置）
  - 大招轮每 15 秒一招，10 技能动画各自可见（践踏=跺地 / 囚笼=抬手 / 球=前推）
  - 冲撞：蓄力 1 秒 → 冲刺 7 格 15 格/秒、撞墙停止、格挡反弹 6 点
  - 牵引：0.6 格/秒定速拖拽 + 锁足 + 护身符豁免 + 一阶珍珠脱离 / 二阶封锁
  - 二阶段（1300 血）变身演出、旋爪 4 点护盾、三束射线 ±20°
  - 死亡：**一阶段直接击杀**（重点，决策 20 的修复点）与二阶段击杀，均须完整播放 `death` 动画 + 暗紫漩涡 61 刻 → 战利品掉落 + 600 经验 + 祭坛复原；尸体阶段不得变回待机、不得插入 `stage_two` 变身
  - 召唤仪式：蓄能递增震动 + 爆发震动（11.2°/3.0s）+ 击退，保留原有粒子
  - 依赖链路：装 AttributeFix 后 BOSS 血条应为 2600（缺失时 1024 钳制并在日志 WARN）；装 Born in Chaos 后二阶段召役应额外出现暗影漩涡
  - 道具链路：暗影能量场右键未激活祭坛 → 消耗并永久激活（堆叠 16）；渊影之星右键已激活祭坛 → 召唤；渊影魔能核心放入暗影储存器后可支撑诡厄巫法仪式供能（击杀充能 +2 / 仪式 -5 / 能量条与 tooltip）
- [ ] **配置项清理**：`PHASE_ONE_SPEED` / `PHASE_TWO_SPEED`（现由常量 0.075/0.09 提供语义基准，实际位移走 `chaseBlocksPerSec()`）、`ABYSSAL_PULL_MAX_TICKS` / `FOLLOWUP_END_DELAY` / `COMBO_SMASH_CHARGE_TICKS` / `ABYSSAL_CLAW_DAMAGE_1/2` / `COMBO_SMASH_CHARGE_DAMAGE_1/2` / `ABYSSAL_PULL_TELEPORT_ESCAPE_DISTANCE` 已不被 AI 读取 → 要么接入、要么在注释标注 deprecated 并移除
- [ ] **模型 / 碰撞箱是否对齐 bossmod**：bossmod 现为 `MODEL_SCALE=7.314` + `sized(11.7024, 29.256)`；本工程为渲染 `scale(8.0)` + `sized(6.0, 10.0)`。是否统一待用户拍板（会影响近战/冲撞/旋爪的全部半径）
- [ ] **台词表补键**：`etbw2-boss-dialogs` 缺 `ABYSSAL_ORB` / `WHIRLWIND_CLAW` 两条技能台词（当前 ORB 不播报、WHIRL 复用黯影挥爪）
- [ ] **`skill_orb` 动画仍缺**：Blockbench 源无此段，渊影球沿用 `skill_beam`，待导出补位
- [ ] **遗留链路是否清理**：`SummonRitualHandler`（丢星+投掷能量场引燃）不可达——`ThrownShadowEnergyField` 从未实例化；确认后连同 `ThrownShadowEnergyFieldRenderer` / `ModEntities.THROWN_SHADOW_ENERGY_FIELD` 一并移除，或补回能量场投掷能力
- [ ] **暗影储存器命名复核**：界面/方块名仍为「暗影储存器」（`block.etbw2.shadow_container`），语义已由魔能核心承担；改名会影响已有存档与任务引用，待用户确认
- [ ] 保留的旧物清理：boss01 根目录 `com/`（502 个 .class）、`net/`、`assets/`、`data/` 为历史解包产物，与 `shadow-loom/src` 无关，勿误改
