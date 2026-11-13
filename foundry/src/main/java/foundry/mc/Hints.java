package foundry.mc;

import foundry.core.HintBook;
import foundry.core.Ident;
import foundry.core.ItemDef;
import foundry.core.Primer;
import foundry.core.RaceTraits;
import foundry.core.RecipeDef;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.Filterable;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.level.block.entity.LecternBlockEntity;

/**
 * The race hints and the Primer book (docs/2026-11-04-race-hints-and-primer.md). A hint is one action bar line the first
 * time a player is in the situation a mechanic applies: a Fairy falling and not gliding, a Human sprinting who has never
 * slid, a Merfolk under water, the first sense find, a starter ingredient in hand with no race weapon ever held. Doing
 * the thing marks it learned (the abilities call {@link #learn}), and the rules in {@link HintBook} keep it to one line a
 * minute, three shows at most, never in a fight and never over the ability bar.
 *
 * <p>The Primer is a written book handed to a player the first time they are seen with a race: page one reads at once,
 * the stride, sense and blade pages say "not yet written" until the matching hint is learned, and then the book is
 * rebuilt in the player's hands with a page turn sound. A lectern holding a book with the custom data
 * {@value #LECTERN_TAG} (Charter places one in each keep hall) hands a player their own copy back. Marks live in
 * {@code config/foundry/hints.json}; the races' words in {@code config/foundry/primer.json}.
 */
public final class Hints {
    static final String FILE = "hints.json";
    static final String PRIMER_FILE = "primer.json";
    /**
     * {@code config/foundry/primer_switch.json}, {@code {"enabled": true}}: the Primer books are handed out and kept up to
     * date. Off when the file is missing (owner, 2026-11-13: "Now that I have webpages with information, I don't need
     * primers"). Read every 5 s, so a change applies without a restart. Off, no Primer is handed over, rewritten or
     * handed back by a lectern; each player is told once where their race is written up instead. Hints and their marks
     * keep working either way, so turning it back on later gives every page a player earned.
     */
    static final String SWITCH_FILE = "primer_switch.json";
    /** The one line a player gets in place of the Primer. */
    public static final String GUIDE = "https://kof-guide.pages.dev/races/";
    /** The mark for that line having been sent. */
    public static final String GUIDE_TOLD = "race_guide_told";
    private static volatile boolean primersOn;
    private static long switchStamp = Long.MIN_VALUE;
    /** Per player overrides of the switch, for tests that run side by side. */
    private static final Map<UUID, Boolean> OVERRIDE = new java.util.concurrent.ConcurrentHashMap<>();
    /** The custom data key on a player's Primer: its value is the race node. */
    public static final String TAG = "foundry_primer";
    /** The custom data key on a lectern's book that hands Primers out: its value is the race node, for the record. */
    public static final String LECTERN_TAG = "foundry_primer_lectern";
    /** Ticks on the ground sprinting before the slide or leap hint. */
    static final int SPRINT_TICKS = 60;
    /** Ticks with the eyes under water before the swim dash hint. */
    static final int UNDER_TICKS = 20;
    /** Ticks of gliding that count as having learned the glide. */
    static final int GLIDE_TICKS = 40;
    /** Blocks fallen, not gliding, before the glide hint. */
    static final double FALL = 4;
    /** Ticks after a hit in which no hint shows. */
    static final int COMBAT_TICKS = 60;
    /** How worn a rank 1 weapon is before the upgrade hint (a share of its durability). */
    static final double WORN = 0.8;
    static final String NOTHING_YET = "The Primer has nothing to say to you yet.";
    private static final net.minecraft.core.Holder<net.minecraft.sounds.SoundEvent> PAGE_TURN =
            net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT.wrapAsHolder(SoundEvents.BOOK_PAGE_TURN);

    private static final Map<UUID, HintBook> BOOKS = new HashMap<>();
    private static boolean loaded;
    private static Map<String, Primer.Race> races = Primer.defaults();
    private static long primerStamp = Long.MIN_VALUE;
    private static MinecraftServer server;

    /** What this tick knows about a player: the counters the triggers read. */
    private static final class Watch {
        String node;
        int sprint;
        int under;
        int glide;
        long hurtAt = Long.MIN_VALUE;
    }

    private static final Map<UUID, Watch> WATCH = new HashMap<>();

    private Hints() {}

    static void register() {
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (level.isClientSide() || hand != InteractionHand.MAIN_HAND || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
            if (!(level.getBlockEntity(hit.getBlockPos()) instanceof LecternBlockEntity lectern) || !lectern.hasBook()) return InteractionResult.PASS;
            if (!customData(lectern.getBook()).copyTag().contains(LECTERN_TAG)) return InteractionResult.PASS;
            String node = RaceTraitsRuntime.nodeOf(sp.getUUID());
            if (node == null) {
                sp.sendSystemMessage(Component.literal(NOTHING_YET), true);
                return InteractionResult.SUCCESS;
            }
            if (!primersOn(sp)) {
                sp.sendSystemMessage(guideLine());
                return InteractionResult.SUCCESS;
            }
            give(sp, node);
            AbilityBar.play(sp, PAGE_TURN, 1.0f, 1.0f);
            return InteractionResult.SUCCESS;
        });
    }

    // ---- tick ----

    static void tick(MinecraftServer s) {
        server = s;
        long now = s.getTickCount();
        if (now % 100 == 0) {
            reloadPrimer();
            reloadSwitch();
        }
        for (ServerPlayer player : s.getPlayerList().getPlayers()) tickPlayer(player, now);
        WATCH.keySet().removeIf(id -> s.getPlayerList().getPlayer(id) == null);
    }

    /**
     * One player's tick: the counters, what they have learned by doing, and (every fifth tick) the triggers. Public so
     * a test can drive it for a mock player the server does not tick.
     */
    public static void tickPlayer(ServerPlayer player, long now) {
        {
            UUID id = player.getUUID();
            String node = RaceTraitsRuntime.nodeOf(id);
            Watch w = WATCH.computeIfAbsent(id, k -> new Watch());
            if (node == null) {
                w.node = null;
                return;
            }
            HintBook book = book(id);
            if (!node.equals(w.node)) {
                if (w.node != null) {
                    book.raceChanged();
                    save();
                }
                w.node = node;
            }
            if (!player.isAlive() || player.isSpectator()) return;
            if (primersOn(player)) {
                if (!book.learned(HintBook.PRIMER_GIVEN)) {
                    give(player, node);
                    learn(player, HintBook.PRIMER_GIVEN);
                }
            } else if (book.learn(GUIDE_TOLD)) {
                player.sendSystemMessage(guideLine());
                save();
            }
            boolean ground = player.onGround() && !player.isInWater();
            w.sprint = ground && player.isSprinting() ? w.sprint + 1 : 0;
            w.under = player.isUnderWater() ? w.under + 1 : 0;
            w.glide = player.isFallFlying() ? w.glide + 1 : 0;
            if (w.glide >= GLIDE_TICKS) learn(player, HintBook.GLIDE);
            var pointed = RaceTraitsRuntime.pointed(id);
            if (pointed != null && pointed.distToCenterSqr(player.position()) <= 9) learn(player, HintBook.SENSE);
            if (now % 20 == 0) {
                int rank = bestRank(player, node);
                if (rank >= 1) learn(player, HintBook.FIRST_BLADE);
                if (rank >= 2) learn(player, HintBook.RANK_TWO);
            }
            if (now % 5 != 0) return;
            boolean busy = busy(player, w, now);
            RaceTraits.Trait trait = RaceTraitsRuntime.of(id);
            if (trait.flight() != null) {
                double fall = player.fallDistance;
                if (fall >= FALL && !player.isFallFlying() && !ground) show(player, HintBook.GLIDE, now, busy);
                if (w.sprint >= SPRINT_TICKS) show(player, HintBook.LEAP, now, busy);
            }
            if (trait.slide() != null && w.sprint >= SPRINT_TICKS) show(player, HintBook.SLIDE, now, busy);
            if (SwimDash.cooldownOf(id) > 0 && w.under >= UNDER_TICKS) show(player, HintBook.SWIM_DASH, now, busy);
            ItemStack hand = player.getMainHandItem();
            ItemDef def = Gate.defOf(hand);
            if (def != null && def.handheld() && node.equals(def.requirePermission())) {
                if (parries(def)) show(player, HintBook.OATHBLADE, now, busy);
                if (rank(def) == 1 && hand.isDamageableItem() && hand.getMaxDamage() > 0
                        && hand.getDamageValue() >= hand.getMaxDamage() * WORN) {
                    show(player, HintBook.RANK_TWO, now, busy);
                }
            } else if (def == null && !hand.isEmpty() && !book.learned(HintBook.FIRST_BLADE) && starterIngredient(hand, node)) {
                show(player, HintBook.FIRST_BLADE, now, busy);
            }
        }
    }

    /** A fight, an open screen, a cast, a held item or the ability bar speaking: the hint yields. */
    private static boolean busy(ServerPlayer player, Watch w, long now) {
        return (w.hurtAt != Long.MIN_VALUE && now - w.hurtAt < COMBAT_TICKS) || player.containerMenu != player.inventoryMenu || Charging.casting(player.getUUID())
                || player.isUsingItem() || AbilityBar.busy(player.getUUID(), now);
    }

    /** A hit from anything: no hint for a moment. Public so a test can drive it. */
    public static void hurt(ServerPlayer player) {
        WATCH.computeIfAbsent(player.getUUID(), k -> new Watch()).hurtAt = player.level().getServer().getTickCount();
    }

    /** True while a hint owns this player's action bar, so the sense and the ability bar's idle line wait. */
    public static boolean holding(UUID player, long now) {
        HintBook book = BOOKS.get(player);
        return book != null && book.holding(now);
    }

    /** The sense found something: the first time, say what the dust means. */
    static void sensed(ServerPlayer player, RaceTraits.Sense sense) {
        UUID id = player.getUUID();
        String node = RaceTraitsRuntime.nodeOf(id);
        if (node == null || book(id).learned(HintBook.SENSE)) return;
        Watch w = WATCH.computeIfAbsent(id, k -> new Watch());
        long now = player.level().getServer().getTickCount();
        show(player, HintBook.SENSE, HintBook.senseLine(sense.name(), race(node).people()), now, busy(player, w, now));
    }

    private static void show(ServerPlayer player, String hint, long now, boolean busy) {
        String line = hint.equals(HintBook.FIRST_BLADE) && !primersOn(player) ? HintBook.FIRST_BLADE_NO_PRIMER : HintBook.LINES.get(hint);
        show(player, hint, line, now, busy);
    }

    private static void show(ServerPlayer player, String hint, String line, long now, boolean busy) {
        if (line == null || !book(player.getUUID()).show(hint, now, busy)) return;
        player.sendSystemMessage(Component.literal(line).withStyle(ChatFormatting.GOLD), true);
        save();
    }

    // ---- learning ----

    /** The player did the thing: the hint never shows again, and the Primer page it earns is written. */
    public static void learn(ServerPlayer player, String hint) {
        HintBook book = book(player.getUUID());
        if (!book.learn(hint)) return;
        boolean page = HintBook.MOVEMENT.contains(hint) ? book.learn(HintBook.STRIDE)
                : hint.equals(HintBook.STRIDE) || hint.equals(HintBook.SENSE) || hint.equals(HintBook.FIRST_BLADE);
        save();
        if (page && primersOn(player)) rebuild(player, true);
    }

    /** As {@link #learn(ServerPlayer, String)} for a player known by id; nothing happens while they are offline. */
    public static void learn(UUID player, String hint) {
        ServerPlayer sp = server == null ? null : server.getPlayerList().getPlayer(player);
        if (sp != null) learn(sp, hint);
    }

    /** True once this player has learned the hint (for tests). */
    public static boolean learned(UUID player, String hint) {
        return book(player).learned(hint);
    }

    // ---- weapons ----

    /** The rank in a race weapon's id ({@code kingdoms:azrak_pick_2} is 2), or 0. */
    static int rank(ItemDef def) {
        String path = def.id().toString();
        int us = path.lastIndexOf('_');
        if (us < 0 || us == path.length() - 1) return 0;
        try {
            return Integer.parseInt(path.substring(us + 1));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static boolean parries(ItemDef def) {
        for (var m : def.mechanics()) for (var a : m.actions()) if (a.type().equals("parry")) return true;
        return false;
    }

    /** The highest rank of this race's weapon anywhere in the player's inventory, 0 for none. */
    static int bestRank(ServerPlayer player, String node) {
        int best = 0;
        var inv = player.getInventory();
        for (int slot = 0; slot < inv.getContainerSize(); slot++) {
            ItemDef def = Gate.defOf(inv.getItem(slot));
            if (def != null && def.handheld() && node.equals(def.requirePermission())) best = Math.max(best, rank(def));
        }
        return best;
    }

    /** This race's rank 1 recipe (the one its node unlocks whose result is rank 1), or null. */
    static RecipeDef starterRecipe(String node) {
        for (RecipeDef r : FoundryMod.loaded().recipes().values()) {
            if (!node.equals(r.unlockPermission())) continue;
            ItemDef result = FoundryMod.loaded().items().get(r.result());
            if (result != null && rank(result) == 1) return r;
        }
        return null;
    }

    /** The recipe's ingredients as item ids, one per use, in reading order. */
    static List<String> ingredients(RecipeDef r) {
        if (!r.shaped()) return r.ingredients();
        List<String> out = new ArrayList<>();
        for (String row : r.pattern()) {
            for (char c : row.toCharArray()) {
                String id = r.key().get(String.valueOf(c));
                if (id != null) out.add(id);
            }
        }
        return out;
    }

    private static boolean starterIngredient(ItemStack stack, String node) {
        RecipeDef r = starterRecipe(node);
        if (r == null) return false;
        String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        return ingredients(r).contains(id);
    }

    // ---- the Primer ----

    private static Primer.Race race(String node) {
        Primer.Race r = races.get(node);
        if (r != null) return r;
        String name = node.substring(node.indexOf(':') + 1).replace('_', ' ');
        return new Primer.Race(node, name + " folk", name, "", "", true, "", Primer.PROMISE);
    }

    /** This player's Primer as it stands: page one, and each earned page written. */
    public static ItemStack build(ServerPlayer player, String node) {
        Primer.Race race = race(node);
        RaceTraits.Trait trait = RaceTraitsRuntime.traits().of(node);
        RaceTraits.Sense sense = trait.sense();
        String senseName = sense == null ? "" : sense.name();
        String sensePage = sense == null ? null : Primer.sensePage(race, sense.name(), sense.radius());
        String bladePage = null;
        RecipeDef starter = starterRecipe(node);
        if (starter != null) {
            ItemDef result = FoundryMod.loaded().items().get(starter.result());
            bladePage = Primer.bladePage(result.displayName(), ingredients(starter), starter.shaped());
        }
        HintBook book = book(player.getUUID());
        List<String> pages = Primer.pages(race, senseName, book.learned(HintBook.STRIDE), book.learned(HintBook.SENSE),
                book.learned(HintBook.FIRST_BLADE), sensePage, bladePage);
        ItemStack stack = new ItemStack(Items.WRITTEN_BOOK);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putString(TAG, node));
        List<Filterable<Component>> body = new ArrayList<>();
        for (String p : pages) body.add(Filterable.passThrough(Component.literal(p)));
        String title = Primer.title(race);
        stack.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(Filterable.passThrough(title), race.kingdom(), 0, body, true));
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(title).withStyle(ChatFormatting.GOLD).withStyle(s -> s.withItalic(false)));
        return stack;
    }

    /** The book a lectern holds to hand Primers out; Charter places one, an operator can too. */
    public static ItemStack lecternBook(String node) {
        Primer.Race race = race(node);
        ItemStack stack = new ItemStack(Items.WRITTEN_BOOK);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putString(LECTERN_TAG, node));
        String title = Primer.title(race);
        List<Filterable<Component>> body = List.of(Filterable.passThrough(Component.literal(
                "Right click the lectern and your own " + title + " is handed back, every earned page written.")));
        stack.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(Filterable.passThrough(title), race.kingdom(), 0, body, true));
        return stack;
    }

    private static CustomData customData(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? CustomData.EMPTY : data;
    }

    /** True for a player's Primer. */
    public static boolean isPrimer(ItemStack stack) {
        return !stack.isEmpty() && customData(stack).copyTag().contains(TAG);
    }

    /** Hands the player their Primer: the copy they carry is rebuilt in place, else a fresh one goes in the hotbar. */
    public static void give(ServerPlayer player, String node) {
        if (rebuild(player, false)) return;
        ItemStack stack = build(player, node);
        var inv = player.getInventory();
        int slot = inv.getFreeSlot();
        if (slot >= 0 && slot < 9) inv.setItem(slot, stack);
        else if (!inv.add(stack)) player.spawnAtLocation(player.level(), stack);
    }

    /**
     * Rewrites every Primer this player carries (inventory and ender chest) from their marks; true when one was found.
     * With {@code announce}, a page turn sounds for that player alone and the action bar says a page was written.
     */
    public static boolean rebuild(ServerPlayer player, boolean announce) {
        String node = RaceTraitsRuntime.nodeOf(player.getUUID());
        if (node == null) return false;
        ItemStack fresh = build(player, node);
        boolean found = false;
        var inv = player.getInventory();
        for (int slot = 0; slot < inv.getContainerSize(); slot++) {
            if (isPrimer(inv.getItem(slot))) {
                inv.setItem(slot, fresh.copy());
                found = true;
            }
        }
        var ender = player.getEnderChestInventory();
        for (int slot = 0; slot < ender.getContainerSize(); slot++) {
            if (isPrimer(ender.getItem(slot))) {
                ender.setItem(slot, fresh.copy());
                found = true;
            }
        }
        if (found && announce) {
            AbilityBar.play(player, PAGE_TURN, 1.0f, 1.1f);
            player.sendSystemMessage(Component.literal(Primer.NEW_PAGE).withStyle(ChatFormatting.GOLD), true);
        }
        return found;
    }

    // ---- marks and files ----

    /** This player's marks, loading the file on first use. */
    public static HintBook book(UUID player) {
        load();
        return BOOKS.computeIfAbsent(player, k -> new HintBook());
    }

    /** "glide: shown 2" lines for an operator. */
    public static List<String> describe(UUID player) {
        List<String> out = new ArrayList<>();
        for (var e : book(player).marks().entrySet()) {
            out.add(e.getKey() + ": " + (e.getValue().learned() ? "learned" : "shown " + e.getValue().shown()));
        }
        if (out.isEmpty()) out.add("no marks yet");
        return out;
    }

    /** Forgets one hint, or all of them with a null id, and rewrites the Primer to match. */
    public static void reset(ServerPlayer player, String hint) {
        book(player.getUUID()).reset(hint);
        save();
        if (primersOn(player)) rebuild(player, false);
    }

    private static Path file() {
        return FoundryMod.contentRoot().resolveSibling(FILE);
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        try {
            Path f = file();
            if (Files.isRegularFile(f)) BOOKS.putAll(HintBook.parse(Files.readString(f)));
        } catch (IOException e) {
            FoundryMod.LOG.warn("Foundry: could not read {}: {}", FILE, e.toString());
        }
    }

    private static void save() {
        try {
            Files.createDirectories(file().getParent());
            Files.writeString(file(), HintBook.json(new LinkedHashMap<>(BOOKS)));
        } catch (IOException e) {
            FoundryMod.LOG.warn("Foundry: could not save {}: {}", FILE, e.toString());
        }
    }

    private static void reloadPrimer() {
        Path path = FoundryMod.contentRoot().resolveSibling(PRIMER_FILE);
        long stamp;
        try {
            stamp = Files.isRegularFile(path) ? Files.getLastModifiedTime(path).toMillis() : -1L;
        } catch (IOException e) {
            return;
        }
        if (stamp == primerStamp) return;
        primerStamp = stamp;
        if (stamp < 0) {
            races = Primer.defaults();
            return;
        }
        try {
            var parsed = Primer.parse(Files.readString(path));
            parsed.problems().forEach(p -> FoundryMod.LOG.warn("Foundry: {}", p));
            races = parsed.races();
            FoundryMod.LOG.info("Foundry: primer words reloaded from {}", path.getFileName());
        } catch (IOException e) {
            FoundryMod.LOG.warn("Foundry: could not read {}: {}", path.getFileName(), e.toString());
        }
    }

    /** True when Primers are handed out and kept up to date for this player (the switch, or a test's override). */
    public static boolean primersOn(ServerPlayer player) {
        Boolean o = OVERRIDE.get(player.getUUID());
        return o != null ? o : primersOn;
    }

    /** Sets the switch for one player only, or clears that with null (for tests). */
    public static void overrideForTest(UUID player, Boolean on) {
        if (on == null) OVERRIDE.remove(player);
        else OVERRIDE.put(player, on);
    }

    /** "Your race, its powers and its weapons: <link>", the link clickable on Java and readable on Bedrock. */
    public static Component guideLine() {
        return Component.literal("Your race, its powers and its weapons: ").withStyle(ChatFormatting.GOLD)
                .append(Component.literal(GUIDE).withStyle(s -> s.withColor(ChatFormatting.AQUA).withUnderlined(true)
                        .withClickEvent(new net.minecraft.network.chat.ClickEvent.OpenUrl(java.net.URI.create(GUIDE)))));
    }

    private static void reloadSwitch() {
        Path path = FoundryMod.contentRoot().resolveSibling(SWITCH_FILE);
        long stamp;
        try {
            stamp = Files.isRegularFile(path) ? Files.getLastModifiedTime(path).toMillis() : -1L;
        } catch (IOException e) {
            return;
        }
        if (stamp == switchStamp) return;
        switchStamp = stamp;
        boolean on = false;
        if (stamp >= 0) {
            try {
                var o = com.google.gson.JsonParser.parseString(Files.readString(path)).getAsJsonObject();
                on = o.has("enabled") && o.get("enabled").getAsBoolean();
            } catch (Exception e) {
                FoundryMod.LOG.warn("Foundry: {} unreadable, Primers stay off: {}", SWITCH_FILE, e.toString());
            }
        }
        if (on != primersOn) FoundryMod.LOG.info("Foundry: Primers are {}", on ? "on" : "off");
        primersOn = on;
    }

    /** The races' words now in force (for tests). */
    public static Map<String, Primer.Race> races() {
        return races;
    }

    static void forget(UUID player) {
        WATCH.remove(player);
    }

    static void clear() {
        WATCH.clear();
        BOOKS.clear();
        loaded = false;
        primerStamp = Long.MIN_VALUE;
        switchStamp = Long.MIN_VALUE;
        primersOn = false;
        races = Primer.defaults();
        server = null;
    }
}
