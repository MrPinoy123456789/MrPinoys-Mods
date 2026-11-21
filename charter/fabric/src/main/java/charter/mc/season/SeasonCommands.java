package charter.mc.season;

import charter.engine.Reason;
import charter.history.HistoryEvent;
import charter.id.ChunkKey;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.cmd.Chat;
import charter.mc.land.Protection;
import charter.season.SeasonBook;
import charter.season.Seasons;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;

import charter.mc.CharterMod;
import net.minecraft.network.chat.Component;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * {@code /charter admin season ...} for operators (spots, start, end, status) and {@code /charter season ...} for
 * everyone (the table, your kingdom's outposts, horn alerts on Discord).
 */
public final class SeasonCommands {

    private SeasonCommands() {
    }

    // ---- operators ----

    public static LiteralArgumentBuilder<CommandSourceStack> admin() {
        return Commands.literal("season")
                .executes(SeasonCommands::status)
                .then(Commands.literal("status").executes(SeasonCommands::status))
                .then(Commands.literal("effort")
                        .then(Commands.argument("kingdom", StringArgumentType.string())
                                .then(Commands.argument("points", IntegerArgumentType.integer(1, 1000))
                                        .then(Commands.argument("source", StringArgumentType.word()).executes(SeasonCommands::effort)))))
                .then(Commands.literal("start").executes(SeasonCommands::start))
                .then(Commands.literal("end").executes(SeasonCommands::end))
                .then(Commands.literal("spot")
                        .then(Commands.literal("add").then(Commands.argument("name", StringArgumentType.greedyString()).executes(SeasonCommands::addSpot)))
                        .then(Commands.literal("remove").then(Commands.argument("id", LongArgumentType.longArg(1)).executes(SeasonCommands::removeSpot)))
                        .then(Commands.literal("list").executes(SeasonCommands::listSpots)))
                .then(Commands.literal("banner")
                        .then(Commands.literal("here").executes(SeasonCommands::bannerHere))
                        .then(Commands.literal("clear").executes(SeasonCommands::bannerClear)))
                .then(Commands.literal("table")
                        .executes(SeasonCommands::tableStatus)
                        .then(Commands.literal("set")
                                .executes(ctx -> setTable(ctx, 0))
                                .then(Commands.argument("scale", IntegerArgumentType.integer(16, 8192))
                                        .executes(ctx -> setTable(ctx, IntegerArgumentType.getInteger(ctx, "scale")))))
                        .then(Commands.literal("clear").executes(SeasonCommands::clearTable)));
    }

    /** Builds the War Table with its middle on the block the operator stands in; a scale of 0 picks one that fits. */
    private static int setTable(CommandContext<CommandSourceStack> ctx, int scale) {
        CharterRuntime rt = rt();
        var source = ctx.getSource();
        if (rt.state.season.spots.isEmpty()) return fail(ctx, Text.get("admin.season.table.no_spots"));
        int use = scale > 0 ? scale : WarTable.fittingScale(rt.state.season);
        net.minecraft.core.BlockPos at = net.minecraft.core.BlockPos.containing(source.getPosition());
        String problem = WarTable.set(source.getServer(), source.getLevel(), at, use);
        if (problem != null) return fail(ctx, problem);
        SeasonBook.WarTable t = rt.state.season.warTable;
        int side = t.half * 2 + 1;
        // Step the operator out of the plate, south of the sign, facing north.
        ServerPlayer player = source.getPlayer();
        if (player != null) {
            player.teleportTo(source.getLevel(), t.x + 0.5, t.y, t.z + t.half + 4.5, java.util.Set.of(), 180f, 0f, false);
        }
        return ok(ctx, Text.get("admin.season.table.set", "side", side, "scale", use, "x", t.x, "y", t.y, "z", t.z));
    }

    private static int clearTable(CommandContext<CommandSourceStack> ctx) {
        if (!WarTable.clear(ctx.getSource().getServer())) return fail(ctx, Text.get("admin.season.table.none"));
        return ok(ctx, Text.get("admin.season.table.cleared"));
    }

    private static int tableStatus(CommandContext<CommandSourceStack> ctx) {
        SeasonBook.WarTable t = rt().state.season.warTable;
        if (t == null) return fail(ctx, Text.get("admin.season.table.none"));
        return ok(ctx, Text.get("admin.season.table.status", "x", t.x, "y", t.y, "z", t.z, "side", t.half * 2 + 1,
                "scale", t.scale, "banners", t.marks.size()));
    }

    private static CharterRuntime rt() {
        return CharterServer.runtime();
    }

    /** {@code /charter admin champion clear}: nobody carries the Champion title, and the champion's banner comes down. */
    public static LiteralArgumentBuilder<CommandSourceStack> champion() {
        return Commands.literal("champion").then(Commands.literal("clear").executes(SeasonCommands::championClear));
    }

    private static int championClear(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        OrgId was = Seasons.clearChampion(rt.state);
        if (was == null) return fail(ctx, Text.get("admin.champion.none"));
        rt.state.season.touched();
        var server = ctx.getSource().getServer();
        // The banner at spawn and the tags follow at once rather than on their next pass.
        SeasonWorld.championBanner(server, rt);
        charter.mc.Tags.apply(server, rt);
        CharterMod.LOG.info("Champion title cleared by staff: {} no longer carries it", rt.describe.org(was));
        return ok(ctx, Text.get("admin.champion.cleared", "kingdom", rt.describe.org(was)));
    }

    private static int fail(CommandContext<CommandSourceStack> ctx, String text) {
        ctx.getSource().sendFailure(Chat.bad(text));
        return 0;
    }

    private static int ok(CommandContext<CommandSourceStack> ctx, String text) {
        ctx.getSource().sendSuccess(() -> Chat.good(text), true);
        return 1;
    }

    private static int start(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        Reason problem = Seasons.startProblem(rt.state, rt.knobs);
        if (problem != null) return fail(ctx, Chat.reason(problem));
        List<HistoryEvent> events = Seasons.start(rt.state, rt.knobs, rt.clock.now(), new Random());
        rt.engine.recordSystem(events);
        int converted = events.stream().filter(e -> e instanceof charter.season.SeasonEvents.SeasonStarted)
                .mapToInt(e -> ((charter.season.SeasonEvents.SeasonStarted) e).converted()).findFirst().orElse(0);
        SeasonBook book = rt.state.season;
        return ok(ctx, Text.get("admin.season.started", "season", book.number, "spots", book.spots.size(), "converted", converted,
                "standing", book.standing.size()));
    }

    private static int end(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        if (!rt.state.season.running) return fail(ctx, Text.get("season.cmd.none"));
        rt.engine.recordSystem(Seasons.end(rt.state, rt.knobs, rt.clock.now()));
        return ok(ctx, Text.get("admin.season.ended", "season", rt.state.season.number));
    }

    private static int status(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        SeasonBook book = rt.state.season;
        List<String> lines = new ArrayList<>();
        lines.add(Text.get("admin.season.status", "running", book.running ? "yes" : "no", "spots", book.spots.size(),
                "standing", book.standing.size(), "count", book.running ? java.time.Instant.ofEpochMilli(book.nextCountAt).toString() : "none"));
        for (SeasonBook.Standing s : book.standing) {
            SeasonBook.Spot spot = book.spot(s.spot).orElse(null);
            if (spot == null) continue;
            String holder = s.holder == null ? Text.get("season.bar.neutral") : rt.describe.org(s.holder);
            String state = !s.awake ? " (asleep)" : s.turn != null ? " (turning to " + rt.describe.org(s.turn.by) + ")" : "";
            lines.add(Text.get("admin.season.standing.line", "name", spot.name, "x", spot.chunk.x() * 16 + 8, "z", spot.chunk.z() * 16 + 8,
                    "holder", holder, "state", state));
        }
        if (book.running) lines.add(Text.get("season.cmd.status", "season", book.number, "day", book.day,
                "ends", endsIn(book.endsAt, rt.clock.now()), "table", Seasons.table(rt.state, rt.knobs)));
        ctx.getSource().sendSuccess(() -> Chat.good(String.join("\n", lines)), false);
        return 1;
    }

    /** {@code /charter admin season effort "<kingdom>" <points> <source>}: war effort points, for Charter Currency. */
    private static int effort(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        String raw = StringArgumentType.getString(ctx, "kingdom");
        int points = IntegerArgumentType.getInteger(ctx, "points");
        String source = StringArgumentType.getString(ctx, "source");
        var kingdom = charter.mc.cmd.Resolve.faction(rt, raw).map(o -> o.id).orElse(null);
        List<charter.history.HistoryEvent> events = new ArrayList<>();
        int added = Seasons.addEffort(rt.state, rt.knobs, rt.clock.now(), kingdom, points, source, events);
        if (!events.isEmpty()) rt.engine.recordSystem(events);
        CharterMod.LOG.info("Season war effort: {} {} from {} added {}", raw, points, source, added);
        if (added <= 0) {
            ctx.getSource().sendFailure(Component.literal(Text.get("admin.season.effort_none", "kingdom", raw)));
            return 0;
        }
        int total = rt.state.season.entry(rt.state.root(kingdom)).effort;
        ctx.getSource().sendSuccess(() -> Chat.good(Text.get("admin.season.effort", "kingdom", rt.describe.org(kingdom), "points", added,
                "effort", total, "cap", rt.knobs.seasonEffortPointsCap)), true);
        return 1;
    }

    private static int addSpot(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) return fail(ctx, Text.get("admin.season.spot.none"));
        ChunkKey chunk = new ChunkKey(Protection.dimension(player.level()), player.getBlockX() >> 4, player.getBlockZ() >> 4);
        String name = StringArgumentType.getString(ctx, "name");
        // The flag stands on the block the operator stands in, so it can go inside a ruin or a village.
        var at = player.blockPosition();
        Reason problem = Seasons.addSpot(rt.state, rt.knobs, chunk, name, new int[]{at.getX(), at.getY(), at.getZ()});
        if (problem != null) return fail(ctx, Chat.reason(problem));
        rt.state.season.touched();
        return ok(ctx, Text.get("admin.season.spot.added", "name", name.strip(), "x", at.getX(), "y", at.getY(), "z", at.getZ()));
    }

    /** The champion's banner stands on the block the operator stands in, from the next slow pass. */
    private static int bannerHere(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) return fail(ctx, Text.get("admin.season.banner.player"));
        SeasonBook book = rt.state.season;
        SeasonWorld.takeDownBanner(ctx.getSource().getServer(), book);
        var pos = player.blockPosition();
        book.bannerSpot = new SeasonBook.BannerSpot(Protection.dimension(player.level()), pos.getX(), pos.getY(), pos.getZ());
        book.touched();
        String who = book.champion == null ? Text.get("admin.season.banner.nobody") : rt.describe.org(book.champion);
        return ok(ctx, Text.get("admin.season.banner.set", "x", pos.getX(), "y", pos.getY(), "z", pos.getZ(), "champion", who));
    }

    private static int bannerClear(CommandContext<CommandSourceStack> ctx) {
        SeasonBook book = rt().state.season;
        SeasonWorld.takeDownBanner(ctx.getSource().getServer(), book);
        book.bannerSpot = null;
        book.touched();
        return ok(ctx, Text.get("admin.season.banner.cleared"));
    }

    private static int removeSpot(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        long id = LongArgumentType.getLong(ctx, "id");
        if (!Seasons.removeSpot(rt.state, id)) return fail(ctx, Text.get("admin.season.spot.missing", "id", id));
        rt.state.season.touched();
        return ok(ctx, Text.get("admin.season.spot.removed", "id", id));
    }

    private static int listSpots(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        SeasonBook book = rt.state.season;
        if (book.spots.isEmpty()) return ok(ctx, Text.get("admin.season.spot.none"));
        List<String> lines = new ArrayList<>();
        for (SeasonBook.Spot spot : book.spots) {
            String standing = book.standingOn(spot.id).isPresent() ? " (standing)" : "";
            lines.add(Text.get("admin.season.spot.line", "id", spot.id, "name", spot.name, "x", spot.chunk.x() * 16 + 8,
                    "z", spot.chunk.z() * 16 + 8, "standing", standing));
        }
        ctx.getSource().sendSuccess(() -> Chat.good(String.join("\n", lines)), false);
        return 1;
    }

    // ---- everyone ----

    public static LiteralArgumentBuilder<CommandSourceStack> player() {
        return Commands.literal("season")
                .executes(SeasonCommands::mine)
                .then(Commands.literal("alerts")
                        .then(Commands.literal("on").executes(ctx -> alerts(ctx, true)))
                        .then(Commands.literal("off").executes(ctx -> alerts(ctx, false))))
                .then(Commands.literal("quiet")
                        .then(Commands.literal("off").executes(SeasonCommands::quietOff))
                        .then(Commands.argument("from", IntegerArgumentType.integer(0, 23))
                                .then(Commands.argument("to", IntegerArgumentType.integer(0, 23)).executes(SeasonCommands::quiet))));
    }

    /** When the season ends, as a player reads it: "in 4 days 2 hours", or "at the next count" once the time is up. */
    public static String endsIn(long endsAt, long now) {
        long left = endsAt - now;
        return left <= 0 ? Text.get("season.cmd.ends_soon") : Text.get("season.cmd.ends_in", "time", Chat.duration(left));
    }
    /** The table, and the outposts your kingdom holds (their places are yours to know). */
    private static int mine(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        SeasonBook book = rt.state.season;
        if (!book.running) return fail(ctx, Text.get("season.cmd.none"));
        List<String> lines = new ArrayList<>();
        lines.add(Text.get("season.cmd.status", "season", book.number, "day", book.day,
                "ends", endsIn(book.endsAt, rt.clock.now()), "table", Seasons.table(rt.state, rt.knobs)));
        ServerPlayer player = ctx.getSource().getPlayer();
        OrgId side = player == null ? null : Seasons.sideOf(rt.state, new PlayerId(player.getUUID()));
        if (side != null) {
            List<String> held = new ArrayList<>();
            for (SeasonBook.Standing s : book.standing) {
                if (!side.equals(s.holder)) continue;
                SeasonBook.Spot spot = book.spot(s.spot).orElse(null);
                if (spot == null) continue;
                int x = s.stamped ? s.flagX : spot.chunk.x() * 16 + 8;
                int z = s.stamped ? s.flagZ : spot.chunk.z() * 16 + 8;
                held.add(Text.get("season.cmd.outpost", "name", spot.name, "x", x, "z", z));
            }
            lines.add(held.isEmpty() ? Text.get("season.cmd.yours.none") : Text.get("season.cmd.yours", "list", String.join(", ", held)));
            int left = charter.season.actions.HornOutpost.hornsLeft(rt.state, rt.knobs, side);
            if (left >= 0) lines.add(Text.get("season.cmd.horns", "left", left, "per", rt.knobs.outpostHornsPerDay));
        }
        ctx.getSource().sendSuccess(() -> Chat.good(String.join("\n", lines)), false);
        return 1;
    }

    private static SeasonBook.Alerts alertsOf(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) return null;
        return rt().state.season.alerts.computeIfAbsent(new PlayerId(player.getUUID()), k -> new SeasonBook.Alerts());
    }

    private static int alerts(CommandContext<CommandSourceStack> ctx, boolean on) {
        SeasonBook.Alerts a = alertsOf(ctx);
        if (a == null) return 0;
        a.on = on;
        rt().state.season.touched();
        return ok(ctx, Text.get(on ? "season.cmd.alerts.on" : "season.cmd.alerts.off"));
    }

    private static int quiet(CommandContext<CommandSourceStack> ctx) {
        SeasonBook.Alerts a = alertsOf(ctx);
        if (a == null) return 0;
        a.quietFrom = IntegerArgumentType.getInteger(ctx, "from");
        a.quietTo = IntegerArgumentType.getInteger(ctx, "to");
        rt().state.season.touched();
        return ok(ctx, Text.get("season.cmd.quiet", "from", a.quietFrom, "to", a.quietTo));
    }

    private static int quietOff(CommandContext<CommandSourceStack> ctx) {
        SeasonBook.Alerts a = alertsOf(ctx);
        if (a == null) return 0;
        a.quietFrom = -1;
        a.quietTo = -1;
        rt().state.season.touched();
        return ok(ctx, Text.get("season.cmd.quiet.off"));
    }
}
