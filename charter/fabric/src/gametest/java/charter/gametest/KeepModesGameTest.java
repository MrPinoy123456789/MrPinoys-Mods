package charter.gametest;

import charter.engine.Actor;
import charter.id.CoreId;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.land.KeepGate;
import charter.mc.land.KeepModes;
import charter.mc.land.Protection;
import charter.mc.land.SpawnRules;
import charter.mc.land.Viewing;
import charter.org.Guests;
import charter.org.actions.AddGuest;
import charter.siege.WarBook;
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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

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

    /** 1 when a right-click on the block goes through and the claim rules allow the right, 0 when both refuse, -1 when they disagree. */
    private static int uses(LandKit kit, ServerPlayer player, BlockPos pos, Guests.Right right) {
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        boolean used = UseBlockCallback.EVENT.invoker().interact(player, kit.level, InteractionHand.MAIN_HAND, hit) == InteractionResult.PASS;
        boolean may = Protection.mayAct(player, kit.level, pos, right);
        return used != may ? -1 : used ? 1 : 0;
    }

    /** 1 when the wall breaks and the claim rules allow building, 0 when both refuse, -1 when they disagree. */
    private static int builds(LandKit kit, ServerPlayer player, BlockPos wall) {
        kit.level.setBlockAndUpdate(wall, Blocks.COBBLESTONE.defaultBlockState());
        boolean broke = player.gameMode.destroyBlock(wall) && kit.level.getBlockState(wall).isAir();
        boolean may = Protection.mayAct(player, kit.level, wall, Guests.Right.BUILDING);
        return broke != may ? -1 : broke ? 1 : 0;
    }

    private static boolean usesEntity(LandKit kit, ServerPlayer player, Entity entity) {
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        return UseEntityCallback.EVENT.invoker().interact(player, kit.level, InteractionHand.MAIN_HAND, entity, null) == InteractionResult.PASS;
    }

    private record Spots(BlockPos door, BlockPos wall, BlockPos chest, BlockPos crop, Entity villager, Entity horse) {}

    /** Who may do what: 1 may, 0 may not, -1 when a click and the claim rules disagree. */
    private static String rights(LandKit kit, Spots at, ServerPlayer p) {
        return "doors " + uses(kit, p, at.door(), Guests.Right.DOORS) + ", building " + builds(kit, p, at.wall())
                + ", chests " + uses(kit, p, at.chest(), Guests.Right.CONTAINERS) + ", farming " + uses(kit, p, at.crop(), Guests.Right.FARMING);
    }

    private static String expect(boolean doors, boolean building, boolean chests, boolean farming) {
        return "doors " + (doors ? 1 : 0) + ", building " + (building ? 1 : 0) + ", chests " + (chests ? 1 : 0) + ", farming " + (farming ? 1 : 0);
    }

    /** Who may do what in the keep while it is viewed; the wrong answers, empty when all is right. */
    private static List<String> viewedKeep(LandKit kit, Spots at, Map<String, ServerPlayer> cast, String how) {
        Map<String, String> want = new LinkedHashMap<>();
        want.put("a member", expect(true, true, true, true));
        want.put("a Friend", expect(true, true, true, true));
        want.put("a Builder", expect(true, true, false, false));
        want.put("a Visitor", expect(true, false, false, false));
        want.put("a player with no pass", expect(false, false, false, false));
        want.put("a pass that ran out", expect(false, false, false, false));
        want.put("a pass paused by war", expect(false, false, false, false));
        List<String> wrong = new ArrayList<>();
        want.forEach((who, rights) -> {
            String got = rights(kit, at, cast.get(who));
            if (!got.equals(rights)) wrong.add(how + ": " + who + " got " + got + ", not " + rights);
        });
        // Drops, pearls and the other spawn exemptions stay with members.
        BlockPos stands = cast.get("a Friend").blockPosition();
        if (SpawnRules.exempt(cast.get("a Friend"), kit.level, stands)) wrong.add(how + ": a Friend got a member's spawn exemptions");
        if (!SpawnRules.exempt(cast.get("a member"), kit.level, stands)) wrong.add(how + ": a member lost their spawn exemptions");
        // Owner: "No, touch nothing". Only a role with the right trades (building) or rides an animal (farming).
        if (!usesEntity(kit, cast.get("a Friend"), at.villager())) wrong.add(how + ": a Friend could not trade");
        if (!usesEntity(kit, cast.get("a Friend"), at.horse())) wrong.add(how + ": a Friend could not ride a horse");
        for (String who : List.of("a Visitor", "a player with no pass")) {
            if (usesEntity(kit, cast.get(who), at.villager())) wrong.add(how + ": " + who + " could trade");
            if (usesEntity(kit, cast.get(who), at.horse())) wrong.add(how + ": " + who + " could ride a horse");
        }
        return wrong;
    }

    /** What each guest may do with doors and chests, to hold viewing against an ordinary day. */
    private static List<String> doorsAndChests(LandKit kit, Spots at, Map<String, ServerPlayer> cast) {
        List<String> out = new ArrayList<>();
        for (String who : List.of("a Friend", "a Builder", "a Visitor")) {
            ServerPlayer p = cast.get(who);
            out.add(who + ": doors " + uses(kit, p, at.door(), Guests.Right.DOORS) + ", chests " + uses(kit, p, at.chest(), Guests.Right.CONTAINERS));
        }
        return out;
    }

    private static <T extends Entity> T spawn(LandKit kit, T entity, BlockPos pos) {
        entity.snapTo(pos.getX() + 0.5, kit.y, pos.getZ() + 0.5);
        kit.level.addFreshEntity(entity);
        return entity;
    }

    /**
     * While a keep is viewed its members keep their rights and its guests their pass rights, the same as on an ordinary
     * day; strangers, passes that ran out and passes paused by war touch nothing, doors included.
     */
    @GameTest(maxTicks = 100)
    public void guestsKeepTheirPassRightsDuringViewing(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Guests");
            kit.keep(lord);
            OrgId kingdom = kit.rt.state.root(kit.orgOf(lord));
            lord.teleportTo(kit.pos(6, 4).getX() + 0.5, kit.y, kit.pos(6, 4).getZ() + 0.5);
            BlockPos door = kit.pos(4, -4);
            kit.level.setBlockAndUpdate(door, Blocks.OAK_DOOR.defaultBlockState());
            BlockPos chest = kit.pos(4, 4);
            kit.level.setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState());
            BlockPos crop = kit.pos(4, 6);
            kit.level.setBlockAndUpdate(crop.below(), Blocks.FARMLAND.defaultBlockState());
            kit.level.setBlockAndUpdate(crop, Blocks.WHEAT.defaultBlockState());
            Entity villager = spawn(kit, EntityTypes.VILLAGER.create(kit.level, EntitySpawnReason.COMMAND), kit.pos(8, 2));
            Entity horse = spawn(kit, EntityTypes.HORSE.create(kit.level, EntitySpawnReason.COMMAND), kit.pos(8, 4));
            Spots at = new Spots(door, kit.pos(8, 0), chest, crop, villager, horse);

            Map<String, ServerPlayer> cast = new LinkedHashMap<>();
            cast.put("a member", lord);
            cast.put("a Friend", at(kit, kit.pos(6, 0)));
            cast.put("a Builder", at(kit, kit.pos(6, 6)));
            cast.put("a Visitor", at(kit, kit.pos(6, -2)));
            cast.put("a player with no pass", at(kit, kit.pos(6, 2)));
            cast.put("a pass that ran out", at(kit, kit.pos(6, -4)));
            guest(helper, kit, kingdom, cast.get("a Friend"), Guests.FRIEND);
            guest(helper, kit, kingdom, cast.get("a Builder"), Guests.BUILDER);
            guest(helper, kit, kingdom, cast.get("a Visitor"), Guests.VISITOR);
            long now = kit.rt.clock.now();
            ServerPlayer expired = cast.get("a pass that ran out");
            kit.rt.state.touch(new PlayerId(expired.getUUID()), "Expired", now);
            kit.rt.state.guests.restorePass(new Guests.Pass(kingdom, new PlayerId(expired.getUUID()), Guests.FRIEND,
                    now - Durations.hours(2), now - 1));
            ServerPlayer foe = kit.faction("Foe");
            foe.teleportTo(kit.pos(6, -6).getX() + 0.5, kit.y, kit.pos(6, -6).getZ() + 0.5);
            cast.put("a pass paused by war", foe);
            guest(helper, kit, kingdom, foe, Guests.FRIEND);
            WarBook.Goal war = new WarBook.Goal();
            war.attacker = kit.rt.state.root(kit.orgOf(foe));
            war.defender = kingdom;
            war.outpost = new CoreId(new UUID(7, 7));

            boolean spawnWas = kit.rt.knobs.spawnRulesEnabled;
            kit.rt.knobs.spawnRulesEnabled = true;
            List<String> wrong = new ArrayList<>();
            try {
                List<String> ordinary = doorsAndChests(kit, at, cast);
                kit.rt.state.wars.goals.add(war);
                KeepModes.setMode(kit.rt, kingdom, KeepModes.Mode.VIEWING);
                for (BlockPos pos : List.of(door, at.wall(), chest, crop, villager.blockPosition(), horse.blockPosition())) {
                    helper.assertTrue(kingdom.equals(SpawnRules.viewingAt(kit.level, pos)), "Not all of the test is in the viewed keep: " + pos);
                }
                wrong.addAll(viewedKeep(kit, at, cast, "keep viewing"));
                List<String> viewed = doorsAndChests(kit, at, cast);
                if (!viewed.equals(ordinary)) wrong.add("keep viewing changed guests' doors and chests: " + viewed + ", not " + ordinary);
                // With protection dropped a viewed keep stays locked: a Visitor still builds nothing.
                boolean dropWas = kit.rt.knobs.dropKeepProtection;
                kit.rt.knobs.dropKeepProtection = true;
                try {
                    ServerPlayer visitor = cast.get("a Visitor");
                    kit.level.setBlockAndUpdate(at.wall(), Blocks.COBBLESTONE.defaultBlockState());
                    visitor.gameMode.destroyBlock(at.wall());
                    if (kit.level.getBlockState(at.wall()).isAir() || Protection.mayAct(visitor, kit.level, at.wall(), Guests.Right.BUILDING)) {
                        wrong.add("dropped protection: a Visitor could build");
                    }
                } finally {
                    kit.rt.knobs.dropKeepProtection = dropWas;
                }
                // A waxed sign still reads for a stranger.
                BlockPos sign = kit.pos(4, -2);
                kit.level.setBlockAndUpdate(sign, Blocks.OAK_SIGN.defaultBlockState());
                if (kit.level.getBlockEntity(sign) instanceof SignBlockEntity be) be.setWaxed(true);
                BlockHitResult signHit = new BlockHitResult(Vec3.atCenterOf(sign), Direction.UP, sign, false);
                if (UseBlockCallback.EVENT.invoker().interact(cast.get("a player with no pass"), kit.level, InteractionHand.MAIN_HAND, signHit)
                        != InteractionResult.PASS) {
                    wrong.add("keep viewing: a stranger could not read a waxed sign");
                }
                KeepModes.setMode(kit.rt, kingdom, KeepModes.Mode.PROTECTED);
                // Server-wide build viewing is one switch, so it is on only inside this call (see ViewingGameTest).
                Viewing.setOn(true);
                try {
                    helper.assertTrue(kingdom.equals(SpawnRules.viewingAt(kit.level, door)), "Build viewing did not cover the keep");
                    wrong.addAll(viewedKeep(kit, at, cast, "build viewing"));
                } finally {
                    Viewing.setOn(false);
                }
            } finally {
                kit.rt.state.wars.goals.remove(war);
                KeepModes.setMode(kit.rt, kingdom, KeepModes.Mode.PROTECTED);
                kit.rt.knobs.spawnRulesEnabled = spawnWas;
                villager.discard();
                horse.discard();
            }
            helper.assertTrue(wrong.isEmpty(), String.join("; ", wrong));
            helper.succeed();
        }
    }
}
