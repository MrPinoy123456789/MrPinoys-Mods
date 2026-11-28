package charter.gametest;

import charter.id.PlayerId;
import charter.mc.discord.DiscordBridge;
import charter.mc.discord.DiscordConfig;
import charter.mc.discord.LinkBook;
import charter.mc.discord.WebLink;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.Random;
import java.util.UUID;

/**
 * One click linking finishes on a real server exactly as a good /link does: the link is made, the reward command runs
 * for the online player and marks them paid, and the DM names the Valor only when it really paid. A reward that does
 * not pay and an offline player leave the Valor out. A replay changes nothing and says nothing. A web link for a player
 * who already has a different Discord waits for /charter discord confirm, and someone else's Discord is never taken.
 */
public final class WebLinkGameTest {

    private static final String TICKETS = "1565428554118860840";

    private static DiscordConfig config(String rewardCommand) {
        DiscordConfig c = new DiscordConfig();
        c.linkRewardValor = 20;
        c.linkRewardCommand = rewardCommand;
        c.ticketsChannelId = TICKETS;
        return c;
    }

    private static DiscordBridge.Finished finish(MinecraftServer server, LinkBook book, DiscordConfig cfg, WebLink web, PlayerId player,
                                                 String discord, String username, boolean confirmed, int[] saves) {
        return DiscordBridge.finishWebLink(server, book, cfg, web, player, discord, username, confirmed, () -> saves[0]++);
    }

    @GameTest(maxTicks = 40)
    public void aWebLinkLinksPaysAndWritesTheDm(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        LinkBook book = new LinkBook(new Random(1), 600_000L);
        WebLink web = new WebLink(new Random(2), 600_000L);
        int[] saves = {0};

        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        PlayerId id = new PlayerId(player.getUUID());
        String discord = "123456789012345678";
        DiscordConfig paying = config("tag {player} add charter_weblink_paid");
        DiscordBridge.Finished first = finish(server, book, paying, web, id, discord, "steve", false, saves);
        String dm = first.dm();
        helper.assertTrue(first.linked() && book.discordOf(id).filter(discord::equals).isPresent(), "The web link did not link the account");
        // Mock players share one name, so the command may tag any of them; it ran when one carries the tag.
        helper.assertTrue(server.getPlayerList().getPlayers().stream().anyMatch(p -> p.entityTags().contains("charter_weblink_paid")),
                "The reward command did not run");
        helper.assertTrue(!book.owed(id), "The reward was not marked paid");
        helper.assertTrue(saves[0] >= 1, "The links were not saved");
        String name = player.getGameProfile().name();
        helper.assertTrue(dm.startsWith("You're linked to " + name + ", and 20 Valor is in your bank."), "The DM did not name the Valor: " + dm);
        helper.assertTrue(dm.contains("Next: type /charter in game and ask to join a kingdom.") && dm.endsWith("<#" + TICKETS + ">."),
                "The DM lost its next step or the tickets channel: " + dm);

        DiscordBridge.Finished again = finish(server, book, paying, web, id, discord, "steve", false, saves);
        helper.assertTrue(again.dm() == null && !again.linked(), "A replay of the same link sent a DM or linked again");
        helper.assertTrue(book.discordOf(id).filter(discord::equals).isPresent(), "A replay lost the link");

        // A different Discord for an already linked player: held until they confirm in game.
        String other = "423456789012345678";
        DiscordBridge.Finished held = finish(server, book, paying, web, id, other, "alex", false, saves);
        helper.assertTrue(!held.linked() && book.discordOf(id).filter(discord::equals).isPresent(), "A web link swapped a linked Discord without asking");
        helper.assertTrue(held.dm() != null && held.dm().contains("/charter discord confirm"), "The new Discord was not told to wait: " + held.dm());
        WebLink.Swap swap = web.takeSwap(id, System.currentTimeMillis());
        helper.assertTrue(swap != null && swap.discord().equals(other) && swap.username().equals("alex"), "The swap was not held: " + swap);
        DiscordBridge.Finished swapped = finish(server, book, paying, web, id, swap.discord(), swap.username(), true, saves);
        helper.assertTrue(swapped.linked() && book.discordOf(id).filter(other::equals).isPresent(), "Confirming did not swap the Discord");
        helper.assertTrue(!swapped.dm().contains("Valor"), "A swap paid the link reward a second time: " + swapped.dm());
        helper.assertTrue(web.takeSwap(id, System.currentTimeMillis()) == null, "A confirmed swap could be used again");
        web.holdSwap(id, "523456789012345678", "late", 0);
        helper.assertTrue(web.takeSwap(id, System.currentTimeMillis()) == null, "A swap older than 10 minutes was still allowed");

        ServerPlayer unpaid = helper.makeMockServerPlayerInLevel();
        PlayerId unpaidId = new PlayerId(unpaid.getUUID());
        DiscordBridge.Finished noPay = finish(server, book, config("charter_no_such_command {player}"), web, unpaidId,
                "223456789012345678", "", false, saves);
        helper.assertTrue(book.discordOf(unpaidId).isPresent(), "A reward that failed stopped the link");
        helper.assertTrue(!noPay.dm().contains("Valor"), "The DM promised Valor that never paid: " + noPay.dm());
        helper.assertTrue(book.owed(unpaidId), "A reward that failed was marked paid; it must pay later");

        PlayerId away = new PlayerId(UUID.nameUUIDFromBytes(("weblink-away" + System.nanoTime()).getBytes()));
        DiscordBridge.Finished offline = finish(server, book, paying, web, away, "323456789012345678", "", false, saves);
        helper.assertTrue(book.discordOf(away).isPresent() && book.owed(away), "An offline player was not linked, or was paid while away");
        helper.assertTrue(!offline.dm().contains("Valor"), "An offline player's DM promised Valor: " + offline.dm());

        // Someone else's Discord: never taken over from the web.
        PlayerId thief = new PlayerId(UUID.nameUUIDFromBytes(("weblink-thief" + System.nanoTime()).getBytes()));
        DiscordBridge.Finished taken = finish(server, book, paying, web, thief, other, "alex", false, saves);
        helper.assertTrue(book.discordOf(id).filter(other::equals).isPresent(), "A web link took over another player's Discord");
        helper.assertTrue(book.discordOf(thief).isEmpty() && !taken.linked(), "The second player was linked to a Discord that is not theirs");
        helper.assertTrue(taken.dm().startsWith("This Discord is already linked to") && !taken.dm().contains("Valor"), "The refusal DM was wrong: " + taken.dm());
        helper.succeed();
    }
}
