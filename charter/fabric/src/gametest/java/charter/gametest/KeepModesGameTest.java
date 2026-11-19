package charter.gametest;

import charter.id.OrgId;
import charter.mc.land.KeepGate;
import charter.mc.land.KeepModes;
import charter.mc.land.Protection;
import charter.mc.land.SpawnRules;
import charter.org.Guests;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;

/**
 * Owner, 2026-11-19: three keep modes for outsiders, "separate one per kingdom". Protected turns strangers back. Invasion
 * lets them in to fight, "chests are locked, doors are not", and nothing is broken. Viewing ("open-house") lets them in
 * with everything locked, doors too, and nobody hurt.
 */
public final class KeepModesGameTest {

    private static ServerPlayer at(LandKit kit, BlockPos pos) {
        ServerPlayer p = kit.outsider();
        p.teleportTo(pos.getX() + 0.5, kit.y, pos.getZ() + 0.5);
        p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        p.resetLastActionTime();
        return p;
    }

    private static boolean keptInside(LandKit kit, ServerPlayer visitor) {
        visitor.teleportTo(kit.nexusPos().getX() + 0.5, kit.y, kit.nexusPos().getZ() + 0.5);
        KeepGate.check(visitor, kit.rt);
        return kit.rt.claims.at(Protection.dimension(kit.level), visitor.chunkPosition().x(), visitor.chunkPosition().z()) != null;
    }

    @GameTest(maxTicks = 100)
    public void eachKingdomsKeepIsProtectedInvadedOrOpenForViewing(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Modes");
            kit.keep(lord);
            OrgId kingdom = kit.rt.state.root(kit.orgOf(lord));
            ServerPlayer other = kit.faction("Calm");
            BlockPos ring = kit.pos(8, 0);
            ServerPlayer visitor = at(kit, kit.pos(-8, 0));
            boolean spawnWas = kit.rt.knobs.spawnRulesEnabled;
            boolean closedWas = kit.rt.knobs.closedKeeps;
            kit.rt.knobs.spawnRulesEnabled = true;
            kit.rt.knobs.closedKeeps = true;
            try {
                // Protected: turned back, nothing to touch.
                helper.assertTrue(KeepModes.of(kit.rt, kingdom) == KeepModes.Mode.PROTECTED, "A keep did not start protected");
                helper.assertTrue(!keptInside(kit, visitor), "A protected keep let a stranger in");
                helper.assertTrue(!Protection.mayAct(visitor, kit.level, ring, Guests.Right.DOORS), "A stranger used a protected keep's door");

                // Invasion: in, doors open, chests and blocks locked; another kingdom is untouched.
                KeepModes.setMode(kit.rt, kit.orgOf(lord), KeepModes.Mode.INVASION);
                helper.assertTrue(keptInside(kit, visitor), "An invaded keep turned a stranger back");
                helper.assertTrue(Protection.mayAct(visitor, kit.level, ring, Guests.Right.DOORS), "An invader could not use a door");
                helper.assertTrue(!Protection.mayAct(visitor, kit.level, ring, Guests.Right.CONTAINERS), "An invader opened a chest");
                helper.assertTrue(!Protection.mayAct(visitor, kit.level, ring, Guests.Right.BUILDING)
                        && !Protection.mayAct(visitor, kit.level, ring), "An invader could build or break");
                helper.assertTrue(!SpawnRules.inSpawn(kit.level, ring), "An invaded keep became safe land");
                helper.assertTrue(KeepModes.of(kit.rt, kit.orgOf(other)) == KeepModes.Mode.PROTECTED, "Another kingdom was invaded too");

                // Saved and read back.
                helper.assertTrue(KeepModes.save(kit.server), "The modes were not saved");
                KeepModes.setMode(kit.rt, kingdom, KeepModes.Mode.PROTECTED);
                KeepModes.load(kit.server);
                helper.assertTrue(KeepModes.of(kit.rt, kingdom) == KeepModes.Mode.INVASION, "The mode was not read back");

                // Viewing: in, everything locked, doors too, and safe like spawn.
                KeepModes.setMode(kit.rt, kingdom, KeepModes.Mode.VIEWING);
                helper.assertTrue(keptInside(kit, visitor), "A keep open for viewing turned a visitor back");
                helper.assertTrue(SpawnRules.inSpawn(kit.level, ring) && kingdom.equals(SpawnRules.viewingAt(kit.level, ring)),
                        "A keep open for viewing is not safe land");
                helper.assertTrue(!Protection.mayAct(visitor, kit.level, ring, Guests.Right.DOORS)
                        && !Protection.mayAct(visitor, kit.level, ring, Guests.Right.CONTAINERS), "A visitor used a door or chest");
            } finally {
                KeepModes.setMode(kit.rt, kingdom, KeepModes.Mode.PROTECTED);
                KeepModes.save(kit.server);
                kit.rt.knobs.closedKeeps = closedWas;
                kit.rt.knobs.spawnRulesEnabled = spawnWas;
            }
            helper.assertTrue(!SpawnRules.inSpawn(kit.level, ring), "The keep is still safe land after going back to protected");
            helper.succeed();
        }
    }
}
