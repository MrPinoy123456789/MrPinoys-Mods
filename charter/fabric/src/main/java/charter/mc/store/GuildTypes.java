package charter.mc.store;

import charter.guild.GuildBook;
import charter.guild.GuildEvents;
import charter.guild.actions.AcceptContract;
import charter.guild.actions.CancelContract;
import charter.guild.actions.PostContract;
import charter.guild.actions.PostOutpostContract;
import charter.history.HistoryEvent;
import charter.state.CharterState;
import com.google.gson.Gson;
import com.google.gson.InstanceCreator;

/**
 * The Mercenary Guild's store names and its {@code guild} block. Like the contracts block, reading fills the state's
 * existing book in place. An old save has no block, so the book stays empty.
 */
public final class GuildTypes {

    private GuildTypes() {
    }

    static void register() {
        Persistence.ACTIONS.register("guild.post", PostContract.class)
                .register("guild.accept", AcceptContract.class)
                .register("guild.cancel", CancelContract.class)
                .register("guild.post_outposts", PostOutpostContract.class);
        Persistence.EVENTS.registerNested(GuildEvents.class, HistoryEvent.class);
        Persistence.block(CoreBlocks.block("guild", GuildTypes::write, GuildTypes::read));
    }

    private static com.google.gson.JsonElement write(CharterState state, Gson gson) {
        return gson.toJsonTree(state.guild, GuildBook.class);
    }

    private static void read(com.google.gson.JsonObject json, CharterState state, Gson gson, Repairs repairs) {
        Gson into = gson.newBuilder()
                .registerTypeAdapter(GuildBook.class, (InstanceCreator<GuildBook>) type -> state.guild)
                .create();
        into.fromJson(json, GuildBook.class);
    }
}
