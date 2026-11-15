package chartercurrency;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

/**
 * The flush Charter's duel escrow asks after it takes a stake (2026-11-15): true only when the money is on disk.
 * A file that cannot be written says false and stays dirty, so the timer still retries it.
 */
public final class FlushOkGameTest {

    /** A folder where the temp file should be: every write fails until it is removed. */
    private static void block(Path temp) throws Exception {
        Files.createDirectories(temp);
    }

    private static void deleteAll(Path dir) throws Exception {
        try (var files = Files.walk(dir)) {
            for (Path p : files.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
        }
    }

    @GameTest
    public void anUnwritableAccountsFileSaysFalseAndStaysDirty(GameTestHelper helper) throws Exception {
        Path dir = Files.createTempDirectory("chartercurrency-flushok-accounts");
        JsonAccountStore store = new JsonAccountStore(dir);
        try {
            helper.assertTrue(store.flushNowOk(), "Nothing waiting should count as on disk");
            UUID player = UUID.randomUUID();
            store.put(player, Map.of("gold", 640L));
            block(dir.resolve("accounts.json.tmp"));
            helper.assertTrue(!store.flushNowOk(), "A failed write said the stake was on disk");
            helper.assertTrue(store.dirty(), "A failed write dropped the change");
            helper.assertTrue(!Files.exists(dir.resolve("accounts.json")), "A failed write left a file");
            helper.assertTrue(!store.flushNowOk(), "The second try still cannot write, and must say so");

            Files.delete(dir.resolve("accounts.json.tmp"));
            helper.assertTrue(store.flushNowOk(), "The write did not recover once the disk was fine");
            helper.assertTrue(!store.dirty(), "A good write left the file dirty");
            String text = Files.readString(dir.resolve("accounts.json"), StandardCharsets.UTF_8);
            helper.assertTrue(text.contains(player.toString()) && text.contains("640"),
                    "The retried write lost the balance: " + text);
        } finally {
            store.close();
            deleteAll(dir);
        }
        helper.succeed();
    }

    @GameTest
    public void anUnwritableStateFileSaysFalse(GameTestHelper helper) throws Exception {
        Path dir = Files.createTempDirectory("chartercurrency-flushok-state");
        JsonStateFile<Object> state = new JsonStateFile<>(dir, "kingdoms_state.json", Object.class);
        try {
            state.bind(() -> "{\"x\": 1}");
            state.markDirty();
            block(dir.resolve("kingdoms_state.json.tmp"));
            helper.assertTrue(!state.flushNowOk(), "A failed treasury write said it was on disk");
            Files.delete(dir.resolve("kingdoms_state.json.tmp"));
            helper.assertTrue(state.flushNowOk() && Files.exists(dir.resolve("kingdoms_state.json")),
                    "The treasury write did not recover");
            helper.assertTrue(state.flushNowOk(), "Nothing waiting should count as on disk");
        } finally {
            state.close();
            deleteAll(dir);
        }
        helper.succeed();
    }

    /** What CharterPaymentProvider.flushOk returns on this server: the real files, written. */
    @GameTest
    public void theLiveFlushSaysTrueWhenTheFilesAreWritten(GameTestHelper helper) {
        Services s = Services.current;
        UUID player = UUID.randomUUID();
        s.economy.deposit(player, s.coin(), 64);
        helper.assertTrue(s.flushMoneyOk.getAsBoolean(), "The live flush said the money is not on disk");
        s.economy.withdraw(player, s.coin(), 64);
        helper.assertTrue(s.flushMoneyOk.getAsBoolean(), "The live flush failed after the clean up");
        helper.succeed();
    }
}
