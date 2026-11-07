package pocketdungeons;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The Hollow spike's shape questions (decision 2026-11-06): does a Braid fit in 5 by 5 chunks and 48 tall, can every seed
 * be walked and answered, how many blocks does it write, and is it the same from the same seed.
 */
public class HollowGeneratorTest {

    private static final int SEEDS = 300;

    public static void main(String[] args) {
        sameSeedSameCave();
        everySeedIsProved();
        System.out.println("HollowGeneratorTest passed");
    }

    private static void sameSeedSameCave() {
        HollowGenerator.Result a = HollowGenerator.generate(42L);
        HollowGenerator.Result b = HollowGenerator.generate(42L);
        check(a != null && b != null, "seed 42 must generate");
        check(Arrays.equals(a.shape().kinds, b.shape().kinds), "a restart rebuilds the same cave from its seed");
        check(a.tries() == b.tries(), "and takes the same number of tries");
    }

    private static void everySeedIsProved() {
        List<Integer> writes = new ArrayList<>();
        List<Integer> open = new ArrayList<>();
        Map<String, Integer> reasons = new TreeMap<>();
        Map<HollowShape.GateType, Integer> types = new EnumMap<>(HollowShape.GateType.class);
        int failed = 0;
        int mostTries = 0;
        int totalTries = 0;
        long start = System.nanoTime();
        for (long seed = 1; seed <= SEEDS; seed++) {
            HollowGenerator.Result result = HollowGenerator.generate(seed * 1_000_003L);
            if (result == null) {
                failed++;
                continue;
            }
            totalTries += result.tries();
            mostTries = Math.max(mostTries, result.tries());
            writes.add(result.shape().writes());
            open.add(result.shape().open());
            for (HollowShape.Way way : result.shape().ways) {
                types.merge(way.type(), 1, Integer::sum);
            }
            check(result.shape().ways.size() == 4, "a Braid has two gates of two ways");
            fixturesAndVeins(result.shape());
        }
        long ms = (System.nanoTime() - start) / 1_000_000L;
        for (long seed = 1; seed <= SEEDS; seed++) {
            HollowShape shape = HollowGenerator.attempt(seed * 7_919L);
            String reason = shape == null ? "did not fit" : HollowWalk.prove(shape);
            reasons.merge(reason == null ? "proved" : reason, 1, Integer::sum);
        }
        Collections.sort(writes);
        Collections.sort(open);
        System.out.println("Hollow seeds " + SEEDS + ", failed " + failed + ", tries mean "
                + (double) totalTries / Math.max(1, writes.size()) + " worst " + mostTries + ", " + ms / SEEDS
                + " ms a seed");
        if (!writes.isEmpty()) {
            System.out.println("Hollow writes min " + writes.get(0) + " median " + writes.get(writes.size() / 2) + " max "
                    + writes.get(writes.size() - 1) + "; open cave median " + open.get(open.size() / 2));
        }
        System.out.println("Hollow ways " + types);
        System.out.println("Hollow first tries " + reasons);
        check(failed == 0, failed + " seeds never produced a proved cave");
    }

    /** What the game relies on in every proved cave. */
    private static void fixturesAndVeins(HollowShape shape) {
        check(shape.heartSpawners.size() == 3, "the Heart has its spawners");
        check(shape.ledgeSpawners.size() == 4, "every way through a gate is covered");
        check(shape.exits.size() >= 5, "an Exit at each arrival, the Hall and the Heart");
        List<int[]> all = new ArrayList<>(shape.heartSpawners);
        all.addAll(shape.sideSpawners);
        all.addAll(shape.ledgeSpawners);
        all.addAll(shape.exits);
        for (int[] spot : all) {
            check(shape.kind(spot[0], spot[1], spot[2]) == HollowShape.FIXTURE, "a fixture is marked, so nobody can mine it");
            check(shape.kind(spot[0], spot[1] - 1, spot[2]) != HollowShape.AIR, "a fixture stands on something");
        }
        int[][] sides = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        int veins = 0;
        for (int y = 0; y < HollowShape.SIZE_Y; y++) {
            for (int z = 0; z < HollowShape.SIZE_Z; z++) {
                for (int x = 0; x < HollowShape.SIZE_X; x++) {
                    byte kind = shape.kind(x, y, z);
                    if (kind == HollowShape.AIR || kind == HollowShape.LAVA) {
                        check(x > 0 && y > 0 && z > 0 && x < HollowShape.SIZE_X - 1 && y < HollowShape.SIZE_Y - 1
                                && z < HollowShape.SIZE_Z - 1, "the skin stays inside the box");
                    }
                    if (HollowShape.isVein(kind) || kind == HollowShape.SEAL) {
                        veins += HollowShape.isVein(kind) ? 1 : 0;
                        for (int[] side : sides) {
                            check(shape.kind(x + side[0], y + side[1], z + side[2]) != HollowShape.VOID,
                                    "a pick can never open the void");
                        }
                    }
                }
            }
        }
        check(veins >= 15, "a pick has something to do: " + veins);
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
    }
}
