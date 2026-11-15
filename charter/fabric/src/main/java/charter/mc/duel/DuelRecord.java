package charter.mc.duel;

import charter.mc.CharterMod;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The duel record (owner, 2026-11-15: "words with record as well as results of the fight"): every finished duel, each
 * side's tally, and the loser's terms with how long they run. Kept in {@code duel-log.json}, written atomically. Only
 * the server writes it: a result is made in {@link Duels#end} from the copy frozen when the count started, so nothing
 * typed later, and no duel that never started, ever reaches it.
 *
 * <p>The last {@link #KEPT} results are kept; a result whose loser owes terms is kept however old, so the terms record
 * stays whole. Tallies are counters and are never trimmed.
 */
final class DuelRecord {

    static final int KEPT = 500;

    /** What the loser owes, if anything. */
    enum TermState { STANDING, ENDED, STRUCK }

    /** One finished duel. Mutable only in its term and Discord fields. */
    static final class Result {
        String id;
        long at;
        UUID red;
        UUID blue;
        String redName;
        String blueName;
        String redKingdom;
        String blueKingdom;
        int redStake;
        int blueStake;
        /**
         * kill, yield, logout, ringout, pearl; backdown (called off in the count by {@link #backer}); or draw_time,
         * draw_other, draw_gone, draw_stop, draw_unfit.
         */
        String how;
        /** Who backed down in the count, and why in a few plain words ("disconnected", "walked off"). */
        UUID backer;
        String backReason = "";
        /** Null in a draw. */
        UUID winner;
        String redTerms = "";
        String blueTerms = "";
        int redDays;
        int blueDays;
        /** Whether the loser was their kingdom's Lord when they lost (their terms may bind the kingdom). */
        boolean loserLord;
        String loserLordOf = "";
        /** The loser's terms, when they owe any. */
        TermState term;
        long termUntil;
        long termEndedAt;
        String struckBy = "";
        /** Set when staff reversed the duel's coin: it then counts for nobody's wins or losses. */
        boolean reversed;
        long reversedAt;
        String reversedBy = "";
        /** The Discord stakes message, and whether it still needs posting or an edit. */
        String messageId = "";
        boolean discordPending;

        boolean draw() {
            return winner == null;
        }

        /** Called off in the count because one side backed down: stakes went back, it is nobody's win. */
        boolean backedDown() {
            return backer != null;
        }

        String backerName() {
            return backer == null ? "" : backer.equals(red) ? redName : blueName;
        }

        String otherName() {
            return backer == null ? "" : backer.equals(red) ? blueName : redName;
        }

        UUID loser() {
            return winner == null ? null : winner.equals(red) ? blue : red;
        }

        String winnerName() {
            return winner == null ? "" : winner.equals(red) ? redName : blueName;
        }

        String loserName() {
            return winner == null ? "" : winner.equals(red) ? blueName : redName;
        }

        String loserTerms() {
            return winner == null ? "" : winner.equals(red) ? blueTerms : redTerms;
        }

        int loserDays() {
            return winner == null ? 0 : winner.equals(red) ? blueDays : redDays;
        }

        int pot() {
            return redStake + blueStake;
        }

        boolean friendly() {
            return pot() == 0;
        }

        /**
         * Whether this duel goes on the public stakes list: coin moved, the loser owes terms, or someone backed down
         * (owner, 2026-11-15: "post back downs", friendly ones too, since the point is the record of backing out).
         */
        boolean listed() {
            if (backedDown()) return true;
            return !draw() && (pot() > 0 || term != null);
        }

        boolean involves(UUID player) {
            return player.equals(red) || player.equals(blue);
        }
    }

    private static final class File {
        List<Result> results = new ArrayList<>();
        Map<String, int[]> tallies = new HashMap<>();
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path path;
    private File data = new File();

    DuelRecord(Path path) {
        this.path = path;
        if (!Files.exists(path)) return;
        try {
            File read = GSON.fromJson(Files.readString(path, StandardCharsets.UTF_8), File.class);
            if (read != null) {
                if (read.results == null) read.results = new ArrayList<>();
                if (read.tallies == null) read.tallies = new HashMap<>();
                data = read;
            }
        } catch (IOException | RuntimeException e) {
            Path aside = path.resolveSibling(path.getFileName() + ".bad-" + System.currentTimeMillis());
            try {
                Files.move(path, aside);
            } catch (IOException ignored) {
                // Left where it is; the next save writes a fresh record beside nothing.
            }
            CharterMod.LOG.error("Duel record {} did not read ({}); moved to {}", path, e.toString(), aside);
        }
    }

    /** Adds a finished duel and counts it on both tallies. */
    void add(Result r) {
        data.results.add(r);
        int[] red = tally(r.red);
        int[] blue = tally(r.blue);
        if (r.backedDown()) {
            // Its own count, only for whoever backed down: not a loss and not a draw.
            (r.backer.equals(r.red) ? red : blue)[3]++;
        } else if (r.draw()) {
            red[2]++;
            blue[2]++;
        } else if (r.winner.equals(r.red)) {
            red[0]++;
            blue[1]++;
        } else {
            blue[0]++;
            red[1]++;
        }
        trim();
        save();
    }

    private int[] tally(UUID player) {
        int[] t = data.tallies.get(player.toString());
        if (t == null || t.length < 4) {
            t = t == null ? new int[4] : java.util.Arrays.copyOf(t, 4);
            data.tallies.put(player.toString(), t);
        }
        return t;
    }

    /** Staff reversed this duel: off both tallies (a win and a loss no more). */
    void unTally(Result r) {
        if (r.winner == null) return;
        int[] w = tally(r.winner);
        int[] l = tally(r.loser());
        if (w[0] > 0) w[0]--;
        if (l[1] > 0) l[1]--;
        save();
    }

    /** Wins, losses, draws and back downs, in that order. */
    int[] tallyOf(UUID player) {
        int[] t = data.tallies.get(player.toString());
        return t == null ? new int[4] : java.util.Arrays.copyOf(t, 4);
    }

    private void trim() {
        long plain = data.results.stream().filter(r -> r.term == null).count();
        for (int i = 0; i < data.results.size() && plain > KEPT; ) {
            if (data.results.get(i).term == null) {
                data.results.remove(i);
                plain--;
            } else {
                i++;
            }
        }
    }

    /** Newest first. */
    List<Result> recent(int n) {
        List<Result> out = new ArrayList<>();
        for (int i = data.results.size() - 1; i >= 0 && out.size() < n; i--) out.add(data.results.get(i));
        return out;
    }

    /** This player's duels, newest first. */
    List<Result> of(UUID player, int n) {
        List<Result> out = new ArrayList<>();
        for (int i = data.results.size() - 1; i >= 0 && out.size() < n; i--) {
            if (data.results.get(i).involves(player)) out.add(data.results.get(i));
        }
        return out;
    }

    /** Every duel with terms: standing first (soonest to end first), then ended and struck, newest first. */
    List<Result> terms() {
        List<Result> standing = new ArrayList<>();
        List<Result> done = new ArrayList<>();
        for (Result r : data.results) {
            if (r.term == TermState.STANDING) standing.add(r);
            else if (r.term != null) done.add(0, r);
        }
        standing.sort(java.util.Comparator.comparingLong(r -> r.termUntil));
        standing.addAll(done);
        return standing;
    }

    Result byId(String id) {
        for (Result r : data.results) {
            if (r.id.equalsIgnoreCase(id)) return r;
        }
        return null;
    }

    /** Every result still to post or edit on Discord, oldest first. */
    List<Result> pending() {
        return data.results.stream().filter(r -> r.discordPending).toList();
    }

    /** Standing terms whose time is up at {@code now}: they become ended. Returns them. */
    List<Result> expire(long now) {
        List<Result> out = new ArrayList<>();
        for (Result r : data.results) {
            if (r.term == TermState.STANDING && r.termUntil <= now) {
                r.term = TermState.ENDED;
                r.termEndedAt = now;
                if (r.listed()) r.discordPending = true;
                out.add(r);
            }
        }
        if (!out.isEmpty()) save();
        return out;
    }

    void save() {
        try {
            Files.createDirectories(path.getParent());
            Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(data), StandardCharsets.UTF_8);
            Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            CharterMod.LOG.warn("Duel record could not be saved to {}: {}", path, e.toString());
        }
    }
}
