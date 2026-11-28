package foundry.mc;

import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.EntityAttachment;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.joml.Matrix4f;

/**
 * How a placed Longship looks (owner, 2026-11-28: "Skarn's Longship needs it's own custom art/asset", "Icon and boat", then
 * a low vanilla style viking boat with a vanilla chest on its side). The real plain spruce boat stays for riding and its
 * physics. Java's boat renderer ignores the invisible flag, so the boat cannot be hidden; instead an item display riding
 * the boat draws the longship (tools/gen_longship.py), whose hull, rails and inner planks wrap the boat so no spruce
 * shows. Old Longships, still chest boats, are turned into plain ones as they load ({@link #convertOld}).
 *
 * <p>The display is a passenger of the boat on the client only (Polymer), so the rider's own game carries it with the
 * boat every frame and it never takes a seat on the server. The client seats it like any passenger: in the middle when
 * it is alone (a plain boat's single seat), 0.6 back once anyone is aboard, at the boat's ride height. Its transformation takes that back off and
 * turns the ship with the boat's yaw each tick. Nothing is saved: a display is made when the boat loads and destroyed when
 * it unloads, is packed up or is gone, so none pile up. Bedrock players never get it (Geyser cannot draw an item display
 * on 26.3) and see the plain spruce boat, named Longship.
 */
public final class LongshipLook {
    /** The client item naming the ship model (examples/assets/kingdoms/items/skarn_longship_hull.json). */
    static final Identifier MODEL = Identifier.fromNamespaceAndPath("kingdoms", "skarn_longship_hull");
    /** One model unit is an eighth of a block: the model is drawn twice its item size. */
    static final float SCALE = 2f;
    /** Where the client seats a passenger along the boat, alone (a plain boat's single offset) and behind a rider. */
    public static final float ALONE = 0f, BEHIND = -0.6f;

    private static final Map<UUID, Look> LOOKS = new HashMap<>();
    /** Old chest boat Longships seen loading, turned into plain ones at the end of the tick (not inside the load). */
    private static final java.util.List<net.minecraft.world.entity.vehicle.boat.AbstractChestBoat> OLD = new java.util.ArrayList<>();
    /** Displays made and not yet destroyed, per boat: never more than one (tests check). */
    private static final Map<UUID, Integer> LIVE = new HashMap<>();

    private LongshipLook() {}

    static void register() {
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> loaded(entity));
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> unloaded(entity));
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(server -> convertOld());
        LongshipHold.register();
    }

    /** Turns the old chest boat Longships seen loading this tick into plain ones. Public for tests. */
    public static void convertOld() {
        if (OLD.isEmpty()) return;
        var old = new java.util.ArrayList<>(OLD);
        OLD.clear();
        for (var boat : old) Longships.convert(boat);
    }

    /** A Longship came into the world (placed, or its chunk loaded): it gets its one display. Public for tests. */
    public static void loaded(Entity entity) {
        if (Longships.isOld(entity) && !entity.isRemoved()) {
            OLD.add((net.minecraft.world.entity.vehicle.boat.AbstractChestBoat) entity);
            return;
        }
        if (!(entity instanceof AbstractBoat boat) || !Longships.is(boat) || boat.isRemoved()) return;
        Look old = LOOKS.remove(boat.getUUID());
        if (old != null) old.destroy();
        LOOKS.put(boat.getUUID(), new Look(boat));
    }

    /** A Longship left the world (packed, gone, or its chunk unloaded): its display goes. Public for tests. */
    public static void unloaded(Entity entity) {
        Look look = LOOKS.remove(entity.getUUID());
        if (look != null) look.destroy();
        // a Longship destroyed (not unloaded) with unclaimed old cargo drops it there
        var reason = entity.getRemovalReason();
        if (reason != null && reason.shouldDestroy() && Longships.is(entity) && !Longships.isOld(entity)) LongshipHold.drop(entity);
    }

    /** The Longship's icon as an item, for the hold's Pack up button. */
    static ItemStack iconStack() {
        var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(Identifier.parse(Longships.ITEM)).orElse(null);
        return item == null ? new ItemStack(Items.OAK_BOAT) : new ItemStack(item);
    }

    /** The display drawn for this boat, or null. For tests. */
    public static ItemDisplayElement displayOf(Entity boat) {
        Look look = LOOKS.get(boat.getUUID());
        return look == null ? null : look.element;
    }

    /** How many displays exist for this boat now (made and not destroyed). For tests. */
    public static int liveFor(Entity boat) {
        return LIVE.getOrDefault(boat.getUUID(), 0);
    }

    /** The item the display shows: a plain item carrying the ship model, so no client needs anything but the pack. */
    static ItemStack hullStack() {
        ItemStack stack = new ItemStack(Items.PAPER);
        stack.set(DataComponents.ITEM_MODEL, MODEL);
        return stack;
    }

    /**
     * The display's transformation for this boat now. The model's boat origin (model x 8, y 0, z 8) is put on the boat's
     * own position: undo the seat the client gives the display ({@code seat} blocks along the boat, at {@code ride} up),
     * lift by half the scaled model, turn by 180 minus the yaw (the model's bow faces north, the boat's front), and scale.
     */
    public static Matrix4f transform(float yaw, float seat, float ride) {
        double r = Math.toRadians(yaw);
        float fx = (float) -Math.sin(r), fz = (float) Math.cos(r);
        return new Matrix4f().translate(-seat * fx, SCALE / 2f - ride, -seat * fz)
                .rotateY((float) Math.toRadians(180 - yaw)).scale(SCALE);
    }

    /** Where the client seats the display along the boat: alone at the single offset, else behind the riders. */
    static float seat(AbstractBoat boat) {
        return boat.getPassengers().isEmpty() ? ALONE : BEHIND;
    }

    static float ride(AbstractBoat boat) {
        return (float) boat.getDimensions(boat.getPose()).attachments()
                .get(net.minecraft.world.entity.EntityAttachment.PASSENGER, 0, 0f).y;
    }

    private static final class Look extends ElementHolder {
        final AbstractBoat boat;
        final ItemDisplayElement element;

        Look(AbstractBoat boat) {
            this.boat = boat;
            element = new ItemDisplayElement(hullStack());
            element.setItemDisplayContext(ItemDisplayContext.NONE);
            element.setInterpolationDuration(2);
            element.setTeleportDuration(3);
            // before the client seats it, it stands at its own position: put that at the seat height too
            element.setOffset(new net.minecraft.world.phys.Vec3(0, ride(boat), 0));
            element.setTransformation(transform(boat.getYRot(), seat(boat), ride(boat)));
            addPassengerElement(element);
            EntityAttachment.ofTicking(this, boat);
            LIVE.merge(boat.getUUID(), 1, Integer::sum);
        }

        @Override
        public void destroy() {
            if (LIVE.computeIfPresent(boat.getUUID(), (k, n) -> n > 1 ? n - 1 : null) == null) LIVE.remove(boat.getUUID());
            super.destroy();
        }

        @Override
        protected void onTick() {
            if (!boat.isRemoved()) {
                element.setTransformation(transform(boat.getYRot(), seat(boat), ride(boat)));
                element.startInterpolationIfDirty();
            }
            super.onTick();
        }

        @Override
        protected void startWatchingExtraPackets(ServerGamePacketListenerImpl connection, Consumer<Packet<ClientGamePacketListener>> out) {
            out.accept(new ClientboundSetPassengersPacket(boat));
        }

        @Override
        public boolean startWatching(ServerGamePacketListenerImpl connection) {
            // Geyser cannot translate Polymer's item_display on 26.3, so Bedrock players never get one
            if (foundry.core.Floodgate.isBedrock(connection.getPlayer().getUUID())) return false;
            return super.startWatching(connection);
        }
    }
}
