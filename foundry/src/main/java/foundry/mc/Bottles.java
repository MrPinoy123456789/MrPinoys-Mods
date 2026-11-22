package foundry.mc;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.WritableBookContent;

/**
 * Message in a Bottle (the Merfolk trinket; redesigned 2026-11-22, owner: "just right click to write into the bottle and
 * drop it in the water to send it off. other players should be able to add it to the chain"). The bottle is built on the
 * Book and Quill, so the game's own writing screen opens, on Java and on Bedrock, with no client mod.
 * <ul>
 *   <li>Write: right click and type a line on page 1. When the screen is saved the line is made plain text with links
 *       taken out, cut to {@value #MAX_CHARS} characters, and kept only if the server's chat filter (ChatGuard,
 *       {@link #chatGuard}) allows it (BottleWriting mixin, {@link #written}). The "Sign" button does nothing.</li>
 *   <li>Send: drop it in water. It sinks, joins the sea, and 10 to 30 minutes later washes up at a random online player
 *       who wrote none of it and did not send it. Dropped on land it is just a dropped item.</li>
 *   <li>The chain: whoever finds a bottle reads its lines (right click, and on the tooltip) and can add a line of their
 *       own before sending it on, up to {@value #MAX_LINES} lines. Readers see the lines unsigned; each line keeps its
 *       writer for staff (/foundry bottle who).</li>
 *   <li>Kept from before (owner: "keep limits"): one bottle at sea per player, {@value #SEND_WAIT_MINUTES} minutes
 *       between sends, {@value #MAX_CHARS} characters a line, at most {@value #MAX_AT_SEA} at sea (the oldest sinks).
 *       The sea is kept over restarts in config/foundry/bottles.json. Bottles sealed or at sea before the redesign read
 *       and arrive as a chain of one line.</li>
 * </ul>
 */
public final class Bottles {
    public static final String ITEM = "kingdoms:message_bottle";
    public static final int MAX_CHARS = 120;
    /** The longest a chain grows (added with the chain, 2026-11-22), so a bottle cannot grow forever. */
    public static final int MAX_LINES = 8;
    public static final int MAX_AT_SEA = 50;
    static final int SEND_WAIT_MINUTES = 10;
    static final long MIN_TRIP_MS = 10 * 60_000L;
    static final long MAX_TRIP_MS = 30 * 60_000L;

    /** A test's own filter in place of ChatGuard: true when a line may be written. Null in play, where ChatGuard decides. */
    public static Predicate<String> filter;
    /** ChatGuard's {@code allowed(String)}, looked up once; null when ChatGuard is not installed. */
    private static java.lang.reflect.Method guard;
    private static boolean guardLooked;
    /** False in tests, so the sea is not written into the example config. */
    public static boolean persist = true;

    /** One line of a chain: what it says, and who wrote it. */
    public record Line(String text, UUID writer, String writerName) {}

    /** A bottle at sea: its lines, who sent it, and when it washes up (epoch ms). */
    public record AtSea(List<Line> chain, UUID thrower, long due) {}

    private static final List<AtSea> SEA = new ArrayList<>();
    private static final Map<UUID, Long> LAST_SEND = new HashMap<>();
    /** Dropped bottles with something in them, watched until they touch water, and who dropped each. */
    private static final Map<UUID, UUID> DROPPED = new HashMap<>();
    /** A bottle washing up is nobody's drop: it lands as an item to be found, never sent on by itself. */
    private static UUID arriving;
    private static boolean loaded;
    /** A test can move the clock (ms added to now). */
    static long clockShift;

    private Bottles() {}

    static long now() {
        return System.currentTimeMillis() + clockShift;
    }

    static void register() {
        // a bottle with something in it, dropped by a player, is watched until it touches water or is picked up
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof ItemEntity item && isBottle(item.getItem()) && !item.getUUID().equals(arriving)
                    && (!chain(item.getItem()).isEmpty() || !draft(item.getItem()).isEmpty())) {
                // the thrower, when the game kept one (it does not for every kind of drop), else the player it fell from
                var by = item.getOwner() instanceof ServerPlayer owner ? owner : level.getNearestPlayer(item, 4);
                if (by instanceof ServerPlayer p && !p.isSpectator()) DROPPED.put(item.getUUID(), p.getUUID());
            }
        });
    }

    // ---- the lines on the item ----

    /** True for a Message in a Bottle. */
    public static boolean isBottle(ItemStack stack) {
        return stack.getItem() instanceof FoundryItem f && ITEM.equals(f.contentId());
    }

    private static CompoundTag data(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
    }

    /** The lines already in a bottle, oldest first. A bottle sealed before the chain reads as one line. */
    public static List<Line> chain(ItemStack stack) {
        CompoundTag tag = data(stack);
        List<Line> out = new ArrayList<>();
        tag.getList("foundry_bottle_chain").ifPresent(list -> {
            for (int i = 0; i < list.size(); i++) {
                list.getCompound(i).ifPresent(c -> c.getString("text").ifPresent(text -> out.add(new Line(text,
                        c.getString("writer").map(UUID::fromString).orElse(new UUID(0, 0)), c.getString("name").orElse("?")))));
            }
        });
        if (out.isEmpty()) {
            tag.getString("foundry_bottle_text").ifPresent(text -> out.add(new Line(text,
                    tag.getString("foundry_bottle_writer").map(UUID::fromString).orElse(new UUID(0, 0)),
                    tag.getString("foundry_bottle_name").orElse("?"))));
        }
        return out;
    }

    /** The line written on page 1 and not yet sent, or empty. */
    public static String draft(ItemStack stack) {
        var book = stack.get(DataComponents.WRITABLE_BOOK_CONTENT);
        if (book == null || book.pages().isEmpty()) return "";
        return book.pages().get(0).raw();
    }

    /** The whole note as one text, for tests and for the old single note callers. */
    public static String note(ItemStack stack) {
        List<Line> lines = chain(stack);
        if (lines.isEmpty()) return null;
        return String.join(" / ", lines.stream().map(Line::text).toList());
    }

    /** The writer of the first line, or null (for tests). */
    public static UUID writer(ItemStack stack) {
        List<Line> lines = chain(stack);
        return lines.isEmpty() ? null : lines.get(0).writer();
    }

    /** Writes the chain (and who wrote the draft) onto the item, with its tooltip. */
    static void store(ItemStack stack, List<Line> lines, UUID draftBy, String draftName) {
        CompoundTag tag = data(stack);
        tag.remove("foundry_bottle_text");
        tag.remove("foundry_bottle_writer");
        tag.remove("foundry_bottle_name");
        ListTag list = new ListTag();
        for (Line l : lines) {
            CompoundTag c = new CompoundTag();
            c.putString("text", l.text());
            c.putString("writer", l.writer().toString());
            c.putString("name", l.writerName());
            list.add(c);
        }
        tag.put("foundry_bottle_chain", list);
        if (draftBy != null) {
            tag.putString("foundry_bottle_draft_by", draftBy.toString());
            tag.putString("foundry_bottle_draft_name", draftName);
        }
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        List<Component> lore = new ArrayList<>();
        for (Line l : lines) lore.add(Component.literal("\"" + l.text() + "\"").withStyle(ChatFormatting.GRAY));
        lore.add(Component.literal(lines.size() >= MAX_LINES ? "Full. Drop it in water to send it on."
                : "Right click: add a line. Drop it in water to send.").withStyle(ChatFormatting.DARK_AQUA));
        stack.set(DataComponents.LORE, new ItemLore(lore));
    }

    /** A bottle holding these lines and no draft (one washing up). */
    static ItemStack sealed(List<Line> lines) {
        ItemStack stack = new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(
                net.minecraft.resources.Identifier.parse(ITEM)));
        stack.set(DataComponents.WRITABLE_BOOK_CONTENT, WritableBookContent.EMPTY);
        store(stack, lines, null, null);
        return stack;
    }

    /** A line as written: plain text, links out, spaces folded, at most {@value #MAX_CHARS} characters. */
    public static String clean(String page) {
        if (page == null) return "";
        String s = page.replaceAll("(?i)\\b(?:https?://|www\\.)\\S*", "")
                .replaceAll("(?i)\\b\\S+\\.(?:com|net|org|gg|io|xyz|me|co|tv|ly)(?:/\\S*)?", "")
                .replace('§', ' ')
                .replaceAll("\\s+", " ").trim();
        return s.length() > MAX_CHARS ? s.substring(0, MAX_CHARS).trim() : s;
    }

    /**
     * The server's chat filter on a line (ChatGuard 292d90e9 on, chatguard.api.ChatGuardApi.allowed, reached by
     * reflection so Foundry needs no dependency). True or false as ChatGuard says; null when ChatGuard is not installed
     * or the call fails, and then nothing is kept.
     */
    static Boolean chatGuard(String text) {
        if (!guardLooked) {
            guardLooked = true;
            try {
                guard = Class.forName("chatguard.api.ChatGuardApi").getMethod("allowed", String.class);
            } catch (ReflectiveOperationException | LinkageError e) {
                guard = null;
            }
        }
        if (guard == null) return null;
        try {
            return (Boolean) guard.invoke(null, text);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            FoundryMod.LOG.warn("Foundry: ChatGuard could not check a bottle line: {}", e.toString());
            return null;
        }
    }

    // ---- writing ----

    /**
     * The writing screen was saved on a bottle (the BottleWriting mixin, after the game wrote page 1 onto it): the line
     * is cleaned and filtered, kept as the draft with its writer, or wiped. Public for tests.
     */
    public static void written(ServerPlayer p, ItemStack bottle) {
        if (!isBottle(bottle)) return;
        List<Line> lines = chain(bottle);
        String text = clean(draft(bottle));
        if (text.isEmpty()) {
            setDraft(bottle, "");
            return;
        }
        if (lines.size() >= MAX_LINES) {
            setDraft(bottle, "");
            tell(p, "This bottle is full. Drop it in water to send it on.");
            return;
        }
        Boolean ok = filter != null ? Boolean.valueOf(filter.test(text)) : chatGuard(text);
        if (ok == null || !ok) {
            setDraft(bottle, "");
            tell(p, ok == null ? "Bottles can't be written right now." : "That can't be sent.");
            return;
        }
        setDraft(bottle, text);
        store(bottle, lines, p.getUUID(), p.getName().getString());
        FoundryMod.LOG.info("Foundry: bottle line by {} ({}): {}", p.getName().getString(), p.getUUID(), text);
        tell(p, "Written. Drop it in water to send it off.");
    }

    private static void setDraft(ItemStack bottle, String text) {
        bottle.set(DataComponents.WRITABLE_BOOK_CONTENT, text.isEmpty() ? WritableBookContent.EMPTY
                : new WritableBookContent(List.of(Filterable.passThrough(text))));
    }

    /** The bottle's right click (its on_use "bottle" action): the writing screen opens by itself; the lines show too. */
    public static void use(ServerPlayer p) {
        ItemStack bottle = isBottle(p.getMainHandItem()) ? p.getMainHandItem() : p.getOffhandItem();
        List<Line> lines = chain(bottle);
        if (lines.isEmpty()) return;
        p.sendSystemMessage(Component.literal("A note from the sea:").withStyle(ChatFormatting.AQUA));
        for (Line l : lines) p.sendSystemMessage(Component.literal("  " + l.text()).withStyle(ChatFormatting.WHITE));
    }

    // ---- the sea ----

    /** The bottles at sea now (for tests). */
    public static List<AtSea> atSea() {
        return List.copyOf(SEA);
    }

    static void tick(MinecraftServer server) {
        if (server.getTickCount() % 10 != 0) return;
        load(server);
        if (!DROPPED.isEmpty()) {
            for (var it = DROPPED.entrySet().iterator(); it.hasNext(); ) {
                var e = it.next();
                ItemEntity item = null;
                for (ServerLevel level : server.getAllLevels()) {
                    if (level.getEntity(e.getKey()) instanceof ItemEntity found) item = found;
                }
                if (item == null || !item.isAlive()) {
                    it.remove();
                    continue;
                }
                if (!item.isInWater()) continue;
                it.remove();
                send(server, item, e.getValue());
            }
        }
        if (server.getTickCount() % 400 == 0) washUp(server);
    }

    /** A dropped bottle touched water: within the limits it sinks and joins the sea; past them it just floats. */
    private static void send(MinecraftServer server, ItemEntity item, UUID by) {
        ServerPlayer sender = server.getPlayerList().getPlayer(by);
        long now = now();
        Long last = LAST_SEND.get(by);
        if (last != null && now - last < SEND_WAIT_MINUTES * 60_000L) {
            long mins = (SEND_WAIT_MINUTES * 60_000L - (now - last) + 59_999) / 60_000;
            if (sender != null) tell(sender, "Your last bottle only just left. Try again in " + mins + "m.");
            return;
        }
        if (SEA.stream().anyMatch(b -> b.thrower().equals(by))) {
            if (sender != null) tell(sender, "You already have a bottle out at sea.");
            return;
        }
        ItemStack stack = item.getItem();
        List<Line> lines = new ArrayList<>(chain(stack));
        String draft = clean(draft(stack));
        CompoundTag tag = data(stack);
        if (!draft.isEmpty() && lines.size() < MAX_LINES) {
            UUID writer = tag.getString("foundry_bottle_draft_by").map(UUID::fromString).orElse(by);
            lines.add(new Line(draft, writer, tag.getString("foundry_bottle_draft_name").orElse("?")));
        }
        if (lines.isEmpty()) return;
        launch(lines, by, item.level().getRandom().nextDouble());
        ((ServerLevel) item.level()).sendParticles(ParticleTypes.SPLASH, item.getX(), item.getY(), item.getZ(), 12, 0.3, 0.1, 0.3, 0.1);
        item.discard();
    }

    /** A bottle sinks: it joins the sea, due 10 to 30 minutes from now ({@code roll} 0 to 1). */
    static void launch(List<Line> lines, UUID thrower, double roll) {
        SEA.add(new AtSea(List.copyOf(lines), thrower, now() + MIN_TRIP_MS + (long) (roll * (MAX_TRIP_MS - MIN_TRIP_MS))));
        while (SEA.size() > MAX_AT_SEA) SEA.remove(0);
        LAST_SEND.put(thrower, now());
        save();
    }

    /** Bottles that are due wash up at a random online player who wrote none of it and did not send it. Public for tests. */
    public static void washUp(MinecraftServer server) {
        washUp(server, null);
    }

    /** As {@link #washUp(MinecraftServer)}, but only to {@code only} when given (tests: other tests' players are online too). */
    public static void washUp(MinecraftServer server, ServerPlayer only) {
        long now = now();
        boolean changed = false;
        for (var it = SEA.iterator(); it.hasNext(); ) {
            AtSea b = it.next();
            if (b.due() > now) continue;
            List<ServerPlayer> who = new ArrayList<>();
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                boolean wrote = b.chain().stream().anyMatch(l -> l.writer().equals(p.getUUID()));
                if (!wrote && !p.getUUID().equals(b.thrower()) && p.isAlive() && !p.isSpectator() && (only == null || p == only)) who.add(p);
            }
            if (who.isEmpty()) continue;
            ServerPlayer finder = who.get(server.overworld().getRandom().nextInt(who.size()));
            ItemEntity e = new ItemEntity(finder.level(), finder.getX(), finder.getY() + 0.5, finder.getZ(), sealed(b.chain()));
            arriving = e.getUUID();
            finder.level().addFreshEntity(e);
            arriving = null;
            finder.sendSystemMessage(Component.literal("A bottle washed up near you.").withStyle(ChatFormatting.AQUA));
            it.remove();
            changed = true;
        }
        if (changed) save();
    }

    // ---- staff ----

    /** /foundry bottle who: each line of the bottle in the staff member's hand, with its writer. */
    static int who(net.minecraft.commands.CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer p)) return 0;
        ItemStack stack = p.getMainHandItem();
        List<Line> lines = chain(stack);
        if (lines.isEmpty()) {
            source.sendFailure(Component.literal("Hold a bottle with a note in it."));
            return 0;
        }
        for (Line l : lines) {
            source.sendSuccess(() -> Component.literal(l.writerName() + " (" + l.writer() + "): " + l.text()), false);
        }
        String draft = draft(stack);
        if (!draft.isEmpty()) {
            String by = data(stack).getString("foundry_bottle_draft_name").orElse("?");
            source.sendSuccess(() -> Component.literal("Not sent yet, by " + by + ": " + draft), false);
        }
        return lines.size();
    }

    // ---- saving ----

    private static Path file() {
        return FoundryMod.contentRoot().resolveSibling("bottles.json");
    }

    private static void load(MinecraftServer server) {
        if (loaded) return;
        loaded = true;
        if (!persist) return;
        try {
            Path f = file();
            if (Files.isRegularFile(f)) SEA.addAll(parseSea(Files.readString(f)));
        } catch (Exception e) {
            FoundryMod.LOG.warn("Foundry: could not read bottles.json: {}", e.toString());
        }
    }

    /** The sea from bottles.json; a bottle saved before the chain (text, writer, writerName) is a chain of one. */
    public static List<AtSea> parseSea(String json) {
        List<AtSea> out = new ArrayList<>();
        for (var el : JsonParser.parseString(json).getAsJsonObject().getAsJsonArray("sea")) {
            JsonObject o = el.getAsJsonObject();
            List<Line> lines = new ArrayList<>();
            if (o.has("chain")) {
                for (var l : o.getAsJsonArray("chain")) {
                    JsonObject c = l.getAsJsonObject();
                    lines.add(new Line(c.get("text").getAsString(), UUID.fromString(c.get("writer").getAsString()),
                            c.get("writerName").getAsString()));
                }
            } else {
                lines.add(new Line(o.get("text").getAsString(), UUID.fromString(o.get("writer").getAsString()),
                        o.get("writerName").getAsString()));
            }
            out.add(new AtSea(lines, UUID.fromString(o.get("thrower").getAsString()), o.get("due").getAsLong()));
        }
        return out;
    }

    private static void save() {
        if (!persist) return;
        JsonArray sea = new JsonArray();
        for (AtSea b : SEA) {
            JsonObject o = new JsonObject();
            JsonArray chain = new JsonArray();
            for (Line l : b.chain()) {
                JsonObject c = new JsonObject();
                c.addProperty("text", l.text());
                c.addProperty("writer", l.writer().toString());
                c.addProperty("writerName", l.writerName());
                chain.add(c);
            }
            o.add("chain", chain);
            o.addProperty("thrower", b.thrower().toString());
            o.addProperty("due", b.due());
            sea.add(o);
        }
        JsonObject root = new JsonObject();
        root.add("sea", sea);
        try {
            Files.writeString(file(), root + "\n");
        } catch (Exception e) {
            FoundryMod.LOG.warn("Foundry: could not write bottles.json: {}", e.toString());
        }
    }

    private static void tell(ServerPlayer p, String text) {
        p.sendSystemMessage(Component.literal(text).withStyle(ChatFormatting.AQUA), true);
    }

    /** For tests: an empty sea, no sends and no dropped bottles. */
    public static void resetForTest() {
        SEA.clear();
        LAST_SEND.clear();
        DROPPED.clear();
        loaded = true;
        clockShift = 0;
    }

    /** For tests: moves the clock on by {@code ms}. */
    public static void shiftClockForTest(long ms) {
        clockShift += ms;
    }

    static void clear() {
        DROPPED.clear();
    }
}
