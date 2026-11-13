package foundry.mc;

import eu.pb4.polymer.core.api.block.SimplePolymerBlock;
import eu.pb4.polymer.virtualentity.api.BlockWithElementHolder;
import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.elements.BlockDisplayElement;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import foundry.core.FurnitureDef;
import java.util.List;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.storage.loot.LootParams;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * One registered block per furniture definition. It is a real block: it has hardness, drops its placing item through
 * the normal drop path, is placed and saved like any block, and keeps a cardinal {@code FACING}. Clients see a vanilla
 * stand-in block (barrier when solid, structure void when walk-through) with a display entity drawn over it; Polymer
 * creates that display from {@link #createElementHolder} when the block is placed or its chunk loads, so there is no
 * record to keep and nothing to rebuild by hand. See docs/FURNITURE_DECISION.md.
 *
 * <p>Bedrock players never get the display (Geyser cannot draw it on 26.3) and see the definition's
 * {@code bedrock_block} instead of the stand-in, when it names one. A station piece (foundry.core.Station) tells its
 * owning mod when it is placed, broken and clicked, through Stations.
 */
public class FurnitureBlock extends SimplePolymerBlock implements BlockWithElementHolder {
    public static final net.minecraft.world.level.block.state.properties.EnumProperty<Direction> FACING =
            HorizontalDirectionalBlock.FACING;

    private final FurnitureDef def;

    public FurnitureBlock(BlockBehaviour.Properties properties, FurnitureDef def) {
        super(properties, def.solid() ? Blocks.BARRIER : Blocks.STRUCTURE_VOID);
        this.def = def;
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    public FurnitureDef definition() {
        return def;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    public BlockState getPolymerBlockState(BlockState state, PacketContext context) {
        if (def.bedrockBlock() != null && bedrockViewer(context)) return bedrockState(state.getValue(FACING));
        return (def.solid() ? Blocks.BARRIER : Blocks.STRUCTURE_VOID).defaultBlockState();
    }

    /** The vanilla block Bedrock players see, turned the way this piece faces when that block can face. */
    public BlockState bedrockState(Direction facing) {
        BlockState shown = BuiltInRegistries.BLOCK.getValue(Identifier.parse(def.bedrockBlock().toString())).defaultBlockState();
        if (shown.hasProperty(HorizontalDirectionalBlock.FACING)) shown = shown.setValue(HorizontalDirectionalBlock.FACING, facing);
        return shown;
    }

    /** True when the packet goes to a Bedrock (Floodgate) player; false when nobody is known. */
    private static boolean bedrockViewer(PacketContext context) {
        if (context == null) return false;
        var profile = context.get(PacketContext.GAME_PROFILE);
        return profile != null && foundry.core.Floodgate.isBedrock(profile.id());
    }

    /** Only who the station allows (foundry:place_station unless its break_permission says "*") may break a station; anyone else makes no progress on it. */
    @Override
    protected float getDestroyProgress(BlockState state, net.minecraft.world.entity.player.Player player,
            net.minecraft.world.level.BlockGetter level, BlockPos pos) {
        if (def.station() != null && player instanceof ServerPlayer sp && !Stations.mayBreak(sp, def.station())) return 0f;
        return super.getDestroyProgress(state, player, level, pos);
    }

    /** A station tells its owning mod it is gone, unless Foundry itself took it away (a refused placement). */
    @Override
    protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean movedByPiston) {
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston);
        if (def.station() != null && !Stations.quiet() && !Stations.released(level, pos)) {
            Stations.run(level, def.station().onBreak(), pos, state.getValue(FACING), null);
        }
    }

    /** A station whose owner has no click of its own (on_use) runs its command for the player who clicked. */
    @Override
    protected net.minecraft.world.InteractionResult useWithoutItem(BlockState state, net.minecraft.world.level.Level level,
            BlockPos pos, net.minecraft.world.entity.player.Player player, net.minecraft.world.phys.BlockHitResult hit) {
        if (def.station() == null || def.station().onUse().isEmpty()) return super.useWithoutItem(state, level, pos, player, hit);
        if (level instanceof ServerLevel server && player instanceof ServerPlayer sp) {
            Stations.run(server, def.station().onUse(), pos, state.getValue(FACING), sp);
        }
        return net.minecraft.world.InteractionResult.SUCCESS;
    }

    /** Break particles and sound follow the visible block (or planks for an item display), not the stand-in. */
    @Override
    public BlockState getPolymerBreakEventBlockState(BlockState state, PacketContext context) {
        if (def.block() != null) {
            return BuiltInRegistries.BLOCK.getValue(Identifier.parse(def.block().toString())).defaultBlockState();
        }
        return Blocks.OAK_PLANKS.defaultBlockState();
    }

    /** The stand-in looks different from this block's real hardness, so let Polymer drive mining on the server. */
    @Override
    public boolean handleMiningOnServer(ItemStack tool, BlockState state, BlockPos pos, ServerPlayer player) {
        return true;
    }

    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        var item = FoundryItems.get(def.placedBy());
        return item == null ? List.of() : List.of(new ItemStack(item));
    }

    @Override
    public ElementHolder createElementHolder(ServerLevel level, BlockPos pos, BlockState state) {
        ElementHolder holder = new ElementHolder() {
            @Override
            public boolean startWatching(net.minecraft.server.network.ServerGamePacketListenerImpl connection) {
                // Geyser cannot translate item or block displays on 26.3; Bedrock players see bedrock_block instead
                if (foundry.core.Floodgate.isBedrock(connection.getPlayer().getUUID())) return false;
                return super.startWatching(connection);
            }
        };
        Direction facing = state.getValue(FACING);
        float s = (float) def.scale();
        Quaternionf rotation = new Quaternionf().rotationY((float) Math.toRadians(-facing.toYRot()));
        Vector3f lift = new Vector3f(0f, (float) def.offsetY(), 0f);

        if (def.block() != null) {
            var block = BuiltInRegistries.BLOCK.getValue(Identifier.parse(def.block().toString()));
            BlockDisplayElement display = new BlockDisplayElement(block.defaultBlockState());
            // A block display's origin is a corner: rotate about its centre, then centre that on this block.
            Vector3f half = new Vector3f(s / 2f, s / 2f, s / 2f).rotate(rotation);
            display.setScale(new Vector3f(s, s, s));
            display.setLeftRotation(rotation);
            display.setTranslation(new Vector3f(lift).sub(half));
            holder.addElement(display);
        } else {
            var item = BuiltInRegistries.ITEM.getValue(Identifier.parse(def.item().toString()));
            ItemDisplayElement display = new ItemDisplayElement(new ItemStack(item));
            display.setItemDisplayContext(ItemDisplayContext.FIXED);
            display.setScale(new Vector3f(s, s, s));
            display.setLeftRotation(rotation);
            display.setTranslation(lift);
            holder.addElement(display);
        }
        return holder;
    }
}
