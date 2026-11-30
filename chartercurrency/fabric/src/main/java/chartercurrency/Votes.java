package chartercurrency;

import chartercurrency.core.Analytics;
import chartercurrency.core.VoteBook;
import chartercurrency.core.VoteListener;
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

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Voting (owner, 2026-11-29: our vote flow with rewards, one vote pays one Vote Key). A Votifier listener (version 1
 * RSA and version 2 token) on its own port, off until {@code vote.json} says {@code "enabled": true}. A vote counts
 * only from a site listed in vote.json, once a site a player in 24 hours: an online player gets the Vote Key at once,
 * an offline one at their next login. All shown sites in one UTC day pay one bonus key (two or more sites only). A
 * Vote Key opens the Vote Crate staff place at spawn; its prizes are {@code vote_crate.json}. {@code /vote} lists every
 * shown site with its link, and a reminder every {@code remindMinutes} reaches players with a site left.
 */
final class Votes {

    static final String KEY_TAG = "chartercurrency_vote_key";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final SecureRandom RANDOM = new SecureRandom();
    /** A warning of one kind at most this often; the rest are counted and said with the next one. */
    private static final long WARN_EVERY_MS = 60_000;

    /** {@code vote.json}. */
    static final class Config {
        boolean enabled = false;
        String host = "0.0.0.0";
        int port = 25590;
        /** Version 2 tokens by list service name; "default" only for a listed site with no token of its own. */
        Map<String, String> tokens = new LinkedHashMap<>();
        int remindMinutes = 30;
        /** Valor for every counted vote, beside its key (owner, 2026-11-29). The bonus key pays none. */
        long valorPerVote = 10;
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

    /**
     * One line of vote_crate.json: a weight, then one kind of prize. {@code sovereigns} (whole Gold Sovereigns),
     * {@code valor}, {@code item} with {@code count}, {@code enchantment} (an enchanted book, level {@code minLevel} to
     * {@code maxLevel}) or {@code armour} ("diamond" or "netherite": one random piece with a random vanilla trim).
     * {@code name} is what the chat line says (books and armour say what dropped); {@code announce} tells everyone.
     */
    static final class PrizeLine {
        int weight;
        long sovereigns;
        long valor;
        String item;
        int count;
        String enchantment;
        int minLevel;
        int maxLevel;
        String armour;
        boolean announce;
        String name;

        PrizeLine() {
        }

        static PrizeLine coin(int weight, long sovereigns, boolean announce) {
            PrizeLine p = new PrizeLine();
            p.weight = weight;
            p.sovereigns = sovereigns;
            p.announce = announce;
            p.name = String.format(java.util.Locale.ROOT, "%,d Sovereigns", sovereigns);
            return p;
        }

        static PrizeLine item(int weight, String item, int count, String name, boolean announce) {
            PrizeLine p = new PrizeLine();
            p.weight = weight;
            p.item = item;
            p.count = count;
            p.name = name;
            p.announce = announce;
            return p;
        }

        static PrizeLine book(int weight, String enchantment, int min, int max, boolean announce) {
            PrizeLine p = new PrizeLine();
            p.weight = weight;
            p.enchantment = enchantment;
            p.minLevel = min;
            p.maxLevel = max;
            p.announce = announce;
            return p;
        }

        static PrizeLine armour(int weight, String tier, boolean announce) {
            PrizeLine p = new PrizeLine();
            p.weight = weight;
            p.armour = tier;
            p.announce = announce;
            return p;
        }
    }

    private final Services s;
    private final Path dir;
    private final JsonStateFile<VoteBook.State> stateFile;
    final VoteBook book;
    private final OrderBoardDisplays labels = new OrderBoardDisplays("chartercurrency_vote_crate");
    private final Random dice;
    private final Map<String, long[]> warned = new ConcurrentHashMap<>();
    volatile Config config = new Config();
    volatile List<VoteBook.Prize> prizes = List.of();
    private volatile MinecraftServer server;
    private volatile VoteListener listener;
    private long ticks;

    Votes(Services services, Path configDir, Random dice) {
        this.s = services;
        this.dir = configDir;
        this.dice = dice;
        this.stateFile = new JsonStateFile<>(configDir, "vote_state.json", VoteBook.State.class);
        this.book = new VoteBook(stateFile.load(), stateFile::markDirty);
        stateFile.bind(() -> book.locked(JsonStateFile::toJson));
        reload();
    }

    // ---- config ----

    /** Reads vote.json and vote_crate.json, writing either with its defaults when missing. */
    final synchronized String reload() {
        Config c = read(dir.resolve("vote.json"), Config.class, Votes::defaultConfig, true);
        Map<String, String> tokens = new LinkedHashMap<>();
        if (c.tokens != null) c.tokens.forEach((k, v) -> {
            if (k != null && v != null && !v.isBlank()) tokens.put(k, v);
        });
        c.tokens = tokens;
        if (c.sites == null) c.sites = new ArrayList<>();
        c.sites.removeIf(site -> site == null || site.name == null || site.name.isBlank());
        c.remindMinutes = Math.max(0, c.remindMinutes);
        c.valorPerVote = Math.max(0, c.valorPerVote);
        config = c;
        CrateFile crate = read(dir.resolve("vote_crate.json"), CrateFile.class, Votes::defaultCrate, false);
        List<VoteBook.Prize> table = new ArrayList<>();
        if (crate.prizes != null) for (PrizeLine p : crate.prizes) {
            if (p == null || p.weight <= 0) continue;
            if (p.item != null && !p.item.isBlank() && item(p.item) == null) {
                CharterCurrencyMod.LOG.warn("vote_crate.json: {} is not an item, prize left out", p.item);
                continue;
            }
            boolean pays = p.sovereigns > 0 || p.valor > 0 || (p.item != null && !p.item.isBlank())
                    || (p.enchantment != null && !p.enchantment.isBlank()) || (p.armour != null && !p.armour.isBlank());
            if (!pays) {
                CharterCurrencyMod.LOG.warn("vote_crate.json: a prize line pays nothing (weight {}), left out", p.weight);
                continue;
            }
            if (p.armour != null && !p.armour.isBlank() && armourPieces(p.armour).isEmpty()) {
                CharterCurrencyMod.LOG.warn("vote_crate.json: armour \"{}\" is not diamond or netherite, prize left out", p.armour);
                continue;
            }
            table.add(new VoteBook.Prize(p.weight, Math.max(0, p.sovereigns), Math.max(0, p.valor), p.item,
                    Math.max(1, p.count), p.name, p.enchantment, p.minLevel, p.maxLevel, p.armour, p.announce));
        }
        prizes = List.copyOf(table);
        restartListener();
        return (c.enabled ? "Voting on, port " + c.port : "Voting off") + ", " + shownSites().size() + " of "
                + c.sites.size() + " sites shown, " + table.size() + " crate prizes.";
    }

    private <T> T read(Path file, Class<T> type, java.util.function.Supplier<T> defaults, boolean secret) {
        try {
            if (!Files.exists(file)) {
                T d = defaults.get();
                Files.createDirectories(file.getParent());
                Files.writeString(file, GSON.toJson(d) + "\n", StandardCharsets.UTF_8);
                if (secret) ownerOnly(file);
                return d;
            }
            T read = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), type);
            return read == null ? defaults.get() : read;
        } catch (Exception e) {
            CharterCurrencyMod.LOG.error("{} could not be read ({}); using defaults", file, e.toString());
            return defaults.get();
        }
    }

    /** rw for the owner only, where the file system has POSIX permissions (the Linux host does). */
    static void ownerOnly(Path file) {
        try {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
        } catch (UnsupportedOperationException | java.io.IOException notPosix) {
            // Windows test machines: left as the folder gives it.
        }
    }

    static Config defaultConfig() {
        Config c = new Config();
        c.tokens.put("default", token());
        // The owner's three lists (2026-11-29), in this order. MCSL is what Minecraft-Server-List.com sends; the other
        // two are each list's own domain. A vote with a name not listed here is dropped and logged, so a wrong one
        // is fixed here by hand.
        c.sites.add(new Site("Minecraft-Server-List.com", "https://minecraft-server-list.com/server/525286/#vote",
                "MCSL"));
        c.sites.add(new Site("MinecraftServers.org", "https://minecraftservers.org/vote/696696", "minecraftservers.org"));
        c.sites.add(new Site("Minecraft-MP.com", "https://minecraft-mp.com/server/367565/vote/", "minecraft-mp.com"));
        return c;
    }

    /** The owner's crate (2026-11-29), weights out of 100. No Valor prizes. */
    static CrateFile defaultCrate() {
        CrateFile f = new CrateFile();
        f.prizes.add(PrizeLine.coin(36, 50, false));
        f.prizes.add(PrizeLine.coin(14, 125, false));
        f.prizes.add(PrizeLine.coin(4, 500, false));
        f.prizes.add(PrizeLine.coin(1, 2500, true));
        f.prizes.add(PrizeLine.item(10, "minecraft:experience_bottle", 32, "32 Bottles o' Enchanting", false));
        f.prizes.add(PrizeLine.item(9, "minecraft:golden_carrot", 16, "16 Golden Carrots", false));
        f.prizes.add(PrizeLine.item(8, "minecraft:breeze_rod", 16, "16 Breeze Rods", false));
        f.prizes.add(PrizeLine.book(6, "excellentenchants:tunnel", 1, 2, false));
        f.prizes.add(PrizeLine.armour(8, "diamond", false));
        f.prizes.add(PrizeLine.book(2, "minecraft:wind_burst", 1, 1, true));
        f.prizes.add(PrizeLine.armour(1, "netherite", true));
        f.prizes.add(PrizeLine.item(1, "minecraft:shulker_box", 1, "a Shulker Box", true));
        return f;
    }

    static List<Item> armourPieces(String tier) {
        return switch (tier == null ? "" : tier.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "diamond" -> List.of(Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS);
            case "netherite" -> List.of(Items.NETHERITE_HELMET, Items.NETHERITE_CHESTPLATE, Items.NETHERITE_LEGGINGS,
                    Items.NETHERITE_BOOTS);
            default -> List.of();
        };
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
            if (site.service != null && site.service.trim().equalsIgnoreCase(service.trim())) return site;
        }
        return null;
    }

    /** The sites players see: those with a vote page set. */
    List<Site> shownSites() {
        List<Site> out = new ArrayList<>();
        for (Site site : config.sites) if (site.shown()) out.add(site);
        return out;
    }

    List<String> shownNames() {
        List<String> out = new ArrayList<>();
        for (Site site : shownSites()) out.add(site.name);
        return out;
    }

    /** A warning, at most once a minute for each kind; the ones held back are counted into the next. */
    void warn(String kind, String line) {
        long now = System.currentTimeMillis();
        long[] slot = warned.computeIfAbsent(kind, k -> new long[]{0, 0});
        synchronized (slot) {
            if (now - slot[0] < WARN_EVERY_MS) {
                slot[1]++;
                return;
            }
            long held = slot[1];
            slot[0] = now;
            slot[1] = 0;
            CharterCurrencyMod.LOG.warn("Voting: {}{}", line.replaceAll("\\p{Cntrl}", ""),
                    held > 0 ? " (and " + held + " more like it in the last minute)" : "");
        }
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
                // The main hand answers for both: a key in either hand opens, so an off hand key is never stopped.
                if (hand == InteractionHand.MAIN_HAND) {
                    ItemStack key = isKey(held) ? held : isKey(sp.getOffhandItem()) ? sp.getOffhandItem() : null;
                    if (key != null) {
                        open(sp, key, (ServerLevel) level, pos);
                    } else {
                        sp.sendSystemMessage(Messages.body("Needs a Vote Key. ").append(link("/vote", "/vote", true)));
                    }
                }
                return InteractionResult.CONSUME;
            }
            // Every other block is left to vanilla and Charter's land protection, key in hand or not (review
            // 2026-11-29). A Vote Key is only kept from being placed, by VoteKeyPlaceMixin.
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
        VoteListener l = listener;
        listener = null;
        if (l != null) l.close();
        server = null;
        stateFile.close();
    }

    private synchronized void restartListener() {
        VoteListener old = listener;
        Config c = config;
        if (old != null && c.enabled && old.port == c.port && old.host.equals(c.host)) {
            old.tokens(Map.copyOf(c.tokens));
            return;
        }
        if (old != null) old.close();
        listener = null;
        if (!c.enabled || server == null) return;
        PrivateKey key;
        try {
            key = keys();
        } catch (Exception e) {
            CharterCurrencyMod.LOG.error("Voting: the listener stays off: {}", e.getMessage());
            return;
        }
        try {
            VoteListener l = new VoteListener(c.host, c.port, key, Map.copyOf(c.tokens), this::received,
                    line -> warn("refused", "a connection was refused: " + line));
            l.start();
            listener = l;
            CharterCurrencyMod.LOG.info("Voting: Votifier listening on {}:{} (public key in {})", c.host, c.port,
                    dir.resolve("vote").resolve("public.key"));
        } catch (Exception e) {
            CharterCurrencyMod.LOG.error("Voting: could not listen on {}:{}: {}", c.host, c.port, e.toString());
        }
    }

    /**
     * The RSA key pair in config/chartercurrency/vote/ (staff may put the classic Votifier pair there: base64 PKCS8
     * private.key, base64 X.509 public.key). Made only when both files are missing; one file alone is an error, never
     * replaced, so a pair staff placed is never overwritten.
     */
    PrivateKey keys() throws Exception {
        return keys(dir.resolve("vote"));
    }

    static PrivateKey keys(Path folder) throws Exception {
        Path pub = folder.resolve("public.key");
        Path priv = folder.resolve("private.key");
        boolean hasPub = Files.exists(pub);
        boolean hasPriv = Files.exists(priv);
        if (hasPub != hasPriv) {
            throw new IllegalStateException("only " + (hasPub ? pub : priv) + " exists; put both key files there, or "
                    + "neither for a new pair");
        }
        if (!hasPriv) {
            Files.createDirectories(folder);
            var pair = VoteProtocol.newKeys();
            Files.writeString(priv, VoteProtocol.encode(pair.getPrivate()) + "\n", StandardCharsets.UTF_8);
            ownerOnly(priv);
            Files.writeString(pub, VoteProtocol.encode(pair.getPublic()) + "\n", StandardCharsets.UTF_8);
        }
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

    /** The record key for a voted name: the account's UUID when the server knows it, else the name. */
    String who(String voted) {
        String account = VoteBook.account(voted, n -> onlineExact(n) != null || s.names.resolve(n).isPresent());
        ServerPlayer online = onlineExact(account);
        if (online != null) return VoteBook.uuidKey(online.getUUID());
        return s.names.resolve(account).map(VoteBook::uuidKey).orElse(VoteBook.nameKey(account));
    }

    /** Counts one vote and pays its key. Server thread. Returns true when it was counted. */
    boolean vote(VoteProtocol.Vote vote, long now) {
        Site listed = site(vote.service());
        if (listed == null) {
            // Not a listed site: no key, no record (review 2026-11-29: a made up service name must not mint keys).
            warn("unknown", "service name \"" + VoteProtocol.printable(vote.service()) + "\" is not in vote.json; vote for "
                    + VoteProtocol.printable(vote.username()) + " dropped");
            return false;
        }
        String who = who(vote.username());
        if (!book.count(who, listed.name, now)) {
            CharterCurrencyMod.LOG.info("Voting: {} voted on {} again inside 24 hours, not counted",
                    VoteProtocol.printable(vote.username()), listed.name);
            return false;
        }
        boolean bonus = listed.shown() && book.bonusDue(who, shownNames(), now);
        int keys = bonus ? 2 : 1;
        long valor = config.valorPerVote;
        String name = VoteProtocol.printable(vote.username());
        s.log.tx(name + " voted on " + listed.name + (bonus ? ", all sites bonus" : ""),
                Analytics.Event.of("vote").put("username", name).put("site", listed.name).put("bonus", bonus));
        ServerPlayer online = who.startsWith("uuid:") ? server == null ? null
                : server.getPlayerList().getPlayer(UUID.fromString(who.substring(5))) : null;
        if (online == null) {
            book.owe(who, keys);
            book.oweValor(who, valor);
            stateFile.flushNow();
            return true;
        }
        stateFile.flushNow();
        giveKeys(online, keys);
        payValor(online, valor);
        online.sendSystemMessage(Messages.good("Thanks for voting on " + listed.name + "! Here's a Vote Key"
                + (valor > 0 ? " and " + valor + " Valor." : ".")));
        if (bonus) {
            online.sendSystemMessage(Messages.good("All " + shownNames().size() + " sites today! Bonus Vote Key."));
        }
        online.level().playSound(null, online.blockPosition(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.6f, 1.4f);
        return true;
    }

    /** The online player with exactly this name, any case. */
    ServerPlayer onlineExact(String name) {
        MinecraftServer at = server;
        if (at == null || name == null || name.isBlank()) return null;
        for (ServerPlayer p : at.getPlayerList().getPlayers()) {
            if (p.getName().getString().equalsIgnoreCase(name)) return p;
        }
        return null;
    }

    /**
     * On join: what was kept under this name moves to the UUID, and the keys owed are paid. A Bedrock player
     * (".name") also takes what was kept under the name without the dot, when no Java account has that name.
     */
    void joined(ServerPlayer player) {
        String name = player.getName().getString();
        String mine = VoteBook.uuidKey(player.getUUID());
        book.adopt(VoteBook.nameKey(name), mine);
        if (name.startsWith(".") || name.startsWith("*")) {
            String plain = name.substring(1);
            if (s.names.resolve(plain).isEmpty()) book.adopt(VoteBook.nameKey(plain), mine);
        }
        int owed = book.takeOwed(mine);
        long valor = book.takeOwedValor(mine);
        stateFile.flushNow();
        if (owed <= 0 && valor <= 0) return;
        giveKeys(player, owed);
        if (valor > 0 && !payValor(player, valor)) {
            book.oweValor(mine, valor);
            stateFile.flushNow();
            valor = 0;
        }
        if (owed <= 0 && valor <= 0) return;
        String keys = owed <= 0 ? "" : owed == 1 ? "your Vote Key" : "your " + owed + " Vote Keys";
        String coin = valor <= 0 ? "" : valor + " Valor";
        String what = keys.isEmpty() ? coin : coin.isEmpty() ? keys : keys + " and " + coin;
        player.sendSystemMessage(Messages.good("Here " + (owed == 1 && valor <= 0 ? "is " : "are ") + what
                + " from voting while you were away."));
    }

    /**
     * Valor for a vote, through the normal deposit: it counts toward lifetime Valor and is a {@code valor_earn} line
     * (source "vote") in the ledger and analytics, as other Valor earnings are. Earn caps belong to
     * {@code chartercurrency earn} sources and do not cover this.
     */
    boolean payValor(ServerPlayer player, long valor) {
        if (valor <= 0) return true;
        String name = player.getName().getString();
        var r = s.economy.deposit(player.getUUID(), s.valor(), valor);
        if (!r.ok()) {
            CharterCurrencyMod.LOG.error("Voting: {} Valor for {} could not be paid: {}", valor, name, r.status());
            return false;
        }
        s.log.tx(name + " earned " + valor + " Valor from vote (balance " + r.actorBalance() + ")",
                Analytics.Event.of(Analytics.VALOR_EARN).player(player.getUUID(), name).currency("valor")
                        .amount(valor).balanceAfter(r.actorBalance()).put("source", "vote"));
        s.flushMoney.run();
        return true;
    }

    /** Keys in stacks of at most 64; what does not fit drops at the player's feet. */
    void giveKeys(ServerPlayer player, int count) {
        for (int n : VoteBook.stacks(count)) {
            ItemStack keys = key();
            keys.setCount(n);
            if (!player.getInventory().add(keys) && !keys.isEmpty()) {
                player.drop(keys, false, net.minecraft.util.Prediction.SERVER_ONLY);
            }
        }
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
        // A book whose enchantment is not on this server (its mod missing) is never drawn.
        List<VoteBook.Prize> live = new ArrayList<>();
        for (VoteBook.Prize p : prizes) if (!p.isBook() || enchantment(level, p.enchantment()) != null) live.add(p);
        VoteBook.Prize prize = VoteBook.pick(live, dice);
        if (prize == null) {
            player.sendSystemMessage(Messages.bad("The Vote Crate is empty right now. Keep your key."));
            return null;
        }
        held.shrink(1);
        String what = pay(player, level, prize);
        player.sendSystemMessage(Messages.good("Vote Crate: " + what + "!"));
        if (prize.announce()) {
            Component all = Component.literal(player.getName().getString() + " won " + what + " from the Vote Crate!")
                    .withStyle(ChatFormatting.LIGHT_PURPLE);
            for (ServerPlayer p : level.getServer().getPlayerList().getPlayers()) p.sendSystemMessage(all);
        }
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

    /** Pays one prize and says what it was, as the chat line names it. */
    private String pay(ServerPlayer player, ServerLevel level, VoteBook.Prize prize) {
        String name = player.getName().getString();
        String what = prize.name() != null && !prize.name().isBlank() ? prize.name() : describe(prize);
        if (prize.isBook()) {
            var holder = enchantment(level, prize.enchantment());
            int lvl = prize.level(dice);
            ItemStack book = new ItemStack(Items.ENCHANTED_BOOK);
            var stored = new net.minecraft.world.item.enchantment.ItemEnchantments.Mutable(
                    net.minecraft.world.item.enchantment.ItemEnchantments.EMPTY);
            stored.set(holder, lvl);
            book.set(DataComponents.STORED_ENCHANTMENTS, stored.toImmutable());
            give(player, book);
            return "a " + bookName(holder, lvl) + " book";
        }
        if (prize.isArmour()) {
            List<Item> pieces = armourPieces(prize.armour());
            ItemStack piece = new ItemStack(pieces.get(dice.nextInt(pieces.size())));
            var trim = trim(level);
            if (trim != null) piece.set(DataComponents.TRIM, trim);
            give(player, piece);
            return "a " + (trim != null ? "trimmed " : "") + piece.getHoverName().getString();
        }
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
                if (stack.getCount() < prize.count()) what = stack.getCount() + " " + stack.getHoverName().getString();
                give(player, stack);
            }
        }
        s.flushMoney.run();
        return what;
    }

    /**
     * "Tunnel II": the enchantment's own name, or, when the server has no text for it (a mod's name key with no
     * server side language), its id in words. The level only for enchantments with more than one.
     */
    static String bookName(net.minecraft.core.Holder<net.minecraft.world.item.enchantment.Enchantment> holder, int level) {
        String name = holder.value().description().getString();
        if (name.isBlank() || (name.indexOf(' ') < 0 && name.contains("."))) {
            String path = holder.unwrapKey().map(k -> k.identifier().getPath()).orElse("enchantment");
            StringBuilder b = new StringBuilder();
            for (String w : path.split("_")) {
                if (w.isEmpty()) continue;
                if (b.length() > 0) b.append(' ');
                b.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
            }
            name = b.toString();
        }
        if (holder.value().getMaxLevel() <= 1 && level <= 1) return name;
        String[] roman = {"I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
        return name + " " + (level >= 1 && level <= 10 ? roman[level - 1] : String.valueOf(level));
    }

    private static void give(ServerPlayer player, ItemStack stack) {
        if (!player.getInventory().add(stack) && !stack.isEmpty()) {
            player.drop(stack, false, net.minecraft.util.Prediction.SERVER_ONLY);
        }
    }

    /** An enchantment by id from this server's registry, or null when no mod adds it. */
    static net.minecraft.core.Holder<net.minecraft.world.item.enchantment.Enchantment> enchantment(ServerLevel level, String id) {
        Identifier key = id == null ? null : Identifier.tryParse(id);
        if (key == null) return null;
        return level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                .get(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.ENCHANTMENT, key))
                .orElse(null);
    }

    /** A random vanilla trim: any vanilla pattern with any vanilla material. Null if there are none. */
    net.minecraft.world.item.equipment.trim.ArmorTrim trim(ServerLevel level) {
        var patterns = level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.TRIM_PATTERN)
                .listElements().filter(h -> h.key().identifier().getNamespace().equals("minecraft")).toList();
        var materials = level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.TRIM_MATERIAL)
                .listElements().filter(h -> h.key().identifier().getNamespace().equals("minecraft")).toList();
        if (patterns.isEmpty() || materials.isEmpty()) return null;
        return new net.minecraft.world.item.equipment.trim.ArmorTrim(materials.get(dice.nextInt(materials.size())),
                patterns.get(dice.nextInt(patterns.size())));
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

    /** How near a player must be, in blocks, for a crate to sparkle. */
    static final double SPARKLE_RANGE = 24;

    /**
     * A gentle idle glow so players spot the crate at spawn (owner, 2026-11-30): once a second, each crate whose chunk is
     * already loaded and has a player within {@link #SPARKLE_RANGE} gets a slow turning ring of enchant glyphs and a
     * couple of green sparkles. Never loads a chunk. Vanilla particles only, so Bedrock sees them through Geyser.
     * Returns the crates that sparkled this tick, for the gametest.
     */
    List<BlockPos> sparkle(MinecraftServer server, long tick) {
        if (tick % 20 != 0) return List.of();
        List<String> crates = book.crates();
        if (crates.isEmpty()) return List.of();
        List<BlockPos> lit = new ArrayList<>();
        double turn = (tick / 20 % 16) * (Math.PI / 8);
        for (String crate : crates) {
            String[] part = crate.split(" ");
            if (part.length != 4) continue;
            BlockPos pos;
            try {
                pos = new BlockPos(Integer.parseInt(part[1]), Integer.parseInt(part[2]), Integer.parseInt(part[3]));
            } catch (NumberFormatException bad) {
                continue;
            }
            ServerLevel level = null;
            for (ServerLevel l : server.getAllLevels()) {
                if (l.dimension().identifier().toString().equals(part[0])) {
                    level = l;
                    break;
                }
            }
            if (level == null || !level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) continue;
            double x = pos.getX() + 0.5, y = pos.getY() + 0.5, z = pos.getZ() + 0.5;
            boolean near = false;
            for (ServerPlayer p : level.players()) {
                if (!p.isSpectator() && p.distanceToSqr(x, y, z) <= SPARKLE_RANGE * SPARKLE_RANGE) {
                    near = true;
                    break;
                }
            }
            if (!near) continue;
            for (int i = 0; i < 4; i++) {
                double a = turn + i * (Math.PI / 2);
                level.sendParticles(ParticleTypes.ENCHANT, x + Math.cos(a) * 0.8, y + 0.4, z + Math.sin(a) * 0.8,
                        1, 0.05, 0.1, 0.05, 0.0);
            }
            level.sendParticles(ParticleTypes.HAPPY_VILLAGER, x, y + 0.7, z, 2, 0.35, 0.2, 0.35, 0.0);
            lit.add(pos);
        }
        return lit;
    }

    // ---- /vote and the reminder ----

    void tick(MinecraftServer server) {
        sparkle(server, server.getTickCount());
        int minutes = config.remindMinutes;
        if (!config.enabled || minutes <= 0 || shownSites().isEmpty()) return;
        if (++ticks % (minutes * 1200L) != 0) return;
        long now = System.currentTimeMillis();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            Component line = reminder(VoteBook.uuidKey(p.getUUID()), now);
            if (line != null) p.sendSystemMessage(line);
        }
    }

    /** The reminder line for this player's record, or null when there is no site they can vote on right now. */
    Component reminder(String who, long now) {
        List<Site> sites = shownSites();
        Site next = null;
        for (Site site : sites) {
            if (book.waitLeft(who, site.name, now) == 0) {
                next = site;
                break;
            }
        }
        if (next == null) return null;
        int done = book.doneToday(who, shownNames(), now);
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
        ServerPlayer player = source.getPlayer();
        String who = player != null ? VoteBook.uuidKey(player.getUUID()) : VoteBook.nameKey(source.getTextName());
        long now = System.currentTimeMillis();
        List<Site> sites = shownSites();
        if (sites.isEmpty()) {
            source.sendSuccess(() -> Messages.body("No vote sites yet."), false);
            return 1;
        }
        int done = book.doneToday(who, shownNames(), now);
        source.sendSuccess(() -> Messages.title("Vote for The Lost Realm  " + done + "/" + sites.size() + " today"), false);
        for (Site site : sites) {
            long wait = book.waitLeft(who, site.name, now);
            MutableComponent line = Component.literal(" " + site.name + "  ").withStyle(ChatFormatting.WHITE);
            if (wait > 0) {
                line.append(Component.literal("Voted. Again in " + clock(wait)).withStyle(ChatFormatting.GREEN));
            } else {
                line.append(link(site.url, site.url, false));
            }
            source.sendSuccess(() -> line, false);
        }
        long valor = config.valorPerVote;
        String each = "1 Vote Key" + (valor > 0 ? " and " + valor + " Valor" : "");
        source.sendSuccess(() -> Messages.body(sites.size() > 1
                ? each + " a site a day, plus 1 key for all " + sites.size() + " in one UTC day. Open keys at the Vote Crate at spawn."
                : each + " a day. Open keys at the Vote Crate at spawn."), false);
        return 1;
    }

    static String clock(long ms) {
        long minutes = Math.max(1, ms / 60000);
        return minutes >= 60 ? (minutes / 60) + "h " + (minutes % 60) + "m" : minutes + "m";
    }

    private int crate(CommandContext<CommandSourceStack> ctx, boolean add) {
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
        String player = StringArgumentType.getString(ctx, "player");
        boolean counted = vote(new VoteProtocol.Vote(service, player, "127.0.0.1", String.valueOf(System.currentTimeMillis())),
                System.currentTimeMillis());
        ctx.getSource().sendSuccess(() -> counted ? Messages.good("Test vote for " + player + " on " + service + " counted.")
                : Messages.bad("Not counted: " + service + " is not a listed service, or " + player
                + " voted there in the last 24 hours."), true);
        return counted ? 1 : 0;
    }

    private int status(CommandContext<CommandSourceStack> ctx) {
        Config c = config;
        VoteListener l = listener;
        ctx.getSource().sendSuccess(() -> Messages.body((c.enabled ? "On" : "Off") + ", " + c.host + ":" + c.port
                + (l != null ? " (listening)" : " (not listening)") + ". Keys: config/chartercurrency/vote/"), false);
        return 1;
    }
}
