package pocketdungeons;

import java.util.Set;

/**
 * The Hoard (decision 2026-11-06, "Land links"): STARTED, NOT FINISHED, AND NOT WIRED IN. Nothing calls this class, so
 * no player sees any of it. It holds the one rule that needs no other mod: which loot rides in the carried box and which
 * stays in the barrel.
 *
 * <p>The idea: a Hollow's war tier loot comes in one box you carry to your keep. No teleport, it drops on death, and the
 * walk home is where the fight happens. It needs no Fief, so it tests carrying loot before any income depends on it.
 *
 * <p>Still to do, in order, and listed in {@code docs/DECISIONS.md}: wait for the Hollow and for Charter's Strongbox rules
 * (the owner approves those); the box item; {@code WildClear} filling it from the barrel's rolls; delivery at a keep; the
 * Bedrock check. {@code WildHoardTest} keeps this list of items honest against the loot tables until then.
 */
final class WildHoard {

    /** What rides in the box: the war tier of {@code tools/gen_wild_loot.py}. Supplies stay in the barrel. */
    static final Set<String> CARRIED = Set.of("minecraft:enchanted_golden_apple", "minecraft:diamond",
            "minecraft:netherite_scrap", "minecraft:ancient_debris", "minecraft:book", "minecraft:enchanted_book");

    private WildHoard() {}

    /** Whether an item of this id rides in the box rather than the barrel. */
    static boolean carried(String itemId) {
        return CARRIED.contains(itemId);
    }
}
