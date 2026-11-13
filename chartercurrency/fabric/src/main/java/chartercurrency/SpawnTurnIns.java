package chartercurrency;

import chartercurrency.core.Analytics;
import chartercurrency.core.Currency;
import chartercurrency.core.ShopCatalog;
import chartercurrency.core.ShopEntry;
import chartercurrency.core.SpawnBuyer;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import eu.pb4.sgui.api.elements.GuiElementBuilder;
import eu.pb4.sgui.api.gui.SimpleGui;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Spawn turn-ins in the game (owner, 2026-11-13): staff bind any block at spawn ({@code chartercurrency buyer add
 * <x y z>}); right-clicking it opens a one-row chest menu, the kind Bedrock gets through Geyser, listing the items
 * the server buys. A tap sells one full stack of plain items from the inventory and pays whole Sovereigns into the
 * player's account. {@link SpawnBuyer} keeps the day's counts.
 */
final class SpawnTurnIns {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    /** One row: items from the left, Close at the right. */
    private static final int ROW = 9;

    /** {@code buyer_sites.json}: site key to the block bound there. */
    public static final class Sites {
        public Map<String, String> sites = new LinkedHashMap<>();

        public Sites() {}
    }

    final SpawnBuyer buyer;
    private final Services s;
    private final Path configDir;
    final ShopCatalog shop;
    private final Sites sites;
    private final Runnable sitesChanged;

    SpawnTurnIns(Services services, Path configDir, ShopCatalog shop, SpawnBuyer buyer, Sites sites,
                 Runnable sitesChanged) {
        this.s = services;
        this.configDir = configDir;
        this.shop = shop;
        this.buyer = buyer;
        this.sites = sites == null ? new Sites() : sites;
        if (this.sites.sites == null) this.sites.sites = new LinkedHashMap<>();
        this.sitesChanged = sitesChanged;
    }

    // ---- buyer.json ------------------------------------------------------------------------

    /** Reads {@code buyer.json}, writing the defaults when it is missing. An item that does not exist is left out. */
    static SpawnBuyer.Settings load(Path dir) {
        Path file = dir.resolve("buyer.json");
        SpawnBuyer.Settings d = SpawnBuyer.Settings.defaults();
        if (!Files.exists(file)) {
            write(file, d);
            return d;
        }
        try {
            JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            int perDay = root.has("perDay") ? root.get("perDay").getAsInt() : d.perDay();
            boolean perItem = root.has("perItem") && root.get("perItem").getAsBoolean();
            List<SpawnBuyer.Item> items = new ArrayList<>();
            if (root.has("items")) {
                for (JsonElement el : root.getAsJsonArray("items")) {
                    JsonObject o = el.getAsJsonObject();
                    SpawnBuyer.Item item = new SpawnBuyer.Item(str(o, "key"), str(o, "item"), str(o, "label"),
                            o.has("sovereigns") ? o.get("sovereigns").getAsLong() : 0,
                            o.has("stacksPerTurnIn") ? o.get("stacksPerTurnIn").getAsInt() : 1);
                    if (item.key().isEmpty() || item.item() == null || ItemBank.resolve(item.item()).isEmpty()
                            || item.sovereigns() <= 0) {
                        CharterCurrencyMod.LOG.warn("buyer.json: item '{}' ({}) is not understood; left out",
                                item.key(), item.item());
                        continue;
                    }
                    if (items.size() == ROW - 1) {
                        CharterCurrencyMod.LOG.warn("buyer.json: only {} items fit the menu; '{}' left out", ROW - 1,
                                item.key());
                        continue;
                    }
                    items.add(item);
                }
            } else {
                items = d.items();
            }
            return new SpawnBuyer.Settings(perDay, perItem, items);
        } catch (IOException | RuntimeException e) {
            CharterCurrencyMod.LOG.warn("buyer.json could not be read; the spawn buyer uses its defaults", e);
            return d;
        }
    }

    static void write(Path file, SpawnBuyer.Settings settings) {
        JsonObject root = new JsonObject();
        root.addProperty("perDay", settings.perDay());
        root.addProperty("perItem", settings.perItem());
        JsonArray items = new JsonArray();
        for (SpawnBuyer.Item i : settings.items()) {
            JsonObject o = new JsonObject();
            o.addProperty("key", i.key());
            o.addProperty("item", i.item());
            o.addProperty("label", i.label());
            o.addProperty("sovereigns", i.sovereigns());
            if (i.stacksPerTurnIn() != 1) o.addProperty("stacksPerTurnIn", i.stacksPerTurnIn());
            items.add(o);
        }
        root.add("items", items);
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(root), StandardCharsets.UTF_8);
        } catch (IOException e) {
            CharterCurrencyMod.LOG.warn("Could not write buyer.json", e);
        }
    }

    void reload() {
        buyer.configure(load(configDir));
        for (SpawnBuyer.Item i : buyer.settings().items()) {
            String why = resold(i);
            if (why != null) CharterCurrencyMod.LOG.warn("buyer.json: {} is not bought: {}", i.key(), why);
        }
    }

    /**
     * Why an item cannot be bought: the shop sells it for less than the buyer pays, so it could be bought and sold
     * back. Null when it is fine.
     */
    String resold(SpawnBuyer.Item item) {
        Currency coin = s.coin();
        for (ShopEntry e : shop.all()) {
            if (!e.enabled() || e.itemId() == null || !e.itemId().equals(item.item()) || e.quantity() <= 0) continue;
            Long price = e.price().get(coin);
            if (price == null) continue;
            // A stack bought from the shop costs less than the buyer pays for it.
            if (price * SpawnBuyer.STACK < item.sovereigns() * Analytics.MARKS_PER_SOVEREIGN * e.quantity()) {
                return "the shop sells it for less (" + e.key() + ")";
            }
        }
        return null;
    }

    /** The items on offer now: the configured list less any the shop undersells. */
    List<SpawnBuyer.Item> offered() {
        List<SpawnBuyer.Item> out = new ArrayList<>();
        for (SpawnBuyer.Item i : buyer.settings().items()) if (resold(i) == null) out.add(i);
        return out;
    }

    // ---- sites -----------------------------------------------------------------------------

    void register() {
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (level.isClientSide() || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
            BlockPos pos = hit.getBlockPos();
            if (!stands(level, pos)) return InteractionResult.PASS;
            if (hand == InteractionHand.MAIN_HAND) open(sp);
            return InteractionResult.CONSUME;
        });
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, blockEntity) -> {
            if (!level.isClientSide()) remove(level, pos);
        });
    }

    /** A buyer is bound here and the block it was bound on still stands. */
    synchronized boolean stands(Level level, BlockPos pos) {
        String block = sites.sites.get(MintSites.key(level, pos));
        return block != null && block.equals(MintSites.blockId(level.getBlockState(pos)));
    }

    synchronized boolean add(Level level, BlockPos pos, String blockId) {
        String was = sites.sites.put(MintSites.key(level, pos), blockId);
        if (blockId.equals(was)) return false;
        sitesChanged.run();
        return true;
    }

    synchronized boolean remove(Level level, BlockPos pos) {
        boolean removed = sites.sites.remove(MintSites.key(level, pos)) != null;
        if (removed) sitesChanged.run();
        return removed;
    }

    synchronized Map<String, String> all() {
        return new LinkedHashMap<>(sites.sites);
    }

    synchronized String json() {
        return JsonStateFile.toJson(sites);
    }

    // ---- the menu --------------------------------------------------------------------------

    void open(ServerPlayer player) {
        SimpleGui gui = new SimpleGui(MenuType.GENERIC_9x1, player, false);
        gui.setTitle(Component.literal("Turn-ins").withStyle(ChatFormatting.GOLD));
        draw(gui, player);
        gui.open();
    }

    private void draw(SimpleGui gui, ServerPlayer player) {
        List<SpawnBuyer.Item> items = offered();
        long day = s.settings.today();
        for (int slot = 0; slot < ROW - 1; slot++) {
            if (slot >= items.size()) {
                gui.clearSlot(slot);
                continue;
            }
            SpawnBuyer.Item item = items.get(slot);
            int left = buyer.left(player.getUUID().toString(), item.key(), day);
            Item icon = ItemBank.resolve(item.item()).orElse(Items.BARRIER);
            gui.setSlot(slot, new GuiElementBuilder(icon)
                    .setCount(SpawnBuyer.STACK)
                    .setName(Component.literal(item.label()).withStyle(ChatFormatting.WHITE))
                    .setLore(List.of(
                            Component.literal(SpawnBuyer.STACK + " for " + item.sovereigns() + " Sovereigns")
                                    .withStyle(ChatFormatting.GOLD),
                            left > 0 ? Component.literal(left + " left today")
                                    .withStyle(ChatFormatting.GRAY)
                                    : Component.literal("No turn-ins left today").withStyle(ChatFormatting.RED)))
                    .setCallback((i, t, a, g) -> {
                        sell(player, item);
                        draw(gui, player);
                    })
                    .build());
        }
        gui.setSlot(ROW - 1, new GuiElementBuilder(Items.BARRIER)
                .setName(Component.literal("Close").withStyle(ChatFormatting.RED))
                .setCallback((i, t, a, g) -> g.close())
                .build());
    }

    /** What happened to a sale, for tests. */
    enum Sale { SOLD, NO_STACK, NO_TURN_INS, NOT_PAID, NOT_BOUGHT }

    /** Sells one full stack of {@code item} from the player's inventory, plain items only. */
    Sale sell(ServerPlayer player, SpawnBuyer.Item item) {
        if (resold(item) != null) {
            say(player, "That is not bought here.", ChatFormatting.RED);
            return Sale.NOT_BOUGHT;
        }
        Optional<Item> want = ItemBank.resolve(item.item());
        if (want.isEmpty()) return Sale.NOT_BOUGHT;
        Inventory inv = player.getInventory();
        if (plainCount(inv, want.get()) < SpawnBuyer.STACK) {
            say(player, "You need " + SpawnBuyer.STACK + " " + item.label() + ".", ChatFormatting.RED);
            return Sale.NO_STACK;
        }
        String who = player.getUUID().toString();
        long day = s.settings.today();
        if (!buyer.take(who, item.key(), day)) {
            say(player, "No turn-ins left today.", ChatFormatting.RED);
            return Sale.NO_TURN_INS;
        }
        removePlain(inv, want.get(), SpawnBuyer.STACK);
        // The goods leave the inventory and the player is saved before the money moves (as deposits do).
        s.saveInventory(player);
        long marks = item.sovereigns() * Analytics.MARKS_PER_SOVEREIGN;
        var paid = s.economy.deposit(player.getUUID(), s.coin(), marks);
        if (!paid.ok()) {
            player.getInventory().add(new ItemStack(want.get(), SpawnBuyer.STACK));
            buyer.undo(who, item.key(), day);
            say(player, "The bank could not pay. Your items are back.", ChatFormatting.RED);
            return Sale.NOT_PAID;
        }
        String name = player.getName().getString();
        s.log.tx(name + " sold " + SpawnBuyer.STACK + " " + item.label() + " at spawn for " + item.sovereigns()
                        + " Sovereigns",
                Analytics.Event.of(Analytics.SPAWN_TURN_IN).player(player.getUUID(), name)
                        .currency(Analytics.COIN).amount(marks).balanceAfter(paid.actorBalance())
                        .put("item", item.item()).put("count", SpawnBuyer.STACK));
        s.flushMoney.run();
        int left = buyer.left(who, item.key(), day);
        say(player, "+" + item.sovereigns() + " Sovereigns for " + SpawnBuyer.STACK + " " + item.label() + ". "
                + (left == 0 ? "No turn-ins left today." : left + " left today."), ChatFormatting.GREEN);
        return Sale.SOLD;
    }

    /** Plain items only: nothing renamed, enchanted or damaged, no custom data. */
    static boolean plain(ItemStack stack, Item item) {
        return !stack.isEmpty() && stack.is(item) && stack.getComponentsPatch().isEmpty();
    }

    static int plainCount(Inventory inv, Item item) {
        int n = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (plain(inv.getItem(i), item)) n += inv.getItem(i).getCount();
        }
        return n;
    }

    private static void removePlain(Inventory inv, Item item, int count) {
        int left = count;
        for (int i = 0; i < inv.getContainerSize() && left > 0; i++) {
            ItemStack stack = inv.getItem(i);
            if (!plain(stack, item)) continue;
            int take = Math.min(left, stack.getCount());
            stack.shrink(take);
            left -= take;
        }
        inv.setChanged();
    }

    private static void say(ServerPlayer player, String text, ChatFormatting colour) {
        player.sendSystemMessage(Component.literal(text).withStyle(colour), true);
    }

    private static String str(JsonObject o, String key) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : null;
    }

    // ---- staff commands --------------------------------------------------------------------

    void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("chartercurrency")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("buyer")
                        .then(Commands.literal("add").then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .executes(this::addCommand)))
                        .then(Commands.literal("remove").then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .executes(this::removeCommand)))
                        .then(Commands.literal("list").executes(this::listCommand))
                        .then(Commands.literal("reload").executes(this::reloadCommand))));
    }

    private int addCommand(CommandContext<CommandSourceStack> ctx) {
        ServerLevel level = ctx.getSource().getLevel();
        BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
        String at = pos.getX() + " " + pos.getY() + " " + pos.getZ();
        if (level.getBlockState(pos).isAir()) {
            ctx.getSource().sendFailure(Messages.bad("Nothing stands at " + at + "."));
            return 0;
        }
        String block = MintSites.blockId(level.getBlockState(pos));
        if (!add(level, pos, block)) {
            ctx.getSource().sendSuccess(() -> Messages.body("The block at " + at + " is a buyer already."), false);
            return 1;
        }
        ctx.getSource().sendSuccess(() -> Messages.good("Spawn turn-ins at " + at + " (" + block + ")."), true);
        s.log.admin(ctx.getSource().getTextName() + " added spawn turn-ins at " + MintSites.key(level, pos));
        return 1;
    }

    private int removeCommand(CommandContext<CommandSourceStack> ctx) {
        ServerLevel level = ctx.getSource().getLevel();
        BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
        String at = pos.getX() + " " + pos.getY() + " " + pos.getZ();
        if (!remove(level, pos)) {
            ctx.getSource().sendFailure(Messages.bad("There are no turn-ins at " + at + "."));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Messages.good("Removed the turn-ins at " + at + "."), true);
        s.log.admin(ctx.getSource().getTextName() + " removed spawn turn-ins at " + MintSites.key(level, pos));
        return 1;
    }

    private int listCommand(CommandContext<CommandSourceStack> ctx) {
        SpawnBuyer.Settings cfg = buyer.settings();
        Map<String, String> where = all();
        ctx.getSource().sendSuccess(() -> Messages.title("Spawn turn-ins: " + where.size()), false);
        for (Map.Entry<String, String> e : where.entrySet()) {
            ctx.getSource().sendSuccess(() -> Messages.body("  " + e.getKey() + "  (" + e.getValue() + ")"), false);
        }
        ctx.getSource().sendSuccess(() -> Messages.body(cfg.perDay() + " a day " + (cfg.perItem() ? "for each item" : "in all")
                + ". Buys:"), false);
        for (SpawnBuyer.Item i : cfg.items()) {
            String why = resold(i);
            ctx.getSource().sendSuccess(() -> Messages.body("  " + i.label() + ": " + SpawnBuyer.STACK + " for "
                    + i.sovereigns() + " Sovereigns" + (why == null ? "" : "  OFF, " + why)), false);
        }
        return 1;
    }

    private int reloadCommand(CommandContext<CommandSourceStack> ctx) {
        reload();
        int n = offered().size();
        ctx.getSource().sendSuccess(() -> Messages.good("Reloaded buyer.json: " + n + " items bought, "
                + buyer.settings().perDay() + " turn-ins a day."), true);
        s.log.admin(ctx.getSource().getTextName() + " reloaded buyer.json");
        return 1;
    }
}
