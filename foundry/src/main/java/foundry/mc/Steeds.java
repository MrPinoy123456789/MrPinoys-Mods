package foundry.mc;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.equine.Horse;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The Lucky Horseshoe (owner, 2026-11-22: "do human have the instant mount yet? an item that summons a mount that they
 * immediately ride and disappears when they dismount??", then "build it"): a Human uses it and a saddled horse appears
 * under them, already ridden. Off it, and it is gone.
 *
 * <p>The rules, so it is never a free horse, saddle or leather:
 * <ul>
 *   <li>It goes when its rider gets off or is knocked off, dies, logs off, changes world, or the server stops; one left by
 *       a restart or a relog (a ridden horse is saved with its rider) is removed as it loads.</li>
 *   <li>It drops nothing: a blow that would kill it makes it vanish, with no loot and no experience.</li>
 *   <li>Nobody can feed, breed, name, leash, shear or mount it, and its saddle bag never opens, so the saddle stays on.</li>
 *   <li>One at a time; a second use while riding it does nothing.</li>
 * </ul>
 * The Humans' riding trait (RaceTraitsRuntime.mount) speeds it like any horse they ride.
 */
public final class Steeds {
    /** The tag every steed carries, so one left by a restart or a relog is known when it loads. */
    public static final String TAG = "foundry_steed";
    /** A plain good horse: about 12.9 blocks a second before the Humans' riding trait, a 4 block jump, 13 hearts. */
    static final double SPEED = 0.3, JUMP = 0.8, HEALTH = 26;
    /** Ticks after the call in which the rider may not yet show as riding (the mount is sent the same tick). */
    static final int SETTLE = 3;

    record Steed(Horse horse, UUID rider, long since) {}

    private static final Map<UUID, Steed> BY_RIDER = new HashMap<>();
    private static final Map<UUID, UUID> RIDER_OF = new HashMap<>();

    private Steeds() {}

    static void register() {
        ServerTickEvents.END_SERVER_TICK.register(Steeds::tick);
        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
            if (!entity.entityTags().contains(TAG)) return true;
            vanish(entity);
            return false;
        });
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (!entity.entityTags().contains(TAG)) return;
            UUID rider = RIDER_OF.get(entity.getUUID());
            Steed s = rider == null ? null : BY_RIDER.get(rider);
            if (s == null || s.horse() != entity) {
                if (s != null) BY_RIDER.remove(rider, s);
                RIDER_OF.remove(entity.getUUID());
                vanish(entity);
            }
        });
        // a steed is nobody's to feed, breed, name, leash, shear, saddle or ride, its rider included (they are on it)
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) ->
                entity.entityTags().contains(TAG) ? InteractionResult.FAIL : InteractionResult.PASS);
    }

    /** True for a steed (the horse inventory guard asks). */
    public static boolean is(Entity e) {
        return e != null && e.entityTags().contains(TAG);
    }

    /** Calls a steed under {@code rider} and puts them on it. Returns it, or null when refused. Public for tests. */
    public static Horse summon(ServerPlayer rider) {
        ServerLevel level = rider.level();
        long now = level.getServer().getTickCount();
        if (Juggernaut.grounded(rider)) {
            Juggernaut.tell(rider, now);
            return null;
        }
        Steed have = BY_RIDER.get(rider.getUUID());
        if (have != null && rider.getVehicle() == have.horse()) return null;
        if (rider.isPassenger()) return refuse(rider, "Get off first");
        if (rider.isFallFlying() || rider.getAbilities().flying || rider.isSpectator()) return refuse(rider, "Land first");
        // dungeon and other private worlds keep their own rules: the overworld, Nether, End and the Frontier only
        String ns = level.dimension().identifier().getNamespace();
        if (!ns.equals("minecraft") && !ns.equals("lostrealm")) return refuse(rider, "No horses here");
        Horse horse = net.minecraft.world.entity.EntityTypes.HORSE.create(level, EntitySpawnReason.MOB_SUMMONED);
        if (horse == null) return null;
        horse.snapTo(rider.getX(), rider.getY(), rider.getZ(), rider.getYRot(), 0f);
        if (!level.noCollision(horse, horse.getBoundingBox())) {
            horse.discard();
            return refuse(rider, "No room for a horse here");
        }
        dismiss(rider.getUUID());
        horse.addTag(TAG);
        horse.setTamed(true);
        // a saddle shears cannot take off (26.x lets shears unsaddle a mob)
        ItemStack saddle = new ItemStack(Items.SADDLE);
        var eq = saddle.get(net.minecraft.core.component.DataComponents.EQUIPPABLE);
        if (eq != null) {
            saddle.set(net.minecraft.core.component.DataComponents.EQUIPPABLE, new net.minecraft.world.item.equipment.Equippable(
                    eq.slot(), eq.equipSound(), eq.assetId(), eq.cameraOverlay(), eq.allowedEntities(), eq.dispensable(),
                    eq.swappable(), eq.damageOnHurt(), eq.equipOnInteract(), false, eq.shearingSound()));
        }
        horse.setItemSlot(EquipmentSlot.SADDLE, saddle);
        horse.setDropChance(EquipmentSlot.SADDLE, 0f);
        horse.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(SPEED);
        horse.getAttribute(Attributes.JUMP_STRENGTH).setBaseValue(JUMP);
        horse.getAttribute(Attributes.MAX_HEALTH).setBaseValue(HEALTH);
        horse.setHealth((float) HEALTH);
        // known before it is added: adding it fires the entity load event, which removes a steed nobody rides
        RIDER_OF.put(horse.getUUID(), rider.getUUID());
        BY_RIDER.put(rider.getUUID(), new Steed(horse, rider.getUUID(), now));
        level.addFreshEntity(horse);
        rider.startRiding(horse);
        level.sendParticles(ParticleTypes.CLOUD, horse.getX(), horse.getY() + 0.8, horse.getZ(), 16, 0.5, 0.4, 0.5, 0.02);
        level.playSound(null, horse.getX(), horse.getY(), horse.getZ(), SoundEvents.HORSE_SADDLE, SoundSource.NEUTRAL, 1f, 1f);
        level.playSound(null, horse.getX(), horse.getY(), horse.getZ(), SoundEvents.HORSE_AMBIENT, SoundSource.NEUTRAL, 0.8f, 1.1f);
        return horse;
    }

    private static Horse refuse(ServerPlayer rider, String why) {
        rider.sendSystemMessage(Component.literal(why).withStyle(ChatFormatting.GRAY), true);
        return null;
    }

    /** This player's steed, or null (for tests). */
    public static Horse of(UUID rider) {
        Steed s = BY_RIDER.get(rider);
        return s == null ? null : s.horse();
    }

    /** Sends this player's steed away, if they have one. */
    public static void dismiss(UUID rider) {
        Steed s = BY_RIDER.remove(rider);
        if (s != null) vanish(s.horse());
    }

    private static void vanish(Entity horse) {
        RIDER_OF.remove(horse.getUUID());
        BY_RIDER.values().removeIf(s -> s.horse() == horse);
        if (horse.level() instanceof ServerLevel level && !horse.isRemoved()) {
            level.sendParticles(ParticleTypes.CLOUD, horse.getX(), horse.getY() + 0.8, horse.getZ(), 16, 0.5, 0.4, 0.5, 0.02);
        }
        horse.ejectPassengers();
        horse.discard();
    }

    private static void tick(MinecraftServer server) {
        if (BY_RIDER.isEmpty()) return;
        long now = server.getTickCount();
        for (Steed s : new java.util.ArrayList<>(BY_RIDER.values())) {
            ServerPlayer rider = server.getPlayerList().getPlayer(s.rider());
            Horse h = s.horse();
            boolean settled = now - s.since() > SETTLE;
            boolean gone = h.isRemoved() || !h.isAlive() || rider == null || !rider.isAlive() || rider.level() != h.level()
                    || (settled && rider.getVehicle() != h);
            if (gone) {
                BY_RIDER.remove(s.rider(), s);
                vanish(h);
            } else {
                if (h.isLeashed()) h.dropLeash();
                if (h.isPassenger()) h.stopRiding();
            }
        }
    }

    static void forget(UUID rider) {
        dismiss(rider);
    }

    /** The server stops (or a test resets): every steed goes, so none is saved. */
    static void clear() {
        for (Steed s : new java.util.ArrayList<>(BY_RIDER.values())) vanish(s.horse());
        BY_RIDER.clear();
        RIDER_OF.clear();
    }
}
