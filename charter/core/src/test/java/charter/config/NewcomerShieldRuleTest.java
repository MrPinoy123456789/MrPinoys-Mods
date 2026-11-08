package charter.config;

import static charter.Check.check;
import static charter.Check.eq;

import charter.config.NewcomerShieldRule.Stage;
import charter.config.NewcomerShieldRule.Step;

/** The newcomer shield: ten hours by default, ended by time or by losing the ribbon, and 0 turns it off. */
public final class NewcomerShieldRuleTest {

    private NewcomerShieldRuleTest() {
    }

    public static void run() {
        Knobs k = new Knobs();
        long hour = NewcomerShieldRule.TICKS_PER_HOUR;
        eq("the shield lasts ten hours by default", 10, k.newcomerShieldHours);
        long since = k.newcomerShieldSince;
        check("a player first seen after the shield went live is a newcomer", NewcomerShieldRule.newJoiner(k, since + 1));
        check("a player first seen before it is not", !NewcomerShieldRule.newJoiner(k, since - 1));
        check("an unknown first sighting counts as new", NewcomerShieldRule.newJoiner(k, 0));
        Knobs everyone = new Knobs();
        everyone.newcomerShieldSince = 0;
        check("since 0 counts everyone", NewcomerShieldRule.newJoiner(everyone, 1));

        check("a brand new player is shielded", NewcomerShieldRule.shielded(k, Stage.NONE, 0));
        check("a player with the ribbon is shielded", NewcomerShieldRule.shielded(k, Stage.GIVEN, 5 * hour));
        check("one tick before ten hours is still shielded", NewcomerShieldRule.shielded(k, Stage.GIVEN, 10 * hour - 1));
        check("at ten hours the shield is over", !NewcomerShieldRule.shielded(k, Stage.GIVEN, 10 * hour));
        check("a veteran is not shielded", !NewcomerShieldRule.shielded(k, Stage.NONE, 200 * hour));
        check("an ended shield stays ended", !NewcomerShieldRule.shielded(k, Stage.ENDED, 0));

        eq("a new player gets the ribbon", Step.GIVE, NewcomerShieldRule.step(k, Stage.NONE, 0, false));
        eq("a veteran gets no ribbon", Step.NOTHING, NewcomerShieldRule.step(k, Stage.NONE, 11 * hour, false));
        eq("carrying the ribbon changes nothing", Step.NOTHING, NewcomerShieldRule.step(k, Stage.GIVEN, hour, true));
        eq("no ribbon ends the shield", Step.LOST, NewcomerShieldRule.step(k, Stage.GIVEN, hour, false));
        eq("ten hours ends the shield", Step.EXPIRE, NewcomerShieldRule.step(k, Stage.GIVEN, 10 * hour, true));
        eq("an ended shield never comes back", Step.NOTHING, NewcomerShieldRule.step(k, Stage.ENDED, 0, true));

        k.newcomerShieldHours = 0;
        check("0 hours: nobody is shielded", !NewcomerShieldRule.shielded(k, Stage.NONE, 0));
        eq("0 hours: no ribbon is handed out", Step.NOTHING, NewcomerShieldRule.step(k, Stage.NONE, 0, false));
        eq("0 hours: a held ribbon is not taken", Step.NOTHING, NewcomerShieldRule.step(k, Stage.GIVEN, 0, false));

        k.newcomerShieldHours = 2;
        check("the knob sets the hours", !NewcomerShieldRule.shielded(k, Stage.GIVEN, 2 * hour));
    }
}
