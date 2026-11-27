package charter.mc.combat;

import charter.contract.ContractEvents;
import charter.contract.Justice;
import charter.contract.Term;
import charter.contract.actions.DeliverCapture;
import charter.engine.Actor;
import charter.engine.Outcome;
import charter.grant.AuthorityResolver;
import charter.grant.Power;
import charter.grant.ScopeNeed;
import charter.grant.Who;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.FriendlyFire;
import charter.mc.Text;
import charter.mc.book.Cues;
import charter.mc.justice.CellBook;
import charter.mc.justice.Cells;
import charter.mc.justice.Jail;
import charter.mc.land.PortalSafeZone;
import charter.mc.land.Protection;
import charter.mc.land.SpawnRules;
import charter.mc.season.battle.BattleWorld;
import charter.org.Ranks;
import charter.season.SeasonBook;
import charter.season.WarWeek;
import charter.season.battle.Battles;
import charter.season.battle.Beefs;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Capture (docs/2026-11-10-capture-and-cells.md; owner picks 2026-11-11), behind {@code captureEnabled}.
 *
 * <ul>
 *   <li><b>Down:</b> a hit that would kill, from a player who could put the victim in one of their kingdom's cells, sits
 *       the victim down on an invisible seat instead, at half a heart, for {@code downSeconds}. Nothing but players can
 *       hurt them then. Time running out is a normal death credited to whoever downed them.</li>
 *   <li><b>Finish or capture:</b> a hit finishes; a sneaking hit captures, if that player could hold them.</li>
 *   <li><b>Own citizens:</b> a kingdom's members cannot hurt each other (FriendlyFire), so an officer with the arrest power
 *       takes a citizen with a sneaking hit at once, with no down.</li>
 *   <li><b>Carry:</b> the prisoner follows the captor (pulled back past {@code captureLeashBlocks}, put beside them past
 *       {@code captureSnapBlocks} or across a portal), in adventure mode, unable to attack or use anything but food.
 *       Teleports and pearls are off for both. {@code captureCarryMinutes} to reach a cell, else free.</li>
 *   <li><b>Deliver:</b> two seconds inside one of the kingdom's cells with room confines them ({@link DeliverCapture})
 *       and counts as the kill for bounties and Guild contracts.</li>
 * </ul>
 *
 * <p>Logging out while downed is the death; logging out while carried is the delivery (to the kingdom's first free
 * cell) or, with none, the death. A captor who dies or leaves frees the prisoner. Nothing here survives a restart but the
 * adventure mode tag, which the next look clears.
 *
 * <p><b>Staff</b> ({@code captureStaffAnyone}, owner 2026-11-12): a member of an admin kingdom downs anyone, anywhere PvP
 * is on, with no war needed. Only staff touch a staff down: a plain hit does nothing, a sneaking hit jails at once in the
 * admin kingdom's first free cell (no carry), and time running out or logging out gets them up, never a death or a cell. Every
 * staff capture writes a siege log line.
 */
public final class Capture {

    /** Runs before every other rule: a downed player's death and hits are answered here first. */
    public static final Identifier PHASE = Identifier.fromNamespaceAndPath("charter", "capture");
    public static final String SEAT_TAG = "charter.capture_seat";
    /** On a player this rule put in adventure mode; persisted with them, so a restart still gives their mode back. */
    public static final String CAPTIVE_TAG = "charter.captive";

    /** Ticks after a down in which hits are ignored, so the blow that downed them does not finish them by its combo. */
    static final int GRACE_TICKS = 20;
    /** Ticks inside a cell before the delivery counts. */
    static final int DELIVER_TICKS = 40;
    /** Health a captured prisoner stands up with. */
    static final float CAPTURED_HEALTH = 6.0F;

    private static final DustParticleOptions ROPE = new DustParticleOptions(0x8B5A2B, 0.8F);

    private static final class Down {
        UUID downer;
        OrgId side;
        /** Downed by staff: nobody dies of it. */
        boolean staff;
        long from;
        long until;
        ArmorStand seat;
        /** Where they went down: they are seated and held here, and stand up here (live bug, 2026-11-13). */
        Vec3 at;
        /** The tick the seat was last made, so a seat something keeps removing is not made again every tick. */
        long seatMade;
    }

    /** Set while Charter adds a seat, so the crash clean up below does not take it for a stray. */
    private static boolean placingSeat;

    private static final class Carry {
        UUID captor;
        OrgId side;
        boolean staff;
        long until;
        int inside;
        boolean active;
    }

    private static final Map<UUID, Down> DOWNED = new HashMap<>();
    private static final Map<UUID, Carry> CARRIED = new HashMap<>();
    private static final Map<UUID, GameType> PRIOR = new HashMap<>();
    private static final Set<UUID> FINISHING = new HashSet<>();
    /** Prisoners whose capture scored in this war hour: their death on the field does not score again. */
    private static final Set<UUID> SCORED = new HashSet<>();
    private static final Map<UUID, UUID> FINISH_QUEUE = new HashMap<>();
    /** Gametests: these players are treated as if captures were on, so a test never turns the rule on for everyone. */
    private static final Set<UUID> SCOPE = new HashSet<>();
    private static long ticks;

    private Capture() {
    }

    private static CharterRuntime rt() {
        return CharterServer.runtime();
    }

    public static void register() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            DOWNED.clear();
            CARRIED.clear();
            FINISHING.clear();
            FINISH_QUEUE.clear();
        });
        ServerLivingEntityEvents.ALLOW_DEATH.addPhaseOrdering(PHASE, Event.DEFAULT_PHASE);
        ServerLivingEntityEvents.ALLOW_DEATH.register(PHASE, (entity, source, amount) -> {
            if (!(entity instanceof ServerPlayer victim) || !CharterServer.running()) return true;
            if (FINISHING.contains(victim.getUUID()) || DOWNED.containsKey(victim.getUUID())) return true;
            if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return true;
            Player behind = FriendlyFire.playerBehind(source.getEntity());
            if (!(behind instanceof ServerPlayer attacker) || attacker == victim) return true;
            OrgId side = sideFor(attacker, victim);
            if (side == null) return true;
            down(victim, attacker, side);
            return false;
        });
        ServerLivingEntityEvents.ALLOW_DAMAGE.addPhaseOrdering(PHASE, Event.DEFAULT_PHASE);
        ServerLivingEntityEvents.ALLOW_DAMAGE.register(PHASE, (entity, source, amount) -> allowDamage(entity, source));
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayer dead) gone(dead);
        });
        ServerTickEvents.END_SERVER_TICK.register(Capture::tick);
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> left(handler.player));
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            // A seat saved by a crash holds nobody we know of. The seat being placed now is ours: it loads while it is
            // added, before the down is recorded, and discarding it then made a new one every tick, each a little
            // higher (the downed player rose about 700 blocks in 30 seconds, live 2026-11-13).
            if (placingSeat) return;
            if (entity.entityTags().contains(SEAT_TAG) && DOWNED.values().stream().noneMatch(d -> d.seat == entity)) entity.discard();
        });
        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (!(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
            ItemStack stack = sp.getItemInHand(hand);
            if (DOWNED.containsKey(sp.getUUID())) return InteractionResult.FAIL;
            if (CARRIED.containsKey(sp.getUUID())) return stack.has(DataComponents.FOOD) && !stack.is(Items.CHORUS_FRUIT)
                    ? InteractionResult.PASS : InteractionResult.FAIL;
            if (carrying(sp) && (stack.is(Items.ENDER_PEARL) || stack.is(Items.CHORUS_FRUIT))) {
                Cues.actionBar(sp, Text.get("capture.no_teleport"), ChatFormatting.RED);
                return InteractionResult.FAIL;
            }
            return InteractionResult.PASS;
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) ->
                player instanceof ServerPlayer sp && busy(sp) ? InteractionResult.FAIL : InteractionResult.PASS);
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (player instanceof ServerPlayer sp && busy(sp)) return InteractionResult.FAIL;
            // The captor sneaks and right-clicks their prisoner: let go (owner, 2026-11-14).
            if (player instanceof ServerPlayer sp && entity instanceof ServerPlayer target && letGoByHand(sp, target)) return InteractionResult.SUCCESS;
            return InteractionResult.PASS;
        });
        net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> dispatcher.register(
                net.minecraft.commands.Commands.literal("charter").then(net.minecraft.commands.Commands.literal("letgo").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayer();
                    if (player == null || !CharterServer.running()) return 0;
                    int let = letGoAll(player);
                    if (let == 0) player.sendSystemMessage(Component.literal(Text.get("capture.letgo_none")).withStyle(ChatFormatting.RED));
                    return let;
                }))));
        AttackBlockCallback.EVENT.register((player, level, hand, pos, direction) ->
                player instanceof ServerPlayer sp && busy(sp) ? InteractionResult.FAIL : InteractionResult.PASS);
    }

    // ---- questions ----

    /** Whether the rule is on for this player: the knob, or a gametest's scope. */
    static boolean on(UUID player) {
        return CharterServer.running() && (rt().knobs.captureEnabled || SCOPE.contains(player));
    }

    public static boolean downed(ServerPlayer player) {
        return DOWNED.containsKey(player.getUUID());
    }

    public static boolean carried(ServerPlayer player) {
        return CARRIED.containsKey(player.getUUID());
    }

    /** Downed or carried: no teleports, no combat body, no use of anything. */
    public static boolean busy(ServerPlayer player) {
        return downed(player) || carried(player);
    }

    /** Whether this player is walking a prisoner. */
    public static boolean carrying(ServerPlayer player) {
        for (Carry c : CARRIED.values()) if (c.captor.equals(player.getUUID())) return true;
        return false;
    }

    /** The captor walking this prisoner, or null. */
    public static UUID captorOf(ServerPlayer prisoner) {
        Carry c = CARRIED.get(prisoner.getUUID());
        return c == null ? null : c.captor;
    }

    /** Whether this player's capture already scored for the war hour, so their death there does not score again. */
    public static boolean scoredAtCapture(ServerPlayer player) {
        return SCORED.contains(player.getUUID());
    }

    /** Whether a teleport must wait: a captive or a captor. */
    public static boolean holdsTeleport(ServerPlayer player) {
        return busy(player) || carrying(player) || charter.mc.moderation.Freeze.frozen(player);
    }

    /** The game mode the server holds for the player (a mock player's gameMode() does not follow it). */
    static GameType mode(ServerPlayer p) {
        return p.gameMode.getGameModeForPlayer();
    }

    private static boolean playing(ServerPlayer p) {
        return mode(p) == GameType.SURVIVAL || mode(p) == GameType.ADVENTURE;
    }

    private static boolean mayArrest(CharterRuntime rt, PlayerId who, OrgId org) {
        return new AuthorityResolver(rt.state, rt.clock.now()).resolve(new Who.AsPlayer(who), org, Power.ARREST, ScopeNeed.NONE, false).ok();
    }

    /** The admin kingdom this player belongs to, with {@code captureStaffAnyone} on: staff capture anyone. Else null. */
    public static OrgId staffSide(ServerPlayer player) {
        CharterRuntime rt = rt();
        if (!rt.knobs.captureStaffAnyone) return null;
        return rt.state.membership(new PlayerId(player.getUUID())).map(m -> rt.state.root(m.org()))
                .filter(root -> rt.state.org(root).map(o -> o.adminKingdom && o.exists()).orElse(false)).orElse(null);
    }

    /**
     * The kingdom the attacker would hold the victim for, or null when this kill stays a kill. War enemies only in a war
     * fight (the war hour field, a Saturday beef war), fugitives anywhere, own citizens by an officer with the arrest power.
     * The kingdom must be able to hold them now (cooldown, week) and have a cell with room.
     */
    public static OrgId sideFor(ServerPlayer attacker, ServerPlayer victim) {
        String[] why = new String[1];
        return sideFor(attacker, victim, why);
    }

    /** Why this kill would stay a kill, or null when it would down: for tests and for staff asking. */
    public static String whyNot(ServerPlayer attacker, ServerPlayer victim) {
        String[] why = new String[1];
        return sideFor(attacker, victim, why) == null ? why[0] : null;
    }

    private static OrgId sideFor(ServerPlayer attacker, ServerPlayer victim, String[] why) {
        if (!on(victim.getUUID())) return no(why, "off");
        // A Juggernaut round's kills are plain kills, so the title passes (owner, 2026-11-19).
        if (charter.mc.season.JuggernautWorld.plainKill(attacker, victim)) return no(why, "juggernaut");
        // A Friendly PvP area's kills are knock outs, never a down (owner, 2026-11-26).
        if (charter.mc.land.FriendlyAreas.at(victim) != null) return no(why, "friendly");
        // No cell is in reach of the Frontier, so a down there is a plain kill (owner, 2026-11-21).
        if (charter.mc.Frontier.in(victim)) return no(why, "frontier");
        OrgId staff = attacker == victim ? null : staffSide(attacker);
        if (staff != null) return staffFor(attacker, victim, staff, why);
        if (attacker == victim || !playing(attacker) || !playing(victim)) return no(why, "mode");
        if (SpawnRules.isOp(victim)) return no(why, "op");
        if (busy(attacker) || CARRIED.containsKey(victim.getUUID())) return no(why, "busy");
        CharterRuntime rt = rt();
        long now = rt.clock.now();
        if (WarWeek.restDay(rt.knobs, now)) return no(why, "rest day");
        if (PortalSafeZone.inZone(victim.level(), victim.blockPosition())) return no(why, "portal zone");
        PlayerId a = new PlayerId(attacker.getUUID());
        PlayerId v = new PlayerId(victim.getUUID());
        if (Jail.held(v)) return no(why, "held");
        OrgId side = warSide(rt, attacker, victim, a, v);
        OrgId mine = Ranks.kingdomOf(rt.state, a).map(rt.state::root).orElse(null);
        if (side == null) {
            if (mine == null) return no(why, "no kingdom");
            if (!mayArrest(rt, a, mine)) return no(why, "no arrest power");
            OrgId wanted = Justice.fugitiveOf(rt.state, v, now);
            OrgId theirs = Ranks.kingdomOf(rt.state, v).map(rt.state::root).orElse(null);
            if ((wanted != null && rt.state.root(wanted).equals(mine)) || mine.equals(theirs)) side = mine;
        }
        if (side == null) return no(why, "not capturable");
        var hold = Justice.mayHold(rt.state, rt.knobs, side, v, now);
        if (hold != null) return no(why, hold.key());
        return freeCell(rt, side) == null ? no(why, "no free cell") : side;
    }

    /**
     * Staff capture anyone playing, in any kingdom or none, with no war, rest day or cell needed for the down (the jail
     * needs a free cell). Never another staff member or an operator, and never where PvP is off: spawn or a portal zone.
     * Staff may be in creative.
     */
    private static OrgId staffFor(ServerPlayer attacker, ServerPlayer victim, OrgId staff, String[] why) {
        if (attacker.isSpectator() || !playing(victim)) return no(why, "mode");
        if (SpawnRules.isOp(victim)) return no(why, "op");
        if (staffSide(victim) != null) return no(why, "staff");
        if (busy(attacker) || CARRIED.containsKey(victim.getUUID())) return no(why, "busy");
        if (SpawnRules.inSpawn(victim) || SpawnRules.inSpawn(attacker)) return no(why, "spawn");
        if (PortalSafeZone.inZone(victim.level(), victim.blockPosition())) return no(why, "portal zone");
        if (Jail.held(new PlayerId(victim.getUUID()))) return no(why, "held");
        return staff;
    }

    private static OrgId no(String[] why, String reason) {
        why[0] = reason;
        return null;
    }

    /** The captor's side in a war fight now, or null: both on the war hour field for two kingdoms, or opposite in a beef. */
    private static OrgId warSide(CharterRuntime rt, ServerPlayer attacker, ServerPlayer victim, PlayerId a, PlayerId v) {
        if (Battles.of(rt.state).running && BattleWorld.onField(rt, attacker) && BattleWorld.onField(rt, victim)) {
            OrgId mine = Ranks.kingdomOf(rt.state, a).map(rt.state::root).orElse(null);
            OrgId theirs = Ranks.kingdomOf(rt.state, v).map(rt.state::root).orElse(null);
            if (mine != null && theirs != null && !mine.equals(theirs)) return mine;
        }
        SeasonBook.Beef b = Beefs.onField(rt.state).filter(x -> Beefs.FIGHT.equals(x.stage)).orElse(null);
        if (b != null && !b.out.contains(a) && !b.out.contains(v)) {
            OrgId mine = b.fighters.get(a);
            OrgId theirs = b.fighters.get(v);
            if (mine != null && theirs != null && !mine.equals(theirs)) return rt.state.root(mine);
        }
        return null;
    }

    /** One of the kingdom's cells with room for a capture, or null. */
    public static CellBook.Cell freeCell(CharterRuntime rt, OrgId side) {
        for (CellBook.Cell cell : Cells.ownCells(rt, side)) {
            if (Cells.prisonersIn(rt, cell) < Math.max(1, rt.knobs.cellCapacity)) return cell;
        }
        return null;
    }

    // ---- hits ----

    private static boolean allowDamage(Entity entity, DamageSource source) {
        // A duel hit is the duel's to answer: never a down, never a capture.
        if (charter.mc.duel.Duels.duelHit(entity, source)) return true;
        if (!(entity instanceof ServerPlayer victim) || !CharterServer.running()) return true;
        // A frozen player is never downed, finished, captured or arrested, and a frozen attacker does none of it.
        if (charter.mc.moderation.Freeze.involved(victim, source)) return false;
        boolean bypass = source.is(DamageTypeTags.BYPASSES_INVULNERABILITY);
        Player behind = FriendlyFire.playerBehind(source.getEntity());
        ServerPlayer attacker = behind instanceof ServerPlayer sp && sp != victim ? sp : null;
        // A downed or carried player cannot fight back.
        if (attacker != null && busy(attacker)) return false;
        Down down = DOWNED.get(victim.getUUID());
        if (down != null) {
            if (FINISHING.contains(victim.getUUID())) return true;
            if (attacker == null) return bypass;
            if (ticks - down.from < GRACE_TICKS) return false;
            if (down.staff) {
                // Only staff touch a staff down, and a plain hit never finishes it.
                if (staffSide(attacker) == null) return false;
                if (!attacker.isShiftKeyDown()) Cues.actionBar(attacker, Text.get("capture.staff_prompt"), ChatFormatting.GOLD);
                else staffJail(attacker, victim, down.side);
                return false;
            }
            if (attacker.isShiftKeyDown()) {
                OrgId side = sideFor(attacker, victim);
                if (side == null) Cues.actionBar(attacker, Text.get("capture.cannot"), ChatFormatting.RED);
                else capture(attacker, victim, side);
            } else {
                FINISH_QUEUE.put(victim.getUUID(), attacker.getUUID());
            }
            return false;
        }
        Carry carry = CARRIED.get(victim.getUUID());
        if (carry != null) {
            if (FINISHING.contains(victim.getUUID())) return true;
            if (attacker == null) return bypass;
            // Only the captor may end it, by finishing them; nobody else lands a hit on a carried prisoner.
            if (attacker.getUUID().equals(carry.captor)) FINISH_QUEUE.put(victim.getUUID(), attacker.getUUID());
            return false;
        }
        // An officer takes their own kingdom's members with a lead now (owner, 2026-11-13: a sneaking hit was too easy by
        // accident with friendly fire on), so a sneaking hit on a kingdom mate is only a hit.
        return true;
    }

    /**
     * A lead used by an officer on a member of their own kingdom (owner, 2026-11-13): taken at once and walked to a cell,
     * as the sneaking hit used to. False when this rule does not apply (capture off, another kingdom, no arrest power,
     * either player already busy), so the caller falls back to the plain arrest.
     */
    public static boolean leadCitizen(ServerPlayer officer, ServerPlayer citizen) {
        if (!CharterServer.running() || !on(citizen.getUUID())) return false;
        if (busy(officer) || carrying(officer) || busy(citizen)) return false;
        return citizenArrest(officer, citizen);
    }

    private static boolean citizenArrest(ServerPlayer officer, ServerPlayer citizen) {
        CharterRuntime rt = rt();
        PlayerId o = new PlayerId(officer.getUUID());
        PlayerId c = new PlayerId(citizen.getUUID());
        OrgId mine = Ranks.kingdomOf(rt.state, o).map(rt.state::root).orElse(null);
        OrgId theirs = Ranks.kingdomOf(rt.state, c).map(rt.state::root).orElse(null);
        if (mine == null || !mine.equals(theirs) || !mayArrest(rt, o, mine)) return false;
        OrgId side = sideFor(officer, citizen);
        if (side == null) {
            Cues.actionBar(officer, Text.get("capture.cannot"), ChatFormatting.RED);
            return true;
        }
        capture(officer, citizen, side);
        return true;
    }

    // ---- the down ----

    static void down(ServerPlayer victim, ServerPlayer attacker, OrgId side) {
        Down down = new Down();
        down.downer = attacker.getUUID();
        down.side = side;
        down.from = ticks;
        down.until = ticks + Math.max(1, rt().knobs.downSeconds) * 20L;
        victim.setHealth(1.0F);
        victim.clearFire();
        victim.stopRiding();
        down.staff = side.equals(staffSide(attacker));
        down.at = victim.position();
        down.seatMade = ticks;
        down.seat = seat(victim, down.at);
        DOWNED.put(victim.getUUID(), down);
        title(victim, Text.get("capture.down_title"), Text.get("capture.down_seconds", "seconds", secondsLeft(down.until)));
        if (down.staff) {
            Cues.actionBar(attacker, Text.get("capture.staff_prompt"), ChatFormatting.GOLD);
            return;
        }
        // A downed beef fighter is still in until the down ends (owner, 2026-11-13): a finish or the bleed out is a death,
        // which puts them out; a capture puts them out too (capture()). Out at the down, no sneaking hit could take them.
        CombatLog.tag(victim);
        CombatLog.tag(attacker);
        Cues.actionBar(attacker, Text.get("capture.prompt"), ChatFormatting.GOLD);
    }

    /** Seats the downed player on an invisible stand at the down spot: always that spot, never where they are now. */
    private static ArmorStand seat(ServerPlayer victim, Vec3 at) {
        if (!(victim.level() instanceof ServerLevel level)) return null;
        ArmorStand seat = EntityTypes.ARMOR_STAND.create(level, EntitySpawnReason.TRIGGERED);
        if (seat == null) return null;
        seat.setPos(at.x, at.y - 0.4, at.z);
        seat.setInvisible(true);
        seat.setNoGravity(true);
        seat.setPermanentlyInvulnerable(true);
        seat.setSilent(true);
        seat.addTag(SEAT_TAG);
        placingSeat = true;
        try {
            level.addFreshEntity(seat);
        } finally {
            placingSeat = false;
        }
        if (seat.isRemoved()) return null;
        victim.startRiding(seat, true, false);
        return seat;
    }

    /** Holds a downed player on the down spot when there is no seat to sit on. */
    private static void holdAt(ServerPlayer victim, Vec3 at) {
        if (at == null || !(victim.level() instanceof ServerLevel level)) return;
        victim.resetFallDistance();
        if (victim.position().distanceToSqr(at) > 0.25) {
            if (victim.isPassenger()) victim.stopRiding();
            victim.teleportTo(level, at.x, at.y, at.z, Set.of(), victim.getYRot(), victim.getXRot(), true);
            victim.setDeltaMovement(Vec3.ZERO);
        }
    }

    private static void unseat(ServerPlayer victim, Down down) {
        if (victim.getVehicle() == down.seat) victim.stopRiding();
        if (down.seat != null) down.seat.discard();
    }

    private static int secondsLeft(long until) {
        return (int) Math.max(0, (until - ticks + 19) / 20);
    }

    private static void title(ServerPlayer player, String title, String subtitle) {
        player.connection.send(new ClientboundSetTitlesAnimationPacket(0, 30, 5));
        player.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal(subtitle).withStyle(ChatFormatting.GRAY)));
        player.connection.send(new ClientboundSetTitleTextPacket(Component.literal(title).withStyle(ChatFormatting.RED)));
    }

    /** A normal death, credited to {@code killer} when given. Runs every death rule (the book, a lifted Nexus) first. */
    public static void finish(ServerPlayer victim, ServerPlayer killer) {
        UUID id = victim.getUUID();
        Down down = DOWNED.remove(id);
        if (down != null) unseat(victim, down);
        Carry carry = CARRIED.remove(id);
        if (carry != null) restoreMode(victim);
        if (!victim.isAlive() || !(victim.level() instanceof ServerLevel level)) return;
        DamageSource src = killer != null ? level.damageSources().playerAttack(killer) : level.damageSources().genericKill();
        // In a running Juggernaut arena or a Friendly PvP area nobody dies: the save stands in for the death, once.
        if (charter.mc.land.FriendlyAreas.anySave(victim, src)) return;
        FINISHING.add(id);
        try {
            victim.setInvulnerableTime(0);
            victim.hurtServer(level, src, Float.MAX_VALUE);
            if (victim.isAlive()) {
                victim.setHealth(0.0F);
                victim.die(src);
            }
        } finally {
            FINISHING.remove(id);
        }
    }

    // ---- the capture ----

    static void capture(ServerPlayer captor, ServerPlayer prisoner, OrgId side) {
        if (side.equals(staffSide(captor))) {
            staffJail(captor, prisoner, side);
            return;
        }
        CharterRuntime rt = rt();
        Down down = DOWNED.remove(prisoner.getUUID());
        if (down != null) unseat(prisoner, down);
        Carry carry = new Carry();
        carry.captor = captor.getUUID();
        carry.side = side;
        carry.until = ticks + Math.max(1, rt.knobs.captureCarryMinutes) * 60L * 20L;
        carry.active = net.minecraft.util.Util.getMillis() - prisoner.getLastActionTime()
                <= charter.time.Durations.minutes(rt.knobs.presenceAfkMinutes);
        CARRIED.put(prisoner.getUUID(), carry);
        prisoner.setHealth(Math.max(prisoner.getHealth(), Math.min(CAPTURED_HEALTH, prisoner.getMaxHealth())));
        makeCaptive(prisoner);
        PlayerId c = new PlayerId(captor.getUUID());
        PlayerId p = new PlayerId(prisoner.getUUID());
        rt.engine.recordSystem(List.of(new ContractEvents.Captured(rt.clock.now(), side, p, c)));
        // In a war fight the capture is the kill: it scores, and a beef fighter is out at once.
        if (Battles.of(rt.state).running && BattleWorld.onField(rt, captor) && BattleWorld.onField(rt, prisoner)) {
            OrgId scored = Battles.killed(rt.state, rt.knobs, rt.clock.now(), c, p);
            if (scored != null) SCORED.add(prisoner.getUUID());
            if (scored != null) Cues.actionBar(captor, Text.get("battle.kill", "kingdom", rt.describe.org(scored)), ChatFormatting.GOLD);
        }
        // A beef fighter taken is out, as a kill would put them: last kingdom standing can be called now.
        rt.engine.recordSystem(Beefs.gone(rt.state, rt.knobs, rt.clock.now(), p));
        title(prisoner, Text.get("capture.taken_title"), Text.get("capture.taken_by", "player", captor.getName().getString()));
        Cues.actionBar(captor, Text.get("capture.carry", "time", clock(carry.until)), ChatFormatting.GOLD);
    }

    private static String clock(long until) {
        int s = secondsLeft(until);
        return (s / 60) + ":" + String.format(java.util.Locale.ROOT, "%02d", s % 60);
    }

    /**
     * A staff capture: straight into the admin kingdom's first free cell, from anywhere, with no carry and no kill credit.
     * With no free cell, or a sentence the rules refuse, they stay down and staff are told why. A siege log line each time.
     */
    static boolean staffJail(ServerPlayer captor, ServerPlayer prisoner, OrgId side) {
        UUID captorId = captor.getUUID();
        String captorName = captor.getName().getString();
        CharterRuntime rt = rt();
        CellBook.Cell cell = freeCell(rt, side);
        if (cell == null) {
            Cues.actionBar(captor, Text.get("capture.staff_no_cell"), ChatFormatting.RED);
            return false;
        }
        Carry carry = new Carry();
        carry.captor = captorId;
        carry.side = side;
        carry.staff = true;
        long now = rt.clock.now();
        PlayerId p = new PlayerId(prisoner.getUUID());
        if (!deliver(prisoner, carry, cell)) {
            Cues.actionBar(captor, Text.get("capture.cell_refused"), ChatFormatting.RED);
            return false;
        }
        Down down = DOWNED.remove(prisoner.getUUID());
        if (down != null) unseat(prisoner, down);
        rt.engine.recordSystem(List.of(new ContractEvents.Captured(now, side, p, new PlayerId(captorId))));
        prisoner.setHealth(Math.max(prisoner.getHealth(), Math.min(CAPTURED_HEALTH, prisoner.getMaxHealth())));
        Jail.putInCell(prisoner, cell);
        String line = "staff capture " + prisoner.getName().getString() + " to cell " + cell.name + " in " + rt.describe.core(cell.keep)
                + " for " + Math.max(rt.knobs.captureStaffSentenceMinutes, rt.knobs.confinementMinMinutes) + "m";
        rt.siegeLog.admin(now, captorName, line);
        charter.mc.CharterMod.LOG.info("Charter: {} by {}", line, captorName);
        return true;
    }

    /**
     * Staff froze this player: a down ends with them up again, a carry ends with them free, and a prisoner they were
     * walking goes free. No death, no score.
     */
    public static void release(ServerPlayer player) {
        UUID id = player.getUUID();
        FINISH_QUEUE.remove(id);
        Down down = DOWNED.get(id);
        if (down != null) getUp(player, down);
        Carry carry = CARRIED.get(id);
        if (carry != null) free(player, carry, "staff");
        MinecraftServer server = server();
        if (server == null) return;
        for (Map.Entry<UUID, Carry> e : List.copyOf(CARRIED.entrySet())) {
            if (!e.getValue().captor.equals(id)) continue;
            ServerPlayer prisoner = server.getPlayerList().getPlayer(e.getKey());
            if (prisoner != null) free(prisoner, e.getValue(), "staff");
            else CARRIED.remove(e.getKey());
        }
    }

    /** A staff down ran out or its player left: up again at a few hearts, no death. */
    static void getUp(ServerPlayer victim, Down down) {
        DOWNED.remove(victim.getUUID());
        unseat(victim, down);
        // Up where they went down, not wherever they drifted.
        holdAt(victim, down.at);
        victim.setHealth(Math.max(victim.getHealth(), Math.min(CAPTURED_HEALTH, victim.getMaxHealth())));
        title(victim, Text.get("capture.up_title"), Text.get("capture.up"));
    }

    /** Walks the prisoner into this cell: the sentence, then the kill credit. False if the rules refused it. */
    static boolean deliver(ServerPlayer prisoner, Carry carry, CellBook.Cell cell) {
        CharterRuntime rt = rt();
        PlayerId p = new PlayerId(prisoner.getUUID());
        PlayerId c = new PlayerId(carry.captor);
        Outcome outcome = rt.engine.run(new Actor.System(), new DeliverCapture(carry.side, p, c, cell.keep, cell.name, carry.staff));
        if (!outcome.done()) return false;
        CARRIED.remove(prisoner.getUUID());
        long now = rt.clock.now();
        if (carry.active) {
            if (rt.knobs.bountyEnabled) rt.engine.recordSystem(charter.bounty.Bounties.kill(rt.state, rt.knobs, now, c, p));
            if (rt.knobs.guildEnabled) rt.engine.recordSystem(charter.guild.Guild.kill(rt.state, rt.knobs, now, c, p));
        }
        long minutes = rt.state.contracts.live().stream()
                .filter(k -> k.subject.isPlayer() && k.subject.player().equals(p) && k.term(Term.Confinement.class) != null)
                .mapToLong(k -> k.term(Term.Confinement.class).durationMillis() / 60_000L).max().orElse(rt.knobs.captureSentenceMinutes);
        String span = charter.mc.justice.JusticePages.span(minutes * 60_000L);
        title(prisoner, Text.get("capture.jailed_title"), Text.get("capture.jailed", "time", span));
        ServerPlayer captor = server() == null ? null : server().getPlayerList().getPlayer(carry.captor);
        if (captor != null) Cues.actionBar(captor, Text.get("capture.delivered", "player", prisoner.getName().getString(), "time", span), ChatFormatting.GREEN);
        return true;
    }

    /** The lines of the last let go (to the captor, to the prisoner), for gametests. */
    public static List<String> lastLetGo = List.of();

    /** A sneaking right-click by the captor on the player they carry lets them go. False for anyone else. */
    public static boolean letGoByHand(ServerPlayer captor, ServerPlayer prisoner) {
        if (!captor.isShiftKeyDown()) return false;
        return letGo(captor, prisoner);
    }

    /**
     * The captor lets their prisoner go at once (owner, 2026-11-14: "need a let them go action"): free where they stand,
     * no penalty and no escape. Nothing in the rules changes: a capture imposes nothing until the cell, so no limit was
     * used and none is given back. False if this captor is not carrying them.
     */
    public static boolean letGo(ServerPlayer captor, ServerPlayer prisoner) {
        Carry carry = CARRIED.get(prisoner.getUUID());
        if (carry == null || !carry.captor.equals(captor.getUUID())) return false;
        if (SCORED.contains(prisoner.getUUID())) {
            // A war hour capture already scored the kill: let go on the field, they could be downed and scored again.
            Cues.actionBar(captor, Text.get("capture.letgo_scored"), ChatFormatting.RED);
            return true;
        }
        CARRIED.remove(prisoner.getUUID());
        restoreMode(prisoner);
        prisoner.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        prisoner.resetFallDistance();
        String toPrisoner = Text.get("capture.let_go_you", "player", captor.getName().getString());
        String toCaptor = Text.get("capture.let_go", "player", prisoner.getName().getString());
        lastLetGo = List.of(toCaptor, toPrisoner);
        title(prisoner, Text.get("capture.free_title"), toPrisoner);
        prisoner.sendSystemMessage(Component.literal(toPrisoner).withStyle(ChatFormatting.GREEN));
        captor.sendSystemMessage(Component.literal(toCaptor).withStyle(ChatFormatting.GREEN));
        charter.mc.CharterMod.LOG.info("Charter: {} let {} go", captor.getName().getString(), prisoner.getName().getString());
        return true;
    }

    /** Lets go of everyone this captor carries, for the typed command. How many went free. */
    public static int letGoAll(ServerPlayer captor) {
        MinecraftServer server = server();
        if (server == null) return 0;
        int let = 0;
        for (Map.Entry<UUID, Carry> e : List.copyOf(CARRIED.entrySet())) {
            if (!e.getValue().captor.equals(captor.getUUID())) continue;
            ServerPlayer prisoner = server.getPlayerList().getPlayer(e.getKey());
            if (prisoner != null && letGo(captor, prisoner) && !CARRIED.containsKey(e.getKey())) let++;
        }
        return let;
    }

    /** The prisoner goes free where they stand. */
    static void free(ServerPlayer prisoner, Carry carry, String why) {
        CARRIED.remove(prisoner.getUUID());
        restoreMode(prisoner);
        CharterRuntime rt = rt();
        rt.engine.recordSystem(List.of(new ContractEvents.CaptureLost(rt.clock.now(), carry.side, new PlayerId(prisoner.getUUID()), why)));
        title(prisoner, Text.get("capture.free_title"), Text.get("capture.free_" + why));
        ServerPlayer captor = server() == null ? null : server().getPlayerList().getPlayer(carry.captor);
        if (captor != null) Cues.actionBar(captor, Text.get("capture.lost", "player", prisoner.getName().getString()), ChatFormatting.RED);
    }

    private static MinecraftServer server() {
        return CharterServer.server();
    }

    // ---- adventure mode ----

    private static void makeCaptive(ServerPlayer player) {
        if (mode(player) == GameType.SURVIVAL) {
            PRIOR.put(player.getUUID(), GameType.SURVIVAL);
            player.setGameMode(GameType.ADVENTURE);
        }
        if (mode(player) == GameType.ADVENTURE) player.addTag(CAPTIVE_TAG);
    }

    private static void restoreMode(ServerPlayer player) {
        if (!player.entityTags().contains(CAPTIVE_TAG)) return;
        player.removeTag(CAPTIVE_TAG);
        GameType prior = PRIOR.remove(player.getUUID());
        if (mode(player) == GameType.ADVENTURE) {
            player.setGameMode(prior != null ? prior : server() == null ? GameType.SURVIVAL : server().getDefaultGameType());
        }
    }

    /** Carried or in a cell (with the rule on): adventure mode. Nothing else keeps the tag, so a restart cannot strand anyone. */
    private static void keepMode(ServerPlayer player) {
        boolean captive = CARRIED.containsKey(player.getUUID());
        if (!captive && on(player.getUUID()) && !player.isSpectator()) {
            captive = Jail.holding(new PlayerId(player.getUUID())).map(c -> c.term(Term.Confinement.class) != null).orElse(false);
        }
        if (captive && player.isAlive()) makeCaptive(player);
        else if (!captive) restoreMode(player);
    }

    // ---- the tick ----

    private static void tick(MinecraftServer server) {
        ticks++;
        if (!CharterServer.running()) return;
        if (!FINISH_QUEUE.isEmpty()) {
            Map<UUID, UUID> queue = new HashMap<>(FINISH_QUEUE);
            FINISH_QUEUE.clear();
            queue.forEach((victim, killer) -> {
                ServerPlayer v = server.getPlayerList().getPlayer(victim);
                if (v != null && !charter.mc.moderation.Freeze.frozen(v)) finish(v, server.getPlayerList().getPlayer(killer));
            });
        }
        for (Map.Entry<UUID, Down> e : List.copyOf(DOWNED.entrySet())) {
            ServerPlayer victim = server.getPlayerList().getPlayer(e.getKey());
            if (victim == null) {
                DOWNED.remove(e.getKey());
                continue;
            }
            Down down = e.getValue();
            if (charter.mc.moderation.Freeze.frozen(victim)) {
                release(victim);
                continue;
            }
            if (ticks >= down.until) {
                if (down.staff) getUp(victim, down);
                else finish(victim, server.getPlayerList().getPlayer(down.downer));
                continue;
            }
            victim.resetFallDistance();
            if (down.seat == null || down.seat.isRemoved()) {
                // Something removed the seat: held on the spot, and a new seat at the same spot at most once a second.
                holdAt(victim, down.at);
                if (ticks - down.seatMade >= 20) {
                    down.seatMade = ticks;
                    down.seat = seat(victim, down.at);
                }
            } else {
                // The seat has no gravity, so anything that nudges it would carry the rider off: keep it on the spot.
                if (down.at != null && down.seat.position().distanceToSqr(down.at.add(0, -0.4, 0)) > 0.01) {
                    down.seat.setPos(down.at.x, down.at.y - 0.4, down.at.z);
                    down.seat.setDeltaMovement(Vec3.ZERO);
                }
                if (victim.getVehicle() != down.seat) {
                    holdAt(victim, down.at);
                    victim.startRiding(down.seat, true, false);
                }
            }
            if (ticks % 20 == 0) {
                title(victim, Text.get("capture.down_title"), Text.get("capture.down_seconds", "seconds", secondsLeft(down.until)));
                ServerPlayer downer = server.getPlayerList().getPlayer(down.downer);
                if (downer != null && downer.distanceTo(victim) < 24) {
                    Cues.actionBar(downer, Text.get(down.staff ? "capture.staff_prompt" : "capture.prompt"), ChatFormatting.GOLD);
                }
            }
        }
        for (Map.Entry<UUID, Carry> e : List.copyOf(CARRIED.entrySet())) {
            ServerPlayer prisoner = server.getPlayerList().getPlayer(e.getKey());
            Carry carry = e.getValue();
            if (prisoner == null) {
                CARRIED.remove(e.getKey());
                continue;
            }
            ServerPlayer captor = server.getPlayerList().getPlayer(carry.captor);
            if (charter.mc.moderation.Freeze.frozen(prisoner) || (captor != null && charter.mc.moderation.Freeze.frozen(captor))) {
                free(prisoner, carry, "staff");
                continue;
            }
            if (captor == null || !captor.isAlive()) {
                free(prisoner, carry, "captor");
                continue;
            }
            if (ticks >= carry.until) {
                free(prisoner, carry, "time");
                continue;
            }
            follow(prisoner, captor);
            if (ticks % 4 == 0) rope(prisoner, captor);
            if (ticks % 10 == 0) {
                CellBook.Cell cell = cellAround(prisoner, carry.side);
                carry.inside = cell == null ? 0 : carry.inside + 10;
                if (cell != null && carry.inside >= DELIVER_TICKS && !deliver(prisoner, carry, cell)) {
                    Cues.actionBar(captor, Text.get("capture.cell_refused"), ChatFormatting.RED);
                    carry.inside = 0;
                }
            }
            if (ticks % 20 == 0 && CARRIED.containsKey(e.getKey())) {
                Cues.actionBar(captor, Text.get("capture.carry", "time", clock(carry.until)), ChatFormatting.GOLD);
                Cues.actionBar(prisoner, Text.get("capture.held_by", "player", captor.getName().getString()), ChatFormatting.RED);
            }
        }
        if (ticks % 20 == 0) {
            if (!SCORED.isEmpty() && !Battles.of(rt().state).running) SCORED.clear();
            for (ServerPlayer p : server.getPlayerList().getPlayers()) keepMode(p);
        }
    }

    /** The cell of the side the prisoner stands in, with room; null when none. */
    private static CellBook.Cell cellAround(ServerPlayer prisoner, OrgId side) {
        CharterRuntime rt = rt();
        for (CellBook.Cell cell : Cells.ownCells(rt, side)) {
            if (Jail.inside(cell, prisoner) && Cells.prisonersIn(rt, cell) < Math.max(1, rt.knobs.cellCapacity)) return cell;
        }
        return null;
    }

    /** Pulled back past the leash, put beside the captor past the snap or across a dimension. */
    private static void follow(ServerPlayer prisoner, ServerPlayer captor) {
        var knobs = rt().knobs;
        if (prisoner.level() != captor.level()) {
            snap(prisoner, captor);
            return;
        }
        double d = prisoner.distanceTo(captor);
        if (d > knobs.captureSnapBlocks) {
            snap(prisoner, captor);
        } else if (d > knobs.captureLeashBlocks) {
            Vec3 pull = captor.position().subtract(prisoner.position()).normalize().scale(Math.min(1.0, (d - knobs.captureLeashBlocks) * 0.3 + 0.2));
            prisoner.setDeltaMovement(pull.x, Math.max(prisoner.getDeltaMovement().y, pull.y * 0.5), pull.z);
            prisoner.needsSync = true;
        }
    }

    private static void snap(ServerPlayer prisoner, ServerPlayer captor) {
        if (!(captor.level() instanceof ServerLevel level)) return;
        prisoner.teleportTo(level, captor.getX(), captor.getY(), captor.getZ(), Set.of(), prisoner.getYRot(), prisoner.getXRot(), true);
    }

    private static void rope(ServerPlayer prisoner, ServerPlayer captor) {
        if (!(captor.level() instanceof ServerLevel level) || prisoner.level() != level) return;
        Vec3 from = captor.position().add(0, 1.0, 0);
        Vec3 to = prisoner.position().add(0, 1.0, 0);
        int dots = (int) Math.min(24, Math.max(2, from.distanceTo(to) * 2));
        for (int i = 1; i < dots; i++) {
            Vec3 at = from.lerp(to, (double) i / dots);
            level.sendParticles(ROPE, at.x, at.y, at.z, 1, 0, 0, 0, 0);
        }
    }

    // ---- leaving and dying ----

    /** A player died: their down or carry is over, and a captor's prisoner goes free. */
    static void gone(ServerPlayer dead) {
        Down down = DOWNED.remove(dead.getUUID());
        if (down != null) unseat(dead, down);
        if (CARRIED.remove(dead.getUUID()) != null) restoreMode(dead);
        MinecraftServer server = server();
        if (server == null) return;
        for (Map.Entry<UUID, Carry> e : List.copyOf(CARRIED.entrySet())) {
            if (!e.getValue().captor.equals(dead.getUUID())) continue;
            ServerPlayer prisoner = server.getPlayerList().getPlayer(e.getKey());
            if (prisoner != null) free(prisoner, e.getValue(), "captor");
            else CARRIED.remove(e.getKey());
        }
    }

    /**
     * A player logged out. Downed: the death, now. Carried: delivered to the side's first free cell, else the death, so
     * leaving is never an escape. A captor who leaves frees the prisoner.
     */
    public static void left(ServerPlayer player) {
        if (!CharterServer.running()) return;
        MinecraftServer server = server();
        Down down = DOWNED.get(player.getUUID());
        if (down != null && down.staff) {
            // Never a sentence nobody chose: staff have admin imprison for one who logged out.
            getUp(player, down);
            return;
        }
        if (down != null) {
            finish(player, server == null ? null : server.getPlayerList().getPlayer(down.downer));
            return;
        }
        Carry carry = CARRIED.get(player.getUUID());
        if (carry != null) {
            CellBook.Cell cell = freeCell(rt(), carry.side);
            if (cell != null && deliver(player, carry, cell)) {
                charter.mc.justice.Jail.putInCell(player, cell);
                return;
            }
            finish(player, server == null ? null : server.getPlayerList().getPlayer(carry.captor));
            return;
        }
        for (Map.Entry<UUID, Carry> e : List.copyOf(CARRIED.entrySet())) {
            if (!e.getValue().captor.equals(player.getUUID()) || server == null) continue;
            ServerPlayer prisoner = server.getPlayerList().getPlayer(e.getKey());
            if (prisoner != null) free(prisoner, e.getValue(), "captor");
            else CARRIED.remove(e.getKey());
        }
    }

    // ---- for gametests ----

    /** Treats these players as if captures were on. */
    public static void scope(UUID... players) {
        SCOPE.addAll(List.of(players));
    }

    /** Forgets everything about these players, and puts their mode back. */
    public static void forget(ServerPlayer... players) {
        for (ServerPlayer p : players) {
            Down down = DOWNED.remove(p.getUUID());
            if (down != null) unseat(p, down);
            CARRIED.remove(p.getUUID());
            CARRIED.values().removeIf(c -> c.captor.equals(p.getUUID()));
            restoreMode(p);
            SCOPE.remove(p.getUUID());
            FINISH_QUEUE.remove(p.getUUID());
        }
    }

    /** Runs out the down's time now: the bleed out at the next tick. */
    public static void bleedNow(ServerPlayer victim) {
        Down down = DOWNED.get(victim.getUUID());
        if (down != null) down.until = ticks;
    }

    /** Ends the grace after a down, so a test's next hit counts. */
    /** One pass of the capture tick, for gametests that follow a down over its whole timer in one game tick. */
    public static void tickOnce(MinecraftServer server) {
        tick(server);
    }

    public static void skipGrace(ServerPlayer victim) {
        Down down = DOWNED.get(victim.getUUID());
        if (down != null) down.from = ticks - GRACE_TICKS;
    }

    /** Runs out the carry's time now. */
    public static void carryRunsOut(ServerPlayer prisoner) {
        Carry carry = CARRIED.get(prisoner.getUUID());
        if (carry != null) carry.until = ticks;
    }

    /** The seat a downed player sits on, or null. */
    public static Entity seatOf(ServerPlayer victim) {
        Down down = DOWNED.get(victim.getUUID());
        return down == null ? null : down.seat;
    }
}
