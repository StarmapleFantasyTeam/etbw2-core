package sfmod.etbw2_core.event;

import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import sfmod.etbw2_core.ShadowLoom;

import java.awt.Color;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * 生日固定彩蛋（每年 12-20 ~ 12-22 生效，作者：星辰之枫）。
 *
 * <p>每位玩家登录世界时：屏幕中心显示「星辰之枫生日快乐」，并在其周围随机燃放 6 轮烟花。
 * 每轮间隔随机 14~30 tick，每轮在玩家坐标半径 10~20 格内随机位置燃放 2~4 枚随机外观烟花，
 * 烟花升空保持约 1 秒（20 tick）后起爆。</p>
 *
 * <p>纯服务端逻辑（{@link ServerPlayer} + {@link ServerLevel#addFreshEntity}），
 * 标题通过原生 S→C 包下发，单机（集成服务器）与专用服务器均适用。</p>
 */
@Mod.EventBusSubscriber(modid = ShadowLoom.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class BirthdayEasterEggHandler {

    /** 生日祝福主标题 */
    private static final Component BIRTHDAY_TITLE = Component.literal("星辰之枫生日快乐")
            .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD);
    /** 副标题（用专门的 Subtitle 包，不会覆盖主标题） */
    private static final Component BIRTHDAY_SUBTITLE = Component.literal("Happy Birthday, Starmaple!")
            .withStyle(ChatFormatting.LIGHT_PURPLE);

    /** 彩蛋窗口：12 月 20 ~ 22 日（含），每年重复 */
    private static final int MONTH = 12;
    private static final int DAY_START = 20;
    private static final int DAY_END = 22;

    /** 燃放总轮数 */
    private static final int TOTAL_ROUNDS = 6;
    /** 每轮之间的随机 tick 区间 [14, 30] */
    private static final int TICK_MIN = 14;
    private static final int TICK_MAX = 30;
    /** 半径区间 [10, 20] 格 */
    private static final double RADIUS_MIN = 10.0;
    private static final double RADIUS_MAX = 20.0;
    /** 每轮烟花数量区间 [2, 4] */
    private static final int FIREWORKS_MIN = 2;
    private static final int FIREWORKS_MAX = 4;
    /** 烟花飞行 tick：构造函数 lifetime = 1 + Flight，故 Flight=19 → 20 tick = 1 秒后起爆 */
    private static final int FLIGHT_TICKS = 19;

    private static final Random RNG = new Random();

    /** 一位玩家的一轮烟花会话 */
    private static final class EggSession {
        final ServerPlayer player;
        int roundsLeft;
        long nextFireTick;

        EggSession(ServerPlayer player, long nextFireTick) {
            this.player = player;
            this.roundsLeft = TOTAL_ROUNDS;
            this.nextFireTick = nextFireTick;
        }
    }

    /** 活跃会话（服务端单线程访问，普通 ArrayList 即可） */
    private static final List<EggSession> SESSIONS = new ArrayList<>();

    private BirthdayEasterEggHandler() {
    }

    /** 判断当前服务端本地日期是否落在生日彩蛋窗口内 */
    private static boolean isBirthdayWindow() {
        LocalDate now = LocalDate.now();
        return now.getMonthValue() == MONTH
                && now.getDayOfMonth() >= DAY_START
                && now.getDayOfMonth() <= DAY_END;
    }

    private static int randomBetween(int min, int max) {
        return min + RNG.nextInt(max - min + 1);
    }

    private static double randomBetween(double min, double max) {
        return min + RNG.nextDouble() * (max - min);
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return; // 仅服务端逻辑
        }
        if (!isBirthdayWindow()) {
            return;
        }

        // 屏幕中心横幅（原生 S→C 包，无需自定义网络通道）
        player.connection.send(new ClientboundSetTitlesAnimationPacket(10, 70, 15));
        player.connection.send(new ClientboundSetTitleTextPacket(BIRTHDAY_TITLE));
        player.connection.send(new ClientboundSetSubtitleTextPacket(BIRTHDAY_SUBTITLE));

        // 安排第一轮：登录后间隔随机 tick 开始
        long nowTick = player.level().getGameTime();
        long firstTick = nowTick + randomBetween(TICK_MIN, TICK_MAX);
        SESSIONS.add(new EggSession(player, firstTick));

        ShadowLoom.LOGGER.info("[ETBW2] 生日彩蛋已为玩家 {} 安排 {} 轮烟花",
                player.getGameProfile().getName(), TOTAL_ROUNDS);
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (SESSIONS.isEmpty()) {
            return;
        }

        Iterator<EggSession> it = SESSIONS.iterator();
        while (it.hasNext()) {
            EggSession session = it.next();
            ServerPlayer player = session.player;

            // 玩家退出/维度异常：清理会话（在线判断：实体未移除且仍在服务器玩家列表中）
            ServerPlayer online = player.server.getPlayerList().getPlayer(player.getUUID());
            if (player.isRemoved() || online == null || online != player) {
                it.remove();
                continue;
            }

            long nowTick = player.level().getGameTime();
            if (nowTick < session.nextFireTick) {
                continue;
            }

            fireRound(player);
            session.roundsLeft--;
            if (session.roundsLeft <= 0) {
                it.remove();
            } else {
                session.nextFireTick = nowTick + randomBetween(TICK_MIN, TICK_MAX);
            }
        }
    }

    /** 燃放一轮：半径 10~20 格随机位置，2~4 枚随机外观烟花 */
    private static void fireRound(ServerPlayer player) {
        ServerLevel level = (ServerLevel) player.level();
        int count = randomBetween(FIREWORKS_MIN, FIREWORKS_MAX);

        for (int i = 0; i < count; i++) {
            double angle = RNG.nextDouble() * Math.PI * 2.0;
            double radius = randomBetween(RADIUS_MIN, RADIUS_MAX);
            double x = player.getX() + Math.cos(angle) * radius;
            double z = player.getZ() + Math.sin(angle) * radius;

            // 关键修复：发射点必须高于该 (x,z) 的实际地面，而不是玩家脚底高度。
            // 半径 10~20 格内地形可能比玩家高（山坡/建筑），若以玩家脚底 Y 生成，
            // 火箭会嵌进方块内部瞬间撞地爆炸、颜色粒子被方块遮住 → 表现为"哑烟花/无颜色"。
            int blockX = net.minecraft.util.Mth.floor(x);
            int blockZ = net.minecraft.util.Mth.floor(z);
            int groundY = level.getHeight(Heightmap.Types.MOTION_BLOCKING, blockX, blockZ);
            double y = Math.max(groundY + 2.0, player.getY() + 1.0);

            ItemStack rocket = createRandomFirework();
            FireworkRocketEntity entity = new FireworkRocketEntity(level, x, y, z, rocket);
            level.addFreshEntity(entity);
        }
    }

    /** 生成一枚随机外观的烟花火箭 */
    private static ItemStack createRandomFirework() {
        ItemStack stack = new ItemStack(Items.FIREWORK_ROCKET);
        CompoundTag root = stack.getOrCreateTag();

        CompoundTag fireworks = new CompoundTag();
        // 飞行时间：实体 lifetime = 1 + Flight = 20 tick = 1 秒后起爆
        fireworks.putByte("Flight", (byte) FLIGHT_TICKS);
        ListTag explosions = new ListTag();

        // 每枚烟花随机 1~3 层爆炸效果
        int layers = randomBetween(1, 3);
        for (int i = 0; i < layers; i++) {
            CompoundTag ex = new CompoundTag();
            // 爆炸类型 0=球 1=星 2=爬行者 3=爆裂 4=烟花 5=随机
            ex.putInt("Type", randomBetween(0, 5));
            ex.putBoolean("Flicker", RNG.nextBoolean());
            ex.putBoolean("Trail", RNG.nextBoolean());

            // 用 HSB 生成鲜艳色：色相随机、饱和度与亮度固定在高位，避免纯随机 RGB
            // 生成接近黑的暗色（旧算法 RNG.nextInt(0xFFFFFF) 常出 0x000101 之类，看着像"没颜色"）。
            int color = vividColor();
            ex.putIntArray("Colors", new int[]{color});
            // 随机淡出色（50% 概率加一层，同样保证鲜艳）
            if (RNG.nextBoolean()) {
                ex.putIntArray("FadeColors", new int[]{vividColor()});
            }
            explosions.add(ex);
        }

        fireworks.put("Explosions", explosions);
        root.put("Fireworks", fireworks);
        return stack;
    }

    /** 生成一枚鲜艳烟花色：色相随机，饱和度 0.75~1.0、亮度 0.9~1.0，杜绝暗色/近黑。 */
    private static int vividColor() {
        float hue = RNG.nextFloat();
        float saturation = 0.75F + RNG.nextFloat() * 0.25F;
        float brightness = 0.9F + RNG.nextFloat() * 0.1F;
        return Color.HSBtoRGB(hue, saturation, brightness) & 0xFFFFFF;
    }
}
