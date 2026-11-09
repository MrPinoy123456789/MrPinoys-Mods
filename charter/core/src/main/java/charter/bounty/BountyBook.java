package charter.bounty;

import charter.id.PlayerId;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The bounty side of the state: open bounties, coin still owed to someone, the cooldowns after a claim, and the running
 * totals of the ledger. Saved as its own block, so an old save reads as an empty book. Insertion ordered collections only
 * (INVARIANTS 21). The rules live in {@link Bounties}.
 */
public final class BountyBook {

    /** Coin the server owes a player because their bank would not take it yet. Tried again every pass. */
    public static final class Owed {
        public PlayerId player;
        public long marks;
        /** {@link Bounties#KIND_REFUND}, {@link Bounties#KIND_KEPT} or {@link Bounties#KIND_HUNTER}. */
        public String kind;

        public Owed() {
        }

        public Owed(PlayerId player, long marks, String kind) {
            this.player = player;
            this.marks = marks;
            this.kind = kind;
        }
    }

    public final List<Bounty> open = new ArrayList<>();
    public final List<Owed> owed = new ArrayList<>();
    /** Wall time each player was last claimed on. No new bounty goes on them for the cooldown after it. */
    public final Map<PlayerId, Long> claimedAt = new LinkedHashMap<>();
    public long nextId = 1;

    /** Marks ever taken from posters into escrow. */
    public long posted;
    /** Marks ever taken as posting fees: gone from the world. */
    public long fees;
    /** Marks ever taken from targets' banks for a claim. */
    public long taken;
    /** Marks ever delivered to hunters. */
    public long paid;
    /** Marks of escrow ever delivered to targets who survived. */
    public long kept;
    /** Marks of escrow ever handed back to posters. */
    public long refunded;

    /** Never saved: set by any change to the ledger, so the host saves at once instead of with the world. */
    private transient boolean dirty;

    public void touched() {
        dirty = true;
    }

    /** True once after any change to the ledger. */
    public boolean takeDirty() {
        boolean was = dirty;
        dirty = false;
        return was;
    }

    public Optional<Bounty> on(PlayerId target) {
        return open.stream().filter(b -> b.target.equals(target)).findFirst();
    }

    public long held() {
        return open.stream().mapToLong(b -> b.marks).sum();
    }

    public long owedTotal() {
        return owed.stream().mapToLong(o -> o.marks).sum();
    }
}
