package charter.mc.discord;

import charter.id.PlayerId;
import charter.mc.Text;
import charter.time.Clock;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * What the bot does with a slash command or a button click. Gets the interaction
 * as Discord sent it and returns the message to show in reply; the caller has
 * already acknowledged it and edits the reply in. Runs on the server thread.
 *
 * <p>Who is acting is only ever the Discord account the interaction came from
 * (which Discord vouches for), turned into a player through the {@link LinkBook}.
 */
public final class DiscordInteractions {

    static final int TYPE_COMMAND = 2;
    static final int TYPE_COMPONENT = 3;
    static final int TYPE_MODAL_SUBMIT = 5;

    /** More pages on top of linking and join requests: the book. Returns null for an interaction it does not take. */
    public interface Extras {
        JsonObject handle(String user, JsonObject interaction);
    }

    private Extras extras;

    public DiscordInteractions withExtras(Extras extras) {
        this.extras = extras;
        return this;
    }

    /** The reply to a good /link, for the player just linked; run before the links are saved and rewards paid. */
    private Function<PlayerId, String> linkedLine;
    private java.util.function.Consumer<String> log = l -> {
    };

    /** Where each /link try is written down (the server log). */
    public DiscordInteractions withLog(java.util.function.Consumer<String> log) {
        this.log = log;
        return this;
    }

    public DiscordInteractions withLinkedLine(Function<PlayerId, String> line) {
        this.linkedLine = line;
        return this;
    }

    /** The server address line for someone not linked yet; blank when no address is set. */
    private Supplier<String> address = () -> "";

    public DiscordInteractions withAddress(Supplier<String> address) {
        this.address = address;
        return this;
    }

    /** A reply to someone who is not linked: the words, then where to connect when an address is set. */
    String unlinked(String line) {
        return DiscordBridge.withAddress(line, address.get());
    }

    private final LinkBook links;
    private final Supplier<JoinDesk> desk;
    private final Function<PlayerId, String> names;
    private final Clock clock;
    private final Runnable linksChanged;

    /**
     * @param desk         the running world's join desk, or null while Charter is not running
     * @param linksChanged called after a link is made or removed, to save the links
     */
    public DiscordInteractions(LinkBook links, Supplier<JoinDesk> desk, Function<PlayerId, String> names, Clock clock,
                               Runnable linksChanged) {
        this.links = links;
        this.desk = desk;
        this.names = names;
        this.clock = clock;
        this.linksChanged = linksChanged;
    }

    /** The Discord account that sent the interaction: {@code member.user} in a server, {@code user} in a DM. */
    public static String userId(JsonObject interaction) {
        JsonObject user = null;
        if (interaction.has("member") && interaction.getAsJsonObject("member").has("user")) {
            user = interaction.getAsJsonObject("member").getAsJsonObject("user");
        } else if (interaction.has("user")) {
            user = interaction.getAsJsonObject("user");
        }
        return user == null || !user.has("id") ? null : user.get("id").getAsString();
    }

    public static int type(JsonObject interaction) {
        return interaction.has("type") ? interaction.get("type").getAsInt() : 0;
    }

    public JsonObject handle(JsonObject interaction) {
        String user = userId(interaction);
        if (user == null) return DiscordMessages.text(Text.get("discord.unknown"));
        JsonObject data = interaction.has("data") ? interaction.getAsJsonObject("data") : new JsonObject();
        if (extras != null) {
            JsonObject taken = extras.handle(user, interaction);
            if (taken != null) return taken;
        }
        return switch (type(interaction)) {
            case TYPE_COMMAND -> command(user, string(data, "name"), data, interaction.has("guild_id") || interaction.has("member") ? "a server channel" : "a DM");
            case TYPE_COMPONENT -> click(user, string(data, "custom_id"));
            default -> DiscordMessages.text(Text.get("discord.unknown"));
        };
    }

    private JsonObject command(String user, String name, JsonObject data, String where) {
        return switch (name == null ? "" : name) {
            case "link" -> link(user, option(data, "code"), where);
            case "unlink" -> DiscordMessages.text(changed(links.unlinkDiscord(user)) ? Text.get("discord.unlinked") : unlinked(Text.get("discord.not_linked")));
            case "requests" -> list(user, null);
            default -> DiscordMessages.text(Text.get("discord.unknown"));
        };
    }

    private boolean changed(boolean changed) {
        if (changed) linksChanged.run();
        return changed;
    }

    private JsonObject link(String user, String code, String where) {
        LinkBook.Result result = links.redeem(user, code, clock.now());
        // Every try, never the code itself.
        String who = result.player() != null ? charter.mc.JoinFlow.who(names.apply(result.player()), user) : "Discord " + user;
        log.accept(charter.mc.JoinFlow.line(who, "/link in " + where + ", " + result.kind()));
        return DiscordMessages.text(switch (result.kind()) {
            case LINKED -> {
                String line = linkedLine != null ? linkedLine.apply(result.player()) : Text.get("discord.linked", "player", names.apply(result.player()));
                linksChanged.run();
                yield line;
            }
            case EXPIRED -> unlinked(Text.get("discord.link.expired"));
            case NO_SUCH_CODE -> unlinked(Text.get("discord.link.wrong"));
            case SLOW_DOWN -> Text.get("discord.link.slow_down");
        });
    }

    private JsonObject click(String user, String customId) {
        if (DiscordMessages.LIST.equals(customId)) return list(user, null);
        DiscordMessages.Click click = DiscordMessages.parse(customId);
        if (click == null) return DiscordMessages.text(Text.get("discord.unknown"));
        Optional<PlayerId> me = links.playerOf(user);
        if (me.isEmpty()) return DiscordMessages.text(unlinked(Text.get("discord.not_linked")));
        JoinDesk d = desk.get();
        if (d == null) return DiscordMessages.text(Text.get("discord.not_running"));
        if (click.askReject()) {
            return DiscordMessages.confirmReject(click.org(), click.player(), names.apply(click.player()));
        }
        JoinDesk.Answer answer = d.answer(me.get(), click.org(), click.player(), click.admit());
        return DiscordMessages.requests(d.answerable(me.get()), answer.line());
    }

    private JsonObject list(String user, String notice) {
        Optional<PlayerId> me = links.playerOf(user);
        if (me.isEmpty()) return DiscordMessages.text(unlinked(Text.get("discord.not_linked")));
        JoinDesk d = desk.get();
        if (d == null) return DiscordMessages.text(Text.get("discord.not_running"));
        return DiscordMessages.requests(d.answerable(me.get()), notice);
    }

    private static String string(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() ? null : e.getAsString();
    }

    private static String option(JsonObject data, String name) {
        if (!data.has("options")) return null;
        for (JsonElement e : data.getAsJsonArray("options")) {
            JsonObject o = e.getAsJsonObject();
            if (name.equals(string(o, "name"))) return string(o, "value");
        }
        return null;
    }
}
