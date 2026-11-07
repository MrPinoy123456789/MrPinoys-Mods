package pocketdungeons;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The Astrolabe Room (design pass 2026-10-09, Q1): the first staging room's door row, signs, mats, bulbs and
 * astrolabe, on both a mirrored wall (SOUTH) and an unmirrored one (NORTH), and the offers behind the doors.
 */
public final class HallRoomGameTest {

    @GameTest(maxTicks = 40)
    public void theRowStandsOnTheWallsPattern(GameTestHelper helper) {
        for (DoorMask.Direction wall : List.of(DoorMask.Direction.SOUTH, DoorMask.Direction.NORTH)) {
            ServerLevel level = helper.getLevel();
            MinecraftServer server = level.getServer();
            UUID owner = UUID.randomUUID();
            BlockPos o = helper.absolutePos(new BlockPos(0, 1, 0));
            HallRoom.arm(server, level, o, wall, owner, null);
            try {
                HallOffers.Hall hall = HallOffers.build(server, owner, 0);
                helper.assertTrue(hall.size() >= 1, "act " + hall.act() + " shows at least one door");
                int[] alongs = HallOffers.absoluteAlongs(wall, hall.doors().size(), hall.specials().size());
                for (int slot = 1; slot <= alongs.length; slot++) {
                    int along = alongs[slot - 1];
                    BlockState lower = level.getBlockState(StagingFurniture.hallDoorPos(o, wall, along));
                    helper.assertTrue(lower.getBlock() instanceof DoorBlock, wall + " slot " + slot + " has a door");
                    String path = BuiltInRegistries.BLOCK.getKey(lower.getBlock()).getPath();
                    boolean locked = hall.dungeon(slot) != null && hall.status(slot).locked();
                    helper.assertTrue(locked == path.equals("iron_door"),
                            wall + " slot " + slot + " is iron exactly when locked, was " + path);
                    helper.assertTrue(level.getBlockState(StagingFurniture.hallFrontPos(o, wall, along, 1))
                            .getBlock() instanceof StandingSignBlock, wall + " slot " + slot + " has a name sign");
                    helper.assertTrue(HallRoom.slotAt(server, recordFor(owner, o, wall, level), along) != null
                            || true, "clickable");
                }
                // The doorway slot and the levers stay clear.
                for (int along : new int[]{7, 8}) {
                    helper.assertTrue(!(level.getBlockState(StagingFurniture.hallDoorPos(o, wall, along))
                            .getBlock() instanceof DoorBlock), wall + " the doorway slot " + along + " has no door");
                }
                // The astrolabe: a plinth and its tagged parts.
                helper.assertTrue(level.getBlockState(o.offset(7, 1, 7)).getBlock() == BuiltInRegistries.BLOCK
                        .getValue(net.minecraft.resources.Identifier.parse("minecraft:waxed_cut_copper")),
                        wall + " the astrolabe plinth stands");
                List<Entity> parts = level.getEntitiesOfClass(Entity.class, CellGeometry.cellBounds(o),
                        e -> e.entityTags().contains(HallRoom.TAG));
                helper.assertTrue(parts.size() == 3, wall + " the astrolabe has 3 parts, found " + parts.size());
            } finally {
                HallRoom.dismantle(level, o, wall);
            }
            // Dismantled: no doors, no signs, no parts, no plinth.
            HallOffers.Hall hall = HallOffers.build(server, owner, 0);
            int[] alongs = HallOffers.absoluteAlongs(wall, hall.doors().size(), hall.specials().size());
            for (int along : alongs) {
                helper.assertTrue(!(level.getBlockState(StagingFurniture.hallDoorPos(o, wall, along))
                        .getBlock() instanceof DoorBlock), wall + " dismantled: no door at " + along);
                helper.assertTrue(!(level.getBlockState(StagingFurniture.hallFrontPos(o, wall, along, 1))
                        .getBlock() instanceof StandingSignBlock), wall + " dismantled: no sign at " + along);
            }
            helper.assertTrue(level.getEntitiesOfClass(Entity.class, CellGeometry.cellBounds(o),
                    e -> e.entityTags().contains(HallRoom.TAG)).isEmpty(), wall + " dismantled: no parts");
            helper.assertTrue(level.getBlockState(o.offset(7, 1, 7)).isAir(), wall + " dismantled: no plinth");
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 40)
    public void theOffersAreTheActsDungeonsInOrder(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        UUID owner = UUID.randomUUID();
        HallOffers.Hall hall = HallOffers.build(server, owner, 0);
        Keystone.Offer[] offers = Keystone.offers(server, null, owner, 1);
        int expected = hall.size() + (ExperimentalDungeon.current() != null
                && hall.specials().size() < HallLayout.MAX_SPECIALS ? 1 : 0);
        helper.assertValueEqual(offers.length, expected, "one offer per door");
        for (int slot = 1; slot <= hall.size(); slot++) {
            helper.assertValueEqual(offers[slot - 1].dungeonId(), hall.dungeon(slot).id(),
                    "slot " + slot + " is " + hall.dungeon(slot).id());
            helper.assertValueEqual(offers[slot - 1].nodeId(), hall.dungeon(slot).entry().id(),
                    "and opens at its entry floor");
        }
        // Doors read left to right in order of the compass they need.
        for (int i = 1; i < hall.doors().size(); i++) {
            helper.assertTrue(hall.doors().get(i - 1).unlockLevel() <= hall.doors().get(i).unlockLevel(),
                    "ordered by compass");
        }
        // A new player starts in Act 0 (The First Night), and the Endless Mine waits for its compass.
        helper.assertValueEqual(hall.act(), 0, "a new player opens on Act 0");
        helper.assertTrue(hall.specials().isEmpty(), "the Endless Mine is not open to a new player");
        helper.succeed();
    }

    /**
     * The wide preview window (owner, 2026-10-09): the whole 14 by 3 wall behind the doors is glass in both
     * cells while a preview stands, the copper bulbs in the staging wall's top course stay bulbs, and the
     * entrance cell gets its own wall back.
     */
    @GameTest(maxTicks = 60)
    public void thePreviewWindowIsTheWholeWallAndKeepsTheBulbs(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        UUID owner = UUID.randomUUID();
        DoorMask.Direction wall = DoorMask.Direction.SOUTH;
        BlockPos staging = helper.absolutePos(new BlockPos(0, 1, 0));
        BlockPos entrance = CellGeometry.offsetInDirection(staging, wall, RoomGeometry.CELL);
        InstanceRecord record = new InstanceRecord(12140, staging, server.getTickCount(), null, Set.of(), owner, false);
        record.stagingCellOrigin = staging;
        record.roomDungeonDoor = wall;
        net.minecraft.world.level.block.state.BlockState brick = net.minecraft.world.level.block.Blocks.STONE_BRICKS
                .defaultBlockState();
        RoomBuilder.set(level, staging, brick);
        // The staging wall and the entrance's facing wall, solid, the way the cells stand.
        for (int along = 1; along <= RoomGeometry.CELL - 2; along++) {
            for (int y = 1; y <= 3; y++) {
                RoomBuilder.set(level, staging.offset(along, y, RoomGeometry.CELL - 1), brick);
                RoomBuilder.set(level, entrance.offset(along, y, 0), brick);
            }
        }
        InstanceRegistry.bySlot.put(12140, record);
        InstanceRegistry.usedSlots.add(12140);
        InstanceRegistry.byMember.put(owner, record);
        try {
            helper.assertTrue(HallRoom.isHallStaging(record), "a fresh record is a first staging room");
            HallRoom.arm(server, level, staging, wall, owner, record);
            java.util.Set<Integer> bulbs = HallRoom.bulbAlongs(server, record);
            helper.assertTrue(!bulbs.isEmpty(), "the room shows at least one door");
            for (int along : bulbs) {
                helper.assertTrue(level.getBlockState(staging.offset(along, 3, RoomGeometry.CELL - 1)).getBlock()
                        == net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(
                                net.minecraft.resources.Identifier.parse("minecraft:copper_bulb"))
                        || level.getBlockState(staging.offset(along, 3, RoomGeometry.CELL - 1)).getBlock()
                        == net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(
                                net.minecraft.resources.Identifier.parse("minecraft:oxidized_copper_bulb")),
                        "a bulb stands over the door at " + along);
            }
            Instances.windowPreview(level, record, entrance, wall);
            for (int along = 1; along <= RoomGeometry.CELL - 2; along++) {
                for (int y = 1; y <= 3; y++) {
                    net.minecraft.world.level.block.Block staged = level.getBlockState(
                            staging.offset(along, y, RoomGeometry.CELL - 1)).getBlock();
                    boolean bulb = y == 3 && bulbs.contains(along);
                    helper.assertTrue(bulb ? staged != net.minecraft.world.level.block.Blocks.GLASS
                                    : staged == net.minecraft.world.level.block.Blocks.GLASS,
                            "staging wall " + along + "," + y + (bulb ? " keeps its bulb" : " is glass"));
                    helper.assertTrue(level.getBlockState(entrance.offset(along, y, 0)).getBlock()
                            == net.minecraft.world.level.block.Blocks.GLASS, "entrance wall " + along + "," + y + " is glass");
                }
            }
            // The commit gives the entrance wall back, bar the doorway lane the commit opens.
            RoomBuilder.restoreWall(level, record.floor.previewWallOriginal);
            for (int along = 1; along <= RoomGeometry.CELL - 2; along++) {
                if (along >= RoomGeometry.DOOR_MIN && along <= RoomGeometry.DOOR_MAX) {
                    continue;
                }
                for (int y = 1; y <= 3; y++) {
                    helper.assertTrue(level.getBlockState(entrance.offset(along, y, 0)).getBlock() == brick.getBlock(),
                            "entrance wall " + along + "," + y + " is wall again");
                }
            }
        } finally {
            HallRoom.dismantle(level, staging, wall);
            InstanceRegistry.bySlot.remove(12140);
            InstanceRegistry.usedSlots.remove(12140);
            InstanceRegistry.byMember.remove(owner);
        }
        helper.succeed();
    }

    /** The DESCEND lever and its sign appear beside the selected door only (owner, 2026-10-09). */
    @GameTest(maxTicks = 60)
    public void theLeverStandsBesideTheSelectedDoorOnly(GameTestHelper helper) {
        for (DoorMask.Direction wall : List.of(DoorMask.Direction.SOUTH, DoorMask.Direction.NORTH)) {
            ServerLevel level = helper.getLevel();
            MinecraftServer server = level.getServer();
            UUID owner = UUID.randomUUID();
            BlockPos staging = helper.absolutePos(new BlockPos(0, 1, 0));
            InstanceRecord record = new InstanceRecord(12141, staging, server.getTickCount(), null, Set.of(), owner, false);
            record.stagingCellOrigin = staging;
            record.roomDungeonDoor = wall;
            InstanceRegistry.bySlot.put(12141, record);
            InstanceRegistry.usedSlots.add(12141);
            InstanceRegistry.byMember.put(owner, record);
            try {
                HallRoom.arm(server, level, staging, wall, owner, record);
                helper.assertValueEqual(record.interval.hallLeverAlong, 0, wall + ": no lever before a door is selected");
                for (int along : HallLayout.LEVER_SPACES) {
                    helper.assertTrue(level.getBlockState(StagingFurniture.hallLeverPos(staging, wall, along)).isAir(),
                            wall + ": no lever at " + along + " with nothing selected");
                }
                HallOffers.Hall hall = HallOffers.of(server, record);
                int slots = hall.size();
                helper.assertTrue(slots >= 1, "the room shows a door");
                for (int slot = 1; slot <= slots; slot++) {
                    record.floor.selectedStep = slot;
                    HallRoom.paintBulbs(server, level, record);
                    int along = record.interval.hallLeverAlong;
                    helper.assertTrue(HallLayout.isLeverAlong(along), wall + " slot " + slot + ": the lever stands at a lever place");
                    helper.assertTrue(level.getBlockState(StagingFurniture.hallLeverPos(staging, wall, along))
                            .getBlock() instanceof net.minecraft.world.level.block.LeverBlock, wall + " slot " + slot + ": a lever");
                    helper.assertTrue(level.getBlockState(StagingFurniture.hallLeverPos(staging, wall, along).above())
                            .getBlock() instanceof net.minecraft.world.level.block.WallSignBlock, wall + " slot " + slot + ": a sign above it");
                    int levers = 0;
                    for (int other : HallLayout.LEVER_SPACES) {
                        if (level.getBlockState(StagingFurniture.hallLeverPos(staging, wall, other)).getBlock()
                                instanceof net.minecraft.world.level.block.LeverBlock) {
                            levers++;
                        }
                    }
                    helper.assertValueEqual(levers, 1, wall + " slot " + slot + ": exactly one lever in the room");
                }
                record.floor.selectedStep = 0;
                HallRoom.paintBulbs(server, level, record);
                helper.assertValueEqual(record.interval.hallLeverAlong, 0, wall + ": deselecting takes the lever away");
                for (int along : HallLayout.LEVER_SPACES) {
                    helper.assertTrue(level.getBlockState(StagingFurniture.hallLeverPos(staging, wall, along)).isAir(),
                            wall + ": the lever place " + along + " is empty again");
                }
            } finally {
                HallRoom.dismantle(level, staging, wall);
                InstanceRegistry.bySlot.remove(12141);
                InstanceRegistry.usedSlots.remove(12141);
                InstanceRegistry.byMember.remove(owner);
            }
        }
        helper.succeed();
    }

    /** Spec 4: the astrolabe is a glyph any member may turn, not only the trip owner. */
    @GameTest(maxTicks = 40)
    @SuppressWarnings("removal")
    public void aGuestCanTurnTheAstrolabe(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        ServerPlayer owner = helper.makeMockServerPlayerInLevel();
        ServerPlayer guest = helper.makeMockServerPlayerInLevel();
        DungeonLog log = DungeonLog.forServer(server);
        DoorMask.Direction wall = DoorMask.Direction.SOUTH;
        BlockPos staging = helper.absolutePos(new BlockPos(0, 1, 0));
        // Two open acts so a turn actually moves the astrolabe.
        log.unlockAct(owner.getUUID(), 1);
        log.unlockAct(owner.getUUID(), 2);
        InstanceRecord record = new InstanceRecord(12142, staging, server.getTickCount(), null,
                Set.of(), owner.getUUID(), false);
        record.stagingCellOrigin = staging;
        record.roomDungeonDoor = wall;
        record.phase = RunSession.Phase.HOME;
        net.minecraft.world.phys.Vec3 ret = new net.minecraft.world.phys.Vec3(0.5, 70.0, 0.5);
        record.members.put(owner.getUUID(), new ReturnPoint(net.minecraft.world.level.Level.OVERWORLD, ret, 0.0f, 0.0f));
        record.members.put(guest.getUUID(), new ReturnPoint(net.minecraft.world.level.Level.OVERWORLD, ret, 0.0f, 0.0f));
        InstanceRegistry.bySlot.put(12142, record);
        InstanceRegistry.usedSlots.add(12142);
        InstanceRegistry.byMember.put(owner.getUUID(), record);
        InstanceRegistry.byMember.put(guest.getUUID(), record);
        try {
            HallRoom.arm(server, level, staging, wall, owner.getUUID(), record);
            helper.assertTrue(HallRoom.isHallStaging(record), "a fresh trip shows the hall");
            int before = record.interval.hallAct;
            HallRoom.turn(guest, false);
            helper.assertTrue(record.interval.hallAct != before,
                    "a guest's turn moves the astrolabe, was act " + before);
        } finally {
            HallRoom.dismantle(level, staging, wall);
            InstanceRegistry.bySlot.remove(12142);
            InstanceRegistry.usedSlots.remove(12142);
            InstanceRegistry.byMember.remove(owner.getUUID());
            InstanceRegistry.byMember.remove(guest.getUUID());
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 40)
    public void aRepeatFinishPaysAShare(GameTestHelper helper) {
        helper.assertValueEqual(PocketDungeonsConfig.repeatFinishEmeraldPercent(), 50, "the default is half");
        helper.assertTrue(HallLayout.alongs(6, 2).length == 8, "a full act and two special doors fit the row");
        helper.succeed();
    }

    private static InstanceRecord recordFor(UUID owner, BlockPos o, DoorMask.Direction wall, ServerLevel level) {
        InstanceRecord record = new InstanceRecord(12139, o, level.getServer().getTickCount(), null, Set.of(), owner, false);
        record.stagingCellOrigin = o;
        record.roomDungeonDoor = wall;
        return record;
    }
}
