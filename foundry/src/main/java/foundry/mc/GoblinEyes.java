package foundry.mc;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;

/**
 * Goblin Eyes, the Goblin Helm's power (owner, 2026-11-28): while the wearer sneaks, hostile mobs within the helm's
 * radius (8, 12, 16 or 20 blocks by tier) glow for that wearer alone. Nothing on the server changes: the wearer is sent
 * the mob's own flags with the glowing bit set, and the real flags again when the mob leaves the radius or they stop
 * sneaking. Every second the glow is sent again, so a flag change of the mob's own (catching fire) that overwrote it on
 * the wearer's screen is put right within a second. Bedrock draws no outline, so a Bedrock wearer gets a small mark of
 * dust over each mob instead, sent to them alone, once a second.
 *
 * <p>The helm's while_worn mechanic (once a second) says the wearer wants it, with the radius; this class's own tick,
 * every 5 ticks, does the rest, so letting go of sneak drops the glow at once.
 */
public final class GoblinEyes {
    /** The glowing bit of an entity's shared flags (data id 0). */
    static final byte GLOWING = 0x40;
    /** A want older than this (the helm came off) ends the glow. */
    static final int STALE = 30;
    static final int EVERY = 5;
    private static final DustParticleOptions MARK = new DustParticleOptions(0xB8F04A, 1.2f);

    private record Want(int radius, long tick) {}

    private static final Map<UUID, Want> WANT = new HashMap<>();
    private static final Map<UUID, Set<Integer>> LIT = new HashMap<>();

    private GoblinEyes() {}

    /** The helm is worn this second, with this radius. */
    static void want(ServerPlayer player, int radius) {
        long now = player.level().getServer().getTickCount();
        boolean fresh = !WANT.containsKey(player.getUUID());
        WANT.put(player.getUUID(), new Want(radius, now));
        if (fresh && active(player)) update(player, radius, true);
    }

    static void tick(MinecraftServer server) {
        long now = server.getTickCount();
        if (now % EVERY != 0) return;
        Set<UUID> ids = new HashSet<>(WANT.keySet());
        ids.addAll(LIT.keySet());
        for (UUID id : ids) {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player == null) {
                WANT.remove(id);
                LIT.remove(id);
                continue;
            }
            Want want = WANT.get(id);
            if (want == null || now - want.tick() > STALE) {
                WANT.remove(id);
                clear(player);
                continue;
            }
            if (!active(player)) {
                clear(player);
                continue;
            }
            update(player, want.radius(), now % 20 == 0);
        }
    }

    private static boolean active(ServerPlayer player) {
        return player.isShiftKeyDown() && player.isAlive() && !player.isSpectator();
    }

    /** The hostile mobs within radius blocks of the player. */
    static List<Mob> near(ServerPlayer player, int radius) {
        double r2 = (double) radius * radius;
        return player.level().getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(radius),
                m -> m instanceof Enemy && m.isAlive() && m.distanceToSqr(player) <= r2);
    }

    private static void update(ServerPlayer player, int radius, boolean again) {
        Set<Integer> before = LIT.getOrDefault(player.getUUID(), Set.of());
        Set<Integer> now = new HashSet<>();
        boolean bedrock = foundry.core.Floodgate.isBedrock(player.getUUID());
        for (Mob mob : near(player, radius)) {
            now.add(mob.getId());
            boolean show = again || !before.contains(mob.getId());
            if (!show) continue;
            if (bedrock) {
                player.level().sendParticles(player, MARK, true, false, mob.getX(), mob.getY() + mob.getBbHeight() + 0.4,
                        mob.getZ(), 4, 0.12, 0.12, 0.12, 0);
            } else {
                send(player, mob, true);
            }
        }
        if (!bedrock) {
            for (int id : before) {
                if (now.contains(id)) continue;
                Entity e = player.level().getEntity(id);
                if (e != null) send(player, e, false);
            }
        }
        LIT.put(player.getUUID(), now);
    }

    private static void clear(ServerPlayer player) {
        Set<Integer> lit = LIT.remove(player.getUUID());
        if (lit == null || foundry.core.Floodgate.isBedrock(player.getUUID())) return;
        for (int id : lit) {
            Entity e = player.level().getEntity(id);
            if (e != null) send(player, e, false);
        }
    }

    private static void send(ServerPlayer player, Entity e, boolean glow) {
        byte flags = flags(e);
        if (glow) flags |= GLOWING;
        List<SynchedEntityData.DataValue<?>> values = new ArrayList<>();
        values.add(new SynchedEntityData.DataValue<>(0, EntityDataSerializers.BYTE, flags));
        player.connection.send(new ClientboundSetEntityDataPacket(e.getId(), values));
    }

    /** The entity's real shared flags, as every other player sees them. */
    static byte flags(Entity e) {
        List<SynchedEntityData.DataValue<?>> values = e.getEntityData().getNonDefaultValues();
        if (values != null) {
            for (var v : values) {
                if (v.id() == 0 && v.value() instanceof Byte b) return b;
            }
        }
        return 0;
    }

    /** For tests: the ids of the mobs glowing for this player now. */
    public static Set<Integer> lit(ServerPlayer player) {
        return Set.copyOf(LIT.getOrDefault(player.getUUID(), Set.of()));
    }

    /** For tests: one while_worn pulse of the helmet the player wears, then the armour lock, as WornItems runs them. */
    public static void wornPulse(ServerPlayer player) {
        WornItems.checkArmour(player);
        if (player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).getItem() instanceof FoundryItem item && item.def() != null) {
            item.fire(foundry.core.mechanics.Trigger.WHILE_WORN, player, null);
        }
    }

    /** For tests: runs the 5 tick update now, as if it were due, with a full refresh. */
    public static void tickNow(ServerPlayer player) {
        Want want = WANT.get(player.getUUID());
        if (want == null) return;
        if (active(player)) update(player, want.radius(), true);
        else clear(player);
    }
}
