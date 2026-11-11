package chartercurrency;

import chartercurrency.core.Treasury;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/**
 * The Renown rewards the owner approved on 2026-11-11, through the same {@link RenownCommands#complete} a confirmed
 * {@code /renown buy} runs. A check that returns 0 spends nothing. A grant that returns 0 or throws gives the Renown
 * back and does not count the buy. The catalogue file keeps every new field, and the staff prize commands answer.
 */
public final class RenownRewardsGameTest {

    private static final String KINGDOM = "org:43484152-5445-5200-0000-0000000003bb";
    private static final UUID LORD = new UUID(0x5245, 0x3bb);
    /** Returns 0 without throwing, as Charter's hooks do on a refusal. */
    private static final String REFUSES = "return 0";
    /** Throws: there is no such command. */
    private static final String THROWS = "charter admin gametest_no_such_command \"%kingdom%\"";
    /** Throws at run time: no entity carries this tag. */
    private static final String TEST_FAILS = "execute if entity @e[tag=gametest_nobody_has_this]";
    /** Returns 1 once the objective exists. */
    private static final String WORKS = "scoreboard players set %buyer% gametest_rr 1";

    private static int run(GameTestHelper helper, String command) {
        CommandSourceStack console = helper.getLevel().getServer().createCommandSourceStack().withSuppressedOutput();
        try {
            return helper.getLevel().getServer().getCommands().getDispatcher().execute(command, console);
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            return -1;
        }
    }

    private static Treasury.CatalogEntry entry(String key, List<String> commands, boolean refundOnFail, String check) {
        return new Treasury.CatalogEntry(key, "Gametest " + key, "", 1200, true, null, commands, 4, 2, 0, null,
                false, refundOnFail, check);
    }

    @GameTest(maxTicks = 100)
    public void aCheckSpendsNothingAndARefusedGrantRefunds(GameTestHelper helper) {
        Services s = Services.current;
        helper.assertTrue(s != null, "Charter Currency did not start with the server");
        MinecraftServer server = helper.getLevel().getServer();
        RenownCommands commands = new RenownCommands(s, null);
        run(helper, "scoreboard objectives add gametest_rr dummy");
        s.treasury.adjustRenown(KINGDOM, 50_000, "gametest");
        long start = s.treasury.renown(KINGDOM);

        // A check that says no: nothing spent, nothing counted, no grant run.
        Treasury.CatalogEntry checked = entry("gt_checked", List.of(WORKS), true, REFUSES);
        RenownCommands.Outcome no = commands.complete(server, KINGDOM, checked, "gt_lord", LORD);
        helper.assertTrue(!no.bought() && no.purchase() == null, "A refusing check let the purchase through");
        helper.assertTrue(s.treasury.renown(KINGDOM) == start && s.treasury.bought(KINGDOM, "gt_checked") == 0,
                "A refusing check spent Renown");
        helper.assertTrue(s.treasury.ledger(KINGDOM, "renown").stream().noneMatch(e -> "gt_checked".equals(e.note)),
                "A refusing check wrote a purchase line");

        // A grant that returns 0: the Renown back, the buy not counted, the price unchanged.
        Treasury.CatalogEntry zero = entry("gt_zero", List.of(REFUSES, WORKS), true, null);
        RenownCommands.Outcome refunded = commands.complete(server, KINGDOM, zero, "gt_lord", LORD);
        helper.assertTrue(!refunded.bought() && refunded.message().endsWith("Your Renown is back."),
                "A grant that returned 0 was not refunded: " + refunded.message());
        helper.assertTrue(s.treasury.renown(KINGDOM) == start && s.treasury.bought(KINGDOM, "gt_zero") == 0
                && s.treasury.priceFor(KINGDOM, zero) == 1200, "The refund did not put the Renown and the price back");

        // A grant that throws: refunded the same way.
        Treasury.CatalogEntry thrown = entry("gt_throws", List.of(THROWS), true, null);
        RenownCommands.Outcome threw = commands.complete(server, KINGDOM, thrown, "gt_lord", LORD);
        helper.assertTrue(!threw.bought() && s.treasury.renown(KINGDOM) == start
                && s.treasury.bought(KINGDOM, "gt_throws") == 0, "A grant that threw was not refunded");
        Treasury.CatalogEntry failedTest = entry("gt_test_fails", List.of(TEST_FAILS), true, null);
        helper.assertTrue(!commands.complete(server, KINGDOM, failedTest, "gt_lord", LORD).bought()
                && s.treasury.renown(KINGDOM) == start, "A grant that failed at run time was not refunded");
        helper.assertTrue(!commands.complete(server, KINGDOM, entry("gt_check_throws", List.of(WORKS), true, THROWS),
                "gt_lord", LORD).bought() && s.treasury.renown(KINGDOM) == start, "A check that threw spent Renown");

        // A check and a grant that pass: charged, counted, and the next price doubles.
        Treasury.CatalogEntry good = entry("gt_good", List.of(WORKS), true, WORKS);
        RenownCommands.Outcome bought = commands.complete(server, KINGDOM, good, "gt_lord", LORD);
        helper.assertTrue(bought.bought() && bought.purchase().price() == 1200, "A passing purchase failed: " + bought.message());
        helper.assertTrue(s.treasury.renown(KINGDOM) == start - 1200 && s.treasury.priceFor(KINGDOM, good) == 2400,
                "A passing purchase did not charge 1,200 and double the next price");

        // %step% is owned + 1 in the check and the same number after the spend: the second buy is step 2.
        run(helper, "scoreboard objectives add gametest_step dummy");
        Treasury.CatalogEntry stepped = entry("gt_step", List.of("scoreboard players set gt_after gametest_step %step%"),
                true, "scoreboard players set gt_check gametest_step %step%");
        commands.complete(server, KINGDOM, stepped, "gt_lord", LORD);
        commands.complete(server, KINGDOM, stepped, "gt_lord", LORD);
        helper.assertTrue(run(helper, "execute if score gt_check gametest_step matches 2") == 1,
                "The second buy's check did not see step 2");
        helper.assertTrue(run(helper, "execute if score gt_after gametest_step matches 2") == 1,
                "The second buy's grant did not see step 2");
        long afterSteps = s.treasury.renown(KINGDOM);

        // Without refundOnFail a failing command is only logged: the purchase stands.
        Treasury.CatalogEntry stands = entry("gt_stands", List.of(REFUSES), false, null);
        RenownCommands.Outcome kept = commands.complete(server, KINGDOM, stands, "gt_lord", LORD);
        helper.assertTrue(kept.bought() && s.treasury.renown(KINGDOM) == afterSteps - 1200,
                "An entry without refundOnFail was refunded");
        helper.succeed();
    }

    @GameTest(maxTicks = 100)
    public void theCatalogueFileKeepsEveryRewardField(GameTestHelper helper) {
        Services s = Services.current;
        helper.assertTrue(s != null, "Charter Currency did not start with the server");
        List<Treasury.CatalogEntry> rewards = EarnConfigFile.rewards();
        helper.assertTrue(rewards.size() == 6, "Expected six rewards, got " + rewards.size());
        try {
            Path dir = Files.createTempDirectory("chartercurrency-rewards");
            EarnConfigFile.saveCatalog(dir, rewards);
            List<Treasury.CatalogEntry> back = EarnConfigFile.loadCatalog(dir, List.of());
            helper.assertTrue(back.equals(rewards), "The catalogue did not survive a write and a read: " + back);
        } catch (java.io.IOException e) {
            helper.fail("Could not make a temp directory: " + e);
        }
        Treasury.CatalogEntry land = find(rewards, "more_land");
        helper.assertTrue(land.maxBuys() == 4 && land.costGrowth() == 2 && land.refundOnFail()
                        && land.priceAfter(3) == 9600
                        && land.commands().get(0).equals("charter admin renown land grant \"%kingdom%\" %step% %buyer%")
                        && "charter admin renown land check \"%kingdom%\" %step% %buyer%".equals(land.check()),
                "More Land is not 1,200 doubling, 4 at most, with Charter's step check and grant");
        Treasury.CatalogEntry immunity = find(rewards, "war_immunity");
        helper.assertTrue(immunity.cost() == 2000 && immunity.refundOnFail()
                        && "charter admin renown immunity check \"%kingdom%\" %buyer%".equals(immunity.check())
                        && immunity.commands().get(0).equals("charter admin renown immunity grant \"%kingdom%\" %buyer%"),
                "War Immunity is not 2,000 with Charter's check and grant");
        Treasury.CatalogEntry prize = find(rewards, "tournament_prize");
        helper.assertTrue(prize.cost() == 500 && prize.perWeek() == 1 && prize.prize(), "The tournament is not 500 once a week");

        helper.assertTrue(run(helper, "chartercurrency renown rewards") == 1, "renown rewards was refused");
        for (Treasury.CatalogEntry e : rewards) {
            helper.assertTrue(s.catalog.stream().anyMatch(c -> c.key().equals(e.key())), "The live catalogue lacks " + e.key());
        }
        helper.assertTrue(run(helper, "chartercurrency renown prizes") == 1, "renown prizes was refused");
        helper.assertTrue(run(helper, "chartercurrency renown prize paid 999999") == 0, "An unknown prize was marked paid");
        helper.succeed();
    }

    private static Treasury.CatalogEntry find(List<Treasury.CatalogEntry> list, String key) {
        return list.stream().filter(e -> e.key().equals(key)).findFirst().orElseThrow();
    }
}
