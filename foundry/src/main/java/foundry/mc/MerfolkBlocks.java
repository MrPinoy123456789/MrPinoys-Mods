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
 * The Merfolk trinket that becomes a block (owner, 2026-11-20):
 * <ul>
 *   <li>The placed Singing Shell ("also make it placeable to be used as a jukebox as well"): a right click on a block face
 *       with the shell, not sneaking, sets it down as a small conch (a walk-through block with the shell drawn on it; a
 *       sea pickle on Bedrock). Its discs stay in it, saved with the world. Right click with a music disc: it goes in.
 *       Right click with anything else: a random disc plays from there, heard about 24 blocks; again after the wait,
 *       another. Sneak and right click with both hands empty: the last disc comes out. Breaking it gives back the shell
 *       with its discs inside. It holds items, so Charter guards it as a chest; hoppers cannot reach it.</li>
 * </ul>
 */
public final class MerfolkBlocks {
    public static final String SHELL_ITEM = "kingdoms:singing_shell";

    public static PlacedShellBlock SHELL_BLOCK;
    public static BlockEntityType<PlacedShellEntity> SHELL_ENTITY;

    private MerfolkBlocks() {}

    static void register() {
        Identifier shellId = Identifier.parse("foundry:placed_singing_shell");
        SHELL_BLOCK = Registry.register(BuiltInRegistries.BLOCK, shellId, new PlacedShellBlock(BlockBehaviour.Properties.of()
                .setId(ResourceKey.create(Registries.BLOCK, shellId)).strength(0.5f).noCollision().noOcclusion()
                .sound(SoundType.CORAL_BLOCK)));
        SHELL_ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, shellId,
                new BlockEntityType<>(PlacedShellEntity::new, java.util.Set.of(SHELL_BLOCK)));
        PolymerBlockUtils.registerBlockEntity(SHELL_ENTITY);
        // a creative player's break drops nothing, as for any block (owner, 2026-11-22: "when I place them, they dupe")
        net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, be) -> {
            if (be instanceof PlacedShellEntity shell && player.hasInfiniteMaterials()) shell.creativeBreak = true;
            return true;
        });
        WallSafe.register();
    }

    /**
     * The item side: the Singing Shell clicked on a block face (not sneaking) is set down there. Null when this is not
     * one of those, so the item goes on as usual.
     */
    static InteractionResult useOn(String contentId, UseOnContext ctx) {
        if (!(ctx.getPlayer() instanceof ServerPlayer p) || !(ctx.getLevel() instanceof ServerLevel level)) return null;
        if (SHELL_ITEM.equals(contentId) && !p.isShiftKeyDown()) return placeShell(p, level, ctx);
        if (WallSafe.SAFE_ITEM.equals(contentId) && p.isShiftKeyDown()) return WallSafe.hideChest(p, level, ctx);
        return null;
    }

    // ---- the placed Singing Shell ----

    private static InteractionResult placeShell(ServerPlayer p, ServerLevel level, UseOnContext ctx) {
        BlockPlaceContext place = new BlockPlaceContext(ctx);
        if (!place.canPlace()) return InteractionResult.FAIL;
        BlockPos pos = place.getClickedPos();
        BlockState below = level.getBlockState(pos.below());
        if (!below.isFaceSturdy(level, pos.below(), Direction.UP)) {
            p.sendSystemMessage(Component.literal("Set it on solid ground").withStyle(ChatFormatting.AQUA), true);
            return InteractionResult.FAIL;
        }
        ItemStack stack = ctx.getItemInHand();
        BlockState state = SHELL_BLOCK.defaultBlockState().setValue(PlacedShellBlock.FACING, p.getDirection().getOpposite());
        if (!level.setBlock(pos, state, Block.UPDATE_ALL)) return InteractionResult.FAIL;
        if (level.getBlockEntity(pos) instanceof PlacedShellEntity be) {
            be.discs.clear();
            be.discs.addAll(SingingShell.discs(stack));
            // creative keeps the shell in hand, so the placed one was free: breaking it gives no second shell back
            be.free = p.hasInfiniteMaterials();
            be.setChanged();
        }
        level.playSound(null, pos, SoundEvents.CORAL_BLOCK_PLACE, SoundSource.BLOCKS, 1f, 1.2f);
        SingingShell.placedNow(p);
        if (!p.hasInfiniteMaterials()) stack.shrink(1);
        return InteractionResult.SUCCESS;
    }

    /** What a placed shell is playing: the sound, and when it ends. Keyed by dimension and position. */
    private record Tune(Identifier sound, long until, long started, java.util.Set<java.util.UUID> heard) {}

    private static final Map<String, Tune> TUNES = new HashMap<>();

    private static String key(Level level, BlockPos pos) {
        return level.dimension().identifier() + "@" + pos.asLong();
    }

    /** True while a placed shell here plays (for tests). */
    public static boolean playingAt(Level level, BlockPos pos) {
        Tune t = TUNES.get(key(level, pos));
        return t != null && level.getServer().getTickCount() < t.until();
    }

    static void playAt(ServerLevel level, BlockPos pos, ServerPlayer by, List<ItemStack> discs) {
        long now = level.getServer().getTickCount();
        Tune was = TUNES.get(key(level, pos));
        if (was != null && now - was.started() < 60) {
            by.sendSystemMessage(Component.literal("Wait a moment").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        stopAt(level, pos);
        if (discs.isEmpty()) {
            by.sendSystemMessage(Component.literal("No discs in the shell").withStyle(ChatFormatting.AQUA), true);
            return;
        }
        ItemStack disc = discs.get(level.getRandom().nextInt(discs.size()));
        var song = JukeboxSong.fromStack(disc).orElse(null);
        if (song == null) return;
        var sound = song.value().soundEvent();
        level.playSeededSound(null, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, sound, SoundSource.RECORDS,
                SingingShell.RANGE / 16f, 1f, level.getRandom().nextLong());
        var at = net.minecraft.world.phys.Vec3.atCenterOf(pos);
        TUNES.put(key(level, pos), new Tune(sound.value().location(), now + song.value().lengthInTicks(), now,
                SingingShell.inEarshot(level, at)));
        by.sendSystemMessage(Component.literal("Now playing: ").append(song.value().description()).withStyle(ChatFormatting.AQUA), true);
    }

    static void stopAt(ServerLevel level, BlockPos pos) {
        Tune t = TUNES.remove(key(level, pos));
        if (t == null) return;
        SingingShell.sendStop(level.getServer(), t.sound(), t.heard(), level, net.minecraft.world.phys.Vec3.atCenterOf(pos));
    }

    public static final class PlacedShellBlock extends Block implements PolymerBlock, BlockWithElementHolder, EntityBlock {
        public static final EnumProperty<Direction> FACING = HorizontalDirectionalBlock.FACING;
        private static final VoxelShape SHAPE = Block.box(3, 0, 3, 13, 6, 13);

        PlacedShellBlock(BlockBehaviour.Properties props) {
            super(props);
            registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACING);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
            return SHAPE;
        }

        @Override
        public BlockState getPolymerBlockState(BlockState state, PacketContext context) {
            var profile = context == null ? null : context.get(PacketContext.GAME_PROFILE);
            if (profile != null && foundry.core.Floodgate.isBedrock(profile.id())) return Blocks.SEA_PICKLE.defaultBlockState();
            return Blocks.STRUCTURE_VOID.defaultBlockState();
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new PlacedShellEntity(pos, state);
        }

        @Override
        protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                InteractionHand hand, BlockHitResult hit) {
            if (!stack.has(DataComponents.JUKEBOX_PLAYABLE)) return InteractionResult.TRY_WITH_EMPTY_HAND;
            if (!(level.getBlockEntity(pos) instanceof PlacedShellEntity be) || !(player instanceof ServerPlayer sp)) return InteractionResult.SUCCESS;
            if (be.discs.size() >= SingingShell.CAPACITY) {
                sp.sendSystemMessage(Component.literal("The shell is full (" + SingingShell.CAPACITY + ")").withStyle(ChatFormatting.AQUA), true);
                return InteractionResult.SUCCESS;
            }
            be.discs.add(stack.split(1));
            be.setChanged();
            sp.sendSystemMessage(Component.literal("Added a disc (" + be.discs.size() + ")").withStyle(ChatFormatting.AQUA), true);
            return InteractionResult.SUCCESS;
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)
                    || !(level.getBlockEntity(pos) instanceof PlacedShellEntity be)) return InteractionResult.SUCCESS;
            if (sp.isShiftKeyDown() && sp.getMainHandItem().isEmpty()) {
                if (be.discs.isEmpty()) {
                    sp.sendSystemMessage(Component.literal("The shell is empty").withStyle(ChatFormatting.AQUA), true);
                } else {
                    sp.setItemInHand(InteractionHand.MAIN_HAND, be.discs.remove(be.discs.size() - 1));
                    be.setChanged();
                }
                return InteractionResult.SUCCESS;
            }
            playAt(sl, pos, sp, be.discs);
            // one click, one tune: a held shell's play that arrives with this block click (Bedrock can send both) waits
            SingingShell.placedNow(sp);
            return InteractionResult.SUCCESS;
        }

        @Override
        public ElementHolder createElementHolder(ServerLevel level, BlockPos pos, BlockState state) {
            ElementHolder holder = new ElementHolder() {
                @Override
                public boolean startWatching(net.minecraft.server.network.ServerGamePacketListenerImpl connection) {
                    if (foundry.core.Floodgate.isBedrock(connection.getPlayer().getUUID())) return false;
                    return super.startWatching(connection);
                }
            };
            var item = BuiltInRegistries.ITEM.getValue(Identifier.parse(SHELL_ITEM));
            ItemDisplayElement display = new ItemDisplayElement(new ItemStack(item));
            display.setItemDisplayContext(ItemDisplayContext.FIXED);
            display.setScale(new Vector3f(0.6f, 0.6f, 0.6f));
            // lying on the ground, turned the way it was set down
            display.setLeftRotation(new Quaternionf().rotationY((float) Math.toRadians(-state.getValue(FACING).toYRot()))
                    .rotateX((float) Math.toRadians(-90)));
            display.setTranslation(new Vector3f(0f, -0.47f, 0f));
            holder.addElement(display);
            return holder;
        }
    }

    /** A placed shell's discs. It is a container to Charter (so claims guard it as a chest) but offers hoppers no slot. */
    public static final class PlacedShellEntity extends BlockEntity implements WorldlyContainer {
        public final List<ItemStack> discs = new ArrayList<>();
        /** Set down by a creative player, whose shell stayed in hand: no shell comes back when it breaks. */
        public boolean free;
        /** Being broken by a creative player now: nothing drops. */
        boolean creativeBreak;

        public PlacedShellEntity(BlockPos pos, BlockState state) {
            super(SHELL_ENTITY, pos, state);
        }

        @Override
        protected void loadAdditional(ValueInput in) {
            super.loadAdditional(in);
            discs.clear();
            in.read("discs", ItemContainerContents.CODEC).ifPresent(c -> c.nonEmptyItemCopyStream().forEach(discs::add));
            free = in.getString("free").isPresent();
        }

        @Override
        protected void saveAdditional(ValueOutput out) {
            super.saveAdditional(out);
            out.store("discs", ItemContainerContents.CODEC, ItemContainerContents.fromItems(discs));
            if (free) out.putString("free", "creative");
        }

        /**
         * Broken (by hand, an explosion or a command): the shell comes back with its discs, and its tune stops. A creative
         * player's break drops nothing, as for any block; a shell set down in creative (free) gives back its discs but no
         * shell, since the one placed never left the hand.
         */
        @Override
        public void preRemoveSideEffects(BlockPos pos, BlockState state) {
            if (level instanceof ServerLevel sl) {
                stopAt(sl, pos);
                if (creativeBreak) {
                    // nothing
                } else if (free) {
                    for (ItemStack d : discs) Containers.dropItemStack(sl, pos.getX() + 0.5, pos.getY() + 0.3, pos.getZ() + 0.5, d);
                } else {
                    var shell = new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(SHELL_ITEM)));
                    var def = FoundryMod.loaded().items().get(foundry.core.Ident.parse(SHELL_ITEM));
                    SingingShell.store(shell, new ArrayList<>(discs), def == null ? List.of() : def.lore());
                    Containers.dropItemStack(sl, pos.getX() + 0.5, pos.getY() + 0.3, pos.getZ() + 0.5, shell);
                }
                discs.clear();
            }
            super.preRemoveSideEffects(pos, state);
        }

        // Container, for Charter's chest rule; no slots for hoppers, nothing to take or put
        @Override public int[] getSlotsForFace(Direction side) { return new int[0]; }
        @Override public boolean canPlaceItemThroughFace(int slot, ItemStack stack, Direction side) { return false; }
        @Override public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction side) { return false; }
        @Override public int getContainerSize() { return 0; }
        @Override public boolean isEmpty() { return discs.isEmpty(); }
        @Override public ItemStack getItem(int slot) { return ItemStack.EMPTY; }
        @Override public ItemStack removeItem(int slot, int count) { return ItemStack.EMPTY; }
        @Override public ItemStack removeItemNoUpdate(int slot) { return ItemStack.EMPTY; }
        @Override public void setItem(int slot, ItemStack stack) {}
        @Override public boolean stillValid(Player player) { return true; }
        @Override public void clearContent() {}
    }

    static void clear() {
        TUNES.clear();
    }
}
