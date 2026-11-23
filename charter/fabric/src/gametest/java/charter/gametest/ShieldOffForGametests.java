package charter.gametest;

import charter.mc.CharterServer;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;

/**
 * Gametests run with the newcomer shield off: every mock player is a brand new player, and a ribbon in each one's
 * inventory would change what other tests see. {@link NewcomerShieldGameTest} switches it on for its own cases.
 * <p>
 * They also run with the dev tools, player founding and keep claims on, as they were written. The shipped
 * defaults have all three off (owner, 2026-11-09). The war roster's 7 days are off too: every kingdom here is new.
 */
public final class ShieldOffForGametests implements ModInitializer {

    @Override
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            var knobs = CharterServer.runtime().knobs;
            knobs.newcomerShieldHours = 0;
            knobs.devTools = true;
            knobs.playerFounding = true;
            knobs.keepClaims = true;
            // Written before the war roster (2026-11-12): members fight at once. RosterGameTest sets the 7 days itself.
            knobs.warMemberDays = 0;
            // Written before outposts and farms were closed to outsiders (2026-11-23): mock players walk anywhere.
            // OutpostNoEntryGameTest turns it on for its own cases.
            knobs.outpostNoEntry = false;
        });
    }
}
