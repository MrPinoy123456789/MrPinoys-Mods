package charter.api;

import charter.id.PlayerId;
import charter.mc.CharterServer;
import charter.mc.CharterRuntime;
import charter.org.Organization;

import java.util.Optional;
import java.util.UUID;

/**
 * Which kingdom a player belongs to, for other mods that help or spare allies (Foundry's War Drum cheers on its own
 * kingdom only). Read it on the server thread:
 *
 * <pre>{@code
 * Optional<String> mine = CharterKingdoms.kingdomOf(player.getUUID());
 * }</pre>
 *
 * <p>The answer is the name of the top kingdom of the player's membership, the same kingdom friendly fire compares, so a
 * member of a sub group counts as their kingdom. Empty for someone in no kingdom, and while no world is running. Read
 * only: nothing here changes Charter.
 */
public final class CharterKingdoms {

    private CharterKingdoms() {
    }

    /** The name of the kingdom this player belongs to, or empty. */
    public static Optional<String> kingdomOf(UUID player) {
        if (player == null || !CharterServer.running()) return Optional.empty();
        CharterRuntime rt = CharterServer.runtime();
        return rt.state.membership(new PlayerId(player))
                .map(m -> rt.state.root(m.org()))
                .flatMap(rt.state::org)
                .map(Organization::name);
    }
}
