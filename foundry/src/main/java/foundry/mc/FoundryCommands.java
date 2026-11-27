package foundry.mc;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import foundry.core.ContentSet;
import foundry.core.Ident;
import foundry.core.Problem;
import java.util.Map;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** {@code /foundry help|status|validate|give}. Operator only. */
final class FoundryCommands {
    private FoundryCommands() {}

    /** The block the player looks at within 6 blocks, or null. */
    private static net.minecraft.core.BlockPos looked(net.minecraft.server.level.ServerPlayer player) {
        var hit = player.pick(6.0, 0f, false);
        return hit instanceof net.minecraft.world.phys.BlockHitResult b && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
                ? b.getBlockPos() : null;
    }

    /** /foundry station swap [id]: the station looked at becomes its new block, keeping its registration. */
    private static int swap(net.minecraft.commands.CommandSourceStack src, String id) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var player = src.getPlayerOrException();
        var pos = looked(player);
        if (pos == null) {
            src.sendFailure(Component.literal("Foundry: look at the station to swap."));
            return 0;
        }
        // Run once this command has finished: a command run from inside another is only queued, and the swap needs the
        // owners' answers (Charter's terminal kind, Currency's rebind) at once, in the same tick.
        String station = id == null ? null : id.strip();
        var server = player.level().getServer();
        server.schedule(new net.minecraft.server.TickTask(server.getTickCount(), () -> {
            String why = Stations.swap(player, pos, station);
            player.sendSystemMessage(Component.literal(why == null
                    ? "Foundry: swapped. It still answers as before. /foundry station unswap puts it back."
                    : "Foundry: " + why).withStyle(why == null ? net.minecraft.ChatFormatting.GREEN : net.minecraft.ChatFormatting.RED));
        }));
        return 1;
    }

    /** /foundry station unswap: the station block looked at goes back to its old vanilla block, keeping its registration. */
    private static int unswap(net.minecraft.commands.CommandSourceStack src) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var player = src.getPlayerOrException();
        var pos = looked(player);
        if (pos == null) {
            src.sendFailure(Component.literal("Foundry: look at the station block."));
            return 0;
        }
        var server = player.level().getServer();
        server.schedule(new net.minecraft.server.TickTask(server.getTickCount(), () -> {
            String why = Stations.unswap(player, pos);
            player.sendSystemMessage(Component.literal(why == null ? "Foundry: put back. It still answers as before." : "Foundry: " + why)
                    .withStyle(why == null ? net.minecraft.ChatFormatting.GREEN : net.minecraft.ChatFormatting.RED));
        }));
        return 1;
    }

    /** {@code /foundry forge open <uuid or name> [pos]}: finds the player, then opens their Forge. */
    private static int forge(CommandSourceStack src, String who, net.minecraft.core.BlockPos pos) {
        ServerPlayer player = findPlayer(src.getServer(), who);
        if (player == null) {
            src.sendFailure(Component.literal("Foundry: no player " + who + " here."));
            return 0;
        }
        return forge(player, pos);
    }

    /** {@code /foundry stripper open <uuid or name> [pos]}: the Enchant Stripper block's on_use, opened on the next tick. */
    private static int stripper(CommandSourceStack src, String who, net.minecraft.core.BlockPos pos) {
        ServerPlayer player = findPlayer(src.getServer(), who);
        if (player == null) {
            src.sendFailure(Component.literal("Foundry: no player " + who + " here."));
            return 0;
        }
        var server = player.level().getServer();
        server.schedule(new net.minecraft.server.TickTask(server.getTickCount(), () -> StripperMenu.open(player, pos)));
        return 1;
    }

    /**
     * An online player by UUID or by name, as a station command names them ({@code %uuid%} or {@code %player%}). The
     * player list first, then each level's players (a gametest's mock player is in a level but not the list).
     */
    static ServerPlayer findPlayer(net.minecraft.server.MinecraftServer server, String who) {
        java.util.UUID id = null;
        try {
            id = java.util.UUID.fromString(who);
        } catch (IllegalArgumentException notAUuid) {
            // a name
        }
        ServerPlayer found = id != null ? server.getPlayerList().getPlayer(id) : server.getPlayerList().getPlayerByName(who);
        if (found != null) return found;
        for (var level : server.getAllLevels()) {
            for (ServerPlayer p : level.players()) {
                if (id != null ? p.getUUID().equals(id) : p.getGameProfile().name().equalsIgnoreCase(who)) return p;
            }
        }
        return null;
    }

    /** Opens the Forge for a player: the Forge block's on_use, or staff with no block (no walk away check then). */
    private static int forge(ServerPlayer player, net.minecraft.core.BlockPos pos) {
        // the next tick: a menu opened inside a block click is closed again by the click's own reply
        var server = player.level().getServer();
        server.schedule(new net.minecraft.server.TickTask(server.getTickCount(), () -> ForgeMenu.open(player, pos)));
        return 1;
    }

    static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> dispatcher.register(
                Commands.literal("foundry").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .executes(ctx -> help(ctx.getSource()))
                        .then(Commands.literal("help").executes(ctx -> help(ctx.getSource())))
                        .then(Commands.literal("status").executes(ctx -> status(ctx.getSource())))
                        .then(Commands.literal("purge").then(Commands.literal("elytra")
                                .then(Commands.literal("start").executes(ctx -> purgeReply(ctx.getSource(), ElytraPurge.start(ctx.getSource().getServer()))))
                                .then(Commands.literal("status").executes(ctx -> purgeReply(ctx.getSource(), ElytraPurge.status())))
                                .then(Commands.literal("stop").executes(ctx -> purgeReply(ctx.getSource(), ElytraPurge.stop())))))
                        .then(Commands.literal("list").executes(ctx -> list(ctx.getSource())))
                        .then(Commands.literal("validate").executes(ctx -> validate(ctx.getSource())))
                        .then(Commands.literal("worn").then(Commands.literal("list")
                                .executes(ctx -> worn(ctx.getSource(), null))
                                .then(Commands.argument("player", EntityArgument.player())
                                        .executes(ctx -> worn(ctx.getSource(), EntityArgument.getPlayer(ctx, "player"))))))
                        .then(Commands.literal("reload").executes(ctx -> reload(ctx.getSource())))
                        .then(Commands.literal("bottle").then(Commands.literal("who").executes(ctx -> Bottles.who(ctx.getSource()))))
                        .then(Commands.literal("hints")
                                .then(Commands.literal("reset")
                                        .then(Commands.argument("player", EntityArgument.player())
                                                .executes(ctx -> hintsReset(ctx.getSource(), EntityArgument.getPlayer(ctx, "player"), null))
                                                .then(Commands.argument("hint", com.mojang.brigadier.arguments.StringArgumentType.word())
                                                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
                                                                foundry.core.HintBook.LINES.keySet().stream().sorted().toList(), builder))
                                                        .executes(ctx -> hintsReset(ctx.getSource(), EntityArgument.getPlayer(ctx, "player"),
                                                                com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "hint"))))))
                                .then(Commands.argument("player", EntityArgument.player())
                                        .executes(ctx -> hints(ctx.getSource(), EntityArgument.getPlayer(ctx, "player")))))
                        .then(Commands.literal("primer")
                                .executes(ctx -> primer(ctx.getSource(), ctx.getSource().getPlayerOrException()))
                                .then(Commands.literal("lectern")
                                        .then(Commands.argument("race", com.mojang.brigadier.arguments.StringArgumentType.string())
                                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
                                                        Hints.races().keySet().stream().sorted().toList(), builder))
                                                .executes(ctx -> lectern(ctx.getSource(),
                                                        com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "race")))))
                                .then(Commands.argument("player", EntityArgument.player())
                                        .executes(ctx -> primer(ctx.getSource(), EntityArgument.getPlayer(ctx, "player")))))
                        .then(Commands.literal("pack").then(Commands.literal("status")
                                .executes(ctx -> packStatus(ctx.getSource())))
                                .then(Commands.literal("build")
                                .executes(ctx -> packBuild(ctx.getSource()))))
                        .then(Commands.literal("rename")
                                .then(Commands.argument("old", IdentifierArgument.id())
                                        .then(Commands.argument("new", IdentifierArgument.id())
                                                .executes(ctx -> rename(ctx.getSource(),
                                                        IdentifierArgument.getId(ctx, "old").toString(),
                                                        IdentifierArgument.getId(ctx, "new").toString())))))
                        .then(Commands.literal("station")
                                .then(Commands.literal("swap")
                                        .executes(ctx -> swap(ctx.getSource(), null))
                                        .then(Commands.argument("station", com.mojang.brigadier.arguments.StringArgumentType.greedyString())
                                                .executes(ctx -> swap(ctx.getSource(),
                                                        com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "station")))))
                                .then(Commands.literal("unswap").executes(ctx -> unswap(ctx.getSource()))))
                        .then(Commands.literal("stripper").then(Commands.literal("open")
                                .then(Commands.argument("target", com.mojang.brigadier.arguments.StringArgumentType.word())
                                        .executes(ctx -> stripper(ctx.getSource(), com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "target"), null))
                                        .then(Commands.argument("pos", net.minecraft.commands.arguments.coordinates.BlockPosArgument.blockPos())
                                                .executes(ctx -> stripper(ctx.getSource(), com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "target"),
                                                        net.minecraft.commands.arguments.coordinates.BlockPosArgument.getLoadedBlockPos(ctx, "pos")))))))
                        .then(Commands.literal("forge").then(Commands.literal("open")
                                // a UUID or a name (a Bedrock name keeps its dot): the Forge's on_use sends %uuid%, which
                                // EntityArgument.player() refuses at parse time (2026-11-13, the Forge never opened)
                                .then(Commands.argument("target", com.mojang.brigadier.arguments.StringArgumentType.word())
                                        .executes(ctx -> forge(ctx.getSource(), com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "target"), null))
                                        .then(Commands.argument("pos", net.minecraft.commands.arguments.coordinates.BlockPosArgument.blockPos())
                                                .executes(ctx -> forge(ctx.getSource(), com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "target"),
                                                        net.minecraft.commands.arguments.coordinates.BlockPosArgument.getLoadedBlockPos(ctx, "pos")))))))
                        .then(Commands.literal("give")
                                .then(Commands.argument("target", EntityArgument.player())
                                        .then(Commands.argument("id", IdentifierArgument.id())
                                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
                                                        FoundryItems.all().keySet().stream().map(Object::toString).sorted().toList(), builder))
                                                .executes(ctx -> give(ctx.getSource(), EntityArgument.getPlayer(ctx, "target"),
                                                        IdentifierArgument.getId(ctx, "id").toString(), 1))
                                                .then(Commands.argument("count", IntegerArgumentType.integer(1, 99))
                                                        .executes(ctx -> give(ctx.getSource(),
                                                                EntityArgument.getPlayer(ctx, "target"),
                                                                IdentifierArgument.getId(ctx, "id").toString(),
                                                                IntegerArgumentType.getInteger(ctx, "count")))))))));
    }

    /** A player's hint marks: which are learned, which were shown and how often. */
    private static int hints(CommandSourceStack src, ServerPlayer player) {
        src.sendSuccess(() -> Component.literal("Foundry hints for " + player.getGameProfile().name() + ":"), false);
        for (String line : Hints.describe(player.getUUID())) src.sendSuccess(() -> Component.literal("  " + line), false);
        return 1;
    }

    /** Forgets a player's hints (one, or all), so their first hour can be watched again. */
    private static int hintsReset(CommandSourceStack src, ServerPlayer player, String hint) {
        Hints.reset(player, hint);
        src.sendSuccess(() -> Component.literal("Foundry: " + (hint == null ? "every hint" : hint) + " forgotten for "
                + player.getGameProfile().name() + "."), true);
        return 1;
    }

    /** Hands a player their Primer (rebuilt in place when they carry one). */
    private static int primer(CommandSourceStack src, ServerPlayer player) {
        String node = RaceTraitsRuntime.nodeOf(player.getUUID());
        if (node == null) {
            src.sendFailure(Component.literal("Foundry: " + player.getGameProfile().name() + " has no race yet, so no Primer."));
            return 0;
        }
        if (!Hints.primersOn(player)) {
            // Primers are off (primer_switch.json): an old Charter "race book" button lands here too, so it gets the link
            player.sendSystemMessage(Hints.guideLine());
            src.sendSuccess(() -> Component.literal("Foundry: Primers are off, so " + player.getGameProfile().name()
                    + " was sent the races page instead. config/foundry/primer_switch.json {\"enabled\": true} turns them on."), true);
            return 1;
        }
        Hints.give(player, node);
        src.sendSuccess(() -> Component.literal("Foundry: Primer handed to " + player.getGameProfile().name() + "."), true);
        return 1;
    }

    /** Gives the operator the lectern book for a race, to place in a keep hall. */
    private static int lectern(CommandSourceStack src, String race) {
        ServerPlayer op = src.getPlayer();
        if (op == null) {
            src.sendFailure(Component.literal("Foundry: run this as a player; the book goes in your hand."));
            return 0;
        }
        ItemStack book = Hints.lecternBook(race);
        if (!op.getInventory().add(book)) op.spawnAtLocation(op.level(), book);
        src.sendSuccess(() -> Component.literal("Foundry: lectern book for " + race + " given. Put it on a lectern in the keep hall."), true);
        return 1;
    }

    /** Debug: each player's worn trinkets and the displays drawn for them, with who is receiving them. */
    private static int worn(CommandSourceStack src, ServerPlayer only) {
        for (String line : WornDisplays.describe(src.getServer(), only)) src.sendSuccess(() -> Component.literal(line), false);
        return 1;
    }

    private static int help(CommandSourceStack src) {
        src.sendSuccess(() -> Component.literal(
                "Foundry: /foundry status, list, validate, reload, pack status, pack build, rename <old> <new>,"
                        + " give <player> <id> [count], purge elytra start|status|stop"), false);
        return 1;
    }

    private static int status(CommandSourceStack src) {
        ContentSet set = FoundryMod.loaded();
        long errors = set.problems().stream().filter(Problem::blocking).count();
        src.sendSuccess(() -> Component.literal("Foundry: " + FoundryItems.all().size() + " items registered, "
                + set.recipes().size() + " recipes, "
                + errors + " errors, " + (set.problems().size() - errors) + " warnings at last load."), false);
        return 1;
    }

    private static int purgeReply(net.minecraft.commands.CommandSourceStack src, String text) {
        src.sendSuccess(() -> Component.literal(text), true);
        return 1;
    }

    /** {@code /foundry list}: every registered item id, one per line, ready to use with {@code give}. */
    private static int list(CommandSourceStack src) {
        var ids = FoundryItems.all().keySet().stream().map(Object::toString).sorted().toList();
        if (ids.isEmpty()) {
            src.sendSuccess(() -> Component.literal("Foundry: no items are registered. Add item files under config/foundry/content and restart."), false);
            return 0;
        }
        src.sendSuccess(() -> Component.literal("Foundry items (" + ids.size() + "):"), false);
        for (String id : ids) src.sendSuccess(() -> Component.literal("  " + id), false);
        src.sendSuccess(() -> Component.literal("Get one with /foundry give <player> <id>, or /give <player> <id>."), false);
        return ids.size();
    }

    /** Re-reads the files and reports. New or changed items still need a restart to take effect. */
    private static int validate(CommandSourceStack src) {
        ContentSet set = FoundryMod.loadContent();
        if (set.problems().isEmpty()) {
            src.sendSuccess(() -> Component.literal("Foundry: content is valid (" + set.items().size() + " items)."), false);
            return 1;
        }
        for (Problem p : set.problems()) src.sendSuccess(() -> Component.literal(p.toString()), false);
        long registered = set.items().keySet().stream().filter(i -> FoundryItems.get(i) == null).count();
        if (registered > 0) {
            src.sendSuccess(() -> Component.literal("Foundry: " + registered
                    + " item(s) are new since startup. Restart the server to register them."), false);
        }
        return set.hasErrors() ? 0 : 1;
    }

    /** /foundry reload: one line per refused file and nothing changed, or one line saying what changed. */
    private static int reload(CommandSourceStack src) {
        FoundryMod.ReloadReport r = FoundryMod.reload(src.getServer());
        if (!r.swapped()) {
            src.sendFailure(Component.literal("Foundry: nothing reloaded, the old settings stay."));
            for (String why : r.refused()) src.sendFailure(Component.literal("  " + why));
            return 0;
        }
        src.sendSuccess(() -> Component.literal(reloadLine(r)), true);
        return 1;
    }

    /** "Foundry: reloaded. Changed: race traits, demo:sword abilities. Restart for: demo:axe (changed)." */
    static String reloadLine(FoundryMod.ReloadReport r) {
        java.util.List<String> changed = new java.util.ArrayList<>(r.changed());
        for (String u : r.updated()) changed.add(u.replace(" (mechanics)", " abilities"));
        String line = "Foundry: reloaded. " + (changed.isEmpty() ? "Nothing changed." : "Changed: " + String.join(", ", changed) + ".");
        if (!r.restartNeeded().isEmpty()) line += " Restart for: " + String.join(", ", r.restartNeeded()) + ".";
        return line;
    }

    private static int packStatus(CommandSourceStack src) {
        var path = eu.pb4.polymer.resourcepack.api.PolymerResourcePackUtils.getMainPath();
        if (path == null || !java.nio.file.Files.isRegularFile(path)) {
            src.sendFailure(Component.literal("Foundry: no resource pack has been built yet. It is built at server start."));
            return 0;
        }
        try {
            byte[] bytes = java.nio.file.Files.readAllBytes(path);
            String sha1 = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-1").digest(bytes));
            src.sendSuccess(() -> Component.literal("Foundry pack: " + bytes.length + " bytes, sha1 " + sha1
                    + ", required=" + eu.pb4.polymer.resourcepack.api.PolymerResourcePackUtils.isRequired()), false);
            long last = PackBuilds.lastSuccessMs();
            src.sendSuccess(() -> Component.literal("Foundry pack: "
                    + (PackBuilds.isBuilding() ? "a build is running; " : "")
                    + (last == 0 ? "no runtime build yet" : "last build " + java.time.Instant.ofEpochMilli(last))
                    + (PackBuilds.lastFailure() == null ? "" : ", last failure: " + PackBuilds.lastFailure())
                    + (PackBuilds.inputsChanged() ? ", inputs changed since last build" : ", inputs unchanged")), false);
            return 1;
        } catch (Exception e) {
            src.sendFailure(Component.literal("Foundry: could not read the pack: " + e.getMessage()));
            return 0;
        }
    }

    /** Rebuilds on a worker thread; a failure keeps the previous zip. Online players fetch it on rejoin. */
    private static int packBuild(CommandSourceStack src) {
        PackBuilds.build(src.getServer(), msg -> src.sendSuccess(() -> Component.literal(msg), false));
        return 1;
    }

    /**
     * {@code /foundry rename <old> <new>}: rewrites the definition file and every quoted reference, with backups,
     * then reloads. Renaming a registered item still needs a restart; its registry id cannot change at runtime.
     */
    private static int rename(CommandSourceStack src, String oldId, String newId) {
        Ident oldIdent = Ident.parse(oldId);
        Ident newIdent = Ident.parse(newId);
        if (oldIdent == null || newIdent == null) {
            src.sendFailure(Component.literal("Foundry: ids look like namespace:name, lowercase."));
            return 0;
        }
        java.nio.file.Path root = FoundryMod.contentRoot();
        Map<String, String> files;
        try {
            files = ContentFiles.readAll(root);
        } catch (java.io.IOException e) {
            src.sendFailure(Component.literal("Foundry: could not read the content folder: " + e.getMessage()));
            return 0;
        }
        ContentSet set = FoundryMod.loaded();
        java.util.Set<Ident> taken = new java.util.HashSet<>(set.items().keySet());
        taken.addAll(set.recipes().keySet());
        foundry.core.Rename.Result result = foundry.core.Rename.plan(oldIdent, newIdent, taken, files,
                rel -> ContentFiles.exists(root, rel));
        if (result.refused()) {
            for (String why : result.refusals()) src.sendFailure(Component.literal("Foundry: " + why));
            return 0;
        }
        try {
            String summary = ContentFiles.apply(root, result.plan());
            src.sendSuccess(() -> Component.literal("Foundry: renamed " + oldId + " to " + newId + ": " + summary), true);
        } catch (java.io.IOException e) {
            src.sendFailure(Component.literal("Foundry: rename failed mid-write: " + e.getMessage()
                    + ". Backups are next to the files as *.bak-*."));
            return 0;
        }
        FoundryMod.ReloadReport r = FoundryMod.reload(src.getServer());
        src.sendSuccess(() -> Component.literal(r.swapped()
                ? "Foundry: reloaded. Restart needed for: " + r.restartNeeded()
                : "Foundry: reload refused after rename; check /foundry validate."), false);
        return 1;
    }

    private static int give(CommandSourceStack src, ServerPlayer target, String id, int count) {
        Ident ident = Ident.parse(id);
        Item item = ident == null ? null : FoundryItems.get(ident);
        if (item == null) {
            src.sendFailure(Component.literal("Foundry: no registered item " + id
                    + ". Run /foundry validate; new items need a restart."));
            return 0;
        }
        target.getInventory().placeItemBackInInventory(new ItemStack(item, count), net.minecraft.util.Prediction.SERVER_ONLY);
        src.sendSuccess(() -> Component.literal("Gave " + count + " " + id + " to " + target.getName().getString()), true);
        return 1;
    }
}
