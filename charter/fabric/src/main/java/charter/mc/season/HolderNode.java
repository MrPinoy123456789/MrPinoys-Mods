package charter.mc.season;

import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.RaceNodes;
import charter.mc.Text;
import charter.season.Seasons;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.permission.v1.PermissionContext;
import net.fabricmc.fabric.api.permission.v1.PermissionEvents;
import net.fabricmc.fabric.api.permission.v1.PermissionNode;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The season holder's node ({@code seasonHolderNode}, by default {@code kingdoms:war_drum}, Foundry's War Drum lock),
 * answered live from {@link Seasons#holderSide}: true for the members and contracted mercenaries of a kingdom holding a
 * season outpost, and left undecided for everyone else, so a permissions mod's own grant of the node still works. It
 * is answered in {@link RaceNodes#PHASE}, ahead of the default phase, the way the race nodes are.
 *
 * <p>Players are told in one line when they gain or lose it. Charter polls once a second; the node itself is never
 * cached, so it turns the moment the flag does.
 */
public final class HolderNode {

    /** Ticks between looks for who gained or lost the node. */
    public static final int EVERY_TICKS = 20;

    /** The side each online player held the node for at the last look; a player missing here has not been looked at yet. */
    private static final Map<UUID, OrgId> HELD = new HashMap<>();
    private static int ticks;

    private HolderNode() {
    }

    public static void register() {
        PermissionEvents.ON_REQUEST.register(RaceNodes.PHASE, new PermissionEvents.OnRequest() {
            @Override
            @SuppressWarnings("unchecked")
            public <T> T handlePermissionRequest(PermissionContext context, PermissionNode<T> node) {
                if (!CharterServer.running()) return null;
                CharterRuntime rt = CharterServer.runtime();
                String want = rt.knobs.seasonHolderNode;
                if (want == null || want.isEmpty() || !want.equals(node.key().toString())) return null;
                if (!(context.get(PermissionContext.ENTITY) instanceof Player)) return null;
                return holds(rt, new PlayerId(context.uuid())) ? (T) Boolean.TRUE : null;
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (++ticks % EVERY_TICKS == 0) look(server);
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> HELD.remove(handler.player.getUUID()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> HELD.clear());
    }

    /** True when Charter grants this player the holder's node now. */
    public static boolean holds(CharterRuntime rt, PlayerId player) {
        String node = rt.knobs.seasonHolderNode;
        return node != null && !node.isEmpty() && side(rt, player) != null;
    }

    /** The side this player holds the node for: an outpost's holders, or the kingdom that won the last beef war. */
    static OrgId side(CharterRuntime rt, PlayerId player) {
        OrgId side = Seasons.holderSide(rt.state, rt.knobs, player);
        return side != null ? side : charter.season.battle.Beefs.drumSide(rt.state, player, rt.clock.now());
    }

    /** Tells each online player who gained or lost the node since the last look. Nothing is said for a first look that finds none. */
    public static void look(MinecraftServer server) {
        if (!CharterServer.running()) return;
        CharterRuntime rt = CharterServer.runtime();
        boolean on = rt.knobs.seasonHolderNode != null && !rt.knobs.seasonHolderNode.isEmpty();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            UUID uuid = player.getUUID();
            PlayerId id = new PlayerId(uuid);
            OrgId now = on ? side(rt, id) : null;
            boolean seen = HELD.containsKey(uuid);
            OrgId was = HELD.get(uuid);
            HELD.put(uuid, now);
            if (java.util.Objects.equals(was, now)) continue;
            String line = line(rt, id, was, now, seen);
            if (line != null) player.sendSystemMessage(Component.literal(line).withStyle(now != null ? ChatFormatting.GOLD : ChatFormatting.GRAY));
        }
    }

    /** The line for a change from {@code was} to {@code now}, or null when there is nothing to say. */
    static String line(CharterRuntime rt, PlayerId player, OrgId was, OrgId now, boolean seen) {
        if (now != null) {
            if (Seasons.holderSide(rt.state, rt.knobs, player) == null) return Text.get("season.node.gained_beef");
            boolean member = now.equals(Seasons.kingdomOf(rt.state, player));
            return Text.get(member ? "season.node.gained" : "season.node.gained_merc");
        }
        if (!seen || was == null) return null;
        if (was.equals(rt.state.season.drumWinner) && rt.clock.now() >= rt.state.season.drumUntil) return Text.get("season.node.lost_beef");
        if (!rt.state.season.running) return Text.get("season.node.lost_season");
        if (!was.equals(Seasons.sideOf(rt.state, player))) return Text.get("season.node.lost_side");
        // Still the holders, but a broken flag hangs grey: the drum waits for the capture to end, it is not lost.
        boolean contested = rt.state.season.standing.stream().anyMatch(s -> was.equals(s.holder) && s.turn != null);
        return Text.get(contested ? "season.node.contested" : "season.node.lost");
    }

    // ---- for the tests ----

    public static void forget(UUID player) {
        HELD.remove(player);
    }
}
