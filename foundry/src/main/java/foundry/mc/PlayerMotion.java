package foundry.mc;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * A player's real motion, for a push that builds on it (a wingbeat, the takeoff leap, a wing dash or hop).
 *
 * <p>The server never moves a player itself: their client does, and the server's own copy of their motion
 * ({@code getDeltaMovement}) is only what the server last set (a knockback, a wingbeat), shrinking a little each tick.
 * Building a push on it threw away how fast the player was really going: a Fairy diving at 2.5 blocks a tick who beat
 * their wings was set to about 0.3, "flying and then it abruptly stopped" (2026-11-12). The motion their client last
 * reported ({@code getKnownMovement}, a block a tick) is what they are doing.
 */
public final class PlayerMotion {
    private PlayerMotion() {}

    public static Vec3 of(ServerPlayer player) {
        return player.getKnownMovement();
    }
}
