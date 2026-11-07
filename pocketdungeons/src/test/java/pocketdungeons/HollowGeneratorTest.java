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

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
    }
}
