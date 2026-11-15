package charter.mc.duel;

import charter.api.PaymentPort;
import charter.mc.CharterMod;
import charter.mc.CharterRuntime;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The duel stakes in between (owner, 2026-11-14): taken from each bank when both sides are ready, paid to the winner,
 * or back to their owners on a draw, a cancel or a server stop. A payment the bank does not take now is kept and tried
 * again every minute.
 *
 * <p>The bank and this file are saved apart, so every step is ordered for a crash to lose a stake, never to mint one
 * (audit 2026-11-15, 1 and 7): a hold charges the bank and flushes it before the line is written; a payment writes the
 * line away first and only then credits and flushes. A file that does not read is moved aside, not overwritten.
 */
final class DuelEscrow {

    static final String HOLD = "duel stake";
    static final String PAY = "duel winnings";
    static final String REFUND = "duel stake back";

    /** One line: Marks held for a duel being fought ({@code held}), or owed to a player. */
    record Line(UUID player, long marks, boolean held, String reason) {
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path file;
    private final List<Line> lines = new ArrayList<>();
    /** True when the file could not be read and could not be moved aside: no holds and no saves until staff look. */
    private boolean unusable;

    DuelEscrow(Path file) {
        this.file = file;
        if (!Files.exists(file)) return;
        String text;
        try {
            text = Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            // A file that would not read this once is not corrupt: leave it be, and hold nothing until it reads.
            unusable = true;
            CharterMod.LOG.error("Duel escrow {} could not be read ({}); duels hold no stakes until it can", file, e.toString());
            return;
        }
        try {
            List<Line> read = GSON.fromJson(text, new TypeToken<List<Line>>() { }.getType());
            if (read != null) {
                for (Line line : read) {
                    if (line == null || line.player() == null || line.marks() <= 0) throw new IllegalStateException("a bad line: " + line);
                    lines.add(new Line(line.player(), line.marks(), line.held(), line.reason() == null ? REFUND : line.reason()));
                }
            }
        } catch (RuntimeException e) {
            lines.clear();
            Path aside = file.resolveSibling(file.getFileName() + ".bad-" + System.currentTimeMillis());
            try {
                Files.move(file, aside);
                CharterMod.LOG.error("Duel escrow {} did not read ({}); moved to {} for staff to pay by hand", file, e.toString(), aside);
            } catch (IOException moveFailed) {
                // Never overwrite it: duels hold nothing until staff move or fix the file (second audit, 8).
                unusable = true;
                CharterMod.LOG.error("Duel escrow {} did not read ({}) and could not be moved aside ({}); duels hold no stakes until staff fix it",
                        file, e.toString(), moveFailed.toString());
            }
        }
    }

    /**
     * Takes the stake from the player's bank and holds it. False, with nothing taken, when the bank refuses. The bank is
     * flushed before the line is saved, so a crash between the two loses the stake instead of refunding coin never taken.
     */
    boolean hold(PaymentPort port, UUID player, long marks, String reason) {
        if (marks <= 0) return true;
        if (unusable) return false;
        if (!port.chargePlayer(player, marks, reason)) return false;
        // The bank must have written the charge, and this file the line, or the stake goes straight back (second audit,
        // 6 and 7): a stake held only in memory, or a charge the bank never wrote, would mint at the next start.
        if (!port.flushOk()) {
            port.creditPlayer(player, marks, REFUND + ", the bank did not save");
            port.flushOk();
            return false;
        }
        lines.add(new Line(player, marks, true, reason));
        if (!save()) {
            lines.remove(lines.size() - 1);
            port.creditPlayer(player, marks, REFUND + ", the duel file did not save");
            port.flushOk();
            return false;
        }
        return true;
    }

    /**
     * The duel between these two is over: their held stakes go to {@code winner}, or back to each in a draw. The new
     * lines say what they are for in {@code payReason} and {@code refundReason}.
     */
    void settle(UUID red, UUID blue, UUID winner, String payReason, java.util.function.Function<UUID, String> refundReason) {
        long pot = 0;
        List<Line> back = new ArrayList<>();
        for (Line line : List.copyOf(lines)) {
            if (!line.held() || !(line.player().equals(red) || line.player().equals(blue))) continue;
            lines.remove(line);
            pot += line.marks();
            back.add(new Line(line.player(), line.marks(), false, refundReason.apply(line.player())));
        }
        if (winner != null) {
            if (pot > 0) lines.add(new Line(winner, pot, false, payReason));
        } else {
            lines.addAll(back);
        }
        save();
    }

    /** At start: anything still held was a duel the server did not finish. It goes back to its owner. */
    void refundHeld() {
        boolean changed = false;
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            if (!line.held()) continue;
            // The held line already names the duel and the opponent ("duel stake, duel mhx2k1, vs Moss"): keep that.
            String was = line.reason() == null ? HOLD : line.reason();
            lines.set(i, new Line(line.player(), line.marks(), false, was.replaceFirst("^" + HOLD, REFUND) + ", the server stopped mid duel"));
            changed = true;
        }
        if (changed) save();
    }

    /**
     * Pays every owed line the bank takes now; the rest wait for the next try. The lines leave the file before any
     * credit, and if the file cannot be written nothing is paid, so no line is ever paid twice.
     */
    void pay(CharterRuntime rt) {
        if (rt == null) return;
        List<Line> owed = lines.stream().filter(l -> !l.held()).toList();
        if (owed.isEmpty()) return;
        lines.removeAll(owed);
        if (!save()) {
            lines.addAll(owed);
            return;
        }
        List<Line> refused = new ArrayList<>();
        for (Line line : owed) {
            if (!rt.state.payment.creditPlayer(line.player(), line.marks(), line.reason())) refused.add(line);
        }
        rt.state.payment.flushOk();
        if (!refused.isEmpty()) {
            lines.addAll(refused);
            save();
        }
    }

    /** What is held and owed now, for tests. */
    List<Line> lines() {
        return List.copyOf(lines);
    }

    /** Writes the file; false when it could not be written. */
    private boolean save() {
        if (unusable) return false;
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(lines), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (IOException e) {
            CharterMod.LOG.warn("Duel escrow could not be saved to {}: {}", file, e.toString());
            return false;
        }
    }
}
