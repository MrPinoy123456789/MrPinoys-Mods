package chartercurrency;

import chartercurrency.core.Analytics;
import chartercurrency.core.EarnService;
import chartercurrency.core.KingdomNames;
import chartercurrency.core.KingdomSource;
import chartercurrency.core.Orders;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Weekly Kingdom Orders in the game: the Order Boards (universal: each serves the clicker's kingdom), handing in by right-clicking one with goods, deeds
 * counted as they happen (blocks placed on the kingdom's own land, wild dungeon clears, Supply Crates delivered
 * to an outpost by Charter's {@code orders progress} line), the pay, and the text above each board.
 *
 * <p>Off until {@code orders.json} says {@code "enabled": true}. Valor goes through the {@code orders} earn
 * source (no Renown from it); Renown goes to the kingdom as earned, so it counts on {@code /renown top}.
 */
final class KingdomOrders {

    static final String EARN_SOURCE = "orders";
    /** What a player with no kingdom sees on a board or with {@code /orders}: not an error. */
    static final String NO_KINGDOM = "Orders are for kingdoms. Join one to help.";
    private static final int WEEK_CHECK_TICKS = 200;
    private static final int DISPLAY_TICKS = 100;
    private static final int PRESENCE_TICKS = 6000;
    private static final long OUTPOSTS_READ_MS = 60_000L;
    /** How often each board's frame is looked at again: a slow timer, four block reads a board. */
    private static final int FRAME_TICKS = 600;

    final Orders orders;
    final OrderBoards boards;
    private final Services s;
    private final Path configDir;
    private final OrderBoardDisplays displays = new OrderBoardDisplays();
    private volatile OrdersConfigFile.Timing timing;
    private MinecraftServer server;

    private record Outpost(String name, String holder, int crates, double hoursLeft) {}
    private volatile List<Outpost> outposts = List.of();
    private volatile long outpostsReadAt;
    /** Per board key: whether it sits in a frame, from the last frame check. */
    private final Map<String, Boolean> framed = new java.util.concurrent.ConcurrentHashMap<>();

    KingdomOrders(Services services, Path configDir, Orders orders, OrderBoards boards, OrdersConfigFile.Timing timing) {
        this.s = services;
        this.configDir = configDir;
        this.orders = orders;
        this.boards = boards;
        this.timing = timing;
        orders.keepOldWeekPoints(timing.keepOldWeekPoints());
    }

    void register() {
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (level.isClientSide() || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
            BlockPos pos = hit.getBlockPos();
            BlockState state = level.getBlockState(pos);
            if (!boards.isBoard(level, pos, state, timing.boardBlocks())) return InteractionResult.PASS;
            if (hand == InteractionHand.MAIN_HAND) {
                // Remembered so the plain sign over it is drawn and cleared; the board needs no binding.
                if (enabled() && !boards.remembered(level, pos)) boards.add(level, pos, null, MintSites.blockId(state));
                handIn(sp);
            }
            return InteractionResult.CONSUME;
        });
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, blockEntity) -> {
            if (level.isClientSide() || !(player instanceof ServerPlayer sp)) return;
            if (boards.remembered(level, pos) || timing.boardBlocks().contains(MintSites.blockId(state))) {
                forget(level, pos);
                return;
            }
            broken(sp, level, pos, MintSites.blockId(state));
        });
    }

    /** Clears the sign over a board and forgets the board. True when one was remembered there. */
    boolean forget(Level level, BlockPos pos) {
        displays.clear(level, OrderBoards.key(level, pos), pos);
        framed.remove(OrderBoards.key(level, pos));
        return boards.remove(OrderBoards.key(level, pos));
    }

    void reload() {
        reload(OrdersConfigFile.load(configDir));
    }

    /** orders.json read strictly: throws when it cannot be read, so a reload keeps what is running. */
    OrdersConfigFile.Loaded readConfig() {
        return OrdersConfigFile.read(configDir);
    }

    /** Puts a read orders.json in place. True when anything in it differs from what was running. */
    boolean reload(OrdersConfigFile.Loaded l) {
        boolean changed = !l.settings().equals(orders.settings()) || !l.pool().equals(orders.pool())
                || !l.timing().equals(timing);
        orders.configure(l.settings(), l.pool());
        timing = l.timing();
        orders.keepOldWeekPoints(timing.keepOldWeekPoints());
        outpostsReadAt = 0;
        return changed;
    }

    boolean enabled() {
        return orders.settings().enabled();
    }

    // ---- the week, presence and the boards' text --------------------------------------------

    void tick(MinecraftServer server) {
        this.server = server;
        int t = server.getTickCount();
        if (t % WEEK_CHECK_TICKS == 0) roll();
        // Who is online is kept while orders are off too, so the first week after switching them on is sized by
        // the kingdoms' real members rather than the floor.
        if (t % PRESENCE_TICKS == 0) {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) seen(p);
        }
        if (!enabled()) return;
        if (t % DISPLAY_TICKS == 0) refreshDisplays(server);
    }

    /** Starts a new week when the reset time has passed, and pays last week's points as Renown. */
    boolean roll() {
        OrdersConfigFile.Timing tm = timing;
        boolean rolled = orders.roll(Orders.weekOf(Instant.now(), tm.resetZone(), tm.resetDay()));
        payRenownDue();
        return rolled;
    }

    /**
     * Pays each kingdom the Renown its points earned last week, as earned Renown (counts on {@code /renown top}),
     * then marks it paid. Owed Renown is kept in the orders state, so a restart in between still pays it.
     */
    void payRenownDue() {
        Map<String, Long> due = orders.renownDue();
        if (due.isEmpty()) return;
        for (Map.Entry<String, Long> e : due.entrySet()) {
            String kingdom = e.getKey();
            long renown = e.getValue();
            if (!s.treasury.creditRenown(kingdom, renown, "earned", "Kingdom Orders", EARN_SOURCE + " week")) {
                CharterCurrencyMod.LOG.warn("Kingdom Orders could not pay {} Renown to {}; kept for the next try",
                        renown, kingdom);
                continue;
            }
            orders.paid(kingdom);
            RenownShop.arrived(s, server, kingdom, renown, "from Kingdom Orders");
            s.log.tx(KingdomNames.traced(s.kingdoms.source(), kingdom) + " earned " + renown
                            + " Renown from last week's orders",
                    Analytics.Event.of(Analytics.ORDERS_WEEK_RENOWN).kingdom(kingdom).currency("renown").amount(renown));
            if (orders.settings().shoutOut() && server != null) {
                server.getPlayerList().broadcastSystemMessage(Component.literal(name(kingdom) + " earned " + renown
                        + " Renown from last week's orders.").withStyle(ChatFormatting.GOLD), false);
            }
        }
    }

    void seen(ServerPlayer player) {
        UUID id = player.getUUID();
        String kingdom;
        Long since;
        try {
            KingdomSource src = s.kingdoms.source();
            kingdom = src.kingdomOf(id).orElse("");
            java.util.OptionalLong joined = src.memberSince(id);
            since = joined.isPresent() ? joined.getAsLong() : null;
        } catch (RuntimeException e) {
            return;
        }
        orders.see(id.toString(), kingdom, System.currentTimeMillis(), since);
    }

    /** Draws every known board's sign now, for tests. */
    void refreshNow(MinecraftServer server) {
        refreshDisplays(server);
    }

    /** The sign entity drawn for a board, for tests. */
    net.minecraft.world.entity.Display.TextDisplay signFor(Level level, BlockPos pos) {
        return displays.entity(OrderBoards.key(level, pos));
    }

    private void refreshDisplays(MinecraftServer server) {
        for (Map.Entry<String, OrderBoards.Site> e : boards.all().entrySet()) {
            String[] parts = e.getKey().split(" ");
            if (parts.length != 4) continue;
            ServerLevel level = levelOf(server, parts[0]);
            if (level == null) continue;
            BlockPos pos;
            try {
                pos = new BlockPos(Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), Integer.parseInt(parts[3]));
            } catch (NumberFormatException bad) {
                continue;
            }
            // Blocks can be loaded before the chunk's entities: drawing then would spawn a second sign (review A8b).
            if (!level.hasChunkAt(pos) || !level.areEntitiesLoaded(net.minecraft.world.level.ChunkPos.pack(pos))) continue;
            if (!boards.isBoard(level, pos, level.getBlockState(pos), timing.boardBlocks())) {
                // The board was taken away without a break event (a command, an explosion): drop its sign.
                forget(level, pos);
                continue;
            }
            Boolean inFrame = framed.get(e.getKey());
            if (inFrame == null || server.getTickCount() % FRAME_TICKS == 0) {
                inFrame = framed(level, pos);
                framed.put(e.getKey(), inFrame);
            }
            displays.show(level, e.getKey(), pos, sign(inFrame), inFrame,
                    OrderBoardDisplays.spot(pos, level.getBlockState(pos), timing.sign()));
        }
    }

    /**
     * The sign over every board: the same for all, since each player sees their own kingdom's orders on a click.
     * A framed board adds when the week resets. Bedrock shows the same lines (Geyser draws them as a name tag).
     */
    Component sign(boolean inFrame) {
        MutableComponent out = Component.literal("Kingdom Orders").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD);
        out.append(Component.literal("\nRight-click for your orders").withStyle(ChatFormatting.GRAY));
        if (inFrame) out.append(Component.literal("\nResets in " + untilReset()).withStyle(ChatFormatting.GRAY));
        return out;
    }

    /**
     * A board in a frame: a solid full block on both sides of it along one axis, east and west or north and
     * south (a 3-wide wall). A framed board shows more: when the week resets, each order's Valor, and the week's
     * top helpers. Bedrock sees the same lines (Geyser draws the text as a name tag).
     */
    static boolean framed(Level level, BlockPos pos) {
        return solid(level, pos.east()) && solid(level, pos.west())
                || solid(level, pos.north()) && solid(level, pos.south());
    }

    private static boolean solid(Level level, BlockPos at) {
        return level.getBlockState(at).isCollisionShapeFullBlock(level, at);
    }

    private static ServerLevel levelOf(MinecraftServer server, String dimension) {
        for (ServerLevel level : server.getAllLevels()) {
            if (level.dimension().identifier().toString().equals(dimension)) return level;
        }
        return null;
    }

    /** This week's board for a kingdom, drawn on first ask. */
    Optional<Orders.Board> board(String kingdom) {
        roll();
        if (orders.board(kingdom, System.currentTimeMillis(), this::holdsOutpost).isEmpty()) return Optional.empty();
        return orders.peek(kingdom);
    }

    /** The lines over a plain board. */
    Component text(String kingdom, Orders.Board board) {
        return text(kingdom, board, false, null);
    }

    Component text(String kingdom, Orders.Board board, boolean inFrame) {
        return text(kingdom, board, inFrame, null);
    }

    /**
     * A kingdom's orders in chat. Short, a line an order (player-text rules). With a {@code viewer} (a player UUID)
     * each line is that player's own turn-in, nothing about the kingdom (owner, 2026-11-13): {@code Kelp 0/16
     * (+10 Valor)}, then {@code Kelp done}. Without one (staff) each line says how many members are done. A framed
     * board adds the time to the reset, each order's Valor, and the week's top helpers.
     */
    Component text(String kingdom, Orders.Board board, boolean inFrame, String viewer) {
        MutableComponent out = Component.literal(name(kingdom) + " Orders").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD);
        if (inFrame) out.append(Component.literal("\nResets in " + untilReset()).withStyle(ChatFormatting.GRAY));
        if (board == null) {
            out.append(Component.literal("\nNo orders this week").withStyle(ChatFormatting.GRAY));
            return out;
        }
        // Players never see "points" (owner, 2026-11-13): a point is 1 Renown, so the Renown is what is shown.
        out.append(Component.literal("\nRenown this week: " + Orders.points(board) + " (paid " + dayName() + ")")
                .withStyle(ChatFormatting.YELLOW));
        OrdersConfigFile.Timing tm = timing;
        if (tm.effortOn()) {
            // An order counts for the season once any member has done it.
            int filled = 0;
            for (Orders.Order o : board.orders) if (o.filled) filled++;
            out.append(Component.literal("\n" + tm.effortLabel() + ": " + filled + " of " + board.orders.size())
                    .withStyle(ChatFormatting.YELLOW));
        }
        boolean allMine = viewer != null;
        for (Orders.Order o : board.orders) {
            boolean mine = viewer != null && Orders.turnInDone(o, viewer);
            allMine &= mine;
            if (viewer == null) {
                out.append(Component.literal("\n" + o.label + ": " + Orders.doneCount(o) + " done")
                        .withStyle(ChatFormatting.WHITE));
            } else if (mine) {
                out.append(Component.literal("\n" + o.label + " done").withStyle(ChatFormatting.GREEN));
            } else {
                out.append(Component.literal("\n" + o.label + " " + Orders.broughtBy(o, viewer) + "/" + o.perMember)
                        .withStyle(ChatFormatting.WHITE));
                if (o.share > 0) {
                    out.append(Component.literal(" (+" + o.share + " Valor)").withStyle(ChatFormatting.AQUA));
                }
            }
            if (inFrame && viewer == null && o.share > 0) {
                out.append(Component.literal("  " + o.share + " Valor").withStyle(ChatFormatting.AQUA));
            }
            if (Orders.OUTPOST_SUPPLY.equals(o.kind) && !mine) {
                String hungry = hungriest(kingdom);
                if (hungry != null) out.append(Component.literal("\n" + hungry).withStyle(ChatFormatting.YELLOW));
            }
        }
        if (inFrame) {
            String top = topHelpers(board, 3);
            if (!top.isEmpty()) out.append(Component.literal("\nTop: " + top).withStyle(ChatFormatting.YELLOW));
        }
        out.append(Component.literal(allMine ? "\nAll done. Back " + dayName() : "\nRight-click with goods")
                .withStyle(ChatFormatting.GRAY));
        return out;
    }

    /** {@code 3d 4h}, {@code 5h}, or {@code under an hour} until the next reset. */
    String untilReset() {
        OrdersConfigFile.Timing tm = timing;
        long week = Orders.weekOf(Instant.now(), tm.resetZone(), tm.resetDay());
        long next = java.time.LocalDate.ofEpochDay(week + 7).atStartOfDay(tm.resetZone()).toInstant().toEpochMilli();
        long hours = Math.max(0, (next - System.currentTimeMillis()) / 3_600_000L);
        if (hours == 0) return "under an hour";
        return hours >= 24 ? hours / 24 + "d " + hours % 24 + "h" : hours + "h";
    }

    private String dayName() {
        String d = timing.resetDay().name();
        return d.charAt(0) + d.substring(1).toLowerCase(Locale.ROOT);
    }

    /** The week's biggest helpers on this board by Valor earned from it, names joined by commas. */
    String topHelpers(Orders.Board board, int count) {
        Map<String, Long> earned = new java.util.HashMap<>();
        for (Orders.Order o : board.orders) {
            for (Map.Entry<String, Long> e : o.settled.entrySet()) earned.merge(e.getKey(), e.getValue(), Long::sum);
        }
        List<String> names = new ArrayList<>();
        earned.entrySet().stream().filter(e -> e.getValue() > 0)
                .sorted((a, b) -> Long.compare(b.getValue(), a.getValue())).limit(count)
                .forEach(e -> {
                    try {
                        names.add(s.names.nameOf(UUID.fromString(e.getKey())));
                    } catch (IllegalArgumentException notUuid) {
                        names.add(e.getKey());
                    }
                });
        return String.join(", ", names);
    }

    /** For tests: the frame state a board's text was last drawn with. */
    Boolean framedFor(String key) {
        return framed.get(key);
    }

    // ---- handing in ---------------------------------------------------------------------------

    /**
     * A right-click on any board: the clicker's own kingdom's orders. Holding an order's item hands in every
     * matching stack in the inventory (owner, 2026-11-18). An empty hand shows the board in chat; sneaking with an
     * empty hand hands in everything the board wants.
     */
    void handIn(ServerPlayer player) {
        if (!enabled()) {
            say(player, "The Order Board is closed for now.", ChatFormatting.RED);
            return;
        }
        String kingdom;
        try {
            kingdom = s.kingdoms.source().kingdomOf(player.getUUID()).orElse(null);
        } catch (RuntimeException e) {
            say(player, "The kingdom records cannot be reached right now.", ChatFormatting.RED);
            return;
        }
        if (kingdom == null) {
            say(player, NO_KINGDOM, ChatFormatting.GRAY);
            return;
        }
        seen(player);
        Optional<Orders.Board> board = board(kingdom);
        if (board.isEmpty()) {
            say(player, "No orders this week.", ChatFormatting.GRAY);
            return;
        }
        ItemStack held = player.getMainHandItem();
        if (held.isEmpty() && player.isShiftKeyDown()) {
            handInAll(player, kingdom, board.get());
            return;
        }
        if (held.isEmpty()) {
            player.sendSystemMessage(text(kingdom, board.get(), false, player.getUUID().toString()));
            return;
        }
        if (held.has(DataComponents.CUSTOM_DATA)) {
            say(player, "The board wants plain goods, not that.", ChatFormatting.RED);
            return;
        }
        String itemId = BuiltInRegistries.ITEM.getKey(held.getItem()).toString();
        String potion = potionOf(held);
        int index = orders.find(kingdom, player.getUUID().toString(), o -> Orders.ITEM.equals(o.kind) && itemId.equals(o.target)
                && (o.potion == null || o.potion.equals(potion)));
        if (index < 0) {
            say(player, "This board does not want that.", ChatFormatting.RED);
            return;
        }
        Orders.Given g = giveFrom(player, kingdom, index, itemId, potion);
        if (g.status() != Orders.Status.OK) {
            refused(player, g);
            return;
        }
        String label = labelOf(kingdom, index);
        settle(player.getUUID(), player.getName().getString(), kingdom, label, g);
        player.sendSystemMessage(handInLine(label, g, pointsOf(kingdom, index), name(kingdom), dayName()), true);
    }

    /** Sneak and right-click with an empty hand: every item order the player still owes, from the whole inventory. */
    private void handInAll(ServerPlayer player, String kingdom, Orders.Board board) {
        String me = player.getUUID().toString();
        int handed = 0;
        for (int i = 0; i < board.orders.size(); i++) {
            Orders.Order o = board.orders.get(i);
            if (!Orders.ITEM.equals(o.kind) || Orders.turnInDone(o, me)) continue;
            Orders.Given g = giveFrom(player, kingdom, i, o.target, o.potion);
            if (g.status() != Orders.Status.OK) continue;
            String label = labelOf(kingdom, i);
            settle(player.getUUID(), player.getName().getString(), kingdom, label, g);
            player.sendSystemMessage(handInLine(label, g, pointsOf(kingdom, i), name(kingdom), dayName()));
            handed++;
        }
        if (handed == 0) say(player, "Nothing on you the board wants.", ChatFormatting.GRAY);
    }

    /**
     * Hands in plain stacks of {@code itemId} (and {@code potion}, when the order names one) from the player's
     * inventory toward order {@code index}, the main hand first. The goods leave the inventory and the inventory is
     * saved before anything is paid (as deposits). Status NOTHING when the player has none.
     */
    private Orders.Given giveFrom(ServerPlayer player, String kingdom, int index, String itemId, String potion) {
        List<ItemStack> stacks = new ArrayList<>();
        ItemStack hand = player.getMainHandItem();
        if (matches(hand, itemId, potion)) stacks.add(hand);
        for (ItemStack st : player.getInventory().getNonEquipmentItems()) {
            if (st != hand && matches(st, itemId, potion)) stacks.add(st);
        }
        long have = 0;
        for (ItemStack st : stacks) have += st.getCount();
        Orders.Given g = orders.give(kingdom, index, player.getUUID().toString(), have);
        if (g.status() != Orders.Status.OK) return g;
        long left = g.taken();
        for (ItemStack st : stacks) {
            if (left <= 0) break;
            int take = (int) Math.min(left, st.getCount());
            st.shrink(take);
            left -= take;
        }
        s.saveInventory(player);
        return g;
    }

    /** A plain stack of this item: no custom data, and the order's potion when it names one. */
    static boolean matches(ItemStack st, String itemId, String potion) {
        if (st.isEmpty() || st.has(DataComponents.CUSTOM_DATA)) return false;
        if (!BuiltInRegistries.ITEM.getKey(st.getItem()).toString().equals(itemId)) return false;
        return potion == null || potion.equals(potionOf(st));
    }

    /** The day the kingdom's Renown is paid, for lines that name it. */
    String payDay() {
        return dayName();
    }

    private long pointsOf(String kingdom, int index) {
        return orders.peek(kingdom).map(b -> Orders.pointsOf(b.orders.get(index))).orElse(0L);
    }

    static Component handInLine(String label, Orders.Given g) {
        return handInLine(label, g, 0, null, null);
    }

    /**
     * {@code +10 Coal. 6 to go.} on the way, {@code +16 Wheat. Done. +10 Valor. +4 Renown for Aurelia.} on the
     * hand-in that completes the player's turn-in (the kingdom's Renown is paid Monday).
     */
    static Component handInLine(String label, Orders.Given g, long renown, String kingdomName, String payDay) {
        StringBuilder b = new StringBuilder("+" + g.taken() + " " + label + ".");
        if (!g.filled()) {
            b.append(" ").append(g.left()).append(" to go.");
            return Component.literal(b.toString()).withStyle(ChatFormatting.GREEN);
        }
        b.append(" Done.");
        if (g.valor() > 0) b.append(" +").append(g.valor()).append(" Valor").append(g.valorCapped() ? " (weekly cap)." : ".");
        else if (g.valorCapped()) b.append(" Weekly Valor cap reached.");
        if (renown > 0) {
            // The kingdom's Renown is paid at the reset, so the line says when (review B14).
            b.append(" +").append(renown).append(" Renown").append(kingdomName == null ? "" : " for " + kingdomName)
                    .append(payDay == null ? "" : " on " + payDay).append(".");
        }
        return Component.literal(b.toString()).withStyle(ChatFormatting.GOLD);
    }

    private void refused(ServerPlayer player, Orders.Given g) {
        switch (g.status()) {
            case FILLED -> say(player, "You did this one this week. Try another.", ChatFormatting.GRAY);
            case OFF -> say(player, "The Order Board is closed for now.", ChatFormatting.RED);
            default -> say(player, "No order wants that right now.", ChatFormatting.GRAY);
        }
    }

    private String labelOf(String kingdom, int index) {
        return orders.peek(kingdom).map(b -> b.orders.get(index).label).orElse("goods");
    }

    // ---- deeds ------------------------------------------------------------------------------

    /** A block placed (the mixin, after the game accepted it). Counts on the player's own kingdom's land only. */
    void placed(ServerPlayer player, Level level, BlockPos pos, BlockItem item) {
        if (!enabled() || item == null) return;
        String blockId = BuiltInRegistries.BLOCK.getKey(item.getBlock()).toString();
        String kingdom = ownLand(player, level, pos);
        if (kingdom == null) return;
        if (board(kingdom).isEmpty()) return;
        int index = orders.find(kingdom, player.getUUID().toString(), o -> Orders.PLACE.equals(o.kind) && blockId.equals(o.target));
        if (index < 0) return;
        // Only a block above the most this player has had standing earns: break and place again earns nothing.
        if (!orders.placeCredit(kingdom, player.getUUID().toString(), blockId)) return;
        Orders.Given g = orders.give(kingdom, index, player.getUUID().toString(), 1);
        if (g.status() != Orders.Status.OK) return;
        String label = labelOf(kingdom, index);
        settle(player.getUUID(), player.getName().getString(), kingdom, label, g);
        player.sendSystemMessage(handInLine(label, g, pointsOf(kingdom, index), name(kingdom), dayName()), true);
    }

    private void broken(ServerPlayer player, Level level, BlockPos pos, String blockId) {
        if (!enabled()) return;
        String kingdom = ownLand(player, level, pos);
        if (kingdom == null) return;
        int index = orders.find(kingdom, player.getUUID().toString(), o -> Orders.PLACE.equals(o.kind) && blockId.equals(o.target));
        // Never moves progress between orders (review 2, item 7): it only lowers the count of blocks standing.
        if (index >= 0) orders.breakDebit(kingdom, player.getUUID().toString(), blockId);
    }

    /** Draws a kingdom's board again at once, keeping the week's progress. */
    boolean redraw(String kingdom) {
        roll();
        return orders.redraw(kingdom, System.currentTimeMillis(), this::holdsOutpost);
    }

    /** The player's kingdom when this block stands on that kingdom's land, else null. */
    String ownLand(ServerPlayer player, Level level, BlockPos pos) {
        try {
            KingdomSource src = s.kingdoms.source();
            if (!src.knowsLand()) return null;
            String kingdom = src.kingdomOf(player.getUUID()).orElse(null);
            if (kingdom == null) return null;
            String owner = src.landOwner(level.dimension().identifier().toString(), pos.getX() >> 4, pos.getZ() >> 4)
                    .orElse(null);
            return kingdom.equalsIgnoreCase(owner) ? kingdom : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** A wild dungeon clear reached the earn endpoint. */
    void dungeonCleared(UUID player, String name, String kingdom, int level) {
        if (!enabled() || kingdom == null) return;
        if (board(kingdom).isEmpty()) return;
        int index = orders.find(kingdom, player.toString(), o -> Orders.DUNGEON.equals(o.kind) && level >= o.minLevel);
        if (index < 0) return;
        Orders.Given g = orders.give(kingdom, index, player.toString(), 1);
        if (g.status() == Orders.Status.OK) settle(player, name, kingdom, labelOf(kingdom, index), g);
    }

    /**
     * {@code chartercurrency orders progress "<kingdom>" <kind> <count> <player>}, run by Charter: today only
     * {@code outpost_supply}, on each Supply Crate put in an outpost store. Returns what was counted.
     */
    Orders.Given progress(String kingdom, String kind, int count, UUID player, String name) {
        if (!enabled()) return new Orders.Given(Orders.Status.OFF, -1, 0, 0, false, 0, false, false, 0);
        if (board(kingdom).isEmpty()) return new Orders.Given(Orders.Status.NO_BOARD, -1, 0, 0, false, 0, false, false, 0);
        String k = kind.toLowerCase(Locale.ROOT);
        int index = orders.find(kingdom, player.toString(), o -> k.equals(o.kind) || k.equals(o.key));
        if (index < 0) return new Orders.Given(Orders.Status.NO_ORDER, -1, 0, 0, false, 0, false, false, 0);
        Orders.Given g = orders.give(kingdom, index, player.toString(), count);
        if (g.status() == Orders.Status.OK) settle(player, name, kingdom, labelOf(kingdom, index), g);
        return g;
    }

    // ---- pay --------------------------------------------------------------------------------

    /** Pays what a hand-in earned: the player's Valor, the kingdom's Renown, the shout-out, the analytics lines. */
    private void settle(UUID player, String name, String kingdom, String label, Orders.Given g) {
        if (g.valor() > 0 && s.earn != null) {
            EarnService.Result r = s.earn.award(player, name, kingdom, EARN_SOURCE, (int) Math.min(Integer.MAX_VALUE, g.valor()),
                    null, s.settings.today());
            if (!r.ok()) CharterCurrencyMod.LOG.warn("Kingdom Orders could not pay {} Valor to {}: no '{}' earn source",
                    g.valor(), name, EARN_SOURCE);
        }
        s.log.tx(name + " handed in " + g.taken() + " " + label + " for " + KingdomNames.traced(s.kingdoms.source(), kingdom)
                        + "; +" + g.valor() + " Valor",
                Analytics.Event.of(Analytics.ORDER_HANDIN).player(player, name).kingdom(kingdom).currency("valor")
                        .amount(g.valor()).put("order", label).put("count", g.taken()).put("left", g.left())
                        .put("capped", g.valorCapped()));
        if (g.renown() > 0) {
            s.treasury.creditRenown(kingdom, g.renown(), "earned", name, EARN_SOURCE);
            s.log.tx(KingdomNames.traced(s.kingdoms.source(), kingdom) + " earned " + g.renown() + " Renown from orders",
                    Analytics.Event.of(g.boardDone() ? Analytics.ORDERS_BOARD_DONE : Analytics.ORDER_FILLED)
                            .player(player, name).kingdom(kingdom).currency("renown").amount(g.renown())
                            .put("order", label));
        }
        if (g.filled()) effort(kingdom, g.index(), name);
        // A board is never "done" for a whole kingdom any more (orders are per player), so this never fires.
        if (g.boardDone() && orders.settings().shoutOut() && server != null) {
            server.getPlayerList().broadcastSystemMessage(Component.literal(name(kingdom) + " filled its orders this week.")
                    .withStyle(ChatFormatting.GOLD), false);
        }
        if (g.filled() && server != null) refreshDisplays(server);
    }

    /**
     * Runs {@code onFilledCommand} for an order that just filled (season points), once: the order records that it
     * ran, so a reload or restart never sends it again. A command that fails is logged, never retried.
     */
    private void effort(String kingdom, int index, String player) {
        OrdersConfigFile.Timing tm = timing;
        if (!tm.effortOn() || server == null) return;
        if (!orders.markEffort(kingdom, index)) return;
        String key = orders.peek(kingdom).map(b -> b.orders.get(index).key).orElse("");
        String line = tm.onFilledCommand()
                .replace("%kingdom_name%", name(kingdom))
                .replace("%kingdom%", kingdom)
                .replace("%order%", key)
                .replace("%player%", player == null ? "" : player);
        int result;
        try {
            result = server.getCommands().getDispatcher().execute(line,
                    server.createCommandSourceStack().withSuppressedOutput());
        } catch (Exception e) {
            CharterCurrencyMod.LOG.warn("Kingdom Orders on-filled command failed ({}): {}", e.getMessage(), line);
            result = -1;
        }
        lastEffortLine = line;
        effortRuns++;
        s.log.tx(KingdomNames.traced(s.kingdoms.source(), kingdom) + " filled order " + key
                        + "; ran '" + line + "' (" + result + ")",
                Analytics.Event.of(Analytics.ORDER_FILLED).kingdom(kingdom).put("order", key).put("effort", line)
                        .put("result", result));
    }

    /** The last on-filled line run and how many have run, for tests. */
    volatile String lastEffortLine;
    volatile int effortRuns;

    /** Tests swap the game side settings (the on-filled command) without a file. */
    void timingForTest(OrdersConfigFile.Timing t) {
        this.timing = t;
    }

    OrdersConfigFile.Timing timing() {
        return timing;
    }

    // ---- outposts (Charter's file) ------------------------------------------------------------

    boolean holdsOutpost(String kingdom) {
        for (Outpost o : outposts()) if (matches(o.holder(), kingdom)) return true;
        return false;
    }

    /** {@code Midgard needs 3 crates}, for the kingdom's outpost lowest on supply, or null. */
    private String hungriest(String kingdom) {
        Outpost low = null;
        for (Outpost o : outposts()) {
            if (!matches(o.holder(), kingdom)) continue;
            if (low == null || o.hoursLeft() < low.hoursLeft()) low = o;
        }
        if (low == null) return null;
        int want = Math.max(0, 6 - low.crates());
        return want > 0 ? low.name() + " needs " + want + (want == 1 ? " crate" : " crates") : null;
    }

    private boolean matches(String holder, String kingdom) {
        if (holder == null || kingdom == null) return false;
        if (holder.equalsIgnoreCase(kingdom)) return true;
        try {
            return holder.equalsIgnoreCase(s.kingdoms.source().displayName(kingdom));
        } catch (RuntimeException e) {
            return false;
        }
    }

    private List<Outpost> outposts() {
        long now = System.currentTimeMillis();
        if (now - outpostsReadAt < OUTPOSTS_READ_MS || server == null) return outposts;
        outpostsReadAt = now;
        Path file = server.getWorldPath(LevelResource.ROOT).resolve(timing.outpostsFile());
        List<Outpost> out = new ArrayList<>();
        if (Files.exists(file)) {
            try {
                out = parseOutposts(Files.readString(file, StandardCharsets.UTF_8));
            } catch (Exception e) {
                CharterCurrencyMod.LOG.warn("Kingdom Orders could not read {}", file, e);
            }
        }
        outposts = List.copyOf(out);
        return outposts;
    }

    /**
     * Charter's {@code outposts.json}: {@code {"supplies": bool, "outposts": [{name, holder (org id), holderName,
     * crates, hoursLeft, dry}]}} (owner-warfare, 2026-11-12), or a bare array. {@code "supplies": false} means
     * outposts eat no crates, so none is listed and no crate order is drawn: it could never fill.
     */
    private static List<Outpost> parseOutposts(String json) {
        JsonElement root = JsonParser.parseString(json);
        JsonObject obj = root.isJsonObject() ? root.getAsJsonObject() : null;
        if (obj != null && obj.has("supplies") && !obj.get("supplies").getAsBoolean()) return List.of();
        JsonArray list = root.isJsonArray() ? root.getAsJsonArray()
                : obj != null && obj.has("outposts") ? obj.getAsJsonArray("outposts") : new JsonArray();
        List<Outpost> out = new ArrayList<>();
        for (JsonElement el : list) {
            JsonObject o = el.getAsJsonObject();
            out.add(new Outpost(str(o, "name"), str(o, "holder"),
                    o.has("crates") ? o.get("crates").getAsInt() : 0,
                    o.has("hoursLeft") ? o.get("hoursLeft").getAsDouble() : 0));
        }
        return out;
    }

    /** Tests feed the parser a file's text. */
    void outpostsFromJsonForTest(String json) {
        outposts = List.copyOf(parseOutposts(json));
        outpostsReadAt = Long.MAX_VALUE / 2;
    }

    /** Tests point the outpost read at a list of their own. */
    void outpostsForTest(List<String[]> rows) {
        List<Outpost> out = new ArrayList<>();
        for (String[] r : rows) out.add(new Outpost(r[0], r[1], Integer.parseInt(r[2]), Double.parseDouble(r[3])));
        outposts = List.copyOf(out);
        outpostsReadAt = Long.MAX_VALUE / 2;
    }

    // ---- helpers ----------------------------------------------------------------------------

    private String name(String kingdom) {
        try {
            return KingdomNames.name(s.kingdoms.source(), kingdom);
        } catch (RuntimeException e) {
            return kingdom;
        }
    }

    static String potionOf(ItemStack stack) {
        PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
        if (contents == null) return null;
        return contents.potion().map(Holder::getRegisteredName).orElse(null);
    }

    private static void say(ServerPlayer player, String text, ChatFormatting colour) {
        player.sendSystemMessage(Component.literal(text).withStyle(colour), true);
    }

    private static String str(JsonObject o, String key) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : null;
    }

    void forgetDisplays() {
        displays.forgetAll();
    }
}
