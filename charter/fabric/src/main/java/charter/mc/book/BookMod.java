package charter.mc.book;

import charter.mc.CharterServer;
import charter.mc.Text;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

/**
 * The Charter book and the founding Nexus: one register call from {@code CharterMod}. The book is free since
 * 2026-11-09: any number of copies, none bound to a player. Every login offers a button that runs {@link #COMMAND}.
 * A brand new player is also handed one book on their very first join (owner, 2026-11-26), in the last hotbar slot.
 */
public final class BookMod {

    /** The command the login button runs: one fresh book. */
    public static final String COMMAND = "/charter book";
    /** Ticks between two books for one player, so a spam click cannot flood items: five seconds. */
    public static final int GIVE_COOLDOWN_TICKS = 100;
    /** Ticks after a join before the login line is sent, so it lands below the MOTD (as the daily spin's does). */
    public static final int LOGIN_LINE_DELAY_TICKS = 60;

    /** The server tick each player last got a book on. */
    private static final Map<UUID, Long> LAST_GIVEN = new ConcurrentHashMap<>();
    /** Players waiting for their login line, and the tick it is due. */
    private static final Map<UUID, Long> LOGIN_DUE = new ConcurrentHashMap<>();

    private BookMod() {
    }

    /** Under a second played: vanilla's own clock, kept in the player's stats file across restarts. */
    static final int FIRST_JOIN_TICKS = 20;
    /** Players handed their first book since this server started, so two joins before the stats are saved give one. */
    private static final java.util.Set<UUID> FIRST_GIVEN = ConcurrentHashMap.newKeySet();

    /**
     * On joining: a brand new player gets one book, everyone gets the login line a moment later, and an operator's Admin
     * Book is checked.
     */
    public static void onJoin(ServerPlayer player) {
        if (!CharterServer.running()) return;
        if (firstJoin(player) && FIRST_GIVEN.add(player.getUUID())) giveBook(player, CharterBook.create());
        LOGIN_DUE.put(player.getUUID(), (long) player.level().getServer().getTickCount() + LOGIN_LINE_DELAY_TICKS);
        AdminBook.ensure(player);
    }

    /**
     * A very first join: under a second played and never left the server, by vanilla's own stats. Nothing extra is
     * stored, and a returning player never counts, restart or not.
     */
    public static boolean firstJoin(ServerPlayer player) {
        var stats = player.getStats();
        return stats.getValue(net.minecraft.stats.Stats.CUSTOM.get(net.minecraft.stats.Stats.PLAY_TIME)) < FIRST_JOIN_TICKS
                && stats.getValue(net.minecraft.stats.Stats.CUSTOM.get(net.minecraft.stats.Stats.LEAVE_GAME)) == 0;
    }

    /** Whether a login line waits for this player (for tests). */
    public static boolean loginLineQueued(UUID id) {
        return LOGIN_DUE.containsKey(id);
    }

    /**
     * The login line. Java: "Need a Charter book? [Get one]", the button running {@link #COMMAND}, in the daily spin's
     * style. Bedrock cannot click chat, so it names the command instead.
     */
    public static Component loginLine(ServerPlayer player) {
        return loginLine(charter.mc.RacePassives.isBedrock(player.getUUID()));
    }

    /** The login line for a Java or a Bedrock player. Public so a gametest can read its click event. */
    public static Component loginLine(boolean bedrock) {
        if (bedrock) {
            return Component.literal(Text.get("book.login.bedrock", "command", COMMAND)).withStyle(ChatFormatting.GOLD);
        }
        MutableComponent line = Component.literal(Text.get("book.login.line") + " ").withStyle(ChatFormatting.GOLD);
        return line.append(Component.literal("[" + Text.get("book.login.button") + "]").withStyle(s -> s
                .withColor(ChatFormatting.GREEN).withBold(true)
                .withClickEvent(new ClickEvent.RunCommand(COMMAND))
                .withHoverEvent(new HoverEvent.ShowText(Component.literal(Text.get("book.login.hover"))))));
    }

    private static void sendLoginLines(MinecraftServer server) {
        if (LOGIN_DUE.isEmpty()) return;
        long now = server.getTickCount();
        LOGIN_DUE.entrySet().removeIf(e -> {
            if (now < e.getValue()) return false;
            ServerPlayer player = server.getPlayerList().getPlayer(e.getKey());
            if (player != null && CharterServer.running()) player.sendSystemMessage(loginLine(player));
            return true;
        });
    }

    /** True when the player carries a Charter book anywhere on them. */
    public static boolean carriesBook(ServerPlayer player) {
        return !books(player).isEmpty();
    }

    /**
     * One fresh Charter book, for {@link #COMMAND} and the menu's "Get a new Charter book" button alike. Extra copies are
     * fine; the only limit is one book per {@link #GIVE_COOLDOWN_TICKS} per player. Returns the result line (a
     * {@link BookResult#ok} line when it was given).
     */
    public static String giveNew(ServerPlayer player) {
        long now = player.level().getServer().getTickCount();
        Long last = LAST_GIVEN.get(player.getUUID());
        // A tick count lower than the last one means a new server run: the old mark no longer counts.
        if (last != null && now >= last && now - last < GIVE_COOLDOWN_TICKS) return Text.get("book.new.wait");
        LAST_GIVEN.put(player.getUUID(), now);
        giveBook(player, CharterBook.create());
        return BookResult.ok(Text.get("book.new.given"));
    }

    /** Forgets this player's cooldown (for tests). */
    public static void resetCooldown(UUID id) {
        LAST_GIVEN.remove(id);
    }

    /** Once a second for everyone online: an Admin Book held by someone who may not hold one is taken. */
    public static void policeAll(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!player.isAlive() || player.isSpectator()) continue;
            AdminBook.police(player);
        }
    }

    /**
     * The book goes where it is one press away: the last hotbar slot when it is free, otherwise the first free hotbar
     * slot, otherwise anywhere in the inventory, and at the player's feet only when nothing is free.
     */
    public static void giveBook(ServerPlayer player, ItemStack book) {
        var inventory = player.getInventory();
        int last = net.minecraft.world.entity.player.Inventory.SELECTION_SIZE - 1;
        if (inventory.getItem(last).isEmpty()) {
            inventory.setItem(last, book);
            return;
        }
        for (int i = 0; i < last; i++) {
            if (inventory.getItem(i).isEmpty()) {
                inventory.setItem(i, book);
                return;
            }
        }
        giveOrDrop(player, book);
    }

    // ---- the book tells you when you are needed ----

    /** The custom data key on a book that holds what it last showed, as "count|summary". */
    static final String SHOWN_KEY = "charter_shown";

    /** What each player's books last said, as "count|summary", so the chime plays only when the count goes up. */
    private static final Map<UUID, String> SHOWN = new ConcurrentHashMap<>();

    /** A slow pass over everyone online (every five seconds from the server tick). */
    public static void refreshAll(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.isAlive() && !player.isSpectator()) refresh(player);
        }
    }

    /**
     * Writes the need count into the name of every book the player carries, what needs the player into its lore, and
     * turns the glint on while anything waits: "Charter (2 need you)", "Votes: 1, Requests: 1". Each copy remembers
     * what it shows, so a book picked up from someone else is rewritten for its new holder and an unchanged one is not
     * touched. A soft chime plays when the count goes up.
     */
    public static void refresh(ServerPlayer player) {
        if (!CharterServer.running()) return;
        List<ItemStack> books = books(player);
        if (books.isEmpty()) {
            SHOWN.remove(player.getUUID());
            return;
        }
        List<Needs.Need> needs = Needs.of(player);
        String summary = summary(needs);
        String now = needs.size() + "|" + summary;
        for (ItemStack book : books) {
            if (now.equals(shownOn(book))) continue;
            apply(book, needs.size(), summary);
            markShown(book, now);
        }
        String before = SHOWN.put(player.getUUID(), now);
        int was = before == null ? 0 : Integer.parseInt(before.substring(0, before.indexOf('|')));
        if (needs.size() > was) Cues.chime(player);
    }

    private static String shownOn(ItemStack book) {
        CustomData data = book.get(DataComponents.CUSTOM_DATA);
        return data == null ? "" : data.copyTag().getStringOr(SHOWN_KEY, "");
    }

    private static void markShown(ItemStack book, String shown) {
        CustomData data = book.get(DataComponents.CUSTOM_DATA);
        CompoundTag tag = data == null ? new CompoundTag() : data.copyTag();
        tag.putString(SHOWN_KEY, shown);
        book.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    static void apply(ItemStack book, int count, String summary) {
        String name = count > 0 ? Text.get("book.item.name_needs", "n", count) : Text.get("book.item.name");
        book.set(DataComponents.CUSTOM_NAME, Component.literal(name)
                .withStyle(style -> style.withColor(ChatFormatting.GOLD).withItalic(false)));
        List<Component> lore = new java.util.ArrayList<>();
        if (count > 0) lore.add(Component.literal(summary).withStyle(ChatFormatting.YELLOW));
        lore.add(Component.literal(Text.get("book.item.lore")).withStyle(ChatFormatting.GRAY));
        book.set(DataComponents.LORE, new net.minecraft.world.item.component.ItemLore(lore));
        if (count > 0) book.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        else book.remove(DataComponents.ENCHANTMENT_GLINT_OVERRIDE);
    }

    /** "Votes: 1, Requests: 2", in a fixed order, or empty when nothing waits. */
    static String summary(List<Needs.Need> needs) {
        List<String> parts = new java.util.ArrayList<>();
        for (Needs.Kind kind : Needs.Kind.values()) {
            long n = needs.stream().filter(x -> x.kind() == kind).count();
            if (n > 0) parts.add(Text.get("book.item.need." + kind.name().toLowerCase(java.util.Locale.ROOT), "n", n));
        }
        return String.join(", ", parts);
    }

    /** Every Charter book the player carries, each stack once: the inventory first, then worn or held stacks. */
    static List<ItemStack> books(ServerPlayer player) {
        List<ItemStack> out = new java.util.ArrayList<>();
        var inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (CharterBook.isBook(inventory.getItem(i))) out.add(inventory.getItem(i));
        }
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            ItemStack worn = player.getItemBySlot(slot);
            if (CharterBook.isBook(worn) && out.stream().noneMatch(seen -> seen == worn)) out.add(worn);
        }
        return out;
    }

    /** Into the inventory, or at the player's feet when it does not fit. Null when it fitted. */
    public static net.minecraft.world.entity.item.ItemEntity giveOrDrop(ServerPlayer player, ItemStack stack) {
        return player.getInventory().add(stack) ? null : player.drop(stack, false, net.minecraft.util.Prediction.SERVER_ONLY);
    }

    public static void register() {
        // Before the death loot is dropped: an Admin Book never lies on the ground. A Charter book drops like any item.
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
            if (entity instanceof ServerPlayer player) AdminBook.vanish(player);
            return true;
        });
        Registry.register(BuiltInRegistries.RECIPE_SERIALIZER, Identifier.fromNamespaceAndPath("charter", "nexus"),
                NexusRecipe.SERIALIZER);
        CharterBook.register();
        AdminBook.register();
        FloodgateAdapter.installIfPresent();
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            BookDialogs.LAST.remove(handler.player.getUUID());
            SHOWN.remove(handler.player.getUUID());
            BedrockForms.forget(handler.player.getUUID());
            LAST_GIVEN.remove(handler.player.getUUID());
            LOGIN_DUE.remove(handler.player.getUUID());
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(BookMod::sendLoginLines);
        BoundItems.register();
    }
}
