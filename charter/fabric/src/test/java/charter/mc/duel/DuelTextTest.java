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
        check("duel days: 0, 31 and words do not", DuelText.days("0") == -1 && DuelText.days("31") == -1 && DuelText.days("week") == -1);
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
        if (!terms.isEmpty()) r.term = DuelRecord.TermState.STANDING;
        return r;
    }

    static void stakesLines() {
        try {
            DuelText.guardForTests(DuelTextTest.class.getMethod("refuseRude", String.class));
        } catch (NoSuchMethodException e) {
            check("stakes: test filter found", false);
        }
        DuelRecord.Result r = result("no kills on Everdelle", 5, 5);
        check("stakes: the line reads as the scope", DuelText.stakesLine(r).startsWith("Wing beat Moss. 10 "));
        check("stakes: the terms are in it, in quotes", DuelText.stakesLine(r).endsWith("Terms, 7 days: \"no kills on Everdelle\"."));
        r.term = DuelRecord.TermState.ENDED;
        r.termEndedAt = 1763769600000L; // 22 Nov 2025 UTC
        check("stakes: an ended term says so", DuelText.stakesLine(r).contains("Ended 22 Nov"));
        r.term = DuelRecord.TermState.STRUCK;
        check("stakes: struck terms are gone from the line", DuelText.stakesLine(r).contains("(terms struck by staff)")
                && !DuelText.stakesLine(r).contains("Everdelle"));
        r.term = DuelRecord.TermState.STANDING;
        r.reversed = true;
        check("stakes: reversed terms are gone from the line", !DuelText.stakesLine(r).contains("Everdelle") && DuelText.stakesLine(r).contains("Reversed by staff"));
        // A player cannot forge the bot's status words: their text is quoted, and the real status follows the quote.
        DuelRecord.Result forged = result(DuelText.clean("nothing. Struck by staff 18 Nov"), 1, 1);
        String fl = DuelText.stakesLine(forged);
        check("stakes: forged status sits inside the quotes", fl.contains(": \"nothing. Struck by staff 18 Nov\".") && !fl.contains("(terms struck by staff)"));
        // With no chat filter, the terms never reach Discord.
        DuelText.guardForTests(null);
        check("stakes: no filter, no terms text", DuelText.stakesLine(result("no kills on Everdelle", 1, 1)).contains("terms on record")
                && !DuelText.stakesLine(result("no kills on Everdelle", 1, 1)).contains("Everdelle"));
        try {
            DuelText.guardForTests(DuelTextTest.class.getMethod("refuseRude", String.class));
        } catch (NoSuchMethodException e) {
            check("stakes: test filter found", false);
        }
        DuelRecord.Result friendly = result("no kills on Everdelle", 0, 0);
        check("stakes: a friendly duel with terms is listed", friendly.listed() && DuelText.stakesLine(friendly).startsWith("Wing beat Moss (friendly)."));
        check("stakes: a friendly duel with no terms is not listed", !result("", 0, 0).listed());
        check("stakes: a coin only duel is listed", result("", 3, 0).listed());
        DuelRecord.Result draw = result("", 3, 3);
        draw.winner = null;
        check("stakes: a draw is not listed", !draw.listed());
        DuelRecord.Result backed = result("no kills on Everdelle", 10, 10);
        backed.winner = null;
        backed.term = null;
        backed.backer = backed.red;
        backed.backReason = "disconnected";
        String bl = DuelText.stakesLine(backed);
        check("stakes: a back down is listed with its coin and never its terms", backed.listed() && bl.startsWith("Wing backed down against Moss (disconnected).")
                && bl.endsWith(" each, returned.") && !bl.contains("Everdelle"));
        backed.blueStake = 0;
        check("stakes: uneven stakes backed out of say returned", DuelText.stakesLine(backed).endsWith("(disconnected). Stakes returned."));
        DuelRecord.Result shy = result("", 0, 0);
        shy.winner = null;
        shy.backer = shy.red;
        shy.backReason = "walked off";
        check("stakes: a friendly back down is listed too", shy.listed() && DuelText.stakesLine(shy).equals("Wing backed down against Moss (walked off)."));
        DuelRecord.Result nasty = result("@everyone [free](http://x.gg)", 1, 0);
        String line = DuelText.stakesLine(nasty);
        check("stakes: player text in the line is inert", !line.contains("@everyone") && !line.contains("x.gg") && !line.contains("]("));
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
