package charter.bounty;

import charter.id.PlayerId;

/** One open bounty: coin a player put on another's head, held by the server until it is claimed, survived or runs out. */
public final class Bounty {
    public long id;
    public PlayerId target;
    public PlayerId poster;
    /** Marks held in escrow for this bounty. */
    public long marks;
    /** The posting fee the poster paid on top. It went to nobody. */
    public long fee;
    /** Wall time of the post. */
    public long postedAt;
    /** Wall milliseconds the target has spent online, active and outside the spawn safe zone since the post. */
    public long activeMillis;
    /** Wall milliseconds of the war week's rest day since the post: the window waits them out. */
    public long restMillis;
}
