package chartercurrency;

import chartercurrency.core.StatsBoard;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.network.chat.numbers.BlankFormat;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundResetScorePacket;
import net.minecraft.network.protocol.game.ClientboundSetDisplayObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetScorePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.ReadOnlyScoreInfo;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * The stats sidebar (owner, 2026-11-30): Sovereigns, Valor, kingdom Renown and the world PvP rating (Pit ELO until 2026-12-01) down the right edge. Each
 * player gets their own objective, sent by packets from a private {@link Scoreboard}, so the server's scoreboard
 * never holds it. The red numbers are blank. Lines are rebuilt every {@link #REFRESH_TICKS} and only changed lines
 * are sent.
 *
 * <p>It steps aside for any other sidebar: while the server's scoreboard shows an objective in the sidebar slot (or
 * the player's team colour slot), ours is taken off, and it comes back when the slot is free again. A sidebar another
 * mod sends by packets cannot be seen on the scoreboard, so such a mod tags the player {@value #OTHER_SIDEBAR_TAG}
 * while its sidebar is up (Wild Dungeons' trip sidebar). Coming back is always a fresh add, since the other sidebar's
 * removal may have cleared the slot on the client.
 *
 * <p>The icons are glyphs of this mod's font, served in the Polymer resource pack ({@link StatsIcons}). They are sent
 * only when that pack is on the server, and never to a Bedrock player (a Floodgate UUID), whose client cannot load a
 * Java pack and would draw a box; those players get the same lines without the icon.
 */
public final class StatsSidebar {

    static final String OBJECTIVE = "cc_stats_side";
    /** The Pit writes each player's rating here (a dummy objective). */
    static final String ELO_OBJECTIVE = "world_rating";
    static final int REFRESH_TICKS = 40;
    /** An entity tag another mod sets while its own packet sidebar is on the player's screen. */
    static final String OTHER_SIDEBAR_TAG = "pd.sidebar";

    private static final Scoreboard BOARD = new Scoreboard();

    private final Services s;
    private final StatsBoard prefs;
    /** The score names each player's client holds now, top line first. Absent: our sidebar is not on their screen. */
    private final Map<UUID, List<String>> shown = new HashMap<>();
    /** What the server's sidebar slots held at the last tick, to notice another sidebar coming or going at once. */
    private List<Objective> lastSlots = List.of();
    /** Players who carried {@link #OTHER_SIDEBAR_TAG} at the last tick, to step aside or come back at once. */
    private final java.util.Set<UUID> tagged = new java.util.HashSet<>();
    /** Tests swap this to watch the packets. */
    volatile BiConsumer<ServerPlayer, Packet<?>> send = (p, packet) -> p.connection.send(packet);
    /** True once the icon font is in the server's resource pack. Tests set it. */
    volatile boolean icons;

    StatsSidebar(Services services, StatsBoard prefs) {
        this.s = services;
        this.prefs = prefs;
    }

    void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("stats").executes(ctx -> {
            ServerPlayer player = ctx.getSource().getPlayerOrException();
            boolean on = prefs.toggle(player.getUUID());
            refresh(player, true);
            ctx.getSource().sendSuccess(() -> on
                    ? Component.literal("Stats on.").withStyle(ChatFormatting.GREEN)
                    : Component.literal("Stats off. /stats to bring them back.").withStyle(ChatFormatting.GRAY), false);
            return 1;
        }));
    }

    /** A fresh connection holds no sidebar of ours. */
    void joined(ServerPlayer player) {
        shown.remove(player.getUUID());
        refresh(player, false);
    }

    void left(ServerPlayer player) {
        shown.remove(player.getUUID());
        tagged.remove(player.getUUID());
    }

    /** The client is sent back to configuration, which drops its scoreboard; the next refresh adds ours afresh. */
    void forget(ServerPlayer player) {
        shown.remove(player.getUUID());
    }

    /** From the mixin, on the server thread. */
    public static void reconfiguring(net.minecraft.server.network.ServerGamePacketListenerImpl listener) {
        Services at = Services.current;
        StatsSidebar stats = at == null ? null : at.stats;
        if (stats != null && listener.player != null) stats.forget(listener.player);
    }

    void stopping() {
        shown.clear();
        tagged.clear();
        lastSlots = List.of();
    }

    void tick(MinecraftServer server) {
        List<Objective> slots = slots(server.getScoreboard());
        boolean slotsChanged = !slots.equals(lastSlots);
        lastSlots = slots;
        boolean due = slotsChanged || server.getTickCount() % REFRESH_TICKS == 0;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            boolean tag = p.entityTags().contains(OTHER_SIDEBAR_TAG);
            boolean tagChanged = tag ? tagged.add(p.getUUID()) : tagged.remove(p.getUUID());
            if (due || tagChanged) refresh(p, slotsChanged);
        }
    }

    /** Every sidebar slot's objective (nulls kept), in a fixed order. */
    private static List<Objective> slots(Scoreboard board) {
        List<Objective> out = new ArrayList<>(17);
        for (DisplaySlot slot : DisplaySlot.values()) {
            if (slot == DisplaySlot.LIST || slot == DisplaySlot.BELOW_NAME) continue;
            out.add(board.getDisplayObjective(slot));
        }
        return out;
    }

    /** True when another sidebar is on this player's screen from the server's scoreboard. */
    static boolean otherSidebar(Scoreboard board, ServerPlayer player) {
        if (player.entityTags().contains(OTHER_SIDEBAR_TAG)) return true;
        if (board.getDisplayObjective(DisplaySlot.SIDEBAR) != null) return true;
        PlayerTeam team = board.getPlayersTeam(player.getScoreboardName());
        if (team == null) return false;
        DisplaySlot teamSlot = team.getColor().map(net.minecraft.world.scores.TeamColor::displaySlot).orElse(null);
        return teamSlot != null && board.getDisplayObjective(teamSlot) != null;
    }

    /** Brings this player's sidebar up to date. {@code redisplay}: put ours back in the slot even if unchanged. */
    void refresh(ServerPlayer player, boolean redisplay) {
        UUID id = player.getUUID();
        Scoreboard board = player.level().getServer().getScoreboard();
        List<String> before = shown.get(id);
        if (!prefs.shown(id) || otherSidebar(board, player)) {
            if (before != null) {
                shown.remove(id);
                send.accept(player, new ClientboundSetObjectivePacket(objective(), ClientboundSetObjectivePacket.METHOD_REMOVE));
            }
            return;
        }
        var lifetime = s.lifetimeValor;
        List<StatsBoard.Line> lines = StatsBoard.lines(s.economy.getBalance(id, s.coin()),
                s.economy.getBalance(id, s.valor()), lifetime == null ? 0 : lifetime.of(id), renown(id), elo(board, player));
        boolean glyphs = icons && !bedrock(id);
        List<String> names = new ArrayList<>(lines.size());
        for (StatsBoard.Line line : lines) names.add(line.text());
        if (before == null) {
            Objective objective = objective();
            send.accept(player, new ClientboundSetObjectivePacket(objective, ClientboundSetObjectivePacket.METHOD_ADD));
            send.accept(player, new ClientboundSetDisplayObjectivePacket(DisplaySlot.SIDEBAR, objective));
        } else if (redisplay) {
            send.accept(player, new ClientboundSetDisplayObjectivePacket(DisplaySlot.SIDEBAR, objective()));
        }
        for (int i = 0; i < lines.size(); i++) {
            String name = names.get(i);
            if (before != null && i < before.size() && before.get(i).equals(name)) continue;
            if (before != null && i < before.size()) {
                send.accept(player, new ClientboundResetScorePacket(before.get(i), OBJECTIVE));
            }
            send.accept(player, new ClientboundSetScorePacket(name, OBJECTIVE, lines.size() - i,
                    Optional.of(render(lines.get(i), glyphs)), Optional.of(BlankFormat.INSTANCE)));
        }
        shown.put(id, List.copyOf(names));
    }

    StatsBoard prefs() {
        return prefs;
    }

    /** For tests: the lines this player's client holds, or null when ours is not shown. */
    List<String> shownTo(UUID player) {
        return shown.get(player);
    }

    /**
     * A Bedrock player: Floodgate's own answer when it is on the server (so a Bedrock player linked to a Java account
     * counts), else the Floodgate UUID shape, whose top half is zero; no Java account has one.
     */
    static boolean bedrock(UUID id) {
        if (id.getMostSignificantBits() == 0) return true;
        java.lang.reflect.Method check = floodgate();
        if (check == null) return false;
        try {
            Object api = FLOODGATE_INSTANCE.invoke(null);
            return api != null && Boolean.TRUE.equals(check.invoke(api, id));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    private static java.lang.reflect.Method FLOODGATE_INSTANCE;
    private static java.lang.reflect.Method FLOODGATE_CHECK;
    private static boolean floodgateLooked;

    /** FloodgateApi.isFloodgatePlayer, found once by reflection so Currency needs no Floodgate jar. */
    private static synchronized java.lang.reflect.Method floodgate() {
        if (!floodgateLooked) {
            floodgateLooked = true;
            if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("floodgate")) {
                try {
                    Class<?> api = Class.forName("org.geysermc.floodgate.api.FloodgateApi");
                    FLOODGATE_INSTANCE = api.getMethod("getInstance");
                    FLOODGATE_CHECK = api.getMethod("isFloodgatePlayer", UUID.class);
                } catch (ReflectiveOperationException | LinkageError e) {
                    CharterCurrencyMod.LOG.warn("Floodgate is present but its API could not be found; Bedrock is told "
                            + "apart by UUID only: {}", e.toString());
                }
            }
        }
        return FLOODGATE_CHECK;
    }

    private Long renown(UUID id) {
        try {
            Optional<String> kingdom = s.kingdoms.source().kingdomOf(id);
            return kingdom.map(s.treasury::renown).orElse(null);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Integer elo(Scoreboard board, ServerPlayer player) {
        Objective objective = board.getObjective(ELO_OBJECTIVE);
        if (objective == null) return null;
        ReadOnlyScoreInfo info = board.getPlayerScoreInfo(player, objective);
        return info == null ? null : info.value();
    }

    private static Objective objective() {
        return new Objective(BOARD, OBJECTIVE, ObjectiveCriteria.DUMMY,
                Component.literal(StatsBoard.TITLE).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD),
                ObjectiveCriteria.RenderType.INTEGER, false, BlankFormat.INSTANCE);
    }

    static Component render(StatsBoard.Line line, boolean glyphs) {
        ChatFormatting colour = switch (line.colour()) {
            case "gold" -> ChatFormatting.GOLD;
            case "light_purple" -> ChatFormatting.LIGHT_PURPLE;
            case "aqua" -> ChatFormatting.AQUA;
            case "yellow" -> ChatFormatting.YELLOW;
            default -> ChatFormatting.DARK_GRAY;
        };
        if (line.value() == null) return Component.literal(line.label()).withStyle(colour);
        MutableComponent out = Component.empty();
        if (glyphs && line.icon() != 0) {
            // White, so the text colour does not tint the icon; a space after it, as ScoreboardPL lays it out.
            out.append(Component.literal(String.valueOf(line.icon())).withStyle(Style.EMPTY.withColor(ChatFormatting.WHITE)
                    .withFont(new FontDescription.Resource(Identifier.parse(StatsBoard.FONT)))));
            out.append(Component.literal(" "));
        }
        out.append(Component.literal(line.label() + " ").withStyle(ChatFormatting.WHITE));
        return out.append(Component.literal(line.value()).withStyle(colour));
    }
}
