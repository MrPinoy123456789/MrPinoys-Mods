package charter.mc;

import charter.config.Knobs;
import charter.mc.map.XaeroWaypoint;

import static charter.mc.FabricSuite.check;

/** The waypoint text Xaero's Minimap reads from chat, and the fair play knobs' defaults (2026-11-09). */
final class XaeroWaypointTest {

    private XaeroWaypointTest() {
    }

    static void run() {
        check("an overworld keep pin reads as Xaero writes it",
                XaeroWaypoint.text("Everdelle keep", -840, 65, 410, 11, "minecraft:overworld")
                        .equals("xaero-waypoint:Everdelle keep:EK:-840:65:410:11:false:0:Internal-overworld-waypoints"));
        check("the Nether is the-nether",
                XaeroWaypoint.text("Fort", 1, 2, 3, 4, "minecraft:the_nether").endsWith(":Internal-the-nether-waypoints"));
        check("a colon in a name cannot break the fields",
                XaeroWaypoint.text("War: front", 0, 64, 0, 14, "minecraft:overworld").startsWith("xaero-waypoint:War  front:WF:0:64:0:"));
        check("the colour stays 0 to 15",
                XaeroWaypoint.text("A", 0, 0, 0, 99, "minecraft:overworld").contains(":0:0:0:15:false:"));
        check("an empty name becomes Pin",
                XaeroWaypoint.text("  ", 0, 0, 0, 1, "minecraft:overworld").startsWith("xaero-waypoint:Pin:P:"));
        Knobs knobs = FullState.openKnobs();
        check("fair play starts off", !knobs.xaeroFairPlay && !knobs.xaeroFairPlayNetherCaves);
    }
}
