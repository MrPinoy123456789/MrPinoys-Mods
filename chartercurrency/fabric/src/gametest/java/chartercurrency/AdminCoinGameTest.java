package chartercurrency;

import chartercurrency.core.Currency;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

/**
 * The operator coin commands read amounts the way players type them (owner, 2026-11-07): a bare number is whole
 * Sovereigns, a coin word names its own coin, Valor is one a unit. And {@code fine} takes whole Sovereigns, all or nothing.
 */
public final class AdminCoinGameTest {

    private static final long SOVEREIGN = 64;

    private static Services services(GameTestHelper helper) {
        Services s = Services.current;
        helper.assertTrue(s != null, "Charter Currency did not start with the server");
        return s;
    }

    private static CommandSourceStack console(GameTestHelper helper) {
        return helper.getLevel().getServer().createCommandSourceStack().withSuppressedOutput();
    }

    /**
     * The account a command names: mock players all share one name and are not in the player list, so the command
     * resolves the name through the name cache. The checks read that same account.
     */
    private static UUID target(GameTestHelper helper, Services s, ServerPlayer player) {
        String name = player.getName().getString();
        ServerPlayer online = helper.getLevel().getServer().getPlayerList().getPlayerByName(name);
        if (online != null) return online.getUUID();
        s.names.see(player.getUUID(), name);
        return s.names.resolve(name).orElse(player.getUUID());
    }

    private static int run(GameTestHelper helper, String command) {
        try {
            return helper.getLevel().getServer().getCommands().getDispatcher().execute(command, console(helper));
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            return -1;
        }
    }

    @GameTest
    public void balanceCommandsReadWholeSovereigns(GameTestHelper helper) {
        Services s = services(helper);
        Currency coin = s.coin();
        Currency valor = s.valor();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        String name = player.getName().getString();
        UUID id = target(helper, s, player);

        s.economy.set(id, coin, 0);
        helper.assertTrue(run(helper, "chartercurrency add " + name + " 5 coin") == 1, "add 5 coin was refused");
        helper.assertTrue(s.economy.getBalance(id, coin) == 5 * SOVEREIGN, "add 5 coin did not give 5 Sovereigns: " + s.economy.getBalance(id, coin));
        helper.assertTrue(run(helper, "chartercurrency add " + name + " 3 marks") == 1, "add 3 marks was refused");
        helper.assertTrue(s.economy.getBalance(id, coin) == 5 * SOVEREIGN + 3, "a coin word did not name its coin");
        helper.assertTrue(run(helper, "chartercurrency remove " + name + " 1 coin") == 1, "remove 1 coin was refused");
        helper.assertTrue(s.economy.getBalance(id, coin) == 4 * SOVEREIGN + 3, "remove 1 coin did not take a Sovereign");
        helper.assertTrue(run(helper, "chartercurrency set " + name + " 2 coin") == 1, "set 2 coin was refused");
        helper.assertTrue(s.economy.getBalance(id, coin) == 2 * SOVEREIGN, "set 2 coin did not set 2 Sovereigns");
        helper.assertTrue(run(helper, "chartercurrency set " + name + " 0 coin") == 1, "set 0 was refused");
        helper.assertTrue(s.economy.getBalance(id, coin) == 0, "set 0 did not clear the account");
        long valorBefore = s.economy.getBalance(id, valor);
        helper.assertTrue(run(helper, "chartercurrency add " + name + " 7 valor") == 1, "add 7 valor was refused");
        helper.assertTrue(s.economy.getBalance(id, valor) == valorBefore + 7, "Valor is not one a unit");
        helper.succeed();
    }

    /** A dungeon clear pays Sovereigns to the bank, counted as dungeon income (owner, 2026-11-14). */
    @GameTest
    public void incomePaysCoinAndCountsItBySource(GameTestHelper helper) {
        Services s = services(helper);
        Currency coin = s.coin();
        Currency valor = s.valor();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        String name = player.getName().getString();
        UUID id = target(helper, s, player);
        String stat = chartercurrency.core.PlayerBook.incomeStat("dungeon");
        long today = s.settings.today();

        long bank = s.economy.getBalance(id, coin);
        long counted = s.book.stat(stat, today, 1);
        helper.assertTrue(run(helper, "chartercurrency income " + name + " 180 sovereigns dungeon") == 1,
                "income 180 sovereigns dungeon was refused");
        helper.assertTrue(s.economy.getBalance(id, coin) == bank + 180 * SOVEREIGN,
                "income did not bank 180 Sovereigns: " + (s.economy.getBalance(id, coin) - bank));
        helper.assertTrue(s.book.stat(stat, today, 1) == counted + 180 * SOVEREIGN,
                "income was not counted as dungeon income today");
        helper.assertTrue(s.book.incomeSources().contains("dungeon"), "dungeon is not listed as an income source");
        helper.assertTrue(run(helper, "chartercurrency income " + name + " 500 coin Dungeon") == 1
                        && s.book.stat(stat, today, 1) == counted + 680 * SOVEREIGN,
                "a bare coin amount or a capital source did not count the same");

        long valorBefore = s.economy.getBalance(id, valor);
        helper.assertTrue(run(helper, "chartercurrency income " + name + " 5 valor dungeon") == 0
                        && s.economy.getBalance(id, valor) == valorBefore, "income paid Valor");
        helper.assertTrue(run(helper, "chartercurrency income " + name + " 5 coin dun.geon") == 0
                        && s.economy.getBalance(id, coin) == bank + 680 * SOVEREIGN, "a bad source paid");
        helper.assertTrue(run(helper, "chartercurrency income " + name + " 0 coin dungeon") == 0, "income of 0 paid");
        helper.assertTrue(run(helper, "chartercurrency income gametest_nobody_ever 5 coin dungeon") == 0,
                "a player never seen was paid");
        helper.assertTrue(run(helper, "chartercurrency stats") == 1, "stats failed with dungeon income");
        helper.succeed();
    }

    @GameTest
    public void aFineTakesWholeSovereignsOrNothing(GameTestHelper helper) {
        Services s = services(helper);
        Currency coin = s.coin();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        String name = player.getName().getString();
        UUID id = target(helper, s, player);
        String kingdom = "gt_fine_" + Long.toHexString(player.getUUID().getLeastSignificantBits() & 0xffffff);
        helper.assertTrue(run(helper, "chartercurrency kingdom create " + kingdom) == 1, "the test kingdom was not made");
        s.economy.set(id, coin, 10 * SOVEREIGN);

        helper.assertTrue(run(helper, "chartercurrency fine " + name + " 3") == 1, "a plain fine was refused");
        helper.assertTrue(s.economy.getBalance(id, coin) == 7 * SOVEREIGN, "a fine of 3 did not take 3 Sovereigns");

        helper.assertTrue(run(helper, "chartercurrency fine " + name + " 8") == 0, "a fine larger than the bank went through");
        helper.assertTrue(s.economy.getBalance(id, coin) == 7 * SOVEREIGN, "a refused fine took coin");

        long before = s.treasury.balance(kingdom);
        helper.assertTrue(run(helper, "chartercurrency fine " + name + " 2 " + kingdom) == 1, "a fine to a kingdom was refused");
        helper.assertTrue(s.economy.getBalance(id, coin) == 5 * SOVEREIGN, "a kingdom fine did not take 2 Sovereigns");
        helper.assertTrue(s.treasury.balance(kingdom) == before + 2 * SOVEREIGN, "the kingdom did not get the fine");
        helper.succeed();
    }

    @GameTest
    public void treasuryCommandsReadSovereignsAndMarks(GameTestHelper helper) {
        Services s = services(helper);
        Currency coin = s.coin();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        String name = player.getName().getString();
        UUID id = target(helper, s, player);
        String kingdom = "gt_tre_" + Long.toHexString(player.getUUID().getLeastSignificantBits() & 0xffffff);
        helper.assertTrue(run(helper, "chartercurrency kingdom create " + kingdom) == 1, "the test kingdom was not made");

        long start = s.treasury.balance(kingdom);
        helper.assertTrue(run(helper, "chartercurrency treasury add " + kingdom + " 4") == 1, "treasury add 4 was refused");
        helper.assertTrue(s.treasury.balance(kingdom) == start + 4 * SOVEREIGN, "treasury add 4 did not add 4 Sovereigns");
        helper.assertTrue(run(helper, "chartercurrency treasury add " + kingdom + " 10 marks") == 1, "treasury add 10 marks was refused");
        helper.assertTrue(s.treasury.balance(kingdom) == start + 4 * SOVEREIGN + 10, "the marks word was not read as Marks");

        // Charter's payout says marks, so its value lands exactly.
        long bank = s.economy.getBalance(id, coin);
        helper.assertTrue(run(helper, "chartercurrency treasury pay \"" + kingdom + "\" " + name + " 70 marks") == 1, "a marks payout was refused");
        helper.assertTrue(s.economy.getBalance(id, coin) == bank + 70, "a marks payout did not pay 70 Marks");
        helper.assertTrue(run(helper, "chartercurrency treasury pay " + kingdom + " " + name + " 1") == 1, "a Sovereign payout was refused");
        helper.assertTrue(s.economy.getBalance(id, coin) == bank + 70 + SOVEREIGN, "a bare payout did not pay a Sovereign");
        helper.assertTrue(run(helper, "chartercurrency treasury remove " + kingdom + " 1") == 1, "treasury remove 1 was refused");
        helper.assertTrue(s.treasury.balance(kingdom) == start + 4 * SOVEREIGN + 10 - 70 - SOVEREIGN - SOVEREIGN, "treasury remove 1 did not take a Sovereign");
        helper.succeed();
    }
}
