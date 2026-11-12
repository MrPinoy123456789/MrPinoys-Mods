package charter.siege.actions;

import charter.engine.Action;
import charter.engine.ActionContext;
import charter.engine.Outcome;
import charter.engine.Reason;
import charter.grant.Power;
import charter.history.HistoryEvent;
import charter.id.CoreId;
import charter.id.OrgId;
import charter.land.Core;
import charter.siege.SiegeEvents;
import charter.siege.WarBook;
import charter.time.Durations;

import java.util.List;
import java.util.Optional;

/**
 * A nation declares war with one goal: to capture another nation's outpost (protected keeps, O1). The outpost is not
 * touched until the notice has run out. The declaring nation must hold a raised outpost of its own.
 */
public record DeclareWar(OrgId org, CoreId outpost, CoreId from) implements Action {

    /** Names no outpost of the attackers: the first raised one of theirs that touches the target is used. */
    public DeclareWar(OrgId org, CoreId outpost) {
        this(org, outpost, null);
    }

    public static final Reason NOT_TOUCHING = new Reason("war_not_touching",
            "Wars are fought between neighbouring outposts. A raised outpost of yours must touch the one you name.");

    public static final Reason NOT_A_NATION = new Reason("war_not_a_nation", "Only a nation declares war, not a sub-faction.");
    public static final Reason NO_TARGET = new Reason("war_no_target", "There is no outpost like that to name.");
    public static final Reason NOT_RAISED = new Reason("war_not_raised", "That outpost is still being raised.");
    public static final Reason OWN_OUTPOST = new Reason("war_own_outpost", "That outpost belongs to your own nation.");
    public static final Reason ADMIN_KINGDOM = new Reason("war_admin_kingdom", "That kingdom is kept by the server and cannot be warred on.");
    public static final Reason RAIDERS = new Reason("war_raiders", "The raiders are not at war with anyone. Fight them in the field.");
    public static final Reason NO_OUTPOST_OF_YOURS = new Reason("war_no_outpost", "You need a raised outpost of your own before you declare war.");
    public static final Reason ALREADY_NAMED = new Reason("war_already_named", "A war already names that outpost.");
    public static final Reason TOO_MANY = new Reason("war_too_many", "Your nation already has all the wars it may hold at once.");
    public static final Reason NO_STAKE = new Reason("war_no_stake", "Declaring war puts up part of the other outpost's deposit and your treasury holds less.");
    public static final Reason DECLARE_CLOSED = new Reason("war_declare_closed", "Wars are declared Thursday to Friday and fought on Saturday.");
    public static final Reason TRUCE = new Reason("war_truce", "There was a war between your nations too recently. The truce has not run out.");

    @Override
    public OrgId actingFor() {
        return org;
    }

    @Override
    public Optional<Power> power() {
        return Optional.of(Power.DECLARE_WAR);
    }

    @Override
    public Outcome check(ActionContext ctx) {
        if (ctx.state.season.running) return Outcome.refuse(charter.season.SeasonReasons.NO_WARS);
        if (charter.season.WarWeek.on(ctx.knobs) && !charter.season.WarWeek.declareOpen(ctx.knobs, ctx.now)) return Outcome.refuse(DECLARE_CLOSED);
        var attacker = ctx.state.org(org);
        if (attacker.isEmpty() || !attacker.get().isTopLevel()) return Outcome.refuse(NOT_A_NATION);
        Core target = ctx.state.core(outpost).orElse(null);
        if (target == null || target.isKeep()) return Outcome.refuse(NO_TARGET);
        OrgId defender = ctx.state.root(target.owner);
        if (defender.equals(org)) return Outcome.refuse(OWN_OUTPOST);
        if (ctx.state.org(defender).map(o -> o.npc).orElse(false)) return Outcome.refuse(RAIDERS);
        if (ctx.state.org(defender).map(o -> o.adminKingdom).orElse(false)) return Outcome.refuse(ADMIN_KINGDOM);
        if (charter.siege.WarImmunity.active(ctx.state, defender, ctx.now)) return Outcome.refuse(charter.siege.WarImmunity.TARGET_IMMUNE);
        // The war roster: a new kingdom cannot fight yet, so nobody may declare on it either.
        Reason young = charter.season.Roster.newKingdomRefusal(ctx.state, ctx.knobs, ctx.now, defender);
        if (young != null) return Outcome.refuse(young);
        if (!target.activeCamp()) return Outcome.refuse(NOT_RAISED);
        boolean mine = ctx.state.cores().stream().anyMatch(c -> !c.isKeep() && c.activeCamp() && ctx.state.root(c.owner).equals(org));
        if (!mine) return Outcome.refuse(NO_OUTPOST_OF_YOURS);
        if (attackingOutpost(ctx, target) == null) return Outcome.refuse(NOT_TOUCHING);
        if (ctx.state.wars.against(outpost).isPresent()) return Outcome.refuse(ALREADY_NAMED);
        if (ctx.state.wars.openBy(org) >= ctx.knobs.warGoalsPerWar) return Outcome.refuse(TOO_MANY);
        if (ctx.state.wars.truce(org, defender, ctx.state.siegeClock.now())) return Outcome.refuse(TRUCE);
        long stake = stake(ctx, target);
        if (!ctx.canPay(org, stake)) {
            return Outcome.refuse(NO_STAKE.with("A war puts up " + charter.api.Coin.words(stake) + ", " + ctx.knobs.warStakePercent
                    + " percent of the other outpost's deposit. You get it back if you win and lose it if the war runs out."));
        }
        return Outcome.OK;
    }

    /** What the attackers put up: {@code warStakePercent} of the target outpost's deposit. */
    public static long stake(ActionContext ctx, Core target) {
        return stake(ctx.knobs, target);
    }

    public static long stake(charter.config.Knobs knobs, Core target) {
        return target.depositMarks * Math.max(0, knobs.warStakePercent) / 100;
    }

    /**
     * The attackers' raised outpost the war is fought from: the one named, or else the first they hold that touches
     * the target. Null when none of them touches it.
     */
    private Core attackingOutpost(ActionContext ctx, Core target) {
        var land = new charter.land.LandGraph(ctx.state, ctx.knobs);
        for (Core c : ctx.state.cores()) {
            if (c.isKeep() || !c.activeCamp() || !ctx.state.root(c.owner).equals(org)) continue;
            if (from != null && !from.equals(c.id)) continue;
            if (land.touching(c, target)) return c;
        }
        return null;
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        Core target = ctx.state.core(outpost).orElseThrow();
        Core fromCore = attackingOutpost(ctx, target);
        OrgId defender = ctx.state.root(target.owner);
        long now = ctx.state.siegeClock.now();
        WarBook.Goal goal = new WarBook.Goal();
        goal.id = ctx.state.wars.nextId++;
        goal.attacker = org;
        goal.defender = defender;
        goal.outpost = outpost;
        goal.from = fromCore == null ? null : fromCore.id;
        long stake = stake(ctx, target);
        ctx.pay(org, stake, "war_stake");
        goal.stakeMarks = ctx.hasProvider() ? stake : 0;
        goal.declaredAt = now;
        goal.opensAt = now + Durations.hours(ctx.knobs.warGoalNoticeHours);
        goal.expiresAt = now + Durations.hours(ctx.knobs.warGoalHours);
        if (charter.season.WarWeek.on(ctx.knobs)) {
            // The war week: the war runs until the first war window after its notice closes, however long that is.
            long opensWall = ctx.now + Durations.hours(ctx.knobs.warGoalNoticeHours);
            goal.lapsesAtWall = charter.season.WarWeek.warWindowCloses(ctx.knobs, opensWall);
            goal.expiresAt = Long.MAX_VALUE / 4;
        }
        ctx.state.wars.goals.add(goal);
        charter.siege.WarImmunity.declared(ctx.state, ctx.now, org, defender);
        return List.of(new SiegeEvents.WarDeclared(ctx.now, now, goal.id, org, defender, outpost, goal.opensAt));
    }
}
