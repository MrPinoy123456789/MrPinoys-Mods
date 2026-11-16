package charter.mc.season;

import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.CharterMod;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.book.Cues;
import charter.mc.cmd.Chat;
import charter.mc.land.Protection;
import charter.season.hill.Hill;
import charter.season.hill.HillBook;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * King of the Hill in the world (rules in {@link Hill}). A banner stands where staff start it: white, then the banner of
 * whichever kingdom last broke it. Breaking it is the only way to play, and it never breaks as
 * a block. Everyone within {@code hillAreaBlocks} sees a boss bar with the clock and the leaders. The end is told to
 * the whole server and the log. Nothing here touches the outpost season.
 *
 * <pre>
 *   /charter admin hill start &lt;spot name | here&gt; [minutes]
 *   /charter admin hill stop
 *   /charter admin hill status
 * </pre>
 */
public final class HillWorld {

    private static final int EVERY_TICKS = 20;
    private static int ticks;
    private static ServerBossEvent bar;
    /** What the flag shows now: a holder id or "white"; so it is only rebuilt when it changes. */
    private static String dressed;
    /** The hill on every locator bar in its world: players sent the marker, and its id for this event. */
    private static final java.util.Set<UUID> MARKED = new java.util.HashSet<>();
    private static UUID markerId;
    /** Gold, the event's colour on the locator bar. */
    static final int MARKER_COLOUR = 0xFFAA00;
    /** A flag changing hands is told on screen at most once in this many milliseconds; chat still says every one. */
    static final long TAKE_CUE_MILLIS = 5_000;
    private static long lastTakeCue;
    /** The event whose last minute was told (its start time). */
    private static long minuteToldFor = -1;
    /** For tests: the last cue's title key. */
    private static String lastCue = "";

    private HillWorld() {
    }

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (!CharterServer.running()) return;
            if (++ticks % EVERY_TICKS == 0) tend(server);
        });
        // Back up with a hill running: the event was paused for the downtime (owner, 2026-11-16).
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            CharterRuntime rt = rt();
            if (rt == null) return;
            long down = Hill.resume(rt.state.season.hill, rt.clock.now());
            if (down > 0) {
                rt.state.season.touched();
                CharterMod.LOG.info("King of the Hill paused for {} s of downtime; it picks up where it left off", down / 1000);
            }
        });
        // A client may drop its waypoints on a respawn, a world change or a relog: the next pass sends the marker again.
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> MARKED.remove(handler.player.getUUID()));
        net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.AFTER_RESPAWN.register((old, fresh, alive) -> MARKED.remove(fresh.getUUID()));
        net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, from, to) -> MARKED.remove(player.getUUID()));
    }

    private static CharterRuntime rt() {
        return CharterServer.runtime();
    }

    // ---- the clock ----

    /** One pass: the rules move on, the flag shows its colour, the bar is redrawn; the end is told and taken down. */
    public static void tend(MinecraftServer server) {
        CharterRuntime rt = rt();
        if (rt == null) return;
        HillBook h = rt.state.season.hill;
        ServerLevel level = level(server, h);
        if (!h.running) {
            if (h.built && level != null) takeDown(level, h);
            if (bar != null) {
                bar.removeAllPlayers();
                bar = null;
            }
            unmarkAll(server);
            return;
        }
        if (level == null) return;
        if (!h.built) build(level, h);
        List<String> said = Hill.pass(h, rt.knobs, rt.clock.now());
        rt.state.season.touched();
        for (String what : said) tell(server, rt, h, what);
        long now = rt.clock.now();
        if (h.running && !h.overtime && h.bellAt - now <= 60_000 && minuteToldFor != h.startedAt) {
            minuteToldFor = h.startedAt;
            OrgId leader = Hill.leader(h);
            cue(audience(server, rt, h, false), "hill.cue.minute_title", leader == null ? Text.get("hill.cue.minute_none")
                    : Text.get("hill.cue.minute_sub", "kingdom", rt.describe.org(leader)), ChatFormatting.YELLOW, "block.note_block.xylophone", 1.2f);
        }
        dress(server, rt, level, h);
        drawBar(server, rt, level, h);
        mark(server, h);
        if (!h.running) {
            announceEnd(server, rt, h);
            takeDown(level, h);
            if (bar != null) {
                bar.removeAllPlayers();
                bar = null;
            }
            unmarkAll(server);
        }
    }

    private static void tell(MinecraftServer server, CharterRuntime rt, HillBook h, String what) {
        switch (what) {
            case "bell" -> {
                OrgId leader = Hill.leader(h);
                if (h.winner == null && leader != null) {
                    area(server, rt, h, Text.get("hill.overtime", "kingdom", rt.describe.org(leader)), ChatFormatting.RED);
                    cue(audience(server, rt, h, false), "hill.cue.overtime_title",
                            Text.get("hill.cue.overtime_sub", "kingdom", rt.describe.org(leader)), ChatFormatting.RED, "item.goat_horn.sound.0", 1.0f);
                } else if (h.winner == null) {
                    // Nobody on the board: the first take wins, and that is said (UX review, B).
                    area(server, rt, h, Text.get("hill.overtime_none"), ChatFormatting.RED);
                    cue(audience(server, rt, h, true), "hill.cue.overtime_title", Text.get("hill.cue.overtime_first"), ChatFormatting.RED,
                            "item.goat_horn.sound.0", 1.0f);
                }
            }
            default -> {
            }
        }
    }

    private static void announceEnd(MinecraftServer server, CharterRuntime rt, HillBook h) {
        List<String> parts = new ArrayList<>();
        for (Map.Entry<OrgId, Long> e : Hill.board(h)) parts.add(rt.describe.org(e.getKey()) + " " + Hill.clock(e.getValue()));
        String board = parts.isEmpty() ? Text.get("hill.nobody") : String.join(", ", parts);
        String line = h.winner == null ? Text.get("hill.end_none", "board", board)
                : Text.get("hill.end", "kingdom", rt.describe.org(h.winner), "board", board);
        CharterMod.LOG.info("King of the Hill {} ended ({}): {}", h.name, h.endedBy, line);
        server.getPlayerList().broadcastSystemMessage(Component.literal(line).withStyle(ChatFormatting.GOLD), false);
        List<ServerPlayer> who = audience(server, rt, h, false);
        if (h.winner != null) {
            List<ServerPlayer> winners = new ArrayList<>();
            for (ServerPlayer p : who) if (h.winner.equals(Hill.sideOf(rt.state, new PlayerId(p.getUUID())))) winners.add(p);
            who.removeAll(winners);
            cue(winners, "hill.cue.won_title", Text.get("hill.cue.won_sub", "kingdom", rt.describe.org(h.winner)), ChatFormatting.GOLD,
                    "ui.toast.challenge_complete", 1.0f, true);
            cue(who, "hill.cue.decided_title", Text.get("hill.cue.decided_sub", "kingdom", rt.describe.org(h.winner)), ChatFormatting.YELLOW,
                    "block.bell.resonate", 1.0f, true);
        } else {
            cue(who, "hill.cue.over_title", Text.get("stopped".equals(h.endedBy) ? "hill.cue.stopped_sub" : "hill.cue.over_sub"),
                    ChatFormatting.GRAY, "block.beacon.deactivate", 1.0f, true);
        }
    }

    // ---- on screen and by ear (owner, 2026-11-15: "need audio cues and text on the screen") ----

    /**
     * Who hears a moment: everyone near the hill, and every online member of a kingdom taking part (on the board or
     * holding the flag) wherever they are; with {@code world}, everyone in the hill's world too.
     */
    static List<ServerPlayer> audience(MinecraftServer server, CharterRuntime rt, HillBook h, boolean world) {
        java.util.Set<OrgId> taking = new java.util.HashSet<>(h.time.keySet());
        if (h.holder != null) taking.add(h.holder);
        double r = rt.knobs.hillAreaBlocks;
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            boolean here = Protection.dimension(p.level()).equals(h.dimension);
            boolean near = here && p.distanceToSqr(h.flagX + 0.5, h.flagY, h.flagZ + 0.5) <= r * r;
            OrgId side = Hill.sideOf(rt.state, new PlayerId(p.getUUID()));
            if ((world && here) || near || (side != null && taking.contains(side))) out.add(p);
        }
        return out;
    }

    /**
     * A title (short, so it fits a Bedrock screen; the timers stay on the bar above it) with a subtitle and one vanilla
     * sound, so Java and Bedrock both hear it with no pack.
     */
    static void cue(List<ServerPlayer> who, String titleKey, String subtitle, ChatFormatting colour, String sound, float pitch) {
        cue(who, titleKey, subtitle, colour, sound, pitch, true);
    }

    /**
     * As above; {@code withSound} false sends the title only. A player who is downed, held or in a duel keeps their own
     * title (UX review, F): they get the sound and the bar, not the hill's words over theirs.
     */
    static void cue(List<ServerPlayer> who, String titleKey, String subtitle, ChatFormatting colour, String sound, float pitch, boolean withSound) {
        if (who.isEmpty()) return;
        lastCue = titleKey;
        var event = BuiltInRegistries.SOUND_EVENT.get(Identifier.withDefaultNamespace(sound)).orElse(null);
        if (event == null && UNHEARD.add(sound)) CharterMod.LOG.warn("King of the Hill: no sound {} on this server", sound);
        if (!withSound) event = null;
        String title = Text.get(titleKey);
        for (ServerPlayer p : who) {
            boolean busy = charter.mc.combat.Capture.busy(p) || charter.mc.justice.Jail.held(new PlayerId(p.getUUID()))
                    || charter.mc.duel.Duels.inDuel(p);
            if (!busy) {
                p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket(5, 50, 10));
                p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket(Component.literal(subtitle).withStyle(ChatFormatting.WHITE)));
                p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket(Component.literal(title).withStyle(colour)));
            }
            if (event != null) {
                p.connection.send(new net.minecraft.network.protocol.game.ClientboundSoundPacket(event, net.minecraft.sounds.SoundSource.MASTER,
                        p.getX(), p.getY(), p.getZ(), 1.0f, pitch, p.getRandom().nextLong()));
            }
        }
    }

    /** Sound ids not found, each logged once. */
    private static final java.util.Set<String> UNHEARD = new java.util.HashSet<>();

    /** For tests: the last cue's title key. */
    public static String lastCue() {
        return lastCue;
    }

    /** The event started: everyone in the hill's world sees it. */
    static void cueStart(MinecraftServer server, CharterRuntime rt, HillBook h) {
        if (h.bellAt - h.startedAt <= 60_000) minuteToldFor = h.startedAt;
        cue(audience(server, rt, h, true), "hill.cue.start_title", Text.get("hill.cue.start_sub", "x", h.flagX, "z", h.flagZ),
                ChatFormatting.GOLD, "block.bell.use", 1.0f);
    }

    /**
     * The flag changed hands: the title every time, so screens always show who has it now; the sound at most once every
     * few seconds, so a flag flipping back and forth never spams the ear (UX review, A).
     */
    static void cueTaken(MinecraftServer server, CharterRuntime rt, HillBook h, OrgId taker, OrgId from) {
        long now = rt.clock.now();
        boolean sound = now - lastTakeCue >= TAKE_CUE_MILLIS;
        if (sound) lastTakeCue = now;
        String sub = from == null ? Text.get("hill.cue.taken_first", "kingdom", rt.describe.org(taker))
                : Text.get("hill.cue.taken_sub", "kingdom", rt.describe.org(taker), "old", rt.describe.org(from));
        List<ServerPlayer> who = audience(server, rt, h, false);
        List<ServerPlayer> losers = new ArrayList<>();
        for (ServerPlayer p : who) {
            if (from != null && from.equals(Hill.sideOf(rt.state, new PlayerId(p.getUUID())))) losers.add(p);
        }
        who.removeAll(losers);
        cue(who, "hill.cue.taken_title", sub, ChatFormatting.GOLD, "block.note_block.pling", 1.4f, sound);
        cue(losers, "hill.cue.lost_title", sub, ChatFormatting.RED, "block.note_block.bass", 0.7f, sound);
    }

    // ---- the locator bar (owner, 2026-11-15) ----

    /**
     * The hill as a gold marker on the locator bar of everyone in its world, sent as waypoint packets with no entity, so
     * nothing can be hit, pushed or seen, and nothing outlives the event or a restart. A player who joins or comes into
     * the world gets it on the next pass; one who leaves the world loses it.
     */
    static void mark(MinecraftServer server, HillBook h) {
        if (markerId == null) markerId = UUID.nameUUIDFromBytes(("charter-hill-" + h.startedAt).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var icon = new net.minecraft.world.waypoints.Waypoint.Icon();
        icon.color = java.util.Optional.of(MARKER_COLOUR);
        var at = new net.minecraft.core.Vec3i(h.flagX, h.flagY, h.flagZ);
        java.util.Set<UUID> here = new java.util.HashSet<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!Protection.dimension(p.level()).equals(h.dimension)) continue;
            here.add(p.getUUID());
            if (MARKED.add(p.getUUID())) {
                p.connection.send(net.minecraft.network.protocol.game.ClientboundTrackedWaypointPacket.addWaypointPosition(markerId, icon, at));
            }
        }
        for (UUID id : List.copyOf(MARKED)) {
            if (here.contains(id)) continue;
            MARKED.remove(id);
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p != null) p.connection.send(net.minecraft.network.protocol.game.ClientboundTrackedWaypointPacket.removeWaypoint(markerId));
        }
    }

    static void unmarkAll(MinecraftServer server) {
        if (markerId != null) {
            for (UUID id : MARKED) {
                ServerPlayer p = server.getPlayerList().getPlayer(id);
                if (p != null) p.connection.send(net.minecraft.network.protocol.game.ClientboundTrackedWaypointPacket.removeWaypoint(markerId));
            }
        }
        MARKED.clear();
        markerId = null;
    }

    /** For tests: whether this player has the hill on their locator bar. */
    public static boolean marked(ServerPlayer p) {
        return MARKED.contains(p.getUUID());
    }

    /** A line to everyone within the hill's area. */
    private static void area(MinecraftServer server, CharterRuntime rt, HillBook h, String line, ChatFormatting colour) {
        ServerLevel level = level(server, h);
        if (level == null) return;
        double r = rt.knobs.hillAreaBlocks;
        for (ServerPlayer p : level.players()) {
            if (p.distanceToSqr(h.flagX + 0.5, h.flagY, h.flagZ + 0.5) <= r * r) {
                p.sendSystemMessage(Component.literal(line).withStyle(colour));
            }
        }
    }

    // ---- the bar ----

    /**
     * The bar's words, kept short (owner, 2026-11-13): "3:41 | Aurelia holds | Aurelia 1:56, Azurius 0:40", and in
     * overtime the same with the clock marked: "OVERTIME 4:32 | Azurius holds | Aurelia 1:56, Azurius 0:40" (the clock is
     * the time left to the end). The kingdoms' count-up times stay in overtime (owner, 2026-11-15); the leader is the
     * first of them. Plain text so Bedrock reads it.
     */
    public static String barText(CharterRuntime rt, HillBook h, long now) {
        String flag = h.holder != null ? Text.get("hill.bar.holds", "kingdom", short_(rt, h.holder)) : Text.get("hill.bar.white");
        if (h.overtime) {
            // Overtime: who leads, by the rule's own leader (a tie goes to the holder), with their time (UX review, D).
            OrgId leader = Hill.leader(h);
            String out = Text.get("hill.bar.overtime", "time", Hill.clock(h.capAt - now)) + " | " + flag;
            if (leader == null) return out;
            return out + " | " + Text.get("hill.bar.leads", "kingdom", short_(rt, leader), "time", Hill.clock(h.time.getOrDefault(leader, 0L)));
        }
        List<String> parts = new ArrayList<>();
        for (Map.Entry<OrgId, Long> e : Hill.board(h)) {
            if (parts.size() == 2) break;
            parts.add(short_(rt, e.getKey()) + " " + Hill.clock(e.getValue()));
        }
        String out = Hill.clock(h.bellAt - now) + " | " + flag;
        return parts.isEmpty() ? out : out + " | " + String.join(", ", parts);
    }

    /** A kingdom's name on the bar, clipped to {@link #BAR_NAME} letters so the whole line fits a Bedrock screen. */
    static String short_(CharterRuntime rt, OrgId org) {
        String n = rt.describe.org(org);
        return n.length() <= BAR_NAME ? n : n.substring(0, BAR_NAME);
    }

    static final int BAR_NAME = 12;

    private static void drawBar(MinecraftServer server, CharterRuntime rt, ServerLevel level, HillBook h) {
        long now = rt.clock.now();
        if (bar == null) bar = new ServerBossEvent(UUID.randomUUID(), Component.literal(""), BossEvent.BossBarColor.YELLOW, BossEvent.BossBarOverlay.PROGRESS);
        bar.setName(Component.literal(barText(rt, h, now)));
        bar.setColor(h.overtime ? BossEvent.BossBarColor.RED : BossEvent.BossBarColor.YELLOW);
        long length = h.overtime ? h.capAt - h.bellAt : h.bellAt - h.startedAt;
        long left = h.overtime ? h.capAt - now : h.bellAt - now;
        bar.setProgress(length <= 0 ? 0f : (float) Math.max(0, Math.min(1, left / (double) length)));
        double r = rt.knobs.hillAreaBlocks;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            boolean near = p.level() == level && p.distanceToSqr(h.flagX + 0.5, h.flagY, h.flagZ + 0.5) <= r * r;
            if (near) bar.addPlayer(p);
            else bar.removePlayer(p);
        }
    }

    /** For tests: the bar, or null when no hill runs. */
    public static ServerBossEvent bar() {
        return bar;
    }

    // ---- the flag ----

    static ServerLevel level(MinecraftServer server, HillBook h) {
        if (h.dimension == null) return null;
        for (ServerLevel l : server.getAllLevels()) {
            if (Protection.dimension(l).equals(h.dimension)) return l;
        }
        return null;
    }

    private static BlockPos pos(HillBook h) {
        return new BlockPos(h.flagX, h.flagY, h.flagZ);
    }

    private static void build(ServerLevel level, HillBook h) {
        BlockPos at = pos(h);
        if (!level.isLoaded(at)) return;
        BlockState was = level.getBlockState(at);
        h.replaced = was.is(net.minecraft.tags.BlockTags.BANNERS) ? "minecraft:air" : BuiltInRegistries.BLOCK.getKey(was.getBlock()).toString();
        h.built = true;
        dressed = null;
    }

    private static void takeDown(ServerLevel level, HillBook h) {
        BlockPos at = pos(h);
        if (!level.isLoaded(at)) return;
        var block = h.replaced == null ? null : BuiltInRegistries.BLOCK.getOptional(Identifier.tryParse(h.replaced)).orElse(null);
        level.setBlockAndUpdate(at, block == null ? net.minecraft.world.level.block.Blocks.AIR.defaultBlockState() : block.defaultBlockState());
        h.built = false;
        dressed = null;
    }

    /** A kingdom's banner changed: the hill's flag is put up again on the next pass. */
    public static void redress() {
        dressed = null;
    }

    /** The banner shows the holder, white before anyone holds it. */
    private static void dress(MinecraftServer server, CharterRuntime rt, ServerLevel level, HillBook h) {
        BlockPos at = pos(h);
        if (!level.isLoaded(at)) return;
        String want = h.holder == null ? "white" : h.holder.toString();
        boolean standing = level.getBlockState(at).is(net.minecraft.tags.BlockTags.BANNERS);
        if (standing && want.equals(dressed)) return;
        var org = h.holder == null ? null : rt.state.org(h.holder).orElse(null);
        ItemStack stack = org == null ? new ItemStack(Items.BANNER.white())
                : charter.mc.book.NexusItems.bannerStack(org.people.banner, server.registryAccess());
        BlockState state = ((BlockItem) stack.getItem()).getBlock().defaultBlockState();
        level.setBlockAndUpdate(at, state);
        if (level.getBlockEntity(at) instanceof net.minecraft.world.level.block.entity.BannerBlockEntity banner) {
            banner.applyComponentsFromItemStack(stack);
            banner.setChanged();
            level.sendBlockUpdated(at, state, state, 3);
        }
        dressed = want;
    }

    /** Whether this block is the running hill's flag. */
    public static boolean isFlag(Level level, BlockPos pos) {
        if (!CharterServer.running()) return false;
        HillBook h = rt().state.season.hill;
        return (h.running || h.built) && pos.getX() == h.flagX && pos.getY() == h.flagY && pos.getZ() == h.flagZ
                && Protection.dimension(level).equals(h.dimension);
    }

    /** Why this player may not break the flag now, or null. For the dig speed and the break. */
    public static charter.engine.Reason digRefusal(CharterRuntime rt, ServerPlayer player) {
        return Hill.breakRefusal(rt.state.season.hill, Hill.sideOf(rt.state, new PlayerId(player.getUUID())));
    }

    /** A player broke the flag: it never breaks as a block; the rules decide what it means. */
    public static void breakFlag(ServerPlayer player, ServerLevel level) {
        CharterRuntime rt = rt();
        HillBook h = rt.state.season.hill;
        OrgId side = Hill.sideOf(rt.state, new PlayerId(player.getUUID()));
        charter.engine.Reason refused = Hill.breakRefusal(h, side);
        OrgId before = h.holder;
        Hill.Broke broke = Hill.breakFlag(h, rt.knobs, rt.clock.now(), side);
        rt.state.season.touched();
        dressed = null;
        dress(level.getServer(), rt, level, h);
        MinecraftServer server = level.getServer();
        switch (broke) {
            case REFUSED -> Cues.actionBar(player, Chat.reason(refused), ChatFormatting.RED);
            case TAKEN -> {
                area(server, rt, h, Text.get("hill.raised", "kingdom", rt.describe.org(side)), ChatFormatting.GOLD);
                cueTaken(server, rt, h, side, before);
            }
        }
    }

    /** The player is near the running hill's flag: the flag's dig speed applies to them. */
    public static boolean nearFlag(CharterRuntime rt, ServerPlayer player) {
        HillBook h = rt.state.season.hill;
        if (!h.running || player.isSpectator() || !Protection.dimension(player.level()).equals(h.dimension)) return false;
        double r = rt.knobs.hillNearBlocks + 6;
        return player.distanceToSqr(h.flagX + 0.5, h.flagY, h.flagZ + 0.5) <= r * r;
    }

    public static BlockPos flagPos(CharterRuntime rt) {
        return pos(rt.state.season.hill);
    }

    // ---- staff commands ----

    public static LiteralArgumentBuilder<CommandSourceStack> admin() {
        return Commands.literal("hill")
                .executes(HillWorld::status)
                .then(Commands.literal("status").executes(HillWorld::status))
                .then(Commands.literal("stop").executes(HillWorld::stop))
                .then(Commands.literal("start")
                        .then(Commands.argument("where", StringArgumentType.string())
                                .executes(ctx -> start(ctx, 0))
                                .then(Commands.argument("minutes", IntegerArgumentType.integer(1, 600))
                                        .executes(ctx -> start(ctx, IntegerArgumentType.getInteger(ctx, "minutes"))))));
    }

    private static int start(CommandContext<CommandSourceStack> ctx, int minutes) {
        CharterRuntime rt = rt();
        String where = StringArgumentType.getString(ctx, "where");
        String dimension;
        int x;
        int y;
        int z;
        String name;
        if (where.equalsIgnoreCase("here")) {
            ServerPlayer player = ctx.getSource().getPlayer();
            if (player == null) return fail(ctx, Text.get("hill.admin.here_needs_player"));
            dimension = Protection.dimension(player.level());
            x = player.getBlockX();
            y = player.getBlockY();
            z = player.getBlockZ();
            name = Text.get("hill.admin.here_name");
        } else {
            var spot = rt.state.season.spots.stream().filter(s -> s.name.equalsIgnoreCase(where)).findFirst().orElse(null);
            if (spot == null) return fail(ctx, Text.get("hill.admin.no_spot", "name", where));
            // An outpost standing on the spot would clash with the hill and lose its flag when the hill ends (owner, 2026-11-16).
            if (outpostOn(rt, spot.id)) return fail(ctx, Text.get("hill.admin.outpost_spot", "name", spot.name));
            dimension = spot.chunk.dimension();
            x = spot.stood ? spot.x : spot.chunk.x() * 16 + 8;
            z = spot.stood ? spot.z : spot.chunk.z() * 16 + 8;
            ServerLevel level = level(ctx.getSource().getServer(), dimensionBook(dimension));
            y = spot.stood ? spot.y : level == null ? 64
                    : level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            name = spot.name;
        }
        var problem = Hill.start(rt.state.season.hill, rt.knobs, rt.clock.now(), name, dimension, x, y, z, minutes);
        if (problem != null) return fail(ctx, Chat.reason(problem));
        rt.state.season.touched();
        unmarkAll(ctx.getSource().getServer());
        tend(ctx.getSource().getServer());
        cueStart(ctx.getSource().getServer(), rt, rt.state.season.hill);
        int length = minutes > 0 ? minutes : rt.knobs.hillMinutes;
        String startLine = Text.get(where.equalsIgnoreCase("here") ? "hill.started_here" : "hill.started", "name", name, "x", x, "z", z,
                "minutes", Text.get(length == 1 ? "hill.minute_one" : "hill.minutes", "n", length));
        ctx.getSource().getServer().getPlayerList().broadcastSystemMessage(Component.literal(startLine).withStyle(ChatFormatting.GOLD), false);
        CharterMod.LOG.info("King of the Hill started at {} {} {} {} for {} minutes", dimension, x, y, z, length);
        return 1;
    }

    /** Whether an outpost stands on this spot in a running season. */
    public static boolean outpostOn(CharterRuntime rt, long spot) {
        return rt.state.season.running && rt.state.season.standingOn(spot).isPresent();
    }

    private static HillBook dimensionBook(String dimension) {
        HillBook b = new HillBook();
        b.dimension = dimension;
        return b;
    }

    private static int stop(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        HillBook h = rt.state.season.hill;
        if (!h.running) return fail(ctx, Chat.reason(Hill.NOT_RUNNING));
        Hill.stop(h, rt.clock.now());
        rt.state.season.touched();
        announceEnd(ctx.getSource().getServer(), rt, h);
        tend(ctx.getSource().getServer());
        return 1;
    }

    private static int status(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        HillBook h = rt.state.season.hill;
        String line = h.running ? Text.get("hill.admin.status", "name", h.name, "x", h.flagX, "y", h.flagY, "z", h.flagZ,
                "bar", barText(rt, h, rt.clock.now())) : Text.get("hill.admin.status_none");
        ctx.getSource().sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.YELLOW), false);
        return 1;
    }

    private static int fail(CommandContext<CommandSourceStack> ctx, String line) {
        ctx.getSource().sendFailure(Component.literal(line));
        return 0;
    }
}
