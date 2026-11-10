package charter.mc.store;

import charter.history.HistoryEvent;
import charter.season.SeasonBook;
import charter.season.SeasonEvents;
import charter.season.actions.HornOutpost;
import charter.state.CharterState;
import com.google.gson.Gson;
import com.google.gson.InstanceCreator;

/**
 * The outpost season's store names and its {@code season} block. Reading fills the state's existing book in place, so
 * the ports the host installed stay. An old save has no block: no spots and no season running.
 */
public final class SeasonTypes {

    private SeasonTypes() {
    }

    static void register() {
        Persistence.ACTIONS.register("season.horn", HornOutpost.class);
        Persistence.ACTIONS.register("season.beef.declare", charter.season.actions.DeclareBeef.class);
        Persistence.ACTIONS.register("season.beef.answer", charter.season.actions.AnswerBeef.class);
        Persistence.EVENTS.registerNested(SeasonEvents.class, HistoryEvent.class);
        Persistence.block(CoreBlocks.block("season", SeasonTypes::write, SeasonTypes::read));
    }

    private static com.google.gson.JsonElement write(CharterState state, Gson gson) {
        return gson.toJsonTree(state.season, SeasonBook.class);
    }

    private static void read(com.google.gson.JsonObject json, CharterState state, Gson gson, Repairs repairs) {
        Gson into = gson.newBuilder()
                .registerTypeAdapter(SeasonBook.class, (InstanceCreator<SeasonBook>) type -> state.season)
                .create();
        into.fromJson(json, SeasonBook.class);
    }
}
