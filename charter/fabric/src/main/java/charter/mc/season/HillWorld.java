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
 * King of the Hill in the world (rules in {@link Hill}). A banner stands where staff start it: white, grey while a
 * kingdom raises its flag, then that kingdom's own banner. Breaking it is the only way to play, and it never breaks as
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
    /** What the flag shows now: a holder id, "grey", "white"; so it is only rebuilt when it changes. */
    private static String dressed;

    private HillWorld() {
    }

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (!CharterServer.running()) return;
            if (++ticks % EVERY_TICKS == 0) tend(server);
        });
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
            return;
        }
        if (level == null) return;
        if (!h.built) build(level, h);
        List<String> said = Hill.pass(h, rt.knobs, rt.clock.now(), raiserNear(rt, level, h));
        rt.state.season.touched();
        for (String what : said) tell(server, rt, h, what);
        dress(server, rt, level, h);
        drawBar(server, rt, level, h);
        if (!h.running) {
            announceEnd(server, rt, h);
            takeDown(level, h);
            if (bar != null) {
                bar.removeAllPlayers();
                bar = null;
            }
        }
    }

    private static boolean raiserNear(CharterRuntime rt, ServerLevel level, HillBook h) {
        if (h.raising == null) return false;
        double r = rt.knobs.hillNearBlocks;
        for (ServerPlayer p : level.players()) {
            if (!p.isAlive() || p.isSpectator()) continue;
            if (!h.raising.equals(Hill.sideOf(rt.state, new PlayerId(p.getUUID())))) continue;
            if (p.distanceToSqr(h.flagX + 0.5, h.flagY, h.flagZ + 0.5) <= r * r) return true;
        }
        return false;
    }

    private static void tell(MinecraftServer server, CharterRuntime rt, HillBook h, String what) {
        switch (what) {
            case "raised" -> area(server, rt, h, Text.get("hill.raised", "kingdom", rt.describe.org(h.holder)), ChatFormatting.GOLD);
            case "faded" -> area(server, rt, h, Text.get("hill.faded"), ChatFormatting.GRAY);
            case "bell" -> {
                OrgId leader = Hill.leader(h);
                if (h.winner == null && leader != null) {
                    area(server, rt, h, Text.get("hill.overtime", "kingdom", rt.describe.org(leader)), ChatFormatting.RED);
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

    /** The bar's words now: the leaders and the clock, or the overtime line. Plain text so Bedrock reads it. */
    public static String barText(CharterRuntime rt, HillBook h, long now) {
        List<String> parts = new ArrayList<>();
        int n = 0;
        for (Map.Entry<OrgId, Long> e : Hill.board(h)) {
            if (n++ == 3) break;
            parts.add(rt.describe.org(e.getKey()) + " " + Hill.clock(e.getValue()));
        }
        String times = parts.isEmpty() ? Text.get("hill.bar.nobody") : String.join(" | ", parts);
        if (h.overtime) {
            OrgId leader = Hill.leader(h);
            String lead = leader == null ? Text.get("hill.bar.overtime_none")
                    : leader.equals(h.holder) && h.raising == null ? Text.get("hill.bar.overtime_holds", "kingdom", rt.describe.org(leader))
                    : Text.get("hill.overtime", "kingdom", rt.describe.org(leader));
            return lead + "  " + Text.get("hill.bar.left", "time", Hill.clock(h.capAt - now)) + "  " + times;
        }
        String flag = h.raising != null ? Text.get("hill.bar.raising", "kingdom", rt.describe.org(h.raising),
                "seconds", Math.max(0, rt.knobs.hillHoldSeconds - h.raisedMillis / 1000))
                : h.holder != null ? Text.get("hill.bar.holds", "kingdom", rt.describe.org(h.holder)) : Text.get("hill.bar.white");
        return Text.get("hill.bar.left", "time", Hill.clock(h.bellAt - now)) + "  " + flag + "  " + times;
    }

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

    /** The banner shows the holder, grey while a raise runs, white before anyone holds it. */
    private static void dress(MinecraftServer server, CharterRuntime rt, ServerLevel level, HillBook h) {
        BlockPos at = pos(h);
        if (!level.isLoaded(at)) return;
        String want = h.raising != null ? "grey" : h.holder == null ? "white" : h.holder.toString();
        boolean standing = level.getBlockState(at).is(net.minecraft.tags.BlockTags.BANNERS);
        if (standing && want.equals(dressed)) return;
        var org = h.raising != null || h.holder == null ? null : rt.state.org(h.holder).orElse(null);
        ItemStack stack = h.raising != null ? new ItemStack(Items.BANNER.gray())
                : org == null ? new ItemStack(Items.BANNER.white())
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
        Hill.Broke broke = Hill.breakFlag(h, rt.knobs, rt.clock.now(), side);
        rt.state.season.touched();
        dressed = null;
        dress(level.getServer(), rt, level, h);
        MinecraftServer server = level.getServer();
        switch (broke) {
            case REFUSED -> Cues.actionBar(player, Chat.reason(refused), ChatFormatting.RED);
            case SNAPPED_BACK -> area(server, rt, h, Text.get("hill.snapped", "kingdom", rt.describe.org(side)), ChatFormatting.YELLOW);
            case RAISING, RESTARTED -> area(server, rt, h, Text.get("hill.raising", "kingdom", rt.describe.org(side),
                    "seconds", rt.knobs.hillHoldSeconds), ChatFormatting.YELLOW);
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
        tend(ctx.getSource().getServer());
        int length = minutes > 0 ? minutes : rt.knobs.hillMinutes;
        ctx.getSource().getServer().getPlayerList().broadcastSystemMessage(Component.literal(Text.get("hill.started",
                "name", name, "x", x, "z", z, "minutes", length)).withStyle(ChatFormatting.GOLD), false);
        CharterMod.LOG.info("King of the Hill started at {} {} {} {} for {} minutes", dimension, x, y, z, length);
        return 1;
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
