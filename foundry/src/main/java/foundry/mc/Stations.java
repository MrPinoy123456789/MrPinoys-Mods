package foundry.mc;

import foundry.core.Station;
import java.util.Map;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Runs a station's commands (foundry.core.Station) for the owning mod, as the server, at the block. What the command
 * says goes to the player who placed or clicked, so an owner's own refusal ("Banks go on your kingdom's land") reaches
 * them. Foundry never names an owner mod.
 */
public final class Stations {
    private Stations() {}

    /**
     * Stations a player is breaking, already unregistered by the early break listener (so an owner that guards its
     * registered blocks, as Fortune does, lets the break go ahead and the station drops its own item). The block's
     * removal then skips on_break, and a break another mod cancels registers it again.
     */
    private static final java.util.Set<String> RELEASED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private static String key(net.minecraft.world.level.Level level, BlockPos pos) {
        return level.dimension().identifier() + " " + pos.asLong();
    }

    /** True once, when this station's removal was announced by the break listener already. */
    static boolean released(net.minecraft.world.level.Level level, BlockPos pos) {
        return RELEASED.remove(key(level, pos));
    }

    /** Runs a station's on_break ahead of every other mod's break check, and on_place again if the break is refused. */
    static void register() {
        Identifier phase = Identifier.fromNamespaceAndPath("foundry", "stations");
        var before = net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents.BEFORE;
        before.addPhaseOrdering(phase, net.fabricmc.fabric.api.event.Event.DEFAULT_PHASE);
        before.register(phase, (level, player, pos, state, blockEntity) -> {
            if (level instanceof ServerLevel server && state.getBlock() instanceof FurnitureBlock block
                    && block.definition().station() != null && !block.definition().station().onBreak().isEmpty()) {
                run(server, block.definition().station().onBreak(), pos, state.getValue(FurnitureBlock.FACING), null);
                RELEASED.add(key(level, pos));
            }
            return true;
        });
        net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents.CANCELED.register((level, player, pos, state, blockEntity) -> {
            if (level instanceof ServerLevel server && state.getBlock() instanceof FurnitureBlock block
                    && block.definition().station() != null && RELEASED.remove(key(level, pos))) {
                run(server, block.definition().station().onPlace(), pos, state.getValue(FurnitureBlock.FACING),
                        player instanceof ServerPlayer sp ? sp : null);
            }
        });
    }

    /**
     * Turns the vanilla station at {@code pos} (a lectern terminal, a vault Bank) into its station block, facing the same
     * way, and keeps the owner's registration (the spot does not move; on_swap tells an owner that remembers the block).
     * {@code id} picks the station when more than one swaps from that block (a lectern: the desk or the Guild board).
     * Returns null when swapped, or the reason it was not.
     */
    public static String swap(ServerPlayer player, BlockPos pos, String id) {
        ServerLevel level = player.level();
        BlockState old = level.getBlockState(pos);
        String from = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(old.getBlock()).toString();
        java.util.List<FurnitureBlock> fits = new java.util.ArrayList<>();
        for (FurnitureBlock b : Furniture.all().values()) {
            var st = b.definition().station();
            if (st == null || !st.swapFrom().equals(from)) continue;
            if (id == null || b.definition().id().toString().equals(id)) fits.add(b);
        }
        if (fits.isEmpty()) return id == null ? "No station swaps from " + from + "." : id + " does not swap from " + from + ".";
        if (fits.size() > 1) {
            return "Say which: " + String.join(", ", fits.stream().map(b -> b.definition().id().toString()).sorted().toList()) + ".";
        }
        FurnitureBlock block = fits.get(0);
        Station st = block.definition().station();
        if (old.getBlock() instanceof net.minecraft.world.level.block.LecternBlock && old.getValue(net.minecraft.world.level.block.LecternBlock.HAS_BOOK)) {
            return "Take the book off the lectern first.";
        }
        Direction facing = old.hasProperty(net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING)
                ? old.getValue(net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING) : player.getDirection().getOpposite();
        if (!st.swapCheck().isEmpty()) {
            Integer answer = result(level, st.swapCheck(), pos, facing, player);
            if (answer == null || !st.swapAllowed(answer)) return "Its mod says this one stays as it is.";
        }
        BlockState now = block.defaultBlockState().setValue(FurnitureBlock.FACING, facing);
        level.setBlock(pos, now, 3);
        if (!run(level, st.onSwap(), pos, facing, player)) {
            quietly(() -> level.setBlock(pos, old, 3));
            return "Its mod would not take the new block, so it was put back.";
        }
        return null;
    }

    /** Turns a swapped station block back into its vanilla block, keeping the registration. Null when done, or why not. */
    public static String unswap(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.level();
        BlockState now = level.getBlockState(pos);
        if (!(now.getBlock() instanceof FurnitureBlock block) || block.definition().station() == null
                || !block.definition().station().swappable()) {
            return "That is not a station block that swaps back.";
        }
        Station st = block.definition().station();
        Direction facing = now.getValue(FurnitureBlock.FACING);
        BlockState old = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(Identifier.parse(st.swapFrom())).defaultBlockState();
        if (old.hasProperty(net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING)) {
            old = old.setValue(net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING, facing);
        }
        BlockState back = old;
        quietly(() -> level.setBlock(pos, back, 3));
        if (!run(level, st.onSwap(), pos, facing, player)) {
            level.setBlock(pos, now, 3);
            return "Its mod would not take the old block, so it was put back.";
        }
        return null;
    }

    /** Set while Foundry itself takes a station block away (a refused placement), so its on_break is not run. */
    private static boolean quiet;

    /** Runs {@code body} with on_break switched off for the blocks it removes. */
    static void quietly(Runnable body) {
        boolean was = quiet;
        quiet = true;
        try {
            body.run();
        } finally {
            quiet = was;
        }
    }

    static boolean quiet() {
        return quiet;
    }

    /** True when the player may place stations of this kind: anyone for "*", else holds its node, or is an op. */
    static boolean mayPlace(ServerPlayer player, Station station) {
        return station.anyonePlaces() || holds(player, station.placePermission());
    }

    /** True when the player may break this kind of station: anyone for "*" (land protection decides), else holds its node, or is an op. */
    static boolean mayBreak(ServerPlayer player, Station station) {
        return station.anyoneBreaks() || holds(player, station.breakPermission());
    }

    private static boolean holds(ServerPlayer player, String node) {
        return ((net.fabricmc.fabric.api.permission.v1.PermissionContextOwner) player)
                .checkPermission(Identifier.parse(node), net.minecraft.server.permissions.PermissionLevel.GAMEMASTERS);
    }

    /**
     * Runs one station command. True when it succeeded with a result above zero, or when the server queued it to run
     * later (inside another command), which cannot be judged here. An empty template is a success.
     */
    static boolean run(ServerLevel level, String template, BlockPos pos, Direction facing, ServerPlayer player) {
        Integer value = result(level, template, pos, facing, player);
        return value == null || value > 0;
    }

    /**
     * Runs one station command and gives its result: the command's value on success, 0 on failure, or null when the
     * server queued it to run later (inside another command), so no result is known. An empty template gives 1.
     */
    static Integer result(ServerLevel level, String template, BlockPos pos, Direction facing, ServerPlayer player) {
        if (template == null || template.isBlank()) return 1;
        String command = Station.fill(template, Map.of(
                "x", Integer.toString(pos.getX()), "y", Integer.toString(pos.getY()), "z", Integer.toString(pos.getZ()),
                "dim", level.dimension().identifier().toString(),
                "facing", facing == null ? "north" : facing.getSerializedName(),
                "player", player == null ? "" : player.getGameProfile().name(),
                "uuid", player == null ? "" : player.getUUID().toString()));
        int[] result = {0, 0};   // ran, value (0 on a failure)
        CommandSourceStack source = level.getServer().createCommandSourceStack()
                .withLevel(level)
                .withPosition(Vec3.atCenterOf(pos))
                .withCallback((success, value) -> {
                    result[0] = 1;
                    result[1] = success ? value : 0;
                });
        if (player != null) source = source.withSource(new ToPlayer(player));
        else source = source.withSuppressedOutput();
        // a template that does not parse (a bad argument, a missing mod) is a fault in the content, not the player's: log
        // it and tell them plainly, rather than showing them the raw command error
        var commands = level.getServer().getCommands();
        var parsed = commands.getDispatcher().parse(command, source);
        var problem = net.minecraft.commands.Commands.getParseException(parsed);
        if (problem != null) {
            FoundryMod.LOG.info("Foundry: station command does not parse at {}: {} ({})", pos.toShortString(), command,
                    problem.getMessage());
            if (player != null) player.sendSystemMessage(Component.literal(BROKEN), true);
            return 0;
        }
        commands.performCommand(parsed, command);
        if (result[0] == 0) {
            FoundryMod.LOG.debug("Foundry: station command queued, taken as done: {}", command);
            return null;
        }
        if (result[1] <= 0) FoundryMod.LOG.info("Foundry: station command refused at {}: {}", pos.toShortString(), command);
        return result[1];
    }

    /** What a player is told when a station's command is broken (the content's fault, logged for staff). */
    public static final String BROKEN = "This doesn't work right now. Tell staff.";

    /** Sends a command's feedback to one player, and to nobody else. */
    private record ToPlayer(ServerPlayer player) implements CommandSource {
        @Override
        public void sendSystemMessage(Component message) {
            player.sendSystemMessage(message);
        }

        @Override
        public boolean acceptsSuccess() {
            return true;
        }

        @Override
        public boolean acceptsFailure() {
            return true;
        }

        @Override
        public boolean shouldInformAdmins() {
            return false;
        }
    }
}
