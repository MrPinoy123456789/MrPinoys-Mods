package charter.mc.land;

import charter.id.ChunkKey;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.land.CampPhase;
import charter.land.Core;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.season.SeasonWorld;
import charter.org.MemberRecord;
import charter.season.SeasonBook;
import charter.season.Seasons;
import charter.siege.SiegeRules;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * What a camp and a border look like (PLAN.md §7.2). While a camp raises, the
 * real signal campfire burns and the server adds a tall column of signal smoke for
 * players within 256 blocks. A player holding a war banner or a compass sees the
 * chunk edges around them: own land green, foreign land red, the open perimeter of
 * a besieged keep yellow. All of it is particles sent to the players it is for.
 */
public final class Signals {

    public static final int SMOKE_EVERY_TICKS = 20;
    public static final int BORDER_EVERY_TICKS = 10;
    public static final int SMOKE_RANGE = 256;
    public static final int SMOKE_HEIGHT = 64;
    public static final int BORDER_CHUNKS = 2;

    private static final ParticleOptions GREEN = new DustParticleOptions(0x33FF33, 1.0F);
    private static final ParticleOptions RED = new DustParticleOptions(0xFF3333, 1.0F);
    private static final ParticleOptions YELLOW = new DustParticleOptions(0xFFDD33, 1.0F);
    /** A neutral outpost's plot edge: light grey. */
    private static final ParticleOptions GREY = new DustParticleOptions(0xC8C8C8, 1.0F);
    /** A build area's outer edge (owner, 2026-11-17: "free build should have a blue claim border"). */
    private static final ParticleOptions BLUE = new DustParticleOptions(0x3377FF, 1.0F);
    /** Dust in a kingdom's own {@code tagColors} colour, made once per colour. */
    private static final java.util.Map<Integer, ParticleOptions> HEX = new java.util.HashMap<>();
    /** Blocks from an outpost's plot edge within which its edge shows to anyone, with no tool, while a season runs. */
    public static final int OUTPOST_EDGE_SEEN_BLOCKS = 32;

    private static long ticks;

    /** Players who asked to see borders without holding a tool. */
    private static final Set<java.util.UUID> ALWAYS = new HashSet<>();

    private Signals() {
    }

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(Signals::tick);
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> ALWAYS.remove(handler.player.getUUID()));
    }

    /** Turns the player's always-on borders on or off and returns whether they are on now. */
    public static boolean toggleBorders(java.util.UUID player) {
        if (ALWAYS.remove(player)) return false;
        ALWAYS.add(player);
        return true;
    }

    private static void tick(MinecraftServer server) {
        if (!CharterServer.running()) return;
        ticks++;
        if (ticks % SMOKE_EVERY_TICKS == 0) smoke(server);
        if (ticks % BORDER_EVERY_TICKS == 0) borders(server);
    }

    // ---- smoke ----

    private static void smoke(MinecraftServer server) {
        CharterRuntime rt = CharterServer.runtime();
        Fixtures fixtures = Fixtures.of(rt.state);
        for (Core camp : rt.state.cores()) {
            if (camp.isKeep() || camp.phase() != CampPhase.RAISING) continue;
            Fixtures.Fixture banner = fixtures.first(camp.id, Fixtures.Kind.BANNER);
            if (banner == null) continue;
            ServerLevel level = level(server, banner.dimension());
            if (level == null) continue;
            smokeColumn(level, banner.x() + 0.5, banner.y(), banner.z() + 0.5);
        }
    }

    /** The column, sent to each player in range with the long distance flag so it reads from afar. */
    public static void smokeColumn(ServerLevel level, double x, double y, double z) {
        for (ServerPlayer player : level.players()) {
            double dx = player.getX() - x;
            double dz = player.getZ() - z;
            if (dx * dx + dz * dz > (double) SMOKE_RANGE * SMOKE_RANGE) continue;
            for (int h = 0; h <= SMOKE_HEIGHT; h += 4) {
                level.sendParticles(player, ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, true, true, x, y + h, z, 1, 0.1, 0.5, 0.1, 0.0);
            }
        }
    }

    // ---- borders ----

    private static void borders(MinecraftServer server) {
        CharterRuntime rt = CharterServer.runtime();
        Set<java.util.UUID> viewing = new HashSet<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!holdsLandTool(player) && !ALWAYS.contains(player.getUUID())) continue;
            viewing.add(player.getUUID());
            drawBorders(rt, player);
        }
        outpostEdges(server, rt, viewing);
    }

    /**
     * While a season runs, every standing outpost's plot edge for anyone within {@link #OUTPOST_EDGE_SEEN_BLOCKS} of it,
     * no tool needed, so people see where to stand. Players already in the border view see it there instead.
     */
    private static void outpostEdges(MinecraftServer server, CharterRuntime rt, Set<java.util.UUID> viewing) {
        SeasonBook book = rt.state.season;
        if (!book.running || !rt.knobs.seasonEnabled) return;
        for (SeasonBook.Standing s : book.standing) {
            ChunkKey c = book.spot(s.spot).map(p -> p.chunk).orElse(null);
            ServerLevel level = c == null ? null : level(server, c.dimension());
            if (level == null) continue;
            for (ServerPlayer player : level.players()) {
                if (player.isSpectator() || viewing.contains(player.getUUID())) continue;
                List<Dot> dots = outpostEdgeDots(rt, s, c, player);
                if (!dots.isEmpty()) send(player, dots);
            }
        }
    }

    /**
     * The plot edge dust this player sees round one outpost with no tool: empty when they are further than
     * {@link #OUTPOST_EDGE_SEEN_BLOCKS} from the edge. Pure of any packet, so a test can read it.
     */
    public static List<Dot> outpostEdgeDots(CharterRuntime rt, SeasonBook.Standing s, ChunkKey c, ServerPlayer player) {
        int r = rt.knobs.seasonPlotRadius;
        double minX = (c.x() - r) * 16.0;
        double maxX = (c.x() + r + 1) * 16.0;
        double minZ = (c.z() - r) * 16.0;
        double maxZ = (c.z() + r + 1) * 16.0;
        double dx = Math.max(0, Math.max(minX - player.getX(), player.getX() - maxX));
        double dz = Math.max(0, Math.max(minZ - player.getZ(), player.getZ() - maxZ));
        List<Dot> dots = new ArrayList<>();
        if (dx * dx + dz * dz > OUTPOST_EDGE_SEEN_BLOCKS * (double) OUTPOST_EDGE_SEEN_BLOCKS) return dots;
        String colour = outpostColour(rt, s, Seasons.sideOf(rt.state, new PlayerId(player.getUUID())));
        for (Seasons.Edge e : Seasons.plotEdges(c, r)) edge(dots, colour, e.chunk(), e.side(), player.getY() + 1.5);
        return dots;
    }

    /**
     * An outpost plot's edge by who holds it, not by the wilds that own the land: green for the viewer's own side, the
     * holder's {@code tagColors} colour (red with none), light grey while neutral. While a capture runs it is the
     * capturers' colour (yellow with none).
     */
    public static String outpostColour(CharterRuntime rt, SeasonBook.Standing s, OrgId viewerSide) {
        if (s.turn != null) return hexOr(SeasonWorld.kingdomColour(rt, s.turn.by), "yellow");
        if (s.holder == null) return "grey";
        if (s.holder.equals(viewerSide)) return "green";
        return hexOr(SeasonWorld.kingdomColour(rt, s.holder), "red");
    }

    private static String hexOr(int rgb, String fallback) {
        return rgb < 0 ? fallback : String.format(java.util.Locale.ROOT, "#%06X", rgb);
    }

    /** The standing outpost whose plot holds this chunk, when the chunk is the season's wilds land; else null. */
    private static SeasonBook.Standing outpostOf(CharterRuntime rt, ChunkKey chunk, OrgId owner) {
        SeasonBook book = rt.state.season;
        if (!book.running || book.wilds == null || !book.wilds.equals(rt.state.root(owner))) return null;
        for (SeasonBook.Standing s : book.standing) {
            ChunkKey c = book.spot(s.spot).map(p -> p.chunk).orElse(null);
            if (c != null && Seasons.inPlot(c, chunk, rt.knobs.seasonPlotRadius)) return s;
        }
        return null;
    }

    public static boolean holdsLandTool(ServerPlayer player) {
        return isTool(player.getMainHandItem()) || isTool(player.getOffhandItem());
    }

    private static boolean isTool(ItemStack stack) {
        return stack.is(Items.COMPASS) || LandItems.WAR_BANNER.equals(LandItems.kindOf(stack));
    }

    /** One piece of border dust: where, and which colour ("green", "red", "yellow", "grey", "blue", or a kingdom's "#RRGGBB"). */
    public record Dot(double x, double y, double z, String colour) {
    }

    private static void drawBorders(CharterRuntime rt, ServerPlayer player) {
        send(player, borderDots(rt, player));
    }

    private static void send(ServerPlayer player, List<Dot> dots) {
        for (Dot dot : dots) {
            player.level().sendParticles(player, dust(dot.colour()), false, false, dot.x(), dot.y(), dot.z(), 1, 0, 0, 0, 0);
        }
    }

    private static ParticleOptions dust(String colour) {
        return switch (colour) {
            case "green" -> GREEN;
            case "red" -> RED;
            case "grey" -> GREY;
            case "blue" -> BLUE;
            case "yellow" -> YELLOW;
            default -> {
                int rgb = charter.mc.map.MapView.parseColour(colour);
                yield rgb < 0 ? YELLOW : HEX.computeIfAbsent(rgb, k -> new DustParticleOptions(k, 1.0F));
            }
        };
    }

    /**
     * The border dust a player sees: the edges of every claimed chunk within two chunks
     * of them where the neighbour differs, plus the open sides of besieged keeps. Pure
     * of any packet, so a test can read it.
     */
    public static List<Dot> borderDots(CharterRuntime rt, ServerPlayer player) {
        List<Dot> dots = new ArrayList<>();
        ServerLevel level = player.level();
        String dimension = Protection.dimension(level);
        int cx = player.chunkPosition().x();
        int cz = player.chunkPosition().z();
        OrgId home = rt.state.membership(new PlayerId(player.getUUID())).map(MemberRecord::org).map(rt.state::root).orElse(null);
        OrgId seasonSide = Seasons.sideOf(rt.state, new PlayerId(player.getUUID()));
        Set<ChunkKey> open = Set.of();
        double y = player.getY() + 1.5;
        for (int dx = -BORDER_CHUNKS; dx <= BORDER_CHUNKS; dx++) {
            for (int dz = -BORDER_CHUNKS; dz <= BORDER_CHUNKS; dz++) {
                ChunkKey chunk = new ChunkKey(dimension, cx + dx, cz + dz);
                Object region = region(rt, chunk, home, seasonSide, open);
                if (region == null) continue;
                String colour = region instanceof BuildAreas.Area ? "blue" : (String) region;
                for (int side = 0; side < 4; side++) {
                    int nx = side == 0 ? -1 : side == 1 ? 1 : 0;
                    int nz = side == 2 ? -1 : side == 3 ? 1 : 0;
                    if (region.equals(region(rt, chunk.offset(nx, nz), home, seasonSide, open))) continue;
                    edge(dots, colour, chunk, side, y);
                }
            }
        }
        return dots;
    }

    /**
     * Green for the player's own faction, red for others, yellow for an open side of a besieged keep, null for free
     * ground. A standing outpost's plot goes by who holds it ({@link #outpostColour}); every chunk of it has the same
     * colour, so only its outer edge is drawn.
     */
    private static Object region(CharterRuntime rt, ChunkKey chunk, OrgId home, OrgId side, Set<ChunkKey> open) {
        // A build area is its own region, drawn blue: only its outer edge shows, and two touching areas each show theirs.
        BuildAreas.Area area = SpawnRules.areaAt(chunk);
        if (area != null) return area;
        return colour(rt, chunk, home, side, open);
    }

    private static String colour(CharterRuntime rt, ChunkKey chunk, OrgId home, OrgId side, Set<ChunkKey> open) {
        var ref = rt.claims.at(chunk);
        if (ref == null) return open.contains(chunk) ? "yellow" : null;
        SeasonBook.Standing outpost = outpostOf(rt, chunk, ref.owner());
        if (outpost != null) return outpostColour(rt, outpost, side);
        return home != null && rt.state.root(ref.owner()).equals(home) ? "green" : "red";
    }

    /** One edge of a chunk (0 west, 1 east, 2 north, 3 south) as dust every 2 blocks. */
    private static void edge(List<Dot> dots, String colour, ChunkKey chunk, int side, double y) {
        double minX = chunk.x() * 16.0;
        double minZ = chunk.z() * 16.0;
        for (int i = 0; i <= 16; i += 2) {
            double x = side == 0 ? minX : side == 1 ? minX + 16 : minX + i;
            double z = side == 2 ? minZ : side == 3 ? minZ + 16 : minZ + i;
            dots.add(new Dot(x, y, z, colour));
        }
    }

    private static ServerLevel level(MinecraftServer server, String dimension) {
        return server.getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(dimension)));
    }
}
