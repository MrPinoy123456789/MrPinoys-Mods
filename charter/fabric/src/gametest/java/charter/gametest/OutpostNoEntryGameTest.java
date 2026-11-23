package charter.gametest;

import charter.engine.Actor;
import charter.org.Guests;
import charter.org.actions.AddGuest;
import charter.id.ChunkKey;
import charter.id.CoreId;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.land.Claim;
import charter.land.ClaimKind;
import charter.land.Core;
import charter.mc.land.KeepGate;
import charter.mc.land.Protection;
import charter.siege.WarBook;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

/**
 * Outposts and farm land closed to outsiders (owner, 2026-11-23: "It's the farm/road or expansion, they shouldn't be able
 * to enter"). The kit's keep sits in chunks rx+2 to rx+4; these tests give the kingdom chunk rx+1 as farm land (and a
 * camp chunk north of it), and chunk rx stays wild.
 */
public final class OutpostNoEntryGameTest {

    private static PlayerId id(ServerPlayer p) {
        return new PlayerId(p.getUUID());
    }

    /** The kit's kingdom with one farm chunk west of its keep and one camp chunk north of that. */
    private record Land(OrgId kingdom, ServerPlayer lord, String dimension, int farmX, int z) {
    }

    private static Land land(LandKit kit) {
        ServerPlayer lord = kit.faction("Farm");
        kit.keep(lord);
        OrgId kingdom = kit.rt.state.root(kit.orgOf(lord));
        String dimension = Protection.dimension(kit.level);
        Core keep = kit.rt.state.coresOf(kingdom).stream().filter(Core::isKeep).findFirst().orElseThrow();
        int farmX = (kit.border >> 4) - 1;
        int z = kit.zc >> 4;
        long now = kit.rt.clock.now();
        kit.rt.state.addClaim(new Claim(kit.rt.state.ids.claim(), new ChunkKey(dimension, farmX, z), kingdom, ClaimKind.OUTLYING, keep.id, 1, now));
        kit.rt.state.addClaim(new Claim(kit.rt.state.ids.claim(), new ChunkKey(dimension, farmX, z - 1), kingdom, ClaimKind.CAMP, keep.id, 1, now));
        kit.rt.claims.rebuild();
        return new Land(kingdom, lord, dimension, farmX, z);
    }

    private static boolean onFarm(LandKit kit, Land land, ServerPlayer p) {
        return p.chunkPosition().x() == land.farmX() && p.chunkPosition().z() == land.z();
    }

    /** Walks the player from the wild (chunk rx) onto the farm, a look at each step, as the gate sees a walk. */
    private static void walkIn(LandKit kit, ServerPlayer p) {
        p.teleportTo(kit.border - 20, kit.y, kit.zc);
        KeepGate.check(p, kit.rt);
        p.teleportTo(kit.border - 12, kit.y, kit.zc);
        KeepGate.check(p, kit.rt);
    }

    @GameTest(maxTicks = 100)
    public void outsidersAreTurnedBackFromFarmLand(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        boolean was = kit.rt.knobs.outpostNoEntry;
        boolean closed = kit.rt.knobs.closedKeeps;
        try {
            kit.rt.knobs.outpostNoEntry = true;
            kit.rt.knobs.closedKeeps = false;
            Land land = land(kit);

            // A member walks in and stays.
            walkIn(kit, land.lord());
            helper.assertTrue(onFarm(kit, land, land.lord()), "A member was put off their own farm land");

            // An outsider walking in is put back where they last stood, in the wild, with no fall and no push.
            ServerPlayer stranger = kit.outsider();
            walkIn(kit, stranger);
            helper.assertTrue(!onFarm(kit, land, stranger) && kit.rt.claims.at(land.dimension(), stranger.chunkPosition().x(), stranger.chunkPosition().z()) == null,
                    "An outsider stayed on another kingdom's farm land at " + stranger.position());
            helper.assertTrue(Math.abs(stranger.getX() - (kit.border - 20)) < 0.01 && stranger.fallDistance == 0
                    && stranger.getDeltaMovement().lengthSqr() == 0, "The outsider was not put back gently where they stood: " + stranger.position());
            helper.assertTrue(KeepGate.covers(kit.rt, kit.rt.claims.at(land.dimension(), land.farmX(), land.z() - 1)), "An outpost chunk is not covered");

            // A login or a teleport that lands inside: onto the ground just outside, at the nearest chunk they may stand in.
            ServerPlayer arrived = kit.outsider();
            KeepGate.forget(arrived.getUUID());
            arrived.teleportTo(kit.border - 12, kit.y, kit.zc);
            KeepGate.check(arrived, kit.rt);
            helper.assertTrue(!onFarm(kit, land, arrived) && !KeepGate.covers(kit.rt, kit.rt.claims.at(land.dimension(), arrived.chunkPosition().x(), arrived.chunkPosition().z())),
                    "A player who logged in on farm land was not moved out: " + arrived.position());
            helper.assertTrue(Math.abs(arrived.getX() - (kit.border - 12)) <= 16 + 4, "The login was moved far away, not just outside: " + arrived.position());
            // Off the kingdom's land altogether: never into its keep, even with the keep open.
            ServerPlayer east = kit.outsider();
            KeepGate.forget(east.getUUID());
            east.teleportTo(kit.border - 1.5, kit.y, kit.zc);
            KeepGate.check(east, kit.rt);
            var landed = kit.rt.claims.at(land.dimension(), east.chunkPosition().x(), east.chunkPosition().z());
            helper.assertTrue(landed == null || !kit.rt.state.root(landed.owner()).equals(land.kingdom()),
                    "A player moved off farm land was put in the same kingdom's keep: " + east.position());
            ServerPlayer flown = kit.outsider();
            flown.teleportTo(kit.border - 120, kit.y, kit.zc);
            KeepGate.check(flown, kit.rt);
            flown.teleportTo(kit.border - 12, kit.y, kit.zc);
            KeepGate.check(flown, kit.rt);
            helper.assertTrue(!onFarm(kit, land, flown) && Math.abs(flown.getX() - (kit.border - 120)) > 50,
                    "A teleport onto farm land was sent back to where it came from, not just outside: " + flown.position());

            // The keep is not in this order: with closedKeeps off, an outsider at the Nexus stays.
            ServerPlayer visitor = kit.outsider();
            visitor.teleportTo(kit.nexusPos().getX(), kit.y, kit.nexusPos().getZ());
            KeepGate.check(visitor, kit.rt);
            helper.assertTrue(kit.rt.claims.at(land.dimension(), visitor.chunkPosition().x(), visitor.chunkPosition().z()) != null,
                    "An outsider was put out of a keep while closedKeeps is off");

            // The knob off: today's behaviour, anyone walks on.
            kit.rt.knobs.outpostNoEntry = false;
            ServerPlayer free = kit.outsider();
            walkIn(kit, free);
            helper.assertTrue(onFarm(kit, land, free), "With outpostNoEntry off an outsider was still turned back");
            helper.succeed();
        } finally {
            kit.rt.knobs.outpostNoEntry = was;
            kit.rt.knobs.closedKeeps = closed;
            kit.close();
        }
    }

    @GameTest(maxTicks = 100)
    public void guestsAndWarAttackersMayEnter(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        boolean was = kit.rt.knobs.outpostNoEntry;
        try {
            kit.rt.knobs.outpostNoEntry = true;
            Land land = land(kit);

            ServerPlayer guest = kit.outsider();
            kit.rt.state.touch(id(guest), "guestVisitor", kit.rt.clock.now());
            helper.assertTrue(kit.rt.engine.run(new Actor.Admin("gametest"), new AddGuest(land.kingdom(), id(guest), Guests.VISITOR, 0)).done(),
                    "Could not make a guest");
            walkIn(kit, guest);
            helper.assertTrue(onFarm(kit, land, guest), "A guest with a live pass was turned back");

            ServerPlayer foe = kit.faction("Foe");
            OrgId theirs = kit.rt.state.root(kit.orgOf(foe));
            walkIn(kit, foe);
            helper.assertTrue(!onFarm(kit, land, foe), "Another kingdom's Lord walked onto the farm land with no war");
            WarBook.Goal goal = new WarBook.Goal();
            goal.attacker = theirs;
            goal.defender = land.kingdom();
            goal.outpost = new CoreId(new UUID(9, 9));
            kit.rt.state.wars.goals.add(goal);
            try {
                walkIn(kit, foe);
                helper.assertTrue(onFarm(kit, land, foe), "An attacker in a war against the kingdom was turned back");
            } finally {
                kit.rt.state.wars.goals.remove(goal);
            }
            helper.succeed();
        } finally {
            kit.rt.knobs.outpostNoEntry = was;
            kit.close();
        }
    }
}
