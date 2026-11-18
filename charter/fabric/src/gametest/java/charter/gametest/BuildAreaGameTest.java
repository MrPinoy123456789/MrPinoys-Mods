package charter.gametest;

import charter.id.ChunkKey;
import charter.land.LandReasons;
import charter.mc.Text;
import charter.mc.land.BuildAreas;
import charter.mc.land.Crossings;
import charter.mc.land.Hazards;
import charter.mc.land.Protection;
import charter.mc.land.SpawnRules;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Owner, 2026-11-17: "Admin claim neutral chunks (not part of a kingdom) inside the claim there's no pvp ... The claimed
 * area (collection of claims) has spawn protection but allows anyone to build inside with an optional whitelist."
 * Building area: whitelist off, anyone builds. WAR GAMES: whitelist on, the build crew builds. No keep in the middle.
 */
public final class BuildAreaGameTest {

    private static ServerPlayer at(LandKit kit, BlockPos pos) {
        ServerPlayer p = kit.outsider();
        p.teleportTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        p.resetLastActionTime();
        return p;
    }

    private static ChunkKey chunk(LandKit kit, BlockPos pos) {
        return new ChunkKey(Protection.dimension(kit.level), pos.getX() >> 4, pos.getZ() >> 4);
    }

    private static boolean breaks(LandKit kit, ServerPlayer p, BlockPos pos) {
        kit.level.setBlockAndUpdate(pos, Blocks.COBBLESTONE.defaultBlockState());
        p.gameMode.destroyBlock(pos);
        return kit.level.getBlockState(pos).isAir();
    }

    @GameTest(maxTicks = 100)
    public void aBuildAreaIsSafeLikeSpawnButOpenToBuild(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        boolean spawnWas = kit.rt.knobs.spawnRulesEnabled;
        kit.rt.knobs.spawnRulesEnabled = true;
        String name = "Field " + Long.toString(System.nanoTime() & 0xFFFFFF, 36);
        BuildAreas.Area area = null;
        try {
            ServerPlayer lord = kit.faction("Area");
            kit.keep(lord);
            BlockPos inside = kit.pos(-8, 0);
            BlockPos block = kit.pos(-8, 2);
            BlockPos wild = kit.pos(-24, 0);
            ChunkKey here = chunk(kit, inside);

            // An area is plain chunks, no keep: it takes wild land, never a kingdom's.
            area = BuildAreas.create(name);
            helper.assertTrue(area != null && BuildAreas.create(name) == null, "The area was not made once");
            helper.assertTrue(BuildAreas.add(kit.rt, area, here), "A wild chunk was not added");
            helper.assertTrue(!BuildAreas.add(kit.rt, area, chunk(kit, kit.nexusPos())), "A keep chunk went into the area");
            helper.assertTrue(SpawnRules.inSpawn(kit.level, inside) && !SpawnRules.inSpawn(kit.level, wild), "The area is not protected land");

            // No kingdom claims it or puts a keep over it, though it is right beside the keep.
            var graph = new charter.land.LandGraph(kit.rt.state, kit.rt.knobs);
            helper.assertTrue(graph.claimProblem(kit.orgOf(lord), here, kit.rt.clock.now()).equals(Optional.of(LandReasons.BUILD_AREA)),
                    "A kingdom may claim a build area chunk");
            helper.assertTrue(graph.campProblem(here).equals(Optional.of(LandReasons.BUILD_AREA)), "An outpost may stand on a build area");

            // Open: anyone in a kingdom builds, this one's or another's: places and breaks.
            ServerPlayer drifter = kit.faction("AreaB");
            drifter.teleportTo(inside.getX() + 0.5, kit.y, inside.getZ() - 1.5);
            ServerPlayer other = kit.faction("AreaC");
            other.teleportTo(inside.getX() + 1.5, kit.y, inside.getZ() - 1.5);
            kit.level.setBlockAndUpdate(block, Blocks.AIR.defaultBlockState());
            kit.placeOn(drifter, new ItemStack(Items.COBBLESTONE), block);
            helper.assertTrue(kit.level.getBlockState(block).is(Blocks.COBBLESTONE), "Anyone could not place a block in an open area");
            helper.assertTrue(Protection.mayAct(drifter, kit.level, block) && breaks(kit, drifter, block), "Anyone could not build in an open area");
            helper.assertTrue(Crossings.describe(kit.rt, drifter).equals(Text.get("entry.area_open", "name", name)),
                    "The entry line is not the area's: " + Crossings.describe(kit.rt, drifter));
            // A drifter (no kingdom, no race) only looks, here as anywhere.
            kit.rt.knobs.requireAffiliation = true;
            try {
                ServerPlayer newcomer = at(kit, kit.pos(-6, -2));
                helper.assertTrue(!Protection.mayAct(newcomer, kit.level, block) && !breaks(kit, newcomer, block), "A drifter built in an area");
            } finally {
                kit.rt.knobs.requireAffiliation = false;
            }

            // Every other spawn rule holds, for builders too: no PvP, no falls, no mob hitting, no bows.
            var damage = kit.level.damageSources();
            helper.assertTrue(!other.hurtServer(kit.level, damage.playerAttack(drifter), 4f) && other.getHealth() == other.getMaxHealth(),
                    "A player was hurt by another in the area");
            helper.assertTrue(!drifter.hurtServer(kit.level, damage.fall(), 6f), "A fall hurt a player in the area");
            Cow cow = EntityTypes.COW.create(kit.level, EntitySpawnReason.COMMAND);
            cow.snapTo(inside.getX() + 0.5, inside.getY(), inside.getZ() + 2.5);
            kit.level.addFreshEntity(cow);
            helper.assertTrue(AttackEntityCallback.EVENT.invoker().interact(drifter, kit.level, InteractionHand.MAIN_HAND, cow, null)
                    == InteractionResult.FAIL, "A builder could hit a cow in the area");
            cow.discard();
            drifter.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOW));
            helper.assertTrue(SpawnRules.useItemVerdict(drifter, InteractionHand.MAIN_HAND) == InteractionResult.FAIL, "A builder could draw a bow in the area");
            drifter.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);

            // Whitelist on: only the crew builds; the line says so.
            area.whitelist = true;
            BuildAreas.addBuilder(area, other.getUUID(), other.getPlainTextName());
            helper.assertTrue(!Protection.mayAct(drifter, kit.level, block) && !breaks(kit, drifter, block), "Someone off the whitelist built");
            kit.level.setBlockAndUpdate(block, Blocks.AIR.defaultBlockState());
            kit.placeOn(drifter, new ItemStack(Items.COBBLESTONE), block);
            helper.assertTrue(kit.level.getBlockState(block).isAir(), "Someone off the whitelist placed a block");
            helper.assertTrue(Protection.mayAct(other, kit.level, block) && breaks(kit, other, block), "The crew could not build");
            helper.assertTrue(Crossings.describe(kit.rt, drifter).equals(Text.get("entry.area_crew", "name", name)), "The crew line is wrong");
            helper.assertTrue(BuildAreas.removeBuilder(area, other.getUUID()) && !Protection.mayAct(other, kit.level, block), "A removed builder still builds");

            // Building off: look, don't touch.
            area.whitelist = false;
            area.build = false;
            helper.assertTrue(!Protection.mayAct(other, kit.level, block), "Someone built with building off");
            helper.assertTrue(Crossings.describe(kit.rt, drifter).equals(Text.get("entry.area_closed", "name", name)), "The closed line is wrong");
            area.build = true;

            // Saved and read back with its chunks and whitelist.
            BuildAreas.addBuilder(area, other.getUUID(), other.getPlainTextName());
            area.whitelist = true;
            BuildAreas.save(kit.server);
            BuildAreas.load(kit.server);
            area = BuildAreas.named(name).orElse(null);
            helper.assertTrue(area != null && area.whitelist && area.builders.containsKey(other.getUUID().toString())
                    && BuildAreas.at(here) == area, "The area was not read back from its file");

            // Out of the area, the chunk is wild again.
            helper.assertTrue(BuildAreas.remove(here) && !SpawnRules.inSpawn(kit.level, inside), "A removed chunk is still protected");
            helper.succeed();
        } finally {
            if (area != null) BuildAreas.delete(area);
            BuildAreas.named(name).ifPresent(BuildAreas::delete);
            BuildAreas.save(kit.server);
            kit.rt.knobs.spawnRulesEnabled = spawnWas;
            kit.close();
        }
    }

    /**
     * Owner, 2026-11-17, "Fix first": a sealed border between two touching areas, and between an area and spawn. Open
     * "Building area" (chunk -1) touches a crew-only "WAR GAMES" (chunk -2) on the west and the spawn (x 0 on) on the east.
     */
    @GameTest(maxTicks = 100)
    public void touchingAreasAndSpawnAreSealedFromEachOther(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        boolean spawnWas = kit.rt.knobs.spawnRulesEnabled;
        boolean bypassWas = kit.rt.knobs.adminKingdomBypass;
        String tag = Long.toString(System.nanoTime() & 0xFFFFFF, 36);
        BuildAreas.Area open = null;
        BuildAreas.Area crew = null;
        ServerPlayer lord = null;
        try {
            lord = kit.faction("Seal");
            kit.keep(lord);
            kit.rt.state.org(kit.orgOf(lord)).orElseThrow().adminKingdom = true;
            kit.rt.knobs.spawnRulesEnabled = true;
            kit.rt.knobs.adminKingdomBypass = false;
            open = BuildAreas.create("Open " + tag);
            crew = BuildAreas.create("Crew " + tag);
            crew.whitelist = true;
            helper.assertTrue(BuildAreas.add(kit.rt, open, chunk(kit, kit.pos(-8, 0))) && BuildAreas.add(kit.rt, crew, chunk(kit, kit.pos(-24, 0))),
                    "The two areas were not made");
            SpawnRules.refresh();
            helper.assertTrue(SpawnRules.inSpawn(kit.level, kit.pos(0, 0)) && BuildAreas.at(kit.level, kit.pos(-1, 0)) == open
                    && BuildAreas.at(kit.level, kit.pos(-17, 0)) == crew, "The layout is not spawn | open | crew");

            // Fluids and dispensers (the check their mixins ask): sealed at both lines, free inside one area.
            helper.assertTrue(Protection.crossesIntoGuarded(kit.level, kit.pos(-16, 3), kit.pos(-17, 3)), "Fluid could cross from one area into the next");
            helper.assertTrue(Protection.crossesIntoGuarded(kit.level, kit.pos(-17, 3), kit.pos(-16, 3)), "Fluid could cross back between the areas");
            helper.assertTrue(Protection.crossesIntoGuarded(kit.level, kit.pos(-1, 3), kit.pos(0, 3)), "Fluid could cross from an area into spawn");
            helper.assertTrue(Protection.crossesIntoGuarded(kit.level, kit.pos(0, 3), kit.pos(-1, 3)), "Fluid could cross from spawn into an area");
            helper.assertTrue(!Protection.crossesIntoGuarded(kit.level, kit.pos(-9, 3), kit.pos(-8, 3)), "Fluid could not flow inside one area");

            // Pistons: pushing a block over the line, and a bare head reaching over it, are held; inside one area they move.
            BlockPos pusher = kit.pos(-16, 5);
            piston(kit, pusher, Direction.WEST);
            kit.level.setBlockAndUpdate(kit.pos(-17, 5), Blocks.COBBLESTONE.defaultBlockState());
            helper.assertTrue(!Hazards.pistonMayMove(kit.level, pusher, Direction.WEST, true), "A piston pushed a block from one area into the next");
            BlockPos bare = kit.pos(-16, 6);
            piston(kit, bare, Direction.WEST);
            helper.assertTrue(!Hazards.pistonMayMove(kit.level, bare, Direction.WEST, true), "A piston head reached from one area into the next");
            BlockPos toSpawn = kit.pos(-1, 6);
            piston(kit, toSpawn, Direction.EAST);
            helper.assertTrue(!Hazards.pistonMayMove(kit.level, toSpawn, Direction.EAST, true), "A piston head reached from an area into spawn");
            BlockPos inside = kit.pos(-8, 5);
            piston(kit, inside, Direction.WEST);
            kit.level.setBlockAndUpdate(kit.pos(-9, 5), Blocks.COBBLESTONE.defaultBlockState());
            helper.assertTrue(Hazards.pistonMayMove(kit.level, inside, Direction.WEST, true), "A piston could not push inside one area");

            // Hoppers, container to container, and chest halves.
            helper.assertTrue(hopperMoves(kit, kit.pos(-10, -5), kit.pos(-9, -5)), "Items could not move inside one area");
            helper.assertTrue(!hopperMoves(kit, kit.pos(-16, -5), kit.pos(-17, -5)), "Items crossed from one area into the next");
            helper.assertTrue(!hopperMoves(kit, kit.pos(-1, -3), kit.pos(0, -3)), "Items crossed from an area into spawn");
            helper.assertTrue(!Protection.sameLand(kit.level, kit.pos(-16, -7), kit.pos(-17, -7)), "A chest could join across two areas");
            helper.assertTrue(Protection.sameLand(kit.level, kit.pos(-10, -7), kit.pos(-9, -7)), "A chest could not join inside one area");
            helper.succeed();
        } finally {
            if (open != null) BuildAreas.delete(open);
            if (crew != null) BuildAreas.delete(crew);
            BuildAreas.save(kit.server);
            if (lord != null) kit.rt.state.org(kit.orgOf(lord)).ifPresent(o -> o.adminKingdom = false);
            kit.rt.knobs.spawnRulesEnabled = spawnWas;
            kit.rt.knobs.adminKingdomBypass = bypassWas;
            SpawnRules.refresh();
            kit.close();
        }
    }

    /**
     * Owner, 2026-11-17: "free build should have a blue claim border". The border view draws an area's outer edge in
     * blue, not the chunk lines inside it, and two touching areas each draw their own edge on the line between them.
     */
    @GameTest(maxTicks = 100)
    public void aBuildAreaHasABlueBorderRoundItsOutsideOnly(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        boolean spawnWas = kit.rt.knobs.spawnRulesEnabled;
        String tag = Long.toString(System.nanoTime() & 0xFFFFFF, 36);
        BuildAreas.Area wide = null;
        BuildAreas.Area next = null;
        try {
            kit.rt.knobs.spawnRulesEnabled = true;
            wide = BuildAreas.create("Wide " + tag);
            next = BuildAreas.create("Next " + tag);
            // Wide is chunks rx and rx+1 (pos -24 and -8); Next touches it on the west, chunk rx-1 (pos -40).
            BuildAreas.add(kit.rt, wide, chunk(kit, kit.pos(-24, 0)));
            BuildAreas.add(kit.rt, wide, chunk(kit, kit.pos(-8, 0)));
            BuildAreas.add(kit.rt, next, chunk(kit, kit.pos(-40, 0)));
            ServerPlayer viewer = at(kit, kit.pos(-24, 0));
            var dots = charter.mc.land.Signals.borderDots(kit.rt, viewer);
            int minZ = kit.rz * 16;
            int shared = kit.rx * 16;        // Wide | Next
            int inside = (kit.rx + 1) * 16;  // inside Wide
            int east = (kit.rx + 2) * 16;    // Wide | wild
            long onShared = dots.stream().filter(d -> d.x() == shared && d.z() > minZ && d.z() < minZ + 16).count();
            long onInside = dots.stream().filter(d -> d.x() == inside && d.z() > minZ && d.z() < minZ + 16).count();
            long onEast = dots.stream().filter(d -> d.x() == east && d.z() > minZ && d.z() < minZ + 16).count();
            helper.assertTrue(dots.stream().anyMatch(d -> d.colour().equals("blue")), "A build area has no blue border");
            helper.assertTrue(onInside == 0, "A chunk line inside one area was drawn: " + onInside);
            helper.assertTrue(onEast == 7, "The area's outer edge was not drawn once: " + onEast);
            helper.assertTrue(onShared == 14, "Two touching areas did not each draw their edge: " + onShared);
            helper.assertTrue(dots.stream().filter(d -> d.x() == shared || d.x() == east).allMatch(d -> d.colour().equals("blue")),
                    "An area's edge is not blue");
            helper.succeed();
        } finally {
            if (wide != null) BuildAreas.delete(wide);
            if (next != null) BuildAreas.delete(next);
            BuildAreas.save(kit.server);
            kit.rt.knobs.spawnRulesEnabled = spawnWas;
            SpawnRules.refresh();
            kit.close();
        }
    }

    /**
     * Owner, 2026-11-18: "the borders don't show up for the free build areas like they do for kingdom claims", "should be
     * blue". The ground line everyone sees with nothing in hand runs round an area's outside in blue, not inside it; where
     * the area meets a keep only the area's line is drawn, and the keep's other sides stay as they were.
     */
    @GameTest(maxTicks = 100)
    public void aBuildAreaHasAGroundLineLikeAClaim(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        boolean spawnWas = kit.rt.knobs.spawnRulesEnabled;
        BuildAreas.Area wide = null;
        try {
            kit.rt.knobs.spawnRulesEnabled = true;
            ServerPlayer lord = kit.faction("Line");
            kit.keep(lord);
            String dim = Protection.dimension(kit.level);
            int row = kit.rz * 16;
            int west = kit.rx * 16;
            int inside = (kit.rx + 1) * 16;
            int keepEdge = (kit.rx + 2) * 16;
            var before = charter.mc.land.KeepBorders.sides(kit.rt, dim, kit.rx + 2, kit.rz);
            var meeting = new charter.mc.land.KeepBorders.Side(keepEdge, row, keepEdge, row + 16);
            helper.assertTrue(before.contains(meeting), "The keep does not draw its west side, so the test proves nothing");

            // A two chunk area, chunks rx and rx+1, its east side against the keep.
            wide = BuildAreas.create("Line " + Long.toString(System.nanoTime() & 0xFFFFFF, 36));
            BuildAreas.add(kit.rt, wide, chunk(kit, kit.pos(-24, 0)));
            BuildAreas.add(kit.rt, wide, chunk(kit, kit.pos(-8, 0)));
            var area = charter.mc.land.KeepBorders.areaSides(dim, kit.rx, kit.rz);
            helper.assertTrue(area.contains(new charter.mc.land.KeepBorders.Side(west, row, west, row + 16)), "The area's west edge has no line");
            helper.assertTrue(area.contains(meeting), "The area's side against the keep has no line");
            helper.assertTrue(area.stream().noneMatch(s -> s.x1() == inside && s.x2() == inside && s.z1() == row),
                    "The line between two chunks of one area was drawn");
            helper.assertTrue(area.stream().filter(s -> s.z1() == s.z2()).count() == 4, "The area's north and south edges are not drawn once each");

            // The keep: only its side against the area went, to the area's blue line.
            var after = new java.util.ArrayList<>(charter.mc.land.KeepBorders.sides(kit.rt, dim, kit.rx + 2, kit.rz));
            var expected = new java.util.ArrayList<>(before);
            expected.remove(meeting);
            helper.assertTrue(after.equals(expected), "The keep's sides changed beyond the one against the area");

            // Nothing in hand: the dots are sent.
            ServerPlayer viewer = at(kit, kit.pos(-24, 0));
            helper.assertTrue(viewer.getMainHandItem().isEmpty() && charter.mc.land.KeepBorders.draw(viewer, kit.rt) > 0, "No line was sent");

            // Spawn rules off: wild land, no line.
            kit.rt.knobs.spawnRulesEnabled = false;
            SpawnRules.refresh();
            helper.assertTrue(charter.mc.land.KeepBorders.areaSides(dim, kit.rx, kit.rz).isEmpty(), "An area had a line with the spawn rules off");
            helper.succeed();
        } finally {
            if (wide != null) BuildAreas.delete(wide);
            BuildAreas.save(kit.server);
            kit.rt.knobs.spawnRulesEnabled = spawnWas;
            SpawnRules.refresh();
            kit.close();
        }
    }

    private static void piston(LandKit kit, BlockPos pos, Direction facing) {
        kit.level.setBlockAndUpdate(pos, Blocks.PISTON.defaultBlockState()
                .setValue(net.minecraft.world.level.block.piston.PistonBaseBlock.FACING, facing));
    }

    private static boolean hopperMoves(LandKit kit, BlockPos from, BlockPos to) {
        kit.level.setBlockAndUpdate(from, Blocks.BARREL.defaultBlockState());
        kit.level.setBlockAndUpdate(to, Blocks.BARREL.defaultBlockState());
        var dest = (net.minecraft.world.Container) kit.level.getBlockEntity(to);
        net.minecraft.world.level.block.entity.HopperBlockEntity.addItem((net.minecraft.world.Container) kit.level.getBlockEntity(from),
                dest, new ItemStack(Items.BREAD, 4), Direction.WEST);
        return dest.countItem(Items.BREAD) == 4;
    }

    /** Owner, 2026-11-17, "Fix first": a file cut short by a crash is kept aside, never saved over, and a good one reads back. */
    @GameTest(maxTicks = 100)
    public void aCutShortAreaFileIsKeptAndNotSavedOver(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        String name = "Saved " + Long.toString(System.nanoTime() & 0xFFFFFF, 36);
        ChunkKey far = new ChunkKey(Protection.dimension(kit.level), 900_001, 900_001);
        Path file = BuildAreas.file(kit.server);
        java.util.List<Path> copies = new java.util.ArrayList<>();
        try {
            BuildAreas.Area area = BuildAreas.create(name);
            BuildAreas.add(kit.rt, area, far);
            helper.assertTrue(BuildAreas.save(kit.server), "The areas did not save");
            String whole = Files.readString(file, StandardCharsets.UTF_8);
            helper.assertTrue(!Files.exists(file.resolveSibling(file.getFileName() + ".tmp")), "The temp file was left behind");

            // Cut short, as a crash mid write would leave it: read as unreadable, copied aside, nothing loaded.
            String cut = whole.substring(0, whole.length() / 2);
            Files.writeString(file, cut, StandardCharsets.UTF_8);
            BuildAreas.load(kit.server);
            Path copy = BuildAreas.lastBadCopy();
            if (copy != null) copies.add(copy);
            helper.assertTrue(copy != null && Files.readString(copy, StandardCharsets.UTF_8).equals(cut), "The cut short file was not kept aside");
            helper.assertTrue(BuildAreas.named(name).isEmpty() && BuildAreas.at(far) == null, "A cut short file loaded areas");

            // The next save writes what is in memory; the kept copy is untouched.
            helper.assertTrue(BuildAreas.save(kit.server), "Saving after a bad load failed");
            helper.assertTrue(Files.readString(copy, StandardCharsets.UTF_8).equals(cut), "The next save wrote over the kept copy");

            // An empty file is a cut short save too.
            Files.writeString(file, "", StandardCharsets.UTF_8);
            BuildAreas.load(kit.server);
            if (BuildAreas.lastBadCopy() != null) copies.add(BuildAreas.lastBadCopy());
            helper.assertTrue(BuildAreas.lastBadCopy() != null && !BuildAreas.lastBadCopy().equals(copy), "An empty file was not kept aside beside the first copy");

            // The whole file still reads back.
            Files.writeString(file, whole, StandardCharsets.UTF_8);
            BuildAreas.load(kit.server);
            helper.assertTrue(BuildAreas.lastBadCopy() == null && BuildAreas.named(name).isPresent()
                    && BuildAreas.at(far) == BuildAreas.named(name).get(), "A whole file did not read back");
            helper.succeed();
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        } finally {
            BuildAreas.named(name).ifPresent(BuildAreas::delete);
            BuildAreas.save(kit.server);
            for (Path p : copies) {
                try {
                    Files.deleteIfExists(p);
                } catch (java.io.IOException ignored) {
                }
            }
            kit.close();
        }
    }
}
