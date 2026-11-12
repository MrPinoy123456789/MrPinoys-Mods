package charter.season.battle;

import charter.config.Knobs;
import charter.engine.Reason;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.Organization;
import charter.season.SeasonBook;
import charter.season.SeasonEvents;
import charter.season.Seasons;
import charter.season.Turnout;
import charter.season.WarWeek;
import charter.state.CharterState;
import charter.time.Durations;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Saturday beef wars (owner, 2026-11-10): two kingdoms with beef, one fight on the war hour field, last kingdom
 * standing. The attacker declares (Thursday to Friday) for a Saturday slot and puts up the stake; the defender accepts
 * (and puts up the same) or backs down, paying the attacker a tenth of it. Ten minutes of muster with no damage, then
 * one life each: a death, leaving the field or logging out is out. The last side with a fighter on the field takes
 * the pot; after the time limit the side with more left wins, and an even count is a draw with the stakes back.
 *
 * <p>Pure bookkeeping on the {@link SeasonBook}; wall time throughout. The host reports who stands on the field each
 * pass and who died or logged out. Off with the war week ({@code weekScheduleEnabled}) false, except a beef war staff
 * start by command ({@link #startAdmin}): no declaration, any day, the same fight.
 */
public final class Beefs {

    public static final String ASKED = "asked";
    public static final String SET = "set";
    public static final String MUSTER = "muster";
    public static final String FIGHT = "fight";
    public static final String DONE = "done";

    public static final String STAKE_REASON = "beef_stake";
    public static final String POT_REASON = "beef_pot";
    public static final String REFUND_REASON = "beef_refund";
    public static final String BACK_DOWN_REASON = "beef_back_down";
    public static final String RENOWN_SOURCE = "beef_won";

    public static final Reason OFF = new Reason("beef_off", "Beef wars are off. They come with the war week.");
    public static final Reason CLOSED = new Reason("beef_closed", "Beef wars are declared Thursday and Friday, for Saturday.");
    public static final Reason NOT_A_KINGDOM = new Reason("beef_not_a_kingdom", "Only a kingdom can have beef with a kingdom.");
    public static final Reason SELF = new Reason("beef_self", "That is your own kingdom.");
    public static final Reason NO_SLOT = new Reason("beef_no_slot", "Pick one of Saturday's fight times.");
    public static final Reason SLOT_TAKEN = new Reason("beef_slot_taken", "Another fight has that time. Pick another.");
    public static final Reason NO_FIELD = new Reason("beef_no_field", "The battlefield is not set up yet. Ask staff.");
    public static final Reason ALREADY = new Reason("beef_already", "You already have beef with that kingdom this week.");
    public static final Reason BUSY = new Reason("beef_busy", "Your kingdom already declared a beef war this week.");
    public static final Reason TARGET_BUSY = new Reason("beef_target_busy", "That kingdom already faces two beef wars.");
    public static final Reason TRUCE = new Reason("beef_truce", "You fought them too recently. The truce has not run out.");
    public static final Reason NO_STAKE = new Reason("beef_no_stake", "Your treasury can't cover the stake.");
    public static final Reason NO_BEEF = new Reason("beef_none", "There is no beef war like that waiting for you.");
    public static final Reason NO_MUSTER = new Reason("beef_no_muster", "No beef war is mustering for your side.");
    public static final Reason TOO_NEW = new Reason("beef_too_new", "You joined your kingdom too recently to fight its beef war.");
    public static final Reason MERCS_FULL = new Reason("beef_mercs_full", "That side has all the mercenaries it may bring.");
    public static final Reason ALREADY_OUT = new Reason("beef_out", "You're out of this fight.");
    public static final Reason ALLY_IS_SIDE = new Reason("beef_ally_is_side", "An ally can't be one of the two sides.");
    public static final Reason ALLY_TWICE = new Reason("beef_ally_twice", "One kingdom can't be an ally of both sides.");
    public static final Reason FIELD_BUSY = new Reason("beef_field_busy", "The battlefield is in use. End that fight first.");

    private Beefs() {
    }

    // ---- reading ----

    public static boolean open(SeasonBook.Beef b) {
        return !DONE.equals(b.stage);
    }

    /** Whether beef wars tick now: the war week is on, or staff started one that is still open. */
    public static boolean live(CharterState state, Knobs knobs) {
        return WarWeek.on(knobs) || state.season.beefs.stream().anyMatch(b -> b.admin && open(b));
    }

    /** The beef on the field now (mustering or fighting), if any. */
    public static Optional<SeasonBook.Beef> onField(CharterState state) {
        return state.season.beefs.stream().filter(b -> MUSTER.equals(b.stage) || FIGHT.equals(b.stage)).findFirst();
    }

    public static Optional<SeasonBook.Beef> byId(CharterState state, long id) {
        return state.season.beefs.stream().filter(b -> b.id == id).findFirst();
    }

    /** Open beef wars this kingdom is in, either side. */
    public static List<SeasonBook.Beef> of(CharterState state, OrgId kingdom) {
        return state.season.beefs.stream().filter(b -> open(b) && (kingdom.equals(b.attacker) || kingdom.equals(b.defender))).toList();
    }

    public static long stake(Knobs knobs) {
        return Math.max(0, knobs.beefStakeSovereigns) * 64L;
    }

    public static long backDownFee(Knobs knobs) {
        return stake(knobs) * Math.max(0, Math.min(100, knobs.beefBackDownPercent)) / 100;
    }

    /** The wall time of slot {@code slot} on the coming Saturday, or -1 when there is no such slot. */
    public static long slotAt(Knobs knobs, long now, int slot) {
        if (knobs.beefSlots == null || slot < 0 || slot >= knobs.beefSlots.length) return -1;
        int minute = WarWeek.parse(knobs.beefSlots[slot]);
        return minute < 0 ? -1 : WarWeek.next(knobs, now, minute);
    }

    /** Players on each side still in the fight. */
    public static int left(SeasonBook.Beef b, OrgId side) {
        int n = 0;
        for (Map.Entry<PlayerId, OrgId> e : b.fighters.entrySet()) if (e.getValue().equals(side) && !b.out.contains(e.getKey())) n++;
        return n;
    }

    // ---- declaring and answering ----

    /** Why this kingdom may not declare beef on that one for this slot now, or null. */
    public static Reason declareProblem(CharterState state, Knobs knobs, long now, OrgId org, OrgId target, int slot) {
        if (!WarWeek.on(knobs)) return OFF;
        if (!WarWeek.declareOpen(knobs, now)) return CLOSED;
        if (!kingdom(state, org) || !kingdom(state, target)) return NOT_A_KINGDOM;
        if (org.equals(target)) return SELF;
        long at = slotAt(knobs, now, slot);
        if (at < 0 || at - now > Durations.days(3)) return NO_SLOT;
        SeasonBook.Battle field = Battles.of(state);
        if (field.dimension == null || field.radius <= 0 || field.camps.size() < 2) return NO_FIELD;
        SeasonBook book = state.season;
        for (SeasonBook.Beef b : book.beefs) {
            if (!open(b)) continue;
            if (pair(b.attacker, b.defender, org, target)) return ALREADY;
            if (org.equals(b.attacker)) return BUSY;
            if (b.slotAt == at) return SLOT_TAKEN;
        }
        if (book.beefs.stream().filter(b -> open(b) && target.equals(b.defender)).count() >= 2) return TARGET_BUSY;
        for (SeasonBook.BeefTruce t : book.beefTruces) if (t.until > now && pair(t.a, t.b, org, target)) return TRUCE;
        if (!canPay(state, org, stake(knobs))) {
            return NO_STAKE.with("Your treasury needs " + charter.api.Coin.words(stake(knobs)) + " for the stake.");
        }
        return null;
    }

    /** Declares: the attacker's stake goes into escrow and the defender is asked. The caller checked the problem. */
    public static List<HistoryEvent> declare(CharterState state, Knobs knobs, long now, OrgId org, OrgId target, int slot) {
        SeasonBook book = state.season;
        long stake = stake(knobs);
        SeasonBook.Beef b = new SeasonBook.Beef();
        b.id = book.nextBeefId++;
        b.attacker = org;
        b.defender = target;
        b.declaredAt = now;
        b.slotAt = slotAt(knobs, now, slot);
        b.answerBy = WarWeek.next(knobs, now, WarWeek.parse(knobs.warDeclareTo));
        b.stakeMarks = stake;
        b.heldAttacker = charge(state, org, stake, STAKE_REASON) ? stake : 0;
        book.beefs.add(b);
        book.touched();
        return List.of(new SeasonEvents.BeefDeclared(now, b.id, org, target, b.slotAt, stake));
    }

    /** Why the defender may not accept now, or null. */
    public static Reason acceptProblem(CharterState state, Knobs knobs, long now, OrgId org, long beef) {
        SeasonBook.Beef b = byId(state, beef).orElse(null);
        if (b == null || !ASKED.equals(b.stage) || !org.equals(b.defender) || now >= b.answerBy) return NO_BEEF;
        if (!canPay(state, org, b.stakeMarks)) {
            return NO_STAKE.with("Your treasury needs " + charter.api.Coin.words(b.stakeMarks) + " to accept. Backing down costs "
                    + charter.api.Coin.words(backDownFee(knobs)) + ".");
        }
        return null;
    }

    public static List<HistoryEvent> accept(CharterState state, long now, long beef) {
        SeasonBook.Beef b = byId(state, beef).orElseThrow();
        b.heldDefender = charge(state, b.defender, b.stakeMarks, STAKE_REASON) ? b.stakeMarks : 0;
        b.stage = SET;
        state.season.touched();
        return List.of(new SeasonEvents.BeefAccepted(now, b.id, b.attacker, b.defender, b.slotAt, b.stakeMarks));
    }

    public static Reason backDownProblem(CharterState state, long now, OrgId org, long beef) {
        SeasonBook.Beef b = byId(state, beef).orElse(null);
        if (b == null || !ASKED.equals(b.stage) || !org.equals(b.defender)) return NO_BEEF;
        return null;
    }

    /**
     * The defender backs down (or let the answer time pass): the attacker's stake comes back, and the defender pays
     * the attacker the back down fee from what its treasury holds, never below nothing.
     */
    public static List<HistoryEvent> backDown(CharterState state, Knobs knobs, long now, long beef, boolean silent) {
        SeasonBook.Beef b = byId(state, beef).orElseThrow();
        long fee = Math.min(backDownFee(knobs), Math.max(0, balance(state, b.defender)));
        if (fee > 0 && charge(state, b.defender, fee, BACK_DOWN_REASON)) state.payment.credit(b.attacker.toString(), fee, BACK_DOWN_REASON);
        else fee = 0;
        refund(state, b);
        b.stage = DONE;
        b.result = "backed_down";
        state.season.touched();
        return List.of(new SeasonEvents.BeefBackedDown(now, b.id, b.attacker, b.defender, fee, silent));
    }

    // ---- staff beef wars ----

    /**
     * Why staff may not start a beef war between these two kingdoms now, or null. Any day, war week or not; the field
     * and two camps must be set and free. The caller checks each treasury for a stake ({@link #canStake}).
     */
    public static Reason adminProblem(CharterState state, OrgId first, OrgId second) {
        if (!kingdom(state, first) || !kingdom(state, second)) return NOT_A_KINGDOM;
        if (first.equals(second)) return SELF;
        SeasonBook.Battle field = Battles.of(state);
        if (field.dimension == null || field.radius <= 0 || field.camps.size() < 2) return NO_FIELD;
        if (field.running || onField(state).isPresent()) return FIELD_BUSY;
        return null;
    }

    /** Whether this kingdom's treasury covers a stake of {@code marks}. */
    public static boolean canStake(CharterState state, OrgId org, long marks) {
        return marks <= 0 || canPay(state, org, marks);
    }

    /**
     * Staff start a beef war now: the muster opens at once for {@code musterMinutes}, then the usual fight. The first
     * kingdom takes camp 1, the second camp 2. A stake (marks, 0 for none) is taken from both treasuries now; the
     * caller checked {@link #adminProblem} and {@link #canStake}.
     */
    public static List<HistoryEvent> startAdmin(CharterState state, long now, OrgId first, OrgId second, int musterMinutes, long stakeMarks) {
        return startAdmin(state, now, first, second, musterMinutes, stakeMarks, null, null);
    }

    /**
     * Why these allies may not join a staff beef war between {@code first} and {@code second}, or null. Either ally may
     * be null (none). An ally is a kingdom, not either side, and not the ally of both.
     */
    public static Reason allyProblem(CharterState state, OrgId first, OrgId second, OrgId allyFirst, OrgId allySecond) {
        for (OrgId ally : java.util.Arrays.asList(allyFirst, allySecond)) {
            if (ally == null) continue;
            if (!kingdom(state, ally)) return NOT_A_KINGDOM;
            if (ally.equals(first) || ally.equals(second)) return ALLY_IS_SIDE;
        }
        if (allyFirst != null && allyFirst.equals(allySecond)) return ALLY_TWICE;
        return null;
    }

    /** As {@link #startAdmin(CharterState, long, OrgId, OrgId, int, long)}, with an allied kingdom for each side (null for none). */
    public static List<HistoryEvent> startAdmin(CharterState state, long now, OrgId first, OrgId second, int musterMinutes, long stakeMarks,
                                                OrgId allyFirst, OrgId allySecond) {
        SeasonBook book = state.season;
        long stake = Math.max(0, stakeMarks);
        SeasonBook.Beef b = new SeasonBook.Beef();
        b.id = book.nextBeefId++;
        b.admin = true;
        b.attacker = first;
        b.defender = second;
        b.declaredAt = now;
        b.slotAt = now + Durations.minutes(Math.max(1, musterMinutes));
        b.answerBy = now;
        b.stage = MUSTER;
        b.stakeMarks = stake;
        b.heldAttacker = charge(state, first, stake, STAKE_REASON) ? stake : 0;
        b.heldDefender = charge(state, second, stake, STAKE_REASON) ? stake : 0;
        b.allyAttacker = allyFirst;
        b.allyDefender = allySecond;
        book.beefs.add(b);
        book.touched();
        return List.of(new SeasonEvents.BeefMuster(now, b.id, first, second, Math.max(1, musterMinutes)));
    }

    /** Staff end the beef war on the field: stakes back, no pay, no Renown, no War Drum, no truce. */
    public static List<HistoryEvent> halt(CharterState state, long now) {
        SeasonBook.Beef b = onField(state).orElse(null);
        if (b == null) return List.of();
        int a = left(b, b.attacker);
        int d = left(b, b.defender);
        refund(state, b);
        b.stage = DONE;
        b.result = "ended";
        state.season.touched();
        return List.of(new SeasonEvents.BeefEnded(now, b.id, b.attacker, b.defender, null, "ended", a, d, 0));
    }

    // ---- the fight ----

    /**
     * Joins the beef mustering now for this player's side: a member of the kingdom long enough, or a mercenary for the
     * named side while it has room. Returns the side, or a reason.
     */
    public record Joined(OrgId side, Reason refused) {
    }

    public static Joined join(CharterState state, Knobs knobs, long now, PlayerId player, OrgId mercSide) {
        SeasonBook.Beef b = onField(state).filter(x -> MUSTER.equals(x.stage)).orElse(null);
        if (b == null) return new Joined(null, NO_MUSTER);
        if (b.out.contains(player)) return new Joined(null, ALREADY_OUT);
        OrgId kingdom = Seasons.kingdomOf(state, player);
        OrgId side = null;
        OrgId sideOf = sideFor(b, kingdom);
        if (sideOf != null) {
            // A throne challenge's beef takes only its roster, taken when it started; any other takes the war roster.
            SeasonBook.Throne throne = throneOf(state, b);
            boolean ownSide = kingdom.equals(b.attacker) || kingdom.equals(b.defender);
            if (throne != null && ownSide && throne.rosterTaken) {
                if (state.season.rosterDeny.contains(player)) return new Joined(null, charter.season.Roster.BENCHED);
                if (!charter.season.Roster.onThroneRoster(throne, player)) return new Joined(null, charter.season.Roster.NOT_ON_THRONE);
            } else {
                Reason tooNew = charter.season.Roster.refusal(state, knobs, now, player);
                if (tooNew != null) return new Joined(null, tooNew);
            }
            side = sideOf;
        } else if (kingdom == null && state.season.rosterDeny.contains(player)) {
            return new Joined(null, charter.season.Roster.BENCHED);
        } else if (kingdom == null && charter.guild.Guild.mercenary(state, player) && mercSide != null
                && (mercSide.equals(b.attacker) || mercSide.equals(b.defender))) {
            if (b.fighters.containsKey(player)) return new Joined(b.fighters.get(player), null);
            long mercs = b.fighters.entrySet().stream().filter(e -> e.getValue().equals(mercSide) && Seasons.kingdomOf(state, e.getKey()) == null).count();
            if (mercs >= Math.max(0, knobs.beefMercsPerSide)) return new Joined(null, MERCS_FULL);
            side = mercSide;
        }
        if (side == null) return new Joined(null, NO_MUSTER);
        b.fighters.put(player, side);
        state.season.touched();
        return new Joined(side, null);
    }

    /** Whether this player may stand on the field now: anyone when no beef is on it, else only its fighters still in. */
    public static boolean mayStand(CharterState state, PlayerId player) {
        SeasonBook.Beef b = onField(state).orElse(null);
        if (b == null) return true;
        return b.fighters.containsKey(player) && !b.out.contains(player);
    }

    /** The side a kingdom's members fight for in this beef: its own, or the side it is allied to; null for neither. */
    /** The running throne challenge this beef settles, or null. */
    public static SeasonBook.Throne throneOf(CharterState state, SeasonBook.Beef b) {
        for (SeasonBook.Throne t : charter.season.Thrones.running(state)) {
            if ((t.kingdom.equals(b.attacker) && t.rebels.equals(b.defender)) || (t.rebels.equals(b.attacker) && t.kingdom.equals(b.defender))) return t;
        }
        return null;
    }

    public static OrgId sideFor(SeasonBook.Beef b, OrgId kingdom) {
        if (kingdom == null) return null;
        if (kingdom.equals(b.attacker) || kingdom.equals(b.defender)) return kingdom;
        if (kingdom.equals(b.allyAttacker)) return b.attacker;
        if (kingdom.equals(b.allyDefender)) return b.defender;
        return null;
    }

    /**
     * No player hurts a fighter, or is hurt by one, during the muster; and during the fight no fighter hurts one of
     * their own side (an ally is not covered by kingdom friendly fire).
     */
    public static boolean refusesHit(CharterState state, PlayerId victim, PlayerId attacker) {
        SeasonBook.Beef b = onField(state).orElse(null);
        if (b == null) return false;
        if (MUSTER.equals(b.stage)) return b.fighters.containsKey(victim) || (attacker != null && b.fighters.containsKey(attacker));
        if (FIGHT.equals(b.stage) && attacker != null && !attacker.equals(victim)) {
            OrgId a = b.out.contains(attacker) ? null : b.fighters.get(attacker);
            OrgId v = b.out.contains(victim) ? null : b.fighters.get(victim);
            return a != null && a.equals(v);
        }
        return false;
    }

    /** A fighter died or logged out. Out of the fight once it has begun; out of the muster list before. */
    public static List<HistoryEvent> gone(CharterState state, Knobs knobs, long now, PlayerId player) {
        SeasonBook.Beef b = onField(state).orElse(null);
        if (b == null || !b.fighters.containsKey(player) || b.out.contains(player)) return List.of();
        if (MUSTER.equals(b.stage)) {
            b.fighters.remove(player);
            state.season.touched();
            return List.of();
        }
        return out(state, knobs, now, b, player);
    }

    private static List<HistoryEvent> out(CharterState state, Knobs knobs, long now, SeasonBook.Beef b, PlayerId player) {
        b.out.add(player);
        OrgId side = b.fighters.get(player);
        List<HistoryEvent> events = new ArrayList<>();
        events.add(new SeasonEvents.BeefOut(now, b.id, player, side, left(b, side)));
        if (left(b, b.attacker) == 0 || left(b, b.defender) == 0) events.addAll(settle(state, knobs, now, b));
        state.season.touched();
        return events;
    }

    /**
     * Once a pass: an unanswered beef counts as backed down, fights are called and mustered, the fight starts and its
     * fighters off the field go out, and the time limit ends it. {@code standing} is everyone on the field now.
     */
    public static List<HistoryEvent> pass(CharterState state, Knobs knobs, long now, Set<PlayerId> standing) {
        List<HistoryEvent> events = new ArrayList<>();
        boolean week = WarWeek.on(knobs);
        if (!live(state, knobs)) return events;
        SeasonBook book = state.season;
        long muster = Durations.minutes(Math.max(0, knobs.beefMusterMinutes));
        for (SeasonBook.Beef b : List.copyOf(book.beefs)) {
            // With the war week off only staff beef wars run; declared ones wait for it.
            if (!week && !b.admin) continue;
            if (ASKED.equals(b.stage) && now >= b.answerBy) {
                events.addAll(backDown(state, knobs, now, b.id, true));
                continue;
            }
            if (SET.equals(b.stage)) {
                for (int m : knobs.beefWarnMinutes == null ? new int[0] : knobs.beefWarnMinutes) {
                    if (m > 0 && now >= b.slotAt - Durations.minutes(m) && now < b.slotAt && b.warned.add(m)) {
                        events.add(new SeasonEvents.BeefSoon(now, b.id, b.attacker, b.defender, m));
                        book.touched();
                    }
                }
                if (now >= b.slotAt - muster && onField(state).isEmpty()) {
                    b.stage = MUSTER;
                    book.touched();
                    events.add(new SeasonEvents.BeefMuster(now, b.id, b.attacker, b.defender, (int) Math.max(0, (b.slotAt - now) / Durations.MINUTE)));
                }
                continue;
            }
            if (MUSTER.equals(b.stage) && now >= b.slotAt) {
                b.stage = FIGHT;
                for (PlayerId p : List.copyOf(b.fighters.keySet())) if (!standing.contains(p)) b.out.add(p);
                int a = left(b, b.attacker);
                int d = left(b, b.defender);
                book.touched();
                events.add(new SeasonEvents.BeefStarted(now, b.id, b.attacker, b.defender, a, d));
                if (a == 0 || d == 0) events.addAll(settle(state, knobs, now, b));
                continue;
            }
            if (FIGHT.equals(b.stage)) {
                for (PlayerId p : List.copyOf(b.fighters.keySet())) {
                    if (!b.out.contains(p) && !standing.contains(p) && FIGHT.equals(b.stage)) events.addAll(out(state, knobs, now, b, p));
                }
                if (FIGHT.equals(b.stage) && now >= b.slotAt + Durations.minutes(Math.max(1, knobs.beefFightMinutes))) {
                    events.addAll(settle(state, knobs, now, b));
                }
            }
        }
        return events;
    }

    /** The fight is over: the pot, the Renown, the War Drum, the turnout and the truce. */
    static List<HistoryEvent> settle(CharterState state, Knobs knobs, long now, SeasonBook.Beef b) {
        if (DONE.equals(b.stage)) return List.of();
        SeasonBook book = state.season;
        int a = left(b, b.attacker);
        int d = left(b, b.defender);
        boolean anyAttacker = b.fighters.containsValue(b.attacker);
        boolean anyDefender = b.fighters.containsValue(b.defender);
        OrgId winner = a > d ? b.attacker : d > a ? b.defender : null;
        String result;
        if (!anyAttacker && !anyDefender) result = "void";
        else if (winner == null) result = "draw";
        else if (!anyAttacker || !anyDefender) result = "forfeit";
        else result = "won";
        long pot = 0;
        if (winner != null && !"void".equals(result)) {
            pot = b.heldAttacker + b.heldDefender;
            if (pot > 0) state.payment.credit(winner.toString(), pot, POT_REASON);
            b.heldAttacker = 0;
            b.heldDefender = 0;
            if (knobs.beefRenown > 0 && state.org(winner).isPresent()) book.rewards.earnedRenown(winner, knobs.beefRenown, RENOWN_SOURCE);
            book.drumWinner = winner;
            book.drumUntil = WarWeek.next(knobs, now + Durations.MINUTE, WarWeek.parse("SAT 00:00"));
        } else {
            refund(state, b);
        }
        Map<PlayerId, OrgId> fought = new LinkedHashMap<>(b.fighters);
        Turnout.pay(state, knobs, now, fought, winner, knobs.battleValorFought, knobs.battleValorWon, "beef_turnout");
        book.beefTruces.removeIf(x -> x.until <= now);
        if (!b.admin) {
            SeasonBook.BeefTruce t = new SeasonBook.BeefTruce();
            t.a = b.attacker;
            t.b = b.defender;
            t.until = now + Durations.days(Math.max(0, knobs.beefTruceDays));
            book.beefTruces.add(t);
        }
        b.stage = DONE;
        b.winner = winner;
        b.result = result;
        book.touched();
        return List.of(new SeasonEvents.BeefEnded(now, b.id, b.attacker, b.defender, winner, result, a, d, pot));
    }

    /** The kingdom whose beef win gives this player the War Drum node now, or null. */
    public static OrgId drumSide(CharterState state, PlayerId player, long now) {
        SeasonBook book = state.season;
        if (book.drumWinner == null || now >= book.drumUntil) return null;
        return book.drumWinner.equals(Seasons.kingdomOf(state, player)) ? book.drumWinner : null;
    }

    // ---- coin ----

    private static void refund(CharterState state, SeasonBook.Beef b) {
        if (b.heldAttacker > 0) state.payment.credit(b.attacker.toString(), b.heldAttacker, REFUND_REASON);
        if (b.heldDefender > 0) state.payment.credit(b.defender.toString(), b.heldDefender, REFUND_REASON);
        b.heldAttacker = 0;
        b.heldDefender = 0;
    }

    private static boolean paying(CharterState state) {
        return !(state.payment instanceof charter.api.NoPayment);
    }

    private static long balance(CharterState state, OrgId org) {
        return paying(state) ? state.payment.balance(org.toString()) : 0;
    }

    private static boolean canPay(CharterState state, OrgId org, long marks) {
        return !paying(state) || balance(state, org) >= marks;
    }

    private static boolean charge(CharterState state, OrgId org, long marks, String reason) {
        return marks > 0 && paying(state) && state.payment.charge(org.toString(), marks, reason);
    }

    private static boolean kingdom(CharterState state, OrgId org) {
        Organization o = state.org(org).orElse(null);
        return o != null && o.isTopLevel() && !o.npc && !o.adminKingdom;
    }

    private static boolean pair(OrgId x1, OrgId y1, OrgId x2, OrgId y2) {
        return (x1.equals(x2) && y1.equals(y2)) || (x1.equals(y2) && y1.equals(x2));
    }
}
