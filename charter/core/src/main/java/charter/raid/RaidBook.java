package charter.raid;

import charter.id.OrgId;
import charter.id.PlayerId;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The raids' side of the state: raids running now, the shields and cooldowns they left, and Writ refunds a wallet has
 * not taken yet. Saved as its own block, so an old save reads as an empty book. Insertion ordered collections only
 * (INVARIANTS 21). The rules live in {@link Raids}.
 */
public final class RaidBook {

    /** A kingdom that cannot be raided until {@code until} (wall time). */
    public record Shield(OrgId kingdom, long until) {
    }

    /** When this raider last blew the horn on this kingdom. */
    public record Struck(PlayerId raider, OrgId kingdom, long at) {
    }

    /** A Writ owed back to a raider whose wallet refused it; tried again each pass. */
    public record Owed(PlayerId raider, long marks) {
    }

    public final List<Raid> raids = new ArrayList<>();
    public long nextId = 1;
    public final List<Shield> shields = new ArrayList<>();
    public final List<Struck> struck = new ArrayList<>();
    /** When each raider last blew the horn on anyone. */
    public final Map<PlayerId, Long> lastRaid = new LinkedHashMap<>();
    public final List<Owed> owed = new ArrayList<>();

    /** Never saved: set by any change that holds or moves coin, so the host saves at once. */
    private transient boolean dirty;

    public void touched() {
        dirty = true;
    }

    public boolean takeDirty() {
        boolean was = dirty;
        dirty = false;
        return was;
    }

    public Optional<Raid> of(PlayerId raider) {
        return raids.stream().filter(r -> r.raider.equals(raider)).findFirst();
    }

    public Optional<Raid> on(OrgId kingdom) {
        return raids.stream().filter(r -> r.kingdom.equals(kingdom)).findFirst();
    }

    public long shieldUntil(OrgId kingdom) {
        return shields.stream().filter(s -> s.kingdom().equals(kingdom)).mapToLong(Shield::until).max().orElse(0);
    }

    public void shield(OrgId kingdom, long until) {
        shields.removeIf(s -> s.kingdom().equals(kingdom));
        shields.add(new Shield(kingdom, until));
    }

    public long lastStruck(PlayerId raider, OrgId kingdom) {
        return struck.stream().filter(s -> s.raider().equals(raider) && s.kingdom().equals(kingdom)).mapToLong(Struck::at).max().orElse(0);
    }

    public void strike(PlayerId raider, OrgId kingdom, long at) {
        struck.removeIf(s -> s.raider().equals(raider) && s.kingdom().equals(kingdom));
        struck.add(new Struck(raider, kingdom, at));
        lastRaid.put(raider, at);
    }

    /** Marks held by running raids: every Writ not yet settled. */
    public long held() {
        return raids.stream().mapToLong(r -> r.writ).sum() + owed.stream().mapToLong(Owed::marks).sum();
    }
}
