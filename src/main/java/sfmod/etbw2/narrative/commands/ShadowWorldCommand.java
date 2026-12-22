package sfmod.etbw2.narrative.commands;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import sfmod.etbw2.narrative.server.ShadowWorldServer;

/**
 * 2.2.8_pre18：「不传送玩家 · 热渲染」P1 技术验证命令。
 *
 * <pre>
 * /shadowworld &lt;dim&gt; &lt;x&gt; &lt;y&gt; &lt;z&gt; [durationSec] [radiusChunks]
 * </pre>
 *
 * <p>玩家原地不动，客户端直接渲染目标维度 {@code <dim>} 以 {@code (x,y,z)} 为中心的
 * {@code radiusChunks}×{@code radiusChunks} 区块（环绕运镜 {@code durationSec} 秒）。
 * 例：{@code /shadowworld cataclysm:shadow_forest 128 70 -1024 30 6}</p>
 */
@Mod.EventBusSubscriber(modid = "etbw2_narrative", bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ShadowWorldCommand {

    private ShadowWorldCommand() {
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("shadowworld")
                .requires(cs -> cs.hasPermission(2))
                .then(Commands.argument("dim", StringArgumentType.string())
                        .then(Commands.argument("x", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg())
                                .then(Commands.argument("y", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg())
                                        .then(Commands.argument("z", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg())
                                                .executes(ShadowWorldCommand::run)
                                                .then(Commands.argument("durationSec", IntegerArgumentType.integer(5))
                                                        .executes(ctx -> runWith(ctx, IntegerArgumentType.getInteger(ctx, "durationSec"), 6))
                                                        .then(Commands.argument("radiusChunks", IntegerArgumentType.integer(3, 16))
                                                                .executes(ctx -> runWith(ctx,
                                                                        IntegerArgumentType.getInteger(ctx, "durationSec"),
                                                                        IntegerArgumentType.getInteger(ctx, "radiusChunks")))))))));
        event.getDispatcher().register(root);
    }

    private static int run(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        return runWith(ctx, 30, 6);
    }

    private static int runWith(CommandContext<CommandSourceStack> ctx, int durationSec, int radiusChunks)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayerOrException();
        String dimRaw = StringArgumentType.getString(ctx, "dim");
        ResourceLocation dim = ResourceLocation.tryParse(dimRaw);
        if (dim == null) {
            source.sendFailure(Component.literal("[shadoww] invalid dimension id: " + dimRaw));
            return 0;
        }
        double x = com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(ctx, "x");
        double y = com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(ctx, "y");
        double z = com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(ctx, "z");
        ShadowWorldServer.start(player, dim, x, y, z, durationSec, radiusChunks);
        return 1;
    }
}
