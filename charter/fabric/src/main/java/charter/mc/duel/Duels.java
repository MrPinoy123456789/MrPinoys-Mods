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
 *   <li><b>Sides:</b> right-click a gate, plain or sneaking, to fight as its colour (north red, south blue); on Bedrock
 *       a tap. The gates never open (owner, 2026-11-15): duellists are put in and out, nobody walks through.</li>
 *   <li><b>Stakes:</b> the same sneaking click opens the duel screen: both stakes in whole Gold Sovereigns (0 is a
 *       friendly duel, and the two need not match), Agree and Ready. A changed stake clears both agrees.</li>
 *   <li><b>Start:</b> both ready, the stakes leave the banks into escrow ({@link DuelEscrow}), a three second count,
 *       then both stand on their colour.</li>
 *   <li><b>The fight:</b> only the two hurt each other, through every PvP block (spawn, admin land, the newcomer shield,
 *       friendly fire, portal zones, a beef war, the capture down); nobody else hurts them and they hurt nobody else.
 *       Anyone else in the pit is walked out.</li>
 *   <li><b>The end:</b> a hit that would kill does not: the loser is put back to the health they started with and outside their
 *       gate, the winner takes both stakes. Sneaking and clicking your own gate yields, a loss; so does logging out,
 *       unless the server lagged or staff kicked you, which is a draw. Out of the pit for a second is a loss when the
 *       opponent put them there (a hit, an arrow or a wind charge in the last three seconds) or they left by their own
 *       pearl or chorus fruit; anything else (a yank from outside, a climb, a blip) puts them back at the nearest spot
 *       inside (audit 2026-11-15, part two, 3 and 6).</li>
 *   <li><b>Ranged:</b> in the fight the two may use bows, crossbows, tridents, wind charges and splash and lingering
 *       potions on each other (owner, 2026-11-15), through the spawn rules; their harmful effects and fire land on the
 *       opponent only. When the duel ends their arrows, potions, wind charges and clouds left in or near the pit go. After
 *       {@code duelMinutes} it is a draw, stakes back. A loss is not a death, so bounties, wars, the Guild and capture
 *       never see it. A duel heals nobody past where they started and clears no effect they came in with.</li>
 * </ul>
 */
public final class Duels {

    /** Runs before the capture rule (and so every other damage and death rule). */
    public static final Identifier PHASE = Identifier.fromNamespaceAndPath("charter", "duel");
    static final int COUNT_SECONDS = 3;
    static final int WALK_EVERY_TICKS = 5;
    /**
     * Blocks from their own gate a side may stand before it is given up (audit part two, 5): close enough that a side is
     * always held from the admin land around the gates, never from the wild.
     */
    static final int HOLD_BLOCKS = 6;
    /** Seconds a side may sit untouched in setup before it is given up, so nobody holds the only arena (part two, 9). */
    static final int IDLE_SECONDS = 120;
    /** Seconds a side may be held in setup at all, active or not, so the arena is never kept (second audit, 11). */
    static final int SETUP_CAP_SECONDS = 600;
    /** Ticks out of the pit before it counts; one tick out is a blip, not a move. */
    static final int OUT_TICKS = 20;
    /** Ticks after the opponent's hit in which a ring out, or a death with no source (a burn, poison), is theirs. */
    static final int HIT_TICKS = 60;
    /** Ticks after the duellist's own pearl or chorus fruit in which leaving the pit is their own move. */
    static final int PEARL_TICKS = 100;
    /** Scoreboard tags on a duellist, for mods that move or affect players (Foundry): see {@link #mayAffect}. */
    public static final String TAG = "charter.duelling";
    public static final String TAG_VS = "charter.duel_vs.";

    public enum Side { RED, BLUE }

    enum Phase { SETUP, COUNTDOWN, FIGHT }

    /** One side of the arena. */
    static final class Corner {
        UUID player;
        int stake;
        /** This side's terms (empty for none) and how many days they run if this side loses. */
        String terms = "";
        int days = DuelText.DAYS_DEFAULT;
        boolean agreed;
        boolean ready;
        /** The last tick this side did anything in setup, and the tick it was taken. */
        long active;
        long taken;
        /** Whether this side has had its one pause for a dropped connection this duel. */
        boolean dropped;
        /** Ticks in a row out of the pit in the fight. */
        int out;
        /** The last tick the opponent landed a hit or an effect on this side, and this side threw a pearl or ate chorus. */
        long hitAt = -1_000_000;
        long pearlAt = -1_000_000;
        /** Health and effects at the start of the fight: a duel leaves nobody better off than that. */
        float startHealth;
        java.util.Map<net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect>, net.minecraft.world.effect.MobEffectInstance> startEffects = java.util.Map.of();

        void clear() {
            player = null;
            stake = 0;
            terms = "";
            days = DuelText.DAYS_DEFAULT;
            agreed = false;
            ready = false;
            active = 0;
            taken = 0;
            dropped = false;
            out = 0;
            hitAt = -1_000_000;
            pearlAt = -1_000_000;
            startHealth = 0;
            startEffects = java.util.Map.of();
        }
    }

    static final Corner RED = new Corner();
    static final Corner BLUE = new Corner();
    static Phase phase = Phase.SETUP;
    static long ticks;
    static long countUntil;
    static long fightUntil;
    static DuelEscrow escrow;
    /**
     * The pause after a connection drop (owner, 2026-11-15: "grace to rejoin"): the side that dropped, until when it may
     * come back, the fight time left when it paused, and where the leaver stood. {@code resumeAt} is the end of the three
     * second count once they are back. While paused nothing in the pit changes: both are held exactly as they were.
     */
    static Side paused;
    static long pauseUntil;
    static long resumeAt;
    static long fightLeft;
    static Vec3 leftAt;
    /** The tick the pause began: ring out marks move forward by the pause's length at the resume (fourth audit, 1). */
    static long pausedAt;
    static float leftYaw;
    static float leftPitch;
    /** Ticks after a pause starts in which the waiting one dropping too is a draw, not their loss. */
    static final int BOTH_DROP_TICKS = 10;
    /** Each side's state while held: put back on them every tick of the pause. */
    static final java.util.Map<UUID, Held> HELD = new java.util.HashMap<>();

    /** A player's state at the pause: where, health, effects with their time left, hunger, fire, air. */
    record Held(Vec3 at, float yaw, float pitch, float health, float absorption, java.util.Map<net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect>, net.minecraft.world.effect.MobEffectInstance> effects, int food, float saturation, int fire,
                int air, double fall, Vec3 motion) {
        static Held of(ServerPlayer p) {
            java.util.Map<net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect>, net.minecraft.world.effect.MobEffectInstance> e = new java.util.HashMap<>();
            p.getActiveEffectsMap().forEach((k, v) -> e.put(k, new net.minecraft.world.effect.MobEffectInstance(v)));
            var food = p.getFoodData();
            return new Held(p.position(), p.getYRot(), p.getXRot(), p.getHealth(), p.getAbsorptionAmount(), e, food.getFoodLevel(),
                    food.getSaturationLevel(), p.getRemainingFireTicks(), p.getAirSupply(), p.fallDistance, p.getDeltaMovement());
        }

        /**
         * Each tick of the pause: no move, no heal, no hunger, no fire burning out, no item in use (fourth audit, 2 and 5).
         * An effect is re-added only when it went or changed level, so absorption and Health Boost are never refilled and
         * Bedrock sees no flicker; their time left is put back once, at the resume. Health and absorption come last, after
         * the effects, so Health Boost hearts are never clipped.
         */
        void hold(ServerPlayer p) {
            if (p.position().distanceToSqr(at) > 0.0001) {
                p.teleportTo((ServerLevel) p.level(), at.x, at.y, at.z, Set.of(), yaw, pitch, true);
            }
            p.setDeltaMovement(Vec3.ZERO);
            p.fallDistance = 0;
            if (p.isUsingItem()) p.stopUsingItem();
            for (var k : List.copyOf(p.getActiveEffectsMap().keySet())) if (!effects.containsKey(k)) p.removeEffect(k);
            effects.forEach((k, v) -> {
                var now = p.getEffect(k);
                if (now == null || now.getAmplifier() != v.getAmplifier()) {
                    p.removeEffect(k);
                    p.addEffect(new net.minecraft.world.effect.MobEffectInstance(v));
                }
            });
            p.setHealth(health);
            p.setAbsorptionAmount(absorption);
            var f = p.getFoodData();
            f.setFoodLevel(food);
            f.setSaturation(saturation);
            p.setRemainingFireTicks(fire);
            p.setAirSupply(air);
        }

        /** At the resume: every effect's time left as it was at the pause, and the fall and the swing under way given back. */
        void release(ServerPlayer p) {
            effects.forEach((k, v) -> {
                var now = p.getEffect(k);
                if (now == null || now.getDuration() != v.getDuration() || now.getAmplifier() != v.getAmplifier()) {
                    p.removeEffect(k);
                    p.addEffect(new net.minecraft.world.effect.MobEffectInstance(v));
                }
            });
            p.setHealth(health);
            p.setAbsorptionAmount(absorption);
            p.fallDistance = fall;
            p.setDeltaMovement(motion);
            p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket(p));
        }
    }
    /** Duellists who were offline when their duel ended, to be put out and restored when they come back. */
    static DuelRejoin rejoin;
    /** For tests: a player the duel treats as offline. */
    static UUID testGone;
    static DuelRecord record;
    /** Who backed down in the count and why, read by the next {@link #end} and then cleared. */
    static UUID backer;
    static String backReason = "";
    /** The duel as it stood when the count started: what the record writes at the end. */
    static DuelRecord.Result frozen;
    /** The duel being counted down or fought, named in both bank lines (audit 2026-11-15, 9). */
    static String duelId = "";
    /** Bumped by every stake or side change; an Agree or Ready made on an older screen is not taken (audit 8). */
    static int version;
    /** The two who fought the duel that ended on {@link #endedAt}, so the killing blow's own hit tags nobody. */
    static UUID endedRed;
    static UUID endedBlue;
    static long endedAt = -1;

    private Duels() {
    }

    private static CharterRuntime rt() {
        return CharterServer.runtime();
    }

    private static Knobs knobs() {
        return rt().knobs;
    }

    public static void register() {
        foundryHook();
        DuelPages.register();
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            reset();
            escrow = new DuelEscrow(CharterServer.charterDir(server).resolve("duel-escrow.json"));
            record = new DuelRecord(CharterServer.charterDir(server).resolve("duel-log.json"));
            charter.mc.CharterMod.LOG.info(DuelText.filterFound()
                    ? "Duels: chat filter found; duel terms are checked"
                    : "Duels: no chat filter (chatguard.api.ChatGuardApi); duel terms stay in game and the stakes channel shows \"terms on record\"");
            // Stakes held when the server last stopped or crashed go back to their owners.
            escrow.refundHeld();
            escrow.pay(rt());
            rejoin = new DuelRejoin(CharterServer.charterDir(server).resolve("duel-rejoin.json"));
        });
        // A stop mid duel is a draw, but nothing is paid now: Currency may already have closed its bank. The refunds stay
        // in duel-escrow.json and are paid at the next start, whichever mod stops first (audit 2026-11-15, 2).
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (CharterServer.running() && phase != Phase.SETUP) end(server, null, "draw_stop", false);
            if (record != null) record.flush();
        });
        UseBlockCallback.EVENT.addPhaseOrdering(PHASE, Event.DEFAULT_PHASE);
        // A frozen player is refused first; the duel gate then answers before the land rules.
        UseBlockCallback.EVENT.addPhaseOrdering(charter.mc.moderation.Freeze.PHASE, PHASE);
        UseBlockCallback.EVENT.register(PHASE, (player, level, hand, hit) -> {
            if (!(player instanceof ServerPlayer sp) || !CharterServer.running()) return InteractionResult.PASS;
            Side side = gateAt(level, hit.getBlockPos());
            if (side == null) return InteractionResult.PASS;
            // The gates never open, for anyone (owner, 2026-11-15: "closed permanently"). Every click on one is answered
            // here, so nothing in hand is placed or used on it either.
            if (hand != InteractionHand.MAIN_HAND) return InteractionResult.FAIL;
            if (phase != Phase.SETUP) {
                // A duellist's sneaking click on their own gate yields; a plain click there does nothing, so a swing at
                // the gate in the fight never gives up.
                boolean mine = sideOf(sp.getUUID()) == side;
                if (phase == Phase.FIGHT && mine) {
                    if (sp.isShiftKeyDown()) askToYield(sp);
                } else if (sideOf(sp.getUUID()) == null) {
                    bar(sp, Text.get("duel.busy"), ChatFormatting.RED);
                }
                return InteractionResult.FAIL;
            }
            if (!knobs().duelsEnabled) {
                bar(sp, Text.get("duel.closed"), ChatFormatting.GRAY);
                return InteractionResult.FAIL;
            }
            // A plain click or a sneaking one: take the side, or open the screen on your own side.
            gate(sp, side);
            return InteractionResult.SUCCESS;
        });
        // The opponent's hit counts for a ring out where it lands, shield blocks included, never on a harmless probe
        // (second audit, E).
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            if (entity instanceof ServerPlayer v && duelHit(v, source)) marked(v);
        });
        ServerLivingEntityEvents.ALLOW_DAMAGE.addPhaseOrdering(PHASE, charter.mc.combat.Capture.PHASE);
        ServerLivingEntityEvents.ALLOW_DAMAGE.register(PHASE, (entity, source, amount) -> allowDamage(entity, source));
        ServerLivingEntityEvents.ALLOW_DEATH.addPhaseOrdering(PHASE, charter.mc.combat.Capture.PHASE);
        ServerLivingEntityEvents.ALLOW_DEATH.register(PHASE, (entity, source, amount) -> {
            if (!(entity instanceof ServerPlayer loser)) return true;
            // Both stay safe to the end of the tick their duel ended in: one burst can hit both (second audit, 9).
            if (endedAt == ticks && (loser.getUUID().equals(endedRed) || loser.getUUID().equals(endedBlue))) {
                loser.setHealth(1f);
                return false;
            }
            if (phase != Phase.FIGHT || sideOf(loser.getUUID()) == null) return true;
            // The blow that would kill ends the duel instead: no death, so no totem, no drops, no bounty. The duellist
            // who would die loses (second audit, 2): the opponent's hit, a burn, poison, their own fall or pearl alike.
            // Only damage from outside play (falling out of the world, /kill) is a draw. Mobs and third parties never
            // reach here: their damage is refused first.
            if (source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY)) end(CharterServer.server(), null, "draw_other");
            else lose(loser, duelHit(loser, source) ? "kill" : "died");
            return false;
        });
        // Second audit, 3: while a duel is underway nobody leads, arrests, carries or otherwise handles a duellist, and a
        // duellist handles nobody. Asked before every other right click on a player.
        net.fabricmc.fabric.api.event.player.UseEntityCallback.EVENT.addPhaseOrdering(PHASE, Event.DEFAULT_PHASE);
        net.fabricmc.fabric.api.event.player.UseEntityCallback.EVENT.register(PHASE, (player, level, hand, entity, hit) -> {
            if (phase == Phase.SETUP) return InteractionResult.PASS;
            // A duellist mounts nothing and handles nothing while the duel is on (second audit, I).
            if (!(entity instanceof ServerPlayer target)) {
                if (sideOf(player.getUUID()) == null) return InteractionResult.PASS;
                if (player instanceof ServerPlayer sp && hand == InteractionHand.MAIN_HAND) bar(sp, Text.get("duel.busy"), ChatFormatting.RED);
                return InteractionResult.FAIL;
            }
            if (sideOf(player.getUUID()) == null && sideOf(target.getUUID()) == null) return InteractionResult.PASS;
            if (player instanceof ServerPlayer sp && hand == InteractionHand.MAIN_HAND) bar(sp, Text.get("duel.busy"), ChatFormatting.RED);
            return InteractionResult.FAIL;
        });
        // Second audit, 1, 3 and 4: no player or Lord action removes, punishes or changes a duellist while a duel is on.
        charter.engine.ActionEngine.guard = Duels::refusesAction;
        // A thing thrown right beside the pit is stopped as it appears, before its first tick (third audit, 8).
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (!CharterServer.running() || !knobs().duelsEnabled || !inArenaLevel(level)) return;
            if (!(entity instanceof net.minecraft.world.entity.projectile.Projectile) && !(entity instanceof net.minecraft.world.entity.AreaEffectCloud)) return;
            if (!nearPit(entity)) return;
            if (stops(entity, owner(entity))) entity.discard();
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> left(handler.player));
        // Tags left by a crash mid duel come off at the next join.
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> joined(handler.player));
        ServerTickEvents.END_SERVER_TICK.register(Duels::tick);
        // In a pause a duellist uses, places, breaks and hits nothing.
        net.fabricmc.fabric.api.event.player.AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) ->
                paused != null && sideOf(player.getUUID()) != null ? InteractionResult.FAIL : InteractionResult.PASS);
        net.fabricmc.fabric.api.event.player.AttackBlockCallback.EVENT.register((player, level, hand, pos, dir) ->
                paused != null && sideOf(player.getUUID()) != null ? InteractionResult.FAIL : InteractionResult.PASS);
        UseBlockCallback.EVENT.register(PHASE, (player, level, hand, hit) ->
                paused != null && sideOf(player.getUUID()) != null ? InteractionResult.FAIL : InteractionResult.PASS);
        // In a duel a duellist places no fluid and no block, staff included (third audit, 7).
        UseBlockCallback.EVENT.register(PHASE, (player, level, hand, hit) -> placing(player, player.getItemInHand(hand), true) ? InteractionResult.FAIL : InteractionResult.PASS);
        net.fabricmc.fabric.api.event.player.UseItemCallback.EVENT.register((player, level, hand) -> {
            if (placing(player, player.getItemInHand(hand), false)) return InteractionResult.FAIL;
            if (paused != null && sideOf(player.getUUID()) != null) return InteractionResult.FAIL;
            if (phase == Phase.FIGHT && player instanceof ServerPlayer sp && sideOf(sp.getUUID()) != null) {
                var item = sp.getItemInHand(hand);
                if (item.is(net.minecraft.world.item.Items.ENDER_PEARL) || item.is(net.minecraft.world.item.Items.CHORUS_FRUIT)) {
                    corner(sideOf(sp.getUUID())).pearlAt = ticks;
                }
            }
            return InteractionResult.PASS;
        });
    }

    /**
     * Foundry's knockback, yank and harmful effects ask {@code foundry.api.FoundryProtection} (Foundry 74c09c1e on). A soft
     * dependency: Foundry missing or older leaves this silently off, and the duel still never loses to a third party's
     * yank (the ring out needs the opponent's own hit).
     */
    private static java.lang.reflect.Method shiftCooldowns;
    private static boolean shiftLooked;

    /**
     * Moves every running Foundry cooldown of this player forward by {@code ticks} (the pause), through
     * {@code foundry.api.FoundryCooldowns.shift}. Silent when Foundry is missing or older. Server thread only.
     */
    static void foundryShift(UUID player, long ticks) {
        if (!shiftLooked) {
            shiftLooked = true;
            try {
                shiftCooldowns = Class.forName("foundry.api.FoundryCooldowns").getMethod("shift", UUID.class, long.class);
            } catch (ReflectiveOperationException | LinkageError e) {
                shiftCooldowns = null;
            }
        }
        if (shiftCooldowns == null || ticks <= 0) return;
        try {
            shiftCooldowns.invoke(null, player, ticks);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            // A Foundry that fails here changes nothing of the duel.
        }
    }

    static void foundryHook() {
        try {
            java.util.function.BiPredicate<ServerPlayer, ServerPlayer> rule = Duels::foundryMay;
            Class.forName("foundry.api.FoundryProtection").getMethod("register", java.util.function.BiPredicate.class).invoke(null, rule);
            charter.mc.CharterMod.LOG.info("Duels: Foundry protection hook registered");
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            // Foundry is absent or has no hook: nothing to do.
        }
    }

    /**
     * Whether Foundry may push, pull or put a harmful effect from {@code caster} on {@code target}: in a duel, a duellist
     * only by their opponent, and a duellist on nobody but their opponent (or themselves).
     */
    public static boolean foundryMay(ServerPlayer caster, ServerPlayer target) {
        if (caster == null || target == null) return true;
        Side c = sideOf(caster.getUUID());
        Side t = sideOf(target.getUUID());
        // In setup nobody moves a player holding a side (second audit, 11); otherwise anything goes.
        if (phase == Phase.SETUP) return t == null || caster == target;
        if (t != null) {
            boolean opponent = c != null && c != t;
            // A yank or push from the opponent that passes: a fair ring out (second audit, B).
            if (opponent) marked(target);
            return caster == target || opponent;
        }
        return c == null;
    }

    static void reset() {
        RED.clear();
        BLUE.clear();
        phase = Phase.SETUP;
        paused = null;
        resumeAt = 0;
        HELD.clear();
        frozen = null;
        version++;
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

    /** Whether a duel is counting down or being fought: the arena knobs wait for it to end. */
    public static boolean underway() {
        return phase != Phase.SETUP;
    }

    /**
     * Whether this hit is between the two duellists, now or in the duel that ended this tick (the killing blow ends the
     * duel before the damage is done). The combat tag skips such hits, so a duel never leaves a combat log body.
     */
    public static boolean duelPair(Entity victim, Entity cause) {
        if (duelHit(victim, cause)) return true;
        if (endedAt != ticks || !(victim instanceof ServerPlayer v)) return false;
        Player attacker = FriendlyFire.playerBehind(cause);
        if (attacker == null || attacker == v) return false;
        UUID a = attacker.getUUID();
        UUID b = v.getUUID();
        return (a.equals(endedRed) && b.equals(endedBlue)) || (a.equals(endedBlue) && b.equals(endedRed));
    }

    /**
     * Whether a fishing rod pull on this entity is refused: nobody but the opponent reels a duellist, since being dragged
     * out of the pit loses the duel (audit 2026-11-15, 5).
     */
    public static boolean pullRefused(Entity hooked, ServerPlayer angler) {
        if (Fights.pullRefused(hooked, angler)) return true;
        // A side held in setup is not reeled either: pulled 6 blocks from the gate, it would be given up (second audit, 11).
        if (!(hooked instanceof ServerPlayer v) || sideOf(v.getUUID()) == null) return false;
        if (phase == Phase.SETUP) return angler != v;
        if (!duelHit(v, angler)) return true;
        marked(v);
        return false;
    }

    /**
     * Whether this hit is one duellist on the other in a duel being fought: every PvP block lets it through. Called by
     * the spawn, friendly fire, portal zone, beef war and capture rules.
     */
    public static boolean duelHit(Entity victim, Entity cause) {
        if (Fights.pairHit(victim, cause)) return true;
        if (phase != Phase.FIGHT || paused != null || !(victim instanceof ServerPlayer v)) return false;
        Player attacker = duellistBehind(cause);
        if (attacker == null || attacker == v) return false;
        Side a = sideOf(attacker.getUUID());
        Side b = sideOf(v.getUUID());
        return a != null && b != null && a != b;
    }

    public static boolean duelHit(Entity victim, DamageSource source) {
        return duelHit(victim, source.getEntity());
    }

    /**
     * The player a duel hit can come from: the player, or the owner of their arrow or other projectile. Never the owner
     * of a pet, which is not in the duel and cannot be hit back (audit part two, 1).
     */
    static Player duellistBehind(Entity cause) {
        if (cause instanceof Player p) return p;
        if (cause instanceof net.minecraft.world.entity.OwnableEntity) return null;
        if (cause instanceof net.minecraft.world.entity.TraceableEntity t && t.getOwner() instanceof Player p) return p;
        return null;
    }

    /**
     * Whether this damage to a duellist is the fight's own: the opponent's hit, or damage with no source at all (a burn,
     * poison or a fall in the pit) while the fight is on. Spawn and staff godmode let it through (owner, 2026-11-15:
     * "staff can duel, ranged in duels"); a mob or a third party stays refused by {@link #allowDamage}.
     */
    public static boolean duelDamage(Entity victim, DamageSource source) {
        if (duelHit(victim, source)) return true;
        if (Fights.pairDamage(victim, source)) return true;
        return phase == Phase.FIGHT && source.getEntity() == null && victim instanceof ServerPlayer v && sideOf(v.getUUID()) != null
                && !source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY);
    }

    /** Whether this player is fighting a duel now and may use their bow, potions and the like in spawn. */
    public static boolean armed(Player player) {
        if (Fights.armed(player)) return true;
        return phase == Phase.FIGHT && player instanceof ServerPlayer sp && sideOf(sp.getUUID()) != null && inPit(sp);
    }

    /** Whether an explosion's push on this entity is the duel's own: the opponent's wind charge, or the duellist's own. */
    public static boolean duelPush(Entity entity, Entity source) {
        if (Fights.pairPush(entity, source)) return true;
        if (phase != Phase.FIGHT || !(entity instanceof ServerPlayer v) || sideOf(v.getUUID()) == null || source == null) return false;
        Player by = duellistBehind(source);
        if (by == null || sideOf(by.getUUID()) == null) return false;
        // The opponent's wind charge: a fair ring out (second audit, B).
        if (by != v) marked(v);
        return true;
    }

    /** The opponent just hit, pushed or pulled this duellist: leaving the pit in the next few seconds is a ring out. */
    static void marked(ServerPlayer v) {
        Side s = sideOf(v.getUUID());
        if (phase == Phase.FIGHT && paused == null && s != null) corner(s).hitAt = ticks;
    }

    /**
     * For mods that move or affect players (Foundry's knockback, yank and effects): whether {@code caster} may do that to
     * {@code target} now. False only when the target is in a duel being counted down or fought and the caster is not their
     * opponent. A mod without Charter on its class path reads the same answer from the scoreboard tags: a player tagged
     * {@link #TAG} may be affected only by the player whose UUID follows {@link #TAG_VS} in another of their tags.
     */
    public static boolean mayAffect(Entity caster, Entity target) {
        if (phase == Phase.SETUP || !(target instanceof ServerPlayer v) || sideOf(v.getUUID()) == null) return true;
        Player by = FriendlyFire.playerBehind(caster);
        if (by == null) return false;
        Side a = sideOf(by.getUUID());
        Side b = sideOf(v.getUUID());
        return a != null && a != b;
    }

    /** Whether an effect on this player is refused: in a duel, only the duellists themselves give each other effects. */
    public static boolean refusesEffect(net.minecraft.world.entity.LivingEntity target, Entity source) {
        if (Fights.refusesEffect(target, source)) return true;
        if (phase == Phase.SETUP || source == null || !(target instanceof ServerPlayer v) || sideOf(v.getUUID()) == null) return false;
        Player by = FriendlyFire.playerBehind(source);
        if (by != null && sideOf(by.getUUID()) == null) return true;
        if (by != null && by != v && phase == Phase.FIGHT && paused == null) corner(sideOf(v.getUUID())).hitAt = ticks;
        return false;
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

    /** The spot in the pit nearest to {@code at}: half a block in from each wall, feet on the pit's floor or above. */
    static Vec3 nearestIn(Vec3 at) {
        // The box's edge columns are the walls and gates: one block inside them, at the starts' floor height.
        int[] p = knobs().duelPit;
        double x = Math.clamp(at.x, Math.min(p[0], p[3]) + 1.5, Math.max(p[0], p[3]) - 0.5);
        double z = Math.clamp(at.z, Math.min(p[2], p[5]) + 1.5, Math.max(p[2], p[5]) - 0.5);
        return new Vec3(x, startOf(Side.RED).y, z);
    }

    /** Where to put back a duellist who left: the nearest spot inside, or their own start when that spot is not free. */
    static Vec3 putBackSpot(ServerPlayer p, ServerLevel level, Side side) {
        Vec3 spot = nearestIn(p.position());
        var box = p.getBoundingBox().move(spot.subtract(p.position()));
        return level.noCollision(p, box) ? spot : startOf(side);
    }

    static Vec3 startOf(Side side) {
        int[] s = side == Side.RED ? knobs().duelRedStart : knobs().duelBlueStart;
        return new Vec3(s[0] + 0.5, s[1] + 1, s[2] + 0.5);
    }

    static ServerPlayer online(UUID id) {
        MinecraftServer server = CharterServer.server();
        if (id != null && id.equals(testGone)) return null;
        return server == null || id == null ? null : server.getPlayerList().getPlayer(id);
    }

    static String name(UUID id) {
        ServerPlayer p = online(id);
        return p != null ? p.getPlainTextName() : rt().describe.player(new PlayerId(id));
    }

    // ---- the gates ----

    /** A click on a gate: take the side, or open the duel screen. */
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
        c.active = ticks;
        c.taken = ticks;
        unready();
        Corner o = corner(other(side));
        if (o.player == null) {
            bar(player, waitingLine(side), colour(side));
            return;
        }
        screen(player, null);
        ServerPlayer opp = online(o.player);
        if (opp != null) screen(opp, Text.get("duel.joined", "player", player.getPlainTextName()));
    }

    /**
     * Why this player cannot fight now, or null. Asked at the gate, when both are ready, when the fight starts and every
     * tick of it (audit 2026-11-15, 3).
     */
    static String cannotFight(ServerPlayer player) {
        GameType mode = player.gameMode.getGameModeForPlayer();
        // Creative cannot be hurt, so could never lose; a player with no kingdom or race cannot swing. Staff godmode
        // gives way to the duel's own hits (audit part two, 2), so staff duel like anyone.
        if (mode == GameType.SPECTATOR || mode == GameType.CREATIVE) return Text.get("duel.cannot_mode");
        if (!player.isAlive()) return Text.get("duel.cannot");
        if (charter.mc.moderation.Freeze.frozen(player)) return Text.get("duel.cannot_frozen");
        if (Protection.isDrifter(player)) return Text.get("duel.cannot_drifter");
        // A fight already on is not walked away from into the pit. Duel hits never tag, so only an outside fight does.
        if (charter.mc.combat.CombatLog.tagged(player)) return Text.get("duel.in_combat");
        if (charter.mc.combat.Capture.busy(player)) return Text.get("duel.cannot_downed");
        if (charter.mc.combat.Capture.carrying(player)) return Text.get("duel.cannot_carrying");
        if (charter.mc.justice.Jail.held(new PlayerId(player.getUUID()))) return Text.get("duel.cannot_jailed");
        return null;
    }

    /** "You're Red. Waiting for someone at the Blue gate." */
    static String waitingLine(Side side) {
        return Text.get("duel.waiting", "side", sideName(side), "other", sideName(other(side)));
    }

    /** While one side waits alone, the line again every few seconds: an action bar fades, and the wait can be long. */
    static void remindWaiting() {
        for (Side side : Side.values()) {
            Corner c = corner(side);
            if (c.player == null || corner(other(side)).player != null) continue;
            ServerPlayer p = online(c.player);
            if (p != null) bar(p, waitingLine(side), colour(side));
        }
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
        version++;
    }

    // ---- the screen ----

    /** The duel screen: both stakes and where each side stands, Set stake, Agree, Ready and Leave. */
    public static void screen(ServerPlayer player, String notice) {
        Side mine = sideOf(player.getUUID());
        if (mine == null || phase != Phase.SETUP) return;
        Corner me = corner(mine);
        Corner them = corner(other(mine));
        List<Component> body = new ArrayList<>();
        // Three lines at most: each side with its stake and terms, then the disconnect warning and the time limit (owner,
        // 2026-11-15), with the terms rule after them when there are terms. On the screen with Agree and Ready.
        body.add(BookDialogs.text(line(Side.RED) + (RED.terms.isEmpty() ? "" : " " + termsLine(Side.RED))));
        body.add(BookDialogs.text(line(Side.BLUE) + (BLUE.terms.isEmpty() ? "" : " " + termsLine(Side.BLUE))));
        boolean anyTerms = !RED.terms.isEmpty() || !BLUE.terms.isEmpty();
        body.add(BookDialogs.text(warning() + " " + Text.get("duel.time_draw", "minutes", Math.max(1, knobs().duelMinutes))
                + (anyTerms ? " " + Text.get("duel.terms_rule") : "")));
        List<BookButton> buttons = new ArrayList<>();
        buttons.add(BookDialogs.act(player, Text.get("duel.button.stake"), null, Duels::stakeForm).icon(BookIcons.YES));
        int seen = version;
        if (them.player != null && !me.agreed) {
            buttons.add(BookDialogs.act(player, Text.get("duel.button.agree"), null, p -> agree(p, seen)).icon(BookIcons.YES));
        }
        if (them.player != null && me.agreed && them.agreed && !me.ready) {
            buttons.add(BookDialogs.act(player, Text.get("duel.button.ready"), null, p -> ready(p, seen)).icon(BookIcons.WAR));
        }
        buttons.add(BookDialogs.act(player, Text.get("duel.button.leave"), null, p -> leave(p, true)));
        if (notice == null) notice = nextStep(me, them);
        BookDialogs.show(player, BookDialogs.list(Text.get("duel.title"), BookDialogs.withNotice(notice, body), buttons,
                BookDialogs.close()));
    }

    /** What to do now on the screen, for a first timer: agree, wait, or press Ready. */
    static String nextStep(Corner me, Corner them) {
        if (them.player == null) return Text.get("duel.next_wait_side");
        if (!me.agreed) return Text.get("duel.next_agree");
        if (!them.agreed) return Text.get("duel.next_wait_agree", "player", name(them.player));
        if (!me.ready) return Text.get("duel.next_ready");
        return Text.get("duel.next_wait_ready", "player", name(them.player));
    }

    /** "Red: Steve, 10 Sovereigns, agreed" as it stands. */
    static String line(Side side) {
        Corner c = corner(side);
        if (c.player == null) return Text.get("duel.line_open", "side", sideName(side));
        String state = c.ready ? Text.get("duel.state_ready") : c.agreed ? Text.get("duel.state_agreed") : "";
        return Text.get("duel.line", "side", sideName(side), "player", name(c.player), "stake", stakeWords(c.stake), "state", state);
    }

    /** "Red's terms, 7 days: no kills on Everdelle". Player text, shown as plain text only. */
    /** The two who last backed down and the tick it happened. */
    static UUID lastBackA;
    static UUID lastBackB;
    static long lastBackAt = -1_000_000;
    /** Ticks two players wait to ready again after one of them backed down (text review, 5). */
    static final int BACK_DOWN_WAIT_TICKS = 30 * 20;

    static long backDownWait(UUID a, UUID b) {
        boolean same = (a != null && b != null) && ((a.equals(lastBackA) && b.equals(lastBackB)) || (a.equals(lastBackB) && b.equals(lastBackA)));
        return same ? Math.max(0, lastBackAt + BACK_DOWN_WAIT_TICKS - ticks) : 0;
    }

    /** Notes who is backing down in the count and why (a lang key), for the record the coming end writes. */
    static void backedDown(UUID player, String reasonKey) {
        backer = player;
        backReason = Text.get(reasonKey);
    }

    static String termsLine(Side side) {
        Corner c = corner(side);
        return Text.get(c.days <= 0 ? "duel.terms_line_once" : "duel.terms_line", "side", sideName(side), "player", name(c.player),
                "days", c.days, "terms", DuelText.quoted(c.terms));
    }

    static String stakeWords(int sovereigns) {
        return sovereigns == 0 ? Text.get("duel.friendly") : Coin.words(Coin.marks(sovereigns));
    }

    static void stakeForm(ServerPlayer player) {
        Side mine = sideOf(player.getUUID());
        if (mine == null || phase != Phase.SETUP) return;
        Corner me = corner(mine);
        List<BookInput> inputs = List.of(BookDialogs.textInput("stake", Text.get("duel.form_stake"), String.valueOf(me.stake), 9),
                BookDialogs.textInput("terms", Text.get("duel.form_terms"), me.terms, DuelText.MAX),
                BookDialogs.textInput("days", Text.get("duel.form_days"), me.days <= 0 ? "" : String.valueOf(me.days), 2));
        BookDialogs.show(player, BookDialogs.form(Text.get("duel.title"), List.of(BookDialogs.text(Text.get("duel.form_intro"))), inputs,
                BookDialogs.submit(player, Text.get("duel.form_set"), null, inputs, form -> setStake(form.player(), form.raw())),
                BookDialogs.back(player, p -> screen(p, null))));
    }

    static void setStake(ServerPlayer player, String raw) {
        Side mine = sideOf(player.getUUID());
        if (mine == null || phase != Phase.SETUP) return;
        var values = stakeForm(raw);
        var n = values == null ? java.util.OptionalInt.empty() : FormValues.integer(values.get(0).strip());
        if (n.isEmpty() || n.getAsInt() < 0) {
            screen(player, Text.get("duel.stake_bad"));
            return;
        }
        Corner mineCorner = corner(mine);
        String terms = values.size() > 1 ? DuelText.clean(values.get(1)) : mineCorner.terms;
        int days = values.size() > 2 ? DuelText.days(values.get(2)) : mineCorner.days;
        if (days < 0) {
            screen(player, Text.get("duel.days_bad", "max", DuelText.DAYS_MAX));
            return;
        }
        // The chat filter (owner, 2026-11-15: "filter terms"). The line is never shown back or to anyone else.
        if (!DuelText.allowed(terms)) {
            screen(player, Text.get("duel.terms_reword"));
            return;
        }
        String why = cannotPay(player.getUUID(), n.getAsInt());
        if (why != null) {
            screen(player, why);
            return;
        }
        // Everything checked: only now does anything change (text review, 1). Any change to stake, terms or days clears
        // both Agrees, moves the screen version on and shows the other side.
        boolean termsChanged = !terms.equals(mineCorner.terms) || days != mineCorner.days;
        boolean stakeChanged = mineCorner.stake != n.getAsInt();
        if (!termsChanged && !stakeChanged) {
            // The same again is no change: it keeps nobody's side alive and clears nobody's Agree (second audit, 11).
            screen(player, Text.get("duel.stake_same", "stake", stakeWords(n.getAsInt())));
            return;
        }
        mineCorner.stake = n.getAsInt();
        mineCorner.terms = terms;
        mineCorner.days = days;
        mineCorner.active = ticks;
        unready();
        screen(player, termsChanged ? Text.get(terms.isEmpty() ? "duel.terms_none" : "duel.terms_set")
                : Text.get("duel.stake_set", "stake", stakeWords(n.getAsInt())));
        ServerPlayer opp = online(corner(other(mine)).player);
        if (opp != null) screen(opp, Text.get(termsChanged ? "duel.terms_changed" : "duel.stake_changed", "player", player.getPlainTextName(),
                "stake", stakeWords(n.getAsInt())));
    }

    /**
     * The stake form's values: the stake, the terms and the days, or the stake alone. The form joins its boxes with a bar,
     * so a bar typed in the terms would split them wrong: the stake is the first piece, the days the last, and the terms
     * everything between, bars and all (owner, 2026-11-16). Null when it does not read.
     */
    static List<String> stakeForm(String raw) {
        if (raw == null || !raw.startsWith(FormValues.PREFIX)) return null;
        String[] parts = raw.substring(FormValues.PREFIX.length()).split("\\|", -1);
        if (parts.length == 1) return List.of(parts[0].strip());
        if (parts.length < 3) return null;
        String terms = String.join("|", java.util.Arrays.copyOfRange(parts, 1, parts.length - 1));
        return List.of(parts[0].strip(), terms.strip(), parts[parts.length - 1].strip());
    }

    /** Why this player's bank cannot cover the stake, or null. A friendly duel needs no bank. */
    static String cannotPay(UUID player, int sovereigns) {
        if (sovereigns <= 0) return null;
        var port = rt().state.payment;
        if (!port.paysPlayers()) return Text.get("duel.no_bank");
        if (port.balanceOfPlayer(player) < Coin.marks(sovereigns)) return Text.get("duel.short", "stake", stakeWords(sovereigns));
        return null;
    }

    /** Agree, from a screen drawn at {@code seen}: if a stake or side changed since, the screen is shown again instead. */
    static void agree(ServerPlayer player, int seen) {
        Side mine = sideOf(player.getUUID());
        if (mine == null || phase != Phase.SETUP || corner(other(mine)).player == null) return;
        if (seen != version) {
            screen(player, Text.get("duel.stale"));
            return;
        }
        corner(mine).agreed = true;
        corner(mine).active = ticks;
        refreshBoth(Text.get("duel.agreed", "player", player.getPlainTextName()));
    }

    static void ready(ServerPlayer player, int seen) {
        Side mine = sideOf(player.getUUID());
        if (mine == null || phase != Phase.SETUP || !RED.agreed || !BLUE.agreed) return;
        if (seen != version) {
            screen(player, Text.get("duel.stale"));
            return;
        }
        corner(mine).ready = true;
        corner(mine).active = ticks;
        if (RED.ready && BLUE.ready) {
            begin();
            return;
        }
        // A side that is ready is not sent the screen again: on Bedrock a form left open would stand in front of the
        // fight (audit part two, 7). The action bar says what it waits for.
        bar(player, Text.get("duel.you_ready"), ChatFormatting.GREEN);
        refreshBoth(Text.get("duel.is_ready", "player", player.getPlainTextName()));
    }

    static void refreshBoth(String notice) {
        for (Corner c : List.of(RED, BLUE)) {
            ServerPlayer p = online(c.player);
            if (p != null && !c.ready) screen(p, notice);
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
        for (ServerPlayer p : List.of(red, blue)) {
            if (cannotFight(p) != null) {
                unready();
                refreshBoth(Text.get("duel.cant_fight", "player", p.getPlainTextName()));
                return;
            }
        }
        for (Corner c : List.of(RED, BLUE)) {
            String why = cannotPay(c.player, c.stake);
            if (why != null) {
                unready();
                refreshBoth(Text.get("duel.cant_cover", "player", name(c.player)));
                return;
            }
        }
        // After a back down the same two wait a moment before readying again, so walking off cannot spam the record.
        long wait = backDownWait(RED.player, BLUE.player);
        if (wait > 0) {
            unready();
            refreshBoth(Text.get("duel.backed_wait", "seconds", (wait + 19) / 20));
            return;
        }
        // The word list may have changed since the terms were set: a line it now refuses stops the start.
        for (Corner c : List.of(RED, BLUE)) {
            if (!DuelText.allowed(c.terms)) {
                unready();
                refreshBoth(Text.get("duel.terms_reword_start", "player", name(c.player)));
                return;
            }
        }
        var port = rt().state.payment;
        duelId = Long.toString(System.currentTimeMillis(), 36);
        if (RED.stake > 0 && !escrow.hold(port, RED.player, Coin.marks(RED.stake), holdReason(BLUE.player))) {
            unready();
            refreshBoth(Text.get("duel.cant_cover", "player", name(RED.player)));
            return;
        }
        if (BLUE.stake > 0 && !escrow.hold(port, BLUE.player, Coin.marks(BLUE.stake), holdReason(RED.player))) {
            escrow.settle(RED.player, BLUE.player, null, "", Duels::refundReason);
            escrow.pay(rt());
            unready();
            refreshBoth(Text.get("duel.cant_cover", "player", name(BLUE.player)));
            return;
        }
        // What each side came in with, taken before the count: a duel that ends at any point, called off in the count
        // included, leaves nobody healed or cleansed past this.
        for (Side side : Side.values()) {
            ServerPlayer p = side == Side.RED ? red : blue;
            Corner c = corner(side);
            c.startHealth = p.getHealth();
            java.util.Map<net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect>, net.minecraft.world.effect.MobEffectInstance> had = new java.util.HashMap<>();
            p.getActiveEffectsMap().forEach((k, v) -> had.put(k, new net.minecraft.world.effect.MobEffectInstance(v)));
            c.startEffects = had;
            c.out = 0;
            c.hitAt = -1_000_000;
            c.pearlAt = -1_000_000;
        }
        frozen = freeze();
        phase = Phase.COUNTDOWN;
        countUntil = ticks + COUNT_SECONDS * 20L;
        for (ServerPlayer p : List.of(red, blue)) {
            p.closeContainer();
            charter.mc.book.BedrockForms.forget(p.getUUID());
        }
        tagDuel(red, blue);
        tagDuel(blue, red);
        charter.mc.cmd.Teleports.cancelQuietly(red);
        charter.mc.cmd.Teleports.cancelQuietly(blue);
        walkOut(red.level().getServer());
        String sub = knobs().duelRejoinSeconds > 0 ? Text.get("duel.disconnect_count", "seconds", knobs().duelRejoinSeconds)
                : Text.get("duel.disconnect_count_off");
        title(red, String.valueOf(COUNT_SECONDS), sub, ChatFormatting.GOLD);
        title(blue, String.valueOf(COUNT_SECONDS), sub, ChatFormatting.GOLD);
    }

    /** The duel as it stands now, for the record: names, kingdoms, stakes and terms. */
    static DuelRecord.Result freeze() {
        DuelRecord.Result r = new DuelRecord.Result();
        r.id = duelId;
        r.red = RED.player;
        r.blue = BLUE.player;
        r.redName = name(RED.player);
        r.blueName = name(BLUE.player);
        r.redKingdom = kingdomName(RED.player);
        r.blueKingdom = kingdomName(BLUE.player);
        r.redStake = RED.stake;
        r.blueStake = BLUE.stake;
        r.redTerms = RED.terms;
        r.blueTerms = BLUE.terms;
        r.redDays = RED.days;
        r.blueDays = BLUE.days;
        return r;
    }

    static java.util.Optional<charter.id.OrgId> kingdomOf(UUID player) {
        CharterRuntime rt = rt();
        return rt.state.membership(new PlayerId(player)).map(m -> rt.state.root(m.org()));
    }

    static String kingdomName(UUID player) {
        return kingdomOf(player).flatMap(id -> rt().state.org(id)).map(o -> o.name()).orElse("");
    }

    /** "duel stake, duel mhx2k1, vs Moss": both bank lines name the duel and the other side. */
    static String holdReason(UUID opponent) {
        return DuelEscrow.HOLD + ", duel " + duelId + ", vs " + name(opponent);
    }

    /** "duel stake back, duel mhx2k1, vs Moss": the refund names the duel and the other side (second audit, claims). */
    static String refundReason(UUID player) {
        UUID other = player.equals(RED.player) ? BLUE.player : RED.player;
        return DuelEscrow.REFUND + ", duel " + duelId + (other == null ? "" : ", vs " + name(other));
    }

    /**
     * Second audit, 1, 3 and 4: a player or Lord action that would remove, punish, move or unseat a player holding a side
     * of a duel underway is refused (kick, suspend, expel, leave, arrest, sentence, capture, dissolving their kingdom).
     * Staff (admin and system actors) are not asked: their acts are excused draws.
     */
    static charter.engine.Reason refusesAction(charter.engine.Actor actor, charter.engine.Action action) {
        if (phase == Phase.SETUP || !CharterServer.running()) return null;
        // Staff and votes are not asked (third audit, 1): a vote settling on its timer must never be killed by a duel.
        // If a passed vote leaves a duellist unable to fight, that fight is called off as a draw, as a staff act would.
        if (actor instanceof charter.engine.Actor.Admin || actor instanceof charter.engine.Actor.System
                || actor instanceof charter.engine.Actor.Vote) return null;
        String kind = action.getClass().getSimpleName();
        if (!LOCKED.contains(kind)) return null;
        if (!(action instanceof Record r)) return null;
        CharterRuntime rt = rt();
        for (var c : r.getClass().getRecordComponents()) {
            Object v;
            try {
                v = c.getAccessor().invoke(r);
            } catch (ReflectiveOperationException e) {
                continue;
            }
            if (v instanceof PlayerId id && sideOf(id.value()) != null) return IN_DUEL;
            if (v instanceof charter.id.OrgId org && kind.equals("DissolveOrg")) {
                for (UUID side : new UUID[] {RED.player, BLUE.player}) {
                    if (side == null) continue;
                    var m = rt.state.membership(new PlayerId(side));
                    if (m.isPresent() && (m.get().org().equals(org) || rt.state.root(m.get().org()).equals(org))) return IN_DUEL;
                }
            }
        }
        return null;
    }

    /**
     * Only what changes the fight itself (third audit, 2): a kick or suspend takes the player out, an arrest, confinement,
     * capture delivery or execution holds them, and losing their race (a race change, or their race kingdom dissolved)
     * makes them a drifter. Leaving or being expelled keeps the race, so it goes through: a duel is no shelter from a
     * Lord's ordinary rule.
     */
    static final java.util.Set<String> LOCKED = java.util.Set.of("LordKick", "LordSuspend", "Arrest", "Confine", "DeliverCapture",
            "Execute", "SetRace", "DissolveOrg");
    static final charter.engine.Reason IN_DUEL = new charter.engine.Reason("in_duel", "They're in a duel. Wait for it to end.");

    static void fight(MinecraftServer server) {
        ServerPlayer red = online(RED.player);
        ServerPlayer blue = online(BLUE.player);
        if (red == null || blue == null) {
            end(server, null, "draw_gone");
            return;
        }
        // Downed, carried, held, in creative or godmode since the gate: called off, stakes back, nobody moved.
        if (calledOff(server, red, blue)) return;
        ServerLevel level = arenaLevel(server);
        if (level == null) {
            end(server, null, "draw_gone");
            return;
        }
        phase = Phase.FIGHT;
        fightUntil = ticks + Math.max(1, knobs().duelMinutes) * 60L * 20L;
        RED.out = BLUE.out = 0;
        shutGates(level);
        put(red, level, startOf(Side.RED));
        put(blue, level, startOf(Side.BLUE));
        title(red, Text.get("duel.fight"), Text.get("duel.fight_sub", "player", blue.getPlainTextName()), ChatFormatting.RED);
        title(blue, Text.get("duel.fight"), Text.get("duel.fight_sub", "player", red.getPlainTextName()), ChatFormatting.BLUE);
        bar(red, Text.get("duel.fight_hint"), ChatFormatting.GRAY);
        bar(blue, Text.get("duel.fight_hint"), ChatFormatting.GRAY);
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
        // No fall or fling carried through a put: a put back from y 90 does not end in a fall (second audit, A).
        player.resetFallDistance();
        player.setDeltaMovement(Vec3.ZERO);
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket(player));
    }

    // ---- hits ----

    /** Only the two hurt each other while they fight; they hurt nobody else, and nobody else hurts them. */
    static boolean allowDamage(Entity entity, DamageSource source) {
        if (phase == Phase.SETUP || !CharterServer.running()) return true;
        // In a pause neither duellist is hurt, by anything (/kill and the void aside), and neither hurts anyone.
        if (paused != null && !source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            if (entity instanceof ServerPlayer v && sideOf(v.getUUID()) != null) return false;
            Player by = FriendlyFire.playerBehind(source.getEntity());
            if (by != null && sideOf(by.getUUID()) != null) return false;
        }
        Player attacker = FriendlyFire.playerBehind(source.getEntity());
        boolean victimIn = entity instanceof ServerPlayer v && sideOf(v.getUUID()) != null;
        boolean attackerIn = attacker != null && sideOf(attacker.getUUID()) != null;
        // Lightning carries no cause in its damage, so a third party's Channeling trident could kill: no lightning hurts a
        // duellist (fourth audit, 3). The opponent's own Channeling bolt is refused with it, a small cost.
        if (victimIn && source.is(net.minecraft.world.damagesource.DamageTypes.LIGHTNING_BOLT)) return false;
        // A pet's bite is its owner's in playerBehind, but it is no duel hit: refused.
        if (victimIn && attacker != null && attacker != entity) {
            return duelHit(entity, source);
        }
        // A mob (one somebody led in, or one that spawned) does not hurt a duellist: it could decide the duel. Falls, fire
        // and the like still do (audit 2026-11-15, 5).
        if (victimIn && attacker == null && source.getEntity() != null && source.getEntity() != entity) return false;
        if (attackerIn && attacker != entity && entity instanceof Player) return false;
        return true;
    }

    // ---- the end ----

    /** The tick a side first asked to yield, so a second click within {@link #YIELD_TICKS} does it. */
    static final java.util.Map<UUID, Long> YIELD_ASKED = new java.util.HashMap<>();
    static final int YIELD_TICKS = 60;

    /**
     * A sneaking click on their own gate (second audit, C): with an empty hand, the first asks and the second within three
     * seconds yields, so raising a shield, drawing a bow or eating at the gate never gives up. On Bedrock the same: sneak
     * and tap the gate twice with nothing in hand.
     */
    static void askToYield(ServerPlayer sp) {
        if (paused != null || !sp.getMainHandItem().isEmpty() || !sp.getOffhandItem().isEmpty() || sp.isUsingItem()) return;
        Long asked = YIELD_ASKED.get(sp.getUUID());
        if (asked != null && ticks - asked <= YIELD_TICKS) {
            YIELD_ASKED.remove(sp.getUUID());
            giveUp(sp);
            return;
        }
        YIELD_ASKED.put(sp.getUUID(), ticks);
        bar(sp, Text.get("duel.yield_again"), ChatFormatting.GOLD);
    }

    /** A duellist's sneaking click on their own gate in the fight: they give up, a loss. */
    static void giveUp(ServerPlayer player) {
        bar(player, Text.get("duel.yielded"), ChatFormatting.GRAY);
        lose(player, "yield");
    }

    /** A duellist fell, yielded or logged out: the other side wins. */
    /** {@code how} is how they lost, for the record: kill, yield, logout, ringout or pearl. */
    static void lose(ServerPlayer loser, String how) {
        Side lost = sideOf(loser.getUUID());
        if (lost == null || phase != Phase.FIGHT) return;
        MinecraftServer server = CharterServer.server();
        end(server, other(lost), how);
    }

    /**
     * The duel is over: {@code winner} null is a draw. Stakes are settled, the loser (or both, in a draw) healed, and
     * both put outside their gates.
     */
    static void end(MinecraftServer server, Side winner, String how) {
        end(server, winner, how, true);
    }

    /** As above; {@code payNow} false leaves what is owed in the file for the next start (a server stop). */
    static void end(MinecraftServer server, Side winner, String how, boolean payNow) {
        UUID red = RED.player;
        UUID blue = BLUE.player;
        int pot = RED.stake + BLUE.stake;
        int[] stakes = {RED.stake, BLUE.stake};
        boolean[] hasTerms = {!RED.terms.isEmpty(), !BLUE.terms.isEmpty()};
        float[] health = {RED.startHealth, BLUE.startHealth};
        List<java.util.Map<net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect>, net.minecraft.world.effect.MobEffectInstance>> effects = List.of(RED.startEffects, BLUE.startEffects);
        UUID winnerId = winner == null ? null : winner == Side.RED ? red : blue;
        UUID loserId = winner == null ? null : winner == Side.RED ? blue : red;
        String payReason = loserId == null ? "" : DuelEscrow.PAY + ", duel " + duelId + ", beat " + name(loserId);
        escrow.settle(red, blue, winnerId, payReason, Duels::refundReason);
        // Owner, 2026-11-15: once both readied the duel has a record, fought or not ("log that they backed down").
        DuelRecord.Result result = frozen;
        UUID backed = backer;
        String why = backReason;
        backer = null;
        backReason = "";
        reset();
        if (result != null) {
            if (backed != null && winnerId == null) {
                result.backer = backed;
                result.backReason = why;
                how = "backdown";
                lastBackA = red;
                lastBackB = blue;
                lastBackAt = ticks;
            }
            written(result, winnerId, how);
        }
        endedRed = red;
        endedBlue = blue;
        endedAt = ticks;
        if (payNow) escrow.pay(rt());
        ServerLevel level = server == null ? null : arenaLevel(server);
        boolean off = "draw_unfit".equals(how);
        if (level != null) {
            shutGates(level);
            sweep(level, red, blue);
        }
        for (Side side : Side.values()) {
            UUID id = side == Side.RED ? red : blue;
            ServerPlayer p = online(id);
            if (p == null) {
                // Offline (they disconnected): put out and restored when they come back, from the same snapshot.
                if (id != null && rejoin != null) rejoin.add(id, side, side == winner, health[side.ordinal()], effects.get(side.ordinal()), duelId);
                continue;
            }
            boolean won = side == winner;
            // The duel's own hits never tag; a tag from before it ends with it too.
            charter.mc.combat.CombatLog.untag(p);
            // A player downed, carried or held belongs to the capture rule or the cell, and stays where they are.
            boolean kept = charter.mc.combat.Capture.busy(p) || charter.mc.combat.Capture.carrying(p)
                    || charter.mc.justice.Jail.held(new PlayerId(p.getUUID()));
            untagDuel(p);
            // A player who died (a staff /kill in the count) respawns as usual: no restore or move on a dead body.
            // The loser of a killing blow is not dead here (the death was cancelled); one who really died has a death timer.
            if (p.deathTime > 0 || p.isRemoved()) kept = true;
            if (!kept) restore(p, won, health[side.ordinal()], effects.get(side.ordinal()));
            if (level != null && !kept && (!off || inPit(p))) put(p, level, outside(side));
            if (off) {
                title(p, Text.get("duel.off"), Text.get("duel.draw_sub"), ChatFormatting.GRAY);
            } else if (winner == null) {
                title(p, Text.get("duel.draw"), Text.get("duel.draw_sub"), ChatFormatting.GRAY);
            } else if (won) {
                title(p, Text.get("duel.win"), pot > 0 ? Text.get("duel.win_sub", "pot", stakeWords(pot)) : "", ChatFormatting.GOLD);
            } else {
                int lost = stakes[side.ordinal()];
                String sub = lost > 0 ? Text.get("duel.lose_sub", "stake", stakeWords(lost)) : "";
                if (hasTerms[side.ordinal()]) sub = sub.isEmpty() ? Text.get("duel.lose_terms") : sub + ". " + Text.get("duel.lose_terms");
                title(p, Text.get("duel.lose"), sub, ChatFormatting.GRAY);
            }
        }
        if (winner != null && level != null) {
            UUID w = winner == Side.RED ? red : blue;
            UUID l = winner == Side.RED ? blue : red;
            ServerPlayer wp = online(w);
            boolean flawless = wp != null && wp.getHealth() >= wp.getMaxHealth();
            String line = Text.get(flawless ? "duel.result_flawless" : "duel.result", "winner", name(w), "loser", name(l));
            // The loser's terms, as plain text: no colour, click or hover can ride in on them.
            Component owes = result != null && result.term != null
                    ? Component.literal(resultTerms(result)).withStyle(ChatFormatting.YELLOW)
                    : null;
            Vec3 middle = middle();
            for (ServerPlayer p : level.players()) {
                if (p.position().distanceTo(middle) > 48) continue;
                p.sendSystemMessage(Component.literal(line).withStyle(ChatFormatting.GOLD));
                if (owes != null) p.sendSystemMessage(owes);
            }
        }
    }

    /**
     * Writes a finished duel: the result and tallies, the loser's terms (standing for their days), the Chronicle line of
     * both kingdoms and the stakes list when coin moved or terms are owed.
     */
    static void written(DuelRecord.Result r, UUID winner, String how) {
        if (record == null) return;
        CharterRuntime rt = rt();
        long now = rt.clock.now();
        r.at = now;
        r.how = how;
        r.winner = winner;
        UUID loser = r.loser();
        if (loser != null && !r.loserTerms().isEmpty()) {
            r.term = DuelRecord.TermState.STANDING;
            // A one off never ends on a timer: the sweep and the sort see it as ending last of all.
            r.termUntil = r.loserDays() <= 0 ? Long.MAX_VALUE : now + r.loserDays() * 86_400_000L;
            var lordOf = charter.moderation.LordRules.kingdomOf(rt.state, new PlayerId(loser));
            r.loserLord = lordOf.isPresent();
            r.loserLordOf = lordOf.flatMap(id -> rt.state.org(id)).map(o -> o.name()).orElse("");
        }
        // The setting is read now, so it marks only duels fought while it is on.
        r.postFriendly = rt.knobs.duelPostFriendlies;
        record.add(r);
        // A few posts per player an hour, so two players cannot make the bot spam; above it the duel is recorded only.
        if (r.listed() && record.mayPost(r, now)) record.pending(r, true);
        // The Chronicle as before: a friendly posted only for the setting gets no Chronicle line.
        if (!r.listedForCoinOrTerms() || r.draw()) return;
        var wk = kingdomOf(winner);
        var lk = kingdomOf(loser);
        if (wk.isEmpty() || lk.isEmpty()) return;
        rt.state.history.record(new charter.duel.DuelEvents.Won(now, new PlayerId(winner), new PlayerId(loser), wk.get(), lk.get(),
                r.pot() > 0 ? stakeWords(r.pot()) : null, r.term != null), "duel", false);
    }

    /** Every minute: terms whose days are up end, with a Chronicle line and an edit to the stakes list. */
    static void expireTerms() {
        if (record != null) expireTerms(rt().clock.now());
    }

    static void expireTerms(long now) {
        if (record == null) return;
        CharterRuntime rt = rt();
        for (DuelRecord.Result r : record.expire(now)) {
            var ok = kingdomOf(r.loser());
            var wk = kingdomOf(r.winner);
            if (ok.isEmpty() || wk.isEmpty()) continue;
            rt.state.history.record(new charter.duel.DuelEvents.TermEnded(now, new PlayerId(r.loser()), new PlayerId(r.winner),
                    ok.get(), wk.get()), "duel", false);
        }
    }

    static Vec3 middle() {
        int[] p = knobs().duelPit;
        return new Vec3((p[0] + p[3]) / 2.0 + 0.5, (p[1] + p[4]) / 2.0, (p[2] + p[5]) / 2.0 + 0.5);
    }

    /**
     * After the duel (audit part two, 5): the loser, or both in a draw, are put back up to the health they started with,
     * never past it, and the fire is put out; harmful effects caught in the duel come off everyone. Effects anyone came
     * in with stay, so a duel is never a free heal or cleanse. The winner keeps the health they fought down to.
     */
    static void restore(ServerPlayer p, boolean won, float startHealth, java.util.Map<net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect>, net.minecraft.world.effect.MobEffectInstance> had) {
        if (!won) {
            float floor = startHealth > 0 ? startHealth : 1f;
            if (p.getHealth() < floor) p.setHealth(Math.min(floor, p.getMaxHealth()));
        }
        p.clearFire();
        for (var entry : List.copyOf(p.getActiveEffectsMap().entrySet())) {
            var effect = entry.getKey();
            if (effect.value().getCategory() != net.minecraft.world.effect.MobEffectCategory.HARMFUL) continue;
            var before = had.get(effect);
            if (before == null) {
                p.removeEffect(effect);
            } else if (entry.getValue().getAmplifier() > before.getAmplifier()) {
                // Raised in the duel: back to the level they came in with, for no longer than it now has left.
                p.removeEffect(effect);
                p.addEffect(new net.minecraft.world.effect.MobEffectInstance(effect, Math.min(before.getDuration(), entry.getValue().getDuration()),
                        before.getAmplifier(), before.isAmbient(), before.isVisible(), before.showIcon()));
            }
        }
    }

    /**
     * The duel's leftovers in and around the pit go when it ends: arrows (stuck or flying), thrown potions, wind charges
     * and lingering clouds the two made. Tridents stay to be picked up; once the duel is over the spawn rules stop them
     * hurting anyone.
     */
    static void sweep(ServerLevel level, UUID red, UUID blue) {
        int[] b = knobs().duelPit;
        var box = new net.minecraft.world.phys.AABB(Math.min(b[0], b[3]), Math.min(b[1], b[4]), Math.min(b[2], b[5]),
                Math.max(b[0], b[3]) + 1, Math.max(b[1], b[4]) + 1, Math.max(b[2], b[5]) + 1).inflate(16);
        for (Entity e : level.getEntities((Entity) null, box, e -> e instanceof net.minecraft.world.entity.TraceableEntity)) {
            if (e instanceof net.minecraft.world.entity.projectile.arrow.ThrownTrident) continue;
            boolean left = e instanceof net.minecraft.world.entity.projectile.Projectile || e instanceof net.minecraft.world.entity.AreaEffectCloud;
            if (!left || !(((net.minecraft.world.entity.TraceableEntity) e).getOwner() instanceof Player owner)) continue;
            if (owner.getUUID().equals(red) || owner.getUUID().equals(blue)) e.discard();
        }
    }

    static void shutGates(ServerLevel level) {
        for (int[] at : new int[][] {knobs().duelRedGate, knobs().duelBlueGate}) {
            BlockPos pos = pos(at);
            if (!level.isLoaded(pos)) continue;
            var state = level.getBlockState(pos);
            var open = net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN;
            if (state.hasProperty(open) && state.getValue(open)) level.setBlock(pos, state.setValue(open, false), 10);
        }
    }

    /**
     * A player joins. Duel tags from a crash come off. One who was offline when their duel ended is put outside their own
     * gate if they are anywhere in the pit, and restored as they would have been online (health up to at most their start,
     * harmful effects caught in the duel off, fire out). With no snapshot they are only moved out. Anyone else who joins
     * into the pit while a duel is on is moved out at once.
     */
    static void joined(ServerPlayer player) {
        untagDuel(player);
        if (!CharterServer.running()) return;
        // Back inside their grace: the duel goes on from where it paused.
        if (paused != null && resumeAt == 0 && player.getUUID().equals(corner(paused).player)) {
            ServerPlayer opp = online(corner(other(paused)).player);
            if (opp != null) tagDuel(player, opp);
            back(player);
            return;
        }
        DuelRejoin.Entry e = rejoin == null ? null : rejoin.take(player.getUUID());
        MinecraftServer server = player.level().getServer();
        ServerLevel level = server == null ? null : arenaLevel(server);
        if (e != null) {
            Side side = Side.valueOf(e.side());
            // Restored once per duel (fourth audit, 10): a tag on the player, saved with them, says this duel's restore was
            // done, so an entry a failed save kept is never applied twice, wherever they stand.
            String done = DuelRejoin.DONE + e.duel();
            if (!player.entityTags().contains(done)) {
                if (level != null && inPit(player)) put(player, level, outside(side));
                if (e.snapshot()) restore(player, e.won(), e.health(), DuelRejoin.holders(e.effects()));
                for (String tag : List.copyOf(player.entityTags())) if (tag.startsWith(DuelRejoin.DONE)) player.removeTag(tag);
                player.addTag(done);
            }
            return;
        }
        if (level != null && phase != Phase.SETUP && sideOf(player.getUUID()) == null && inPit(player)) walkOut(player, level);
    }

    static void tagDuel(ServerPlayer p, ServerPlayer opponent) {
        untagDuel(p);
        p.addTag(TAG);
        p.addTag(TAG_VS + opponent.getUUID());
    }

    static void untagDuel(ServerPlayer p) {
        for (String tag : List.copyOf(p.entityTags())) {
            if (tag.equals(TAG) || tag.startsWith(TAG_VS)) p.removeTag(tag);
        }
    }

    /** A duellist logged out: before the start their side is free; in the count or the fight it is a loss. */
    static void left(ServerPlayer player) {
        // CombatLog's handler runs first and notes a leave the server or staff caused (a lag spike, a kick, the stop).
        boolean excused = charter.mc.combat.CombatLog.takeExcused(player.getUUID());
        if (!CharterServer.running()) return;
        Side mine = sideOf(player.getUUID());
        if (mine == null) return;
        if (phase == Phase.SETUP) {
            leave(player, false);
        } else if (excused) {
            end(CharterServer.server(), null, "draw_gone");
        } else if (phase == Phase.COUNTDOWN) {
            // Owner, 2026-11-15: "countdown disconnect is a draw". Called off, stakes back, as walking off in the count.
            ServerPlayer opp = online(corner(other(mine)).player);
            backedDown(player.getUUID(), "duel.back.disconnected");
            end(CharterServer.server(), null, "draw_unfit");
            if (opp != null) bar(opp, Text.get("duel.cant_fight_off", "player", player.getPlainTextName()), ChatFormatting.GRAY);
        } else if (paused != null) {
            // Anyone dropping while the fight is paused: the one already gone keeps their grace; the one waiting, or the
            // returning one dropping again in the resume count, loses.
            if (paused == mine && resumeAt == 0) return;
            // Both dropping within a moment of each other (a hiccup that took both) is a draw (fourth audit, 6).
            if (paused != mine && resumeAt == 0 && ticks - pausedAt <= BOTH_DROP_TICKS) {
                end(CharterServer.server(), null, "draw_gone");
                return;
            }
            end(CharterServer.server(), other(mine), "logout");
        } else if (corner(mine).dropped || knobs().duelRejoinSeconds <= 0 || !inPit(player)
                || ticks - corner(mine).hitAt <= HIT_TICKS) {
            // One pause per player per duel; and none for a drop out of the pit or just after the opponent's hit, so a drop
            // can never turn a ring out into a put back (fourth audit, 1). A loss at once.
            lose(player, "logout");
        } else {
            pause(player, mine);
        }
    }

    /**
     * A duellist's connection dropped mid fight (owner, 2026-11-15: "grace to rejoin"): the fight pauses. The one still
     * here is held exactly as they are, cannot be hurt and cannot act; the clock stops; the duel's arrows, potions and
     * clouds in the air go, so nothing lands during the pause. The one gone is kept as they left by the game itself (an
     * offline player does not tick). They have {@code duelRejoinSeconds} to come back.
     */
    static void pause(ServerPlayer leaver, Side side) {
        MinecraftServer server = CharterServer.server();
        corner(side).dropped = true;
        paused = side;
        pausedAt = ticks;
        pauseUntil = ticks + knobs().duelRejoinSeconds * 20L;
        resumeAt = 0;
        fightLeft = Math.max(20, fightUntil - ticks);
        leftAt = leaver.position();
        leftYaw = leaver.getYRot();
        leftPitch = leaver.getXRot();
        HELD.clear();
        ServerPlayer stays = online(corner(other(side)).player);
        if (stays != null) HELD.put(stays.getUUID(), Held.of(stays));
        ServerLevel level = server == null ? null : arenaLevel(server);
        if (level != null) sweep(level, RED.player, BLUE.player);
        if (stays != null) {
            title(stays, Text.get("duel.paused"), Text.get("duel.dropped", "player", leaver.getPlainTextName(), "seconds", knobs().duelRejoinSeconds),
                    ChatFormatting.GOLD);
        }
    }

    /** The one who dropped is back inside their grace: put back where they stood, then a three second count. */
    static void back(ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        ServerLevel level = server == null ? null : arenaLevel(server);
        if (level != null && leftAt != null) {
            if (player.isPassenger()) player.stopRiding();
            player.teleportTo(level, leftAt.x, leftAt.y, leftAt.z, Set.of(), leftYaw, leftPitch, true);
            player.setDeltaMovement(Vec3.ZERO);
        }
        HELD.put(player.getUUID(), Held.of(player));
        resumeAt = ticks + COUNT_SECONDS * 20L;
        ServerPlayer opp = online(corner(other(paused)).player);
        title(player, Text.get("duel.back"), Text.get("duel.resuming", "seconds", COUNT_SECONDS), ChatFormatting.GOLD);
        if (opp != null) title(opp, Text.get("duel.is_back", "player", player.getPlainTextName()), Text.get("duel.resuming", "seconds", COUNT_SECONDS),
                ChatFormatting.GOLD);
    }

    /** Each tick of a pause: hold both, tell the waiting one, and resume or end it. */
    static void pausedTick(MinecraftServer server) {
        for (Corner c : List.of(RED, BLUE)) {
            ServerPlayer p = online(c.player);
            Held h = p == null ? null : HELD.get(p.getUUID());
            if (h != null) h.hold(p);
        }
        ServerLevel level = arenaLevel(server);
        if (level != null) {
            sweep(level, RED.player, BLUE.player);
            if (ticks % WALK_EVERY_TICKS == 0) walkOut(server);
        }
        if (resumeAt > 0) {
            if (ticks >= resumeAt) {
                fightUntil = ticks + fightLeft;
                // The pause stopped the clock, so it stops the marks too: a ring out or pearl under way still counts. The
                // time out of the pit is kept as it was.
                long length = ticks - pausedAt;
                for (Corner c : List.of(RED, BLUE)) {
                    c.hitAt += length;
                    c.pearlAt += length;
                    // Foundry ability and race move cooldowns keep the time they had left (Foundry 4b30f11e on).
                    if (c.player != null) foundryShift(c.player, length);
                    ServerPlayer p = online(c.player);
                    Held h = p == null ? null : HELD.get(p.getUUID());
                    if (h != null) h.release(p);
                }
                paused = null;
                resumeAt = 0;
                HELD.clear();
                for (Corner c : List.of(RED, BLUE)) {
                    ServerPlayer p = online(c.player);
                    if (p != null) title(p, Text.get("duel.fight"), "", ChatFormatting.RED);
                }
            } else if ((resumeAt - ticks) % 20 == 0) {
                for (Corner c : List.of(RED, BLUE)) {
                    ServerPlayer p = online(c.player);
                    if (p != null) title(p, String.valueOf((resumeAt - ticks) / 20), "", ChatFormatting.GOLD);
                }
            }
            return;
        }
        if (ticks >= pauseUntil) {
            // Not back in time: they lose, as a drop always did (recorded as "lost (disconnected)").
            end(server, other(paused), "logout");
            return;
        }
        if (ticks % 20 == 0) {
            ServerPlayer stays = online(corner(other(paused)).player);
            if (stays != null) bar(stays, Text.get("duel.waiting_for", "player", name(corner(paused).player),
                    "seconds", (pauseUntil - ticks + 19) / 20), ChatFormatting.GOLD);
        }
    }

    /** The disconnect line, from the rejoin setting (fourth audit, 7). */
    static String warning() {
        int s = knobs().duelRejoinSeconds;
        return s > 0 ? Text.get("duel.disconnect_warn", "seconds", s) : Text.get("duel.disconnect_warn_off");
    }

    /** Whether a duellist in a duel underway is about to place a fluid or a block. */
    static boolean placing(Player player, net.minecraft.world.item.ItemStack stack, boolean onBlock) {
        if (phase == Phase.SETUP || sideOf(player.getUUID()) == null) return false;
        var item = stack.getItem();
        boolean fluid = item instanceof net.minecraft.world.item.BucketItem && !stack.is(net.minecraft.world.item.Items.BUCKET);
        // On a block: a block, a fluid, or fire. In the air only a bucket places anything, so food is eaten (fourth audit, 8).
        if (!onBlock) return fluid;
        return fluid || item instanceof net.minecraft.world.item.BlockItem || item instanceof net.minecraft.world.item.FlintAndSteelItem
                || item instanceof net.minecraft.world.item.FireChargeItem;
    }

    /** Whether the fight is paused for a dropped connection (or counting back in after one). */
    public static boolean paused() {
        return paused != null;
    }

    // ---- the tick ----

    static void tick(MinecraftServer server) {
        ticks++;
        if (!CharterServer.running() || escrow == null) return;
        ServerLevel arena = arenaLevel(server);
        // The gates stay shut for good: one found open (redstone, a mob, a command) is closed at once.
        if (arena != null) shutGates(arena);
        if (knobs().duelsEnabled && arena != null) sweepThrown(arena);
        if (ticks % 1200 == 0) {
            escrow.pay(rt());
            expireTerms();
        }
        DuelStakes.tick(server, record, ticks);
        if (record != null) record.flush();
        if (phase == Phase.SETUP) {
            if (ticks % 20 == 0) strays();
            if (ticks % 60 == 0) remindWaiting();
            return;
        }
        if (phase == Phase.COUNTDOWN) {
            // Fit and close to their gate through the count, or it is called off (audit part two, 5).
            if (calledOff(server, online(RED.player), online(BLUE.player))) return;
            if (ticks >= countUntil) {
                fight(server);
            } else if ((countUntil - ticks) % 20 == 0) {
                String n = String.valueOf((countUntil - ticks) / 20);
                for (Corner c : List.of(RED, BLUE)) {
                    ServerPlayer p = online(c.player);
                    if (p != null) title(p, n, Text.get("duel.count_stay"), ChatFormatting.GOLD);
                }
            }
            if (ticks % WALK_EVERY_TICKS == 0) walkOut(server);
            return;
        }
        if (paused != null) {
            pausedTick(server);
            return;
        }
        if (ticks >= fightUntil) {
            end(server, null, "draw_time");
            return;
        }
        if (calledOff(server, online(RED.player), online(BLUE.player))) return;
        ServerLevel level = arenaLevel(server);
        for (Side side : Side.values()) {
            Corner c = corner(side);
            ServerPlayer p = online(c.player);
            if (p == null || level == null) continue;
            // A second out of the pit: a loss when the opponent put them there or they left by pearl or chorus; anything
            // else (a yank from outside, a climb, a blip) puts them back where they left (audit part two, 3 and 6).
            if (inPit(p)) {
                // A tick back inside takes one tick off, so stepping in and out does not clear it (second audit, F).
                if (c.out > 0) c.out--;
            } else if (++c.out >= OUT_TICKS) {
                c.out = 0;
                boolean pearl = ticks - c.pearlAt <= PEARL_TICKS + OUT_TICKS;
                if (pearl || ticks - c.hitAt <= HIT_TICKS + OUT_TICKS) {
                    lose(p, pearl ? "pearl" : "ringout");
                    return;
                }
                put(p, level, putBackSpot(p, level, side));
                bar(p, Text.get("duel.put_back"), ChatFormatting.GOLD);
            }
        }
        if (ticks % WALK_EVERY_TICKS == 0) walkOut(server);
    }

    /**
     * Ends the duel as called off, stakes back, when either side can no longer fight (downed, carried, held, creative,
     * godmode). True when it did.
     */
    static boolean calledOff(MinecraftServer server, ServerPlayer red, ServerPlayer blue) {
        for (ServerPlayer p : new ServerPlayer[] {red, blue}) {
            if (p == null) continue;
            // Second audit, 3: creative or spectator in the fight can only be a command, so it is that duellist's loss.
            GameType mode = p.gameMode.getGameModeForPlayer();
            if (phase == Phase.FIGHT && (mode == GameType.CREATIVE || mode == GameType.SPECTATOR || Protection.isDrifter(p))) {
                lose(p, "forfeit");
                return true;
            }
            boolean far = phase == Phase.COUNTDOWN && !nearGate(p);
            if (!far && cannotFight(p) == null) continue;
            String who = p.getPlainTextName();
            if (phase == Phase.COUNTDOWN) backedDown(p.getUUID(), far ? "duel.back.walked_off" : "duel.back.unfit");
            end(server, null, "draw_unfit");
            for (ServerPlayer q : new ServerPlayer[] {red, blue}) {
                if (q != null) bar(q, Text.get("duel.cant_fight_off", "player", who), ChatFormatting.GRAY);
            }
            return true;
        }
        return false;
    }

    /** Blocks around the pit in which a thrown thing is caught: more than any arrow or potion travels in a tick. */
    static final int THROWN_MARGIN = 8;

    /**
     * Owner, 2026-11-15: "block non moss/op from throwing things". Anything thrown or fired (potions and their clouds,
     * arrows, tridents, snowballs, eggs, pearls, wind charges, fireworks, bobbers, bottles) near the pit whose owner is
     * not one of the two duellists goes before it lands or bursts, so no heal, harm or push from outside reaches the
     * arena; this closes the instant heal, which no effect hook sees. At all times, since the pit is only ever for the
     * duel. Members of an admin kingdom and operators may throw there between duels; while a duel is counting down or
     * fought only the two may. Returns how many were removed.
     */
    static int sweepThrown(ServerLevel level) {
        int[] b = knobs().duelPit;
        var box = new net.minecraft.world.phys.AABB(Math.min(b[0], b[3]), Math.min(b[1], b[4]), Math.min(b[2], b[5]),
                Math.max(b[0], b[3]) + 1, Math.max(b[1], b[4]) + 1, Math.max(b[2], b[5]) + 1).inflate(THROWN_MARGIN);
        int removed = 0;
        for (Entity e : level.getEntities((Entity) null, box, e -> e instanceof net.minecraft.world.entity.projectile.Projectile
                || e instanceof net.minecraft.world.entity.AreaEffectCloud)) {
            if (e instanceof net.minecraft.world.entity.projectile.arrow.ThrownTrident t) {
                if (phase != Phase.SETUP && !mayThrowHere(owner(e))) {
                    // Fourth audit, 3: dropped as the item it is, never deleted.
                    var item = new net.minecraft.world.entity.item.ItemEntity(level, t.getX(), t.getY(), t.getZ(), t.getPickupItemStackOrigin().copy());
                    t.discard();
                    level.addFreshEntity(item);
                    removed++;
                }
                continue;
            }
            if (!stops(e, owner(e))) continue;
            e.discard();
            removed++;
        }
        if (phase != Phase.SETUP) {
            // No experience from outside reaches a duellist's Mending in the pit (the duel itself makes none).
            int[] p = knobs().duelPit;
            var pit = new net.minecraft.world.phys.AABB(Math.min(p[0], p[3]), Math.min(p[1], p[4]), Math.min(p[2], p[5]),
                    Math.max(p[0], p[3]) + 1, Math.max(p[1], p[4]) + 1, Math.max(p[2], p[5]) + 1);
            for (var orb : level.getEntitiesOfClass(net.minecraft.world.entity.ExperienceOrb.class, pit)) {
                orb.discard();
                removed++;
            }
        }
        return removed;
    }

    static Entity owner(Entity e) {
        return e instanceof net.minecraft.world.entity.TraceableEntity t ? t.getOwner() : null;
    }

    /**
     * Whether this thrown or fired thing near the pit is stopped (third audit, 3). Never a trident: it is someone's weapon,
     * and a third party's cannot hurt a duellist anyway. Potions and their clouds, arrows, wind charges, snowballs, eggs
     * and bobbers go unless their owner may throw there. Pearls, bottles and rockets are left alone on the road and the
     * stand; in a duel one from anyone else is stopped only once it is inside the pit itself.
     */
    static boolean stops(Entity e, Entity owner) {
        // A trident is never deleted: a third party's in a duel is dropped as an item where it is (sweepThrown does that).
        if (e instanceof net.minecraft.world.entity.projectile.arrow.ThrownTrident) return false;
        // Bottles from outside in a duel go, so nobody Mending-repairs a duellist over the wall (fourth audit, 9).
        if (e instanceof net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownExperienceBottle && phase != Phase.SETUP
                && !mayThrowHere(owner)) return true;
        boolean reaches = e instanceof net.minecraft.world.entity.AreaEffectCloud
                || e instanceof net.minecraft.world.entity.projectile.throwableitemprojectile.AbstractThrownPotion
                || e instanceof net.minecraft.world.entity.projectile.arrow.AbstractArrow
                || e instanceof net.minecraft.world.entity.projectile.hurtingprojectile.windcharge.AbstractWindCharge
                || e instanceof net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball
                || e instanceof net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEgg
                || e instanceof net.minecraft.world.entity.projectile.FishingHook;
        // A duellist's shot released from outside the pit (drawn inside, loosed from behind the wall) goes (second
        // audit, F).
        if (reaches && phase == Phase.FIGHT && owner instanceof ServerPlayer o && sideOf(o.getUUID()) != null && e.tickCount <= 2 && !inPit(o)) {
            return true;
        }
        if (mayThrowHere(owner)) return false;
        if (reaches) return true;
        return phase != Phase.SETUP && inPit(e.level(), e.getX(), e.getY(), e.getZ());
    }

    static boolean nearPit(Entity e) {
        int[] b = knobs().duelPit;
        double m = THROWN_MARGIN;
        return e.getX() >= Math.min(b[0], b[3]) - m && e.getX() < Math.max(b[0], b[3]) + 1 + m
                && e.getY() >= Math.min(b[1], b[4]) - m && e.getY() < Math.max(b[1], b[4]) + 1 + m
                && e.getZ() >= Math.min(b[2], b[5]) - m && e.getZ() < Math.max(b[2], b[5]) + 1 + m;
    }

    static boolean mayThrowHere(Entity owner) {
        if (!(owner instanceof ServerPlayer p)) return false;
        if (phase != Phase.SETUP) return sideOf(p.getUUID()) != null;
        if (charter.mc.land.SpawnRules.isOp(p)) return true;
        CharterRuntime rt = rt();
        return rt.state.membership(new PlayerId(p.getUUID()))
                .flatMap(m -> rt.state.org(rt.state.root(m.org())))
                .map(org -> org.adminKingdom && org.exists())
                .orElse(false);
    }

    /** Whether this player holds a side of a duel being counted down or fought: no teleports, no trips. */
    public static boolean inDuel(ServerPlayer player) {
        if (Fights.inFight(player)) return true;
        return phase != Phase.SETUP && player != null && sideOf(player.getUUID()) != null;
    }

    /** A waiting side who wandered off gives the side up. */
    static void strays() {
        for (Corner c : List.of(RED, BLUE)) {
            ServerPlayer p = online(c.player);
            if (p == null) {
                if (c.player != null) {
                    c.clear();
                    unready();
                }
                continue;
            }
            if (!nearGate(p)) {
                leave(p, true);
            } else if (ticks - c.active > IDLE_SECONDS * 20L || (c.taken > 0 && ticks - c.taken > SETUP_CAP_SECONDS * 20L)) {
                leave(p, false);
                bar(p, Text.get("duel.idle"), ChatFormatting.GRAY);
            }
        }
    }

    /** Whether this side stands within {@link #HOLD_BLOCKS} of their own gate, in the arena's world. */
    static boolean nearGate(ServerPlayer p) {
        Side side = sideOf(p.getUUID());
        if (side == null || !inArenaLevel(p.level())) return false;
        int[] g = side == Side.RED ? knobs().duelRedGate : knobs().duelBlueGate;
        double dx = p.getX() - (g[0] + 0.5);
        double dz = p.getZ() - (g[2] + 0.5);
        return dx * dx + dz * dz <= HOLD_BLOCKS * HOLD_BLOCKS && Math.abs(p.getY() - g[1]) <= HOLD_BLOCKS;
    }

    /** While a duel is on, anyone else in the pit is walked out of the nearest gate (staff in creative or spectator stay). */
    static void walkOut(MinecraftServer server) {
        ServerLevel level = arenaLevel(server);
        if (level == null) return;
        for (ServerPlayer p : List.copyOf(level.players())) walkOut(p, level);
        // Pets and any other mob in the pit go out too: nothing but the two may stand in it (audit part two, 1).
        int[] b = knobs().duelPit;
        var box = new net.minecraft.world.phys.AABB(Math.min(b[0], b[3]), Math.min(b[1], b[4]), Math.min(b[2], b[5]),
                Math.max(b[0], b[3]) + 1, Math.max(b[1], b[4]) + 1, Math.max(b[2], b[5]) + 1);
        for (var mob : level.getEntitiesOfClass(net.minecraft.world.entity.Mob.class, box)) {
            // A mob someone rides is not walked out with its rider aboard: the rider is a player, walked out on their own.
            if (mob.isVehicle()) mob.ejectPassengers();
            if (mob.isPassenger()) mob.stopRiding();
            Vec3 to = mob.position().distanceTo(outside(Side.RED)) <= mob.position().distanceTo(outside(Side.BLUE)) ? outside(Side.RED) : outside(Side.BLUE);
            mob.teleportTo(to.x, to.y, to.z);
        }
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
        agree(red, version);
        agree(blue, version);
        ready(red, version);
        ready(blue, version);
    }

    /** A sneaking click on a gate as the block callback sees it, for tests: the result the callback gave. */
    public static InteractionResult testClickGate(ServerPlayer player, Side side, boolean sneaking) {
        player.setShiftKeyDown(sneaking);
        var at = pos(side == Side.RED ? knobs().duelRedGate : knobs().duelBlueGate);
        var hit = new net.minecraft.world.phys.BlockHitResult(Vec3.atCenterOf(at), net.minecraft.core.Direction.UP, at, false);
        InteractionResult r = UseBlockCallback.EVENT.invoker().interact(player, player.level(), InteractionHand.MAIN_HAND, hit);
        player.setShiftKeyDown(false);
        return r;
    }

    /** The pearl throw as the item callback sees it, for tests. */
    public static void testPearl(ServerPlayer player) {
        Side mine = sideOf(player.getUUID());
        if (mine != null && phase == Phase.FIGHT) corner(mine).pearlAt = ticks;
    }

    /** Ticks this side has been idle set long past the limit, for tests. */
    public static void testIdle(ServerPlayer player) {
        Side mine = sideOf(player.getUUID());
        if (mine != null) corner(mine).active = ticks - IDLE_SECONDS * 20L - 40;
    }

    /** The thrown-things sweep now, for tests: how many it removed. */
    public static int testSweep(ServerLevel level) {
        return sweepThrown(level);
    }

    /** The sneaking click on a gate with what is in hand now, for tests (main hand). */
    public static void testYieldClick(ServerPlayer player) {
        askToYield(player);
    }

    /** The put back spot for this duellist where they stand now, for tests. */
    public static Vec3 testPutBack(ServerPlayer player, ServerLevel level) {
        Side side = sideOf(player.getUUID());
        return side == null ? null : putBackSpot(player, level, side);
    }

    /** Whether the sweep would stop this entity now, for tests. */
    public static boolean testStops(Entity e) {
        return stops(e, owner(e));
    }

    /** This side's ring out mark, for tests. */
    public static long testHitAt(ServerPlayer player) {
        Side s = sideOf(player.getUUID());
        return s == null ? 0 : corner(s).hitAt;
    }

    public static long testTicks() {
        return ticks;
    }

    /** Forgets the last back down, so the same two may ready again at once, for tests. */
    public static void testNoBackDownWait() {
        lastBackAt = -1_000_000;
    }

    /** Ends the pause's grace now: the leaver loses at the next tick, for tests. */
    public static void testGraceRunsOut() {
        if (paused != null && resumeAt == 0) pauseUntil = ticks;
    }

    /** The action guard as the engine asks it, for tests. */
    public static String testRefuses(charter.engine.Actor actor, charter.engine.Action action) {
        var r = refusesAction(actor, action);
        return r == null ? null : r.key();
    }

    /** A disconnect as the connection event sees it, for tests. */
    public static void testLeft(ServerPlayer player) {
        left(player);
    }

    /** Whether the duel treats this player as offline, for tests (null for none). */
    public static void testGone(ServerPlayer player) {
        testGone = player == null ? null : player.getUUID();
    }

    /** A join as the connection event sees it, for tests. */
    public static void testJoined(ServerPlayer player) {
        joined(player);
    }

    /** An Agree click from a screen drawn before the last change, for tests. */
    public static void testAgreeStale(ServerPlayer player) {
        agree(player, version - 1);
    }

    public static boolean testAgreed(ServerPlayer player) {
        Side mine = sideOf(player.getUUID());
        return mine != null && corner(mine).agreed;
    }

    /** A server stop in the middle of a duel, for tests: settled, but nothing paid until {@link #testPayOwed}. */
    public static void testStop() {
        if (phase != Phase.SETUP) end(CharterServer.server(), null, "draw_stop", false);
    }

    public static void testPayOwed() {
        if (escrow != null) escrow.pay(rt());
    }

    /** Marks owed in the escrow file, not yet paid, for tests. */
    public static long testOwed() {
        return escrow == null ? 0 : escrow.lines().stream().filter(l -> !l.held()).mapToLong(DuelEscrow.Line::marks).sum();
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
        if (phase != Phase.SETUP && escrow != null) escrow.settle(RED.player, BLUE.player, null, "", Duels::refundReason);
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

    /** Sets stake, terms and days through the same form a player sends. */
    public static void testTerms(ServerPlayer player, int sovereigns, String terms, String days) {
        setStake(player, FormValues.join(List.of(String.valueOf(sovereigns), terms, days)));
    }

    public static String testTermsOf(ServerPlayer player) {
        Side mine = sideOf(player.getUUID());
        return mine == null ? null : corner(mine).terms;
    }

    /** The newest result in the record, as its stakes line (or null), its term state and its how, for tests. */
    /** The line said at the pit after a duel whose loser owes terms: "Moss owes Wing for 7 days: ..." or, one off, without days. */
    static String resultTerms(DuelRecord.Result result) {
        return Text.get(result.oneOff() ? "duel.result_terms_once" : "duel.result_terms", "loser", result.loserName(), "winner",
                result.winnerName(), "days", result.loserDays(), "terms", DuelText.quoted(result.loserTerms()));
    }

    /** This side's terms line on the duel screen, for tests. */
    public static String testTermsLine(ServerPlayer player) {
        Side mine = sideOf(player.getUUID());
        return mine == null ? null : termsLine(mine);
    }

    /** The newest result as the pit line, the book lines and the chat line of /charter duel terms show it, for tests. */
    public static String[] testNewestText() {
        if (record == null || record.recent(1).isEmpty()) return null;
        DuelRecord.Result r = record.recent(1).get(0);
        return new String[] {r.term == null ? "" : resultTerms(r), String.join(" / ", DuelPages.lines(r)), r.term == null ? "" : DuelPages.chatTerm(r)};
    }

    public static String[] testNewest() {
        if (record == null || record.recent(1).isEmpty()) return null;
        DuelRecord.Result r = record.recent(1).get(0);
        return new String[] {r.id, String.valueOf(r.term), r.how, DuelText.stakesLine(r), String.valueOf(record.isPending(r)),
                String.valueOf(r.listed())};
    }

    public static int[] testTally(ServerPlayer player) {
        return record == null ? new int[3] : record.tallyOf(player.getUUID());
    }

    /** Runs the minute's term expiry as if it were {@code now}. */
    public static void testExpire(long now) {
        expireTerms(now);
    }

    /** Agree, as the button on a fresh screen. */
    public static void testAgree(ServerPlayer player) {
        agree(player, version);
    }

    /** The chat filter to use in tests: a static (String) to boolean method, or null for none. */
    public static void testGuard(java.lang.reflect.Method m) {
        DuelText.guardForTests(m);
    }
}
