package charter.gametest;

import charter.engine.Actor;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.land.KeepGate;
import charter.mc.land.KeepModes;
import charter.mc.land.Protection;
import charter.mc.land.SpawnRules;
import charter.mc.land.Viewing;
import charter.org.Guests;
import charter.org.actions.AddGuest;
import charter.time.Durations;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Owner, 2026-11-19: three keep modes for outsiders, "separate one per kingdom". Protected turns strangers back. Invasion
 * lets them in to fight, "chests are locked, doors are not", and nothing is broken. Viewing ("open-house") lets them in
 * with everything locked, doors too, and nobody hurt. A guest of the kingdom keeps their pass rights while it is viewed.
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

    private static void guest(GameTestHelper helper, LandKit kit, OrgId kingdom, ServerPlayer who, String role) {
        kit.rt.state.touch(new PlayerId(who.getUUID()), "guest" + role, kit.rt.clock.now());
        helper.assertTrue(kit.rt.engine.run(new Actor.Admin("gametest"), new AddGuest(kingdom, new PlayerId(who.getUUID()), role, 0)).done(),
                "Could not make a " + role + " guest");
    }

    /** 1 when the door opens by a right-click and by the claim rules, 0 when both refuse, -1 when they disagree. */
    private static int opens(LandKit kit, ServerPlayer player, BlockPos door) {
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(door), Direction.UP, door, false);
        boolean used = UseBlockCallback.EVENT.invoker().interact(player, kit.level, InteractionHand.MAIN_HAND, hit) == InteractionResult.PASS;
        boolean may = Protection.mayAct(player, kit.level, door, Guests.Right.DOORS);
        return used != may ? -1 : used ? 1 : 0;
    }

    private static boolean breaks(LandKit kit, ServerPlayer player, BlockPos wall) {
        kit.level.setBlockAndUpdate(wall, Blocks.COBBLESTONE.defaultBlockState());
        return player.gameMode.destroyBlock(wall) && kit.level.getBlockState(wall).isAir();
    }

    /** Who may do what in the keep while it is viewed; the wrong answers, empty when all is right. */
    private static List<String> viewedKeep(LandKit kit, BlockPos door, BlockPos wall, ServerPlayer friend, ServerPlayer visitor,
                                           ServerPlayer stranger, ServerPlayer expired, String how) {
        List<String> wrong = new ArrayList<>();
        if (opens(kit, friend, door) != 1) wrong.add(how + ": a Friend could not open a door");
        if (!breaks(kit, friend, wall) || !Protection.mayAct(friend, kit.level, wall, Guests.Right.BUILDING)) {
            wrong.add(how + ": a Friend could not build");
        }
        if (opens(kit, visitor, door) != 1) wrong.add(how + ": a Visitor could not open a door");
        if (breaks(kit, visitor, wall) || Protection.mayAct(visitor, kit.level, wall, Guests.Right.BUILDING)) {
            wrong.add(how + ": a Visitor could build");
        }
        if (opens(kit, stranger, door) != 0) wrong.add(how + ": a player with no pass opened a door");
        if (breaks(kit, stranger, wall)) wrong.add(how + ": a player with no pass could build");
        if (opens(kit, expired, door) != 0) wrong.add(how + ": a pass that ran out opened a door");
        return wrong;
    }

    /** While a keep is viewed its guests keep their pass rights, and strangers still touch nothing, doors included. */
    @GameTest(maxTicks = 100)
    public void guestsKeepTheirPassRightsDuringViewing(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Guests");
            kit.keep(lord);
            OrgId kingdom = kit.rt.state.root(kit.orgOf(lord));
            BlockPos door = kit.pos(4, -4);
            kit.level.setBlockAndUpdate(door, Blocks.OAK_DOOR.defaultBlockState());
            BlockPos wall = kit.pos(8, 0);
            ServerPlayer friend = at(kit, kit.pos(6, 0));
            ServerPlayer visitor = at(kit, kit.pos(6, -2));
            ServerPlayer stranger = at(kit, kit.pos(6, 2));
            ServerPlayer expired = at(kit, kit.pos(6, -4));
            guest(helper, kit, kingdom, friend, Guests.FRIEND);
            guest(helper, kit, kingdom, visitor, Guests.VISITOR);
            long now = kit.rt.clock.now();
            kit.rt.state.touch(new PlayerId(expired.getUUID()), "Expired", now);
            kit.rt.state.guests.restorePass(new Guests.Pass(kingdom, new PlayerId(expired.getUUID()), Guests.FRIEND,
                    now - Durations.hours(2), now - 1));
            boolean spawnWas = kit.rt.knobs.spawnRulesEnabled;
            kit.rt.knobs.spawnRulesEnabled = true;
            List<String> wrong = new ArrayList<>();
            try {
                KeepModes.setMode(kit.rt, kingdom, KeepModes.Mode.VIEWING);
                helper.assertTrue(kingdom.equals(SpawnRules.viewingAt(kit.level, door)) && kingdom.equals(SpawnRules.viewingAt(kit.level, wall)),
                        "The keep is not being viewed, so the test proves nothing");
                wrong.addAll(viewedKeep(kit, door, wall, friend, visitor, stranger, expired, "keep viewing"));
                // With protection dropped a viewed keep stays locked: a Visitor still builds nothing.
                boolean dropWas = kit.rt.knobs.dropKeepProtection;
                kit.rt.knobs.dropKeepProtection = true;
                try {
                    kit.level.setBlockAndUpdate(wall, Blocks.COBBLESTONE.defaultBlockState());
                    visitor.gameMode.destroyBlock(wall);
                    if (kit.level.getBlockState(wall).isAir() || Protection.mayAct(visitor, kit.level, wall, Guests.Right.BUILDING)) {
                        wrong.add("dropped protection: a Visitor could build");
                    }
                } finally {
                    kit.rt.knobs.dropKeepProtection = dropWas;
                }
                // A Visitor trades as a stranger does, and a waxed sign still reads for a stranger.
                BlockPos at = kit.pos(8, 2);
                var villager = EntityTypes.VILLAGER.create(kit.level, EntitySpawnReason.COMMAND);
                villager.snapTo(at.getX() + 0.5, kit.y, at.getZ() + 0.5);
                kit.level.addFreshEntity(villager);
                helper.assertTrue(kingdom.equals(SpawnRules.viewingAt(kit.level, villager.blockPosition())), "The villager is not in the viewed keep");
                for (ServerPlayer p : List.of(visitor, stranger)) {
                    p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                    if (UseEntityCallback.EVENT.invoker().interact(p, kit.level, InteractionHand.MAIN_HAND, villager, null) != InteractionResult.PASS) {
                        wrong.add("keep viewing: " + (p == visitor ? "a Visitor" : "a stranger") + " could not trade");
                    }
                }
                BlockPos sign = kit.pos(4, -2);
                kit.level.setBlockAndUpdate(sign, Blocks.OAK_SIGN.defaultBlockState());
                if (kit.level.getBlockEntity(sign) instanceof SignBlockEntity be) be.setWaxed(true);
                BlockHitResult signHit = new BlockHitResult(Vec3.atCenterOf(sign), Direction.UP, sign, false);
                if (UseBlockCallback.EVENT.invoker().interact(stranger, kit.level, InteractionHand.MAIN_HAND, signHit) != InteractionResult.PASS) {
                    wrong.add("keep viewing: a stranger could not read a waxed sign");
                }
                KeepModes.setMode(kit.rt, kingdom, KeepModes.Mode.PROTECTED);
                // Server-wide build viewing is one switch, so it is on only inside this call (see ViewingGameTest).
                Viewing.setOn(true);
                try {
                    helper.assertTrue(kingdom.equals(SpawnRules.viewingAt(kit.level, door)), "Build viewing did not cover the keep");
                    wrong.addAll(viewedKeep(kit, door, wall, friend, visitor, stranger, expired, "build viewing"));
                } finally {
                    Viewing.setOn(false);
                }
            } finally {
                KeepModes.setMode(kit.rt, kingdom, KeepModes.Mode.PROTECTED);
                kit.rt.knobs.spawnRulesEnabled = spawnWas;
            }
            helper.assertTrue(wrong.isEmpty(), String.join("; ", wrong));
            helper.succeed();
        }
    }
}
