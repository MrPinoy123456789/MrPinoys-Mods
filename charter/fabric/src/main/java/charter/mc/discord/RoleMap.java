package charter.mc.discord;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * {@code config/charter/discord-roles.json}: which Discord role stands for which Charter fact. A role is named by its
 * Discord name or its id. Only the roles named here are ever added or removed by Charter: anything else a member
 * holds in Discord is never touched. Charter wins for the roles named here.
 *
 * <pre>
 *   kingdoms   kingdom name to role             a member of that kingdom (or one of its sub-factions)
 *   races      race's kingdom name to role      a player of that race, member or not
 *   ranks      kingdom name, then rank to role  the rank as players see it (a seat title in place of the top rank)
 *   mercenary                                   a mercenary (no kingdom, a race chosen)
 *   commoners                                   the default rank of a kingdom named in kingdoms, or no kingdom and not a mercenary
 *   prisoner                                    held in custody, a cell or on a tether
 *   executed                                    standing out an execution wait
 * </pre>
 *
 * Names match without regard to case. A missing file is written with the Kingdoms Of Fantasy roles as of
 * 2026-11-11.
 */
public final class RoleMap {

    public static final String FILE_NAME = "discord-roles.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public Map<String, String> kingdoms = new LinkedHashMap<>();
    public Map<String, String> races = new LinkedHashMap<>();
    public Map<String, Map<String, String>> ranks = new LinkedHashMap<>();
    public String mercenary = "";
    public String commoners = "";
    public String prisoner = "";
    public String executed = "";

    /** What Charter knows about one player, worked out on the server thread. Null kingdom or race: none. */
    public record Facts(String kingdom, String race, String rank, boolean defaultRank, boolean mercenary,
                        boolean prisoner, boolean executed) {
    }

    /** The roles to add and to remove for one member. */
    public record Plan(Set<String> add, Set<String> remove) {
        public boolean empty() {
            return add.isEmpty() && remove.isEmpty();
        }
    }

    /** The role names (or ids) this player should hold, as written in the file. */
    public Set<String> wanted(Facts f) {
        Set<String> out = new LinkedHashSet<>();
        String kingdomRole = find(kingdoms, f.kingdom());
        add(out, kingdomRole);
        if (f.kingdom() == null && f.mercenary()) add(out, mercenary);
        add(out, find(races, f.race()));
        if (f.kingdom() != null) {
            Map<String, String> ladder = findMap(ranks, f.kingdom());
            if (ladder != null) add(out, find(ladder, f.rank()));
        }
        boolean commoner = f.kingdom() == null ? !f.mercenary() : f.defaultRank() && kingdomRole != null;
        if (commoner) add(out, commoners);
        if (f.prisoner()) add(out, prisoner);
        if (f.executed()) add(out, executed);
        return out;
    }

    /** Every role named anywhere in the file: the only roles Charter may ever take away. */
    public Set<String> named() {
        Set<String> out = new LinkedHashSet<>();
        kingdoms.values().forEach(v -> add(out, v));
        races.values().forEach(v -> add(out, v));
        ranks.values().forEach(m -> m.values().forEach(v -> add(out, v)));
        for (String v : new String[] {mercenary, commoners, prisoner, executed}) add(out, v);
        return out;
    }

    /**
     * What to change: add what is wanted and missing; remove what is held, named in the file and not wanted. A role
     * the file does not name is never in {@code remove}.
     */
    public static Plan plan(Set<String> held, Set<String> wanted, Set<String> managed) {
        Set<String> add = new LinkedHashSet<>(wanted);
        add.removeAll(held);
        Set<String> remove = new LinkedHashSet<>();
        for (String r : held) if (managed.contains(r) && !wanted.contains(r)) remove.add(r);
        return new Plan(add, remove);
    }

    private static void add(Set<String> out, String role) {
        if (role != null && !role.isBlank()) out.add(role.strip());
    }

    static String find(Map<String, String> map, String key) {
        if (key == null || map == null) return null;
        for (var e : map.entrySet()) if (e.getKey().strip().equalsIgnoreCase(key.strip())) return e.getValue();
        return null;
    }

    private static Map<String, String> findMap(Map<String, Map<String, String>> map, String key) {
        for (var e : map.entrySet()) if (e.getKey().strip().equalsIgnoreCase(key.strip())) return e.getValue();
        return null;
    }

    static String lower(String s) {
        return s.strip().toLowerCase(Locale.ROOT);
    }

    // ---- the file ----

    /** The Kingdoms Of Fantasy roles as they stood on 2026-11-11. */
    public static RoleMap kingdomsOfFantasy() {
        RoleMap m = new RoleMap();
        for (String k : new String[] {"Aurelia", "Azrak", "Azurius", "Everdelle", "Faeloria"}) m.kingdoms.put(k, k);
        m.races.put("Aurelia", "Human");
        m.races.put("Azrak", "Dwarfs");
        m.races.put("Azurius", "Merfolk");
        m.races.put("Everdelle", "Fairy");
        m.races.put("Faeloria", "Fae");
        of(m, "Azurius", "King", "Queen", "Prince", "Princess", "Royal Advisor", "Royal Forgemaster", "Royal Guard Captain",
                "Royal Artisan");
        of(m, "Faeloria", "King", "Queen", "Prince", "Princess", "Royal Steward", "Royal Commander", "Royal Guard",
                "Royal Builder");
        of(m, "Everdelle", "King", "Queen", "Prince", "Princess", "High Warden", "Court Oracle", "Gilded Keeper", "High Lord",
                "High Lady", "Fairy Sentinel");
        of(m, "Aurelia", "King", "Queen", "Prince", "Princess", "Imperial Guard", "Royal Guard", "Royal Treasurer", "Royal Court");
        Map<String, String> azrak = new LinkedHashMap<>();
        azrak.put("Emperor", "Emperor of Azrak");
        azrak.put("2nd in Command", "2nd in Command");
        azrak.put("Royal Guard", "Azrak Royal Guard");
        azrak.put("Master Blacksmith", "Azrak Master Blacksmith");
        azrak.put("Propaganda Director", "Propaganda Director of Azrak");
        m.ranks.put("Azrak", azrak);
        m.mercenary = "Mercenary";
        m.commoners = "Commoners";
        m.prisoner = "Prisoner";
        m.executed = "Executed";
        return m;
    }

    private static void of(RoleMap m, String kingdom, String... titles) {
        Map<String, String> ladder = new LinkedHashMap<>();
        for (String t : titles) ladder.put(t, t + " of " + kingdom);
        m.ranks.put(kingdom, ladder);
    }

    /** Read the file, writing the default first if it is missing. Null when it does not parse: role sync stays off. */
    public static RoleMap readOrCreate(Path dir, Consumer<String> info, Consumer<String> warn) {
        Path file = dir.resolve(FILE_NAME);
        if (!Files.exists(file)) {
            RoleMap defaults = kingdomsOfFantasy();
            try {
                Files.createDirectories(dir);
                Files.writeString(file, GSON.toJson(defaults) + "\n", StandardCharsets.UTF_8);
                info.accept("Wrote " + file + " with the Kingdoms Of Fantasy roles. Check it before turning roleSync on.");
            } catch (IOException e) {
                warn.accept("Could not write " + file + " (" + e.getMessage() + ").");
            }
            return defaults;
        }
        try {
            RoleMap read = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), RoleMap.class);
            if (read == null) return new RoleMap();
            if (read.kingdoms == null) read.kingdoms = new LinkedHashMap<>();
            if (read.races == null) read.races = new LinkedHashMap<>();
            if (read.ranks == null) read.ranks = new LinkedHashMap<>();
            read.ranks.values().removeIf(java.util.Objects::isNull);
            return read;
        } catch (IOException | JsonParseException e) {
            warn.accept("Could not read " + file + " (" + e.getMessage() + "); Discord role sync stays off. The file was left as it is.");
            return null;
        }
    }
}
