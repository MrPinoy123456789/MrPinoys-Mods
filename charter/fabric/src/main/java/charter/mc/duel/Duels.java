package charter.mc.duel;

import charter.api.Coin;
import charter.config.Knobs;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.FriendlyFire;
import charter.mc.Text;
import charter.mc.book.BookButton;
import charter.mc.book.BookDialogs;
import charter.mc.book.BookIcons;
import charter.mc.book.BookInput;
import charter.mc.book.Cues;
import charter.mc.book.FormValues;
import charter.mc.land.Protection;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The duel arena (owner, 2026-11-14: "like the RuneScape Duel Arena but as simple and concise as possible"). One pit
 * from charter.json ({@code duelPit}, {@code duelRedGate} ...), behind {@code duelsEnabled}.
 *
 * <ul>
 *   <li><b>Sides:</b> sneak and right-click a gate to fight as its colour (north red, south blue). A plain click opens
 *       the gate as any fence gate. On Bedrock: sneak and tap the gate.</li>
 *   <li><b>Stakes:</b> the same sneaking click opens the duel screen: both stakes in whole Gold Sovereigns (0 is a
 *       friendly duel, and the two need not match), Agree and Ready. A changed stake clears both agrees.</li>
 *   <li><b>Start:</b> both ready, the stakes leave the banks into escrow ({@link DuelEscrow}), a three second count,
 *       then both stand on their colour.</li>
 *   <li><b>The fight:</b> only the two hurt each other, through every PvP block (spawn, admin land, the newcomer shield,
 *       friendly fire, portal zones, a beef war, the capture down); nobody else hurts them and they hurt nobody else.
 *       Anyone else in the pit is walked out.</li>
 *   <li><b>The end:</b> a hit that would kill does not: the loser is healed and put outside their gate, the winner takes
 *       both stakes. Leaving the pit or logging out is a loss. After {@code duelMinutes} it is a draw, both healed,
 *       stakes back. A loss is not a death, so bounties, wars, the Guild and capture never see it.</li>
 * </ul>
 */
public final class Duels {

    /** Runs before the capture rule (and so every other damage and death rule). */
    public static final Identifier PHASE = Identifier.fromNamespaceAndPath("charter", "duel");
    static final int COUNT_SECONDS = 3;
    static final int WALK_EVERY_TICKS = 5;
    /** Blocks from the pit a waiting side may stray before it is given up. */
    static final int STRAY_BLOCKS = 32;

    public enum Side { RED, BLUE }

    enum Phase { SETUP, COUNTDOWN, FIGHT }

    /** One side of the arena. */
    static final class Corner {
        UUID player;
        int stake;
        boolean agreed;
        boolean ready;

        void clear() {
            player = null;
            stake = 0;
            agreed = false;
            ready = false;
        }
    }

    static final Corner RED = new Corner();
    static final Corner BLUE = new Corner();
    static Phase phase = Phase.SETUP;
    static long ticks;
    static long countUntil;
    static long fightUntil;
    static DuelEscrow escrow;

    private Duels() {
    }

    private static CharterRuntime rt() {
        return CharterServer.runtime();
    }

    private static Knobs knobs() {
        return rt().knobs;
    }

    public static void register() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            reset();
            escrow = new DuelEscrow(CharterServer.charterDir(server).resolve("duel-escrow.json"));
            // Stakes held when the server last stopped or crashed go back to their owners.
            escrow.refundHeld();
            escrow.pay(rt());
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (CharterServer.running() && phase != Phase.SETUP) end(server, null, "draw_stop");
        });
        UseBlockCallback.EVENT.addPhaseOrdering(PHASE, Event.DEFAULT_PHASE);
        // A frozen player is refused first; the duel gate then answers before the land rules.
        UseBlockCallback.EVENT.addPhaseOrdering(charter.mc.moderation.Freeze.PHASE, PHASE);
        UseBlockCallback.EVENT.register(PHASE, (player, level, hand, hit) -> {
            if (!(player instanceof ServerPlayer sp) || !CharterServer.running() || !knobs().duelsEnabled) return InteractionResult.PASS;
            Side side = gateAt(level, hit.getBlockPos());
            if (side == null || !sp.isShiftKeyDown()) return InteractionResult.PASS;
            if (hand == InteractionHand.MAIN_HAND) gate(sp, side);
            return InteractionResult.SUCCESS;
        });
        ServerLivingEntityEvents.ALLOW_DAMAGE.addPhaseOrdering(PHASE, charter.mc.combat.Capture.PHASE);
        ServerLivingEntityEvents.ALLOW_DAMAGE.register(PHASE, (entity, source, amount) -> allowDamage(entity, source));
        ServerLivingEntityEvents.ALLOW_DEATH.addPhaseOrdering(PHASE, charter.mc.combat.Capture.PHASE);
        ServerLivingEntityEvents.ALLOW_DEATH.register(PHASE, (entity, source, amount) -> {
            if (!(entity instanceof ServerPlayer loser) || phase != Phase.FIGHT || sideOf(loser.getUUID()) == null) return true;
            // The blow that would kill ends the duel instead: no death, so no totem, no drops, no bounty.
            lose(loser);
            return false;
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> left(handler.player));
        ServerTickEvents.END_SERVER_TICK.register(Duels::tick);
    }

    static void reset() {
        RED.clear();
        BLUE.clear();
        phase = Phase.SETUP;
    }

    // ---- questions ----

    static Corner corner(Side side) {
        return side == Side.RED ? RED : BLUE;
    }

    static Side other(Side side) {
        return side == Side.RED ? Side.BLUE : Side.RED;
    }

    public static Side sideOf(UUID player) {
        if (player == null) return null;
        if (player.equals(RED.player)) return Side.RED;
        if (player.equals(BLUE.player)) return Side.BLUE;
        return null;
    }

    /** Whether a duel is being fought now. */
    public static boolean fighting() {
        return phase == Phase.FIGHT;
    }

    /**
     * Whether this hit is one duellist on the other in a duel being fought: every PvP block lets it through. Called by
     * the spawn, friendly fire, portal zone, beef war and capture rules.
     */
    public static boolean duelHit(Entity victim, Entity cause) {
        if (phase != Phase.FIGHT || !(victim instanceof ServerPlayer v)) return false;
        Player attacker = FriendlyFire.playerBehind(cause);
        if (attacker == null || attacker == v) return false;
        Side a = sideOf(attacker.getUUID());
        Side b = sideOf(v.getUUID());
        return a != null && b != null && a != b;
    }

    public static boolean duelHit(Entity victim, DamageSource source) {
        return duelHit(victim, source.getEntity());
    }

    static BlockPos pos(int[] xyz) {
        return new BlockPos(xyz[0], xyz[1], xyz[2]);
    }

    static boolean inArenaLevel(net.minecraft.world.level.Level level) {
        return Protection.dimension(level).equals(knobs().duelDimension);
    }

    static Side gateAt(net.minecraft.world.level.Level level, BlockPos at) {
        if (!inArenaLevel(level)) return null;
        if (at.equals(pos(knobs().duelRedGate))) return Side.RED;
        if (at.equals(pos(knobs().duelBlueGate))) return Side.BLUE;
        return null;
    }

    /** Whether this spot is inside the pit (the corners count). */
    public static boolean inPit(net.minecraft.world.level.Level level, double x, double y, double z) {
        if (!inArenaLevel(level)) return false;
        int[] p = knobs().duelPit;
        return x >= Math.min(p[0], p[3]) && x < Math.max(p[0], p[3]) + 1
                && y >= Math.min(p[1], p[4]) && y < Math.max(p[1], p[4]) + 1
                && z >= Math.min(p[2], p[5]) && z < Math.max(p[2], p[5]) + 1;
    }

    static boolean inPit(ServerPlayer p) {
        return inPit(p.level(), p.getX(), p.getY(), p.getZ());
    }

    /** Two blocks past the side's gate, away from its start: where it leaves the pit. */
    static Vec3 outside(Side side) {
        int[] gate = side == Side.RED ? knobs().duelRedGate : knobs().duelBlueGate;
        int[] start = side == Side.RED ? knobs().duelRedStart : knobs().duelBlueStart;
        int dx = Integer.signum(gate[0] - start[0]);
        int dz = Integer.signum(gate[2] - start[2]);
        return new Vec3(gate[0] + 0.5 + dx * 2, gate[1], gate[2] + 0.5 + dz * 2);
    }

    static Vec3 startOf(Side side) {
        int[] s = side == Side.RED ? knobs().duelRedStart : knobs().duelBlueStart;
        return new Vec3(s[0] + 0.5, s[1] + 1, s[2] + 0.5);
    }

    static ServerPlayer online(UUID id) {
        MinecraftServer server = CharterServer.server();
        return server == null || id == null ? null : server.getPlayerList().getPlayer(id);
    }

    static String name(UUID id) {
        ServerPlayer p = online(id);
        return p != null ? p.getPlainTextName() : rt().describe.player(new PlayerId(id));
    }

    // ---- the gates ----

    /** A sneaking click on a gate: take the side, or open the duel screen. */
    static void gate(ServerPlayer player, Side side) {
        if (phase != Phase.SETUP) {
            bar(player, Text.get("duel.busy"), ChatFormatting.RED);
            return;
        }
        Side mine = sideOf(player.getUUID());
        if (mine != null) {
            screen(player, null);
            return;
        }
        Corner c = corner(side);
        if (c.player != null) {
            bar(player, Text.get("duel.taken", "side", sideName(side), "player", name(c.player)), ChatFormatting.RED);
            return;
        }
        String why = cannotFight(player);
        if (why != null) {
            bar(player, why, ChatFormatting.RED);
            return;
        }
        c.clear();
        c.player = player.getUUID();
        unready();
        Corner o = corner(other(side));
        if (o.player == null) {
            bar(player, Text.get("duel.waiting", "side", sideName(side), "other", sideName(other(side))), colour(side));
            return;
        }
        screen(player, null);
        ServerPlayer opp = online(o.player);
        if (opp != null) screen(opp, Text.get("duel.joined", "player", player.getPlainTextName()));
    }

    /** Why this player cannot take a side now, or null. */
    static String cannotFight(ServerPlayer player) {
        GameType mode = player.gameMode.getGameModeForPlayer();
        // Creative cannot be hurt by a player, so could never lose; a player with no kingdom or race cannot swing.
        if (mode == GameType.SPECTATOR || mode == GameType.CREATIVE || !player.isAlive()) return Text.get("duel.cannot");
        if (Protection.isDrifter(player)) return Text.get("duel.cannot");
        if (charter.mc.combat.Capture.busy(player) || charter.mc.combat.Capture.carrying(player)) return Text.get("duel.cannot");
        if (charter.mc.justice.Jail.held(new PlayerId(player.getUUID()))) return Text.get("duel.cannot");
        return null;
    }

    static String sideName(Side side) {
        return Text.get(side == Side.RED ? "duel.red" : "duel.blue");
    }

    static ChatFormatting colour(Side side) {
        return side == Side.RED ? ChatFormatting.RED : ChatFormatting.BLUE;
    }

    /** Any change to a stake or a side: nobody is agreed or ready any more. */
    static void unready() {
        RED.agreed = BLUE.agreed = false;
        RED.ready = BLUE.ready = false;
    }

    // ---- the screen ----

    /** The duel screen: both stakes and where each side stands, Set stake, Agree, Ready and Leave. */
    public static void screen(ServerPlayer player, String notice) {
        Side mine = sideOf(player.getUUID());
        if (mine == null || phase != Phase.SETUP) return;
        Corner me = corner(mine);
        Corner them = corner(other(mine));
        List<Component> body = new ArrayList<>();
        body.add(BookDialogs.text(line(Side.RED)));
        body.add(BookDialogs.text(line(Side.BLUE)));
        List<BookButton> buttons = new ArrayList<>();
        buttons.add(BookDialogs.act(player, Text.get("duel.button.stake"), null, Duels::stakeForm).icon(BookIcons.YES));
        if (them.player != null && !me.agreed) {
            buttons.add(BookDialogs.act(player, Text.get("duel.button.agree"), null, p -> agree(p)).icon(BookIcons.YES));
        }
        if (them.player != null && me.agreed && them.agreed && !me.ready) {
            buttons.add(BookDialogs.act(player, Text.get("duel.button.ready"), null, p -> ready(p)).icon(BookIcons.WAR));
        }
        buttons.add(BookDialogs.act(player, Text.get("duel.button.leave"), null, p -> leave(p, true)));
        BookDialogs.show(player, BookDialogs.list(Text.get("duel.title"), BookDialogs.withNotice(notice, body), buttons,
                BookDialogs.close()));
    }

    /** "Red: Steve, 10 Sovereigns, agreed" as it stands. */
    static String line(Side side) {
        Corner c = corner(side);
        if (c.player == null) return Text.get("duel.line_open", "side", sideName(side));
        String state = c.ready ? Text.get("duel.state_ready") : c.agreed ? Text.get("duel.state_agreed") : "";
        return Text.get("duel.line", "side", sideName(side), "player", name(c.player), "stake", stakeWords(c.stake), "state", state);
    }

    static String stakeWords(int sovereigns) {
        return sovereigns == 0 ? Text.get("duel.friendly") : Coin.words(Coin.marks(sovereigns));
    }

    static void stakeForm(ServerPlayer player) {
        Side mine = sideOf(player.getUUID());
        if (mine == null || phase != Phase.SETUP) return;
        List<BookInput> inputs = List.of(BookDialogs.textInput("stake", Text.get("duel.form_stake"),
                String.valueOf(corner(mine).stake), 9));
        BookDialogs.show(player, BookDialogs.form(Text.get("duel.title"), List.of(BookDialogs.text(Text.get("duel.form_intro"))), inputs,
                BookDialogs.submit(player, Text.get("duel.form_set"), null, inputs, form -> setStake(form.player(), form.raw())),
                BookDialogs.back(player, p -> screen(p, null))));
    }

    static void setStake(ServerPlayer player, String raw) {
        Side mine = sideOf(player.getUUID());
        if (mine == null || phase != Phase.SETUP) return;
        var values = FormValues.split(raw, 1).orElse(null);
        var n = values == null ? java.util.OptionalInt.empty() : FormValues.integer(values.get(0).strip());
        if (n.isEmpty() || n.getAsInt() < 0) {
            screen(player, Text.get("duel.stake_bad"));
            return;
        }
        String why = cannotPay(player.getUUID(), n.getAsInt());
        if (why != null) {
            screen(player, why);
            return;
        }
        corner(mine).stake = n.getAsInt();
        unready();
        screen(player, Text.get("duel.stake_set", "stake", stakeWords(n.getAsInt())));
        ServerPlayer opp = online(corner(other(mine)).player);
        if (opp != null) screen(opp, Text.get("duel.stake_changed", "player", player.getPlainTextName(), "stake", stakeWords(n.getAsInt())));
    }

    /** Why this player's bank cannot cover the stake, or null. A friendly duel needs no bank. */
    static String cannotPay(UUID player, int sovereigns) {
        if (sovereigns <= 0) return null;
        var port = rt().state.payment;
        if (!port.paysPlayers()) return Text.get("duel.no_bank");
        if (port.balanceOfPlayer(player) < Coin.marks(sovereigns)) return Text.get("duel.short", "stake", stakeWords(sovereigns));
        return null;
    }

    static void agree(ServerPlayer player) {
        Side mine = sideOf(player.getUUID());
        if (mine == null || phase != Phase.SETUP || corner(other(mine)).player == null) return;
        corner(mine).agreed = true;
        refreshBoth(Text.get("duel.agreed", "player", player.getPlainTextName()));
    }

    static void ready(ServerPlayer player) {
        Side mine = sideOf(player.getUUID());
        if (mine == null || phase != Phase.SETUP || !RED.agreed || !BLUE.agreed) return;
        corner(mine).ready = true;
        if (RED.ready && BLUE.ready) {
            begin();
            return;
        }
        refreshBoth(Text.get("duel.is_ready", "player", player.getPlainTextName()));
    }

    static void refreshBoth(String notice) {
        for (Corner c : List.of(RED, BLUE)) {
            ServerPlayer p = online(c.player);
            if (p != null) screen(p, notice);
        }
    }

    /** Gives up a side, before the duel starts. */
    static void leave(ServerPlayer player, boolean tell) {
        Side mine = sideOf(player.getUUID());
        if (mine == null || phase != Phase.SETUP) return;
        corner(mine).clear();
        unready();
        if (tell) bar(player, Text.get("duel.left"), ChatFormatting.GRAY);
        ServerPlayer opp = online(corner(other(mine)).player);
        if (opp != null) screen(opp, Text.get("duel.other_left", "player", player.getPlainTextName()));
    }

    // ---- the start ----

    /** Both ready: the stakes into escrow, then the count. A bank that cannot pay stops it with a line, nobody charged. */
    static void begin() {
        ServerPlayer red = online(RED.player);
        ServerPlayer blue = online(BLUE.player);
        if (red == null || blue == null) {
            unready();
            return;
        }
        for (Corner c : List.of(RED, BLUE)) {
            String why = cannotPay(c.player, c.stake);
            if (why != null) {
                unready();
                refreshBoth(Text.get("duel.cant_cover", "player", name(c.player)));
                return;
            }
        }
        var port = rt().state.payment;
        if (RED.stake > 0 && !escrow.hold(port, RED.player, Coin.marks(RED.stake))) {
            unready();
            refreshBoth(Text.get("duel.cant_cover", "player", name(RED.player)));
            return;
        }
        if (BLUE.stake > 0 && !escrow.hold(port, BLUE.player, Coin.marks(BLUE.stake))) {
            escrow.settle(RED.player, BLUE.player, null);
            escrow.pay(rt());
            unready();
            refreshBoth(Text.get("duel.cant_cover", "player", name(BLUE.player)));
            return;
        }
        phase = Phase.COUNTDOWN;
        countUntil = ticks + COUNT_SECONDS * 20L;
        red.closeContainer();
        blue.closeContainer();
        title(red, String.valueOf(COUNT_SECONDS), "", ChatFormatting.GOLD);
        title(blue, String.valueOf(COUNT_SECONDS), "", ChatFormatting.GOLD);
    }

    static void fight(MinecraftServer server) {
        ServerPlayer red = online(RED.player);
        ServerPlayer blue = online(BLUE.player);
        if (red == null || blue == null) {
            end(server, null, "draw_gone");
            return;
        }
        ServerLevel level = arenaLevel(server);
        if (level == null) {
            end(server, null, "draw_gone");
            return;
        }
        phase = Phase.FIGHT;
        fightUntil = ticks + Math.max(1, knobs().duelMinutes) * 60L * 20L;
        put(red, level, startOf(Side.RED));
        put(blue, level, startOf(Side.BLUE));
        title(red, Text.get("duel.fight"), Text.get("duel.fight_sub", "player", blue.getPlainTextName()), ChatFormatting.RED);
        title(blue, Text.get("duel.fight"), Text.get("duel.fight_sub", "player", red.getPlainTextName()), ChatFormatting.BLUE);
    }

    static ServerLevel arenaLevel(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            if (Protection.dimension(level).equals(knobs().duelDimension)) return level;
        }
        return null;
    }

    static void put(ServerPlayer player, ServerLevel level, Vec3 at) {
        if (player.isPassenger()) player.stopRiding();
        player.teleportTo(level, at.x, at.y, at.z, Set.of(), player.getYRot(), player.getXRot(), true);
    }

    // ---- hits ----

    /** Only the two hurt each other while they fight; they hurt nobody else, and nobody else hurts them. */
    static boolean allowDamage(Entity entity, DamageSource source) {
        if (phase != Phase.FIGHT || !CharterServer.running()) return true;
        Player attacker = FriendlyFire.playerBehind(source.getEntity());
        boolean victimIn = entity instanceof ServerPlayer v && sideOf(v.getUUID()) != null;
        boolean attackerIn = attacker != null && sideOf(attacker.getUUID()) != null;
        if (victimIn && attacker != null && attacker != entity) return duelHit(entity, source);
        if (attackerIn && attacker != entity && entity instanceof Player) return false;
        return true;
    }

    // ---- the end ----

    /** A duellist fell, left the pit or logged out: the other side wins. */
    static void lose(ServerPlayer loser) {
        Side lost = sideOf(loser.getUUID());
        if (lost == null || phase != Phase.FIGHT) return;
        MinecraftServer server = CharterServer.server();
        end(server, other(lost), "win");
    }

    /**
     * The duel is over: {@code winner} null is a draw. Stakes are settled, the loser (or both, in a draw) healed, and
     * both put outside their gates.
     */
    static void end(MinecraftServer server, Side winner, String how) {
        UUID red = RED.player;
        UUID blue = BLUE.player;
        int pot = RED.stake + BLUE.stake;
        escrow.settle(red, blue, winner == null ? null : winner == Side.RED ? red : blue);
        reset();
        escrow.pay(rt());
        ServerLevel level = server == null ? null : arenaLevel(server);
        for (Side side : Side.values()) {
            UUID id = side == Side.RED ? red : blue;
            ServerPlayer p = online(id);
            if (p == null) continue;
            boolean won = side == winner;
            if (!won) heal(p);
            if (level != null) put(p, level, outside(side));
            if (winner == null) {
                title(p, Text.get("duel.draw"), Text.get("duel.draw_sub"), ChatFormatting.GRAY);
            } else if (won) {
                title(p, Text.get("duel.win"), pot > 0 ? Text.get("duel.win_sub", "pot", stakeWords(pot)) : "", ChatFormatting.GOLD);
            } else {
                title(p, Text.get("duel.lose"), "", ChatFormatting.GRAY);
            }
        }
        if (winner != null && level != null) {
            UUID w = winner == Side.RED ? red : blue;
            UUID l = winner == Side.RED ? blue : red;
            ServerPlayer wp = online(w);
            boolean flawless = wp != null && wp.getHealth() >= wp.getMaxHealth();
            String line = Text.get(flawless ? "duel.result_flawless" : "duel.result", "winner", name(w), "loser", name(l));
            Vec3 middle = middle();
            for (ServerPlayer p : level.players()) {
                if (p.position().distanceTo(middle) <= 48) p.sendSystemMessage(Component.literal(line).withStyle(ChatFormatting.GOLD));
            }
        }
    }

    static Vec3 middle() {
        int[] p = knobs().duelPit;
        return new Vec3((p[0] + p[3]) / 2.0 + 0.5, (p[1] + p[4]) / 2.0, (p[2] + p[5]) / 2.0 + 0.5);
    }

    static void heal(ServerPlayer p) {
        p.setHealth(p.getMaxHealth());
        p.clearFire();
        p.removeAllEffects();
    }

    /** A duellist logged out: before the start their side is free; in the count or the fight it is a loss. */
    static void left(ServerPlayer player) {
        if (!CharterServer.running()) return;
        Side mine = sideOf(player.getUUID());
        if (mine == null) return;
        if (phase == Phase.SETUP) {
            leave(player, false);
        } else if (phase == Phase.COUNTDOWN) {
            end(CharterServer.server(), other(mine), "win");
        } else {
            lose(player);
        }
    }

    // ---- the tick ----

    static void tick(MinecraftServer server) {
        ticks++;
        if (!CharterServer.running() || escrow == null) return;
        if (ticks % 1200 == 0) escrow.pay(rt());
        if (phase == Phase.SETUP) {
            if (ticks % 20 == 0) strays();
            return;
        }
        if (phase == Phase.COUNTDOWN) {
            if (ticks >= countUntil) {
                fight(server);
            } else if ((countUntil - ticks) % 20 == 0) {
                String n = String.valueOf((countUntil - ticks) / 20);
                for (Corner c : List.of(RED, BLUE)) {
                    ServerPlayer p = online(c.player);
                    if (p != null) title(p, n, "", ChatFormatting.GOLD);
                }
            }
            if (ticks % WALK_EVERY_TICKS == 0) walkOut(server);
            return;
        }
        if (ticks >= fightUntil) {
            end(server, null, "draw_time");
            return;
        }
        for (Corner c : List.of(RED, BLUE)) {
            ServerPlayer p = online(c.player);
            // Out of the pit by any means (a pearl, a teleport, a portal, the wall): the other side wins.
            if (p != null && !inPit(p)) {
                lose(p);
                return;
            }
        }
        if (ticks % WALK_EVERY_TICKS == 0) walkOut(server);
    }

    /** A waiting side who wandered off gives the side up. */
    static void strays() {
        for (Corner c : List.of(RED, BLUE)) {
            ServerPlayer p = online(c.player);
            if (p == null || !inArenaLevel(p.level()) || p.position().distanceTo(middle()) > STRAY_BLOCKS) {
                if (p != null) leave(p, true);
                else {
                    c.clear();
                    unready();
                }
            }
        }
    }

    /** While a duel is on, anyone else in the pit is walked out of the nearest gate (staff in creative or spectator stay). */
    static void walkOut(MinecraftServer server) {
        ServerLevel level = arenaLevel(server);
        if (level == null) return;
        for (ServerPlayer p : List.copyOf(level.players())) walkOut(p, level);
    }

    /** One player: walked out when they are not duelling and stand in the pit. Public for gametests. */
    public static boolean walkOut(ServerPlayer p, ServerLevel level) {
        if (phase == Phase.SETUP || sideOf(p.getUUID()) != null || !inPit(p)) return false;
        GameType mode = p.gameMode.getGameModeForPlayer();
        if (mode == GameType.SPECTATOR || mode == GameType.CREATIVE) return false;
        Vec3 red = outside(Side.RED);
        Vec3 blue = outside(Side.BLUE);
        put(p, level, p.position().distanceTo(red) <= p.position().distanceTo(blue) ? red : blue);
        bar(p, Text.get("duel.walked_out"), ChatFormatting.RED);
        return true;
    }

    // ---- telling ----

    static void bar(ServerPlayer player, String text, ChatFormatting colour) {
        Cues.actionBar(player, text, colour);
    }

    static void title(ServerPlayer player, String title, String subtitle, ChatFormatting colour) {
        player.connection.send(new ClientboundSetTitlesAnimationPacket(0, 30, 10));
        player.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal(subtitle).withStyle(ChatFormatting.GRAY)));
        player.connection.send(new ClientboundSetTitleTextPacket(Component.literal(title).withStyle(colour)));
    }

    // ---- for gametests ----

    /** Puts these two on red and blue with these stakes, agreed and ready, so a test starts at the count. */
    public static void testPair(ServerPlayer red, ServerPlayer blue, int redStake, int blueStake) {
        reset();
        RED.player = red.getUUID();
        BLUE.player = blue.getUUID();
        RED.stake = redStake;
        BLUE.stake = blueStake;
    }

    /** Agrees and readies both sides, through the same steps as the buttons. */
    public static void testReady(ServerPlayer red, ServerPlayer blue) {
        agree(red);
        agree(blue);
        ready(red);
        ready(blue);
    }

    /** Ends the count now: the fight starts at the next tick. */
    public static void testSkipCount() {
        if (phase == Phase.COUNTDOWN) countUntil = ticks;
    }

    /** Ends the fight's time now: a draw at the next tick. */
    public static void testRunOut() {
        if (phase == Phase.FIGHT) fightUntil = ticks;
    }

    public static boolean testCountingDown() {
        return phase == Phase.COUNTDOWN;
    }

    /** Clears every side and the phase, refunding anything held. */
    public static void testClear() {
        if (phase != Phase.SETUP && escrow != null) escrow.settle(RED.player, BLUE.player, null);
        reset();
        if (escrow != null) escrow.pay(rt());
    }

    /** The sneaking click on a gate, for tests. */
    public static void testGate(ServerPlayer player, Side side) {
        gate(player, side);
    }

    public static Side testSideAt(ServerPlayer player) {
        return sideOf(player.getUUID());
    }

    /** Sets this player's stake through the same check as the form. */
    public static void testStake(ServerPlayer player, int sovereigns) {
        setStake(player, FormValues.join(List.of(String.valueOf(sovereigns))));
    }
}
