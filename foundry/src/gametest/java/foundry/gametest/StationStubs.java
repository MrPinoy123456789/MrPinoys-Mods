package foundry.gametest;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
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
 * Stands in for the Charter and Fortune admin commands that the station blocks run (charter admin terminal add|remove
 * x y z, fortune admin machine add|remove x y z), so the gametests run the real content's commands without those mods.
 * Each records what it was asked; add refuses a spot that is already listed, as the real ones do.
 */
public final class StationStubs implements ModInitializer {
    static final Set<BlockPos> LISTED = ConcurrentHashMap.newKeySet();
    static final List<String> CALLS = new CopyOnWriteArrayList<>();

    @Override
    public void onInitialize() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, env) -> {
            dispatcher.register(stub("charter", "terminal"));
            dispatcher.register(stub("fortune", "machine"));
        });
    }

    private static LiteralArgumentBuilder<CommandSourceStack> stub(String mod, String kind) {
        return Commands.literal(mod).then(Commands.literal("admin").then(Commands.literal(kind)
                .then(Commands.literal("add").then(xyz(mod + " " + kind + " add", true)))
                .then(Commands.literal("remove").then(xyz(mod + " " + kind + " remove", false)))));
    }

    private static ArgumentBuilder<CommandSourceStack, ?> xyz(String name, boolean add) {
        return Commands.argument("x", IntegerArgumentType.integer()).then(Commands.argument("y", IntegerArgumentType.integer())
                .then(Commands.argument("z", IntegerArgumentType.integer()).executes(ctx -> {
                    BlockPos pos = new BlockPos(IntegerArgumentType.getInteger(ctx, "x"), IntegerArgumentType.getInteger(ctx, "y"),
                            IntegerArgumentType.getInteger(ctx, "z"));
                    CALLS.add(name + " " + pos.toShortString());
                    boolean ok = add ? LISTED.add(pos) : LISTED.remove(pos);
                    if (!ok) {
                        ctx.getSource().sendFailure(Component.literal("That spot is " + (add ? "taken." : "not listed.")));
                        return 0;
                    }
                    return 1;
                })));
    }
}
