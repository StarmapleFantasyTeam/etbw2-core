# Progress — 会话日志与验证记录

> 日志规则：每会话一条；记录做了什么、验证结果、遗留。配套 `task_plan.md` / `findings.md`。
> 工程：`d:/tanguang/boss01/shadow-loom`（生态本体 mod，mod_id `etbw2`）；参考实现：`d:/tanguang/bossmod`。

## 会话 6（2026-09-10 · 以 1.8.5 构建 + clean 清缓存）✅（build 通过）

- **用户要求**：构建 1.8.5，并清除缓存。
- **执行**：`gradle.properties` 的 `mod_version` 1.8.0 → **1.8.5**；`gradlew clean build`（`clean` 清掉 `build/` 全部产物，强制重新 `processResources` → `mods.toml` 内 `version` 与 jar 名一致）。
- **验证**：`build/libs/etbw2-1.8.5.jar`（2026-09-10 13:14，8353362B）；解包校验 `META-INF/mods.toml` 中 `modId="etbw2"` / `version="1.8.5"` ✅。
- **改动文件**：`gradle.properties`、`build.gradle`（已含 inputs.properties）、本文件与 `task_plan.md`（产物信息刷新）。

## 会话 5（2026-09-10 · 精华贴图核对 + 暗影净化器透明修复）✅（build 通过）

- **用户要求**：① 暗影精华（`shadow_essence`）改用整合包 kubejs 里的那张图；② 暗影净化器模型「不透明」（截图 `2026-09-10_12.51.39.png`：模型中段玻璃方块整块实心，无法透出内部）需要解决。
- **① 精华贴图**：无需改动 —— 整合包 `kubejs/assets/etbw2/textures/item/shadow_essence.png` 与模组 `assets/etbw2/textures/item/shadow_essence.png` **SHA256 完全相同**（`3E82D45D…`，16×16，357B），模组本身已在使用同一张图；且 kubejs 资源会在运行期覆盖模组资源，二者本就一致。若后续要换新图，直接替换模组侧该文件即可（并删除 kubejs 覆盖避免混淆）。
- **② 净化器透明**（根因 + 修复）：
  - 模型 `models/block/shadow_purifier.json` 中段立方体（2,4,2 → 14,11,14）使用 `#3 = etbw2:block/shadow_glass`；实测该贴图 **alpha 只有 0 与 255 两个值**（二值透明，非半透明）。
  - 但 `ShadowPurifierBlock` 走默认 **SOLID** 渲染层 → 透明像素被画成实心，且方块被当作不透明立方体参与遮挡剔除。
  - 修复两处：
    1. `ShadowPurifierBlock` 属性加 `.noOcclusion()` + `.isViewBlocking((s,l,p) -> false)`；
    2. `ClientSetup#onClientSetup` 登记 `ItemBlockRenderTypes.setRenderLayer(SHADOW_PURIFIER, RenderType.cutout())`（二值 alpha 用 cutout，比 translucent 更省）。
- **验证**：`gradlew build` ✅（16s）→ `build/libs/etbw2-1.8.0.jar`（2026-09-10 13:01，8353363B）。首跑曾因 `ClientSetup` 缺 `ModBlocks` import 编译失败，补 import 后通过。
- **复测点**：净化器玻璃段应能透出后方方块（透明像素处为孔洞）；方块不再把相邻面剔除（贴墙放置不穿模）。
- **改动文件**：`block/ShadowPurifierBlock.java`、`client/ClientSetup.java`、本文件。

## 会话 4（2026-09-10 · 以 1.8.0 构建）✅（build 通过）

- **用户要求**：boss01 以 1.8.0 构建。
- **执行**：`gradle.properties` 的 `mod_version` 2.2.0 → **1.8.0**；`gradlew build` ✅。
- **发现并修复的构建缺陷**：首次构建后 jar 名为 `etbw2-1.8.0.jar`，但解包 `META-INF/mods.toml` 仍是 `version="2.2.0"` —— 根因是 `processResources` 未声明输入属性，只改 `gradle.properties` 时命中 UP-TO-DATE 缓存，`expand project.properties` 未重跑。修复：在 `processResources` 中声明 `inputs.properties([mod_id/mod_name/mod_license/mod_version/mod_authors/mod_description/minecraft_version*/forge_version*/loader_version_range])`，随后 `processResources --rerun-tasks` 再 `build`。
- **验证**：`build/libs/etbw2-1.8.0.jar`（2026-09-10 12:11，8352900B）；解包校验 `mods.toml` 中 `modId="etbw2"` / `version="1.8.0"` / `displayName="Shadow Cataclysm Core Mod"` 一致 ✅。
- **改动文件**：`gradle.properties`（版本）、`build.gradle`（`processResources` 输入声明）、`更新日志.md`（v1.8.0 条目）、本文件与 `task_plan.md`。

## 会话 3（2026-09-10 · 复核会话 2 的四项需求 + 修复死亡动画被变身顶掉）✅（build 通过）

**背景**：用户再次下达与「会话 2」相同的四项需求；核对文件时间戳确认 `ShadowAltarBlockEntity` / `ModConfigs` / `ModItems` / `ShadowMagicCoreItem` / `ShadowEnergyFieldItem` / `ShadowEnergyHandler` / `ShadowContainerBlockEntity` / `ShadowContainerMenu` / `AbyssalShadowTroll` / `SkillCaster` / `ShadowLoom` 均已在 2026-09-10 11:55~11:56 被改写 → 本会话以**逐条复核 + 补漏 + 构建**为主。

### 复核结果（四项需求）

| 需求 | 状态 | 复核依据 |
|---|---|---|
| 死亡后直接播放 GeckoLib `death` 动画 | ⚠️ 代码已具备但**被二阶段变身顶掉** → 已修 | 控制器：`isDeadOrDying()` 优先 + `anim == DEATH` 恒定 `GEO_DEATH`（不设窗口回落）；`tickDeathRitual` 61 刻后 `super.die()`。**缺陷见下方修复** |
| 依赖 `born_in_chaos_v1` ≥1.5 | ✅ | `mods.toml` 声明 `born_in_chaos_v1 [1.5,)` `mandatory=false`；`SkillCaster.spawnVortex` 按注册名查 `born_in_chaos_v1:dark_vortex`；一阶 1 只 / 二阶 3 只、20 血、`ShadowBoss` 打标、缺模组安全跳过；`ShadowLoom` 启动 INFO 提示 |
| 依赖 AttributeFix | ✅ | `mods.toml` 声明 `attributefix [21,)` `mandatory=false`；`ShadowLoom` 缺失时 WARN。**实测该 jar（21.0.5）的 `AttributeConfig.NEW_DEFAULT_VALUES` 把原版属性上限设为 1,000,000**（`javap -c` 反查 `ldc2_w 1000000.0d`）→ 2600 血不受钳制 |
| 能量场 NBT → 渊影魔能核心；能量场转为一次性激活道具 | ✅ | `ShadowMagicCoreItem` 承载 `ShadowEnergy` NBT（上限 100 / 仪式 -5 / 击杀 +2 / 能量条 / tooltip）；`ShadowEnergyFieldItem` 无 NBT、`stacksTo(16)`、仅 tooltip「一次性」；`ShadowContainerBlockEntity` 仅接受核心且 `tryConsumeRitualEnergy` 走核心；`ShadowEnergyHandler` 改判核心；战利品表掉落核心而非能量场；`ShadowAltarBlock` 步骤一=能量场激活（消耗 1 + `setActivated(true)`）、步骤二=暗影之星召唤；五语 tooltip 齐备 |

### 修复：死亡动画被二阶段变身顶掉（决策 20）

- **根因**：致命一击时 `super.hurt()` **内部**已调用 `die()` → `startDeathRitual()`（把血量设为 1 并 `playTrollAnim(DEATH)`）；随后外层 `hurt()` 继续执行 `maybeEnterStageTwo()`，读到「血量 1 ≤ 阈值 1300」→ 误触发二阶段变身 → `playTrollAnim(TrollAnim.STAGE_TWO)`（serial+1）**覆盖 death**，且 `caster.cancelAll()`、`stageTransitionTicks=40`。二阶段击杀因 `stage != 1` 提前返回反而正常 → 表现为「一阶段击杀看不到死亡动画」。
- **修复**：`maybeEnterStageTwo()` 首行加守卫 `if (deathStarted || deathRitualTicks >= 0 || deathFinal || this.isDeadOrDying()) return;`
- **通用教训**：任何「按当前血量判断状态推进」的逻辑，必须先把「本 tick 刚死亡」排除掉。

### 验证

| 项目 | 结果 |
|---|---|
| `gradlew compileJava` | ✅（9s） |
| `gradlew build` | ✅（17s） |
| 产物 | `build/libs/etbw2-2.2.0.jar`（2026-09-10 12:06，8352899B） |

### 遗留 / 复测点

- **一阶段直接击杀**必须完整播放 `death`（本次修复点）且尸体阶段不得变回待机 / 不得插入 `stage_two`；二阶段击杀同样验证
- AttributeFix 实机确认：BOSS 血条最大值为 2600（缺失时应见 1024 钳制 + 启动 WARN）
- Born in Chaos 实机确认：二阶段召役额外出现暗影漩涡，且随召役衰减/清理
- 道具链路：能量场激活（堆叠 16）→ 星召唤 → 核心入储存器供能（-5/仪式、+2/击杀、能量条）
- 见 `task_plan.md` 待办中其余未决项（配置项清理 / 模型碰撞箱是否对齐 bossmod / 台词表补键 / `skill_orb` / 遗留不可达链路清理）

### 本会话修改的文件

| 文件 | 动作 |
|---|---|
| `entity/AbyssalShadowTroll.java` | `maybeEnterStageTwo()` 加死亡守卫（决策 20） |
| `更新日志.md` | v2.2.0 死亡演出段补「修复变身顶掉 death 动画」 |
| `task_plan.md` | 决策 20 + 错误表 1 行 + 待办复测点细化 + jar 信息刷新 |
| `progress.md` | 本条目 |

## 会话 2（2026-09-10 · 死亡动画 / 前置依赖 / 仪式道具职责重划）✅（build 通过）

**用户要求**
1. boss01 死亡后直接播放 GeckoLib 的 `death` 动画。
2. 新增依赖 `born_in_chaos_v1` 1.5.+ 与 AttributeFix（`AttributeFix-Forge-1.20.1-21.0.5.jar`）。
3. 暗影能量场的全部 NBT 属性迁移到渊影魔能核心；暗影能量场改为一次性物品（右键祭坛消耗并激活，再用渊影之星召唤）——这部分行为本身没问题；原先作为暗影仪式关键道具的属性全部由渊影魔能核心接替。

### 执行的操作

**1. 死亡动画直达**
- `AbyssalShadowTroll.registerControllers`：`DEATH` 改为**保持型**（跳过窗口回落，恒 `setAndContinue(GEO_DEATH)`）；控制器首行新增 `isDeadOrDying()` 优先判定 → 收尾交还原版流程后仍恒定播 `death`。
- 保留原时序：死亡瞬间 `playTrollAnim(DEATH)` → 61 刻漩涡 + 下沉 2 格 → `super.die()`（战利品表 + 600 经验）。

**2. 依赖新增**
- 两个 jar 拷入 `shadow-loom/libs/`：`AttributeFix-Forge-1.20.1-21.0.5.jar`、`born_in_chaos_[Forge]1.20.1_1.7.5.jar`。
- `mods.toml` 声明（均 `mandatory=false`）：`attributefix` `[21,)`、`born_in_chaos_v1` `[1.5,)`；`build.gradle` 加 `compileOnly`（无编译期 API 引用，仅登记）。
- `ShadowLoom` 启动检查：缺 AttributeFix → WARN（原版 MAX_HEALTH 1024 会钳制 2600 血）；缺 Born in Chaos → INFO。
- `SkillCaster` 恢复暗影漩涡召唤：`born_in_chaos_v1:dark_vortex`（一阶 1 只 / 二阶 3 只，20 血，`ShadowBoss` 打标 → 同衰减/同死清），缺模组按注册名查询返回 null 安全跳过。

**3. 仪式关键道具职责重划**
- 新增 `item/ShadowMagicCoreItem`（渊影魔能核心）——接替 `ShadowEnergyFieldItem` 的全部 NBT 逻辑：`ShadowEnergy` 键、上限 100、仪式消耗 5、击杀 +2、能量条 + tooltip `tooltip.etbw2.magic_core.energy`。
- `item/ShadowEnergyFieldItem` 瘦身为纯一次性道具（无 NBT、无能量条），`stacksTo(1)` → `stacksTo(16)`，tooltip 改为 `tooltip.etbw2.energy_field.once`。
- `ModItems.SHADOW_MAGIC_CORE` 注册为 `ShadowMagicCoreItem`。
- `ShadowEnergyHandler`（击杀充能）改判 `ShadowMagicCoreItem`。
- `ShadowContainerBlockEntity` / `ShadowContainerMenu`：槽位只接受 `ShadowMagicCoreItem`；`tryConsumeRitualEnergy` / `getEnergyAmount` 改走核心，消耗量读 `ENERGY_RITUAL_COST`（原硬编码 5）。
- `ModConfigs` 能量分组注释与 `ENERGY_MAX_CAPACITY` 描述改为「渊影魔能核心」。
- 五语 lang：新增 `tooltip.etbw2.magic_core.energy`、`tooltip.etbw2.energy_field.once`；`message.etbw2.ritual.no_energy_source` 文案改为「渊影魔能核心」。

**4. 召唤仪式叠加震动（补漏）**
- 排查发现：原先的震动实现在 `SummonRitualHandler`（丢弃暗影之星 + 投掷能量场引燃）——但 `ThrownShadowEnergyField` 全工程**从未被实例化**（`ShadowEnergyFieldItem` 无 `use`/投掷逻辑），该链路实际不可达；玩家真正走的是 `ShadowAltarBlock` → `altar.startRitual` → `ShadowAltarBlockEntity` 5 秒仪式。
- 因此在**祭坛仪式**上补做震动：蓄能最后 2 秒（ritualTick > 60，每 20 刻）递增 1° → 4° / 0.4s；爆发 `spawnBoss` 时 11.2° / 3.0s / 半径 64（`RITUAL_SHAKE_AMPLITUDE/DURATION/RADIUS` 常量）。原有粒子/音效不变。
- `SummonRitualHandler` 保持原样（遗留链路，保留其震动实现不影响主流程）。

**5. 构建健壮性**
- `build.gradle processResources` 增加 `filteringCharset = 'UTF-8'`（防平台默认 GBK 破坏 `mods.toml` 中文）；`mods.toml` 新增注释改为 ASCII，双保险。

### 验证

| 项目 | 结果 |
|---|---|
| `gradlew build` | ✅（2.1.0：27s 实编；2.2.0：22s，compileJava UP-TO-DATE） |
| 产物 | `build/libs/etbw2-2.2.0.jar`（2026-09-10 11:58，8352897B） |
| 版本 | `gradle.properties` `mod_version` 2.1.0 → 2.2.0 |
| jar 断言 | `ShadowMagicCoreItem.class` 已入包；`mods.toml` 含 `attributefix` / `born_in_chaos_v1` 两条依赖 |

### 遗留 / 复测点

- 实机确认：死亡后 `death` 动画完整播完并停住（不再回 idle）；祭坛召唤两段震动的手感；暗影能量场一次性激活（堆叠 16）与核心能量条/充能。
- `SummonRitualHandler` + `ThrownShadowEnergyField` + `ThrownShadowEnergyFieldRenderer` 为**不可达的遗留链路**（能量场现已不可投掷），待确认是否整体清理。
- 旧存档中带 `ShadowEnergy` NBT 的「暗影能量场」物品：该 NBT 现被忽略（不再影响任何逻辑），需玩家把能量转移到核心（核心无 NBT 时默认满能量，实际无损失）。
- 暗影储存器界面文案（`block.etbw2.shadow_container`）仍叫「暗影储存器」，语义已由核心承担，暂未改名以免破坏已有存档/任务引用。

### 本会话创建/修改的文件

| 文件 | 动作 |
|---|---|
| `item/ShadowMagicCoreItem.java` | 新增（承接全部能量 NBT） |
| `item/ShadowEnergyFieldItem.java` | 瘦身为一次性道具 |
| `init/ModItems.java` | 魔能核心注册类替换 + 注释 |
| `event/ShadowEnergyHandler.java` | 击杀充能改判核心 |
| `block/ShadowContainerBlockEntity.java` | 槽位/能量改判核心 |
| `container/ShadowContainerMenu.java` | 槽位改判核心 |
| `block/ShadowAltarBlockEntity.java` | 仪式两段相机震动 |
| `entity/AbyssalShadowTroll.java` | `death` 保持型 + 血量归零优先 |
| `entity/ai/SkillCaster.java` | 恢复 `dark_vortex` 召唤 |
| `config/ModConfigs.java` | 能量分组注释改为核心 |
| `ShadowLoom.java` | 依赖缺失启动告警 |
| `resources/META-INF/mods.toml` | 新增两条可选依赖 |
| `resources/assets/etbw2/lang/*.json`（5 份） | 核心/能量场词条更新 |
| `build.gradle` | 两条 compileOnly + `filteringCharset` |
| `libs/` | 新增 AttributeFix、Born in Chaos jar |
| `gradle.properties` | `mod_version` 2.2.0 |
| `更新日志.md` | 追加 v2.2.0 |

## 会话 1（2026-09-09 · BOSS AI / 技能动画对齐 bossmod 重做）✅（build 通过）

**用户要求**：参考 bossmod 优化 boss01 的 BOSS 实体 AI 代码与各技能动画；bossmod 的 BOSS 整体数据为准；**召唤仪式保留本模组特效并叠加现有震动机制**；其余 BOSS 实现全部按 bossmod 最新代码重做。

### 执行的操作

**1. 差异调研（读全两侧源码）**
- bossmod：`entity/AbyssalShadowTrollEntity`（47 KB，幻翼追击 / 大招轮 / 死亡演出）、`world/combat/SkillCaster`（32 KB，10 技能）、`registry/ModEntities`（sized 11.7024×29.256）、`client/renderer/AbyssalShadowTrollRenderer`（MODEL_SCALE 7.314）
- boss01：`entity/AbyssalShadowTroll`（88 KB，内联帧驱动 + Goal AI）、`entity/ai/SkillType`（9 技）、`event/SummonRitualHandler`、`init/ModEntities`（sized 6×10）、`config/ModConfigs`
- 确认两侧动画资源同内容（均 49.01 KB，13 段，时长逐条一致）→ 动画名可直接复用
- 确认台词模组反射契约：`getCurrentSkill()` + `toString()` == 台词表 key

**2. 新增 `entity/ai/SkillCaster.java`**（对齐 bossmod）
- 10 技能状态机：冲撞（蓄力 20 刻 / 15 格每秒 / 7 格封顶 / 盾反 6 点）、召役（6/8 只 `shadowlands:shadow`）、射线（前摇 1s，一阶 1 束、二阶 3 束 ±20°）、震地拍击（±20° 扇形 + 相机震动）、牵引（定速 + 缓速 V 锁足）、旋爪（4 点护盾）、渊影球、`FieldZone` 场域（践踏 / 囚笼）
- 全部伤害经 `ShadowArmorHelper.getSkillScale` 缩放，腐蚀走 `ShadowCorrosionEffect.createInstance`
- 半径一律「半宽 + 常量」适配本工程 6 宽体（bossmod 的硬编码 3 格对宽体永不触发）

**3. 重写 `entity/AbyssalShadowTroll.java`**
- 幻翼式 `PhantomChaseMoveControl`（低空 1 格、自动跳跃 2 格、旋爪/践踏 keepPressing）
- `serverAiTick`：死亡演出 / 出场 80 刻 / 变身 40 刻 / caster.updateTick / busy 锁 / 参战脱战回血 / 索敌追击近战
- 近战双轨（普攻 4/6、挥爪 6/10 + 击飞 + 二阶段腐蚀），3 秒共享冷却
- 大招轮洗牌袋（一阶 8 / 二阶 10），召役每阶段一次
- 动画：`DATA_ANIM_SERIAL` 序号 + 13 段窗口表 + `DATA_MOVING` 旗标
- 死亡：`die()` 首次转入 61 刻演出（death 动画 + 暗紫漩涡 + 下沉 2 格），收尾 `super.die()` 交还原版战利品/600 经验
- 保留：homePos 竞技场参战/脱战/被动回血、祭坛复原、渊影之星返还、仆从衰减与 `ShadowBoss` 归属、`ACTIVE_BOSSES`、`PULLED_PLAYERS`

**4. 召唤仪式（`SummonRitualHandler`）保留 + 叠加震动**
- 保留：5 秒紫涡蓄能、假爆炸（无破坏无伤害）、60 爆炸粒子 + EXPLOSION_EMITTER + LARGE_SMOKE + REVERSE_PORTAL、10 格击退、爆发震动 14°/3.5s/半径 64
- 叠加：蓄能最后 2 秒（tick>60）每 20 刻一次递增震动（1° → 4°，0.4s）
- 入口统一：先 `registerActive()` + `addFreshEntity()`，后 `setSpawning(true)` 触发 `beginSpawnEntrance()`；`ShadowAltarBlockEntity` 同步调整

**5. 兼容与回归**
- `SkillType` 补 `ABYSSAL_ORB` / `WHIRLWIND_CLAW`（枚举名 = 台词键）
- `getCurrentSkill()` 改返回台词键 `String`，新增 `getCurrentSkillType()`；`ModEvents#onPlayerHurt` 改用后者
- `isTeleportBlocked(UUID)` → `onTeleportItemUsed(ServerPlayer)`（二阶封锁 / 一阶中断牵引）
- 保留 boss01 独有护身符挣脱牵引（bossmod 无）
- 五语 lang 补 `message.etbw2.troll.skill_whirlwind_claw`

**6. 配置对齐 bossmod**：`maxHealth 2600`、`phaseTwoThreshold 1300`、`skillCooldownSeconds 15`、`abyssalPullSpeed 0.6`；固定减伤改为全阶段

### 验证

| 项目 | 结果 |
|---|---|
| `gradlew compileJava` | ✅（首跑重建 MCP 环境 11 分钟） |
| `gradlew build` | ✅（12~15 秒，仅既有 deprecation 警告） |
| 产物 | `build/libs/etbw2-2.1.0.jar`（2026-09-09 19:02，8349732B） |
| 版本 | `gradle.properties` `mod_version` 2.0.0 → 2.1.0 |

### 编译期错误与修复（详见 task_plan 错误表）

1. `Entity#isDead()` 不存在 → 改用 `deathFinal` 布尔标志
2. `ResourceLocation.fromNamespaceAndPath` 不存在（1.21 API）→ `new ResourceLocation("shadowlands","shadow")`
3. 跨包访问包级私有方法 → `registerMinion` / `trackPull` / `untrackPull` / `breakActivePull` / `pullTargetUuid` 改 public
4. 跨包 `boss.yHeadRot` 赋值 → 删除，统一由 `faceTarget()` 驱动
5. `SkillCaster` 自带 `summonDone` 吞掉二阶段召役 → 门控上移到 BOSS 侧大招池
6. `gradlew.bat` 找不到 java → 同条命令内前置 `$env:PATH='D:\mod\jdk-17.0.20.1+1\bin;'+$env:PATH`

### 遗留 / 复测点

- 实机冒烟未做（清单见 `task_plan.md` 待办）
- 模型 / 碰撞箱是否与 bossmod 的 7.314× 统一待用户拍板
- 台词模组缺 `ABYSSAL_ORB` / `WHIRLWIND_CLAW` 两条技能台词
- 8 个配置项已不被 AI 读取，待接入或标注废弃
- `skill_orb` 动画仍缺（渊影球沿用 `skill_beam`）

### 本会话创建/修改的文件

| 文件 | 动作 |
|---|---|
| `entity/ai/SkillCaster.java` | 新增 |
| `entity/AbyssalShadowTroll.java` | 重写 |
| `entity/ai/SkillType.java` | 补 2 枚举 + 注释 |
| `event/ModEvents.java` | `getCurrentSkillType()` / `onTeleportItemUsed` |
| `event/SummonRitualHandler.java` | 保留特效 + 叠加蓄能递增震动 + 召唤入口顺序 |
| `block/ShadowAltarBlockEntity.java` | 召唤入口顺序 |
| `config/ModConfigs.java` | 4 项默认值 + 注释对齐 bossmod |
| `resources/assets/etbw2/lang/*.json`（5 份） | 补 `skill_whirlwind_claw` |
| `gradle.properties` | `mod_version` 2.1.0 |
| `task_plan.md` / `findings.md` / `progress.md`（本文件） | 新增 |
| `更新日志.md` | 追加 v2.1.0 |
