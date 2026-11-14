package foundry.mc;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.network.protocol.game.ClientboundPlayerAbilitiesPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.inventory.AnvilMenu;

/**
 * Shows a Java player the real cost of anvil work of 40 levels or more, in place of "Too Expensive!".
 *
 * <p>The Java client draws "Too Expensive!" itself whenever the cost is 40 or more, unless it thinks the player has
 * creative's infinite materials (26.3 AnvilScreen.renderLabels). So while a vanilla anvil is open with such a cost the
 * player can pay, the client alone is told infinite materials are on; it then shows "Enchantment Cost: N". The moment
 * the cost drops, the anvil closes or the player can no longer pay, it is told the truth again.
 *
 * <p>Only the client is told: the server's abilities never change, and every check that matters (taking the result,
 * the levels charged, a creative slot, a middle click copy) is the server's. A client left believing it for a moment
 * could only mispredict, and the server corrects it. Bedrock players are never told: Geyser draws its own anvil.
 */
public final class AnvilCostView {
    /** The vanilla cap the client still draws. */
    static final int CLIENT_CAP = 40;
    private static final Set<UUID> TOLD = new HashSet<>();

    private AnvilCostView() {
    }

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(AnvilCostView::tick);
    }

    private static void tick(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            boolean want = wants(player);
            if (want != TOLD.contains(player.getUUID())) {
                send(player, want);
                if (want) TOLD.add(player.getUUID());
                else TOLD.remove(player.getUUID());
            }
        }
        if (!TOLD.isEmpty()) TOLD.removeIf(id -> server.getPlayerList().getPlayer(id) == null);
    }

    /** Whether this player's client should be shown the real cost now. */
    public static boolean wants(ServerPlayer player) {
        if (!(player.containerMenu instanceof AnvilMenu anvil)) return false;
        if (player.hasInfiniteMaterials() || foundry.core.Floodgate.isBedrock(player.getUUID())) return false;
        int cost = anvil.getCost();
        return cost >= CLIENT_CAP && player.experienceLevel >= cost;
    }

    /** Whether this player's client is being shown it (for tests). */
    public static boolean told(ServerPlayer player) {
        return TOLD.contains(player.getUUID());
    }

    private static void send(ServerPlayer player, boolean showCost) {
        Abilities told = new Abilities();
        told.apply(player.getAbilities().pack());
        told.instabuild = showCost || player.getAbilities().instabuild;
        player.connection.send(new ClientboundPlayerAbilitiesPacket(told));
    }
}
