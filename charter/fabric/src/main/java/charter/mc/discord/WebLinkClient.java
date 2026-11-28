package charter.mc.discord;

import com.google.gson.JsonObject;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * Talks to the link page (the Worker in {@code tools/linkweb}) behind the shared secret. Every call is async and never
 * throws: a failure is logged (at most once a minute) and answers as nothing happened. Charter only ever calls out; the game
 * server takes no connection in.
 */
final class WebLinkClient {

    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    private final String base;
    private final String secret;
    private final Consumer<String> warn;
    private static volatile long lastWarn;

    WebLinkClient(String base, String secret, Consumer<String> warn) {
        this.base = base;
        this.secret = secret;
        this.warn = line -> {
            long now = System.currentTimeMillis();
            if (now - lastWarn < 60_000L) return;
            lastWarn = now;
            warn.accept(line);
        };
    }

    /** Makes a token live on the page. True when the page took it. */
    CompletableFuture<Boolean> register(WebLink.Pending p, long now) {
        return post("/api/register", WebLink.registerBody(p, now)).thenApply(r -> r != null && r.statusCode() == 200);
    }

    /** Which of these tokens, or these players' links, finished. Null on any failure. */
    CompletableFuture<List<WebLink.Done>> done(List<String> tokens, List<String> uuids, boolean all) {
        return post("/api/done", WebLink.doneBody(tokens, uuids, all))
                .thenApply(r -> r != null && r.statusCode() == 200 ? WebLink.parseDone(r.body()) : null);
    }

    /** Tells the page these finished links are handled, so it forgets them. Answers the tokens it really forgot. */
    CompletableFuture<List<String>> ack(List<String> tokens) {
        return post("/api/ack", WebLink.tokensBody(tokens))
                .thenApply(r -> r != null && r.statusCode() == 200 ? WebLink.parseAcked(r.body()) : List.<String>of());
    }

    private CompletableFuture<HttpResponse<String>> post(String path, JsonObject body) {
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(base + path))
                    .timeout(Duration.ofSeconds(15))
                    .header("Authorization", "Bearer " + secret)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
                    .build();
        } catch (IllegalArgumentException bad) {
            warn.accept("Web link: bad webLinkUrl " + base + ": " + bad.getMessage());
            return CompletableFuture.completedFuture(null);
        }
        return HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .handle((r, e) -> {
                    if (e != null) {
                        warn.accept("Web link: " + path + " failed: " + e.getMessage());
                        return null;
                    }
                    if (r.statusCode() != 200) warn.accept("Web link: " + path + " answered " + r.statusCode());
                    return r;
                });
    }
}
