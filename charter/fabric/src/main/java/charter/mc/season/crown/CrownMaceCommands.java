package charter.mc.season.crown;

import charter.id.PlayerId;
import charter.mc.CharterPerms;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.cmd.Chat;
import charter.season.SeasonBook;
import charter.season.crown.CrownMaces;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/**
 * {@code /charter crownmace}: who carries the Crown Mace; {@code give <player>} and {@code recall} for the ruler;
 * {@code stash} and {@code take} for the holder. Off with {@code crownMaceEnabled} false.
 */
public final class CrownMaceCommands {

    private CrownMaceCommands() {
    }

    public static LiteralArgumentBuilder<CommandSourceStack> player() {
        return Commands.literal("crownmace")
                .executes(CrownMaceCommands::status)
                .then(Commands.literal("give")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(), b))
                                .executes(CrownMaceCommands::give)))
                .then(Commands.literal("recall").executes(CrownMaceCommands::recall))
                .then(Commands.literal("stash").executes(CrownMaceCommands::stash))
                .then(Commands.literal("take").executes(CrownMaceCommands::take));
    }

    private static CharterRuntime rt() {
        return CharterServer.runtime();
    }

    private static int fail(CommandContext<CommandSourceStack> ctx, String text) {
        ctx.getSource().sendFailure(Chat.bad(text));
        return 0;
    }

    private static int ok(CommandContext<CommandSourceStack> ctx, String text) {
        ctx.getSource().sendSuccess(() -> Chat.good(text), false);
        return 1;
    }

    private static boolean shut(CommandContext<CommandSourceStack> ctx) {
        if (rt().knobs.crownMaceEnabled) return false;
        fail(ctx, Text.get("crown.shut"));
        return true;
    }

    private static int status(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        SeasonBook.CrownMace m = CrownMaces.live(rt.state).orElse(null);
        if (m == null) return fail(ctx, CrownMaces.NONE.text());
        String holder = m.holder == null ? Text.get("crown.nobody") : rt.describe.player(m.holder);
        return ok(ctx, Text.get(m.stashed ? "crown.status_stashed" : "crown.status", "season", m.season,
                "kingdom", rt.describe.org(m.kingdom), "holder", holder));
    }

    private static int give(CommandContext<CommandSourceStack> ctx) {
        if (shut(ctx)) return 0;
        ServerPlayer by = ctx.getSource().getPlayer();
        if (by == null) return 0;
        String name = StringArgumentType.getString(ctx, "player");
        ServerPlayer to = ctx.getSource().getServer().getPlayerList().getPlayerByName(name);
        if (to == null) return fail(ctx, Text.get("crown.offline", "player", name));
        CharterRuntime rt = rt();
        var out = CrownMaces.give(rt.state, new PlayerId(by.getUUID()), CharterPerms.bypass(by), new PlayerId(to.getUUID()), rt.clock.now());
        if (out.refused() != null) return fail(ctx, out.refused().text());
        rt.engine.recordSystem(List.of(out.event()));
        CrownMaceWorld.look(rt, by);
        CrownMaceWorld.look(rt, to);
        if (to != by) to.sendSystemMessage(Component.literal(Text.get("crown.received", "player", by.getName().getString()))
                .withStyle(ChatFormatting.GOLD));
        return ok(ctx, Text.get("crown.given", "player", to.getName().getString()));
    }

    private static int recall(CommandContext<CommandSourceStack> ctx) {
        if (shut(ctx)) return 0;
        ServerPlayer by = ctx.getSource().getPlayer();
        if (by == null) return 0;
        CharterRuntime rt = rt();
        var out = CrownMaces.recall(rt.state, new PlayerId(by.getUUID()), CharterPerms.bypass(by), rt.clock.now());
        if (out.refused() != null) return fail(ctx, out.refused().text());
        rt.engine.recordSystem(List.of(out.event()));
        for (ServerPlayer p : List.copyOf(ctx.getSource().getServer().getPlayerList().getPlayers())) CrownMaceWorld.look(rt, p);
        return ok(ctx, Text.get("crown.recalled"));
    }

    private static int stash(CommandContext<CommandSourceStack> ctx) {
        if (shut(ctx)) return 0;
        ServerPlayer p = ctx.getSource().getPlayer();
        if (p == null) return 0;
        CharterRuntime rt = rt();
        var out = CrownMaces.stash(rt.state, new PlayerId(p.getUUID()));
        if (out.refused() != null) return fail(ctx, out.refused().text());
        CrownMaceWorld.look(rt, p);
        return ok(ctx, Text.get("crown.stashed"));
    }

    private static int take(CommandContext<CommandSourceStack> ctx) {
        if (shut(ctx)) return 0;
        ServerPlayer p = ctx.getSource().getPlayer();
        if (p == null) return 0;
        CharterRuntime rt = rt();
        var out = CrownMaces.take(rt.state, new PlayerId(p.getUUID()));
        if (out.refused() != null) return fail(ctx, out.refused().text());
        CrownMaceWorld.look(rt, p);
        return ok(ctx, Text.get("crown.taken"));
    }
}
