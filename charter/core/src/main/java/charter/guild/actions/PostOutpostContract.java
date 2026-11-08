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
 * A kingdom hires mercenaries for the outpost season: {@code slots} of them at {@code share} Marks each, for
 * {@code termHours}. It needs no war. A mercenary who signs takes outposts for the kingdom while the season runs and is
 * paid {@code guildOutpostCapSharePercent} of the share for each counted cap they stood in the plot for. The money rules
 * are those of {@link PostContract}: the spend right or a vote, and the whole amount into escrow now.
 */
public record PostOutpostContract(OrgId org, PlayerId by, long share, int slots, int termHours) implements Action {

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
        if (!ctx.hasProvider() || !ctx.state.payment.paysPlayers()) return Outcome.refuse(GuildReasons.NO_COIN);
        var org = ctx.state.org(this.org).orElse(null);
        if (org == null || !org.isTopLevel() || org.npc || org.adminKingdom) return Outcome.refuse(GuildReasons.NOT_A_KINGDOM);
        if (!ctx.knobs.seasonEnabled || !ctx.state.season.running) return Outcome.refuse(GuildReasons.NO_SEASON);
        if (share <= 0) return Outcome.refuse(GuildReasons.BAD_SHARE);
        if (slots < 1 || slots > ctx.knobs.guildMaxSlots) return Outcome.refuse(GuildReasons.BAD_SLOTS);
        if (termHours < 1 || termHours > ctx.knobs.guildMaxTermHours) return Outcome.refuse(GuildReasons.BAD_TERM);
        if (total() > ctx.knobs.guildMaxContractMarks) return Outcome.refuse(GuildReasons.TOO_MUCH);
        if (share > ctx.knobs.guildMaxEarnPerDayMarks) return Outcome.refuse(GuildReasons.SHARE_TOO_BIG);
        if (ctx.state.guild.openBy(this.org) >= ctx.knobs.guildMaxOpenContractsPerKingdom) return Outcome.refuse(GuildReasons.TOO_MANY);
        if (!ctx.canPay(this.org, total())) return Outcome.refuse(GuildReasons.SHORT);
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
        c.kind = HireContract.Kind.OUTPOST;
        c.postedBy = by;
        c.kingdom = org;
        c.share = share;
        c.slots = slots;
        c.total = total;
        c.escrow = total;
        c.postedAtSiege = siege;
        c.expiresAtSiege = siege + Durations.hours(termHours);
        book.contracts.add(c);
        book.posted += total;
        book.touched();
        return List.of(new GuildEvents.OutpostContractPosted(ctx.now, c.id, org, by, total, slots, share));
    }
}
