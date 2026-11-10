package charter.mc.bounty;

import charter.mc.CharterMod;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.book.BountyPages;
import charter.mc.book.Cues;
import charter.mc.land.LandItems;
import charter.mc.terminal.TerminalBook;
import charter.mc.terminal.Terminals;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.phys.BlockHitResult;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The Bounty Board in the world, built like the Guild's board: a lectern Charter remembers in
 * {@code bounty_boards.json}. Right-click one and the bounty menu opens ({@link BountyPages}), a dialog on Java and a
 * form on Bedrock. It is answered from the top of {@code Guard}'s use block listener, ahead of every protection rule,
 * so it works in the spawn for a player with no kingdom. Operators get it as an item ({@code /charter admin bounty
 * board give}); only they place or break one.
 */
public final class BountyBoards {

    /** The value of the {@code charter} custom data key on the board item. */
    public static final String KIND = "bounty_board";
    private static final int OPEN_GAP_TICKS = 10;

    private static final TerminalBook BOOK = new TerminalBook("bounty_boards.json");
    private static final Map<UUID, Long> LAST_OPEN = new HashMap<>();
    private static Path dir;

    private BountyBoards() {
    }

    static void register() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            dir = CharterServer.charterDir(server);
            BOOK.load(dir, CharterMod.LOG::warn);
            if (!BOOK.isEmpty()) CharterMod.LOG.info("Charter bounty boards: {} loaded", BOOK.size());
        });
        ServerLifecycleEvents.AFTER_SAVE.register((server, flush, force) -> save());
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            save();
            dir = null;
            LAST_OPEN.clear();
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (CharterServer.running() && !BOOK.isEmpty()) Terminals.sparks(server, BOOK.all());
        });
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, entity) -> {
            if (!CharterServer.running() || !isBoard(level, pos) || !(player instanceof ServerPlayer sp)) return true;
            return charter.mc.CharterPerms.admin(sp.createCommandSourceStack());
        });
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, entity) -> {
            if (isBoard(level, pos)) remove(Terminals.spot(level, pos));
        });
    }

    // ---- the registry ----

    public static TerminalBook book() {
        return BOOK;
    }

    public static boolean add(TerminalBook.Spot spot) {
        boolean added = BOOK.add(spot, null);
        if (added) save();
        return added;
    }

    public static boolean remove(TerminalBook.Spot spot) {
        boolean removed = BOOK.remove(spot);
        if (removed) save();
        return removed;
    }

    public static boolean isBoard(Level level, BlockPos pos) {
        return !BOOK.isEmpty() && BOOK.at(Terminals.spot(level, pos)) != null;
    }

    private static void save() {
        if (dir != null) BOOK.save(dir, CharterMod.LOG::warn);
    }

    // ---- the item ----

    public static ItemStack item() {
        ItemStack stack = new ItemStack(Items.LECTERN);
        CompoundTag tag = new CompoundTag();
        tag.putString(LandItems.KEY, KIND);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(Text.get("bounty.board.item.name")).withStyle(ChatFormatting.RED));
        stack.set(DataComponents.LORE, new ItemLore(List.of(
                (Component) Component.literal(Text.get("bounty.board.item.lore")).withStyle(ChatFormatting.GRAY))));
        return stack;
    }

    public static boolean isItem(ItemStack stack) {
        return KIND.equals(LandItems.kindOf(stack));
    }

    // ---- the click ----

    /** The answer to a right-click on a block, or null when it is no business of the bounty board's. */
    public static InteractionResult useBlock(ServerPlayer player, Level level, InteractionHand hand, BlockHitResult hit) {
        if (!CharterServer.running()) return null;
        if (isItem(player.getItemInHand(hand))) return place(player, level, hand, hit);
        if (player.isSecondaryUseActive() && !player.getItemInHand(hand).isEmpty()) return null;
        BlockPos pos = hit.getBlockPos();
        if (!isBoard(level, pos) || !level.getBlockState(pos).is(Blocks.LECTERN)) return null;
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.SUCCESS_SERVER;
        long now = player.level().getServer().getTickCount();
        Long last = LAST_OPEN.get(player.getUUID());
        if (last == null || now - last >= OPEN_GAP_TICKS || now < last) {
            LAST_OPEN.put(player.getUUID(), now);
            Cues.click(player);
            BountyPages.board(player, null);
        }
        return InteractionResult.SUCCESS_SERVER;
    }

    private static InteractionResult place(ServerPlayer player, Level level, InteractionHand hand, BlockHitResult hit) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.SUCCESS_SERVER;
        if (!charter.mc.CharterPerms.admin(player.createCommandSourceStack())) {
            player.sendSystemMessage(Component.literal(Text.get("bounty.board.not_yours")).withStyle(ChatFormatting.YELLOW));
            return InteractionResult.SUCCESS_SERVER;
        }
        BlockPos clicked = hit.getBlockPos();
        BlockPos at = level.getBlockState(clicked).canBeReplaced() ? clicked : clicked.relative(hit.getDirection());
        if (!level.getBlockState(at).canBeReplaced()) {
            player.sendSystemMessage(Component.literal(Text.get("bounty.board.blocked")).withStyle(ChatFormatting.YELLOW));
            return InteractionResult.SUCCESS_SERVER;
        }
        level.setBlockAndUpdate(at, Blocks.LECTERN.defaultBlockState().setValue(LecternBlock.FACING, player.getDirection().getOpposite()));
        add(Terminals.spot(level, at));
        if (!player.isCreative()) player.getItemInHand(hand).shrink(1);
        player.sendSystemMessage(Component.literal(Text.get("bounty.board.placed", "x", at.getX(), "y", at.getY(), "z", at.getZ()))
                .withStyle(ChatFormatting.GREEN));
        return InteractionResult.SUCCESS_SERVER;
    }

    /** For tests: forgets the gap between openings. */
    public static void forget(MinecraftServer server, UUID id) {
        LAST_OPEN.remove(id);
    }
}
