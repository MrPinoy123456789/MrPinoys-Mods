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
 * or back to their owners on a draw, a cancel or a server stop. Every line is written to {@code duel-escrow.json} before
 * anything is paid, so a crash mid-duel refunds the stakes at the next start. A payment the bank does not take now is
 * kept and tried again every minute.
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

    DuelEscrow(Path file) {
        this.file = file;
        try {
            if (Files.exists(file)) {
                List<Line> read = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), new TypeToken<List<Line>>() { }.getType());
                if (read != null) lines.addAll(read);
            }
        } catch (IOException | RuntimeException e) {
            CharterMod.LOG.warn("Duel escrow could not be read from {}: {}", file, e.toString());
        }
    }

    /** Takes the stake from the player's bank and holds it. False, with nothing taken, when the bank refuses. */
    boolean hold(PaymentPort port, UUID player, long marks) {
        if (marks <= 0) return true;
        if (!port.chargePlayer(player, marks, HOLD)) return false;
        lines.add(new Line(player, marks, true, HOLD));
        save();
        return true;
    }

    /** The duel between these two is over: their held stakes go to {@code winner}, or back to each in a draw. */
    void settle(UUID red, UUID blue, UUID winner) {
        long pot = 0;
        List<Line> back = new ArrayList<>();
        for (Line line : List.copyOf(lines)) {
            if (!line.held() || !(line.player().equals(red) || line.player().equals(blue))) continue;
            lines.remove(line);
            pot += line.marks();
            back.add(new Line(line.player(), line.marks(), false, REFUND));
        }
        if (winner != null) {
            if (pot > 0) lines.add(new Line(winner, pot, false, PAY));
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
            lines.set(i, new Line(line.player(), line.marks(), false, REFUND));
            changed = true;
        }
        if (changed) save();
    }

    /** Pays every owed line the bank takes now; the rest wait for the next try. */
    void pay(CharterRuntime rt) {
        if (rt == null) return;
        boolean changed = false;
        for (Line line : List.copyOf(lines)) {
            if (line.held()) continue;
            if (!rt.state.payment.creditPlayer(line.player(), line.marks(), line.reason())) continue;
            lines.remove(line);
            changed = true;
        }
        if (changed) save();
    }

    /** What is held and owed now, for tests. */
    List<Line> lines() {
        return List.copyOf(lines);
    }

    private void save() {
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(lines), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            CharterMod.LOG.warn("Duel escrow could not be saved to {}: {}", file, e.toString());
        }
    }
}
