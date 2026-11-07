package charter.mc.justice;

import charter.contract.actions.AdminBuilder;
import charter.engine.Actor;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Builder for a set time. LuckPerms holds the group and takes it away by itself, but it leaves the game mode alone, so
 * a player would stay in creative after it ended. This puts them back, at once if they are online or when they next join.
 */
public final class BuilderTime {
    private static final long WARN_MILLIS = 60_000L;
    private static final String GROUP = "builder";

    /** Who has had the one minute warning; forgotten on a restart, which costs one extra line at most. */
    private static final Set<UUID> WARNED = new HashSet<>();

    private BuilderTime() {
    }

    /** Gives the group for {@code minutes}, replacing any time they had left. Zero ends it now. */
    public static void set(String operator, PlayerId target, int minutes) {
        CharterRuntime rt = CharterServer.runtime();
        MinecraftServer server = CharterServer.server();
        console(server, "lp user " + target.value() + " parent removetemp " + GROUP);
        if (minutes > 0) console(server, "lp user " + target.value() + " parent addtemp " + GROUP + " " + minutes + "m");
        rt.engine.run(new Actor.Admin(operator), new AdminBuilder(target, minutes));
        WARNED.remove(target.value());
        ServerPlayer online = server.getPlayerList().getPlayer(target.value());
        if (online != null && minutes > 0) tell(online, Text.get("admin.builder.given", "minutes", minutes));
        if (online != null && minutes == 0) finish(online);
    }

    private static void console(MinecraftServer server, String command) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
    }

    private static void tell(ServerPlayer player, String text) {
        player.sendSystemMessage(Component.literal(text).withStyle(ChatFormatting.AQUA));
    }

    /** The server tick calls this for everyone, so someone offline at the end is dealt with when they join. */
    public static void enforce(ServerPlayer player) {
        if (!CharterServer.running()) return;
        CharterRuntime rt = CharterServer.runtime();
        PlayerId id = new PlayerId(player.getUUID());
        long until = rt.state.knownPlayer(id).map(r -> r.builderUntil).orElse(0L);
        if (until == 0) return;
        long left = until - rt.clock.now();
        if (left > 0) {
            if (left <= WARN_MILLIS && WARNED.add(player.getUUID())) tell(player, Text.get("admin.builder.warn"));
            return;
        }
        rt.engine.run(new Actor.Admin("builder timer"), new AdminBuilder(id, 0));
        finish(player);
    }

    private static void finish(ServerPlayer player) {
        WARNED.remove(player.getUUID());
        if (player.gameMode() != GameType.SURVIVAL) player.setGameMode(GameType.SURVIVAL);
        tell(player, Text.get("admin.builder.over"));
    }
}
