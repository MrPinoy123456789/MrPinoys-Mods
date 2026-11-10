package charter.mc.guild;

import charter.guild.Guild;
import charter.id.PlayerId;
import charter.mc.CharterMod;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.FriendlyFire;
import charter.mc.Text;
import charter.mc.book.Cues;
import charter.mc.book.GuildPages;
import charter.mc.land.LandItems;
import charter.mc.terminal.TerminalBook;
import charter.mc.terminal.Terminals;
import charter.time.Durations;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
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
import net.minecraft.world.entity.player.Player;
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
 * The Mercenary Guild in the world. A board is a lectern Charter remembers in {@code guild_boards.json}: right-click one
 * and the contract board opens, on Java and Bedrock alike. The click is answered from the top of {@code Guard}'s use block
 * listener, ahead of every protection rule, so a board works inside the spawn for a player with no kingdom.
 *
 * <p>Operators get the board as an item ({@code /charter admin guild board give}); placing it needs the admin
 * permission, and only an operator can break one. Also here: the hook that tells the rules about a kill.
 */
public final class GuildBoards {

    /** The value of the {@code charter} custom data key on the board item. */
    public static final String KIND = "guild_board";
    /** Ticks a player waits between two openings, so a held button does not open the board over and over. */
    private static final int OPEN_GAP_TICKS = 10;

    private static final TerminalBook BOOK = new TerminalBook("guild_boards.json");
    private static final Map<UUID, Long> LAST_OPEN = new HashMap<>();
    private static Path dir;

    private GuildBoards() {
    }

    public static void register() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            dir = CharterServer.charterDir(server);
            BOOK.load(dir, CharterMod.LOG::warn);
            if (!BOOK.isEmpty()) CharterMod.LOG.info("Charter guild boards: {} loaded", BOOK.size());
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
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayer victim && CharterServer.running()) killed(victim, FriendlyFire.playerBehind(source.getEntity()));
        });
        GuildCommands.register();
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
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(Text.get("guild.item.name")).withStyle(ChatFormatting.GOLD));
        stack.set(DataComponents.LORE, new ItemLore(List.of(
                (Component) Component.literal(Text.get("guild.item.lore")).withStyle(ChatFormatting.GRAY))));
        return stack;
    }

    public static boolean isItem(ItemStack stack) {
        return KIND.equals(LandItems.kindOf(stack));
    }

    // ---- the click ----

    /** The answer to a right-click on a block, or null when it is no business of the Guild's. */
    public static InteractionResult useBlock(ServerPlayer player, Level level, InteractionHand hand, BlockHitResult hit) {
        if (!CharterServer.running()) return null;
        if (isItem(player.getItemInHand(hand))) return place(player, level, hand, hit);
        if (player.isSecondaryUseActive() && !player.getItemInHand(hand).isEmpty()) return null;
        BlockPos pos = hit.getBlockPos();
        // Any block at a registered spot answers: a lectern placed with the board item, or another mod's station block.
        if (!isBoard(level, pos)) return null;
        // The off hand's half of the same click is answered quietly, so no rule after this one speaks up.
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.SUCCESS_SERVER;
        long now = player.level().getServer().getTickCount();
        Long last = LAST_OPEN.get(player.getUUID());
        if (last == null || now - last >= OPEN_GAP_TICKS || now < last) {
            LAST_OPEN.put(player.getUUID(), now);
            Cues.click(player);
            GuildPages.board(player, null);
        }
        return InteractionResult.SUCCESS_SERVER;
    }

    /** An operator sets a board down. It is a stamped item, so nobody else can make one. */
    private static InteractionResult place(ServerPlayer player, Level level, InteractionHand hand, BlockHitResult hit) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.SUCCESS_SERVER;
        if (!charter.mc.CharterPerms.admin(player.createCommandSourceStack())) {
            player.sendSystemMessage(Component.literal(Text.get("guild.board.not_yours")).withStyle(ChatFormatting.YELLOW));
            return InteractionResult.SUCCESS_SERVER;
        }
        BlockPos clicked = hit.getBlockPos();
        BlockPos at = level.getBlockState(clicked).canBeReplaced() ? clicked : clicked.relative(hit.getDirection());
        if (!level.getBlockState(at).canBeReplaced()) {
            player.sendSystemMessage(Component.literal(Text.get("guild.board.blocked")).withStyle(ChatFormatting.YELLOW));
            return InteractionResult.SUCCESS_SERVER;
        }
        // The sloped top faces the operator, so a player coming from there reads it.
        level.setBlockAndUpdate(at, Blocks.LECTERN.defaultBlockState().setValue(LecternBlock.FACING, player.getDirection().getOpposite()));
        add(Terminals.spot(level, at));
        if (!player.isCreative()) player.getItemInHand(hand).shrink(1);
        player.sendSystemMessage(Component.literal(Text.get("guild.board.placed", "x", at.getX(), "y", at.getY(), "z", at.getZ())).withStyle(ChatFormatting.GREEN));
        return InteractionResult.SUCCESS_SERVER;
    }

    // ---- the kill ----

    /** Tells the rules about a player's death at a player's hand. An idle victim counts for nothing, which stops a farmed alt. */
    public static void killed(ServerPlayer victim, Player killer) {
        CharterRuntime rt = CharterServer.runtime();
        if (killer == null || killer == victim || !rt.knobs.guildEnabled) return;
        if (net.minecraft.util.Util.getMillis() - victim.getLastActionTime() > Durations.minutes(rt.knobs.presenceAfkMinutes)) return;
        rt.engine.recordSystem(Guild.kill(rt.state, rt.knobs, rt.clock.now(), new PlayerId(killer.getUUID()), new PlayerId(victim.getUUID())));
    }

    /** For tests: forgets the gap between openings. */
    public static void forget(MinecraftServer server, UUID id) {
        LAST_OPEN.remove(id);
    }
}
