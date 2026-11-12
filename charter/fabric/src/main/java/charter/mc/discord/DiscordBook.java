package charter.mc.discord;

import charter.api.Coin;
import charter.engine.ActionEngine;
import charter.gov.PowerGroup;
import charter.gov.Standing;
import charter.mc.book.StandingText;
import charter.grant.AuthorityResolver;
import charter.grant.GrantScope;
import charter.grant.Holder;
import charter.grant.Power;
import charter.grant.ScopeNeed;
import charter.grant.Who;
import charter.grant.actions.GrantPower;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.ActAs;
import charter.mc.Describe;
import charter.mc.Text;
import charter.mc.book.LeaderPages;
import charter.org.Invite;
import charter.org.MemberRecord;
import charter.org.Ranks;
import charter.org.actions.AcceptInvite;
import charter.org.actions.Expel;
import charter.org.actions.GiveRank;
import charter.org.actions.InviteMember;
import charter.state.CharterState;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * The Charter book's player pages on Discord: the player card ({@code /me}), the inbox ({@code /inbox}) and the
 * members desk ({@code /members}). Everything runs as the linked player through the same core actions as the book,
 * by their id, so they need not be online. What is shown follows the same power checks as the book; the engine checks
 * again when an action runs. Runs on the server thread.
 *
 * <p>Ids: {@code cb:} then the verb and its arguments. Only ids and choices come from Discord; who acts is always the
 * clicker's linked player.
 */
public final class DiscordBook {

    public static final String PREFIX = "cb:";
    public static final String INVITE_MODAL = "cb:invite";
    public static final String HANDBOOK = "https://kof-guide.pages.dev/handbook/";
    static final int PAGE = 15;
    /** Rows the inbox gives invites and leave requests; the fifth is Answer requests and Back. */
    static final int INBOX_ROWS = 4;

    private final CharterState state;
    private final ActionEngine engine;
    private final Describe describe;
    private final Function<OrgId, String> chronicle;
    private final Predicate<Power> doesNothing;

    /**
     * @param chronicle   the newest Chronicle page for a kingdom (null for the realm), or null when there is none
     * @param doesNothing powers that do nothing on this server, so they are never offered
     */
    public DiscordBook(CharterState state, ActionEngine engine, Describe describe, Function<OrgId, String> chronicle,
                       Predicate<Power> doesNothing) {
        this.state = state;
        this.engine = engine;
        this.describe = describe;
        this.chronicle = chronicle;
        this.doesNothing = doesNothing;
    }

    // ---- /me ----

    public JsonObject me(PlayerId me) {
        var m = DiscordUi.msg().bold(describe.player(me));
        Optional<OrgId> kingdom = kingdomOf(me);
        String race = state.raceOf(me).flatMap(state::org).map(o -> o.raceLabel()).orElse(Text.get("discord.book.none"));
        m.line(Text.get("discord.book.me.race", "race", race));
        m.line(Text.get("discord.book.me.kingdom", "kingdom", kingdom.map(describe::org).orElse(Text.get("discord.book.none"))));
        state.ranks.shown(state, me).ifPresent(r -> m.line(Text.get("discord.book.me.rank", "rank", r.name())));
        long marks = state.payment.balanceOfPlayer(me.value());
        m.line(Text.get("discord.book.me.coin", "amount", Coin.words(marks)));
        state.payment.valorOfPlayer(me.value()).ifPresent(v -> m.line(Text.get("discord.book.me.valor", "amount", v)));
        kingdom.ifPresent(k -> state.payment.renownOf(k.toString())
                .ifPresent(r -> m.line(Text.get("discord.book.me.renown", "kingdom", describe.org(k), "amount", r))));
        m.button(DiscordUi.PRIMARY, Text.get("book.stand.title"), "cb:stand");
        m.button(DiscordUi.SECONDARY, Text.get("discord.book.chronicle"), "cb:chron");
        m.button(DiscordUi.SECONDARY, Text.get("discord.book.inbox"), "cb:inbox");
        if (manages(me).isPresent()) m.button(DiscordUi.SECONDARY, Text.get("discord.book.members"), "cb:mem:0");
        if (kingdom.isPresent() && !isLord(me, kingdom.get())) {
            if (state.leaveRequestOf(me).isPresent()) m.line(Text.get("book.leave.asked_line"));
            else m.button(DiscordUi.SECONDARY, Text.get("book.leave.ask"), "cb:leave?");
        }
        return m.build();
    }

    /** Where I stand: what this player may do, who decides the rest, and the handbook. */
    public JsonObject stand(PlayerId me) {
        var m = DiscordUi.msg().bold(Text.get("book.stand.title"));
        Optional<Standing.View> found = Standing.of(state, engine, me, engine.now());
        if (found.isEmpty()) {
            m.line(Text.get("discord.book.stand.none"));
        } else {
            Standing.View v = found.get();
            List<String> may = StandingText.joined(v.rights().stream().filter(l -> l.group() != PowerGroup.CHARTER).toList());
            List<String> decides = StandingText.joined(v.freedoms().stream().filter(l -> l.group() != PowerGroup.CHARTER).toList());
            m.line("").bold(Text.get("book.stand.may"));
            for (String l : may.isEmpty() ? List.of(Text.get("book.rights.none")) : may.subList(0, Math.min(12, may.size()))) m.line(l);
            m.line("").bold(Text.get("book.stand.decides"));
            for (String l : decides.isEmpty() ? List.of(Text.get("book.freedoms.none")) : decides.subList(0, Math.min(12, decides.size()))) m.line(l);
        }
        m.link(Text.get("discord.book.handbook"), HANDBOOK);
        return m.button(DiscordUi.SECONDARY, Text.get("discord.button.back"), "cb:me").build();
    }

    public JsonObject chronicle(PlayerId me) {
        OrgId kingdom = kingdomOf(me).orElse(null);
        String page = chronicle.apply(kingdom);
        var m = DiscordUi.msg().bold(Text.get(kingdom == null ? "discord.book.chronicle_realm" : "discord.book.chronicle_of",
                "kingdom", kingdom == null ? "" : describe.org(kingdom)));
        m.line(page == null || page.isBlank() ? Text.get("discord.book.chronicle_empty") : page);
        return m.button(DiscordUi.SECONDARY, Text.get("discord.button.back"), "cb:me").build();
    }

    // ---- /inbox ----

    public JsonObject inbox(PlayerId me, String notice) {
        var m = DiscordUi.msg();
        if (notice != null) m.line(notice).line("");
        List<Invite> mine = invitesOf(me);
        JoinDesk desk = new JoinDesk(state, engine, describe);
        int requests = desk.answerable(me).size();
        boolean waiting = !mine.isEmpty() || requests > 0;
        Optional<OrgId> kingdom = kingdomOf(me);
        List<charter.org.LeaveRequest> leaving = kingdom.isPresent() && isLord(me, kingdom.get())
                ? state.leaveRequests().stream().filter(r -> r.kingdom().equals(kingdom.get())).toList() : List.of();
        // Five rows at most: the last holds Answer requests and Back, so invites and leave requests share four.
        int leaveRows = Math.min(2, leaving.size());
        int inviteRows = Math.min(INBOX_ROWS - leaveRows, mine.size());
        for (Invite inv : mine.subList(0, inviteRows)) {
            m.line(Text.get("discord.book.inbox.invite", "kingdom", describe.org(inv.org())));
            m.row().button(DiscordUi.SUCCESS, Text.get("discord.book.inbox.accept", "kingdom", describe.org(inv.org())),
                    "cb:acc:" + inv.org().value());
            m.button(DiscordUi.SECONDARY, Text.get("discord.book.inbox.decline"), "cb:dec:" + inv.org().value());
        }
        if (mine.size() > inviteRows) m.line(Text.get("discord.requests.more", "count", mine.size() - inviteRows));
        if (!leaving.isEmpty()) {
            for (charter.org.LeaveRequest r : leaving.subList(0, leaveRows)) {
                String name = describe.player(r.player());
                m.line(Text.get("book.leave.answer_body", "player", name));
                m.row().button(DiscordUi.DANGER, Text.get("book.leave.release", "player", name), "cb:lrel:" + r.player().value());
                m.button(DiscordUi.SECONDARY, Text.get("book.leave.keep", "player", name), "cb:lkeep:" + r.player().value());
            }
            if (leaving.size() > leaveRows) m.line(Text.get("discord.requests.more", "count", leaving.size() - leaveRows));
            waiting = true;
        }
        if (requests > 0) m.line(Text.get("discord.book.inbox.requests", "count", requests));
        if (!waiting) m.line(Text.get("discord.book.inbox.empty"));
        m.row();
        if (requests > 0) m.button(DiscordUi.PRIMARY, Text.get("discord.book.inbox.answer"), DiscordMessages.LIST);
        m.button(DiscordUi.SECONDARY, Text.get("discord.button.back"), "cb:me");
        return m.build();
    }

    public JsonObject accept(PlayerId me, OrgId org) {
        String refused = ActAs.run(state, engine, describe, me, new AcceptInvite(me, org));
        return inbox(me, refused != null ? refused : Text.get("discord.book.inbox.joined", "kingdom", describe.org(org)));
    }

    /** A Lord answers a request to leave: Release or Keep, as the book's Needs page does. */
    public JsonObject answerLeave(PlayerId me, PlayerId asker, boolean release) {
        Optional<charter.org.LeaveRequest> request = state.leaveRequestOf(asker);
        if (request.isEmpty()) return inbox(me, Text.get("book.leave.answer_gone"));
        String name = describe.player(asker);
        ActAs.Ran ran = ActAs.runDetailed(state, engine, describe, me, new charter.org.actions.AnswerLeave(request.get().kingdom(), asker, release));
        if (ran.line() != null) return inbox(me, ran.line());
        return inbox(me, Text.get(release ? "book.leave.released" : "book.leave.kept", "player", name));
    }

    public JsonObject askLeave(PlayerId me) {
        String kingdom = kingdomOf(me).map(describe::org).orElse("");
        return DiscordUi.msg().line(Text.get("book.leave.ask_confirm", "org", kingdom))
                .button(DiscordUi.DANGER, Text.get("book.leave.ask_yes"), "cb:leave")
                .button(DiscordUi.SECONDARY, Text.get("discord.button.back"), "cb:me").build();
    }

    public JsonObject leave(PlayerId me) {
        String refused = ActAs.run(state, engine, describe, me, new charter.org.actions.AskToLeave(me));
        var card = me(me);
        if (refused == null) return card;
        return DiscordUi.msg().line(refused).line("").line(card.get("content").getAsString()).build();
    }

    public JsonObject decline(PlayerId me, OrgId org) {
        String refused = ActAs.run(state, engine, describe, me, new charter.org.actions.DeclineInvite(me, org));
        return inbox(me, refused != null ? refused : Text.get("discord.book.inbox.declined", "kingdom", describe.org(org)));
    }

    // ---- /members ----

    /** The faction this player looks after on the desk: their own, when they may take members in or manage ranks. */
    public Optional<OrgId> manages(PlayerId me) {
        Optional<OrgId> org = state.membership(me).map(MemberRecord::org);
        if (org.isEmpty()) return Optional.empty();
        if (holds(me, org.get(), Power.MANAGE_MEMBERS) || holds(me, rootOf(org.get()), Power.MANAGE_RANKS) || isLord(me, org.get())) {
            return org;
        }
        return Optional.empty();
    }

    private boolean isLord(PlayerId me, OrgId org) {
        return charter.org.Release.lordOf(state, org, me);
    }

    public JsonObject members(PlayerId me, int page, String notice) {
        Optional<OrgId> org = manages(me);
        if (org.isEmpty()) return DiscordMessages.text(Text.get("discord.book.members.not_yours"));
        List<MemberRecord> all = new ArrayList<>(state.members(org.get()));
        all.sort(Comparator.comparing((MemberRecord r) -> describe.player(r.player()).toLowerCase(Locale.ROOT)));
        int pages = Math.max(1, (all.size() + PAGE - 1) / PAGE);
        int p = Math.max(0, Math.min(page, pages - 1));
        List<MemberRecord> shown = all.subList(p * PAGE, Math.min(all.size(), (p + 1) * PAGE));
        var m = DiscordUi.msg();
        if (notice != null) m.line(notice).line("");
        m.bold(Text.get("discord.book.members.title", "kingdom", describe.org(org.get()), "count", all.size()));
        long now = engine.now();
        List<DiscordUi.Option> options = new ArrayList<>();
        for (MemberRecord r : shown) {
            String name = describe.player(r.player());
            String rank = state.ranks.shown(state, r.player()).map(Ranks.Rank::name).orElse("");
            String seen = seen(r.player(), now);
            m.line(Text.get("discord.book.members.line", "player", name, "rank", rank, "seen", seen));
            options.add(new DiscordUi.Option(name, r.player().value().toString(), rank + ", " + seen));
        }
        m.select("cb:pick", Text.get("discord.book.members.pick"), options);
        if (holds(me, org.get(), Power.MANAGE_MEMBERS)) m.button(DiscordUi.SUCCESS, Text.get("discord.book.members.invite"), "cb:m:invite");
        if (p > 0) m.button(DiscordUi.SECONDARY, Text.get("discord.book.prev"), "cb:mem:" + (p - 1));
        if (p < pages - 1) m.button(DiscordUi.SECONDARY, Text.get("discord.book.next"), "cb:mem:" + (p + 1));
        m.row().button(DiscordUi.SECONDARY, Text.get("discord.button.back"), "cb:me");
        return m.build();
    }

    /** One member, with what this player may do to them. */
    public JsonObject member(PlayerId me, PlayerId who, String notice) {
        Optional<OrgId> org = manages(me);
        if (org.isEmpty()) return DiscordMessages.text(Text.get("discord.book.members.not_yours"));
        if (!state.isMember(who, org.get())) return members(me, 0, Text.get("discord.book.members.gone", "player", describe.player(who)));
        OrgId kingdom = rootOf(org.get());
        var m = DiscordUi.msg();
        if (notice != null) m.line(notice).line("");
        m.bold(describe.player(who));
        m.line(Text.get("discord.book.me.rank", "rank", state.ranks.shown(state, who).map(Ranks.Rank::name).orElse("")));
        m.line(Text.get("discord.book.members.seen", "seen", seen(who, engine.now())));
        if (holds(me, kingdom, Power.MANAGE_RANKS) && !who.equals(me)) {
            List<DiscordUi.Option> ranks = new ArrayList<>();
            for (Ranks.Rank r : state.ranks.ladder(kingdom)) {
                if (r.id().equals(Ranks.TOP)) continue;
                ranks.add(new DiscordUi.Option(r.name(), r.id(), null));
            }
            m.select("cb:rank:" + who.value(), Text.get("discord.book.members.set_rank"), ranks);
        }
        List<DiscordUi.Option> powers = new ArrayList<>();
        AuthorityResolver authority = new AuthorityResolver(state, engine.now());
        for (LeaderPages.Group g : LeaderPages.GROUPS) {
            for (Power power : g.powers()) {
                if (doesNothing.test(power)) continue;
                if (authority.resolve(new Who.AsPlayer(me), org.get(), power, ScopeNeed.NONE, true).ok()) {
                    powers.add(new DiscordUi.Option(Describe.power(power), power.name(), null));
                }
            }
        }
        if (!who.equals(me)) m.select("cb:grant:" + who.value(), Text.get("discord.book.members.grant"), powers);
        if (!who.equals(me) && (isLord(me, org.get()) || holds(me, org.get(), Power.MANAGE_MEMBERS))) {
            m.button(DiscordUi.DANGER, Text.get("discord.book.members.release"), "cb:rel?:" + who.value());
        }
        m.button(DiscordUi.SECONDARY, Text.get("discord.button.back"), "cb:mem:0");
        return m.build();
    }

    public JsonObject askRelease(PlayerId me, PlayerId who) {
        return DiscordUi.msg().line(Text.get("discord.book.members.release_ask", "player", describe.player(who)))
                .button(DiscordUi.DANGER, Text.get("discord.book.members.release_yes"), "cb:rel:" + who.value())
                .button(DiscordUi.SECONDARY, Text.get("discord.button.back"), "cb:who:" + who.value()).build();
    }

    public JsonObject release(PlayerId me, PlayerId who) {
        Optional<OrgId> org = manages(me);
        if (org.isEmpty()) return DiscordMessages.text(Text.get("discord.book.members.not_yours"));
        OrgId theirs = state.membership(who).map(MemberRecord::org).orElse(org.get());
        ActAs.Ran ran = ActAs.runDetailed(state, engine, describe, me, new Expel(theirs, who));
        if (ran.proposed()) return members(me, 0, ran.line());
        if (ran.line() != null) return member(me, who, ran.line());
        return members(me, 0, Text.get("discord.book.members.released", "player", describe.player(who)));
    }

    public JsonObject setRank(PlayerId me, PlayerId who, String rankId) {
        Optional<OrgId> org = manages(me);
        if (org.isEmpty()) return DiscordMessages.text(Text.get("discord.book.members.not_yours"));
        OrgId kingdom = rootOf(org.get());
        String refused = ActAs.run(state, engine, describe, me, new GiveRank(kingdom, who, rankId));
        String name = state.ranks.rank(kingdom, rankId).map(Ranks.Rank::name).orElse(rankId);
        return member(me, who, refused != null ? refused : Text.get("discord.book.members.ranked", "player", describe.player(who), "rank", name));
    }

    public JsonObject grant(PlayerId me, PlayerId who, String powerName) {
        Optional<OrgId> org = manages(me);
        if (org.isEmpty()) return DiscordMessages.text(Text.get("discord.book.members.not_yours"));
        Power power;
        try {
            power = Power.valueOf(powerName);
        } catch (IllegalArgumentException bad) {
            return member(me, who, Text.get("discord.unknown"));
        }
        String refused = ActAs.run(state, engine, describe, me,
                new GrantPower(org.get(), power, new Holder.OfPlayer(who), GrantScope.ANY, false, 0));
        return member(me, who, refused != null ? refused
                : Text.get("grant.done", "to", describe.player(who), "power", Describe.power(power)));
    }

    /** Invite by name: any player the server knows, online or not. */
    public JsonObject invite(PlayerId me, String typed) {
        Optional<OrgId> org = manages(me);
        if (org.isEmpty()) return DiscordMessages.text(Text.get("discord.book.members.not_yours"));
        Optional<PlayerId> who = named(typed);
        if (who.isEmpty()) return members(me, 0, Text.get("discord.book.members.no_player", "name", typed == null ? "" : typed.strip()));
        String refused = ActAs.run(state, engine, describe, me, new InviteMember(org.get(), who.get()));
        return members(me, 0, refused != null ? refused : Text.get("invite.done", "player", describe.player(who.get()), "org", describe.org(org.get())));
    }

    // ---- reading ----

    /** A known player by name (any case) or UUID. */
    public Optional<PlayerId> named(String typed) {
        if (typed == null || typed.isBlank()) return Optional.empty();
        String s = typed.strip();
        try {
            PlayerId id = new PlayerId(UUID.fromString(s));
            return state.knownPlayer(id).isPresent() ? Optional.of(id) : Optional.empty();
        } catch (IllegalArgumentException notUuid) {
            return state.allPlayers().stream().filter(p -> p.name != null && p.name.equalsIgnoreCase(s)).map(p -> p.id).findFirst();
        }
    }

    List<Invite> invitesOf(PlayerId me) {
        List<Invite> out = new ArrayList<>();
        for (Invite i : state.invites()) if (i.player().equals(me)) out.add(i);
        return out;
    }

    private Optional<OrgId> kingdomOf(PlayerId p) {
        return state.membership(p).map(m -> rootOf(m.org()));
    }

    private OrgId rootOf(OrgId org) {
        return state.root(org);
    }

    boolean holds(PlayerId p, OrgId org, Power power) {
        return new AuthorityResolver(state, engine.now()).resolve(new Who.AsPlayer(p), org, power, ScopeNeed.NONE, false).ok();
    }

    private String seen(PlayerId p, long now) {
        long last = state.knownPlayer(p).map(r -> r.lastSeen).orElse(0L);
        if (last <= 0) return Text.get("discord.book.seen.never");
        long minutes = Math.max(0, (now - last) / 60_000);
        if (minutes < 5) return Text.get("discord.book.seen.now");
        if (minutes < 60) return Text.get("discord.book.seen.minutes", "n", minutes);
        if (minutes < 48 * 60) return Text.get("discord.book.seen.hours", "n", minutes / 60);
        return Text.get("discord.book.seen.days", "n", minutes / (24 * 60));
    }

    // ---- clicks ----

    /** A click, select or modal for the book from this player. */
    public JsonObject click(PlayerId me, String id, JsonObject data) {
        String[] p = id.split(":");
        String verb = p.length > 1 ? p[1] : "";
        try {
            return switch (verb) {
                case "me" -> me(me);
                case "chron" -> chronicle(me);
                case "inbox" -> inbox(me, null);
                case "acc" -> accept(me, org(p[2]));
                case "dec" -> decline(me, org(p[2]));
                case "lrel" -> answerLeave(me, player(p[2]), true);
                case "lkeep" -> answerLeave(me, player(p[2]), false);
                case "leave?" -> askLeave(me);
                case "leave" -> leave(me);
                case "stand" -> stand(me);
                case "mem" -> members(me, Integer.parseInt(p[2]), null);
                case "pick" -> DiscordUi.values(data).isEmpty() ? members(me, 0, null) : member(me, player(DiscordUi.values(data).get(0)), null);
                case "who" -> member(me, player(p[2]), null);
                case "rank" -> DiscordUi.values(data).isEmpty() ? member(me, player(p[2]), null) : setRank(me, player(p[2]), DiscordUi.values(data).get(0));
                case "grant" -> DiscordUi.values(data).isEmpty() ? member(me, player(p[2]), null) : grant(me, player(p[2]), DiscordUi.values(data).get(0));
                case "rel?" -> askRelease(me, player(p[2]));
                case "rel" -> release(me, player(p[2]));
                case "invite" -> invite(me, DiscordUi.field(data, "name"));
                default -> DiscordMessages.text(Text.get("discord.unknown"));
            };
        } catch (RuntimeException bad) {
            return DiscordMessages.text(Text.get("discord.unknown"));
        }
    }

    /** The modal a {@code cb:m:} button opens, built without the game state (it must answer at once). */
    public static JsonObject modal(String id) {
        if ("cb:m:invite".equals(id)) {
            return DiscordUi.modal(INVITE_MODAL, Text.get("discord.book.members.invite"),
                    List.<String[]>of(new String[] {"name", Text.get("discord.book.members.invite_name")}));
        }
        return null;
    }

    private static OrgId org(String s) {
        return new OrgId(UUID.fromString(s));
    }

    private static PlayerId player(String s) {
        return new PlayerId(UUID.fromString(s));
    }
}
