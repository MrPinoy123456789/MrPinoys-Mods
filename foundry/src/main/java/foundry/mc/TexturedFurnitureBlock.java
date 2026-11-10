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
 * display over it. Polymer hands it a spare vanilla state per facing (note block and similar full block states, its
 * FULL_BLOCK pool), and the Java resource pack draws that state with the piece's {@code block_model}, turned to face
 * the placer. Every viewer gets that state; Geyser's custom block mapping (examples/bedrock/custom_mappings/
 * foundry_blocks.json) turns the same states into a Bedrock custom block, so both editions see the real model, and no
 * display entity is made.
 *
 * <p>The states come from a shared pool in request order, so the Bedrock mapping is checked against what was actually
 * handed out: by a gametest, and at startup against the mapping Geyser loads (BedrockBlocks).
 */
public final class TexturedFurnitureBlock extends FurnitureBlock implements PolymerTexturedBlock {
    /** Facings in the order their states are requested, which fixes which spare state each one gets. */
    public static final Direction[] FACINGS = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

    private final Map<Direction, BlockState> shown = new EnumMap<>(Direction.class);

    public TexturedFurnitureBlock(BlockBehaviour.Properties properties, FurnitureDef def) {
        super(properties, def);
        Identifier model = Identifier.parse(def.blockModel().toString());
        for (Direction facing : FACINGS) {
            // the model's front is its north face; a block facing east is that model turned a quarter clockwise
            int y = (int) facing.toYRot() + 180;
            BlockState state = PolymerBlockResourceUtils.requestBlock(BlockModelType.FULL_BLOCK,
                    PolymerBlockModel.of(model, 0, Math.floorMod(y, 360)));
            if (state == null) throw new IllegalStateException("Foundry: no spare full block state left for " + def.id());
            shown.put(facing, state);
        }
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
