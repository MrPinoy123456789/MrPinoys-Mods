package charter.mc.cmd;

import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.org.MemberRecord;
import charter.org.Release;

/** What the book and chat pages show about leaving: the same rule Leave checks (Release), asked once. */
public final class LeaveRule {

    private LeaveRule() {
    }

    /** Whether this member may leave their kingdom on their own now: the knob allows it, or they are its Lord. */
    public static boolean mayLeaveAlone(CharterRuntime rt, PlayerId player) {
        if (rt.knobs.membersCanLeave) return true;
        OrgId org = rt.state.membership(player).map(MemberRecord::org).orElse(null);
        return org != null && Release.lordOf(rt.state, org, player);
    }
}
