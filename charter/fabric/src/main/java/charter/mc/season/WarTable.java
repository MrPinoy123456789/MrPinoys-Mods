package charter.mc.season;

import charter.mc.CharterMod;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.land.Protection;
import charter.mc.map.MapView;
import charter.mc.npc.NpcWorld;
import charter.season.SeasonBook;
import charter.season.SeasonEvents;
import charter.org.Organization;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The War Table at spawn (docs/2026-11-08-outpost-season-design.md, build spec): a plate of plain blocks that maps the
 * spot pool's area, north up, one cell for every {@code scale} blocks, with one banner per held outpost in its holder's
 * colour over a concrete cell of the same colour. Neutral outposts never show. Plain blocks, so Bedrock players read it
 * the same as Java players.
 *
 * <p>The plate's cells take their colour from the biome the world generator puts there (water, sand, snow, forest,
 * stone), read from the biome source alone, so building it never loads or generates a distant chunk. The plate is
 * built once by an operator; only the banners change after that, within a second of a holder changing or the
 * outposts moving. Its blocks are protected from everyone, operators included: an operator clears it with the command.
 */
public final class WarTable {

    /** Most cells each side of the middle: a plate at most 33 by 33. */
    public static final int MAX_HALF = 16;
    /** Empty cells kept round the pool's outermost spots. */
    public static final int MARGIN = 1;
    /** Ticks between looks at the held outposts. */
    public static final int EVERY_TICKS = 20;

    private static final Block FRAME = Blocks.DARK_OAK_PLANKS;
    private static final Block NORTH = Blocks.LODESTONE;
    private static final Block HERE = Blocks.GOLD_BLOCK;

    /** Every block position of the standing table (plate, frame, banners' air, sign), for the protection checks. */
    private static final Set<Long> GUARDED = new HashSet<>();
    private static String guardedDimension;
    private static SeasonBook.WarTable guardedFor;
    private static boolean dirty = true;
    private static int ticks;

    private WarTable() {
    }

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            ticks++;
            if (dirty || ticks % EVERY_TICKS == 0) {
                dirty = false;
                refresh(server);
            }
        });
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            if (!CharterServer.running()) return;
            dirty = true;
            // Only a flag: the blocks change from the tick, never from inside the history.
            CharterServer.runtime().state.history.listen(entry -> {
                Object e = entry.event();
                if (e instanceof SeasonEvents.OutpostTaken || e instanceof SeasonEvents.Reshuffled
                        || e instanceof SeasonEvents.SeasonStarted || e instanceof SeasonEvents.SeasonEnded) dirty = true;
            });
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            GUARDED.clear();
            guardedFor = null;
            guardedDimension = null;
        });
    }

    private static CharterRuntime rt() {
        return CharterServer.running() ? CharterServer.runtime() : null;
    }

    // ---- protection ----

    /** Whether this block is part of the War Table. Nobody breaks, places in or blows up one of these. */
    public static boolean covers(Level level, BlockPos pos) {
        CharterRuntime rt = rt();
        if (rt == null) return false;
        SeasonBook.WarTable t = rt.state.season.warTable;
        if (t == null) return false;
        if (t != guardedFor) index(t);
        return Protection.dimension(level).equals(guardedDimension) && GUARDED.contains(pos.asLong());
    }

    private static void index(SeasonBook.WarTable t) {
        GUARDED.clear();
        guardedFor = t;
        guardedDimension = t.dimension;
        for (BlockPos p : BlockPos.betweenClosed(min(t), max(t))) GUARDED.add(p.asLong());
    }

    /** The plate's box: one layer of frame and legs, one of cells, one of banners, and the sign post on the south. */
    static BlockPos min(SeasonBook.WarTable t) {
        int r = t.half + 1;
        return new BlockPos(t.x - r, t.y, t.z - r);
    }

    static BlockPos max(SeasonBook.WarTable t) {
        int r = t.half + 1;
        return new BlockPos(t.x + r, t.y + 2, t.z + r + 1);
    }

    // ---- placing it ----

    /** The cells each side of the middle a plate needs at this scale to show every spot in the pool. */
    public static int halfFor(SeasonBook book, int scale) {
        int[] b = bounds(overworldPool(book));
        int span = Math.max(b[2] - b[0], b[3] - b[1]);
        return (int) Math.ceil(span / 2.0 / scale) + MARGIN;
    }

    /** The smallest scale, a multiple of 16, at which the pool fits on a plate of the largest size. */
    public static int fittingScale(SeasonBook book) {
        int[] b = bounds(overworldPool(book));
        int span = Math.max(b[2] - b[0], b[3] - b[1]);
        int scale = (int) Math.ceil(span / 2.0 / (MAX_HALF - MARGIN));
        return Math.max(16, (scale + 15) / 16 * 16);
    }

    /** Min x, min z, max x, max z of the pool's spot centres. */
    private static int[] bounds(SeasonBook book) {
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (SeasonBook.Spot s : book.spots) {
            int x = s.chunk.x() * 16 + 8;
            int z = s.chunk.z() * 16 + 8;
            minX = Math.min(minX, x);
            minZ = Math.min(minZ, z);
            maxX = Math.max(maxX, x);
            maxZ = Math.max(maxZ, z);
        }
        return new int[]{minX, minZ, maxX, maxZ};
    }

    /** Overworld spots only: the table maps the overworld. */
    private static SeasonBook overworldPool(SeasonBook book) {
        SeasonBook only = new SeasonBook();
        for (SeasonBook.Spot s : book.spots) if (s.chunk.dimension().equals("minecraft:overworld")) only.spots.add(s);
        return only;
    }

    /**
     * Builds the table with its middle cell on {@code at} (the block the operator stands in), replacing any table
     * already standing. Null on success, else the line to tell the operator.
     */
    public static String set(MinecraftServer server, ServerLevel level, BlockPos at, int scale) {
        CharterRuntime rt = rt();
        if (rt == null) return Text.get("season.cmd.none");
        SeasonBook book = rt.state.season;
        SeasonBook pool = overworldPool(book);
        if (pool.spots.isEmpty()) return Text.get("admin.season.table.no_spots");
        int half = Math.max(2, halfFor(pool, scale));
        if (half > MAX_HALF) return Text.get("admin.season.table.too_big", "scale", scale, "fits", fittingScale(pool));
        clear(server);
        int[] b = bounds(pool);
        SeasonBook.WarTable t = new SeasonBook.WarTable();
        t.dimension = Protection.dimension(level);
        t.x = at.getX();
        t.y = at.getY();
        t.z = at.getZ();
        t.scale = scale;
        t.half = half;
        t.centreX = Math.floorDiv(b[0] + b[2], 2);
        t.centreZ = Math.floorDiv(b[1] + b[3], 2);
        ServerLevel overworld = server.overworld();

        BlockPos lo = min(t);
        BlockPos hi = max(t);
        Map<Long, BlockState> before = new HashMap<>();
        for (BlockPos p : BlockPos.betweenClosed(lo, hi)) before.put(p.asLong(), level.getBlockState(p));
        for (BlockPos p : BlockPos.betweenClosed(lo, hi)) level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        int r = half + 1;
        for (int i = -r; i <= r; i++) {
            for (int j = -r; j <= r; j++) {
                // The legs and the top's underside: a solid slab of planks, then the cells framed in planks.
                level.setBlock(new BlockPos(t.x + i, t.y, t.z + j), FRAME.defaultBlockState(), Block.UPDATE_CLIENTS);
                boolean edge = Math.abs(i) == r || Math.abs(j) == r;
                Block top = edge ? (i == 0 && j == -r ? NORTH : FRAME) : cell(overworld, t, i, j);
                level.setBlock(new BlockPos(t.x + i, t.y + 1, t.z + j), top.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        sign(level, new BlockPos(t.x, t.y + 1, t.z + r + 1));
        level.setBlock(new BlockPos(t.x, t.y, t.z + r + 1), FRAME.defaultBlockState(), Block.UPDATE_CLIENTS);
        t.snapshot = NpcWorld.diff(level, before);
        book.warTable = t;
        book.touched();
        dirty = true;
        refresh(server);
        return null;
    }

    /** Takes the table down and puts back what it replaced. False when there was none. */
    public static boolean clear(MinecraftServer server) {
        CharterRuntime rt = rt();
        if (rt == null) return false;
        SeasonBook book = rt.state.season;
        SeasonBook.WarTable t = book.warTable;
        if (t == null) return false;
        ServerLevel level = SeasonWorld.level(server, t.dimension);
        if (level != null) {
            // Banners first: where one stands the snapshot may hold nothing (it was air before the table too).
            for (SeasonBook.Mark m : t.marks) level.setBlock(bannerPos(t, m), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            if (t.snapshot != null) NpcWorld.restore(level, t.snapshot);
        }
        book.warTable = null;
        book.touched();
        GUARDED.clear();
        guardedFor = null;
        guardedDimension = null;
        return true;
    }

    /** The middle block of the table's sign post, south of the plate, readable from the south. */
    private static void sign(ServerLevel level, BlockPos pos) {
        level.setBlock(pos, Blocks.DARK_OAK_SIGN.defaultBlockState().setValue(BlockStateProperties.ROTATION_16, 0), Block.UPDATE_ALL);
        if (!(level.getBlockEntity(pos) instanceof SignBlockEntity sign)) {
            CharterMod.LOG.warn("The War Table sign at {} has no block entity", pos);
            return;
        }
        SignText text = SignText.EMPTY.asMutable()
                .setLine(0, Component.literal(Text.get("season.table.sign.1")))
                .setLine(1, Component.literal(Text.get("season.table.sign.2")))
                .setLine(2, Component.literal(Text.get("season.table.sign.3")))
                .setLine(3, Component.literal(Text.get("season.table.sign.4")))
                .setColor(DyeColor.WHITE)
                .setTextGlowing(true)
                .asImmutable();
        sign.setText(text, net.minecraft.world.level.block.entity.SignTextSlot.FRONT);
        sign.setWaxed(true);
        sign.setChanged();
    }

    // ---- the cells ----

    /** World x and z a cell shows. */
    static int worldX(SeasonBook.WarTable t, int i) {
        return t.centreX + i * t.scale;
    }

    static int worldZ(SeasonBook.WarTable t, int j) {
        return t.centreZ + j * t.scale;
    }

    /** The cell showing this world spot, kept on the plate. */
    static int cellI(SeasonBook.WarTable t, int x) {
        return Math.max(-t.half, Math.min(t.half, Math.round((x - t.centreX) / (float) t.scale)));
    }

    static int cellJ(SeasonBook.WarTable t, int z) {
        return Math.max(-t.half, Math.min(t.half, Math.round((z - t.centreZ) / (float) t.scale)));
    }

    /** The plain cell: gold where the table itself stands, else the colour of the land the cell shows. */
    static Block cell(ServerLevel overworld, SeasonBook.WarTable t, int i, int j) {
        if (t.dimension.equals("minecraft:overworld") && i == cellI(t, t.x) && j == cellJ(t, t.z)
                && Math.abs(t.x - worldX(t, i)) <= t.scale / 2 && Math.abs(t.z - worldZ(t, j)) <= t.scale / 2) return HERE;
        return land(biome(overworld, worldX(t, i), worldZ(t, j)));
    }

    /**
     * The generator's surface biome here, read uncached from the biome source: no chunk is loaded or generated. Biomes
     * are picked in 3D, so it is read high above the ground, where the surface biome holds, not under a mountain.
     */
    private static String biome(ServerLevel level, int x, int z) {
        Holder<Biome> b = level.getUncachedNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(level.getMaxY() - 8), QuartPos.fromBlock(z));
        return b.unwrapKey().map(k -> k.identifier().getPath()).orElse("plains");
    }

    /** A biome's name to the block that reads as it from above. */
    static Block land(String biome) {
        if (biome.contains("caves") || biome.contains("deep_dark")) return Blocks.STONE;
        if (biome.contains("ocean") || biome.contains("river")) return Blocks.CONCRETE.pick(DyeColor.BLUE);
        if (biome.contains("frozen") || biome.contains("snow") || biome.contains("ice") || biome.contains("peaks")) return Blocks.SNOW_BLOCK;
        if (biome.contains("desert") || biome.contains("beach")) return Blocks.SAND;
        if (biome.contains("badlands")) return Blocks.TERRACOTTA;
        if (biome.contains("swamp")) return Blocks.DYED_TERRACOTTA.pick(DyeColor.GREEN);
        if (biome.contains("mushroom")) return Blocks.MYCELIUM;
        if (biome.contains("stony") || biome.contains("windswept") || biome.contains("gravel")) return Blocks.STONE;
        if (biome.contains("forest") || biome.contains("taiga") || biome.contains("jungle") || biome.contains("grove")) return Blocks.CONCRETE.pick(DyeColor.GREEN);
        if (biome.contains("savanna")) return Blocks.DYED_TERRACOTTA.pick(DyeColor.YELLOW);
        return Blocks.GRASS_BLOCK;
    }

    // ---- the banners ----

    private static BlockPos bannerPos(SeasonBook.WarTable t, SeasonBook.Mark m) {
        return new BlockPos(t.x + m.i(), t.y + 2, t.z + m.j());
    }

    /** The banners that should stand: one per held outpost whose holder still exists, nudged off a shared cell. */
    static List<SeasonBook.Mark> wanted(CharterRuntime rt, SeasonBook.WarTable t) {
        SeasonBook book = rt.state.season;
        List<SeasonBook.Mark> out = new ArrayList<>();
        if (!book.running || !rt.knobs.seasonEnabled) return out;
        Set<Long> taken = new LinkedHashSet<>();
        for (SeasonBook.Standing s : book.standing) {
            // Hidden until held: a neutral outpost, turning or not, is never on the table.
            if (s.holder == null) continue;
            Organization org = rt.state.org(s.holder).orElse(null);
            SeasonBook.Spot spot = book.spot(s.spot).orElse(null);
            if (org == null || spot == null || !spot.chunk.dimension().equals("minecraft:overworld")) continue;
            int x = s.stamped ? s.flagX : spot.chunk.x() * 16 + 8;
            int z = s.stamped ? s.flagZ : spot.chunk.z() * 16 + 8;
            int[] cell = free(t, taken, cellI(t, x), cellJ(t, z));
            if (cell == null) continue;
            taken.add(key(cell[0], cell[1]));
            int colour = MapView.colourOf(rt.knobs, org.name(), org.adminKingdom, org.npc);
            out.add(new SeasonBook.Mark(cell[0], cell[1], nearestDye(colour).getName()));
        }
        return out;
    }

    private static long key(int i, int j) {
        return ((long) i << 32) | (j & 0xFFFFFFFFL);
    }

    /** This cell, or the nearest free one round it, on the plate and not the gold one. */
    private static int[] free(SeasonBook.WarTable t, Set<Long> taken, int i, int j) {
        for (int ring = 0; ring <= 2; ring++) {
            for (int di = -ring; di <= ring; di++) {
                for (int dj = -ring; dj <= ring; dj++) {
                    if (Math.max(Math.abs(di), Math.abs(dj)) != ring) continue;
                    int a = i + di;
                    int c = j + dj;
                    if (Math.abs(a) > t.half || Math.abs(c) > t.half || taken.contains(key(a, c))) continue;
                    return new int[]{a, c};
                }
            }
        }
        return null;
    }

    /** The dye whose colour is nearest this RGB, by plain distance. */
    public static DyeColor nearestDye(int rgb) {
        DyeColor best = DyeColor.WHITE;
        long bestD = Long.MAX_VALUE;
        for (DyeColor dye : DyeColor.values()) {
            int c = dye.getTextureDiffuseColor();
            long dr = ((c >> 16) & 0xFF) - ((rgb >> 16) & 0xFF);
            long dg = ((c >> 8) & 0xFF) - ((rgb >> 8) & 0xFF);
            long db = (c & 0xFF) - (rgb & 0xFF);
            long d = dr * dr + dg * dg + db * db;
            if (d < bestD) {
                bestD = d;
                best = dye;
            }
        }
        return best;
    }

    private static DyeColor dye(String name) {
        DyeColor d = DyeColor.byName(name, null);
        return d == null ? DyeColor.WHITE : d;
    }

    private static Block concrete(DyeColor dye) {
        return Blocks.CONCRETE.pick(dye);
    }

    /** Puts the banners right: when the wanted set differs from what stands, the old ones go and the new ones go up. */
    public static void refresh(MinecraftServer server) {
        CharterRuntime rt = rt();
        if (rt == null) return;
        SeasonBook.WarTable t = rt.state.season.warTable;
        if (t == null) return;
        ServerLevel level = SeasonWorld.level(server, t.dimension);
        if (level == null || !level.hasChunkAt(new BlockPos(t.x, t.y, t.z))) return;
        List<SeasonBook.Mark> want = wanted(rt, t);
        if (want.equals(t.marks)) return;
        ServerLevel overworld = server.overworld();
        for (SeasonBook.Mark m : t.marks) {
            level.setBlock(bannerPos(t, m), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(bannerPos(t, m).below(), cell(overworld, t, m.i(), m.j()).defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        for (SeasonBook.Mark m : want) {
            DyeColor d = dye(m.dye());
            level.setBlock(bannerPos(t, m).below(), concrete(d).defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(bannerPos(t, m), Blocks.BANNER.pick(d).defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        t.marks = new ArrayList<>(want);
        rt.state.season.touched();
    }

    /** For the tests and the status line: the banners standing, cell to dye. */
    public static Map<String, String> marks() {
        CharterRuntime rt = rt();
        Map<String, String> out = new LinkedHashMap<>();
        if (rt == null || rt.state.season.warTable == null) return out;
        for (SeasonBook.Mark m : rt.state.season.warTable.marks) out.put(m.i() + "," + m.j(), m.dye());
        return out;
    }

    /** For the tests: the block a mark's banner stands in. */
    public static BlockPos bannerAt(SeasonBook.WarTable t, int i, int j) {
        return new BlockPos(t.x + i, t.y + 2, t.z + j);
    }
}
