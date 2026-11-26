package charter.mc.season;

import charter.id.PlayerId;
import charter.mc.AdminGodmode;
import charter.mc.CharterMod;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.FriendlyFire;
import charter.mc.Text;
import charter.mc.cmd.Chat;
import charter.mc.land.Protection;
import charter.season.juggernaut.Juggernaut;
import charter.season.juggernaut.JuggernautBook;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Juggernaut in the world (rules in {@link Juggernaut}; owner, 2026-11-19). Staff start a round in a build area with a
 * host (owner, 2026-11-26: "No juggernaut in the wild (always in an area)"). The Juggernaut has more health and melee
 * damage, glows, trails flames and shows on the locator bar, and is kept inside the area; everyone in the area sees a
 * boss bar with the clock and the leaders. The end is told to the whole server and the log.
 *
 * <p>In the area while it runs (owner, 2026-11-26): only the Juggernaut can be hit ("everyone is forced to target
 * them"), and the Juggernaut can hit anyone. Nobody really dies there: a lethal blow is cancelled, the player is healed to
 * full and frozen 10 seconds (no moving, no hitting, no being hit), keeping everything they carry; a Juggernaut brought
 * down that way hands the title to whoever did it. The Juggernaut cannot pearl, eat chorus fruit, throw wind charges,
 * Riptide, Wind Burst with a mace, glide, ride, float on levitation or teleport by command.
 *
 * <pre>
 *   /charter admin juggernaut start &lt;host&gt; &lt;area&gt; [minutes]
 *   /charter admin juggernaut stop
 *   /charter admin juggernaut status
 * </pre>
 */
public final class JuggernautWorld {

    public static final Identifier HEALTH = Identifier.fromNamespaceAndPath("charter", "juggernaut_health");
    public static final Identifier DAMAGE = Identifier.fromNamespaceAndPath("charter", "juggernaut_damage");
    public static final Identifier SCALE = Identifier.fromNamespaceAndPath("charter", "juggernaut_scale");
    public static final Identifier REACH = Identifier.fromNamespaceAndPath("charter", "juggernaut_reach");
    /** The team every client is told the Juggernaut is on, so the glow is red; it never exists on the server. */
    static final String RED_TEAM = "cj_juggernaut";

    private static final int EVERY_TICKS = 20;
    private static int ticks;
    private static ServerBossEvent bar;
    /** Players we made glow, so only they are put back. */
    private static final Set<UUID> GLOWING = new HashSet<>();
    /** Players sent the Juggernaut's locator bar marker, and its id for this round. */
    private static final Set<UUID> MARKED = new HashSet<>();
    private static UUID markerId;
    /** Red on the locator bar, to match the glow (owner, 2026-11-20). */
    static final int MARKER_COLOUR = 0xFF5555;
    /** The round whose last minute was told (its clock start). */
    private static long minuteToldFor = -1;
    /** For tests: the last cue's title key. */
    private static String lastCue = "";

    private JuggernautWorld() {
    }

    private static CharterRuntime rt() {
        return CharterServer.runtime();
    }

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (!CharterServer.running()) return;
            hold(server);
            if (++ticks % EVERY_TICKS == 0) tend(server);
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            CharterRuntime rt = rt();
            if (rt == null) return;
            long down = Juggernaut.resume(rt.state.season.juggernaut, rt.clock.now());
            if (down > 0) {
                rt.state.season.touched();
                CharterMod.LOG.info("Juggernaut paused for {} s of downtime; it picks up where it left off", down / 1000);
            }
        });
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            MARKED.remove(handler.player.getUUID());
            RED_SEEN.remove(handler.player.getUUID());
            // A glow saved with the player from an old round, or a crash: the next pass gives it back to the Juggernaut.
            if (CharterServer.running() && !holds(handler.player)) strip(handler.player, true);
        });
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> left(server, handler.player));
        net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.AFTER_RESPAWN.register((old, fresh, alive) -> MARKED.remove(fresh.getUUID()));
        net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, from, to) -> MARKED.remove(player.getUUID()));
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayer dead && CharterServer.running()) died(dead.level().getServer(), dead, source);
        });
        // No pearl, chorus fruit, wind charge or Riptide trident for the Juggernaut: refused and the item kept (owner,
        // 2026-11-26: "No wind charges, riptides, windburst"). A plain trident still throws; that is fighting.
        net.fabricmc.fabric.api.event.player.UseItemCallback.EVENT.register((player, level, hand) -> {
            if (!(player instanceof ServerPlayer sp) || !CharterServer.running() || !holds(sp)) return net.minecraft.world.InteractionResult.PASS;
            if (!escapeItem(sp, sp.getItemInHand(hand))) return net.minecraft.world.InteractionResult.PASS;
            stand(sp);
            sp.inventoryMenu.sendAllDataToRemote();
            return net.minecraft.world.InteractionResult.FAIL;
        });
        // A mace smash with Wind Burst throws its user high: refused for the Juggernaut. A plain swing still lands.
        net.fabricmc.fabric.api.event.player.AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (!(player instanceof ServerPlayer sp) || !CharterServer.running() || !holds(sp)) return net.minecraft.world.InteractionResult.PASS;
            if (!windBurst(sp, sp.getItemInHand(hand))) return net.minecraft.world.InteractionResult.PASS;
            stand(sp);
            return net.minecraft.world.InteractionResult.FAIL;
        });
        // In the area: only the Juggernaut is a target, and nobody dies. Ahead of the capture and duel phases, so a
        // cancelled death is never a down or a ring out.
        ServerLivingEntityEvents.ALLOW_DAMAGE.addPhaseOrdering(PHASE, net.fabricmc.fabric.api.event.Event.DEFAULT_PHASE);
        ServerLivingEntityEvents.ALLOW_DAMAGE.addPhaseOrdering(PHASE, charter.mc.combat.Capture.PHASE);
        ServerLivingEntityEvents.ALLOW_DAMAGE.register(PHASE, (entity, source, amount) -> !refusesHit(entity, source));
        ServerLivingEntityEvents.ALLOW_DEATH.addPhaseOrdering(PHASE, net.fabricmc.fabric.api.event.Event.DEFAULT_PHASE);
        ServerLivingEntityEvents.ALLOW_DEATH.addPhaseOrdering(PHASE, charter.mc.combat.Capture.PHASE);
        ServerLivingEntityEvents.ALLOW_DEATH.addPhaseOrdering(PHASE, charter.mc.duel.Duels.PHASE);
        ServerLivingEntityEvents.ALLOW_DEATH.register(PHASE, (entity, source, amount) -> !savesFromDeath(entity, source));
    }

    /** The event phase the area's rules answer in, ahead of captures and duels. */
    public static final Identifier PHASE = Identifier.fromNamespaceAndPath("charter", "juggernaut");
    /** How long a player brought down in the area stays frozen (owner, 2026-11-26: "frozen for 10 seconds"). */
    public static final long DOWN_MILLIS = 10_000;

    /** A mace with Wind Burst, swung as a smash (falling far enough), which would throw the user up. */
    public static boolean windBurst(ServerPlayer p, net.minecraft.world.item.ItemStack stack) {
        if (!(stack.getItem() instanceof net.minecraft.world.item.MaceItem) || !net.minecraft.world.item.MaceItem.canSmashAttack(p)) return false;
        var burst = p.level().registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                .get(net.minecraft.world.item.enchantment.Enchantments.WIND_BURST);
        return burst.isPresent() && net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(burst.get(), stack) > 0;
    }

    /** Players told they may only hit the Juggernaut, and when, so the line shows at most every two seconds. */
    private static final java.util.Map<UUID, Long> TOLD_TARGET = new java.util.HashMap<>();

    /**
     * A blow refused in a running round's area: player on player where neither is the Juggernaut (owner, 2026-11-26:
     * "Only the juggernaut can be attacked in the area"). While the title is open anyone may hit anyone, to take it.
     */
    public static boolean refusesHit(net.minecraft.world.entity.Entity hurt, DamageSource source) {
        if (!(hurt instanceof ServerPlayer victim) || !CharterServer.running()) return false;
        CharterRuntime rt = rt();
        JuggernautBook j = rt.state.season.juggernaut;
        if (!j.running || j.area == null || j.area.isBlank() || j.holder == null || !inArea(rt, j, victim)) return false;
        if (!(FriendlyFire.playerBehind(source.getEntity()) instanceof ServerPlayer attacker) || attacker == victim) return false;
        if (holds(attacker) || holds(victim)) return false;
        // A Pit fight or a cage pit duel is not the arena's: the pair's own hits land, by that fight's rules.
        if (charter.mc.duel.Duels.duelHit(victim, source.getEntity())) return false;
        long now = System.currentTimeMillis();
        Long last = TOLD_TARGET.get(attacker.getUUID());
        if (last == null || now - last >= 2000) {
            TOLD_TARGET.put(attacker.getUUID(), now);
            charter.mc.book.Cues.actionBar(attacker, Text.get("juggernaut.target"), ChatFormatting.RED);
        }
        return true;
    }

    /**
     * A death in a running round's area does not happen (owner, 2026-11-26: "When you die, you don't actually die"):
     * the title moves as a death would move it, then the player is healed to full, put out and frozen for
     * {@link #DOWN_MILLIS}, keeping everything. No death screen, no drops, no death message. True when it was saved.
     */
    public static boolean savesFromDeath(net.minecraft.world.entity.Entity entity, DamageSource source) {
        if (!(entity instanceof ServerPlayer p) || !CharterServer.running()) return false;
        CharterRuntime rt = rt();
        JuggernautBook j = rt.state.season.juggernaut;
        if (!j.running || j.area == null || j.area.isBlank() || !inArea(rt, j, p)) return false;
        // A player in a Pit fight or a cage pit duel dies by that fight's rules, not the arena's.
        if (charter.mc.duel.Duels.inDuel(p)) return false;
        MinecraftServer server = p.level().getServer();
        // As any death: a lifted Nexus or lectern goes home.
        charter.mc.land.NexusLift.downed(p);
        charter.mc.land.LecternLift.downed(p);
        died(server, p, source);
        // Saved where it would happen again when the hold ends (lava, fire, the void, inside a block): onto the round's spot.
        if (unsafe(p)) {
            BlockPos to = roundSpot(server, rt, j);
            if (to != null) {
                p.stopRiding();
                p.teleportTo(p.level(), to.getX() + 0.5, to.getY(), to.getZ() + 0.5, Set.of(), p.getYRot(), p.getXRot(), true);
            }
        }
        p.setHealth(p.getMaxHealth());
        p.removeAllEffects();
        p.clearFire();
        p.setAirSupply(p.getMaxAirSupply());
        p.getFoodData().setFoodLevel(20);
        p.getFoodData().setSaturation(5f);
        p.resetFallDistance();
        p.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        charter.mc.combat.CombatLog.untag(p);
        // Still the Juggernaut (the host to a fall or a mob keeps it): healed, never frozen, or they would score untouchable.
        if (holds(p)) return true;
        charter.mc.moderation.Freeze.holdFor(p, DOWN_MILLIS, "juggernaut.down", "juggernaut.up");
        p.sendSystemMessage(Component.literal(Text.get("juggernaut.down")).withStyle(ChatFormatting.RED));
        return true;
    }

    /**
     * In lava or fire, below the world or inside a block: a hold here would end in the same death. A player knocked into
     * the air is held on the ground below them (Freeze), so mid air alone is not unsafe.
     */
    static boolean unsafe(ServerPlayer p) {
        var level = p.level();
        BlockPos feet = p.blockPosition();
        boolean lava = p.isInLava() || level.getFluidState(feet).is(net.minecraft.tags.FluidTags.LAVA)
                || level.getFluidState(feet.below()).is(net.minecraft.tags.FluidTags.LAVA)
                || level.getBlockState(feet).is(net.minecraft.tags.BlockTags.FIRE);
        return lava || p.getY() < level.getMinY() || p.isInWall();
    }

    /** Whether this player stands in a running round's arena: no death and no combat tag there. */
    public static boolean inRunningArena(ServerPlayer p) {
        if (p == null || !CharterServer.running()) return false;
        CharterRuntime rt = rt();
        JuggernautBook j = rt.state.season.juggernaut;
        return j.running && j.area != null && !j.area.isBlank() && inArea(rt, j, p);
    }

    /** An item that carries its user away: a pearl, chorus fruit, a wind charge, a trident with Riptide. */
    public static boolean escapeItem(ServerPlayer p, net.minecraft.world.item.ItemStack stack) {
        if (stack.is(net.minecraft.world.item.Items.ENDER_PEARL) || stack.is(net.minecraft.world.item.Items.CHORUS_FRUIT)
                || stack.is(net.minecraft.world.item.Items.WIND_CHARGE)) return true;
        return stack.getItem() instanceof net.minecraft.world.item.TridentItem
                && net.minecraft.world.item.enchantment.EnchantmentHelper.getTridentSpinAttackStrength(stack, p) > 0;
    }

    // ---- questions ----

    /** Whether this player holds the title in a running round. */
    public static boolean holds(ServerPlayer player) {
        CharterRuntime rt = rt();
        if (rt == null) return false;
        JuggernautBook j = rt.state.season.juggernaut;
        return j.running && j.holder != null && j.holder.value().equals(player.getUUID());
    }

    /**
     * Whether this player is in the round's area: inside its build area (owner, 2026-11-26). A round an older version
     * started has no area and counts the whole world it started in, as it did then.
     */
    public static boolean inArea(CharterRuntime rt, JuggernautBook j, ServerPlayer p) {
        if (!Protection.dimension(p.level()).equals(j.dimension)) return false;
        if (j.area == null || j.area.isBlank()) return true;
        var area = charter.mc.land.BuildAreas.at(p.level(), p.blockPosition());
        return area != null && area.name.equalsIgnoreCase(j.area);
    }

    /**
     * A blow that would down {@code victim} in a running round, struck by or at the Juggernaut (or anyone while the
     * title is open): a plain kill instead, so the title passes. Asked by Capture before any down.
     */
    public static boolean plainKill(ServerPlayer attacker, ServerPlayer victim) {
        CharterRuntime rt = rt();
        if (rt == null || attacker == null || victim == null) return false;
        JuggernautBook j = rt.state.season.juggernaut;
        if (!j.running || j.winner != null || !inArea(rt, j, victim)) return false;
        return j.holder == null || holds(attacker) || holds(victim);
    }

    // ---- no running away (owner, 2026-11-21: "The juggernaut as it sounds should be fighting not running") ----

    /**
     * Whether this entity is the Juggernaut, so it may not glide: elytra and race wings alike (the LivingEntity glide
     * mixin asks). Cheap for everyone else, as it is asked every tick.
     */
    public static boolean mayNotGlide(LivingEntity entity) {
        return entity instanceof ServerPlayer p && CharterServer.running() && holds(p);
    }

    /**
     * Every tick for the Juggernaut: off any ride (boat, cart, horse, ghast, anything) and out of a glide. Returns whether
     * anything stopped. A pearl thrown before taking the title moves nobody when it lands ({@link #refusesPearl}).
     */
    public static boolean standAndFight(ServerPlayer p) {
        boolean stopped = false;
        if (p.isPassenger()) {
            p.stopRiding();
            stopped = true;
        }
        if (p.isFallFlying()) {
            p.stopFallFlying();
            stopped = true;
        }
        // Levitation (a shulker's bullet, a potion) floats them up and away.
        if (p.hasEffect(net.minecraft.world.effect.MobEffects.LEVITATION)) {
            p.removeEffect(net.minecraft.world.effect.MobEffects.LEVITATION);
            stopped = true;
        }
        if (stopped) stand(p);
        return stopped;
    }

    /**
     * A landing pearl of the Juggernaut's (thrown before the title came, or fired from a stasis chamber) is lost and moves
     * nobody. Asked by the pearl's hit mixin; pearls waiting in a chamber are left alone until they land.
     */
    public static boolean refusesPearl(net.minecraft.world.entity.Entity owner) {
        if (!(owner instanceof ServerPlayer p) || !CharterServer.running() || !holds(p)) return false;
        stand(p);
        return true;
    }

    /**
     * The tag the Juggernaut carries while they hold the title, for other mods: Foundry's wings, wing dash and leap can
     * skip a player with it. Taken off with the rest of the dress.
     */
    public static final String TAG = "charter.juggernaut";

    /** The one line a refused escape shows. */
    public static void stand(ServerPlayer p) {
        charter.mc.book.Cues.actionBar(p, Text.get("juggernaut.stand"), ChatFormatting.RED);
    }

    /** A teleport the player asks for themselves, by any mod's command, refused for the Juggernaut. */
    private static final Set<String> ESCAPES = Set.of("rtp", "rtpback", "randomtp", "wild", "back", "spawn", "hub", "home", "homes",
            "keep", "outpost", "tpa", "tpahere", "tpask", "warp", "warps");

    /** Whether this typed command is a way out, by its first word. */
    public static boolean escape(String command) {
        String text = command.strip();
        if (text.startsWith("/")) text = text.substring(1);
        int space = text.indexOf(' ');
        String root = (space < 0 ? text : text.substring(0, space)).toLowerCase(java.util.Locale.ROOT);
        // A mod's own name in front, as in fastrtp:rtp, is the same command.
        int colon = root.indexOf(':');
        return ESCAPES.contains(colon < 0 ? root : root.substring(colon + 1));
    }

    private static ServerPlayer online(MinecraftServer server, PlayerId id) {
        return id == null || server == null ? null : server.getPlayerList().getPlayer(id.value());
    }

    // ---- the Juggernaut's land (owner, 2026-11-20: "the juggernaut just can't enter a new zone") ----

    /** The land a player is held to, and where they last stood on it. Kept for the round; the host's for the whole round. */
    private static final java.util.Map<UUID, String> ZONE = new java.util.HashMap<>();
    private static final java.util.Map<UUID, net.minecraft.world.phys.Vec3> LAST = new java.util.HashMap<>();

    /**
     * The land a player stands on: the world, then a build area by name, a kingdom's land (any claim, spawn included, by
     * the kingdom that holds it) or the wild. Flying over a claim is being on it, as claims cover the whole column.
     */
    public static String zoneOf(ServerPlayer p) {
        CharterRuntime rt = rt();
        String dim = Protection.dimension(p.level());
        BlockPos pos = p.blockPosition();
        var area = charter.mc.land.BuildAreas.at(p.level(), pos);
        if (area != null) return dim + "|area:" + area.name;
        var claim = Protection.claimAt(p.level(), pos);
        if (claim != null) {
            var holder = Protection.holderOf(rt, claim);
            return dim + "|land:" + (holder == null ? claim.owner : holder);
        }
        return dim + "|wild";
    }

    /** A new Juggernaut is held to the land they are on when they are first seen holding the title. The host keeps theirs. */
    static void newHolder(JuggernautBook j) {
        if (j.holder == null || j.holder.equals(j.host)) return;
        ZONE.remove(j.holder.value());
        LAST.remove(j.holder.value());
    }

    /**
     * Every tick: a Juggernaut who steps, flies, pearls, rides, ports or is teleported onto other land (a claim from the
     * wild, out of a build area, another world) is put back where they last stood on their own land, as a keep gate
     * turns strangers back.
     */
    public static void hold(MinecraftServer server) {
        CharterRuntime rt = rt();
        if (rt == null) return;
        JuggernautBook j = rt.state.season.juggernaut;
        if (!j.running) {
            if (!ZONE.isEmpty() || !LAST.isEmpty()) {
                ZONE.clear();
                LAST.clear();
            }
            return;
        }
        ServerPlayer p = online(server, j.holder);
        if (p == null || !p.isAlive()) return;
        standAndFight(p);
        UUID id = p.getUUID();
        if (j.area != null && !j.area.isBlank()) {
            keepInArea(server, rt, j, p);
            return;
        }
        String here = zoneOf(p);
        String own = ZONE.putIfAbsent(id, here);
        if (own == null || own.equals(here)) {
            LAST.put(id, p.position());
            return;
        }
        net.minecraft.world.phys.Vec3 back = LAST.get(id);
        ServerLevel level = HillWorld.level(server, dimensionBook(own.substring(0, own.indexOf('|'))));
        if (back == null || level == null) return;
        p.stopRiding();
        p.teleportTo(level, back.x, back.y, back.z, Set.of(), p.getYRot(), p.getXRot(), true);
        p.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        charter.mc.book.Cues.actionBar(p, Text.get("juggernaut.hold"), ChatFormatting.RED);
    }

    /**
     * The Juggernaut stays in the round's area: stepping, falling, flying or being moved out of it puts them back where
     * they last stood in it, or on the round's spot in it when there is none (a new holder, or the host at the start).
     */
    static void keepInArea(MinecraftServer server, CharterRuntime rt, JuggernautBook j, ServerPlayer p) {
        UUID id = p.getUUID();
        if (inArea(rt, j, p)) {
            LAST.put(id, p.position());
            ZONE.put(id, j.dimension + "|area:" + j.area);
            return;
        }
        ServerLevel level = HillWorld.level(server, dimensionBook(j.dimension));
        if (level == null) return;
        net.minecraft.world.phys.Vec3 back = ZONE.containsKey(id) ? LAST.get(id) : null;
        var area = charter.mc.land.BuildAreas.at(level, BlockPos.containing(back == null ? new net.minecraft.world.phys.Vec3(j.x, j.y, j.z) : back));
        if (area == null || !area.name.equalsIgnoreCase(j.area)) {
            // That spot is no longer in the area (staff moved or removed a chunk): a fresh one, on safe ground.
            back = null;
            ZONE.remove(id);
            BlockPos fresh = roundSpot(server, rt, j);
            if (fresh == null) {
                // No ground left to stand on in the area: the round ends rather than let the Juggernaut walk free.
                stopArena(server, rt, j, "has no safe ground");
                return;
            }
        }
        if (back == null) back = new net.minecraft.world.phys.Vec3(j.x + 0.5, j.y, j.z + 0.5);
        p.stopRiding();
        p.teleportTo(level, back.x, back.y, back.z, Set.of(), p.getYRot(), p.getXRot(), true);
        p.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        p.resetFallDistance();
        charter.mc.book.Cues.actionBar(p, Text.get("juggernaut.hold_area"), ChatFormatting.RED);
    }

    /** For tests: the land this player is held to, or null. */
    public static String heldTo(UUID player) {
        return ZONE.get(player);
    }

    private static charter.season.hill.HillBook dimensionBook(String dimension) {
        charter.season.hill.HillBook b = new charter.season.hill.HillBook();
        b.dimension = dimension;
        return b;
    }

    // ---- deaths and leaves ----

    /** A player died: the player behind the blow, or the last to hurt them, is the killer. */
    public static void died(MinecraftServer server, ServerPlayer dead, DamageSource source) {
        CharterRuntime rt = rt();
        JuggernautBook j = rt.state.season.juggernaut;
        if (!j.running) return;
        ServerPlayer killer = FriendlyFire.playerBehind(source.getEntity()) instanceof ServerPlayer sp ? sp : null;
        if (killer == null && dead.getKillCredit() instanceof ServerPlayer credit) killer = credit;
        if (killer == dead) killer = null;
        // A frozen player (a down in the arena, or staff's) takes no title, by their pet or anything else.
        if (killer != null && charter.mc.moderation.Freeze.frozen(killer)) killer = null;
        boolean hostHere = online(server, j.host) != null;
        PlayerId before = j.holder;
        Juggernaut.Took took = Juggernaut.died(j, rt.clock.now(), new PlayerId(dead.getUUID()),
                killer == null ? null : new PlayerId(killer.getUUID()), inArea(rt, j, dead), hostHere);
        rt.state.season.touched();
        told(server, rt, j, took, before);
    }

    /** A player left. The Juggernaut leaving hands the title back. Not while the server stops: the round pauses then. */
    public static void left(MinecraftServer server, ServerPlayer player) {
        if (!CharterServer.running() || server == null || !server.isRunning()) return;
        strip(player);
        CharterRuntime rt = rt();
        JuggernautBook j = rt.state.season.juggernaut;
        if (!j.running) return;
        boolean hostHere = online(server, j.host) != null && !j.host.value().equals(player.getUUID());
        PlayerId before = j.holder;
        Juggernaut.Took took = Juggernaut.left(j, rt.clock.now(), new PlayerId(player.getUUID()), hostHere);
        rt.state.season.touched();
        told(server, rt, j, took, before);
    }

    /** The title moved: the new Juggernaut is healed and buffed at once, and everyone in the round is told. */
    private static void told(MinecraftServer server, CharterRuntime rt, JuggernautBook j, Juggernaut.Took took, PlayerId before) {
        if (took == Juggernaut.Took.NONE) return;
        newHolder(j);
        ServerPlayer now = online(server, j.holder);
        // The title handed to someone on a short hold (the host, back after a death with nobody behind it): they play now.
        if (now != null) charter.mc.moderation.Freeze.endHold(now);
        if (now != null) {
            dressAll(server, rt, j);
            // A host on the death screen is not brought back: they come back dressed at the next pass after respawning.
            if (!now.isDeadOrDying()) now.setHealth(now.getMaxHealth());
        }
        String name = j.holder == null ? "" : rt.describe.player(j.holder);
        String old = before == null ? "" : rt.describe.player(before);
        List<ServerPlayer> who = audience(server, rt, j, false);
        switch (took) {
            case FIRST -> {
                broadcast(server, Text.get("juggernaut.first", "name", name, "host", old, "minutes", j.minutes), ChatFormatting.GOLD);
                HillWorld.cue(who, "juggernaut.cue.taken_title", Text.get("juggernaut.cue.first_sub", "name", name), ChatFormatting.GOLD, "item.goat_horn.sound.0", 1.0f);
                lastCue = "juggernaut.cue.taken_title";
            }
            case TAKEN -> {
                area(server, rt, j, Text.get("juggernaut.taken", "name", name), ChatFormatting.GOLD);
                HillWorld.cue(who, "juggernaut.cue.taken_title", before == null ? Text.get("juggernaut.cue.open_taken_sub", "name", name)
                        : Text.get("juggernaut.cue.taken_sub", "name", name, "old", old), ChatFormatting.GOLD, "block.note_block.pling", 1.4f);
                lastCue = "juggernaut.cue.taken_title";
            }
            case BACK_TO_HOST -> {
                area(server, rt, j, Text.get("juggernaut.back", "host", name), ChatFormatting.YELLOW);
                HillWorld.cue(who, "juggernaut.cue.back_title", Text.get("juggernaut.cue.back_sub", "host", name), ChatFormatting.YELLOW, "block.note_block.bass", 0.8f);
                lastCue = "juggernaut.cue.back_title";
            }
            case OPEN -> {
                area(server, rt, j, Text.get("juggernaut.open"), ChatFormatting.YELLOW);
                HillWorld.cue(who, "juggernaut.cue.open_title", Text.get("juggernaut.cue.open_sub"), ChatFormatting.YELLOW, "block.note_block.bass", 0.8f);
                lastCue = "juggernaut.cue.open_title";
            }
            default -> {
            }
        }
        if (now != null) {
            HillWorld.cue(List.of(now), "juggernaut.cue.you_title", Text.get("juggernaut.cue.you_sub"), ChatFormatting.GOLD, "entity.ravager.roar", 1.0f);
        }
        CharterMod.LOG.info("Juggernaut: {} ({} from {})", took, name, old);
    }

    // ---- the clock ----

    public static void tend(MinecraftServer server) {
        CharterRuntime rt = rt();
        if (rt == null) return;
        JuggernautBook j = rt.state.season.juggernaut;
        if (!j.running) {
            cleanUp(server);
            return;
        }
        if (areaGone(j, server)) {
            // Staff deleted the arena, or took its last chunk in this world: the round ends rather than run with no rules.
            stopArena(server, rt, j, "is gone");
            return;
        }
        long now = rt.clock.now();
        ServerPlayer holder = online(server, j.holder);
        PlayerId before = j.holder;
        List<String> said = Juggernaut.pass(j, rt.knobs, now, holder != null && inArea(rt, j, holder), holder != null, online(server, j.host) != null);
        rt.state.season.touched();
        for (String what : said) {
            switch (what) {
                case "back" -> told(server, rt, j, Juggernaut.Took.BACK_TO_HOST, before);
                case "open" -> told(server, rt, j, Juggernaut.Took.OPEN, before);
                default -> tell(server, rt, j, what);
            }
        }
        holder = online(server, j.holder);
        if (j.running && !j.waiting && !j.overtime && j.bellAt - now <= 60_000 && minuteToldFor != j.clockAt) {
            minuteToldFor = j.clockAt;
            PlayerId leader = Juggernaut.leader(j);
            HillWorld.cue(audience(server, rt, j, false), "hill.cue.minute_title", leader == null ? Text.get("juggernaut.cue.minute_none")
                    : Text.get("juggernaut.cue.minute_sub", "name", rt.describe.player(leader)), ChatFormatting.YELLOW, "block.note_block.xylophone", 1.2f);
        }
        if (!j.running) {
            announceEnd(server, rt, j);
            cleanUp(server);
            return;
        }
        dressAll(server, rt, j);
        if (holder != null && holder.level() instanceof ServerLevel level) {
            // A column of flames over the Juggernaut's head: seen on Java and Bedrock alike, where glowing is not.
            level.sendParticles(ParticleTypes.FLAME, holder.getX(), holder.getY() + holder.getBbHeight() + 0.6, holder.getZ(), 12, 0.15, 0.5, 0.15, 0.01);
        }
        drawBar(server, rt, j);
        mark(server, rt, j);
    }

    private static void tell(MinecraftServer server, CharterRuntime rt, JuggernautBook j, String what) {
        if (!"bell".equals(what) || j.winner != null) return;
        PlayerId leader = Juggernaut.leader(j);
        if (leader == null) {
            area(server, rt, j, Text.get("juggernaut.overtime_none"), ChatFormatting.RED);
            HillWorld.cue(audience(server, rt, j, true), "hill.cue.overtime_title", Text.get("juggernaut.cue.overtime_first"), ChatFormatting.RED,
                    "item.goat_horn.sound.0", 1.0f);
        } else {
            area(server, rt, j, Text.get("juggernaut.overtime", "name", rt.describe.player(leader)), ChatFormatting.RED);
            HillWorld.cue(audience(server, rt, j, false), "hill.cue.overtime_title",
                    Text.get("juggernaut.cue.overtime_sub", "name", rt.describe.player(leader)), ChatFormatting.RED, "item.goat_horn.sound.0", 1.0f);
        }
        lastCue = "hill.cue.overtime_title";
    }

    private static void announceEnd(MinecraftServer server, CharterRuntime rt, JuggernautBook j) {
        String board = boardLine(rt, j);
        String line = j.winner == null ? Text.get("juggernaut.end_none", "board", board)
                : Text.get("juggernaut.end", "name", rt.describe.player(j.winner), "board", board);
        CharterMod.LOG.info("Juggernaut ended ({}): {}", j.endedBy, line);
        broadcast(server, line, ChatFormatting.GOLD);
        List<ServerPlayer> who = audience(server, rt, j, false);
        ServerPlayer winner = online(server, j.winner);
        if (winner != null) {
            who.remove(winner);
            HillWorld.cue(List.of(winner), "hill.cue.won_title", Text.get("juggernaut.cue.won_sub"), ChatFormatting.GOLD, "ui.toast.challenge_complete", 1.0f);
        }
        if (j.winner != null) {
            HillWorld.cue(who, "juggernaut.cue.decided_title", Text.get("juggernaut.cue.decided_sub", "name", rt.describe.player(j.winner)),
                    ChatFormatting.YELLOW, "block.bell.resonate", 1.0f);
            lastCue = "juggernaut.cue.decided_title";
        } else {
            HillWorld.cue(who, "juggernaut.cue.over_title", Text.get("stopped".equals(j.endedBy) ? "hill.cue.stopped_sub" : "hill.cue.over_sub"),
                    ChatFormatting.GRAY, "block.beacon.deactivate", 1.0f);
            lastCue = "juggernaut.cue.over_title";
        }
    }

    /** "Anna 6:12, Bram 2:40", top five, or the nobody line. */
    static String boardLine(CharterRuntime rt, JuggernautBook j) {
        List<String> parts = new ArrayList<>();
        for (Map.Entry<PlayerId, Long> e : Juggernaut.board(j)) {
            if (parts.size() == 5) break;
            parts.add(rt.describe.player(e.getKey()) + " " + Juggernaut.clock(e.getValue()));
        }
        return parts.isEmpty() ? Text.get("juggernaut.nobody") : String.join(", ", parts);
    }

    private static void broadcast(MinecraftServer server, String line, ChatFormatting colour) {
        server.getPlayerList().broadcastSystemMessage(Component.literal(line).withStyle(colour), false);
    }

    /** A line to everyone in the area. */
    private static void area(MinecraftServer server, CharterRuntime rt, JuggernautBook j, String line, ChatFormatting colour) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (inArea(rt, j, p)) p.sendSystemMessage(Component.literal(line).withStyle(colour));
        }
    }

    /** Who hears a moment: everyone in the area, the Juggernaut and everyone on the board; with {@code world}, the whole world. */
    static List<ServerPlayer> audience(MinecraftServer server, CharterRuntime rt, JuggernautBook j, boolean world) {
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            PlayerId id = new PlayerId(p.getUUID());
            boolean here = Protection.dimension(p.level()).equals(j.dimension);
            if ((world && here) || inArea(rt, j, p) || id.equals(j.holder) || j.time.containsKey(id)) out.add(p);
        }
        return out;
    }

    // ---- the Juggernaut's body ----

    /** The holder gets the health, damage and glow; anyone else who has them loses them. */
    static void dressAll(MinecraftServer server, CharterRuntime rt, JuggernautBook j) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (j.running && j.holder != null && j.holder.value().equals(p.getUUID())) dress(rt, p);
            else strip(p);
        }
    }

    static void dress(CharterRuntime rt, ServerPlayer p) {
        p.addTag(TAG);
        AttributeInstance health = p.getAttribute(Attributes.MAX_HEALTH);
        if (health != null) health.addOrUpdateTransientModifier(new AttributeModifier(HEALTH, rt.knobs.juggernautExtraHealth, AttributeModifier.Operation.ADD_VALUE));
        AttributeInstance damage = p.getAttribute(Attributes.ATTACK_DAMAGE);
        if (damage != null) damage.addOrUpdateTransientModifier(new AttributeModifier(DAMAGE, rt.knobs.juggernautDamageBonus, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        // Bigger (owner, 2026-11-20: "increase in size by 25%"), on top of a race's own size, with more reach to match.
        AttributeInstance scale = p.getAttribute(Attributes.SCALE);
        if (scale != null) scale.addOrUpdateTransientModifier(new AttributeModifier(SCALE, rt.knobs.juggernautScale, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        AttributeInstance reach = p.getAttribute(Attributes.ENTITY_INTERACTION_RANGE);
        if (reach != null) reach.addOrUpdateTransientModifier(new AttributeModifier(REACH, rt.knobs.juggernautReachBonus, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        if (!p.hasGlowingTag()) p.setGlowingTag(true);
        GLOWING.add(p.getUUID());
        red(p);
    }

    // ---- the red glow (owner, 2026-11-20: "they should glow red") ----

    /** The player shown on the red team now, and the viewers whose client has that team. */
    private static UUID redOf;
    private static final Set<UUID> RED_SEEN = new HashSet<>();

    /**
     * A glow takes the colour of the player's team on each client, and the kingdom tag is a team. So every client is
     * told the Juggernaut is on a team of their own, red, carrying the same prefix and suffix as their kingdom team, so
     * the tag over the head and in the tab list stays. Only packets: the server's teams never change, and taking the
     * title away puts each client back on the real team.
     */
    static void red(ServerPlayer p) {
        MinecraftServer server = CharterServer.server();
        if (server == null) return;
        if (redOf != null && !redOf.equals(p.getUUID())) unred(server);
        redOf = p.getUUID();
        net.minecraft.world.scores.PlayerTeam team = redTeam(server, p);
        var add = net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(team, true);
        var join = net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket.createPlayerPacket(team, p.getScoreboardName(),
                net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket.Action.ADD);
        for (ServerPlayer viewer : server.getPlayerList().getPlayers()) {
            // A client with the team already gets the name again, in case a tag change moved it back meanwhile.
            viewer.connection.send(RED_SEEN.add(viewer.getUUID()) ? add : join);
        }
    }

    /** The red team as a client sees it: the player's kingdom team copied, in red. */
    public static net.minecraft.world.scores.PlayerTeam redTeam(MinecraftServer server, ServerPlayer p) {
        net.minecraft.world.scores.PlayerTeam team = new net.minecraft.world.scores.PlayerTeam(new net.minecraft.world.scores.Scoreboard(), RED_TEAM);
        net.minecraft.world.scores.PlayerTeam real = server.getScoreboard().getPlayersTeam(p.getScoreboardName());
        if (real != null) {
            team.setPlayerPrefix(real.getPlayerPrefix());
            team.setPlayerSuffix(real.getPlayerSuffix());
            team.setNameTagVisibility(real.getNameTagVisibility());
            team.setCollisionRule(real.getCollisionRule());
            team.setDeathMessageVisibility(real.getDeathMessageVisibility());
            team.setSeeFriendlyInvisibles(real.canSeeFriendlyInvisibles());
            team.setAllowFriendlyFire(real.isAllowFriendlyFire());
        }
        team.setColor(java.util.Optional.of(net.minecraft.world.scores.TeamColor.RED));
        team.getPlayers().add(p.getScoreboardName());
        return team;
    }

    /** Takes the red team off every client and puts the old Juggernaut back on their real team there. */
    static void unred(MinecraftServer server) {
        if (redOf == null) return;
        ServerPlayer old = server.getPlayerList().getPlayer(redOf);
        var gone = net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket.createRemovePacket(
                new net.minecraft.world.scores.PlayerTeam(new net.minecraft.world.scores.Scoreboard(), RED_TEAM));
        net.minecraft.world.scores.PlayerTeam real = old == null ? null : server.getScoreboard().getPlayersTeam(old.getScoreboardName());
        var back = real == null ? null : net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket.createPlayerPacket(real,
                old.getScoreboardName(), net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket.Action.ADD);
        for (ServerPlayer viewer : server.getPlayerList().getPlayers()) {
            if (!RED_SEEN.contains(viewer.getUUID())) continue;
            viewer.connection.send(gone);
            if (back != null) viewer.connection.send(back);
        }
        RED_SEEN.clear();
        redOf = null;
    }

    /** For tests: whether this player is shown on the red team. */
    public static boolean shownRed(UUID player) {
        return player.equals(redOf);
    }

    static void strip(ServerPlayer p) {
        strip(p, false);
    }

    /**
     * Takes the buff and the glow off. {@code anyGlow} also clears a glow this server did not give this run: one saved
     * with the player when the server stopped while they held the title.
     */
    static void strip(ServerPlayer p, boolean anyGlow) {
        p.removeTag(TAG);
        AttributeInstance health = p.getAttribute(Attributes.MAX_HEALTH);
        if (health != null && health.getModifier(HEALTH) != null) {
            health.removeModifier(HEALTH);
            if (p.getHealth() > p.getMaxHealth()) p.setHealth(p.getMaxHealth());
        }
        AttributeInstance damage = p.getAttribute(Attributes.ATTACK_DAMAGE);
        if (damage != null && damage.getModifier(DAMAGE) != null) damage.removeModifier(DAMAGE);
        AttributeInstance scale = p.getAttribute(Attributes.SCALE);
        if (scale != null && scale.getModifier(SCALE) != null) scale.removeModifier(SCALE);
        AttributeInstance reach = p.getAttribute(Attributes.ENTITY_INTERACTION_RANGE);
        if (reach != null && reach.getModifier(REACH) != null) reach.removeModifier(REACH);
        if ((GLOWING.remove(p.getUUID()) || anyGlow) && p.hasGlowingTag()) p.setGlowingTag(false);
        if (p.getUUID().equals(redOf) && CharterServer.server() != null) unred(CharterServer.server());
    }

    private static void cleanUp(MinecraftServer server) {
        if (bar != null) {
            bar.removeAllPlayers();
            bar = null;
        }
        unmarkAll(server);
        unred(server);
        if (!GLOWING.isEmpty()) {
            for (UUID id : List.copyOf(GLOWING)) {
                ServerPlayer p = server.getPlayerList().getPlayer(id);
                if (p != null) strip(p);
                GLOWING.remove(id);
            }
        }
    }

    // ---- the bar ----

    /** A player's name on the bar, clipped so the whole line fits a Bedrock screen. */
    static String short_(CharterRuntime rt, PlayerId id) {
        String n = rt.describe.player(id);
        return n.length() <= HillWorld.BAR_NAME ? n : n.substring(0, HillWorld.BAR_NAME);
    }

    /**
     * The bar's words, with where the Juggernaut is now (owner, 2026-11-20: no fixed area, so Bedrock players, who have
     * no locator bar, read the way here): "Kill Mossbeard at 120 -340" while waiting, then
     * "12:41 | Jugg: Anna at 120 -340 | Anna 1:56", and in overtime "OVERTIME 4:32 | Jugg: Bram at 88 -310 | Anna 1:56".
     * Only the leader is listed, to keep the line on a Bedrock screen. Plain text so Bedrock reads it.
     */
    public static String barText(CharterRuntime rt, JuggernautBook j, long now) {
        ServerPlayer at = online(CharterServer.server(), j.holder);
        String x = at == null ? "?" : Integer.toString(at.getBlockX());
        String z = at == null ? "?" : Integer.toString(at.getBlockZ());
        if (j.waiting) return Text.get("juggernaut.bar.waiting", "name", short_(rt, j.host), "x", x, "z", z);
        String who = j.holder == null ? Text.get("juggernaut.bar.open") : Text.get("juggernaut.bar.holds", "name", short_(rt, j.holder), "x", x, "z", z);
        String clock = j.overtime ? Text.get("hill.bar.overtime", "time", Juggernaut.clock(j.capAt - now)) : Juggernaut.clock(j.bellAt - now);
        PlayerId leader = Juggernaut.leader(j);
        String out = clock + " | " + who;
        if (leader == null) return out;
        return out + " | " + short_(rt, leader) + " " + Juggernaut.clock(j.time.getOrDefault(leader, 0L));
    }

    private static void drawBar(MinecraftServer server, CharterRuntime rt, JuggernautBook j) {
        long now = rt.clock.now();
        if (bar == null) bar = new ServerBossEvent(UUID.randomUUID(), Component.literal(""), BossEvent.BossBarColor.YELLOW, BossEvent.BossBarOverlay.PROGRESS);
        bar.setName(Component.literal(barText(rt, j, now)));
        bar.setColor(j.overtime ? BossEvent.BossBarColor.RED : j.waiting ? BossEvent.BossBarColor.WHITE : BossEvent.BossBarColor.YELLOW);
        long length = j.waiting ? 1 : j.overtime ? j.capAt - j.bellAt : j.bellAt - j.clockAt;
        long left = j.waiting ? 1 : j.overtime ? j.capAt - now : j.bellAt - now;
        bar.setProgress(length <= 0 ? 0f : (float) Math.max(0, Math.min(1, left / (double) length)));
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            boolean sees = inArea(rt, j, p) || new PlayerId(p.getUUID()).equals(j.holder);
            if (sees) bar.addPlayer(p);
            else bar.removePlayer(p);
        }
    }

    /** For tests: the bar, or null when no round runs. */
    public static ServerBossEvent bar() {
        return bar;
    }

    // ---- the locator bar ----

    /** A gold marker on the locator bar of everyone in the round's world, where the Juggernaut is (the spot while open). */
    static void mark(MinecraftServer server, CharterRuntime rt, JuggernautBook j) {
        if (markerId == null) markerId = UUID.nameUUIDFromBytes(("charter-juggernaut-" + j.startedAt).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var icon = new net.minecraft.world.waypoints.Waypoint.Icon();
        icon.color = java.util.Optional.of(MARKER_COLOUR);
        ServerPlayer holder = online(server, j.holder);
        boolean onHolder = holder != null && Protection.dimension(holder.level()).equals(j.dimension);
        var at = onHolder ? new net.minecraft.core.Vec3i(holder.getBlockX(), holder.getBlockY(), holder.getBlockZ())
                : new net.minecraft.core.Vec3i(j.x, j.y, j.z);
        Set<UUID> here = new HashSet<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!Protection.dimension(p.level()).equals(j.dimension) || p == holder) continue;
            here.add(p.getUUID());
            if (MARKED.add(p.getUUID())) {
                p.connection.send(net.minecraft.network.protocol.game.ClientboundTrackedWaypointPacket.addWaypointPosition(markerId, icon, at));
            } else {
                p.connection.send(net.minecraft.network.protocol.game.ClientboundTrackedWaypointPacket.updateWaypointPosition(markerId, icon, at));
            }
        }
        for (UUID id : List.copyOf(MARKED)) {
            if (here.contains(id)) continue;
            MARKED.remove(id);
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p != null) p.connection.send(net.minecraft.network.protocol.game.ClientboundTrackedWaypointPacket.removeWaypoint(markerId));
        }
    }

    static void unmarkAll(MinecraftServer server) {
        if (markerId != null) {
            for (UUID id : MARKED) {
                ServerPlayer p = server.getPlayerList().getPlayer(id);
                if (p != null) p.connection.send(net.minecraft.network.protocol.game.ClientboundTrackedWaypointPacket.removeWaypoint(markerId));
            }
        }
        MARKED.clear();
        markerId = null;
    }

    /** For tests: whether this player has the Juggernaut on their locator bar. */
    public static boolean marked(ServerPlayer p) {
        return MARKED.contains(p.getUUID());
    }

    /** For tests: the last cue's title key. */
    public static String lastCue() {
        return lastCue;
    }

    // ---- staff commands ----

    public static LiteralArgumentBuilder<CommandSourceStack> admin() {
        return Commands.literal("juggernaut")
                .executes(JuggernautWorld::status)
                .then(Commands.literal("status").executes(JuggernautWorld::status))
                .then(Commands.literal("stop").executes(JuggernautWorld::stop))
                .then(Commands.literal("start")
                        .then(Commands.argument("host", EntityArgument.player())
                                .executes(ctx -> fail(ctx, Text.get("juggernaut.admin.no_area")))
                                .then(Commands.argument("area", com.mojang.brigadier.arguments.StringArgumentType.string())
                                        .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(
                                                charter.mc.land.BuildAreas.all().stream().map(a -> a.name.contains(" ") ? "\"" + a.name + "\"" : a.name), b))
                                        .executes(ctx -> start(ctx, 0))
                                        .then(Commands.argument("minutes", IntegerArgumentType.integer(1, 600))
                                                .executes(ctx -> start(ctx, IntegerArgumentType.getInteger(ctx, "minutes")))))));
    }

    private static int start(CommandContext<CommandSourceStack> ctx, int minutes) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        CharterRuntime rt = rt();
        ServerPlayer host = EntityArgument.getPlayer(ctx, "host");
        String name = com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "area");
        var area = charter.mc.land.BuildAreas.named(name).orElse(null);
        if (area == null) return fail(ctx, Text.get("juggernaut.admin.unknown_area", "name", name));
        String refused = startRefusal(rt, host, area);
        if (refused != null) return fail(ctx, refused);
        MinecraftServer server0 = ctx.getSource().getServer();
        ServerLevel level = spotLevel(server0, area);
        if (level == null) return fail(ctx, Text.get("juggernaut.admin.unknown_area", "name", name));
        BlockPos at = spotIn(level, area, BlockPos.containing(ctx.getSource().getPosition()), ctx.getSource().getLevel());
        if (at == null) return fail(ctx, Text.get("juggernaut.admin.no_ground", "name", area.name));
        var problem = Juggernaut.start(rt.state.season.juggernaut, rt.knobs, rt.clock.now(), new PlayerId(host.getUUID()),
                Protection.dimension(level), area.name, at.getX(), at.getY(), at.getZ(), minutes);
        if (problem != null) return fail(ctx, Chat.reason(problem));
        rt.state.season.touched();
        MinecraftServer server = ctx.getSource().getServer();
        unmarkAll(server);
        JuggernautBook j = rt.state.season.juggernaut;
        tend(server);
        String hostName = rt.describe.player(j.host);
        broadcast(server, Text.get("juggernaut.started_area", "host", hostName, "area", area.name, "x", at.getX(), "z", at.getZ()), ChatFormatting.GOLD);
        HillWorld.cue(audience(server, rt, j, true), "juggernaut.cue.start_title", Text.get("juggernaut.cue.start_sub", "host", hostName),
                ChatFormatting.GOLD, "item.goat_horn.sound.1", 1.0f);
        lastCue = "juggernaut.cue.start_title";
        CharterMod.LOG.info("Juggernaut started in area {} at {} {} {} {} with host {} for {} minutes", j.area, j.dimension, j.x, j.y, j.z, hostName, j.minutes);
        return 1;
    }

    /**
     * Why a round may not start in this build area with this host, or null. There is no round outside an area (owner,
     * 2026-11-26: "No juggernaut in the wild (always in an area)").
     */
    public static String startRefusal(CharterRuntime rt, ServerPlayer host, charter.mc.land.BuildAreas.Area area) {
        if (Juggernaut.running(rt.state.season.juggernaut)) return Chat.reason(Juggernaut.RUNNING);
        // The host must be killable (owner, 2026-11-19).
        if (AdminGodmode.protectedPlayer(host)) return Text.get("juggernaut.admin.godmode", "name", host.getGameProfile().name());
        if (area == null || area.chunks.isEmpty()) return Text.get("juggernaut.admin.no_area");
        // A build area keeps the spawn rules (no PvP, no damage), so nobody could take the title there, unless staff
        // turned its PvP on (owner, 2026-11-19, the war arena).
        if (!area.pvp) return Text.get("juggernaut.admin.build_area");
        return null;
    }

    /** Ends a round whose arena can no longer hold it, and says so. */
    static void stopArena(MinecraftServer server, CharterRuntime rt, JuggernautBook j, String why) {
        CharterMod.LOG.info("Juggernaut: area {} {}; the round stops", j.area, why);
        Juggernaut.stop(j, rt.clock.now());
        rt.state.season.touched();
        broadcast(server, Text.get("juggernaut.area_gone", "area", j.area), ChatFormatting.YELLOW);
        announceEnd(server, rt, j);
        cleanUp(server);
    }

    /**
     * The round's spot when it is still in its area, else fresh safe ground there, saved as the new spot. Null when the
     * area is gone or has no safe ground.
     */
    static BlockPos roundSpot(MinecraftServer server, CharterRuntime rt, JuggernautBook j) {
        ServerLevel level = HillWorld.level(server, dimensionBook(j.dimension));
        if (level == null) return null;
        BlockPos at = new BlockPos(j.x, j.y, j.z);
        var here = charter.mc.land.BuildAreas.at(level, at);
        if (here != null && here.name.equalsIgnoreCase(j.area)) return at;
        var named = charter.mc.land.BuildAreas.named(j.area).orElse(null);
        BlockPos fresh = named == null ? null : safeSpot(level, named);
        if (fresh == null) return null;
        j.x = fresh.getX();
        j.y = fresh.getY();
        j.z = fresh.getZ();
        rt.state.season.touched();
        return fresh;
    }

    /** Whether a round's area no longer exists or has no chunk in the round's world. Never for a round with no area. */
    static boolean areaGone(JuggernautBook j, MinecraftServer server) {
        if (j.area == null || j.area.isBlank()) return false;
        var area = charter.mc.land.BuildAreas.named(j.area).orElse(null);
        return area == null || area.chunks.stream().noneMatch(c -> c.dimension.equals(j.dimension));
    }

    /**
     * Safe ground in the area, at ground level: in a few columns of each chunk, the first spot from the top down where a
     * player can stand (solid, dry ground, room for the head, no lava or fire), then the lowest of those, so open ground
     * wins over a building's roof beside it. In a world with a ceiling the scan starts below the roof's bedrock, never on
     * it. Never the void. Null when the area has none.
     */
    public static BlockPos safeSpot(ServerLevel level, charter.mc.land.BuildAreas.Area area) {
        String dim = Protection.dimension(level);
        int[][] offsets = {{8, 8}, {4, 4}, {12, 12}, {4, 12}, {12, 4}, {2, 8}, {14, 8}, {8, 2}, {8, 14}};
        BlockPos best = null;
        for (var c : area.chunks) {
            if (!c.dimension.equals(dim)) continue;
            level.getChunk(c.x, c.z);
            for (int[] o : offsets) {
                int x = c.x * 16 + o[0];
                int z = c.z * 16 + o[1];
                BlockPos found = columnGround(level, x, z);
                if (found != null && (best == null || found.getY() < best.getY())) best = found;
            }
        }
        return best;
    }

    /** The first standable spot from the top of this column down (under the ceiling's bedrock in the Nether), or null. */
    static BlockPos columnGround(ServerLevel level, int x, int z) {
        int top = Math.min(level.getMaxY() - 2, level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z));
        // The Nether's bedrock roof fills the top five blocks of its logical height (123 to 127): start below it.
        if (level.dimensionType().hasCeiling()) top = Math.min(top, level.getMinY() + level.getLogicalHeight() - 7);
        for (int y = top; y > level.getMinY() + 1; y--) {
            BlockPos feet = new BlockPos(x, y, z);
            if (charter.mc.Frontier.standable(level, feet)) return feet;
        }
        return null;
    }

    /** The level the area lies in: its first chunk's world. */
    public static ServerLevel spotLevel(MinecraftServer server, charter.mc.land.BuildAreas.Area area) {
        if (area.chunks.isEmpty()) return null;
        String dim = area.chunks.get(0).dimension;
        for (ServerLevel l : server.getAllLevels()) if (Protection.dimension(l).equals(dim)) return l;
        return null;
    }

    /**
     * The round's spot: where staff stand when that is in the area and safe to stand on, else the first safe ground in
     * the area ({@link #safeSpot}). Null when the area has none.
     */
    public static BlockPos spotIn(ServerLevel level, charter.mc.land.BuildAreas.Area area, BlockPos staff, ServerLevel staffLevel) {
        var here = staffLevel == level ? charter.mc.land.BuildAreas.at(level, staff) : null;
        if (here != null && here.name.equalsIgnoreCase(area.name) && charter.mc.Frontier.standable(level, staff)) return staff;
        return safeSpot(level, area);
    }

    private static int stop(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        JuggernautBook j = rt.state.season.juggernaut;
        if (!j.running) return fail(ctx, Chat.reason(Juggernaut.NOT_RUNNING));
        Juggernaut.stop(j, rt.clock.now());
        rt.state.season.touched();
        announceEnd(ctx.getSource().getServer(), rt, j);
        tend(ctx.getSource().getServer());
        return 1;
    }

    private static int status(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        JuggernautBook j = rt.state.season.juggernaut;
        String line = j.running ? Text.get("juggernaut.admin.status", "x", j.x, "y", j.y, "z", j.z, "bar", barText(rt, j, rt.clock.now()),
                "board", boardLine(rt, j)) : Text.get("juggernaut.admin.status_none");
        ctx.getSource().sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.YELLOW), false);
        return 1;
    }

    private static int fail(CommandContext<CommandSourceStack> ctx, String line) {
        ctx.getSource().sendFailure(Component.literal(line));
        return 0;
    }
}
