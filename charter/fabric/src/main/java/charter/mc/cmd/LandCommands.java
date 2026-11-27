package charter.mc.cmd;

import charter.engine.Actor;
import charter.engine.Outcome;
import charter.engine.Reason;
import charter.gov.Preset;
import charter.id.ChunkKey;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.land.CampPhase;
import charter.land.Claim;
import charter.land.ClaimKind;
import charter.land.Core;
import charter.land.actions.ClaimLand;
import charter.land.actions.Unclaim;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.land.LandItems;
import charter.mc.land.Protection;
import charter.org.OrgStatus;
import charter.org.actions.Found;
import charter.siege.SiegeRules;
import charter.time.Durations;
import charter.treasury.Currency;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Optional;

/**
 * Land on the typed surface (PLAN.md §7.3): the clickable chunk map, and the
 * operator tools {@code faction spawn}, {@code camp raise-now}, {@code perimeter
 * show} and {@code give}. Registered as a second {@code /charter} tree that
 * Brigadier merges with the one in {@link CharterCommands}.
 *
 * <pre>
 *   /charter map                          11 by 11 chunks around you; click to claim or unclaim
 *   /charter admin faction spawn &lt;name&gt; &lt;player&gt;   a ready lordship, funded, with a nexus and a banner for the player
 *   /charter admin faction shrink &lt;faction&gt; &lt;radius&gt; [apply]   shrink one keep to a smaller square; without apply, a dry run
 *   /charter admin faction openrace &lt;faction&gt; &lt;true|false&gt;   newcomers may pick its race without joining, kept in any kingdom
 *   /charter admin faction claims &lt;faction&gt; &lt;bonus&gt;   extra claims on top of the member allowance (0 clears it)
 *   /charter admin faction admin &lt;faction&gt; &lt;true|false&gt;   mark a kingdom as an admin kingdom (closed to new members, no claim cap or range limit, no upkeep, no wars on it)
 *   /charter admin camp raise-now         finish raising the nearest raising camp
 *   /charter admin give nexus|banner|book [player]
 * </pre>
 */
public final class LandCommands {

    public static final int MAP_RADIUS = 5;

    private LandCommands() {
    }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> dispatcher.register(
                Commands.literal("charter")
                        .then(Commands.literal("map").executes(ctx -> map(ctx)))
                        .then(Commands.literal("claim").executes(LandCommands::claimHere))
                        .then(Commands.literal("unclaim").executes(LandCommands::unclaimHere))
                        .then(admin())));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> admin() {
        return Commands.literal("admin")
                .requires(charter.mc.CharterPerms::admin)
                .then(Commands.literal("faction")
                        .then(Commands.literal("spawn").requires(Gate::devTools)
                                .then(Commands.argument("name", StringArgumentType.string())
                                        .then(Commands.argument("player", StringArgumentType.string())
                                                .suggests((c, b) -> SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(), b))
                                                .executes(LandCommands::spawn))))
                        .then(Commands.literal("create")
                                .then(Commands.argument("name", StringArgumentType.string())
                                        .then(Commands.argument("x", com.mojang.brigadier.arguments.IntegerArgumentType.integer())
                                                .then(Commands.argument("y", com.mojang.brigadier.arguments.IntegerArgumentType.integer())
                                                        .then(Commands.argument("z", com.mojang.brigadier.arguments.IntegerArgumentType.integer())
                                                                .executes(LandCommands::createKingdom))))))
                        .then(Commands.literal("createrace")
                                .then(Commands.argument("name", StringArgumentType.string())
                                        .executes(LandCommands::createRace)))
                        .then(Commands.literal("move")
                                .then(Commands.argument("faction", StringArgumentType.string()).suggests(Resolve::factions)
                                        .then(Commands.argument("x", com.mojang.brigadier.arguments.IntegerArgumentType.integer())
                                                .then(Commands.argument("y", com.mojang.brigadier.arguments.IntegerArgumentType.integer())
                                                        .then(Commands.argument("z", com.mojang.brigadier.arguments.IntegerArgumentType.integer())
                                                                .executes(LandCommands::moveKeep))))))
                        .then(Commands.literal("grow")
                                .executes(ctx -> growKeeps(ctx, null, false))
                                .then(Commands.literal("apply").executes(ctx -> growKeeps(ctx, null, true)))
                                .then(Commands.argument("faction", StringArgumentType.string()).suggests(Resolve::factions)
                                        .executes(ctx -> growKeeps(ctx, StringArgumentType.getString(ctx, "faction"), false))
                                        .then(Commands.literal("apply")
                                                .executes(ctx -> growKeeps(ctx, StringArgumentType.getString(ctx, "faction"), true)))))
                        .then(Commands.literal("shrink")
                                .then(Commands.argument("faction", StringArgumentType.string()).suggests(Resolve::factions)
                                        .then(Commands.argument("radius", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 64))
                                                .executes(ctx -> shrinkKeep(ctx, false))
                                                .then(Commands.literal("apply").executes(ctx -> shrinkKeep(ctx, true))))))
                        .then(Commands.literal("nexus")
                                .then(Commands.argument("faction", StringArgumentType.string()).suggests(Resolve::factions)
                                        .executes(ctx -> moveNexus(ctx, false))
                                        .then(Commands.argument("x", com.mojang.brigadier.arguments.IntegerArgumentType.integer())
                                                .then(Commands.argument("y", com.mojang.brigadier.arguments.IntegerArgumentType.integer())
                                                        .then(Commands.argument("z", com.mojang.brigadier.arguments.IntegerArgumentType.integer())
                                                                .executes(ctx -> moveNexus(ctx, true)))))))
                        .then(Commands.literal("add")
                                .then(Commands.argument("faction", StringArgumentType.string()).suggests(Resolve::factions)
                                        .then(Commands.argument("player", StringArgumentType.string())
                                                .suggests((c, b) -> SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(), b))
                                                .executes(LandCommands::addMember))))
                        .then(Commands.literal("joins")
                                .executes(ctx -> listJoins(ctx, null, null, charter.mc.JoinLog.SHOWN))
                                .then(Commands.argument("faction", StringArgumentType.string()).suggests(Resolve::factions)
                                        .executes(ctx -> {
                                            String name = StringArgumentType.getString(ctx, "faction");
                                            var found = Resolve.faction(rt(), name);
                                            if (found.isEmpty()) return fail(ctx, Text.get("land.admin.no_faction", "name", name));
                                            return listJoins(ctx, found.get().id, null, charter.mc.JoinLog.SHOWN);
                                        })))
                        .then(Commands.literal("howjoined")
                                .then(Commands.argument("player", StringArgumentType.string())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(), b))
                                        .executes(ctx -> {
                                            var target = Resolve.player(ctx, rt());
                                            if (target.isEmpty()) {
                                                return fail(ctx, Text.get("land.admin.no_player", "name", StringArgumentType.getString(ctx, "player")));
                                            }
                                            return listJoins(ctx, null, target.get().id(), Integer.MAX_VALUE);
                                        })))
                        .then(Commands.literal("leader")
                                .then(Commands.argument("faction", StringArgumentType.string()).suggests(Resolve::factions)
                                        .then(Commands.argument("player", StringArgumentType.string())
                                                .suggests((c, b) -> SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(), b))
                                                .executes(LandCommands::appointLeader))))
                        .then(Commands.literal("coleader")
                                .then(Commands.argument("faction", StringArgumentType.string()).suggests(Resolve::factions)
                                        .then(Commands.argument("player", StringArgumentType.string())
                                                .suggests((c, b) -> SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(), b))
                                                .executes(LandCommands::appointCoLeader))))
                        .then(Commands.literal("unlord")
                                .then(Commands.argument("faction", StringArgumentType.string()).suggests(Resolve::factions)
                                        .then(Commands.argument("player", StringArgumentType.string())
                                                .suggests((c, b) -> SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(), b))
                                                .executes(LandCommands::removeLord))))
                        .then(Commands.literal("race")
                                .then(Commands.argument("player", StringArgumentType.string())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(), b))
                                        .then(Commands.argument("race", StringArgumentType.string())
                                                .suggests((c, b) -> SharedSuggestionProvider.suggest(raceNames(), b))
                                                .executes(LandCommands::setRace))))
                        .then(Commands.literal("admin")
                                .then(Commands.argument("faction", StringArgumentType.string()).suggests(Resolve::factions)
                                        .then(Commands.argument("on", com.mojang.brigadier.arguments.BoolArgumentType.bool())
                                                .executes(LandCommands::adminKingdom))))
                        .then(Commands.literal("racename")
                                .then(Commands.argument("faction", StringArgumentType.string()).suggests(Resolve::factions)
                                        .then(Commands.argument("name", StringArgumentType.string())
                                                .executes(LandCommands::raceName))))
                        .then(Commands.literal("mixed")
                                .then(Commands.argument("faction", StringArgumentType.string()).suggests(Resolve::factions)
                                        .then(Commands.argument("on", com.mojang.brigadier.arguments.BoolArgumentType.bool())
                                                .executes(LandCommands::mixedRace))))
                        .then(Commands.literal("openrace")
                                .then(Commands.argument("faction", StringArgumentType.string()).suggests(Resolve::factions)
                                        .then(Commands.argument("on", com.mojang.brigadier.arguments.BoolArgumentType.bool())
                                                .executes(LandCommands::openRace))))
                        .then(Commands.literal("claims")
                                .then(Commands.argument("faction", StringArgumentType.string()).suggests(Resolve::factions)
                                        .then(Commands.argument("bonus", com.mojang.brigadier.arguments.IntegerArgumentType.integer(-1000, 100000))
                                                .executes(LandCommands::claimBonus)))))
                .then(Commands.literal("camp").requires(Gate::devTools)
                        .then(Commands.literal("raise-now").executes(LandCommands::raiseNow)))
                .then(Commands.literal("give")
                        .then(Commands.argument("what", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                        Gate.devTools() ? new String[]{"nexus", "banner", "book", "adminbook"} : new String[]{"banner", "book", "adminbook"}, b))
                                .executes(ctx -> give(ctx, ctx.getSource().getPlayerOrException()))
                                .then(Commands.argument("player", StringArgumentType.string())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(), b))
                                        .executes(ctx -> give(ctx, online(ctx))))));
    }

    private static CharterRuntime rt() {
        return CharterServer.runtime();
    }

    // ---- the map ----

    private static int map(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (!CharterServer.running()) return 0;
        showMap(player, player.chunkPosition().x(), player.chunkPosition().z());
        return 1;
    }

    /** Draws the map centred on a chunk. Public so a gametest can open it at a chosen place. */
    public static void showMap(ServerPlayer player, int centerX, int centerZ) {
        CharterRuntime rt = rt();
        String dimension = Protection.dimension(player.level());
        OrgId home = rt.state.membership(new PlayerId(player.getUUID())).map(m -> rt.state.root(m.org())).orElse(null);
        int hereX = player.chunkPosition().x();
        int hereZ = player.chunkPosition().z();

        java.util.function.Predicate<ChunkKey> claimable = claimable(rt, player);
        player.sendSystemMessage(Chat.header(Text.get("map.header", "x", centerX, "z", centerZ)));
        for (int dz = -MAP_RADIUS; dz <= MAP_RADIUS; dz++) {
            MutableComponent row = Component.empty();
            for (int dx = -MAP_RADIUS; dx <= MAP_RADIUS; dx++) {
                row.append(cell(rt, player, home, new ChunkKey(dimension, centerX + dx, centerZ + dz), hereX, hereZ, claimable));
            }
            player.sendSystemMessage(row);
        }
        player.sendSystemMessage(Chat.dim(Text.get("map.legend")));
        String used = claimsLine(rt, home);
        if (used != null) player.sendSystemMessage(Chat.line(used));
        MutableComponent moves = Component.literal("  ");
        moves.append(recentre(player, "map.north", centerX, centerZ - 2 * MAP_RADIUS - 1)).append(" ");
        moves.append(recentre(player, "map.south", centerX, centerZ + 2 * MAP_RADIUS + 1)).append(" ");
        moves.append(recentre(player, "map.west", centerX - 2 * MAP_RADIUS - 1, centerZ)).append(" ");
        moves.append(recentre(player, "map.east", centerX + 2 * MAP_RADIUS + 1, centerZ));
        player.sendSystemMessage(moves);
    }

    private static MutableComponent recentre(ServerPlayer player, String key, int x, int z) {
        return Chat.act(player, Text.get(key), Text.get("map.recentre_hover", "x", x, "z", z), p -> showMap(p, x, z));
    }

    /**
     * The chunks this player could claim right now: they hold the claim power and the land rules say yes (reach, the
     * keep side allowance, capacity, the member cap). The map marks only these (review 2026-11-13).
     */
    static java.util.function.Predicate<ChunkKey> claimable(CharterRuntime rt, ServerPlayer player) {
        Optional<OrgId> org = CharterCommands.orgOf(rt, player);
        if (org.isEmpty()) return chunk -> false;
        long now = rt.clock.now();
        boolean may = new charter.grant.AuthorityResolver(rt.state, now)
                .resolve(new charter.grant.Who.AsPlayer(new PlayerId(player.getUUID())), org.get(), charter.grant.Power.CLAIM,
                        charter.grant.ScopeNeed.NONE, false).ok();
        if (!may) return chunk -> false;
        var graph = new charter.land.LandGraph(rt.state, rt.knobs);
        return chunk -> graph.claimProblem(org.get(), chunk, now).isEmpty();
    }

    /** One chunk: a symbol, coloured by who holds it, with a hover and, where an action applies, a click. */
    private static MutableComponent cell(CharterRuntime rt, ServerPlayer player, OrgId home, ChunkKey chunk, int hereX, int hereZ,
                                         java.util.function.Predicate<ChunkKey> claimable) {
        var ref = rt.claims.at(chunk);
        boolean here = chunk.x() == hereX && chunk.z() == hereZ;
        String symbol;
        ChatFormatting colour;
        String hover;
        Runnable click = null;
        String label = null;
        if (ref == null) {
            // An admin kingdom claims anywhere, so every free chunk it may take is offered, beside its land or not.
            boolean anywhere = home != null && rt.state.org(home).map(o -> o.adminKingdom).orElse(false);
            boolean beside = home != null && (anywhere || java.util.stream.Stream.of(chunk.offset(1, 0), chunk.offset(-1, 0), chunk.offset(0, 1), chunk.offset(0, -1))
                    .anyMatch(n -> {
                        var next = rt.claims.at(n);
                        return next != null && rt.state.root(next.owner()).equals(home);
                    })) && claimable.test(chunk);
            symbol = beside ? "+" : ".";
            colour = beside ? ChatFormatting.YELLOW : ChatFormatting.DARK_GRAY;
            hover = Text.get(beside ? "map.free_claimable" : "map.free", "x", chunk.x(), "z", chunk.z());
            if (beside) {
                label = "claim " + chunk.x() + "," + chunk.z();
                click = () -> claim(player, chunk);
            }
        } else {
            boolean mine = home != null && rt.state.root(ref.owner()).equals(home);
            symbol = switch (ref.kind()) {
                case KEEP_CORE -> "K";
                case KEEP_RING -> "k";
                case CAMP -> "C";
                case OUTLYING -> "o";
            };
            colour = mine ? ChatFormatting.GREEN : ChatFormatting.RED;
            Claim claim = rt.state.claim(ref.claim()).orElse(null);
            hover = Text.get("map.claimed", "owner", rt.describe.org(ref.owner()), "kind", kindName(ref.kind()),
                    "detail", claim == null ? "" : detail(rt, claim));
            if (mine && ref.kind() == ClaimKind.OUTLYING) {
                label = "unclaim " + chunk.x() + "," + chunk.z();
                click = () -> unclaim(player, chunk);
                hover += " " + Text.get("map.click_unclaim");
            }
        }
        final String text = here ? "@" : symbol;
        MutableComponent out = Component.literal(" " + text + " ").withStyle(colour);
        if (here) out.withStyle(ChatFormatting.BOLD);
        final String finalHover = hover;
        if (click != null) {
            Runnable run = click;
            String token = CharterCommands.TOKENS.issue(player.getUUID(), label, System.currentTimeMillis(), p -> run.run());
            return out.withStyle(style -> style
                    .withClickEvent(new ClickEvent.RunCommand("/charter act " + token))
                    .withHoverEvent(new HoverEvent.ShowText(Component.literal(finalHover))));
        }
        return out.withStyle(style -> style.withHoverEvent(new HoverEvent.ShowText(Component.literal(finalHover))));
    }

    private static String kindName(ClaimKind kind) {
        return Text.get("map.kind." + kind.name().toLowerCase(java.util.Locale.ROOT));
    }

    /** The hold left on a farm, the phase of a camp, or nothing. */
    private static String detail(CharterRuntime rt, Claim claim) {
        if (claim.contested()) return Text.get("map.contested");
        if (claim.kind() == ClaimKind.CAMP && claim.core() != null) {
            return rt.state.core(claim.core()).map(c -> c.phase() == CampPhase.RAISING ? Text.get("map.raising") : "").orElse("");
        }
        return "";
    }

    /** "Claims: 0 of 1 used" for a kingdom held to its keep side, or null where it does not apply. */
    public static String claimsLine(CharterRuntime rt, OrgId kingdom) {
        if (kingdom == null || rt.knobs.keepClaims) return null;
        if (rt.state.org(kingdom).map(o -> o.adminKingdom || o.npc || o.raceOnly).orElse(true)) return null;
        var graph = new charter.land.LandGraph(rt.state, rt.knobs);
        int used = graph.keepSideUsed(kingdom);
        int allowed = graph.keepSideAllowance(kingdom);
        String line = Text.get("map.claims_used", "used", used, "allowed", allowed);
        // All used: where more come from (the Economy owner's Renown shop, Currency fe8802bf).
        return used >= allowed ? line + "\n" + Text.get("map.claims_buy") : line;
    }

    /** {@code /charter claim}: claims the chunk the player stands in, for players who cannot click the map (Bedrock). */
    private static int claimHere(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null || !CharterServer.running()) return 0;
        return claim(player, new ChunkKey(Protection.dimension(player.level()), player.chunkPosition().x(), player.chunkPosition().z()));
    }

    /** {@code /charter unclaim}: gives up the chunk the player stands in, the map's unclaim for Bedrock. */
    private static int unclaimHere(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null || !CharterServer.running()) return 0;
        return unclaim(player, new ChunkKey(Protection.dimension(player.level()), player.chunkPosition().x(), player.chunkPosition().z()));
    }

    private static int claim(ServerPlayer player, ChunkKey chunk) {
        CharterRuntime rt = rt();
        Optional<OrgId> org = CharterCommands.orgOf(rt, player);
        if (org.isEmpty()) {
            player.sendSystemMessage(Chat.bad(Text.get("page.no_org")));
            return 0;
        }
        // An admin kingdom's land is spawn land the moment it is claimed: one line says so.
        boolean spawn = rt.state.org(rt.state.root(org.get())).map(o -> o.adminKingdom).orElse(false);
        int done = CharterCommands.perform(player, new ClaimLand(org.get(), chunk),
                Text.get(spawn ? "map.claimed_done_spawn" : "map.claimed_done", "x", chunk.x(), "z", chunk.z()));
        if (done == 1) showMap(player, player.chunkPosition().x(), player.chunkPosition().z());
        return done;
    }

    private static int unclaim(ServerPlayer player, ChunkKey chunk) {
        CharterRuntime rt = rt();
        Optional<OrgId> org = CharterCommands.orgOf(rt, player);
        if (org.isEmpty()) {
            player.sendSystemMessage(Chat.bad(Text.get("page.no_org")));
            return 0;
        }
        int done = CharterCommands.perform(player, new Unclaim(org.get(), chunk), Text.get("map.unclaimed_done", "x", chunk.x(), "z", chunk.z()));
        if (done == 1) showMap(player, player.chunkPosition().x(), player.chunkPosition().z());
        return done;
    }

    // ---- operator tools ----

    private static int spawn(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CharterRuntime rt = rt();
        String name = StringArgumentType.getString(ctx, "name");
        ServerPlayer founder = online(ctx);
        if (founder == null) return fail(ctx, Text.get("land.admin.no_player", "name", StringArgumentType.getString(ctx, "player")));
        PlayerId id = new PlayerId(founder.getUUID());
        rt.state.touch(id, founder.getPlainTextName(), rt.clock.now());
        Outcome outcome = rt.engine.run(new Actor.Admin(ctx.getSource().getTextName()), new Found(id, name, Preset.LORDSHIP));
        if (outcome instanceof Outcome.Refused(Reason reason)) return fail(ctx, Chat.reason(reason));
        OrgId org = rt.state.membership(id).orElseThrow().org();
        rt.state.setStatus(org, OrgStatus.ACTIVE);
        // The operator's founding grant: the price of a keep and a first outpost, in Marks (nothing happens with no provider).
        rt.state.payment.credit(org.toString(), (long) rt.knobs.keepPriceMarks + rt.knobs.outpostDepositMarks, "admin_spawn");
        founder.getInventory().add(LandItems.nexus());
        founder.getInventory().add(LandItems.warBanner());
        return ok(ctx, Text.get("land.admin.spawned", "name", name.strip(), "player", founder.getPlainTextName()));
    }

    /** {@code faction create "<name>" <x> <y> <z>}: a kingdom with its keep and Nexus there and nobody in the Lord's seat. */
    private static int createKingdom(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        String name = StringArgumentType.getString(ctx, "name");
        var level = ctx.getSource().getServer().overworld();
        net.minecraft.core.BlockPos at = new net.minecraft.core.BlockPos(
                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "x"),
                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "y"),
                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "z"));
        level.getChunk(at.getX() >> 4, at.getZ() >> 4);
        ChunkKey chunk = charter.mc.land.Placement.chunkOf(level, at);
        Outcome outcome = rt.engine.run(new Actor.Admin(ctx.getSource().getTextName()),
                new charter.org.actions.CreateKingdom(name, chunk));
        if (outcome instanceof Outcome.Refused(Reason reason)) return fail(ctx, Chat.reason(reason));
        // The Nexus stands where the operator said, lifted clear of any ground the coordinates sit inside.
        net.minecraft.core.BlockPos nexus = at;
        while (!level.getBlockState(nexus).canBeReplaced() && nexus.getY() < level.getMaxY()) nexus = nexus.above();
        level.setBlockAndUpdate(nexus, net.minecraft.world.level.block.Blocks.LODESTONE.defaultBlockState());
        charter.mc.land.Placement.recordNexus(rt, level, nexus, chunk);
        rt.claims.rebuild();
        return ok(ctx, Text.get("land.admin.created", "name", name.strip(), "x", nexus.getX(), "y", nexus.getY(), "z", nexus.getZ()));
    }

    /** {@code faction createrace "<name>"}: a race with no kingdom, offered only to mercenaries. */
    private static int createRace(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        String name = StringArgumentType.getString(ctx, "name");
        Outcome outcome = rt.engine.run(new Actor.Admin(ctx.getSource().getTextName()), new charter.org.actions.CreateRace(name));
        if (outcome instanceof Outcome.Refused(Reason reason)) return fail(ctx, Chat.reason(reason));
        return ok(ctx, Text.get("land.admin.race_created", "name", name.strip()));
    }

    /** {@code faction move "<faction>" <x> <y> <z>}: the keep and its Nexus move there; members, race, treasury and history stay. */
    private static int moveKeep(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        String name = StringArgumentType.getString(ctx, "faction");
        var found = Resolve.faction(rt, name).filter(o -> o.isTopLevel());
        if (found.isEmpty()) return fail(ctx, Text.get("land.admin.no_faction", "name", name));
        var org = found.get();
        var keep = rt.state.coresOf(org.id).stream().filter(charter.land.Core::isKeep).findFirst();
        if (keep.isEmpty()) return fail(ctx, Text.get("land.admin.no_faction", "name", name));
        var level = ctx.getSource().getServer().overworld();
        net.minecraft.core.BlockPos at = new net.minecraft.core.BlockPos(
                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "x"),
                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "y"),
                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "z"));
        level.getChunk(at.getX() >> 4, at.getZ() >> 4);
        ChunkKey chunk = charter.mc.land.Placement.chunkOf(level, at);
        var fixtures = charter.mc.land.Fixtures.of(rt.state);
        var oldNexus = fixtures.first(keep.get().id, charter.mc.land.Fixtures.Kind.NEXUS);
        Outcome outcome = rt.engine.run(new Actor.Admin(ctx.getSource().getTextName()),
                new charter.land.actions.MoveKeep(org.id, chunk));
        if (outcome instanceof Outcome.Refused(Reason reason)) return fail(ctx, Chat.reason(reason));
        // A lodestone someone has lifted is not put back: the moved keep gets its new one below.
        charter.mc.land.NexusLift.cancel(ctx.getSource().getServer(), keep.get().id);
        // The old Nexus block goes, wherever it stood, and its record with it.
        net.minecraft.core.BlockPos old = oldNexus == null ? at : new net.minecraft.core.BlockPos(oldNexus.x(), oldNexus.y(), oldNexus.z());
        if (oldNexus != null) {
            var oldLevel = ctx.getSource().getServer().getLevel(net.minecraft.resources.ResourceKey.create(
                    net.minecraft.core.registries.Registries.DIMENSION, net.minecraft.resources.Identifier.parse(oldNexus.dimension())));
            if (oldLevel != null && oldLevel.getBlockState(old).is(net.minecraft.world.level.block.Blocks.LODESTONE)) {
                oldLevel.setBlockAndUpdate(old, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            }
            fixtures.remove(oldNexus);
        }
        net.minecraft.core.BlockPos nexus = at;
        while (!level.getBlockState(nexus).canBeReplaced() && nexus.getY() < level.getMaxY()) nexus = nexus.above();
        level.setBlockAndUpdate(nexus, net.minecraft.world.level.block.Blocks.LODESTONE.defaultBlockState());
        charter.mc.land.Placement.recordNexus(rt, level, nexus, chunk);
        rt.claims.rebuild();
        return ok(ctx, Text.get("land.admin.keep_moved", "name", org.name(), "x", nexus.getX(), "y", nexus.getY(), "z", nexus.getZ(),
                "ox", old.getX(), "oy", old.getY(), "oz", old.getZ()));
    }

    /**
     * {@code faction grow [<faction>] [apply]}: the one-time grow step. Without {@code apply} it lists, per player keep, the
     * chunks it would add or why it refuses, and changes nothing. With {@code apply} it lays the missing keep chunks down,
     * keeps stay where they are, and the state is saved. Set {@code keepRadiusChunks} first; the step grows to that.
     */
    private static int growKeeps(CommandContext<CommandSourceStack> ctx, String only, boolean apply) {
        CharterRuntime rt = rt();
        var graph = new charter.land.LandGraph(rt.state, rt.knobs);
        List<charter.land.LandGraph.GrowPlan> plans = new java.util.ArrayList<>(graph.growPlans());
        if (only != null) {
            var found = Resolve.faction(rt, only).filter(o -> o.isTopLevel());
            if (found.isEmpty()) return fail(ctx, Text.get("land.admin.no_faction", "name", only));
            plans.removeIf(p -> !p.owner().equals(found.get().id));
            if (plans.isEmpty()) return fail(ctx, Text.get("land.admin.grow_none"));
        }
        if (plans.isEmpty()) return fail(ctx, Text.get("land.admin.grow_none"));
        int size = Math.max(1, rt.knobs.keepRadiusChunks) * 2 + 1;
        if (!apply) ctx.getSource().sendSuccess(() -> Chat.line(Text.get("land.admin.grow_head", "size", size)), false);
        int grown = 0;
        int chunks = 0;
        int refused = 0;
        for (var plan : plans) {
            String name = rt.state.org(plan.owner()).map(o -> o.name()).orElse(plan.owner().toString());
            if (plan.refusal().isPresent()) {
                refused++;
                String line = Text.get("land.admin.grow_refused", "name", name, "reason", Chat.reason(plan.refusal().get()));
                if (apply) ctx.getSource().sendFailure(Chat.bad(line)); else ctx.getSource().sendSuccess(() -> Chat.line(line), false);
                continue;
            }
            if (plan.missing().isEmpty()) {
                String line = Text.get("land.admin.grow_full", "name", name, "size", size);
                ctx.getSource().sendSuccess(() -> Chat.line(line), false);
                continue;
            }
            if (!apply) {
                String line = Text.get("land.admin.grow_line", "name", name, "count", plan.missing().size(), "size", size);
                ctx.getSource().sendSuccess(() -> Chat.line(line), false);
                continue;
            }
            Outcome outcome = rt.engine.run(new Actor.Admin(ctx.getSource().getTextName()), new charter.land.actions.GrowKeep(plan.owner()));
            if (outcome instanceof Outcome.Refused(Reason reason)) {
                refused++;
                ctx.getSource().sendFailure(Chat.bad(Text.get("land.admin.grow_refused", "name", name, "reason", Chat.reason(reason))));
                continue;
            }
            grown++;
            chunks += plan.missing().size();
        }
        if (!apply) return 1;
        rt.claims.rebuild();
        rt.save();
        return ok(ctx, Text.get("land.admin.grow_done", "grown", grown, "chunks", chunks, "refused", refused));
    }

    /**
     * {@code faction shrink "<faction>" <radius> [apply]}: shrinks that kingdom's keep to a square of {@code radius} chunks
     * each way from its core chunk. Without apply it only says what would change. The kingdom keeps the smaller size.
     */
    private static int shrinkKeep(CommandContext<CommandSourceStack> ctx, boolean apply) {
        CharterRuntime rt = rt();
        String only = StringArgumentType.getString(ctx, "faction");
        int to = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "radius");
        var found = Resolve.faction(rt, only).filter(o -> o.isTopLevel());
        if (found.isEmpty()) return fail(ctx, Text.get("land.admin.no_faction", "name", only));
        var org = found.get();
        var keep = rt.state.coresOf(org.id).stream().filter(charter.land.Core::isKeep).findFirst();
        if (keep.isEmpty()) return fail(ctx, Text.get("land.admin.shrink_no_keep", "name", org.name()));
        var graph = new charter.land.LandGraph(rt.state, rt.knobs);
        int radius = graph.radiusOf(org.id);
        var plan = graph.shrinkPlan(keep.get(), to);
        int count = plan.removed().size();
        if (!apply) {
            Outcome preview = rt.engine.preview(new Actor.Admin(ctx.getSource().getTextName()), new charter.land.actions.ShrinkKeep(org.id, to));
            // The dry run names what would block it: land cut off, or the Nexus or a lectern left outside.
            if (plan.cutOff() > 0 || plan.fixturesOutside() > 0) {
                ctx.getSource().sendFailure(Chat.bad(Text.get("land.admin.shrink_blocked", "name", org.name(), "to", to,
                        "cut", plan.cutOff(), "fixtures", plan.fixturesOutside())));
            }
            if (preview instanceof Outcome.Refused(Reason reason)) return fail(ctx, Chat.reason(reason));
            return ok(ctx, Text.get("land.admin.shrink_line", "name", org.name(), "size", radius * 2 + 1, "radius", radius,
                    "to", to, "count", count, "new", to * 2 + 1));
        }
        Outcome outcome = rt.engine.run(new Actor.Admin(ctx.getSource().getTextName()), new charter.land.actions.ShrinkKeep(org.id, to));
        if (outcome instanceof Outcome.Refused(Reason reason)) return fail(ctx, Chat.reason(reason));
        rt.claims.rebuild();
        rt.save();
        return ok(ctx, Text.get("land.admin.shrink_done", "name", org.name(), "new", to * 2 + 1, "count", count));
    }

    /**
     * {@code faction nexus "<faction>" [<x> <y> <z>]}: moves that kingdom's Nexus lodestone to the operator's feet, or to the
     * coordinates, inside its own keep. The keep and its land stay; see {@link charter.mc.land.NexusMove#moveFor}.
     */
    private static int moveNexus(CommandContext<CommandSourceStack> ctx, boolean coordinates) {
        CharterRuntime rt = rt();
        String name = StringArgumentType.getString(ctx, "faction");
        var found = Resolve.faction(rt, name).filter(o -> o.isTopLevel());
        if (found.isEmpty()) return fail(ctx, Text.get("land.admin.no_faction", "name", name));
        net.minecraft.core.BlockPos at;
        if (coordinates) {
            at = new net.minecraft.core.BlockPos(
                    com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "x"),
                    com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "y"),
                    com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "z"));
        } else if (ctx.getSource().getPlayer() != null) {
            at = ctx.getSource().getPlayer().blockPosition();
        } else {
            return fail(ctx, Text.get("nexus_move.admin_console"));
        }
        var level = ctx.getSource().getLevel();
        String refused = charter.mc.land.NexusMove.moveFor(level, found.get(), at, ctx.getSource().getTextName());
        if (refused != null) return fail(ctx, refused);
        var nexus = charter.mc.land.Fixtures.of(rt.state).first(
                rt.state.coresOf(found.get().id).stream().filter(charter.land.Core::isKeep).findFirst().orElseThrow().id,
                charter.mc.land.Fixtures.Kind.NEXUS);
        return ok(ctx, Text.get("nexus_move.admin_done", "name", found.get().name(), "x", nexus.x(), "y", nexus.y(), "z", nexus.z()));
    }

    /** {@code faction joins} and {@code faction howjoined}: how players got in, newest first. */
    private static int listJoins(CommandContext<CommandSourceStack> ctx, charter.id.OrgId org, PlayerId player, int limit) {
        CharterRuntime rt = rt();
        var joins = charter.mc.JoinLog.recent(rt.state.history, rt.describe, org, player, limit);
        if (joins.isEmpty()) {
            ctx.getSource().sendSystemMessage(Chat.line(Text.get("join_log.none")));
            return 1;
        }
        ctx.getSource().sendSystemMessage(Chat.header(Text.get("join_log.header")));
        for (var join : joins) ctx.getSource().sendSystemMessage(Chat.line(charter.mc.JoinLog.line(join, rt.describe)));
        return 1;
    }

    /** {@code faction add "<faction>" <player>}: the player joins the kingdom as an ordinary member. */
    private static int addMember(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        String name = StringArgumentType.getString(ctx, "faction");
        var found = Resolve.faction(rt, name);
        if (found.isEmpty()) return fail(ctx, Text.get("land.admin.no_faction", "name", name));
        var target = Resolve.player(ctx, rt);
        if (target.isEmpty()) return fail(ctx, Text.get("land.admin.no_player", "name", StringArgumentType.getString(ctx, "player")));
        PlayerId id = target.get().id();
        String who = target.get().name();
        Outcome outcome = rt.engine.run(new Actor.Admin(ctx.getSource().getTextName()),
                new charter.org.actions.AddMember(found.get().id, id));
        if (outcome instanceof Outcome.Refused(Reason reason)) return fail(ctx, Chat.reason(reason));
        return ok(ctx, Text.get("land.admin.added", "player", who, "name", found.get().name()));
    }

    /**
     * {@code faction leader "<faction>" <player>}: the player joins the kingdom and becomes its only Lord. A kingdom with
     * two Lords is left with this one: the office goes back to one seat.
     */
    private static int appointLeader(CommandContext<CommandSourceStack> ctx) {
        return lordCommand(ctx, "land.admin.leader", (org, id) -> new charter.org.actions.AppointLeader(org, id));
    }

    /**
     * {@code faction coleader "<faction>" <player>}: a second Lord, equal to the first. The sitting Lord keeps the seat;
     * the player joins the kingdom if they are in none. A third Lord is refused.
     */
    private static int appointCoLeader(CommandContext<CommandSourceStack> ctx) {
        return lordCommand(ctx, "land.admin.coleader", (org, id) -> new charter.org.actions.AppointCoLeader(org, id));
    }

    /** {@code faction unlord "<faction>" <player>}: one Lord loses the seat and stays a member; the other rules alone. */
    private static int removeLord(CommandContext<CommandSourceStack> ctx) {
        return lordCommand(ctx, "land.admin.unlord", (org, id) -> new charter.org.actions.RemoveLord(org, id));
    }

    /** The three Lord commands: find the faction and the player, run the operator action, say what happened. */
    private static int lordCommand(CommandContext<CommandSourceStack> ctx, String doneKey,
                                   java.util.function.BiFunction<OrgId, PlayerId, charter.engine.Action> make) {
        CharterRuntime rt = rt();
        String name = StringArgumentType.getString(ctx, "faction");
        var found = Resolve.faction(rt, name);
        if (found.isEmpty()) return fail(ctx, Text.get("land.admin.no_faction", "name", name));
        var target = Resolve.player(ctx, rt);
        if (target.isEmpty()) return fail(ctx, Text.get("land.admin.no_player", "name", StringArgumentType.getString(ctx, "player")));
        PlayerId id = target.get().id();
        String who = target.get().name();
        Outcome outcome = rt.engine.run(new Actor.Admin(ctx.getSource().getTextName()), make.apply(found.get().id, id));
        if (outcome instanceof Outcome.Refused(Reason reason)) return fail(ctx, Chat.reason(reason));
        return ok(ctx, Text.get(doneKey, "player", who, "name", found.get().name()));
    }

    private static int adminKingdom(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        String name = StringArgumentType.getString(ctx, "faction");
        boolean on = com.mojang.brigadier.arguments.BoolArgumentType.getBool(ctx, "on");
        var found = Resolve.faction(rt, name);
        if (found.isEmpty()) return fail(ctx, Text.get("land.admin.no_faction", "name", name));
        var org = found.get();
        if (!org.isTopLevel()) return fail(ctx, Text.get("land.admin.claims_not_top", "name", org.name()));
        org.adminKingdom = on;
        charter.mc.land.SpawnRules.refresh();
        return ok(ctx, Text.get(on ? "land.admin.kingdom_on" : "land.admin.kingdom_off", "name", org.name()));
    }

    private static java.util.List<String> raceNames() {
        java.util.List<String> names = new java.util.ArrayList<>(java.util.List.of("none"));
        if (CharterServer.running()) {
            for (var o : CharterServer.runtime().state.orgs()) if (o.isTopLevel() && o.exists() && !o.npc) names.add(o.raceLabel());
        }
        return names;
    }

    /** {@code race <player> <kingdom|none>}: sets the player's race to a kingdom's, or removes it. */
    private static int setRace(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        String raceName = StringArgumentType.getString(ctx, "race");
        charter.id.OrgId kingdom = null;
        if (!raceName.equalsIgnoreCase("none")) {
            var found = rt.state.orgs().stream()
                    .filter(o -> o.isTopLevel() && (o.raceLabel().equalsIgnoreCase(raceName) || o.name().equalsIgnoreCase(raceName))).findFirst();
            if (found.isEmpty()) return fail(ctx, Text.get("land.admin.race_unknown", "name", raceName));
            kingdom = found.get().id;
        }
        var target = Resolve.player(ctx, rt);
        if (target.isEmpty()) return fail(ctx, Text.get("land.admin.no_player", "name", StringArgumentType.getString(ctx, "player")));
        PlayerId id = target.get().id();
        String who = target.get().name();
        Outcome outcome = rt.engine.run(new Actor.Admin(ctx.getSource().getTextName()), new charter.org.actions.SetRace(id, kingdom));
        if (outcome instanceof Outcome.Refused(Reason reason)) return fail(ctx, Chat.reason(reason));
        return kingdom == null ? ok(ctx, Text.get("land.admin.race_removed", "player", who))
                : ok(ctx, Text.get("land.admin.race_set", "player", who, "name", rt.state.raceLabel(kingdom)));
    }

    /** {@code faction racename "<faction>" <name>}: what the kingdom's race is called; none restores the kingdom's own name. */
    private static int raceName(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        String name = StringArgumentType.getString(ctx, "faction");
        String label = StringArgumentType.getString(ctx, "name").strip();
        var found = Resolve.faction(rt, name);
        if (found.isEmpty()) return fail(ctx, Text.get("land.admin.no_faction", "name", name));
        var org = found.get();
        if (!org.isTopLevel()) return fail(ctx, Text.get("land.admin.claims_not_top", "name", org.name()));
        org.raceName = label.equalsIgnoreCase("none") ? "" : label;
        return ok(ctx, Text.get("land.admin.racename_set", "name", org.name(), "race", org.raceLabel()));
    }

    private static int mixedRace(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        String name = StringArgumentType.getString(ctx, "faction");
        boolean on = com.mojang.brigadier.arguments.BoolArgumentType.getBool(ctx, "on");
        var found = Resolve.faction(rt, name);
        if (found.isEmpty()) return fail(ctx, Text.get("land.admin.no_faction", "name", name));
        var org = found.get();
        if (!org.isTopLevel()) return fail(ctx, Text.get("land.admin.claims_not_top", "name", org.name()));
        org.mixedRace = on;
        return ok(ctx, Text.get(on ? "land.admin.mixed_on" : "land.admin.mixed_off", "name", org.name()));
    }

    /** {@code faction openrace "<faction>" <true|false>}: whether newcomers may pick this kingdom's race without joining it. */
    private static int openRace(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        String name = StringArgumentType.getString(ctx, "faction");
        boolean on = com.mojang.brigadier.arguments.BoolArgumentType.getBool(ctx, "on");
        var found = Resolve.faction(rt, name);
        if (found.isEmpty()) return fail(ctx, Text.get("land.admin.no_faction", "name", name));
        var org = found.get();
        if (!org.isTopLevel() || org.npc || org.adminKingdom || org.raceOnly) {
            return fail(ctx, Text.get("land.admin.openrace_not_kingdom", "name", org.name()));
        }
        org.openRace = on;
        rt.save();
        return ok(ctx, Text.get(on ? "land.admin.openrace_on" : "land.admin.openrace_off", "name", org.name(), "race", org.raceLabel()));
    }

    private static int claimBonus(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        String name = StringArgumentType.getString(ctx, "faction");
        int bonus = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "bonus");
        var found = Resolve.faction(rt, name);
        if (found.isEmpty()) return fail(ctx, Text.get("land.admin.no_faction", "name", name));
        var org = found.get();
        if (!org.isTopLevel()) return fail(ctx, Text.get("land.admin.claims_not_top", "name", org.name()));
        org.claimBonus = bonus;
        int cap = new charter.land.LandGraph(rt.state, rt.knobs).landCap(org.id, rt.clock.now());
        return ok(ctx, Text.get("land.admin.claims_set", "name", org.name(), "bonus", bonus, "cap", cap));
    }

    /** The online player a command names, by name or UUID (mock players share a name), or null. */
    /** The online player a {@code <player>} argument names (a name or a UUID), or null. */
    private static ServerPlayer online(CommandContext<CommandSourceStack> ctx) {
        return Resolve.player(ctx, rt()).map(Resolve.Who::online).orElse(null);
    }

    private static int raiseNow(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        Core camp = nearest(ctx, false);
        if (camp == null) return fail(ctx, Text.get("land.admin.no_camp"));
        long raising = Durations.hours(rt.knobs.campRaisingHours);
        long left = Math.max(1, raising - (rt.state.siegeClock.now() - camp.phaseSince()));
        // The camp finishes in a normal sim pass, so everything else moves on by the same time.
        rt.sim.advance(left);
        return ok(ctx, Text.get("land.admin.raised", "camp", rt.describe.core(camp.id), "by", Chat.duration(left)));
    }

    private static int give(CommandContext<CommandSourceStack> ctx, ServerPlayer target) {
        if (target == null) return fail(ctx, Text.get("land.admin.no_player", "name", StringArgumentType.getString(ctx, "player")));
        String what = StringArgumentType.getString(ctx, "what");
        switch (what) {
            case "nexus" -> {
                // A Nexus founds a kingdom, which players cannot do while the operators set them.
                if (!Gate.devTools()) return fail(ctx, Text.get("land.admin.bad_item"));
                target.getInventory().add(LandItems.nexus());
            }
            case "banner" -> target.getInventory().add(LandItems.warBanner());
            case "book" -> target.getInventory().add(charter.mc.book.CharterBook.create());
            case "adminbook" -> {
                // Only an operator may hold one: anyone else's is taken away on the next pass.
                if (!charter.mc.book.AdminBook.allowed(target)) return fail(ctx, Text.get("admin.book.not_op", "player", target.getPlainTextName()));
                charter.mc.book.AdminBook.give(target);
            }
            default -> {
                return fail(ctx, Text.get("land.admin.bad_item"));
            }
        }
        return ok(ctx, Text.get("land.admin.gave", "item", what, "player", target.getPlainTextName()));
    }

    /** The core nearest the sender: any core when {@code any}, else only a camp still raising. Null when there is none. */
    private static Core nearest(CommandContext<CommandSourceStack> ctx, boolean any) {
        CharterRuntime rt = rt();
        var pos = ctx.getSource().getPosition();
        Core best = null;
        double bestDistance = Double.MAX_VALUE;
        for (Core core : rt.state.cores()) {
            if (!any && (core.isKeep() || core.phase() != CampPhase.RAISING)) continue;
            double dx = core.center.x() * 16.0 + 8 - pos.x;
            double dz = core.center.z() * 16.0 + 8 - pos.z;
            double d = dx * dx + dz * dz;
            if (d < bestDistance) {
                bestDistance = d;
                best = core;
            }
        }
        return best;
    }

    private static int ok(CommandContext<CommandSourceStack> ctx, String text) {
        rt().siegeLog.admin(rt().clock.now(), ctx.getSource().getTextName(), ctx.getInput());
        ctx.getSource().sendSuccess(() -> Chat.good(text), true);
        return 1;
    }

    private static int fail(CommandContext<CommandSourceStack> ctx, String text) {
        ctx.getSource().sendFailure(Chat.bad(text));
        return 0;
    }
}
