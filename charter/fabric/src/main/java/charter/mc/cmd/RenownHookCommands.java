package charter.mc.cmd;

import charter.engine.Reason;
import charter.land.LandGraph;
import charter.land.RenownLand;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.org.Organization;
import charter.siege.WarImmunity;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;

import java.util.Optional;

/**
 * The hooks Charter Currency's Renown catalogue runs from the console (owner's catalogue, 2026-11-11):
 *
 * <pre>
 *   /charter admin immunity grant "&lt;kingdom&gt;" [hours]   starts war immunity (hours default immunityHours)
 *   /charter admin immunity check "&lt;kingdom&gt;"           1 if it could start now; changes nothing
 *   /charter admin immunity status "&lt;kingdom&gt;"          the end and the rest, for staff
 *   /charter admin land bonus "&lt;kingdom&gt;" &lt;claims&gt;      adds bought claims, at most renownLandMaxClaims in all
 *   /charter admin renown immunity check|grant "&lt;kingdom&gt;" [buyer]          what Currency sends
 *   /charter admin renown land check|grant "&lt;kingdom&gt;" &lt;step&gt; [buyer]     step is the buy number, 1 to 4
 * </pre>
 *
 * Every refusal is a {@code sendFailure} and a 0 with nothing changed. Currency spends the Renown first, refunds on
 * a 0 and shows the failure line to the Lord word for word, so the line is short and player facing.
 * {@code <kingdom>} is the org id ({@code org:<uuid>}, so quoted) or the kingdom's quoted name.
 */
public final class RenownHookCommands {

    private RenownHookCommands() {
    }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) ->
                dispatcher.register(Commands.literal("charter").then(Commands.literal("admin")
                        .requires(charter.mc.CharterPerms::admin)
                        .then(Commands.literal("immunity")
                                .then(Commands.literal("grant").then(kingdomArg()
                                        .executes(c -> immunity(c, true, 0))
                                        .then(Commands.argument("hours", IntegerArgumentType.integer(1, 24 * 14))
                                                .executes(c -> immunity(c, true, IntegerArgumentType.getInteger(c, "hours"))))))
                                .then(Commands.literal("check").then(kingdomArg().executes(c -> immunity(c, false, 0))))
                                .then(Commands.literal("status").then(kingdomArg().executes(RenownHookCommands::status))))
                        .then(Commands.literal("land")
                                .then(Commands.literal("bonus").then(kingdomArg()
                                        .then(Commands.argument("claims", IntegerArgumentType.integer(1, 10_000))
                                                .executes(RenownHookCommands::land)))))
                        // The same hooks in the form Currency's catalogue sends (agreed 2026-11-11). The buyer is
                        // accepted and not used: Currency shows the buyer the failure line itself.
                        .then(Commands.literal("renown")
                                .then(Commands.literal("immunity")
                                        .then(Commands.literal("check").then(withBuyer(kingdomArg(), c -> immunity(c, false, 0))))
                                        .then(Commands.literal("grant").then(withBuyer(kingdomArg(), c -> immunity(c, true, 0)))))
                                .then(Commands.literal("land")
                                        .then(Commands.literal("check").then(kingdomArg().then(withBuyer(stepArg(), c -> landStep(c, false)))))
                                        .then(Commands.literal("grant").then(kingdomArg().then(withBuyer(stepArg(), c -> landStep(c, true))))))))));
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, Integer> stepArg() {
        return Commands.argument("step", IntegerArgumentType.integer(1, 100));
    }

    /** Runs with or without a trailing buyer name; a word takes Floodgate's "." names. */
    private static <T> com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, T> withBuyer(
            com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, T> node, com.mojang.brigadier.Command<CommandSourceStack> run) {
        return node.executes(run).then(Commands.argument("buyer", StringArgumentType.word()).executes(run));
    }

    private static int landStep(CommandContext<CommandSourceStack> ctx, boolean grant) {
        CharterRuntime rt = CharterServer.runtime();
        Optional<Organization> found = kingdom(ctx, rt);
        if (found.isEmpty()) return 0;
        Organization org = found.get();
        int step = IntegerArgumentType.getInteger(ctx, "step");
        Reason problem = RenownLand.stepProblem(rt.state, rt.knobs, org.id, step);
        if (problem != null) return refuse(ctx, problem.text());
        int claims = Math.max(1, rt.knobs.renownLandClaimsPerStep);
        if (!grant) {
            ctx.getSource().sendSuccess(() -> Chat.good(Text.get("renown.land.can", "name", org.name(), "claims", claims)), false);
            return 1;
        }
        RenownLand.grant(rt.state, org.id, claims);
        rt.save();
        int cap = new LandGraph(rt.state, rt.knobs).landCap(org.id, rt.clock.now());
        ctx.getSource().sendSuccess(() -> Chat.good(Text.get("renown.land.granted", "name", org.name(), "claims", claims, "cap", cap)), true);
        return 1;
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> kingdomArg() {
        return Commands.argument("kingdom", StringArgumentType.string()).suggests(Resolve::factions);
    }

    private static int immunity(CommandContext<CommandSourceStack> ctx, boolean grant, int hours) {
        CharterRuntime rt = CharterServer.runtime();
        Optional<Organization> found = kingdom(ctx, rt);
        if (found.isEmpty()) return 0;
        Organization org = found.get();
        long now = rt.clock.now();
        Reason problem = WarImmunity.buyProblem(rt.state, rt.knobs, now, org.id);
        if (problem != null) return refuse(ctx, problem.text());
        if (!grant) {
            ctx.getSource().sendSuccess(() -> Chat.good(Text.get("renown.immunity.can", "name", org.name())), false);
            return 1;
        }
        int h = hours > 0 ? hours : rt.knobs.immunityHours;
        WarImmunity.start(rt.state, now, org.id, h);
        rt.save();
        ctx.getSource().sendSuccess(() -> Chat.good(Text.get("renown.immunity.started", "name", org.name(), "hours", h)), true);
        return 1;
    }

    private static int status(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = CharterServer.runtime();
        Optional<Organization> found = kingdom(ctx, rt);
        if (found.isEmpty()) return 0;
        Organization org = found.get();
        long now = rt.clock.now();
        String line;
        if (now < org.immuneUntil) {
            line = Text.get("renown.immunity.status_on", "name", org.name(), "left", WarImmunity.left(org.immuneUntil - now));
        } else if (now < WarImmunity.cooldownEnds(org, rt.knobs)) {
            line = Text.get("renown.immunity.status_rest", "name", org.name(), "left", WarImmunity.left(WarImmunity.cooldownEnds(org, rt.knobs) - now));
        } else {
            line = Text.get("renown.immunity.status_off", "name", org.name());
        }
        ctx.getSource().sendSuccess(() -> Chat.good(line), false);
        return 1;
    }

    private static int land(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = CharterServer.runtime();
        Optional<Organization> found = kingdom(ctx, rt);
        if (found.isEmpty()) return 0;
        Organization org = found.get();
        int claims = IntegerArgumentType.getInteger(ctx, "claims");
        Reason problem = RenownLand.grantProblem(rt.state, rt.knobs, org.id, claims);
        if (problem != null) return refuse(ctx, problem.text());
        RenownLand.grant(rt.state, org.id, claims);
        rt.save();
        int cap = new LandGraph(rt.state, rt.knobs).landCap(org.id, rt.clock.now());
        ctx.getSource().sendSuccess(() -> Chat.good(Text.get("renown.land.granted", "name", org.name(), "claims", claims, "cap", cap)), true);
        return 1;
    }

    private static Optional<Organization> kingdom(CommandContext<CommandSourceStack> ctx, CharterRuntime rt) {
        String name = StringArgumentType.getString(ctx, "kingdom");
        Optional<Organization> found = Resolve.faction(rt, name);
        if (found.isEmpty()) refuse(ctx, Text.get("land.admin.no_faction", "name", name));
        return found;
    }

    private static int refuse(CommandContext<CommandSourceStack> ctx, String text) {
        ctx.getSource().sendFailure(Chat.bad(text));
        return 0;
    }
}
