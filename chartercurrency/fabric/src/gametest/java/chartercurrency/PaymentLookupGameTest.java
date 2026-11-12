package chartercurrency;

import chartercurrency.core.Analytics;
import chartercurrency.core.PaymentHistory;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.gametest.framework.GameTestHelper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * {@link PaymentLookup}: a player's payments read back from the analytics files, newest first across days, at most
 * the limit, other players' lines and torn lines left out. And {@code /chartercurrency payments} answers.
 */
public final class PaymentLookupGameTest {

    private static final UUID BOB = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID AMY = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID CAL = UUID.fromString("00000000-0000-0000-0000-0000000000c1");

    private static String pay(long ts, UUID from, String fromName, UUID to, String toName, long marks) {
        return "{\"ts\":" + ts + ",\"type\":\"pay\",\"player\":\"" + from + "\",\"name\":\"" + fromName
                + "\",\"kingdom\":null,\"currency\":\"coin\",\"amount\":" + marks + ",\"to\":\"" + to
                + "\",\"toName\":\"" + toName + "\"}";
    }

    @GameTest(maxTicks = 100)
    public void paymentsComeBackNewestFirstAcrossDays(GameTestHelper helper) {
        LocalDate today = LocalDate.of(2026, 11, 12);
        try {
            Path dir = Files.createTempDirectory("chartercurrency-payments");
            Files.writeString(dir.resolve(Analytics.eventFile(today.minusDays(2))), String.join("\n",
                    pay(100, BOB, "Bob", AMY, "Amy", 64),
                    pay(110, CAL, "Cal", AMY, "Amy", 999)) + "\n", StandardCharsets.UTF_8);
            Files.writeString(dir.resolve(Analytics.eventFile(today)), String.join("\n",
                    pay(300, AMY, "Amy", BOB, "Bob", 128),
                    "{\"ts\":310,\"type\":\"pay\",\"player\":\"" + BOB + "\" torn",
                    "{\"ts\":320,\"type\":\"deposit\",\"player\":\"" + BOB + "\",\"currency\":\"coin\",\"amount\":64}",
                    pay(330, BOB, "Bob", CAL, "Cal", 192)) + "\n", StandardCharsets.UTF_8);

            List<PaymentHistory.Line> all = PaymentLookup.read(dir, today, BOB, 50);
            helper.assertTrue(all.size() == 3, "Expected Bob's 3 payments, got " + all.size() + ": " + all);
            helper.assertTrue(all.get(0).at() == 330 && all.get(0).direction().equals("out") && all.get(0).other().equals("Cal"),
                    "The newest payment is not first: " + all.get(0));
            helper.assertTrue(all.get(1).at() == 300 && all.get(1).direction().equals("in") && all.get(1).other().equals("Amy"),
                    "The payment in from Amy is not second: " + all.get(1));
            helper.assertTrue(all.get(2).at() == 100 && all.get(2).marks() == 64, "The older day's payment is not last");

            List<PaymentHistory.Line> two = PaymentLookup.read(dir, today, BOB, 2);
            helper.assertTrue(two.size() == 2 && two.get(1).at() == 300, "The limit did not keep the newest two");
            helper.assertTrue(PaymentLookup.read(dir, today, UUID.randomUUID(), 10).isEmpty(),
                    "A player with no payments got some");
            helper.assertTrue(PaymentLookup.lookup(dir, today, BOB, 99).get().size() == 3,
                    "The async lookup did not return the same lines");
        } catch (Exception e) {
            helper.fail("The payment lookup failed: " + e);
        }

        CommandSourceStack console = helper.getLevel().getServer().createCommandSourceStack().withSuppressedOutput();
        try {
            int unknown = helper.getLevel().getServer().getCommands().getDispatcher()
                    .execute("chartercurrency payments gametest_nobody_ever", console);
            helper.assertTrue(unknown == 0, "A player never seen got a payment history");
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            helper.fail("chartercurrency payments did not parse: " + e.getMessage());
        }
        helper.succeed();
    }
}
