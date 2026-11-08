package charter.mc.store;

import charter.engine.Action;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.GuestEvents;
import charter.org.Guests;
import charter.state.CharterState;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

/**
 * The store names of the guest actions and events, and the {@code guests} block of state.json: every edited set of
 * guest roles and every guest pass. A save from before guests has no block, so every kingdom has the five default roles
 * and no guests.
 *
 * <p>Action names are written into saved votes, so they never change once released.
 */
public final class GuestTypes {

    private GuestTypes() {
    }

    static void register(TypeRegistry<Action> actions, TypeRegistry<HistoryEvent> events) {
        actions.register("guest.add", charter.org.actions.AddGuest.class)
                .register("guest.remove", charter.org.actions.RemoveGuest.class)
                .register("guest.role_rename", charter.org.actions.RenameGuestRole.class)
                .register("guest.role_right", charter.org.actions.SetGuestRoleRight.class);
        events.registerNested(GuestEvents.class, HistoryEvent.class);
        Persistence.block(CoreBlocks.block("guests", GuestTypes::write, GuestTypes::read));
    }

    private static JsonElement write(CharterState state, Gson gson) {
        JsonObject root = new JsonObject();
        JsonArray roles = new JsonArray();
        for (var e : state.guests.storedRoles().entrySet()) {
            JsonObject o = new JsonObject();
            o.add("kingdom", gson.toJsonTree(e.getKey()));
            JsonArray list = new JsonArray();
            for (Guests.Role r : e.getValue().values()) {
                JsonObject role = new JsonObject();
                role.addProperty("id", r.id());
                role.addProperty("name", r.name());
                JsonArray rights = new JsonArray();
                for (Guests.Right right : r.rights()) rights.add(right.key());
                role.add("rights", rights);
                list.add(role);
            }
            o.add("roles", list);
            roles.add(o);
        }
        root.add("roles", roles);
        JsonArray passes = new JsonArray();
        for (Guests.Pass p : state.guests.allPasses()) {
            JsonObject o = new JsonObject();
            o.add("kingdom", gson.toJsonTree(p.kingdom()));
            o.add("guest", gson.toJsonTree(p.guest()));
            o.addProperty("role", p.role());
            o.addProperty("since", p.since());
            o.addProperty("until", p.until());
            passes.add(o);
        }
        root.add("passes", passes);
        return root;
    }

    private static void read(JsonObject root, CharterState state, Gson gson, Repairs repairs) {
        if (root.has("roles") && root.get("roles").isJsonArray()) {
            for (JsonElement e : root.getAsJsonArray("roles")) {
                if (!e.isJsonObject()) continue;
                JsonObject o = e.getAsJsonObject();
                OrgId kingdom = gson.fromJson(o.get("kingdom"), OrgId.class);
                if (kingdom == null || state.org(kingdom).isEmpty()) {
                    repairs.note("guest_roles_dropped", "the guest roles of " + kingdom + ", which is gone");
                    continue;
                }
                List<Guests.Role> saved = new ArrayList<>();
                if (o.has("roles") && o.get("roles").isJsonArray()) {
                    for (JsonElement r : o.getAsJsonArray("roles")) {
                        if (!r.isJsonObject()) continue;
                        JsonObject role = r.getAsJsonObject();
                        EnumSet<Guests.Right> rights = EnumSet.noneOf(Guests.Right.class);
                        if (role.has("rights") && role.get("rights").isJsonArray()) {
                            for (JsonElement right : role.getAsJsonArray("rights")) {
                                if (right.isJsonPrimitive()) Guests.Right.parse(right.getAsString()).ifPresent(rights::add);
                            }
                        }
                        saved.add(new Guests.Role(text(role, "id"), text(role, "name"), rights));
                    }
                }
                for (String mended : state.guests.restoreRoles(kingdom, saved)) repairs.note("guest_roles_mended", kingdom + ": " + mended);
            }
        }
        if (root.has("passes") && root.get("passes").isJsonArray()) {
            for (JsonElement e : root.getAsJsonArray("passes")) {
                if (!e.isJsonObject()) continue;
                JsonObject o = e.getAsJsonObject();
                OrgId kingdom = gson.fromJson(o.get("kingdom"), OrgId.class);
                PlayerId guest = gson.fromJson(o.get("guest"), PlayerId.class);
                String role = text(o, "role");
                if (kingdom == null || state.org(kingdom).isEmpty()) {
                    repairs.note("guest_dropped", "the guest pass of " + guest + " to " + kingdom + ", which is gone");
                    continue;
                }
                if (guest == null || state.guests.role(kingdom, role).isEmpty()) {
                    repairs.note("guest_dropped", "a guest pass to " + kingdom + " with no player or no such role");
                    continue;
                }
                long since = o.has("since") ? o.get("since").getAsLong() : 0;
                long until = o.has("until") ? o.get("until").getAsLong() : 0;
                state.guests.restorePass(new Guests.Pass(kingdom, guest, role, since, until));
            }
        }
    }

    private static String text(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() ? null : e.getAsString();
    }
}
