package charter.mc.land;

import charter.id.ChunkKey;
import charter.mc.CharterMod;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.cmd.Chat;
import charter.mc.cmd.Resolve;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Build areas (owner, 2026-11-17): neutral chunks staff set aside, not part of any kingdom, where players may build. Every
 * spawn rule holds there (no PvP, no damage, no explosions, no fire, no hostile mobs, a sealed border); only building,
 * breaking and using blocks and things like frames is open. A whitelist per area, off by default, keeps building to a
 * build crew ("WAR GAMES"); with it off anyone builds ("Building area"), and anyone can break anyone's build.
 *
 * <p>An area is plain chunks with no keep and no Nexus: kingdom land always hangs on a keep or an outpost, so an area is
 * kept here instead, beside the spawn rules, in {@code buildareas.json}. No kingdom claims, founds or grows a keep into
 * one ({@link charter.land.LandGraph#buildArea}). Operators build in any area, as in spawn. With the spawn rules off in
 * {@code charter.json} an area is plain wild land.
 */
public final class BuildAreas {

    private static final String FILE = "buildareas.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    /** The widest square {@code add} and {@code remove} take at once, as a radius in chunks around the one stood in. */
    public static final int MAX_RADIUS = 8;
    public static final int MAX_NAME = 32;

    /** One area. Public fields, as Gson reads and writes them. */
    public static final class Area {
        public String name = "";
        /** Players may build, break and use blocks here. Off: it is like spawn, look and don't touch. */
        public boolean build = true;
        /** Only the players on {@link #builders} build (operators always do). */
        public boolean whitelist = false;
        /**
         * Players may fight each other here, as in the wild (owner, 2026-11-19, for the war arena: "PvP is allowed ...
         * have this toggleable in game"). Off by default. Every other spawn rule stays; see {@link SpawnRules#fightHere}.
         */
        public boolean pvp = false;
        /** A death here drops gear as in the wild (owner, 2026-11-19: "default is keep inventory but have a toggle"). */
        public boolean drops = false;
        /**
         * Friendly PvP (owner, 2026-11-26: "that way we could have bar fighting in the tavern"): players fight as with
         * {@link #pvp}, but a death here does not happen. They are healed, frozen a few seconds and keep everything. See
         * {@link FriendlyAreas}. Off by default.
         */
        public boolean friendly = false;
        /**
         * With {@link #friendly} on, every death here is saved: players, mobs, falls, lava (owner, 2026-11-26: "Every death
         * is saved by default (with the option to switch it off)"). Off: only a death another player caused is saved.
         */
        public boolean saveAll = true;
        /** The whitelist, by UUID, with the name last seen for listing. */
        public Map<String, String> builders = new LinkedHashMap<>();
        public List<Spot> chunks = new ArrayList<>();
    }

    /** One chunk of an area. */
    public static final class Spot {
        public String dimension = "";
        public int x;
        public int z;

        Spot() {
        }

        Spot(ChunkKey chunk) {
            dimension = chunk.dimension();
            x = chunk.x();
            z = chunk.z();
        }

        ChunkKey key() {
            return new ChunkKey(dimension, x, z);
        }
    }

    private static final class Saved {
        List<Area> areas = new ArrayList<>();
    }

    private static final List<Area> AREAS = new ArrayList<>();
    private static final Map<String, Long2ObjectOpenHashMap<Area>> INDEX = new HashMap<>();

    private BuildAreas() {
    }

    public static void register() {
        ServerLifecycleEvents.SERVER_STARTED.register(BuildAreas::load);
        // Kingdom land never takes an area's chunk: claims, keeps, outposts and season plots all ask here.
        charter.land.LandGraph.buildArea = chunk -> at(chunk) != null;
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) ->
                dispatcher.register(Commands.literal("charter").then(Commands.literal("admin")
                        .requires(charter.mc.CharterPerms::admin)
                        .then(Commands.literal("area")
                                .executes(BuildAreas::list)
                                .then(Commands.literal("create").then(name().executes(BuildAreas::create)))
                                .then(Commands.literal("delete").then(name().executes(BuildAreas::delete)))
                                .then(Commands.literal("wand").then(name().executes(BuildAreas::wand)))
                                .then(Commands.literal("add").then(name().executes(c -> add(c, 0))
                                        .then(Commands.argument("radius", IntegerArgumentType.integer(0, MAX_RADIUS))
                                                .executes(c -> add(c, IntegerArgumentType.getInteger(c, "radius"))))))
                                .then(Commands.literal("remove").executes(c -> remove(c, 0))
                                        .then(Commands.argument("radius", IntegerArgumentType.integer(0, MAX_RADIUS))
                                                .executes(c -> remove(c, IntegerArgumentType.getInteger(c, "radius")))))
                                .then(Commands.literal("build").then(name()
                                        .then(Commands.literal("on").executes(c -> build(c, true)))
                                        .then(Commands.literal("off").executes(c -> build(c, false)))))
                                .then(Commands.literal("pvp").then(name()
                                        .then(Commands.literal("on").executes(c -> pvp(c, true)))
                                        .then(Commands.literal("off").executes(c -> pvp(c, false)))))
                                .then(Commands.literal("drops").then(name()
                                        .then(Commands.literal("on").executes(c -> drops(c, true)))
                                        .then(Commands.literal("off").executes(c -> drops(c, false)))))
                                .then(Commands.literal("friendly").then(name()
                                        .then(Commands.literal("on").executes(c -> friendly(c, true)))
                                        .then(Commands.literal("off").executes(c -> friendly(c, false)))))
                                .then(Commands.literal("saves").then(name()
                                        .then(Commands.literal("all").executes(c -> saves(c, true)))
                                        .then(Commands.literal("players").executes(c -> saves(c, false)))))
                                .then(Commands.literal("whitelist").then(name().executes(BuildAreas::builders)
                                        .then(Commands.literal("on").executes(c -> whitelist(c, true)))
                                        .then(Commands.literal("off").executes(c -> whitelist(c, false)))
                                        .then(Commands.literal("add").then(player().executes(c -> builder(c, true))))
                                        .then(Commands.literal("remove").then(player().executes(c -> builder(c, false))))))))));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> name() {
        return Commands.argument("name", StringArgumentType.string())
                .suggests((c, b) -> SharedSuggestionProvider.suggest(AREAS.stream().map(a -> quoted(a.name)).toList(), b));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> player() {
        return Commands.argument("player", StringArgumentType.string())
                .suggests((c, b) -> SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(), b));
    }

    private static String quoted(String name) {
        return name.matches("[A-Za-z0-9_.+-]+") ? name : "\"" + name + "\"";
    }

    // ---- lookups ----

    /** Every area, oldest first. */
    public static List<Area> all() {
        return List.copyOf(AREAS);
    }

    public static Optional<Area> named(String name) {
        if (name == null) return Optional.empty();
        String wanted = name.strip();
        return AREAS.stream().filter(a -> a.name.equalsIgnoreCase(wanted)).findFirst();
    }

    /** The area this chunk belongs to, or null. It answers whether or not the spawn rules are on. */
    public static Area at(ChunkKey chunk) {
        var map = INDEX.get(chunk.dimension());
        return map == null ? null : map.get(ClaimIndex.pack(chunk.x(), chunk.z()));
    }

    /** The area under this block column, or null. */
    public static Area at(Level level, BlockPos pos) {
        if (INDEX.isEmpty()) return null;
        var map = INDEX.get(Protection.dimension(level));
        return map == null ? null : map.get(ClaimIndex.pack(pos.getX() >> 4, pos.getZ() >> 4));
    }

    /** Whether there is any area chunk at all. */
    static boolean any() {
        return !INDEX.isEmpty();
    }

    /** Every area chunk, for the spawn rules to add to the spawn land. */
    static List<ChunkKey> chunks() {
        List<ChunkKey> out = new ArrayList<>();
        for (Area a : AREAS) for (Spot s : a.chunks) out.add(s.key());
        return out;
    }

    /** Whether this player builds in this area: building is on, and the whitelist is off or names them. */
    public static boolean mayBuild(Player player, Area area) {
        if (area == null || !area.build) return false;
        return !area.whitelist || area.builders.containsKey(player.getUUID().toString());
    }

    // ---- changes (in memory; the commands save) ----

    /** Makes an empty area, or null when the name is taken or not usable. */
    public static Area create(String name) {
        String clean = name == null ? "" : name.strip();
        if (clean.isEmpty() || clean.length() > MAX_NAME || named(clean).isPresent()) return null;
        Area area = new Area();
        area.name = clean;
        AREAS.add(area);
        return area;
    }

    public static void delete(Area area) {
        AREAS.remove(area);
        reindex();
    }

    /**
     * Adds a chunk to an area. Refused (false) when kingdom land holds it or another area has it; true when it is in this
     * area now, already or newly.
     */
    public static boolean add(CharterRuntime rt, Area area, ChunkKey chunk) {
        Area held = at(chunk);
        if (held == area) return true;
        if (held != null || rt.state.claimAt(chunk).isPresent()) return false;
        // The Frontier resets every two weeks: an area there would outlive its chunks (owner, 2026-11-21).
        if (rt.knobs.frontier(chunk.dimension())) return false;
        area.chunks.add(new Spot(chunk));
        INDEX.computeIfAbsent(chunk.dimension(), d -> new Long2ObjectOpenHashMap<>()).put(ClaimIndex.pack(chunk.x(), chunk.z()), area);
        SpawnRules.refresh();
        return true;
    }

    /**
     * Moves a chunk from another area into this one (the area wand's override). False, with nothing changed, when no
     * other area has it or kingdom land holds it.
     */
    public static boolean move(CharterRuntime rt, Area area, ChunkKey chunk) {
        Area held = at(chunk);
        if (held == null || held == area || rt.state.claimAt(chunk).isPresent() || rt.knobs.frontier(chunk.dimension())) return false;
        held.chunks.removeIf(s -> s.key().equals(chunk));
        area.chunks.add(new Spot(chunk));
        reindex();
        return true;
    }

    /** Takes a chunk out of whatever area has it; false when none did. */
    public static boolean remove(ChunkKey chunk) {
        Area held = at(chunk);
        if (held == null) return false;
        held.chunks.removeIf(s -> s.key().equals(chunk));
        reindex();
        return true;
    }

    public static void addBuilder(Area area, java.util.UUID id, String name) {
        area.builders.put(id.toString(), name);
    }

    public static boolean removeBuilder(Area area, java.util.UUID id) {
        return area.builders.remove(id.toString()) != null;
    }

    /** Forgets every area, in memory only; for tests. */
    public static void clearForTest() {
        AREAS.clear();
        reindex();
    }

    private static void reindex() {
        INDEX.clear();
        for (Area a : AREAS) {
            for (Spot s : a.chunks) {
                INDEX.computeIfAbsent(s.dimension, d -> new Long2ObjectOpenHashMap<>()).put(ClaimIndex.pack(s.x, s.z), a);
            }
        }
        SpawnRules.refresh();
    }

    // ---- the file ----

    public static Path file(MinecraftServer server) {
        return CharterServer.charterDir(server).resolve(FILE);
    }

    /** Where the last unreadable file was copied to at load, or null. */
    private static Path lastBadCopy;

    public static Path lastBadCopy() {
        return lastBadCopy;
    }

    /**
     * Reads the areas at server start; no file means none. A file that is there but can't be read is copied aside
     * first ({@code buildareas.json.bad}), so the next save, which writes the areas in memory, never loses it.
     */
    public static void load(MinecraftServer server) {
        AREAS.clear();
        lastBadCopy = null;
        Path path = file(server);
        try {
            if (Files.exists(path)) {
                Saved saved = GSON.fromJson(Files.readString(path, StandardCharsets.UTF_8), Saved.class);
                // An empty file reads as null: a save cut short, not "no areas" (a save always writes the list).
                if (saved == null || saved.areas == null) throw new IllegalStateException("no area list in the file");
                for (Area a : saved.areas) {
                    if (a == null || a.name == null || a.name.isBlank()) continue;
                    if (a.builders == null) a.builders = new LinkedHashMap<>();
                    if (a.chunks == null) a.chunks = new ArrayList<>();
                    a.chunks.removeIf(s -> s == null || s.dimension == null);
                    AREAS.add(a);
                }
            }
        } catch (IOException | RuntimeException e) {
            AREAS.clear();
            keepBadCopy(path, e);
        }
        reindex();
    }

    private static void keepBadCopy(Path path, Exception why) {
        Path copy = path.resolveSibling(FILE + ".bad");
        if (Files.exists(copy)) copy = path.resolveSibling(FILE + ".bad-" + System.currentTimeMillis());
        try {
            Files.copy(path, copy);
            lastBadCopy = copy;
            CharterMod.LOG.error("Build areas could not be read ({}). The server starts with none; the file is kept as {}.",
                    why.toString(), copy);
        } catch (IOException e) {
            CharterMod.LOG.error("Build areas could not be read ({}), and the file could not be copied aside ({}).",
                    why.toString(), e.toString());
        }
    }

    /** Writes the areas: a temp file moved into place, so a crash mid save leaves the old file whole. False on failure. */
    public static boolean save(MinecraftServer server) {
        Saved saved = new Saved();
        saved.areas = new ArrayList<>(AREAS);
        Path path = file(server);
        try {
            Files.createDirectories(path.getParent());
            Path tmp = path.resolveSibling(FILE + ".tmp");
            Files.writeString(tmp, GSON.toJson(saved) + "\n", StandardCharsets.UTF_8);
            Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (IOException | RuntimeException e) {
            CharterMod.LOG.error("Build areas could not be saved to {}: {}", path, e.toString());
            return false;
        }
    }

    // ---- commands ----

    private static int ok(CommandContext<CommandSourceStack> ctx, String line, boolean changed) {
        CommandSourceStack source = ctx.getSource();
        if (changed) {
            CharterRuntime rt = CharterServer.runtime();
            rt.siegeLog.admin(rt.clock.now(), source.getTextName(), ctx.getInput());
            // The change holds until a restart, but the command must not say it worked.
            if (!save(source.getServer())) return fail(ctx, line + "\n" + Text.get("area.not_saved"));
        }
        source.sendSuccess(() -> Chat.good(line), changed);
        return 1;
    }

    private static int fail(CommandContext<CommandSourceStack> ctx, String line) {
        ctx.getSource().sendFailure(Chat.bad(line));
        return 0;
    }

    private static Area area(CommandContext<CommandSourceStack> ctx) {
        return named(StringArgumentType.getString(ctx, "name")).orElse(null);
    }

    private static String unknown(CommandContext<CommandSourceStack> ctx) {
        return Text.get("area.unknown", "name", StringArgumentType.getString(ctx, "name"));
    }

    /** The one line an area reads as in the list. */
    public static String row(Area a) {
        String row = Text.get("area.row", "name", a.name, "chunks", a.chunks.size(),
                "build", Text.get(a.build ? "area.word_on" : "area.word_off"),
                "whitelist", Text.get(a.whitelist ? "area.word_on" : "area.word_off"), "builders", a.builders.size());
        if (a.pvp) row += Text.get("area.row_pvp");
        if (a.friendly) row += Text.get(a.saveAll ? "area.row_friendly" : "area.row_friendly_players");
        return a.drops ? row + Text.get("area.row_drops") : row;
    }

    private static int list(CommandContext<CommandSourceStack> ctx) {
        if (!CharterServer.running()) return 0;
        if (AREAS.isEmpty()) return ok(ctx, Text.get("area.none"), false);
        List<String> lines = new ArrayList<>();
        for (Area a : AREAS) lines.add(row(a));
        if (!CharterServer.runtime().knobs.spawnRulesEnabled) lines.add(Text.get("area.no_spawn_rules"));
        return ok(ctx, String.join("\n", lines), false);
    }

    private static int create(CommandContext<CommandSourceStack> ctx) {
        if (!CharterServer.running()) return 0;
        String name = StringArgumentType.getString(ctx, "name").strip();
        if (named(name).isPresent()) return fail(ctx, Text.get("area.exists", "name", name));
        Area area = create(name);
        if (area == null) return fail(ctx, Text.get("area.bad_name", "max", MAX_NAME));
        return ok(ctx, Text.get("area.created", "name", area.name, "ref", quoted(area.name)), true);
    }

    private static int delete(CommandContext<CommandSourceStack> ctx) {
        if (!CharterServer.running()) return 0;
        Area area = area(ctx);
        if (area == null) return fail(ctx, unknown(ctx));
        int chunks = area.chunks.size();
        delete(area);
        return ok(ctx, Text.get("area.deleted", "name", area.name, "chunks", chunks), true);
    }

    private static int wand(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        if (!CharterServer.running()) return 0;
        Area area = area(ctx);
        if (area == null) return fail(ctx, unknown(ctx));
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (!BuildAreaWand.give(player, area)) return fail(ctx, Text.get("wand.full"));
        return ok(ctx, Text.get("areawand.given", "name", area.name), false);
    }

    private static int add(CommandContext<CommandSourceStack> ctx, int radius) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        if (!CharterServer.running()) return 0;
        Area area = area(ctx);
        if (area == null) return fail(ctx, unknown(ctx));
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        CharterRuntime rt = CharterServer.runtime();
        String dimension = Protection.dimension(player.level());
        if (rt.knobs.frontier(dimension)) return fail(ctx, Text.get("area.frontier"));
        int cx = player.chunkPosition().x();
        int cz = player.chunkPosition().z();
        int before = area.chunks.size();
        int skipped = 0;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (!add(rt, area, new ChunkKey(dimension, cx + dx, cz + dz))) skipped++;
            }
        }
        int added = area.chunks.size() - before;
        String line = Text.get("area.added", "added", added, "name", area.name, "chunks", area.chunks.size());
        if (skipped > 0) line += " " + Text.get("area.skipped", "skipped", skipped);
        return ok(ctx, line, added > 0);
    }

    private static int remove(CommandContext<CommandSourceStack> ctx, int radius) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        if (!CharterServer.running()) return 0;
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        String dimension = Protection.dimension(player.level());
        int cx = player.chunkPosition().x();
        int cz = player.chunkPosition().z();
        int removed = 0;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (remove(new ChunkKey(dimension, cx + dx, cz + dz))) removed++;
            }
        }
        return ok(ctx, Text.get("area.removed", "removed", removed), removed > 0);
    }

    private static int build(CommandContext<CommandSourceStack> ctx, boolean on) {
        if (!CharterServer.running()) return 0;
        Area area = area(ctx);
        if (area == null) return fail(ctx, unknown(ctx));
        boolean changed = area.build != on;
        area.build = on;
        return ok(ctx, Text.get(on ? "area.build_on" : "area.build_off", "name", area.name), changed);
    }

    /** PvP on or off for one area; the whole server is told when it flips. */
    private static int pvp(CommandContext<CommandSourceStack> ctx, boolean on) {
        if (!CharterServer.running()) return 0;
        Area area = area(ctx);
        if (area == null) return fail(ctx, unknown(ctx));
        boolean changed = area.pvp != on;
        area.pvp = on;
        int result = ok(ctx, Text.get(on ? "area.pvp_on" : "area.pvp_off", "name", area.name), changed);
        if (changed) {
            ctx.getSource().getServer().getPlayerList().broadcastSystemMessage(net.minecraft.network.chat.Component.literal(
                    Text.get(on ? "area.now_pvp_on" : "area.now_pvp_off", "name", area.name))
                    .withStyle(net.minecraft.ChatFormatting.GOLD), false);
        }
        return result;
    }

    /** Friendly PvP on or off for one area; the whole server is told when it flips. */
    private static int friendly(CommandContext<CommandSourceStack> ctx, boolean on) {
        if (!CharterServer.running()) return 0;
        Area area = area(ctx);
        if (area == null) return fail(ctx, unknown(ctx));
        boolean changed = area.friendly != on;
        area.friendly = on;
        String line = Text.get(on ? "area.friendly_on" : "area.friendly_off", "name", area.name);
        if (on) line += " " + Text.get(area.saveAll ? "area.saves_all" : "area.saves_players", "name", area.name);
        int result = ok(ctx, line, changed);
        if (changed) {
            ctx.getSource().getServer().getPlayerList().broadcastSystemMessage(net.minecraft.network.chat.Component.literal(
                    Text.get(!on ? "area.now_friendly_off" : area.saveAll ? "area.now_friendly_on" : "area.now_friendly_on_players", "name", area.name))
                    .withStyle(net.minecraft.ChatFormatting.GOLD), false);
        }
        return result;
    }

    /** In a Friendly PvP area: every death saved, or only deaths another player caused. */
    private static int saves(CommandContext<CommandSourceStack> ctx, boolean all) {
        if (!CharterServer.running()) return 0;
        Area area = area(ctx);
        if (area == null) return fail(ctx, unknown(ctx));
        boolean changed = area.saveAll != all;
        area.saveAll = all;
        String line = Text.get(all ? "area.saves_all" : "area.saves_players", "name", area.name);
        if (!area.friendly) line += " " + Text.get("area.saves_not_friendly", "ref", quoted(area.name));
        return ok(ctx, line, changed);
    }

    /** Whether a death in this area drops gear; off keeps it, as in spawn. */
    private static int drops(CommandContext<CommandSourceStack> ctx, boolean on) {
        if (!CharterServer.running()) return 0;
        Area area = area(ctx);
        if (area == null) return fail(ctx, unknown(ctx));
        boolean changed = area.drops != on;
        area.drops = on;
        return ok(ctx, Text.get(on ? "area.drops_on" : "area.drops_off", "name", area.name), changed);
    }

    private static int whitelist(CommandContext<CommandSourceStack> ctx, boolean on) {
        if (!CharterServer.running()) return 0;
        Area area = area(ctx);
        if (area == null) return fail(ctx, unknown(ctx));
        boolean changed = area.whitelist != on;
        area.whitelist = on;
        String line = Text.get(on ? "area.whitelist_on" : "area.whitelist_off", "name", area.name);
        if (on && area.builders.isEmpty()) line += " " + Text.get("area.whitelist_empty", "ref", quoted(area.name));
        return ok(ctx, line, changed);
    }

    private static int builders(CommandContext<CommandSourceStack> ctx) {
        if (!CharterServer.running()) return 0;
        Area area = area(ctx);
        if (area == null) return fail(ctx, unknown(ctx));
        String names = area.builders.isEmpty() ? Text.get("area.builders_nobody") : String.join(", ", area.builders.values());
        return ok(ctx, Text.get("area.builders", "name", area.name,
                "state", Text.get(area.whitelist ? "area.word_on" : "area.word_off"), "players", names), false);
    }

    private static int builder(CommandContext<CommandSourceStack> ctx, boolean add) {
        if (!CharterServer.running()) return 0;
        Area area = area(ctx);
        if (area == null) return fail(ctx, unknown(ctx));
        CharterRuntime rt = CharterServer.runtime();
        var who = Resolve.player(ctx, rt);
        if (who.isEmpty()) return fail(ctx, Text.get("area.no_player", "name", StringArgumentType.getString(ctx, "player")));
        java.util.UUID id = who.get().id().value();
        String name = who.get().name();
        if (add) {
            boolean had = area.builders.containsKey(id.toString());
            addBuilder(area, id, name);
            return ok(ctx, Text.get(had ? "area.builder_had" : "area.builder_added", "player", name, "name", area.name), !had);
        }
        boolean removed = removeBuilder(area, id);
        return removed ? ok(ctx, Text.get("area.builder_removed", "player", name, "name", area.name), true)
                : fail(ctx, Text.get("area.builder_missing", "player", name, "name", area.name));
    }

    /** For the action bar on entry: the area's name and whether building is open, crew only or closed. */
    static String entryKey(Area area) {
        if (area.friendly) return area.saveAll ? "entry.area_friendly" : "entry.area_friendly_players";
        if (area.pvp) return "entry.area_pvp";
        if (!area.build) return "entry.area_closed";
        return area.whitelist ? "entry.area_crew" : "entry.area_open";
    }

    static String state(Area area) {
        return area.name + ":" + (area.build ? 1 : 0) + (area.whitelist ? 1 : 0) + (area.pvp ? 1 : 0)
                + (area.friendly ? 1 : 0) + (area.saveAll ? 1 : 0);
    }
}
