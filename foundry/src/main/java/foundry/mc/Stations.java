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

    /** True when the player may break station blocks: holds foundry:place_station, or is an op. */
    static boolean mayBreak(ServerPlayer player) {
        return holds(player, Station.DEFAULT_PERMISSION);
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
        if (template == null || template.isBlank()) return true;
        String command = Station.fill(template, Map.of(
                "x", Integer.toString(pos.getX()), "y", Integer.toString(pos.getY()), "z", Integer.toString(pos.getZ()),
                "dim", level.dimension().identifier().toString(),
                "facing", facing == null ? "north" : facing.getSerializedName(),
                "player", player == null ? "" : player.getGameProfile().name()));
        boolean[] result = {false, false};   // ran, succeeded
        CommandSourceStack source = level.getServer().createCommandSourceStack()
                .withLevel(level)
                .withPosition(Vec3.atCenterOf(pos))
                .withCallback((success, value) -> {
                    result[0] = true;
                    result[1] = success && value > 0;
                });
        if (player != null) source = source.withSource(new ToPlayer(player));
        else source = source.withSuppressedOutput();
        level.getServer().getCommands().performPrefixedCommand(source, command);
        if (!result[0]) {
            FoundryMod.LOG.debug("Foundry: station command queued, taken as done: {}", command);
            return true;
        }
        if (!result[1]) FoundryMod.LOG.info("Foundry: station command refused at {}: {}", pos.toShortString(), command);
        return result[1];
    }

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
