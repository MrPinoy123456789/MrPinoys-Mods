package pocketdungeons;

import java.util.ArrayDeque;
import java.util.BitSet;
import java.util.EnumSet;
import java.util.Set;

/**
 * Proves a carved Hollow block by block (decision 2026-11-06, rule 8). The first question is whether a player can walk
 * it, not whether its air is connected: a shaft is connected air you can fall down and never climb.
 *
 * <p>A plain walker steps up one block, drops any distance, and jumps a gap of up to four. Answers are what a player
 * brings: blocks go anywhere the air goes (and stand in for ladders and wings), a pickaxe opens a Seal, and a water
 * bucket turns lava to stone.
 *
 * <p>Pure.
 */
final class HollowWalk {

    /** What a player brought. */
    enum Answer { BLOCKS, PICKAXE, BUCKET }

    private static final int[][] DIRECTIONS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int JUMP = 4;
    /** A diagonal step is 1.4 blocks, so three of them is as far as a sprint jump carries. */
    private static final int DIAGONAL_JUMP = 3;
    private static final int[][] DIAGONALS = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    private HollowWalk() {}

    /** The first thing wrong with this shape, or {@code null} when it is proved. */
    static String prove(HollowShape shape) {
        int heart = indexOf(shape, "heart");
        int hall = indexOf(shape, "hall");
        for (int i = 0; i < shape.chambers.size(); i++) {
            if (start(shape, shape.chambers.get(i)) < 0) {
                return "chamber " + i + " has no floor to stand on";
            }
        }
        // Empty handed, nobody passes the first gate.
        for (int i = 0; i < 3; i++) {
            BitSet walked = reach(shape, shape.chambers.get(i), EnumSet.noneOf(Answer.class), null);
            if (touches(shape, walked, shape.chambers.get(hall)) || touches(shape, walked, shape.chambers.get(heart))) {
                return "a walker reaches the Hall or the Heart empty handed";
            }
            if (!touches(shape, walked, shape.chambers.get(3)) || !touches(shape, walked, shape.chambers.get(4))) {
                return "the top ring does not join up";
            }
        }
        if (touches(shape, reach(shape, shape.chambers.get(hall), EnumSet.noneOf(Answer.class), null),
                shape.chambers.get(heart))) {
            return "a walker reaches the Heart from the Hall empty handed";
        }
        // Every way, with the other way of its gate shut, opens to its own answer.
        for (HollowShape.Way way : shape.ways) {
            HollowShape.Way other = other(shape, way);
            BitSet shut = new BitSet(shape.kinds.length);
            for (int cell : other.cells()) {
                shut.set(cell);
            }
            BitSet walked = reach(shape, shape.chambers.get(way.from()), Set.of(answerFor(way.type())), shut);
            if (!touches(shape, walked, shape.chambers.get(way.to()))) {
                return "the " + way.type() + " at gate " + way.gate() + " does not open to its answer";
            }
        }
        String pad = heartPad(shape);
        if (pad != null) {
            return pad;
        }
        // Whatever you stand on, an Exit can be reached on foot: every chamber, and the bottom of every pit.
        for (HollowShape.Chamber chamber : shape.chambers) {
            if (!reachesExit(shape, reach(shape, chamber, EnumSet.noneOf(Answer.class), null))) {
                return "no way out on foot from the " + chamber.role();
            }
        }
        for (HollowShape.Way way : shape.ways) {
            if (way.pit() != null) {
                HollowShape.Chamber pit = new HollowShape.Chamber("pit", way.pit()[0], way.pit()[1], way.pit()[2], 3);
                if (!reachesExit(shape, reach(shape, pit, EnumSet.noneOf(Answer.class), null))) {
                    return "no way out of a pit";
                }
            }
        }
        return null;
    }

    /** The barrel, the chest and the clear Exit need open air on rock, and a spawner needs rock under it. */
    private static String heartPad(HollowShape shape) {
        HollowShape.Chamber heart = shape.chamber("heart");
        for (int dx = -4; dx <= 4; dx += 4) {
            if (shape.kind(heart.x() + dx, heart.y(), heart.z() - 4) != HollowShape.AIR
                    || shape.kind(heart.x() + dx, heart.y() - 1, heart.z() - 4) == HollowShape.AIR) {
                return "the Heart has no room for its rewards";
            }
        }
        for (int[] spawner : shape.heartSpawners) {
            if (shape.kind(spawner[0], spawner[1] - 1, spawner[2]) != HollowShape.ROCK) {
                return "a Heart spawner is not on rock";
            }
        }
        return null;
    }

    private static HollowShape.Way other(HollowShape shape, HollowShape.Way way) {
        for (HollowShape.Way candidate : shape.ways) {
            if (candidate != way && candidate.gate() == way.gate()) {
                return candidate;
            }
        }
        throw new IllegalStateException("a gate has two ways");
    }

    private static Answer answerFor(HollowShape.GateType type) {
        return switch (type) {
            case CHASM, CLIFF -> Answer.BLOCKS;
            case LAVA -> Answer.BUCKET;
            case SEAL -> Answer.PICKAXE;
        };
    }

    private static int indexOf(HollowShape shape, String role) {
        for (int i = 0; i < shape.chambers.size(); i++) {
            if (shape.chambers.get(i).role().equals(role)) {
                return i;
            }
        }
        throw new IllegalStateException("no " + role);
    }

    /** Everywhere a player can stand, from a chamber's floor, with these answers and with {@code shut} closed. */
    static BitSet reach(HollowShape shape, HollowShape.Chamber from, Set<Answer> answers, BitSet shut) {
        BitSet seen = new BitSet(shape.kinds.length);
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        int first = start(shape, from);
        if (first < 0) {
            return seen;
        }
        seen.set(first);
        queue.add(first);
        Grid grid = new Grid(shape, answers, shut);
        while (!queue.isEmpty()) {
            int at = queue.poll();
            int x = at % HollowShape.SIZE_X;
            int rest = at / HollowShape.SIZE_X;
            int z = rest % HollowShape.SIZE_Z;
            int y = rest / HollowShape.SIZE_Z;
            for (int[] d : DIRECTIONS) {
                grid.walk(x, y, z, d[0], d[1], seen, queue);
            }
            for (int[] d : DIAGONALS) {
                grid.jump(x, y, z, d[0], d[1], DIAGONAL_JUMP, seen, queue);
            }
            if (answers.contains(Answer.BLOCKS)) {
                // Blocks reach anywhere a body fits: up a pillar, or out along a bridge.
                for (int[] d : DIRECTIONS) {
                    add(grid, x + d[0], y, z + d[1], seen, queue);
                }
                add(grid, x, y + 1, z, seen, queue);
                add(grid, x, y - 1, z, seen, queue);
            }
        }
        return seen;
    }

    private static void add(Grid grid, int x, int y, int z, BitSet seen, ArrayDeque<Integer> queue) {
        if (grid.body(x, y, z)) {
            int index = HollowShape.index(x, y, z);
            if (!seen.get(index)) {
                seen.set(index);
                queue.add(index);
            }
        }
    }

    /** The standing spot nearest a chamber's centre, as an index, or -1. */
    private static int start(HollowShape shape, HollowShape.Chamber chamber) {
        Grid grid = new Grid(shape, Set.of(), null);
        for (int r = 0; r <= 5; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (grid.stand(chamber.x() + dx, chamber.y(), chamber.z() + dz)) {
                        return HollowShape.index(chamber.x() + dx, chamber.y(), chamber.z() + dz);
                    }
                }
            }
        }
        return -1;
    }

    private static boolean touches(HollowShape shape, BitSet walked, HollowShape.Chamber chamber) {
        int r = Math.max(2, chamber.radius() / 2);
        for (int x = chamber.x() - r; x <= chamber.x() + r; x++) {
            for (int z = chamber.z() - r; z <= chamber.z() + r; z++) {
                for (int y = chamber.y(); y <= chamber.y() + 1; y++) {
                    if (HollowShape.inside(x, y, z) && walked.get(HollowShape.index(x, y, z))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean reachesExit(HollowShape shape, BitSet walked) {
        for (int[] exit : shape.exits) {
            for (int x = exit[0] - 2; x <= exit[0] + 2; x++) {
                for (int z = exit[2] - 2; z <= exit[2] + 2; z++) {
                    if (HollowShape.inside(x, exit[1], z) && walked.get(HollowShape.index(x, exit[1], z))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** What a body can do in one shape with one set of answers. */
    private record Grid(HollowShape shape, Set<Answer> answers, BitSet shut) {

        private boolean closed(int x, int y, int z) {
            return shut != null && HollowShape.inside(x, y, z) && shut.get(HollowShape.index(x, y, z));
        }

        boolean open(int x, int y, int z) {
            if (!HollowShape.inside(x, y, z) || closed(x, y, z)) {
                return false;
            }
            byte kind = shape.kind(x, y, z);
            return kind == HollowShape.AIR || (kind == HollowShape.SEAL && answers.contains(Answer.PICKAXE));
        }

        boolean solid(int x, int y, int z) {
            byte kind = shape.kind(x, y, z);
            if (kind == HollowShape.LAVA) {
                return answers.contains(Answer.BUCKET);
            }
            return kind != HollowShape.AIR;
        }

        boolean body(int x, int y, int z) {
            return open(x, y, z) && open(x, y + 1, z);
        }

        boolean stand(int x, int y, int z) {
            return body(x, y, z) && solid(x, y - 1, z);
        }

        void walk(int x, int y, int z, int dx, int dz, BitSet seen, ArrayDeque<Integer> queue) {
            int nx = x + dx;
            int nz = z + dz;
            if (stand(nx, y + 1, nz) && open(x, y + 2, z)) {
                mark(nx, y + 1, nz, seen, queue);
            }
            if (body(nx, y, nz)) {
                land(nx, y, nz, seen, queue);
            }
            jump(x, y, z, dx, dz, JUMP, seen, queue);
        }

        /** A running jump: the air along the way must be clear at head height. */
        void jump(int x, int y, int z, int dx, int dz, int reach, BitSet seen, ArrayDeque<Integer> queue) {
            for (int k = 2; k <= reach; k++) {
                int ax = x + dx * (k - 1);
                int az = z + dz * (k - 1);
                if (!open(ax, y, az) || !open(ax, y + 1, az) || !open(ax, y + 2, az)) {
                    return;
                }
                int tx = x + dx * k;
                int tz = z + dz * k;
                if (body(tx, y, tz)) {
                    land(tx, y, tz, seen, queue);
                }
            }
        }

        /** Falls from a column's open spot to the first floor. Falling never hurts here; a pit is not a wall. */
        private void land(int x, int y, int z, BitSet seen, ArrayDeque<Integer> queue) {
            int at = y;
            while (at > 0 && open(x, at - 1, z) && !solid(x, at - 1, z)) {
                at--;
            }
            if (stand(x, at, z)) {
                mark(x, at, z, seen, queue);
            }
        }

        private void mark(int x, int y, int z, BitSet seen, ArrayDeque<Integer> queue) {
            int index = HollowShape.index(x, y, z);
            if (!seen.get(index)) {
                seen.set(index);
                queue.add(index);
            }
        }
    }
}
