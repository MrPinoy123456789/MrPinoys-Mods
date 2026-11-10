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
import com.mojang.brigadier.arguments.IntegerArgumentType;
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
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (++ticks % EVERY_TICKS == 0) tend(server);
        });
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            if (entity instanceof ServerPlayer hurt && source.getEntity() instanceof ServerPlayer) HIT.put(hurt.getUUID(), System.currentTimeMillis());
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (!(entity instanceof ServerPlayer dead) || !(source.getEntity() instanceof ServerPlayer killer)) return;
            if (!CharterServer.running()) return;
            CharterRuntime rt = CharterServer.runtime();
            if (rt == null || !Battles.of(rt.state).running) return;
            if (!onField(rt, dead) || !onField(rt, killer)) return;
            OrgId scored = Battles.killed(rt.state, new PlayerId(killer.getUUID()), new PlayerId(dead.getUUID()));
            if (scored != null) {
                killer.sendSystemMessage(Component.literal(Text.get("battle.kill", "kingdom", rt.describe.org(scored)))
                        .withStyle(ChatFormatting.GOLD), true);
            }
        });
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> {
            dispatcher.register(Commands.literal("battle").executes(BattleWorld::join));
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
                .then(Commands.literal("end").executes(BattleWorld::end));
    }

    static boolean onField(CharterRuntime rt, ServerPlayer p) {
        return Battles.onField(rt.state, Protection.dimension(p.level()), p.getX(), p.getZ());
    }

    /** Once a second: members on the field have fought; the bar for everyone. Runs from tests too. */
    public static void tend(MinecraftServer server) {
        if (!CharterServer.running()) return;
        CharterRuntime rt = CharterServer.runtime();
        if (rt == null) return;
        SeasonBook.Battle b = Battles.of(rt.state);
        if (!b.running) {
            if (bar != null) {
                bar.removeAllPlayers();
                bar = null;
            }
            return;
        }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!p.isSpectator() && onField(rt, p)) Battles.seen(rt.state, new PlayerId(p.getUUID()));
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

    /** /battle: to the kingdom's camp. Not out of a fight, and only for members while a war hour is on. */
    private static int join(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer p = ctx.getSource().getPlayer();
        if (p == null || !CharterServer.running()) return 0;
        CharterRuntime rt = rt();
        if (!Battles.of(rt.state).running) return fail(ctx, Battles.NOT_RUNNING.text());
        Long hit = HIT.get(p.getUUID());
        if (hit != null && System.currentTimeMillis() - hit < rt.knobs.battleCombatSeconds * 1000L) return fail(ctx, Text.get("battle.in_combat"));
        SeasonBook.Camp camp = Battles.campFor(rt.state, new PlayerId(p.getUUID()));
        if (camp == null) return fail(ctx, Battles.NO_KINGDOM.text());
        ServerLevel level = ctx.getSource().getServer().getLevel(ResourceKey.create(Registries.DIMENSION,
                Identifier.parse(Battles.of(rt.state).dimension)));
        if (level == null) return fail(ctx, Battles.NO_FIELD.text());
        if (p.isPassenger()) p.stopRiding();
        p.teleportTo(level, camp.x() + 0.5, camp.y(), camp.z() + 0.5, java.util.Set.of(), p.getYRot(), p.getXRot(), false);
        Battles.seen(rt.state, new PlayerId(p.getUUID()));
        return ok(ctx, Text.get("battle.joined"));
    }

    private static int status(CommandContext<CommandSourceStack> ctx) {
        SeasonBook.Battle b = Battles.of(rt().state);
        String field = b.dimension == null ? Text.get("battle.status.no_field")
                : Text.get("battle.status.field", "x", b.x, "z", b.z, "radius", b.radius, "camps", b.camps.size());
        String on = b.running ? Text.get("battle.status.on", "time", clock(Math.max(0, b.endsAt - rt().clock.now())), "table", Battles.table(rt().state))
                : Text.get("battle.status.off");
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
        if (problem == null && !force && !charter.season.WarWeek.battleDay(rt.knobs, rt.clock.now())) problem = Battles.NOT_TODAY;
        if (problem != null) return fail(ctx, problem.text());
        rt.engine.recordSystem(Battles.start(rt.state, rt.knobs, rt.clock.now(), minutes));
        tend(ctx.getSource().getServer());
        return ok(ctx, Text.get("battle.started"));
    }

    private static int end(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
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
