package charter.gametest;

import charter.id.ChunkKey;
import charter.mc.Text;
import charter.mc.land.BuildAreaWand;
import charter.mc.land.BuildAreas;
import charter.mc.land.ClaimWand;
import charter.mc.land.Protection;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;

/**
 * Owner, 2026-11-18: "I need a claim wand for the free build areas too, model after the breeze rods" and "The wand is
 * for admins. to claim build areas", then "also let them override eachother (as admin) with a warning". Green adds a
 * chunk to the wand's area, yellow takes it out on a second click, orange (another area) moves it here on a second
 * click, red is kingdom land; nobody but an admin gets anything from it.
 */
public final class BuildAreaWandGameTest {

    private static void stand(LandKit kit, ServerPlayer p, BlockPos at) {
        p.teleportTo(at.getX() + 0.5, kit.y, at.getZ() + 0.5);
    }

    private static ChunkKey chunk(LandKit kit, BlockPos at) {
        return new ChunkKey(Protection.dimension(kit.level), at.getX() >> 4, at.getZ() >> 4);
    }

    private static boolean click(ServerPlayer p) {
        BuildAreaWand.forget(p);
        return BuildAreaWand.click(p);
    }

    @GameTest(maxTicks = 100)
    public void theAreaWandAddsAndTakesOutChunksForAdminsOnly(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        String tag = Long.toString(System.nanoTime() & 0xFFFFFF, 36);
        BuildAreas.Area area = null;
        BuildAreas.Area other = null;
        ServerPlayer op = kit.outsider();
        kit.server.getPlayerList().op(op.nameAndId(), java.util.Optional.of(
                net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER), java.util.Optional.empty());
        try {
            ServerPlayer lord = kit.faction("AreaWand");
            kit.keep(lord);
            BlockPos a = kit.pos(-8, 0);
            BlockPos b = kit.pos(-24, 0);
            area = BuildAreas.create("Wand " + tag);
            other = BuildAreas.create("Other " + tag);
            helper.assertTrue(BuildAreas.add(kit.rt, other, chunk(kit, b)), "The other area did not take its chunk");

            // The item: a breeze rod named for its area.
            helper.assertTrue(BuildAreaWand.give(op, area), "The wand was not given");
            op.setItemInHand(InteractionHand.MAIN_HAND, BuildAreaWand.create(area));
            var wand = op.getMainHandItem();
            helper.assertTrue(BuildAreaWand.isWand(wand) && BuildAreaWand.areaName(wand).equals(area.name)
                    && !ClaimWand.isWand(wand), "The wand is not bound to its area");
            helper.assertTrue(wand.get(DataComponents.ITEM_MODEL).toString().equals("minecraft:breeze_rod"), "The wand is not a breeze rod");

            // Green on wild land; a click adds it, then it is yellow.
            stand(kit, op, a);
            BuildAreaWand.Look green = BuildAreaWand.look(kit.rt, op, area.name);
            helper.assertTrue(green.colour() == ClaimWand.Colour.GREEN && green.adds()
                    && green.line().equals(Text.get("areawand.add_ok", "name", area.name)), "Wild land is not green: " + green);
            helper.assertTrue(click(op) && BuildAreas.at(chunk(kit, a)) == area, "A green click did not add the chunk");
            BuildAreaWand.Look yellow = BuildAreaWand.look(kit.rt, op, area.name);
            helper.assertTrue(yellow.colour() == ClaimWand.Colour.YELLOW && yellow.removes(), "The area's own chunk is not yellow: " + yellow);

            // Another area's chunk is orange: the first click warns, a second moves it here (owner: "let them override
            // eachother (as admin) with a warning").
            stand(kit, op, b);
            BuildAreaWand.Look taken = BuildAreaWand.look(kit.rt, op, area.name);
            helper.assertTrue(taken.colour() == ClaimWand.Colour.ORANGE && taken.moves()
                    && taken.line().equals(Text.get("areawand.other_area", "name", other.name)), "Another area's chunk is not orange: " + taken);
            helper.assertTrue(!click(op) && BuildAreas.at(chunk(kit, b)) == other, "The first orange click moved the chunk without a warning");
            BuildAreaWand.testNextClick(op);
            helper.assertTrue(BuildAreaWand.click(op) && BuildAreas.at(chunk(kit, b)) == area && other.chunks.isEmpty()
                    && area.chunks.size() == 2, "The second orange click did not move the chunk here");

            // Kingdom land stays red, and a click changes nothing.
            stand(kit, op, kit.nexusPos());
            BuildAreaWand.Look keep = BuildAreaWand.look(kit.rt, op, area.name);
            helper.assertTrue(keep.colour() == ClaimWand.Colour.RED && keep.line().equals(Text.get("areawand.kingdom")),
                    "Kingdom land is not red: " + keep);
            helper.assertTrue(!click(op) && BuildAreas.at(chunk(kit, kit.nexusPos())) == null, "A keep chunk went into the area");

            // Taking a chunk out needs a second click.
            stand(kit, op, a);
            helper.assertTrue(!click(op) && BuildAreas.at(chunk(kit, a)) == area, "The first yellow click took the chunk out");
            BuildAreaWand.testNextClick(op);
            helper.assertTrue(BuildAreaWand.click(op) && BuildAreas.at(chunk(kit, a)) == null, "The confirming click did not take it out");

            // Someone without charter.admin gets nothing from it.
            ServerPlayer stranger = kit.outsider();
            stranger.setItemInHand(InteractionHand.MAIN_HAND, BuildAreaWand.create(area));
            stand(kit, stranger, a);
            helper.assertTrue(!click(stranger) && BuildAreas.at(chunk(kit, a)) == null, "A non admin added a chunk with the wand");

            // A wand for an area that is gone is red.
            BuildAreas.delete(other);
            BuildAreaWand.Look gone = BuildAreaWand.look(kit.rt, op, other.name);
            helper.assertTrue(gone.colour() == ClaimWand.Colour.RED && !gone.adds(), "A deleted area's wand is not red: " + gone);
            other = null;
            helper.succeed();
        } finally {
            if (area != null) BuildAreas.delete(area);
            if (other != null) BuildAreas.delete(other);
            BuildAreas.save(kit.server);
            kit.server.getPlayerList().deop(op.nameAndId());
            kit.close();
        }
    }
}
