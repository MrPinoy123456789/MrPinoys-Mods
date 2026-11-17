package foundry.mc;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * The Oathblade's three hit combo (owner, 2026-11-14: "no bleed, just three hit combo with noise cues"). Each full
 * strength hit (the swing meter past 90%, vanilla's crit line) within the window of the last counts one more, up to
 * the item's steps, then starts again at 1. A weak hit, a full swing at nothing, the window running out or putting the
 * blade away breaks it; being hit does not. The count shows as a gold x2 and x3 on the action bar, gone when it breaks.
 * Judged on the server, so it is the same on Bedrock. Server thread only.
 */
public final class Combo {
    /** A full hit: the swing meter past this, as vanilla's critical hit asks. */
    static final float FULL = 0.9f;

    private record State(String contentId, int count, long last, int window, boolean shown) {}

    private static final Map<UUID, State> STATES = new HashMap<>();
    /** The swing meter as an attack began (read before vanilla resets it), with the tick it was read. */
    private static final Map<UUID, long[]> STRENGTH = new HashMap<>();
    /** Each combo holder's swing meter at the end of the last tick: a swing at the air resets it before the tick sees it. */
    private static final Map<UUID, Float> LAST_SCALE = new HashMap<>();

    private Combo() {}

    /** An attack on an entity is starting (AttackEntityCallback, before Player.attack resets the meter). */
    static void attacking(ServerPlayer player) {
        attacking(player, player.getAttackStrengthScale(0.5f));
    }

    /** As above, with the swing meter given (0 to 1); public so a test can swing at a chosen strength. */
    public static void attacking(ServerPlayer player, float scale) {
        STRENGTH.put(player.getUUID(), new long[] {Float.floatToIntBits(scale), player.level().getServer().getTickCount()});
    }

    /** True when the blow being dealt now began at full strength. A blow with no attack read this tick counts as full. */
    private static boolean fullBlow(ServerPlayer player, long now) {
        long[] read = STRENGTH.remove(player.getUUID());
        if (read == null || read[1] != now) return true;
        return Float.intBitsToFloat((int) read[0]) > FULL;
    }

    /**
     * The combo action, on a blow that landed: counts it, or breaks the combo on a weak one. Returns the count now (0
     * after a weak blow).
     */
    static int step(ServerPlayer player, String contentId, int window, int steps) {
        return step(player, contentId, window, steps, false);
    }

    /**
     * True when the blow being dealt now began at full strength, without using the reading up (Crack asks; the combo
     * step that may follow still reads it).
     */
    static boolean fullNow(ServerPlayer player) {
        long[] read = STRENGTH.get(player.getUUID());
        if (read == null || read[1] != player.level().getServer().getTickCount()) return true;
        return Float.intBitsToFloat((int) read[0]) > FULL;
    }

    /**
     * As above; with {@code hold} a combo at its top step stays there on the next full blow instead of starting again
     * (the Rune Knuckles' Build, owner 2026-11-17).
     */
    static int step(ServerPlayer player, String contentId, int window, int steps, boolean hold) {
        long now = player.level().getServer().getTickCount();
        UUID id = player.getUUID();
        State s = STATES.get(id);
        if (!fullBlow(player, now)) {
            breakOff(player);
            return 0;
        }
        boolean going = s != null && s.contentId().equals(contentId) && now - s.last() <= s.window();
        int count = going && s.count() < steps ? s.count() + 1 : going && hold ? steps : 1;
        boolean show = count >= 2;
        // a full combo is the hint learned
        if (count >= steps && contentId.startsWith("kingdoms:aurelia_oathblade")) Hints.learn(player, foundry.core.HintBook.OATHBLADE);
        STATES.put(id, new State(contentId, count, now, window, show));
        if (show) {
            player.sendSystemMessage(Component.literal("x" + count).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD), true);
        } else if (s != null && s.shown()) {
            player.sendSystemMessage(Component.empty(), true);
        }
        return count;
    }

    /** The count this player's combo with {@code contentId} stands at (0 when there is none). */
    public static int count(ServerPlayer player, String contentId) {
        State s = STATES.get(player.getUUID());
        return s != null && s.contentId().equals(contentId) ? s.count() : 0;
    }

    /** A swing at nothing: a full one breaks the combo. */
    static void swung(ServerPlayer player) {
        if (!STATES.containsKey(player.getUUID())) return;
        if (LAST_SCALE.getOrDefault(player.getUUID(), 0f) > FULL) breakOff(player);
    }

    /** True while a combo count shows on this player's action bar, so the ability line steps aside. */
    static boolean showing(UUID player) {
        State s = STATES.get(player);
        return s != null && s.shown();
    }

    private static void breakOff(ServerPlayer player) {
        State s = STATES.remove(player.getUUID());
        if (s != null && s.shown()) player.sendSystemMessage(Component.empty(), true);
    }

    static void tick(MinecraftServer server) {
        long now = server.getTickCount();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            UUID id = player.getUUID();
            State s = STATES.get(id);
            if (s == null) {
                LAST_SCALE.remove(id);
                continue;
            }
            boolean held = player.getMainHandItem().getItem() instanceof FoundryItem f && s.contentId().equals(f.contentId());
            if (!held || !player.isAlive() || now - s.last() > s.window()) {
                breakOff(player);
                LAST_SCALE.remove(id);
                continue;
            }
            LAST_SCALE.put(id, player.getAttackStrengthScale(0.5f));
        }
        STRENGTH.values().removeIf(read -> read[1] < now);
    }

    static void forget(UUID player) {
        STATES.remove(player);
        STRENGTH.remove(player);
        LAST_SCALE.remove(player);
    }

    static void clear() {
        STATES.clear();
        STRENGTH.clear();
        LAST_SCALE.clear();
    }
}
