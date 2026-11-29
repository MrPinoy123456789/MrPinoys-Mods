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

    private record Job(PlayerId player, String discord, Set<String> wanted, Set<String> keep, Consumer<Report> reply, boolean real) {
    }

    private final DiscordRest rest;
    private final String guild;
    private volatile boolean dryRun;
    private volatile java.util.function.Function<PlayerId, String> nameOf = p -> p.value().toString();
    private final RoleMap map;
    private final RoleBook book;
    private final java.nio.file.Path bookDir;
    private final Consumer<String> info;
    private final Consumer<String> warn;

    private volatile Map<String, String> idByName = Map.of();
    private volatile Map<String, String> nameById = Map.of();
    private volatile Map<String, Integer> positionById = Map.of();
    private final Set<String> told = ConcurrentHashMap.newKeySet();
    /** Roles Discord refused to make (or never answered for): not tried again until the server restarts. */
    /** When each role create last failed: skipped for {@link #CREATE_RETRY_MILLIS}, then tried again. */
    private final java.util.Map<String, Long> failedCreates = new ConcurrentHashMap<>();
    static final long CREATE_RETRY_MILLIS = 10 * 60_000L;

    /** True when a create that failed at {@code failedAt} (null: never failed) may be tried again at {@code now}. */
    static boolean createDue(Long failedAt, long now) {
        return failedAt == null || now - failedAt >= CREATE_RETRY_MILLIS;
    }
    private final AtomicBoolean reconciling = new AtomicBoolean();
    private final Map<PlayerId, Set<String>> pushed = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<Job> queue = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean busy = new AtomicBoolean();
    private final Set<String> refused = ConcurrentHashMap.newKeySet();

    /**
     * @param book    the roles by Charter id ({@link RoleBook}), loaded already; adopted from {@code map} on first use
     * @param bookDir where the book is saved (the world's charter folder)
     */
    public RoleSync(DiscordRest rest, String guild, boolean dryRun, RoleMap map, RoleBook book, java.nio.file.Path bookDir,
                    Consumer<String> info, Consumer<String> warn) {
        this.rest = rest;
        this.guild = guild;
        this.dryRun = dryRun;
        this.map = map;
        this.book = book;
        this.bookDir = bookDir;
        this.info = info;
        this.warn = warn;
    }

    public boolean dryRun() {
        return dryRun;
    }

    /** Switch between dry and real while running: a staff command, so rolling out needs no restart. */
    public void setDryRun(boolean dry) {
        dryRun = dry;
        pushed.clear();
    }

    /** How a player is named in the log lines (their Minecraft name). */
    public void names(java.util.function.Function<PlayerId, String> nameOf) {
        this.nameOf = nameOf;
    }

    public RoleMap map() {
        return map;
    }

    public RoleBook book() {
        return book;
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
            Map<String, Integer> positions = new ConcurrentHashMap<>();
            for (JsonElement e : found.getAsJsonArray()) {
                var o = e.getAsJsonObject();
                String id = o.get("id").getAsString();
                String name = o.get("name").getAsString();
                byId.put(id, name);
                positions.put(id, o.has("position") ? o.get("position").getAsInt() : 0);
                byName.putIfAbsent(RoleMap.lower(name), id);
            }
            positionById = positions;
            nameById = byId;
            idByName = byName;
            if (told.add("loaded")) {
                List<String> missing = new ArrayList<>();
                for (String ref : map.named()) if (id(ref) == null) missing.add(ref);
                if (!missing.isEmpty()) warn.accept("Discord role sync: no role in the server for " + String.join(", ", missing) + ".");
                info.accept("Discord role sync " + (dryRun ? "(dry run) " : "") + "knows " + byId.size() + " roles.");
            }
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

    /** The server's roles as the book reads them. */
    public List<RoleBook.GuildRole> guildRoles() {
        List<RoleBook.GuildRole> out = new ArrayList<>();
        for (var e : nameById.entrySet()) out.add(new RoleBook.GuildRole(e.getKey(), e.getValue(), positionById.getOrDefault(e.getKey(), 0)));
        return out;
    }

    /** On the server thread, once the roles are read: on the very first run, fill the book from the names file. */
    public void adoptIfNew(List<RoleBook.Kingdom> kingdoms, List<RoleBook.Race> races) {
        if (!ready()) return;
        if (book.adopted()) {
            // A race made after the first run (createrace) still takes the role named for it, or one made by hand.
            if (book.adoptRaces(map, races, guildRoles())) {
                book.save(bookDir, warn);
                info.accept("Discord role sync adopted a role for a new race.");
            }
            return;
        }
        book.adopt(map, kingdoms, races, guildRoles());
        book.save(bookDir, warn);
        info.accept("Discord role sync adopted " + book.size() + " roles from " + RoleMap.FILE_NAME + " by id.");
    }

    /**
     * On the server thread: make a role for every kingdom and rank that has none, and rename a role whose kingdom or
     * rank was renamed in Charter. A dry run only logs it (each change once). Roles are never deleted; a kingdom or
     * rank that is gone keeps its role, with one log line.
     */
    public void reconcile(List<RoleBook.Kingdom> kingdoms, List<RoleBook.Race> races) {
        if (!ready() || !book.adopted()) return;
        if (book.shareTitles(kingdoms)) book.save(bookDir, warn);
        RoleBook.Plan plan = book.plan(kingdoms, races, nameById);
        for (String key : plan.gone()) {
            if (told.add("gone:" + key)) info.accept("Discord role sync: " + key + " is gone from Charter; its role " + name(book.role(key)) + " is left for staff.");
        }
        // A role that already exists by name is taken, not made twice (a create whose reply timed out made it).
        List<RoleBook.Create> creates = book.adoptNamed(plan.create(), nameById);
        if (creates.size() < plan.create().size()) {
            book.save(bookDir, warn);
            info.accept("Discord role sync took over " + (plan.create().size() - creates.size()) + " existing role(s) by name.");
        }
        creates = new ArrayList<>(creates);
        long now = System.currentTimeMillis();
        creates.removeIf(c -> !createDue(failedCreates.get(c.key()), now));
        if (creates.isEmpty() && plan.rename().isEmpty()) return;
        if (dryRun) {
            for (RoleBook.Create c : creates) {
                if (told.add("create:" + c.key() + ":" + c.name())) info.accept("Discord roles (dry run): would make the role " + c.name() + ".");
            }
            for (RoleBook.Rename r : plan.rename()) {
                if (told.add("rename:" + r.key() + ":" + r.to())) info.accept("Discord roles (dry run): would rename " + r.from() + " to " + r.to() + ".");
            }
            return;
        }
        if (!reconciling.compareAndSet(false, true)) return;
        CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
        int[] count = {nameById.size()};
        for (RoleBook.Create c : creates) {
            chain = chain.thenCompose(x -> {
                if (count[0] >= RoleBook.ROLE_CAP) {
                    if (told.add("cap")) warn.accept("Discord role sync: the server has " + count[0] + " roles; no new ones past " + RoleBook.ROLE_CAP + ".");
                    return CompletableFuture.completedFuture(null);
                }
                return rest.createRole(guild, c.name(), c.colour()).thenCompose(made -> {
                    if (made == null) {
                        // Refused, or no answer: never retried every sweep. The roles are read again below, so a create
                        // that did go through is taken by name on the next pass.
                        failedCreates.put(c.key(), System.currentTimeMillis());
                        warn.accept("Discord role sync could not make the role " + c.name() + "; it is tried again in 10 minutes.");
                        return CompletableFuture.completedFuture(null);
                    }
                    failedCreates.remove(c.key());
                    count[0]++;
                    book.put(c.key(), made, c.source());
                    info.accept("Discord role sync made the role " + c.name() + ".");
                    String under = c.under() != null ? c.under() : lowestKingdomRole();
                    Integer at = under == null ? null : positionById.get(under);
                    return at == null ? CompletableFuture.completedFuture(null) : rest.moveRole(guild, made, at).thenApply(ok -> null);
                });
            });
        }
        for (RoleBook.Rename r : plan.rename()) {
            chain = chain.thenCompose(x -> rest.renameRole(guild, r.role(), r.to()).thenApply(ok -> {
                if (Boolean.TRUE.equals(ok)) {
                    book.renamed(r.key(), r.source());
                    info.accept("Discord role sync renamed " + r.from() + " to " + r.to() + ".");
                }
                return null;
            }));
        }
        chain.whenComplete((x, e) -> {
            if (e != null) warn.accept("Discord role sync could not finish making roles: " + e);
            book.save(bookDir, warn);
            loadRoles().whenComplete((y, f) -> reconciling.set(false));
        });
    }

    /** The lowest role that stands for a kingdom: new kingdoms go just under it. */
    private String lowestKingdomRole() {
        String best = null;
        for (String id : book.kingdomRoles()) {
            Integer p = positionById.get(id);
            if (p != null && (best == null || p < positionById.get(best))) best = id;
        }
        return best;
    }

    /** On the server thread: queue this player if what they should hold changed (or always, when forced). */
    public void offer(PlayerId player, String discord, RoleBook.Who who, boolean force, Consumer<Report> reply) {
        offer(player, discord, who, force, reply, false);
    }

    /** As above; {@code real} changes this one member's roles even while the mode is dry (a staff sample). */
    public void offer(PlayerId player, String discord, RoleBook.Who who, boolean force, Consumer<Report> reply, boolean real) {
        if (!ready() || !book.adopted()) return;
        Set<String> wanted = new LinkedHashSet<>();
        for (String id : book.wanted(who)) if (nameById.containsKey(id)) wanted.add(id);
        if (!force && wanted.equals(pushed.get(player))) return;
        queue.add(new Job(player, discord, wanted, book.keep(who), reply, real));
        pump();
    }

    /** A Discord account no longer speaks for this player: take every named role off it. */
    public void cleared(PlayerId player, String discord) {
        pushed.remove(player);
        if (!ready()) return;
        queue.add(new Job(null, discord, Set.of(), Set.of(), null, false));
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
                if (job.player() != null) {
                    pushed.put(job.player(), job.wanted());
                    info.accept(charter.mc.JoinFlow.line(charter.mc.JoinFlow.who(nameOf.apply(job.player()), job.discord()),
                            "roles not synced, not in the Discord server"));
                }
                return CompletableFuture.completedFuture(new Report(Result.NOT_MEMBER, List.of(), List.of()));
            }
            Set<String> held = new LinkedHashSet<>();
            for (JsonElement r : member.getAsJsonObject().getAsJsonArray("roles")) held.add(r.getAsString());
            Set<String> managed = new LinkedHashSet<>(book.roleIds());
            managed.removeAll(job.keep());
            RoleMap.Plan plan = RoleMap.plan(held, job.wanted(), managed);
            List<String> added = names(plan.add());
            List<String> removed = names(plan.remove());
            if (plan.empty()) {
                if (job.player() != null) pushed.put(job.player(), job.wanted());
                return CompletableFuture.completedFuture(new Report(Result.SAME, added, removed));
            }
            String who = job.discord();
            String label = (job.player() == null ? "" : nameOf.apply(job.player()) + " ") + "(" + who + ")";
            if (dryRun && !job.real()) {
                info.accept((job.player() == null ? "" : charter.mc.JoinFlow.PREFIX) + "Discord roles (dry run) for " + label + ": add " + list(added) + "; remove " + list(removed) + ".");
                if (job.player() != null) pushed.put(job.player(), job.wanted());
                return CompletableFuture.completedFuture(new Report(Result.WOULD_CHANGE, added, removed));
            }
            CompletableFuture<Boolean> chain = CompletableFuture.completedFuture(true);
            for (String role : plan.add()) chain = chain.thenCompose(ok -> change(who, role, true).thenApply(r -> ok && r));
            for (String role : plan.remove()) chain = chain.thenCompose(ok -> change(who, role, false).thenApply(r -> ok && r));
            return chain.thenApply(ok -> {
                if (job.player() != null && ok) pushed.put(job.player(), job.wanted());
                if (job.player() != null && !ok) pushed.remove(job.player());
                info.accept((job.player() == null ? "" : charter.mc.JoinFlow.PREFIX) + "Discord roles for " + label + ": added " + list(added) + "; removed " + list(removed) + ".");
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
