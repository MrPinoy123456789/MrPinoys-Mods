package charter.land;

import charter.history.HistoryEvent;
import charter.id.ChunkKey;
import charter.id.CoreId;
import charter.id.OrgId;

/** History events for cores and claims. */
public final class LandEvents {

    private LandEvents() {
    }

    public record NexusPlaced(long at, OrgId org, CoreId core, ChunkKey center) implements HistoryEvent {
    }

    /** An operator moved a keep to another place; the core stays the same. */
    public record KeepMoved(long at, OrgId org, CoreId core, ChunkKey fromChunk, ChunkKey toChunk) implements HistoryEvent {
    }

    /** An operator grew a keep out to a larger plot; {@code count} chunks were added and none were taken from anyone. */
    public record KeepGrown(long at, OrgId org, CoreId core, int count) implements HistoryEvent {
    }

    /** An operator shrank a keep to a smaller plot; {@code count} chunks at its edge were given up. */
    public record KeepShrunk(long at, OrgId org, CoreId core, int count) implements HistoryEvent {
    }

    /** An operator moved a keep's Nexus lodestone within the keep; the keep and its land stay where they are. */
    public record NexusMoved(long at, OrgId org, CoreId core) implements HistoryEvent {
    }

    public record CampPlanted(long at, OrgId org, CoreId core, ChunkKey center) implements HistoryEvent {
    }

    public record Claimed(long at, OrgId org, ChunkKey chunk, CoreId core) implements HistoryEvent {
    }

    public record Unclaimed(long at, OrgId org, ChunkKey chunk) implements HistoryEvent {
    }

    /** An admin kingdom claimed a chunk {@code org} held, and it passed to {@code by} (owner, 2026-11-14). */
    public record LandTaken(long at, OrgId org, OrgId by, ChunkKey chunk) implements HistoryEvent {
    }

    /** A keep fell or a camp was destroyed, and its core is gone. */
    public record CoreLost(long at, OrgId org, CoreId core, CoreKind kind, ChunkKey center) implements HistoryEvent {
    }

    /** Claims moved from one core to another after a core was lost or a link changed. */
    public record Reassigned(long at, OrgId org, CoreId from, CoreId to, int count) implements HistoryEvent {
    }

    /** Claims lost their core and went contested for the orphan grace. */
    public record Contested(long at, OrgId org, int count, long graceEndsAtSiege) implements HistoryEvent {
    }

    /** Contested claims were linked to a core again. */
    public record Rescued(long at, OrgId org, int count) implements HistoryEvent {
    }

    /** The grace ended and these claims are no longer claims. */
    public record Lapsed(long at, OrgId org, int count) implements HistoryEvent {
    }

    /** An operator moved a keep's lectern terminal within the keep's core chunk; the keep and its Nexus stay. */
    public record LecternMoved(long at, OrgId org, CoreId core) implements HistoryEvent {
    }
}
