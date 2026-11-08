package charter.mc.cmd;

import charter.mc.NewcomerShield;
import charter.mc.Text;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * {@code /charter admin shield <player> give|take}: an operator gives anyone the newcomer shield (a ribbon with no
 * time limit, owner 2026-11-08) or takes it back. The player must be online.
 */
public final class ShieldCommands {

    private ShieldCommands() {
    }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) ->
                dispatcher.register(Commands.literal("charter").then(Commands.literal("admin")
                        .requires(charter.mc.CharterPerms::admin)
                        .then(Commands.literal("shield")
                                .then(Commands.argument("player", EntityArgument.player())
                                        .then(Commands.literal("give").executes(c -> {
                                            ServerPlayer p = EntityArgument.getPlayer(c, "player");
                                            NewcomerShield.grant(p);
                                            c.getSource().sendSuccess(() -> Component.literal(
                                                    Text.get("shield.cmd.given", "player", p.getName().getString())), true);
                                            return 1;
                                        }))
                                        .then(Commands.literal("take").executes(c -> {
                                            ServerPlayer p = EntityArgument.getPlayer(c, "player");
                                            NewcomerShield.revoke(p);
                                            c.getSource().sendSuccess(() -> Component.literal(
                                                    Text.get("shield.cmd.taken", "player", p.getName().getString())), true);
                                            return 1;
                                        })))))));
    }
}
