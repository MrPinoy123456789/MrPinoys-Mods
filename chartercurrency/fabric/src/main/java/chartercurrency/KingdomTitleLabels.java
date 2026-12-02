package chartercurrency;

import chartercurrency.core.KingdomNames;
import chartercurrency.core.KingdomTitles;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.EntityAttachment;
import eu.pb4.polymer.virtualentity.api.elements.TextDisplayElement;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.GameType;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Team;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * A kingdom's title above the name of every member (owner, 2026-12-02: Faeloria's Best Tavern prize, "Innkeepers of
 * the Realm"). Gold text on a Polymer virtual text display that rides the player: packets only, nothing saved, sent
 * again only when it changes, never seen through blocks, and never shown to the player themselves. Which kingdom holds
 * which title is {@link KingdomTitles}, set live with {@code /chartercurrency title}; a change shows within
 * {@link #CHECK_TICKS} ticks, as does a player joining or leaving the kingdom.
 *
 * <p>Hidden while the player sneaks, is invisible, a spectator, dead, not standing (gliding, swimming, sleeping) or
 * on a team that hides name tags. A rider hides the vanilla name of a player with no team (the 26.3 client draws a
 * teamless name only when the entity carries no passenger), and Charter leaves players with no race and no kingdom
 * colour teamless. So for a teamless member the label also carries their name in white under the title, and keeps it
 * while sneaking (dimmed, to 32 blocks, as vanilla does). A player whose kingdom holds no title has no label at all.
 *
 * <p>Bedrock (Geyser) draws a text display as debug text with its own mount offsets, which is not checked, and would
 * show a teamless name twice. So Bedrock viewers (Floodgate UUIDs) are never sent the label and see no title; their
 * vanilla name tags are untouched. Without Polymer on the server nothing is shown to anyone.
 */
final class KingdomTitleLabels {

    static final int CHECK_TICKS = 4;
    /** A title above a teamed player's name tag, which hangs from about 0.5. */
    static final float OFFSET = 0.55f;
    /** For a teamless label the name is the lower line and sits where the vanilla tag would hang. */
    static final float NAME_OFFSET = 0.275f;

    private final Services s;
    private final KingdomTitles titles;
    private final boolean active;
    private final Map<UUID, Object> labels = new HashMap<>();
    private final Map<UUID, String> shown = new HashMap<>();
    private final Set<UUID> warned = new HashSet<>();

    KingdomTitleLabels(Services services, KingdomTitles titles) {
        this.s = services;
        this.titles = titles;
        this.active = FabricLoader.getInstance().isModLoaded("polymer-virtual-entity");
    }

    boolean active() {
        return active;
    }

    KingdomTitles titles() {
        return titles;
    }

    /** What a label shows: its text, or null for nothing, and the way it is drawn. */
    record Look(Component text, boolean discreet, boolean teamless) {
        String key() {
            return text == null ? "" : text.getString() + "|" + text.hashCode() + "|" + discreet + "|" + teamless;
        }
    }

    /** The title a player's kingdom holds, if any. */
    Optional<String> titleOf(UUID player) {
        try {
            return s.kingdoms.source().kingdomOf(player).flatMap(titles::of);
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    /** What a label with this title shows for this player now. */
    static Look look(ServerPlayer p, String title) {
        boolean sneaking = p.isShiftKeyDown();
        if (!p.isAlive() || p.isInvisible() || p.gameMode.getGameModeForPlayer() == GameType.SPECTATOR) {
            return new Look(null, sneaking, false);
        }
        PlayerTeam team = p.getTeam();
        boolean showTitle = !sneaking && p.getPose() == Pose.STANDING;
        MutableComponent gold = Component.literal(title).withStyle(ChatFormatting.GOLD);
        if (team == null) {
            // The rider hides their vanilla name, so the label is their name, with the title above it when it shows.
            MutableComponent text = Component.empty();
            if (showTitle) text.append(gold).append(Component.literal("\n"));
            text.append(p.getName().copy().withStyle(ChatFormatting.WHITE));
            return new Look(text, sneaking, true);
        }
        if (team.getNameTagVisibility() != Team.Visibility.ALWAYS || !showTitle) return new Look(null, sneaking, false);
        return new Look(gold, false, false);
    }

    // ---- following the players ------------------------------------------------------------------------------------

    void joined(ServerPlayer player) {
        if (!active) return;
        refresh(player);
    }

    /** After a respawn the player is a new entity: the label moves to it. */
    void respawned(ServerPlayer player) {
        if (!active) return;
        detach(player.getUUID());
        refresh(player);
    }

    void left(ServerPlayer player) {
        if (!active) return;
        detach(player.getUUID());
        warned.remove(player.getUUID());
    }

    void started(MinecraftServer server) {
        if (!active) return;
        for (ServerPlayer p : List.copyOf(server.getPlayerList().getPlayers())) joined(p);
    }

    void stopping() {
        for (UUID id : List.copyOf(labels.keySet())) detach(id);
    }

    void tick(MinecraftServer server) {
        if (!active || server.getTickCount() % CHECK_TICKS != 0) return;
        for (ServerPlayer p : List.copyOf(server.getPlayerList().getPlayers())) {
            try {
                refresh(p);
            } catch (RuntimeException e) {
                CharterCurrencyMod.LOG.warn("Kingdom title for {} failed", p.getName().getString(), e);
            }
        }
    }

    /** Makes the label match the player now: made when their kingdom holds a title, gone when it does not. */
    void refresh(ServerPlayer p) {
        UUID id = p.getUUID();
        Optional<String> title = titleOf(id);
        if (title.isEmpty()) {
            if (labels.containsKey(id)) detach(id);
            return;
        }
        Object label = labels.get(id);
        // A new entity for the same player (a respawn that was missed): the label is rebuilt on it.
        if (label != null && Hook.owner(label) != p) {
            detach(id);
            label = null;
        }
        if (label == null) {
            try {
                label = Hook.create(p);
            } catch (Throwable t) {
                if (warned.add(id)) CharterCurrencyMod.LOG.warn("No kingdom title for {}: {}", p.getName().getString(), t.toString());
                return;
            }
            labels.put(id, label);
            shown.remove(id);
        }
        Look look = look(p, title.get());
        String key = look.key();
        if (key.equals(shown.get(id))) return;
        try {
            Hook.set(label, look);
        } catch (Throwable t) {
            // Never out of the tick; not recorded, so the next check tries again.
            if (warned.add(id)) CharterCurrencyMod.LOG.warn("Kingdom title for {} failed: {}", p.getName().getString(), t.toString());
            return;
        }
        shown.put(id, key);
    }

    private void detach(UUID id) {
        Object label = labels.remove(id);
        shown.remove(id);
        if (label != null) {
            try {
                Hook.destroy(label);
            } catch (Throwable t) {
                CharterCurrencyMod.LOG.warn("A kingdom title would not go: {}", t.toString());
            }
        }
    }

    /** For tests: whether this player carries a label, and what it last showed ("" when hidden). */
    boolean hasLabel(UUID player) {
        return labels.containsKey(player);
    }

    /** For tests: the label object itself, to tell a rebuilt one from the old. */
    Object labelOf(UUID player) {
        return labels.get(player);
    }

    /** For tests: the text the label's display holds now, or null with no label. */
    String elementText(UUID player) {
        Object label = labels.get(player);
        return label == null ? null : Hook.text(label);
    }

    /** For tests: lets this viewer start watching the label, as a player coming into range does. */
    boolean watch(UUID owner, ServerPlayer viewer) {
        Object label = labels.get(owner);
        return label != null && Hook.watch(label, viewer);
    }

    /** For tests: whether the label is being sent to this viewer. */
    boolean watching(UUID owner, ServerPlayer viewer) {
        Object label = labels.get(owner);
        return label != null && Hook.watching(label, viewer);
    }

    /**
     * Reads {@code kingdom_titles.json}. Only cosmetic, not money: a file that cannot be read starts empty instead of
     * stopping the server, but it is copied to {@code kingdom_titles.json.bad-<time>} first so nothing overwrites it.
     * Titles that are not plain text, or too long, are dropped with a warning.
     */
    static KingdomTitles.State load(JsonStateFile<KingdomTitles.State> file, java.nio.file.Path dir) {
        KingdomTitles.State state;
        try {
            state = file.load();
        } catch (RuntimeException bad) {
            java.nio.file.Path src = dir.resolve("kingdom_titles.json");
            java.nio.file.Path copy = dir.resolve("kingdom_titles.json.bad-" + System.currentTimeMillis());
            try {
                if (java.nio.file.Files.exists(src)) java.nio.file.Files.copy(src, copy);
            } catch (java.io.IOException e) {
                CharterCurrencyMod.LOG.warn("Could not keep a copy of the unreadable kingdom_titles.json", e);
            }
            CharterCurrencyMod.LOG.warn("kingdom_titles.json could not be read (kept as {}); no kingdom holds a title "
                    + "until it is set again", copy.getFileName(), bad);
            return new KingdomTitles.State();
        }
        for (String id : KingdomTitles.sanitize(state)) {
            CharterCurrencyMod.LOG.warn("The title of {} in kingdom_titles.json is not plain text or too long; dropped", id);
        }
        return state;
    }

    String shownFor(UUID player) {
        return shown.get(player);
    }

    // ---- /chartercurrency title -----------------------------------------------------------------------------------

    void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("chartercurrency")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("title")
                        .then(Commands.literal("set")
                                .then(Commands.argument("kingdom", StringArgumentType.string())
                                        .suggests(KingdomArgs.names(s.kingdoms::source, false))
                                        .then(Commands.argument("text", StringArgumentType.greedyString())
                                                .executes(this::set))))
                        .then(Commands.literal("clear")
                                .then(Commands.argument("kingdom", StringArgumentType.string())
                                        .suggests(KingdomArgs.names(s.kingdoms::source, false))
                                        .executes(this::clear)))
                        .then(Commands.literal("list").executes(this::list))));
    }

    private int set(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String typed = StringArgumentType.getString(ctx, "kingdom");
        String text = StringArgumentType.getString(ctx, "text");
        Optional<String> id = KingdomNames.resolve(s.kingdoms.source(), typed, false);
        if (id.isEmpty()) {
            source.sendFailure(Messages.bad("No kingdom called '" + typed + "'."));
            return 0;
        }
        String problem = KingdomTitles.problem(text);
        if (problem != null) {
            source.sendFailure(Messages.bad(problem));
            return 0;
        }
        titles.set(id.get(), text);
        String name = KingdomNames.name(s.kingdoms.source(), id.get());
        source.sendSuccess(() -> Messages.good(name + " now holds \"" + text.trim() + "\"."), true);
        s.log.admin(source.getTextName() + " set the title of " + KingdomNames.traced(s.kingdoms.source(), id.get())
                + " to \"" + text.trim() + "\"");
        return 1;
    }

    private int clear(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String typed = StringArgumentType.getString(ctx, "kingdom");
        Optional<String> id = KingdomNames.resolve(s.kingdoms.source(), typed, false);
        if (id.isEmpty()) {
            source.sendFailure(Messages.bad("No kingdom called '" + typed + "'."));
            return 0;
        }
        String name = KingdomNames.name(s.kingdoms.source(), id.get());
        if (!titles.clear(id.get())) {
            source.sendFailure(Messages.bad(name + " holds no title."));
            return 0;
        }
        source.sendSuccess(() -> Messages.good(name + " holds no title now."), true);
        s.log.admin(source.getTextName() + " cleared the title of " + KingdomNames.traced(s.kingdoms.source(), id.get()));
        return 1;
    }

    private int list(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        Map<String, String> all = titles.all();
        if (all.isEmpty()) {
            source.sendSuccess(() -> Messages.body("No kingdom holds a title."), false);
            return 0;
        }
        for (Map.Entry<String, String> e : all.entrySet()) {
            String name = KingdomNames.name(s.kingdoms.source(), e.getKey());
            source.sendSuccess(() -> Messages.body(name + ": " + e.getValue()), false);
        }
        return all.size();
    }

    // ---- Polymer --------------------------------------------------------------------------------------------------

    /** The only code that touches Polymer: loaded only when Polymer's virtual entities are on the server. */
    private static final class Hook {
        private record Label(ElementHolder holder, TextDisplayElement element, ServerPlayer player) {}

        static ServerPlayer owner(Object label) {
            return ((Label) label).player();
        }

        static String text(Object label) {
            return ((Label) label).element().getText().getString();
        }

        static boolean watch(Object label, ServerPlayer viewer) {
            return ((Label) label).holder().startWatching(viewer.connection);
        }

        static boolean watching(Object label, ServerPlayer viewer) {
            return ((Label) label).holder().getWatchingPlayers().contains(viewer.connection);
        }

        static Object create(ServerPlayer player) {
            TextDisplayElement element = new TextDisplayElement(Component.empty());
            ElementHolder holder = new ElementHolder() {
                @Override
                public boolean startWatching(ServerGamePacketListenerImpl viewer) {
                    // Bedrock never gets the label (it would draw as debug text, and show a teamless name twice).
                    if (StatsSidebar.bedrock(viewer.player.getUUID())) return false;
                    // A late watcher is spawned where the player is now, not where the label was first made.
                    updatePosition();
                    element.updateLastSyncedPos();
                    return super.startWatching(viewer);
                }
            };
            element.setBillboardMode(Display.BillboardConstraints.CENTER);
            element.setViewRange(1.0f);
            element.setTranslation(new org.joml.Vector3f(0, OFFSET, 0));
            element.setSeeThrough(false); // never through walls
            element.setBrightness(net.minecraft.util.Brightness.FULL_BRIGHT);
            element.setBackground(0); // nothing shows until the first text
            // It rides the player: the client moves it, and the holder never sends it a position of its own.
            element.ignorePositionUpdates();
            holder.addPassengerElement(element);
            try {
                EntityAttachment.of(holder, player);
                // Viewers already paired (a respawn pairs them first) get the riding link now.
                holder.sendPacket(new net.minecraft.network.protocol.game.ClientboundSetPassengersPacket(player));
            } catch (Throwable t) {
                // Anything at all, a missing class included: never a holder left attached, or every check would add
                // another.
                try {
                    holder.destroy();
                } catch (Throwable ignored) {
                    // the first failure is the one that matters
                }
                throw t;
            }
            return new Label(holder, element, player);
        }

        static void set(Object label, Look look) {
            Label l = (Label) label;
            Component text = look.text();
            l.element().setText(text == null ? Component.empty() : text);
            l.element().setDefaultBackground(text != null);
            if (text == null) l.element().setBackground(0);
            l.element().setTextOpacity(look.discreet() ? (byte) 0x7F : (byte) -1);
            l.element().setViewRange(look.discreet() ? 0.5f : 1.0f);
            l.element().setTranslation(new org.joml.Vector3f(0, look.teamless() ? NAME_OFFSET : OFFSET, 0));
            l.holder().tick();
        }

        static void destroy(Object label) {
            ((Label) label).holder().destroy();
        }
    }
}
