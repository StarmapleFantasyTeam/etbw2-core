package sfmod.etbw2.narrative.server;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Husk;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sfmod.etbw2.narrative.Etbw2Narrative;
import sfmod.etbw2.narrative.ModEntities;
import sfmod.etbw2.narrative.cutscene.Plot2Timeline;
import sfmod.etbw2.narrative.entity.DesertDragonEntity;

import javax.annotation.Nullable;

/**
 * plot2cg（灾变 · cataclysm）《古老的诅咒》服务端舞台编排。
 *
 * <p><b>v1.5.7 远端真实舞台</b>：玩家<b>不传送</b>——始终留在触发点面对暗影行者听故事；
 * 本舞台整体建在<b>诅咒金字塔</b>（{@code cataclysm:cursed_pyramid}，见
 * {@link Plot2Sites}）旁的地表锚点 {@code A} 上，机位由客户端基于本锚点取景，
 * 地形与实体经 {@link CinematicRelay} 流式投递给玩家客户端。</p>
 *
 * <p>坐标（相对锚点 A / 前向 F / 右向 R，F/R 由入场朝向锁定，与客户端机位基准一致。
 * v2.2.8 起演示实体<b>散点化</b>，不再沿 F 轴一排摆放）：</p>
 * <pre>
 *   石棺        = A + F*9                       （光之水晶悬浮其上）
 *   盘旋中心     = A + F*16 + up*2.5（半径 5，altitude 1.5 → 龙脚约 up*4 低空；v1.8.2）
 *   降落 / 遗魂  = A + F*16                      （巨龙降落处 = 遗魂转化地）
 *   尸壳        = A + F*24 + R*10（独立地表高度，朝向偏转 ~120°，远离遗魂）
 *   遗忘宝珠     = A + F*18 − R*7（左侧地面，各自地表高度）
 *   诅咒之线     = 尸壳被「无形之手」击杀时从尸壳位置<b>自然掉落</b>（v2.2.8，不再提前摆在空中）
 *   寒苦监牢墓碑 = 监牢锚点地表（cataclysm:cursed_tombstone，真实方块，收尾移除）
 * </pre>
 *
 * <p><b>v2.2.8 出土式显形</b>：原版 ItemEntityRenderer <b>不理会</b> invisible 标志、
 * cataclysm 的自定义 BOSS 渲染器同样不理会——"先造好 + invisible + 按节点显形"对它们
 * 无效，观众会提前看到道具/遗魂摆在台上。因此宝珠 / 光之水晶 / 远古遗魂 / 诅咒之线
 * 全部改为 build 时<b>预埋在锚点下方深处</b>（照常持有真实实体 id），到达对应编舞节点
 * 才传送到台面显形：遗魂显形即「巨龙坍缩转化」（粒子爆发 + 巨龙移除），诅咒之线在尸壳
 * 被击杀瞬间从尸壳位置带初速自然坠地。</p>
 *
 * <p>所有舞台实体在 {@link #build()} 时生成（区块加载完成后由处理器调用；预埋于地下），
 * 由 {@link #choreograph(double)} 按 {@code Plot2Timeline} 的编舞时刻逐 tick 揭示 / 驱动。
 * {@link #restore()} 在演出结束时回收全部舞台实体与临时方块。</p>
 */
public final class Plot2Stage {

    private static final Logger LOGGER = LoggerFactory.getLogger(Etbw2Narrative.MOD_ID);

    /** cataclysm 咒翼灵骸墓碑（寒苦监牢彩蛋用，软依赖）。 */
    private static final ResourceLocation CURSED_TOMBSTONE =
            new ResourceLocation("cataclysm", "cursed_tombstone");

    // ---- 舞台实体 id（build() 后写入真实服务端 id，供服务端下发客户端实时取景）----
    // 注意：不可为 final —— build() 生成实体前均为 -1，生成后由 build() 末尾赋真实 id。
    public int dragonId;
    public int huskId;
    public int remnantId;
    public int orbId;
    public int threadId;
    public int lightCrystalId;

    @Nullable private Entity dragon;
    @Nullable private Entity husk;
    @Nullable private Entity remnant;
    @Nullable private Entity orb;
    @Nullable private Entity thread;
    @Nullable private Entity lightCrystal;
    /** 寒苦监牢彩蛋墓碑（临时方块）。 */
    @Nullable private BlockPos tombstonePos;

    private final ServerPlayer viewer;
    private final ServerLevel level;
    /** 入场朝向角（尸壳散点朝向基准；v2.2.8）。 */
    private final float entryYaw;
    private final Vec3 fwd;
    private final Vec3 right;
    /** 诅咒金字塔旁的舞台锚点（地表）。 */
    private final Vec3 anchor;
    /** 寒苦监牢锚点（地表，彩蛋镜头用）。 */
    private final Vec3 prisonAnchor;
    /** 是否已构建（区块加载完成后生成实体）。 */
    private boolean built;
    /** 预埋深度：道具/遗魂 build 时藏于锚点地表下方该深度，编舞节点才传送上台。 */
    private static final double HELD_DROP = 120.0;
    /** v2.2.8 散点化后的宝珠台面位（build 时确定，出土时使用）。 */
    @Nullable private Vec3 orbSurfacePos;
    /** v2.2.8 散点化后的尸壳台面位（诅咒之线掉落起点）。 */
    @Nullable private Vec3 huskSurfacePos;

    // ---- 一次性触发守卫 ----
    private boolean lightRevealed;
    private boolean dragonRevealed;
    private boolean dragonOrbiting;
    private boolean dragonLanding;
    private boolean curseBurst;
    private boolean remnantRevealed;
    private boolean huskRevealed;
    private boolean huskKilled;
    private boolean threadDropped;
    private boolean orbRevealed;

    /**
     * @param viewer        演出玩家（只作为粒子定点推送目标，不参与舞台站位）
     * @param level         舞台维度
     * @param entryYaw      入场朝向（决定 F/R 舞台朝向基准，与客户端机位基准一致）
     * @param pyramidAnchor 诅咒金字塔旁地表锚点
     * @param prisonAnchor  寒苦监牢旁地表锚点
     */
    public Plot2Stage(ServerPlayer viewer, ServerLevel level, float entryYaw,
                      Vec3 pyramidAnchor, Vec3 prisonAnchor) {
        this.viewer = viewer;
        this.level = level;
        this.entryYaw = entryYaw;
        this.anchor = pyramidAnchor;
        this.prisonAnchor = prisonAnchor;
        this.fwd = new Vec3(-Math.sin(entryYaw), 0, Math.cos(entryYaw));
        this.right = new Vec3(-fwd.z, 0, fwd.x);
        this.dragonId = -1;
        this.huskId = -1;
        this.remnantId = -1;
        this.orbId = -1;
        this.threadId = -1;
        this.lightCrystalId = -1;
    }

    // ==================== 构建（区块加载完成后调用） ====================

    /**
     * 生成整套舞台实体（金字塔锚点地表）+ 寒苦监牢墓碑（监牢锚点地表）。
     * 必须在演出区块全部加载后调用一次（{@link #isBuilt()} 幂等）。
     */
    public void build() {
        if (built) {
            return;
        }
        built = true;
        Vec3 a = anchor;
        Vec3 sarcophagus = a.add(fwd.scale(9.0)).add(0, 1.2, 0);
        // v1.8.2：龙改低空盘旋。原 up*8 生成点 + altitude*8 会让龙悬在地表上方 16 格，
        // 画面里根本看不到；现在生成点贴低空，配合下方 startOrbit 的 altitude=1.5，龙脚约 up*4。
        Vec3 orbitCenter = a.add(fwd.scale(16.0)).add(0, 4.0, 0);
        Vec3 landingTarget = a.add(fwd.scale(16.0)).add(0, 1.0, 0);
        // v2.2.8 散点化：尸壳移到台面右前远处（各取真实地表高度、朝向偏转 120°），
        // 宝珠移到左侧地面——不再与遗魂/石棺排成一列、不再紧贴遗魂。
        // 2.3.1（用户定案）：金字塔只留给远古遗魂演示；尸壳等生物放金字塔周边 40 格
        // 以外的沙漠群系（F*34 + R*28 → 距金字塔锚点 ≈44 格），不再挤在金字塔内。
        Vec3 huskXz = a.add(fwd.scale(34.0)).add(right.scale(28.0));
        Vec3 huskPos = new Vec3(huskXz.x, groundY(huskXz), huskXz.z);
        this.huskSurfacePos = huskPos;
        float huskYaw = entryYaw + 120.0F;
        Vec3 orbXz = a.add(fwd.scale(18.0)).add(right.scale(-7.0));
        Vec3 orbPos = new Vec3(orbXz.x, groundY(orbXz) + 0.1, orbXz.z);
        this.orbSurfacePos = orbPos;
        // 预埋点：台面位正下方的深处（远离任何机位），编舞节点才传送上台。
        java.util.function.Function<Vec3, Vec3> held = (p) -> new Vec3(p.x, Math.max(a.y - HELD_DROP,
                level.getMinBuildHeight() + 8), p.z);

        // —— 生成舞台实体（道具/遗魂预埋地下；巨龙在低空生成点）——
        this.dragon = spawnDragon(orbitCenter, landingTarget);
        if (this.dragon instanceof DesertDragonEntity dd) {
            dd.setCastViewer(viewer);   // 远端舞台：粒子定点推送给演出玩家
            dd.setInvulnerable(true);   // v2.2.8：1 点血叙事实体，演出期间绝不能被打死/消失
        }
        setInvisible(this.dragon, true);    // 巨龙是 LivingEntity，invisible 标志生效（渲染器已同步遵守）
        this.lightCrystal = spawnItem(item("etbw2", "light_crystal"), held.apply(sarcophagus), false);
        this.remnant = spawnRemnant(held.apply(new Vec3(landingTarget.x, landingTarget.y + 0.6, landingTarget.z)));
        this.husk = spawnHusk(huskPos, huskYaw);
        setInvisible(this.husk, true);      // 原版 Mob，invisible 标志生效
        this.orb = spawnItem(item("etbw2", "forgetten_gem"), held.apply(orbPos), false);
        // 诅咒之线：build 时预埋于尸壳下方深处，KILL_AT 由尸壳「掉落」上台面（v2.2.8）。
        this.thread = spawnItem(item("etbw2", "cursed_thread"), held.apply(huskPos), false);

        // —— 寒苦监牢彩蛋：监牢锚点地表放置真实墓碑（cataclysm:cursed_tombstone）——
        placeTombstone();

        // —— 写入真实实体 id（供 Plot2CutsceneStartPacket 下发客户端取景）——
        this.dragonId = dragonId();
        this.huskId = huskId();
        this.remnantId = remnantId();
        this.orbId = orbId();
        this.threadId = threadId();
        this.lightCrystalId = lightCrystalId();

        LOGGER.info("[plot2cg][stage] built at {} (dragon={}, husk={}, remnant={}, orb={}, thread={}, crystal={})"
                        + " — scattered husk={}, orb={} (v2.2.8 props pre-held underground)",
                anchor, dragonId(), huskId(), remnantId(), orbId(), threadId(), lightCrystalId(),
                huskPos, orbPos);
    }

    public boolean isBuilt() {
        return built;
    }

    private int dragonId() { return dragon != null ? dragon.getId() : -1; }
    private int huskId() { return husk != null ? husk.getId() : -1; }
    private int remnantId() { return remnant != null ? remnant.getId() : -1; }
    private int orbId() { return orb != null ? orb.getId() : -1; }
    private int threadId() { return thread != null ? thread.getId() : -1; }
    private int lightCrystalId() { return lightCrystal != null ? lightCrystal.getId() : -1; }

    /** 供演出处理器把实体注册进 {@link CinematicRelay} 手动同步。 */
    public void forEachStageEntity(java.util.function.Consumer<Entity> action) {
        for (Entity e : new Entity[]{dragon, husk, remnant, orb, thread, lightCrystal}) {
            if (e != null && e.isAlive()) {
                action.accept(e);
            }
        }
    }

    // ==================== 每 tick 编舞 ====================

    /** 按 {@code Plot2Timeline} 编舞时刻驱动舞台（逐 tick 揭示 / 驱动 / 收杀）。 */
    public void choreograph(double t) {
        // [2] 石棺 + 光之水晶：节点 [2] 起点（13.14s）从预埋处出土显形
        if (!lightRevealed && t >= Plot2Timeline.N1_END) {
            revealAt(lightCrystal, anchor.add(fwd.scale(9.0)).add(0, 1.2, 0));
            lightRevealed = true;
        }

        // [3] 巨龙盘旋（节点 [3] 起点 19.71s 起显形并绕圈）
        if (dragon instanceof DesertDragonEntity dd) {
            if (!dragonRevealed && t >= Plot2Timeline.N2_END) {
                setInvisible(dragon, false);
                dragonRevealed = true;
            }
            if (dragonRevealed && !dragonOrbiting && t < Plot2Timeline.LANDING_AT) {
                // v1.8.2 低空缓慢盘旋：
                //  · 中心 up*2.5 + altitude*1.5 → 龙脚约 up*4（原 up*16 太高，画面里看不到）；
                //  · 半径 5（原 4，放大后的龙有盘旋空间）；
                //  · 角速度 0.02 rad/tick ≈ 16 秒/圈（原 0.22 ≈ 1.4 秒/圈，镜头跟不上、晃晕）。
                dd.startOrbit(anchor.add(fwd.scale(16.0)).add(0, 2.5, 0), 5.0, 1.5, 0.02);
                dragonOrbiting = true;
            }
            // [4] 变异爆发（34.0s 诅咒潮顶点）
            if (dragonRevealed && !curseBurst && t >= Plot2Timeline.TRANSFORM_AT && t < Plot2Timeline.LANDING_AT) {
                dd.burstCurseParticles();
                curseBurst = true;
            }
            // [5] 巨龙降落沉睡（节点 [5] 起点 37.96s）
            if (dragonRevealed && !dragonLanding && t >= Plot2Timeline.LANDING_AT) {
                dd.startLanding(anchor.add(fwd.scale(16.0)).add(0, 1.0, 0), 0.55);
                dd.setNarrative(0.5F, 1.0F, 1.0F);
                dragonLanding = true;
            }
        }

        // [6]/[7] 黑屏转入遗魂空间（节点 [7] 起点 59.90s）：巨龙坍缩 → 远古遗魂 转化显形。
        // v2.2.8（用户定案）：远古遗魂不再是"一开始就摆在那"的独立布景——它由沉睡的巨龙
        // 转化而来：灵魄爆发 → 巨龙移除 → 遗魂在巨龙沉睡处显形。
        if (!remnantRevealed && t >= Plot2Timeline.N6_END) {
            transformDragonToRemnant();
            remnantRevealed = true;
        }

        // [8] 尸壳（节点 [8] 起点 70.85s 显形；散点站位，远离遗魂）
        if (!huskRevealed && t >= Plot2Timeline.N7_END) {
            setInvisible(husk, false);
            huskRevealed = true;
        }

        // [8] 击杀尸壳 → 诅咒之线（72.20s；演出镜头拍摄，玩家本体不参与）。
        // v2.2.8（用户定案）：诅咒之线由尸壳被击杀时**自然掉落**——从尸壳位置带初速坠地，
        // 不再提前把掉落物摆在空中。
        if (huskRevealed && !huskKilled && t >= Plot2Timeline.KILL_AT) {
            if (husk != null && husk.isAlive()) {
                huskBurstParticles(husk.position());
                husk.discard();
            }
            huskKilled = true;
            dropThreadFromHusk();
        }

        // [10] 发掘遗忘宝珠（节点 [10] 起点 81.80s 出土显形；散点站位）
        if (!orbRevealed && t >= Plot2Timeline.ORB_AT) {
            revealAt(orb, orbSurfacePos);
            digParticles(orbSurfacePos);
            orbRevealed = true;
        }
    }

    // ==================== v2.2.8 转化 / 出土 / 掉落 ====================

    /** 巨龙 → 远古遗魂 转化显形：灵魄爆发 + 巨龙移除 + 遗魂在沉睡处显形。 */
    private void transformDragonToRemnant() {
        Vec3 from = (dragon != null && dragon.isAlive())
                ? dragon.position()
                : anchor.add(fwd.scale(16.0)).add(0, 1.0, 0);   // 龙缺失时退化为降落点直接显形
        soulBurstParticles(from);
        discard(dragon);
        if (remnant != null && remnant.isAlive()) {
            remnant.moveTo(from.x, from.y + 0.4, from.z, remnant.getYRot(), 0.0F);
            setInvisible(remnant, false);
        }
        LOGGER.info("[plot2cg][stage] dragon transformed into ancient remnant at {}", from);
    }

    /** 诅咒之线自然掉落：从尸壳位置带初速坠地（重力开启），落地即台面。 */
    private void dropThreadFromHusk() {
        if (thread == null || !thread.isAlive() || huskSurfacePos == null) {
            return;
        }
        Vec3 from = huskSurfacePos.add(0, 1.0, 0);
        thread.moveTo(from.x, from.y, from.z, 0.0F, 0.0F);
        thread.setNoGravity(false);   // 开启重力：像真实掉落物一样坠地
        thread.setDeltaMovement((level.random.nextDouble() - 0.5) * 0.12, 0.18,
                (level.random.nextDouble() - 0.5) * 0.12);
        LOGGER.info("[plot2cg][stage] cursed thread dropped from husk at {}", from);
    }

    /** 预埋实体出土显形：传送到台面位。 */
    private void revealAt(@Nullable Entity e, @Nullable Vec3 target) {
        if (e == null || !e.isAlive() || target == null) {
            return;
        }
        e.moveTo(target.x, target.y, target.z, e.getYRot(), 0.0F);
        setInvisible(e, false);
    }

    /** 遗魂转化灵魄爆发（定点推送，远端舞台可见）。 */
    private void soulBurstParticles(Vec3 p) {
        try {
            level.sendParticles(viewer, ParticleTypes.SOUL, false, p.x, p.y + 1.5, p.z,
                    80, 1.2, 1.8, 1.2, 0.06);
            level.sendParticles(viewer, ParticleTypes.PORTAL, false, p.x, p.y + 1.2, p.z,
                    60, 1.0, 1.5, 1.0, 0.25);
            var dust = new net.minecraft.core.particles.DustParticleOptions(
                    new org.joml.Vector3f(0.30F, 0.05F, 0.55F), 1.6F);
            level.sendParticles(viewer, dust, false, p.x, p.y + 1.0, p.z, 50, 1.0, 1.2, 1.0, 0.08);
        } catch (Throwable ignored) {
        }
    }

    /** 宝珠发掘出土尘土（定点推送）。 */
    private void digParticles(@Nullable Vec3 p) {
        if (p == null) {
            return;
        }
        try {
            level.sendParticles(viewer, ParticleTypes.CLOUD, false, p.x, p.y + 0.3, p.z,
                    24, 0.4, 0.2, 0.4, 0.02);
            var dust = new net.minecraft.core.particles.DustParticleOptions(
                    new org.joml.Vector3f(0.62F, 0.44F, 0.20F), 1.2F);
            level.sendParticles(viewer, dust, false, p.x, p.y + 0.2, p.z, 30, 0.5, 0.25, 0.5, 0.05);
        } catch (Throwable ignored) {
        }
    }

    /** 锚点旁散点的真实地表高度（build 时区块已加载；异常退回锚点高度）。 */
    private double groundY(Vec3 xz) {
        try {
            int y = level.getHeight(Heightmap.Types.WORLD_SURFACE,
                    (int) Math.floor(xz.x), (int) Math.floor(xz.z));
            if (y > level.getMinBuildHeight()) {
                return y + 0.05;
            }
        } catch (Throwable ignored) {
        }
        return anchor.y;
    }

    // ==================== 布置就绪 ====================

    /**
     * 布置是否完成：{@link #build()} 已执行且全部必需舞台实体生成存活。
     * （区块加载由 {@code CinematicRelay.chunksLoaded()} 判定，处理器组合二者作为开播门控。）
     */
    public boolean isReady() {
        if (!built) {
            return false;
        }
        return dragonId() >= 0 && huskId() >= 0 && remnantId() >= 0
                && orbId() >= 0 && threadId() >= 0 && lightCrystalId() >= 0;
    }

    // ==================== 收尾：回收舞台 ====================

    /** 演出结束：回收全部舞台实体 + 移除临时墓碑（区块释放由 CinematicRelay 负责）。 */
    public void restore() {
        discard(dragon);
        discard(husk);
        discard(remnant);
        discard(orb);
        discard(thread);
        discard(lightCrystal);
        if (tombstonePos != null) {
            try {
                level.removeBlock(tombstonePos, false);
            } catch (Throwable ignored) {
            }
            tombstonePos = null;
        }
    }

    // ==================== 实体生成助手 ====================

    private Entity spawnDragon(Vec3 orbitCenter, Vec3 landingTarget) {        try {
            DesertDragonEntity e = ModEntities.DESERT_DRAGON.get().create(level);
            if (e == null) {
                return null;
            }
            e.moveTo(orbitCenter.x, orbitCenter.y, orbitCenter.z,
                    (float) (Math.atan2(fwd.x, fwd.z) * 180 / Math.PI), 0);
            level.addFreshEntity(e);
            return e;
        } catch (Throwable t) {
            LOGGER.warn("[plot2cg][stage] dragon spawn failed: {}", t.toString());
            return null;
        }
    }    private Entity spawnRemnant(Vec3 pos) {
        try {
            EntityType<?> type = ForgeRegistries.ENTITY_TYPES.getValue(
                    new ResourceLocation("cataclysm", "ancient_remnant"));
            if (type == null) {
                LOGGER.warn("[plot2cg][stage] cataclysm:ancient_remnant not found — skipping remnant");
                return null;
            }
            Entity e = type.create(level);
            if (e == null) {
                return null;
            }
            e.moveTo(pos.x, pos.y, pos.z, 0, 0);
            if (e instanceof net.minecraft.world.entity.Mob mob) {
                mob.setNoAi(true);
                mob.setNoGravity(true);
                mob.setInvulnerable(true);
                mob.setPersistenceRequired();
            }
            // plot2 的远古遗魂只是过场舞台布景，不是真实 BOSS 战。预置「已宣布」标记，
            // 让 etbw2_boss_dialogs 的 EntityJoinLevelEvent 跳过这条实体的入场台词，
            // 否则它会用 etbw2_boss_dialogue 在 actionbar +4.8% 处显示，与剧情字幕层完全重叠。
            e.getPersistentData().putBoolean("etbw2bd_announced", true);
            level.addFreshEntity(e);
            return e;
        } catch (Throwable t) {
            LOGGER.warn("[plot2cg][stage] remnant spawn failed: {}", t.toString());
            return null;
        }
    }

    private Entity spawnHusk(Vec3 pos, float yaw) {
        try {
            Husk e = EntityType.HUSK.create(level);
            if (e == null) {
                return null;
            }
            e.moveTo(pos.x, pos.y, pos.z, yaw, 0);
            e.setNoAi(true);
            e.setNoGravity(true);
            e.setInvulnerable(true);
            e.setHealth(e.getMaxHealth());
            e.setPersistenceRequired();
            level.addFreshEntity(e);
            return e;
        } catch (Throwable t) {
            LOGGER.warn("[plot2cg][stage] husk spawn failed: {}", t.toString());
            return null;
        }
    }

    private Entity spawnItem(Item item, Vec3 pos, boolean invisible) {
        if (item == null || item == Items.AIR) {
            return null;
        }
        try {
            ItemEntity e = new ItemEntity(level, pos.x, pos.y, pos.z, new ItemStack(item));
            e.setNoGravity(true);
            e.setPickUpDelay(32767);
            e.setUnlimitedLifetime();
            e.setInvisible(invisible);
            level.addFreshEntity(e);
            return e;
        } catch (Throwable t) {
            LOGGER.warn("[plot2cg][stage] item spawn failed: {}", t.toString());
            return null;
        }
    }

    /** 寒苦监牢彩蛋墓碑（真实方块；cataclysm 缺失则优雅跳过）。 */
    private void placeTombstone() {
        try {
            Block tomb = ForgeRegistries.BLOCKS.getValue(CURSED_TOMBSTONE);
            if (tomb == null || tomb == Blocks.AIR) {
                LOGGER.info("[plot2cg][stage] cataclysm:cursed_tombstone unavailable — tombstone skipped");
                return;
            }
            int x = (int) Math.floor(prisonAnchor.x);
            int z = (int) Math.floor(prisonAnchor.z);
            int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
            BlockPos pos = new BlockPos(x, y, z);
            if (level.setBlock(pos, tomb.defaultBlockState(), 3)) {
                this.tombstonePos = pos;
                LOGGER.info("[plot2cg][stage] cursed tombstone placed at {} (frosted prison easter egg)", pos);
            }
        } catch (Throwable t) {
            LOGGER.warn("[plot2cg][stage] tombstone place failed: {}", t.toString());
        }
    }

    /** 尸壳被「无形之手」击杀的诅咒粒子（定点推送给演出玩家，保证远端可见）。 */
    private void huskBurstParticles(Vec3 p) {
        try {
            var dust = new net.minecraft.core.particles.DustParticleOptions(
                    new org.joml.Vector3f(0.30F, 0.05F, 0.55F), 1.5F);
            level.sendParticles(viewer, dust, false, p.x, p.y + 1.0, p.z, 60, 0.8, 0.8, 0.8, 0.08);
            level.sendParticles(viewer, ParticleTypes.SOUL, false, p.x, p.y + 1.2, p.z, 20, 0.6, 0.8, 0.6, 0.05);
        } catch (Throwable ignored) {
        }
    }

    // ==================== 小工具 ====================

    private static Item item(String ns, String id) {
        Item it = ForgeRegistries.ITEMS.getValue(new ResourceLocation(ns, id));
        if (it == null || it == Items.AIR) {
            LOGGER.warn("[plot2cg][stage] item {}/{} not registered (KubeJS script missing?) — using fallback", ns, id);
            return Items.NETHER_STAR;
        }
        return it;
    }

    private static void setInvisible(Entity e, boolean invisible) {
        if (e != null && e.isAlive()) {
            e.setInvisible(invisible);
        }
    }

    private static void discard(@Nullable Entity e) {
        if (e != null && e.isAlive()) {
            try {
                e.discard();
            } catch (Throwable ignored) {
            }
        }
    }
}
