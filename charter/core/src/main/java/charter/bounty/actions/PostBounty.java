package charter.bounty.actions;

import charter.api.Coin;
import charter.bounty.Bounties;
import charter.bounty.Bounty;
import charter.bounty.BountyBook;
import charter.bounty.BountyEvents;
import charter.bounty.BountyReasons;
import charter.engine.Action;
import charter.engine.ActionContext;
import charter.engine.Outcome;
import charter.grant.Power;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.PlayerRecord;
import charter.time.Durations;

import java.util.List;
import java.util.Optional;

/**
 * A player puts {@code marks} on another player's head. The bounty and the posting fee leave the poster's own bank now;
 * the bounty is held in escrow until it is claimed, survived or runs out, and the fee goes to nobody. A player's own act:
 * it uses no organization's power.
 */
public record PostBounty(PlayerId by, PlayerId target, long marks) implements Action {

    @Override
    public OrgId actingFor() {
        return null;
    }

    @Override
    public Optional<Power> power() {
        return Optional.empty();
    }

    /** The bounty plus its fee, which is what leaves the poster's bank. Saturates. */
    public long cost(ActionContext ctx) {
        long fee = Bounties.fee(ctx.knobs, marks);
        return marks > Long.MAX_VALUE - fee ? Long.MAX_VALUE : marks + fee;
    }

    @Override
    public Outcome check(ActionContext ctx) {
        if (!ctx.knobs.bountyEnabled) return Outcome.refuse(BountyReasons.SHUT);
        if (charter.season.WarWeek.restDay(ctx.knobs, ctx.now)) return Outcome.refuse(BountyReasons.REST_DAY);
        PlayerId player = ctx.player();
        if (player == null || !player.equals(by)) return Outcome.refuse(BountyReasons.NOT_YOU);
        // With no provider a charge is waived, so escrow would hold coin nobody paid.
        if (!ctx.hasProvider() || !ctx.state.payment.paysPlayers()) return Outcome.refuse(BountyReasons.NO_COIN);
        if (by.equals(target)) return Outcome.refuse(BountyReasons.SELF);
        PlayerRecord record = ctx.state.knownPlayer(target).orElse(null);
        if (record == null || record.firstSeen <= 0) return Outcome.refuse(BountyReasons.UNKNOWN);
        // No bounties on mercenaries (owner, 2026-11-09): only a kingdom's members can be wanted.
        if (charter.guild.Guild.mercenary(ctx.state, target)) return Outcome.refuse(BountyReasons.MERCENARY);
        if (ctx.now - record.firstSeen < Durations.hours(ctx.knobs.bountyMinKnownHours)) return Outcome.refuse(BountyReasons.TOO_NEW);
        BountyBook book = ctx.state.bounties;
        if (book.on(target).isPresent()) return Outcome.refuse(BountyReasons.TAKEN);
        if (Bounties.coolingLeft(book, ctx.knobs, target, ctx.now) > 0) return Outcome.refuse(BountyReasons.COOLING);
        if (marks < Math.max(1, ctx.knobs.bountyMinMarks)) return Outcome.refuse(BountyReasons.TOO_SMALL);
        long most = Bounties.most(ctx.state, ctx.knobs, target);
        if (marks > most) {
            return Outcome.refuse(most < Math.max(1, ctx.knobs.bountyMinMarks)
                    ? BountyReasons.TOO_BIG.with("They don't have enough coin to carry a bounty.")
                    : BountyReasons.TOO_BIG.with("The most you can post on them is " + Coin.words(most) + "."));
        }
        if (ctx.state.payment.balanceOfPlayer(by.value()) < cost(ctx)) return Outcome.refuse(BountyReasons.SHORT);
        return Outcome.OK;
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        long fee = Bounties.fee(ctx.knobs, marks);
        if (!ctx.state.payment.chargePlayer(by.value(), marks + fee, Bounties.POST_REASON)) {
            throw new IllegalStateException("a bounty of " + marks + " Marks by " + by + " was refused after the check");
        }
        BountyBook book = ctx.state.bounties;
        Bounty b = new Bounty();
        b.id = book.nextId++;
        b.target = target;
        b.poster = by;
        b.marks = marks;
        b.fee = fee;
        b.postedAt = ctx.now;
        book.open.add(b);
        book.posted += marks;
        book.fees += fee;
        book.touched();
        return List.of(new BountyEvents.BountyPosted(ctx.now, b.id, target, by, marks, fee));
    }
}
