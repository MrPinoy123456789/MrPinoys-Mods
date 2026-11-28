package charter.mc.land;

import charter.mc.CharterServer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.player.Player;

/**
 * Keep protection dropped: something holding items (a chest cart, a saddled horse, a chested donkey, an armour stand)
 * that stands on a player kingdom's land does not move off it, however it is moved: lured with a golden carrot,
 * pushed by a player, a mount or a boat, carried by water, rolled by powered rails, or through a portal. A cart or a
 * boat carrying such a thing is held the same way. One rule in place of a check on each way in. Only a member riding
 * it or leading it takes it where they like: owning it is not enough, since an outsider can lure a member's horse
 * while the member is online. {@code EntityHoldMixin} asks.
 */
public final class LandHold {

    private LandHold() {
    }

    /** Cheap first question, asked on every move: is the switch on and does this thing, or what it carries, hold items. */
    public static boolean watching(Entity entity) {
        if (entity.level().isClientSide() || !CharterServer.running() || !CharterServer.runtime().knobs.dropKeepProtection) return false;
        if (holder(entity)) return true;
        for (Entity rider : entity.getIndirectPassengers()) {
            if (holder(rider)) return true;
        }
        return false;
    }

    private static boolean holder(Entity entity) {
        return Guard.isProtectedKind(entity) && GuestActs.holdsItems(entity);
    }

    /** Whether this thing may not go through a portal here: it is watched, on dropped land, and no member moves it. */
    public static boolean heldFromPortal(Entity entity) {
        return watching(entity) && Protection.dropped(entity.level(), entity.blockPosition()) && !movedByMember(entity, entity.blockPosition());
    }

    /** Whether a move from {@code from} to where the entity now stands takes it off dropped land it may not leave. */
    public static boolean mustStay(Entity entity, BlockPos from) {
        BlockPos to = entity.blockPosition();
        if ((from.getX() >> 4) == (to.getX() >> 4) && (from.getZ() >> 4) == (to.getZ() >> 4)) return false;
        if (!Protection.dropped(entity.level(), from) || Protection.sameLand(entity.level(), from, to)) return false;
        return !movedByMember(entity, from);
    }

    /** A member rides it or leads it on a lead. */
    private static boolean movedByMember(Entity entity, BlockPos from) {
        return member(entity.getControllingPassenger(), entity, from)
                || entity instanceof Leashable leashed && member(leashed.getLeashHolder(), entity, from);
    }

    private static boolean member(Entity who, Entity entity, BlockPos from) {
        return who instanceof Player player && !Protection.outsiderOnDroppedLand(player, entity.level(), from);
    }
}
