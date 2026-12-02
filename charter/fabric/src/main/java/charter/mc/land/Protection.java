package charter.mc.land;

import charter.grant.AuthorityResolver;
import charter.grant.Power;
import charter.grant.ScopeNeed;
import charter.grant.Who;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.land.Claim;
import charter.land.ClaimKind;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.org.Guests;
import charter.org.MemberRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.ChatFormatting;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Every protection question, answered in one place for the Fabric API events and
 * the Mixins alike (PLAN.md §5.6). It looks a chunk up in the {@link
 * charter.mc.land.ClaimIndex} and asks core's {@code SiegeRules.protectedClaim}
 * whether the claim is protected right now; it never reimplements that rule.
 *
 * <p>Who may act inside a protected claim (DESIGN.md §9.5): a member of the
 * owning faction (any organization in its tree). With the coreChunkMembersBuild knob off, a keep's core chunk
 * is the exception: building there needs the power to place cores or an exception registered by
 * another feature (the granary). Outsiders may only walk.
 *
 * <p>Guests (charter.org.Guests) are the one kind of outsider who may do more, and only through the overloads that name
 * the {@link Guests.Right} an act needs. The plain {@code mayAct} is for acts no guest right covers (fire, explosions,
 * a banner), so every caller that does not say otherwise stays closed to guests. No right ever covers a keep's core
 * fixtures ({@link #coreFixture}) or a core chunk members may not build in.
 */
public final class Protection {

    /** A feature that lets some members build in a keep's core chunk, such as the granary's chests. */
    public interface CoreChunkException {
        boolean allows(ServerPlayer player, Claim claim, BlockPos pos);
    }

    /**
     * A feature's say over whether a player may act at a block, ahead of the claim rules (M12 justice:
     * a prisoner may not build or break, a bonded player may work the jailer's land).
     * Answer {@code FALSE} to forbid, {@code TRUE} to count the player as a member of the claim, null to stay silent.
     */
    public interface ActorRule {
        Boolean decide(Player player, Level level, BlockPos pos, Claim claim);
    }

    private static final List<CoreChunkException> CORE_CHUNK_EXCEPTIONS = new ArrayList<>();
    private static final List<ActorRule> ACTOR_RULES = new ArrayList<>();
    private static final Map<UUID, Long> LAST_WARNED = new java.util.HashMap<>();

    private Protection() {
    }

    public static void addCoreChunkException(CoreChunkException exception) {
        CORE_CHUNK_EXCEPTIONS.add(exception);
    }

    public static void addActorRule(ActorRule rule) {
        ACTOR_RULES.add(rule);
    }

    /** The live runtime, or null when no server is running (a Mixin can fire before it starts). */
    private static CharterRuntime rt() {
        return CharterServer.running() ? CharterServer.runtime() : null;
    }

    public static String dimension(Level level) {
        return level.dimension().identifier().toString();
    }

    /** The claim covering this block, protected or not, or null. */
    public static Claim claimAt(Level level, BlockPos pos) {
        CharterRuntime rt = rt();
        if (rt == null) return null;
        var ref = rt.claims.at(dimension(level), pos.getX() >> 4, pos.getZ() >> 4);
        return ref == null ? null : rt.state.claim(ref.claim()).orElse(null);
    }

    /** The claim covering this block when it is protected right now, else null. */
    public static Claim guardedClaim(Level level, BlockPos pos) {
        CharterRuntime rt = rt();
        if (rt == null) return null;
        Claim claim = claimAt(level, pos);
        if (claim == null) return null;
        return rt.sim.rules().protectedClaim(claim) ? claim : null;
    }

    /**
     * The claim covering this block when it is protected from this player right now, else null. An open war lifts the
     * protection of the outpost it names for members of the attacking nation only.
     */
    public static Claim guardedClaimFor(Level level, BlockPos pos, Player player) {
        CharterRuntime rt = rt();
        if (rt == null) return null;
        Claim claim = claimAt(level, pos);
        if (claim == null) return null;
        return rt.sim.rules().protectedClaimFor(claim, new PlayerId(player.getUUID())) ? claim : null;
    }

    public static boolean guarded(Level level, BlockPos pos) {
        return guardedClaim(level, pos) != null;
    }

    private static OrgId faction(CharterRuntime rt, OrgId org) {
        return rt.state.root(org);
    }

    /** Whether the player belongs to the faction that owns the claim. */
    public static boolean isMemberOf(Player player, Claim claim) {
        CharterRuntime rt = rt();
        if (rt == null) return true;
        OrgId holder = holderOf(rt, claim);
        return rt.state.membership(new PlayerId(player.getUUID()))
                .map(MemberRecord::org)
                .filter(org -> faction(rt, org).equals(holder))
                .isPresent();
    }

    /** The faction that acts in a claim: its owner's. */
    public static OrgId holderOf(CharterRuntime rt, Claim claim) {
        return faction(rt, claim.owner);
    }

    /**
     * A player with no kingdom and no race: the server lets them look around and nothing else until they join a kingdom
     * or sign on as a mercenary ({@code requireAffiliation}). Operators are exempt.
     */
    public static boolean isDrifter(Player player) {
        CharterRuntime rt = rt();
        if (rt == null || !rt.knobs.requireAffiliation || !(player instanceof ServerPlayer sp)) return false;
        PlayerId id = new PlayerId(player.getUUID());
        if (rt.state.membership(id).isPresent() || rt.state.raceOf(id).isPresent()) return false;
        // An applicant waiting on a Lord may act in the open: not in spawn and not on any held land.
        if (rt.knobs.applicantsActInWild && rt.state.joinRequestOf(id).isPresent() && !SpawnRules.inSpawn(player)
                && !claimed(player.level(), player.blockPosition())) return false;
        return !charter.mc.CharterPerms.bypass(sp);
    }

    /** May this player build, break or use things at this block? True on unprotected ground. No guest right covers it. */
    public static boolean mayAct(Player player, Level level, BlockPos pos) {
        return judge(player, level, pos, null);
    }

    /** The same question for an act a guest holding {@code right} may do: a guest of the land's kingdom passes with it. */
    public static boolean mayAct(Player player, Level level, BlockPos pos, Guests.Right right) {
        return judge(player, level, pos, right);
    }

    private static boolean judge(Player player, Level level, BlockPos pos, Guests.Right right) {
        // The spawn rules come first: in an admin kingdom's land only operators build, its own members included.
        Boolean spawn = SpawnRules.actorVerdict(player, level, pos);
        if (spawn != null) return spawn;
        if (isDrifter(player)) return false;
        Claim claim = guardedClaimFor(level, pos, player);
        // An admin kingdom's members do admin work on any kingdom's land (adminKingdomBypass).
        if (claim != null && player instanceof ServerPlayer member && charter.mc.CharterPerms.adminKingdomMember(member)) return true;
        boolean counted = false;
        for (ActorRule rule : ACTOR_RULES) {
            Boolean said = rule.decide(player, level, pos, claim);
            if (Boolean.FALSE.equals(said)) return false;
            counted |= Boolean.TRUE.equals(said);
        }
        if (claim == null) return true;
        if (!counted && !isMemberOf(player, claim)) {
            // An invaded kingdom's doors open to anyone; its chests and blocks stay locked (KeepModes).
            if (right == Guests.Right.DOORS && KeepModes.of(rt(), claim.owner) == KeepModes.Mode.INVASION) return true;
            // A keep being viewed stays locked to outsiders even with protection dropped; a guest gets their pass rights.
            if (right != null && SpawnRules.viewingAt(level, pos) == null && openLand(level, pos, claim, right)) return true;
            return right != null && guestMay(player, level, pos, claim, right);
        }
        CharterRuntime rt = rt();
        if (claim.kind() != ClaimKind.KEEP_CORE || rt.knobs.coreChunkMembersBuild) return true;
        if (player instanceof ServerPlayer sp) {
            for (CoreChunkException e : CORE_CHUNK_EXCEPTIONS) {
                if (e.allows(sp, claim, pos)) return true;
            }
        }
        // Authority is resolved at the moment of use and never cached on the player (INVARIANTS 6, 7).
        return new AuthorityResolver(rt.state, rt.clock.now())
                .resolve(new Who.AsPlayer(new PlayerId(player.getUUID())), claim.owner, Power.PLACE_CORE, ScopeNeed.NONE, false).ok();
    }

    /** The same question for an entity that caused something: only a permitted player passes. */
    public static boolean mayAct(Entity actor, Level level, BlockPos pos) {
        if (actor instanceof Player player) return mayAct(player, level, pos);
        return !guarded(level, pos) && !SpawnRules.refusesNonPlayer(level, pos);
    }

    /** The same for an act a guest holding {@code right} may do. */
    public static boolean mayAct(Entity actor, Level level, BlockPos pos, Guests.Right right) {
        if (actor instanceof Player player) return mayAct(player, level, pos, right);
        return !guarded(level, pos) && !SpawnRules.refusesNonPlayer(level, pos);
    }

    /**
     * Whether an outsider may do this act here as a guest of the claim's kingdom: they hold a live pass, it is not paused
     * (a war, a raid), its role allows the right, the block is no core fixture, and it is not a keep's core chunk that the
     * kingdom's own members may not build in.
     */
    static boolean guestMay(Player player, Level level, BlockPos pos, Claim claim, Guests.Right right) {
        CharterRuntime rt = rt();
        if (rt == null) return false;
        if (claim.kind() == ClaimKind.KEEP_CORE && !rt.knobs.coreChunkMembersBuild) return false;
        if (coreFixture(level, pos)) return false;
        OrgId kingdom = holderOf(rt, claim);
        return rt.state.guests.rights(rt.state, kingdom, new PlayerId(player.getUUID()), rt.clock.now()).contains(right);
    }

    /**
     * With {@code dropKeepProtection} on, an outsider acts on a player kingdom's land as a guest holding every right but
     * chests: never a container, a core fixture, or a core chunk its own members may not build in.
     */
    static boolean openLand(Level level, BlockPos pos, Claim claim, Guests.Right right) {
        CharterRuntime rt = rt();
        if (rt == null || !rt.knobs.dropKeepProtection || right == Guests.Right.CONTAINERS) return false;
        if (!playerKingdom(rt, claim.owner)) return false;
        if (claim.kind() == ClaimKind.KEEP_CORE && !rt.knobs.coreChunkMembersBuild) return false;
        return !coreFixture(level, pos);
    }

    /**
     * Whether keep protection is dropped at this block: the switch is on and the block is a player kingdom's guarded land.
     * Here nothing but a member (or a player allowed chests) may hurt, fire or shake loose anything that holds items.
     */
    public static boolean dropped(Level level, BlockPos pos) {
        CharterRuntime rt = rt();
        if (rt == null || !rt.knobs.dropKeepProtection) return false;
        Claim claim = guardedClaim(level, pos);
        return claim != null && playerKingdom(rt, claim.owner);
    }

    /**
     * An outsider on land where protection is dropped: they act there only through the dropped switch (or a guest pass),
     * not as a member. Owner, 2026-11-27: their broken blocks drop nothing, and they may not lead, ride, place or push
     * boats and carts there.
     */
    public static boolean outsiderOnDroppedLand(Player player, Level level, BlockPos pos) {
        return dropped(level, pos) && !mayAct(player, level, pos);
    }

    /** Whether this org's kingdom is a player kingdom: not an admin kingdom and not an NPC one. */
    public static boolean playerKingdom(CharterRuntime rt, OrgId org) {
        return rt.state.org(rt.state.root(org)).map(o -> !o.adminKingdom && !o.npc).orElse(false);
    }

    /** A keep's core fixture no guest touches: a Nexus, banner, campfire or Primer lectern, a keep lectern, a granary container. */
    public static boolean coreFixture(Level level, BlockPos pos) {
        CharterRuntime rt = rt();
        if (rt == null) return false;
        if (fixtureAt(level, pos) != null) return true;
        if (LecternLift.keepOf(level, pos) != null) return true;
        return charter.mc.granary.GranaryBook.of(rt.state)
                .at(dimension(level), new charter.mc.granary.GranaryBook.Pos(pos.getX(), pos.getY(), pos.getZ())) != null;
    }

    /** The guest pass this player holds to the kingdom whose land this is, live now, or null. */
    private static Guests.Pass guestPass(CharterRuntime rt, Player player, Claim claim) {
        return rt.state.guests.live(rt.state, holderOf(rt, claim), new PlayerId(player.getUUID()), rt.clock.now()).orElse(null);
    }

    /**
     * Whether something that began at {@code from} (fire, fluid, a dispenser, a
     * piston) reaches into protected land of a different owner at {@code to}.
     * Within one owner's land, and out of a claim into open ground, it is free.
     */
    public static boolean crossesIntoGuarded(Level level, BlockPos from, BlockPos to) {
        if (SpawnRules.crossesBorder(level, from, to)) return true;
        Claim target = guardedClaim(level, to);
        if (target == null) return false;
        CharterRuntime rt = rt();
        Claim source = claimAt(level, from);
        if (source == null) return true;
        return !faction(rt, source.owner).equals(faction(rt, target.owner));
    }

    /**
     * Whether two blocks are on the same land: the same faction's claims, or both unclaimed, and in the same zone (spawn,
     * one build area, or outside). Two chest halves join only on the same land, so a chest in the wild never opens a
     * kingdom's, and one build area's chest never opens another's.
     */
    public static boolean sameLand(Level level, BlockPos a, BlockPos b) {
        CharterRuntime rt = rt();
        if (rt == null) return true;
        if (!SpawnRules.sameZone(level, a, b)) return false;
        Claim ca = claimAt(level, a);
        Claim cb = claimAt(level, b);
        if (ca == null || cb == null) return ca == cb;
        return faction(rt, ca.owner).equals(faction(rt, cb.owner));
    }

    /** Whether any claim, protected or not, covers this block's chunk. */
    public static boolean claimed(Level level, BlockPos pos) {
        CharterRuntime rt = rt();
        return rt != null && rt.claims.at(dimension(level), pos.getX() >> 4, pos.getZ() >> 4) != null;
    }

    /** True when a nexus, banner or campfire the mod placed stands here. */
    public static Fixtures.Fixture fixtureAt(Level level, BlockPos pos) {
        CharterRuntime rt = rt();
        return rt == null ? null : Fixtures.of(rt.state).at(dimension(level), pos.getX(), pos.getY(), pos.getZ());
    }

    /** Tells a drifter what to do, at most once every two seconds. */
    public static void denyDrifter(ServerPlayer sp) {
        long now = System.currentTimeMillis();
        Long last = LAST_WARNED.get(sp.getUUID());
        if (last != null && now - last < 2000) return;
        LAST_WARNED.put(sp.getUUID(), now);
        sp.sendSystemMessage(Component.literal(Text.get("land.drifter")).withStyle(ChatFormatting.RED), true);
    }

    /** Tells a player why not, at most once a second so a held button does not flood chat. */
    public static void deny(Player player, Level level, BlockPos pos) {
        if (!(player instanceof ServerPlayer sp)) return;
        if (isDrifter(player)) {
            denyDrifter(sp);
            return;
        }
        long now = System.currentTimeMillis();
        Long last = LAST_WARNED.get(sp.getUUID());
        if (last != null && now - last < 1000) return;
        LAST_WARNED.put(sp.getUUID(), now);
        BuildAreas.Area area = SpawnRules.areaAt(level, pos);
        if (area != null) {
            String key = !area.build ? "area.protected_closed"
                    : !BuildAreas.mayBuild(player, area) ? "area.protected_crew" : "area.protected_open";
            sp.sendSystemMessage(Component.literal(Text.get(key)).withStyle(ChatFormatting.RED), true);
            return;
        }
        if (SpawnRules.inSpawn(level, pos) || SpawnRules.inSpawn(player)) {
            boolean viewing = SpawnRules.viewingAt(level, pos) != null || SpawnRules.viewingAt(player.level(), player.blockPosition()) != null;
            sp.sendSystemMessage(Component.literal(Text.get(viewing ? "viewing.protected" : "spawn.protected")).withStyle(ChatFormatting.RED), true);
            return;
        }
        Claim claim = claimAt(level, pos);
        CharterRuntime rt = rt();
        String owner = claim == null || rt == null ? "?" : rt.describe.org(claim.owner);
        Guests.Pass pass = claim == null || rt == null || isMemberOf(player, claim) ? null : guestPass(rt, player, claim);
        if (pass != null) {
            OrgId kingdom = holderOf(rt, claim);
            String line;
            if (Guests.paused(rt.state, kingdom, pass.guest(), rt.clock.now())) {
                line = Text.get("land.guest_paused", "owner", rt.describe.org(kingdom));
            } else {
                String role = rt.state.guests.role(kingdom, pass.role()).map(Guests.Role::name).orElse(pass.role());
                line = Text.get("land.guest_limit", "role", role);
            }
            sp.sendSystemMessage(Component.literal(line).withStyle(ChatFormatting.RED), true);
            return;
        }
        sp.sendSystemMessage(Component.literal(Text.get("land.protected", "owner", owner)).withStyle(ChatFormatting.RED), true);
    }
}
