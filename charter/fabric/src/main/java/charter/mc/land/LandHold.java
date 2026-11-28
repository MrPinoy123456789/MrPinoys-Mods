package charter.mc.land;

import charter.mc.CharterServer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;

/**
 * Keep protection dropped: something holding items (a chest cart, a saddled horse, a chested donkey, an armour stand)
 * that stands on a player kingdom's land does not move off it, however it is moved: lured with a golden carrot,
 * pushed by a player, a mount or a boat, carried by water, or rolled by powered rails. One rule in place of a check on
 * each way in. A member riding it, leading it or owning it takes it where they like. {@code EntityHoldMixin} asks.
 */
public final class LandHold {

    private LandHold() {
    }

    /** Cheap first question, asked on every move: is the switch on and does this thing hold items. */
    public static boolean watching(Entity entity) {
        return !entity.level().isClientSide() && CharterServer.running() && CharterServer.runtime().knobs.dropKeepProtection
                && Guard.isProtectedKind(entity) && GuestActs.holdsItems(entity);
    }

    /** Whether a move from {@code from} to where the entity now stands takes it off dropped land it may not leave. */
    public static boolean mustStay(Entity entity, BlockPos from) {
        BlockPos to = entity.blockPosition();
        if ((from.getX() >> 4) == (to.getX() >> 4) && (from.getZ() >> 4) == (to.getZ() >> 4)) return false;
        if (!Protection.dropped(entity.level(), from) || Protection.sameLand(entity.level(), from, to)) return false;
        return !(member(entity.getControllingPassenger(), entity, from)
                || entity instanceof Leashable leashed && member(leashed.getLeashHolder(), entity, from)
                || entity instanceof OwnableEntity pet && member(pet.getOwner(), entity, from));
    }

    private static boolean member(Entity who, Entity entity, BlockPos from) {
        return who instanceof Player player && !Protection.outsiderOnDroppedLand(player, entity.level(), from);
    }
}
