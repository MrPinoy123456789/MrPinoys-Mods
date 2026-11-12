package charter.tpa;

import charter.id.OrgId;
import charter.id.PlayerId;
import charter.season.battle.Beefs;
import charter.state.CharterState;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Teleport requests between players (/tpa and /tpahere, owner, 2026-11-12). One pending request per sender: a new
 * one replaces it. A request lasts {@code tpaRequestSeconds}; the target accepts or denies. Memory only: a restart
 * forgets them, as it should for something that lives a minute.
 */
public final class TpaBook {

    /**
     * {@code here} false: the sender goes to the target (/tpa). True: the target comes to the sender (/tpahere).
     */
    public record Request(PlayerId sender, PlayerId target, boolean here, long at) {
        /** Who moves. */
        public PlayerId traveller() {
            return here ? target : sender;
        }

        /** Who they go to. */
        public PlayerId anchor() {
            return here ? sender : target;
        }
    }

    private final Map<PlayerId, Request> bySender = new LinkedHashMap<>();

    /** Records a request, replacing the sender's earlier one. */
    public Request ask(PlayerId sender, PlayerId target, boolean here, long now) {
        Request r = new Request(sender, target, here, now);
        bySender.put(sender, r);
        return r;
    }

    /** Drops requests older than {@code seconds}. */
    public void expire(long now, int seconds) {
        long limit = now - Math.max(1, seconds) * 1000L;
        bySender.values().removeIf(r -> r.at() < limit);
    }

    /** The live requests waiting on this target, newest first. */
    public List<Request> waitingOn(PlayerId target, long now, int seconds) {
        expire(now, seconds);
        List<Request> out = new ArrayList<>();
        for (Request r : bySender.values()) if (r.target().equals(target)) out.add(0, r);
        return out;
    }

    /** The request this target answers: from {@code sender} when named, else the newest. */
    public Optional<Request> find(PlayerId target, PlayerId sender, long now, int seconds) {
        List<Request> waiting = waitingOn(target, now, seconds);
        if (sender == null) return waiting.stream().findFirst();
        return waiting.stream().filter(r -> r.sender().equals(sender)).findFirst();
    }

    /** Removes a request once answered. */
    public void remove(Request r) {
        bySender.remove(r.sender(), r);
    }

    /** A player gone: their requests, sent or waiting on them, go too. */
    public void forget(PlayerId player) {
        bySender.values().removeIf(r -> r.sender().equals(player) || r.target().equals(player));
    }

    public int size() {
        return bySender.size();
    }

    /**
     * Whether these two kingdoms are at war: an outpost war either way, or an open beef war between them. A traveller
     * may not arrive on the land of a kingdom at war with theirs.
     */
    public static boolean atWar(CharterState state, OrgId a, OrgId b) {
        if (a == null || b == null || a.equals(b)) return false;
        if (state.wars.between(a, b)) return true;
        return Beefs.of(state, a).stream().anyMatch(beef -> b.equals(beef.attacker) || b.equals(beef.defender));
    }
}
