package foundry.mc;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * The Juggernaut fights on foot (owner, 2026-11-21: "The juggernaut as it sounds should be fighting not running").
 * Charter's Juggernaut mode puts the scoreboard tag {@link #TAG} on the player who holds the title and refuses their
 * glide itself. Foundry only reads the tag (no dependency on Charter) and shuts the rest of the wings while it is on: no
 * wing dash or double jump (DoubleJump.tick), no wingbeat and no arming (FairyFlight.tick), and no glide the server would
 * open ({@link FairyFlight#mayOpen}). Since review S1 (2026-11-21) no Merfolk swim dash (SwimDash.dash), no Oathblade
 * Quickdraw (Quickdraw.onFoot and strike: the dash is the cut) and no Thornglaive or Lunge push (MeleeEnchants.push; the
 * swing still lands). Goblin scrabble and the Snaghook are untouched.
 */
public final class Juggernaut {
    public static final String TAG = "charter.juggernaut";
    /** One action bar line at most this often while a Juggernaut presses jump in the air. */
    private static final int TELL_EVERY = 60;
    private static final Map<UUID, Long> TOLD_AT = new HashMap<>();

    private Juggernaut() {}

    /** True while this player holds the Juggernaut title, so their wings stay shut. */
    public static boolean grounded(ServerPlayer player) {
        return player.entityTags().contains(TAG);
    }

    /** A short action bar line when a Juggernaut tries their wings, at most every few seconds. */
    static void tell(ServerPlayer player, long now) {
        Long at = TOLD_AT.get(player.getUUID());
        if (at != null && now - at < TELL_EVERY && now >= at) return;
        TOLD_AT.put(player.getUUID(), now);
        player.sendSystemMessage(Component.literal("Juggernauts fight on foot"), true);
    }

    static void forget(UUID player) {
        TOLD_AT.remove(player);
    }

    static void clear() {
        TOLD_AT.clear();
    }
}
