package charter.mc.discord;

import charter.mc.CharterMod;
import charter.mc.Text;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Gord's welcome (owner, 2026-11-26: "I need a welcome message, [@username] to mention the member by name"): when someone
 * joins the Discord server, a post in {@code welcomeChannelId} that mentions them, with the invite and the server
 * address from discord.json. Bots get none. The post may ping only that one member, never {@code @everyone} or a role.
 * The words are worked out here with no Minecraft types, so plain tests cover them.
 */
final class Welcome {

    static final String REASON = "Charter welcome";

    private Welcome() {
    }

    /** Whether the welcome is set up, which is also when the gateway asks for the Server Members intent. */
    static boolean on(DiscordConfig config) {
        return config != null && config.welcomeChannelId != null && !config.welcomeChannelId.isBlank();
    }

    /**
     * The member to welcome from a GUILD_MEMBER_ADD: their user id, or null for a bot, a broken event, or another server
     * than {@code guildId} (when that is set).
     */
    static String target(JsonObject member, String guildId) {
        if (member == null || !member.has("user") || !member.get("user").isJsonObject()) return null;
        JsonObject user = member.getAsJsonObject("user");
        if (!user.has("id") || user.get("id").isJsonNull()) return null;
        if (user.has("bot") && !user.get("bot").isJsonNull() && user.get("bot").getAsBoolean()) return null;
        String guild = guildId == null ? "" : guildId.strip();
        if (!guild.isEmpty() && member.has("guild_id") && !guild.equals(member.get("guild_id").getAsString())) return null;
        return user.get("id").getAsString();
    }

    /**
     * The welcome's words: {@code template} (or the built in one when blank) with the mention, invite and addresses put
     * in. A line that names an address with none set is dropped when no address is set at all, and becomes the plain
     * address line when only one is.
     */
    static String text(String template, String userId, String invite, String javaAddress, String bedrockAddress) {
        String t = template == null || template.isBlank() ? Text.get("discord.welcome.default") : template;
        String j = javaAddress == null ? "" : javaAddress.strip();
        String b = DiscordBridge.bedrockShown(bedrockAddress);
        String url = invite == null ? "" : invite.strip();
        List<String> out = new ArrayList<>();
        for (String line : t.split("\n", -1)) {
            boolean missing = (line.contains("{java}") && j.isEmpty()) || (line.contains("{bedrock}") && b.isEmpty());
            if (missing) {
                if (j.isEmpty() && b.isEmpty()) continue;
                line = DiscordBridge.addressLine(j, bedrockAddress);
            }
            out.add(line.replace("{mention}", "<@" + userId + ">").replace("{invite}", url)
                    .replace("{java}", j).replace("{bedrock}", b));
        }
        return String.join("\n", out);
    }

    /** The post: the words, no link previews, and only the new member may be pinged. */
    static JsonObject body(String content, String userId) {
        JsonObject o = new JsonObject();
        o.addProperty("content", content);
        JsonObject mentions = new JsonObject();
        mentions.add("parse", new JsonArray());
        JsonArray users = new JsonArray();
        users.add(userId);
        mentions.add("users", users);
        o.add("allowed_mentions", mentions);
        o.addProperty("flags", 4);
        return o;
    }

    /** On the gateway's thread: welcome this member if the welcome is on and they are not a bot. */
    static void post(DiscordRest rest, DiscordConfig config, JsonObject member) {
        if (rest == null || !on(config)) return;
        String user = target(member, config.guildId);
        if (user == null) return;
        String content = text(config.welcomeMessage, user, config.inviteUrl, config.javaAddress, config.bedrockAddress);
        rest.postMessageQuietly(config.welcomeChannelId.strip(), body(content, user), REASON).thenAccept(answer -> {
            if (!answer.ok()) CharterMod.LOG.warn("Discord welcome for {} was refused: {} {}", user, answer.status(), answer.detail());
        });
    }
}
