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
 * <p>Pure: no Minecraft imports.
 */
final class HollowGenerator {

    static final int MAX_TRIES = 24;
    /** Bump when any change here would carve a seed differently: a saved Hollow of another version is not adopted. */
    static final int VERSION = 1;
    static final int ARRIVALS = 3;

    private static final int MARGIN = 5;
    private static final int ROOF = HollowShape.SIZE_Y - 4;
    private static final int TUNNEL_HEIGHT = 4;
    private static final double GRADE = 1.25;
    private static final int SPAN = 14;
    private static final int CLIFF_HEIGHT = 6;
    private static final int PIT_DEPTH = 7;
    private static final int SKIN = 2;
    /** Blocks of rock a gate keeps from any chamber's edge. */
    private static final int CLEAR = 4;
    /** Blocks of rock kept between two tunnels that do not meet. */
    private static final int APART = 6;
    private static final int VEIN_SIZE = 7;
    private static final int LEDGE_SEARCH = 10;
    /** Points between the glowing tiles that lead onward. */
    private static final int LIGHT_EVERY = 6;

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
                {0, GALLERY, null}, {1, GALLERY, null}, {2, POCKET_A, null}, {1, POCKET_A, null},
                {HALL, POCKET_B, null}, {HALL, POCKET_C, null}};
        List<Ribbon> ribbons = new ArrayList<>();
        for (Object[] link : links) {
            HollowShape.GateType type = (HollowShape.GateType) link[2];
            Ribbon ribbon = Ribbon.plan(shape, (int) link[0], (int) link[1], type, ribbons, random);
            // A cliff or a pit needs height a link may not have; they all answer to blocks, so the next one down will do.
            while (ribbon == null && (type == HollowShape.GateType.CLIFF || type == HollowShape.GateType.CHASM)) {
                type = type == HollowShape.GateType.CLIFF ? HollowShape.GateType.CHASM : HollowShape.GateType.LAVA;
                ribbon = Ribbon.plan(shape, (int) link[0], (int) link[1], type, ribbons, random);
            }
            if (ribbon == null && (int) link[0] == 2) {
                ribbon = Ribbon.plan(shape, 2, GALLERY, null, ribbons, random);
            }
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
        for (HollowShape.Chamber chamber : shape.chambers) {
            flattenPad(shape, chamber);
        }
        for (Ribbon ribbon : ribbons) {
            if (ribbon.type != null && !ribbon.closeGate(shape)) {
                return null;
            }
        }
        growSkin(shape);
        placeFixtures(shape);
        for (Ribbon ribbon : ribbons) {
            if (ribbon.type != null && !ribbon.placeLedge(shape)) {
                return null;
            }
        }
        for (Ribbon ribbon : ribbons) {
            ribbon.layLights(shape);
        }
        addRoofLights(shape);
        addVeins(shape, random);
        return shape;
    }

    /** How far from a chamber's middle its floor is flat. */
    private static int padRadius(HollowShape.Chamber chamber) {
        return "heart".equals(chamber.role()) ? 7 : 5;
    }

    private static void flattenPad(HollowShape shape, HollowShape.Chamber c) {
        int r = padRadius(c);
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (dx * dx + dz * dz <= r * r) {
                    shape.set(c.x() + dx, c.y() - 1, c.z() + dz, HollowShape.ROCK);
                    for (int y = c.y(); y < c.y() + TUNNEL_HEIGHT; y++) {
                        shape.set(c.x() + dx, y, c.z() + dz, HollowShape.AIR);
                    }
                }
            }
        }
    }

    /** Spawners and Exits on the flat pads. The row at -4 on the Heart stays clear for the barrel, chest and clear Exit. */
    private static void placeFixtures(HollowShape shape) {
        for (int i = 0; i < ARRIVALS; i++) {
            exit(shape, shape.chambers.get(i), 2, 2);
        }
        exit(shape, shape.chambers.get(HALL), 2, 2);
        exit(shape, shape.chambers.get(HEART), 0, 3);
        for (HollowShape.Way way : shape.ways) {
            if (way.pit() != null) {
                shape.exits.add(fixture(shape, way.pit()[0] + 1, way.pit()[1], way.pit()[2]));
            }
        }
        HollowShape.Chamber heart = shape.chambers.get(HEART);
        for (int[] at : new int[][] {{-6, 3}, {6, 3}, {0, 6}}) {
            shape.heartSpawners.add(fixture(shape, heart.x() + at[0], heart.y(), heart.z() + at[1]));
        }
        HollowShape.Chamber hall = shape.chambers.get(HALL);
        shape.sideSpawners.add(fixture(shape, hall.x() - 4, hall.y(), hall.z()));
        shape.sideSpawners.add(fixture(shape, hall.x() + 4, hall.y(), hall.z()));
        for (int index : new int[] {GALLERY, POCKET_A, POCKET_B, POCKET_C}) {
            HollowShape.Chamber c = shape.chambers.get(index);
            shape.sideSpawners.add(fixture(shape, c.x() + 3, c.y(), c.z() + 3));
        }
    }

    private static void exit(HollowShape shape, HollowShape.Chamber c, int dx, int dz) {
        shape.exits.add(fixture(shape, c.x() + dx, c.y(), c.z() + dz));
    }

    private static int[] fixture(HollowShape shape, int x, int y, int z) {
        shape.set(x, y, z, HollowShape.FIXTURE);
        return new int[] {x, y, z};
    }

    /** A few lamps in each chamber's roof, so a chamber can be read from its doorway. */
    private static void addRoofLights(HollowShape shape) {
        for (HollowShape.Chamber c : shape.chambers) {
            int r = c.radius() / 2;
            for (int[] at : new int[][] {{0, 0}, {r, 0}, {-r, 0}, {0, r}, {0, -r}}) {
                int y = c.y() + TUNNEL_HEIGHT;
                while (y < HollowShape.SIZE_Y - 1 && shape.kind(c.x() + at[0], y, c.z() + at[1]) == HollowShape.AIR) {
                    y++;
                }
                if (shape.kind(c.x() + at[0], y, c.z() + at[1]) == HollowShape.ROCK) {
                    shape.set(c.x() + at[0], y, c.z() + at[1], HollowShape.LIGHT);
                }
            }
        }
    }

    /**
     * A handful of ore in each chamber's wall: a pick matters, and cannot cut to the loot. A vein is only ever the skin's
     * first layer, so the second layer stands behind it and a pick can never open the void.
     */
    private static void addVeins(HollowShape shape, Random random) {
        byte[] ores = {HollowShape.VEIN_COAL, HollowShape.VEIN_COPPER, HollowShape.VEIN_IRON};
        for (HollowShape.Chamber c : shape.chambers) {
            byte ore = ores[random.nextInt(ores.length)];
            double angle = random.nextDouble() * Math.PI * 2.0;
            int x = c.x();
            int y = c.y() + 1;
            int z = c.z();
            for (int step = 0; step < c.radius() + 8 && shape.kind(x, y, z) == HollowShape.AIR; step++) {
                x = (int) Math.round(c.x() + step * Math.cos(angle));
                z = (int) Math.round(c.z() + step * Math.sin(angle));
            }
            for (int grown = 0, tries = 0; grown < VEIN_SIZE && tries < VEIN_SIZE * 6; tries++) {
                if (shape.kind(x, y, z) == HollowShape.ROCK && facesOpen(shape, x, y, z)) {
                    shape.set(x, y, z, ore);
                    grown++;
                }
                int axis = random.nextInt(3);
                int step = random.nextBoolean() ? 1 : -1;
                int nx = x + (axis == 0 ? step : 0);
                int ny = y + (axis == 1 ? step : 0);
                int nz = z + (axis == 2 ? step : 0);
                byte kind = shape.kind(nx, ny, nz);
                if ((kind == HollowShape.ROCK && facesOpen(shape, nx, ny, nz)) || kind == ore) {
                    x = nx;
                    y = ny;
                    z = nz;
                }
            }
        }
    }

    private static boolean facesOpen(HollowShape shape, int x, int y, int z) {
        return shape.kind(x + 1, y, z) == HollowShape.AIR || shape.kind(x - 1, y, z) == HollowShape.AIR
                || shape.kind(x, y + 1, z) == HollowShape.AIR || shape.kind(x, y - 1, z) == HollowShape.AIR
                || shape.kind(x, y, z + 1) == HollowShape.AIR || shape.kind(x, y, z - 1) == HollowShape.AIR;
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
        add(shape, random, "pocket", turn, 4.3, 30, 11, 7);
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
            int padA = 0;
            while (padA < n && distance(line.get(padA), a) <= padRadius(a)) {
                padA++;
            }
            int padB = n - 1;
            while (padB >= 0 && distance(line.get(padB), b) <= padRadius(b)) {
                padB--;
            }
            if (padB <= padA) {
                return null;
            }
            if (type == null) {
                int run = padB - padA;
                if (Math.abs(a.y() - b.y()) * GRADE > run) {
                    return null;
                }
                for (int i = 0; i < n; i++) {
                    line.get(i)[1] = i <= padA ? a.y() : i >= padB ? b.y() : lerp(a.y(), b.y(), i - padA, run);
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
            int before = start - padA;
            int rest = padB - end;
            int flat = type == HollowShape.GateType.CLIFF ? b.y() - CLIFF_HEIGHT
                    : lerp(a.y(), b.y(), before, before + rest);
            if (type == HollowShape.GateType.CHASM && flat - PIT_DEPTH - SKIN - 1 < 0) {
                return null;
            }
            if (before <= 0 || rest <= 0 || Math.abs(a.y() - flat) * GRADE > before
                    || (type != HollowShape.GateType.CLIFF && Math.abs(flat - b.y()) * GRADE > rest)) {
                return null;
            }
            for (int i = 0; i < n; i++) {
                int[] p = line.get(i);
                if (i <= padA) {
                    p[1] = a.y();
                } else if (i < start) {
                    p[1] = lerp(a.y(), flat, i - padA, before);
                } else if (i <= end) {
                    p[1] = flat;
                } else if (type == HollowShape.GateType.CLIFF || i >= padB) {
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

        /**
         * Puts a skeleton spawner where it covers the gate: past the far side of a crossing, so bridging is exposed, and
         * before a Seal, so mining is under fire. {@code false} when no standing spot is free.
         */
        boolean placeLedge(HollowShape shape) {
            boolean seal = type == HollowShape.GateType.SEAL;
            for (int step = 0; step < LEDGE_SEARCH; step++) {
                int index = seal ? spanStart + 1 - step : spanEnd + 1 + step;
                if (index < 0 || index >= points.size()) {
                    continue;
                }
                int[] anchor = points.get(index);
                for (int[] at : new int[][] {{2, 0}, {-2, 0}, {0, 2}, {0, -2}, {1, 1}, {-1, -1}, {1, -1}, {-1, 1}}) {
                    int x = anchor[0] + at[0];
                    int z = anchor[2] + at[1];
                    if (shape.kind(x, anchor[1], z) == HollowShape.AIR
                            && shape.kind(x, anchor[1] + 1, z) == HollowShape.AIR
                            && shape.kind(x, anchor[1] - 1, z) == HollowShape.ROCK) {
                        shape.ledgeSpawners.add(fixture(shape, x, anchor[1], z));
                        return true;
                    }
                }
            }
            return false;
        }

        /** Glowing tiles down the middle of a tunnel: the way on shows in blocks, and needs no reading. */
        void layLights(HollowShape shape) {
            for (int i = LIGHT_EVERY; i < points.size(); i += LIGHT_EVERY) {
                if (i >= spanStart - 1 && i <= spanEnd + 1) {
                    continue;
                }
                int[] p = points.get(i);
                if (shape.kind(p[0], p[1] - 1, p[2]) == HollowShape.ROCK && shape.kind(p[0], p[1], p[2]) == HollowShape.AIR) {
                    shape.set(p[0], p[1] - 1, p[2], HollowShape.LIGHT);
                }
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
