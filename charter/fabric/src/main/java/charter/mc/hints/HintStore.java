package charter.mc.hints;

import charter.gov.HintBook;
import charter.id.PlayerId;
import charter.mc.store.CoreBlocks;
import charter.mc.store.Persistence;
import charter.state.CharterState;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Every player's {@link HintBook}, kept beside the other per-player records of a {@link CharterState} and saved in
 * {@code state.json} as the {@code hints} block: {@code {"players": [{"id": "<uuid>", "marks": {"death": {"learned":
 * true, "shown": 1}}}]}}. One store per state, found with {@link #of}, so the saved block and the live hints agree on
 * which world they mean. Only learned and shown are written; the tick clocks start over each run.
 */
public final class HintStore {

    private static final Map<CharterState, HintStore> BY_STATE = new WeakHashMap<>();

    private final Map<UUID, HintBook> books = new LinkedHashMap<>();

    private HintStore() {
    }

    public static synchronized HintStore of(CharterState state) {
        return BY_STATE.computeIfAbsent(state, s -> new HintStore());
    }

    public HintBook book(UUID player) {
        return books.computeIfAbsent(player, k -> new HintBook());
    }

    public HintBook book(PlayerId player) {
        return book(player.value());
    }

    /** Every book, for a cadence change. */
    public List<HintBook> all() {
        return List.copyOf(books.values());
    }

    public void clear() {
        books.clear();
    }

    /** Registers the saved block. Called once from {@link HintsMod#register}. */
    static void registerBlock() {
        Persistence.block(CoreBlocks.block("hints", (state, gson) -> {
            JsonArray players = new JsonArray();
            HintStore store = of(state);
            List<Map.Entry<UUID, HintBook>> sorted = new ArrayList<>(store.books.entrySet());
            sorted.sort(Map.Entry.comparingByKey(Comparator.comparing(UUID::toString)));
            for (Map.Entry<UUID, HintBook> e : sorted) {
                if (e.getValue().isEmpty()) continue;
                JsonObject marks = new JsonObject();
                for (Map.Entry<String, HintBook.Mark> m : new java.util.TreeMap<>(e.getValue().marks()).entrySet()) {
                    JsonObject mark = new JsonObject();
                    mark.addProperty("learned", m.getValue().learned());
                    mark.addProperty("shown", m.getValue().shown());
                    marks.add(m.getKey(), mark);
                }
                JsonObject o = new JsonObject();
                o.addProperty("id", e.getKey().toString());
                o.add("marks", marks);
                players.add(o);
            }
            JsonObject root = new JsonObject();
            root.add("players", players);
            return root;
        }, (json, state, gson, repairs) -> {
            HintStore store = of(state);
            store.books.clear();
            JsonElement list = json.get("players");
            if (list == null || !list.isJsonArray()) return;
            for (JsonElement e : list.getAsJsonArray()) {
                if (!e.isJsonObject()) continue;
                JsonObject o = e.getAsJsonObject();
                UUID id;
                try {
                    id = UUID.fromString(o.get("id").getAsString());
                } catch (RuntimeException bad) {
                    repairs.note("hints_dropped", "a hint record had no readable player id");
                    continue;
                }
                HintBook book = store.book(id);
                JsonElement marks = o.get("marks");
                if (marks == null || !marks.isJsonObject()) continue;
                for (Map.Entry<String, JsonElement> m : marks.getAsJsonObject().entrySet()) {
                    if (!m.getValue().isJsonObject()) continue;
                    JsonObject mark = m.getValue().getAsJsonObject();
                    boolean learned = mark.has("learned") && mark.get("learned").getAsBoolean();
                    int shown = mark.has("shown") ? mark.get("shown").getAsInt() : 0;
                    book.restore(m.getKey(), learned, shown);
                }
            }
        }));
    }
}
