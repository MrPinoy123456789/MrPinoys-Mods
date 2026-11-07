package pocketdungeons;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Random;

/**
 * Carves a Hollow from a seed (decision 2026-11-06). Paths come first: walkable ribbons are laid on every link, chambers
 * and tunnels form around them, then the gates close the ways on, and a skin of rock is grown over whatever is open. A
 * seed that {@link HollowWalk} cannot prove is thrown away and the next one tried.
 *
 * <p>The shape is a Braid: three arrivals feed a top ring, the first gate leads to the Hall, the second to the Heart. At
 * each gate one way is a {@link HollowShape.GateType#SEAL} and the other answers to blocks, so a pair never shares an
 * answer.
 *
 * <p>Pure: no Minecraft imports. SPIKE: not wired into wild mode.
 */
final class HollowGenerator {

    static final int MAX_TRIES = 24;

    private static final int MARGIN = 5;
    private static final int ROOF = HollowShape.SIZE_Y - 4;
    private static final int TUNNEL_HEIGHT = 4;
    private static final double GRADE = 1.5;
    private static final int SPAN = 14;
    private static final int CLIFF_HEIGHT = 6;
    private static final int PIT_DEPTH = 7;
    private static final int SKIN = 2;
    /** Blocks of rock a gate keeps from any chamber's edge. */
    private static final int CLEAR = 4;
    /** Blocks of rock kept between two tunnels that do not meet. */
    private static final int APART = 6;

    private static final int GALLERY = 3;
    private static final int POCKET_A = 4;
    private static final int HALL = 5;
    private static final int POCKET_B = 6;
    private static final int POCKET_C = 7;
    private static final int HEART = 8;

    private HollowGenerator() {}

    /** The proved shape and how many seeds it took. */
    record Result(HollowShape shape, int tries) {}

    /** The first proved shape from {@code seed}, or {@code null} if none of {@link #MAX_TRIES} passes. */
    static Result generate(long seed) {
        for (int i = 0; i < MAX_TRIES; i++) {
            HollowShape shape = attempt(seed + i * 0x9E3779B97F4A7C15L);
            if (shape != null && HollowWalk.prove(shape) == null) {
                return new Result(shape, i + 1);
            }
        }
        return null;
    }

    /** One seed's cave, unproved, or {@code null} when its parts do not fit. */
    static HollowShape attempt(long seed) {
        Random random = new Random(seed);
        HollowShape shape = new HollowShape(seed);
        addChambers(shape, random);
        Noise noise = new Noise(random.nextLong());
        for (HollowShape.Chamber chamber : shape.chambers) {
            carveChamber(shape, chamber, noise);
        }

        HollowShape.GateType[] firstOpen = {HollowShape.GateType.CHASM, HollowShape.GateType.CLIFF,
                HollowShape.GateType.LAVA};
        HollowShape.GateType[] secondOpen = {HollowShape.GateType.CHASM, HollowShape.GateType.LAVA};
        boolean sealFirst = random.nextBoolean();
        boolean sealSecond = random.nextBoolean();
        HollowShape.GateType one = firstOpen[random.nextInt(firstOpen.length)];
        HollowShape.GateType two = secondOpen[random.nextInt(secondOpen.length)];
        // The gated links go first: they need the most room, and the plain ones can bend around them.
        Object[][] links = {
                {GALLERY, HALL, sealFirst ? HollowShape.GateType.SEAL : one},
                {POCKET_A, HALL, sealFirst ? one : HollowShape.GateType.SEAL},
                {POCKET_B, HEART, sealSecond ? HollowShape.GateType.SEAL : two},
                {POCKET_C, HEART, sealSecond ? two : HollowShape.GateType.SEAL},
                {0, GALLERY, null}, {1, GALLERY, null}, {2, GALLERY, null}, {1, POCKET_A, null},
                {HALL, POCKET_B, null}, {HALL, POCKET_C, null}};
        List<Ribbon> ribbons = new ArrayList<>();
        for (Object[] link : links) {
            Ribbon ribbon = Ribbon.plan(shape, (int) link[0], (int) link[1], (HollowShape.GateType) link[2], ribbons,
                    random);
            if (ribbon == null) {
                return null;
            }
            ribbons.add(ribbon);
        }
        for (Ribbon ribbon : ribbons) {
            ribbon.carve(shape);
        }
        for (Ribbon ribbon : ribbons) {
            ribbon.layTread(shape);
        }
        for (Ribbon ribbon : ribbons) {
            if (ribbon.type != null && !ribbon.closeGate(shape)) {
                return null;
            }
        }
        growSkin(shape);
        for (int i = 0; i < 3; i++) {
            shape.exits.add(pad(shape.chambers.get(i)));
        }
        shape.exits.add(pad(shape.chambers.get(HALL)));
        shape.exits.add(pad(shape.chambers.get(HEART)));
        return shape;
    }

    private static int[] pad(HollowShape.Chamber chamber) {
        return new int[] {chamber.x(), chamber.y(), chamber.z()};
    }

    /** The nine chambers of the Braid, turned by a random angle, each floor a step down the descent. */
    private static void addChambers(HollowShape shape, Random random) {
        double turn = random.nextDouble() * Math.PI * 2.0;
        add(shape, random, "arrival", turn, 0.0, 30, 36, 7);
        add(shape, random, "arrival", turn, 2.1, 30, 36, 7);
        add(shape, random, "arrival", turn, 4.2, 30, 36, 7);
        add(shape, random, "gallery", turn, 2.1, 12, 35, 8);
        add(shape, random, "pocket", turn, 3.15, 29, 28, 7);
        add(shape, random, "hall", turn, 5.2, 26, 22, 10);
        add(shape, random, "pocket", turn, 6.2, 30, 19, 7);
        add(shape, random, "pocket", turn, 4.3, 30, 13, 7);
        add(shape, random, "heart", turn, 2.2, 14, 6, 10);
    }

    private static void add(HollowShape shape, Random random, String role, double turn, double angle, double ring,
                            int floor, int radius) {
        double a = turn + angle;
        int x = (int) Math.round(HollowShape.SIZE_X / 2.0 + ring * Math.cos(a)) + random.nextInt(5) - 2;
        int z = (int) Math.round(HollowShape.SIZE_Z / 2.0 + ring * Math.sin(a)) + random.nextInt(5) - 2;
        int edge = MARGIN + radius;
        x = Math.max(edge, Math.min(HollowShape.SIZE_X - 1 - edge, x));
        z = Math.max(edge, Math.min(HollowShape.SIZE_Z - 1 - edge, z));
        shape.chambers.add(new HollowShape.Chamber(role, x, floor + random.nextInt(3) - 1, z, radius));
    }

    /** A dome over a flat floor, its edge roughened by noise. The floor stays flat, so mobs path and spawners stand. */
    private static void carveChamber(HollowShape shape, HollowShape.Chamber c, Noise noise) {
        int r = c.radius() + 2;
        int high = (int) Math.round(c.radius() * 0.7) + 3;
        for (int x = c.x() - r; x <= c.x() + r; x++) {
            for (int z = c.z() - r; z <= c.z() + r; z++) {
                for (int y = c.y(); y <= Math.min(ROOF, c.y() + high); y++) {
                    double dx = (x - c.x()) / (double) c.radius();
                    double dz = (z - c.z()) / (double) c.radius();
                    double dy = (y - c.y()) / (double) high;
                    if (dx * dx + dz * dz + dy * dy + 0.22 * noise.at(x, y, z) < 1.0
                            && HollowShape.inside(x, y, z)) {
                        shape.set(x, y, z, HollowShape.AIR);
                    }
                }
            }
        }
    }

    /** Grows {@link #SKIN} layers of rock over everything open or gated. Only {@code VOID} becomes rock. */
    private static void growSkin(HollowShape shape) {
        BitSet front = new BitSet(shape.kinds.length);
        for (int i = 0; i < shape.kinds.length; i++) {
            if (shape.kinds[i] != HollowShape.VOID) {
                front.set(i);
            }
        }
        int[][] sides = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        for (int layer = 0; layer < SKIN; layer++) {
            BitSet next = new BitSet(shape.kinds.length);
            for (int y = 0; y < HollowShape.SIZE_Y; y++) {
                for (int z = 0; z < HollowShape.SIZE_Z; z++) {
                    for (int x = 0; x < HollowShape.SIZE_X; x++) {
                        if (!front.get(HollowShape.index(x, y, z))) {
                            continue;
                        }
                        for (int[] side : sides) {
                            int nx = x + side[0];
                            int ny = y + side[1];
                            int nz = z + side[2];
                            if (HollowShape.inside(nx, ny, nz) && shape.kind(nx, ny, nz) == HollowShape.VOID) {
                                shape.set(nx, ny, nz, HollowShape.ROCK);
                                next.set(HollowShape.index(nx, ny, nz));
                            }
                        }
                    }
                }
            }
            front = next;
        }
    }

    /** A walkable line between two chambers, its grade held to a player's step. */
    private static final class Ribbon {
        final int from;
        final int to;
        final HollowShape.GateType type;
        final List<int[]> points;
        final int spanStart;
        final int spanEnd;
        final int flat;

        private Ribbon(int from, int to, HollowShape.GateType type, List<int[]> points, int spanStart, int spanEnd,
                       int flat) {
            this.from = from;
            this.to = to;
            this.type = type;
            this.points = points;
            this.spanStart = spanStart;
            this.spanEnd = spanEnd;
            this.flat = flat;
        }

        /** Plans the line, bowing it either way until it fits and touches nothing. {@code null} if it never does. */
        static Ribbon plan(HollowShape shape, int from, int to, HollowShape.GateType type, List<Ribbon> laid,
                           Random random) {
            HollowShape.Chamber a = shape.chambers.get(from);
            HollowShape.Chamber b = shape.chambers.get(to);
            double sign = random.nextBoolean() ? 1.0 : -1.0;
            for (double bow = 0.0; bow <= 33.0; bow += 3.0) {
                for (double side : new double[] {sign, -sign}) {
                    List<int[]> line = line(a, b, bow * side);
                    Ribbon ribbon = line == null ? null : shaped(shape, a, b, from, to, type, line);
                    if (ribbon != null && !ribbon.clashes(shape, laid)) {
                        return ribbon;
                    }
                }
            }
            return null;
        }

        /**
         * Whether this line would open a way that is not on the plan: through a third chamber, or into another ribbon
         * away from the chambers they share. Keeping them apart here is what makes a gate mean something.
         */
        boolean clashes(HollowShape shape, List<Ribbon> laid) {
            for (int[] p : points) {
                boolean inChamber = false;
                for (int i = 0; i < shape.chambers.size(); i++) {
                    HollowShape.Chamber c = shape.chambers.get(i);
                    boolean near = distance(p, c) <= c.radius() + APART / 2;
                    if (i == from || i == to) {
                        inChamber |= near;
                    } else if (near && p[1] + TUNNEL_HEIGHT + SKIN >= c.y()
                            && p[1] - SKIN - 1 <= c.y() + (int) Math.round(c.radius() * 0.7) + 3) {
                        return true;
                    }
                }
                if (inChamber) {
                    continue;
                }
                for (Ribbon other : laid) {
                    for (int[] q : other.points) {
                        if (Math.abs(p[0] - q[0]) <= APART && Math.abs(p[2] - q[2]) <= APART
                                && Math.abs(p[1] - q[1]) <= TUNNEL_HEIGHT + SKIN + 1) {
                            return true;
                        }
                    }
                }
            }
            return false;
        }

        /**
         * Sets each point's height: a slope down to the span, flat over it, and a slope on, or a cliff for a cliff. The
         * span sits in the rock between the two chambers, because a gate inside a chamber closes nothing. {@code null}
         * when the line is too short for its grade, or the span runs into a chamber.
         */
        private static Ribbon shaped(HollowShape shape, HollowShape.Chamber a, HollowShape.Chamber b, int from, int to,
                                     HollowShape.GateType type, List<int[]> line) {
            int n = line.size();
            if (type == null) {
                if (Math.abs(a.y() - b.y()) * GRADE > n) {
                    return null;
                }
                for (int i = 0; i < n; i++) {
                    line.get(i)[1] = lerp(a.y(), b.y(), i, n - 1);
                }
                return new Ribbon(from, to, null, line, n, n, 0);
            }
            int clearA = 0;
            while (clearA < n && distance(line.get(clearA), a) <= a.radius() + CLEAR) {
                clearA++;
            }
            int clearB = n - 1;
            while (clearB >= 0 && distance(line.get(clearB), b) <= b.radius() + CLEAR) {
                clearB--;
            }
            if (clearB - clearA < SPAN) {
                return null;
            }
            int start = (clearA + clearB - SPAN) / 2;
            int end = start + SPAN;
            int rest = n - 1 - end;
            int flat = type == HollowShape.GateType.CLIFF ? b.y() - CLIFF_HEIGHT
                    : lerp(a.y(), b.y(), start, start + rest);
            if (Math.abs(a.y() - flat) * GRADE > start
                    || (type != HollowShape.GateType.CLIFF && Math.abs(flat - b.y()) * GRADE > rest)) {
                return null;
            }
            for (int i = 0; i < n; i++) {
                int[] p = line.get(i);
                if (i < start) {
                    p[1] = lerp(a.y(), flat, i, start);
                } else if (i <= end) {
                    p[1] = flat;
                } else if (type == HollowShape.GateType.CLIFF) {
                    p[1] = b.y();
                } else {
                    p[1] = lerp(flat, b.y(), i - end, rest);
                }
            }
            for (HollowShape.Chamber c : shape.chambers) {
                int depth = type == HollowShape.GateType.CHASM ? PIT_DEPTH : 0;
                if (flat + TUNNEL_HEIGHT + SKIN < c.y()
                        || flat - depth - SKIN - 1 > c.y() + (int) Math.round(c.radius() * 0.7) + 3) {
                    continue;
                }
                for (int i = start; i <= end; i++) {
                    if (distance(line.get(i), c) <= c.radius() + CLEAR) {
                        return null;
                    }
                }
            }
            return new Ribbon(from, to, type, line, start, end, flat);
        }

        private static double distance(int[] p, HollowShape.Chamber c) {
            return Math.hypot(p[0] - c.x(), p[2] - c.z());
        }

        private static int lerp(int a, int b, int i, int n) {
            return n <= 0 ? b : (int) Math.round(a + (b - a) * (double) i / n);
        }

        /** The line's columns, one block apart and joined side on, or {@code null} if it leaves the safe box. */
        private static List<int[]> line(HollowShape.Chamber a, HollowShape.Chamber b, double bow) {
            double dx = b.x() - a.x();
            double dz = b.z() - a.z();
            double length = Math.max(1.0, Math.hypot(dx, dz));
            double sideX = -dz / length;
            double sideZ = dx / length;
            List<int[]> out = new ArrayList<>();
            int steps = (int) (length * 6.0) + 40;
            for (int i = 0; i <= steps; i++) {
                double t = (double) i / steps;
                double push = bow * Math.sin(Math.PI * t);
                int x = (int) Math.round(a.x() + dx * t + sideX * push);
                int z = (int) Math.round(a.z() + dz * t + sideZ * push);
                if (x < MARGIN + 4 || x >= HollowShape.SIZE_X - MARGIN - 4
                        || z < MARGIN + 4 || z >= HollowShape.SIZE_Z - MARGIN - 4) {
                    return null;
                }
                if (out.isEmpty()) {
                    out.add(new int[] {x, 0, z});
                    continue;
                }
                int[] last = out.get(out.size() - 1);
                if (last[0] != x) {
                    out.add(new int[] {x, 0, last[2]});
                }
                if (out.get(out.size() - 1)[2] != z) {
                    out.add(new int[] {x, 0, z});
                }
            }
            return out;
        }

        private static void disc(int radiusSquared, int range, java.util.function.BiConsumer<Integer, Integer> cell) {
            for (int dx = -range; dx <= range; dx++) {
                for (int dz = -range; dz <= range; dz++) {
                    if (dx * dx + dz * dz <= radiusSquared) {
                        cell.accept(dx, dz);
                    }
                }
            }
        }

        void carve(HollowShape shape) {
            for (int[] p : points) {
                disc(5, 2, (dx, dz) -> {
                    for (int y = p[1]; y < p[1] + TUNNEL_HEIGHT; y++) {
                        shape.set(p[0] + dx, y, p[2] + dz, HollowShape.AIR);
                    }
                });
            }
            if (type == HollowShape.GateType.CLIFF) {
                int[] face = points.get(spanEnd);
                int top = points.get(Math.min(points.size() - 1, spanEnd + 1))[1];
                disc(5, 2, (dx, dz) -> {
                    for (int y = face[1]; y < top + TUNNEL_HEIGHT; y++) {
                        shape.set(face[0] + dx, y, face[2] + dz, HollowShape.AIR);
                    }
                });
            }
        }

        /** Floors the ribbon, so a tunnel crossing above a cave keeps its footing. */
        void layTread(HollowShape shape) {
            for (int i = 0; i < points.size(); i++) {
                int[] p = points.get(i);
                if (type == HollowShape.GateType.CLIFF && i == spanEnd) {
                    continue;
                }
                disc(5, 2, (dx, dz) -> shape.set(p[0] + dx, p[1] - 1, p[2] + dz, HollowShape.ROCK));
            }
        }

        /** Closes this way. {@code false} when the gate does not fit. */
        boolean closeGate(HollowShape shape) {
            List<Integer> cells = new ArrayList<>();
            int[] pit = null;
            // A slope's tread spills two blocks ahead of it, so the flat span is cleared again before it is closed.
            for (int i = spanStart; i <= spanEnd; i++) {
                int[] p = points.get(i);
                disc(5, 2, (dx, dz) -> {
                    for (int y = flat; y < flat + TUNNEL_HEIGHT; y++) {
                        shape.set(p[0] + dx, y, p[2] + dz, HollowShape.AIR);
                    }
                    shape.set(p[0] + dx, flat - 1, p[2] + dz, HollowShape.ROCK);
                });
            }
            switch (type) {
                case CHASM -> {
                    if (flat - PIT_DEPTH - SKIN - 1 < 0) {
                        return false;
                    }
                    for (int i = spanStart; i <= spanEnd; i++) {
                        int[] p = points.get(i);
                        disc(10, 3, (dx, dz) -> {
                            for (int y = flat - PIT_DEPTH; y < flat; y++) {
                                shape.set(p[0] + dx, y, p[2] + dz, HollowShape.AIR);
                            }
                        });
                    }
                    int[] mid = points.get((spanStart + spanEnd) / 2);
                    pit = new int[] {mid[0], flat - PIT_DEPTH, mid[2]};
                    shape.exits.add(pit);
                }
                case LAVA -> {
                    // Short of the span's ends: a slope past them would let the lava run downhill.
                    for (int i = spanStart + 3; i <= spanEnd - 3; i++) {
                        int[] p = points.get(i);
                        disc(5, 2, (dx, dz) -> shape.set(p[0] + dx, flat - 1, p[2] + dz, HollowShape.LAVA));
                    }
                }
                case CLIFF -> { }
                case SEAL -> {
                    // A diagonal runs more points per block, so the plug stays well inside the flat span.
                    for (int i = spanStart + 5; i <= spanEnd - 5; i++) {
                        int[] p = points.get(i);
                        disc(10, 3, (dx, dz) -> {
                            for (int y = flat; y <= flat + TUNNEL_HEIGHT + 1; y++) {
                                if (shape.kind(p[0] + dx, y, p[2] + dz) == HollowShape.AIR) {
                                    shape.set(p[0] + dx, y, p[2] + dz, HollowShape.ROCK);
                                }
                            }
                        });
                    }
                    for (int i = spanStart; i <= spanEnd; i++) {
                        int[] p = points.get(i);
                        for (int y = flat; y < flat + 2; y++) {
                            if (shape.kind(p[0], y, p[2]) == HollowShape.ROCK) {
                                shape.set(p[0], y, p[2], HollowShape.SEAL);
                            }
                        }
                    }
                }
                default -> throw new IllegalStateException();
            }
            int first = type == HollowShape.GateType.CLIFF ? spanEnd - 1 : spanStart;
            int last = type == HollowShape.GateType.CLIFF ? spanEnd + 1 : spanEnd;
            for (int i = first; i <= last; i++) {
                int[] p = points.get(i);
                disc(10, 3, (dx, dz) -> {
                    for (int y = flat - 1; y <= flat + TUNNEL_HEIGHT; y++) {
                        cells.add(HollowShape.index(clamp(p[0] + dx, HollowShape.SIZE_X), clamp(y, HollowShape.SIZE_Y),
                                clamp(p[2] + dz, HollowShape.SIZE_Z)));
                    }
                });
            }
            shape.ways.add(new HollowShape.Way(to == HALL ? 1 : 2, type, from, to,
                    cells.stream().mapToInt(Integer::intValue).toArray(), pit));
            return true;
        }

        private static int clamp(int v, int size) {
            return Math.max(0, Math.min(size - 1, v));
        }
    }

    /** Smooth value noise in about -1 to 1, from a hash of lattice points eight blocks apart. */
    private static final class Noise {
        private final long seed;

        Noise(long seed) {
            this.seed = seed;
        }

        double at(int x, int y, int z) {
            int cx = Math.floorDiv(x, 8);
            int cy = Math.floorDiv(y, 8);
            int cz = Math.floorDiv(z, 8);
            double fx = smooth(Math.floorMod(x, 8) / 8.0);
            double fy = smooth(Math.floorMod(y, 8) / 8.0);
            double fz = smooth(Math.floorMod(z, 8) / 8.0);
            double total = 0.0;
            for (int i = 0; i < 8; i++) {
                int ox = i & 1;
                int oy = (i >> 1) & 1;
                int oz = (i >> 2) & 1;
                total += hash(cx + ox, cy + oy, cz + oz) * (ox == 1 ? fx : 1.0 - fx) * (oy == 1 ? fy : 1.0 - fy)
                        * (oz == 1 ? fz : 1.0 - fz);
            }
            return total;
        }

        private static double smooth(double t) {
            return t * t * (3.0 - 2.0 * t);
        }

        private double hash(int x, int y, int z) {
            long h = seed ^ (x * 0x8CB92BA72F3D8DD7L) ^ (y * 0xC2B2AE3D27D4EB4FL) ^ (z * 0x9E3779B185EBCA87L);
            h = (h ^ (h >>> 29)) * 0xBF58476D1CE4E5B9L;
            h = (h ^ (h >>> 32)) * 0x94D049BB133111EBL;
            return ((h ^ (h >>> 29)) & 0xFFFFFFFFL) / 2147483647.5 - 1.0;
        }
    }
}
