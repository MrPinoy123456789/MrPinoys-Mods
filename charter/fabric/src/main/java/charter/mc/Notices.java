package charter.mc;

import charter.gov.GovEvents;
import charter.gov.Vote;
import charter.history.History;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.MemberRecord;
import charter.org.OrgEvents;
import charter.siege.SiegeEvents;
import charter.state.CharterState;
import charter.treasury.TreasuryEvents;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Tells players what happened to them: at once if they are online, else kept in
 * {@link Mail} and read out when they join. Also turns every treasury payout into
 * items owed to the player, so a withdrawal a vote passes while they are away is
 * handed over when they come back.
 *
 * <p>Only events a player would want to hear about are told; the Chronicle and the
 * faction page carry the rest.
 */
public final class Notices {

    /** How the notices reach players. The server's player list in game; a fake in tests. */
    public interface Messenger {
        boolean online(PlayerId player);

        void send(PlayerId player, String text);

        /** Tells a member who may take players in that someone asked to join; in game with a link to the Faction page. */
        default void askedToJoin(PlayerId to, String text) {
            send(to, text);
        }

        /** Hands over whatever {@link Mail} says is owed, if the player is online. */
        void deliver(PlayerId player);

        /** Pays a withdrawal out through the payment provider; false when nothing took it. */
        default boolean payOut(OrgId org, PlayerId to, long marks) {
            return false;
        }

        /** A siege alert (PLAN.md §7.2): by default a plain message; in game also a title and a quiet chime. */
        default void alert(PlayerId player, String text) {
            send(player, text);
        }

        /**
         * A world hint (docs/2026-11-04-world-hints-and-primer-tab.md): one short line on the action bar, for a player
         * who is online. A hint is never mailed; by default it is a plain message.
         */
        default void hint(PlayerId player, String text) {
            send(player, text);
        }
    }

    private final CharterState state;
    private final Mail mail;
    private final Describe describe;
    private final Messenger messenger;

    public Notices(CharterState state, Mail mail, Describe describe, Messenger messenger) {
        this.state = state;
        this.mail = mail;
        this.describe = describe;
        this.messenger = messenger;
    }

    /** Where an outpost's flag stands, in blocks, or the middle of its chunk before the platform is built. */
    private int[] flag(long spot) {
        var book = state.season;
        var s = book.standingOn(spot).orElse(null);
        if (s != null && s.stamped) return new int[]{s.flagX, s.flagZ};
        return book.spot(spot).map(p -> new int[]{p.chunk.x() * 16 + 8, p.chunk.z() * 16 + 8}).orElse(new int[]{0, 0});
    }

    /** A world hint for a player who is online now; nothing happens for one who is away (a hint is never mailed). */
    public void hint(PlayerId player, String text) {
        if (player != null && messenger.online(player)) messenger.hint(player, text);
    }

    /** History listener. */
    public void onEntry(History.Entry entry) {
        HistoryEvent event = entry.event();
        switch (event) {
            case OrgEvents.Invited e -> tell(e.at(), Set.of(e.player()), Text.get("notice.invited", "org", describe.org(e.org())));
            case OrgEvents.Joined e -> {
                Set<PlayerId> everyone = membersExcept(e.org(), e.player());
                String player = describe.player(e.player()), org = describe.org(e.org());
                if (entry.admin()) {
                    // An operator let them in, so the people who decide who joins hear who did it.
                    Set<PlayerId> deciders = admitters(e.org(), e.at());
                    deciders.remove(e.player());
                    everyone.removeAll(deciders);
                    tell(e.at(), deciders, Text.get("notice.joined_by_op", "op", operator(entry), "player", player, "org", org));
                }
                tell(e.at(), everyone, Text.get("notice.joined", "player", player, "org", org));
            }
            case OrgEvents.Asked e -> {
                String text = Text.get("notice.asked", "player", describe.player(e.player()), "org", describe.org(e.org()));
                for (PlayerId member : admitters(e.org(), e.at())) {
                    if (messenger.online(member)) messenger.askedToJoin(member, text);
                    else mail.post(member, e.at(), text);
                }
            }
            case OrgEvents.Admitted e -> tell(e.at(), Set.of(e.player()), Text.get("notice.admitted", "org", describe.org(e.org())));
            case OrgEvents.Rejected e -> tell(e.at(), Set.of(e.player()), Text.get("notice.rejected", "org", describe.org(e.org())));
            case OrgEvents.Expelled e -> tell(e.at(), Set.of(e.player()), Text.get("notice.expelled", "org", describe.org(e.org())));
            case OrgEvents.Activated e -> tell(e.at(), members(e.org()), Text.get("notice.activated", "org", describe.org(e.org())));
            case GovEvents.VoteOpened e -> {
                Set<PlayerId> who = state.vote(e.vote()).map(v -> (Set<PlayerId>) new LinkedHashSet<>(v.electorate)).orElse(members(e.org()));
                who.remove(e.proposer());
                tell(e.at(), who, Text.get("notice.vote_opened", "org", describe.org(e.org()), "about", about(e.vote())));
            }
            case GovEvents.VotePassed e -> tell(e.at(), members(e.org()),
                    Text.get("notice.vote_passed", "org", describe.org(e.org()), "about", about(e.vote())));
            case GovEvents.VoteFailed e -> tell(e.at(), members(e.org()),
                    Text.get("notice.vote_failed", "org", describe.org(e.org()), "about", about(e.vote()), "why", e.why()));
            case GovEvents.VoteRefusedAtExecution e -> tell(e.at(), members(e.org()),
                    Text.get("notice.vote_refused", "org", describe.org(e.org()), "about", about(e.vote())));
            case GovEvents.OfficeFilled e -> tell(e.at(), Set.of(e.holder()),
                    Text.get("notice.office_filled", "office", describe.office(e.office()), "org", describe.org(e.org())));
            case GovEvents.OfficeVacated e -> {
                if (e.formerHolder() != null) tell(e.at(), Set.of(e.formerHolder()),
                        Text.get("notice.office_vacated", "office", describe.office(e.office()), "org", describe.org(e.org())));
            }
            case TreasuryEvents.WithdrawnMarks e -> {
                if (e.to() == null) return;
                boolean paid = messenger.payOut(e.org(), e.to(), e.marks());
                tell(e.at(), Set.of(e.to()), Text.get(paid ? "notice.paid" : "notice.pay_failed", "org", describe.org(e.org()),
                        "amount", charter.api.Coin.words(e.marks())));
            }
            // ---- keep upkeep: to the whole faction, subordinates included, as alerts ----
            case SiegeEvents.WarDeclared e -> {
                String time = charter.mc.cmd.Chat.duration(e.opensAt() - e.siegeAt());
                alert(e.at(), faction(e.defender()), Text.get("notice.war_declared_on_you", "org", describe.org(e.attacker()),
                        "site", describe.core(e.outpost()), "time", time));
                alert(e.at(), faction(e.attacker()), Text.get("notice.war_declared_by_you", "org", describe.org(e.defender()),
                        "site", describe.core(e.outpost()), "time", time));
            }
            case SiegeEvents.WarOpened e -> {
                alert(e.at(), faction(e.defender()), Text.get("notice.war_opened_on_you", "org", describe.org(e.attacker()),
                        "site", describe.core(e.outpost())));
                alert(e.at(), faction(e.attacker()), Text.get("notice.war_opened_by_you", "org", describe.org(e.defender()),
                        "site", describe.core(e.outpost())));
            }
            case SiegeEvents.OutpostCaptured e -> {
                alert(e.at(), faction(e.defender()), Text.get("notice.outpost_lost", "org", describe.org(e.attacker()),
                        "site", describe.core(e.outpost()), "deposit", charter.api.Coin.words(e.depositMarks())));
                alert(e.at(), faction(e.attacker()), Text.get("notice.outpost_taken", "org", describe.org(e.defender()),
                        "site", describe.core(e.outpost()), "deposit", charter.api.Coin.words(e.depositMarks())));
            }
            case SiegeEvents.WarLapsed e -> {
                alert(e.at(), faction(e.defender()), Text.get("notice.war_lapsed", "org", describe.org(e.attacker()),
                        "site", describe.core(e.outpost())));
                alert(e.at(), faction(e.attacker()), Text.get("notice.war_lapsed", "org", describe.org(e.defender()),
                        "site", describe.core(e.outpost())));
            }
            case SiegeEvents.KeepRunningLow e -> alert(e.at(), faction(e.owner()), Text.get("notice.keep_low",
                    "site", describe.core(e.keep()), "days", e.daysLeft()));
            case SiegeEvents.KeepLapsed e -> alert(e.at(), faction(e.owner()), Text.get("notice.keep_lapsed",
                    "site", describe.core(e.keep())));
            case charter.land.LandEvents.Contested e -> alert(e.at(), faction(e.org()), Text.get("notice.contested", "count", e.count()));
            case charter.land.LandEvents.Lapsed e -> alert(e.at(), faction(e.org()), Text.get("notice.lapsed", "count", e.count()));
            // ---- justice (M12): to the prisoner, and to the judge or officer who acted ----
            case charter.contract.ContractEvents.Arrested e -> tell(e.at(), Set.of(e.prisoner()), Text.get("notice.arrested",
                    "officer", describe.player(e.officer()), "org", describe.org(e.faction())));
            case charter.contract.ContractEvents.CustodyLapsed e -> tell(e.at(), Set.of(e.prisoner()), Text.get("notice.custody_lapsed"));
            case charter.contract.ContractEvents.Imposed e -> {
                if (e.basis() != charter.contract.Basis.CUSTODY || !e.subject().isPlayer()) return;
                String terms = charter.mc.justice.JusticeText.terms(e.terms());
                tell(e.at(), Set.of(e.subject().player()), Text.get("notice.sentenced", "org", describe.org(e.imposer().org()), "terms", terms));
                PlayerId judge = judge(entry);
                if (judge != null) tell(e.at(), Set.of(judge), Text.get("notice.sentence_done",
                        "player", describe.player(e.subject().player()), "terms", terms));
            }
            case charter.contract.ContractEvents.FinedMarks e -> tell(e.at(), Set.of(e.prisoner()), Text.get("notice.fined",
                    "org", describe.org(e.to()), "asked", charter.api.Coin.words(e.asked()), "paid", charter.api.Coin.words(e.paid())));
            case charter.contract.ContractEvents.Escaped e -> tell(e.at(), faction(e.faction()), Text.get("notice.escaped",
                    "player", describe.player(e.prisoner())));
            case charter.contract.ContractEvents.Bailed e -> tell(e.at(), Set.of(e.prisoner()), Text.get("notice.bailed", "org", describe.org(e.payer()), "to", describe.org(e.to())));
            case charter.contract.ContractEvents.Released e -> tell(e.at(), Set.of(e.prisoner()), Text.get("notice.released", "org", describe.org(e.by())));
            case charter.contract.ContractEvents.Pardoned e -> tell(e.at(), Set.of(e.prisoner()), Text.get("notice.pardoned", "org", describe.org(e.by())));
            case charter.contract.ContractEvents.PrisonersFreed e -> {
                for (PlayerId freed : e.prisoners()) tell(e.at(), Set.of(freed), Text.get("notice.freed", "site", describe.core(e.keep())));
            }
            // ---- the outpost season: a held outpost's place is no secret to the two sides fighting over it ----
            case charter.season.SeasonEvents.AssaultHurried e -> {
                long minutes = Math.max(0, (e.opensAt() - e.at() + 59_999) / 60_000);
                tell(e.at(), faction(e.attacker()), Text.get("notice.assault_hurried_attacker", "name", e.name(), "minutes", minutes));
                tell(e.at(), faction(e.defender()), Text.get("notice.assault_hurried_defender", "name", e.name(), "minutes", minutes));
            }
            case charter.season.SeasonEvents.OutpostHorned e -> {
                int[] at = flag(e.spot());
                alert(e.at(), faction(e.defender()), Text.get("notice.outpost_horned", "name", e.name(), "attacker", describe.org(e.attacker()),
                        "minutes", Math.max(0, (e.opensAt() - e.at() + 59_999) / 60_000), "x", at[0], "z", at[1]));
                tell(e.at(), faction(e.attacker()), Text.get("notice.outpost_horn_yours", "name", e.name(),
                        "minutes", Math.max(0, (e.opensAt() - e.at() + 59_999) / 60_000)));
            }
            case charter.season.SeasonEvents.GateOpened e -> {
                int[] at = flag(e.spot());
                alert(e.at(), faction(e.attacker()), Text.get("notice.outpost_gate_open", "name", e.name(), "x", at[0], "z", at[1],
                        "minutes", Math.max(0, (e.closesAt() - e.at()) / 60_000)));
                alert(e.at(), faction(e.defender()), Text.get("notice.outpost_gate_open_on_you", "name", e.name(),
                        "attacker", describe.org(e.attacker()), "x", at[0], "z", at[1]));
            }
            case charter.season.SeasonEvents.OutpostTurning e -> {
                if (e.from() == null) return;
                int[] at = flag(e.spot());
                alert(e.at(), faction(e.from()), Text.get("notice.outpost_turning_yours", "name", e.name(), "side", describe.org(e.by()),
                        "x", at[0], "z", at[1]));
            }
            case charter.season.SeasonEvents.OutpostFlagBroken e -> {
                if (e.from() == null) return;
                int[] at = flag(e.spot());
                alert(e.at(), faction(e.from()), Text.get("notice.outpost_flag_broken_yours", "name", e.name(), "side", describe.org(e.by()),
                        "x", at[0], "z", at[1]));
            }
            case charter.season.SeasonEvents.OutpostCaptureFaded e -> tell(e.at(), faction(e.by()),
                    Text.get("notice.outpost_capture_faded", "name", e.name()));
            case charter.season.SeasonEvents.OutpostSnappedBack e -> {
                Set<PlayerId> both = new LinkedHashSet<>(faction(e.holder()));
                both.addAll(faction(e.attacker()));
                tell(e.at(), both, Text.get("notice.outpost_snapped_back", "name", e.name(), "holder", describe.org(e.holder())));
            }
            case charter.season.SeasonEvents.OutpostTaken e -> {
                tell(e.at(), faction(e.by()), Text.get("notice.outpost_taken_by_you", "name", e.name()));
                if (e.from() != null) tell(e.at(), faction(e.from()), Text.get("notice.outpost_taken_from_you", "name", e.name(),
                        "side", describe.org(e.by())));
            }
            // ---- raids: the kingdom hears at once, wherever its members are (offline members find it in their mail) ----
            case charter.raid.RaidEvents.RaidStarted e -> alert(e.at(), faction(e.kingdom()), Text.get("notice.raid_on_you",
                    "raider", describe.player(e.raider()), "kingdom", describe.org(e.kingdom())));
            case charter.raid.RaidEvents.RaidEnded e -> {
                tell(e.at(), faction(e.kingdom()), Text.get(e.escaped() ? "notice.raid_got_away" : "notice.raid_stopped",
                        "raider", describe.player(e.raider()), "how", e.how(), "slots", e.slots(), "coin", charter.api.Coin.words(e.coin())));
                tell(e.at(), Set.of(e.raider()), Text.get(e.escaped() ? "notice.raid_you_got_away" : "notice.raid_you_lost",
                        "kingdom", describe.org(e.kingdom()), "how", e.how(), "writ", charter.api.Coin.words(e.writ())));
            }
            // ---- the Mercenary Guild: to the mercenary, who may be anywhere ----
            case charter.guild.GuildEvents.ContractPaid e -> tell(e.at(), Set.of(e.mercenary()), Text.get("notice.guild_paid",
                    "amount", charter.api.Coin.words(e.marks()), "org", describe.org(e.kingdom()), "result", e.result()));
            case charter.guild.GuildEvents.ContractHonoured e -> tell(e.at(), Set.of(e.mercenary()), Text.get("notice.guild_honoured",
                    "org", describe.org(e.kingdom()), "honour", e.honour()));
            case charter.guild.GuildEvents.ContractForfeited e -> tell(e.at(), Set.of(e.mercenary()), Text.get("notice.guild_forfeited",
                    "org", describe.org(e.kingdom()), "amount", charter.api.Coin.words(e.marks())));
            // ---- the bounty board: to the target, the hunter and the poster, who may be anywhere ----
            case charter.bounty.BountyEvents.BountyPosted e -> tell(e.at(), Set.of(e.target()), Text.get("notice.bounty_on_you",
                    "poster", describe.player(e.poster()), "amount", charter.api.Coin.words(e.marks())));
            case charter.bounty.BountyEvents.BountyClaimed e -> {
                tell(e.at(), Set.of(e.target()), Text.get("notice.bounty_claimed_target",
                        "hunter", describe.player(e.hunter()), "amount", charter.api.Coin.words(e.paid())));
                tell(e.at(), Set.of(e.hunter()), Text.get("notice.bounty_claimed_hunter",
                        "player", describe.player(e.target()), "amount", charter.api.Coin.words(e.paid())));
                if (!e.poster().equals(e.hunter())) tell(e.at(), Set.of(e.poster()), Text.get("notice.bounty_claimed_poster",
                        "hunter", describe.player(e.hunter()), "player", describe.player(e.target()), "amount", charter.api.Coin.words(e.back())));
            }
            case charter.bounty.BountyEvents.BountySurvived e -> {
                tell(e.at(), Set.of(e.target()), Text.get("notice.bounty_survived_target", "amount", charter.api.Coin.words(e.kept())));
                tell(e.at(), Set.of(e.poster()), Text.get("notice.bounty_survived_poster",
                        "player", describe.player(e.target()), "amount", charter.api.Coin.words(e.back())));
            }
            case charter.bounty.BountyEvents.BountyExpired e -> tell(e.at(), Set.of(e.poster()), Text.get("notice.bounty_expired",
                    "player", describe.player(e.target()), "amount", charter.api.Coin.words(e.back())));
            case charter.bounty.BountyEvents.BountyCancelled e -> tell(e.at(), Set.of(e.poster()), Text.get("notice.bounty_cancelled",
                    "player", describe.player(e.target()), "amount", charter.api.Coin.words(e.back())));
            case charter.contract.ContractEvents.Fulfilled e -> state.contracts.get(e.contract()).ifPresent(c -> {
                if (c.basis == charter.contract.Basis.CUSTODY && c.subject.isPlayer()) {
                    tell(e.at(), Set.of(c.subject.player()), Text.get("notice.served"));
                }
            });
            // ---- guests: to the guest, who may be anywhere ----
            case charter.org.GuestEvents.GuestAdded e -> tell(e.at(), Set.of(e.player()), Text.get("notice.guest_added",
                    "role", e.name(), "org", describe.org(e.org()), "term", GuestText.term(e.durationMillis()),
                    "rights", GuestText.rights(state.guests.role(e.org(), e.role()).map(charter.org.Guests.Role::rights).orElse(Set.of()))));
            case charter.org.GuestEvents.GuestRemoved e -> tell(e.at(), Set.of(e.player()), Text.get("notice.guest_removed",
                    "org", describe.org(e.org())));
            case charter.org.GuestEvents.GuestExpired e -> tell(e.at(), Set.of(e.player()), Text.get("notice.guest_expired",
                    "org", describe.org(e.org())));
            default -> {
            }
        }
    }

    /** The player who ran the action behind an entry, or null when it was a vote, an operator or the rules. */
    private static PlayerId judge(History.Entry entry) {
        try {
            return new PlayerId(java.util.UUID.fromString(entry.actor().startsWith("player:") ? entry.actor().substring(7) : entry.actor()));
        } catch (IllegalArgumentException notAPlayer) {
            return null;
        }
    }

    private String about(charter.id.VoteId id) {
        return state.vote(id).map(this::about).orElse(Text.get("motion.unknown"));
    }

    public String about(Vote vote) {
        if (vote.kind == Vote.Kind.ELECTION) return Text.get("motion.election", "office", describe.office(vote.office));
        return describe.action(vote.motion);
    }

    private Set<PlayerId> members(OrgId org) {
        Set<PlayerId> out = new LinkedHashSet<>();
        if (org == null) return out;
        for (MemberRecord m : state.members(org)) out.add(m.player());
        return out;
    }

    /** Every member of the faction an organization belongs to: its top organization and all below it. */
    private Set<PlayerId> faction(OrgId org) {
        Set<PlayerId> out = new LinkedHashSet<>();
        if (org == null || state.org(org).isEmpty()) return out;
        OrgId root = state.root(org);
        out.addAll(members(root));
        for (OrgId below : state.descendants(root)) out.addAll(members(below));
        return out;
    }

    private void alert(long at, Set<PlayerId> players, String text) {
        for (PlayerId player : List.copyOf(players)) {
            if (player == null) continue;
            if (messenger.online(player)) messenger.alert(player, text);
            else mail.post(player, at, text);
        }
    }

    /** The members who may take players in. */
    private Set<PlayerId> admitters(OrgId org, long at) {
        var resolver = new charter.grant.AuthorityResolver(state, at);
        Set<PlayerId> out = members(org);
        out.removeIf(member -> !resolver.resolve(new charter.grant.Who.AsPlayer(member), org,
                charter.grant.Power.MANAGE_MEMBERS, charter.grant.ScopeNeed.NONE, false).ok());
        return out;
    }

    /** The operator's name from an admin entry's actor. */
    private static String operator(History.Entry entry) {
        return entry.actor().substring(entry.actor().indexOf(':') + 1);
    }

    private Set<PlayerId> membersExcept(OrgId org, PlayerId except) {
        Set<PlayerId> out = members(org);
        out.remove(except);
        return out;
    }

    private void tell(long at, Set<PlayerId> players, String text) {
        for (PlayerId player : List.copyOf(players)) {
            if (player == null) continue;
            if (messenger.online(player)) messenger.send(player, text);
            else mail.post(player, at, text);
        }
    }
}
