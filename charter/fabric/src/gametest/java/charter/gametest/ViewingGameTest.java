package charter.gametest;

import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.land.KeepGate;
import charter.mc.land.Protection;
import charter.mc.land.SpawnRules;
import charter.mc.land.Viewing;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;

/**
 * Owner, 2026-11-14: "toggle all keeps to have the spawn protection and no damage so that we can have build contest
 * viewings". Viewing is one switch for the whole server and other tests' keeps run at the same time, so every check here
 * runs in the one call that turns it on, and it is off again before the call returns.
 */
public final class ViewingGameTest {

    private static void loaded(ServerPlayer p) {
        p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        p.resetLastActionTime();
    }

    private static ServerPlayer at(LandKit kit, BlockPos pos) {
        ServerPlayer p = kit.outsider();
        p.teleportTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        loaded(p);
        return p;
    }

    @GameTest(maxTicks = 100)
    public void viewingMakesEveryKeepSafeAndOpenWhileMembersStillBuild(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("View");
            kit.keep(lord);
            OrgId kingdom = kit.rt.state.root(kit.orgOf(lord));
            ServerPlayer member = at(kit, kit.pos(6, 0));
            kit.rt.state.touch(new PlayerId(member.getUUID()), member.getPlainTextName(), kit.rt.clock.now());
            kit.rt.state.join(new PlayerId(member.getUUID()), kit.orgOf(lord), kit.rt.clock.now());
            ServerPlayer visitor = at(kit, kit.pos(7, 1));
            ServerPlayer walker = at(kit, kit.pos(-8, 0));
            BlockPos ring = kit.pos(8, 0);
            BlockPos wild = kit.pos(-8, 0);
            boolean spawnWas = kit.rt.knobs.spawnRulesEnabled;
            boolean closedWas = kit.rt.knobs.closedKeeps;
            kit.rt.knobs.spawnRulesEnabled = true;
            try {
                // The switch is saved, and read back at start.
                Viewing.save(kit.server, true);
                Viewing.setOn(false);
                Viewing.load(kit.server);
                helper.assertTrue(Viewing.on(), "Build viewing was not read back from its file");

                // Where: the keep plot, not the open ground beside it.
                helper.assertTrue(SpawnRules.inSpawn(kit.level, ring) && kingdom.equals(SpawnRules.viewingAt(kit.level, ring)),
                        "The keep is not protected while viewing is on");
                helper.assertTrue(!SpawnRules.inSpawn(kit.level, wild) && SpawnRules.viewingAt(kit.level, wild) == null,
                        "Open ground outside the keep became spawn land");

                // Nobody is hurt in the keep, members included; the same fall outside still hurts.
                var damage = kit.level.damageSources();
                helper.assertTrue(!member.hurtServer(kit.level, damage.playerAttack(visitor), 4f) && member.getHealth() == member.getMaxHealth(),
                        "A visitor hurt a member in their keep");
                helper.assertTrue(!visitor.hurtServer(kit.level, damage.playerAttack(member), 4f) && visitor.getHealth() == visitor.getMaxHealth(),
                        "A member hurt a visitor in the keep");
                helper.assertTrue(!visitor.hurtServer(kit.level, damage.fall(), 6f), "A fall hurt a visitor in the keep");
                helper.assertTrue(walker.hurtServer(kit.level, damage.fall(), 6f) && walker.getHealth() < walker.getMaxHealth(),
                        "A fall outside the keep did nothing, so the test proves nothing");

                // A visitor changes nothing; a member builds as usual.
                kit.level.setBlockAndUpdate(ring, Blocks.COBBLESTONE.defaultBlockState());
                visitor.gameMode.destroyBlock(ring);
                helper.assertTrue(kit.level.getBlockState(ring).is(Blocks.COBBLESTONE), "A visitor broke a block in the keep");
                helper.assertTrue(!Protection.mayAct(visitor, kit.level, ring), "A visitor may act in the keep");
                helper.assertTrue(member.gameMode.destroyBlock(ring) && kit.level.getBlockState(ring).isAir(),
                        "A member could not break a block in their own keep");

                // A closed keep lets everyone walk in.
                kit.rt.knobs.closedKeeps = true;
                String dimension = Protection.dimension(kit.level);
                visitor.teleportTo(kit.nexusPos().getX() + 0.5, kit.y, kit.nexusPos().getZ() + 0.5);
                KeepGate.check(visitor, kit.rt);
                helper.assertTrue(kit.rt.claims.at(dimension, visitor.chunkPosition().x(), visitor.chunkPosition().z()) != null,
                        "A closed keep walked a visitor out during viewing");
            } finally {
                Viewing.save(kit.server, false);
                kit.rt.knobs.closedKeeps = closedWas;
                kit.rt.knobs.spawnRulesEnabled = spawnWas;
            }
            helper.assertTrue(!Viewing.on() && !SpawnRules.inSpawn(kit.level, ring), "The keep is still spawn land after viewing ended");
            helper.succeed();
        }
    }
}
