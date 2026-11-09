package charter.mc.store;

import charter.bounty.BountyBook;
import charter.bounty.BountyEvents;
import charter.bounty.actions.CancelBounty;
import charter.bounty.actions.PostBounty;
import charter.history.HistoryEvent;
import charter.state.CharterState;
import com.google.gson.Gson;
import com.google.gson.InstanceCreator;

/**
 * The bounty board's store names and its {@code bounties} block. Reading fills the state's existing book in place, like
 * the Guild's. An old save has no block, so the book stays empty.
 */
public final class BountyTypes {

    private BountyTypes() {
    }

    static void register() {
        Persistence.ACTIONS.register("bounty.post", PostBounty.class)
                .register("bounty.cancel", CancelBounty.class);
        Persistence.EVENTS.registerNested(BountyEvents.class, HistoryEvent.class);
        Persistence.block(CoreBlocks.block("bounties", BountyTypes::write, BountyTypes::read));
    }

    private static com.google.gson.JsonElement write(CharterState state, Gson gson) {
        return gson.toJsonTree(state.bounties, BountyBook.class);
    }

    private static void read(com.google.gson.JsonObject json, CharterState state, Gson gson, Repairs repairs) {
        Gson into = gson.newBuilder()
                .registerTypeAdapter(BountyBook.class, (InstanceCreator<BountyBook>) type -> state.bounties)
                .create();
        into.fromJson(json, BountyBook.class);
    }
}
