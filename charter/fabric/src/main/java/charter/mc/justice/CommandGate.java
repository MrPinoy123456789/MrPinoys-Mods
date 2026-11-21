package charter.mc.justice;

import charter.id.PlayerId;
import charter.mc.Text;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * The hook behind Mixin 11, {@code Commands.performCommand}. A player who is in
 * custody or held by a sentence may run {@code /charter} (the sentence pages, a
 * safe deposit) and nothing else. Operators' console and command blocks have no
 * player, so they pass.
 */
public final class CommandGate {

    private CommandGate() {
    }

    /** True if this command must not run; the player is told why. */
    public static boolean blocked(CommandSourceStack source, String command) {
        ServerPlayer player = source.getPlayer();
        if (player == null || !charter.mc.CharterServer.running()) return false;
        // Frozen by staff: chat and private messages only, so no /home, /spawn or another mod's teleport.
        if (charter.mc.moderation.Freeze.frozen(player)) {
            if (charter.mc.moderation.Freeze.mayRun(command) || charter.mc.moderation.Freeze.staffMayRun(player, command)) return false;
            charter.mc.moderation.Freeze.remind(player);
            return true;
        }
        // The Juggernaut stands and fights (owner, 2026-11-21): no /rtp, /home, /spawn or /tpa of any mod.
        if (charter.mc.season.JuggernautWorld.escape(command) && charter.mc.season.JuggernautWorld.holds(player)) {
            charter.mc.season.JuggernautWorld.stand(player);
            player.sendSystemMessage(Component.literal(Text.get("juggernaut.stand")).withStyle(ChatFormatting.RED));
            return true;
        }
        if (CommandRule.allowed(command)) return false;
        // A raider is held to /charter too, until the raid ends: no /bank, no /tpa, no /home of another mod.
        if (charter.mc.raid.RaidWorld.raiding(player)) {
            player.sendSystemMessage(Component.literal(Text.get("raid.locked.command")).withStyle(ChatFormatting.RED));
            return true;
        }
        if (!Jail.held(new PlayerId(player.getUUID()))) return false;
        player.sendSystemMessage(Component.literal(Text.get("jail.no_commands")).withStyle(ChatFormatting.RED));
        return true;
    }
}
