package charter.mc.duel;

import java.util.UUID;

import static charter.mc.FabricSuite.check;

/** Duel terms as text: cleaning, days, the chat filter's fallback, and what Gord posts. */
public final class DuelTextTest {

    private DuelTextTest() {
    }

    public static void run() {
        cleaning();
        unicode();
        days();
        discordIsInert();
        stakesLines();
        theBody();
        theFilter();
    }

    static void cleaning() {
        check("duel text: colour codes and control characters go", DuelText.clean("\u00a7cred\u0000 \n line").equals("red line"));
        check("duel text: spaces fold and trim", DuelText.clean("  no   kills  ").equals("no kills"));
        String longer = "x".repeat(150);
        check("duel text: capped at 100", DuelText.clean(longer).length() == DuelText.MAX);
        check("duel text: null is no terms", DuelText.clean(null).isEmpty());
    }

    static void unicode() {
        check("clean: line and paragraph separators fold to a space", DuelText.clean("a\u2028b\u2029c").equals("a b c"));
        check("clean: Unicode spaces fold", DuelText.clean("a\u3000b\u00a0c\u2003d").equals("a b c d"));
        check("clean: fillers that draw as nothing go", DuelText.clean("\u3164\u115f\u1160\uffa0\u2800").isEmpty()
                && DuelText.clean("r\u2800u\u3164de").equals("rude"));
        check("clean: format characters go", DuelText.clean("ab\u200dcd\u202e").equals("abcd"));
        check("clean: at most two marks on a letter", DuelText.clean("e\u0301\u0301\u0301\u0301").codePointCount(0,
                DuelText.clean("e\u0301\u0301\u0301\u0301").length()) <= 3);
        check("clean: braces go, so nothing expands as a placeholder", DuelText.clean("{state} {id}").equals("state id"));
        check("clean: double quotes become single", DuelText.clean("say \"sorry\"").equals("say 'sorry'"));
        check("clean: composed form", DuelText.clean("e\u0301").equals("\u00e9"));
    }

    static void days() {
        check("duel days: blank is the default", DuelText.days("") == DuelText.DAYS_DEFAULT);
        check("duel days: 30 reads", DuelText.days("30") == 30);
        check("duel days: blank and 0 are a one off", DuelText.days("") == 0 && DuelText.days(" ") == 0 && DuelText.days("0") == 0 && DuelText.days(null) == 0);
        check("duel days: 31, negatives and words do not", DuelText.days("31") == -1 && DuelText.days("-1") == -1 && DuelText.days("week") == -1);
    }

    static void discordIsInert() {
        String s = DuelText.discord("@everyone @here <@123> <@&456> **bold** [x](http://evil.com) # head -# small > quote `code` ||spoil|| ~~s~~ _i_");
        check("discord: no bare @everyone", !s.contains("@everyone") && !s.contains("@here"));
        check("discord: no mention form survives", !s.contains("<@1") && !s.contains("<@&") && s.contains("\\<@\u200b"));
        check("discord: markdown is escaped", s.contains("\\*\\*bold\\*\\*") && s.contains("\\`code\\`") && s.contains("\\|\\|spoil\\|\\|")
                && s.contains("\\~\\~s\\~\\~") && s.contains("\\_i\\_"));
        check("discord: masked links are broken", !s.contains("](") && s.contains("\\["));
        check("discord: headings, small text and quotes are escaped", s.contains("\\# head") && s.contains("\\-\\# small") && s.contains("\\> quote"));
        check("discord: links lose their dots", !DuelText.discord("go to www.example.com now").contains("example.com")
                && !DuelText.discord("evil.gg").contains("evil.gg") && !DuelText.discord("https://x.io/a").contains("://"));
        check("discord: plain words are kept", DuelText.discord("no kills on Everdelle").equals("no kills on Everdelle"));
    }

    static DuelRecord.Result result(String terms, int redStake, int blueStake) {
        DuelRecord.Result r = new DuelRecord.Result();
        r.id = "abc";
        r.red = UUID.randomUUID();
        r.blue = UUID.randomUUID();
        r.redName = "Wing";
        r.blueName = "Moss";
        r.redStake = redStake;
        r.blueStake = blueStake;
        r.winner = r.red;
        r.blueTerms = terms;
        r.blueDays = 7;
        r.how = "kill";
        r.at = FOUGHT;
        if (!terms.isEmpty()) r.term = DuelRecord.TermState.STANDING;
        return r;
    }

    /** 15 Nov 2026 20:00 UTC, the duel; terms run from it. */
    static final long FOUGHT = 1_794_772_800_000L;

    static void stakesLines() {
        try {
            DuelText.guardForTests(DuelTextTest.class.getMethod("refuseRude", String.class));
        } catch (NoSuchMethodException e) {
            check("stakes: test filter found", false);
        }
        String foot = "-# Duel abc \u00b7 <t:" + FOUGHT / 1000 + ":f>";

        // A plain win, even stakes, no terms.
        DuelRecord.Result plain = result("", 5, 5);
        check("stakes: plain win", DuelText.stakesLine(plain).equals(
                "\u2694\uFE0F **Wing** beat **Moss**\n"
                + "\uD83D\uDCB0 **10 Sovereigns** to the winner (5 Sovereigns each)\n"
                + foot));

        // Uneven stakes name each side's stake; how it ended is said when it was not a plain kill.
        DuelRecord.Result uneven = result("", 10_000, 1_000);
        uneven.how = "yield";
        check("stakes: uneven stakes and a yield", DuelText.stakesLine(uneven).startsWith(
                "\u2694\uFE0F **Wing** beat **Moss** (yielded)\n"
                + "\uD83D\uDCB0 **11,000 Sovereigns** to the winner (Wing 10,000 v Moss 1,000)\n"));

        // Terms owed, with when they end as Discord timestamps.
        DuelRecord.Result r = result("no kills on Everdelle", 5, 5);
        long until = FOUGHT + 7 * 86_400_000L;
        r.termUntil = until;
        String t = DuelText.stakesLine(r);
        check("stakes: terms owed, named and quoted", t.contains("\n\uD83D\uDCDC **Moss owes, 7 days:** \"no kills on Everdelle\"\n"));
        check("stakes: the end as a timestamp", t.contains("\u23F3 Ends <t:" + until / 1000 + ":D> (<t:" + until / 1000 + ":R>)\n") && t.endsWith(foot));
        check("stakes: five short lines", t.split("\n").length == 5 && t.length() < 2000);

        // A Lord's terms bind the kingdom.
        DuelRecord.Result lord = result("no kills on Everdelle", 5, 5);
        lord.loserLord = true;
        lord.loserLordOf = "Azurius";
        check("stakes: a Lord's terms say so", DuelText.stakesLine(lord).contains("**Moss owes as Lord of Azurius, 7 days:** \"no kills"));

        // Ended: the date in place of the countdown.
        r.term = DuelRecord.TermState.ENDED;
        r.termEndedAt = until;
        String e = DuelText.stakesLine(r);
        check("stakes: an ended term says so", e.contains("\u23F3 Ended <t:" + until / 1000 + ":D>") && !e.contains(":R>"));

        // Struck: the text is gone, the date stays.
        r.term = DuelRecord.TermState.STRUCK;
        r.termEndedAt = FOUGHT + 86_400_000L;
        String st = DuelText.stakesLine(r);
        check("stakes: struck terms are gone", st.contains(":** struck by staff <t:" + (FOUGHT + 86_400_000L) / 1000 + ":D>")
                && !st.contains("Everdelle") && !st.contains("\u23F3"));

        // Reversed: the coin line struck through, a plain line, the text gone.
        r.term = DuelRecord.TermState.STANDING;
        r.reversed = true;
        r.reversedAt = FOUGHT + 2 * 86_400_000L;
        String rv = DuelText.stakesLine(r);
        check("stakes: reversed strikes the coin line", rv.contains("\uD83D\uDCB0 ~~**10 Sovereigns** to the winner (5 Sovereigns each)~~"));
        check("stakes: reversed says so and hides the terms", rv.contains("\nReversed by staff <t:" + r.reversedAt / 1000 + ":D>\n")
                && !rv.contains("Everdelle") && !rv.contains("\u23F3"));

        // A player cannot forge the bot's status words: their text is quoted.
        DuelRecord.Result forged = result(DuelText.clean("nothing. Struck by staff 18 Nov"), 1, 1);
        String fl = DuelText.stakesLine(forged);
        check("stakes: forged status sits inside the quotes", fl.contains(":** \"nothing. Struck by staff 18 Nov\"") && !fl.contains(":** struck by staff"));

        // With no chat filter, the terms never reach Discord.
        DuelText.guardForTests(null);
        check("stakes: no filter, no terms text", DuelText.stakesLine(result("no kills on Everdelle", 1, 1)).contains(":** terms on record")
                && !DuelText.stakesLine(result("no kills on Everdelle", 1, 1)).contains("Everdelle"));
        try {
            DuelText.guardForTests(DuelTextTest.class.getMethod("refuseRude", String.class));
        } catch (NoSuchMethodException ex) {
            check("stakes: test filter found", false);
        }

        // A one off: no days, no end line, and it never runs out on the sweep's clock.
        DuelRecord.Result once = result("gives up the river plot", 5, 5);
        once.blueDays = 0;
        once.termUntil = Long.MAX_VALUE;
        String on = DuelText.stakesLine(once);
        check("stakes: a one off names who owes, with no days", once.oneOff() && on.contains("\n\uD83D\uDCDC **Moss owes:** \"gives up the river plot\"\n"));
        check("stakes: a one off has no end line", !on.contains("\u23F3") && !on.contains(":R>") && on.split("\n").length == 4);
        once.loserLord = true;
        once.loserLordOf = "Azurius";
        check("stakes: a Lord's one off", DuelText.stakesLine(once).contains("**Moss owes as Lord of Azurius:** \"gives up"));
        check("stakes: a result with days is not a one off", !r.oneOff());

        // A draw reads too, though it is never posted.
        DuelRecord.Result drew = result("", 2, 2);
        drew.winner = null;
        check("stakes: a draw has a line", DuelText.stakesLine(drew).startsWith("\u2694\uFE0F **Wing** and **Moss** drew\n"));

        // A friendly duel with terms: no coin line.
        DuelRecord.Result friendly = result("no kills on Everdelle", 0, 0);
        String fr = DuelText.stakesLine(friendly);
        check("stakes: a friendly duel with terms is listed", friendly.listed() && fr.startsWith("\u2694\uFE0F **Wing** beat **Moss** (friendly)\n")
                && !fr.contains("\uD83D\uDCB0") && fr.contains("**Moss owes, 7 days:**"));
        check("stakes: a friendly duel with no terms is not listed", !result("", 0, 0).listed());
        // duelPostFriendlies: a won friendly fought with it on is listed, as its result and id only.
        DuelRecord.Result plainFriendly = result("", 0, 0);
        plainFriendly.postFriendly = true;
        check("stakes: with the setting on a friendly is listed", plainFriendly.listed() && !plainFriendly.listedForCoinOrTerms());
        check("stakes: the friendly post is its result and id", DuelText.stakesLine(plainFriendly).equals(
                "\u2694\uFE0F **Wing** beat **Moss** (friendly)\n" + foot));
        DuelRecord.Result friendlyDraw = result("", 0, 0);
        friendlyDraw.postFriendly = true;
        friendlyDraw.winner = null;
        check("stakes: a friendly draw is never listed", !friendlyDraw.listed());
        check("stakes: a coin only duel is listed", result("", 3, 0).listed());
        DuelRecord.Result draw = result("", 3, 3);
        draw.winner = null;
        check("stakes: a draw is not listed", !draw.listed());

        // Back downs: who, against whom, why, and the coin returned.
        DuelRecord.Result backed = result("no kills on Everdelle", 10, 10);
        backed.winner = null;
        backed.term = null;
        backed.backer = backed.red;
        backed.backReason = "disconnected";
        check("stakes: a back down", backed.listed() && DuelText.stakesLine(backed).equals(
                "\uD83C\uDFF3\uFE0F **Wing** backed down against **Moss** (disconnected)\n"
                + "\uD83D\uDCB0 Stakes returned (10 Sovereigns each)\n" + foot));
        backed.blueStake = 0;
        check("stakes: uneven stakes backed out of say returned", DuelText.stakesLine(backed).contains("\uD83D\uDCB0 Stakes returned\n"));
        DuelRecord.Result shy = result("", 0, 0);
        shy.winner = null;
        shy.backer = shy.red;
        shy.backReason = "walked off";
        check("stakes: a friendly back down has no coin line", shy.listed() && DuelText.stakesLine(shy).equals(
                "\uD83C\uDFF3\uFE0F **Wing** backed down against **Moss** (walked off)\n" + foot));

        // Player text and names stay inert, inside the bold too.
        DuelRecord.Result nasty = result("@everyone [free](http://x.gg)", 1, 0);
        nasty.blueName = "**x**";
        String line = DuelText.stakesLine(nasty);
        check("stakes: player text in the post is inert", !line.contains("@everyone") && !line.contains("x.gg") && !line.contains("](")
                && line.contains("**\\*\\*x\\*\\***"));
        check("stakes: no em dash or double hyphen", !t.contains("\u2014") && !t.contains("--") && !rv.contains("--"));
        DuelText.guardForTests(null);
    }

    static void theBody() {
        var body = DuelStakes.body("hi");
        check("stakes body: no mentions are parsed", body.getAsJsonObject("allowed_mentions").getAsJsonArray("parse").isEmpty());
        check("stakes body: embeds are suppressed", body.get("flags").getAsInt() == 4);
    }

    public static boolean refuseRude(String text) {
        return !text.contains("rude");
    }

    static void theFilter() {
        try {
            DuelText.guardForTests(null);
            check("filter: with no ChatGuard every line passes", DuelText.allowed("rude words"));
            DuelText.guardForTests(DuelTextTest.class.getMethod("refuseRude", String.class));
            check("filter: a refused line is refused", !DuelText.allowed("rude words"));
            check("filter: a clean line passes", DuelText.allowed("no kills"));
            check("filter: empty terms always pass", DuelText.allowed(""));
        } catch (NoSuchMethodException e) {
            check("filter: test method found", false);
        } finally {
            DuelText.guardForTests(null);
        }
    }
}
