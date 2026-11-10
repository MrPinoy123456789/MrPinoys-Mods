package charter.guild.actions;

import charter.engine.Action;
import charter.engine.ActionContext;
import charter.engine.Outcome;
import charter.grant.Power;
import charter.grant.ScopeNeed;
import charter.guild.Guild;
import charter.guild.GuildBook;
import charter.guild.GuildEvents;
import charter.guild.GuildReasons;
import charter.guild.HireContract;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.time.Durations;

import java.util.List;
import java.util.Optional;

/**
 * A kingdom hires mercenaries for its war on the target: {@code slots} of them at {@code share} Marks each, for
 * {@code termHours}. It needs the spend right with a limit covering the whole amount, or a vote, like any other spending.
 * The whole amount leaves the treasury now and is held in escrow until results pay it out or it is refunded.
 */
public record PostContract(OrgId org, PlayerId by, OrgId target, long share, int slots, int termHours) implements Action {

    @Override
    public OrgId actingFor() {
        return org;
    }

    @Override
    public Optional<Power> power() {
        return Optional.of(Power.SPEND);
    }

    /** Saturates, so a silly share cannot wrap past a limit. */
    public long total() {
        if (share <= 0 || slots <= 0) return 0;
        return share > Long.MAX_VALUE / slots ? Long.MAX_VALUE : share * slots;
    }

    @Override
    public ScopeNeed need(ActionContext ctx) {
        return ScopeNeed.spend(total());
    }

    @Override
    public Outcome check(ActionContext ctx) {
        if (!ctx.knobs.guildEnabled) return Outcome.refuse(GuildReasons.SHUT);
        PlayerId player = ctx.player();
        if (player != null && !player.equals(by)) return Outcome.refuse(GuildReasons.NOT_YOU);
        // With no provider a charge is waived, so escrow would hold coin nobody paid and a refund would make it.
        if (!ctx.hasProvider() || !ctx.state.payment.paysPlayers()) return Outcome.refuse(GuildReasons.NO_COIN);
        if (!ctx.state.org(org).map(o -> o.isTopLevel()).orElse(false)) return Outcome.refuse(GuildReasons.NOT_A_KINGDOM);
        if (!Guild.atWar(ctx.state, org, target)) return Outcome.refuse(GuildReasons.NO_WAR);
        if (share <= 0) return Outcome.refuse(GuildReasons.BAD_SHARE);
        if (slots < 1 || slots > ctx.knobs.guildMaxSlots) return Outcome.refuse(GuildReasons.BAD_SLOTS);
        if (termHours < 1 || termHours > ctx.knobs.guildMaxTermHours) return Outcome.refuse(GuildReasons.BAD_TERM);
        if (total() > ctx.knobs.guildMaxContractMarks) return Outcome.refuse(GuildReasons.TOO_MUCH);
        if (share > ctx.knobs.guildMaxEarnPerDayMarks) return Outcome.refuse(GuildReasons.SHARE_TOO_BIG);
        if (ctx.state.guild.openBy(org) >= ctx.knobs.guildMaxOpenContractsPerKingdom) return Outcome.refuse(GuildReasons.TOO_MANY);
        if (!ctx.canPay(org, total())) return Outcome.refuse(GuildReasons.SHORT);
        return Outcome.OK;
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        long total = total();
        ctx.pay(org, total, Guild.CHARGE_REASON);
        GuildBook book = ctx.state.guild;
        long siege = ctx.state.siegeClock.now();
        HireContract c = new HireContract();
        c.id = book.nextId++;
        c.postedBy = by;
        c.kingdom = org;
        c.target = target;
        c.share = share;
        c.slots = slots;
        c.total = total;
        c.escrow = total;
        c.postedAtSiege = siege;
        c.expiresAtSiege = siege + Durations.hours(termHours);
        if (charter.season.WarWeek.on(ctx.knobs)) {
            // The war week: a war declared Thursday runs to Saturday night, longer than any term. The contract lasts as
            // long as its war does (it still ends with the war).
            long lapse = Guild.goals(ctx.state, org, target).stream().mapToLong(g -> g.lapsesAtWall).max().orElse(0);
            if (lapse > ctx.now) c.expiresAtSiege = Math.max(c.expiresAtSiege, siege + (lapse - ctx.now));
        }
        book.contracts.add(c);
        book.posted += total;
        book.touched();
        return List.of(new GuildEvents.ContractPosted(ctx.now, c.id, org, target, by, total, slots, share));
    }
}
