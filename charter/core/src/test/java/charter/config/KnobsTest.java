package charter.config;

import static charter.Check.check;
import static charter.Check.eq;

public final class KnobsTest {

    private KnobsTest() {
    }

    public static void run() {
        defaultsMatchTheDesign();
        unusableValuesAreNamed();
        teleportsCrossOnlyListedDimensions();
        frontierIsOneWay();
    }

    static void defaultsMatchTheDesign() {
        Knobs k = new Knobs();
        check("knobs: defaults have no problems", k.problems().isEmpty());
        eq("knobs: storage limit is 84 hours", 84.0, k.storageLimitHours);
        eq("knobs: ten nourishment an hour per mouth", 10.0, k.drainPerMouthPerHour);
        eq("knobs: confinement is capped at a day", 24, k.confinementMaxHours);
        eq("knobs: the bond is off by default", false, k.labourTerms);
        // Owner, 2026-11-09: a server with a missing or broken file must not open dev tools, founding or keep claims.
        eq("knobs: dev tools are off by default", false, k.devTools);
        eq("knobs: player founding is off by default", false, k.playerFounding);
        eq("knobs: keep claims are off by default", false, k.keepClaims);
        Knobs t = Knobs.test();
        check("knobs: the test profile turns dev tools, founding and keep claims on", t.devTools && t.playerFounding && t.keepClaims);
    }

    static void unusableValuesAreNamed() {
        Knobs k = new Knobs();
        k.timeScale = 0;
        k.drainPerMouthPerHour = 0;
        k.confinementMinMinutes = 25 * 60;
        eq("knobs: three problems are reported", 3, k.problems().size());
        // Audit 2026-11-15, 6: a duel start outside the pit would lose the duel the moment it began.
        Knobs d = new Knobs();
        d.duelBlueStart = new int[] {40, 64, 220};
        check("knobs: a duel start outside the pit is refused", d.problems().stream().anyMatch(p -> p.startsWith("duelBlueStart")));
        d.duelBlueStart = new int[] {40, 90, 204};
        check("knobs: a duel start at the pit's top, with no room above it, is refused",
                d.problems().stream().anyMatch(p -> p.startsWith("duelBlueStart")));
    }

    /** The Frontier (owner, 2026-11-21): any journey leaves it for a listed dimension, none ends there. */
    static void frontierIsOneWay() {
        Knobs k = new Knobs();
        var list = k.teleportDimensions;
        String world = "minecraft:overworld";
        String frontier = "lostrealm:frontier";
        check("frontier: off by default", !k.frontier(frontier) && !k.frontier(""));
        check("frontier: off means the old rule", !Knobs.teleportAllowed(list, "", frontier, world)
                && Knobs.teleportAllowed(list, "", world, "minecraft:the_nether"));
        check("frontier: out to the overworld", Knobs.teleportAllowed(list, frontier, frontier, world));
        check("frontier: out to the nether", Knobs.teleportAllowed(list, frontier, frontier, "minecraft:the_nether"));
        check("frontier: never in", !Knobs.teleportAllowed(list, frontier, world, frontier));
        check("frontier: not within it", !Knobs.teleportAllowed(list, frontier, frontier, frontier));
        check("frontier: listing it does not open the way in",
                !Knobs.teleportAllowed(java.util.List.of(world, frontier), frontier, world, frontier));
        check("frontier: never out into a dungeon", !Knobs.teleportAllowed(list, frontier, frontier, "pocketdungeons:void"));
        check("frontier: not out to an unlisted dimension", !Knobs.teleportAllowed(list, frontier, frontier, "wayfarers:deep"));
        check("frontier: other trips keep the old rule", Knobs.teleportAllowed(list, frontier, world, "minecraft:the_end"));
        k.frontierDimension = frontier;
        check("frontier: named", k.frontier(frontier) && !k.frontier(world));
        check("frontier: the radius is sane", k.problems().isEmpty());
        k.frontierRadius = 10;
        check("frontier: a tiny radius is a problem", k.problems().stream().anyMatch(p -> p.contains("frontierRadius")));
        k.frontierRadius = 3000;
        k.frontierDimension = world;
        check("frontier: never the overworld", k.problems().stream().anyMatch(p -> p.contains("frontierDimension")));
    }

    static void teleportsCrossOnlyListedDimensions() {
        Knobs k = new Knobs();
        var list = k.teleportDimensions;
        String world = "minecraft:overworld";
        String nether = "minecraft:the_nether";
        String end = "minecraft:the_end";
        String dungeon = "pocketdungeons:void";
        check("teleport: overworld to nether", Knobs.teleportAllowed(list, world, nether));
        check("teleport: nether to overworld", Knobs.teleportAllowed(list, nether, world));
        check("teleport: end to nether", Knobs.teleportAllowed(list, end, nether));
        check("teleport: within the overworld", Knobs.teleportAllowed(list, world, world));
        check("teleport: never out of a dungeon", !Knobs.teleportAllowed(list, dungeon, world));
        check("teleport: never into a dungeon", !Knobs.teleportAllowed(list, world, dungeon));
        check("teleport: not within a dungeon", !Knobs.teleportAllowed(list, dungeon, dungeon));
        check("teleport: any other Pocket Dungeons dimension too", !Knobs.teleportAllowed(list, "pocketdungeons:staging", world));
        check("teleport: a dimension not on the list, as the end", !Knobs.teleportAllowed(list, world, "wayfarers:deep"));
        check("teleport: a dimension not on the list, as the start", !Knobs.teleportAllowed(list, "wayfarers:deep", world));
        check("teleport: not within an unlisted dimension", !Knobs.teleportAllowed(list, "wayfarers:deep", "wayfarers:deep"));
        check("teleport: the namespace is matched, not a word in the path",
                Knobs.teleportAllowed(java.util.List.of("other:pocketdungeons"), "other:pocketdungeons", "other:pocketdungeons"));

        java.util.List<String> careless = new java.util.ArrayList<>(list);
        careless.add(dungeon);
        check("teleport: listing a dungeon does not open it", !Knobs.teleportAllowed(careless, dungeon, world)
                && !Knobs.teleportAllowed(careless, world, dungeon));
        check("teleport: taking a dimension off the list closes it",
                !Knobs.teleportAllowed(java.util.List.of(world), nether, world));
        check("teleport: no list, no travel", !Knobs.teleportAllowed(null, world, world));

        k.teleportDimensions = new java.util.ArrayList<>();
        check("knobs: an empty teleport list is a problem", k.problems().size() == 1);
    }
}
