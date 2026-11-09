package charter.mc.map;

import charter.id.PlayerId;
import charter.land.Core;
import charter.mc.CharterPerms;
import charter.mc.CharterServer;
import charter.mc.land.Fixtures;
import charter.org.MemberRecord;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * What every player with Xaero's maps gets with no extra mod (owner, 2026-11-09).
 *
 * <ul>
 *   <li>Fair play: with {@code xaeroFairPlay} on, a player who joins is sent Xaero's own codes that turn its cave mode
 *   and entity radar off (and with {@code xaeroFairPlayNetherCaves}, cave mode back on in the Nether). They are
 *   formatting codes only, so the line is blank for everyone else.</li>
 *   <li>Waypoints: a chat line holding {@link XaeroWaypoint} text, which Xaero's Minimap offers to add with a click.
 *   {@code /charter waypoint} sends you your kingdom's keep; {@code /charter admin waypoint <label> [all]} sends a pin
 *   where the operator stands to themself or to everyone online.</li>
 * </ul>
 */
public final class XaeroBridge {

    /** Xaero's Minimap and World Map read these in a system message (from Xaero's own Modrinth page). */
    static final String FAIR_PLAY = "§f§a§i§r§x§a§e§r§o";
    static final String NETHER_CAVES = "§x§a§e§r§o§m§m§n§e§t§h§e§r§i§s§f§a§i§r";
    static final String NETHER_CAVES_MAP = "§x§a§e§r§o§w§m§n§e§t§h§e§r§i§s§f§a§i§r";

    private XaeroBridge() {
    }

    public static void register() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> fairPlay(handler.player));
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> {
            dispatcher.register(Commands.literal("charter").then(Commands.literal("waypoint").executes(XaeroBridge::keep)));
            dispatcher.register(Commands.literal("charter").then(Commands.literal("admin")
                    .requires(CharterPerms::admin)
                    .then(Commands.literal("waypoint")
                            .then(Commands.argument("label", StringArgumentType.string())
                                    .executes(ctx -> pin(ctx, false))
                                    .then(Commands.literal("all").executes(ctx -> pin(ctx, true)))))));
        });
    }

    /** The codes a joining player is sent, or null for none. */
    static String fairPlayCodes(boolean on, boolean netherCaves) {
        if (!on) return null;
        return netherCaves ? FAIR_PLAY + NETHER_CAVES + NETHER_CAVES_MAP : FAIR_PLAY;
    }

    static void fairPlay(ServerPlayer player) {
        if (!CharterServer.running()) return;
        var knobs = CharterServer.runtime().knobs;
        String codes = fairPlayCodes(knobs.xaeroFairPlay, knobs.xaeroFairPlayNetherCaves);
        if (codes != null) player.sendSystemMessage(Component.literal(codes));
    }

    /** A chat line that reads well without Xaero's maps and carries the waypoint text for those who have them. */
    static Component line(String shown, String waypoint) {
        return Component.literal(shown + " ").withStyle(ChatFormatting.AQUA)
                .append(Component.literal(waypoint).withStyle(ChatFormatting.DARK_GRAY));
    }

    private static int keep(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null || !CharterServer.running()) return 0;
        var rt = CharterServer.runtime();
        MemberRecord member = rt.state.membership(new PlayerId(player.getUUID())).orElse(null);
        if (member == null) {
            ctx.getSource().sendFailure(Component.literal("You have no kingdom yet."));
            return 0;
        }
        var nation = rt.state.root(member.org());
        Core keep = rt.state.coresOf(nation).stream().filter(Core::isKeep).findFirst().orElse(null);
        Fixtures.Fixture nexus = keep == null ? null : Fixtures.of(rt.state).first(keep.id, Fixtures.Kind.NEXUS);
        if (nexus == null) {
            ctx.getSource().sendFailure(Component.literal("Your kingdom's Nexus is not set down right now."));
            return 0;
        }
        String name = rt.describe.org(nation) + " keep";
        player.sendSystemMessage(line("Map pin: " + name + " (" + nexus.x() + ", " + nexus.z() + ")",
                XaeroWaypoint.text(name, nexus.x(), nexus.y() + 1, nexus.z(), 11, nexus.dimension())));
        return 1;
    }

    private static int pin(CommandContext<CommandSourceStack> ctx, boolean everyone) {
        ServerPlayer admin = ctx.getSource().getPlayer();
        if (admin == null) {
            ctx.getSource().sendFailure(Component.literal("Stand where the pin goes: run this as a player."));
            return 0;
        }
        String label = StringArgumentType.getString(ctx, "label");
        var pos = admin.blockPosition();
        String text = XaeroWaypoint.text(label, pos.getX(), pos.getY(), pos.getZ(), 14,
                admin.level().dimension().identifier().toString());
        Component msg = line("Map pin: " + XaeroWaypoint.clean(label) + " (" + pos.getX() + ", " + pos.getZ() + ")", text);
        if (everyone) {
            for (ServerPlayer p : ctx.getSource().getServer().getPlayerList().getPlayers()) p.sendSystemMessage(msg);
        } else {
            admin.sendSystemMessage(msg);
        }
        return 1;
    }
}
