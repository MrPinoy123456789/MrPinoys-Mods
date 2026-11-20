package charter.mc.season.battle;

import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.CharterPerms;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.cmd.Chat;
import charter.mc.land.Protection;
import charter.season.SeasonBook;
import charter.season.battle.Battles;
import charter.season.battle.Beefs;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The war hour in the world (rules in {@link Battles}). Operators mark the field and its camps and start and end it;
 * members type /battle to reach their kingdom's camp. Once a second the members on the field are noted as having
 * fought, and a boss bar tells everyone online the time left and who leads. A kill on the field scores.
 *
 * <pre>
 *   /battle                                          to your kingdom's camp (only while a war hour is on)
 *   /charter admin battle field &lt;radius&gt;            the field: a circle round where you stand
 *   /charter admin battle camp add | clear           where kingdoms arrive
 *   /charter admin battle start [force] [minutes] | end | status
 * </pre>
 */
public final class BattleWorld {

    private static final int EVERY_TICKS = 20;
    private static int ticks;
    private static ServerBossEvent bar;
    /** When each player was last hit by another player, wall millis: /battle will not carry them out of a fight. */
    private static final Map<UUID, Long> HIT = new HashMap<>();

    private BattleWorld() {
    }

    public static void register() {
        charter.mc.season.RosterCommands.register();
        charter.mc.season.HillWorld.register();
        charter.mc.season.JuggernautWorld.register();
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (++ticks % EVERY_TICKS == 0) tend(server);
        });
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            if (entity instanceof ServerPlayer hurt && source.getEntity() instanceof ServerPlayer) HIT.put(hurt.getUUID(), System.currentTimeMillis());
        });
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> !beefRefuses(entity, source.getEntity()));
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            // A beef war fighter is out on any death, at a player's hand or not.
            if (entity instanceof ServerPlayer gone && CharterServer.running()) beefGone(gone);
            if (!(entity instanceof ServerPlayer dead) || !(source.getEntity() instanceof ServerPlayer killer)) return;
            if (!CharterServer.running()) return;
            CharterRuntime rt = CharterServer.runtime();
            if (rt == null || !Battles.of(rt.state).running) return;
            if (!onField(rt, dead) || !onField(rt, killer)) return;
            // A prisoner taken on the field already scored when they were captured.
            if (charter.mc.combat.Capture.scoredAtCapture(dead)) return;
            OrgId scored = Battles.killed(rt.state, rt.knobs, rt.clock.now(), new PlayerId(killer.getUUID()), new PlayerId(dead.getUUID()));
            if (scored != null) {
                killer.sendSystemMessage(Component.literal(Text.get("battle.kill", "kingdom", rt.describe.org(scored)))
                        .withStyle(ChatFormatting.GOLD), true);
            }
        });
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            if (CharterServer.running()) beefGone(handler.player);
        });
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> {
            dispatcher.register(Commands.literal("battle").executes(ctx -> join(ctx, null))
                    .then(Commands.argument("kingdom", com.mojang.brigadier.arguments.StringArgumentType.greedyString())
                            .executes(ctx -> join(ctx, com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "kingdom")))));
            dispatcher.register(Commands.literal("charter")
                    .then(Commands.literal("admin")
                            .requires(CharterPerms::admin)
                            .then(admin())));
        });
    }

    private static LiteralArgumentBuilder<CommandSourceStack> admin() {
        return Commands.literal("battle")
                .requires(CharterPerms::admin)
                .executes(BattleWorld::status)
                .then(Commands.literal("status").executes(BattleWorld::status))
                .then(Commands.literal("field")
                        .then(Commands.argument("radius", IntegerArgumentType.integer(16, 1024)).executes(BattleWorld::field)))
                .then(Commands.literal("camp")
                        .then(Commands.literal("add").executes(BattleWorld::campAdd))
                        .then(Commands.literal("clear").executes(BattleWorld::campClear)))
                .then(Commands.literal("start")
                        .executes(ctx -> start(ctx, 0, false))
                        .then(Commands.literal("force")
                                .executes(ctx -> start(ctx, 0, true))
                                .then(Commands.argument("minutes", IntegerArgumentType.integer(5, 600))
                                        .executes(ctx -> start(ctx, IntegerArgumentType.getInteger(ctx, "minutes"), true))))
                        .then(Commands.argument("minutes", IntegerArgumentType.integer(5, 600))
                                .executes(ctx -> start(ctx, IntegerArgumentType.getInteger(ctx, "minutes"), false))))
                .then(Commands.literal("beef")
                        .then(Commands.argument("first", StringArgumentType.string()).suggests(BattleWorld::kingdoms)
                                .then(Commands.argument("second", StringArgumentType.string()).suggests(BattleWorld::kingdoms)
                                        .executes(ctx -> beef(ctx, 0, 0))
                                        .then(Commands.argument("minutes", IntegerArgumentType.integer(1, 60))
                                                .executes(ctx -> beef(ctx, IntegerArgumentType.getInteger(ctx, "minutes"), 0))
                                                .then(Commands.argument("stake", IntegerArgumentType.integer(0, 1_000_000))
                                                        .executes(ctx -> beef(ctx, IntegerArgumentType.getInteger(ctx, "minutes"),
                                                                IntegerArgumentType.getInteger(ctx, "stake")))
                                                        // Allies (throne challenges): one kingdom per side, or none.
                                                        .then(Commands.argument("allyFirst", StringArgumentType.string()).suggests(BattleWorld::kingdoms)
                                                                .executes(ctx -> beef(ctx, IntegerArgumentType.getInteger(ctx, "minutes"),
                                                                        IntegerArgumentType.getInteger(ctx, "stake")))
                                                                .then(Commands.argument("allySecond", StringArgumentType.string()).suggests(BattleWorld::kingdoms)
                                                                        .executes(ctx -> beef(ctx, IntegerArgumentType.getInteger(ctx, "minutes"),
                                                                                IntegerArgumentType.getInteger(ctx, "stake"))))))))))
                .then(Commands.literal("end").executes(BattleWorld::end));
    }

    /** Kingdom names, quoted when they hold a space. */
    private static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> kingdoms(
            CommandContext<CommandSourceStack> ctx, com.mojang.brigadier.suggestion.SuggestionsBuilder builder) {
        CharterRuntime rt = rt();
        if (rt != null) {
            for (OrgId k : charter.season.Seasons.kingdoms(rt.state)) {
                String name = rt.describe.org(k);
                builder.suggest(name.contains(" ") ? StringArgumentType.escapeIfRequired(name) : name);
            }
        }
        return builder.buildFuture();
    }

    /**
     * /charter admin battle beef &lt;first&gt; &lt;second&gt; [muster minutes] [stake]: a beef war now between those two
     * kingdoms on the marked field, any day, no declaration. The first takes camp 1. Stake in Sovereigns, 0 for none.
     */
    private static int beef(CommandContext<CommandSourceStack> ctx, int minutes, int stakeSovereigns) {
        CharterRuntime rt = rt();
        String firstName = StringArgumentType.getString(ctx, "first").strip();
        String secondName = StringArgumentType.getString(ctx, "second").strip();
        OrgId first = rt.state.orgNamed(firstName).map(o -> o.id).orElse(null);
        if (first == null) return fail(ctx, Text.get("beef.admin.no_kingdom", "name", firstName));
        OrgId second = rt.state.orgNamed(secondName).map(o -> o.id).orElse(null);
        if (second == null) return fail(ctx, Text.get("beef.admin.no_kingdom", "name", secondName));
        OrgId[] allies = new OrgId[2];
        String[] allyArgs = {"allyFirst", "allySecond"};
        for (int i = 0; i < 2; i++) {
            String raw = optionalString(ctx, allyArgs[i]);
            if (raw == null || raw.isBlank() || raw.strip().equalsIgnoreCase("none")) continue;
            allies[i] = rt.state.orgNamed(raw.strip()).map(o -> o.id).orElse(null);
            if (allies[i] == null) return fail(ctx, Text.get("beef.admin.no_kingdom", "name", raw.strip()));
        }
        var allyProblem = Beefs.allyProblem(rt.state, first, second, allies[0], allies[1]);
        if (allyProblem != null) return fail(ctx, Chat.reason(allyProblem));
        var problem = Beefs.adminProblem(rt.state, first, second);
        if (problem != null) return fail(ctx, Chat.reason(problem));
        long stake = Math.max(0, stakeSovereigns) * 64L;
        for (OrgId k : List.of(first, second)) {
            if (!Beefs.canStake(rt.state, k, stake)) {
                return fail(ctx, Text.get("beef.admin.no_stake", "kingdom", rt.describe.org(k), "stake", charter.api.Coin.words(stake)));
            }
        }
        int muster = minutes > 0 ? minutes : Math.max(1, rt.knobs.beefMusterMinutes);
        rt.engine.recordSystem(Beefs.startAdmin(rt.state, rt.clock.now(), first, second, muster, stake, allies[0], allies[1]));
        String started = Text.get("beef.admin.started", "first", rt.describe.org(first), "second", rt.describe.org(second),
                "minutes", muster, "fight", Math.max(1, rt.knobs.beefFightMinutes));
        for (int i = 0; i < 2; i++) {
            if (allies[i] != null) started += " " + Text.get("beef.admin.ally", "ally", rt.describe.org(allies[i]),
                    "side", rt.describe.org(i == 0 ? first : second));
        }
        return ok(ctx, started);
    }

    private static String optionalString(CommandContext<CommandSourceStack> ctx, String name) {
        try {
            return StringArgumentType.getString(ctx, name);
        } catch (IllegalArgumentException absent) {
            return null;
        }
    }

    public static boolean onField(CharterRuntime rt, ServerPlayer p) {
        return Battles.onField(rt.state, Protection.dimension(p.level()), p.getX(), p.getZ());
    }

    /** A beef war fighter died or logged out. */
    static void beefGone(ServerPlayer player) {
        CharterRuntime rt = CharterServer.runtime();
        if (rt == null) return;
        rt.engine.recordSystem(Beefs.gone(rt.state, rt.knobs, rt.clock.now(), new PlayerId(player.getUUID())));
    }

    /** No hits on or by a beef war's fighters during its muster. */
    static boolean beefRefuses(net.minecraft.world.entity.Entity victim, net.minecraft.world.entity.Entity cause) {
        if (charter.mc.duel.Duels.duelHit(victim, cause)) return false;
        if (!(victim instanceof ServerPlayer v) || !CharterServer.running()) return false;
        CharterRuntime rt = CharterServer.runtime();
        if (rt == null || Beefs.onField(rt.state).isEmpty()) return false;
        PlayerId by = cause instanceof ServerPlayer p ? new PlayerId(p.getUUID()) : null;
        return Beefs.refusesHit(rt.state, new PlayerId(v.getUUID()), by);
    }

    /**
     * Once a second for a beef war: who stands on the field goes to the rules, and anyone else on it while a beef war
     * holds the field is walked off it (operators in creative or spectator stay).
     */
    static void tendBeef(MinecraftServer server, CharterRuntime rt) {
        tendBeef(rt, server.getPlayerList().getPlayers());
    }

    /** As above, for these players (the tests' mock players are not on the server's list). Returns how many it walked off. */
    public static int tendBeef(CharterRuntime rt, java.util.Collection<ServerPlayer> players) {
        if (!Beefs.live(rt.state, rt.knobs)) return 0;
        java.util.Set<PlayerId> standing = new java.util.LinkedHashSet<>();
        for (ServerPlayer p : players) {
            if (!p.isSpectator() && onField(rt, p)) standing.add(new PlayerId(p.getUUID()));
        }
        rt.engine.recordSystem(Beefs.pass(rt.state, rt.knobs, rt.clock.now(), standing));
        if (Beefs.onField(rt.state).isEmpty()) return 0;
        SeasonBook.Battle field = Battles.of(rt.state);
        int walked = 0;
        for (ServerPlayer p : players) {
            // Staff in creative or spectator stay; the game mode itself, which a mock player's isCreative does not follow.
            var mode = p.gameMode.getGameModeForPlayer();
            if (mode == net.minecraft.world.level.GameType.SPECTATOR || mode == net.minecraft.world.level.GameType.CREATIVE || !onField(rt, p)) continue;
            // A downed or carried fighter stays with the captor: walking them off would cut the rope.
            if (charter.mc.combat.Capture.busy(p)) continue;
            if (Beefs.mayStand(rt.state, new PlayerId(p.getUUID()))) continue;
            double dx = p.getX() - field.x;
            double dz = p.getZ() - field.z;
            double d = Math.sqrt(dx * dx + dz * dz);
            if (d < 1) {
                // Standing on the middle: there is no way out to follow, so east.
                dx = 1;
                dz = 0;
                d = 1;
            }
            double r = field.radius + 6;
            int x = (int) Math.floor(field.x + dx / d * r);
            int z = (int) Math.floor(field.z + dz / d * r);
            ServerLevel level = (ServerLevel) p.level();
            // Load the chunk first: an unloaded one reads as empty, the wrong height, and the move may not land.
            level.getChunk(x >> 4, z >> 4);
            int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            if (p.isPassenger()) p.stopRiding();
            // The same level: the plain move, which lands at once.
            p.teleportTo(x + 0.5, y, z + 0.5);
            p.sendSystemMessage(Component.literal(Text.get("beef.field_closed")).withStyle(ChatFormatting.RED), true);
            walked++;
        }
        return walked;
    }

    /**
     * The battlefield's edge as the kingdom border's glowing line ({@code KeepBorders.circle}), to players near it, while a
     * war hour or a beef war holds the field, and always with {@code battleBorderIdle}. Returns the dots sent.
     */
    public static int drawBorder(CharterRuntime rt, java.util.Collection<ServerPlayer> players) {
        SeasonBook.Battle field = Battles.of(rt.state);
        if (field.dimension == null || field.radius <= 0) return 0;
        boolean busy = field.running || Beefs.onField(rt.state).isPresent();
        if (!busy && !rt.knobs.battleBorderIdle) return 0;
        int sent = 0;
        for (ServerPlayer p : players) {
            if (!field.dimension.equals(Protection.dimension(p.level()))) continue;
            sent += charter.mc.land.KeepBorders.circle(p, field.x + 0.5, field.z + 0.5, field.radius);
        }
        return sent;
    }

    /** Once a second: members on the field have fought; the bar for everyone. Runs from tests too. */
    public static void tend(MinecraftServer server) {
        if (!CharterServer.running()) return;
        CharterRuntime rt = CharterServer.runtime();
        if (rt == null) return;
        tendBeef(server, rt);
        drawBorder(rt, server.getPlayerList().getPlayers());
        SeasonBook.Battle b = Battles.of(rt.state);
        if (!b.running) {
            if (bar != null) {
                bar.removeAllPlayers();
                bar = null;
            }
            return;
        }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!p.isSpectator() && onField(rt, p)) Battles.seen(rt.state, rt.knobs, rt.clock.now(), new PlayerId(p.getUUID()));
        }
        if (bar == null) bar = new ServerBossEvent(UUID.randomUUID(), Component.literal(""), BossEvent.BossBarColor.RED, BossEvent.BossBarOverlay.PROGRESS);
        long now = rt.clock.now();
        long left = Math.max(0, b.endsAt - now);
        OrgId leader = Battles.leader(rt.state);
        String time = clock(left);
        bar.setName(Component.literal(leader == null ? Text.get("battle.bar", "time", time)
                : Text.get("battle.bar.leader", "time", time, "kingdom", rt.describe.org(leader), "kills", b.kills.get(leader))));
        long length = Math.max(1, b.endsAt - b.startedAt);
        bar.setProgress((float) Math.max(0, Math.min(1, left / (double) length)));
        for (ServerPlayer p : server.getPlayerList().getPlayers()) bar.addPlayer(p);
    }

    private static String clock(long millis) {
        long s = millis / 1000;
        return (s / 60) + ":" + String.format("%02d", s % 60);
    }

    private static CharterRuntime rt() {
        return CharterServer.runtime();
    }

    private static int fail(CommandContext<CommandSourceStack> ctx, String text) {
        ctx.getSource().sendFailure(Chat.bad(text));
        return 0;
    }

    private static int ok(CommandContext<CommandSourceStack> ctx, String text) {
        ctx.getSource().sendSuccess(() -> Chat.good(text), true);
        return 1;
    }

    /**
     * /battle: to the kingdom's camp. Not out of a fight. A beef war's muster comes first (a mercenary names the side:
     * /battle &lt;kingdom&gt;); else a war hour, for members.
     */
    private static int join(CommandContext<CommandSourceStack> ctx, String kingdom) {
        ServerPlayer p = ctx.getSource().getPlayer();
        if (p == null || !CharterServer.running()) return 0;
        CharterRuntime rt = rt();
        Long hit = HIT.get(p.getUUID());
        boolean inCombat = hit != null && System.currentTimeMillis() - hit < rt.knobs.battleCombatSeconds * 1000L;
        var beef = Beefs.onField(rt.state).orElse(null);
        if (beef != null) {
            PlayerId id = new PlayerId(p.getUUID());
            OrgId merc = kingdom == null ? null : rt.state.orgNamed(kingdom.strip()).map(o -> o.id).orElse(null);
            OrgId mine = charter.season.Seasons.kingdomOf(rt.state, id);
            if (Beefs.sideFor(beef, mine) != null || merc != null) {
                if (inCombat) return fail(ctx, Text.get("battle.in_combat"));
                if (!Beefs.MUSTER.equals(beef.stage)) return fail(ctx, Text.get("beef.fight_on"));
                var joined = Beefs.join(rt.state, rt.knobs, rt.clock.now(), id, merc);
                if (joined.refused() != null) return fail(ctx, Chat.reason(joined.refused()));
                SeasonBook.Battle field = Battles.of(rt.state);
                SeasonBook.Camp camp = field.camps.get(joined.side().equals(beef.attacker) ? 0 : 1);
                ServerLevel level = ctx.getSource().getServer().getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(field.dimension)));
                if (level == null) return fail(ctx, Battles.NO_FIELD.text());
                if (p.isPassenger()) p.stopRiding();
                p.teleportTo(level, camp.x() + 0.5, camp.y(), camp.z() + 0.5, java.util.Set.of(), p.getYRot(), p.getXRot(), false);
                return ok(ctx, Text.get("beef.joined", "kingdom", rt.describe.org(joined.side())));
            }
        }
        if (!Battles.of(rt.state).running) return fail(ctx, Battles.NOT_RUNNING.text());
        if (inCombat) return fail(ctx, Text.get("battle.in_combat"));
        charter.engine.Reason tooNew = charter.season.Roster.refusal(rt.state, rt.knobs, rt.clock.now(), new PlayerId(p.getUUID()));
        if (tooNew != null) return fail(ctx, Chat.reason(tooNew));
        SeasonBook.Camp camp = Battles.campFor(rt.state, new PlayerId(p.getUUID()));
        if (camp == null) return fail(ctx, Battles.NO_KINGDOM.text());
        ServerLevel level = ctx.getSource().getServer().getLevel(ResourceKey.create(Registries.DIMENSION,
                Identifier.parse(Battles.of(rt.state).dimension)));
        if (level == null) return fail(ctx, Battles.NO_FIELD.text());
        if (p.isPassenger()) p.stopRiding();
        p.teleportTo(level, camp.x() + 0.5, camp.y(), camp.z() + 0.5, java.util.Set.of(), p.getYRot(), p.getXRot(), false);
        Battles.seen(rt.state, rt.knobs, rt.clock.now(), new PlayerId(p.getUUID()));
        return ok(ctx, Text.get("battle.joined"));
    }

    private static int status(CommandContext<CommandSourceStack> ctx) {
        SeasonBook.Battle b = Battles.of(rt().state);
        String field = b.dimension == null ? Text.get("battle.status.no_field")
                : Text.get("battle.status.field", "x", b.x, "z", b.z, "radius", b.radius, "camps", b.camps.size());
        String on = b.running ? Text.get("battle.status.on", "time", clock(Math.max(0, b.endsAt - rt().clock.now())), "table", Battles.table(rt().state))
                : Text.get("battle.status.off");
        var beef = Beefs.onField(rt().state).orElse(null);
        if (beef != null) {
            on = Text.get("beef.admin.status", "first", rt().describe.org(beef.attacker), "second", rt().describe.org(beef.defender),
                    "stage", beef.stage, "a", Beefs.left(beef, beef.attacker), "d", Beefs.left(beef, beef.defender));
        }
        return ok(ctx, field + " " + on);
    }

    private static int field(CommandContext<CommandSourceStack> ctx) {
        var src = ctx.getSource();
        int radius = IntegerArgumentType.getInteger(ctx, "radius");
        var pos = net.minecraft.core.BlockPos.containing(src.getPosition());
        Battles.setField(rt().state, Protection.dimension(src.getLevel()), pos.getX(), pos.getZ(), radius);
        return ok(ctx, Text.get("battle.field.set", "x", pos.getX(), "z", pos.getZ(), "radius", radius));
    }

    private static int campAdd(CommandContext<CommandSourceStack> ctx) {
        var src = ctx.getSource();
        CharterRuntime rt = rt();
        SeasonBook.Battle b = Battles.of(rt.state);
        if (b.dimension == null) return fail(ctx, Battles.NO_FIELD.text());
        var pos = net.minecraft.core.BlockPos.containing(src.getPosition());
        if (!Battles.onField(rt.state, Protection.dimension(src.getLevel()), pos.getX() + 0.5, pos.getZ() + 0.5)) {
            return fail(ctx, Text.get("battle.camp.off_field"));
        }
        Battles.addCamp(rt.state, pos.getX(), pos.getY(), pos.getZ());
        return ok(ctx, Text.get("battle.camp.added", "n", b.camps.size(), "x", pos.getX(), "y", pos.getY(), "z", pos.getZ()));
    }

    private static int campClear(CommandContext<CommandSourceStack> ctx) {
        Battles.clearCamps(rt().state);
        return ok(ctx, Text.get("battle.camp.cleared"));
    }

    private static int start(CommandContext<CommandSourceStack> ctx, int minutes, boolean force) {
        CharterRuntime rt = rt();
        var problem = Battles.startProblem(rt.state);
        if (problem == null && Beefs.onField(rt.state).isPresent()) problem = Beefs.FIELD_BUSY;
        if (problem == null && !force && !charter.season.WarWeek.battleDay(rt.knobs, rt.clock.now())) problem = Battles.NOT_TODAY;
        if (problem != null) return fail(ctx, problem.text());
        rt.engine.recordSystem(Battles.start(rt.state, rt.knobs, rt.clock.now(), minutes));
        tend(ctx.getSource().getServer());
        return ok(ctx, Text.get("battle.started"));
    }

    private static int end(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        if (Beefs.onField(rt.state).isPresent()) {
            // A beef war on the field (staff or declared): stakes back, nobody paid.
            rt.engine.recordSystem(Beefs.halt(rt.state, rt.clock.now()));
            tend(ctx.getSource().getServer());
            return ok(ctx, Text.get("beef.admin.ended"));
        }
        if (!Battles.of(rt.state).running) return fail(ctx, Battles.NOT_RUNNING.text());
        rt.engine.recordSystem(Battles.end(rt.state, rt.knobs, rt.clock.now()));
        tend(ctx.getSource().getServer());
        return ok(ctx, Text.get("battle.ended"));
    }

    /** For tests: the bar shown now, or null. */
    public static ServerBossEvent bar() {
        return bar;
    }
}
