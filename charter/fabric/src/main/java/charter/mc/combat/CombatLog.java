package charter.mc.combat;

import charter.mc.CharterMod;
import charter.mc.CharterServer;
import charter.mc.FriendlyFire;
import charter.mc.RacePassives;
import charter.mc.Text;
import charter.mc.book.BoundItems;
import charter.mc.book.Cues;
import charter.mc.land.SpawnRules;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Combat logging (owner, 2026-11-10). A player hit by, or hitting, another player is tagged for
 * {@code combatTagSeconds}; while tagged they cannot start a teleport. Logging out while tagged leaves a body (a
 * mannequin with their skin, armour and health) for {@code combatBodySeconds}:
 * <ul>
 *   <li>killed in time, it drops what they carried and their experience, and on their next login they die, at the
 *       killer's hand when the killer is online then, so bounties, battles and the Chronicle see it;</li>
 *   <li>not killed, it goes and they come back with everything;</li>
 *   <li>back early, they take its place and its health.</li>
 * </ul>
 * No body for a server stop, an operator's {@code /kick}, a lag spike the whole server saw, a held prisoner, or a
 * player in creative or spectator. Where a death keeps the items (spawn, a keep inventory race, the game rule) the body
 * drops nothing. The player's own saved items are never touched while a body stands; they are cleared only on the login
 * after a body died, and that debt is written to {@code combat_deaths.json} the moment it happens, so a crash loses
 * nothing and makes no copies. {@code combatTagSeconds} 0 turns it all off.
 */
public final class CombatLog {

    public static final String BODY_TAG = "charter.combat_body";
    /** A tick longer than this, in the tick a player dropped, is a lag spike: everyone timed out, nobody logged out. */
    private static final long LAG_NANOS = 5_000_000_000L;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private record Body(UUID player, String name, Mannequin entity, List<ItemStack> items, int experience, boolean keeps,
                        int expiresTick) {
    }

    /** A body that died: on the next login the player dies too; {@code dropped} says the body already dropped the items. */
    public record Debt(boolean dropped, String killer) {
    }

    private static final Map<UUID, Integer> TAGGED = new HashMap<>();
    private static final Map<UUID, Body> BODIES = new HashMap<>();
    private static final Set<UUID> KICKED = new HashSet<>();
    /** Players whose last leave was a staff kick, a lag spike or the stop, for the duel to call a draw. */
    private static final Set<UUID> EXCUSED = new HashSet<>();
    private static Map<String, Debt> debts = new HashMap<>();
    private static boolean stopping;
    private static long tickStart;
    private static int ticks;

    private CombatLog() {
    }

    public static void register() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            stopping = false;
            TAGGED.clear();
            BODIES.clear();
            KICKED.clear();
            debts = load(server);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            stopping = true;
            for (Body body : BODIES.values()) body.entity.discard();
            BODIES.clear();
        });
        ServerTickEvents.START_SERVER_TICK.register(server -> tickStart = System.nanoTime());
        ServerTickEvents.END_SERVER_TICK.register(CombatLog::tick);
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            ServerPlayer hitter = taggingHitter(entity, source, base, taken, blocked);
            if (hitter == null) return;
            ServerPlayer victim = (ServerPlayer) entity;
            tag(victim);
            tag(hitter);
            // Struck, even through a shield: neither finishes a teleport they were waiting on.
            charter.mc.cmd.Teleports.combatHit(victim, hitter, taken > 0);
        });
        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
            // The body's armour is only for show: what it drops is the copy taken at logout.
            if (isBody(entity) && entity instanceof Mannequin m) {
                for (EquipmentSlot slot : EquipmentSlot.values()) m.setItemSlot(slot, ItemStack.EMPTY);
            }
            return true;
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (isBody(entity)) bodyDied(entity, source);
            if (entity instanceof ServerPlayer dead) untag(dead);
        });
        // A body saved by a crash is not one we hold: it goes, and the player keeps their items.
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (isBody(entity) && BODIES.values().stream().noneMatch(b -> b.entity == entity)) entity.discard();
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> left(handler.player, server));
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> joined(handler.player, server));
    }

    // ---- questions ----

    private static int tagTicks() {
        return CharterServer.running() ? Math.max(0, CharterServer.runtime().knobs.combatTagSeconds) * 20 : 0;
    }

    /** Whether the player is in combat now (and so cannot start a teleport). */
    public static boolean tagged(ServerPlayer player) {
        Integer until = TAGGED.get(player.getUUID());
        return until != null && until > ticks;
    }

    /** Seconds of combat left, rounded up; 0 when not tagged. */
    public static int secondsLeft(ServerPlayer player) {
        Integer until = TAGGED.get(player.getUUID());
        return until == null || until <= ticks ? 0 : (until - ticks + 19) / 20;
    }

    public static boolean isBody(Entity entity) {
        return entity instanceof Mannequin && entity.entityTags().contains(BODY_TAG);
    }

    /** The body standing for this player, or null. */
    public static Mannequin bodyOf(UUID player) {
        Body body = BODIES.get(player);
        return body == null ? null : body.entity;
    }

    /** Whether this player owes a death from a body that was killed. */
    public static Debt debtOf(UUID player) {
        return debts.get(player.toString());
    }

    /** Behind the {@code /kick} mixin: an operator's kick leaves no body. */
    public static void kicked(Collection<ServerPlayer> players) {
        for (ServerPlayer p : players) KICKED.add(p.getUUID());
    }

    // ---- the tag ----

    /**
     * The player whose hit on {@code entity} tags them both, or null. Owner, 2026-11-18: "can we make attacks that do no
     * damage stop combat tp/logging?" So a hit tags when it got through the whole damage step: it took health, or a
     * shield blocked it, or it had damage that armour, Resistance or absorption soaked. This event only fires for a hit
     * nothing refused: spawn and build areas, claim protection, friendly fire, godmode, the PvE race rule, a parry, a
     * dodge, a carried prisoner and creative or spectator all stop the hit before it, so none of them tags. A duel
     * pair's hits tag nobody, and a combat log body is not a player.
     */
    public static ServerPlayer taggingHitter(net.minecraft.world.entity.LivingEntity entity, DamageSource source, float base,
                                             float taken, boolean blocked) {
        if (!(entity instanceof ServerPlayer victim)) return null;
        if (taken <= 0 && !blocked && base <= 0) return null;
        Player attacker = FriendlyFire.playerBehind(source.getEntity());
        if (!(attacker instanceof ServerPlayer hitter) || hitter == victim) return null;
        // A duel is not combat: its hits tag nobody, so logging out of one never leaves a body (audit 2026-11-15, 4).
        if (charter.mc.duel.Duels.duelPair(victim, source.getEntity())) return null;
        // Nor is a Juggernaut arena, where nobody dies (a saved player's heal fires this event after the save), nor a
        // hit on or by a frozen player: a body there would lose for real what the arena keeps.
        if (charter.mc.moderation.Freeze.frozen(victim) || charter.mc.moderation.Freeze.frozen(hitter)) return null;
        // A Friendly PvP area is the same: its fights are knock outs.
        if (charter.mc.land.FriendlyAreas.noCombat(victim) || charter.mc.land.FriendlyAreas.noCombat(hitter)) return null;
        return hitter;
    }

    public static void tag(ServerPlayer player) {
        int length = tagTicks();
        if (length <= 0) return;
        boolean fresh = !tagged(player);
        TAGGED.put(player.getUUID(), ticks + length);
        if (fresh) Cues.actionBar(player, Text.get("combat.tagged", "seconds", length / 20), ChatFormatting.RED);
    }

    /** Ends a tag at once. For gametests and for a death, which ends the fight. */
    public static void untag(ServerPlayer player) {
        TAGGED.remove(player.getUUID());
    }

    private static void tick(MinecraftServer server) {
        ticks++;
        if (ticks % 20 != 0) return;
        TAGGED.entrySet().removeIf(e -> e.getValue() <= ticks);
        for (UUID id : TAGGED.keySet()) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p != null && !Capture.holdsTeleport(p)) Cues.actionBar(p, Text.get("combat.tagged", "seconds", secondsLeft(p)), ChatFormatting.RED);
        }
        BODIES.values().removeIf(body -> {
            if (body.entity.isRemoved()) return true;
            if (body.expiresTick > ticks) return false;
            body.entity.discard();
            return true;
        });
    }

    // ---- logging out ----

    private static void left(ServerPlayer player, MinecraftServer server) {
        boolean wasTagged = tagged(player);
        TAGGED.remove(player.getUUID());
        boolean kicked = KICKED.remove(player.getUUID());
        // A lag spike is no excuse in a duel (second audit, 5): a loser could quit the moment the server froze.
        if (excusesDuelLeave(kicked, stopping || !server.isRunning(), System.nanoTime() - tickStart > LAG_NANOS)) EXCUSED.add(player.getUUID());
        if (!wasTagged || stopping || !server.isRunning() || kicked || !CharterServer.running()) return;
        if (System.nanoTime() - tickStart > LAG_NANOS) return;
        if (leavesBody(player, true)) spawnBody(player);
    }

    /**
     * Whether a player logging out now, tagged or not as {@code wasTagged} says, leaves a combat body: alive, in survival,
     * not held by the jail, not frozen (by staff, or a Juggernaut arena down) and not downed or carried. Standing in a
     * Juggernaut arena does not excuse a tag: arena hits never tag, so a tag there came from a fight outside.
     */
    public static boolean leavesBody(ServerPlayer player, boolean wasTagged) {
        if (!wasTagged || !player.isAlive() || player.isSpectator() || player.isCreative()) return false;
        if (charter.mc.justice.Jail.held(new charter.id.PlayerId(player.getUUID()))) return false;
        if (charter.mc.moderation.Freeze.frozen(player)) return false;
        // A downed or carried player is settled by the capture rule: the death, or the cell.
        return !Capture.busy(player);
    }

    /** Whether a leave is excused in a duel (a draw, not a loss): a staff kick or the server stopping, never a lag spike. */
    public static boolean excusesDuelLeave(boolean kicked, boolean stopping, boolean lagging) {
        return kicked || stopping;
    }

    /** Whether this player's leave just now was a staff kick or the stop; asking forgets it. */
    public static boolean takeExcused(UUID player) {
        return EXCUSED.remove(player);
    }

    /** Leaves the body. Public for gametests, which cannot disconnect a mock player cleanly. */
    public static Mannequin spawnBody(ServerPlayer player) {
        return spawnBody(player, keepsItems(player));
    }

    /** As {@link #spawnBody(ServerPlayer)}, told whether a death here keeps the items (gametests share one world's rules). */
    public static Mannequin spawnBody(ServerPlayer player, boolean keeps) {
        ServerLevel level = player.level();
        Mannequin body = EntityTypes.MANNEQUIN.create(level, EntitySpawnReason.TRIGGERED);
        if (body == null) return null;
        String name = player.getGameProfile().name();
        body.snapTo(player.getX(), player.getY(), player.getZ(), player.getYRot(), 0);
        body.setComponent(DataComponents.PROFILE, ResolvableProfile.createResolved(player.getGameProfile()));
        body.setCustomName(Component.literal(name));
        body.setCustomNameVisible(true);
        body.addTag(BODY_TAG);
        for (EquipmentSlot slot : EquipmentSlot.values()) body.setItemSlot(slot, player.getItemBySlot(slot).copy());
        body.setHealth(Math.min(body.getMaxHealth(), Math.max(1.0F, player.getHealth())));
        List<ItemStack> items = new ArrayList<>();
        if (!keeps) {
            Container inv = player.getInventory();
            for (int i = 0; i < inv.getContainerSize(); i++) {
                ItemStack stack = inv.getItem(i);
                if (!stack.isEmpty() && droppable(stack)) items.add(stack.copy());
            }
        }
        int experience = keeps ? 0 : Math.min(player.experienceLevel * 7, 100);
        int seconds = Math.max(1, CharterServer.runtime().knobs.combatBodySeconds);
        // Listed before it enters the world: the load event discards any body that is not listed (one a crash left).
        BODIES.put(player.getUUID(), new Body(player.getUUID(), name, body, items, experience, keeps, ticks + seconds * 20));
        if (!level.addFreshEntity(body)) {
            BODIES.remove(player.getUUID());
            return null;
        }
        tellNear(level, body.position(), Text.get("combat.body_left", "player", name));
        CharterMod.LOG.info("[Combat] {} logged out in a fight; their body stands at {} for {} s", name,
                body.blockPosition().toShortString(), seconds);
        return body;
    }

    private static boolean keepsItems(ServerPlayer player) {
        return player.level().getGameRules().get(GameRules.KEEP_INVENTORY)
                || SpawnRules.keepsDeathLoot(player) || RacePassives.keepsInventory(player);
    }

    /** Bound items stay with their owner and cursed ones vanish, as on a real death. */
    private static boolean droppable(ItemStack stack) {
        return !BoundItems.isBound(stack) && !EnchantmentHelper.has(stack, EnchantmentEffectComponents.PREVENT_EQUIPMENT_DROP);
    }

    // ---- the body dies ----

    private static void bodyDied(Entity entity, DamageSource source) {
        Body body = null;
        for (Body b : BODIES.values()) if (b.entity == entity) body = b;
        if (body == null) return;
        BODIES.remove(body.player);
        ServerLevel level = (ServerLevel) entity.level();
        Vec3 at = entity.position();
        for (ItemStack stack : body.items) {
            ItemEntity drop = new ItemEntity(level, at.x, at.y + 0.5, at.z, stack.copy());
            drop.setDefaultPickUpDelay();
            level.addFreshEntity(drop);
        }
        if (body.experience > 0) ExperienceOrb.award(level, at, body.experience);
        Player killer = FriendlyFire.playerBehind(source.getEntity());
        // The bounty is paid now, by id, so a hunter who logs off before the logger comes back still gets it. The login
        // death cannot pay it twice: the claim closes the bounty.
        if (killer != null && CharterServer.running()) {
            var rt = CharterServer.runtime();
            rt.engine.recordSystem(charter.bounty.Bounties.kill(rt.state, rt.knobs, rt.clock.now(),
                    new charter.id.PlayerId(killer.getUUID()), new charter.id.PlayerId(body.player)));
        }
        debts.put(body.player.toString(), new Debt(!body.keeps, killer == null ? null : killer.getUUID().toString()));
        save(level.getServer());
        tellNear(level, at, Text.get("combat.body_killed", "player", body.name));
        CharterMod.LOG.info("[Combat] {}'s body was killed{}", body.name, killer == null ? "" : " by " + killer.getGameProfile().name());
    }

    // ---- logging back in ----

    private static void joined(ServerPlayer player, MinecraftServer server) {
        Body body = BODIES.remove(player.getUUID());
        if (body != null) {
            Vec3 at = body.entity.position();
            float health = body.entity.getHealth();
            ServerLevel where = (ServerLevel) body.entity.level();
            body.entity.discard();
            player.teleportTo(where, at.x, at.y, at.z, Set.of(), player.getYRot(), player.getXRot(), true);
            player.setHealth(Math.min(player.getMaxHealth(), Math.max(1.0F, health)));
            tag(player);
            return;
        }
        Debt debt = debts.remove(player.getUUID().toString());
        if (debt == null) return;
        save(server);
        payDebt(player, debt, server);
    }

    /** Takes the place of a body that is still standing, as a login does. Public for gametests. */
    public static boolean takeBodyBack(ServerPlayer player) {
        if (!BODIES.containsKey(player.getUUID())) return false;
        joined(player, player.level().getServer());
        return true;
    }

    /** The death a killed body owes, taken off the books, as a login does. Public for gametests. */
    public static boolean settle(ServerPlayer player) {
        Debt debt = debts.remove(player.getUUID().toString());
        if (debt == null) return false;
        save(player.level().getServer());
        payDebt(player, debt, player.level().getServer());
        return true;
    }

    private static void payDebt(ServerPlayer player, Debt debt, MinecraftServer server) {
        ServerLevel level = player.level();
        if (debt.dropped()) {
            var inv = player.getInventory();
            for (int i = 0; i < inv.getContainerSize(); i++) {
                if (!BoundItems.isBound(inv.getItem(i))) inv.setItem(i, ItemStack.EMPTY);
            }
            player.setExperienceLevels(0);
            player.setExperiencePoints(0);
        }
        player.sendSystemMessage(Component.literal(Text.get("combat.died")).withStyle(ChatFormatting.RED));
        ServerPlayer killer = debt.killer() == null ? null : server.getPlayerList().getPlayer(UUID.fromString(debt.killer()));
        DamageSource source = killer != null ? level.damageSources().playerAttack(killer) : level.damageSources().genericKill();
        // No totem and no second chance: the body already lost the fight.
        player.setHealth(0.0F);
        player.die(source);
    }

    // ---- telling ----

    private static void tellNear(ServerLevel level, Vec3 at, String text) {
        Component line = Component.literal(text).withStyle(ChatFormatting.GRAY);
        for (ServerPlayer p : level.players()) {
            if (p.position().distanceToSqr(at) <= 48 * 48) p.sendSystemMessage(line);
        }
    }

    // ---- the debt file ----

    private static Path file(MinecraftServer server) {
        return CharterServer.charterDir(server).resolve("combat_deaths.json");
    }

    private static Map<String, Debt> load(MinecraftServer server) {
        Path f = file(server);
        if (!Files.exists(f)) return new HashMap<>();
        try {
            Map<String, Debt> read = GSON.fromJson(Files.readString(f, StandardCharsets.UTF_8), new TypeToken<Map<String, Debt>>() { }.getType());
            return read == null ? new HashMap<>() : new HashMap<>(read);
        } catch (IOException | RuntimeException e) {
            CharterMod.LOG.warn("Could not read {} ({}); nobody owes a combat death", f, e.getMessage());
            return new HashMap<>();
        }
    }

    private static void save(MinecraftServer server) {
        if (server == null) return;
        Path f = file(server);
        try {
            Files.createDirectories(f.getParent());
            Files.writeString(f, GSON.toJson(debts), StandardCharsets.UTF_8);
        } catch (IOException e) {
            CharterMod.LOG.warn("Could not write {} ({})", f, e.getMessage());
        }
    }
}
