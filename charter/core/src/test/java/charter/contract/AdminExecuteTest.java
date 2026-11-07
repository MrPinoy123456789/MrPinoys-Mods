package charter.contract;

import charter.Fixture;
import charter.contract.actions.AdminExecute;
import charter.contract.actions.AdminPardon;
import charter.engine.Actor;
import charter.id.PlayerId;

import java.util.UUID;

import static charter.Check.check;

/** An operator's execution holds a wait that needs no prison, ends by itself, and can be pardoned. */
public final class AdminExecuteTest {

    private static final PlayerId NINJA = new PlayerId(new UUID(7, 7));
    private static final long HOUR = 3_600_000L;

    private AdminExecuteTest() {
    }

    public static void run() {
        theWaitRunsAndEnds();
        timeServedHasNoWait();
        onlyAnOperatorMayDoIt();
        aPardonEndsTheWait();
    }

    private static long left(Fixture f) {
        return Justice.respawnDelayLeft(f.state, f.knobs, NINJA, f.clock.now());
    }

    private static void theWaitRunsAndEnds() {
        Fixture f = new Fixture();
        f.state.touch(NINJA, "Ninja", f.clock.now());
        check("execute: an operator's execution is done", f.admin(new AdminExecute(NINJA, HOUR, "crimes against humanity")).done());
        check("execute: the wait is held", left(f) == HOUR);
        check("execute: it is in the history with the crime", f.state.history.of(ContractEvents.AdminExecuted.class).stream()
                .anyMatch(e -> e.crime().equals("crimes against humanity")));
        f.clock.advance(HOUR + 1);
        check("execute: the wait ends by itself", left(f) <= 0);
    }

    private static void timeServedHasNoWait() {
        Fixture f = new Fixture();
        f.state.touch(NINJA, "Ninja", f.clock.now());
        check("execute: time served is done", f.admin(new AdminExecute(NINJA, 0, "")).done());
        check("execute: time served holds no wait", left(f) <= 0);
        check("execute: and it is still recorded", f.state.history.has(ContractEvents.AdminExecuted.class));
    }

    private static void onlyAnOperatorMayDoIt() {
        Fixture f = new Fixture();
        f.state.touch(NINJA, "Ninja", f.clock.now());
        check("execute: a player may not", !f.engine.run(new Actor.Player(NINJA), new AdminExecute(NINJA, HOUR, "")).done());
        check("execute: and no wait was set", left(f) <= 0);
    }

    private static void aPardonEndsTheWait() {
        Fixture f = new Fixture();
        f.state.touch(NINJA, "Ninja", f.clock.now());
        check("pardon: nothing to pardon is refused", !f.admin(new AdminPardon(NINJA)).done());
        f.admin(new AdminExecute(NINJA, HOUR, ""));
        check("pardon: it is done", f.admin(new AdminPardon(NINJA)).done());
        check("pardon: the wait is over", left(f) <= 0);
    }
}
