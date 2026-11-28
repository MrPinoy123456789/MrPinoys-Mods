package charter.gametest;

import charter.id.PlayerId;
import charter.mc.discord.DiscordBridge;
import charter.mc.discord.DiscordConfig;
import charter.mc.discord.LinkBook;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.Random;
import java.util.UUID;

/**
 * One click linking finishes on a real server exactly as a good /link does: the link is made, the reward command runs
 * for the online player and marks them paid, and the DM names the Valor only when it really paid. A reward that does
 * not pay, a second link of the same account and an offline player all leave the Valor out.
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

    @GameTest(maxTicks = 40)
    public void aWebLinkLinksPaysAndWritesTheDm(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        LinkBook book = new LinkBook(new Random(1), 600_000L);
        int[] saves = {0};

        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        PlayerId id = new PlayerId(player.getUUID());
        String discord = "123456789012345678";
        DiscordConfig paying = config("tag {player} add charter_weblink_paid");
        String dm = DiscordBridge.finishWebLink(server, book, paying, id, discord, () -> saves[0]++);
        helper.assertTrue(book.discordOf(id).filter(discord::equals).isPresent(), "The web link did not link the account");
        // Mock players share one name, so the command may tag any of them; it ran when one carries the tag.
        helper.assertTrue(server.getPlayerList().getPlayers().stream().anyMatch(p -> p.entityTags().contains("charter_weblink_paid")),
                "The reward command did not run");
        helper.assertTrue(!book.owed(id), "The reward was not marked paid");
        helper.assertTrue(saves[0] >= 1, "The links were not saved");
        String name = player.getGameProfile().name();
        helper.assertTrue(dm.startsWith("You're linked to " + name + ", and 20 Valor is in your bank."), "The DM did not name the Valor: " + dm);
        helper.assertTrue(dm.contains("Next: type /charter in game and ask to join a kingdom.") && dm.endsWith("<#" + TICKETS + ">."),
                "The DM lost its next step or the tickets channel: " + dm);

        String again = DiscordBridge.finishWebLink(server, book, paying, id, discord, () -> saves[0]++);
        helper.assertTrue(!again.contains("Valor"), "A second link of the same account promised Valor again: " + again);
        helper.assertTrue(book.discordOf(id).filter(discord::equals).isPresent(), "Linking again lost the link");

        ServerPlayer unpaid = helper.makeMockServerPlayerInLevel();
        PlayerId unpaidId = new PlayerId(unpaid.getUUID());
        String noPay = DiscordBridge.finishWebLink(server, book, config("charter_no_such_command {player}"), unpaidId,
                "223456789012345678", () -> saves[0]++);
        helper.assertTrue(book.discordOf(unpaidId).isPresent(), "A reward that failed stopped the link");
        helper.assertTrue(!noPay.contains("Valor"), "The DM promised Valor that never paid: " + noPay);
        helper.assertTrue(book.owed(unpaidId), "A reward that failed was marked paid; it must pay later");

        PlayerId away = new PlayerId(UUID.nameUUIDFromBytes(("weblink-away" + System.nanoTime()).getBytes()));
        String offline = DiscordBridge.finishWebLink(server, book, paying, away, "323456789012345678", () -> saves[0]++);
        helper.assertTrue(book.discordOf(away).isPresent() && book.owed(away), "An offline player was not linked, or was paid while away");
        helper.assertTrue(!offline.contains("Valor"), "An offline player's DM promised Valor: " + offline);
        // Someone else's Discord: never taken over from the web.
        PlayerId thief = new PlayerId(UUID.nameUUIDFromBytes(("weblink-thief" + System.nanoTime()).getBytes()));
        String taken = DiscordBridge.finishWebLink(server, book, paying, thief, discord, () -> saves[0]++);
        helper.assertTrue(book.discordOf(id).filter(discord::equals).isPresent(), "A web link took over another player's Discord");
        helper.assertTrue(book.discordOf(thief).isEmpty(), "The second player was linked to a Discord that is not theirs");
        helper.assertTrue(taken.startsWith("This Discord is already linked to") && !taken.contains("Valor"), "The refusal DM was wrong: " + taken);
        helper.succeed();
    }
}
