package charter.mc.cmd;

import charter.id.OrgId;
import charter.id.PlayerId;
import charter.land.Claim;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.land.Protection;
import charter.season.Seasons;
import charter.tpa.TpaBook;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.Optional;

/**
 * Player teleport requests (owner, 2026-11-12): {@code /tpa <player>} asks to go to them, {@code /tpahere <player>}
 * asks them to come, {@code /tpaccept [player]} and {@code /tpdeny [player]} answer. The journey is Charter's own
 * ({@link Teleports}): the warm-up, cancelled by moving or damage, the cooldown, the dimension list, never into a
 * Pocket Dungeons dimension, and no food. Refused while either player is in combat, held, captured or a prisoner or
 * bonded, and on arrival onto the land of a kingdom at war with the traveller's (checked again when they land).
 * The answer lines are buttons in chat, and also say the command for Bedrock, where chat cannot be clicked.
 * Not the tpasserver mod, which must never go on the kingdom server.
 */
public final class TpaCommands {

    private static final TpaBook BOOK = new TpaBook();

    private TpaCommands() {
    }

    public static TpaBook book() {
        return BOOK;
    }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> {
            for (LiteralArgumentBuilder<CommandSourceStack> root : java.util.List.of(Commands.literal("tpa"), Commands.literal("tpahere"))) {
                boolean here = root.getLiteral().equals("tpahere");
                LiteralArgumentBuilder<CommandSourceStack> node = root.then(Commands.argument("player", StringArgumentType.word())
                        .suggests((c, b) -> SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(), b))
                        .executes(c -> ask(c, here)));
                dispatcher.register(node);
            }
            for (String name : new String[] {"tpaccept", "tpdeny"}) {
                boolean accept = name.equals("tpaccept");
                dispatcher.register(Commands.literal(name).executes(c -> answer(c, accept, null))
                        .then(Commands.argument("player", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(), b))
                                .executes(c -> answer(c, accept, StringArgumentType.getString(c, "player")))));
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> BOOK.forget(new PlayerId(handler.player.getUUID())));
    }

    /** An online player by name, or by UUID (staff and tests). */
    private static ServerPlayer online(net.minecraft.server.players.PlayerList players, String raw) {
        ServerPlayer p = players.getPlayerByName(raw);
        if (p != null) return p;
        try {
            return players.getPlayer(java.util.UUID.fromString(raw));
        } catch (IllegalArgumentException notUuid) {
            return null;
        }
    }

    private static PlayerId id(ServerPlayer p) {
        return new PlayerId(p.getUUID());
    }

    private static int fail(CommandContext<CommandSourceStack> ctx, String text) {
        ctx.getSource().sendFailure(Chat.bad(text));
        return 0;
    }

    /** A prisoner or bonded player, or one held by an arrest or a capture: they neither send nor accept. */
    public static boolean held(CharterRuntime rt, ServerPlayer player) {
        PlayerId p = id(player);
        if (charter.mc.justice.Jail.held(p)) return true;
        if (charter.contract.Justice.holding(rt.state, rt.knobs, p, rt.clock.now()).isPresent()) return true;
        return charter.mc.combat.Capture.holdsTeleport(player);
    }

    private static boolean fighting(ServerPlayer player) {
        return charter.mc.combat.CombatLog.tagged(player) || charter.mc.duel.Duels.inDuel(player);
    }

    /** Whether {@code pos} is land of a kingdom at war with the traveller's kingdom. */
    public static boolean enemyLand(CharterRuntime rt, ServerPlayer traveller, ServerLevel level, BlockPos pos) {
        OrgId mine = Seasons.kingdomOf(rt.state, id(traveller));
        if (mine == null) return false;
        Claim claim = Protection.claimAt(level, pos);
        if (claim == null) return false;
        return TpaBook.atWar(rt.state, mine, rt.state.root(claim.owner));
    }

    /** Why these two may not trade a request now, or null. */
    static String problem(CharterRuntime rt, ServerPlayer a, ServerPlayer b) {
        if (!rt.knobs.tpaEnabled) return Text.get("tpa.off");
        if (held(rt, a)) return Text.get("tpa.prisoner");
        if (held(rt, b)) return Text.get("tpa.prisoner_other");
        if (fighting(a) || fighting(b)) return Text.get("tpa.in_combat");
        return null;
    }

    private static int ask(CommandContext<CommandSourceStack> ctx, boolean here) {
        ServerPlayer sender = ctx.getSource().getPlayer();
        if (sender == null || !CharterServer.running()) return 0;
        CharterRuntime rt = CharterServer.runtime();
        if (!rt.knobs.tpaEnabled) return fail(ctx, Text.get("tpa.off"));
        String name = StringArgumentType.getString(ctx, "player");
        ServerPlayer target = online(sender.level().getServer().getPlayerList(), name);
        if (target == null) return fail(ctx, Text.get("tpa.no_player", "name", name));
        if (target == sender) return fail(ctx, Text.get("tpa.self"));
        String problem = problem(rt, sender, target);
        if (problem != null) return fail(ctx, problem);
        BOOK.ask(id(sender), id(target), here, rt.clock.now());
        String senderName = sender.getName().getString();
        sender.sendSystemMessage(Chat.good(Text.get("tpa.sent", "player", target.getName().getString(), "seconds", rt.knobs.tpaRequestSeconds)));
        target.sendSystemMessage(Chat.line(Text.get(here ? "tpa.asks_here" : "tpa.asks_to", "player", senderName)));
        target.sendSystemMessage(Component.literal("")
                .append(Chat.act(target, Text.get("tpa.accept"), Text.get("tpa.accept"), p -> p.level().getServer().getCommands()
                        .performPrefixedCommand(p.createCommandSourceStack(), "tpaccept " + sender.getUUID())))
                .append(" ")
                .append(Chat.act(target, Text.get("tpa.deny"), Text.get("tpa.deny"), p -> p.level().getServer().getCommands()
                        .performPrefixedCommand(p.createCommandSourceStack(), "tpdeny " + sender.getUUID())))
                .append(" ")
                .append(Chat.dim(Text.get("tpa.typed", "player", senderName))));
        return 1;
    }

    private static int answer(CommandContext<CommandSourceStack> ctx, boolean accept, String from) {
        ServerPlayer target = ctx.getSource().getPlayer();
        if (target == null || !CharterServer.running()) return 0;
        CharterRuntime rt = CharterServer.runtime();
        var players = target.level().getServer().getPlayerList();
        PlayerId named = null;
        if (from != null) {
            ServerPlayer p = online(players, from);
            if (p == null) return fail(ctx, Text.get("tpa.no_player", "name", from));
            named = id(p);
        }
        Optional<TpaBook.Request> request = BOOK.find(id(target), named, rt.clock.now(), rt.knobs.tpaRequestSeconds);
        if (request.isEmpty()) return fail(ctx, Text.get("tpa.none"));
        BOOK.remove(request.get());
        ServerPlayer sender = players.getPlayer(request.get().sender().value());
        if (sender == null) return fail(ctx, Text.get("tpa.gone"));
        if (!accept) {
            target.sendSystemMessage(Chat.line(Text.get("tpa.denied")));
            sender.sendSystemMessage(Chat.bad(Text.get("tpa.denied_you", "player", target.getName().getString())));
            return 1;
        }
        String problem = problem(rt, target, sender);
        if (problem != null) return fail(ctx, problem);
        ServerPlayer traveller = request.get().here() ? target : sender;
        ServerPlayer anchor = request.get().here() ? sender : target;
        String refused = Teleports.startTpa(traveller, anchor);
        if (refused != null) {
            target.sendSystemMessage(Chat.bad(refused));
            if (traveller != target) traveller.sendSystemMessage(Chat.bad(refused));
            return 0;
        }
        sender.sendSystemMessage(Chat.good(Text.get("tpa.accepted_you", "player", target.getName().getString())));
        return 1;
    }
}
