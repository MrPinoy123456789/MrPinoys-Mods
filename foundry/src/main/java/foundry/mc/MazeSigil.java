package foundry.mc;

import eu.pb4.polymer.blocks.api.BlockModelType;
import eu.pb4.polymer.blocks.api.PolymerBlockModel;
import eu.pb4.polymer.blocks.api.PolymerBlockResourceUtils;
import eu.pb4.polymer.blocks.api.PolymerTexturedBlock;
import java.util.EnumMap;
import java.util.Map;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The Pale Maze sigil (owner, 2026-11-16: "we need a custom sigil block instead of the lever (and make it glow/sparkle)
 * also they should be on the wall instead of the ground", then "use the creaking heart pallet and reskin the vanilla
 * lever", for the sigil only). A wall lever in creaking heart colours: dark bark base, an ember in the handle tip, dull
 * when {@code lit=false} and glowing at light 15, handle flipped down, when {@code lit=true}. {@code facing} means what it
 * means on a lever: the way it points, so it hangs on the block behind it. Ordinary levers are untouched.
 *
 * <p>A world fixture: no item, recipe or drop, and it cannot be mined (bedrock's hardness); an operator places or
 * removes it with /setblock. It has no behaviour of its own. Wild Dungeons (MazeSigils) places it, lights it on a right
 * click and makes the sound and sparkles; it finds it by id, kingdoms:maze_sigil, and the vanilla
 * {@link BlockStateProperties#LIT} and horizontal {@code facing} properties, so it needs no Foundry classes.
 *
 * <p>Drawn on spare open trapdoor states from Polymer's pool (the only wall hung shape it offers), one per look and
 * facing, with this jar's lever models (assets/kingdoms) turned to face; Polymer keeps real trapdoors looking normal.
 * The block's own shape is that trapdoor's plate, so server and client agree. Geyser's custom block mapping
 * (examples/bedrock, built by tools/gen_bedrock.py) draws the same lever on Bedrock. Polymer sends the lit block's
 * light to Java clients itself, because the drawn state gives none.
 */
public final class MazeSigil extends Block implements PolymerTexturedBlock {
    public static final Identifier ID = Identifier.parse("kingdoms:maze_sigil");
    public static final BooleanProperty LIT = BlockStateProperties.LIT;
    public static final EnumProperty<Direction> FACING = HorizontalDirectionalBlock.FACING;
    public static final Direction[] FACINGS = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

    private static MazeSigil block;

    private final Map<Direction, BlockState> unlitShown = new EnumMap<>(Direction.class);
    private final Map<Direction, BlockState> litShown = new EnumMap<>(Direction.class);

    private MazeSigil(BlockBehaviour.Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(LIT, false));
        for (Direction facing : FACINGS) {
            unlitShown.put(facing, request(facing, "kingdoms:block/maze_sigil"));
            litShown.put(facing, request(facing, "kingdoms:block/maze_sigil_lit"));
        }
    }

    /** An open trapdoor facing the same way hangs on the same wall: its plate is on the side behind it. */
    private static BlockState request(Direction facing, String model) {
        BlockModelType type = switch (facing) {
            case EAST -> BlockModelType.TRAPDOOR_EAST;
            case SOUTH -> BlockModelType.TRAPDOOR_SOUTH;
            case WEST -> BlockModelType.TRAPDOOR_WEST;
            default -> BlockModelType.TRAPDOOR_NORTH;
        };
        // the model points north; one facing east is that model turned a quarter clockwise
        int y = Math.floorMod((int) facing.toYRot() + 180, 360);
        BlockState state = PolymerBlockResourceUtils.requestBlock(type, PolymerBlockModel.of(Identifier.parse(model), 0, y));
        if (state == null) throw new IllegalStateException("Foundry: no spare trapdoor state left for " + model + " facing " + facing);
        return state;
    }

    /** Registers the block. Call after the furniture, so the station cubes keep the states they had before it. */
    static void register() {
        BlockBehaviour.Properties props = BlockBehaviour.Properties.of()
                .setId(ResourceKey.create(Registries.BLOCK, ID))
                .strength(-1.0f, 3600000.0f)
                .noLootTable()
                .noOcclusion()
                .sound(SoundType.CREAKING_HEART)
                .lightLevel(state -> state.getValue(LIT) ? 15 : 0);
        block = Registry.register(BuiltInRegistries.BLOCK, ID, new MazeSigil(props));
    }

    public static MazeSigil block() {
        return block;
    }

    /** The spare vanilla state drawn for this look and facing (for the Bedrock mapping check and tests). */
    public BlockState shownState(boolean lit, Direction facing) {
        return (lit ? litShown : unlitShown).get(facing);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, LIT);
    }

    @Override
    public BlockState getPolymerBlockState(BlockState state, PacketContext context) {
        return shownState(state.getValue(LIT), state.getValue(FACING));
    }

    /** Hit particles and sound follow the creaking heart, not the trapdoor the state borrows. */
    @Override
    public BlockState getPolymerBreakEventBlockState(BlockState state, PacketContext context) {
        return Blocks.CREAKING_HEART.defaultBlockState();
    }

    /** The plate the client sees, so outline and collision agree with it. */
    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shownState(false, state.getValue(FACING)).getShape(level, pos, context);
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shownState(false, state.getValue(FACING)).getCollisionShape(level, pos, context);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }
}
