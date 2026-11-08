package charter.gametest;

import charter.id.ChunkKey;
import charter.id.OrgId;
import charter.mc.CharterRuntime;
import charter.mc.land.Hazards;
import charter.mc.land.Protection;
import charter.mc.map.MapView;
import charter.mc.season.WarTable;
import charter.season.SeasonBook;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * The War Table in a real world: an operator's command builds the plate, a neutral outpost puts no banner on it, a
 * held one puts its holder's colour on it, a new holder changes the colour, the outposts going neutral take it away,
 * nobody breaks or blows up the plate, and clearing it puts the ground back.
 *
 * <p>Like {@code SeasonGameTest}, everything runs inside this test's one tick: the season is shared by every test, so
 * the running flag and the standing outpost are set and put back before anyone else looks.
 */
public final class WarTableGameTest {

    @GameTest(maxTicks = 100)
    public void theWarTableShowsOnlyHeldOutposts(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            CharterRuntime rt = kit.rt;
            SeasonBook book = rt.state.season;
            helper.assertTrue(!book.running, "A season is already running in the test world");
            boolean enabledWas = rt.knobs.seasonEnabled;
            var spotsWas = new ArrayList<>(book.spots);
            var standingWas = new ArrayList<>(book.standing);
            var colorsWas = rt.knobs.tagColors;
            SeasonBook.WarTable tableWas = book.warTable;
            book.warTable = null;
            try {
                // Another test may leave an immutable map here: work on a copy, put the original back after.
                rt.knobs.tagColors = new LinkedHashMap<>(colorsWas);
                ServerPlayer red = kit.faction("Red");
                OrgId reds = kit.orgOf(red);
                ServerPlayer blue = kit.faction("Blue");
                OrgId blues = kit.orgOf(blue);
                rt.knobs.tagColors.put(MapView.colourKey(rt.state.org(reds).orElseThrow().name()), "#B02E26");
                rt.knobs.tagColors.put(MapView.colourKey(rt.state.org(blues).orElseThrow().name()), "#3C44AA");

                // Two spots 1024 blocks apart: at 1 block for 256 the plate is 7 cells a side.
                String dim = Protection.dimension(kit.level);
                book.spots.clear();
                SeasonBook.Spot a = spot(9_500 + kit.rx, new ChunkKey(dim, 3_000, 3_000), "Table Ford");
                SeasonBook.Spot b = spot(9_501 + kit.rx, new ChunkKey(dim, 3_064, 3_064), "Table Mill");
                book.spots.add(a);
                book.spots.add(b);

                // Build: the operator's command, standing in the kit's arena.
                BlockPos at = kit.pos(20, 0);
                var source = kit.server.createCommandSourceStack().withLevel(kit.level).withPosition(Vec3.atBottomCenterOf(at));
                kit.server.getCommands().performPrefixedCommand(source, "charter admin season table set 256");
                SeasonBook.WarTable t = book.warTable;
                helper.assertTrue(t != null, "The command did not build a War Table");
                helper.assertTrue(t.half == 3 && t.scale == 256, "The plate is the wrong size: half " + t.half + ", scale " + t.scale);
                int r = t.half + 1;
                helper.assertTrue(kit.level.getBlockState(new BlockPos(t.x, t.y + 1, t.z - r)).is(Blocks.LODESTONE), "North is not marked");
                helper.assertTrue(kit.level.getBlockState(new BlockPos(t.x + r, t.y + 1, t.z + r)).is(Blocks.DARK_OAK_PLANKS), "No frame");
                helper.assertTrue(kit.level.getBlockState(new BlockPos(t.x, t.y + 1, t.z + r + 1)).is(BlockTags.STANDING_SIGNS), "No sign");

                // Neutral: never on the table.
                book.running = true;
                rt.knobs.seasonEnabled = true;
                book.standing.clear();
                SeasonBook.Standing s = new SeasonBook.Standing();
                s.spot = a.id;
                book.standing.add(s);
                WarTable.refresh(kit.server);
                helper.assertTrue(t.marks.isEmpty(), "A neutral outpost is on the table");
                int i = Math.round((a.chunk.x() * 16 + 8 - t.centreX) / 256f);
                int j = Math.round((a.chunk.z() * 16 + 8 - t.centreZ) / 256f);
                BlockPos banner = WarTable.bannerAt(t, i, j);
                BlockState cellWas = kit.level.getBlockState(banner.below());
                helper.assertTrue(kit.level.getBlockState(banner).isAir(), "Something stands over a neutral outpost");

                // Held by the reds: a red banner on red concrete.
                s.holder = reds;
                WarTable.refresh(kit.server);
                helper.assertTrue(t.marks.size() == 1 && "red".equals(t.marks.getFirst().dye()), "No red banner: " + t.marks);
                helper.assertTrue(kit.level.getBlockState(banner).is(Blocks.BANNER.pick(DyeColor.RED)), "The banner is not red");
                helper.assertTrue(kit.level.getBlockState(banner.below()).is(Blocks.CONCRETE.pick(DyeColor.RED)), "The cell is not red");

                // Taken by the blues: the colour changes.
                s.holder = blues;
                WarTable.refresh(kit.server);
                helper.assertTrue(kit.level.getBlockState(banner).is(Blocks.BANNER.pick(DyeColor.BLUE)), "The banner did not turn blue");

                // Protected: a player cannot break it and an explosion leaves it.
                ServerPlayer stranger = kit.outsider();
                stranger.teleportTo(t.x + 0.5, t.y + 3, t.z + 0.5);
                BlockPos frame = new BlockPos(t.x - r, t.y + 1, t.z);
                stranger.gameMode.destroyBlock(frame);
                helper.assertTrue(kit.level.getBlockState(frame).is(Blocks.DARK_OAK_PLANKS), "A player broke the table");
                helper.assertTrue(Hazards.explodable(kit.level, null, List.of(frame, banner)).isEmpty(), "An explosion would break the table");

                // The reshuffle: every outpost neutral again, and the banner goes.
                s.holder = null;
                WarTable.refresh(kit.server);
                helper.assertTrue(t.marks.isEmpty() && kit.level.getBlockState(banner).isAir(), "The banner stayed after the outposts went neutral");
                helper.assertTrue(kit.level.getBlockState(banner.below()).equals(cellWas), "The cell did not go back to its land");

                // Clear: the ground comes back (the arena was air over stone).
                kit.server.getCommands().performPrefixedCommand(source, "charter admin season table clear");
                helper.assertTrue(book.warTable == null, "The table record is still there");
                helper.assertTrue(kit.level.getBlockState(new BlockPos(t.x, t.y + 1, t.z)).isAir(), "The plate is still standing");
                helper.assertTrue(kit.level.getBlockState(new BlockPos(t.x, t.y, t.z + r + 1)).isAir(), "The sign post is still standing");
                helper.assertTrue(kit.level.getBlockState(new BlockPos(t.x, t.y - 1, t.z)).is(Blocks.STONE), "The floor under it changed");
                helper.assertTrue(!WarTable.covers(kit.level, frame), "The cleared table is still protected");
            } finally {
                if (book.warTable != null) WarTable.clear(kit.server);
                book.warTable = tableWas;
                book.running = false;
                book.standing.clear();
                book.standing.addAll(standingWas);
                book.spots.clear();
                book.spots.addAll(spotsWas);
                rt.knobs.tagColors = colorsWas;
                rt.knobs.seasonEnabled = enabledWas;
            }
        }
        helper.succeed();
    }

    private static SeasonBook.Spot spot(long id, ChunkKey chunk, String name) {
        SeasonBook.Spot s = new SeasonBook.Spot();
        s.id = id;
        s.chunk = chunk;
        s.name = name;
        return s;
    }
}
