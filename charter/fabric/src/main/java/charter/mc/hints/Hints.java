package charter.mc.hints;

import charter.gov.HintBook;
import charter.grant.AuthorityResolver;
import charter.grant.Power;
import charter.grant.ScopeNeed;
import charter.grant.Who;
import charter.history.History;
import charter.id.CoreId;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.land.Core;
import charter.land.CoreKind;
import charter.land.LandEvents;
import charter.mc.CharterMod;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.land.Crossings;
import charter.mc.land.Fixtures;
import charter.mc.land.Protection;
import charter.org.MemberRecord;
import charter.org.Organization;
import charter.siege.SiegeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The world hints (docs/2026-11-04-world-hints-and-primer-tab.md): one action bar line the first time a player is in
 * the situation a kingdom mechanic applies. The first death, the first step into another kingdom's keep, the first
 * raider camp or wild lodestone or Nexus nearby, the first Sovereign paid out, two minutes in the wild with the power
 * to claim an outpost and none held, the first war declared on their kingdom, and a Chronicle entry about their
 * kingdom while they were away. Doing the thing marks it learned (the pages and the events call {@link #learn}), and
 * {@link HintBook} keeps it to one line a minute, three shows at most, never in a fight and never under a siege.
 *
 * <p>Position triggers run on the land poll {@link Crossings} already runs ({@link #poll}); event triggers hook where
 * the thing already happens and leave a pending line that the poll shows at the next quiet moment. The line goes out
 * through {@code Notices.Messenger.hint}: the action bar, online only, never mailed. Marks are saved with the state
 * ({@link HintStore}) when one changes.
 */
public final class Hints {

    /** Ticks after a hit in which no hint shows. */
    static final int COMBAT_TICKS = 60;
    /** Blocks from a raider camp's banner chunk centre that count as near it. */
    static final double CAMP_RANGE = 40;
    /** Blocks from a wild lodestone or a Nexus that count as near it. */
    static final double NEAR_RANGE = 16;
    /** Blocks from the death spot that count as having come back for one's things. */
    static final double DEATH_RANGE = 8;
    /** Ticks in the wild before the outpost hint (two minutes). */
    static final long WILD_TICKS = 2400;
    /** Ticks a pending event hint keeps trying before it is dropped (three minutes). */
    static final long PENDING_TICKS = 3600;
    /** Every how many polls the lodestone scan runs (the poll is every ten ticks). */
    static final int SCAN_EVERY_POLLS = 4;
    /** How far up and down the lodestone scan looks. */
    static final int SCAN_Y = 6;

    /** What this tick knows about a player: the counters the triggers read. */
    static final class Watch {
        long hurtAt = Long.MIN_VALUE;
        long wildTicks;
        int polls;
        String deathDimension;
        double deathX, deathY, deathZ;
        int sovereigns = -1;
        /** Pending event hints: id to the line and the tick it stops trying. */
        final Map<String, Pending> pending = new LinkedHashMap<>();
    }

    record Pending(String line, long until) {
    }

    private static final Map<UUID, Watch> WATCH = new HashMap<>();
    private static long every = HintBook.EVERY;
    private static long gap = HintBook.GAP;

    private Hints() {
    }

    static void register() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            if (!CharterServer.running()) return;
            CharterServer.runtime().state.history.listen(Hints::onHistory);
            WATCH.clear();
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> WATCH.clear());
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> WATCH.remove(handler.player.getUUID()));
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            if (entity instanceof ServerPlayer player) hurt(player);
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayer player) died(player);
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (level.isClientSide() || hand != InteractionHand.MAIN_HAND || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
            if (!CharterServer.running()) return InteractionResult.PASS;
            if (isWildLodestone(CharterServer.runtime(), level.getBlockState(hit.getBlockPos()), level, hit.getBlockPos())) {
                learn(sp, HintBook.LODESTONE);
            }
            return InteractionResult.PASS;
        });
    }

    // ---- the books ----

    private static CharterRuntime rt() {
        return CharterServer.runtime();
    }

    /** This player's marks. */
    public static HintBook book(UUID player) {
        HintBook book = HintStore.of(rt().state).book(player);
        book.cadence(every, gap);
        return book;
    }

    /** A shorter cadence for every book, for tests that cannot wait a minute between lines. */
    public static void cadence(long everyTicks, long gapTicks) {
        every = everyTicks;
        gap = gapTicks;
        if (CharterServer.running()) for (HintBook b : HintStore.of(rt().state).all()) b.cadence(every, gap);
    }

    static Watch watch(UUID player) {
        return WATCH.computeIfAbsent(player, k -> new Watch());
    }

    // ---- showing ----

    /** A fight, or a siege on the keep the player stands in: the hint yields. */
    static boolean busy(CharterRuntime rt, ServerPlayer player, long now) {
        Watch w = watch(player.getUUID());
        if (w.hurtAt != Long.MIN_VALUE && now - w.hurtAt < COMBAT_TICKS) return true;
        var ref = rt.claims.at(Protection.dimension(player.level()), player.chunkPosition().x(), player.chunkPosition().z());
        return ref != null && ref.core() != null && rt.state.wars.opened(ref.core());
    }

    /** A hit from anything: no hint for a moment. Public so a test can drive it. */
    public static void hurt(ServerPlayer player) {
        watch(player.getUUID()).hurtAt = tick(player);
    }

    private static long tick(ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        return server == null ? 0 : server.getTickCount();
    }

    /** Tries a hint now; true when the line went out. */
    static boolean show(ServerPlayer player, String id, String line, long now) {
        if (line == null || !CharterServer.running()) return false;
        CharterRuntime rt = rt();
        if (!book(player.getUUID()).show(id, now, busy(rt, player, now))) return false;
        rt.notices.hint(new PlayerId(player.getUUID()), line);
        rt.save();
        return true;
    }

    /** Leaves an event hint for the poll to show at the next quiet moment; nothing when it is learned or spent. */
    static void later(ServerPlayer player, String id, String line, long now) {
        if (line == null || !book(player.getUUID()).live(id)) return;
        watch(player.getUUID()).pending.put(id, new Pending(line, now + PENDING_TICKS));
    }

    /** For tests: where this player last died, as "dimension x y z", or null. */
    public static String deathSpot(UUID player) {
        Watch w = WATCH.get(player);
        return w == null || w.deathDimension == null ? null : w.deathDimension + " " + w.deathX + " " + w.deathY + " " + w.deathZ;
    }

    /** For tests: whether an event hint waits to show for this player. */
    public static boolean pending(UUID player, String id) {
        Watch w = WATCH.get(player);
        return w != null && w.pending.containsKey(id);
    }

    // ---- learning ----

    /** The player did the thing: the hint never shows again, and the Primer section it earns is written. */
    public static void learn(ServerPlayer player, String id) {
        if (!CharterServer.running()) return;
        HintBook book = book(player.getUUID());
        String section = HintBook.sectionOf(id);
        boolean wasWritten = section != null && book.written(section);
        if (!book.learn(id)) return;
        Watch w = WATCH.get(player.getUUID());
        if (w != null) w.pending.remove(id);
        rt().save();
        if (section != null && !wasWritten) PrimerPage.announce(player);
    }

    /** As {@link #learn(ServerPlayer, String)} for a player known by id; nothing happens while they are offline. */
    public static void learn(PlayerId player, String id) {
        MinecraftServer server = CharterServer.server();
        ServerPlayer sp = server == null ? null : server.getPlayerList().getPlayer(player.value());
        if (sp != null) learn(sp, id);
    }

    /** True once this player has learned the hint (for tests). */
    public static boolean learned(UUID player, String id) {
        return CharterServer.running() && book(player).learned(id);
    }

    // ---- the events ----

    static void died(ServerPlayer player) {
        if (!CharterServer.running()) return;
        Watch w = watch(player.getUUID());
        w.deathDimension = Protection.dimension(player.level());
        w.deathX = player.getX();
        w.deathY = player.getY();
        w.deathZ = player.getZ();
        later(player, HintBook.DEATH, Text.get("hint.death"), tick(player));
    }

    /** A treasury paid this player in coin: the first time, say what a Sovereign is. */
    public static void paid(ServerPlayer player) {
        if (!CharterServer.running() || rt().knobs.sovereignItem == null || rt().knobs.sovereignItem.isBlank()) return;
        later(player, HintBook.SOVEREIGN, Text.get("hint.sovereign"), tick(player));
    }

    /** A player joined; a Chronicle entry about their kingdom while they were away leaves a line for the poll. */
    public static void joined(ServerPlayer player) {
        if (!CharterServer.running()) return;
        if (rt().mail.takeChronicle(new PlayerId(player.getUUID()))) later(player, HintBook.CHRONICLE, Text.get("hint.chronicle"), tick(player));
    }

    /** The player's own Nexus was used. */
    public static void usedNexus(ServerPlayer player) {
        learn(player, HintBook.NEXUS);
    }

    /** History listener: war declared, an outpost claimed, a raider camp broken, and entries for players who are away. */
    static void onHistory(History.Entry entry) {
        if (!CharterServer.running()) return;
        CharterRuntime rt = rt();
        MinecraftServer server = CharterServer.server();
        if (server == null) return;
        long now = server.getTickCount();
        switch (entry.event()) {
            case SiegeEvents.WarDeclared e -> {
                for (PlayerId member : faction(rt, e.defender())) {
                    ServerPlayer sp = server.getPlayerList().getPlayer(member.value());
                    if (sp != null) later(sp, HintBook.WAR, Text.get("hint.war"), now);
                }
            }
            case LandEvents.CampPlanted e -> {
                PlayerId actor = actor(entry);
                if (actor != null) learn(actor, HintBook.OUTPOST);
                // Members who stood with the one who planted it helped claim it.
                for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
                    if (!faction(rt, e.org()).contains(new PlayerId(sp.getUUID()))) continue;
                    if (within(sp, e.center().dimension(), e.center().x() * 16 + 8, e.center().z() * 16 + 8, CAMP_RANGE)) learn(sp, HintBook.OUTPOST);
                }
            }
            case LandEvents.CoreLost e -> {
                if (e.kind() != CoreKind.CAMP || !rt.state.orgIncludingDissolved(e.org()).map(o -> o.npc).orElse(false)) return;
                for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
                    if (within(sp, e.center().dimension(), e.center().x() * 16 + 8, e.center().z() * 16 + 8, CAMP_RANGE)) learn(sp, HintBook.CAMP);
                }
            }
            default -> {
            }
        }
        // A tale about a kingdom while one of its members is away: the hint waits for their next join.
        if (entry.admin()) return;
        for (OrgId org : involvedOrgs(rt, entry.event())) {
            for (PlayerId member : faction(rt, org)) {
                if (server.getPlayerList().getPlayer(member.value()) == null) rt.mail.noteChronicle(member);
            }
        }
    }

    private static PlayerId actor(History.Entry entry) {
        String actor = entry.actor();
        if (actor == null) return null;
        try {
            return new PlayerId(UUID.fromString(actor.startsWith("player:") ? actor.substring(7) : actor));
        } catch (IllegalArgumentException notAPlayer) {
            return null;
        }
    }

    /** Every member of the faction an organization belongs to: its top organization and all below it. */
    static Set<PlayerId> faction(CharterRuntime rt, OrgId org) {
        Set<PlayerId> out = new LinkedHashSet<>();
        if (org == null || rt.state.org(org).isEmpty()) return out;
        OrgId root = rt.state.root(org);
        for (MemberRecord m : rt.state.members(root)) out.add(m.player());
        for (OrgId below : rt.state.descendants(root)) for (MemberRecord m : rt.state.members(below)) out.add(m.player());
        return out;
    }

    /** The organizations an event names, directly, through a party, or through one of their cores. */
    static Set<OrgId> involvedOrgs(CharterRuntime rt, Object event) {
        Set<OrgId> out = new LinkedHashSet<>();
        if (!event.getClass().isRecord()) return out;
        for (RecordComponent c : event.getClass().getRecordComponents()) {
            Object value;
            try {
                c.getAccessor().setAccessible(true);
                value = c.getAccessor().invoke(event);
            } catch (ReflectiveOperationException | RuntimeException e) {
                continue;
            }
            if (value instanceof OrgId org) out.add(org);
            else if (value instanceof charter.contract.Party p && p.org() != null) out.add(p.org());
            else if (value instanceof CoreId core) rt.state.core(core).ifPresent(k -> out.add(k.owner));
            else if (value instanceof Collection<?> items) for (Object o : items) if (o instanceof OrgId org) out.add(org);
        }
        return out;
    }

    // ---- the poll ----

    /**
     * The land poll told us where a player stands and where they stood last. Keep entry and exit are decided here;
     * the position triggers and the pending lines follow. Public so a test can drive it for a mock player.
     */
    public static void poll(CharterRuntime rt, ServerPlayer player, Crossings.Place from, Crossings.Place to, long now) {
        if (!player.isAlive() || player.isSpectator()) return;
        UUID id = player.getUUID();
        Watch w = watch(id);
        w.polls++;
        HintBook book = book(id);
        String own = ownKingdom(rt, player);

        // Keep entry and exit (the land change event).
        if (from != null && !from.key().equals(to.key())) crossed(rt, player, from, to, own, now);
        // Two minutes in the wild, no outpost held, the power to raise one.
        w.wildTicks = to.kind() == Crossings.Place.Kind.WILD ? w.wildTicks + Crossings.EVERY_TICKS : 0;
        if (book.live(HintBook.OUTPOST) && w.wildTicks >= WILD_TICKS && mayClaimOutpost(rt, player) && !holdsOutpost(rt, player)) {
            later(player, HintBook.OUTPOST, Text.get("hint.outpost"), now);
        }
        // Coming back for one's things.
        if (book.live(HintBook.DEATH) && w.deathDimension != null && within(player, w.deathDimension, w.deathX, w.deathZ, DEATH_RANGE)
                && Math.abs(player.getY() - w.deathY) <= DEATH_RANGE) {
            learn(player, HintBook.DEATH);
        }
        // The first Sovereign spent: the count in hand went down.
        String coin = rt.knobs.sovereignItem;
        if (coin != null && !coin.isBlank()) {
            int count = count(player, coin);
            if (w.sovereigns > 0 && count < w.sovereigns && !book.learned(HintBook.SOVEREIGN)) learn(player, HintBook.SOVEREIGN);
            w.sovereigns = count;
        }
        // Near a raider camp, the Nexus, a wild lodestone.
        String dimension = Protection.dimension(player.level());
        if (book.live(HintBook.CAMP) && nearRaiderCamp(rt, player, dimension)) later(player, HintBook.CAMP, Text.get("hint.camp"), now);
        if (book.live(HintBook.NEXUS) && nearNexus(rt, player, dimension)) later(player, HintBook.NEXUS, Text.get("hint.nexus"), now);
        if (book.live(HintBook.LODESTONE) && w.polls % SCAN_EVERY_POLLS == 0 && nearWildLodestone(rt, player)) {
            later(player, HintBook.LODESTONE, Text.get("hint.lodestone"), now);
        }
        // Whatever waits, one line at most this poll.
        for (Map.Entry<String, Pending> e : new ArrayList<>(w.pending.entrySet())) {
            if (now > e.getValue().until() || !book.live(e.getKey())) {
                w.pending.remove(e.getKey());
                continue;
            }
            if (show(player, e.getKey(), e.getValue().line(), now)) {
                w.pending.remove(e.getKey());
                break;
            }
        }
    }

    /** The name of the player's own kingdom, or null. */
    static String ownKingdom(CharterRuntime rt, ServerPlayer player) {
        return rt.state.membership(new PlayerId(player.getUUID())).map(MemberRecord::org).map(rt.state::root)
                .flatMap(rt.state::org).map(Organization::name).orElse(null);
    }

    private static void crossed(CharterRuntime rt, ServerPlayer player, Crossings.Place from, Crossings.Place to, String own, long now) {
        boolean fromForeign = from.kind() == Crossings.Place.Kind.KEEP && !from.kingdom().equals(own);
        boolean toForeign = to.kind() == Crossings.Place.Kind.KEEP && !to.kingdom().equals(own);
        boolean fromOwn = from.kind() == Crossings.Place.Kind.KEEP && from.kingdom().equals(own);
        boolean toOwn = to.kind() == Crossings.Place.Kind.KEEP && to.kingdom().equals(own);
        if (toForeign && !fromForeign) later(player, HintBook.FOREIGN_KEEP, foreignKeepLine(rt, to.kingdom()), now);
        if (fromForeign && !toForeign) learn(player, HintBook.FOREIGN_KEEP);
        if (fromOwn && !toOwn) learn(player, HintBook.KEEP_LEFT);
        if (toOwn && !fromOwn && book(player.getUUID()).learned(HintBook.KEEP_LEFT)) learn(player, HintBook.KEEP_RETURN);
    }

    /** "This is Dwarf land. ..." from the kingdom's race, or its name for a mixed kingdom; the short form when long. */
    public static String foreignKeepLine(CharterRuntime rt, String kingdom) {
        Organization org = rt.state.orgNamed(kingdom).orElse(null);
        String people = org == null ? kingdom : org.mixedRace ? org.name() : org.raceLabel();
        String line = Text.get("hint.foreign_keep", "race", people);
        if (line.length() > HintBook.LINE_MAX) line = Text.get("hint.foreign_keep.short", "race", people);
        return line;
    }

    private static boolean mayClaimOutpost(CharterRuntime rt, ServerPlayer player) {
        PlayerId id = new PlayerId(player.getUUID());
        MemberRecord member = rt.state.membership(id).orElse(null);
        if (member == null) return false;
        return new AuthorityResolver(rt.state, rt.clock.now())
                .resolve(new Who.AsPlayer(id), member.org(), Power.RAISE_CAMP, ScopeNeed.NONE, false).ok();
    }

    private static boolean holdsOutpost(CharterRuntime rt, ServerPlayer player) {
        OrgId root = rt.state.membership(new PlayerId(player.getUUID())).map(MemberRecord::org).map(rt.state::root).orElse(null);
        if (root == null) return false;
        return rt.state.cores().stream().anyMatch(c -> !c.isKeep() && rt.state.root(c.owner).equals(root));
    }

    private static boolean nearRaiderCamp(CharterRuntime rt, ServerPlayer player, String dimension) {
        for (Core core : rt.state.cores()) {
            if (core.isKeep() || !rt.state.org(core.owner).map(o -> o.npc).orElse(false)) continue;
            if (within(player, core.center.dimension(), core.center.x() * 16 + 8, core.center.z() * 16 + 8, CAMP_RANGE)) return true;
        }
        return false;
    }

    private static boolean nearNexus(CharterRuntime rt, ServerPlayer player, String dimension) {
        for (Fixtures.Fixture f : Fixtures.of(rt.state).all()) {
            if (f.kind() != Fixtures.Kind.NEXUS) continue;
            if (within(player, f.dimension(), f.x() + 0.5, f.z() + 0.5, NEAR_RANGE) && Math.abs(player.getY() - f.y()) <= NEAR_RANGE) return true;
        }
        return false;
    }

    private static Block wildLodestone(CharterRuntime rt) {
        String id = rt.knobs.wildLodestoneBlock;
        if (id == null || id.isBlank()) return null;
        try {
            return BuiltInRegistries.BLOCK.getOptional(net.minecraft.resources.Identifier.parse(id)).orElse(null);
        } catch (RuntimeException bad) {
            return null;
        }
    }

    /** The configured wild lodestone block, and never a keep's Nexus even when the ids agree. */
    static boolean isWildLodestone(CharterRuntime rt, BlockState state, net.minecraft.world.level.Level level, BlockPos pos) {
        Block wanted = wildLodestone(rt);
        if (wanted == null || !state.is(wanted)) return false;
        Fixtures.Fixture fixture = Protection.fixtureAt(level, pos);
        return fixture == null || fixture.kind() != Fixtures.Kind.NEXUS;
    }

    private static boolean nearWildLodestone(CharterRuntime rt, ServerPlayer player) {
        Block wanted = wildLodestone(rt);
        if (wanted == null) return false;
        ServerLevel level = player.level();
        BlockPos centre = player.blockPosition();
        int r = (int) NEAR_RANGE;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (dx * dx + dz * dz > r * r) continue;
                int x = centre.getX() + dx;
                int z = centre.getZ() + dz;
                if (!level.hasChunk(x >> 4, z >> 4)) continue;
                for (int dy = -SCAN_Y; dy <= SCAN_Y; dy++) {
                    at.set(x, centre.getY() + dy, z);
                    if (level.getBlockState(at).is(wanted) && isWildLodestone(rt, level.getBlockState(at), level, at.immutable())) return true;
                }
            }
        }
        return false;
    }

    private static int count(ServerPlayer player, String itemId) {
        int n = 0;
        var inv = player.getInventory();
        for (int slot = 0; slot < inv.getContainerSize(); slot++) {
            ItemStack stack = inv.getItem(slot);
            if (!stack.isEmpty() && itemId.equals(CharterServer.itemId(stack))) n += stack.getCount();
        }
        return n;
    }

    static boolean within(ServerPlayer player, String dimension, double x, double z, double range) {
        if (!Protection.dimension(player.level()).equals(dimension)) return false;
        double dx = player.getX() - x;
        double dz = player.getZ() - z;
        return dx * dx + dz * dz <= range * range;
    }

    // ---- for operators ----

    /** "death: shown 2" lines for an operator. */
    public static List<String> describe(UUID player) {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, HintBook.Mark> e : book(player).marks().entrySet()) {
            String state = e.getValue().learned() ? Text.get("hints.learned") : Text.get("hints.shown", "n", e.getValue().shown());
            out.add(Text.get("hints.line", "id", e.getKey(), "state", state));
        }
        return out;
    }

    /** Forgets one hint, or all of them with a null id. */
    public static void reset(UUID player, String id) {
        book(player).reset(id);
        Watch w = WATCH.get(player);
        if (w != null) {
            if (id == null) w.pending.clear();
            else w.pending.remove(id);
        }
        rt().save();
    }

    /** For tests: forgets what this tick knows about a player (death spot, counters), not their marks. */
    public static void forget(UUID player) {
        WATCH.remove(player);
    }

    static void log(String text) {
        CharterMod.LOG.info("Charter hints: {}", text);
    }
}
