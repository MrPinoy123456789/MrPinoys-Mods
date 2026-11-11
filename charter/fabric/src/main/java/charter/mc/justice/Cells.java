package charter.mc.justice;

import charter.contract.Justice;
import charter.grant.AuthorityResolver;
import charter.grant.Power;
import charter.grant.ScopeNeed;
import charter.grant.Who;
import charter.id.CoreId;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.land.Claim;
import charter.land.Core;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.land.Protection;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

import java.util.Locale;

/**
 * Marking, removing and finding cells (PLAN.md §7.4). A faction marks a cell by
 * standing in it and naming it; the space around the marker is flood filled
 * ({@link CellFill}) and must close in by itself, inside the faction's keep, under
 * {@link #MAX_BLOCKS}. Marking needs the judge power over the marker's organization.
 */
public final class Cells {

    /** The largest space a cell may be; a cell is a room, not a hall. */
    public static final int MAX_BLOCKS = 150;
    public static final int MAX_NAME = 24;

    private Cells() {
    }

    /** What marking or removing said: a line for the player and whether it worked. */
    public record Done(boolean ok, String text) {
    }

    private static Done no(String key, Object... pairs) {
        return new Done(false, Text.get(key, pairs));
    }

    public static CellBook book() {
        return CellBook.of(CharterServer.runtime().state);
    }

    /** Marks the space the player stands in as a cell of the keep they stand in. */
    public static Done mark(ServerPlayer player, String rawName) {
        CharterRuntime rt = CharterServer.runtime();
        String name = rawName == null ? "" : rawName.strip();
        if (name.isEmpty() || name.length() > MAX_NAME || name.contains("|")) return no("cell.bad_name", "max", MAX_NAME);
        PlayerId me = new PlayerId(player.getUUID());
        var membership = rt.state.membership(me);
        if (membership.isEmpty()) return no("page.no_org");
        OrgId org = membership.get().org();
        if (!new AuthorityResolver(rt.state, rt.clock.now()).resolve(new Who.AsPlayer(me), org, Power.JUDGE, ScopeNeed.NONE, false).ok()) {
            return no("cell.no_power");
        }
        ServerLevel level = player.level();
        BlockPos feet = player.blockPosition();
        Claim here = Protection.claimAt(level, feet);
        Core keep = here == null || here.core() == null ? null : rt.state.core(here.core()).orElse(null);
        if (keep == null || !keep.isKeep() || !rt.state.root(here.owner).equals(rt.state.root(org))) {
            // With captures on, a cell may stand outside the keep, on open ground near one of the kingdom's keeps.
            Core near = here == null && rt.knobs.captureEnabled ? nearestOwnKeep(rt, level, feet, org) : null;
            if (near == null) return no(rt.knobs.captureEnabled && rt.knobs.cellRangeBlocks > 0 ? "cell.too_far" : "cell.not_your_keep",
                    "range", rt.knobs.cellRangeBlocks);
            return markAt(level, near, feet, name, true);
        }
        return markAt(level, keep, feet, name);
    }

    /** The kingdom's keep nearest this spot, in the same dimension and within {@code cellRangeBlocks}; null if none. */
    public static Core nearestOwnKeep(CharterRuntime rt, Level level, BlockPos at, OrgId org) {
        int range = rt.knobs.cellRangeBlocks;
        if (range <= 0) return null;
        OrgId root = rt.state.root(org);
        String dimension = Protection.dimension(level);
        Core best = null;
        double bestDistance = Double.MAX_VALUE;
        for (Core core : rt.state.coresOf(root)) {
            if (!core.isKeep() || !core.center.dimension().equals(dimension)) continue;
            double d = distance(core, at);
            if (d <= range && d < bestDistance) {
                best = core;
                bestDistance = d;
            }
        }
        return best;
    }

    private static double distance(Core keep, BlockPos at) {
        double dx = keep.center.x() * 16 + 8 - at.getX();
        double dz = keep.center.z() * 16 + 8 - at.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    /**
     * Marks the enclosed space around {@code feet} as a cell of {@code keep}, with no
     * check of who asks: the scenario runner builds a cell and marks it this way.
     */
    public static Done markAt(ServerLevel level, Core keep, BlockPos feet, String name) {
        return markAt(level, keep, feet, name, false);
    }

    /** The same, for a cell on open ground outside the keep when {@code outside} is set. */
    public static Done markAt(ServerLevel level, Core keep, BlockPos feet, String name, boolean outside) {
        CharterRuntime rt = CharterServer.runtime();
        if (book().get(keep.id, name) != null) return no("cell.exists", "name", name);
        String dimension = Protection.dimension(level);
        CellBook.Pos start = new CellBook.Pos(feet.getX(), feet.getY(), feet.getZ());
        CellFill.Result fill = CellFill.fill(space(level, keep.id, outside), start, MAX_BLOCKS);
        if (!fill.ok()) return no(fill.refusal(), "max", MAX_BLOCKS);
        String unsafe = hazard(level, new CellBook.Cell(keep.id, name, dimension, start, fill.blocks(), outside));
        if (unsafe != null) return no(unsafe);
        book().add(new CellBook.Cell(keep.id, name, dimension, start, fill.blocks(), outside));
        return new Done(true, Text.get(outside ? "cell.marked_outside" : "cell.marked", "name", name, "count", fill.blocks().size(),
                "site", rt.describe.core(keep.id)));
    }

    /** The space a cell's flood fill walks: the keep's own chunks, or open ground for a cell outside it. */
    static CellFill.Space space(Level level, CoreId keep, boolean outside) {
        return outside ? new OpenSpace(level) : new LevelSpace(level, keep);
    }

    /**
     * True if an outside cell no longer closes in by itself: a wall was broken or a door left open. The prisoner who
     * walks out through the gap has escaped; one who got out any other way is put back.
     */
    public static boolean breached(Level level, CellBook.Cell cell) {
        if (!cell.outside) return false;
        CellFill.Result fill = CellFill.fill(new OpenSpace(level), cell.spawn, MAX_BLOCKS);
        return !fill.ok() && !CellFill.START_BLOCKED.equals(fill.refusal());
    }

    /** How many live confinements hold someone in this cell now. */
    public static int prisonersIn(CharterRuntime rt, CellBook.Cell cell) {
        long now = rt.clock.now();
        int n = 0;
        for (var c : rt.state.contracts.live()) {
            var held = c.term(charter.contract.Term.Confinement.class);
            if (held == null || c.siegeTimed || !c.subject.isPlayer()) continue;
            if (cell.keep.equals(held.keep()) && cell.name.equalsIgnoreCase(held.cell())
                    && Justice.holding(rt.state, rt.knobs, c.subject.player(), now).isPresent()) n++;
        }
        return n;
    }

    /** Removes a cell of the player's faction, unless someone is held in it. */
    public static Done remove(ServerPlayer player, String name) {
        CharterRuntime rt = CharterServer.runtime();
        PlayerId me = new PlayerId(player.getUUID());
        var membership = rt.state.membership(me);
        if (membership.isEmpty()) return no("page.no_org");
        OrgId org = membership.get().org();
        if (!new AuthorityResolver(rt.state, rt.clock.now()).resolve(new Who.AsPlayer(me), org, Power.JUDGE, ScopeNeed.NONE, false).ok()) {
            return no("cell.no_power");
        }
        for (CellBook.Cell cell : ownCells(rt, org)) {
            if (!cell.name.equalsIgnoreCase(name)) continue;
            if (occupied(rt, cell)) return no("cell.occupied", "name", cell.name);
            book().remove(cell.keep, cell.name);
            return new Done(true, Text.get("cell.removed", "name", cell.name));
        }
        return no("cell.unknown", "name", name);
    }

    /** Every cell in a keep owned by this organization's faction. */
    public static java.util.List<CellBook.Cell> ownCells(CharterRuntime rt, OrgId org) {
        OrgId root = rt.state.root(org);
        java.util.List<CellBook.Cell> out = new java.util.ArrayList<>();
        for (CellBook.Cell cell : book().all()) {
            Core keep = rt.state.core(cell.keep).orElse(null);
            if (keep != null && rt.state.root(keep.owner).equals(root)) out.add(cell);
        }
        return out;
    }

    /** True if a live confinement holds someone in this cell now. */
    public static boolean occupied(CharterRuntime rt, CellBook.Cell cell) {
        long now = rt.clock.now();
        for (var c : rt.state.contracts.live()) {
            var held = c.term(charter.contract.Term.Confinement.class);
            if (held == null || c.siegeTimed || !c.subject.isPlayer()) continue;
            if (cell.keep.equals(held.keep()) && cell.name.equalsIgnoreCase(held.cell())
                    && Justice.holding(rt.state, rt.knobs, c.subject.player(), now).isPresent()) return true;
        }
        return false;
    }

    public static final String UNSAFE = "cell.unsafe";
    public static final String NO_FLOOR = "cell.no_floor";

    /**
     * Why a cell would hurt the one held in it, or null. Every block of a cell has no collision, so lava, water, fire,
     * cobweb, berry bushes and wither roses all used to count as cell space, and a prisoner sent back after each death
     * died again for the whole sentence, dropping their things in the jailer's keep (review 2026-11-08, H5). The blocks
     * around the cell (its floor, walls and roof) may not burn or prick either, and the prisoner must land on a floor.
     */
    public static String hazard(Level level, CellBook.Cell cell) {
        java.util.Set<CellBook.Pos> inside = new java.util.HashSet<>(cell.blocks);
        int[][] around = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        for (CellBook.Pos p : cell.blocks) {
            BlockPos pos = new BlockPos(p.x(), p.y(), p.z());
            if (!level.hasChunkAt(pos)) continue;
            if (hurts(level.getBlockState(pos), true)) return UNSAFE;
            for (int[] d : around) {
                CellBook.Pos next = new CellBook.Pos(p.x() + d[0], p.y() + d[1], p.z() + d[2]);
                if (inside.contains(next)) continue;
                if (hurts(level.getBlockState(new BlockPos(next.x(), next.y(), next.z())), false)) return UNSAFE;
            }
        }
        CellBook.Pos below = new CellBook.Pos(cell.spawn.x(), cell.spawn.y() - 1, cell.spawn.z());
        if (inside.contains(below)) return NO_FLOOR;
        return null;
    }

    /** A block that burns, drowns, slows or pricks: as cell space ({@code open}) any fluid counts too. */
    static boolean hurts(net.minecraft.world.level.block.state.BlockState state, boolean open) {
        if (open && !state.getFluidState().isEmpty()) return true;
        if (state.getFluidState().is(net.minecraft.tags.FluidTags.LAVA)) return true;
        if (state.is(net.minecraft.tags.BlockTags.FIRE) || state.is(net.minecraft.tags.BlockTags.CAMPFIRES)) return true;
        var b = state.getBlock();
        return b == net.minecraft.world.level.block.Blocks.MAGMA_BLOCK || b == net.minecraft.world.level.block.Blocks.CACTUS
                || b == net.minecraft.world.level.block.Blocks.COBWEB || b == net.minecraft.world.level.block.Blocks.SWEET_BERRY_BUSH
                || b == net.minecraft.world.level.block.Blocks.WITHER_ROSE || b == net.minecraft.world.level.block.Blocks.POWDER_SNOW
                || b == net.minecraft.world.level.block.Blocks.POINTED_DRIPSTONE || b == net.minecraft.world.level.block.Blocks.LAVA_CAULDRON;
    }

    /** The world as the flood fill sees it: bodies pass where there is no collision; the keep is the faction's claimed chunks. */
    private record LevelSpace(Level level, CoreId keep) implements CellFill.Space {
        @Override
        public boolean passable(int x, int y, int z) {
            BlockPos pos = new BlockPos(x, y, z);
            if (!level.isInWorldBounds(pos) || !level.hasChunkAt(pos)) return true;
            return level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
        }

        @Override
        public boolean inKeep(int x, int y, int z) {
            BlockPos pos = new BlockPos(x, y, z);
            if (!level.isInWorldBounds(pos) || !level.hasChunkAt(pos)) return false;
            Claim claim = Protection.claimAt(level, pos);
            return claim != null && keep.equals(claim.core());
        }
    }

    /**
     * Open ground for a cell outside a keep: any land nobody has claimed. A fill that reaches someone's claim has leaked,
     * so a cell can never borrow a keep's protected wall.
     */
    private record OpenSpace(Level level) implements CellFill.Space {
        @Override
        public boolean passable(int x, int y, int z) {
            BlockPos pos = new BlockPos(x, y, z);
            if (!level.isInWorldBounds(pos) || !level.hasChunkAt(pos)) return true;
            return level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
        }

        @Override
        public boolean inKeep(int x, int y, int z) {
            BlockPos pos = new BlockPos(x, y, z);
            if (!level.isInWorldBounds(pos) || !level.hasChunkAt(pos)) return false;
            return Protection.claimAt(level, pos) == null;
        }
    }

    /** The lower case name used to match cells typed by players. */
    public static String norm(String name) {
        return name == null ? "" : name.strip().toLowerCase(Locale.ROOT);
    }
}
