package charter.season;

import charter.config.Knobs;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.Ranks;
import charter.state.CharterState;
import charter.time.Durations;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Pay the Turnout (owner, 2026-11-10): everyone who turned up to a fight is paid, the losers too, and the winners more.
 * It covers the war hour and outpost assaults; declared wars are left out for now.
 *
 * <p>Valor to each player who turned up, more on top for the winning side. Renown to each kingdom that turned up: so
 * much per member who counts, up to a cap, and more for a win. A member counts for Renown only after
 * {@code turnoutMemberDays} in the kingdom, and a mercenary never does (they still get the Valor). A fight pays nothing
 * unless both sides had someone there. No coin moves.
 */
public final class Turnout {

    /** Charter Currency earn sources for the Valor, shared by the war hour and assaults. */
    public static final String VALOR_FOUGHT = "battle_fought";
    public static final String VALOR_WON = "battle_won";
    /** Notes on the Renown ledger line. */
    public static final String RENOWN_BATTLE = "battle_turnout";
    public static final String RENOWN_ASSAULT = "assault_turnout";

    private Turnout() {
    }

    /** What one fight paid, for tests and logs. */
    public record Paid(Map<PlayerId, Integer> valor, Map<OrgId, Integer> renown) {
        public static final Paid NOTHING = new Paid(Map.of(), Map.of());
    }

    /**
     * Pays one fight. {@code fought} is each player who turned up and the side they fought for; {@code winner} is the
     * winning side, or null for a fight nobody won.
     */
    public static Paid pay(CharterState state, Knobs knobs, long now, Map<PlayerId, OrgId> fought, OrgId winner,
                           int valorFought, int valorWon, String renownWhy) {
        Set<OrgId> sides = new LinkedHashSet<>(fought.values());
        if (sides.size() < 2) return Paid.NOTHING;
        // The war week's rest day pays no war rewards.
        if (WarWeek.restDay(knobs, now)) return Paid.NOTHING;
        SeasonRewards rewards = state.season.rewards;
        Map<PlayerId, Integer> valor = new LinkedHashMap<>();
        Map<OrgId, Integer> counted = new LinkedHashMap<>();
        for (Map.Entry<PlayerId, OrgId> e : fought.entrySet()) {
            PlayerId p = e.getKey();
            OrgId side = e.getValue();
            if (valorFought > 0) {
                rewards.valor(p, valorFought, VALOR_FOUGHT);
                valor.merge(p, valorFought, Integer::sum);
            }
            if (side.equals(winner) && valorWon > 0) {
                rewards.valor(p, valorWon, VALOR_WON);
                valor.merge(p, valorWon, Integer::sum);
            }
            if (countsForRenown(state, knobs, now, p, side)) counted.merge(side, 1, Integer::sum);
        }
        Map<OrgId, Integer> renown = new LinkedHashMap<>();
        for (Map.Entry<OrgId, Integer> e : counted.entrySet()) {
            int amount = Math.min(Math.max(0, knobs.turnoutRenownCap), Math.max(0, knobs.turnoutRenownEach) * e.getValue());
            if (e.getKey().equals(winner)) amount += Math.max(0, knobs.turnoutRenownWon);
            if (amount <= 0) continue;
            rewards.earnedRenown(e.getKey(), amount, renownWhy);
            renown.put(e.getKey(), amount);
        }
        return new Paid(valor, renown);
    }

    /** A member of this side's kingdom long enough; never a mercenary fighting for it. */
    static boolean countsForRenown(CharterState state, Knobs knobs, long now, PlayerId player, OrgId side) {
        if (!Ranks.kingdomOf(state, player).map(side::equals).orElse(false)) return false;
        long joined = state.membership(player).map(m -> m.joinedAt()).orElse(Long.MAX_VALUE);
        return joined != Long.MAX_VALUE && now - joined >= Durations.days(Math.max(0, knobs.turnoutMemberDays));
    }
}
