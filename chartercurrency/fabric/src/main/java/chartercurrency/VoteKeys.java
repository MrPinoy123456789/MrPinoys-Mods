package chartercurrency;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.context.BlockPlaceContext;

/** The mixin's way in: whether a place is a Vote Key's, which is refused with a hint. */
public final class VoteKeys {

    private VoteKeys() {
    }

    public static boolean refusePlace(BlockPlaceContext context) {
        if (!Votes.isKey(context.getItemInHand())) return false;
        if (context.getPlayer() instanceof ServerPlayer sp) {
            sp.sendOverlayMessage(Component.literal("Use it on the Vote Crate at spawn").withStyle(ChatFormatting.GOLD));
        }
        return true;
    }
}
