package foundry.mc;

import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.EntityAttachment;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.util.Brightness;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.joml.Matrix4f;

/**
 * Item displays riding a mob, for a look no vanilla mob has (the Nether Warden's antlers, ribs, banner and pauldrons;
 * a Zombie Fairy's wings). Polymer attaches the holder to the mob, so it appears, moves and goes away with it; each
 * piece is turned with the mob's body (or head) every tick, the way WornDisplays turns a player's trinkets.
 *
 * <p>Units: a piece's transform is built in the mob's own model pixels ({@code bbHeight / modelHeight} blocks each, so
 * a scaled mob scales its pieces too), with +x to the mob's right, +y up and +z behind it, and the piece model's centre
 * (8, 8, 8) on its anchor. Java only: Geyser cannot draw item displays (it throws per packet on 26.3), so a Bedrock
 * viewer is never sent one and sees the bare mob.
 */
public final class MobRig {
    private MobRig() {}

    /**
     * One piece: what it shows (a stack, or the id of an item definition in Foundry's pack, made into a vanilla paper
     * naming that model when the rig is built), its anchor in model pixels, whether it turns with the head, its scale,
     * and whether it glows.
     */
    public record Piece(ItemStack stack, String model, float x, float y, float z, boolean head, float scale, boolean glow) {
        public Piece(ItemStack stack, float x, float y, float z, boolean head, float scale, boolean glow) {
            this(stack, null, x, y, z, head, scale, glow);
        }

        /** A piece drawn from an item definition in Foundry's pack. Safe in a static field: no stack is made until a rig is. */
        public static Piece model(String model, float x, float y, float z, boolean head, float scale, boolean glow) {
            return new Piece(null, model, x, y, z, head, scale, glow);
        }

        ItemStack shown() {
            if (stack != null) return stack;
            ItemStack s = new ItemStack(Items.PAPER);
            s.set(DataComponents.ITEM_MODEL, Identifier.parse(model));
            return s;
        }
    }

    /** A rig on one mob. */
    public static final class Rig extends ElementHolder {
        final Mob mob;
        final float modelHeight;
        final List<Piece> pieces;
        final List<ItemDisplayElement> elements = new ArrayList<>();
        EntityAttachment attachment;

        Rig(Mob mob, float modelHeight, List<Piece> pieces) {
            this.mob = mob;
            this.modelHeight = modelHeight;
            this.pieces = pieces;
            for (Piece p : pieces) {
                ItemDisplayElement e = new ItemDisplayElement(p.shown());
                e.setItemDisplayContext(ItemDisplayContext.FIXED);
                e.setInterpolationDuration(3);
                e.setTeleportDuration(3);
                if (p.glow()) e.setBrightness(new Brightness(15, 15));
                elements.add(e);
                place(e, p);
                addPassengerElement(e);
            }
        }

        public int size() {
            return elements.size();
        }

        @Override
        protected void onTick() {
            if (!mob.isRemoved()) for (int i = 0; i < elements.size(); i++) place(elements.get(i), pieces.get(i));
            super.onTick();
        }

        void place(ItemDisplayElement e, Piece p) {
            double top = mob.getBbHeight();
            if (e.getOffset().y != top) e.setOffset(new net.minecraft.world.phys.Vec3(0, top, 0));
            e.setTransformation(transform(mob, modelHeight, p));
            e.startInterpolationIfDirty();
        }

        @Override
        protected void startWatchingExtraPackets(ServerGamePacketListenerImpl connection, Consumer<Packet<ClientGamePacketListener>> out) {
            out.accept(new ClientboundSetPassengersPacket(mob));
        }

        @Override
        public boolean startWatching(ServerGamePacketListenerImpl connection) {
            if (foundry.core.Floodgate.isBedrock(connection.getPlayer().getUUID())) return false;
            return super.startWatching(connection);
        }
    }

    /** Builds and attaches a rig; it goes away by itself when the mob is removed. */
    public static Rig attach(Mob mob, float modelHeight, List<Piece> pieces) {
        Rig rig = new Rig(mob, modelHeight, pieces);
        rig.attachment = EntityAttachment.ofTicking(rig, mob);
        return rig;
    }

    /** Takes a rig off now. */
    public static void detach(Rig rig) {
        if (rig == null) return;
        if (rig.attachment != null) rig.attachment.destroy();
        else rig.destroy();
    }

    /** A piece's transformation from the mob's pose right now. */
    public static Matrix4f transform(Mob mob, float modelHeight, Piece p) {
        float px = mob.getBbHeight() / modelHeight;
        float body = mob.yBodyRot;
        Matrix4f m = new Matrix4f();
        // a riding display starts at the top of the mob
        m.translate(0, -mob.getBbHeight(), 0);
        m.rotateY((float) Math.toRadians(180f - body));
        m.scale(px);
        if (p.head()) {
            // the head turns about the neck, 24 pixels up on every humanoid
            m.translate(0, 24, 0);
            m.rotateY((float) Math.toRadians(body - mob.getYHeadRot()));
            m.rotateX((float) Math.toRadians(-mob.getXRot()));
            m.translate(p.x(), p.y() - 24, p.z());
        } else {
            m.translate(p.x(), p.y(), p.z());
        }
        // a model is one block (16 of its units) across: one of its units is one model pixel at scale 16
        m.scale(mob.isInvisible() || mob.isDeadOrDying() ? 0f : 16f * p.scale());
        return m;
    }
}
