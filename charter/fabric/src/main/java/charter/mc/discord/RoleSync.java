package charter.mc.discord;

import charter.id.PlayerId;
import com.google.gson.JsonElement;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Keeps linked members' Discord roles in step with Charter, one member at a time so Discord's rate limits are never
 * pushed. The server thread works out what each player should hold ({@link #offer}); this class reads the member's
 * roles, plans the change with {@link RoleMap#plan} and makes it, or in a dry run only says what it would do.
 *
 * <p>A player is only queued when what they should hold changed since the last push, so a sweep every half minute is
 * cheap. {@link #forget} makes the next sweep look at everyone again, which also undoes hand edits in Discord.
 */
public final class RoleSync {

    /** What a sync of one member came to, for an admin who asked. */
    public enum Result { CHANGED, WOULD_CHANGE, SAME, NOT_MEMBER, FAILED }

    /** The outcome and the role names added and removed (or that would be). */
    public record Report(Result result, List<String> added, List<String> removed) {
    }

    private record Job(PlayerId player, String discord, Set<String> wanted, Consumer<Report> reply) {
    }

    private final DiscordRest rest;
    private final String guild;
    private final boolean dryRun;
    private final RoleMap map;
    private final Consumer<String> info;
    private final Consumer<String> warn;

    private volatile Map<String, String> idByName = Map.of();
    private volatile Map<String, String> nameById = Map.of();
    private final Map<PlayerId, Set<String>> pushed = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<Job> queue = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean busy = new AtomicBoolean();
    private final Set<String> refused = ConcurrentHashMap.newKeySet();

    public RoleSync(DiscordRest rest, String guild, boolean dryRun, RoleMap map, Consumer<String> info, Consumer<String> warn) {
        this.rest = rest;
        this.guild = guild;
        this.dryRun = dryRun;
        this.map = map;
        this.info = info;
        this.warn = warn;
    }

    public boolean dryRun() {
        return dryRun;
    }

    public RoleMap map() {
        return map;
    }

    /** True once the server's roles have been read. */
    public boolean ready() {
        return !idByName.isEmpty();
    }

    /** Reads the server's roles. Names in the file that match no role are reported once. */
    public CompletableFuture<Void> loadRoles() {
        return rest.roles(guild).thenAccept(found -> {
            if (found == null || !found.isJsonArray()) {
                warn.accept("Discord role sync: could not read the server's roles. Is the bot in the server?");
                return;
            }
            Map<String, String> byName = new ConcurrentHashMap<>();
            Map<String, String> byId = new ConcurrentHashMap<>();
            for (JsonElement e : found.getAsJsonArray()) {
                var o = e.getAsJsonObject();
                String id = o.get("id").getAsString();
                String name = o.get("name").getAsString();
                byId.put(id, name);
                byName.putIfAbsent(RoleMap.lower(name), id);
            }
            nameById = byId;
            idByName = byName;
            List<String> missing = new ArrayList<>();
            for (String ref : map.named()) if (id(ref) == null) missing.add(ref);
            if (!missing.isEmpty()) warn.accept("Discord role sync: no role in the server for " + String.join(", ", missing) + ".");
            info.accept("Discord role sync " + (dryRun ? "(dry run) " : "") + "knows " + byId.size() + " roles.");
        });
    }

    /** The role id a name or id in the file stands for, or null when the server has no such role. */
    public String id(String ref) {
        if (ref == null || ref.isBlank()) return null;
        String s = ref.strip();
        if (nameById.containsKey(s)) return s;
        return idByName.get(RoleMap.lower(s));
    }

    public String name(String id) {
        return nameById.getOrDefault(id, id);
    }

    private Set<String> ids(Set<String> refs) {
        Set<String> out = new LinkedHashSet<>();
        for (String r : refs) {
            String id = id(r);
            if (id != null) out.add(id);
        }
        return out;
    }

    /** On the server thread: queue this player if what they should hold changed (or always, when forced). */
    public void offer(PlayerId player, String discord, RoleMap.Facts facts, boolean force, Consumer<Report> reply) {
        if (!ready()) return;
        Set<String> wanted = ids(map.wanted(facts));
        if (!force && wanted.equals(pushed.get(player))) return;
        queue.add(new Job(player, discord, wanted, reply));
        pump();
    }

    /** A Discord account no longer speaks for this player: take every named role off it. */
    public void cleared(PlayerId player, String discord) {
        pushed.remove(player);
        if (!ready()) return;
        queue.add(new Job(null, discord, Set.of(), null));
        pump();
    }

    /** The next sweep looks at everyone again. */
    public void forget() {
        pushed.clear();
    }

    private void pump() {
        if (!busy.compareAndSet(false, true)) return;
        Job job = queue.poll();
        if (job == null) {
            busy.set(false);
            if (!queue.isEmpty()) pump();
            return;
        }
        run(job).whenComplete((report, error) -> {
            if (error != null) warn.accept("Discord role sync failed: " + error);
            if (job.reply() != null) job.reply().accept(report != null ? report : new Report(Result.FAILED, List.of(), List.of()));
            busy.set(false);
            pump();
        });
    }

    private CompletableFuture<Report> run(Job job) {
        return rest.member(guild, job.discord()).thenCompose(member -> {
            if (member == null || !member.isJsonObject() || !member.getAsJsonObject().has("roles")) {
                if (job.player() != null) pushed.put(job.player(), job.wanted());
                return CompletableFuture.completedFuture(new Report(Result.NOT_MEMBER, List.of(), List.of()));
            }
            Set<String> held = new LinkedHashSet<>();
            for (JsonElement r : member.getAsJsonObject().getAsJsonArray("roles")) held.add(r.getAsString());
            RoleMap.Plan plan = RoleMap.plan(held, job.wanted(), ids(map.named()));
            List<String> added = names(plan.add());
            List<String> removed = names(plan.remove());
            if (plan.empty()) {
                if (job.player() != null) pushed.put(job.player(), job.wanted());
                return CompletableFuture.completedFuture(new Report(Result.SAME, added, removed));
            }
            String who = job.discord();
            if (dryRun) {
                info.accept("Discord roles (dry run) for " + who + ": add " + list(added) + "; remove " + list(removed) + ".");
                if (job.player() != null) pushed.put(job.player(), job.wanted());
                return CompletableFuture.completedFuture(new Report(Result.WOULD_CHANGE, added, removed));
            }
            CompletableFuture<Boolean> chain = CompletableFuture.completedFuture(true);
            for (String role : plan.add()) chain = chain.thenCompose(ok -> change(who, role, true).thenApply(r -> ok && r));
            for (String role : plan.remove()) chain = chain.thenCompose(ok -> change(who, role, false).thenApply(r -> ok && r));
            return chain.thenApply(ok -> {
                if (job.player() != null && ok) pushed.put(job.player(), job.wanted());
                if (job.player() != null && !ok) pushed.remove(job.player());
                info.accept("Discord roles for " + who + ": added " + list(added) + "; removed " + list(removed) + ".");
                return new Report(ok ? Result.CHANGED : Result.FAILED, added, removed);
            });
        });
    }

    private CompletableFuture<Boolean> change(String user, String role, boolean give) {
        if (refused.contains(role)) return CompletableFuture.completedFuture(false);
        return rest.setRole(guild, user, role, give).thenApply(status -> {
            if (status / 100 == 2) return true;
            if (status == 403 && refused.add(role)) {
                warn.accept("Discord role sync: the bot may not give or take " + name(role)
                        + ". Give it Manage Roles and drag its role above that one. Skipped until the server restarts.");
            } else if (status != 403) {
                warn.accept("Discord role sync: " + (give ? "giving " : "taking ") + name(role) + " answered " + status + ".");
            }
            return false;
        });
    }

    private List<String> names(Set<String> ids) {
        List<String> out = new ArrayList<>();
        for (String id : ids) out.add(name(id));
        return out;
    }

    private static String list(List<String> names) {
        return names.isEmpty() ? "nothing" : String.join(", ", names);
    }
}
