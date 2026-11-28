package charter.gametest;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import charter.mc.cmd.CharterCommands;
import charter.mc.cmd.Tokens;
import net.fabricmc.fabric.impl.networking.server.ServerNetworkingImpl;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;

/**
 * Logs out the mock players a gametest made once that test is over, passed or failed.
 *
 * <p>Vanilla {@code GameTestHelper.makeMockServerPlayerInLevel} logs a mock in through {@code placeNewPlayer} and never
 * logs it out. In one gametest server running every Charter test, the mocks piled up (935 online in one crash report):
 * each new one was announced to every old one, each kept its advancement listeners, and their embedded connections
 * held every queued packet, until the heap ran out. Taking them off the player list is not enough on its own: Fabric's
 * networking registry and the book's link tokens also hold each player, so both are let go too (found by tracing a heap
 * dump back from a leaked mock). {@code GameTestHelperMockMixin} records each mock against its test
 * here and {@code GameTestInfoFinishMixin} calls {@link #release} when the test finishes.
 */
public final class MockPlayers {
    private static final Map<GameTestInfo, List<ServerPlayer>> BY_TEST = new IdentityHashMap<>();

    private MockPlayers() {}

    /** Remembers a mock made for this test. */
    public static synchronized void track(GameTestInfo test, ServerPlayer player) {
        BY_TEST.computeIfAbsent(test, t -> new ArrayList<>()).add(player);
    }

    /** Logs out every mock this test made that is still online. A mock the test already logged out is left alone. */
    public static void release(GameTestInfo test) {
        List<ServerPlayer> players;
        synchronized (MockPlayers.class) {
            players = BY_TEST.remove(test);
        }
        if (players == null) return;
        for (ServerPlayer player : players) {
            PlayerList list = player.level().getServer().getPlayerList();
            if (list.getPlayer(player.getUUID()) == player) list.remove(player);
            // A real logout also ends the Fabric networking session in onDisconnect; PlayerList.remove does not, and the
            // global receiver registry would keep the addon, its listener and so the player. No disconnect event fires.
            ServerNetworkingImpl.getAddon(player.connection).endSession();
            forget(CharterCommands.tokens(), player.getUUID());
            forget(CharterCommands.forms(), player.getUUID());
        }
    }

    /**
     * Uses up a mock's book link and form tokens. A token lives 15 minutes, longer than the whole suite, and the page
     * it runs holds the player, so a logged out mock would otherwise stay in the heap with everything it owns.
     */
    private static void forget(Tokens<?> tokens, UUID player) {
        for (String token : tokens.issuedTo(player)) tokens.take(token, player, 0L);
    }
}
