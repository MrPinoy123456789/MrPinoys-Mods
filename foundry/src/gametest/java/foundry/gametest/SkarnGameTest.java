package foundry.gametest;

import foundry.mc.Bolts;
import foundry.mc.Icebreaker;
import foundry.mc.Longships;
import foundry.mc.MechanicHost;
import foundry.mc.RaceTraitsRuntime;
import foundry.mc.Tether;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.vehicle.boat.AbstractChestBoat;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.Vec3;

/**
 * The Skarn (owner, 2026-11-27): Northern Build, Cold Born, Sea Harvest, Wreck sense, Icebreaker, the Longship, the
 * horned helm and the Harpoon's Tether, each against a control that must not get the same.
 */
public final class SkarnGameTest {
    /** Players can be hurt once their first 60 ticks are over. */
    private static final int HURTABLE = 70;
    /** Long enough for the race scan to pick up a granted node. */
    private static final int SCANNED = 25;

    @SuppressWarnings("removal")
    private static ServerPlayer player(GameTestHelper helper, double x, double y, double z, boolean skarn) {
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        var at = helper.absoluteVec(new Vec3(x, y, z));
        p.snapTo(at.x, at.y, at.z, 0f, 0f);
        if (skarn) {
            RaceTraitsRuntime.assignNode(p, "race:skarn");
            TestPerms.grant(p, "race:skarn");
        }
        return p;
    }

    private static ItemStack item(String id) {
        return new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(id)));
    }

    /** Northern Build: a fifth bigger, two more hearts, a fifth more reach for blows and blocks; it all goes with the race. */
    @GameTest(maxTicks = 80)
    public void theSkarnAreAFifthBiggerTougherAndLonger(GameTestHelper helper) {
        ServerPlayer skarn = player(helper, 1.5, 2, 1.5, true);
        ServerPlayer control = player(helper, 3.5, 2, 1.5, false);
        helper.runAfterDelay(SCANNED, () -> {
            helper.assertTrue(Math.abs(skarn.getScale() - 1.2f) < 1e-4 && control.getScale() == 1f, "Sizes: " + skarn.getScale() + " " + control.getScale());
            helper.assertTrue(skarn.getMaxHealth() == 24f && control.getMaxHealth() == 20f, "Health: " + skarn.getMaxHealth() + " " + control.getMaxHealth());
            double hit = skarn.getAttributeValue(Attributes.ENTITY_INTERACTION_RANGE) / control.getAttributeValue(Attributes.ENTITY_INTERACTION_RANGE);
            double block = skarn.getAttributeValue(Attributes.BLOCK_INTERACTION_RANGE) / control.getAttributeValue(Attributes.BLOCK_INTERACTION_RANGE);
            helper.assertTrue(Math.abs(hit - 1.2) < 1e-6 && Math.abs(block - 1.2) < 1e-6, "Reach should be 1.2 times: " + hit + " and " + block);
            TestPerms.revoke(skarn, "race:skarn");
            RaceTraitsRuntime.assignNode(skarn, null);
            helper.runAfterDelay(SCANNED, () -> {
                helper.assertTrue(skarn.getScale() == 1f && skarn.getMaxHealth() == 20f, "The build stayed after the race went: "
                        + skarn.getScale() + " " + skarn.getMaxHealth());
                helper.assertTrue(skarn.getAttributeValue(Attributes.BLOCK_INTERACTION_RANGE)
                        == control.getAttributeValue(Attributes.BLOCK_INTERACTION_RANGE), "The block reach stayed");
                helper.succeed();
            });
        });
    }

    /**
     * A Skarn stands 2.16 tall, so a 2 block doorway does not fit them standing; crouching (1.8) does, so they sneak
     * through one. The width (0.72) still fits a 1 block gap and a boat seat.
     */
    @GameTest(maxTicks = 60)
    public void aSkarnCrouchesThroughADoorway(GameTestHelper helper) {
        for (int y = 1; y <= 3; y++) {
            helper.setBlock(new BlockPos(0, y, 2), Blocks.STONE);
            helper.setBlock(new BlockPos(2, y, 2), Blocks.STONE);
        }
        helper.setBlock(new BlockPos(1, 3, 2), Blocks.STONE);
        ServerPlayer skarn = player(helper, 1.5, 1, 1.5, true);
        helper.runAfterDelay(SCANNED, () -> {
            var level = helper.getLevel();
            Vec3 door = helper.absoluteVec(new Vec3(1.5, 1, 2.5));
            var standing = skarn.getDimensions(net.minecraft.world.entity.Pose.STANDING).makeBoundingBox(door);
            var crouching = skarn.getDimensions(net.minecraft.world.entity.Pose.CROUCHING).makeBoundingBox(door);
            helper.assertTrue(standing.getYsize() > 2.1, "A Skarn is not taller than 2 blocks: " + standing.getYsize());
            helper.assertFalse(level.noCollision(skarn, standing), "A Skarn stood up inside a 2 block doorway");
            helper.assertTrue(level.noCollision(skarn, crouching), "A crouching Skarn does not fit a 2 block doorway");
            helper.succeed();
        });
    }

    /**
     * The two extra hearts are kept through a log in: before the race scan knows the player (a fresh login), nothing
     * takes them off, and a Skarn at full health stays at 24.
     */
    @GameTest(maxTicks = 80)
    public void theExtraHeartsSurviveALogIn(GameTestHelper helper) {
        ServerPlayer skarn = player(helper, 1.5, 2, 1.5, true);
        helper.runAfterDelay(SCANNED, () -> {
            helper.assertTrue(skarn.getMaxHealth() == 24f && skarn.getHealth() == 24f, "The pick did not fill to 24: "
                    + skarn.getHealth() + " of " + skarn.getMaxHealth());
            // as a fresh log in: the race is not known yet, the node still held
            RaceTraitsRuntime.assignNode(skarn, null);
            helper.runAfterDelay(SCANNED, () -> {
                helper.assertTrue(skarn.getMaxHealth() == 24f && skarn.getHealth() == 24f, "Hearts were lost before the scan: "
                        + skarn.getHealth() + " of " + skarn.getMaxHealth());
                helper.succeed();
            });
        });
    }

    /** One tug drags a cow about a block toward the thrower, not across the field: a sprinter can pull away. */
    @GameTest(maxTicks = 40)
    public void oneTugIsAboutABlock(GameTestHelper helper) {
        ServerPlayer skarn = player(helper, 1.5, 0, 1.5, true);
        skarn.setItemInHand(InteractionHand.MAIN_HAND, item("kingdoms:skarn_harpoon_1"));
        Cow cow = cow(helper, 1.5, 7.5);
        MechanicHost.strike("tether", skarn, cow);
        double start = cow.distanceTo(skarn);
        helper.runAfterDelay(9, () -> {
            double gained = start - cow.distanceTo(skarn);
            System.out.println("SKARN_TUG gained " + gained);
            helper.assertTrue(gained > 0.5 && gained < 1.6, "One tug moved the cow " + gained + " blocks");
            helper.succeed();
        });
    }

    /** Cold Born: faster on snow and ice by 8%, not on stone; never freezes; lifted out of powder snow unless sneaking. */
    @GameTest(maxTicks = 40)
    public void coldBornRunsTheSnowAndNeverFreezes(GameTestHelper helper) {
        helper.setBlock(new BlockPos(1, 1, 1), Blocks.SNOW_BLOCK);
        helper.setBlock(new BlockPos(3, 1, 1), Blocks.STONE);
        ServerPlayer skarn = player(helper, 1.5, 2, 1.5, true);
        ServerPlayer control = player(helper, 3.5, 2, 1.5, true);
        var trait = RaceTraitsRuntime.traits().of("race:skarn");
        RaceTraitsRuntime.stride(skarn, trait);
        RaceTraitsRuntime.stride(control, trait);
        double ratio = skarn.getAttributeValue(Attributes.MOVEMENT_SPEED) / control.getAttributeValue(Attributes.MOVEMENT_SPEED);
        helper.assertTrue(Math.abs(ratio - 1.08) < 1e-6, "On snow a Skarn should be 1.08 times as fast as on stone, was " + ratio);
        ServerPlayer plain = player(helper, 5.5, 2, 1.5, false);
        helper.assertFalse(skarn.canFreeze(), "A Skarn can freeze");
        helper.assertTrue(plain.canFreeze(), "The control cannot freeze, so this proves nothing");
        // powder snow at the feet lifts a Skarn, but not one who sneaks
        helper.setBlock(new BlockPos(1, 2, 1), Blocks.POWDER_SNOW);
        skarn.setDeltaMovement(Vec3.ZERO);
        helper.assertTrue(RaceTraitsRuntime.powderSnow(skarn), "A Skarn in powder snow was not lifted");
        helper.assertTrue(skarn.getDeltaMovement().y > 0.2, "The lift is too weak: " + skarn.getDeltaMovement());
        skarn.setShiftKeyDown(true);
        helper.assertFalse(RaceTraitsRuntime.powderSnow(skarn), "A sneaking Skarn was lifted out of powder snow");
        helper.succeed();
    }

    /** Sea Harvest: Luck 2 only while a Skarn holds a rod in a boat; on land, or anyone else in a boat, gets none. */
    @GameTest(maxTicks = 40)
    public void seaHarvestIsLuckInABoatWithARod(GameTestHelper helper) {
        ServerPlayer skarn = player(helper, 1.5, 2, 1.5, true);
        ServerPlayer control = player(helper, 4.5, 2, 1.5, false);
        skarn.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.FISHING_ROD));
        control.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.FISHING_ROD));
        var trait = RaceTraitsRuntime.traits().of("race:skarn");
        RaceTraitsRuntime.seaHarvest(skarn, trait);
        helper.assertTrue(skarn.getLuck() == 0, "Luck on land: " + skarn.getLuck());
        var boat = EntityTypes.OAK_BOAT.create(helper.getLevel(), net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        var boat2 = EntityTypes.OAK_BOAT.create(helper.getLevel(), net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        boat.snapTo(skarn.getX(), skarn.getY(), skarn.getZ());
        boat2.snapTo(control.getX(), control.getY(), control.getZ());
        helper.getLevel().addFreshEntity(boat);
        helper.getLevel().addFreshEntity(boat2);
        helper.assertTrue(skarn.startRiding(boat, true, true) && control.startRiding(boat2, true, true), "Nobody got in a boat");
        RaceTraitsRuntime.seaHarvest(skarn, trait);
        RaceTraitsRuntime.seaHarvest(control, RaceTraitsRuntime.traits().of(""));
        helper.assertTrue(skarn.getLuck() == 2, "A Skarn fishing from a boat should have Luck 2, had " + skarn.getLuck());
        helper.assertTrue(control.getLuck() == 0, "The control got luck: " + control.getLuck());
        skarn.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        RaceTraitsRuntime.seaHarvest(skarn, trait);
        helper.assertTrue(skarn.getLuck() == 0, "The luck stayed with no rod: " + skarn.getLuck());
        helper.succeed();
    }

    /** Wreck sense points at an unopened shipwreck chest, and not at a dungeon's. */
    @GameTest(maxTicks = 20)
    public void wreckSenseFeelsShipwrecksNotDungeons(GameTestHelper helper) {
        ServerPlayer skarn = player(helper, 1.5, 2, 1.5, true);
        var sense = RaceTraitsRuntime.traits().of("race:skarn").sense();
        BlockPos dungeon = new BlockPos(4, 2, 1);
        helper.setBlock(dungeon, Blocks.CHEST);
        ((ChestBlockEntity) helper.getBlockEntity(dungeon, ChestBlockEntity.class)).setLootTable(
                ResourceKey.create(Registries.LOOT_TABLE, Identifier.parse("minecraft:chests/simple_dungeon")), 1L);
        helper.assertTrue(RaceTraitsRuntime.sense(skarn, sense) == null, "Wreck sense felt a dungeon chest");
        BlockPos wreck = new BlockPos(6, 2, 1);
        helper.setBlock(wreck, Blocks.CHEST);
        ((ChestBlockEntity) helper.getBlockEntity(wreck, ChestBlockEntity.class)).setLootTable(
                ResourceKey.create(Registries.LOOT_TABLE, Identifier.parse("minecraft:chests/shipwreck_supply")), 1L);
        BlockPos found = RaceTraitsRuntime.sense(skarn, sense);
        helper.assertTrue(helper.absolutePos(wreck).equals(found), "Wreck sense missed the wreck: " + found);
        helper.succeed();
    }

    /** Icebreaker: ice floating on water ahead turns to water; packed ice, ice on land and ice on held land stay. */
    @GameTest(maxTicks = 20)
    public void icebreakerOpensSeaIceOnlyWhereItMay(GameTestHelper helper) {
        var level = helper.getLevel();
        for (int x = 0; x < 6; x++) {
            for (int z = 0; z < 8; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.WATER);
                helper.setBlock(new BlockPos(x, 2, z), Blocks.WATER);
            }
        }
        BlockPos ahead = new BlockPos(2, 2, 3);
        BlockPos packed = new BlockPos(3, 2, 3);
        BlockPos land = new BlockPos(1, 2, 3);
        helper.setBlock(ahead, Blocks.ICE);
        helper.setBlock(packed, Blocks.PACKED_ICE);
        helper.setBlock(land.below(), Blocks.DIRT);
        helper.setBlock(land, Blocks.ICE);
        var boat = EntityTypes.OAK_BOAT.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        Vec3 at = helper.absoluteVec(new Vec3(2.5, 2.2, 1.5));
        // facing south (+z): the ice two blocks ahead
        boat.snapTo(at.x, at.y, at.z, 0f, 0f);
        level.addFreshEntity(boat);
        try {
            Icebreaker.heldForTest((l, pos) -> true);
            helper.assertTrue(Icebreaker.breakAhead(level, boat, 3) == 0, "Ice broke on held land");
            helper.assertBlockPresent(Blocks.ICE, ahead);
            Icebreaker.heldForTest((l, pos) -> false);
            helper.assertTrue(Icebreaker.breakAhead(level, boat, 3) == 1, "Only the sea ice should break");
            helper.assertBlockPresent(Blocks.WATER, ahead);
            helper.assertBlockPresent(Blocks.PACKED_ICE, packed);
            helper.assertBlockPresent(Blocks.ICE, land);
        } finally {
            Icebreaker.heldForTest(null);
        }
        boat.discard();
        helper.succeed();
    }

    /** The Longship seats two, shrugs off a blow, and packs only when nobody is aboard. */
    @GameTest(maxTicks = 100)
    public void theLongshipSeatsTwoNeverBreaksAndPacksWhenEmpty(GameTestHelper helper) {
        var level = helper.getLevel();
        ServerPlayer a = player(helper, 1.5, 2, 1.5, true);
        ServerPlayer b = player(helper, 3.5, 2, 1.5, false);
        ServerPlayer c = player(helper, 5.5, 2, 1.5, false);
        var ship = (net.minecraft.world.entity.vehicle.boat.AbstractBoat) Longships.spawn(level, helper.absoluteVec(new Vec3(3.5, 2, 4.5)), 0f);
        level.addFreshEntity(ship);
        var plain = EntityTypes.SPRUCE_CHEST_BOAT.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        plain.snapTo(helper.absoluteVec(new Vec3(6.5, 2, 6.5)));
        level.addFreshEntity(plain);
        helper.runAfterDelay(HURTABLE, () -> {
            helper.assertTrue(a.startRiding(ship) && b.startRiding(ship), "Two could not board a Longship");
            helper.assertFalse(c.startRiding(ship), "A third boarded");
            helper.assertTrue(c.startRiding(plain) && !b.startRiding(plain), "A plain chest boat seated two, so this proves nothing");
            helper.assertTrue(Longships.pack(c, ship) == InteractionResult.FAIL && !ship.isRemoved(), "Packed with riders aboard");
            a.stopRiding();
            b.stopRiding();
            ship.hurtServer(level, level.damageSources().playerAttack(c), 1000f);
            helper.assertFalse(ship.isRemoved(), "A blow broke the Longship");
            helper.assertTrue(Longships.pack(a, ship) == InteractionResult.SUCCESS && ship.isRemoved(), "An empty Longship did not pack");
            boolean got = false;
            for (ItemStack s : a.getInventory().getNonEquipmentItems()) {
                if (s.is(BuiltInRegistries.ITEM.getValue(Identifier.parse(Longships.ITEM)))) got = true;
            }
            helper.assertTrue(got, "Packing did not give the Longship back");
            c.stopRiding();
            plain.discard();
            helper.succeed();
        });
    }

    /** The Longship item sets a Longship down on the water looked at, and is used up. */
    @GameTest(maxTicks = 20)
    public void theLongshipItemSetsALongshipDown(GameTestHelper helper) {
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) helper.setBlock(new BlockPos(x, 1, z), Blocks.WATER);
        ServerPlayer skarn = player(helper, 2.5, 3, 0.5, true);
        skarn.snapTo(skarn.getX(), skarn.getY(), skarn.getZ(), 0f, 60f);
        skarn.setItemInHand(InteractionHand.MAIN_HAND, item(Longships.ITEM));
        skarn.getMainHandItem().getItem().use(helper.getLevel(), skarn, InteractionHand.MAIN_HAND);
        var ships = helper.getLevel().getEntitiesOfClass(net.minecraft.world.entity.vehicle.boat.AbstractBoat.class, skarn.getBoundingBox().inflate(6), Longships::is);
        helper.assertTrue(ships.size() == 1, "No Longship was set down: " + ships.size());
        helper.assertTrue(skarn.getMainHandItem().isEmpty(), "The Longship item was not used");
        ships.forEach(net.minecraft.world.entity.Entity::discard);
        helper.succeed();
    }

    /** The race wears its helm. */
    @GameTest(maxTicks = 40)
    public void aSkarnWearsTheHornedHelm(GameTestHelper helper) {
        ServerPlayer skarn = player(helper, 1.5, 2, 1.5, true);
        helper.runAfterDelay(SCANNED, () -> {
            var head = foundry.mc.WornDisplays.headItemFor(skarn.getUUID());
            helper.assertTrue(head != null && head.is(BuiltInRegistries.ITEM.getValue(Identifier.parse("kingdoms:skarn_helm"))),
                    "The helm is not on the head: " + head);
            helper.succeed();
        });
    }

    private static Cow cow(GameTestHelper helper, double x, double z) {
        Cow cow = helper.spawnWithNoFreeWill(EntityTypes.COW, new Vec3(x, 0, z));
        cow.setDeltaMovement(Vec3.ZERO);
        return cow;
    }

    /** A hit hooks the target and reels it in over the line's time; the line lets go when the time is up. */
    @GameTest(maxTicks = 200)
    public void theTetherReelsTheTargetInOverItsTime(GameTestHelper helper) {
        ServerPlayer skarn = player(helper, 1.5, 0, 1.5, true);
        skarn.setItemInHand(InteractionHand.MAIN_HAND, item("kingdoms:skarn_harpoon_1"));
        Cow cow = cow(helper, 1.5, 7.5);
        float full = cow.getHealth();
        MechanicHost.strike("tether", skarn, cow);
        helper.assertTrue(cow.getHealth() < full, "The throw did no damage");
        helper.assertTrue(Tether.hooked(skarn.getUUID()) == cow, "The cow is not on the line");
        double start = cow.distanceTo(skarn);
        helper.runAfterDelay(40, () -> {
            double now = cow.distanceTo(skarn);
            helper.assertTrue(now < start - 2, "Not reeled in: from " + start + " to " + now);
            helper.assertTrue(Tether.hooked(skarn.getUUID()) == cow || now <= 2.6, "The line let go too soon");
            helper.runAfterDelay(80, () -> {
                helper.assertTrue(Tether.hooked(skarn.getUUID()) == null, "The line outlasted its time");
                helper.succeed();
            });
        });
    }

    /** The line snaps when the target gets past 24 blocks away. */
    @GameTest(maxTicks = 40)
    public void theTetherSnapsPastItsLength(GameTestHelper helper) {
        ServerPlayer skarn = player(helper, 1.5, 0, 1.5, true);
        skarn.setItemInHand(InteractionHand.MAIN_HAND, item("kingdoms:skarn_harpoon_1"));
        Cow cow = cow(helper, 1.5, 7.5);
        MechanicHost.strike("tether", skarn, cow);
        helper.assertTrue(Tether.hooked(skarn.getUUID()) == cow, "The cow is not on the line");
        cow.setNoGravity(true);
        cow.snapTo(cow.getX(), cow.getY() + 30, cow.getZ());
        helper.runAfterDelay(3, () -> {
            helper.assertTrue(Tether.hooked(skarn.getUUID()) == null, "The line held at " + cow.distanceTo(skarn) + " blocks");
            cow.discard();
            helper.succeed();
        });
    }

    /** A shield raised toward the thrower turns the harpoon away: no damage and no hook; an open player is hooked. */
    @GameTest(maxTicks = 120)
    public void aShieldTurnsTheHarpoonAway(GameTestHelper helper) {
        ServerPlayer skarn = player(helper, 1.5, 2, 1.5, true);
        skarn.setItemInHand(InteractionHand.MAIN_HAND, item("kingdoms:skarn_harpoon_1"));
        ServerPlayer guard = player(helper, 1.5, 2, 6.5, false);
        ServerPlayer open = player(helper, 4.5, 2, 6.5, false);
        helper.runAfterDelay(HURTABLE, () -> {
            guard.setYRot(180f);
            guard.setYHeadRot(180f);
            guard.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.SHIELD));
            guard.startUsingItem(InteractionHand.OFF_HAND);
            try {
                var f = LivingEntity.class.getDeclaredField("useItemRemaining");
                f.setAccessible(true);
                f.setInt(guard, f.getInt(guard) - 20);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
            helper.assertTrue(guard.isBlocking(), "the shield is not raised");
            float before = guard.getHealth();
            MechanicHost.strike("tether", skarn, guard);
            helper.assertTrue(Tether.hooked(skarn.getUUID()) == null, "The harpoon hooked through a shield");
            helper.assertTrue(guard.getHealth() >= before, "Hurt through a shield");
            MechanicHost.strike("tether", skarn, open);
            helper.assertTrue(Tether.hooked(skarn.getUUID()) == open, "An open player was not hooked");
            helper.succeed();
        });
    }

    /** Thrown for real, the harpoon's fishing line stays out while the Tether holds, then is reeled in. */
    @GameTest(maxTicks = 200)
    public void theLineStaysOutWhileTheTetherHolds(GameTestHelper helper) {
        ServerPlayer skarn = player(helper, 1.5, 0, 1.5, true);
        skarn.setItemInHand(InteractionHand.MAIN_HAND, item("kingdoms:skarn_harpoon_1"));
        Cow cow = cow(helper, 1.5, 7.0);
        helper.runAfterDelay(SCANNED, () -> {
            // a mock player has no client to bring it down after it grows, so stand it on the floor and aim at the cow
            skarn.snapTo(skarn.getX(), cow.getY(), skarn.getZ(), 0f, 0f);
            skarn.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, cow.position().add(0, 0.7, 0));
            skarn.getMainHandItem().getItem().use(helper.getLevel(), skarn, InteractionHand.MAIN_HAND);
            helper.assertTrue(Bolts.linesFor(skarn.getUUID()) == 1, "No line went out");
            helper.runAfterDelay(12, () -> {
                helper.assertTrue(Tether.hooked(skarn.getUUID()) == cow, "The thrown harpoon did not hook the cow: cow health " + cow.getHealth()
                        + " at " + cow.position() + ", thrower eye " + skarn.getEyePosition() + " look " + skarn.getLookAngle()
                        + ", bolts " + Bolts.liveFor(skarn.getUUID()) + ", scale " + skarn.getScale());
                helper.assertTrue(Bolts.linesFor(skarn.getUUID()) == 1, "The line was reeled in while the Tether held");
                helper.runAfterDelay(110, () -> {
                    helper.assertTrue(Bolts.linesFor(skarn.getUUID()) == 0, "The line stayed out after the Tether ended");
                    helper.succeed();
                });
            });
        });
    }
    /**
     * Owner, 2026-11-28: "Skarn's Longship needs it's own custom art/asset". A placed Longship gets one ship display riding
     * it, turned with the boat and set back on the boat's own spot whatever seat the client gives it; loading it again
     * (a chunk coming back) never makes a second; it goes when the chunk unloads, when the ship is packed, or when the
     * ship is gone; a plain chest boat gets none.
     */
    @GameTest(maxTicks = 60)
    public void theLongshipIsDrawnAsALongship(GameTestHelper helper) {
        var level = helper.getLevel();
        ServerPlayer a = player(helper, 1.5, 2, 1.5, true);
        var ship = (net.minecraft.world.entity.vehicle.boat.AbstractBoat) Longships.spawn(level, helper.absoluteVec(new Vec3(3.5, 2, 4.5)), 0f);
        level.addFreshEntity(ship);
        var gone = Longships.spawn(level, helper.absoluteVec(new Vec3(6.5, 2, 1.5)), 0f);
        level.addFreshEntity(gone);
        var plain = EntityTypes.SPRUCE_CHEST_BOAT.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        plain.snapTo(helper.absoluteVec(new Vec3(6.5, 2, 6.5)));
        level.addFreshEntity(plain);
        var display = foundry.mc.LongshipLook.displayOf(ship);
        helper.assertTrue(display != null && foundry.mc.LongshipLook.liveFor(ship) == 1, "a placed Longship has no ship display");
        helper.assertTrue(display.getHolder() != null && display.getHolder().getAttachment() != null
                && display.getHolder().getAttachment().getPos().distanceTo(ship.position()) < 0.01, "the display is not on the boat");
        helper.assertTrue(display.getItem().has(net.minecraft.core.component.DataComponents.ITEM_MODEL)
                && "kingdoms:skarn_longship_hull".equals(display.getItem().get(net.minecraft.core.component.DataComponents.ITEM_MODEL).toString()),
                "the display does not show the ship model: " + display.getItem());
        helper.assertTrue(foundry.mc.LongshipLook.displayOf(plain) == null, "a plain chest boat got a ship display");
        // the ship is drawn only: the boat's own hitbox is a plain chest boat's
        helper.assertTrue(Math.abs(ship.getBbWidth() - plain.getBbWidth()) < 1e-6 && Math.abs(ship.getBbHeight() - plain.getBbHeight()) < 1e-6,
                "the Longship's hitbox changed: " + ship.getBbWidth() + " by " + ship.getBbHeight());
        // the transformation: the model's boat origin lands on the boat whatever the yaw and the seat, and the bow leads
        for (float yaw : new float[] {0f, 90f, -135f}) {
            for (float seat : new float[] {foundry.mc.LongshipLook.ALONE, foundry.mc.LongshipLook.BEHIND}) {
                var m = foundry.mc.LongshipLook.transform(yaw, seat, 0.2f);
                double r = Math.toRadians(yaw);
                var forward = new org.joml.Vector3f((float) -Math.sin(r), 0, (float) Math.cos(r));
                // the model's boat origin, model (8, 0, 8), is (0, -0.5, 0) once the item is centred
                var origin = m.transformPosition(new org.joml.Vector3f(0, -0.5f, 0));
                // where the client seats the display: seat blocks along the boat, 0.2 up
                var world = new org.joml.Vector3f(forward).mul(seat).add(0, 0.2f, 0).add(origin);
                helper.assertTrue(world.length() < 1e-4, "yaw " + yaw + " seat " + seat + ": the ship sits " + world + " off the boat");
                var bow = m.transformPosition(new org.joml.Vector3f(0, -0.5f, -0.5f)).sub(origin).normalize();
                helper.assertTrue(bow.distance(forward) < 1e-4, "yaw " + yaw + ": the bow points " + bow + ", not " + forward);
            }
        }
        // it follows the boat: a turned boat turns the display at the next tick
        ship.setYRot(90f);
        helper.runAfterDelay(2, () -> {
            var expected = foundry.mc.LongshipLook.transform(90f, foundry.mc.LongshipLook.ALONE,
                    (float) ship.getDimensions(ship.getPose()).attachments().get(net.minecraft.world.entity.EntityAttachment.PASSENGER, 0, 0f).y);
            var t = new org.joml.Vector3f();
            expected.getTranslation(t);
            helper.assertTrue(new org.joml.Vector3f(display.getTranslation()).distance(t) < 1e-3,
                    "the display did not turn with the boat: " + display.getTranslation() + " not " + t);
            // a chunk unloading and loading again: still one display, and none once unloaded
            foundry.mc.LongshipLook.loaded(ship);
            foundry.mc.LongshipLook.loaded(ship);
            helper.assertValueEqual(foundry.mc.LongshipLook.liveFor(ship), 1, "displays after loading again");
            foundry.mc.LongshipLook.unloaded(ship);
            helper.assertTrue(foundry.mc.LongshipLook.displayOf(ship) == null && foundry.mc.LongshipLook.liveFor(ship) == 0,
                    "the display stayed after the chunk unloaded");
            foundry.mc.LongshipLook.loaded(ship);
            helper.assertValueEqual(foundry.mc.LongshipLook.liveFor(ship), 1, "displays after the chunk came back");
            // packed up, and gone
            helper.assertTrue(Longships.pack(a, ship) == InteractionResult.SUCCESS, "the Longship did not pack");
            gone.discard();
            helper.assertTrue(foundry.mc.LongshipLook.liveFor(ship) == 0 && foundry.mc.LongshipLook.displayOf(ship) == null,
                    "the display stayed after packing");
            helper.assertTrue(foundry.mc.LongshipLook.liveFor(gone) == 0, "the display stayed after the ship was gone");
            plain.discard();
            helper.succeed();
        });
    }
    /**
     * Owner, 2026-11-28: the hold is the Skarn's own, "like another ender chest", opened from any Longship by a crouching
     * right click. The same items show from two Longships; two riders each see their own; packing keeps the hold; an old
     * chest boat Longship's items go to the first Skarn who opens a hold on it (what does not fit drops); anyone not a
     * Skarn is refused; and the hold is kept through death.
     */
    @GameTest(maxTicks = 40)
    public void theLongshipHoldBelongsToTheSkarn(GameTestHelper helper) {
        var level = helper.getLevel();
        ServerPlayer a = player(helper, 1.5, 2, 1.5, true);
        ServerPlayer b = player(helper, 5.5, 2, 1.5, true);
        ServerPlayer human = player(helper, 3.5, 2, 1.5, false);
        var one = (net.minecraft.world.entity.vehicle.boat.AbstractBoat) Longships.spawn(level, helper.absoluteVec(new Vec3(2.5, 2, 3.5)), 0f);
        var two = (net.minecraft.world.entity.vehicle.boat.AbstractBoat) Longships.spawn(level, helper.absoluteVec(new Vec3(5.5, 2, 3.5)), 0f);
        level.addFreshEntity(one);
        level.addFreshEntity(two);
        helper.assertFalse(one instanceof AbstractChestBoat, "a new Longship is still a chest boat");
        // a crouching right click opens the clicker's hold; a cod put in from one Longship shows from the other
        a.setShiftKeyDown(true);
        helper.assertTrue(one.interact(a, InteractionHand.MAIN_HAND, Vec3.ZERO) == InteractionResult.SUCCESS
                && a.containerMenu != a.inventoryMenu, "a crouching right click did not open the hold");
        a.closeContainer();
        a.setShiftKeyDown(false);
        var menu = foundry.mc.LongshipHold.open(a, one);
        menu.put(0, new ItemStack(Items.COD, 5));
        a.closeContainer();
        menu = foundry.mc.LongshipHold.open(a, two);
        helper.assertTrue(menu.shown(0).is(Items.COD) && menu.shown(0).getCount() == 5, "the other Longship shows " + menu.shown(0));
        a.closeContainer();
        // two riders of one boat each see their own
        foundry.mc.LongshipHold.save(b, java.util.List.of(new ItemStack(Items.SALMON, 2)));
        var hers = foundry.mc.LongshipHold.open(b, one);
        var his = foundry.mc.LongshipHold.open(a, one);
        helper.assertTrue(hers.shown(0).is(Items.SALMON) && his.shown(0).is(Items.COD), "the two holds mixed: " + hers.shown(0) + " / " + his.shown(0));
        b.closeContainer();
        // packing keeps the hold
        helper.assertTrue(his.pack() == InteractionResult.SUCCESS && one.isRemoved(), "the Longship did not pack");
        helper.assertTrue(foundry.mc.LongshipHold.items(a).get(0).is(Items.COD), "packing lost the hold");
        // anyone not a Skarn is refused
        helper.assertTrue(foundry.mc.LongshipHold.open(human, two) == null && human.containerMenu == human.inventoryMenu,
                "a non-Skarn opened a Longship hold");
        // the hold is kept through death, like an ender chest
        helper.assertTrue(foundry.mc.LongshipHold.keptThroughDeath(), "the hold is not kept through death");
        // an old chest boat Longship: its items go to the first Skarn who opens a hold on it; what does not fit drops
        var old = EntityTypes.SPRUCE_CHEST_BOAT.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        old.snapTo(helper.absoluteVec(new Vec3(2.5, 2, 6.5)));
        old.addTag(Longships.TAG);
        old.setPermanentlyInvulnerable(true);
        old.getItemStacks().set(4, new ItemStack(Items.IRON_INGOT, 7));
        old.getItemStacks().set(5, new ItemStack(Items.GOLD_INGOT, 3));
        level.addFreshEntity(old);
        foundry.mc.LongshipLook.convertOld();
        helper.assertTrue(old.isRemoved(), "the old chest boat Longship is still there");
        var now = level.getEntitiesOfClass(net.minecraft.world.entity.vehicle.boat.AbstractBoat.class, old.getBoundingBox().inflate(1),
                e -> Longships.is(e) && !e.isRemoved());
        helper.assertTrue(now.size() == 1 && !(now.get(0) instanceof AbstractChestBoat), "no plain Longship in its place: " + now);
        var ship = now.get(0);
        // b's hold is full but for one slot: the iron fits, the gold drops at the boat
        var full = new java.util.ArrayList<ItemStack>();
        for (int i = 0; i < foundry.mc.LongshipHold.SIZE - 1; i++) full.add(new ItemStack(Items.STONE, 64));
        foundry.mc.LongshipHold.save(b, full);
        foundry.mc.LongshipHold.open(b, ship);
        b.closeContainer();
        var hold = foundry.mc.LongshipHold.items(b);
        helper.assertTrue(hold.get(foundry.mc.LongshipHold.SIZE - 1).is(Items.IRON_INGOT) && hold.get(foundry.mc.LongshipHold.SIZE - 1).getCount() == 7,
                "the old chest's iron did not reach the hold: " + hold.get(foundry.mc.LongshipHold.SIZE - 1));
        helper.assertTrue(foundry.mc.LongshipHold.cargo(ship).stream().allMatch(ItemStack::isEmpty), "the old cargo stayed on the boat");
        int gold = 0, iron = 0;
        for (var e : level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, ship.getBoundingBox().inflate(2))) {
            if (e.getItem().is(Items.GOLD_INGOT)) gold += e.getItem().getCount();
            if (e.getItem().is(Items.IRON_INGOT)) iron += e.getItem().getCount();
        }
        helper.assertTrue(gold == 3 && iron == 0, "what did not fit should drop at the boat: gold " + gold + ", iron " + iron);
        ship.discard();
        two.discard();
        helper.succeed();
    }
    /**
     * Owner, 2026-11-28: "only the placer" packs a Longship. Another Skarn is turned away and the boat stays; the placer
     * packs it; a Longship with no recorded placer (from before) any Skarn may pack; and a lead in hand on a crouching
     * click is left to vanilla, not taken for the hold.
     */
    @GameTest(maxTicks = 20)
    public void onlyThePlacerPacksALongship(GameTestHelper helper) {
        var level = helper.getLevel();
        ServerPlayer placer = player(helper, 1.5, 2, 1.5, true);
        ServerPlayer other = player(helper, 4.5, 2, 1.5, true);
        var mine = (net.minecraft.world.entity.vehicle.boat.AbstractBoat) Longships.spawn(level, helper.absoluteVec(new Vec3(2.5, 2, 3.5)), 0f);
        var old = (net.minecraft.world.entity.vehicle.boat.AbstractBoat) Longships.spawn(level, helper.absoluteVec(new Vec3(5.5, 2, 3.5)), 0f);
        Longships.setPlacer(mine, placer);
        level.addFreshEntity(mine);
        level.addFreshEntity(old);
        helper.assertTrue(Longships.pack(other, mine) == InteractionResult.FAIL && !mine.isRemoved(), "another Skarn packed someone's Longship");
        helper.assertTrue(Longships.pack(placer, mine) == InteractionResult.SUCCESS && mine.isRemoved(), "the placer could not pack their Longship");
        helper.assertTrue(Longships.pack(other, old) == InteractionResult.SUCCESS && old.isRemoved(), "a Longship with no placer was not packable");
        // a lead on a crouching click goes to vanilla, not to the hold
        var leashed = (net.minecraft.world.entity.vehicle.boat.AbstractBoat) Longships.spawn(level, helper.absoluteVec(new Vec3(2.5, 2, 6.5)), 0f);
        level.addFreshEntity(leashed);
        placer.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.LEAD));
        placer.setShiftKeyDown(true);
        leashed.interact(placer, InteractionHand.MAIN_HAND, Vec3.ZERO);
        helper.assertTrue(placer.containerMenu == placer.inventoryMenu, "a lead on a crouching click opened the hold");
        placer.setShiftKeyDown(false);
        leashed.discard();
        helper.succeed();
    }
}
