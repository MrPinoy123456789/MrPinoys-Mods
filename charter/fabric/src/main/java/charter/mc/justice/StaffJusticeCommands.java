package charter.mc.justice;

import charter.contract.Term;
import charter.contract.actions.AdminFree;
import charter.contract.actions.AdminImprison;
import charter.engine.Actor;
import charter.engine.Outcome;
import charter.engine.Reason;
import charter.land.Core;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.cmd.Args;
import charter.mc.cmd.Resolve;
import charter.org.Organization;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Optional;

/**
 * Staff set and clear prisoner and bonded status (owner, 2026-11-12; the words are the war rules' decision of
 * 2026-11-10: prisoner and bonded, never "slave"). Each one goes to the siege log.
 *
 * <pre>
 *   /charter admin justice prisoner &lt;player&gt; "&lt;kingdom&gt;" "&lt;cell&gt;" &lt;time&gt;   confine in one of the kingdom's cells
 *   /charter admin justice bond &lt;player&gt; "&lt;kingdom&gt;" &lt;time&gt;              bond to the kingdom's keep (needs labourTerms)
 *   /charter admin justice free &lt;player&gt;                                  end every sentence and any arrest
 * </pre>
 *
 * Time is 30m, 2h, 1d or 1h30m; the usual caps apply, the kingdom's cooldown and the weekly total do not.
 */
public final class StaffJusticeCommands {

    private StaffJusticeCommands() {
    }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) ->
                dispatcher.register(Commands.literal("charter").then(Commands.literal("admin")
                        .requires(charter.mc.CharterPerms::admin)
                        .then(Commands.literal("justice")
                                .then(Commands.literal("prisoner").then(player().then(kingdom()
                                        .then(Commands.argument("cell", StringArgumentType.string())
                                                .then(Commands.argument("time", StringArgumentType.word()).executes(c -> hold(c, true)))))))
                                .then(Commands.literal("bond").then(player().then(kingdom()
                                        .then(Commands.argument("time", StringArgumentType.word()).executes(c -> hold(c, false))))))
                                .then(Commands.literal("free").then(player().executes(StaffJusticeCommands::free)))))));
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> player() {
        return Commands.argument("player", StringArgumentType.string())
                .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(), b));
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> kingdom() {
        return Commands.argument("kingdom", StringArgumentType.string()).suggests(Resolve::factions);
    }

    private static int fail(CommandContext<CommandSourceStack> ctx, String text) {
        ctx.getSource().sendFailure(Component.literal(text).withStyle(ChatFormatting.RED));
        return 0;
    }

    private static int hold(CommandContext<CommandSourceStack> ctx, boolean confine) {
        if (!CharterServer.running()) return 0;
        CharterRuntime rt = CharterServer.runtime();
        var who = Resolve.player(ctx, rt);
        if (who.isEmpty()) return fail(ctx, Text.get("land.admin.no_player", "name", StringArgumentType.getString(ctx, "player")));
        String kingdomName = StringArgumentType.getString(ctx, "kingdom");
        Optional<Organization> kingdom = Resolve.faction(rt, kingdomName).filter(Organization::isTopLevel);
        if (kingdom.isEmpty()) return fail(ctx, Text.get("land.admin.no_faction", "name", kingdomName));
        long millis = Args.duration(StringArgumentType.getString(ctx, "time"));
        if (millis <= 0) return fail(ctx, Text.get("admin.bad_duration"));
        Core keep = rt.state.coresOf(kingdom.get().id).stream().filter(Core::isKeep).findFirst().orElse(null);
        if (keep == null) return fail(ctx, Text.get("admin.justice.no_keep", "kingdom", kingdom.get().name()));
        Term term;
        String place;
        if (confine) {
            String cellName = StringArgumentType.getString(ctx, "cell");
            CellBook.Cell cell = Cells.book().all().stream()
                    .filter(c -> c.name.equalsIgnoreCase(cellName) && rt.state.core(c.keep).map(k -> rt.state.root(k.owner).equals(kingdom.get().id)).orElse(false))
                    .findFirst().orElse(null);
            if (cell == null) return fail(ctx, Text.get("admin.justice.no_cell", "cell", cellName, "kingdom", kingdom.get().name()));
            term = new Term.Confinement(millis, cell.keep, cell.name);
            place = cell.name;
        } else {
            term = new Term.Tether(millis, keep.id);
            place = rt.describe.core(keep.id);
        }
        Outcome outcome = rt.engine.run(new Actor.Admin(ctx.getSource().getTextName()),
                new AdminImprison(who.get().id(), kingdom.get().id, List.of(term)));
        if (outcome instanceof Outcome.Refused(Reason reason)) return fail(ctx, charter.mc.cmd.Chat.reason(reason));
        rt.siegeLog.admin(rt.clock.now(), ctx.getSource().getTextName(), ctx.getInput());
        String line = Text.get(confine ? "admin.justice.prisoner_done" : "admin.justice.bond_done", "player", who.get().name(),
                "kingdom", kingdom.get().name(), "place", place, "time", charter.mc.cmd.Chat.duration(millis));
        ctx.getSource().sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int free(CommandContext<CommandSourceStack> ctx) {
        if (!CharterServer.running()) return 0;
        CharterRuntime rt = CharterServer.runtime();
        var who = Resolve.player(ctx, rt);
        if (who.isEmpty()) return fail(ctx, Text.get("land.admin.no_player", "name", StringArgumentType.getString(ctx, "player")));
        // A staff free always ends at the hub (owner, 2026-11-15: "have the pardon take him to ./hub"), held or not, so a
        // player left in a sealed cell (a false escape, a sentence that ended) is always got out.
        Outcome outcome = rt.engine.run(new Actor.Admin(ctx.getSource().getTextName()), new AdminFree(who.get().id()));
        boolean wasHeld = outcome.done();
        net.minecraft.server.level.ServerPlayer online = ctx.getSource().getServer().getPlayerList().getPlayer(who.get().id().value());
        String name = who.get().name();
        if (online == null) {
            if (!wasHeld) return fail(ctx, Text.get("admin.justice.free_offline_none", "player", name));
            rt.siegeLog.admin(rt.clock.now(), ctx.getSource().getTextName(), ctx.getInput());
            return ok(ctx, Text.get("admin.justice.freed_offline", "player", name));
        }
        String refused = charter.mc.cmd.Teleports.sendToHub(online);
        rt.siegeLog.admin(rt.clock.now(), ctx.getSource().getTextName(), ctx.getInput());
        if (refused != null) {
            return ok(ctx, Text.get(wasHeld ? "admin.justice.freed_not_moved" : "admin.justice.not_held_not_moved", "player", name, "why", refused));
        }
        return ok(ctx, Text.get(wasHeld ? "admin.justice.freed" : "admin.justice.not_held_hub", "player", name));
    }

    private static int ok(CommandContext<CommandSourceStack> ctx, String line) {
        ctx.getSource().sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }
}
