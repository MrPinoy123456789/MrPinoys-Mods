package foundry.mc;

import foundry.core.mechanics.Step;
import foundry.core.mechanics.Trigger;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Server-side bolts: a point stepped along the caster's look direction each tick, drawn with particles and tested
 * against blocks and living entities. There is no entity and nothing on the client. A bolt never hits its caster,
 * passes through entities that fail its permission filters, and stops at the first block. When it lands it runs the
 * owning item's on_bolt_hit mechanics with the entity as the {@code hit} target. Server thread only.
 */
public final class Bolts {
    /** Live bolts allowed server wide and per caster, so no definition can flood the tick. */
    static final int MAX_TOTAL = 256;
    static final int MAX_PER_CASTER = 8;
    /** Distance covered per collision step; small enough that a thin target cannot be skipped. */
    private static final double STEP = 0.4;
    /** A returning bolt gives up after four seconds, and may strike the entity it left again after a quarter second. */
    private static final int RETURN_TICK_CAP = 80;
    private static final int RETURN_FORGET_TICKS = 5;
    private static final int REEL_TICKS = 14;

    private static final class Bolt {
        final ServerLevel level;
        final UUID owner;
        final String contentId;
        final String tag;
        final Step spec;
        final SimpleParticleType particle;
        final double speed;
        final double hitRadius;
        Vec3 pos;
        final Vec3 dir;
        double remaining;
        /** A returning bolt (a thrown weapon) flies back to its caster after it lands or runs out of range. */
        final boolean returns;
        final String returnTag;
        /** A bursting bolt lands wherever it stops (a block, or the end of its flight), not only on an entity. */
        final boolean bursts;
        boolean coming;
        int returnTicks;
        /** On the way back a bolt hits each entity once, and not the one it has just left. */
        final java.util.Set<UUID> struckOnReturn = new java.util.HashSet<>();
        /** The visible projectile (a model riding the bolt) for Java players, or null; and its coloured trail, or null. */
        Model model;
        /** A fishing line and bobber in place of a model, or null; and what it stays hooked in once it lands. */
        Bobber line;
        boolean hooked;
        LivingEntity hookedIn;
        final net.minecraft.core.particles.DustParticleOptions trail;

        Bolt(ServerLevel level, ServerPlayer owner, String contentId, Step spec, SimpleParticleType particle) {
            this.level = level;
            this.owner = owner.getUUID();
            this.contentId = contentId;
            this.tag = spec.param("tag", "");
            this.spec = spec;
            this.particle = particle;
            this.speed = spec.decimalParam("speed", 1.0);
            this.hitRadius = spec.decimalParam("radius", 0.4);
            // wet_range: further from a caster in water or rain (the Tide Net)
            this.remaining = foundry.core.mechanics.Combat.boltRange(spec.decimalParam("range", 10),
                    spec.decimalParam("wet_range", 0), owner.isInWaterOrRain());
            this.returns = Boolean.parseBoolean(spec.param("returns", "false"));
            this.returnTag = spec.param("return_tag", "");
            this.bursts = Boolean.parseBoolean(spec.param("bursts", "false"));
            this.dir = owner.getLookAngle().normalize();
            this.pos = owner.getEyePosition().add(dir.scale(0.5)).add(0, -0.15, 0);
            String colour = spec.param("colour", "");
            this.trail = colour.isEmpty() ? null
                    : new net.minecraft.core.particles.DustParticleOptions(Integer.parseInt(colour.substring(1), 16), 1.1f);
        }
    }

    /**
     * A bolt's visible projectile: an item display that rides along it, pointing the way it flies (and spinning, for a
     * thrown weapon). Only Java players are sent it: Geyser cannot translate an item display, so Bedrock players see the
     * particle trail alone.
     */
    private static final class Model extends eu.pb4.polymer.virtualentity.api.ElementHolder {
        final eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement element;
        final Vec3 origin;
        final boolean spin;
        final float scale;
        float turn;

        Model(ServerLevel level, Vec3 origin, net.minecraft.world.item.ItemStack stack, boolean spin, float scale) {
            this.origin = origin;
            this.spin = spin;
            this.scale = scale;
            element = new eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement(stack);
            element.setItemDisplayContext(net.minecraft.world.item.ItemDisplayContext.FIXED);
            element.setTeleportDuration(1);
            element.setInterpolationDuration(1);
            element.setViewRange(1.5f);
            addElement(element);
            eu.pb4.polymer.virtualentity.api.attachment.ChunkAttachment.ofTicking(this, level, origin);
        }

        @Override
        public boolean startWatching(net.minecraft.server.network.ServerGamePacketListenerImpl connection) {
            if (foundry.core.Floodgate.isBedrock(connection.getPlayer().getUUID())) return false;
            return super.startWatching(connection);
        }

        /** Moves the model to the bolt and turns it along the way it flies. */
        void follow(Vec3 pos, Vec3 dir) {
            element.setOffset(pos.subtract(origin));
            float yaw = (float) Math.toDegrees(Math.atan2(-dir.x, dir.z));
            float pitch = (float) Math.toDegrees(-Math.asin(Math.max(-1, Math.min(1, dir.y))));
            // the item lies flat in the yz plane; turn it to point its tip (+y in the item's picture) along the flight
            var m = new org.joml.Matrix4f().rotateY((float) Math.toRadians(-yaw)).rotateX((float) Math.toRadians(90 + pitch));
            if (spin) {
                turn += 40;
                m.rotateY((float) Math.toRadians(turn));
            }
            m.scale(scale);
            element.setTransformation(m);
            element.startInterpolationIfDirty();
        }
    }

    /**
     * A fishing bobber that exists only on clients. A real FishingHook removes itself unless its owner holds a vanilla
     * rod; this one is a packet entity the server moves, with its owner's id in the spawn data, so clients draw the line
     * from that player's hand to it themselves.
     */
    private static final class Bobber extends eu.pb4.polymer.virtualentity.api.ElementHolder {
        final eu.pb4.polymer.virtualentity.api.elements.GenericEntityElement element;
        final Vec3 origin;

        Bobber(ServerLevel level, Vec3 origin, int ownerId) {
            this.origin = origin;
            element = new eu.pb4.polymer.virtualentity.api.elements.GenericEntityElement() {
                @Override
                protected net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.Entity> getEntityType() {
                    return net.minecraft.world.entity.EntityTypes.FISHING_BOBBER;
                }

                @Override
                protected net.minecraft.network.protocol.Packet<net.minecraft.network.protocol.game.ClientGamePacketListener> createSpawnPacket(ServerPlayer player) {
                    var plain = (net.minecraft.network.protocol.game.ClientboundAddEntityPacket) super.createSpawnPacket(player);
                    return new net.minecraft.network.protocol.game.ClientboundAddEntityPacket(getEntityId(), getUuid(), plain.getX(),
                            plain.getY(), plain.getZ(), 0f, 0f, getEntityType(), ownerId, Vec3.ZERO, 0);
                }
            };
            // absolute every tick: the client also runs its own hook physics, and this keeps the bobber on the server's path
            element.setAlwaysSyncAbsolutePosition(true);
            addElement(element);
            eu.pb4.polymer.virtualentity.api.attachment.ChunkAttachment.ofTicking(this, level, origin);
        }

        void follow(Vec3 pos) {
            element.setOffset(pos.subtract(origin));
        }
    }

    /** A landed line stays taut for a moment while the pull or the yank runs. */
    private static final class Reel {
        final UUID owner;
        final Bobber line;
        final LivingEntity in;
        int left;
        /** A Harpoon's Tether holds the line out for as long as it lasts (Tether). */
        final boolean tethered;

        Reel(UUID owner, Bobber line, LivingEntity in) {
            this.owner = owner;
            this.line = line;
            this.in = in;
            int tether = in == null ? 0 : Tether.ticksLeft(owner, in);
            this.tethered = tether > 0;
            this.left = Math.max(REEL_TICKS, tether);
        }
    }

    private static final List<Bolt> LIVE = new ArrayList<>();
    private static final List<Reel> REELS = new ArrayList<>();

    private Bolts() {}

    public static int liveFor(java.util.UUID owner) {
        return (int) LIVE.stream().filter(b -> b.owner.equals(owner)).count();
    }

    /** How far this caster's first live bolt has left to fly, or -1 with none (for tests). */
    public static double remainingFor(java.util.UUID owner) {
        return LIVE.stream().filter(b -> b.owner.equals(owner)).mapToDouble(b -> b.remaining).findFirst().orElse(-1);
    }

    public static int live() {
        return LIVE.size();
    }

    /** How many fishing lines are out for this player, flying or reeling in; for tests. */
    public static int linesFor(java.util.UUID owner) {
        return (int) (LIVE.stream().filter(b -> b.owner.equals(owner) && b.line != null).count()
                + REELS.stream().filter(r -> r.owner.equals(owner)).count());
    }

    public static void clear() {
        LIVE.forEach(b -> b.hooked = false);
        LIVE.forEach(Bolts::end);
        LIVE.clear();
        REELS.forEach(r -> r.line.destroy());
        REELS.clear();
    }

    /** Starts a bolt from the player's eye along their look direction. Refused quietly at the caps. */
    static void launch(ServerPlayer player, String contentId, Step spec) {
        if (LIVE.size() >= MAX_TOTAL || LIVE.stream().filter(b -> b.owner.equals(player.getUUID())).count() >= MAX_PER_CASTER) {
            FoundryMod.LOG.warn("Foundry: bolt from {} refused at the live bolt cap.", player.getName().getString());
            return;
        }
        Identifier id = Identifier.parse(spec.param("particle", "minecraft:end_rod"));
        var type = BuiltInRegistries.PARTICLE_TYPE.getValue(id);
        SimpleParticleType particle = type instanceof SimpleParticleType s ? s : ParticleTypes.END_ROD;
        Bolt bolt = new Bolt(player.level(), player, contentId, spec, particle);
        if (Boolean.parseBoolean(spec.param("line", "false"))) {
            bolt.line = new Bobber(player.level(), bolt.pos, player.getId());
        }
        String model = spec.param("model", "");
        if (!model.isEmpty()) {
            var item = BuiltInRegistries.ITEM.getOptional(Identifier.parse(model)).orElse(null);
            if (item != null) {
                bolt.model = new Model(player.level(), bolt.pos, new net.minecraft.world.item.ItemStack(item),
                        Boolean.parseBoolean(spec.param("spin", "false")), (float) spec.decimalParam("model_scale", 0.8));
                bolt.model.follow(bolt.pos, bolt.dir);
            }
        }
        LIVE.add(bolt);
    }

    private static void end(Bolt b) {
        if (b.model != null) b.model.destroy();
        b.model = null;
        if (b.line != null) {
            if (b.hooked) REELS.add(new Reel(b.owner, b.line, b.hookedIn));
            else b.line.destroy();
        }
        b.line = null;
    }

    static void tick(MinecraftServer server) {
        var it = LIVE.iterator();
        while (it.hasNext()) {
            Bolt b = it.next();
            ServerPlayer owner = b.level.getPlayerByUUID(b.owner) instanceof ServerPlayer p ? p : null;
            if (owner == null || !owner.isAlive() || !advance(b, owner)) {
                end(b);
                it.remove();
            } else {
                if (b.model != null) b.model.follow(b.pos, b.coming ? owner.getEyePosition().subtract(b.pos).normalize() : b.dir);
                if (b.line != null) b.line.follow(b.pos);
            }
        }
        var reels = REELS.iterator();
        while (reels.hasNext()) {
            Reel r = reels.next();
            if (r.in != null && r.in.isAlive()) r.line.follow(r.in.position().add(0, r.in.getBbHeight() / 2, 0));
            if (--r.left <= 0 || (r.tethered && !Tether.holds(r.owner, r.in))) {
                r.line.destroy();
                reels.remove();
            }
        }
    }

    /** Moves one tick of travel. Returns false when the bolt is finished. */
    private static boolean advance(Bolt b, ServerPlayer owner) {
        if (b.coming) return advanceReturn(b, owner);
        double travel = Math.min(b.speed, b.remaining);
        double done = 0;
        while (done < travel) {
            double step = Math.min(STEP, travel - done);
            Vec3 next = b.pos.add(b.dir.scale(step));
            LivingEntity struck = firstEntity(b, owner, b.pos, next);
            var block = b.level.clip(new ClipContext(b.pos, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
            if (struck != null) {
                b.hooked = true;
                b.hookedIn = struck;
                landed(b, owner, struck, b.tag);
                return b.returns ? turnBack(b, struck) : false;
            }
            if (block.getType() != HitResult.Type.MISS) {
                b.level.sendParticles(ParticleTypes.POOF, block.getLocation().x, block.getLocation().y, block.getLocation().z,
                        2, 0.05, 0.05, 0.05, 0.01);
                // burst just short of the face, so the spot is in the open air the targets stand in
                if (b.bursts) landed(b, owner, null, b.tag, block.getLocation().subtract(b.dir.scale(0.2)));
                if (b.spec.decimalParam("grapple", 0) > 0) Effects.pullTo(owner, block.getLocation(), b.spec.decimalParam("grapple", 0));
                b.hooked = true;
                b.pos = block.getLocation();
                if (b.line != null) b.line.follow(b.pos);
                return b.returns ? turnBack(b, null) : false;
            }
            b.pos = next;
            done += step;
            b.level.sendParticles(b.particle, next.x, next.y, next.z, 1, 0, 0, 0, 0);
            if (b.trail != null) b.level.sendParticles(b.trail, next.x, next.y, next.z, 1, 0.03, 0.03, 0.03, 0);
        }
        b.remaining -= travel;
        if (b.remaining > 0) return true;
        if (b.bursts) landed(b, owner, null, b.tag, b.pos);
        return b.returns ? turnBack(b, null) : false;
    }

    /** The outward leg is over: the bolt now flies back to the caster. The entity it just left is skipped. */
    private static boolean turnBack(Bolt b, LivingEntity left) {
        b.coming = true;
        if (left != null) b.struckOnReturn.add(left.getUUID());
        return true;
    }

    /** Homes on the caster's current position, passing through blocks, and ends on reaching them or after a cap. */
    private static boolean advanceReturn(Bolt b, ServerPlayer owner) {
        Vec3 home = owner.getEyePosition().add(0, -0.3, 0);
        if (b.pos.distanceTo(home) < 1.3 || ++b.returnTicks > RETURN_TICK_CAP) return false;
        // The entity just struck is left behind after a few ticks, so it can be struck again on the way back.
        if (b.returnTicks == RETURN_FORGET_TICKS) b.struckOnReturn.clear();
        double travel = Math.min(b.speed * 1.2, b.pos.distanceTo(home));
        double done = 0;
        while (done < travel) {
            double step = Math.min(STEP, travel - done);
            Vec3 toward = home.subtract(b.pos);
            if (toward.lengthSqr() < 1.0E-4) break;
            Vec3 next = b.pos.add(toward.normalize().scale(step));
            LivingEntity struck = firstEntity(b, owner, b.pos, next);
            if (struck != null && b.struckOnReturn.add(struck.getUUID()) && !b.returnTag.isEmpty()) {
                landed(b, owner, struck, b.returnTag);
            }
            b.pos = next;
            done += step;
            b.level.sendParticles(b.particle, next.x, next.y, next.z, 1, 0, 0, 0, 0);
            if (b.trail != null) b.level.sendParticles(b.trail, next.x, next.y, next.z, 1, 0.03, 0.03, 0.03, 0);
        }
        return true;
    }

    private static LivingEntity firstEntity(Bolt b, ServerPlayer owner, Vec3 from, Vec3 to) {
        AABB sweep = new AABB(from, to).inflate(b.hitRadius);
        LivingEntity best = null;
        double bestDistance = Double.MAX_VALUE;
        for (var e : b.level.getEntities(owner, sweep, x -> x instanceof LivingEntity l && l.isAlive() && !l.isSpectator())) {
            LivingEntity living = (LivingEntity) e;
            if (b.coming && b.struckOnReturn.contains(living.getUUID())) continue;
            if (!MechanicHost.passesFilters(b.spec, living, owner)) continue;
            Optional<Vec3> at = living.getBoundingBox().inflate(b.hitRadius).clip(from, to);
            if (at.isPresent() && from.distanceToSqr(at.get()) < bestDistance) {
                bestDistance = from.distanceToSqr(at.get());
                best = living;
            }
        }
        return best;
    }

    private static void landed(Bolt b, ServerPlayer owner, LivingEntity struck, String tag) {
        landed(b, owner, struck, tag, struck.position());
    }

    /** Runs the on_bolt_hit mechanics: {@code struck} is null for a bursting bolt that met a block or ran out. */
    private static void landed(Bolt b, ServerPlayer owner, LivingEntity struck, String tag, Vec3 at) {
        var ident = foundry.core.Ident.parse(b.contentId);
        var def = ident == null ? null : FoundryMod.loaded().items().get(ident);
        if (def == null) return;
        MechanicHost.fire(Trigger.ON_BOLT_HIT, tag, b.contentId, def.mechanics(), owner, struck, at);
    }
}
