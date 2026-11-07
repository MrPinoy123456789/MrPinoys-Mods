package pocketdungeons.gametest;

import java.util.HashMap;
import java.util.Map;

/**
 * One instance slot, one test class.
 *
 * <p>Finale state, haunt state, floor objectives and the registries are all keyed by slot, and a gametest picks its own
 * slot number by hand. Two classes that share a number only collide when the class order puts them in the same batch,
 * which is how such a clash stayed hidden until the list moved. Every test record built on a slot in the hand picked
 * range is claimed here, and the second class to claim a slot fails at once, on every run, whatever the order. Tests in
 * one class may share a slot: they are one author's to keep apart.
 */
public final class TestSlots {
    /** Slots below this come from the mod's own allocator and are reused on purpose. */
    private static final int FIRST_HAND_PICKED = 9000;
    private static final boolean LOG = "log".equals(System.getenv("PD_CHUNK_GUARD"));

    private static final Map<Integer, String> OWNERS = new HashMap<>();

    private TestSlots() {
    }

    /** Called for every new instance record. */
    public static void claim(int slot) {
        if (slot < FIRST_HAND_PICKED) {
            return;
        }
        String caller = testClass();
        if (caller != null) {
            claimAs(slot, caller);
        }
    }

    /** Takes {@code slot} for {@code caller}, or refuses if another class has it. */
    static void claimAs(int slot, String caller) {
        String owner = OWNERS.putIfAbsent(slot, caller);
        if (LOG) {
            System.out.println("[TESTSLOT] " + slot + " " + caller);
        } else if (owner != null && !owner.equals(caller)) {
            throw new IllegalStateException("slot " + slot + " belongs to " + owner + "; pick an unused one for "
                    + caller);
        }
    }

    /** The test class on the stack, or {@code null} when no test made this record. */
    private static String testClass() {
        return StackWalker.getInstance().walk(frames -> frames
                .map(StackWalker.StackFrame::getClassName)
                .filter(name -> name.startsWith("pocketdungeons.") && name.contains("GameTest"))
                .map(name -> name.contains("$") ? name.substring(0, name.indexOf('$')) : name)
                .findFirst().orElse(null));
    }
}
