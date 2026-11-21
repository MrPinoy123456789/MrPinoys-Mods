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
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.phys.Vec3;

/**
 * Message in a Bottle (the Merfolk trinket, owner 2026-11-20: "finish these"). A short note goes to a stranger:
 * <ul>
 *   <li>Seal: sneak and right click an empty bottle with a Book and Quill in the off hand. Page 1 goes in, as plain
 *       text with links taken out, cut to {@value #MAX_CHARS} characters, and only if the server's chat filter
 *       (ChatGuard, {@link #chatGuard}) allows it. Without ChatGuard, or if its check fails, nothing seals. Each seal is
 *       logged with its writer.</li>
 *   <li>Read: right click a sealed bottle. The note shows to the reader alone, unsigned.</li>
 *   <li>Throw: sneak and right click a sealed bottle. Once it touches water it sinks and joins the sea, and 10 to 30
 *       minutes later washes up at a random online player who is neither its writer nor its thrower. One bottle at
 *       sea per player, and {@value #SEND_WAIT_MINUTES} minutes between sends. With nobody else online it waits at sea,
 *       kept over restarts in config/foundry/bottles.json; at most {@value #MAX_AT_SEA}, past that the oldest sinks.</li>
 *   <li>Staff: /foundry bottle who, holding a sealed bottle, names its writer.</li>
 * </ul>
 */
public final class Bottles {
    public static final String ITEM = "kingdoms:message_bottle";
    public static final int MAX_CHARS = 120;
    public static final int MAX_AT_SEA = 50;
    static final int SEND_WAIT_MINUTES = 10;
    static final long MIN_TRIP_MS = 10 * 60_000L;
    static final long MAX_TRIP_MS = 30 * 60_000L;

    /**
     * A test's own filter in place of ChatGuard: true when a note may be sent. Null in play, where ChatGuard decides.
     */
    public static Predicate<String> filter;
    /** ChatGuard's {@code allowed(String)}, looked up once; null when ChatGuard is not installed. */
    private static java.lang.reflect.Method guard;
    private static boolean guardLooked;
    /** False in tests, so the sea is not written into the example config. */
    public static boolean persist = true;

    /** A bottle at sea: its note, who wrote it, who threw it, and when it washes up (epoch ms). */
    public record AtSea(String text, UUID writer, String writerName, UUID thrower, long due) {}

    private static final List<AtSea> SEA = new ArrayList<>();
    private static final Map<UUID, Long> LAST_SEND = new HashMap<>();
    /** Thrown bottles still floating as items, and who threw them. */
    private static final Map<UUID, UUID> THROWN = new HashMap<>();
    private static boolean loaded;
    /** A test can move the clock (ms added to now). */
    static long clockShift;

    private Bottles() {}

    static long now() {
        return System.currentTimeMillis() + clockShift;
    }

    // ---- the note on the item ----

    /** The note in a sealed bottle, or null for an empty one. */
    public static String note(ItemStack stack) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return tag.getString("foundry_bottle_text").orElse(null);
    }

    /** The writer of a sealed bottle, or null. */
    public static UUID writer(ItemStack stack) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return tag.getString("foundry_bottle_writer").map(UUID::fromString).orElse(null);
    }

    static String writerName(ItemStack stack) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return tag.getString("foundry_bottle_name").orElse("?");
    }

    /** A sealed bottle holding this note. */
    static ItemStack sealed(String text, UUID writer, String writerName) {
        ItemStack stack = new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(
                net.minecraft.resources.Identifier.parse(ITEM)));
        CompoundTag tag = new CompoundTag();
        tag.putString("foundry_bottle_text", text);
        tag.putString("foundry_bottle_writer", writer.toString());
        tag.putString("foundry_bottle_name", writerName);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        stack.set(DataComponents.ITEM_NAME, Component.literal("Sealed Bottle"));
        stack.set(DataComponents.LORE, new ItemLore(List.of(
                Component.literal("A note is sealed inside.").withStyle(ChatFormatting.GRAY),
                Component.literal("Right click: read it.").withStyle(ChatFormatting.GRAY),
                Component.literal("Sneak + right click: throw it out to sea.").withStyle(ChatFormatting.GRAY))));
        return stack;
    }

    /** Page 1 of a book as a note: plain text, links out, spaces folded, at most {@value #MAX_CHARS} characters. */
    public static String clean(String page) {
        if (page == null) return "";
        String s = page.replaceAll("(?i)\\b(?:https?://|www\\.)\\S*", "")
                .replaceAll("(?i)\\b\\S+\\.(?:com|net|org|gg|io|xyz|me|co|tv|ly)(?:/\\S*)?", "")
                .replace('§', ' ')
                .replaceAll("\\s+", " ").trim();
        return s.length() > MAX_CHARS ? s.substring(0, MAX_CHARS).trim() : s;
    }

    /**
     * The server's chat filter on a note (ChatGuard 292d90e9 on, chatguard.api.ChatGuardApi.allowed, reached by
     * reflection so Foundry needs no dependency). True or false as ChatGuard says; null when ChatGuard is not installed
     * or the call fails, and then nothing seals ("ChatGuard check or it does not ship").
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
            FoundryMod.LOG.warn("Foundry: ChatGuard could not check a bottle note: {}", e.toString());
            return null;
        }
    }

    private static String pageOne(ItemStack book) {
        var writable = book.get(DataComponents.WRITABLE_BOOK_CONTENT);
        if (writable != null && !writable.pages().isEmpty()) return writable.pages().get(0).raw();
        var written = book.get(DataComponents.WRITTEN_BOOK_CONTENT);
        if (written != null && !written.pages().isEmpty()) return written.pages().get(0).raw().getString();
        return null;
    }

    // ---- the item's right click ----

    /** The bottle's right click (its on_use "bottle" action): seal, read or throw. Public for tests. */
    public static void use(ServerPlayer p) {
        InteractionHand hand = p.getMainHandItem().getItem() instanceof FoundryItem f && ITEM.equals(f.contentId())
                ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
        ItemStack bottle = p.getItemInHand(hand);
        String text = note(bottle);
        if (text == null) {
            if (p.isShiftKeyDown()) seal(p, hand, bottle);
            else tell(p, "Sneak + right click with a Book and Quill in your other hand to write a note.");
        } else if (p.isShiftKeyDown()) {
            toss(p, hand, bottle);
        } else {
            p.sendSystemMessage(Component.literal("A note from the sea: ").withStyle(ChatFormatting.AQUA)
                    .append(Component.literal(text).withStyle(ChatFormatting.WHITE)));
        }
    }

    private static void seal(ServerPlayer p, InteractionHand hand, ItemStack bottle) {
        ItemStack book = p.getItemInHand(hand == InteractionHand.MAIN_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND);
        String text = clean(pageOne(book));
        if (text.isEmpty()) {
            tell(p, "Hold a Book and Quill with something on page 1 in your other hand.");
            return;
        }
        Boolean ok = filter != null ? Boolean.valueOf(filter.test(text)) : chatGuard(text);
        if (ok == null) {
            tell(p, "Notes can't be sealed right now.");
            return;
        }
        if (!ok) {
            tell(p, "That note can't be sent.");
            return;
        }
        ItemStack note = sealed(text, p.getUUID(), p.getName().getString());
        bottle.shrink(1);
        if (bottle.isEmpty()) p.setItemInHand(hand, note);
        else p.getInventory().placeItemBackInInventory(note, net.minecraft.util.Prediction.SERVER_ONLY);
        FoundryMod.LOG.info("Foundry: bottle sealed by {} ({}): {}", p.getName().getString(), p.getUUID(), text);
        tell(p, "Sealed. Sneak + right click to throw it out to sea.");
    }

    private static void toss(ServerPlayer p, InteractionHand hand, ItemStack bottle) {
        load(p.level().getServer());
        long now = now();
        Long last = LAST_SEND.get(p.getUUID());
        if (last != null && now - last < SEND_WAIT_MINUTES * 60_000L) {
            long mins = (SEND_WAIT_MINUTES * 60_000L - (now - last) + 59_999) / 60_000;
            tell(p, "Your last bottle only just left. Try again in " + mins + "m.");
            return;
        }
        if (SEA.stream().anyMatch(b -> b.thrower().equals(p.getUUID())) || THROWN.containsValue(p.getUUID())) {
            tell(p, "You already have a bottle out at sea.");
            return;
        }
        ItemStack thrown = bottle.split(1);
        Vec3 look = p.getLookAngle();
        ItemEntity e = new ItemEntity(p.level(), p.getX(), p.getEyeY() - 0.3, p.getZ(), thrown,
                look.x * 0.6, look.y * 0.6 + 0.2, look.z * 0.6);
        e.setPickUpDelay(40);
        p.level().addFreshEntity(e);
        THROWN.put(e.getUUID(), p.getUUID());
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.SPLASH_POTION_THROW, SoundSource.PLAYERS, 0.6f, 1.2f);
    }

    // ---- the sea ----

    /** The bottles at sea now (for tests). */
    public static List<AtSea> atSea() {
        return List.copyOf(SEA);
    }

    static void tick(MinecraftServer server) {
        if (server.getTickCount() % 10 != 0) return;
        load(server);
        // thrown bottles: one that touches water sinks and joins the sea; one picked up or gone is let go
        if (!THROWN.isEmpty()) {
            for (var it = THROWN.entrySet().iterator(); it.hasNext(); ) {
                var e = it.next();
                ItemEntity item = null;
                for (ServerLevel level : server.getAllLevels()) {
                    if (level.getEntity(e.getKey()) instanceof ItemEntity found) item = found;
                }
                if (item == null || !item.isAlive()) {
                    it.remove();
                    continue;
                }
                if (item.isInWater()) {
                    ItemStack stack = item.getItem();
                    String text = note(stack);
                    if (text != null) launch(text, writer(stack), writerName(stack), e.getValue(), item.level().getRandom().nextDouble());
                    ((ServerLevel) item.level()).sendParticles(ParticleTypes.SPLASH, item.getX(), item.getY(), item.getZ(), 12, 0.3, 0.1, 0.3, 0.1);
                    item.discard();
                    it.remove();
                }
            }
        }
        if (server.getTickCount() % 400 == 0) washUp(server);
    }

    /** A bottle sinks: it joins the sea, due 10 to 30 minutes from now ({@code roll} 0 to 1). */
    static void launch(String text, UUID writer, String writerName, UUID thrower, double roll) {
        SEA.add(new AtSea(text, writer, writerName, thrower, now() + MIN_TRIP_MS + (long) (roll * (MAX_TRIP_MS - MIN_TRIP_MS))));
        while (SEA.size() > MAX_AT_SEA) SEA.remove(0);
        LAST_SEND.put(thrower, now());
        save();
    }

    /** Bottles that are due wash up at a random online player who neither wrote nor threw them. Public for tests. */
    public static void washUp(MinecraftServer server) {
        long now = now();
        boolean changed = false;
        for (var it = SEA.iterator(); it.hasNext(); ) {
            AtSea b = it.next();
            if (b.due() > now) continue;
            List<ServerPlayer> who = new ArrayList<>();
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (!p.getUUID().equals(b.writer()) && !p.getUUID().equals(b.thrower()) && p.isAlive() && !p.isSpectator()) who.add(p);
            }
            if (who.isEmpty()) continue;
            ServerPlayer finder = who.get(server.overworld().getRandom().nextInt(who.size()));
            ItemEntity e = new ItemEntity(finder.level(), finder.getX(), finder.getY() + 0.5, finder.getZ(),
                    sealed(b.text(), b.writer(), b.writerName()));
            finder.level().addFreshEntity(e);
            finder.sendSystemMessage(Component.literal("A bottle washed up near you.").withStyle(ChatFormatting.AQUA));
            it.remove();
            changed = true;
        }
        if (changed) save();
    }

    // ---- staff ----

    /** /foundry bottle who: the writer of the sealed bottle in the staff member's hand. */
    static int who(net.minecraft.commands.CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer p)) return 0;
        ItemStack stack = p.getMainHandItem();
        UUID writer = writer(stack);
        if (writer == null) {
            source.sendFailure(Component.literal("Hold a sealed bottle."));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Written by " + writerName(stack) + " (" + writer + "): " + note(stack)), false);
        return 1;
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
            if (!Files.isRegularFile(f)) return;
            for (var el : JsonParser.parseString(Files.readString(f)).getAsJsonObject().getAsJsonArray("sea")) {
                JsonObject o = el.getAsJsonObject();
                SEA.add(new AtSea(o.get("text").getAsString(), UUID.fromString(o.get("writer").getAsString()),
                        o.get("writerName").getAsString(), UUID.fromString(o.get("thrower").getAsString()), o.get("due").getAsLong()));
            }
        } catch (Exception e) {
            FoundryMod.LOG.warn("Foundry: could not read bottles.json: {}", e.toString());
        }
    }

    private static void save() {
        if (!persist) return;
        JsonArray sea = new JsonArray();
        for (AtSea b : SEA) {
            JsonObject o = new JsonObject();
            o.addProperty("text", b.text());
            o.addProperty("writer", b.writer().toString());
            o.addProperty("writerName", b.writerName());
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

    /** For tests: an empty sea, no sends and no thrown bottles. */
    public static void resetForTest() {
        SEA.clear();
        LAST_SEND.clear();
        THROWN.clear();
        loaded = true;
        clockShift = 0;
    }

    /** For tests: moves the clock on by {@code ms}. */
    public static void shiftClockForTest(long ms) {
        clockShift += ms;
    }

    static void clear() {
        THROWN.clear();
    }
}
