package pocketdungeons;

import java.util.ArrayList;
import java.util.List;

/**
 * One carved Hollow (decision 2026-11-06), pure and rebuilt from its seed, so a live cave can be adopted again after a
 * restart. A voxel grid of what goes where, plus the named places the rest of the mod needs.
 *
 * <p>The dungeon dimension is already air, so {@link #VOID} and {@link #AIR} write nothing; only the skin of rock and
 * the gates are stamped. {@code AIR} is the open cave, where a mob belongs and a player may build. {@code VOID} is the
 * unreachable space behind the skin.
 *
 * <p>SPIKE: not wired into wild mode; {@code docs/plans} has the go or no-go report.
 */
final class HollowShape {

    static final int SIZE_X = 80;
    static final int SIZE_Y = 48;
    static final int SIZE_Z = 80;

    static final byte VOID = 0;
    static final byte AIR = 1;
    static final byte ROCK = 2;
    static final byte SEAL = 3;
    static final byte LAVA = 4;

    /** How a way through a gate is closed. */
    enum GateType { CHASM, CLIFF, LAVA, SEAL }

    /** A cave room: {@code y} is its flat floor, the block a player stands in. */
    record Chamber(String role, int x, int y, int z, int radius) {}

    /**
     * One way through a gate. {@code cells} is the closed span, so the walk proof can shut this way and test the other
     * alone. A chasm's {@code pit} is where a fall lands, with an Exit beside it, or {@code null}.
     */
    record Way(int gate, GateType type, int from, int to, int[] cells, int[] pit) {}

    final long seed;
    final byte[] kinds = new byte[SIZE_X * SIZE_Y * SIZE_Z];
    final List<Chamber> chambers = new ArrayList<>();
    final List<Way> ways = new ArrayList<>();
    /** Standing spots of Exit blocks: one per arrival, the Hall, the Heart and each pit. */
    final List<int[]> exits = new ArrayList<>();

    HollowShape(long seed) {
        this.seed = seed;
    }

    static int index(int x, int y, int z) {
        return (y * SIZE_Z + z) * SIZE_X + x;
    }

    static boolean inside(int x, int y, int z) {
        return x >= 0 && x < SIZE_X && y >= 0 && y < SIZE_Y && z >= 0 && z < SIZE_Z;
    }

    byte kind(int x, int y, int z) {
        return inside(x, y, z) ? kinds[index(x, y, z)] : VOID;
    }

    void set(int x, int y, int z, byte kind) {
        if (inside(x, y, z)) {
            kinds[index(x, y, z)] = kind;
        }
    }

    Chamber chamber(String role) {
        for (Chamber chamber : chambers) {
            if (chamber.role().equals(role)) {
                return chamber;
            }
        }
        return null;
    }

    /** How many blocks a stamp writes: everything but {@link #VOID} and {@link #AIR}. */
    int writes() {
        int count = 0;
        for (byte kind : kinds) {
            if (kind > AIR) {
                count++;
            }
        }
        return count;
    }

    /** How many blocks of open cave there are. */
    int open() {
        int count = 0;
        for (byte kind : kinds) {
            if (kind == AIR) {
                count++;
            }
        }
        return count;
    }
}
