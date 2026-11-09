package charter.mc.store;

import charter.raid.RaidBook;
import charter.raid.RaidEvents;
import charter.raid.actions.StartRaid;
import charter.history.HistoryEvent;
import charter.state.CharterState;
import com.google.gson.Gson;
import com.google.gson.InstanceCreator;

/**
 * Mercenary raids' store names and their {@code raids} block. Like the contracts block, reading fills the state's
 * existing book in place. An old save has no block, so the book stays empty.
 */
public final class RaidTypes {

    private RaidTypes() {
    }

    static void register() {
        Persistence.ACTIONS.register("raid.start", StartRaid.class);
        Persistence.EVENTS.registerNested(RaidEvents.class, HistoryEvent.class);
        Persistence.block(CoreBlocks.block("raids", RaidTypes::write, RaidTypes::read));
    }

    private static com.google.gson.JsonElement write(CharterState state, Gson gson) {
        return gson.toJsonTree(state.raids, RaidBook.class);
    }

    private static void read(com.google.gson.JsonObject json, CharterState state, Gson gson, Repairs repairs) {
        Gson into = gson.newBuilder()
                .registerTypeAdapter(RaidBook.class, (InstanceCreator<RaidBook>) type -> state.raids)
                .create();
        into.fromJson(json, RaidBook.class);
    }
}
