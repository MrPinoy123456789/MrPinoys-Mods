package charter.mc.book;

import charter.api.Coin;
import charter.grant.Power;
import charter.grant.ScopeNeed;
import charter.grant.Who;
import charter.guild.Assignment;
import charter.guild.Guild;
import charter.guild.HireContract;
import charter.guild.actions.AcceptContract;
import charter.guild.actions.CancelContract;
import charter.guild.actions.PostContract;
import charter.guild.actions.PostOutpostContract;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.cmd.Chat;
import charter.org.MemberRecord;
import charter.siege.WarBook;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The contract board of the Mercenary Guild, opened from a board block in the hall. Everyone sees what is posted;
 * mercenaries sign, and those who hold the kingdom's spend right post and cancel. Every page rebuilds from live state and
 * every press goes back through the rules, so a stale screen can do nothing wrong.
 */
public final class GuildPages {

    private static final int ROW_NAME = 10;

    /** A contract's button: the kingdom and the pay for each mercenary, cut to fit. */
    public static String rowLabel(HireContract c) {
        return BookDialogs.clip(Text.get("book.guild.row", "org", BookDialogs.clip(rt().describe.org(c.kingdom), ROW_NAME), "share", Coin.words(c.share)), BookScreen.MAX_LABEL);
    }

    private GuildPages() {
    }

    private static CharterRuntime rt() {
        return CharterServer.runtime();
    }

    private static PlayerId me(ServerPlayer player) {
        return new PlayerId(player.getUUID());
    }

    private static OrgId kingdom(ServerPlayer player) {
        return rt().state.membership(me(player)).map(MemberRecord::org).map(rt().state::root).orElse(null);
    }

    /** Whether this player holds the spend right over their kingdom, so posting and cancelling are worth offering. */
    private static boolean mayCommit(ServerPlayer player, OrgId kingdom) {
        if (kingdom == null) return false;
        CharterRuntime rt = rt();
        return new charter.grant.AuthorityResolver(rt.state, rt.clock.now())
                .resolve(new Who.AsPlayer(me(player)), kingdom, Power.SPEND, ScopeNeed.NONE, false).ok();
    }

    /** The kingdoms this one has declared war on, each once. */
    private static Set<OrgId> wars(OrgId kingdom) {
        Set<OrgId> out = new LinkedHashSet<>();
        for (WarBook.Goal goal : rt().state.wars.goals) {
            if (goal.attacker.equals(kingdom)) out.add(goal.defender);
        }
        return out;
    }

    /** The form's choice that means an outpost contract instead of a war. */
    static final String OUTPOSTS = "outposts";

    /** Whether outpost contracts can be posted now: a season is running. */
    private static boolean seasonOn() {
        CharterRuntime rt = rt();
        return rt.knobs.seasonEnabled && rt.state.season.running;
    }

    /** "Ashfall hires against Brinewatch." or "Ashfall hires for the outposts." */
    private static String whatFor(CharterRuntime rt, HireContract c) {
        if (c.outposts()) return Text.get("book.guild.contract_outposts", "org", rt.describe.org(c.kingdom));
        return Text.get("book.guild.contract_line", "org", rt.describe.org(c.kingdom), "target", rt.describe.org(c.target));
    }

    private static String endsIn(CharterRuntime rt, HireContract c) {
        return Text.get(c.outposts() ? "book.guild.contract_time_season" : "book.guild.contract_time",
                "time", Chat.duration(Math.max(0, c.expiresAtSiege - rt.state.siegeClock.now())));
    }

    /** " Honour: 3." for a mercenary's status line, or nothing while the Guild is shut and they have none. */
    public static String honourLine(PlayerId player) {
        CharterRuntime rt = rt();
        long honour = rt.state.knownPlayer(player).map(p -> p.honour).orElse(0L);
        if (honour == 0 && !rt.knobs.guildEnabled) return "";
        return " " + Text.get("book.guild.honour", "n", honour);
    }

    // ---- the board ----

    public static void board(ServerPlayer player, String notice) {
        if (!CharterServer.running()) return;
        CharterRuntime rt = rt();
        if (!rt.knobs.guildEnabled) {
            BookDialogs.show(player, BookDialogs.notice(Text.get("book.guild.title"), List.of(BookDialogs.text(Text.get("book.guild.shut"))), BookDialogs.close()));
            return;
        }
        PlayerId id = me(player);
        OrgId kingdom = kingdom(player);
        // Everyone sees what is posted, full or cancelled too; the contract's own page says what this player may do.
        List<HireContract> shown = rt.state.guild.contracts.stream().filter(c -> !c.closed).toList();
        List<BookButton> buttons = new ArrayList<>();
        HireContract working = Guild.working(rt.state, id);
        if (working != null) buttons.add(BookDialogs.act(player, Text.get("book.guild.mine"), null, GuildPages::mine).icon(BookIcons.STAND));
        for (HireContract c : shown) {
            long contract = c.id;
            buttons.add(BookDialogs.act(player, rowLabel(c), null, p -> contract(p, contract, null)).icon(BookIcons.WAR));
        }
        if (mayCommit(player, kingdom) && (!wars(kingdom).isEmpty() || seasonOn())) {
            buttons.add(BookDialogs.act(player, Text.get("book.guild.post"), null, p -> postForm(p, null)).icon(BookIcons.LEADER));
        }
        buttons.add(BookDialogs.act(player, Text.get("book.guild.how"), null, GuildPages::rules).icon(BookIcons.WORDS));
        List<Component> body = new ArrayList<>();
        String line = Text.get(shown.isEmpty() ? "book.guild.empty" : "book.guild.intro");
        if (Guild.mercenary(rt.state, id)) line += honourLine(id);
        body.add(BookDialogs.text(line));
        BookDialogs.show(player, BookDialogs.list(Text.get("book.guild.title"), BookDialogs.withNotice(notice, body), buttons, BookDialogs.close()));
    }

    private static void rules(ServerPlayer player) {
        CharterRuntime rt = rt();
        BookDialogs.show(player, BookDialogs.notice(Text.get("book.guild.how"), List.of(
                BookDialogs.text(Text.get("book.guild.rules_pay", "percent", rt.knobs.guildKillSharePercent, "minutes", rt.knobs.guildKillCooldownMinutes)),
                BookDialogs.text(Text.get("book.guild.rules_who", "hours", rt.knobs.guildMinMercHours)),
                BookDialogs.text(Text.get("book.guild.rules_lord", "days", rt.knobs.guildFormerMemberDays)),
                BookDialogs.text(Text.get("book.guild.rules_outposts", "percent", rt.knobs.guildOutpostCapSharePercent))),
                BookDialogs.back(player, p -> board(p, null))));
    }

    // ---- one contract ----

    private static List<Component> describe(CharterRuntime rt, HireContract c) {
        return List.of(
                BookDialogs.text(whatFor(rt, c)),
                BookDialogs.text(Text.get("book.guild.contract_pay", "share", Coin.words(c.share), "signed", c.assignments.size(), "slots", c.slots)),
                BookDialogs.text(endsIn(rt, c)));
    }

    /** What a contract is, then the one thing this player may do with it. */
    static void contract(ServerPlayer player, long id, String notice) {
        CharterRuntime rt = rt();
        HireContract c = rt.state.guild.contract(id).filter(x -> !x.closed).orElse(null);
        if (c == null) {
            board(player, BookRouter.refusal(charter.guild.GuildReasons.NO_CONTRACT));
            return;
        }
        List<Component> body = BookDialogs.withNotice(notice, describe(rt, c));
        BookButton back = BookDialogs.back(player, p -> board(p, null));
        OrgId kingdom = kingdom(player);
        if (c.kingdom.equals(kingdom) && mayCommit(player, kingdom) && !c.cancelled) {
            BookDialogs.show(player, BookDialogs.confirm(Text.get("book.guild.title"), body, BookDialogs.act(player, Text.get("book.guild.cancel"), null, p -> {
                OrgId k = kingdom(p);
                if (k == null) board(p, null);
                else BookRouter.run(p, new CancelContract(k, id), line -> board(p, BookResult.of(line, Text.get("book.guild.cancelled"))));
            }).icon(BookIcons.NO), back));
            return;
        }
        if (Guild.mercenary(rt.state, me(player)) && c.accepting()) {
            BookDialogs.show(player, BookDialogs.confirm(Text.get("book.guild.title"), body, BookDialogs.act(player, Text.get("book.guild.accept"), null,
                    p -> BookRouter.run(p, new AcceptContract(me(p), id), line -> board(p, BookResult.of(line, Text.get("book.guild.accepted"))))).icon(BookIcons.YES), back));
            return;
        }
        BookDialogs.show(player, BookDialogs.notice(Text.get("book.guild.title"), body, back));
    }

    /** The contract the mercenary is working: who for, what is paid so far, what is left. */
    private static void mine(ServerPlayer player) {
        CharterRuntime rt = rt();
        HireContract c = Guild.working(rt.state, me(player));
        Assignment a = c == null ? null : c.assignment(me(player)).orElse(null);
        if (a == null) {
            board(player, null);
            return;
        }
        BookDialogs.show(player, BookDialogs.notice(Text.get("book.guild.mine"), List.of(
                BookDialogs.text(whatFor(rt, c)),
                BookDialogs.text(Text.get("book.guild.mine_paid", "paid", Coin.words(a.paid + a.owed), "share", Coin.words(c.share))),
                BookDialogs.text(endsIn(rt, c))),
                BookDialogs.back(player, p -> board(p, null))));
    }

    // ---- posting ----

    private static void postForm(ServerPlayer player, String notice) {
        CharterRuntime rt = rt();
        OrgId kingdom = kingdom(player);
        if (kingdom == null || (wars(kingdom).isEmpty() && !seasonOn())) {
            board(player, null);
            return;
        }
        List<String> ids = new ArrayList<>();
        List<String> shown = new ArrayList<>();
        if (seasonOn()) {
            ids.add(OUTPOSTS);
            shown.add(Text.get("book.guild.form_outposts"));
        }
        for (OrgId target : wars(kingdom)) {
            ids.add(target.toString());
            shown.add(rt.describe.org(target));
        }
        // Whole Sovereigns, and never a slider of one value, which a dialog cannot draw.
        int maxShare = (int) Math.max(2, Math.min(rt.knobs.guildMaxEarnPerDayMarks, rt.knobs.guildMaxContractMarks) / Coin.MARKS_PER_SOVEREIGN);
        List<BookInput> inputs = List.of(
                BookDialogs.choice("target", Text.get("book.guild.form_target"), ids, shown),
                new BookInput.Slider("share", Text.get("book.guild.form_share"), 1, maxShare, 1, 1),
                new BookInput.Slider("slots", Text.get("book.guild.form_slots"), 1, Math.max(2, rt.knobs.guildMaxSlots), 1, 1),
                new BookInput.Slider("hours", Text.get("book.guild.form_hours"), 1, Math.max(2, rt.knobs.guildMaxTermHours), 1, 24));
        String treasury = charter.mc.Treasury.balance(rt, kingdom);
        BookDialogs.show(player, BookDialogs.form(Text.get("book.guild.post"),
                BookDialogs.withNotice(notice, List.of(BookDialogs.text(Text.get("book.guild.form_intro", "treasury", treasury == null ? "0" : treasury)))), inputs,
                BookDialogs.submit(player, Text.get("book.guild.form_next"), null, inputs, form -> postConfirm(form.player(), form.raw())),
                BookDialogs.back(player, p -> board(p, null))));
    }

    /** The form said what; this says what it costs, and asks. Nothing is charged before the second press. */
    private static void postConfirm(ServerPlayer player, String raw) {
        CharterRuntime rt = rt();
        OrgId kingdom = kingdom(player);
        var values = FormValues.split(raw, 4).orElse(null);
        boolean outposts = values != null && OUTPOSTS.equals(values.get(0));
        OrgId target = values == null || outposts ? null : parseOrg(values.get(0));
        var share = values == null ? java.util.OptionalInt.empty() : FormValues.integer(values.get(1));
        var slots = values == null ? java.util.OptionalInt.empty() : FormValues.integer(values.get(2));
        var hours = values == null ? java.util.OptionalInt.empty() : FormValues.integer(values.get(3));
        if (kingdom == null || (target == null && !outposts) || share.isEmpty() || slots.isEmpty() || hours.isEmpty()) {
            postForm(player, Text.get("book.guild.form_bad"));
            return;
        }
        long marks = Coin.marks(share.getAsInt());
        int n = slots.getAsInt();
        int h = hours.getAsInt();
        charter.engine.Action post;
        long total;
        String line;
        if (outposts) {
            PostOutpostContract o = new PostOutpostContract(kingdom, me(player), marks, n, h);
            post = o;
            total = o.total();
            line = Text.get("book.guild.confirm_outposts", "slots", n, "share", Coin.words(marks), "hours", h);
        } else {
            PostContract w = new PostContract(kingdom, me(player), target, marks, n, h);
            post = w;
            total = w.total();
            line = Text.get("book.guild.confirm_line", "slots", n, "share", Coin.words(marks), "target", rt.describe.org(target), "hours", h);
        }
        BookButton yes = BookDialogs.act(player, Text.get("book.guild.post_yes"), null,
                p -> BookRouter.run(p, post, done -> board(p, BookResult.of(done, Text.get("book.guild.posted"))))).icon(BookIcons.YES);
        BookDialogs.show(player, BookDialogs.confirm(Text.get("book.guild.post"), List.of(
                BookDialogs.text(line),
                BookDialogs.text(Text.get("book.guild.confirm_cost", "total", Coin.words(total)))),
                yes, BookDialogs.back(player, p -> postForm(p, null))));
    }

    private static OrgId parseOrg(String text) {
        return rt().state.orgs().stream().map(o -> o.id).filter(id -> id.toString().equals(text)).findFirst().orElse(null);
    }
}
