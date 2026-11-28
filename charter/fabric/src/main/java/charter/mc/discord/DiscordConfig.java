package charter.mc.discord;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * {@code config/charter/discord.json}: the Discord bot, off until an operator turns
 * it on. Read the suite's way: a missing file is written with the defaults, a file
 * that does not parse is left alone and Discord stays off.
 *
 * <p>The token can come from the {@code CHARTER_DISCORD_TOKEN} environment variable
 * instead of the file, so it never has to sit in a config folder that gets copied
 * around. The token is never logged.
 */
public final class DiscordConfig {

    public static final String FILE_NAME = "discord.json";
    public static final String TOKEN_ENV = "CHARTER_DISCORD_TOKEN";
    public static final String WEB_LINK_SECRET_ENV = "CHARTER_WEB_LINK_SECRET";

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    /** Nothing connects to Discord until this is true. */
    public boolean enabled = false;
    /** The bot's token from the Discord developer portal (Bot page). Blank: read CHARTER_DISCORD_TOKEN. */
    public String botToken = "";
    /**
     * The Discord server (guild) id. Set: the bot's commands appear there at once.
     * Blank: they are registered for every server the bot is in and in DMs, which
     * Discord can take up to an hour to show.
     */
    public String guildId = "";
    /**
     * Register the commands for every server and for the bot's direct messages, so a player can use /link and
     * /requests in a DM with the bot. Discord only shows server-registered commands inside that server. When
     * {@code guildId} is set as well, the old copy of the commands in that server is cleared, so nothing shows twice.
     * False: the commands exist only in the {@code guildId} server.
     */
    public boolean commandsInDms = true;
    /** Message a linked member on Discord when someone asks to join a faction they can take players in to. */
    public boolean notifyJoinRequests = true;
    /** Message every linked member of a kingdom on Discord the moment a mercenary starts raiding it. */
    public boolean notifyRaids = true;
    /** The same player asking the same faction again within this many minutes is not announced again. 0 turns it off. */
    public int applicantCooldownMinutes = 60;
    /**
     * After a member is messaged, requests that come in for the next this many minutes are held and
     * announced in one message afterwards. 0 messages every request at once.
     */
    public int quietMinutes = 10;
    /**
     * A player must link Discord before they ask to join a kingdom, accept an invite or are admitted. Admins adding
     * someone are never stopped, and members already in a kingdom stay. Only enforced while the bot is connected, so a
     * bad token never locks joining.
     */
    public boolean linkRequiredToJoin = false;
    /** At login, a player with no link gets a chat tip with a clickable Link button. */
    public boolean linkTip = true;
    /**
     * The Valor the tip promises for linking; 0 pays nothing and leaves it out of the tip. Paid once per Minecraft
     * player and once per Discord account, when the player is online, through {@link #linkRewardCommand}.
     */
    public int linkRewardValor = 20;
    /**
     * Pays the reward, run from the console: {@code {player}} is the name, {@code {run}} a key Currency uses to refuse
     * a second award. The amount is the {@code discord_link} source in Currency's earn.json. Marked paid only when the
     * command succeeds, so a missing source pays later instead of never.
     */
    public String linkRewardCommand = "chartercurrency earn {player} discord_link 0 {run}";
    /**
     * Keep linked members' Discord roles in step with Charter, from {@code discord-roles.json}: {@code off}, {@code dry}
     * (only log and report what would change) or {@code on}. Needs {@code guildId}, and the bot needs Manage Roles with
     * its role above every role it hands out.
     */
    public String roleSync = "off";
    /**
     * Which kinds of role {@code roleSync} keeps in step: any of {@code kingdoms}, {@code races}, {@code ranks} (ranks and
     * Lords' titles), {@code commoners}, {@code mercenary}, {@code prisoner}, {@code executed}. A kind left out is never
     * made, renamed, given or taken by Gord; staff manage it by hand. All of them by default.
     */
    public List<String> roleGroups = new ArrayList<>(RoleBook.GROUPS);
    /**
     * The Charter book and Admin Book on Discord: {@code /me}, {@code /inbox}, {@code /members} for linked players and
     * {@code /staff} for staff. Off by default.
     */
    public boolean book = false;
    /**
     * The Discord role that marks staff (its id: Developer Mode, Server Settings, Roles, right click, Copy Role ID).
     * {@code /staff} also needs the member's linked player to be an operator. Blank: nobody can use {@code /staff}.
     */
    public String staffRoleId = "";
    /**
     * The channel where the bot keeps the public list of duel stakes (its id). Blank: off. Read when used, so
     * {@code /charter admin reload} changes it at once.
     */
    public String stakesChannelId = "";
    /**
     * The What's On card: one message Gord keeps in {@link #whatsOnChannelId} and edits every two minutes, with who is
     * online, the Server Rounds running, the next Discord event and a graph of the last 24 hours. It never pings. Off
     * by default; read when used, so {@code /charter admin reload} turns it on or off at once.
     */
    public boolean whatsOn = false;
    /** The channel for the What's On card (its id). Blank: no card, even with {@code whatsOn} on. */
    public String whatsOnChannelId = "";
    /** The channel the card's "How to join" button opens (its id), such as #welcome. Blank: no such button. */
    public String whatsOnJoinChannelId = "";
    /**
     * One short post when a Happy Hour round starts, pinging only {@link #happyHourPingRoleId} (the opt-in Happy Hour
     * role) in {@link #happyHourPingChannelId}. Off by default; read when used, so {@code /charter admin reload} turns it
     * on or off at once.
     */
    public boolean happyHourPing = false;
    /** The Discord role the Happy Hour post pings (its id). Blank: no post. */
    public String happyHourPingRoleId = "";
    /** The channel for the Happy Hour post (its id). Blank: no post. */
    public String happyHourPingChannelId = "";
    /**
     * The Discord invite the link steps show players, such as {@code https://discord.gg/mDDWyQ9Mu8}. Shown as plain text
     * too, since Bedrock players cannot click chat. Blank: the steps leave the invite out. Read when used.
     */
    public String inviteUrl = "";
    /**
     * Where Java players connect, such as {@code 170.23.230.173:25598}, shown by {@code /discord} and in Gord's replies to
     * someone not linked yet. Blank: left out. Read when used.
     */
    public String javaAddress = "";
    /**
     * Where Bedrock players connect, as {@code host:port} (shown as "host port 19814", since Bedrock asks for the two
     * apart). Blank: left out. Read when used.
     */
    public String bedrockAddress = "";
    /**
     * The channel where Gord welcomes each new Discord member by mention (its id). Needs the Server Members intent on in
     * the Developer Portal (Bot, Privileged Gateway Intents); without it the welcome is off and the rest keeps working.
     * Blank: off. Turning it on or off waits for a restart; a new channel id is read when used.
     */
    public String welcomeChannelId = "";
    /**
     * The welcome's text, Discord markdown: {@code {mention}} is the new member, {@code {invite}}, {@code {java}} and
     * {@code {bedrock}} come from the keys above. A line naming an address that is not set is left out. Blank: the
     * built in text. Read when used.
     */
    public String welcomeMessage = "";
    /**
     * The channel where Gord keeps the kingdom tags (its id): a header and one message per kingdom listing its members
     * with race, rank and Discord mention, edited as they change and never pinging anyone. Gord only posts and edits
     * its own messages there. Blank: off. Read when used.
     */
    public String tagsChannelId = "";
    /** How long a link code from {@code /charter discord link} works. */
    public int linkCodeMinutes = 10;
    /**
     * One click linking: the link page's address (the Worker in {@code tools/linkweb}), such as
     * {@code https://link.example.com}, with no slash at the end. Players get {@code <webLinkUrl>/<token>} beside their
     * code. Blank: off, only the code. Read when used.
     */
    public String webLinkUrl = "";
    /**
     * The secret Charter and the link page share ({@code LINK_SECRET} on the Worker). Blank: read
     * CHARTER_WEB_LINK_SECRET; blank there too keeps one click linking off. Never logged. Read when used.
     */
    public String webLinkSecret = "";
    /**
     * The tickets channel (its id), named in the DM after a web link as where to ask for help. Blank: the DM leaves that
     * line out. Read when used.
     */
    public String ticketsChannelId = "";

    /** The web link secret to use: the file's, else the environment's. Blank when neither has one. */
    public String webLinkSecret(Function<String, String> env) {
        if (webLinkSecret != null && !webLinkSecret.isBlank()) return webLinkSecret.strip();
        String fromEnv = env.apply(WEB_LINK_SECRET_ENV);
        return fromEnv == null ? "" : fromEnv.strip();
    }

    /** The link page's address without a trailing slash, or blank. */
    public String webLinkBase() {
        String u = webLinkUrl == null ? "" : webLinkUrl.strip();
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u;
    }

    /** The token to use: the file's, else the environment's. Blank when neither has one. */
    public String token(Function<String, String> env) {
        if (botToken != null && !botToken.isBlank()) return botToken.strip();
        String fromEnv = env.apply(TOKEN_ENV);
        return fromEnv == null ? "" : fromEnv.strip();
    }

    /** {@code off}, {@code dry} or {@code on}. */
    public String roleMode() {
        return roleSync == null ? "off" : roleSync.strip().toLowerCase(java.util.Locale.ROOT);
    }

    public List<String> problems() {
        List<String> out = new ArrayList<>();
        if (roleGroups == null) out.add("roleGroups must be a list, such as [\"kingdoms\", \"races\"]");
        else for (String g : roleGroups) {
            if (g == null || !RoleBook.GROUPS.contains(g.strip().toLowerCase(java.util.Locale.ROOT))) {
                out.add("roleGroups has " + g + "; it may hold " + String.join(", ", RoleBook.GROUPS));
            }
        }
        if (linkCodeMinutes < 1 || linkCodeMinutes > 24 * 60) out.add("linkCodeMinutes must be 1 to 1440, was " + linkCodeMinutes);
        if (applicantCooldownMinutes < 0 || applicantCooldownMinutes > 24 * 60) out.add("applicantCooldownMinutes must be 0 to 1440, was " + applicantCooldownMinutes);
        if (quietMinutes < 0 || quietMinutes > 24 * 60) out.add("quietMinutes must be 0 to 1440, was " + quietMinutes);
        if (roleSync == null || !java.util.Set.of("off", "dry", "on").contains(roleSync.strip().toLowerCase(java.util.Locale.ROOT))) {
            out.add("roleSync must be off, dry or on, was " + roleSync);
        } else if (!roleMode().equals("off") && (guildId == null || guildId.isBlank())) {
            out.add("roleSync needs guildId");
        }
        if (whatsOnChannelId != null && !whatsOnChannelId.isBlank() && !whatsOnChannelId.strip().matches("\\d{5,25}")) {
            out.add("whatsOnChannelId must be the channel's numeric id (Developer Mode, right click the channel, Copy Channel ID), was " + whatsOnChannelId);
        }
        if (whatsOnJoinChannelId != null && !whatsOnJoinChannelId.isBlank() && !whatsOnJoinChannelId.strip().matches("\\d{5,25}")) {
            out.add("whatsOnJoinChannelId must be the channel's numeric id, was " + whatsOnJoinChannelId);
        }
        if (happyHourPingRoleId != null && !happyHourPingRoleId.isBlank() && !happyHourPingRoleId.strip().matches("\\d{5,25}")) {
            out.add("happyHourPingRoleId must be the role's numeric id, was " + happyHourPingRoleId);
        }
        if (happyHourPingChannelId != null && !happyHourPingChannelId.isBlank() && !happyHourPingChannelId.strip().matches("\\d{5,25}")) {
            out.add("happyHourPingChannelId must be the channel's numeric id, was " + happyHourPingChannelId);
        }
        if (tagsChannelId != null && !tagsChannelId.isBlank() && !tagsChannelId.strip().matches("\\d{5,25}")) {
            out.add("tagsChannelId must be the channel's numeric id, was " + tagsChannelId);
        }
        if (welcomeChannelId != null && !welcomeChannelId.isBlank() && !welcomeChannelId.strip().matches("\\d{5,25}")) {
            out.add("welcomeChannelId must be the channel's numeric id, was " + welcomeChannelId);
        }
        if (inviteUrl != null && !inviteUrl.isBlank() && !inviteUrl.strip().startsWith("https://")) {
            out.add("inviteUrl must be a full invite link starting with https://, was " + inviteUrl);
        }
        if (webLinkUrl != null && !webLinkUrl.isBlank() && !webLinkUrl.strip().matches("https://[^\\s/?#]+(/[^\\s?#]*)?")) {
            out.add("webLinkUrl must be the link page's address starting with https://, such as https://link.example.com, was " + webLinkUrl);
        }
        if (ticketsChannelId != null && !ticketsChannelId.isBlank() && !ticketsChannelId.strip().matches("\\d{5,25}")) {
            out.add("ticketsChannelId must be the channel's numeric id, was " + ticketsChannelId);
        }
        if (guildId != null && !guildId.isBlank() && !guildId.strip().matches("\\d{5,25}")) {
            out.add("guildId must be the server's numeric id (Developer Mode, right click the server, Copy Server ID), was " + guildId);
        }
        return out;
    }

    /**
     * Writes only {@code roleSync} into discord.json, keeping every other line's value as it is in the file. True when
     * it was saved.
     */
    public static boolean saveRoleSync(Path dir, String mode, Consumer<String> warn) {
        Path file = dir.resolve(FILE_NAME);
        try {
            com.google.gson.JsonObject root = com.google.gson.JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            root.addProperty("roleSync", mode);
            Path tmp = dir.resolve(FILE_NAME + ".tmp");
            Files.writeString(tmp, GSON.toJson(root) + "\n", StandardCharsets.UTF_8);
            Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (IOException | RuntimeException e) {
            warn.accept("Could not save roleSync to " + file + ": " + e.getMessage());
            return false;
        }
    }

    /** For a live reload: the file read as it is, or an exception saying why it is refused. A missing file is the defaults. */
    public static DiscordConfig check(Path dir) throws IOException {
        Path file = dir.resolve(FILE_NAME);
        if (!Files.exists(file)) return new DiscordConfig();
        DiscordConfig read;
        try {
            read = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), DiscordConfig.class);
        } catch (JsonParseException e) {
            throw new IOException(e.getMessage(), e);
        }
        if (read == null) return new DiscordConfig();
        List<String> problems = read.problems();
        if (!problems.isEmpty()) throw new IOException(String.join("; ", problems));
        return read;
    }

    public static DiscordConfig readOrCreate(Path dir, Consumer<String> info, Consumer<String> warn) {
        Path file = dir.resolve(FILE_NAME);
        if (!Files.exists(file)) {
            DiscordConfig defaults = new DiscordConfig();
            try {
                Files.createDirectories(dir);
                Files.writeString(file, GSON.toJson(defaults) + "\n", StandardCharsets.UTF_8);
                info.accept("Wrote " + file + "; Discord stays off until it is enabled there.");
            } catch (IOException e) {
                warn.accept("Could not write " + file + " (" + e.getMessage() + "); Discord stays off.");
            }
            return defaults;
        }
        DiscordConfig read;
        try {
            read = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), DiscordConfig.class);
        } catch (IOException | JsonParseException e) {
            warn.accept("Could not read " + file + " (" + e.getMessage() + "); Discord stays off. The file was left as it is.");
            return new DiscordConfig();
        }
        if (read == null) return new DiscordConfig();
        List<String> problems = read.problems();
        if (!problems.isEmpty()) {
            for (String p : problems) warn.accept(file + ": " + p);
            warn.accept("Discord stays off until " + file + " is fixed.");
            return new DiscordConfig();
        }
        return read;
    }
}
