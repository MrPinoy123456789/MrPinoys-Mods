package charter.raid;

import java.util.Map;

/**
 * What a raid's caps see in a taken item, by item id: its worth in Marks if it is coin or gold, its weight if it is a
 * power item, and whether it is a box that carries other items. Pure, so the caps are tested without a game.
 */
public final class RaidLoot {

    /** Charter Currency's denominations by marker id, in Marks (Copper Mark, Iron Crown, Gold Sovereign). */
    public static final Map<String, Long> COIN_MARKS = Map.of("copper", 1L, "iron", 8L, "gold", 64L);
    /** A gold ingot strikes 10 Sovereigns at the Mint. */
    public static final long INGOT_MARKS = 640;

    private RaidLoot() {
    }

    /** Worth in Marks of one item: a coin by its denomination (null when not a coin), gold as the Mint would strike it. */
    public static long marksEach(String itemId, String coinDenomination) {
        if (coinDenomination != null) return COIN_MARKS.getOrDefault(coinDenomination, 0L);
        return switch (itemId) {
            case "minecraft:gold_ingot", "minecraft:raw_gold" -> INGOT_MARKS;
            case "minecraft:gold_block", "minecraft:raw_gold_block" -> INGOT_MARKS * 9;
            case "minecraft:gold_nugget" -> INGOT_MARKS / 9;
            default -> 0;
        };
    }

    /** Power weight of one item: diamonds, netherite, enchanted books and the rare drops. A block of nine weighs nine. */
    public static int powerEach(String itemId) {
        return switch (itemId) {
            case "minecraft:diamond_block", "minecraft:netherite_block" -> 9;
            case "minecraft:diamond", "minecraft:diamond_ore", "minecraft:deepslate_diamond_ore", "minecraft:ancient_debris",
                 "minecraft:enchanted_book", "minecraft:totem_of_undying", "minecraft:mace", "minecraft:heavy_core",
                 "minecraft:enchanted_golden_apple", "minecraft:elytra", "minecraft:nether_star" -> 1;
            default -> {
                String path = itemId.startsWith("minecraft:") ? itemId.substring("minecraft:".length()) : "";
                yield path.startsWith("netherite_") || path.startsWith("diamond_") ? 1 : 0;
            }
        };
    }

    /** A shulker box or a bundle: it may not leave a chest during a raid, or one slot would carry a chest's worth. */
    public static boolean boxed(String itemId) {
        return itemId.endsWith("shulker_box") || itemId.equals("minecraft:bundle") || itemId.endsWith("_bundle");
    }

    /** Stacks: each kind's count over its stack size, rounded up. A kind with no size counts one per item. */
    public static int slots(Map<String, Long> counts, Map<String, Integer> stacks) {
        long total = 0;
        for (Map.Entry<String, Long> e : counts.entrySet()) {
            int size = Math.max(1, stacks.getOrDefault(e.getKey(), 1));
            total += (e.getValue() + size - 1) / size;
        }
        return (int) Math.min(Integer.MAX_VALUE, total);
    }
}
