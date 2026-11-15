package chartercurrency;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.Set;
import java.util.TreeSet;

/**
 * One line to the log and online staff the first time a Currency file cannot be written, and one when every file
 * writes again (owner, 2026-11-15: "fix currency saves"). Each file's writer reports every write it tries, from
 * its timer thread or a flush on the server thread; the lines go out on the server thread.
 */
final class SaveAlarm {

    private SaveAlarm() {}

    private static final Set<String> FAILING = new TreeSet<>();
    static volatile MinecraftServer server;

    /** A write was tried: {@code ok} says whether the file reached disk. */
    static void report(String file, boolean ok) {
        String line;
        synchronized (FAILING) {
            boolean wasFailing = !FAILING.isEmpty();
            if (ok ? !FAILING.remove(file) : !FAILING.add(file)) return;
            if (!ok && !wasFailing) {
                line = "Currency can't save " + file + ". Coin moves are undone until it can. Check the disk.";
                CharterCurrencyMod.LOG.error("SAVES FAILING: {}", line);
            } else if (ok && FAILING.isEmpty()) {
                line = "Currency saves work again.";
                CharterCurrencyMod.LOG.warn("SAVES RECOVERED: {}", line);
            } else {
                return;
            }
        }
        MinecraftServer s = server;
        if (s == null) return;
        Component text = Component.literal("[Currency] " + line)
                .withStyle(ok ? ChatFormatting.GREEN : ChatFormatting.RED);
        s.execute(() -> {
            for (ServerPlayer p : s.getPlayerList().getPlayers()) {
                if (TreasuryCommands.isOp(p.createCommandSourceStack())) p.sendSystemMessage(text);
            }
        });
    }

    /** True while any file is failing. For tests. */
    static boolean failing() {
        synchronized (FAILING) {
            return !FAILING.isEmpty();
        }
    }
}
