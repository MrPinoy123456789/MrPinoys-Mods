package charter.mc.discord;

import charter.id.OrgId;
import charter.org.Ranks;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Which Discord role stands for which Charter thing, by Charter's own ids: a kingdom by its org id, a rank by its
 * kingdom and rank id, a race by its org id, a Lord's seat title by kingdom and title, and the four special roles. A
 * rename in Charter therefore never loses a role: the role is renamed to match.
 *
 * <p>Each entry keeps the Charter name it was made or adopted under, so a rename is noticed by comparing names and a
 * name staff gave the role by hand in Discord is left alone until Charter's own name changes. Saved as
 * {@code <world>/charter/discord-role-ids.json}. First filled from {@code discord-roles.json}, matching today's
 * roles by name, so nothing that exists is replaced or made twice. Only the roles named here are ever changed.
 * Thread safe: the server thread and the HTTP threads both use it.
 */
public final class RoleBook {

    public static final String FILE_NAME = "discord-role-ids.json";
    /** Discord allows 250 roles a server; Charter stops making new ones here. */
    public static final int ROLE_CAP = 200;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    /** A role and the Charter name it stands for ("Royal Guard|Azrak" for a rank: rank, then kingdom). */
    public record Entry(String role, String source) {
    }

    /** A kingdom as Charter has it now: ranks top first. Colour -1 for none. */
    public record Kingdom(OrgId id, String name, int colour, List<Ranks.Rank> ranks) {
    }

    /**
     * A race (a kingdom's own, or a race with no kingdom). Colour -1 for none. Only a race with no kingdom (Goblin, Skarn,
     * Drakari) gets a role made for it; a kingdom's race keeps the role staff set up (Human, Dwarfs, Merfolk).
     */
    public record Race(OrgId id, String name, int colour, boolean kingdomless) {
        public Race(OrgId id, String name) {
            this(id, name, -1, false);
        }
    }

    /** A Discord role as the server lists it. */
    public record GuildRole(String id, String name, int position) {
    }

    /** What one player should hold, by Charter ids. Null kingdom, race, rank or title: none. */
    public record Who(OrgId kingdom, OrgId race, String rank, String title, boolean defaultRank, boolean mercenary,
                      boolean prisoner, boolean executed) {
    }

    /** A role to make: its key, name, colour and the role it should sit just under (null: under the kingdoms). */
    public record Create(String key, String name, int colour, String under, String source) {
    }

    /** A role to rename to match Charter. */
    public record Rename(String key, String role, String from, String to, String source) {
    }

    /** What reconciling would do; {@code gone} are keys whose Charter thing no longer exists (their roles stay). */
    public record Plan(List<Create> create, List<Rename> rename, List<String> gone) {
        public boolean empty() {
            return create.isEmpty() && rename.isEmpty();
        }
    }

    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private boolean adopted;

    // ---- keys ----

    public static String kingdomKey(OrgId k) {
        return "kingdom:" + k.value();
    }

    public static String rankKey(OrgId k, String rank) {
        return "rank:" + k.value() + ":" + rank;
    }

    public static String titleKey(OrgId k, String title) {
        return "title:" + k.value() + ":" + RoleMap.lower(title);
    }

    public static String raceKey(OrgId r) {
        return "race:" + r.value();
    }

    public static String specialKey(String which) {
        return "special:" + which;
    }

    /** The name a rank's role is made with. */
    public static String rankRoleName(String rank, String kingdom) {
        return rank + " of " + kingdom;
    }

    // ---- reading ----

    public synchronized String role(String key) {
        Entry e = entries.get(key);
        return e == null ? null : e.role();
    }

    /** The roles Gord keeps in step: those of the kinds it syncs. A role of any other kind is never given or taken. */
    public synchronized Set<String> roleIds() {
        Set<String> out = new LinkedHashSet<>();
        for (var e : entries.entrySet()) if (groups.contains(groupOf(e.getKey()))) out.add(e.getValue().role());
        return out;
    }

    // ---- which kinds of role are synced ----

    /** Every kind of role, as {@code roleGroups} names them. */
    public static final List<String> GROUPS = List.of("kingdoms", "races", "ranks", "commoners", "mercenary", "prisoner", "executed");

    private Set<String> groups = new LinkedHashSet<>(GROUPS);

    /** Sync only these kinds (any case); the rest are left to staff. */
    public synchronized void limitTo(java.util.Collection<String> kinds) {
        Set<String> out = new LinkedHashSet<>();
        for (String k : kinds) if (k != null) out.add(k.strip().toLowerCase(java.util.Locale.ROOT));
        groups = out;
    }

    public synchronized boolean syncs(String kind) {
        return groups.contains(kind);
    }

    /** The kind a book key belongs to: kingdom, race, rank (ranks and seat titles) or one special role. */
    static String groupOf(String key) {
        if (key.startsWith("kingdom:")) return "kingdoms";
        if (key.startsWith("race:")) return "races";
        if (key.startsWith("rank:") || key.startsWith("title:")) return "ranks";
        if (key.startsWith("special:")) return key.substring("special:".length());
        return "";
    }

    /** The roles that stand for kingdoms. */
    public synchronized List<String> kingdomRoles() {
        List<String> out = new ArrayList<>();
        for (var e : entries.entrySet()) if (e.getKey().startsWith("kingdom:")) out.add(e.getValue().role());
        return out;
    }

    public synchronized boolean adopted() {
        return adopted;
    }

    public synchronized int size() {
        return entries.size();
    }

    public synchronized void put(String key, String role, String source) {
        entries.put(key, new Entry(role, source));
    }

    /** The role ids this player should hold. */
    public synchronized Set<String> wanted(Who w) {
        Set<String> out = new LinkedHashSet<>();
        String kingdomRole = w.kingdom() == null ? null : role(kingdomKey(w.kingdom()));
        add(out, kingdomRole);
        if (w.kingdom() == null && w.mercenary()) add(out, role(specialKey("mercenary")));
        if (w.race() != null) add(out, role(raceKey(w.race())));
        if (w.kingdom() != null) {
            String byTitle = w.title() == null ? null : titleRole(w.kingdom(), w.title());
            if (byTitle != null) add(out, byTitle);
            else if (w.rank() != null && !w.defaultRank() && !(Ranks.TOP.equals(w.rank()) && titled(w.kingdom()))) {
                add(out, role(rankKey(w.kingdom(), w.rank())));
            }
        }
        // Owner, 2026-11-12: Commoners is a base role every linked player holds, whatever their rank or kingdom, so a
        // promotion never costs channel access.
        add(out, role(specialKey("commoners")));
        if (w.prisoner()) add(out, role(specialKey("prisoner")));
        if (w.executed()) add(out, role(specialKey("executed")));
        out.retainAll(roleIds());
        return out;
    }

    /**
     * The role for a Lord's seat title. A title the book adopted as one ("title:"), else the role of an ordinary rank
     * of the same kingdom with that name: Faeloria's ladder holds ranks named King and Queen, so its King and Queen
     * roles were adopted as ranks, and a Lord titled Queen must still hold Queen of Faeloria.
     */
    private String titleRole(OrgId kingdom, String title) {
        String byTitle = role(titleKey(kingdom, title));
        if (byTitle != null) return byTitle;
        String prefix = "rank:" + kingdom.value() + ":";
        String want = RoleMap.lower(title);
        for (var e : entries.entrySet()) {
            if (!e.getKey().startsWith(prefix)) continue;
            String source = e.getValue().source();
            int bar = source.indexOf('|');
            String rankName = bar < 0 ? source : source.substring(0, bar);
            if (RoleMap.lower(rankName).equals(want)) return e.getValue().role();
        }
        return null;
    }

    /** True when this kingdom's Lords have title roles (King, Queen): then the top rank gives none of its own. */
    private boolean titled(OrgId kingdom) {
        String prefix = "title:" + kingdom.value() + ":";
        return entries.keySet().stream().anyMatch(k -> k.startsWith(prefix));
    }

    /**
     * Roles a player keeps although Charter does not ask for them: a Lord whose seat carries no title in Charter keeps
     * whichever of their kingdom's title roles (King, Queen, Emperor) staff gave them, and the top rank's role. Charter
     * cannot tell a King from a Queen until the Lord picks a title, so it adds none of them and takes none away.
     */
    public synchronized Set<String> keep(Who w) {
        Set<String> out = new LinkedHashSet<>();
        if (w.kingdom() == null || !Ranks.TOP.equals(w.rank()) || w.title() != null) return out;
        String prefix = "title:" + w.kingdom().value() + ":";
        for (var e : entries.entrySet()) if (e.getKey().startsWith(prefix)) out.add(e.getValue().role());
        add(out, role(rankKey(w.kingdom(), Ranks.TOP)));
        return out;
    }

    private static void add(Set<String> out, String role) {
        if (role != null) out.add(role);
    }

    // ---- first run ----

    /**
     * Fills the book from today's {@code discord-roles.json}: each name it gives that the server has is remembered by
     * its role id, under the Charter id it stands for. A rank entry whose name matches no rank of the kingdom is kept
     * as a seat title (King, Queen).
     */
    public synchronized void adopt(RoleMap map, List<Kingdom> kingdoms, List<Race> races, List<GuildRole> guild) {
        java.util.function.Function<String, String> resolve = resolver(guild);
        for (Kingdom k : kingdoms) {
            String kr = resolve.apply(RoleMap.find(map.kingdoms, k.name()));
            if (kr != null) entries.putIfAbsent(kingdomKey(k.id()), new Entry(kr, k.name()));
            Map<String, String> ladder = null;
            for (var e : map.ranks.entrySet()) if (e.getKey().strip().equalsIgnoreCase(k.name())) ladder = e.getValue();
            if (ladder == null) continue;
            for (var e : ladder.entrySet()) {
                String role = resolve.apply(e.getValue());
                if (role == null) continue;
                Ranks.Rank rank = k.ranks().stream().filter(r -> r.name().equalsIgnoreCase(e.getKey().strip())).findFirst().orElse(null);
                if (rank != null) entries.putIfAbsent(rankKey(k.id(), rank.id()), new Entry(role, rank.name() + "|" + k.name()));
                else entries.putIfAbsent(titleKey(k.id(), e.getKey()), new Entry(role, e.getKey().strip() + "|" + k.name()));
            }
        }
        adoptRaces(map, races, resolve);
        String[][] specials = {{"mercenary", map.mercenary}, {"commoners", map.commoners}, {"prisoner", map.prisoner}, {"executed", map.executed}};
        for (String[] s : specials) {
            String role = resolve.apply(s[1]);
            if (role != null) entries.putIfAbsent(specialKey(s[0]), new Entry(role, s[0]));
        }
        adopted = true;
    }

    /** A role named by id or by name (any case), as the server has it, or null. */
    private static java.util.function.Function<String, String> resolver(List<GuildRole> guild) {
        Map<String, String> byName = new LinkedHashMap<>();
        Set<String> ids = new LinkedHashSet<>();
        for (GuildRole r : guild) {
            byName.putIfAbsent(RoleMap.lower(r.name()), r.id());
            ids.add(r.id());
        }
        return ref -> {
            if (ref == null || ref.isBlank()) return null;
            String s = ref.strip();
            return ids.contains(s) ? s : byName.get(RoleMap.lower(s));
        };
    }

    /**
     * Races added after the first adoption (owner, 2026-11-29: Goblins were never tagged): each race the book has no
     * role for takes the role {@code discord-roles.json} names for it, and a race with no kingdom also takes a role
     * staff made by hand with the race's own name, so it is adopted rather than made twice. True when one was added.
     */
    public synchronized boolean adoptRaces(RoleMap map, List<Race> races, List<GuildRole> guild) {
        return adoptRaces(map, races, resolver(guild));
    }

    private boolean adoptRaces(RoleMap map, List<Race> races, java.util.function.Function<String, String> resolve) {
        boolean added = false;
        for (Race r : races) {
            String key = raceKey(r.id());
            if (entries.containsKey(key)) continue;
            String role = resolve.apply(RoleMap.find(map.races, r.name()));
            if (role == null && r.kingdomless()) role = resolve.apply(r.name());
            if (role == null) continue;
            entries.put(key, new Entry(role, r.name()));
            added = true;
        }
        return added;
    }

    // ---- keeping up with Charter ----

    /**
     * What to make and rename so every kingdom and every rank has a role named after it. A kingdom's default rank is
     * the Commoners role, so it gets none of its own; a kingdom whose Lords carry seat titles with roles gets no role
     * for the top rank. A role deleted by hand in Discord is made again.
     */
    public synchronized Plan plan(List<Kingdom> kingdoms, Map<String, String> guildNames) {
        return plan(kingdoms, List.of(), guildNames);
    }

    /**
     * The same, and a role named after every race with no kingdom that has none, in the race's colour; renamed when the
     * race is. A kingdom's own race is left as staff set it up.
     */
    public synchronized Plan plan(List<Kingdom> kingdoms, List<Race> races, Map<String, String> guildNames) {
        List<Create> create = new ArrayList<>();
        List<Rename> rename = new ArrayList<>();
        Set<String> live = new LinkedHashSet<>();
        for (Kingdom k : kingdoms) {
            String kKey = kingdomKey(k.id());
            live.add(kKey);
            Entry ke = entries.get(kKey);
            String kRole = ke == null || !guildNames.containsKey(ke.role()) ? null : ke.role();
            if (kRole == null) {
                create.add(new Create(kKey, k.name(), k.colour(), null, k.name()));
            } else if (!ke.source().equals(k.name())) {
                rename.add(new Rename(kKey, kRole, guildNames.get(kRole), k.name(), k.name()));
            }
            boolean titled = entries.keySet().stream().anyMatch(key -> key.startsWith("title:" + k.id().value() + ":"));
            for (Ranks.Rank r : k.ranks()) {
                String key = rankKey(k.id(), r.id());
                live.add(key);
                if (r.id().equals(Ranks.DEFAULT)) continue;
                String source = r.name() + "|" + k.name();
                Entry e = entries.get(key);
                String role = e == null || !guildNames.containsKey(e.role()) ? null : e.role();
                if (role == null) {
                    if (r.id().equals(Ranks.TOP) && titled && e == null) continue;
                    create.add(new Create(key, rankRoleName(r.name(), k.name()), k.colour(), kRole, source));
                } else if (!e.source().equals(source)) {
                    rename.add(new Rename(key, role, guildNames.get(role), rankRoleName(r.name(), k.name()), source));
                }
            }
            for (String key : entries.keySet()) if (key.startsWith("title:" + k.id().value() + ":")) live.add(key);
        }
        for (Race r : races) {
            if (!r.kingdomless()) continue;
            String key = raceKey(r.id());
            Entry e = entries.get(key);
            String role = e == null || !guildNames.containsKey(e.role()) ? null : e.role();
            if (role == null) create.add(new Create(key, r.name(), r.colour(), null, r.name()));
            else if (!e.source().equals(r.name())) rename.add(new Rename(key, role, guildNames.get(role), r.name(), r.name()));
        }
        List<String> gone = new ArrayList<>();
        for (String key : entries.keySet()) {
            if ((key.startsWith("kingdom:") || key.startsWith("rank:") || key.startsWith("title:")) && !live.contains(key)) gone.add(key);
        }
        // A kind that is not synced is never made or renamed (owner, 2026-11-14: only kingdoms and races).
        create.removeIf(c -> !groups.contains(groupOf(c.key())));
        rename.removeIf(r -> !groups.contains(groupOf(r.key())));
        gone.removeIf(key -> !groups.contains(groupOf(key)));
        return new Plan(create, rename, gone);
    }

    /**
     * A rank with no role yet takes its kingdom's seat title role of the same name: Azurius's Queen of Azurius was
     * adopted as a title, and a Queen rank added later must hold that role, not get a second one. Bookkeeping only,
     * nothing changes in Discord, so it runs in a dry run too. True when something was linked.
     */
    public synchronized boolean shareTitles(List<Kingdom> kingdoms) {
        boolean changed = false;
        for (Kingdom k : kingdoms) {
            for (Ranks.Rank r : k.ranks()) {
                if (r.id().equals(Ranks.DEFAULT) || r.id().equals(Ranks.TOP)) continue;
                String key = rankKey(k.id(), r.id());
                if (entries.containsKey(key)) continue;
                Entry title = entries.get(titleKey(k.id(), r.name()));
                if (title == null) continue;
                entries.put(key, new Entry(title.role(), r.name() + "|" + k.name()));
                changed = true;
            }
        }
        return changed;
    }

    /**
     * Before roles are made: a server role that already has the name a new role would get, and that no entry holds, is
     * taken instead of making a second one. That covers a create Discord carried out whose reply was lost, and a role
     * staff made by hand. Bookkeeping only, so it runs in a dry run too. Returns the roles still to make.
     */
    public synchronized List<Create> adoptNamed(List<Create> creates, Map<String, String> guildNames) {
        Set<String> held = new java.util.HashSet<>();
        for (Entry e : entries.values()) held.add(e.role());
        Map<String, String> byId = new java.util.TreeMap<>(guildNames);
        List<Create> left = new ArrayList<>();
        for (Create c : creates) {
            String found = null;
            for (var g : byId.entrySet()) {
                if (!held.contains(g.getKey()) && RoleMap.lower(g.getValue()).equals(RoleMap.lower(c.name()))) {
                    found = g.getKey();
                    break;
                }
            }
            if (found == null) {
                left.add(c);
                continue;
            }
            entries.put(c.key(), new Entry(found, c.source()));
            held.add(found);
        }
        return left;
    }

    /** After a rename went through: the entry now stands for the new name. */
    public synchronized void renamed(String key, String source) {
        Entry e = entries.get(key);
        if (e != null) entries.put(key, new Entry(e.role(), source));
    }

    // ---- the file ----

    public synchronized void load(Path dir, Consumer<String> warn) {
        Path file = dir.resolve(FILE_NAME);
        if (!Files.exists(file)) return;
        try {
            JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("roles").entrySet()) {
                JsonObject o = e.getValue().getAsJsonObject();
                entries.put(e.getKey(), new Entry(o.get("role").getAsString(), o.get("source").getAsString()));
            }
            adopted = true;
        } catch (IOException | RuntimeException e) {
            warn.accept("Could not read " + file + " (" + e.getMessage() + "); Discord roles are adopted again by name. The file was left as it is.");
            entries.clear();
        }
    }

    public synchronized void save(Path dir, Consumer<String> warn) {
        JsonObject roles = new JsonObject();
        for (var e : entries.entrySet()) {
            JsonObject o = new JsonObject();
            o.addProperty("role", e.getValue().role());
            o.addProperty("source", e.getValue().source());
            roles.add(e.getKey(), o);
        }
        JsonObject root = new JsonObject();
        root.add("roles", roles);
        Path file = dir.resolve(FILE_NAME);
        try {
            Files.createDirectories(dir);
            Path tmp = dir.resolve(FILE_NAME + ".tmp");
            Files.writeString(tmp, GSON.toJson(root) + "\n", StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            warn.accept("Could not save " + file + ": " + e);
        }
    }
}
