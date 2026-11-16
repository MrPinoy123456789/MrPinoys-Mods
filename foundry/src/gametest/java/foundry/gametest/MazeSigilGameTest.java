package foundry.gametest;

import foundry.mc.BedrockBlocks;
import foundry.mc.MazeSigil;
import foundry.mc.TexturedFurnitureBlock;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.shapes.CollisionContext;

/**
 * The Pale Maze sigil (owner, 2026-11-16): a wall lever in creaking heart colours, a world fixture Wild Dungeons finds by
 * id and sets through the vanilla lit and facing properties. Dark when unlit, light 15 when lit; no item, no drop,
 * cannot be mined; hung on the wall behind its facing, drawn on its own eight spare states, the ones the Bedrock
 * mapping names. Ordinary levers are not touched.
 */
public final class MazeSigilGameTest {

    /** What Wild Dungeons does, with no Foundry classes: look it up by id and use the vanilla properties. */
    private static BlockState byId(boolean lit, Direction facing) {
        var block = BuiltInRegistries.BLOCK.getOptional(Identifier.parse("kingdoms:maze_sigil")).orElse(Blocks.RESPAWN_ANCHOR);
        return block.defaultBlockState().trySetValue(BlockStateProperties.LIT, lit)
                .trySetValue(HorizontalDirectionalBlock.FACING, facing);
    }

    @GameTest
    public void theSigilIsAWallFixtureFoundByIdThatLights(GameTestHelper helper) {
        BlockState dark = byId(false, Direction.WEST), lit = byId(true, Direction.WEST);
        helper.assertTrue(dark.getBlock() == MazeSigil.block(), "kingdoms:maze_sigil is not registered");
        helper.assertFalse(MazeSigil.block().defaultBlockState().getValue(BlockStateProperties.LIT), "placed lit by default");
        helper.assertTrue(dark.getValue(HorizontalDirectionalBlock.FACING) == Direction.WEST, "facing was not set");
        helper.assertValueEqual(dark.getLightEmission(), 0, "unlit light");
        helper.assertValueEqual(lit.getLightEmission(), 15, "lit light");
        helper.assertTrue(dark.getBlock().asItem() == Items.AIR, "the sigil has an item");
        helper.assertTrue(dark.getDestroySpeed(helper.getLevel(), BlockPos.ZERO) < 0, "the sigil can be mined");
        helper.assertTrue(dark.getBlock().getExplosionResistance() >= 3600000f, "an explosion can break the sigil");
        helper.assertTrue(dark.getBlock().getLootTable().isEmpty(), "the sigil has a loot table");
        helper.assertTrue(Blocks.LEVER.defaultBlockState().getLightEmission() == 0
                && BuiltInRegistries.BLOCK.getKey(Blocks.LEVER).toString().equals("minecraft:lever"), "the vanilla lever changed");

        // facing west it hangs on the block to its east: a plate against that side, nothing on the room side
        var plate = dark.getShape(helper.getLevel(), BlockPos.ZERO, CollisionContext.empty()).bounds();
        helper.assertTrue(plate.maxX == 1.0 && plate.minX >= 0.8 && plate.minY == 0 && plate.maxY == 1.0,
                "facing west is not a plate on the east side: " + plate);
        var collision = dark.getCollisionShape(helper.getLevel(), BlockPos.ZERO, CollisionContext.empty()).bounds();
        helper.assertTrue(collision.equals(plate), "collision " + collision + " is not the plate " + plate);

        // hung on a wall and lit, it lights the air in front of it
        BlockPos wall = new BlockPos(2, 2, 1), at = wall.west();
        helper.setBlock(wall, Blocks.STONE);
        helper.setBlock(at, dark);
        helper.setBlock(at, lit);
        BlockPos front = helper.absolutePos(at.west());
        helper.succeedWhen(() -> helper.assertTrue(helper.getLevel().getBrightness(LightLayer.BLOCK, front) == 14,
                "the air in front of a lit sigil is at " + helper.getLevel().getBrightness(LightLayer.BLOCK, front)));
    }

    /**
     * Each look and facing is drawn on its own spare open trapdoor state facing the same way (so the client's plate is the
     * server's), apart from each other and from the station cubes, and they are the states bedrock/block_states.json
     * names (the Geyser mapping is built from it). If Polymer's pool moves, this fails and says what to write there.
     */
    @GameTest
    public void sigilLooksAreOnStatesTheBedrockMappingNames(GameTestHelper helper) throws Exception {
        var file = java.nio.file.Path.of(System.getProperty("foundry.assets")).getParent().resolve("bedrock").resolve("block_states.json");
        var expected = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(file)).getAsJsonObject();
        var sigil = MazeSigil.block();
        var all = new HashSet<String>();
        Map<String, Map<String, String>> actual = new LinkedHashMap<>();
        for (boolean lit : new boolean[] {false, true}) {
            var byFacing = new LinkedHashMap<String, String>();
            for (Direction facing : MazeSigil.FACINGS) {
                BlockState shown = sigil.getPolymerBlockState(sigil.defaultBlockState().setValue(MazeSigil.LIT, lit).setValue(MazeSigil.FACING, facing), null);
                helper.assertTrue(shown == sigil.shownState(lit, facing), "the drawn state is not the requested one");
                helper.assertTrue(shown.getBlock() instanceof TrapDoorBlock && shown.getValue(TrapDoorBlock.OPEN)
                        && shown.getValue(TrapDoorBlock.FACING) == facing && !shown.getValue(TrapDoorBlock.WATERLOGGED),
                        "facing " + facing + " is drawn on " + shown);
                byFacing.put(facing.getSerializedName(), BedrockBlocks.key(shown));
                all.add(BedrockBlocks.key(shown));
            }
            actual.put(lit ? "lit" : "unlit", byFacing);
        }
        helper.assertValueEqual(all.size(), 8, "no two looks share a state");
        var stations = new HashSet<String>();
        for (var b : BuiltInRegistries.BLOCK) {
            if (!(b instanceof TexturedFurnitureBlock t)) continue;
            for (var facing : TexturedFurnitureBlock.FACINGS) stations.add(BedrockBlocks.key(t.shownState(facing)));
        }
        all.retainAll(stations);
        helper.assertTrue(all.isEmpty(), "the sigil shares a state with a station");
        var want = expected.getAsJsonObject("kingdoms:maze_sigil");
        boolean ok = want != null;
        for (var look : actual.entrySet()) {
            for (var f : look.getValue().entrySet()) {
                ok = ok && want.has(look.getKey()) && want.getAsJsonObject(look.getKey()).has(f.getKey())
                        && want.getAsJsonObject(look.getKey()).get(f.getKey()).getAsString().equals(f.getValue());
            }
        }
        helper.assertTrue(ok, "block_states.json must say \"kingdoms:maze_sigil\": " + new com.google.gson.Gson().toJson(actual));
        helper.succeed();
    }
}
