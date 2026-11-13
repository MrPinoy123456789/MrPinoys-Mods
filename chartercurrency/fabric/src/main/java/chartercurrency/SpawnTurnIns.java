package chartercurrency;

import chartercurrency.core.Analytics;
import chartercurrency.core.Currency;
import chartercurrency.core.ShopCatalog;
import chartercurrency.core.ShopEntry;
import chartercurrency.core.SpawnBuyer;
import chartercurrency.mixin.TextDisplayAccessor;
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
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;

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
 * Spawn turn-ins in the game, as chest shops (owner, 2026-11-13). Staff run {@code chartercurrency buyer kit} and get
 * a chest per item ("Wheat Buyer"); placing one makes it a working buyer at once. Right-clicking it with a full stack
 * of plain items in the inventory sells: 64 leave, whole Sovereigns go to the bank. The chest never opens. Text on its
 * front face, like the Order Board's, reads {@code [ SELL ] / 64 Wheat / 20 Sovereigns}, and each player near it also
 * sees their own count today on a fourth line ({@code 0/32}), sent to them alone. {@link SpawnBuyer} keeps the counts.
 */
final class SpawnTurnIns {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    /** The custom data key a kit chest carries: the buyer.json item it buys. */
    static final String KIT_KEY = "chartercurrency_buyer";
    /** How far from a buyer a player gets their own fourth line, in blocks. */
    private static final double TEXT_RANGE = 32;
    /** How often buyers near players are looked at, and how often every player's line is sent again. */
    private static final int TEXT_TICKS = 20;
    private static final int RESEND_TICKS = 200;
    /** The text sits just off the chest's front, low, small enough to fit the chest (Java; Bedrock draws a name tag). */
    private static final OrdersConfigFile.Sign SPOT = new OrdersConfigFile.Sign(0.02, 0.1, 0.4);

    /** One buyer: the chest's block and the item it buys. */
    public static final class Shop {
        public String block;
        public String item;

        public Shop() {}

        Shop(String block, String item) {
            this.block = block;
            this.item = item;
        }
    }

    /** {@code buyer_sites.json}: chest site key to its buyer. */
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
    /** Writes the day's counts at once: a sale's count must not be lost to a crash (review A4). */
    private final Runnable flushCounts;
    private final OrderBoardDisplays displays = new OrderBoardDisplays("chartercurrency_buyer");
    /** Per display entity and player: the last fourth line sent while they were near (review B12). */
    private final Map<String, String> sent = new HashMap<>();

    SpawnTurnIns(Services services, Path configDir, ShopCatalog shop, SpawnBuyer buyer, Sites sites,
                 Runnable sitesChanged, Runnable flushCounts) {
        this.s = services;
        this.configDir = configDir;
        this.shop = shop;
        this.buyer = buyer;
        this.sites = sites == null ? new Sites() : sites;
        if (this.sites.shops == null) this.sites.shops = new LinkedHashMap<>();
        // A hand-edited entry with no item, a block that is not a plain chest, or a key that is not "dimension x y z"
        // is dropped, never ticked (B11, review 2 item 3).
        this.sites.shops.entrySet().removeIf(e -> e.getKey() == null || e.getValue() == null
                || e.getValue().item == null || !"minecraft:chest".equals(e.getValue().block)
                || e.getKey().indexOf(' ') < 1 || posOf(e.getKey()) == null);
        this.sitesChanged = sitesChanged;
        this.flushCounts = flushCounts == null ? () -> { } : flushCounts;
    }

    // ---- buyer.json ------------------------------------------------------------------------

    /** What reading buyer.json gave: settings, or why the file could not be used. */
    record Read(SpawnBuyer.Settings settings, String error) {}

    /** Buys nothing: what a broken buyer.json gives at boot, so nothing is bought at the wrong price. */
    static final SpawnBuyer.Settings CLOSED = new SpawnBuyer.Settings(0, false, List.of());

    /**
     * buyer.json at boot. A broken file fails closed: the buyers buy nothing and the log says why loudly (review
     * A3); fix the file and run {@code buyer reload}.
     */
    static SpawnBuyer.Settings load(Path dir) {
        Read r = read(dir);
        if (r.error() == null) return r.settings();
        CharterCurrencyMod.LOG.error("buyer.json is broken, so the spawn buyers buy NOTHING until it is fixed and "
                + "reloaded: {}", r.error());
        return CLOSED;
    }

    /**
     * Reads {@code buyer.json}, writing the defaults when it is missing. A file that cannot be read gives an error and
     * no settings; one item that is not understood (or repeats a key) is left out with a warning.
     */
    static Read read(Path dir) {
        Path file = dir.resolve("buyer.json");
        SpawnBuyer.Settings d = SpawnBuyer.Settings.defaults();
        if (!Files.exists(file)) {
            write(file, d);
            return new Read(d, null);
        }
        try {
            JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            int perDay = root.has("perDay") ? root.get("perDay").getAsInt() : d.perDay();
            boolean perItem = root.has("perItem") && root.get("perItem").getAsBoolean();
            List<SpawnBuyer.Item> items = new ArrayList<>();
            if (root.has("items")) {
                int n = 0;
                for (JsonElement el : root.getAsJsonArray("items")) {
                    n++;
                    if (!el.isJsonObject()) return new Read(null, "item " + n + " is not an object");
                    JsonObject o = el.getAsJsonObject();
                    SpawnBuyer.Item item;
                    String field = "key";
                    try {
                        String key = str(o, "key");
                        field = "item";
                        String id = str(o, "item");
                        field = "label";
                        String label = str(o, "label");
                        field = "sovereigns";
                        long sovereigns = o.has("sovereigns") ? o.get("sovereigns").getAsLong() : 0;
                        field = "stacksPerTurnIn";
                        int per = o.has("stacksPerTurnIn") ? o.get("stacksPerTurnIn").getAsInt() : 1;
                        item = new SpawnBuyer.Item(key, id, label, sovereigns, per);
                    } catch (RuntimeException bad) {
                        // A wrong type fails the file closed, naming where (review 2, item 9).
                        return new Read(null, "item " + n + " (" + str(o, "key") + "): \"" + field
                                + "\" is not understood");
                    }
                    boolean repeat = false;
                    for (SpawnBuyer.Item seen : items) repeat |= seen.key().equals(item.key());
                    if (item.key().isEmpty() || item.item() == null || ItemBank.resolve(item.item()).isEmpty()
                            || item.sovereigns() <= 0 || repeat) {
                        CharterCurrencyMod.LOG.warn("buyer.json: item '{}' ({}) is not understood; left out",
                                item.key(), item.item());
                        continue;
                    }
                    items.add(item);
                }
            } else {
                return new Read(null, "it has no \"items\" list");
            }
            if (perDay < 0) return new Read(null, "perDay is below 0");
            return new Read(new SpawnBuyer.Settings(perDay, perItem, items), null);
        } catch (IOException | RuntimeException e) {
            return new Read(null, e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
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

    /**
     * Reads buyer.json again and redraws every loaded buyer's text (a price or label may have changed). A buyer whose
     * item was removed loses its text and says "This shop is closed." until the item comes back.
     */
    String reload(MinecraftServer server) {
        Read r = read(configDir);
        if (r.error() != null) {
            // A bad reload keeps what was working (review A3).
            CharterCurrencyMod.LOG.error("buyer.json not reloaded, the old settings stay: {}", r.error());
            return r.error();
        }
        buyer.configure(r.settings());
        for (SpawnBuyer.Item i : buyer.settings().items()) {
            String why = resold(i);
            if (why != null) CharterCurrencyMod.LOG.warn("buyer.json: {} is not bought: {}", i.key(), why);
        }
        if (server != null) {
            for (Map.Entry<String, Shop> e : all().entrySet()) {
                ServerLevel level = levelOf(server, e.getKey());
                BlockPos pos = posOf(e.getKey());
                if (level != null && pos != null && loaded(level, pos)) draw(level, e.getKey(), pos, e.getValue());
            }
        }
        synchronized (sent) {
            sent.clear();
        }
        return null;
    }

    /** The chunk's blocks AND entities are loaded: drawing before the entities arrive would make a second text (A8b). */
    private static boolean loaded(Level level, BlockPos pos) {
        return level.hasChunkAt(pos) && level instanceof ServerLevel server
                && server.areEntitiesLoaded(net.minecraft.world.level.ChunkPos.pack(pos));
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
        if (key == null) return Optional.empty();
        for (SpawnBuyer.Item i : buyer.settings().items()) if (i.key().equalsIgnoreCase(key)) return Optional.of(i);
        return Optional.empty();
    }

    // ---- the kit ------------------------------------------------------------------------------

    /** A chest that becomes the buyer of {@code item} when staff place it. */
    static ItemStack kitChest(SpawnBuyer.Item item) {
        ItemStack chest = new ItemStack(Items.CHEST);
        chest.set(DataComponents.CUSTOM_NAME, Component.literal(item.label() + " Buyer")
                .withStyle(style -> style.withItalic(false).withColor(ChatFormatting.GOLD)));
        CompoundTag tag = new CompoundTag();
        tag.putString(KIT_KEY, item.key());
        chest.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return chest;
    }

    /** The buyer key a kit chest carries, or null for any other stack. */
    static String kitKey(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.is(Items.CHEST)) return null;
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return null;
        String key = data.copyTag().getStringOr(KIT_KEY, "");
        return key.isEmpty() ? null : key;
    }

    static boolean staff(ServerPlayer player) {
        return Commands.hasPermission(Commands.LEVEL_GAMEMASTERS).test(player.createCommandSourceStack());
    }

    /** A kit chest has been placed. Staff get a working buyer; anyone else keeps an ordinary chest. */
    void placed(ServerPlayer player, Level level, BlockPos pos, String key) {
        if (!(level instanceof ServerLevel server) || !level.getBlockState(pos).is(Blocks.CHEST)) return;
        if (!staff(player)) {
            say(player, "Only staff can set up a buyer.", ChatFormatting.RED);
            return;
        }
        String why = bind(server, pos, key);
        if (why != null) {
            say(player, why, ChatFormatting.RED);
            return;
        }
        Optional<SpawnBuyer.Item> item = item(key);
        say(player, item.map(i -> i.label() + " Buyer is open.").orElse("Buyer placed."), ChatFormatting.GREEN);
    }

    // ---- buyers in the world ---------------------------------------------------------------

    void register() {
        // Answers before every default listener, Charter's spawn guard among them, so a non-op's click on a buyer
        // at spawn is a sale and not a refusal (review A1).
        net.minecraft.resources.Identifier phase =
                net.minecraft.resources.Identifier.fromNamespaceAndPath("chartercurrency", "spawn_buyers");
        UseBlockCallback.EVENT.addPhaseOrdering(phase, net.fabricmc.fabric.api.event.Event.DEFAULT_PHASE);
        UseBlockCallback.EVENT.register(phase, (player, level, hand, hit) -> {
            if (level.isClientSide() || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
            BlockPos pos = hit.getBlockPos();
            String chest = shopAt(level, pos);
            if (chest == null) {
                // The other half of a chest joined to a buyer would open both: kept shut and split (review A9).
                String partner = partnerBuyer(level, pos);
                if (partner == null) return InteractionResult.PASS;
                if (level instanceof ServerLevel server) single(server, pos);
                return InteractionResult.CONSUME;
            }
            // The chest never opens: every click on it is a sale attempt.
            if (hand == InteractionHand.MAIN_HAND) {
                Shop at = shopOf(chest);
                Optional<SpawnBuyer.Item> item = at == null ? Optional.empty() : item(at.item);
                if (item.isEmpty()) {
                    say(sp, "This shop is closed.", ChatFormatting.RED);
                } else if (sp.isCreative() || sp.isSpectator()) {
                    say(sp, "Switch to survival to sell.", ChatFormatting.RED);
                } else {
                    sell(sp, item.get());
                    sendLine(sp, chest, item.get());
                }
            }
            return InteractionResult.CONSUME;
        });
        // A player's own line is sent again after they rejoin, respawn or change world (review B12).
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                forget(handler.getPlayer().getUUID().toString()));
        net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) ->
                forget(newPlayer.getUUID().toString()));
        net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register(
                (player, origin, destination) -> forget(player.getUUID().toString()));
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, blockEntity) -> {
            if (level.isClientSide()) return;
            String chest = MintSites.key(level, pos);
            if (shopOf(chest) != null) {
                unbind(level, chest, pos);
            }
        });
    }

    /** Drops what was sent to a player, so their line is sent again. */
    private void forget(String player) {
        synchronized (sent) {
            sent.keySet().removeIf(k -> k.endsWith("|" + player));
        }
    }

    /** The buyer a chest at this position is joined to as a double chest, or null. */
    private String partnerBuyer(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof ChestBlock) || state.getValue(ChestBlock.TYPE) == ChestType.SINGLE) return null;
        return shopAt(level, pos.relative(ChestBlock.getConnectedDirection(state)));
    }

    /** The site key of a buyer whose chest stands at this position, or null. */
    synchronized String shopAt(Level level, BlockPos pos) {
        String key = MintSites.key(level, pos);
        Shop direct = sites.shops.get(key);
        return direct != null && direct.block != null && direct.block.equals(MintSites.blockId(level.getBlockState(pos)))
                ? key : null;
    }

    synchronized Shop shopOf(String chest) {
        return sites.shops.get(chest);
    }

    /** Removes a buyer and its text. */
    boolean unbind(Level level, String chest, BlockPos pos) {
        boolean removed;
        synchronized (this) {
            removed = sites.shops.remove(chest) != null;
        }
        if (removed) sitesChanged.run();
        displays.clear(level, chest, pos);
        return removed;
    }

    synchronized Map<String, Shop> all() {
        return new LinkedHashMap<>(sites.shops);
    }

    synchronized String json() {
        return JsonStateFile.toJson(sites);
    }

    /** Makes the chest at this position the buyer of an item and draws its text. Null when done, else why not. */
    String bind(ServerLevel level, BlockPos pos, String itemKey) {
        Optional<SpawnBuyer.Item> item = item(itemKey);
        if (item.isEmpty()) return "No item '" + itemKey + "' in buyer.json.";
        BlockState state = level.getBlockState(pos);
        // A plain chest only: a copper chest weathers into another block and would silently stop (review B13).
        if (!state.is(Blocks.CHEST)) return "Only a plain chest can be a buyer.";
        if (level.getBlockEntity(pos) instanceof net.minecraft.world.Container box && !box.isEmpty()) {
            return "Empty the chest first.";
        }
        single(level, pos);
        String key = MintSites.key(level, pos);
        Shop shop = new Shop(MintSites.blockId(level.getBlockState(pos)), item.get().key());
        synchronized (this) {
            sites.shops.put(key, shop);
        }
        sitesChanged.run();
        draw(level, key, pos, shop);
        synchronized (sent) {
            sent.clear();
        }
        return null;
    }

    /** A buyer stays a single chest: one placed beside another would join it into a double chest. */
    private static void single(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!state.hasProperty(ChestBlock.TYPE) || state.getValue(ChestBlock.TYPE) == ChestType.SINGLE) return;
        Direction toOther = ChestBlock.getConnectedDirection(state);
        BlockPos other = pos.relative(toOther);
        level.setBlock(pos, state.setValue(ChestBlock.TYPE, ChestType.SINGLE), Block.UPDATE_CLIENTS);
        BlockState otherState = level.getBlockState(other);
        if (otherState.getBlock() instanceof ChestBlock && otherState.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            level.setBlock(other, otherState.setValue(ChestBlock.TYPE, ChestType.SINGLE), Block.UPDATE_CLIENTS);
        }
    }

    static BlockPos posOf(String chestKey) {
        String[] p = chestKey.split(" ");
        if (p.length != 4) return null;
        try {
            return new BlockPos(Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]));
        } catch (NumberFormatException bad) {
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

    // ---- the text ---------------------------------------------------------------------------

    /** The text everyone sees: three lines. */
    static Component worldText(SpawnBuyer.Item item) {
        MutableComponent out = Component.empty();
        out.append(Component.literal("[ SELL ]").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        out.append(Component.literal("\n" + SpawnBuyer.STACK + " " + item.label()).withStyle(ChatFormatting.WHITE));
        out.append(Component.literal("\n" + item.sovereigns() + " Sovereigns").withStyle(ChatFormatting.YELLOW));
        return out;
    }

    /**
     * The fourth line, a player's own count today: {@code sold/limit}, the limit being what this player can really
     * reach today (sold plus what is left), so a day spent on other items reads true (review A7).
     */
    String countLine(SpawnBuyer.Item item, ServerPlayer viewer) {
        String who = viewer.getUUID().toString();
        long day = s.settings.today();
        int sold = buyer.sold(who, item.key(), day);
        return sold + "/" + (sold + buyer.left(who, item.key(), day));
    }

    /** What one player sees: the three lines and their own count. */
    Component viewerText(SpawnBuyer.Item item, ServerPlayer viewer) {
        return worldText(item).copy().append(Component.literal("\n" + countLine(item, viewer)).withStyle(ChatFormatting.AQUA));
    }

    /** Draws (or redraws) a buyer's text for everyone; a buyer whose item is gone has none. */
    private void draw(ServerLevel level, String key, BlockPos pos, Shop shop) {
        Optional<SpawnBuyer.Item> item = item(shop.item);
        if (item.isEmpty()) {
            displays.clear(level, key, pos);
            return;
        }
        displays.show(level, key, pos, worldText(item.get()), false,
                OrderBoardDisplays.spot(pos, level.getBlockState(pos), SPOT));
    }

    /** Sends one player the buyer's text with their own count, on the same display entity. */
    void sendLine(ServerPlayer player, String chest, SpawnBuyer.Item item) {
        Display.TextDisplay display = displays.entity(chest);
        if (display == null || display.isRemoved()) return;
        Component text = viewerText(item, player);
        player.connection.send(new ClientboundSetEntityDataPacket(display.getId(),
                List.of(SynchedEntityData.DataValue.create(TextDisplayAccessor.chartercurrency$textId(), text))));
        synchronized (sent) {
            sent.put(display.getId() + "|" + player.getUUID(), countLine(item, player));
        }
    }

    /** The last count sent to a player for a buyer, for tests. */
    String sentLine(ServerPlayer player, String chest) {
        Display.TextDisplay display = displays.entity(chest);
        if (display == null) return null;
        synchronized (sent) {
            return sent.get(display.getId() + "|" + player.getUUID());
        }
    }

    /** The display entity drawn for a buyer, for tests. */
    Display.TextDisplay displayOf(String chest) {
        return displays.entity(chest);
    }

    /**
     * Keeps each buyer's text drawn while its chunk is loaded, and each nearby player's own count true: sent when
     * they come near, when it changes (a sale, the day's reset) and again every 10 seconds, since the game sends the
     * everyone copy again when a player starts seeing the display.
     */
    void tick(MinecraftServer server) {
        int t = server.getTickCount();
        if (t % TEXT_TICKS != 0) return;
        boolean resend = t % RESEND_TICKS == 0;
        java.util.Set<String> live = new java.util.HashSet<>();
        for (Map.Entry<String, Shop> e : all().entrySet()) {
            ServerLevel level = levelOf(server, e.getKey());
            BlockPos pos = posOf(e.getKey());
            if (level == null || pos == null || !loaded(level, pos)) continue;
            if (shopAt(level, pos) == null) {
                // The chest went without a break event (an explosion, a command): drop the buyer and its text.
                unbind(level, e.getKey(), pos);
                continue;
            }
            // A chest placed beside a buyer joins it into a double chest: split it again (review A9).
            BlockState now = level.getBlockState(pos);
            if (now.hasProperty(ChestBlock.TYPE) && now.getValue(ChestBlock.TYPE) != ChestType.SINGLE) single(level, pos);
            draw(level, e.getKey(), pos, e.getValue());
            Optional<SpawnBuyer.Item> item = item(e.getValue().item);
            Display.TextDisplay display = displays.entity(e.getKey());
            if (item.isEmpty() || display == null) continue;
            live.add(display.getId() + "|");
            for (ServerPlayer p : level.players()) {
                String key = display.getId() + "|" + p.getUUID();
                boolean near = p.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5)
                        <= TEXT_RANGE * TEXT_RANGE;
                String was;
                synchronized (sent) {
                    was = sent.get(key);
                    if (!near) {
                        sent.remove(key);
                        continue;
                    }
                }
                if (resend || was == null || !was.equals(countLine(item.get(), p))) sendLine(p, e.getKey(), item.get());
            }
        }
        if (resend) {
            // A chunk reload gives a display a new id: lines sent for the old one are dropped (review 2, item 10).
            synchronized (sent) {
                sent.keySet().removeIf(k -> !live.contains(k.substring(0, k.indexOf('|') + 1)));
            }
        }
    }

    void forgetDisplays() {
        displays.forgetAll();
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
            // Holding enough but renamed or enchanted: say why it does not count (review B14).
            say(player, anyCount(inv, want.get()) >= SpawnBuyer.STACK
                    ? "Only plain " + item.label() + " count, not renamed or enchanted."
                    : "You need " + SpawnBuyer.STACK + " " + item.label() + ".", ChatFormatting.RED);
            return Sale.NO_STACK;
        }
        String who = player.getUUID().toString();
        long day = s.settings.today();
        if (!buyer.take(who, item.key(), day)) {
            say(player, "No turn-ins left today.", ChatFormatting.RED);
            return Sale.NO_TURN_INS;
        }
        // The count is written first: a crash after this keeps the turn-in used, never hands it back (review 2, 8a).
        flushCounts.run();
        removePlain(inv, want.get(), SpawnBuyer.STACK);
        // The goods leave the inventory and the player is saved before the money moves (as deposits do).
        s.saveInventory(player);
        long marks = item.sovereigns() * Analytics.MARKS_PER_SOVEREIGN;
        var paid = s.economy.deposit(player.getUUID(), s.coin(), marks);
        if (!paid.ok()) {
            player.getInventory().add(new ItemStack(want.get(), SpawnBuyer.STACK));
            s.saveInventory(player);
            buyer.undo(who, item.key(), day);
            flushCounts.run();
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

    static int anyCount(Inventory inv, Item item) {
        int n = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (inv.getItem(i).is(item)) n += inv.getItem(i).getCount();
        }
        return n;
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
                        .then(Commands.literal("kit").executes(this::kitCommand))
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

    private int kitCommand(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) {
            ctx.getSource().sendFailure(Messages.bad("Only a player can take the kit."));
            return 0;
        }
        List<SpawnBuyer.Item> items = buyer.settings().items();
        for (SpawnBuyer.Item i : items) {
            ItemStack chest = kitChest(i);
            if (!player.getInventory().add(chest)) player.drop(chest, false, net.minecraft.util.Prediction.SERVER_ONLY);
        }
        ctx.getSource().sendSuccess(() -> Messages.good(items.size() + " buyer chests. Place them where they go."), false);
        s.log.admin(ctx.getSource().getTextName() + " took the spawn buyer kit (" + items.size() + " chests)");
        return items.size();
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
        ctx.getSource().sendSuccess(() -> Messages.good("Buyer for " + itemKey + " at " + at + "."), true);
        s.log.admin(ctx.getSource().getTextName() + " added a spawn buyer for " + itemKey + " at "
                + MintSites.key(level, pos));
        return 1;
    }

    private int removeCommand(CommandContext<CommandSourceStack> ctx) {
        ServerLevel level = ctx.getSource().getLevel();
        BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
        String at = pos.getX() + " " + pos.getY() + " " + pos.getZ();
        String chest = MintSites.key(level, pos);
        if (!unbind(level, chest, pos)) {
            ctx.getSource().sendFailure(Messages.bad("There is no buyer at " + at + "."));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Messages.good("Removed the buyer at " + at + "."), true);
        s.log.admin(ctx.getSource().getTextName() + " removed a spawn buyer at " + chest);
        return 1;
    }

    private int listCommand(CommandContext<CommandSourceStack> ctx) {
        SpawnBuyer.Settings cfg = buyer.settings();
        Map<String, Shop> where = all();
        ctx.getSource().sendSuccess(() -> Messages.title("Spawn buyers: " + where.size()), false);
        for (Map.Entry<String, Shop> e : where.entrySet()) {
            boolean open = item(e.getValue().item).isPresent();
            ctx.getSource().sendSuccess(() -> Messages.body("  " + e.getKey() + "  " + e.getValue().item
                    + (open ? "" : "  CLOSED, not in buyer.json")), false);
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
        String error = reload(ctx.getSource().getServer());
        if (error != null) {
            ctx.getSource().sendFailure(Messages.bad("buyer.json not reloaded, the old settings stay: " + error));
            return 0;
        }
        int n = 0;
        for (SpawnBuyer.Item i : buyer.settings().items()) if (resold(i) == null) n++;
        int bought = n;
        ctx.getSource().sendSuccess(() -> Messages.good("Reloaded buyer.json: " + bought + " items bought, "
                + buyer.settings().perDay() + " turn-ins a day. Buyers redrawn."), true);
        s.log.admin(ctx.getSource().getTextName() + " reloaded buyer.json");
        return 1;
    }
}
