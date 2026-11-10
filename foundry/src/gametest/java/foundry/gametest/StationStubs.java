package foundry.gametest;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * Stands in for the owner mods' admin commands that the station blocks run, so the gametests run the real content's
 * commands without Charter, Charter Currency or Fortune:
 * charter admin terminal add|remove x y z, charter admin guild board add|remove x y z,
 * fortune admin machine add|remove x y z, chartercurrency bank add x y z player | remove x y z, and
 * chartercurrency mint bind|unbind x y z. Each records what it was asked as "label add|remove x, y, z"; add
 * refuses a spot that is already listed, as the real ones do.
 */
public final class StationStubs implements ModInitializer {
    static final Set<BlockPos> LISTED = ConcurrentHashMap.newKeySet();
    static final List<String> CALLS = new CopyOnWriteArrayList<>();

    @Override
    public void onInitialize() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, env) -> {
            dispatcher.register(Commands.literal("charter").then(Commands.literal("admin")
                    .then(pair(Commands.literal("terminal"), "charter terminal", "add", "remove", false))
                    .then(Commands.literal("guild").then(pair(Commands.literal("board"), "charter guild board", "add", "remove", false)))));
            dispatcher.register(Commands.literal("fortune").then(Commands.literal("admin")
                    .then(pair(Commands.literal("machine"), "fortune machine", "add", "remove", false))));
            dispatcher.register(Commands.literal("chartercurrency")
                    .then(pair(Commands.literal("bank"), "currency bank", "add", "remove", true))
                    .then(pair(Commands.literal("mint"), "currency mint", "bind", "unbind", false)));
        });
    }

    /** {@code <node> <add> x y z [player]} and {@code <node> <remove> x y z}. */
    private static LiteralArgumentBuilder<CommandSourceStack> pair(LiteralArgumentBuilder<CommandSourceStack> node, String label,
            String add, String remove, boolean addTakesPlayer) {
        ArgumentBuilder<CommandSourceStack, ?> adding = addTakesPlayer
                ? xyz(Commands.argument("player", StringArgumentType.word()).executes(ctx -> run(ctx, label + " add", true)))
                : xyzRun(label + " add", true);
        return node.then(Commands.literal(add).then(adding)).then(Commands.literal(remove).then(xyzRun(label + " remove", false)));
    }

    private static ArgumentBuilder<CommandSourceStack, ?> xyzRun(String name, boolean add) {
        return Commands.argument("x", IntegerArgumentType.integer()).then(Commands.argument("y", IntegerArgumentType.integer())
                .then(Commands.argument("z", IntegerArgumentType.integer()).executes(ctx -> run(ctx, name, add))));
    }

    private static ArgumentBuilder<CommandSourceStack, ?> xyz(ArgumentBuilder<CommandSourceStack, ?> then) {
        return Commands.argument("x", IntegerArgumentType.integer()).then(Commands.argument("y", IntegerArgumentType.integer())
                .then(Commands.argument("z", IntegerArgumentType.integer()).then(then)));
    }

    private static int run(CommandContext<CommandSourceStack> ctx, String name, boolean add) {
        BlockPos pos = new BlockPos(IntegerArgumentType.getInteger(ctx, "x"), IntegerArgumentType.getInteger(ctx, "y"),
                IntegerArgumentType.getInteger(ctx, "z"));
        CALLS.add(name + " " + pos.toShortString());
        boolean ok = add ? LISTED.add(pos) : LISTED.remove(pos);
        if (!ok) {
            ctx.getSource().sendFailure(Component.literal("That spot is " + (add ? "taken." : "not listed.")));
            return 0;
        }
        return 1;
    }
}
