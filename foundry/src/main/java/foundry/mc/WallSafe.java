package foundry.mc;

import eu.pb4.polymer.core.api.block.PolymerBlock;
import eu.pb4.polymer.core.api.block.PolymerBlockUtils;
import eu.pb4.polymer.virtualentity.api.BlockWithElementHolder;
import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundStopSoundPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.JukeboxSong;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The Wall Safe (owner, 2026-11-20: "make it look like the concealed block for everyone then"): sneak and right click a
 * single chest with a Wall Safe Shell, and the chest becomes a safe that every player, Java or Bedrock, is shown as the
 * block behind it (one of {@link Look}). It is a real 27 slot container on the server: it opens, takes hoppers and gives
 * a comparator signal as a chest does, and Charter guards it as a chest. The client is never told it is a chest, so
 * x-ray and chest finders see the wall too. It breaks at the speed of the block it looks like, and drops a chest, the
 * shell and its contents. Sneak and right click it with both hands empty to turn it back into a plain chest (the shell
 * comes back). Its placer sees "Your wall safe" on the action bar when looking at it from close by.
 */
public final class WallSafe {
    public static final String SAFE_ITEM = "kingdoms:wall_safe_shell";

    public static WallSafeBlock SAFE_BLOCK;
    public static BlockEntityType<WallSafeEntity> SAFE_ENTITY;

    private WallSafe() {}

    static void register() {
        Identifier safeId = Identifier.parse("foundry:wall_safe");
        SAFE_BLOCK = Registry.register(BuiltInRegistries.BLOCK, safeId, new WallSafeBlock(BlockBehaviour.Properties.of()
                .setId(ResourceKey.create(Registries.BLOCK, safeId)).strength(2.5f, 6f).sound(SoundType.STONE)));
        SAFE_ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, safeId,
                new BlockEntityType<>(WallSafeEntity::new, java.util.Set.of(SAFE_BLOCK)));
        PolymerBlockUtils.registerBlockEntity(SAFE_ENTITY);
    }


    /** The blocks a safe may look like: full, plain wall blocks that look right as a single block anywhere. */
    public enum Look implements StringRepresentable {
        STONE(Blocks.STONE), COBBLESTONE(Blocks.COBBLESTONE), MOSSY_COBBLESTONE(Blocks.MOSSY_COBBLESTONE),
        STONE_BRICKS(Blocks.STONE_BRICKS), MOSSY_STONE_BRICKS(Blocks.MOSSY_STONE_BRICKS), CRACKED_STONE_BRICKS(Blocks.CRACKED_STONE_BRICKS),
        SMOOTH_STONE(Blocks.SMOOTH_STONE), ANDESITE(Blocks.ANDESITE), POLISHED_ANDESITE(Blocks.POLISHED_ANDESITE),
        DIORITE(Blocks.DIORITE), POLISHED_DIORITE(Blocks.POLISHED_DIORITE), GRANITE(Blocks.GRANITE), POLISHED_GRANITE(Blocks.POLISHED_GRANITE),
        DEEPSLATE(Blocks.DEEPSLATE), COBBLED_DEEPSLATE(Blocks.COBBLED_DEEPSLATE), DEEPSLATE_BRICKS(Blocks.DEEPSLATE_BRICKS),
        DEEPSLATE_TILES(Blocks.DEEPSLATE_TILES), POLISHED_DEEPSLATE(Blocks.POLISHED_DEEPSLATE), TUFF(Blocks.TUFF), TUFF_BRICKS(Blocks.TUFF_BRICKS),
        BRICKS(Blocks.BRICKS), MUD_BRICKS(Blocks.MUD_BRICKS), SANDSTONE(Blocks.SANDSTONE), SMOOTH_SANDSTONE(Blocks.SMOOTH_SANDSTONE),
        RED_SANDSTONE(Blocks.RED_SANDSTONE), OAK_PLANKS(Blocks.OAK_PLANKS), SPRUCE_PLANKS(Blocks.SPRUCE_PLANKS),
        BIRCH_PLANKS(Blocks.BIRCH_PLANKS), JUNGLE_PLANKS(Blocks.JUNGLE_PLANKS), ACACIA_PLANKS(Blocks.ACACIA_PLANKS),
        DARK_OAK_PLANKS(Blocks.DARK_OAK_PLANKS), MANGROVE_PLANKS(Blocks.MANGROVE_PLANKS), CHERRY_PLANKS(Blocks.CHERRY_PLANKS),
        BAMBOO_PLANKS(Blocks.BAMBOO_PLANKS), CRIMSON_PLANKS(Blocks.CRIMSON_PLANKS), WARPED_PLANKS(Blocks.WARPED_PLANKS),
        DIRT(Blocks.DIRT), NETHERRACK(Blocks.NETHERRACK), BLACKSTONE(Blocks.BLACKSTONE),
        POLISHED_BLACKSTONE_BRICKS(Blocks.POLISHED_BLACKSTONE_BRICKS), END_STONE(Blocks.END_STONE), END_STONE_BRICKS(Blocks.END_STONE_BRICKS),
        QUARTZ_BLOCK(Blocks.QUARTZ_BLOCK), PRISMARINE(Blocks.PRISMARINE), PRISMARINE_BRICKS(Blocks.PRISMARINE_BRICKS),
        DARK_PRISMARINE(Blocks.DARK_PRISMARINE), TERRACOTTA(Blocks.TERRACOTTA), CALCITE(Blocks.CALCITE), PACKED_MUD(Blocks.PACKED_MUD);

        public final Block block;

        Look(Block block) {
            this.block = block;
        }

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }

        /** The look for a block, or null when a safe may not look like it. */
        public static Look of(Block block) {
            for (Look l : values()) if (l.block == block) return l;
            return null;
        }
    }

    static InteractionResult hideChest(ServerPlayer p, ServerLevel level, UseOnContext ctx) {
        BlockPos pos = ctx.getClickedPos();
        BlockState chest = level.getBlockState(pos);
        if (!chest.is(Blocks.CHEST)) {
            p.sendSystemMessage(Component.literal("Use it on a chest").withStyle(ChatFormatting.AQUA), true);
            return InteractionResult.FAIL;
        }
        if (chest.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            p.sendSystemMessage(Component.literal("Single chests only").withStyle(ChatFormatting.AQUA), true);
            return InteractionResult.FAIL;
        }
        // the block behind the chest, the way the player faces
        Look look = Look.of(level.getBlockState(pos.relative(p.getDirection())).getBlock());
        if (look == null) {
            p.sendSystemMessage(Component.literal("Set the chest against stone, brick, planks or the like").withStyle(ChatFormatting.AQUA), true);
            return InteractionResult.FAIL;
        }
        if (!(level.getBlockEntity(pos) instanceof ChestBlockEntity box)) return InteractionResult.FAIL;
        NonNullList<ItemStack> items = NonNullList.withSize(27, ItemStack.EMPTY);
        for (int i = 0; i < Math.min(27, box.getContainerSize()); i++) items.set(i, box.removeItemNoUpdate(i));
        // the chest is empty now, so swapping it drops nothing: its items move into the safe
        level.setBlock(pos, SAFE_BLOCK.defaultBlockState().setValue(WallSafeBlock.LOOK, look), Block.UPDATE_ALL);
        if (level.getBlockEntity(pos) instanceof WallSafeEntity safe) {
            for (int i = 0; i < 27; i++) safe.setItem(i, items.get(i));
            safe.owner = p.getUUID();
            safe.setChanged();
        }
        level.playSound(null, pos, SoundEvents.STONE_PLACE, SoundSource.BLOCKS, 1f, 0.8f);
        if (!p.hasInfiniteMaterials()) ctx.getItemInHand().shrink(1);
        p.sendSystemMessage(Component.literal("Hidden as " + look.block.getName().getString()).withStyle(ChatFormatting.AQUA), true);
        return InteractionResult.SUCCESS;
    }

    public static final class WallSafeBlock extends Block implements PolymerBlock, EntityBlock {
        public static final EnumProperty<Look> LOOK = EnumProperty.create("look", Look.class);

        WallSafeBlock(BlockBehaviour.Properties props) {
            super(props);
            registerDefaultState(stateDefinition.any().setValue(LOOK, Look.STONE));
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(LOOK);
        }

        /** Every player, Java or Bedrock, is told the block it looks like: their client never hears of a chest. */
        @Override
        public BlockState getPolymerBlockState(BlockState state, PacketContext context) {
            return state.getValue(LOOK).block.defaultBlockState();
        }

        /** It breaks as the block it looks like would, so the client's own dig timing matches. */
        @Override
        protected float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
            return state.getValue(LOOK).block.defaultBlockState().getDestroyProgress(player, level, pos);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new WallSafeEntity(pos, state);
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)
                    || !(level.getBlockEntity(pos) instanceof WallSafeEntity safe)) return InteractionResult.SUCCESS;
            if (sp.isShiftKeyDown() && sp.getMainHandItem().isEmpty() && sp.getOffhandItem().isEmpty()) {
                unhide(sl, pos, safe, sp);
                return InteractionResult.SUCCESS;
            }
            sp.openMenu(safe);
            sl.playSound(null, pos, SoundEvents.CHEST_OPEN, SoundSource.BLOCKS, 0.5f, 0.9f);
            return InteractionResult.SUCCESS;
        }

        @Override
        protected boolean hasAnalogOutputSignal(BlockState state) {
            return true;
        }

        @Override
        protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos, Direction direction) {
            return AbstractContainerMenu.getRedstoneSignalFromBlockEntity(level.getBlockEntity(pos));
        }
    }

    /** Turns a safe back into a plain chest with the same items, and gives the shell back. */
    static void unhide(ServerLevel level, BlockPos pos, WallSafeEntity safe, ServerPlayer by) {
        NonNullList<ItemStack> items = NonNullList.withSize(27, ItemStack.EMPTY);
        for (int i = 0; i < 27; i++) items.set(i, safe.removeItemNoUpdate(i));
        safe.unhiding = true;
        level.setBlock(pos, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, by.getDirection().getOpposite()), Block.UPDATE_ALL);
        if (level.getBlockEntity(pos) instanceof ChestBlockEntity box) {
            for (int i = 0; i < 27; i++) box.setItem(i, items.get(i));
            box.setChanged();
        }
        by.getInventory().placeItemBackInInventory(new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(SAFE_ITEM))), net.minecraft.util.Prediction.SERVER_ONLY);
        by.sendSystemMessage(Component.literal("A plain chest again").withStyle(ChatFormatting.AQUA), true);
    }

    public static final class WallSafeEntity extends BaseContainerBlockEntity {
        private NonNullList<ItemStack> items = NonNullList.withSize(27, ItemStack.EMPTY);
        public UUID owner;
        boolean unhiding;

        public WallSafeEntity(BlockPos pos, BlockState state) {
            super(SAFE_ENTITY, pos, state);
        }

        @Override
        protected Component getDefaultName() {
            return Component.literal("Wall Safe");
        }

        @Override
        protected NonNullList<ItemStack> getItems() {
            return items;
        }

        @Override
        protected void setItems(NonNullList<ItemStack> items) {
            this.items = items;
        }

        @Override
        protected AbstractContainerMenu createMenu(int id, Inventory inventory) {
            return ChestMenu.threeRows(id, inventory, this);
        }

        @Override
        public int getContainerSize() {
            return 27;
        }

        @Override
        protected void loadAdditional(ValueInput in) {
            super.loadAdditional(in);
            items = NonNullList.withSize(27, ItemStack.EMPTY);
            net.minecraft.world.ContainerHelper.loadAllItems(in, items);
            owner = in.getString("owner").map(UUID::fromString).orElse(null);
        }

        @Override
        protected void saveAdditional(ValueOutput out) {
            super.saveAdditional(out);
            net.minecraft.world.ContainerHelper.saveAllItems(out, items);
            if (owner != null) out.putString("owner", owner.toString());
        }

        /** Broken: its contents, a chest and the shell drop (not when it is being turned back into a chest). */
        @Override
        public void preRemoveSideEffects(BlockPos pos, BlockState state) {
            // the contents drop by themselves (BlockEntity drops any container's); the chest and the shell come too
            if (!unhiding && level != null) {
                Containers.dropItemStack(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, new ItemStack(Items.CHEST));
                Containers.dropItemStack(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                        new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(SAFE_ITEM))));
            }
            super.preRemoveSideEffects(pos, state);
        }
    }

    /** Once a second: a safe's placer looking at it from close by is told it is theirs. */
    static void tick(MinecraftServer server) {
        if (server.getTickCount() % 20 != 0) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.isSpectator() || !(p.pick(5, 0f, false) instanceof BlockHitResult hit)
                    || hit.getType() != net.minecraft.world.phys.HitResult.Type.BLOCK) continue;
            if (p.level().getBlockEntity(hit.getBlockPos()) instanceof WallSafeEntity safe && p.getUUID().equals(safe.owner)) {
                p.sendSystemMessage(Component.literal("Your wall safe").withStyle(ChatFormatting.GRAY), true);
            }
        }
    }

}
