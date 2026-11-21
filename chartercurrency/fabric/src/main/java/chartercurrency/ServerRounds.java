package chartercurrency;

import chartercurrency.core.Rounds;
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
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;
import net.minecraft.world.clock.ClockTimeMarkers;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server rounds (owner, 2026-11-14): bought in the Valor shop, a round gives everyone online its effect for a while
 * and names the buyer. Different rounds run side by side; one still running cannot be bought again (the command
 * returns 0, so the shop hands the Valor back). Rounds never reach a player inside a dungeon: the test is the
 * player's dimension, listed in {@code rounds.json} {@code dungeonDimensions} (Wild Dungeons' {@code
 * pocketdungeons:void}, where every dungeon, Hollow and maze is built). The effect comes back when they leave.
 *
 * <p>Everything is server side, so Bedrock gets it through Geyser: potion effects, a boss bar, chat, item drops and
 * XP orbs. Scholar's (double XP) is two mixins that ask {@link #xpScale}; Harvest is a block break handler.
 */
final class ServerRounds {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    /** Effects are given 20 seconds at a time and topped up, so milk or death never takes them for long. */
    private static final int EFFECT_TICKS = 400;
    private static final int TOP_UP_BELOW = 300;
    static final String DUNGEON_LINE = "Rounds don't reach dungeons. Yours when you leave.";

    private final Services s;
    private final Path dir;
    final Rounds rounds;
    private final Runnable flush;
    private final Map<String, ServerBossEvent> bars = new HashMap<>();
    /** Who was inside a dungeon at the last tick, for the line on the way in and out. */
    private final Set<UUID> inside = new HashSet<>();

    ServerRounds(Services services, Path dir, Rounds rounds, Runnable flush) {
        this.s = services;
        this.dir = dir;
        this.rounds = rounds;
        this.flush = flush == null ? () -> { } : flush;
    }

    // ---- config ----

    /** Reads {@code rounds.json}, writing the defaults when it is missing. A broken file closes every round. */
    static Rounds.Settings load(Path dir) {
        return load(dir, false);
    }

    /** As {@link #load}, but a file that cannot be read throws instead of closing every round. For a live reload. */
    static Rounds.Settings read(Path dir) {
        return load(dir, true);
    }

    private static Rounds.Settings load(Path dir, boolean strict) {
        Path file = dir.resolve("rounds.json");
        Rounds.Settings d = Rounds.Settings.defaults();
        if (!Files.exists(file)) {
            write(file, d);
            return d;
        }
        try {
            JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            List<String> dims = new ArrayList<>();
            if (root.has("dungeonDimensions")) {
                for (JsonElement e : root.getAsJsonArray("dungeonDimensions")) dims.add(e.getAsString());
            } else {
                dims.addAll(d.dungeonDimensions());
            }
            Map<String, Rounds.Kind> byKey = new HashMap<>();
            if (root.has("rounds")) {
                for (JsonElement e : root.getAsJsonArray("rounds")) {
                    JsonObject o = e.getAsJsonObject();
                    String key = o.get("key").getAsString();
                    Rounds.Kind def = d.kind(key);
                    if (def == null) {
                        CharterCurrencyMod.LOG.warn("rounds.json: \"{}\" is not a round, left out", key);
                        continue;
                    }
                    byKey.put(key, new Rounds.Kind(key,
                            o.has("name") ? o.get("name").getAsString() : def.name(),
                            o.has("effect") ? o.get("effect").getAsString() : def.effect(),
                            o.has("minutes") ? o.get("minutes").getAsInt() : def.minutes(),
                            !o.has("enabled") || o.get("enabled").getAsBoolean()));
                }
            }
            List<Rounds.Kind> kinds = new ArrayList<>();
            // A round the file leaves out keeps its default.
            for (String key : Rounds.KEYS) kinds.add(byKey.getOrDefault(key, d.kind(key)));
            int looting = root.has("lootingBonus") ? root.get("lootingBonus").getAsInt() : d.lootingBonus();
            // fortuneLevel is the 2026-11-17 name, still read so an older file needs no edit.
            int fortune = root.has("fortuneBonus") ? root.get("fortuneBonus").getAsInt()
                    : root.has("fortuneLevel") ? root.get("fortuneLevel").getAsInt() : d.fortuneBonus();
            return new Rounds.Settings(kinds, dims, looting, fortune, happyHour(root, d.happyHour()));
        } catch (Exception e) {
            if (strict) throw new IllegalStateException(e.getMessage() == null ? e.toString() : e.getMessage(), e);
            CharterCurrencyMod.LOG.error("rounds.json is broken, so every round is closed until it is fixed and "
                    + "reloaded: {}", e.toString());
            List<Rounds.Kind> closed = new ArrayList<>();
            for (Rounds.Kind k : d.kinds()) {
                closed.add(new Rounds.Kind(k.key(), k.name(), k.effect(), k.minutes(), false));
            }
            return new Rounds.Settings(closed, d.dungeonDimensions());
        }
    }

    /** rounds.json {@code happyHour}; a field the file leaves out keeps its default. */
    private static Rounds.HappyHour happyHour(JsonObject root, Rounds.HappyHour d) {
        if (!root.has("happyHour")) return d;
        JsonObject o = root.getAsJsonObject("happyHour");
        List<String> mix = new ArrayList<>();
        if (o.has("mix")) {
            for (JsonElement e : o.getAsJsonArray("mix")) {
                String key = e.getAsString();
                if (!Rounds.KEYS.contains(key) || "happy".equals(key)) {
                    CharterCurrencyMod.LOG.warn("rounds.json: happyHour mix \"{}\" is not a round, left out", key);
                } else {
                    mix.add(key);
                }
            }
        } else {
            mix.addAll(d.mix());
        }
        // windows: [{fromHour, toHour}, ...]; without it the older single fromHour and toHour still read.
        List<Rounds.Window> windows = new ArrayList<>();
        Rounds.Window first = d.windows().isEmpty() ? new Rounds.Window(18, 23) : d.windows().get(0);
        if (o.has("windows")) {
            for (JsonElement e : o.getAsJsonArray("windows")) {
                JsonObject w = e.getAsJsonObject();
                windows.add(new Rounds.Window(w.has("fromHour") ? w.get("fromHour").getAsInt() : first.fromHour(),
                        w.has("toHour") ? w.get("toHour").getAsInt() : first.toHour()));
            }
        } else if (o.has("fromHour") || o.has("toHour")) {
            windows.add(new Rounds.Window(o.has("fromHour") ? o.get("fromHour").getAsInt() : first.fromHour(),
                    o.has("toHour") ? o.get("toHour").getAsInt() : first.toHour()));
        } else {
            windows.addAll(d.windows());
        }
        Rounds.HappyHour h = new Rounds.HappyHour(mix, windows,
                o.has("minPlayers") ? o.get("minPlayers").getAsInt() : d.minPlayers(),
                o.has("maxPlayers") ? o.get("maxPlayers").getAsInt() : d.maxPlayers(),
                o.has("quietMinutes") ? o.get("quietMinutes").getAsInt() : d.quietMinutes());
        for (String pair : h.overlaps()) {
            CharterCurrencyMod.LOG.warn("rounds.json: happyHour windows {} share hours; they still never run at once", pair);
        }
        return h;
    }

    private static void write(Path file, Rounds.Settings d) {
        JsonObject root = new JsonObject();
        JsonArray dims = new JsonArray();
        d.dungeonDimensions().forEach(dims::add);
        root.add("dungeonDimensions", dims);
        root.addProperty("lootingBonus", d.lootingBonus());
        root.addProperty("fortuneBonus", d.fortuneBonus());
        JsonObject happy = new JsonObject();
        JsonArray mix = new JsonArray();
        d.happyHour().mix().forEach(mix::add);
        happy.add("mix", mix);
        JsonArray windows = new JsonArray();
        for (Rounds.Window w : d.happyHour().windows()) {
            JsonObject wo = new JsonObject();
            wo.addProperty("fromHour", w.fromHour());
            wo.addProperty("toHour", w.toHour());
            windows.add(wo);
        }
        happy.add("windows", windows);
        happy.addProperty("minPlayers", d.happyHour().minPlayers());
        happy.addProperty("maxPlayers", d.happyHour().maxPlayers());
        happy.addProperty("quietMinutes", d.happyHour().quietMinutes());
        root.add("happyHour", happy);
        JsonArray list = new JsonArray();
        for (Rounds.Kind k : d.kinds()) {
            JsonObject o = new JsonObject();
            o.addProperty("key", k.key());
            o.addProperty("name", k.name());
            o.addProperty("effect", k.effect());
            o.addProperty("minutes", k.minutes());
            o.addProperty("enabled", k.enabled());
            list.add(o);
        }
        root.add("rounds", list);
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(root), StandardCharsets.UTF_8);
        } catch (Exception e) {
            CharterCurrencyMod.LOG.warn("Could not write {}: {}", file, e.toString());
        }
    }

    // ---- what each round does ----

    /** The potion effect a round gives, or null for one that works another way. */
    private static Holder<MobEffect> effect(String key) {
        return switch (key) {
            case "miner" -> MobEffects.HASTE;
            case "angler" -> MobEffects.LUCK;
            case "lantern" -> MobEffects.NIGHT_VISION;
            default -> null;
        };
    }

    /** Haste I (owner), Luck II, Night Vision. */
    private static int amplifier(String key) {
        return "angler".equals(key) ? 1 : 0;
    }

    private static boolean ours(MobEffectInstance i) {
        // Our instances are ambient with no particles; a beacon's are ambient with particles.
        return i != null && i.isAmbient() && !i.isVisible();
    }

    static String dimension(Level level) {
        return level.dimension().identifier().toString();
    }

    boolean inDungeon(ServerPlayer p) {
        return rounds.dungeon(dimension(p.level()));
    }

    /** 2 while Scholar's runs and the level is not a dungeon, else 1. Read by the XP mixins. */
    static int xpScale(Level level) {
        Services c = Services.current;
        if (c == null || c.rounds == null || level == null || level.isClientSide()) return 1;
        ServerRounds r = c.rounds;
        return r.rounds.active("scholar") && !r.rounds.dungeon(dimension(level)) ? 2 : 1;
    }

    /**
     * The Looting a mob's loot table reads for {@code killer} (looter round, 2026-11-17). While the round runs, a
     * player's kill of a mob outside a dungeon loots at the weapon's own level plus {@code lootingBonus}, over the
     * vanilla cap too (owner: Looting III becomes IV). Only entity death loot counts (the context has a damage source): chests, fishing, blocks and a player's
     * own drops never change. Any other enchantment, or no round, is the vanilla level.
     */
    static int looting(Holder<net.minecraft.world.item.enchantment.Enchantment> enchantment,
                       net.minecraft.world.entity.LivingEntity killer, net.minecraft.world.level.storage.loot.LootContext ctx,
                       int vanilla) {
        Services c = Services.current;
        if (c == null || c.rounds == null || ctx == null || !(killer instanceof ServerPlayer)) return vanilla;
        if (!enchantment.is(net.minecraft.world.item.enchantment.Enchantments.LOOTING)) return vanilla;
        ServerRounds r = c.rounds;
        if (!r.rounds.active("looter")) return vanilla;
        if (ctx.getOptional(net.minecraft.world.level.storage.loot.parameters.LootContextParams.DAMAGE_SOURCE) == null) {
            return vanilla;
        }
        var victim = ctx.getOptional(net.minecraft.world.level.storage.loot.parameters.LootContextParams.THIS_ENTITY);
        if (victim == null || victim instanceof net.minecraft.world.entity.player.Player) return vanilla;
        if (r.rounds.dungeon(dimension(ctx.getLevel()))) return vanilla;
        return vanilla + r.rounds.settings().lootingBonus();
    }

    /**
     * The Fortune a block's loot table reads (prospector round, 2026-11-17). While the round runs, a block a player
     * breaks outside a dungeon drops at the tool's own Fortune plus {@code fortuneBonus}, over the vanilla cap too
     * (owner, 2026-11-18: Fortune III becomes IV). Only a
     * player's block break counts (the context has a block and the breaker is a player): explosions, mob drops,
     * chests and fishing never change. A Silk Touch tool still takes the Silk Touch drop, as in vanilla.
     */
    static int fortune(Holder<net.minecraft.world.item.enchantment.Enchantment> enchantment,
                       net.minecraft.world.level.storage.loot.LootContext ctx, int vanilla) {
        Services c = Services.current;
        if (c == null || c.rounds == null || ctx == null) return vanilla;
        if (!enchantment.is(net.minecraft.world.item.enchantment.Enchantments.FORTUNE)) return vanilla;
        ServerRounds r = c.rounds;
        if (!r.rounds.active("prospector")) return vanilla;
        if (ctx.getOptional(net.minecraft.world.level.storage.loot.parameters.LootContextParams.BLOCK_STATE) == null) {
            return vanilla;
        }
        var breaker = ctx.getOptional(net.minecraft.world.level.storage.loot.parameters.LootContextParams.THIS_ENTITY);
        if (!(breaker instanceof ServerPlayer)) return vanilla;
        if (r.rounds.dungeon(dimension(ctx.getLevel()))) return vanilla;
        return vanilla + r.rounds.settings().fortuneBonus();
    }

    void register() {
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, blockEntity) -> {
            if (player instanceof ServerPlayer sp && level instanceof ServerLevel sl) harvest(sp, sl, pos, state, blockEntity);
        });
    }

    /**
     * A fully grown crop a player breaks drops twice while Harvest runs. A break whose drop places a grown crop again (a
     * melon with Silk Touch) is not doubled, since it could be placed and broken over and over; pumpkins are left out
     * the same way.
     */
    boolean harvest(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state, BlockEntity be) {
        if (!rounds.active("harvest") || player.isCreative() || player.isSpectator()) return false;
        if (rounds.dungeon(dimension(level)) || !grown(state)) return false;
        List<net.minecraft.world.item.ItemStack> drops = Block.getDrops(state, level, pos, be, player,
                player.getMainHandItem());
        // A drop that places a grown crop again (a Silk Touch melon) could be broken twice over; seeds place a young one.
        for (net.minecraft.world.item.ItemStack d : drops) {
            if (d.getItem() instanceof net.minecraft.world.item.BlockItem bi && grown(bi.getBlock().defaultBlockState())) {
                return false;
            }
        }
        for (net.minecraft.world.item.ItemStack d : drops) Block.popResource(level, pos, d);
        return true;
    }

    static boolean grown(BlockState state) {
        Block b = state.getBlock();
        if (b instanceof CropBlock crop) return crop.isMaxAge(state);
        if (b instanceof NetherWartBlock) return state.getValue(NetherWartBlock.AGE) >= NetherWartBlock.MAX_AGE;
        if (b instanceof CocoaBlock) return state.getValue(CocoaBlock.AGE) >= CocoaBlock.MAX_AGE;
        return state.is(Blocks.MELON);
    }

    // ---- buying ----

    /** The shop's command. Returns 1 when the round started, 0 (the shop refunds) when it did not. */
    int buy(MinecraftServer server, String key, String buyer) {
        Rounds.Result r = rounds.start(key, buyer);
        ServerPlayer who = server.getPlayerList().getPlayerByName(buyer);
        switch (r.status()) {
            case RUNNING -> {
                if (who != null) who.sendSystemMessage(Messages.bad(r.kind().name() + " is still on: "
                        + Rounds.clock(r.secondsLeft()) + " left."));
                return 0;
            }
            case COVERED -> {
                if (who != null) who.sendSystemMessage(Messages.bad("Happy Hour already has that on. Try again in "
                        + Rounds.clock(r.secondsLeft()) + "."));
                return 0;
            }
            case UNKNOWN, OFF -> {
                if (who != null) who.sendSystemMessage(Messages.bad("That round is closed right now."));
                return 0;
            }
            default -> { }
        }
        flush.run();
        Rounds.Kind k = r.kind();
        announce(server, r, Component.literal(buyer + " bought a round: ").withStyle(ChatFormatting.GRAY));
        return 1;
    }

    /** Happy Hour by the server: everyone hears it start, with no buyer named. */
    void startHappy(MinecraftServer server, Rounds.Result r) {
        flush.run();
        announce(server, r, Component.literal("It's ").withStyle(ChatFormatting.GRAY));
    }

    private void announce(MinecraftServer server, Rounds.Result r, MutableComponent lead) {
        Rounds.Kind k = r.kind();
        String key = k.key();
        if ("skies".equals(key) || ("happy".equals(key) && rounds.settings().happyHour().mix().contains("skies"))) {
            clearSkies(server, k.minutes());
        }
        MutableComponent line = lead.append(Component.literal(k.name()).withStyle(ChatFormatting.GOLD))
                .append(Component.literal(" (" + k.effect() + ", " + Rounds.clock(r.secondsLeft()) + ")")
                        .withStyle(ChatFormatting.YELLOW));
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            p.sendSystemMessage(line);
            if (inDungeon(p)) {
                inside.add(p.getUUID());
                p.sendSystemMessage(Component.literal(DUNGEON_LINE).withStyle(ChatFormatting.GRAY));
            }
        }
        apply(server);
    }

    /** Clear weather for the round's minutes, starting at morning. {@link #holdDay} keeps it day after that. */
    static void clearSkies(MinecraftServer server, int minutes) {
        server.setWeatherParameters(minutes * 60 * 20, 0, false, false);
        ServerLevel overworld = server.overworld();
        overworld.dimensionType().defaultClock().ifPresent(clock ->
                server.clockManager().moveToTimeMarker(clock, ClockTimeMarkers.DAY));
    }

    /** While Rise and Shine runs, the overworld sun holds at noon instead of setting. */
    static void holdDay(MinecraftServer server) {
        server.overworld().dimensionType().defaultClock().ifPresent(clock -> {
            long now = server.clockManager().getInstance(clock).totalTicks();
            long held = Rounds.heldDay(now);
            if (held != now) server.clockManager().setTotalTicks(clock, held);
        });
    }

    // ---- every second ----

    void tick(MinecraftServer server) {
        if (server.getTickCount() % 20 != 0) return;
        List<String> ended = rounds.tick(1);
        for (String key : ended) {
            ServerBossEvent bar = bars.remove(key);
            if (bar != null) bar.removeAllPlayers();
            if ("happy".equals(key)) {
                Component line = Component.literal("Happy Hour's over. Thanks for hanging out.")
                        .withStyle(ChatFormatting.GOLD);
                for (ServerPlayer p : server.getPlayerList().getPlayers()) p.sendSystemMessage(line);
            }
        }
        Rounds.Result happy = rounds.autoHappy(java.time.LocalDateTime.now(java.time.ZoneOffset.UTC),
                server.getPlayerList().getPlayerCount(), 1);
        if (happy != null && happy.started()) startHappy(server, happy);
        if (rounds.active("skies")) holdDay(server);
        apply(server);
    }

    /** Gives every eligible player the running rounds' effects and bars; says the line on the way in and out. */
    void apply(MinecraftServer server) {
        Map<String, Rounds.Running> running = rounds.running();
        for (String key : new ArrayList<>(bars.keySet())) {
            if (!running.containsKey(key)) bars.remove(key).removeAllPlayers();
        }
        Set<UUID> online = new HashSet<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            online.add(p.getUUID());
            boolean dungeon = inDungeon(p);
            boolean was = inside.contains(p.getUUID());
            if (dungeon && !was) {
                inside.add(p.getUUID());
                if (!running.isEmpty()) {
                    for (String key : Rounds.KEYS) {
                        if (!rounds.active(key)) continue;
                        Holder<MobEffect> e = effect(key);
                        if (e != null && ours(p.getEffect(e))) p.removeEffect(e);
                    }
                    p.sendSystemMessage(Component.literal(DUNGEON_LINE).withStyle(ChatFormatting.GRAY));
                }
            } else if (!dungeon && was) {
                inside.remove(p.getUUID());
                for (var e : running.entrySet()) p.sendSystemMessage(onLine(e.getKey(), e.getValue(), "is back"));
            }
            for (var e : running.entrySet()) {
                String key = e.getKey();
                ServerBossEvent bar = bar(key, e.getValue());
                if (dungeon) {
                    bar.removePlayer(p);
                    continue;
                }
                if (!bar.getPlayers().contains(p)) bar.addPlayer(p);
            }
            if (dungeon) continue;
            // Effects by what is on, bought or through Happy Hour's mix, so the same effect never doubles.
            for (String key : Rounds.KEYS) {
                long left = rounds.activeLeft(key);
                if (left <= 0) continue;
                Holder<MobEffect> effect = effect(key);
                if (effect != null) {
                    int amp = amplifier(key);
                    MobEffectInstance now = p.getEffect(effect);
                    if (now == null || (now.getAmplifier() <= amp && now.getDuration() < TOP_UP_BELOW)) {
                        int ticks = (int) Math.min(EFFECT_TICKS, left * 20);
                        p.addEffect(new MobEffectInstance(effect, ticks, amp, true, false, true));
                    }
                }
                if ("feast".equals(key) && p.getFoodData().getFoodLevel() < 20) {
                    // Hunger only, no saturation: a full saturation bar heals about a heart a second in a fight.
                    p.getFoodData().setFoodLevel(20);
                }
            }
        }
        inside.retainAll(online);
        for (ServerBossEvent bar : bars.values()) {
            for (ServerPlayer p : new ArrayList<>(bar.getPlayers())) if (!online.contains(p.getUUID())) bar.removePlayer(p);
        }
    }

    private ServerBossEvent bar(String key, Rounds.Running run) {
        Rounds.Kind k = rounds.settings().kind(key);
        ServerBossEvent bar = bars.computeIfAbsent(key, x -> new ServerBossEvent(UUID.randomUUID(),
                Component.empty(), BossEvent.BossBarColor.YELLOW, BossEvent.BossBarOverlay.PROGRESS));
        String name = k == null ? key : k.name() + " (" + k.effect() + ") " + Rounds.clock(run.secondsLeft);
        bar.setName(Component.literal(name));
        bar.setProgress(run.secondsTotal <= 0 ? 1f
                : Math.max(0f, Math.min(1f, run.secondsLeft / (float) run.secondsTotal)));
        return bar;
    }

    private Component onLine(String key, Rounds.Running run, String verb) {
        Rounds.Kind k = rounds.settings().kind(key);
        String name = k == null ? key : k.name();
        String effect = k == null ? "" : k.effect() + ", ";
        return Component.literal(name).withStyle(ChatFormatting.GOLD)
                .append(Component.literal(" " + verb + ": " + effect + Rounds.clock(run.secondsLeft) + " left.")
                        .withStyle(ChatFormatting.YELLOW));
    }

    /** A player who joins mid round hears what is on. */
    void joined(ServerPlayer p) {
        Map<String, Rounds.Running> running = rounds.running();
        if (running.isEmpty()) return;
        for (var e : running.entrySet()) p.sendSystemMessage(onLine(e.getKey(), e.getValue(), "is on"));
        if (inDungeon(p)) {
            inside.add(p.getUUID());
            p.sendSystemMessage(Component.literal(DUNGEON_LINE).withStyle(ChatFormatting.GRAY));
        }
    }

    void forget() {
        for (ServerBossEvent bar : bars.values()) bar.removeAllPlayers();
        bars.clear();
    }

    // ---- commands ----

    void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("chartercurrency")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("round")
                        .then(Commands.literal("start").then(Commands.argument("round", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(Rounds.KEYS, b))
                                .then(Commands.argument("player", StringArgumentType.word())
                                        .executes(c -> buy(c.getSource().getServer(),
                                                StringArgumentType.getString(c, "round"),
                                                StringArgumentType.getString(c, "player"))))))
                        .then(Commands.literal("list").executes(this::list))
                        .then(Commands.literal("stop").then(Commands.argument("round", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(Rounds.KEYS, b))
                                .executes(this::stop)))
                        .then(Commands.literal("reload").executes(this::reload))));
    }

    private int list(CommandContext<CommandSourceStack> ctx) {
        Map<String, Rounds.Running> running = rounds.running();
        if (running.isEmpty()) {
            ctx.getSource().sendSuccess(() -> Messages.body("No rounds running."), false);
            return 0;
        }
        for (var e : running.entrySet()) {
            Rounds.Kind k = rounds.settings().kind(e.getKey());
            String line = e.getKey() + " (" + (k == null ? "?" : k.name()) + "): " + Rounds.clock(e.getValue().secondsLeft)
                    + " left, bought by " + e.getValue().buyer;
            ctx.getSource().sendSuccess(() -> Messages.body(line), false);
        }
        return running.size();
    }

    private int stop(CommandContext<CommandSourceStack> ctx) {
        String key = StringArgumentType.getString(ctx, "round");
        if (!rounds.stop(key)) {
            ctx.getSource().sendFailure(Messages.bad(key + " is not running."));
            return 0;
        }
        flush.run();
        ServerBossEvent bar = bars.remove(key);
        if (bar != null) bar.removeAllPlayers();
        ctx.getSource().sendSuccess(() -> Messages.good(key + " stopped. No refund."), true);
        return 1;
    }

    private int reload(CommandContext<CommandSourceStack> ctx) {
        try {
            rounds.configure(read(dir));
        } catch (RuntimeException e) {
            ctx.getSource().sendFailure(Messages.bad("rounds.json refused, old settings kept: " + e.getMessage()));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Messages.good("rounds.json reloaded."), true);
        return 1;
    }
}
