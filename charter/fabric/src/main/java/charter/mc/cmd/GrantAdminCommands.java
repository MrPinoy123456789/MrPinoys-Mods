package charter.mc.cmd;

import charter.grant.Grant;
import charter.grant.Holder;
import charter.grant.PersonalGrants;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Describe;
import charter.mc.Text;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;

import java.util.List;

/**
 * A one-time staff clean-up (owner, 2026-11-11), for grants left over from before personal grants ended with
 * membership:
 *
 * <pre>
 *   /charter admin grants orphans          list every live grant whose named holder is no longer in its kingdom
 *   /charter admin grants orphans clear    revoke them, with a Revoked each
 * </pre>
 *
 * The result is the number found (or revoked), so 0 means there was nothing to do.
 */
public final class GrantAdminCommands {

    /** Lines shown before the list is cut short. */
    static final int SHOWN = 20;

    private GrantAdminCommands() {
    }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) ->
                dispatcher.register(Commands.literal("charter").then(Commands.literal("admin")
                        .requires(charter.mc.CharterPerms::admin)
                        .then(Commands.literal("grants")
                                .then(Commands.literal("orphans")
                                        .executes(c -> orphans(c, false))
                                        .then(Commands.literal("clear").executes(c -> orphans(c, true))))))));
    }

    private static int orphans(CommandContext<CommandSourceStack> ctx, boolean clear) {
        if (!CharterServer.running()) {
            ctx.getSource().sendFailure(Chat.bad(Text.get("book.not_running")));
            return 0;
        }
        CharterRuntime rt = CharterServer.runtime();
        long now = rt.clock.now();
        List<Grant> found = PersonalGrants.orphans(rt.state, now);
        if (found.isEmpty()) {
            ctx.getSource().sendSuccess(() -> Chat.good(Text.get("admin.grants.orphans_none")), false);
            return 0;
        }
        for (int i = 0; i < Math.min(SHOWN, found.size()); i++) {
            Grant g = found.get(i);
            String holder = g.recipient instanceof Holder.OfPlayer(var p) ? rt.describe.player(p) : "?";
            String line = Text.get("admin.grants.orphan_line", "player", holder, "power", Describe.power(g.power),
                    "kingdom", rt.describe.org(g.subject));
            ctx.getSource().sendSuccess(() -> Chat.line(line), false);
        }
        int n = found.size();
        if (n > SHOWN) ctx.getSource().sendSuccess(() -> Chat.dim(Text.get("admin.grants.orphans_more", "count", n - SHOWN)), false);
        if (!clear) {
            ctx.getSource().sendSuccess(() -> Chat.good(Text.get("admin.grants.orphans_found", "count", n)), false);
            return n;
        }
        rt.engine.recordSystem(PersonalGrants.clearOrphans(rt.state, now));
        rt.save();
        ctx.getSource().sendSuccess(() -> Chat.good(Text.get("admin.grants.orphans_cleared", "count", n)), true);
        return n;
    }
}
