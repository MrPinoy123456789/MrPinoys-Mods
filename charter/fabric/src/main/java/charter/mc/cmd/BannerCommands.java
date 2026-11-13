package charter.mc.cmd;

import charter.engine.Actor;
import charter.engine.Outcome;
import charter.engine.Reason;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.ActAs;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.org.OrgEvents;
import charter.org.Organization;
import charter.org.actions.SetBanner;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BannerItem;
import net.minecraft.world.item.ItemStack;

import java.util.Optional;

/**
 * A kingdom's banner (owner, 2026-11-12): the flag its outposts and the King of the Hill fly. Staff set any kingdom's
 * from the banner in their main hand ({@code /charter admin faction banner "<kingdom>"}, {@code ... clear}); a Lord
 * sets their own with {@code /charter banner} while holding one. The banner is copied, not taken. Flags standing now
 * redraw on the next pass. With none set a kingdom flies a plain white banner.
 */
public final class BannerCommands {

    private BannerCommands() {
    }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> dispatcher.register(
                Commands.literal("charter")
                        .then(Commands.literal("banner").executes(BannerCommands::lord))
                        .then(Commands.literal("admin").requires(charter.mc.CharterPerms::admin)
                                .then(Commands.literal("faction").then(Commands.literal("banner")
                                        .then(Commands.argument("faction", StringArgumentType.string()).suggests(Resolve::factions)
                                                .executes(c -> staff(c, false))
                                                .then(Commands.literal("clear").executes(c -> staff(c, true)))))))));
        // Whoever set it, by command, book or a passed vote, the flags standing now put on the new design.
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            if (CharterServer.running()) CharterServer.runtime().state.history.listen(entry -> {
                if (entry.event() instanceof OrgEvents.BannerSet) redraw();
            });
        });
    }

    /** Flags standing now (outposts, the hill, the champion's banner) redraw on their next pass. */
    public static void redraw() {
        charter.mc.season.SeasonWorld.redress();
        charter.mc.season.HillWorld.redress();
    }

    /** What the kingdom's banner is stored as, from the banner held; null for anything else. */
    public static String fromHand(ServerPlayer player) {
        ItemStack held = player.getMainHandItem();
        if (held.isEmpty() || !(held.getItem() instanceof BannerItem)) return null;
        return charter.mc.book.NexusItems.bannerJson(held, player.level().getServer().registryAccess());
    }

    private static int staff(CommandContext<CommandSourceStack> ctx, boolean clear) {
        if (!CharterServer.running()) return 0;
        CharterRuntime rt = CharterServer.runtime();
        String name = StringArgumentType.getString(ctx, "faction");
        Optional<Organization> found = Resolve.faction(rt, name);
        if (found.isEmpty()) return fail(ctx, Text.get("land.admin.no_faction", "name", name));
        String banner = "";
        if (!clear) {
            ServerPlayer player = ctx.getSource().getPlayer();
            banner = player == null ? null : fromHand(player);
            if (banner == null) return fail(ctx, Text.get("banner.hold"));
        }
        Outcome outcome = rt.engine.run(new Actor.Admin(ctx.getSource().getTextName()), new SetBanner(found.get().id, banner));
        if (outcome instanceof Outcome.Refused(Reason reason)) return fail(ctx, Chat.reason(reason));
        rt.siegeLog.admin(rt.clock.now(), ctx.getSource().getTextName(), ctx.getInput());
        String line = Text.get(clear ? "banner.cleared" : "banner.set", "kingdom", found.get().name());
        ctx.getSource().sendSuccess(() -> Chat.good(line), true);
        return 1;
    }

    private static int lord(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null || !CharterServer.running()) return 0;
        String line = setOwn(player);
        if (line != null) return fail(ctx, line);
        return 1;
    }

    /**
     * Sets the player's own kingdom's banner from their hand: null when it is done (they are told), else the line why
     * not. Two Lords: the other is asked, as for anything the Lords decide.
     */
    public static String setOwn(ServerPlayer player) {
        CharterRuntime rt = CharterServer.runtime();
        PlayerId id = new PlayerId(player.getUUID());
        var membership = rt.state.membership(id);
        if (membership.isEmpty()) return Text.get("banner.no_kingdom");
        String banner = fromHand(player);
        if (banner == null) return Text.get("banner.hold");
        OrgId kingdom = rt.state.root(membership.get().org());
        rt.state.touch(id, player.getPlainTextName(), rt.clock.now());
        ActAs.Ran ran = ActAs.runDetailed(rt.state, rt.engine, rt.describe, id, new SetBanner(kingdom, banner));
        if (ran.line() != null && !ran.proposed()) return ran.line();
        player.sendSystemMessage(Chat.good(ran.proposed() ? ran.line() : Text.get("banner.set", "kingdom", rt.describe.org(kingdom))));
        return null;
    }

    private static int fail(CommandContext<CommandSourceStack> ctx, String text) {
        ctx.getSource().sendFailure(Chat.bad(text));
        return 0;
    }
}
