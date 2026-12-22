# Findings — 技术口径与关键发现（磁盘知识库）

> 目的：跨会话保存实现口径、bossmod 对齐映射、API 决策与配置口径，避免重复考古。
> 配套：`task_plan.md`（阶段/决策/待办）、`progress.md`（会话日志）。

## 〇、bossmod ↔ boss01 类映射（对齐核心，改动前必查）

| bossmod（参考实现） | boss01（本工程） | 差异说明 |
|---|---|---|
| `entity/AbyssalShadowTrollEntity` | `entity/AbyssalShadowTroll` | 同名不同类；本工程保留 `isSpawning()` / `isPhaseTwo()` / `getHomePos()` / `setSavedBlocks()` 等对外 API（渲染器 / BossHUD / 祭坛 / 仪式处理器依赖） |
| `world/combat/SkillCaster` | `entity/ai/SkillCaster`（新增） | 技能枚举用本工程 `SkillType`（枚举名 = 台词键），非 bossmod 的 `Skill` |
| `world/combat/CorrosionManager` | `effect/ShadowCorrosionEffect` + `init/ModEffects` | 本工程为原版药水效果（不可被牛奶解除，`createInstance(amplifier, ticks)`） |
| `world/combat/PollutionZone` / `CageField` | `SkillCaster.FieldZone`（内部类） | 本工程无 bossmod 场域资产，改为自持轻量场域列表 |
| `entity/MinionRegistry` | `AbyssalShadowTroll#summonedMinions` + 持久化键 `ShadowBoss` | 归属标记防止仆从互殴/攻击 BOSS，由 `ModEvents#onLivingChangeTarget` 拦截 |
| `entity/AbyssalTrackingOrb` | `entity/AbyssalOrbProjectile` | 本工程弹体仅「暗影凋零剑」可拦截，命中施加 6 秒腐蚀 II |
| `entity/ShadowBeam`（光束实体） | 渲染器 `AbyssalShadowTrollRenderer#renderGloomBeam` | 本工程用同步旗标 `DATA_BEAM_ACTIVE` + `getBeamDirection()`（由 YRot 实时推导）驱动 |
| `world/arena/ArenaManager` | `block/ShadowAltarBlockEntity` + `event/SummonRitualHandler` + 实体内参战/脱战逻辑 | 本工程以祭坛 `homePos` 为 99×99 竞技场中心 |
| `event/ServerEvents` | `event/ModEvents`（+ `FocusSpellHandler` 等） | — |
| `net/RitualShakePacket` + `client/CameraShakeManager` | 同名同包（`sfmod.etbw2_core`），参数一致 | 震动机制两侧同源，可直接复用 |

**包名巧合注意**：两侧包名均为 `sfmod.etbw2_core`，但**不是同一个 mod 的两个模块**——bossmod 独立 MDK、boss01 是生态本体，互相只能"抄代码"不能"引依赖"。

## 一、构建与运行环境

```powershell
# 必须一次性设置 PATH（Gradle 8.x 的 gradlew.bat 先探测 PATH 里的 java，
# 且 PATH 不跨工具调用保留；只设 JAVA_HOME 无效）
cd d:/tanguang/boss01/shadow-loom
$env:PATH='D:\mod\jdk-17.0.20.1+1\bin;'+$env:PATH
$env:GRADLE_USER_HOME='D:\.gradle'
.\gradlew.bat build "-Dorg.gradle.java.home=D:\mod\jdk-17.0.20.1+1" --console=plain
```

- Java 17：`D:\mod\jdk-17.0.20.1+1`（`gradle.properties` 里 `org.gradle.java.home=C:/Program Files/Java/jdk-17` 已失效，用 `-D` 覆盖）
- Gradle 用户目录：`D:\.gradle`；wrapper 8.6；无 `gradlew`（只有 `gradlew.bat`）
- 依赖：`geckolib-forge-1.20.1:4.8.3`（implementation）+ `libs/` 下 goety / ftb-quests / armors_api / curios（armors_api 为 implementation，其余 compileOnly）
- 产物：`build/libs/etbw2-<mod_version>.jar`；版本单源在 `gradle.properties` 的 `mod_version`（`mods.toml` 用 `${mod_version}` 占位）
- 首次 compileJava 会重建 MCP 环境（约 11 分钟）；之后 build 约 12~15 秒

## 二、BOSS AI 口径（本次重做后的权威口径）

- **移动**：构造即 `setNoGravity(true)` + `setMaxUpStep(2.0F)` + `getJumpPower()=0.7`；`PhantomChaseMoveControl` 在 `MOVE_TO` 时幻翼式转向 + `move(MoverType.SELF, …)` 显式位移（不写 deltaMovement，避免与 `travel()` 双倍）
- **追击速度**：`PLAYER_WALK_SPEED(4.317) × (一阶 0.75 / 二阶 0.9)` = 3.238 / 3.885 格每秒；移速属性仅保语义（0.075 / 0.09）
- **自动跳跃**：`horizontalCollision` 或前视 3 格（含左右 ±半宽采样）有 1~2 格高阻挡 → 以 0.35 格/刻抬升，峰值离地 3 格
- **全程追压**：有目标恒 `flyToTarget()`；旋爪 / 践踏期间 `keepPressing=true` 跳过"抵达即停"，避免玩家站桩时 BOSS 定格
- **索敌**：`pickTarget()` 以 `combatCenter()`（有 homePos 用 homePos，否则自身位置）为心、`COMBAT_ARENA_RADIUS`（150）为半径；10 秒内攻击者优先复仇，过期回最近狩猎
- **近战双轨**：普攻 4/6、挥爪 6/10 + 击飞（二阶段 5s 腐蚀 I），`MELEE_ATTACK_INTERVAL_TICKS=60` 共享冷却、50/50 抽取、均播 `attack`；busy 期间不普攻
- **大招轮**：`ultCooldownTicks() = SKILL_COOLDOWN_SECONDS × 20`（默认 15 秒）；洗牌袋保证轮转公平、不与上一招重复、阶段切换重置

## 三、技能口径（10 技，对齐 bossmod）

| # | 技能 | 动画 | busy | 要点 |
|---|------|------|------|------|
| 1 | 腐墟践踏 ROTTEN_STOMP | `skill_slam` | 21 | 起手 + 之后 3 秒每 10 刻沿路生成污染区（半径=半宽+2，寿命 10s，每 20 刻 2 点魔法伤 + 腐蚀 I） |
| 2 | 幽黯囚笼 GLOOM_CAGE | `skill_summon` | 40 | 半径 20 场域，一阶 5s / 二阶 2s 周期 4 点魔法伤 + 腐蚀 I；穿暗影免疫套装**完全免疫** |
| 3 | 殛蚀冲撞 DOOM_SPRINT | `skill_sprint` | 30 | 蓄力 20 刻 → 15 格/秒直线冲 7 格，破坏路径方块；命中 8/12 点 + 击飞；格挡则 BOSS 受 6 点反弹 |
| 4 | 冥影召役 SHADOW_SUMMON | `skill_summon` | 40 | 一次生成 6（一阶）/ 8（二阶）只 `shadowlands:shadow`，20/40 血；每阶段仅一次 |
| 5 | 黯魂射线 GLOOM_BEAM | `skill_beam` | 20+60 / 20+120 | 前摇 1 秒后每秒 5 点暗影伤；一阶 1 束、二阶 3 束（±20°，跟随 BOSS 实时朝向） |
| 6 | 震地拍击 GROUND_SMASH | `skill_slam` | 21 | 正前 ±20° 扇形 8 点物理 + 击飞 + **相机震动**（`GROUND_SMASH_SHAKE_*`） |
| 7 | 渊影牵引 ABYSSAL_PULL | `skill_pull` | 100 | 定速拖拽 + 缓速 V 锁足；一阶允许珍珠脱离，二阶封锁；护身符豁免；结束接挥爪（一阶 50%） |
| 8 | 冲爪连偕 skill_combo_smash | `skill_sprint` | 30 | 增强冲撞（12 点）+ 60% 概率衔接挥爪（仅二阶入池） |
| 9 | 渊影球 ABYSSAL_ORB | `skill_beam` | 0（不占轮） | 发射 1（一阶）/ 3（二阶）枚 `AbyssalOrbProjectile`（暗影凋零剑可拦截） |
| 10 | 黯影旋爪 WHIRLWIND_CLAW | `whirlwind_claw` | 31 | 仅二阶；1.54 秒内 3 次 6 点判定 + 腐蚀 I；期间吸收 4 点伤害的能量场护盾 |

近战轨（不入池）：普通攻击 / 黯影挥爪（ABYSSAL_CLAW），共用 `attack` 动画。

## 四、动画口径

- 同步数据：`DATA_ANIM`（枚举序号）+ `DATA_ANIM_TICK` + **`DATA_ANIM_SERIAL`**（每次播放 +1，客户端据此 `resetCurrentAnimation()`，解决"连续放同一技能不重播"）+ `DATA_MOVING`（追击旗标，解决 `move()` 不改 deltaMovement 导致的恒 idle）
- 控制器：一次性动画在 `geoWindowTicks(anim)` 窗口内 `setAndContinue`，窗口外回落 `moving` / `idle`
- 窗口表（刻，与 `assets/etbw2/animations/shadow_troll_boss.animation.json` 逐条核对一致）：
  `spawn 80 / attack 53 / skill_claw 61 / stage_two 51 / death 61 / skill_summon 40 / skill_sprint 28 / skill_slam 21 / whirlwind_claw 31 / skill_pull 18 / skill_beam 20`
- 资源：`assets/etbw2/animations/shadow_troll_boss.animation.json`（13 段）、`geo/shadow_troll_boss.geo.json`、`textures/entity/shadow_troll_boss.png`；与 bossmod 的 `animations/entity/abyssal_shadow_troll.animation.json` 同为 49.01 KB（内容一致）

## 五、台词契约（与 etbw2-boss-dialogs 的反射约定）

- 台词模组反射：`Class.forName("sfmod.etbw2_core.entity.AbyssalShadowTroll")` → `getMethod("getCurrentSkill")` → `invoke()` → `toString()`
- 因此 `getCurrentSkill()` 返回 `String`（台词键），键集必须与
  `bossdialog.boss.etbw2_abyssal_shadow_troll.skill.<KEY>` 一致，现有 9 键：
  `ROTTEN_STOMP / GLOOM_CAGE / DOOM_SPRINT / SHADOW_SUMMON / GLOOM_BEAM / GROUND_SMASH / ABYSSAL_PULL / ABYSSAL_CLAW / skill_combo_smash`
- `getCurrentSkill()` 返回 `null` 或未知键 → 模组 `skillByKey()` 返回 null → 不播报（安全）
- 未安装台词模组时，实体内 `speak()` 走本地化降级：`message.etbw2.troll.skill_*`（五语：zh_cn / zh_tw / en_us / ja_jp / lzh）
- 2026-09-09 新增词条：`message.etbw2.troll.skill_whirlwind_claw`（五语已补）

## 六、配置口径（`config/ModConfigs`，本次变更后）

| 键 | 新默认 | 说明 |
|---|---|---|
| `boss.maxHealth` | 2600（原 3600） | 对齐 bossmod |
| `boss.phaseTwoThreshold` | 1300（原 1800） | 二阶段阈值，血量不重置 |
| `boss.phaseTwoDamageReduction` | 0.2857 | 语义改为**全阶段**固定减伤（默认 1/3.5），先乘后走原版护甲 |
| `boss.skillCooldownSeconds` | 15（原 20） | 大招轮间隔 |
| `boss.abyssalPullSpeed` | 0.6（原 8.3） | 牵引恒定拖拽速度；BOSS 全程追击补足接近距离 |
| `boss.groundSmashDamage` / `*_ShakeAmplitude` / `*_ShakeDuration` | 8.0 / 8.0 / 1.5 | 仍生效（震地拍击 + 相机震动） |
| `boss.abyssalPullMeleeRange` | 4.0 | 牵引贴身判定（叠加半宽） |
| `boss.abyssalPullExemptDistance` / `amuletExemptLevel` | 25.0 / 4 | 护身符挣脱牵引（bossmod 无，本工程保留） |
| `boss.combatArenaRadius` / `disengageRadius` / `arenaHalfSize` | 150 / 150 / 49 | 索敌半径、脱战半径、竞技场半边长 |
| `boss.regen*` / `minion*` / `comboSmashClawChance` | 不变 | 仍生效 |

未被 AI 读取（待清理，见 task_plan 待办）：`phaseOneSpeed` / `phaseTwoSpeed` / `abyssalPullMaxTicks` / `followupEndDelay` / `comboSmashChargeTicks` / `abyssalClawDamage1/2` / `comboSmashChargeDamage1/2` / `abyssalPullTeleportEscapeDistance`。

## 七、1.20.1 API 差异备忘（本工程踩过的坑）

| 写法 | 结果 | 正确写法 |
|---|---|---|
| `entity.isDead()` | 不存在 | 本工程用 `deathFinal` 标志；或用 `isDeadOrDying()` |
| `ResourceLocation.fromNamespaceAndPath(a,b)` | 1.21 API，不存在 | `new ResourceLocation(a, b)` |
| `Entity#serverLevel()` | 不存在 | `(ServerLevel) entity.level()` |
| `Level#getEntity(UUID)` | 不存在 | 用 int id 或自行遍历 |
| `Entity#setOwner` 跨包 | 可能受保护 | 本工程弹体用 `new AbyssalOrbProjectile(level, owner)` 构造 |
| `boss.yHeadRot = …` 跨包 | 可见性风险 | 由实体自身方法统一赋值 |

## 八、仪式道具链路口径（V2.2.0 定版）

### 真实可达链路（唯一）

```
暗影能量场（一次性）
  └─ 右键「渊影祭坛」（未激活）→ 消耗 1 个 → 祭坛永久激活（NBT "Activated" + 方块状态 activated）
       └─ 渊影之星 右键已激活祭坛（需在 shadowlands:shadow_forest + BossProgressTracker/FTB 解锁）
            └─ ShadowAltarBlockEntity.startRitual → 100 刻（5 秒）仪式
                 ├─ 蓄能：螺旋 REVERSE_PORTAL + LARGE_SMOKE + SOUL_FIRE_FLAME
                 ├─ 末 2 秒：递增相机震动 1° → 4° / 0.4s
                 └─ 爆发：假爆炸 + 60 REVERSE_PORTAL + RITUAL_EXPLOSION 音效
                       + 相机震动 11.2° / 3.0s / 半径 64（平方衰减）
                       + 17×17×10 结构清空（保存待恢复方块）
                       + 生成 BOSS（setSpawning(true) → 出场演出）
```

### 不可达链路（遗留，待清理决策）

```
SummonRitualHandler（ItemTossEvent 丢暗影之星 → ActiveRitual）
  └─ ThrownShadowEnergyField 命中 → tryIgniteRitual → 101 刻 → 生成 BOSS
```
`ThrownShadowEnergyField` **全工程从未被实例化**（`ShadowEnergyFieldItem` 没有 `use`/投掷逻辑）→ 该链路的 `scheduledRituals` 永远为空。相关类：`event/SummonRitualHandler`、`entity/ThrownShadowEnergyField`、`client/renderer/ThrownShadowEnergyFieldRenderer`、`ModEntities.THROWN_SHADOW_ENERGY_FIELD`。**注意：早期"保留本模组特效 + 叠加震动"若只改这个文件，等于没改到实际流程。**

### 诡厄巫法仪式供能（Goety 侧）

- `ShadowContainerBlockEntity`（暗影储存器，1 槽）**只接受「渊影魔能核心」**；
- `ShadowRitualHandler.checkRitualEnergy(level, altarPos)`：5 格内找储存器 → 核心存在 → 能量 ≥ `ENERGY_RITUAL_COST`（5）→ `tryConsumeRitualEnergy()` 扣 5 → 返回成功；
- 能量循环：上限 `ENERGY_MAX_CAPACITY`（100）、每次仪式 5、击杀 `ENERGY_REGEN_TAG`（默认 `etbw2:shadow_mobs`）生物 +`ENERGY_REGEN_PER_KILL`（2）、物品永不消失。

### NBT 键与旧档兼容

| 物品 | NBT 键 | 说明 |
|---|---|---|
| 渊影魔能核心 `shadow_magic_core` | `ShadowEnergy`（int） | **沿用旧「暗影能量场」的键名**；无 NBT 时默认满能量 |
| 暗影能量场 `shadow_energy_field` | 无 | V2.2.0 起不再读写任何 NBT；旧档残留的 `ShadowEnergy` 被忽略 |

## 九、前置依赖口径（V2.2.0 新增）

| modId | 版本范围 | mandatory | 作用 | 缺失表现 |
|---|---|---|---|---|
| `attributefix` | `[21,)` | false（建议必装） | 解除原版属性硬上限（`MAX_HEALTH` 默认钳制 1024） | BOSS 2600 血被静默钳制到 1024；启动日志 WARN |
| `born_in_chaos_v1` | `[1.5,)` | false | 提供 `dark_vortex` 实体 | 二阶段召役的暗影漩涡跳过；启动日志 INFO |

- **AttributeFix 默认上限已实测**（`javap -p -c -classpath <jar> net.darkhax.attributefix.config.AttributeConfig`）：静态块 `NEW_DEFAULT_VALUES` 对原版属性给出 `ldc2_w 1000000.0d`（1,000,000）→ 2600 血远在允许范围内，**无需额外配置**。其配置为独立 JSON（Gson 读写，非 Forge TOML），默认值即上表。

- jar 已登记在 `shadow-loom/libs/`：`AttributeFix-Forge-1.20.1-21.0.5.jar`（modId `attributefix` 21.0.5）、`born_in_chaos_[Forge]1.20.1_1.7.5.jar`（modId `born_in_chaos_v1` 1.7.5）。
- 两者均**只用注册名查询**（`ForgeRegistries.ENTITY_TYPES.getValue(new ResourceLocation("born_in_chaos_v1","dark_vortex"))`）或纯运行期属性修正，**无编译期 API 引用** → `build.gradle` 用 `compileOnly files(...)` 登记即可。
- 暗影漩涡召唤数量：一阶 1 只 / 二阶 3 只；20 血；写入 `ShadowBoss` UUID 打标 → 随召役衰减追踪统一清理（`AbyssalShadowTroll#tickMinionDecay` / `cleanupAllMinions`）。

## 十、死亡动画口径（V2.2.0 定版）

- `TrollAnim.DEATH` 在 `registerControllers` 中为**保持型**：命中即 `setAndContinue(GEO_DEATH)`，**不参与窗口回落**（其余 12 段动画在 `geoWindowTicks(anim)` 窗口结束后回落到 `moving`/`idle`）。
- 控制器首行 `if (this.isDeadOrDying()) return state.setAndContinue(GEO_DEATH);` —— 覆盖 `finishDeathRitual()` 调 `super.die()` 之后的尸体阶段（客户端血量同步为 0）。
- 服务端时序：`hurt()` → 血量 ≤ 0 → `die()` 首次调用被 `AbyssalShadowTroll#die` 拦截 → `startDeathRitual()`（`setHealth(1)`、`playTrollAnim(DEATH)`、清技能/仆从/BGM、复原祭坛）→ 61 刻 `tickDeathRitual()`（下沉 2 格 + 暗紫漩涡）→ `finishDeathRitual()`（`deathFinal=true`、`super.die()` → 战利品表 + 600 经验 + `LivingDeathEvent`）。
- `DEATH_RITUAL_TICKS = 61` == `death` 动画长度 3.0417s（与 `assets/etbw2/animations/shadow_troll_boss.animation.json` 对齐）。
- **不要**为锁死位移而调 `setNoAi(true)`：bossmod 曾如此，存在 `aiStep()` 被跳过导致死亡演出卡死的风险。当前实现靠 `deathFinal` 提前返回 + 每刻 `stopChase()` / `setDeltaMovement(ZERO)` 锁死。
- **必须守卫「死亡优先」**（2026-09-10 修复的真实缺陷）：`LivingEntity.hurt()` **内部**在血量归零时就调用 `die()`（即 `startDeathRitual()` 已把血量设为 1），而外层 `AbyssalShadowTroll#hurt` 在 `super.hurt()` 之后还会执行 `maybeEnterStageTwo()` —— 此时读到「血量 1 ≤ 1300」会误触发二阶段变身并 `playTrollAnim(STAGE_TWO)`，**把 death 动画顶掉**（二阶段击杀因 `stage != 1` 提前返回反而正常，所以表现为「一阶段击杀看不到死亡动画」）。
  `maybeEnterStageTwo()` 首行现为：`if (deathStarted || deathRitualTicks >= 0 || deathFinal || this.isDeadOrDying()) return;`
  **通用规则：任何按「当前血量」判断状态推进的逻辑，都必须先排除「本 tick 刚死亡」。**

## 十一、目录结构提醒

- 源码根：`shadow-loom/src/main/java/sfmod/etbw2_core/`
- 资源根：`shadow-loom/src/main/resources/assets/etbw2/`（lang 五语、geo、animations、textures）
- **boss01 根目录下的 `com/`（502 个 .class）、`net/`、`assets/`、`data/`、`pack.mcmeta`、`cfr.jar` 是历史解包产物**，不是本工程源码，勿改
- 本工程规划文件：`shadow-loom/task_plan.md`、`findings.md`、`progress.md`
- 参考工程规划文件：`bossmod/task_plan.md`、`findings.md`、`progress.md`；项目根 `task_plan.md` / `progress.md` / `findings.md` 为 bossmod 的索引级同步

## 十二、方块透明渲染口径（2026-09-10，暗影净化器）

- 现象：`shadow_purifier` 模型中段立方体（`from [2,4,2] to [14,11,14]`）用 `etbw2:block/shadow_glass`，游戏内整块实心、看不到内部。
- 根因：该贴图实测 **alpha 只有 0 与 255**（二值透明，非半透明），但方块走默认 **SOLID** 渲染层 → 透明像素被画成实心；同时方块被当作不透明立方体参与遮挡剔除（会错误剔除相邻面）。
- 修复（**两处必须同时改，只改一个仍是实心**）：
  1. 方块属性加 `.noOcclusion()` + `.isViewBlocking((state, level, pos) -> false)`；
  2. 客户端 `FMLClientSetupEvent` 内 `ItemBlockRenderTypes.setRenderLayer(ModBlocks.XXX.get(), RenderType.cutout())`。
- 选层规则：贴图 alpha 只含 0/255 → `cutout()`；含中间 alpha（半透明） → `translucent()`。可用 `System.Drawing` 遍历像素统计 alpha 集合来判定。
- 参考实现：`block/ShadowPurifierBlock.java`、`client/ClientSetup.java#onClientSetup`。

## 十三、资源核对备忘（2026-09-10）

- **暗影精华贴图**：整合包 `kubejs/assets/etbw2/textures/item/shadow_essence.png` 与模组 `src/main/resources/assets/etbw2/textures/item/shadow_essence.png` **SHA256 完全一致**（`3E82D45D7EB8945BA72B84DD35523B0DD2E75DB0FDDE9625C01B672FBE8C0EF7`，16×16，357B）。模组侧物品模型 `models/item/shadow_essence.json` 的 `layer0 = etbw2:item/shadow_essence` 指向正确。
- 注意：**kubejs 资源会覆盖模组资源**。若要更换该贴图，只替换模组侧文件会被 kubejs 覆盖而"看不到变化" → 应同时替换/删除 kubejs 下的那份。
- **构建产物核对**：改 `mod_version` 后必须解包校验 jar 内 `META-INF/mods.toml` 的 `version`（`processResources` 的 `expand` 曾因缓存不重跑，出现「文件名新、内部版本旧」）。

