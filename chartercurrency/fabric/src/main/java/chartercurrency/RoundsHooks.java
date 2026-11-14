package chartercurrency;

import net.minecraft.world.level.Level;

/** What the round mixins ask; public because the mixins live in another package. */
public final class RoundsHooks {

    private RoundsHooks() {
    }

    /** 2 while Scholar's Round runs outside a dungeon, else 1. */
    public static int xpScale(Level level) {
        return ServerRounds.xpScale(level);
    }
}
