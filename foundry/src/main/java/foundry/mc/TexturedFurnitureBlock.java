package foundry.mc;

import eu.pb4.polymer.blocks.api.BlockModelType;
import eu.pb4.polymer.blocks.api.PolymerBlockModel;
import eu.pb4.polymer.blocks.api.PolymerBlockResourceUtils;
import eu.pb4.polymer.blocks.api.PolymerTexturedBlock;
import eu.pb4.polymer.virtualentity.api.ElementHolder;
import foundry.core.FurnitureDef;
import java.util.EnumMap;
import java.util.Map;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A furniture piece drawn as a real textured block (option B of the station blocks, 2026-11-10), not a stand-in with a
 * display over it. Polymer hands it spare vanilla full block states (its FULL_BLOCK pool) and the Java resource pack
 * draws them with the piece's {@code block_model}. A plain cube with one face all round (a cube_all model: the Bounty
 * Board and Guild Board since 2026-11-11, owner: "full block all sides the same", players build their frame round it)
 * takes one state whatever way it faces; any other model (the Fortune machine) takes one state per facing, the model
 * turned to face the placer. Every viewer gets that state; Geyser's custom block mapping
 * (examples/bedrock/custom_mappings/foundry_blocks.json) turns the same state into the Bedrock cube with that face, so
 * both editions see it, and no display entity is made. Already placed pieces keep their block and facing and simply
 * look like this.
 *
 * <p>The states come from a shared pool in request order, so the Bedrock mapping is checked against what was actually
 * handed out: by a gametest, and at startup against the mapping Geyser loads (BedrockBlocks).
 */
public final class TexturedFurnitureBlock extends FurnitureBlock implements PolymerTexturedBlock {
    /** Facings a placed piece may have; all are drawn with the one state. */
    public static final Direction[] FACINGS = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

    private final Map<Direction, BlockState> shown = new EnumMap<>(Direction.class);
    private final boolean cube;

    public TexturedFurnitureBlock(BlockBehaviour.Properties properties, FurnitureDef def) {
        super(properties, def);
        Identifier model = Identifier.parse(def.blockModel().toString());
        cube = isCube(model);
        BlockState one = null;
        for (Direction facing : FACINGS) {
            BlockState state;
            if (cube) {
                if (one == null) one = PolymerBlockResourceUtils.requestBlock(BlockModelType.FULL_BLOCK, PolymerBlockModel.of(model));
                state = one;
            } else {
                // the model's front is its north face; a block facing east is that model turned a quarter clockwise
                int y = (int) facing.toYRot() + 180;
                state = PolymerBlockResourceUtils.requestBlock(BlockModelType.FULL_BLOCK, PolymerBlockModel.of(model, 0, Math.floorMod(y, 360)));
            }
            if (state == null) throw new IllegalStateException("Foundry: no spare full block state left for " + def.id());
            shown.put(facing, state);
        }
    }

    /**
     * True when the block model is a plain cube that looks the same whichever way it faces: one face all round
     * (cube_all), or one face round the sides with its own top and bottom (cube_column, or cube_bottom_top with a
     * different top and bottom).
     */
    static boolean isCube(Identifier model) {
        try {
            var file = FoundryMod.assetsRoot().resolve(model.getNamespace()).resolve("models").resolve(model.getPath() + ".json");
            return java.nio.file.Files.isRegularFile(file) && (java.nio.file.Files.readString(file).contains("minecraft:block/cube_all")
                    || java.nio.file.Files.readString(file).contains("minecraft:block/cube_column")
                    || java.nio.file.Files.readString(file).contains("minecraft:block/cube_bottom_top"));
        } catch (java.io.IOException e) {
            return false;
        }
    }

    /** True for a plain cube, one state whatever way it faces. */
    public boolean cube() {
        return cube;
    }

    /** The spare vanilla state drawn facing north (for a cube, its only one). */
    public BlockState shownState() {
        return shown.get(Direction.NORTH);
    }

    /** The spare vanilla state drawn for this facing (for the Bedrock mapping check and tests). */
    public BlockState shownState(Direction facing) {
        return shown.get(facing);
    }

    @Override
    public BlockState getPolymerBlockState(BlockState state, PacketContext context) {
        return shown.get(state.getValue(FACING));
    }

    /** Break particles and sound follow the drawn block. */
    @Override
    public BlockState getPolymerBreakEventBlockState(BlockState state, PacketContext context) {
        return shown.get(state.getValue(FACING));
    }

    /** No display: the block itself is the model. */
    @Override
    public ElementHolder createElementHolder(ServerLevel level, BlockPos pos, BlockState state) {
        return null;
    }
}
