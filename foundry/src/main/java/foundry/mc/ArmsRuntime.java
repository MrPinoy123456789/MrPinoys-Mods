package foundry.mc;

import foundry.core.mechanics.Step;
import foundry.core.mechanics.Trigger;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * The state behind the race arms of 2026-11-09, second wave: item flags (a loaded Arquebus, a steadied aim), thorn marks
 * (the Thornglaive), Briar Ward's thorns, the Sticky Shiv's per target wait, the Quake Maul's shockwave, and the
 * while_charging trigger. In memory, server thread only; a player's share is forgotten when they log out or die.
 */
public final class ArmsRuntime {
    /** while_charging runs this often, in ticks. */
    public static final int EVERY = 4;

    private ArmsRuntime() {}

    // ---- flags ----

    private static final Map<UUID, Set<String>> FLAGS = new HashMap<>();

    static boolean flag(ServerPlayer p, String contentId, String flag) {
        var set = FLAGS.get(p.getUUID());
        return set != null && set.contains(contentId + "|" + flag);
    }

    static void setFlag(ServerPlayer p, String contentId, String flag, boolean on) {
        boolean changed;
        if (on) changed = FLAGS.computeIfAbsent(p.getUUID(), id -> new HashSet<>()).add(contentId + "|" + flag);
        else changed = FLAGS.containsKey(p.getUUID()) && FLAGS.get(p.getUUID()).remove(contentId + "|" + flag);
        // the copy a Java client holds offers a bow draw only while a hold could start (FoundryItem.drawShown), so a gun
        // that was just loaded or fired is sent again
        if (changed) RESEND.add(p.getUUID());
    }

    /** Players whose inventory is sent again at the end of the tick, after the power that changed a flag has finished. */
    private static final Set<UUID> RESEND = new HashSet<>();

    /** For tests: whether the item's flag is on for the player. */
    public static boolean flagOn(ServerPlayer p, String contentId, String flag) {
        return flag(p, contentId, flag);
    }

    // ---- items ----

    static boolean hasItem(ServerPlayer p, Item item, int count) {
        if (p.getAbilities().instabuild) return true;
        return p.getInventory().countItem(item) >= count;
    }

    /** Takes count of the item; false (and nothing taken) when there are not that many. A creative player gives nothing. */
    static boolean consume(ServerPlayer p, Item item, int count) {
        if (p.getAbilities().instabuild) return true;
        var inv = p.getInventory();
        if (inv.countItem(item) < count) return false;
        int left = count;
        for (int i = 0; i < inv.getContainerSize() && left > 0; i++) {
            ItemStack s = inv.getItem(i);
            if (!s.is(item)) continue;
            int take = Math.min(left, s.getCount());
            s.shrink(take);
            left -= take;
        }
        inv.setChanged();
        return true;
    }

    // ---- thorn marks ----

    private record Marks(int count, long expires, long bloomReady) {}
    private static final Map<String, Marks> MARKS = new HashMap<>();

    private static String markKey(ServerPlayer p, LivingEntity target, String name) {
        return p.getUUID() + "|" + target.getUUID() + "|" + name;
    }

    /** Adds marks; true when they bloomed (and cleared). */
    static boolean mark(ServerPlayer p, LivingEntity target, Step action) {
        long now = p.level().getServer().getTickCount();
        String key = markKey(p, target, action.param("name", "thorn"));
        Marks m = MARKS.get(key);
        int had = m == null || m.expires() < now ? 0 : m.count();
        long ready = m == null ? 0 : m.bloomReady();
        int count = had + action.intParam("count", 1);
        int at = action.intParam("bloom_at", 3);
        boolean bloom = count >= at && now >= ready;
        if (bloom) {
            MARKS.put(key, new Marks(0, now, now + action.intParam("bloom_cooldown", 120)));
        } else {
            MARKS.put(key, new Marks(Math.min(count, at), now + action.intParam("ticks", 120), ready));
        }
        if (p.level() instanceof ServerLevel level) {
            int colour = Integer.parseInt(action.param("colour", "#3E8E3A").substring(1), 16);
            level.sendParticles(new net.minecraft.core.particles.DustParticleOptions(colour, bloom ? 1.4f : 0.9f),
                    target.getX(), target.getY() + target.getBbHeight() * 0.6, target.getZ(), bloom ? 24 : 4 * Math.min(count, at),
                    0.3, 0.4, 0.3, 0.01);
        }
        if (MARKS.size() > 4096) MARKS.entrySet().removeIf(e -> e.getValue().expires() < now && e.getValue().bloomReady() < now);
        return bloom;
    }

    /** Marks of this name the player has on the target now (for tests). */
    public static int marks(ServerPlayer p, LivingEntity target, String name) {
        Marks m = MARKS.get(markKey(p, target, name));
        return m == null || m.expires() < p.level().getServer().getTickCount() ? 0 : m.count();
    }

    // ---- Briar Ward ----

    private record Ward(long until, float amount) {}
    private static final Map<UUID, Ward> WARDS = new HashMap<>();

    /** A hit that landed this tick with no ward up, for the end of tick on_hurt (see register). */
    private record Struck(LivingEntity attacker, boolean blow) {}
    private static final Map<UUID, Struck> STRUCK = new HashMap<>();

    static void ward(ServerPlayer p, int window, double amount) {
        WARDS.put(p.getUUID(), new Ward(p.level().getServer().getTickCount() + window, (float) amount));
    }

    /**
     * A melee blow: the one who struck is the one who touched them (not an arrow or a thrown thing), a blow and never a
     * thorn or a spell (two warded players must not thorn each other for ever), from within 6 blocks.
     */
    private static boolean blow(net.minecraft.world.damagesource.DamageSource source, LivingEntity attacker, ServerPlayer p) {
        if (source.getDirectEntity() != attacker) return false;
        if (!source.is(net.minecraft.world.damagesource.DamageTypes.PLAYER_ATTACK)
                && !source.is(net.minecraft.world.damagesource.DamageTypes.MOB_ATTACK)
                && !source.is(net.minecraft.world.damagesource.DamageTypes.MOB_ATTACK_NO_AGGRO)
                && !source.is(net.minecraft.world.damagesource.DamageTypes.SPEAR)) return false;
        return attacker.distanceToSqr(p) <= 36;
    }

    // ---- Sticky Fingers ----

    private static final Map<String, Long> STEAL_READY = new HashMap<>();

    /** What a goblin may lift: consumables only, vanilla items only (never a Foundry or Charter item, never bound). */
    static final List<Item> STEALABLE = List.of(Items.GOLDEN_APPLE, Items.ENCHANTED_GOLDEN_APPLE, Items.WIND_CHARGE,
            Items.ENDER_PEARL, Items.FIREWORK_ROCKET, Items.SPLASH_POTION, Items.POTION, Items.COOKED_BEEF,
            Items.COOKED_PORKCHOP, Items.COOKED_CHICKEN, Items.COOKED_MUTTON, Items.COOKED_RABBIT, Items.COOKED_COD,
            Items.COOKED_SALMON, Items.BAKED_POTATO);

    static boolean stealable(ItemStack s) {
        if (s.isEmpty() || !STEALABLE.contains(s.getItem())) return false;
        // a stack another mod or a plugin marked as its own (a bound or quest item) is left alone
        return !s.has(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
    }

    /**
     * Steals one stealable item from the victim's own inventory (the main slots and hotbar; never armour, the off hand or
     * the ender chest) at random. Returns the item taken, or EMPTY when there was nothing or the wait is not over.
     */
    static ItemStack steal(ServerPlayer thief, ServerPlayer victim, int cooldown) {
        long now = thief.level().getServer().getTickCount();
        String key = thief.getUUID() + "|" + victim.getUUID();
        if (STEAL_READY.getOrDefault(key, Long.MIN_VALUE) > now) return ItemStack.EMPTY;
        var inv = victim.getInventory();
        java.util.List<Integer> slots = new java.util.ArrayList<>();
        for (int i = 0; i < net.minecraft.world.entity.player.Inventory.INVENTORY_SIZE; i++) {
            if (stealable(inv.getItem(i))) slots.add(i);
        }
        if (slots.isEmpty()) return ItemStack.EMPTY;
        STEAL_READY.put(key, now + cooldown);
        int slot = slots.get(thief.getRandom().nextInt(slots.size()));
        ItemStack taken = inv.getItem(slot).split(1);
        inv.setChanged();
        ItemStack given = taken.copy();
        if (!thief.getInventory().add(given)) thief.spawnAtLocation(thief.level(), given);
        String name = taken.getHoverName().getString();
        victim.sendSystemMessage(Component.literal("Your " + name + " got nicked!"), true);
        thief.sendSystemMessage(Component.literal("Nicked " + article(name) + " " + name + "."), true);
        return taken;
    }

    private static String article(String name) {
        return !name.isEmpty() && "AEIOUaeiou".indexOf(name.charAt(0)) >= 0 ? "an" : "a";
    }

    static void register() {
        // Briar Ward: a melee blow taken while it is up thorns the attacker back, credited to the warded player
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            if (!(entity instanceof ServerPlayer p)) return;
            if (!(source.getEntity() instanceof LivingEntity attacker) || attacker == p) return;
            boolean blow = blow(source, attacker, p);
            Ward w = WARDS.get(p.getUUID());
            if (w != null && w.until() < p.level().getServer().getTickCount()) {
                WARDS.remove(p.getUUID());
                w = null;
            }
            if (w == null) {
                // nothing up: a hit that landed may raise the held item's on_hurt power (the Thornglaive's Briar Ward),
                // so the blow that raises the ward is never thorned itself. It runs at the end of the tick: a Foundry
                // power's damage lands while that power's mechanic is still running, and one mechanic may not run
                // another (the runner would refuse it as re-entered). The first hit of the tick decides.
                if (taken > 0 && !blocked) STRUCK.putIfAbsent(p.getUUID(), new Struck(attacker, blow));
                return;
            }
            if (!blow || Pve.apart(p, attacker)) return;
            attacker.damageCooldownTime = 0;
            attacker.hurtServer(p.level(), p.level().damageSources().indirectMagic(p, p), PierceGuard.bluntMagic(attacker, (float) w.amount()));
            // the glaive's Punch knocks the one the thorns struck back too
            MeleeEnchants.punch(p, p.getMainHandItem(), attacker);
            p.level().sendParticles(new net.minecraft.core.particles.DustParticleOptions(0x3E8E3A, 1.0f),
                    attacker.getX(), attacker.getY() + attacker.getBbHeight() * 0.6, attacker.getZ(), 10, 0.3, 0.4, 0.3, 0.01);
        });
        // a death forgets what was loaded and steadied
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayer p) {
                FLAGS.remove(p.getUUID());
                WARDS.remove(p.getUUID());
            }
        });
    }

    // ---- while_charging ----

    static void tick(MinecraftServer server) {
        long now = server.getTickCount();
        if (!STRUCK.isEmpty()) {
            var struck = new HashMap<>(STRUCK);
            STRUCK.clear();
            struck.forEach((id, s) -> {
                ServerPlayer p = server.getPlayerList().getPlayer(id);
                if (p == null || !p.isAlive()) return;
                if (p.getMainHandItem().getItem() instanceof FoundryItem item && item.def() != null && Gate.allowed(p, item.def())) {
                    MechanicHost.fire(foundry.core.mechanics.Trigger.ON_HURT, "", item.contentId(), item.def().mechanics(),
                            p, s.attacker(), null, s.blow());
                }
            });
        }
        if (!RESEND.isEmpty()) {
            for (UUID id : RESEND) {
                ServerPlayer p = server.getPlayerList().getPlayer(id);
                if (p != null) p.containerMenu.sendAllDataToRemote();
            }
            RESEND.clear();
        }
        if (now % EVERY != 0) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            // a Java hold uses the item; a Bedrock tap casts it from the main hand (Charging)
            ItemStack held = p.isUsingItem() ? p.getUseItem() : Charging.casting(p.getUUID()) ? p.getMainHandItem() : ItemStack.EMPTY;
            if (!(held.getItem() instanceof FoundryItem f) || f.def() == null) continue;
            if (f.def().mechanics().stream().noneMatch(m -> m.trigger() == Trigger.WHILE_CHARGING)) continue;
            f.fire(Trigger.WHILE_CHARGING, p, null);
        }
    }

    /** True while the player holds right click on this content's item (a spear charge, a hold). */
    static boolean charging(ServerPlayer p, String contentId) {
        if (Charging.holding(p.getUUID()) || Charging.casting(p.getUUID())) return true;
        return p.isUsingItem() && p.getUseItem().getItem() instanceof FoundryItem f && f.contentId().equals(contentId);
    }

    // ---- the Quake Maul's shockwave ----

    /**
     * Runs a slam along the ground the way the player faces. Returns true when it ran deep (no sky above the wielder),
     * so the caller can shorten the recharge.
     */
    static boolean shockwave(ServerPlayer p, Step action, java.util.function.Predicate<LivingEntity> filters,
                             java.util.function.BiPredicate<LivingEntity, Float> harm) {
        ServerLevel level = p.level();
        boolean deep = !level.canSeeSky(net.minecraft.core.BlockPos.containing(p.getEyePosition()));
        double range = deep ? action.decimalParam("deep_range", action.decimalParam("range", 10)) : action.decimalParam("range", 10);
        double half = action.decimalParam("width", 3) / 2;
        double above = action.decimalParam("above", 6);
        float amount = (float) action.decimalParam("amount", 7);
        double lift = action.decimalParam("lift", 0.6);
        int slowFalling = action.intParam("slow_falling", 40);
        Vec3 look = p.getLookAngle();
        Vec3 dir = new Vec3(look.x, 0, look.z);
        dir = dir.lengthSqr() < 1.0e-4 ? Vec3.directionFromRotation(0, p.getYRot()) : dir.normalize();
        Vec3 origin = p.position();
        Vec3 end = origin.add(dir.scale(range));
        // the line, drawn as dust and cracked ground
        for (double d = 1; d <= range; d += 0.5) {
            Vec3 at = origin.add(dir.scale(d));
            var below = net.minecraft.core.BlockPos.containing(at.x, at.y - 0.5, at.z);
            var ground = level.getBlockState(below);
            if (!ground.isAir()) {
                level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(net.minecraft.core.particles.ParticleTypes.BLOCK, ground),
                        at.x, at.y + 0.1, at.z, 6, half * 0.5, 0.05, half * 0.5, 0.15);
            }
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.POOF, at.x, at.y + 0.1, at.z, 1, 0.2, 0.02, 0.2, 0.01);
        }
        var box = new net.minecraft.world.phys.AABB(origin, end).inflate(half, 0, half).expandTowards(0, above + 1, 0).inflate(0, 1, 0);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box, e -> e != p && e.isAlive() && !e.isSpectator())) {
            Vec3 rel = e.position().subtract(origin);
            double along = rel.x * dir.x + rel.z * dir.z;
            if (along < 0 || along > range + 0.5) continue;
            double side = Math.abs(rel.x * dir.z - rel.z * dir.x);
            if (side > half + e.getBbWidth() / 2) continue;
            if (!filters.test(e)) continue;
            double height = e.getY() - origin.y;
            if (e.onGround() && height > -2 && height < 1.5) {
                // thrown up only when the blow landed: land protection or friendly fire that refused it refuses the throw
                if (!harm.test(e, amount)) continue;
                Vec3 v = e.getDeltaMovement();
                e.setDeltaMovement(v.x, Math.max(v.y, 0) + lift * (1 - e.getAttributeValue(
                        net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE)), v.z);
                e.syncVelocity = true;
            } else if (!e.onGround() && height >= 0.5 && height <= above
                    && !(e instanceof ServerPlayer ally && ownKingdom(p, ally)) && foundry.api.FoundryProtection.mayAffect(p, e)) {
                e.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.SLOW_FALLING, slowFalling, 0));
                if (e instanceof ServerPlayer flyer) {
                    if (!FairyFlight.spend(flyer)) DoubleJump.spend(flyer);
                }
            }
        }
        return deep;
    }

    /** True when both are players of one kingdom (Charter): a slam never drops the wielder's own flyers. */
    private static boolean ownKingdom(ServerPlayer p, ServerPlayer other) {
        return foundry.core.mechanics.Combat.sameKingdom(MechanicHost.kingdomOf.apply(p), MechanicHost.kingdomOf.apply(other));
    }

    /** Moves this goblin's Sticky Fingers recharges on after a pause (FoundryCooldowns.shift). */
    static void shift(UUID thief, long from, long ticks) {
        String prefix = thief + "|";
        STEAL_READY.replaceAll((key, at) -> key.startsWith(prefix) ? foundry.core.Cooldowns.shifted(at, from, ticks) : at);
    }

    static void forget(UUID player) {
        FLAGS.remove(player);
        WARDS.remove(player);
        STRUCK.remove(player);
    }

    static void clear() {
        RESEND.clear();
        FLAGS.clear();
        MARKS.clear();
        WARDS.clear();
        STRUCK.clear();
        STEAL_READY.clear();
    }

    /** The registry item for an id, or AIR. */
    static Item itemOf(String id) {
        return BuiltInRegistries.ITEM.getValue(Identifier.parse(id));
    }
}
