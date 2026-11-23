package charter.mc.discord;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * The few Discord HTTP calls the bot makes, on the JDK's own client: no library to
 * ship. Every call is asynchronous, so none of them ever holds up the server thread.
 * A 429 is waited out and tried once more; anything else that fails is logged.
 */
public final class DiscordRest {

    static final String API = "https://discord.com/api/v10";
    private static final String USER_AGENT = "DiscordBot (https://github.com/MrPinoy123456789/MrPinoys-Mods, 1)";

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final String token;
    private final Consumer<String> warn;

    public DiscordRest(String token, Consumer<String> warn) {
        this.token = token;
        this.warn = warn;
    }

    // ---- the calls ----

    /** Replaces the bot's slash commands, in one server when {@code guildId} is set, else everywhere. */
    public CompletableFuture<JsonElement> putCommands(String applicationId, String guildId, JsonElement commands) {
        String path = guildId == null || guildId.isBlank()
                ? "/applications/" + applicationId + "/commands"
                : "/applications/" + applicationId + "/guilds/" + guildId.strip() + "/commands";
        return call("PUT", path, commands, true);
    }

    /** Acknowledges an interaction at once, so the three second window never runs out while the server thread works. */
    public CompletableFuture<JsonElement> defer(String interactionId, String interactionToken, boolean updateMessage) {
        JsonObject body = new JsonObject();
        // 6: the reply will edit the message the button is on. 5: a new reply follows, seen only by the user.
        body.addProperty("type", updateMessage ? 6 : 5);
        if (!updateMessage) {
            JsonObject data = new JsonObject();
            data.addProperty("flags", DiscordMessages.EPHEMERAL);
            body.add("data", data);
        }
        return call("POST", "/interactions/" + interactionId + "/" + interactionToken + "/callback", body, false);
    }

    /** Answers an interaction with a modal at once: a modal cannot follow an acknowledgement. */
    public CompletableFuture<JsonElement> modal(String interactionId, String interactionToken, JsonObject modal) {
        JsonObject body = new JsonObject();
        body.addProperty("type", 9);
        body.add("data", modal);
        return call("POST", "/interactions/" + interactionId + "/" + interactionToken + "/callback", body, false);
    }

    /** Puts the real reply in place of the acknowledgement. */
    public CompletableFuture<JsonElement> editReply(String applicationId, String interactionToken, JsonObject message) {
        return call("PATCH", "/webhooks/" + applicationId + "/" + interactionToken + "/messages/@original", message, false);
    }

    /** Sends a direct message to a Discord account. Fails quietly (logged) if they do not take DMs from the server's members. */
    public CompletableFuture<JsonElement> directMessage(String userId, JsonObject message) {
        JsonObject open = new JsonObject();
        open.addProperty("recipient_id", userId);
        return call("POST", "/users/@me/channels", open, true).thenCompose(channel -> {
            if (channel == null || !channel.isJsonObject() || !channel.getAsJsonObject().has("id")) {
                return CompletableFuture.completedFuture(null);
            }
            return call("POST", "/channels/" + channel.getAsJsonObject().get("id").getAsString() + "/messages", message, true);
        });
    }

    /** Members of the server whose username or nickname starts with {@code query}: up to {@code limit}. */
    public CompletableFuture<JsonElement> searchMembers(String guildId, String query, int limit) {
        String q = java.net.URLEncoder.encode(query, java.nio.charset.StandardCharsets.UTF_8);
        return call("GET", "/guilds/" + guildId.strip() + "/members/search?query=" + q + "&limit=" + limit, null, true);
    }

    /** The server's roles. */
    public CompletableFuture<JsonElement> roles(String guildId) {
        return call("GET", "/guilds/" + guildId.strip() + "/roles", null, true);
    }

    /** One member of the server, or null when they are not in it (no warning for that). */
    public CompletableFuture<JsonElement> member(String guildId, String userId) {
        return raw("GET", "/guilds/" + guildId.strip() + "/members/" + userId, true).thenApply(r -> {
            if (r == null || r.statusCode() / 100 != 2) {
                if (r != null && r.statusCode() != 404) warn.accept("Discord GET member answered " + r.statusCode() + ": " + clip(r.body()));
                return null;
            }
            return JsonParser.parseString(r.body());
        });
    }

    /**
     * Gives or takes one role. Returns the HTTP status (204 is done; 403 means the bot's own role sits below that
     * role or lacks Manage Roles), or 0 when Discord could not be reached. Nothing is logged here: the caller says
     * it once.
     */
    public CompletableFuture<Integer> setRole(String guildId, String userId, String roleId, boolean give) {
        return raw(give ? "PUT" : "DELETE", "/guilds/" + guildId.strip() + "/members/" + userId + "/roles/" + roleId, true)
                .thenApply(r -> r == null ? 0 : r.statusCode());
    }

    /** Makes a role with no permissions, not shown apart, not mentionable. Returns its id, or null. */
    public CompletableFuture<String> createRole(String guildId, String name, int colour) {
        JsonObject body = new JsonObject();
        body.addProperty("name", name);
        if (colour >= 0) body.addProperty("color", colour & 0xFFFFFF);
        body.addProperty("permissions", "0");
        body.addProperty("hoist", false);
        body.addProperty("mentionable", false);
        return call("POST", "/guilds/" + guildId.strip() + "/roles", body, true)
                .thenApply(r -> r != null && r.isJsonObject() && r.getAsJsonObject().has("id") ? r.getAsJsonObject().get("id").getAsString() : null);
    }

    /** Renames a role. True when Discord took it. */
    public CompletableFuture<Boolean> renameRole(String guildId, String roleId, String name) {
        JsonObject body = new JsonObject();
        body.addProperty("name", name);
        return call("PATCH", "/guilds/" + guildId.strip() + "/roles/" + roleId, body, true).thenApply(r -> r != null);
    }

    /** Puts a role at a position; the role that was there and those above move up. True when Discord took it. */
    public CompletableFuture<Boolean> moveRole(String guildId, String roleId, int position) {
        com.google.gson.JsonArray body = new com.google.gson.JsonArray();
        JsonObject one = new JsonObject();
        one.addProperty("id", roleId);
        one.addProperty("position", position);
        body.add(one);
        return call("PATCH", "/guilds/" + guildId.strip() + "/roles", body, true).thenApply(r -> r != null);
    }

    /** A channel message call's answer: the HTTP status (0 when nothing arrived) and the message id on success. */
    public record Posted(int status, String id, String detail) {
        public Posted(int status, String id) {
            this(status, id, "");
        }

        public boolean ok() {
            return status / 100 == 2;
        }
    }

    /** Posts a message to a channel (the duel stakes list). One wait on a 429, capped at 60 seconds, then one more try. */
    public CompletableFuture<Posted> postMessage(String channelId, JsonObject message, String reason) {
        return withBody("POST", "/channels/" + channelId.strip() + "/messages", message, reason, true, true);
    }

    /** Edits a message the bot posted. A 404 means it was deleted; the caller posts a new one. */
    public CompletableFuture<Posted> editMessage(String channelId, String messageId, JsonObject message, String reason) {
        return withBody("PATCH", "/channels/" + channelId.strip() + "/messages/" + messageId.strip(), message, reason, true, true);
    }

    /** The bot's own user id, read once from Discord; blank until known. */
    private volatile String selfId = "";

    /** True when this message, as Discord sends it, was written by {@code selfId}. Never true with no id known. */
    static boolean writtenBy(JsonElement message, String selfId) {
        if (selfId == null || selfId.isBlank() || message == null || !message.isJsonObject()) return false;
        JsonObject m = message.getAsJsonObject();
        return m.has("author") && m.get("author").isJsonObject() && m.getAsJsonObject("author").has("id")
                && selfId.equals(m.getAsJsonObject("author").get("id").getAsString());
    }

    /** Status {@link #deleteOwnMessage} gives for a message someone else wrote: it is left alone. */
    public static final int NOT_OURS = -1;

    /**
     * Deletes a message only when the bot wrote it: reads the bot's id (once) and the message, and deletes only on a
     * match. The ids come from Charter's own files, and the bot may be an administrator, so the author is checked
     * every time. Answers the delete's status, 404 for a message already gone, {@link #NOT_OURS} for someone else's,
     * or 0 when Discord could not be reached. Logs nothing.
     */
    public CompletableFuture<Integer> deleteOwnMessage(String channelId, String messageId, String reason) {
        CompletableFuture<String> me = !selfId.isEmpty() ? CompletableFuture.completedFuture(selfId)
                : raw("GET", "/users/@me", true, false).thenApply(r -> {
                    if (r == null || r.statusCode() / 100 != 2) return "";
                    try {
                        JsonElement j = JsonParser.parseString(r.body());
                        String id = j.isJsonObject() && j.getAsJsonObject().has("id") ? j.getAsJsonObject().get("id").getAsString() : "";
                        if (!id.isEmpty()) selfId = id;
                        return id;
                    } catch (RuntimeException e) {
                        return "";
                    }
                });
        String path = "/channels/" + channelId.strip() + "/messages/" + messageId.strip();
        return me.thenCompose(self -> {
            if (self.isEmpty()) return CompletableFuture.completedFuture(0);
            return raw("GET", path, true, false).thenCompose(r -> {
                if (r == null) return CompletableFuture.completedFuture(0);
                if (r.statusCode() == 404) return CompletableFuture.completedFuture(404);
                if (r.statusCode() / 100 != 2) return CompletableFuture.completedFuture(r.statusCode());
                JsonElement message;
                try {
                    message = JsonParser.parseString(r.body());
                } catch (RuntimeException e) {
                    return CompletableFuture.completedFuture(0);
                }
                if (!writtenBy(message, self)) return CompletableFuture.completedFuture(NOT_OURS);
                return deleteMessage(channelId, messageId, reason);
            });
        });
    }

    /**
     * Deletes a message the bot posted, by its id. The status Discord answered, 0 when nothing arrived; a 404 means it
     * was gone already. Logs nothing: the caller decides whether a failure matters.
     */
    public CompletableFuture<Integer> deleteMessage(String channelId, String messageId, String reason) {
        return raw("DELETE", "/channels/" + channelId.strip() + "/messages/" + messageId.strip(), true, false)
                .thenApply(response -> response == null ? 0 : response.statusCode());
    }

    /** A read that logs nothing: the status (0 when nothing arrived), the body when it read, and why it failed. */
    public record Read(int status, JsonElement body, String detail) {
        public boolean ok() {
            return status / 100 == 2 && body != null;
        }
    }

    /** The server's scheduled events (Discord's Events tab). Logs nothing; the caller says it once. */
    public CompletableFuture<Read> scheduledEvents(String guildId) {
        return raw("GET", "/guilds/" + guildId.strip() + "/scheduled-events", true, false).thenApply(r -> {
            if (r == null) return new Read(0, null, "no answer");
            if (r.statusCode() / 100 != 2) return new Read(r.statusCode(), null, clip(r.body()));
            try {
                return new Read(r.statusCode(), JsonParser.parseString(r.body()), "");
            } catch (RuntimeException e) {
                return new Read(r.statusCode(), null, "unreadable answer");
            }
        });
    }

    /**
     * Posts a message with one file attached (the What's On card and its graph), or edits {@code messageId} when it is
     * set. The body's {@code attachments} names the file as id 0. A 404 on an edit means the message was deleted.
     * Logs nothing: a refusal comes back with its status and Discord's words in {@code detail}, for the caller to say
     * once.
     */
    public CompletableFuture<Posted> sendWithFile(String channelId, String messageId, JsonObject message, String fileName,
                                                  byte[] file, String reason) {
        boolean edit = messageId != null && !messageId.isBlank();
        String path = "/channels/" + channelId.strip() + "/messages" + (edit ? "/" + messageId.strip() : "");
        return multipart(edit ? "PATCH" : "POST", path, message, fileName, file, reason, true);
    }

    private CompletableFuture<Posted> multipart(String method, String path, JsonObject body, String fileName, byte[] file,
                                                String reason, boolean mayRetry) {
        String boundary = "charter" + Long.toHexString(System.nanoTime()) + Long.toHexString(Double.doubleToLongBits(Math.random()));
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        java.nio.charset.Charset utf8 = java.nio.charset.StandardCharsets.UTF_8;
        out.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"payload_json\"\r\n"
                + "Content-Type: application/json\r\n\r\n").getBytes(utf8));
        out.writeBytes(body.toString().getBytes(utf8));
        out.writeBytes(("\r\n--" + boundary + "\r\nContent-Disposition: form-data; name=\"files[0]\"; filename=\"" + fileName
                + "\"\r\nContent-Type: image/png\r\n\r\n").getBytes(utf8));
        out.writeBytes(file);
        out.writeBytes(("\r\n--" + boundary + "--\r\n").getBytes(utf8));
        HttpRequest request = HttpRequest.newBuilder(URI.create(API + path))
                .timeout(Duration.ofSeconds(30))
                .header("User-Agent", USER_AGENT)
                .header("Authorization", "Bot " + token)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .header("X-Audit-Log-Reason", reason)
                .method(method, HttpRequest.BodyPublishers.ofByteArray(out.toByteArray()))
                .build();
        return http.sendAsync(request, HttpResponse.BodyHandlers.ofString()).thenCompose(response -> {
            int status = response.statusCode();
            if (status == 429 && mayRetry) {
                long waitMillis = Math.min(60_000L, retryAfterMillis(response.body()));
                return CompletableFuture.supplyAsync(() -> null, CompletableFuture.delayedExecutor(waitMillis, TimeUnit.MILLISECONDS))
                        .thenCompose(x -> multipart(method, path, body, fileName, file, reason, false));
            }
            if (status / 100 != 2) {
                return CompletableFuture.completedFuture(new Posted(status, null, clip(response.body())));
            }
            String id = null;
            try {
                var json = JsonParser.parseString(response.body());
                if (json.isJsonObject() && json.getAsJsonObject().has("id")) id = json.getAsJsonObject().get("id").getAsString();
            } catch (RuntimeException ignored) {
                // The id stays as the caller had it.
            }
            return CompletableFuture.completedFuture(new Posted(status, id));
        }).exceptionally(e -> new Posted(0, null, String.valueOf(e.getMessage())));
    }

    /**
     * Posts a message to a channel and logs nothing: a refusal comes back with its status and Discord's words in
     * {@code detail}, for the caller to say once (the Happy Hour ping).
     */
    public CompletableFuture<Posted> postMessageQuietly(String channelId, JsonObject message, String reason) {
        return withBody("POST", "/channels/" + channelId.strip() + "/messages", message, reason, true, false);
    }

    private CompletableFuture<Posted> withBody(String method, String path, JsonObject body, String reason, boolean mayRetry,
                                               boolean loud) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(API + path))
                .timeout(Duration.ofSeconds(15))
                .header("User-Agent", USER_AGENT)
                .header("Authorization", "Bot " + token)
                .header("Content-Type", "application/json")
                .header("X-Audit-Log-Reason", reason)
                .method(method, HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();
        return http.sendAsync(request, HttpResponse.BodyHandlers.ofString()).thenCompose(response -> {
            int status = response.statusCode();
            if (status == 429 && mayRetry) {
                long waitMillis = Math.min(60_000L, retryAfterMillis(response.body()));
                return CompletableFuture.supplyAsync(() -> null, CompletableFuture.delayedExecutor(waitMillis, TimeUnit.MILLISECONDS))
                        .thenCompose(x -> withBody(method, path, body, reason, false, loud));
            }
            if (status / 100 != 2) {
                if (loud) warn.accept("Discord " + method + " " + redact(path) + " answered " + status + ": " + clip(response.body()));
                return CompletableFuture.completedFuture(new Posted(status, null, clip(response.body())));
            }
            String id = null;
            try {
                var json = JsonParser.parseString(response.body());
                if (json.isJsonObject() && json.getAsJsonObject().has("id")) id = json.getAsJsonObject().get("id").getAsString();
            } catch (RuntimeException ignored) {
                // An edit answers with the message too; a body that does not read leaves the id as it was.
            }
            return CompletableFuture.completedFuture(new Posted(status, id));
        }).exceptionally(e -> {
            if (loud) warn.accept("Discord " + method + " " + redact(path) + " failed: " + e.getMessage());
            return new Posted(0, null, String.valueOf(e.getMessage()));
        });
    }

    // ---- plumbing ----

    /** A bodiless call that hands back the response as it is (after one wait on a 429), or null if it never arrived. */
    private CompletableFuture<HttpResponse<String>> raw(String method, String path, boolean mayRetry) {
        return raw(method, path, mayRetry, true);
    }

    /** As above; {@code loud} false logs nothing when Discord cannot be reached. */
    private CompletableFuture<HttpResponse<String>> raw(String method, String path, boolean mayRetry, boolean loud) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(API + path))
                .timeout(Duration.ofSeconds(15))
                .header("User-Agent", USER_AGENT)
                .header("Authorization", "Bot " + token)
                .header("X-Audit-Log-Reason", "Charter role sync")
                .method(method, HttpRequest.BodyPublishers.noBody())
                .build();
        return http.sendAsync(request, HttpResponse.BodyHandlers.ofString()).thenCompose(response -> {
            if (response.statusCode() == 429 && mayRetry) {
                long waitMillis = retryAfterMillis(response.body());
                return CompletableFuture.supplyAsync(() -> null, CompletableFuture.delayedExecutor(waitMillis, TimeUnit.MILLISECONDS))
                        .thenCompose(x -> raw(method, path, false, loud));
            }
            return CompletableFuture.completedFuture(response);
        }).exceptionally(e -> {
            if (loud) warn.accept("Discord " + method + " " + redact(path) + " failed: " + e.getMessage());
            return null;
        });
    }

    private CompletableFuture<JsonElement> call(String method, String path, JsonElement body, boolean authed) {
        return send(method, path, body, authed, true);
    }

    private CompletableFuture<JsonElement> send(String method, String path, JsonElement body, boolean authed, boolean mayRetry) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(API + path))
                .timeout(Duration.ofSeconds(15))
                .header("User-Agent", USER_AGENT)
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body.toString()));
        // Interaction callbacks and webhook edits are authorised by the interaction token in the path.
        if (authed) b.header("Authorization", "Bot " + token);
        return http.sendAsync(b.build(), HttpResponse.BodyHandlers.ofString()).thenCompose(response -> {
            int status = response.statusCode();
            if (status == 429 && mayRetry) {
                long waitMillis = retryAfterMillis(response.body());
                return CompletableFuture.supplyAsync(() -> null, CompletableFuture.delayedExecutor(waitMillis, TimeUnit.MILLISECONDS))
                        .thenCompose(x -> send(method, path, body, authed, false));
            }
            if (status / 100 != 2) {
                warn.accept("Discord " + method + " " + redact(path) + " answered " + status + ": " + clip(response.body()));
                return CompletableFuture.completedFuture(null);
            }
            String text = response.body();
            return CompletableFuture.completedFuture(text == null || text.isBlank() ? null : JsonParser.parseString(text));
        }).exceptionally(e -> {
            warn.accept("Discord " + method + " " + redact(path) + " failed: " + e.getMessage());
            return null;
        });
    }

    static long retryAfterMillis(String body) {
        try {
            double seconds = JsonParser.parseString(body).getAsJsonObject().get("retry_after").getAsDouble();
            return Math.max(100, Math.min(60_000, (long) (seconds * 1000)));
        } catch (RuntimeException unreadable) {
            return 1_000;
        }
    }

    /** Interaction tokens sit in some paths; they never reach the log. */
    static String redact(String path) {
        String[] parts = path.split("/");
        if (parts.length > 3 && (parts[1].equals("interactions") || parts[1].equals("webhooks"))) parts[3] = "...";
        return String.join("/", parts);
    }

    private static String clip(String s) {
        if (s == null) return "";
        return s.length() <= 300 ? s : s.substring(0, 300) + "...";
    }
}
