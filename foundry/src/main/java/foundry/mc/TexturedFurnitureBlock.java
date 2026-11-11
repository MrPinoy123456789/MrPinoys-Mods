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
 * display over it. Since 2026-11-11 every such piece is a plain full cube with the same face on all six sides (owner:
 * "full block all sides the same"; players build their own frame round it), so Polymer hands it one spare vanilla full
 * block state (its FULL_BLOCK pool), whatever way it faces, and the Java resource pack draws that state with the
 * piece's {@code block_model} (a cube_all). Every viewer gets that state; Geyser's custom block mapping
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

    private final BlockState shown;

    public TexturedFurnitureBlock(BlockBehaviour.Properties properties, FurnitureDef def) {
        super(properties, def);
        Identifier model = Identifier.parse(def.blockModel().toString());
        shown = PolymerBlockResourceUtils.requestBlock(BlockModelType.FULL_BLOCK, PolymerBlockModel.of(model));
        if (shown == null) throw new IllegalStateException("Foundry: no spare full block state left for " + def.id());
    }

    /** The spare vanilla state drawn for this piece (for the Bedrock mapping check and tests). */
    public BlockState shownState() {
        return shown;
    }

    /** The same state for every facing: a cube with one face all round. */
    public BlockState shownState(Direction facing) {
        return shown;
    }

    @Override
    public BlockState getPolymerBlockState(BlockState state, PacketContext context) {
        return shown;
    }

    /** Break particles and sound follow the drawn block. */
    @Override
    public BlockState getPolymerBreakEventBlockState(BlockState state, PacketContext context) {
        return shown;
    }

    /** No display: the block itself is the model. */
    @Override
    public ElementHolder createElementHolder(ServerLevel level, BlockPos pos, BlockState state) {
        return null;
    }
}
