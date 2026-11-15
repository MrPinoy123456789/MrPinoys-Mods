package charter.mc.duel;

import charter.mc.CharterMod;
import charter.mc.discord.DiscordBridge;
import charter.mc.discord.DiscordRest;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.server.MinecraftServer;

/**
 * The public list of duel stakes on Discord (owner, 2026-11-15: "a 'stakes' channel where he just keeps a public list of
 * all the stakes"). One message per duel with a stake or terms, edited when the terms end or are struck, so the channel
 * is the list. Set {@code stakesChannelId} in discord.json; blank is off.
 *
 * <p>Nothing here can block or fail a duel. A change marks its result pending in the duel record; this sends one pending
 * message at a time, at most one every {@link #SPACING_TICKS}, and keeps what Discord did not take for the next try (a
 * minute later). An edit of a message staff deleted answers 404, and a new message is posted in its place. Every post and
 * edit sets no mentions and suppresses embeds.
 */
final class DuelStakes {

    /** Ticks between two calls, so a burst of changes never meets the channel's limit of about five edits in five seconds. */
    static final int SPACING_TICKS = 30;
    static final int RETRY_TICKS = 1200;
    static final String REASON = "Charter duel stakes list";
    static final int MAX_FAILS = 3;

    private static boolean busy;
    private static long nextAt;

    private DuelStakes() {
    }

    /** The message body: the line, no mentions, no embeds. */
    static JsonObject body(String line) {
        JsonObject o = new JsonObject();
        // One duel per message keeps it far under Discord's 2000 characters; the clip only guards that.
        o.addProperty("content", line.length() > 2000 ? line.substring(0, 1997) + "..." : line);
        JsonObject mentions = new JsonObject();
        mentions.add("parse", new JsonArray());
        o.add("allowed_mentions", mentions);
        o.addProperty("flags", 4);
        return o;
    }

    /** Each tick: sends the oldest pending line when the last call has answered and the spacing has passed. */
    static void tick(MinecraftServer server, DuelRecord record, long ticks) {
        if (busy || ticks < nextAt || record == null) return;
        DiscordRest rest = DiscordBridge.stakesRest();
        if (rest == null) return;
        DuelRecord.Result r = record.firstPending();
        if (r == null) return;
        String channel = DiscordBridge.stakesChannel();
        // The text is made now, from the result as it stands, so a retry always sends the latest.
        JsonObject body = body(DuelText.stakesLine(r));
        if (r.messageId.isEmpty()) {
            // A post Discord took but whose answer was lost is not posted twice: the same nonce is refused (text review, 8).
            body.addProperty("nonce", (r.id + "-" + r.posts).substring(0, Math.min(25, (r.id + "-" + r.posts).length())));
            body.addProperty("enforce_nonce", true);
        }
        busy = true;
        nextAt = ticks + SPACING_TICKS;
        var call = r.messageId.isEmpty() ? rest.postMessage(channel, body, REASON) : rest.editMessage(channel, r.messageId, body, REASON);
        call.whenComplete((answer, error) -> server.execute(() -> {
            busy = false;
            if (answer == null || error != null || !answer.ok()) {
                if (answer != null && answer.status() == 404 && !r.messageId.isEmpty()) {
                    // Staff deleted it: post a fresh one next, with a fresh nonce.
                    r.messageId = "";
                    r.posts++;
                    record.save();
                    return;
                }
                int status = answer == null ? 0 : answer.status();
                // A refusal that will not change (400, 403) is skipped after a few tries, so it never blocks the rest.
                if ((status == 400 || status == 403) && ++r.fails >= MAX_FAILS) {
                    CharterMod.LOG.warn("Duel stakes line for duel {} refused by Discord ({}) {} times; skipped", r.id, status, r.fails);
                    r.fails = 0;
                    record.pending(r, false);
                    return;
                }
                CharterMod.LOG.warn("Duel stakes line for duel {} not sent (status {}); trying again in a minute", r.id,
                        status == 0 ? "none" : status);
                nextAt = ticks + RETRY_TICKS;
                return;
            }
            if (answer.id() != null) r.messageId = answer.id();
            r.fails = 0;
            record.pending(r, false);
        }));
    }
}
