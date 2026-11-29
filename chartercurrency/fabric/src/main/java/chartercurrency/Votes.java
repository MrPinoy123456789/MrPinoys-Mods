package chartercurrency;

import chartercurrency.core.Analytics;
import chartercurrency.core.VoteBook;
import chartercurrency.core.VoteProtocol;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Voting (owner, 2026-11-29: our vote flow with rewards, one vote pays one Vote Key). A Votifier listener (version 1
 * RSA and version 2 token, so any list works) on its own port, off until {@code vote.json} says {@code "enabled": true}.
 * A counted vote gives an online player a Vote Key at once and an offline one at their next login. One vote a site a
 * player in 24 hours counts. A Vote Key opens the Vote Crate staff place at spawn; its prizes are
 * {@code vote_crate.json}. {@code /vote} lists every site with its link, and a reminder every
 * {@code remindMinutes} reaches only players who have not voted on every site today.
 */
final class Votes {

    static final String KEY_TAG = "chartercurrency_vote_key";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final SecureRandom RANDOM = new SecureRandom();

    /** {@code vote.json}. */
    static final class Config {
        boolean enabled = false;
        String host = "0.0.0.0";
        int port = 25590;
        /** Version 2 tokens by list service name; "default" for any list without its own. */
        Map<String, String> tokens = new LinkedHashMap<>();
        int remindMinutes = 30;
        List<Site> sites = new ArrayList<>();
    }

    /**
     * One list: what players see, the Votifier service name the list sends (matched exactly, any case), and its vote
     * page. A blank url hides the site from /vote, the reminder and the all sites count until the listing exists.
     */
    static final class Site {
        String name;
        String service;
        String url;

        Site() {
        }

        Site(String name, String url, String service) {
            this.name = name;
            this.url = url;
            this.service = service;
        }

        boolean shown() {
            return name != null && !name.isBlank() && url != null && !url.isBlank();
        }
    }

    /** {@code vote_crate.json}. */
    static final class CrateFile {
        List<PrizeLine> prizes = new ArrayList<>();
    }

    static final class PrizeLine {
        int weight;
        long sovereigns;
        long valor;
        String item;
        int count;
        String name;

        PrizeLine() {
        }

        PrizeLine(int weight, long sovereigns, long valor, String item, int count, String name) {
            this.weight = weight;
            this.sovereigns = sovereigns;
            this.valor = valor;
            this.item = item;
            this.count = count;
            this.name = name;
        }
    }

    private final Services s;
    private final Path dir;
    private final JsonStateFile<VoteBook.State> stateFile;
    final VoteBook book;
    private final OrderBoardDisplays labels = new OrderBoardDisplays("chartercurrency_vote_crate");
    private final Random dice;
    volatile Config config = new Config();
    volatile List<VoteBook.Prize> prizes = List.of();
    private volatile MinecraftServer server;
    private volatile Listener listener;
    private long ticks;

    Votes(Services services, Path configDir, Random dice) {
        this.s = services;
        this.dir = configDir;
        this.dice = dice;
        this.stateFile = new JsonStateFile<>(configDir, "vote_state.json", VoteBook.State.class);
        this.book = new VoteBook(stateFile.load(), stateFile::markDirty);
        stateFile.bind(() -> JsonStateFile.toJson(book.locked()));
        reload();
    }

    // ---- config ----

    /** Reads vote.json and vote_crate.json, writing either with its defaults when missing. */
    final synchronized String reload() {
        Config c = read(dir.resolve("vote.json"), Config.class, Votes::defaultConfig);
        if (c.tokens == null) c.tokens = new LinkedHashMap<>();
        if (c.sites == null) c.sites = new ArrayList<>();
        c.remindMinutes = Math.max(0, c.remindMinutes);
        config = c;
        CrateFile crate = read(dir.resolve("vote_crate.json"), CrateFile.class, Votes::defaultCrate);
        List<VoteBook.Prize> table = new ArrayList<>();
        if (crate.prizes != null) for (PrizeLine p : crate.prizes) {
            if (p == null || p.weight <= 0) continue;
            if (p.item != null && !p.item.isBlank() && item(p.item) == null) {
                CharterCurrencyMod.LOG.warn("vote_crate.json: {} is not an item, prize left out", p.item);
                continue;
            }
            table.add(new VoteBook.Prize(p.weight, Math.max(0, p.sovereigns), Math.max(0, p.valor), p.item,
                    Math.max(1, p.count), p.name));
        }
        prizes = List.copyOf(table);
        restartListener();
        return (c.enabled ? "Voting on, port " + c.port : "Voting off") + ", " + shownSites().size() + " of " + c.sites.size() + " sites shown, "
                + table.size() + " crate prizes.";
    }

    private <T> T read(Path file, Class<T> type, java.util.function.Supplier<T> defaults) {
        try {
            if (!Files.exists(file)) {
                T d = defaults.get();
                Files.createDirectories(file.getParent());
                Files.writeString(file, GSON.toJson(d) + "\n", StandardCharsets.UTF_8);
                return d;
            }
            T read = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), type);
            return read == null ? defaults.get() : read;
        } catch (Exception e) {
            CharterCurrencyMod.LOG.error("{} could not be read ({}); using defaults", file, e.toString());
            return defaults.get();
        }
    }

    static Config defaultConfig() {
        Config c = new Config();
        c.tokens.put("default", token());
        // The owner's three lists (2026-11-29), in this order. Service names are each list's own domain, as they send
        // them; a vote with a name not listed here still pays its key and the log names it, so a wrong one is fixed
        // here by hand.
        c.sites.add(new Site("Minecraft-Server-List.com", "https://minecraft-server-list.com/server/525286/#vote",
                "MCSL"));
        c.sites.add(new Site("MinecraftServers.org", "https://minecraftservers.org/vote/696696", "minecraftservers.org"));
        c.sites.add(new Site("Minecraft-MP.com", "https://minecraft-mp.com/server/367565/vote/", "minecraft-mp.com"));
        return c;
    }

    /**
     * The proposed crate (owner to tune). In Gold Sovereigns a key is worth about 17 on average plus a little Valor
     * and an item now and then: small next to the 2,000 a minting player makes in a day, with a rare 500.
     */
    static CrateFile defaultCrate() {
        CrateFile f = new CrateFile();
        f.prizes.add(new PrizeLine(40, 10, 0, null, 0, "10 Sovereigns"));
        f.prizes.add(new PrizeLine(15, 25, 0, null, 0, "25 Sovereigns"));
        f.prizes.add(new PrizeLine(4, 100, 0, null, 0, "100 Sovereigns"));
        f.prizes.add(new PrizeLine(1, 500, 0, null, 0, "500 Sovereigns"));
        f.prizes.add(new PrizeLine(15, 0, 5, null, 0, "5 Valor"));
        f.prizes.add(new PrizeLine(5, 0, 15, null, 0, "15 Valor"));
        f.prizes.add(new PrizeLine(6, 0, 0, "minecraft:experience_bottle", 16, "16 Bottles o' Enchanting"));
        f.prizes.add(new PrizeLine(5, 0, 0, "minecraft:golden_carrot", 8, "8 Golden Carrots"));
        f.prizes.add(new PrizeLine(5, 0, 0, "minecraft:ender_pearl", 4, "4 Ender Pearls"));
        f.prizes.add(new PrizeLine(4, 0, 0, "minecraft:name_tag", 1, "a Name Tag"));
        return f;
    }

    private static String token() {
        byte[] b = new byte[18];
        RANDOM.nextBytes(b);
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    /** The site a list's service name belongs to: the same name, any case. Null for a name not listed. */
    Site site(String service) {
        if (service == null || service.isBlank()) return null;
        for (Site site : config.sites) {
            if (site != null && site.service != null && site.service.trim().equalsIgnoreCase(service.trim())) return site;
        }
        return null;
    }

    /**
     * The key the 24 hour rule counts by: the listed site's name, else the service name itself (so an unknown list
     * still pays once a day, and counts toward no site).
     */
    String siteKey(String service) {
        Site site = site(service);
        return site != null ? site.name
                : "service:" + (service == null || service.isBlank() ? "unknown" : service.trim().toLowerCase(Locale.ROOT));
    }

    /** The sites players see: those with a vote page set. */
    List<Site> shownSites() {
        List<Site> out = new ArrayList<>();
        for (Site site : config.sites) if (site != null && site.shown()) out.add(site);
        return out;
    }

    List<String> shownNames() {
        List<String> out = new ArrayList<>();
        for (Site site : shownSites()) out.add(site.name);
        return out;
    }

    // ---- lifecycle ----

    void register() {
        Identifier phase = Identifier.fromNamespaceAndPath("chartercurrency", "vote_crate");
        UseBlockCallback.EVENT.addPhaseOrdering(phase, net.fabricmc.fabric.api.event.Event.DEFAULT_PHASE);
        UseBlockCallback.EVENT.register(phase, (player, level, hand, hit) -> {
            if (level.isClientSide() || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
            BlockPos pos = hit.getBlockPos();
            ItemStack held = sp.getItemInHand(hand);
            if (book.isCrate(at(level, pos))) {
                if (isKey(held)) {
                    open(sp, held, (ServerLevel) level, pos);
                } else if (hand == InteractionHand.MAIN_HAND && !isKey(sp.getOffhandItem())) {
                    sp.sendSystemMessage(Messages.body("Needs a Vote Key. ").append(link("/vote", "/vote", true)));
                }
                return InteractionResult.CONSUME;
            }
            // A Vote Key is a tripwire hook underneath: never placed, so it is never lost as a plain hook.
            if (isKey(held)) {
                sp.sendOverlayMessage(Component.literal("Use it on the Vote Crate at spawn").withStyle(ChatFormatting.GOLD));
                return InteractionResult.CONSUME;
            }
            return InteractionResult.PASS;
        });
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, entity) ->
                !book.isCrate(at(level, pos)) || Commands.hasPermission(Commands.LEVEL_GAMEMASTERS).test(
                        ((ServerPlayer) player).createCommandSourceStack()));
    }

    void started(MinecraftServer server) {
        this.server = server;
        restartListener();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) joined(p);
    }

    void stopping() {
        Listener l = listener;
        listener = null;
        if (l != null) l.close();
        server = null;
        stateFile.close();
    }

    private synchronized void restartListener() {
        Listener old = listener;
        Config c = config;
        if (old != null && c.enabled && old.port == c.port && old.host.equals(c.host)) {
            old.tokens = Map.copyOf(c.tokens);
            return;
        }
        if (old != null) old.close();
        listener = null;
        if (!c.enabled || server == null) return;
        try {
            PrivateKey key = keys();
            Listener l = new Listener(c.host, c.port, key, Map.copyOf(c.tokens), this::received);
            l.start();
            listener = l;
            CharterCurrencyMod.LOG.info("Voting: Votifier listening on {}:{} (public key in {})", c.host, c.port,
                    dir.resolve("vote").resolve("public.key"));
        } catch (Exception e) {
            CharterCurrencyMod.LOG.error("Voting: could not listen on {}:{}: {}", c.host, c.port, e.toString());
        }
    }

    /** The RSA key pair in config/chartercurrency/vote/, made on first use. */
    PrivateKey keys() throws Exception {
        Path folder = dir.resolve("vote");
        Path pub = folder.resolve("public.key");
        Path priv = folder.resolve("private.key");
        if (!Files.exists(priv) || !Files.exists(pub)) {
            Files.createDirectories(folder);
            var pair = VoteProtocol.newKeys();
            Files.writeString(pub, VoteProtocol.encode(pair.getPublic()) + "\n", StandardCharsets.UTF_8);
            Files.writeString(priv, VoteProtocol.encode(pair.getPrivate()) + "\n", StandardCharsets.UTF_8);
        }
        // Staff may put the classic Votifier key pair here instead (base64 PKCS8 private, base64 X.509 public).
        PrivateKey key = VoteProtocol.privateKey(Files.readString(priv, StandardCharsets.UTF_8));
        if (!VoteProtocol.pair(VoteProtocol.publicKey(Files.readString(pub, StandardCharsets.UTF_8)), key)) {
            CharterCurrencyMod.LOG.error("Voting: {} and {} are not one key pair; version 1 votes will not decrypt", pub, priv);
        }
        return key;
    }

    // ---- a vote arrives ----

    /** From the listener thread: hand over to the server thread. */
    private void received(VoteProtocol.Vote vote) {
        MinecraftServer at = server;
        if (at != null) at.execute(() -> vote(vote, System.currentTimeMillis()));
    }

    /** Counts one vote and pays its key. Server thread. Returns true when it was counted. */
    boolean vote(VoteProtocol.Vote vote, long now) {
        String site = siteKey(vote.service());
        if (!book.count(vote.username(), site, now)) {
            CharterCurrencyMod.LOG.info("Voting: {} voted on {} ({}) again inside 24 hours, not counted",
                    vote.username(), site, vote.service());
            return false;
        }
        if (site(vote.service()) == null) {
            CharterCurrencyMod.LOG.warn("Voting: service name \"{}\" is not in vote.json; its vote pays a key but counts "
                    + "toward no site", vote.service());
        }
        boolean bonus = book.bonusDue(vote.username(), shownNames(), now);
        s.log.tx(vote.username() + " voted on " + site + " (" + vote.service() + ")" + (bonus ? ", all sites bonus" : ""),
                Analytics.Event.of("vote").put("username", vote.username()).put("site", site)
                        .put("service", vote.service()));
        int keys = bonus ? 2 : 1;
        ServerPlayer online = online(vote.username());
        if (online == null) {
            book.owe(vote.username(), keys);
            return true;
        }
        giveKeys(online, keys);
        Site named = site(vote.service());
        online.sendSystemMessage(Messages.good("Thanks for voting" + (named != null ? " on " + named.name : "")
                + "! Here's a Vote Key."));
        if (bonus) {
            online.sendSystemMessage(Messages.good("All " + shownNames().size() + " sites today! Bonus Vote Key."));
        }
        online.level().playSound(null, online.blockPosition(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.6f, 1.4f);
        return true;
    }

    /** The online player a list's username names, Bedrock (Floodgate's "." prefix) included. */
    ServerPlayer online(String username) {
        MinecraftServer at = server;
        if (at == null) return null;
        String want = VoteBook.key(username);
        for (ServerPlayer p : at.getPlayerList().getPlayers()) {
            if (VoteBook.key(p.getName().getString()).equals(want)) return p;
        }
        return null;
    }

    /** On join: keys owed from votes made while away. */
    void joined(ServerPlayer player) {
        int owed = book.takeOwed(player.getName().getString());
        if (owed <= 0) return;
        giveKeys(player, owed);
        player.sendSystemMessage(Messages.good(owed == 1 ? "Here's your Vote Key from voting while you were away."
                : "Here are your " + owed + " Vote Keys from voting while you were away."));
    }

    void giveKeys(ServerPlayer player, int count) {
        ItemStack keys = key();
        keys.setCount(Math.max(1, count));
        if (!player.getInventory().add(keys) && !keys.isEmpty()) player.drop(keys, false, net.minecraft.util.Prediction.SERVER_ONLY);
    }

    // ---- the key ----

    static ItemStack key() {
        ItemStack stack = new ItemStack(Items.TRIPWIRE_HOOK);
        stack.set(DataComponents.ITEM_NAME, Component.literal("Vote Key").withStyle(ChatFormatting.GOLD));
        stack.set(DataComponents.LORE, new ItemLore(List.of(
                Component.literal("Opens the Vote Crate at spawn").withStyle(s -> s.withItalic(false).withColor(ChatFormatting.GRAY)))));
        stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        CompoundTag tag = new CompoundTag();
        tag.putBoolean(KEY_TAG, true);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return stack;
    }

    static boolean isKey(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.is(Items.TRIPWIRE_HOOK)) return false;
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.copyTag().getBooleanOr(KEY_TAG, false);
    }

    // ---- the crate ----

    static String at(Level level, BlockPos pos) {
        return level.dimension().identifier() + " " + pos.getX() + " " + pos.getY() + " " + pos.getZ();
    }

    /** Takes one key and pays one prize. Server thread. Returns the prize, or null when nothing was paid. */
    VoteBook.Prize open(ServerPlayer player, ItemStack held, ServerLevel level, BlockPos pos) {
        VoteBook.Prize prize = VoteBook.pick(prizes, dice);
        if (prize == null) {
            player.sendSystemMessage(Messages.bad("The Vote Crate is empty right now. Keep your key."));
            return null;
        }
        held.shrink(1);
        pay(player, prize);
        String what = prize.name() != null && !prize.name().isBlank() ? prize.name() : describe(prize);
        player.sendSystemMessage(Messages.good("Vote Crate: " + what + "!"));
        level.playSound(null, pos, SoundEvents.ENDER_CHEST_OPEN, SoundSource.BLOCKS, 0.8f, 1.2f);
        level.playSound(null, pos, SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.5f, 1.6f);
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, pos.getX() + 0.5, pos.getY() + 1.1, pos.getZ() + 0.5,
                12, 0.3, 0.2, 0.3, 0.02);
        s.log.tx(player.getName().getString() + " opened the Vote Crate: " + what,
                Analytics.Event.of("vote_crate").player(player.getUUID(), player.getName().getString())
                        .put("prize", what).put("sovereigns", prize.sovereigns()).put("valor", prize.valor())
                        .put("item", prize.item()).put("count", prize.count()));
        return prize;
    }

    private void pay(ServerPlayer player, VoteBook.Prize prize) {
        String name = player.getName().getString();
        if (prize.sovereigns() > 0) {
            long marks = prize.sovereigns() * chartercurrency.core.Wallet.MARKS_PER_SOVEREIGN;
            var r = s.economy.deposit(player.getUUID(), s.coin(), marks);
            if (r.ok()) {
                s.book.addIncome("vote", s.settings.today(), marks);
                s.log.tx(name + " earned " + s.coin().describe(marks) + " from vote (balance " + r.actorBalance() + ")",
                        Analytics.Event.of(Analytics.INCOME).player(player.getUUID(), name).currency(Analytics.COIN)
                                .amount(marks).balanceAfter(r.actorBalance()).put("source", "vote"));
            }
        }
        if (prize.valor() > 0) s.economy.deposit(player.getUUID(), s.valor(), prize.valor());
        if (prize.item() != null && !prize.item().isBlank()) {
            Item item = item(prize.item());
            if (item != null) {
                ItemStack stack = new ItemStack(item, Math.min(prize.count(), new ItemStack(item).getMaxStackSize()));
                if (!player.getInventory().add(stack) && !stack.isEmpty()) player.drop(stack, false, net.minecraft.util.Prediction.SERVER_ONLY);
            }
        }
        s.flushMoney.run();
    }

    private static String describe(VoteBook.Prize p) {
        if (p.sovereigns() > 0) return p.sovereigns() + " Sovereigns";
        if (p.valor() > 0) return p.valor() + " Valor";
        return p.count() + " " + p.item();
    }

    private static Item item(String id) {
        Identifier key = Identifier.tryParse(id);
        if (key == null) return null;
        return BuiltInRegistries.ITEM.getOptional(key).filter(i -> i != Items.AIR).orElse(null);
    }

    void label(ServerLevel level, BlockPos pos) {
        labels.show(level, at(level, pos), pos, Component.literal("Vote Crate").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                .append(Component.literal("\nUse a Vote Key").withStyle(ChatFormatting.WHITE))
                .append(Component.literal("\n/vote").withStyle(ChatFormatting.YELLOW)));
    }

    // ---- /vote and the reminder ----

    void tick(MinecraftServer server) {
        int minutes = config.remindMinutes;
        if (!config.enabled || minutes <= 0 || shownSites().isEmpty()) return;
        if (++ticks % (minutes * 1200L) != 0) return;
        long now = System.currentTimeMillis();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            Component line = reminder(p.getName().getString(), now);
            if (line != null) p.sendSystemMessage(line);
        }
    }

    /** The reminder line for this player, or null when there is no site they can vote on right now. */
    Component reminder(String name, long now) {
        List<Site> sites = shownSites();
        Site next = null;
        for (Site site : sites) {
            if (book.waitLeft(name, site.name, now) == 0) {
                next = site;
                break;
            }
        }
        if (next == null) return null;
        int done = book.doneToday(name, shownNames(), now);
        MutableComponent line = Component.literal("VOTE ").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD);
        if (sites.size() > 1) {
            line.append(Component.literal("on every site for a Vote Key each, plus a bonus key! " + done + "/"
                    + sites.size() + " today ").withStyle(ChatFormatting.YELLOW)).append(link("/vote", "/vote", true));
        } else {
            line.append(Component.literal("daily for a free Vote Key! " + done + "/1 today ")
                    .withStyle(ChatFormatting.YELLOW)).append(link(next.url, next.url, false));
        }
        return line;
    }

    private static MutableComponent link(String text, String target, boolean command) {
        MutableComponent c = Component.literal(text).withStyle(ChatFormatting.AQUA, ChatFormatting.UNDERLINE);
        try {
            c.withStyle(style -> style.withClickEvent(command ? new ClickEvent.RunCommand(target)
                    : new ClickEvent.OpenUrl(URI.create(target))));
        } catch (IllegalArgumentException badUrl) {
            // Written out, still readable.
        }
        return c;
    }

    void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("vote")
                .executes(this::menu)
                .then(Commands.literal("admin")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.literal("crate")
                                .then(Commands.literal("add").then(Commands.argument("pos", BlockPosArgument.blockPos())
                                        .executes(ctx -> crate(ctx, true))))
                                .then(Commands.literal("remove").then(Commands.argument("pos", BlockPosArgument.blockPos())
                                        .executes(ctx -> crate(ctx, false))))
                                .then(Commands.literal("list").executes(this::crateList)))
                        .then(Commands.literal("key").then(Commands.argument("player", StringArgumentType.word())
                                .executes(ctx -> keyCommand(ctx, 1))
                                .then(Commands.argument("count", IntegerArgumentType.integer(1, 64))
                                        .executes(ctx -> keyCommand(ctx, IntegerArgumentType.getInteger(ctx, "count"))))))
                        .then(Commands.literal("test").then(Commands.argument("player", StringArgumentType.word())
                                .executes(ctx -> test(ctx, "test"))
                                .then(Commands.argument("service", StringArgumentType.greedyString())
                                        .executes(ctx -> test(ctx, StringArgumentType.getString(ctx, "service"))))))
                        .then(Commands.literal("reload").executes(ctx -> {
                            String said = reload();
                            ctx.getSource().sendSuccess(() -> Messages.good(said), true);
                            return 1;
                        }))
                        .then(Commands.literal("status").executes(this::status))));
    }

    private int menu(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String name = source.getPlayer() != null ? source.getPlayer().getName().getString() : source.getTextName();
        long now = System.currentTimeMillis();
        List<Site> sites = shownSites();
        if (sites.isEmpty()) {
            source.sendSuccess(() -> Messages.body("No vote sites yet."), false);
            return 1;
        }
        int done = book.doneToday(name, shownNames(), now);
        source.sendSuccess(() -> Messages.title("Vote for The Lost Realm  " + done + "/" + sites.size() + " today"), false);
        for (Site site : sites) {
            long wait = book.waitLeft(name, site.name, now);
            MutableComponent line = Component.literal(" " + site.name + "  ").withStyle(ChatFormatting.WHITE);
            if (wait > 0) {
                line.append(Component.literal("Voted. Again in " + clock(wait)).withStyle(ChatFormatting.GREEN));
            } else {
                line.append(link(site.url, site.url, false));
            }
            source.sendSuccess(() -> line, false);
        }
        source.sendSuccess(() -> Messages.body(sites.size() > 1
                ? "1 Vote Key a site a day, plus 1 for all " + sites.size() + " in one UTC day. Open them at the Vote Crate at spawn."
                : "1 Vote Key a day. Open it at the Vote Crate at spawn."), false);
        return 1;
    }

    static String clock(long ms) {
        long minutes = Math.max(1, ms / 60000);
        return minutes >= 60 ? (minutes / 60) + "h " + (minutes % 60) + "m" : minutes + "m";
    }

    private int crate(CommandContext<CommandSourceStack> ctx, boolean add) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerLevel level = ctx.getSource().getLevel();
        BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
        String at = at(level, pos);
        if (add) {
            if (level.getBlockState(pos).isAir()) level.setBlockAndUpdate(pos, Blocks.ENDER_CHEST.defaultBlockState());
            book.addCrate(at);
            label(level, pos);
            ctx.getSource().sendSuccess(() -> Messages.good("Vote Crate at " + at + "."), true);
        } else {
            boolean was = book.removeCrate(at);
            labels.clear(level, at, pos);
            ctx.getSource().sendSuccess(() -> was ? Messages.good("Vote Crate removed at " + at + ". The block stays.")
                    : Messages.bad("No Vote Crate at " + at + "."), true);
        }
        stateFile.flushNow();
        return 1;
    }

    private int crateList(CommandContext<CommandSourceStack> ctx) {
        List<String> all = book.crates();
        ctx.getSource().sendSuccess(() -> Messages.body(all.isEmpty() ? "No Vote Crates." : "Vote Crates: " + String.join(", ", all)), false);
        return all.size();
    }

    private int keyCommand(CommandContext<CommandSourceStack> ctx, int count) {
        ServerPlayer p = ctx.getSource().getServer().getPlayerList().getPlayerByName(StringArgumentType.getString(ctx, "player"));
        if (p == null) {
            ctx.getSource().sendFailure(Messages.bad("That player is not online."));
            return 0;
        }
        giveKeys(p, count);
        ctx.getSource().sendSuccess(() -> Messages.good("Gave " + count + " Vote Key" + (count == 1 ? "" : "s") + " to "
                + p.getName().getString() + "."), true);
        return 1;
    }

    private int test(CommandContext<CommandSourceStack> ctx, String service) {
        String who = StringArgumentType.getString(ctx, "player");
        boolean counted = vote(new VoteProtocol.Vote(service, who, "127.0.0.1", String.valueOf(System.currentTimeMillis())),
                System.currentTimeMillis());
        ctx.getSource().sendSuccess(() -> counted ? Messages.good("Test vote for " + who + " on " + siteKey(service) + " counted.")
                : Messages.bad("Already counted for " + who + " on " + siteKey(service) + " in the last 24 hours."), true);
        return counted ? 1 : 0;
    }

    private int status(CommandContext<CommandSourceStack> ctx) {
        Config c = config;
        Listener l = listener;
        ctx.getSource().sendSuccess(() -> Messages.body((c.enabled ? "On" : "Off") + ", " + c.host + ":" + c.port
                + (l != null ? " (listening)" : " (not listening)") + ". Public key: config/chartercurrency/vote/public.key"), false);
        return 1;
    }

    // ---- the Votifier listener ----

    /** One thread accepts; a small pool reads each connection with a 5 second timeout. */
    static final class Listener {
        final String host;
        final int port;
        private final PrivateKey key;
        volatile Map<String, String> tokens;
        private final Consumer<VoteProtocol.Vote> sink;
        private final ServerSocket socket;
        private final ExecutorService pool = Executors.newFixedThreadPool(2, r -> {
            Thread t = new Thread(r, "chartercurrency-votifier");
            t.setDaemon(true);
            return t;
        });

        Listener(String host, int port, PrivateKey key, Map<String, String> tokens, Consumer<VoteProtocol.Vote> sink)
                throws IOException {
            this.host = host;
            this.port = port;
            this.key = key;
            this.tokens = tokens;
            this.sink = sink;
            this.socket = new ServerSocket();
            socket.bind(new InetSocketAddress(host, port), 16);
        }

        int boundPort() {
            return socket.getLocalPort();
        }

        void start() {
            Thread accept = new Thread(() -> {
                while (!socket.isClosed()) {
                    try {
                        Socket c = socket.accept();
                        pool.submit(() -> handle(c));
                    } catch (IOException closed) {
                        if (socket.isClosed()) return;
                    } catch (RuntimeException rejected) {
                        // The pool is shut; the socket is closing too.
                    }
                }
            }, "chartercurrency-votifier-accept");
            accept.setDaemon(true);
            accept.start();
        }

        void close() {
            try {
                socket.close();
            } catch (IOException ignored) {
                // closing anyway
            }
            pool.shutdownNow();
        }

        private void handle(Socket c) {
            try (c) {
                c.setSoTimeout(5000);
                OutputStream out = c.getOutputStream();
                String challenge = challenge();
                out.write(VoteProtocol.greeting(challenge).getBytes(StandardCharsets.UTF_8));
                out.flush();
                DataInputStream in = new DataInputStream(c.getInputStream());
                int b1 = in.read();
                int b2 = in.read();
                if (b1 < 0 || b2 < 0) return;
                VoteProtocol.Vote vote;
                if (VoteProtocol.isV2((b1 << 8) | b2)) {
                    int length = in.readUnsignedShort();
                    if (length <= 0 || length > 8192) throw new IOException("v2 message of " + length + " bytes");
                    byte[] body = new byte[length];
                    in.readFully(body);
                    try {
                        vote = VoteProtocol.parseV2(new String(body, StandardCharsets.UTF_8), tokens, challenge);
                    } catch (Exception bad) {
                        out.write(VoteProtocol.error(bad.getMessage()).getBytes(StandardCharsets.UTF_8));
                        throw bad;
                    }
                    out.write(VoteProtocol.ok().getBytes(StandardCharsets.UTF_8));
                    out.flush();
                } else {
                    byte[] block = new byte[VoteProtocol.V1_BLOCK];
                    block[0] = (byte) b1;
                    block[1] = (byte) b2;
                    in.readFully(block, 2, VoteProtocol.V1_BLOCK - 2);
                    vote = VoteProtocol.parseV1(block, key);
                }
                CharterCurrencyMod.LOG.info("Voting: vote from {} for {}", vote.service(), vote.username());
                sink.accept(vote);
            } catch (Exception e) {
                CharterCurrencyMod.LOG.warn("Voting: a connection from {} was refused: {}", c.getRemoteSocketAddress(),
                        e.toString());
            }
        }

        private static String challenge() {
            byte[] b = new byte[16];
            RANDOM.nextBytes(b);
            return java.util.HexFormat.of().formatHex(b);
        }
    }
}
