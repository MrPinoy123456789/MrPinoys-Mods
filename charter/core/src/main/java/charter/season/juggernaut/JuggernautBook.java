package charter.season.juggernaut;

import charter.id.PlayerId;

import java.util.LinkedHashMap;
import java.util.Map;

/** One Juggernaut round ({@link Juggernaut}): where it is, the host, who holds the title, the clock and each player's time. */
public final class JuggernautBook {

    public boolean running;
    /** True from the start until the host is first killed: no clock, no bell, nobody scores. */
    public boolean waiting;
    public String dimension;
    /**
     * The build area the round is held in (owner, 2026-11-26: "No juggernaut in the wild (always in an area)"). Blank
     * only for a round an older version started: that one runs as it did, over the whole world.
     */
    public String area = "";
    public int x;
    public int y;
    public int z;
    /** The staff member who starts as the Juggernaut. They never score. */
    public PlayerId host;
    /** Who holds the title now, null while it is open (the next player kill in the area takes it). */
    public PlayerId holder;
    /** Minutes to the bell once the clock starts. */
    public int minutes;
    /** Minutes of overtime after the bell, fixed at the start. */
    public int overtimeMinutes;
    public long startedAt;
    /** When the host was first killed and the clock started, 0 while waiting. */
    public long clockAt;
    public long bellAt;
    /** The end of overtime: most time wins here. */
    public long capAt;
    public long lastPassAt;
    /** Whether the holder was inside the area at the last pass, for time credited at a hand-over between passes. */
    public boolean lastInArea;
    public boolean overtime;
    /** Milliseconds each player has held the title inside the area. */
    public final Map<PlayerId, Long> time = new LinkedHashMap<>();
    public PlayerId winner;
    /** "held" (the leader held the title), "time" (overtime ran out), "nobody", "stopped". */
    public String endedBy;
    public long endedAt;

    void reset() {
        running = false;
        area = "";
        waiting = false;
        overtime = false;
        lastInArea = false;
        holder = null;
        host = null;
        time.clear();
        winner = null;
        endedBy = null;
        endedAt = 0;
        clockAt = 0;
        bellAt = 0;
        capAt = 0;
    }

    /** The host saves the season book after every change it makes through {@link Juggernaut}. */
    void touched() {
    }
}
