package charter.mc.cmd;

import charter.config.Knobs;
import charter.id.CoreId;
import charter.id.OrgId;
import charter.land.Core;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.book.Cues;
import charter.mc.granary.GranaryService;
import charter.mc.granary.Granaries;
import charter.mc.justice.Jail;
import charter.mc.land.Fixtures;
import charter.mc.land.Protection;
import charter.org.MemberRecord;
import com.mojang.brigadier.Command;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.BossEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * {@code /home}, {@code /keep}, {@code /outpost}, {@code /spawn} and {@code /hub} (protected keeps, K3). {@code /hub} takes anyone
 * to the Nexus of the admin kingdom, the server's spawn town, whatever kingdom they belong to. Each waits a few seconds, cancelled by moving
 * or taking damage, then takes the player to their bed, their nation's keep, or their organization's outpost. A journey
 * may cross dimensions when both ends are on {@link Knobs#teleportDimensions}; Pocket Dungeons dimensions never are, and
 * nobody held by the law travels. A cooldown follows. {@code /outpost} also costs food from that outpost's supply and is
 * refused when the supply is empty; the other two are free. Charter does not own beds: {@code /home} reads the vanilla
 * spawn point.
 */
public final class Teleports {

    /** {@code TPA} is a player's accepted /tpa or /tpahere: its own commands start it ({@link TpaCommands}). */
    public enum Kind { HOME, KEEP, OUTPOST, SPAWN, HUB, FRONTIER, TPA }

    /**
     * A journey waiting to start. {@code bar} is the boss bar that fills over the warm-up; it goes when the wait ends.
     * {@code level} goes with {@code start}: the same coordinates in another dimension are not the same place.
     */
    private record Pending(Kind kind, ServerLevel level, Vec3 start, int ticksLeft, float health, int total, ServerBossEvent bar) {
    }

    /** Where a journey ends. {@code note} is a lang key said on arrival, or null. */
    private record Dest(ServerLevel level, double x, double y, double z, CoreId outpost, String note) {
        Dest(ServerLevel level, double x, double y, double z, CoreId outpost) {
            this(level, x, y, z, outpost, null);
        }
    }

    private static final Map<UUID, Pending> PENDING = new HashMap<>();
    private static final Map<UUID, Long> READY_AT = new HashMap<>();
    /** For a {@code TPA} journey: the player the traveller goes to, read again on arrival. */
    private static final Map<UUID, UUID> TPA_TO = new HashMap<>();

    private Teleports() {
    }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> {
            for (Kind kind : Kind.values()) {
                if (kind == Kind.TPA) continue;
                String name = kind.name().toLowerCase(java.util.Locale.ROOT);
                Command<CommandSourceStack> run = ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayer();
                    if (player == null) return 0;
                    String refusal = start(player, kind);
                    if (refusal != null) {
                        ctx.getSource().sendFailure(Chat.bad(refusal));
                        return 0;
                    }
                    return 1;
                };
                // The plain name, and under /charter in case another mod on a server owns it.
                dispatcher.register(Commands.literal(name).executes(run));
                dispatcher.register(Commands.literal("charter").then(Commands.literal(name).executes(run)));
            }
            // Players look for /warp. It moves nobody; it lists the journeys they can make.
            Command<CommandSourceStack> warp = ctx -> {
                ServerPlayer player = ctx.getSource().getPlayer();
                if (player == null) return 0;
                list(player).forEach(player::sendSystemMessage);
                return 1;
            };
            dispatcher.register(Commands.literal("warp").executes(warp));
            dispatcher.register(Commands.literal("charter").then(Commands.literal("warp").executes(warp)));
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (PENDING.isEmpty() || !CharterServer.running()) return;
            for (UUID id : List.copyOf(PENDING.keySet())) {
                Pending pending = PENDING.get(id);
                ServerPlayer player = server.getPlayerList().getPlayer(id);
                if (player == null) {
                    PENDING.remove(id).bar().removeAllPlayers();
                } else if (player.level() != pending.level() || player.position().distanceToSqr(pending.start()) > 0.04) {
                    cancel(player, "teleport.moved");
                } else if (player.getHealth() < pending.health()) {
                    cancel(player, "teleport.hurt");
                } else if (pending.ticksLeft() <= 1) {
                    PENDING.remove(id).bar().removeAllPlayers();
                    String refusal = finish(player, pending.kind());
                    if (refusal != null) {
                        player.sendSystemMessage(Chat.bad(refusal));
                        Cues.actionBar(player, refusal, ChatFormatting.RED);
                    }
                } else {
                    int left = pending.ticksLeft() - 1;
                    pending.bar().setProgress(1.0F - (float) left / pending.total());
                    PENDING.put(id, new Pending(pending.kind(), pending.level(), pending.start(), left, Math.min(pending.health(), player.getHealth()),
                            pending.total(), pending.bar()));
                }
            }
        });
        // A player who leaves mid wait takes nothing with them: the wait and its bar go.
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            Pending pending = PENDING.remove(handler.player.getUUID());
            if (pending != null) pending.bar().removeAllPlayers();
            TPA_TO.remove(handler.player.getUUID());
        });
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamage, damageTaken, blocked) -> {
            if (damageTaken > 0 && entity instanceof ServerPlayer player && PENDING.containsKey(player.getUUID())) {
                cancel(player, "teleport.hurt");
            }
        });
    }

    /** The {@code /warp} page: a heading, then one line for each journey that applies to this player. */
    public static List<Component> list(ServerPlayer player) {
        List<Component> lines = new ArrayList<>();
        lines.add(Chat.header(Text.get("teleport.list.header")));
        for (Kind kind : Kind.values()) {
            if (!option(player, kind).shown()) continue;
            String name = kind.name().toLowerCase(java.util.Locale.ROOT);
            lines.add(Chat.run("/" + name, "/" + name).append(Chat.line(" " + Text.get("teleport.list." + name))));
        }
        return lines;
    }

    /**
     * A hit that tagged both players (CombatLog): each one's waiting teleport ends, even when a shield or armour took
     * the whole blow. A struck player who lost health gets the usual "you were hurt" line.
     */
    public static void combatHit(ServerPlayer victim, ServerPlayer hitter, boolean hurt) {
        if (PENDING.containsKey(victim.getUUID())) cancel(victim, hurt ? "teleport.hurt" : "teleport.in_combat");
        if (PENDING.containsKey(hitter.getUUID())) cancel(hitter, "teleport.in_combat");
    }

    /** Whether this player is waiting on a teleport (for tests). */
    public static boolean waiting(ServerPlayer player) {
        return PENDING.containsKey(player.getUUID());
    }

    /** Forgets every wait and cooldown (for tests). */
    public static void reset() {
        for (Pending pending : PENDING.values()) pending.bar().removeAllPlayers();
        PENDING.clear();
        READY_AT.clear();
    }

    /** The boss bar of a waiting journey, or null (for tests). */
    public static ServerBossEvent bar(ServerPlayer player) {
        Pending pending = PENDING.get(player.getUUID());
        return pending == null ? null : pending.bar();
    }

    /** Drops a waiting teleport with no message, as a duel's count starts (third audit, 6). */
    public static void cancelQuietly(ServerPlayer player) {
        TPA_TO.remove(player.getUUID());
        Pending pending = PENDING.remove(player.getUUID());
        if (pending != null) pending.bar().removeAllPlayers();
    }

    private static void cancel(ServerPlayer player, String key) {
        TPA_TO.remove(player.getUUID());
        Pending pending = PENDING.remove(player.getUUID());
        if (pending != null) pending.bar().removeAllPlayers();
        player.sendSystemMessage(Chat.bad(Text.get(key)));
        Cues.actionBar(player, Text.get(key + ".short"), ChatFormatting.RED);
    }

    /**
     * Starts an accepted /tpa or /tpahere: {@code traveller} goes to {@code anchor} after the usual wait, cooldown and
     * checks. Returns the line that refuses it, or null when it began.
     */
    public static String startTpa(ServerPlayer traveller, ServerPlayer anchor) {
        TPA_TO.put(traveller.getUUID(), anchor.getUUID());
        String refusal = start(traveller, Kind.TPA);
        if (refusal != null) TPA_TO.remove(traveller.getUUID());
        return refusal;
    }

    /** Starts a teleport. Returns the plain line that refuses it, or null when it began (or was done at once). */
    public static String start(ServerPlayer player, Kind kind) {
        if (!CharterServer.running()) return Text.get("teleport.not_running");
        CharterRuntime rt = CharterServer.runtime();
        if (PENDING.containsKey(player.getUUID())) return Text.get("teleport.already_waiting");
        if (charter.mc.season.JuggernautWorld.holds(player)) return Text.get("juggernaut.stand");
        if (charter.mc.combat.Capture.holdsTeleport(player)) return Text.get("teleport.captive");
        if (charter.mc.combat.CombatLog.tagged(player)) return Text.get("teleport.in_combat");
        if (charter.mc.duel.Duels.inDuel(player)) return Text.get("teleport.in_duel");
        long wait = READY_AT.getOrDefault(player.getUUID(), 0L) - rt.clock.now();
        if (wait > 0) return Text.get("teleport.cooldown", "seconds", (wait + 999) / 1000);
        // The Frontier's spot is found on arrival, so the wait checks only that the trip may happen.
        Object found = destination(player, kind, kind == Kind.FRONTIER);
        if (found instanceof Refusal refusal) return refusal.text();
        if (rt.knobs.teleportWarmupSeconds <= 0) return finish(player, kind);
        int total = rt.knobs.teleportWarmupSeconds * 20;
        // The wait is shown as a boss bar that fills: Bedrock draws it well and it needs no reading. Chat keeps a copy.
        ServerBossEvent bar = new ServerBossEvent(java.util.UUID.randomUUID(),
                Component.literal(Text.get("teleport.bar." + kind.name().toLowerCase(java.util.Locale.ROOT))),
                BossEvent.BossBarColor.GREEN, BossEvent.BossBarOverlay.PROGRESS);
        bar.setProgress(0.0F);
        bar.addPlayer(player);
        PENDING.put(player.getUUID(), new Pending(kind, player.level(), player.position(), total, player.getHealth(), total, bar));
        player.sendSystemMessage(Chat.line(Text.get("teleport.hold_still", "seconds", rt.knobs.teleportWarmupSeconds)));
        return null;
    }

    /** Takes the player there now: the destination is read again, food is taken, the cooldown starts. */
    private static String finish(ServerPlayer player, Kind kind) {
        CharterRuntime rt = CharterServer.runtime();
        // Took the title during the wait: the trip is off.
        if (charter.mc.season.JuggernautWorld.holds(player)) return Text.get("juggernaut.stand");
        Object found = destination(player, kind, false);
        if (found instanceof Refusal refusal) return refusal.text();
        Dest dest = (Dest) found;
        // A season outpost has no store: no food, and no store made for a core that is not there.
        if (kind == Kind.OUTPOST && dest.outpost() != null) takeFood(rt, dest.outpost());
        if (kind == Kind.TPA) TPA_TO.remove(player.getUUID());
        player.teleportTo(dest.level(), dest.x(), dest.y(), dest.z(), Set.of(), player.getYRot(), player.getXRot(), true);
        READY_AT.put(player.getUUID(), rt.clock.now() + rt.knobs.teleportCooldownSeconds * 1000L);
        boolean season = kind == Kind.OUTPOST && dest.outpost() == null;
        String done = Text.get(season ? "teleport.done.season_outpost" : "teleport.done." + kind.name().toLowerCase(java.util.Locale.ROOT));
        player.sendSystemMessage(Chat.good(done));
        Cues.actionBar(player, done, ChatFormatting.GREEN);
        if (dest.note() != null) player.sendSystemMessage(Chat.line(Text.get(dest.note())));
        Cues.arrive(player);
        return null;
    }

    /**
     * Staff send a player to the hub at once, as {@code /hub} would but with no wait, cooldown check or combat check
     * (owner, 2026-11-15: "have the pardon take him to ./hub"). With no hub it is spawn. Null when they arrived, else the
     * line why not. The player must already be free: a held player's trip is refused.
     */
    public static String sendToHub(ServerPlayer player) {
        Object hub = destination(player, Kind.HUB, false);
        boolean none = hub instanceof Refusal r && r.key().equals("teleport.no_hub");
        Pending waiting = PENDING.remove(player.getUUID());
        if (waiting != null) waiting.bar().removeAllPlayers();
        return finish(player, none ? Kind.SPAWN : Kind.HUB);
    }

    /** Why a journey cannot start: the lang key (its {@code .short} form labels the button) and the full line. */
    private record Refusal(String key, String text) {
    }

    private static Refusal no(String key) {
        return new Refusal(key, Text.get(key));
    }

    /**
     * What a travel button should say before it is pressed: whether it is shown at all (a keep for a nation that has
     * none never applies, so no button) and the short reason it is greyed for now, or null when it would work. It
     * reads state only; unlike a press it never loads a chunk.
     */
    public record Option(boolean shown, String why) {
    }

    public static Option option(ServerPlayer player, Kind kind) {
        if (!CharterServer.running()) return new Option(true, null);
        CharterRuntime rt = CharterServer.runtime();
        if (PENDING.containsKey(player.getUUID())) return new Option(true, Text.get("teleport.already_waiting.short"));
        if (charter.mc.combat.Capture.holdsTeleport(player)) return new Option(true, Text.get("teleport.captive.short"));
        if (charter.mc.combat.CombatLog.tagged(player)) return new Option(true, Text.get("teleport.in_combat.short"));
        long wait = READY_AT.getOrDefault(player.getUUID(), 0L) - rt.clock.now();
        if (wait > 0) return new Option(true, Text.get("teleport.cooldown.short", "seconds", (wait + 999) / 1000));
        if (destination(player, kind, true) instanceof Refusal refusal) {
            boolean never = switch (kind) {
                case HUB -> refusal.key().equals("teleport.no_hub");
                case FRONTIER -> refusal.key().equals("frontier.closed");
                case KEEP -> refusal.key().equals("teleport.no_org") || refusal.key().equals("teleport.no_keep");
                case OUTPOST -> refusal.key().equals("teleport.no_org") || refusal.key().equals("teleport.no_outpost")
                        || refusal.key().equals("teleport.no_season_outpost");
                default -> false;
            };
            return new Option(!never, Text.get(refusal.key() + ".short"));
        }
        return new Option(true, null);
    }

    /** A {@link Dest}, or the {@link Refusal} that says why not. {@code cheap} reads state only: no chunk is loaded. */
    private static Object destination(ServerPlayer player, Kind kind, boolean cheap) {
        CharterRuntime rt = CharterServer.runtime();
        // The book and the pads come here without the command gate. A leash holds only within a dimension, so this is the gate.
        if (Jail.held(new charter.id.PlayerId(player.getUUID()))) return no("teleport.held");
        if (charter.mc.raid.RaidWorld.raiding(player)) return no("teleport.raiding");
        switch (kind) {
            case HOME -> {
                var respawn = player.getRespawnConfig();
                if (respawn == null) return no("teleport.no_bed");
                var data = respawn.respawnData();
                ServerLevel level = levelOf(player, data.dimension().identifier().toString());
                if (level == null) return no("teleport.no_bed");
                if (travel(rt, player, level) instanceof String why) return no(why);
                if (!(cheap && !level.isLoaded(data.pos())) && !level.getBlockState(data.pos()).is(BlockTags.BEDS)) return no("teleport.no_bed");
                return new Dest(level, data.pos().getX() + 0.5, data.pos().getY() + 0.6, data.pos().getZ() + 0.5, null);
            }
            case SPAWN -> {
                ServerLevel level = player.level().getServer().overworld();
                if (travel(rt, player, level) instanceof String why) return no(why);
                BlockPos at = level.getRespawnData().pos();
                if (cheap) return new Dest(level, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, null);
                level.getChunk(at.getX() >> 4, at.getZ() >> 4);
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX(), at.getZ());
                return new Dest(level, at.getX() + 0.5, y, at.getZ() + 0.5, null);
            }
            case HUB -> {
                var hub = rt.state.orgs().stream().filter(o -> o.isTopLevel() && o.exists() && o.adminKingdom).findFirst();
                if (hub.isEmpty()) return no("teleport.no_hub");
                Core keep = rt.state.coresOf(hub.get().id).stream().filter(Core::isKeep).findFirst().orElse(null);
                if (keep == null) return no("teleport.no_hub");
                return site(player, keep, Fixtures.Kind.NEXUS, null, cheap);
            }
            case TPA -> {
                // Read again on arrival: the other player, where they stand now, and whose land that is.
                UUID to = TPA_TO.get(player.getUUID());
                ServerPlayer anchor = to == null ? null : player.level().getServer().getPlayerList().getPlayer(to);
                if (anchor == null || anchor.isDeadOrDying()) return no("tpa.gone");
                if (!(anchor.level() instanceof ServerLevel level)) return no("tpa.gone");
                if (travel(rt, player, level) instanceof String why) return no(why);
                if (TpaCommands.held(rt, anchor)) return no("tpa.prisoner_other");
                if (TpaCommands.enemyLand(rt, player, level, anchor.blockPosition())) return no("tpa.enemy_land");
                return new Dest(level, anchor.getX(), anchor.getY(), anchor.getZ(), null);
            }
            case FRONTIER -> {
                ServerLevel level = charter.mc.Frontier.level(player.level().getServer(), rt);
                if (level == null) return no("frontier.closed");
                if (level == player.level()) return no("frontier.already");
                String from = Protection.dimension(player.level());
                if (from.startsWith(Knobs.NO_TELEPORT_NAMESPACE) || !rt.knobs.teleportDimensions.contains(from)) return no(otherDimension(from));
                if (cheap) return new Dest(level, player.getX(), player.getY(), player.getZ(), null);
                // Stamped before anyone is in it: whoever goes in now left after the stamp.
                charter.mc.Frontier.born(player.level().getServer(), rt);
                BlockPos at = charter.mc.Frontier.randomSpot(level, rt.knobs.frontierRadius, player.getRandom());
                if (at == null) return no("frontier.no_spot");
                return new Dest(level, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, null);
            }
            case KEEP -> {
                MemberRecord member = rt.state.membership(new charter.id.PlayerId(player.getUUID())).orElse(null);
                if (member == null) return no("teleport.no_org");
                OrgId nation = rt.state.root(member.org());
                Core keep = rt.state.coresOf(nation).stream().filter(Core::isKeep).findFirst().orElse(null);
                if (keep == null) return no("teleport.no_keep");
                return site(player, keep, Fixtures.Kind.NEXUS, null, cheap);
            }
            default -> {
                if (rt.knobs.seasonEnabled && rt.state.season.running) return seasonOutpost(player, cheap);
                MemberRecord member = rt.state.membership(new charter.id.PlayerId(player.getUUID())).orElse(null);
                if (member == null) return no("teleport.no_org");
                Core outpost = rt.state.coresOf(member.org()).stream().filter(c -> !c.isKeep()).findFirst().orElse(null);
                if (outpost == null) return no("teleport.no_outpost");
                if (!outpost.activeCamp()) return no("teleport.outpost_raising");
                if (rt.state.siege.store(outpost.id).provisions.totalItems() < rt.knobs.outpostTeleportFood) {
                    return no("teleport.outpost_empty");
                }
                return site(player, outpost, Fixtures.Kind.BANNER, outpost.id, cheap);
            }
        }
    }

    /**
     * {@code /outpost} while a season runs: the flag of an outpost your side holds, never a neutral one. One under a horn
     * against you comes first, so the defenders' one click goes where the fight is. A contracted mercenary goes to their
     * hirer's. No food is taken: a season outpost has no store.
     */
    private static Object seasonOutpost(ServerPlayer player, boolean cheap) {
        CharterRuntime rt = CharterServer.runtime();
        OrgId side = charter.season.Seasons.sideOf(rt.state, new charter.id.PlayerId(player.getUUID()));
        if (side == null) return no("teleport.no_org");
        charter.season.SeasonBook book = rt.state.season;
        charter.season.SeasonBook.Standing best = null;
        for (charter.season.SeasonBook.Standing s : book.standing) {
            if (!side.equals(s.holder) || !s.stamped) continue;
            boolean attacked = book.assaultOn(s.spot).map(a -> side.equals(a.defender)).orElse(false);
            if (best == null || attacked) best = s;
            if (attacked) break;
        }
        if (best == null) return no("teleport.no_season_outpost");
        String dimension = book.spot(best.spot).map(p -> p.chunk.dimension()).orElse(null);
        ServerLevel level = dimension == null ? null : levelOf(player, dimension);
        if (level == null) return no("teleport.nowhere");
        if (travel(rt, player, level) instanceof String why) return no(why);
        if (!cheap) level.getChunk(best.flagX >> 4, best.flagZ >> 4);
        // Beside the flag on its stone pad, not on the banner.
        return new Dest(level, best.flagX + 2.5, best.flagY, best.flagZ + 0.5, null);
    }

    private static Object site(ServerPlayer player, Core core, Fixtures.Kind kind, CoreId outpost, boolean cheap) {
        CharterRuntime rt = CharterServer.runtime();
        Fixtures.Fixture fixture = Fixtures.of(rt.state).first(core.id, kind);
        if (fixture == null && kind == Fixtures.Kind.NEXUS && charter.mc.land.NexusLift.lifted(core.id)) return liftedKeep(player, core, cheap);
        if (fixture == null) return no("teleport.nowhere");
        ServerLevel level = levelOf(player, fixture.dimension());
        if (level == null) return no("teleport.nowhere");
        if (travel(rt, player, level) instanceof String why) return no(why);
        if (!cheap) level.getChunk(fixture.x() >> 4, fixture.z() >> 4);
        return new Dest(level, fixture.x() + 0.5, fixture.y() + 1.0, fixture.z() + 0.5, outpost);
    }

    /**
     * A keep whose lodestone is being carried to a new spot: the journey ends at the top of the middle of the keep's core
     * chunk instead, and the arrival line says why.
     */
    private static Object liftedKeep(ServerPlayer player, Core keep, boolean cheap) {
        CharterRuntime rt = CharterServer.runtime();
        ServerLevel level = levelOf(player, keep.center.dimension());
        if (level == null) return no("teleport.nowhere");
        if (travel(rt, player, level) instanceof String why) return no(why);
        int x = keep.center.x() * 16 + 8;
        int z = keep.center.z() * 16 + 8;
        if (cheap) return new Dest(level, x + 0.5, player.getY(), z + 0.5, null, "nexus_lift.arrive_middle");
        level.getChunk(x >> 4, z >> 4);
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        return new Dest(level, x + 0.5, y, z + 0.5, null, "nexus_lift.arrive_middle");
    }

    /**
     * Why this player may not leave the level they are in for that one, or null when they may. Read before any chunk
     * there is loaded. Only {@code /frontier} goes into the Frontier, by its own case.
     */
    private static String travel(CharterRuntime rt, ServerPlayer player, ServerLevel to) {
        String from = Protection.dimension(player.level());
        String dest = Protection.dimension(to);
        if (Knobs.teleportAllowed(rt.knobs.teleportDimensions, rt.knobs.frontierDimension, from, dest)) return null;
        return rt.knobs.frontier(dest) ? "frontier.only_way_in" : otherDimension(from);
    }

    /** Why a trip from this dimension is refused: in a dungeon, the way out (owner, 2026-11-22); elsewhere, the plain line. */
    public static String otherDimension(String from) {
        return from != null && from.startsWith(Knobs.NO_TELEPORT_NAMESPACE) ? "teleport.in_dungeon" : "teleport.other_dimension";
    }

    private static ServerLevel levelOf(ServerPlayer player, String dimension) {
        for (ServerLevel level : player.level().getServer().getAllLevels()) {
            if (Protection.dimension(level).equals(dimension)) return level;
        }
        return null;
    }

    /** Takes the food from the outpost's supply, the least nourishing first, through the granary so a barrel follows. */
    private static void takeFood(CharterRuntime rt, CoreId outpost) {
        Runnable take = () -> {
            var provisions = rt.state.siege.store(outpost).provisions;
            List<String> items = new ArrayList<>(provisions.counts().keySet());
            items.sort(Comparator.comparingDouble(id -> rt.sim.food().get(id) == null ? 0 : rt.sim.food().get(id).nourishment()));
            int left = rt.knobs.outpostTeleportFood;
            for (String id : items) {
                if (left <= 0) break;
                left -= provisions.remove(id, Math.min(left, provisions.count(id)));
            }
        };
        GranaryService service = Granaries.service();
        if (service != null) service.around(take);
        else take.run();
    }
}
