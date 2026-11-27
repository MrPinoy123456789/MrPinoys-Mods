package charter.guild;

import charter.config.Knobs;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.MemberRecord;
import charter.org.PlayerRecord;
import charter.siege.WarBook;
import charter.state.CharterState;
import charter.time.Durations;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The rules of the Mercenary Guild (docs/2026-11-05-mercenary-guild-phase-1.md): results verified, coin moved out of
 * escrow, contracts ended. Nobody chooses these changes, so {@code charter.siege.SiegeSim} and the kill hook call them
 * and record the events as the system's.
 *
 * <p>Coin leaves escrow only here. A result adds to what an assignment is owed and {@link #settle} delivers it; if the
 * wallet does not take it, it stays in escrow and the next pass tries again, so a result is neither lost nor paid twice.
 * A result is the only way to earn, and each one pays up to the mercenary's share and no further.
 */
public final class Guild {

    /** Reasons passed to the payment port. */
    public static final String CHARGE_REASON = "guild_contract";
    public static final String PAY_REASON = "guild_pay";
    public static final String REFUND_REASON = "guild_refund";

    /** Plain words for the Chronicle. */
    public static final String RESULT_KILL = "a kill";
    public static final String RESULT_CAPTURE = "the capture";
    public static final String RESULT_OUTPOST = "an outpost cap";
    public static final String WHY_EXPIRED = "its term ran out";
    public static final String WHY_WAR_OVER = "the war ended";
    public static final String WHY_CANCELLED = "it was cancelled";
    public static final String WHY_DONE = "every mercenary had finished";
    public static final String WHY_SEASON_OVER = "the season ended";

    private Guild() {
    }

    // ---- questions ----

    /** A mercenary: a race, no kingdom, and not marked a non mercenary (the [Mercenary] tag; the rest show [Neutral]). */
    public static boolean mercenary(CharterState state, PlayerId player) {
        return state.membership(player).isEmpty() && state.raceOf(player).isPresent()
                && !state.knownPlayer(player).map(r -> r.notMercenary).orElse(false);
    }

    /** A Neutral: a race, no kingdom, and no mercenary. Only they pick between the [Neutral] and [Mercenary] tags. */
    public static boolean neutral(CharterState state, PlayerId player) {
        return state.membership(player).isEmpty() && state.raceOf(player).isPresent() && !mercenary(state, player);
    }

    /**
     * Whether someone with a race and no kingdom wears the [Mercenary] tag: a mercenary, or a Neutral who chose it. The
     * tag over the head and the Discord roster both ask this, so they never disagree. It gives no mercenary rights.
     */
    public static boolean showsMercenary(CharterState state, PlayerId player) {
        if (mercenary(state, player)) return true;
        return neutral(state, player) && state.knownPlayer(player).map(r -> r.showMercenary).orElse(false);
    }

    /** The goals of this kingdom's war on the target. Only the attacker may hire in phase 1. */
    public static List<WarBook.Goal> goals(CharterState state, OrgId kingdom, OrgId target) {
        return state.wars.goals.stream().filter(g -> g.attacker.equals(kingdom) && g.defender.equals(target)).toList();
    }

    /** Whether this kingdom has a war declared on the target. */
    public static boolean atWar(CharterState state, OrgId kingdom, OrgId target) {
        return !goals(state, kingdom, target).isEmpty();
    }

    /** Whether that war has an opened goal: only then do kills count. */
    public static boolean opened(CharterState state, OrgId kingdom, OrgId target) {
        return goals(state, kingdom, target).stream().anyMatch(g -> g.opened);
    }

    /** Wall milliseconds until this mercenary may sign, 0 when they may. */
    public static long tenureLeft(PlayerRecord record, Knobs knobs, long wall) {
        long need = Durations.hours(knobs.guildMinMercHours);
        // A clock not started yet means the rules have never seen them as a mercenary: they wait the whole time.
        if (record.firstSeen <= 0 || record.mercSince <= 0) return need;
        return Math.max(0, Math.max(record.firstSeen, record.mercSince) + need - wall);
    }

    /** Whether this mercenary left the kingdom too recently to take its coin. */
    public static boolean recentlyLeft(PlayerRecord record, OrgId kingdom, Knobs knobs, long wall) {
        return kingdom.equals(record.formerKingdom) && wall - record.mercSince < Durations.days(knobs.guildFormerMemberDays);
    }

    /** What a mercenary may still earn today. */
    public static long roomToday(GuildBook book, PlayerId merc, Knobs knobs, long wall) {
        return Math.max(0, knobs.guildMaxEarnPerDayMarks - earnedToday(book, merc, wall));
    }

    public static long earnedToday(GuildBook book, PlayerId merc, long wall) {
        GuildBook.DayEarned day = book.earned.get(merc);
        return day == null || day.day() != day(wall) ? 0 : day.marks();
    }

    private static long day(long wall) {
        return Math.floorDiv(wall, Durations.DAY);
    }

    /** True when every contract adds up and the running totals agree with them. */
    public static boolean balanced(GuildBook book) {
        for (HireContract c : book.contracts) {
            if (c.escrow < 0 || c.escrow + c.paid + c.refunded + c.fees != c.total) return false;
            if (c.escrow < c.committed()) return false;
        }
        return book.held() + book.paidOut + book.refunded + book.fees == book.posted;
    }

    /**
     * The kingdom this mercenary takes outposts for: the poster of the outpost contract they are working, or null. Only
     * while the season runs, and never for a raider or server faction.
     */
    public static OrgId outpostSide(CharterState state, PlayerId merc) {
        if (!state.season.running || !mercenary(state, merc)) return null;
        for (HireContract c : state.guild.activeFor(merc)) {
            if (!c.outposts()) continue;
            var org = state.org(c.kingdom).orElse(null);
            if (org != null && !org.npc && !org.adminKingdom) return c.kingdom;
        }
        return null;
    }

    /** The contract this mercenary is working, or null. */
    public static HireContract working(CharterState state, PlayerId merc) {
        List<HireContract> active = state.guild.activeFor(merc);
        return active.isEmpty() ? null : active.get(0);
    }

    // ---- verified results ----

    /** The hold on a goal's outpost advanced: these contracted mercenaries stood in the banner chunk for {@code dt}. */
    public static void held(CharterState state, WarBook.Goal goal, Set<PlayerId> present, long dt) {
        for (PlayerId merc : present) {
            for (HireContract c : state.guild.activeFor(merc)) {
                if (c.outposts() || !c.kingdom.equals(goal.attacker) || !c.target.equals(goal.defender)) continue;
                c.assignment(merc).ifPresent(a -> a.held.merge(goal.id, dt, Long::sum));
            }
        }
    }

    /** A defender broke the hold: time held so far no longer counts toward this capture. */
    public static void holdBroken(CharterState state, WarBook.Goal goal) {
        for (HireContract c : state.guild.contracts) {
            for (Assignment a : c.assignments) a.held.remove(goal.id);
        }
    }

    /** The kingdom took the outpost. Whoever held the banner chunk long enough earns the rest of their share. */
    public static List<HistoryEvent> captured(CharterState state, Knobs knobs, WarBook.Goal goal, long wall) {
        List<HistoryEvent> events = new ArrayList<>();
        long need = Durations.minutes(knobs.outpostCaptureMinutes) * Math.max(0, knobs.guildCapturePresencePercent) / 100;
        for (HireContract c : List.copyOf(state.guild.contracts)) {
            if (c.closed || c.outposts() || !c.kingdom.equals(goal.attacker) || !c.target.equals(goal.defender)) continue;
            for (Assignment a : c.assignments) {
                if (a.state != Assignment.State.ACTIVE || !mercenary(state, a.merc)) continue;
                long held = a.held.getOrDefault(goal.id, 0L);
                if (held <= 0 || held < need) continue;
                earn(state, knobs, c, a, a.left(c.share), RESULT_CAPTURE, wall, events);
            }
        }
        return events;
    }

    /**
     * A player killed a player. Counts when the killer is working a contract and is still a mercenary; the victim belongs
     * to the named kingdom and has for long enough to rule out a recruit made for the purpose; the war's goal is open;
     * and that victim has not counted for anyone lately. The host has already ruled out an idle victim.
     */
    public static List<HistoryEvent> kill(CharterState state, Knobs knobs, long wall, PlayerId killer, PlayerId victim) {
        if (!knobs.guildEnabled || killer.equals(victim) || !mercenary(state, killer)) return List.of();
        MemberRecord member = state.membership(victim).orElse(null);
        if (member == null || wall - member.joinedAt() < Durations.seconds(knobs.presenceMinMemberSeconds)) return List.of();
        OrgId victimKingdom = state.root(member.org());
        GuildBook book = state.guild;
        List<HistoryEvent> events = new ArrayList<>();
        for (HireContract c : book.activeFor(killer)) {
            if (c.outposts() || !c.target.equals(victimKingdom) || !opened(state, c.kingdom, c.target)) continue;
            Long last = book.killCounted.get(victim);
            if (last != null && wall - last < Durations.minutes(knobs.guildKillCooldownMinutes)) continue;
            book.killCounted.put(victim, wall);
            book.touched();
            long pay = Math.max(1, c.share * Math.max(0, knobs.guildKillSharePercent) / 100);
            earn(state, knobs, c, c.assignment(killer).orElseThrow(), pay, RESULT_KILL, wall, events);
        }
        return events;
    }

    /**
     * A counted outpost cap for this kingdom: each of its outpost mercenaries who stood in the plot when the flag turned
     * earns {@code guildOutpostCapSharePercent} of their share, within their share and the daily limit. An uncounted cap
     * (a swap, or a short hold) pays nothing.
     */
    public static List<HistoryEvent> outpostCap(CharterState state, Knobs knobs, OrgId kingdom, List<PlayerId> present, long wall) {
        if (!knobs.guildEnabled || kingdom == null) return List.of();
        List<HistoryEvent> events = new ArrayList<>();
        for (PlayerId merc : present) {
            if (!mercenary(state, merc)) continue;
            for (HireContract c : state.guild.activeFor(merc)) {
                if (!c.outposts() || !c.kingdom.equals(kingdom)) continue;
                long pay = Math.max(1, c.share * Math.max(0, knobs.guildOutpostCapSharePercent) / 100);
                earn(state, knobs, c, c.assignment(merc).orElseThrow(), pay, RESULT_OUTPOST, wall, events);
            }
        }
        return events;
    }

    private static void earn(CharterState state, Knobs knobs, HireContract c, Assignment a, long wanted, String result, long wall, List<HistoryEvent> events) {
        if (!knobs.guildEnabled || a.state != Assignment.State.ACTIVE) return;
        GuildBook book = state.guild;
        long amount = Math.min(Math.min(wanted, a.left(c.share)), roomToday(book, a.merc, knobs, wall));
        if (amount <= 0) return;
        book.earned.put(a.merc, new GuildBook.DayEarned(day(wall), earnedToday(book, a.merc, wall) + amount));
        a.owed += amount;
        a.owedFor = result;
        book.touched();
        settle(state, knobs, c, a, wall, events);
    }

    /** Delivers what the assignment is owed. A refused credit changes nothing and is tried again. */
    private static void settle(CharterState state, Knobs knobs, HireContract c, Assignment a, long wall, List<HistoryEvent> events) {
        if (a.owed <= 0 || !state.payment.creditPlayer(a.merc.value(), a.owed, PAY_REASON)) return;
        GuildBook book = state.guild;
        long marks = a.owed;
        c.escrow -= marks;
        c.paid += marks;
        a.paid += marks;
        a.owed = 0;
        book.paidOut += marks;
        book.touched();
        events.add(new GuildEvents.ContractPaid(wall, c.id, a.merc, c.kingdom, marks, a.owedFor == null ? RESULT_KILL : a.owedFor));
        if (a.paid >= c.share && a.state != Assignment.State.FORFEIT && a.state != Assignment.State.HONOURED) {
            a.state = Assignment.State.HONOURED;
            PlayerRecord record = state.player(a.merc);
            record.honour += Math.max(0, knobs.guildHonourPerContract);
            events.add(new GuildEvents.ContractHonoured(wall, c.id, a.merc, c.kingdom, record.honour));
        }
    }

    // ---- the pass: run after the war pass, every sim step ----

    /**
     * Delivers what is owed, stops mercenaries who joined a kingdom, and ends contracts whose term or war is over. Ends
     * them from the state, not from war events, because a goal can vanish on load with only a repair note. Runs with the
     * Guild switched off too, so coin always finds its way home.
     */
    public static List<HistoryEvent> pass(CharterState state, Knobs knobs, long wall, long siegeNow) {
        GuildBook book = state.guild;
        if (book.contracts.isEmpty()) return List.of();
        List<HistoryEvent> events = new ArrayList<>();
        book.killCounted.values().removeIf(at -> wall - at >= Durations.minutes(knobs.guildKillCooldownMinutes));
        for (HireContract c : List.copyOf(book.contracts)) {
            for (Assignment a : c.assignments) settle(state, knobs, c, a, wall, events);
            if (!c.closed) {
                joinedAKingdom(state, c, wall, events);
                String why = closeWhy(state, c, siegeNow);
                if (why != null) close(state, c, why, wall, events);
            }
            if (c.closed) {
                // A refund that had to wait for a provider, and a contract with nothing left, which goes off the book.
                refund(state, c, 0, c.cancelled ? WHY_CANCELLED : WHY_DONE, wall, events);
                if (c.escrow == 0) {
                    book.contracts.remove(c);
                    book.touched();
                }
            }
        }
        return events;
    }

    private static void joinedAKingdom(CharterState state, HireContract c, long wall, List<HistoryEvent> events) {
        for (Assignment a : c.assignments) {
            if (a.state != Assignment.State.ACTIVE) continue;
            MemberRecord member = state.membership(a.merc).orElse(null);
            if (member == null) continue;
            OrgId joined = state.root(member.org());
            if (joined.equals(c.kingdom)) {
                // The poster cannot hire a mercenary who joined them during the term: the rest of the share stays theirs.
                a.state = Assignment.State.FORFEIT;
                events.add(new GuildEvents.ContractForfeited(wall, c.id, a.merc, c.kingdom, a.left(c.share)));
            } else {
                // SIDE SWITCH HOOK (phase 2): joined.equals(c.target) is the mercenary changing sides mid war, and is where
                // the Honour penalty goes (design note, "Anti abuse"). Phase 1 only stops the contract.
                a.state = Assignment.State.ENDED;
                events.add(new GuildEvents.ContractLeft(wall, c.id, a.merc, c.kingdom, joined));
            }
            state.guild.touched();
        }
    }

    /** Why this contract is over now, in plain words, or null when it runs on. */
    private static String closeWhy(CharterState state, HireContract c, long siegeNow) {
        if (siegeNow >= c.expiresAtSiege) return WHY_EXPIRED;
        if (c.outposts() ? !state.season.running : !atWar(state, c.kingdom, c.target)) return c.outposts() ? WHY_SEASON_OVER : WHY_WAR_OVER;
        if (c.active() > 0) return null;
        if (c.cancelled) return WHY_CANCELLED;
        return c.openSlots() == 0 ? WHY_DONE : null;
    }

    private static void close(CharterState state, HireContract c, String why, long wall, List<HistoryEvent> events) {
        c.closed = true;
        for (Assignment a : c.assignments) {
            if (a.state == Assignment.State.ACTIVE) a.state = Assignment.State.ENDED;
        }
        state.guild.touched();
        refund(state, c, 0, why, wall, events);
    }

    /**
     * Hands back what no mercenary can still claim, less {@code feePercent}. Waits while no provider is installed, since a
     * credit would then do nothing.
     */
    private static void refund(CharterState state, HireContract c, int feePercent, String why, long wall, List<HistoryEvent> events) {
        long free = c.escrow - c.committed();
        if (free <= 0 || state.payment instanceof charter.api.NoPayment) return;
        GuildBook book = state.guild;
        long fee = free * Math.max(0, Math.min(100, feePercent)) / 100;
        long back = free - fee;
        c.escrow -= free;
        c.fees += fee;
        c.refunded += back;
        book.fees += fee;
        book.refunded += back;
        book.touched();
        if (back > 0) state.payment.credit(c.kingdom.toString(), back, REFUND_REASON);
        events.add(new GuildEvents.ContractRefunded(wall, c.id, c.kingdom, back, fee, why));
    }

    // ---- what the actions call ----

    /** A cancel: unfilled slots come back now, less the fee; accepted slots run on to the end of the term. */
    public static List<HistoryEvent> cancel(CharterState state, Knobs knobs, HireContract c, long wall) {
        List<HistoryEvent> events = new ArrayList<>();
        c.cancelled = true;
        state.guild.touched();
        events.add(c.outposts() ? new GuildEvents.OutpostContractCancelled(wall, c.id, c.kingdom) : new GuildEvents.ContractCancelled(wall, c.id, c.kingdom, c.target));
        refund(state, c, knobs.guildCancelFeePercent, WHY_CANCELLED, wall, events);
        if (c.active() == 0) close(state, c, WHY_CANCELLED, wall, events);
        if (c.closed && c.escrow == 0) state.guild.contracts.remove(c);
        return events;
    }
}
