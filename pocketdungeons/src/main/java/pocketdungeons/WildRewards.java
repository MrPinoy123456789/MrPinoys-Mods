package pocketdungeons;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * What a wild clear pays besides the dungeon's own chests, through one seam (owner, 2026-10-31): the item bonus of the
 * offering goes in the copper chest, and a currency sink gets one call with everything it needs to pay a player
 * currency and a kingdom currency. The default sink runs {@code wildClearCommand} once per player (decision 2026-11-06,
 * "Land links"): a command, so this mod takes no Java dependency on the currency mod, and nothing on a server without it.
 */
final class WildRewards {

    /** One clear, as the currency side sees it. */
    record Payout(WildState.Lodestone lodestone, WildDungeons.Offering offering, int level,
                  List<ServerPlayer> players) {}

    /** Receives every clear. Called once, on the server thread, after the chests are placed. */
    interface Sink {
        void paid(Payout payout);
    }

    private static Sink sink = WildRewards::runClearCommand;

    private WildRewards() {}

    /** Installs the currency sink; {@code null} removes it. */
    static void setSink(Sink replacement) {
        sink = replacement;
    }

    /** The default sink: one command per player, all sharing one run id, so a kingdom is credited once for a clear. */
    static void runClearCommand(Payout payout) {
        String template = PocketDungeonsConfig.wildClearCommand();
        if (template == null || template.isBlank()) {
            return;
        }
        String run = "wild-" + payout.lodestone().id + "-" + payout.lodestone().clearedAt;
        for (ServerPlayer player : payout.players()) {
            MinecraftServer server = player.level().getServer();
            if (server == null || server.getCommands().getDispatcher().getRoot().getChild(root(template)) == null) {
                continue;
            }
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),
                    command(template, player.getName().getString(), payout.level(), run));
        }
    }

    /** Fills the template. Pure. */
    static String command(String template, String playerName, int level, String run) {
        return template.replace("%player%", playerName).replace("%level%", Integer.toString(level))
                .replace("%run%", run);
    }

    /** The command's first word, which must be registered for it to run. Pure. */
    static String root(String template) {
        String trimmed = template.trim();
        trimmed = trimmed.startsWith("/") ? trimmed.substring(1) : trimmed;
        int space = trimmed.indexOf(' ');
        return space < 0 ? trimmed : trimmed.substring(0, space);
    }

    /** The offering's bonus items that rolled, as stacks for the copper chest. Unknown ids are skipped. */
    static List<ItemStack> rollBonus(WildDungeons.Offering offering, RandomSource random) {
        List<ItemStack> out = new ArrayList<>();
        if (offering == null) {
            return out;
        }
        for (WildDungeons.Bonus bonus : offering.bonusRewards()) {
            if (random.nextDouble() >= bonus.chance()) {
                continue;
            }
            Item item = BuiltInRegistries.ITEM.getValue(Identifier.parse(bonus.item()));
            if (item == null || item == Items.AIR) {
                PocketDungeonsMod.LOG.warn("wild bonus reward {} on {} is not an item", bonus.item(), offering.id());
                continue;
            }
            out.add(new ItemStack(item, Math.max(1, bonus.count())));
        }
        return out;
    }

    /** Hands the clear to the sink, if any. A failing sink never blocks the clear. */
    static void pay(Payout payout) {
        if (sink == null) {
            return;
        }
        try {
            sink.paid(payout);
        } catch (RuntimeException e) {
            PocketDungeonsMod.LOG.error("The wild reward sink failed for lodestone {}", payout.lodestone().id, e);
        }
    }
}
