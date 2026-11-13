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
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.level.block.state.BlockState;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Spawn turn-ins in the game, as chest shops (owner, 2026-11-13): one chest per item with a sign on it. Right-click
 * the sign or the chest with a full stack of plain items in the inventory and it sells: 64 leave, whole Sovereigns go
 * to the bank. The chest never opens. The sign reads {@code [ SELL ] / 64 Wheat / 20 Sovereigns / 0/32}, the last
 * line each player's own sold count today, sent to that player as their own copy of the sign. {@link SpawnBuyer}
 * keeps the day's counts.
 */
final class SpawnTurnIns {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    /** How far from a shop's sign a player gets their own copy of it, in blocks. */
    private static final double SIGN_RANGE = 32;
    /** How often signs near players are looked at, and how often every copy is sent again (a chunk reload resets it). */
    private static final int SIGN_TICKS = 20;
    private static final int RESEND_TICKS = 200;
    /** The widest a sign line can be on Java, in font pixels. */
    private static final int SIGN_WIDTH = 90;

    /** One chest shop: the chest's block, the item it buys and where its sign stands ({@code x y z}). */
    public static final class Shop {
        public String block;
        public String item;
        public String sign;

        public Shop() {}

        Shop(String block, String item, String sign) {
            this.block = block;
            this.item = item;
            this.sign = sign;
        }
    }

    /** {@code buyer_sites.json}: chest site key to its shop. */
    public static final class Sites {
        public Map<String, Shop> shops = new LinkedHashMap<>();

        public Sites() {}
    }

    final SpawnBuyer buyer;
    private final Services s;
    private final Path configDir;
    final ShopCatalog shop;
    private final Sites sites;
    private final Runnable sitesChanged;
    /** Per player and shop: the last line four sent to them while they were near. */
    private final Map<String, String> sent = new HashMap<>();

    SpawnTurnIns(Services services, Path configDir, ShopCatalog shop, SpawnBuyer buyer, Sites sites,
                 Runnable sitesChanged) {
        this.s = services;
        this.configDir = configDir;
        this.shop = shop;
        this.buyer = buyer;
        this.sites = sites == null ? new Sites() : sites;
        if (this.sites.shops == null) this.sites.shops = new LinkedHashMap<>();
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

    /** Reads buyer.json again and rewrites every shop's sign (a price or label may have changed). */
    void reload(MinecraftServer server) {
        buyer.configure(load(configDir));
        for (SpawnBuyer.Item i : buyer.settings().items()) {
            String why = resold(i);
            if (why != null) CharterCurrencyMod.LOG.warn("buyer.json: {} is not bought: {}", i.key(), why);
            for (String line : List.of(SpawnBuyer.STACK + " " + i.label(), i.sovereigns() + " Sovereigns")) {
                if (width(line) > SIGN_WIDTH) {
                    CharterCurrencyMod.LOG.warn("buyer.json: the sign line '{}' is too wide for a sign; shorten the label",
                            line);
                }
            }
        }
        if (server != null) {
            for (Map.Entry<String, Shop> e : all().entrySet()) {
                ServerLevel level = levelOf(server, e.getKey());
                BlockPos sign = signPos(e.getValue());
                if (level != null && sign != null && level.hasChunkAt(sign)) writeSign(level, sign, e.getValue().item);
            }
        }
        synchronized (sent) {
            sent.clear();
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

    Optional<SpawnBuyer.Item> item(String key) {
        for (SpawnBuyer.Item i : buyer.settings().items()) if (i.key().equalsIgnoreCase(key)) return Optional.of(i);
        return Optional.empty();
    }

    // ---- shops in the world ---------------------------------------------------------------

    void register() {
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (level.isClientSide() || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
            String chest = shopAt(level, hit.getBlockPos());
            if (chest == null) return InteractionResult.PASS;
            // The chest never opens and the sign is never edited: every click on either is a sale attempt.
            if (hand == InteractionHand.MAIN_HAND) {
                Shop at = shopOf(chest);
                Optional<SpawnBuyer.Item> item = at == null ? Optional.empty() : item(at.item);
                if (item.isEmpty()) {
                    say(sp, "This shop is closed.", ChatFormatting.RED);
                } else {
                    sell(sp, item.get());
                    sendSign(sp, (ServerLevel) level, chest, at);
                }
            }
            return InteractionResult.CONSUME;
        });
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, blockEntity) -> {
            if (level.isClientSide()) return;
            String chest = shopAtBroken(level, pos, state);
            if (chest != null) unbind(chest);
        });
    }

    /** The chest site of a shop whose chest or sign stands at this position, or null. */
    String shopAt(Level level, BlockPos pos) {
        return shopAtBroken(level, pos, level.getBlockState(pos));
    }

    /** As {@link #shopAt}, judged by the block that was there (a break has already removed it). */
    synchronized String shopAtBroken(Level level, BlockPos pos, BlockState state) {
        String key = MintSites.key(level, pos);
        Shop direct = sites.shops.get(key);
        if (direct != null && direct.block != null && direct.block.equals(MintSites.blockId(state))) return key;
        String dim = level.dimension().identifier().toString();
        String at = pos.getX() + " " + pos.getY() + " " + pos.getZ();
        if (!isSign(state)) return null;
        for (Map.Entry<String, Shop> e : sites.shops.entrySet()) {
            if (at.equals(e.getValue().sign) && e.getKey().startsWith(dim + " ")) return e.getKey();
        }
        return null;
    }

    synchronized Shop shopOf(String chest) {
        return sites.shops.get(chest);
    }

    synchronized boolean unbind(String chest) {
        boolean removed = sites.shops.remove(chest) != null;
        if (removed) sitesChanged.run();
        return removed;
    }

    synchronized Map<String, Shop> all() {
        return new LinkedHashMap<>(sites.shops);
    }

    synchronized String json() {
        return JsonStateFile.toJson(sites);
    }

    /**
     * Binds a chest and the sign on it to an item, from either block's position, and writes the sign. Null when
     * bound, else why not.
     */
    String bind(ServerLevel level, BlockPos pos, String itemKey) {
        Optional<SpawnBuyer.Item> item = item(itemKey);
        if (item.isEmpty()) return "No item '" + itemKey + "' in buyer.json.";
        BlockPos chest;
        BlockPos sign;
        if (isSign(level.getBlockState(pos))) {
            sign = pos;
            chest = attachedTo(level.getBlockState(pos), pos);
        } else {
            chest = pos;
            sign = signOn(level, pos);
        }
        if (chest == null || level.getBlockState(chest).isAir()) return "No chest under that sign.";
        if (sign == null) return "Put a sign on the chest first (on its side or on top).";
        Shop shop = new Shop(MintSites.blockId(level.getBlockState(chest)), item.get().key(),
                sign.getX() + " " + sign.getY() + " " + sign.getZ());
        synchronized (this) {
            sites.shops.put(MintSites.key(level, chest), shop);
        }
        sitesChanged.run();
        writeSign(level, sign, shop.item);
        synchronized (sent) {
            sent.clear();
        }
        return null;
    }

    private static boolean isSign(BlockState state) {
        return state.getBlock() instanceof WallSignBlock || state.getBlock() instanceof StandingSignBlock;
    }

    /** The block a wall sign hangs on, or the block a standing sign stands on. */
    private static BlockPos attachedTo(BlockState sign, BlockPos pos) {
        if (sign.getBlock() instanceof WallSignBlock) return pos.relative(sign.getValue(WallSignBlock.FACING).getOpposite());
        if (sign.getBlock() instanceof StandingSignBlock) return pos.below();
        return null;
    }

    /** A sign hung on this block's side, or standing on top of it. */
    private static BlockPos signOn(Level level, BlockPos chest) {
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos at = chest.relative(d);
            BlockState st = level.getBlockState(at);
            if (st.getBlock() instanceof WallSignBlock && st.getValue(WallSignBlock.FACING) == d) return at;
        }
        BlockState above = level.getBlockState(chest.above());
        return above.getBlock() instanceof StandingSignBlock ? chest.above() : null;
    }

    static BlockPos signPos(Shop shop) {
        if (shop.sign == null) return null;
        String[] p = shop.sign.split(" ");
        try {
            return new BlockPos(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]));
        } catch (RuntimeException bad) {
            return null;
        }
    }

    private static ServerLevel levelOf(MinecraftServer server, String chestKey) {
        String dim = chestKey.substring(0, chestKey.indexOf(' '));
        for (ServerLevel level : server.getAllLevels()) {
            if (level.dimension().identifier().toString().equals(dim)) return level;
        }
        return null;
    }

    // ---- the sign ---------------------------------------------------------------------------

    /** The sign's four lines; the last is {@code sold/limit} for this viewer, or {@code 0/limit} for the world copy. */
    List<String> lines(SpawnBuyer.Item item, ServerPlayer viewer) {
        int sold = viewer == null ? 0 : buyer.sold(viewer.getUUID().toString(), item.key(), s.settings.today());
        return List.of("[ SELL ]", SpawnBuyer.STACK + " " + item.label(), item.sovereigns() + " Sovereigns",
                sold + "/" + buyer.limit(item.key()));
    }

    private static SignText text(List<String> lines) {
        List<Component> msgs = new ArrayList<>();
        for (int i = 0; i < 4; i++) msgs.add(Component.literal(lines.get(i)));
        return new SignText(msgs, msgs, net.minecraft.world.item.DyeColor.BLACK, false);
    }

    /** Writes the world copy of the sign (what anyone sees before their own copy arrives), waxed so no one edits it. */
    void writeSign(ServerLevel level, BlockPos pos, String itemKey) {
        Optional<SpawnBuyer.Item> item = item(itemKey);
        if (item.isEmpty() || !(level.getBlockEntity(pos) instanceof SignBlockEntity sign)) return;
        sign.setText(text(lines(item.get(), null)), SignTextSlot.FRONT);
        sign.setWaxed(true);
        sign.setChanged();
        level.sendBlockUpdated(pos, level.getBlockState(pos), level.getBlockState(pos), Block.UPDATE_ALL);
    }

    /** Sends one player their own copy of a shop's sign: the same sign, with their sold count on line four. */
    void sendSign(ServerPlayer player, ServerLevel level, String chest, Shop shop) {
        BlockPos pos = signPos(shop);
        Optional<SpawnBuyer.Item> item = item(shop.item);
        if (pos == null || item.isEmpty() || !(level.getBlockEntity(pos) instanceof SignBlockEntity real)) return;
        List<String> lines = lines(item.get(), player);
        @SuppressWarnings("unchecked")
        BlockEntityType<SignBlockEntity> type = (BlockEntityType<SignBlockEntity>) real.getType();
        SignBlockEntity copy = new SignBlockEntity(type, pos, level.getBlockState(pos));
        copy.setLevel(level);
        copy.setText(text(lines), SignTextSlot.FRONT);
        copy.setWaxed(true);
        player.connection.send(ClientboundBlockEntityDataPacket.create(copy));
        synchronized (sent) {
            sent.put(player.getUUID() + "|" + chest, lines.get(3));
        }
    }

    /** What line four a player was last sent for a shop, for tests. */
    String sentLine(ServerPlayer player, String chest) {
        synchronized (sent) {
            return sent.get(player.getUUID() + "|" + chest);
        }
    }

    /**
     * Keeps each nearby player's copy of every shop sign true: sent when they come near, when their count changes
     * (a sale, the day's reset) and again every 10 seconds, since a chunk reload shows them the world copy.
     */
    void tick(MinecraftServer server) {
        int t = server.getTickCount();
        if (t % SIGN_TICKS != 0) return;
        boolean resend = t % RESEND_TICKS == 0;
        for (Map.Entry<String, Shop> e : all().entrySet()) {
            ServerLevel level = levelOf(server, e.getKey());
            BlockPos pos = signPos(e.getValue());
            Optional<SpawnBuyer.Item> item = item(e.getValue().item);
            if (level == null || pos == null || item.isEmpty() || !level.hasChunkAt(pos)) continue;
            for (ServerPlayer p : level.players()) {
                String key = p.getUUID() + "|" + e.getKey();
                boolean near = p.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5)
                        <= SIGN_RANGE * SIGN_RANGE;
                String was;
                synchronized (sent) {
                    was = sent.get(key);
                    if (!near) {
                        sent.remove(key);
                        continue;
                    }
                }
                String now = lines(item.get(), p).get(3);
                if (resend || was == null || !was.equals(now)) sendSign(p, level, e.getKey(), e.getValue());
            }
        }
    }

    /** Rough Java font width of a line, in pixels. */
    static int width(String line) {
        int w = 0;
        for (char c : line.toCharArray()) {
            w += switch (c) {
                case 'i', '.', ',', ':', ';', '!', '|', '\'' -> 2;
                case 'l' -> 3;
                case 't', 'I', ' ', '[', ']' -> 4;
                case 'f', 'k', '(', ')', '<', '>' -> 5;
                default -> 6;
            };
        }
        return w;
    }

    // ---- selling ----------------------------------------------------------------------------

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
                                .then(Commands.argument("item", StringArgumentType.word())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                                buyer.settings().items().stream().map(SpawnBuyer.Item::key).toList(), b))
                                        .executes(this::addCommand))))
                        .then(Commands.literal("remove").then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .executes(this::removeCommand)))
                        .then(Commands.literal("list").executes(this::listCommand))
                        .then(Commands.literal("reload").executes(this::reloadCommand))));
    }

    private int addCommand(CommandContext<CommandSourceStack> ctx) {
        ServerLevel level = ctx.getSource().getLevel();
        BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
        String itemKey = StringArgumentType.getString(ctx, "item");
        String why = bind(level, pos, itemKey);
        if (why != null) {
            ctx.getSource().sendFailure(Messages.bad(why));
            return 0;
        }
        String at = pos.getX() + " " + pos.getY() + " " + pos.getZ();
        ctx.getSource().sendSuccess(() -> Messages.good("Sell shop for " + itemKey + " at " + at + "."), true);
        s.log.admin(ctx.getSource().getTextName() + " added a spawn sell shop for " + itemKey + " at "
                + MintSites.key(level, pos));
        return 1;
    }

    private int removeCommand(CommandContext<CommandSourceStack> ctx) {
        ServerLevel level = ctx.getSource().getLevel();
        BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
        String at = pos.getX() + " " + pos.getY() + " " + pos.getZ();
        String chest = shopAt(level, pos);
        if (chest == null) chest = MintSites.key(level, pos);
        if (!unbind(chest)) {
            ctx.getSource().sendFailure(Messages.bad("There is no sell shop at " + at + "."));
            return 0;
        }
        String gone = chest;
        ctx.getSource().sendSuccess(() -> Messages.good("Removed the sell shop at " + at + "."), true);
        s.log.admin(ctx.getSource().getTextName() + " removed a spawn sell shop at " + gone);
        return 1;
    }

    private int listCommand(CommandContext<CommandSourceStack> ctx) {
        SpawnBuyer.Settings cfg = buyer.settings();
        Map<String, Shop> where = all();
        ctx.getSource().sendSuccess(() -> Messages.title("Spawn sell shops: " + where.size()), false);
        for (Map.Entry<String, Shop> e : where.entrySet()) {
            ctx.getSource().sendSuccess(() -> Messages.body("  " + e.getKey() + "  " + e.getValue().item
                    + " (sign " + e.getValue().sign + ")"), false);
        }
        ctx.getSource().sendSuccess(() -> Messages.body(cfg.perDay() + " turn-ins a day "
                + (cfg.perItem() ? "for each item" : "in all") + ". Buys:"), false);
        for (SpawnBuyer.Item i : cfg.items()) {
            String why = resold(i);
            ctx.getSource().sendSuccess(() -> Messages.body("  " + i.key() + ": " + SpawnBuyer.STACK + " " + i.label()
                    + " for " + i.sovereigns() + " Sovereigns, " + buyer.limit(i.key()) + " a day"
                    + (why == null ? "" : "  OFF, " + why)), false);
        }
        return 1;
    }

    private int reloadCommand(CommandContext<CommandSourceStack> ctx) {
        reload(ctx.getSource().getServer());
        int n = 0;
        for (SpawnBuyer.Item i : buyer.settings().items()) if (resold(i) == null) n++;
        int bought = n;
        ctx.getSource().sendSuccess(() -> Messages.good("Reloaded buyer.json: " + bought + " items bought, "
                + buyer.settings().perDay() + " turn-ins a day. Signs rewritten."), true);
        s.log.admin(ctx.getSource().getTextName() + " reloaded buyer.json");
        return 1;
    }
}
