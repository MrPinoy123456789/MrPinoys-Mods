package charter.season.hill;

import charter.id.OrgId;

import java.util.LinkedHashMap;
import java.util.Map;

/** One King of the Hill ({@link Hill}): where its flag stands, the clock, who holds it and each kingdom's time. */
public final class HillBook {

    public boolean running;
    public String name;
    public String dimension;
    public int flagX;
    public int flagY;
    public int flagZ;
    public long startedAt;
    public long bellAt;
    /** The end of overtime: most time wins here. */
    public long capAt;
    public long lastPassAt;
    public boolean overtime;
    /** The kingdom whose colour the flag stands in, null while it is still white. */
    public OrgId holder;
    /** The kingdom raising its flag, null unless the flag hangs grey. */
    public OrgId raising;
    public long raisedMillis;
    public long raiseMovedAt;
    /** Milliseconds each kingdom has held the flag in its colour. */
    public final Map<OrgId, Long> time = new LinkedHashMap<>();
    public OrgId winner;
    /** "held" (the leader held it), "time" (overtime ran out), "nobody", "stopped". */
    public String endedBy;
    public long endedAt;
    /** The block the flag replaced, as its registry id, put back when the hill is taken down. */
    public String replaced;
    /** Set by the host once the flag is standing in the world, and cleared when it has been taken down. */
    public boolean built;

    void reset() {
        running = false;
        overtime = false;
        holder = null;
        raising = null;
        raisedMillis = 0;
        raiseMovedAt = 0;
        time.clear();
        winner = null;
        endedBy = null;
        endedAt = 0;
    }

    /** The host saves the season book after every change it makes through {@link Hill}. */
    void touched() {
    }
}
