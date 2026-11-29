package charter.mc.discord;

import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.CharterMod;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.org.OrgEvents;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.concurrent.CompletableFuture;

/**
 * Charter on Discord: a bot a player links their account to, so a member who may
 * take players in can see and answer their faction's join requests from Discord.
 * Off until {@code config/charter/discord.json} turns it on.
 *
 * <pre>
 *   in game    /charter discord           whether you are linked
 *              /charter discord link      a code to give the bot
 *              /charter discord unlink
 *   Discord    /link code                 links the Discord account to the player
 *              /unlink
 *              /requests                  who asks to join, with Admit and Turn away
 * </pre>
 *
 * <p>Interactions arrive on the gateway's thread. Each is acknowledged at once,
 * answered on the server thread (where all of Charter's state lives), and the
 * answer edited in over HTTP, so the server thread never waits on Discord.
 */
public final class DiscordBridge {

    private static DiscordConfig config = new DiscordConfig();
    private static LinkBook links;
    /** One click linking's tokens, while Discord is on. Server thread. */
    private static WebLink web;
    /** True while a poll of the link page is out, so polls never pile up. Server thread. */
    private static boolean webPolling;
    /** True until the first poll after a start went through: that one asks for every finished link waiting. */
    private static boolean webFirstPoll;
    /** How often to ask the link page for finished links, only while a token is out: three seconds. */
    static final int WEB_POLL_TICKS = 60;
    private static NoticeGate gate;
    private static int tickCount;
    static final int LOGIN_DELAY_TICKS = 100;
    /** Players who logged in, and the tick their link tip or reward is due. Server thread only. */
    private static final java.util.Map<java.util.UUID, Integer> atLogin = new java.util.HashMap<>();
    private static Path configDir;
    private static volatile RoleSync roles;
    /** The staff pages, one per server start, so a confirm waiting for its Yes is kept. */
    private static DiscordStaff staff;
    private static long startedAt;
    private static Path linksDir;
    private static volatile DiscordRest rest;
    private static DiscordGateway gateway;
    private static volatile DiscordInteractions interactions;
    private static volatile String applicationId;
    /** True from the gateway's READY until a fatal close or the server stopping: only then is the join gate enforced. */
    private static volatile boolean connected;

    private DiscordBridge() {
    }

    public static void register() {
        configDir = FabricLoader.getInstance().getConfigDir().resolve(CharterMod.MOD_ID);
        config = DiscordConfig.readOrCreate(configDir, CharterMod.LOG::info, CharterMod.LOG::warn);
        ServerLifecycleEvents.SERVER_STARTED.register(DiscordBridge::start);
        ServerLifecycleEvents.AFTER_SAVE.register((s, flush, force) -> saveLinks());
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> stop());
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.JOIN.register((handler, sender, s) -> {
            remind(handler.player);
            // The tip and the reward wait a few seconds, so they land after the join messages instead of under them.
            atLogin.put(handler.player.getUUID(), tickCount + LOGIN_DELAY_TICKS);
        });
        ServerTickEvents.END_SERVER_TICK.register(s -> {
            ++tickCount;
            if (!atLogin.isEmpty()) loginTips(s);
            if (tickCount % 200 == 0) sendDigests();
            if (tickCount % 72_000 == 0 && roles != null) roles.forget();
            if (tickCount % 600 == 0) sweepRoles();
            if (rest != null) WhatsOn.tick(s, tickCount, rest, config);
            if (rest != null) HappyHourPing.tick(s, tickCount, rest, config);
            if (rest != null) TagsChannel.tick(s, tickCount, rest, config, links);
            if (tickCount % WEB_POLL_TICKS == 0) pollWeb(s);
        });
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> dispatcher.register(
                Commands.literal("charter").then(Commands.literal("discord")
                        .executes(DiscordBridge::status)
                        .then(Commands.literal("link").executes(DiscordBridge::issueCode))
                        .then(Commands.literal("confirm").executes(DiscordBridge::confirmSwap))
                        .then(Commands.literal("unlink").executes(DiscordBridge::unlink))
                        .then(Commands.literal("notify")
                                .then(Commands.literal("on").executes(ctx -> notify(ctx, true)))
                                .then(Commands.literal("off").executes(ctx -> notify(ctx, false)))))));
        // /discord for anyone (owner, 2026-11-26: "add /discord").
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> dispatcher.register(
                Commands.literal("discord").executes(DiscordBridge::invite)));
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> dispatcher.register(
                Commands.literal("charter").then(Commands.literal("admin").requires(charter.mc.CharterPerms::admin)
                        .then(Commands.literal("discord")
                                .then(Commands.literal("link")
                                        .then(Commands.argument("player", StringArgumentType.string())
                                                .suggests((c, b) -> SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(), b))
                                                .then(Commands.argument("discord", StringArgumentType.greedyString())
                                                        .executes(DiscordBridge::adminLink))))
                                .then(Commands.literal("unlink")
                                        .then(Commands.argument("player", StringArgumentType.string())
                                                .suggests((c, b) -> SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(), b))
                                                .executes(DiscordBridge::adminUnlink)))
                                .then(Commands.literal("sync")
                                        .then(Commands.literal("all").executes(DiscordBridge::adminSyncAll))
                                        .then(Commands.argument("player", StringArgumentType.string())
                                                .suggests((c, b) -> SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(), b))
                                                .executes(DiscordBridge::adminSync)
                                                .then(Commands.literal("real").executes(DiscordBridge::adminSyncReal))))
                                .then(Commands.literal("rolesync")
                                        .then(Commands.literal("dry").executes(ctx -> adminRoleMode(ctx, "dry")))
                                        .then(Commands.literal("on").executes(ctx -> adminRoleMode(ctx, "on"))))
                                .then(Commands.literal("roles").executes(DiscordBridge::adminRoles))
                                .then(Commands.literal("who")
                                        .then(Commands.argument("player", StringArgumentType.string())
                                                .suggests((c, b) -> SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(), b))
                                                .executes(DiscordBridge::adminWho)))))));
    }

    /** True while the bot is set up and running. */
    /** The REST client and the duel stakes channel, when the bot is running and the channel is set; else null. */
    public static DiscordRest stakesRest() {
        DiscordConfig c = config;
        return rest != null && c != null && c.stakesChannelId != null && !c.stakesChannelId.isBlank() ? rest : null;
    }

    public static String stakesChannel() {
        DiscordConfig c = config;
        return c == null || c.stakesChannelId == null ? "" : c.stakesChannelId.strip();
    }

    public static boolean on() {
        return links != null;
    }

    // ---- lifecycle ----

    private static void start(MinecraftServer server) {
        String token = config.token(System::getenv);
        if (!config.enabled) {
            CharterMod.LOG.info("Discord is off (config/charter/{}).", DiscordConfig.FILE_NAME);
            return;
        }
        if (token.isEmpty()) {
            CharterMod.LOG.warn("Discord is enabled but has no bot token (botToken in {} or {}); it stays off.",
                    DiscordConfig.FILE_NAME, DiscordConfig.TOKEN_ENV);
            return;
        }
        linksDir = CharterServer.charterDir(server);
        links = new LinkBook(new SecureRandom(), config.linkCodeMinutes * 60_000L);
        links.load(linksDir, CharterMod.LOG::warn);
        web = new WebLink(new SecureRandom(), config.linkCodeMinutes * 60_000L);
        web.load(linksDir, CharterMod.LOG::warn, System.currentTimeMillis());
        webPolling = false;
        webFirstPoll = true;
        gate = new NoticeGate(config.applicantCooldownMinutes, config.quietMinutes);
        gate.load(linksDir, CharterMod.LOG::warn);
        rest = new DiscordRest(token, CharterMod.LOG::warn);
        WhatsOn.start(linksDir);
        HappyHourPing.start(linksDir);
        TagsChannel.start(linksDir);
        charter.mc.ActAs.linkSteps = id -> linkSteps(id, "join refused, no Discord link, shown link steps");
        if (!config.roleMode().equals("off")) {
            RoleMap map = RoleMap.readOrCreate(configDir, CharterMod.LOG::info, CharterMod.LOG::warn);
            if (map != null) {
                RoleBook book = new RoleBook();
                book.load(linksDir, CharterMod.LOG::warn);
                book.limitTo(config.roleGroups);
                CharterMod.LOG.info("Discord role sync keeps " + String.join(", ", config.roleGroups) + " in step.");
                roles = new RoleSync(rest, config.guildId, config.roleMode().equals("dry"), map, book, linksDir, CharterMod.LOG::info, CharterMod.LOG::warn);
                roles.names(id -> CharterServer.running() ? CharterServer.runtime().describe.player(id) : id.value().toString());
                links.onUnlinked((player, discord) -> {
                    RoleSync r = roles;
                    if (r != null) r.cleared(player, discord);
                });
            }
        }
        interactions = new DiscordInteractions(links, DiscordBridge::desk,
                id -> CharterServer.running() ? CharterServer.runtime().describe.player(id) : Text.get("name.someone"),
                System::currentTimeMillis, DiscordBridge::linksChanged).withExtras(DiscordBridge::bookPages)
                .withLinkedLine(DiscordBridge::justLinked).withAddress(DiscordBridge::addressLine).withLog(CharterMod.LOG::info);
        startedAt = System.currentTimeMillis();
        CharterServer.runtime().state.history.listen(entry -> {
            if (entry.event() instanceof OrgEvents.Asked asked) toldOfRequest(asked);
            if (entry.event() instanceof OrgEvents.Joined joined) toldOfJoin(joined);
            if (entry.event() instanceof charter.raid.RaidEvents.RaidStarted raid) toldOfRaid(raid);
            if (entry.event() instanceof charter.season.SeasonEvents.OutpostHorned horn) toldOfHorn(horn);
        });
        gateway = new DiscordGateway(token, new DiscordGateway.Listener() {
            @Override
            public void ready(String app, String botName) {
                boolean first = applicationId == null;
                applicationId = app;
                connected = true;
                if (first && roles != null) {
                    RoleSync r = roles;
                    r.loadRoles().thenRun(() -> server.execute(DiscordBridge::sweepRoles));
                }
                if (first) {
                    boolean oneServer = config.guildId != null && !config.guildId.isBlank();
                    if (config.commandsInDms || !oneServer) {
                        // Everywhere, DMs included. Clear the server's own copy so the commands do not show twice.
                        rest.putCommands(app, "", DiscordMessages.commands(config.book));
                        if (oneServer) rest.putCommands(app, config.guildId, new com.google.gson.JsonArray());
                    } else {
                        rest.putCommands(app, config.guildId, DiscordMessages.commands(config.book));
                        // The application is Charter's alone: with the commands in one server, clear any
                        // global ones (a bot this application used to run left its own there).
                        rest.putCommands(app, "", new com.google.gson.JsonArray());
                    }
                    CharterMod.LOG.info("Discord connected as {}; {} linked player(s).", botName, links.size());
                }
            }

            @Override
            public void interaction(JsonObject interaction) {
                answer(server, interaction);
            }

            @Override
            public void stopped(int code) {
                connected = false;
            }

            @Override
            public void memberJoined(JsonObject member) {
                Welcome.post(rest, config, member);
            }
        }, CharterMod.LOG::info, CharterMod.LOG::warn).withIntents(Welcome.on(config) ? DiscordGateway.GUILD_MEMBERS : 0);
        gateway.start();
        if (config.linkRequiredToJoin) {
            LinkBook book = links;
            CharterServer.runtime().state.joinGate = p -> !connected || book.discordOf(p).isPresent();
            CharterMod.LOG.info("Discord: joining a kingdom needs a linked account (once the bot is connected).");
        }
    }

    /** What a live reload of discord.json did: the keys it changed, and the changed keys that wait for a restart. */
    public record Reloaded(java.util.List<String> changed, java.util.List<String> restart) {
    }

    /**
     * {@code /charter admin reload}: takes the keys of a checked discord.json that are read when used, and the role sync
     * groups and dry or on mode when role sync is running. The bot, its token, the server, the slash commands, the link
     * code length and the notice timers are set up once at start; a change to one of those is listed for a restart.
     */
    public static Reloaded reload(DiscordConfig fresh) {
        java.util.List<String> changed = new java.util.ArrayList<>();
        java.util.List<String> restart = new java.util.ArrayList<>();
        DiscordConfig old = config;
        // Read when used.
        if (old.notifyJoinRequests != fresh.notifyJoinRequests) changed.add(line("notifyJoinRequests", old.notifyJoinRequests, fresh.notifyJoinRequests));
        if (old.notifyRaids != fresh.notifyRaids) changed.add(line("notifyRaids", old.notifyRaids, fresh.notifyRaids));
        if (old.linkTip != fresh.linkTip) changed.add(line("linkTip", old.linkTip, fresh.linkTip));
        if (old.linkRewardValor != fresh.linkRewardValor) changed.add(line("linkRewardValor", old.linkRewardValor, fresh.linkRewardValor));
        if (!java.util.Objects.equals(old.linkRewardCommand, fresh.linkRewardCommand)) changed.add(line("linkRewardCommand", old.linkRewardCommand, fresh.linkRewardCommand));
        if (!java.util.Objects.equals(old.staffRoleId, fresh.staffRoleId)) changed.add(line("staffRoleId", old.staffRoleId, fresh.staffRoleId));
        if (!java.util.Objects.equals(old.stakesChannelId, fresh.stakesChannelId)) changed.add(line("stakesChannelId", old.stakesChannelId, fresh.stakesChannelId));
        old.stakesChannelId = fresh.stakesChannelId;
        if (old.whatsOn != fresh.whatsOn) changed.add(line("whatsOn", old.whatsOn, fresh.whatsOn));
        if (!java.util.Objects.equals(old.whatsOnChannelId, fresh.whatsOnChannelId)) changed.add(line("whatsOnChannelId", old.whatsOnChannelId, fresh.whatsOnChannelId));
        if (!java.util.Objects.equals(old.whatsOnJoinChannelId, fresh.whatsOnJoinChannelId)) changed.add(line("whatsOnJoinChannelId", old.whatsOnJoinChannelId, fresh.whatsOnJoinChannelId));
        if (old.whatsOn != fresh.whatsOn || !java.util.Objects.equals(old.whatsOnChannelId, fresh.whatsOnChannelId)
                || !java.util.Objects.equals(old.whatsOnJoinChannelId, fresh.whatsOnJoinChannelId)) WhatsOn.retrySoon();
        if (old.happyHourPing != fresh.happyHourPing) changed.add(line("happyHourPing", old.happyHourPing, fresh.happyHourPing));
        if (!java.util.Objects.equals(old.happyHourPingRoleId, fresh.happyHourPingRoleId)) changed.add(line("happyHourPingRoleId", old.happyHourPingRoleId, fresh.happyHourPingRoleId));
        if (!java.util.Objects.equals(old.happyHourPingChannelId, fresh.happyHourPingChannelId)) changed.add(line("happyHourPingChannelId", old.happyHourPingChannelId, fresh.happyHourPingChannelId));
        if (old.happyHourPing != fresh.happyHourPing || !java.util.Objects.equals(old.happyHourPingRoleId, fresh.happyHourPingRoleId)
                || !java.util.Objects.equals(old.happyHourPingChannelId, fresh.happyHourPingChannelId)) HappyHourPing.retrySoon();
        old.happyHourPing = fresh.happyHourPing;
        old.happyHourPingRoleId = fresh.happyHourPingRoleId;
        old.happyHourPingChannelId = fresh.happyHourPingChannelId;
        old.whatsOn = fresh.whatsOn;
        old.whatsOnChannelId = fresh.whatsOnChannelId;
        old.whatsOnJoinChannelId = fresh.whatsOnJoinChannelId;
        old.notifyJoinRequests = fresh.notifyJoinRequests;
        old.notifyRaids = fresh.notifyRaids;
        old.linkTip = fresh.linkTip;
        old.linkRewardValor = fresh.linkRewardValor;
        old.linkRewardCommand = fresh.linkRewardCommand;
        old.staffRoleId = fresh.staffRoleId;
        if (!java.util.Objects.equals(old.inviteUrl, fresh.inviteUrl)) changed.add(line("inviteUrl", old.inviteUrl, fresh.inviteUrl));
        old.inviteUrl = fresh.inviteUrl;
        if (!java.util.Objects.equals(old.javaAddress, fresh.javaAddress)) changed.add(line("javaAddress", old.javaAddress, fresh.javaAddress));
        old.javaAddress = fresh.javaAddress;
        if (!java.util.Objects.equals(old.bedrockAddress, fresh.bedrockAddress)) changed.add(line("bedrockAddress", old.bedrockAddress, fresh.bedrockAddress));
        old.bedrockAddress = fresh.bedrockAddress;
        if (!java.util.Objects.equals(old.webLinkUrl, fresh.webLinkUrl)) changed.add(line("webLinkUrl", old.webLinkUrl, fresh.webLinkUrl));
        old.webLinkUrl = fresh.webLinkUrl;
        // The secret is never shown, only whether it is set.
        if (!java.util.Objects.equals(old.webLinkSecret, fresh.webLinkSecret)) {
            changed.add(line("webLinkSecret", blankOrSet(old.webLinkSecret), blankOrSet(fresh.webLinkSecret)));
        }
        old.webLinkSecret = fresh.webLinkSecret;
        if (!java.util.Objects.equals(old.ticketsChannelId, fresh.ticketsChannelId)) changed.add(line("ticketsChannelId", old.ticketsChannelId, fresh.ticketsChannelId));
        old.ticketsChannelId = fresh.ticketsChannelId;
        // The intent is asked for at connect: switching the welcome on or off waits for a restart, a new channel does not.
        if (Welcome.on(old) != Welcome.on(fresh)) restart.add("welcomeChannelId");
        else if (!java.util.Objects.equals(old.welcomeChannelId, fresh.welcomeChannelId)) {
            changed.add(line("welcomeChannelId", old.welcomeChannelId, fresh.welcomeChannelId));
            old.welcomeChannelId = fresh.welcomeChannelId;
        }
        if (!java.util.Objects.equals(old.welcomeMessage, fresh.welcomeMessage)) changed.add(line("welcomeMessage", old.welcomeMessage, fresh.welcomeMessage));
        old.welcomeMessage = fresh.welcomeMessage;
        if (!java.util.Objects.equals(old.tagsChannelId, fresh.tagsChannelId)) {
            changed.add(line("tagsChannelId", old.tagsChannelId, fresh.tagsChannelId));
            TagsChannel.retrySoon();
        }
        old.tagsChannelId = fresh.tagsChannelId;
        // Role sync: dry and on swap live, as /charter admin discord rolesync does; off to on or back is a restart.
        RoleSync r = roles;
        boolean resweep = false;
        if (!old.roleMode().equals(fresh.roleMode())) {
            if (r != null && !fresh.roleMode().equals("off")) {
                r.setDryRun(fresh.roleMode().equals("dry"));
                changed.add(line("roleSync", old.roleSync, fresh.roleSync));
                old.roleSync = fresh.roleSync;
                resweep = true;
            } else {
                restart.add("roleSync");
            }
        }
        if (!new java.util.ArrayList<>(old.roleGroups).equals(new java.util.ArrayList<>(fresh.roleGroups))) {
            if (r != null) {
                r.book().limitTo(fresh.roleGroups);
                changed.add(line("roleGroups", old.roleGroups, fresh.roleGroups));
                old.roleGroups = new java.util.ArrayList<>(fresh.roleGroups);
                resweep = true;
            } else {
                restart.add("roleGroups");
            }
        }
        if (resweep && r != null && r.ready() && links != null) {
            r.forget();
            sweepRoles();
        }
        // Set up once at start.
        if (old.enabled != fresh.enabled) restart.add("enabled");
        if (!java.util.Objects.equals(old.botToken, fresh.botToken)) restart.add("botToken");
        if (!java.util.Objects.equals(old.guildId, fresh.guildId)) restart.add("guildId");
        if (old.commandsInDms != fresh.commandsInDms) restart.add("commandsInDms");
        if (old.book != fresh.book) restart.add("book");
        if (old.linkRequiredToJoin != fresh.linkRequiredToJoin) restart.add("linkRequiredToJoin");
        if (old.linkCodeMinutes != fresh.linkCodeMinutes) restart.add("linkCodeMinutes");
        if (old.applicantCooldownMinutes != fresh.applicantCooldownMinutes) restart.add("applicantCooldownMinutes");
        if (old.quietMinutes != fresh.quietMinutes) restart.add("quietMinutes");
        return new Reloaded(changed, restart);
    }

    private static String blankOrSet(String secret) {
        return secret == null || secret.isBlank() ? "blank" : "set";
    }

    private static String line(String key, Object was, Object now) {
        return "discord " + key + ": " + was + " to " + now;
    }

    /** The join gate is being enforced right now. */
    public static boolean gateOn() {
        return config.linkRequiredToJoin && connected && links != null;
    }

    private static void stop() {
        staff = null;
        roles = null;
        connected = false;
        if (CharterServer.running()) CharterServer.runtime().state.joinGate = p -> true;
        if (gateway != null) gateway.stop();
        saveLinks();
        WhatsOn.stop();
        HappyHourPing.stop();
        TagsChannel.stop();
        charter.mc.ActAs.linkSteps = p -> null;
        gateway = null;
        rest = null;
        interactions = null;
        links = null;
        web = null;
        gate = null;
        linksDir = null;
        applicationId = null;
    }

    private static void saveLinks() {
        if (links != null && linksDir != null) links.save(linksDir, CharterMod.LOG::warn);
    }

    private static JoinDesk desk() {
        if (!CharterServer.running()) return null;
        CharterRuntime rt = CharterServer.runtime();
        return new JoinDesk(rt.state, rt.engine, rt.describe);
    }

    // ---- Discord to the game ----

    /** On the gateway thread: acknowledge, work it out on the server thread, edit the answer in. */
    private static void answer(MinecraftServer server, JsonObject interaction) {
        DiscordRest r = rest;
        String app = applicationId;
        if (r == null || app == null) return;
        String id = interaction.get("id").getAsString();
        String token = interaction.get("token").getAsString();
        int type = DiscordInteractions.type(interaction);
        boolean click = type == DiscordInteractions.TYPE_COMPONENT;
        if (click && config.book) {
            // A button that opens a modal must answer with the modal itself, at once, before any acknowledgement.
            String customId = interaction.getAsJsonObject("data").get("custom_id").getAsString();
            JsonObject modal = customId.startsWith("cb:m:") ? DiscordBook.modal(customId)
                    : customId.startsWith("cs:m:") ? DiscordStaff.modal(customId) : null;
            if (modal != null) {
                r.modal(id, token, modal);
                return;
            }
        }
        boolean update = click || (type == DiscordInteractions.TYPE_MODAL_SUBMIT && interaction.has("message"));
        var deferred = r.defer(id, token, update);
        CompletableFuture<JsonObject> reply = new CompletableFuture<>();
        CompletableFuture<CompletableFuture<JsonObject>> followUp = new CompletableFuture<>();
        server.execute(() -> {
            try {
                DiscordInteractions handler = interactions;
                reply.complete(handler == null ? DiscordMessages.text(Text.get("discord.not_running")) : handler.handle(interaction));
            } catch (RuntimeException e) {
                CharterMod.LOG.warn("Discord interaction failed", e);
                reply.complete(DiscordMessages.text(Text.get("discord.failed")));
            }
            DiscordStaff s = staff;
            followUp.complete(s == null ? null : s.takeLater());
        });
        deferred.thenCombine(reply, (ack, message) -> message).thenCompose(message -> r.editReply(app, token, message))
                .thenCombine(followUp, (x, later) -> later)
                .thenCompose(later -> later == null ? CompletableFuture.completedFuture(null)
                        : later.exceptionally(e -> DiscordMessages.text(Text.get("discord.failed"))).thenCompose(m -> r.editReply(app, token, m)));
    }

    // ---- the game to Discord ----

    /** On the server thread: a player asked to join; message each linked member who may answer. */
    private static void toldOfRequest(OrgEvents.Asked asked) {
        if (!config.notifyJoinRequests || links == null || rest == null) return;
        JoinDesk d = desk();
        if (d == null) return;
        String notice = Text.get("notice.asked", "player", CharterServer.runtime().describe.player(asked.player()),
                "org", CharterServer.runtime().describe.org(asked.org()));
        long now = System.currentTimeMillis();
        if (!gate.worthTelling(asked.player(), asked.org(), now)) return;
        for (PlayerId member : d.answerers(asked.org())) {
            if (links.discordOf(member).isEmpty()) continue;
            if (gate.forMember(member, now) != NoticeGate.Verdict.SEND) continue;
            links.discordOf(member).ifPresent(user -> rest.directMessage(user, DiscordMessages.requests(d.answerable(member), notice)));
        }
    }

    /** On the server thread: someone came into a kingdom with no link while the gate is on, so an admin added them. Say so. */
    private static void toldOfJoin(OrgEvents.Joined joined) {
        if (!gateOn() || links.discordOf(joined.player()).isPresent() || !CharterServer.running()) return;
        var rt = CharterServer.runtime();
        if (joined.from() != null && rt.state.root(joined.from()).equals(rt.state.root(joined.org()))) return;
        MinecraftServer server = CharterServer.server();
        if (server == null) return;
        String line = Text.get("discord.joined_unlinked", "player", rt.describe.player(joined.player()), "kingdom", rt.describe.org(joined.org()));
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (charter.mc.CharterPerms.admin(p)) p.sendSystemMessage(Component.literal(line).withStyle(ChatFormatting.GRAY));
        }
        ServerPlayer joiner = server.getPlayerList().getPlayer(joined.player().value());
        if (joiner != null) remind(joiner);
    }

    /** On login: a kingdom member with no link is told how to link, while the gate is on. */
    private static void remind(ServerPlayer player) {
        if (!gateOn() || !CharterServer.running()) return;
        PlayerId id = new PlayerId(player.getUUID());
        if (links.discordOf(id).isPresent() || CharterServer.runtime().state.membership(id).isEmpty()) return;
        String line = Text.get("discord.link_reminder");
        player.sendOverlayMessage(Component.literal(line).withStyle(ChatFormatting.GOLD));
        // With the login tip on, the tip carries the chat line and the button.
        if (config.linkTip) return;
        player.sendSystemMessage(Component.literal(line).withStyle(ChatFormatting.GOLD)
                .withStyle(s -> s.withClickEvent(new ClickEvent.SuggestCommand("/charter discord link"))));
    }

    /** Due login tips: a player with no link gets the tip; a linked player still owed the reward gets paid. */
    private static void loginTips(MinecraftServer server) {
        var due = atLogin.entrySet().iterator();
        while (due.hasNext()) {
            var e = due.next();
            if (e.getValue() > tickCount) continue;
            due.remove();
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p == null || links == null || !CharterServer.running()) continue;
            PlayerId id = new PlayerId(p.getUUID());
            WebLink.Swap swap = web == null ? null : web.swapFor(id, System.currentTimeMillis());
            if (swap != null) p.sendSystemMessage(swapLine(swap.username(), links.discordOf(id).orElse("")));
            if (links.discordOf(id).isPresent()) {
                flow(id, "login, already linked");
                payLinkReward(server, p);
            } else if (needsSteps(p)) {
                String url = webUrlFor(id);
                if (url == null) p.sendSystemMessage(stepsLine(linkSteps(id, "login, shown link steps")));
                else {
                    // The web link first, the code as the fallback for anyone who would rather type /link.
                    p.sendSystemMessage(webLine(url));
                    p.sendSystemMessage(Component.literal(orCode(config.inviteUrl, code(id, "login, shown the web link and link steps")))
                            .withStyle(ChatFormatting.GRAY));
                }
            } else {
                flow(id, "login, not linked, no link steps (" + noStepsWhy(p) + ")");
                if (config.linkTip) p.sendSystemMessage(linkTip(config.linkRewardValor));
            }
        }
    }

    /**
     * While joining needs a link: a player not linked, in no kingdom yet and not an admin is shown the steps at every
     * login until they link (owner, 2026-11-23: "join, told to link, link, told how to join a kingdom").
     */
    private static boolean needsSteps(ServerPlayer p) {
        if (!gateOn() || !CharterServer.running() || charter.mc.CharterPerms.admin(p)) return false;
        PlayerId id = new PlayerId(p.getUUID());
        return links.discordOf(id).isEmpty() && CharterServer.runtime().state.membership(id).isEmpty();
    }

    /** Why a player who is not linked was not shown the link steps at login. */
    private static String noStepsWhy(ServerPlayer p) {
        if (!gateOn()) return "joining needs no link";
        if (charter.mc.CharterPerms.admin(p)) return "admin";
        return "in a kingdom";
    }

    /** The player's name, and their Discord account when linked, for a join flow line. */
    private static String who(PlayerId id) {
        String name = CharterServer.running() ? CharterServer.runtime().describe.player(id) : id.value().toString();
        return charter.mc.JoinFlow.who(name, links == null ? null : links.discordOf(id).orElse(null));
    }

    /** One join flow line in the server log. */
    private static void flow(PlayerId id, String step) {
        CharterMod.LOG.info(charter.mc.JoinFlow.line(who(id), step));
    }

    /** The player's code for this step (kept or new), logged as one join flow line. Never logs the code. */
    private static String code(PlayerId id, String step) {
        long now = System.currentTimeMillis();
        boolean kept = links.hasCode(id, now);
        String code = links.codeFor(id, now);
        flow(id, step + ", " + charter.mc.JoinFlow.code(kept));
        return code;
    }

    /** A brand new code the player asked for; the old one stops working. Logged as one join flow line. */
    private static String asked(PlayerId id, String step) {
        String code = links.issue(id, System.currentTimeMillis());
        flow(id, step + ", code new (asked)");
        return code;
    }

    /**
     * The two steps to link, with this player's code (their live one when it has time left, so the code they read at
     * login still works at a refused join) and the invite. Null while joining needs no link or they are linked.
     */
    public static String linkStepsFor(PlayerId player) {
        return linkSteps(player, "shown link steps");
    }

    /** As {@link #linkStepsFor}, logging the step as one join flow line. */
    private static String linkSteps(PlayerId player, String step) {
        if (!gateOn() || links.discordOf(player).isPresent()) return null;
        String code = code(player, step);
        String url = webUrlFor(player);
        return url == null ? steps(config.inviteUrl, code) : webSteps(url, code, config.inviteUrl);
    }

    /**
     * The steps with one click linking on: the web link to open, and the old way kept beside it (the code for /link,
     * and the invite when one is set, since /link needs them in our Discord).
     */
    public static String webSteps(String url, String code, String invite) {
        String i = invite == null ? "" : invite.strip();
        return i.isEmpty() ? Text.get("discord.join.steps_web", "url", url, "code", code)
                : Text.get("discord.join.steps_web_invite", "url", url, "code", code, "invite", i);
    }

    /** Under the web link at login: the old way, the code for /link, and the invite when one is set. */
    public static String orCode(String invite, String code) {
        String i = invite == null ? "" : invite.strip();
        return i.isEmpty() ? Text.get("discord.web.or_code", "code", code) : Text.get("discord.web.or_code_invite", "code", code, "invite", i);
    }

    /** The steps' words: the invite as plain text when there is one (Bedrock cannot click), and the code. */
    public static String steps(String invite, String code) {
        String url = invite == null ? "" : invite.strip();
        return url.isEmpty() ? Text.get("discord.join.steps_no_invite", "code", code)
                : Text.get("discord.join.steps", "invite", url, "code", code);
    }

    /**
     * /discord: the invite (clickable on Java, readable on Bedrock), the server address when set, and for a player not
     * linked yet their link code (the same code the link steps show).
     */
    private static int invite(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        String code = player != null && on() && links.discordOf(new PlayerId(player.getUUID())).isEmpty()
                ? code(new PlayerId(player.getUUID()), "/discord, shown the invite") : "";
        java.util.List<String> lines = inviteLines(config.inviteUrl, addressLine(), code);
        ctx.getSource().sendSuccess(() -> stepsLine(lines.get(0)), false);
        for (String l : lines.subList(1, lines.size())) {
            ctx.getSource().sendSuccess(() -> Component.literal(l).withStyle(ChatFormatting.GRAY), false);
        }
        return 1;
    }

    /**
     * The words of /discord: the invite as plain text (Bedrock cannot click), or that there is none; the address line
     * when one is set; and the link code when {@code code} is not blank.
     */
    public static java.util.List<String> inviteLines(String invite, String address, String code) {
        String url = invite == null ? "" : invite.strip();
        java.util.List<String> out = new java.util.ArrayList<>();
        out.add(url.isEmpty() ? Text.get("discord.invite.none") : Text.get("discord.invite.line", "invite", url));
        if (address != null && !address.isBlank()) out.add(address);
        if (code != null && !code.isBlank()) out.add(Text.get("discord.invite.link_hint", "code", code));
        return out;
    }

    /** The server address line from discord.json as it is now, or blank. */
    static String addressLine() {
        return addressLine(config.javaAddress, config.bedrockAddress);
    }

    /**
     * "Java: 170.23.230.173:25598 · Bedrock: 170.23.230.173 port 19814", either half left out when it is not set,
     * blank when neither is. A Bedrock address with no port is shown as it is.
     */
    public static String addressLine(String javaAddress, String bedrockAddress) {
        String j = javaAddress == null ? "" : javaAddress.strip();
        String b = bedrockAddress == null ? "" : bedrockAddress.strip();
        java.util.List<String> parts = new java.util.ArrayList<>();
        if (!j.isEmpty()) parts.add(Text.get("discord.address.java", "address", j));
        if (!b.isEmpty()) parts.add(Text.get("discord.address.bedrock", "address", bedrockShown(b)));
        return String.join(" · ", parts);
    }

    /** A Bedrock {@code host:port} as Bedrock asks for it, "host port 19814"; anything else as it is; blank stays blank. */
    public static String bedrockShown(String bedrockAddress) {
        String b = bedrockAddress == null ? "" : bedrockAddress.strip();
        int colon = b.lastIndexOf(':');
        String port = colon > 0 ? b.substring(colon + 1) : "";
        return colon > 0 && port.matches("\\d{1,5}") ? Text.get("discord.address.host_port", "host", b.substring(0, colon), "port", port) : b;
    }

    /** A reply's words, then the address line under it when there is one. */
    public static String withAddress(String line, String address) {
        return address == null || address.isBlank() ? line : line + "\n" + address;
    }

    /** The steps in chat: gold, and a click opens the invite for Java players. */
    static Component stepsLine(String line) {
        String url = config.inviteUrl == null ? "" : config.inviteUrl.strip();
        var c = Component.literal(line).withStyle(ChatFormatting.GOLD);
        if (url.isEmpty()) return c;
        try {
            java.net.URI uri = java.net.URI.create(url);
            return c.withStyle(s -> s.withClickEvent(new ClickEvent.OpenUrl(uri))
                    .withHoverEvent(new HoverEvent.ShowText(Component.literal(Text.get("discord.join.hover")))));
        } catch (IllegalArgumentException bad) {
            return c;
        }
    }

    /**
     * A good /link, before the links are saved and any reward paid: the Discord reply, and the same next step in game
     * when they are online and no reward message is coming (the reward's own line says it then).
     */
    private static String justLinked(PlayerId player) {
        return justLinked(links, config, player);
    }

    private static String justLinked(LinkBook links, DiscordConfig config, PlayerId player) {
        CharterRuntime rt = CharterServer.running() ? CharterServer.runtime() : null;
        boolean member = rt != null && rt.state.membership(player).isPresent();
        String name = rt == null ? Text.get("name.someone") : rt.describe.player(player);
        MinecraftServer server = CharterServer.server();
        ServerPlayer online = server == null ? null : server.getPlayerList().getPlayer(player.value());
        boolean rewardComing = config.linkRewardValor > 0 && config.linkRewardCommand != null && !config.linkRewardCommand.isBlank()
                && links.owed(player);
        if (online != null && rewardComing && !member) awaitingReward.add(player.value());
        if (online != null && !rewardComing) {
            String game = member ? Text.get("discord.linked_member", "player", name) : Text.get("discord.linked.game");
            online.sendSystemMessage(Component.literal(game).withStyle(ChatFormatting.GREEN));
        }
        return member ? Text.get("discord.linked_member", "player", name) : Text.get("discord.linked");
    }

    /**
     * The login tip: what linking gets them, a Link button that runs the command for their code, and the command
     * typed out for Bedrock players, who cannot click chat.
     */
    public static Component linkTip(int valor) {
        String button = valor > 0 ? Text.get("discord.tip.button_reward", "valor", valor) : Text.get("discord.tip.button");
        return Component.empty()
                .append(Component.literal(Text.get("discord.tip.title")).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD))
                .append(Component.literal("\n" + Text.get("discord.tip.body") + "\n").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(button).withStyle(s -> s.withColor(ChatFormatting.GREEN).withBold(true)
                        .withClickEvent(new ClickEvent.RunCommand("/charter discord link"))
                        .withHoverEvent(new HoverEvent.ShowText(Component.literal(Text.get("discord.tip.hover"))))))
                .append(Component.literal(" " + Text.get("discord.tip.typed")).withStyle(ChatFormatting.DARK_GRAY));
    }

    /** After any link is made: save, and pay everyone online who is owed the reward. */
    private static void linksChanged() {
        saveLinks();
        MinecraftServer server = CharterServer.server();
        if (server == null) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) payLinkReward(server, p);
    }

    /**
     * Pays the reward for linking if this player is owed it: once per player and once per Discord account, only while
     * they are online (Currency tells them), and marked paid only when Currency took the award.
     */
    private static void payLinkReward(MinecraftServer server, ServerPlayer player) {
        payLinkReward(server, links, config, player, DiscordBridge::saveLinks);
    }

    private static void payLinkReward(MinecraftServer server, LinkBook links, DiscordConfig config, ServerPlayer player, Runnable save) {
        if (links == null || config.linkRewardValor <= 0 || config.linkRewardCommand == null || config.linkRewardCommand.isBlank()) return;
        PlayerId id = new PlayerId(player.getUUID());
        if (!links.owed(id)) return;
        String command = config.linkRewardCommand.replace("{player}", player.getGameProfile().name())
                .replace("{run}", "dlink" + player.getUUID().toString().replace("-", ""));
        int result = 0;
        try {
            result = server.getCommands().getDispatcher().execute(command, server.createCommandSourceStack().withSuppressedOutput());
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException | RuntimeException e) {
            CharterMod.LOG.warn("Discord link reward not paid to {}: {}", player.getGameProfile().name(), e.getMessage());
        }
        CharterMod.LOG.info(charter.mc.JoinFlow.line(charter.mc.JoinFlow.who(player.getGameProfile().name(), links.discordOf(id).orElse(null)),
                result > 0 ? "link reward paid (" + config.linkRewardValor + " Valor)" : "link reward not paid, still owed"));
        if (result <= 0) {
            if (rewardWarned.add(command.split(" ")[0])) CharterMod.LOG.warn("Discord link reward command did nothing: {}", command);
            // Just linked and the reward did not pay: the plain next step, so they still know what to do.
            if (awaitingReward.remove(player.getUUID())) {
                player.sendSystemMessage(Component.literal(Text.get("discord.linked.game")).withStyle(ChatFormatting.GREEN));
            }
            return;
        }
        awaitingReward.remove(player.getUUID());
        links.paid(id);
        save.run();
        boolean member = CharterServer.running() && CharterServer.runtime().state.membership(id).isPresent();
        String thanks = member ? Text.get("discord.tip.thanks") : Text.get("discord.tip.thanks_join", "valor", config.linkRewardValor);
        player.sendSystemMessage(Component.literal(thanks).withStyle(ChatFormatting.GREEN));
    }

    // ---- one click linking (the link page in tools/linkweb) ----

    /** True while Discord is on and discord.json has the link page's address and secret. */
    public static boolean webOn() {
        DiscordConfig c = config;
        return web != null && links != null && !c.webLinkBase().isEmpty() && !c.webLinkSecret(System::getenv).isEmpty();
    }

    private static WebLinkClient webClient() {
        return new WebLinkClient(config.webLinkBase(), config.webLinkSecret(System::getenv), CharterMod.LOG::warn);
    }

    /**
     * This player's web link, the live one when it has half its life left, else a new one registered with the page.
     * Null while one click linking is off. The page learns of a new token a moment after the link is shown; the player
     * cannot open it faster than that.
     */
    public static String webUrlFor(PlayerId player) {
        if (!webOn()) return null;
        MinecraftServer server = CharterServer.server();
        ServerPlayer online = server == null ? null : server.getPlayerList().getPlayer(player.value());
        String name = online != null ? online.getGameProfile().name()
                : CharterServer.running() ? CharterServer.runtime().describe.player(player) : player.value().toString();
        long now = System.currentTimeMillis();
        WebLink.Issued issued = web.tokenFor(player, name, now);
        if (issued.fresh()) {
            // The client logs a failure (at most once a minute); a token the page did not take is dropped, so the next
            // ask makes a new one instead of showing a dead link. The code still works meanwhile.
            String token = issued.pending().token();
            WebLink book = web;
            webClient().register(issued.pending(), now).thenAccept(ok -> {
                MinecraftServer s = CharterServer.server();
                if (!ok && s != null) s.execute(() -> book.forget(token));
            });
        }
        return WebLink.url(config.webLinkBase(), issued.pending().token());
    }

    /** "LINK YOUR DISCORD" over the link, which Java players click; Bedrock players type it. */
    public static Component webLine(String url) {
        var link = Component.literal("• " + url).withStyle(s -> s.withColor(ChatFormatting.WHITE).withUnderlined(true));
        try {
            java.net.URI uri = java.net.URI.create(url);
            link = link.withStyle(s -> s.withClickEvent(new ClickEvent.OpenUrl(uri))
                    .withHoverEvent(new HoverEvent.ShowText(Component.literal(Text.get("discord.web.hover")))));
        } catch (IllegalArgumentException bad) {
            // shown, not clickable
        }
        return Component.empty()
                .append(Component.literal(Text.get("discord.web.title")).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD))
                .append(Component.literal("\n"))
                .append(link);
    }

    /** Every few seconds while a token is out: ask the page which finished, finish those on the server thread. */
    private static void pollWeb(MinecraftServer server) {
        if (webPolling || !webOn()) return;
        WebLink book = web;
        java.util.List<String> tokens = book.outstanding(System.currentTimeMillis());
        java.util.List<String> owed = book.unacked();
        boolean all = webFirstPoll;
        if (tokens.isEmpty() && owed.isEmpty() && !all) return;
        webPolling = true;
        WebLinkClient client = webClient();
        if (!owed.isEmpty()) client.ack(owed).thenAccept(acked -> {
            if (!acked.isEmpty()) server.execute(() -> ackedNow(book, acked));
        });
        client.done(tokens, book.outstandingPlayers(), all).whenComplete((done, e) -> server.execute(() -> {
            webPolling = false;
            if (e != null || done == null || web != book || !webOn()) return;
            if (all) webFirstPoll = false;
            if (!done.isEmpty()) finishWeb(server, client, done);
        }));
    }

    private static void finishWeb(MinecraftServer server, WebLinkClient client, java.util.List<WebLink.Done> done) {
        WebLink book = web;
        java.util.List<WebLink.Done> fresh = book.take(done, System.currentTimeMillis());
        // Acknowledge everything the page showed, handled now or before, so it stops showing them; kept (and saved)
        // and sent again with later polls until the page says it forgot them.
        java.util.List<String> tokens = done.stream().map(WebLink.Done::token).toList();
        book.toAck(tokens);
        book.save(linksDir, CharterMod.LOG::warn);
        for (WebLink.Done d : fresh) applyWeb(server, d.player(), d.discord(), d.username(), false);
        client.ack(tokens.subList(0, Math.min(50, tokens.size()))).thenAccept(acked -> {
            if (!acked.isEmpty()) server.execute(() -> ackedNow(book, acked));
        });
    }

    private static void ackedNow(WebLink book, java.util.List<String> acked) {
        book.acked(acked);
        if (web == book && linksDir != null) book.save(linksDir, CharterMod.LOG::warn);
    }

    /** Finishes one web link here, then the DM and the roles. */
    private static void applyWeb(MinecraftServer server, PlayerId player, String discord, String username, boolean confirmed) {
        Finished f = finishWebLink(server, links, config, web, player, discord, username, confirmed, DiscordBridge::saveLinks);
        String name = CharterServer.running() ? CharterServer.runtime().describe.player(player) : player.value().toString();
        CharterMod.LOG.info(charter.mc.JoinFlow.line(charter.mc.JoinFlow.who(name, discord),
                "web link, " + (f.linked() ? "LINKED" : f.dm() == null ? "already linked" : "not linked")));
        DiscordRest r = rest;
        if (r != null && f.dm() != null) r.directMessage(discord, DiscordMessages.text(f.dm()));
        RoleSync sync = roles;
        if (f.linked() && sync != null && sync.ready() && CharterServer.running()) {
            sync.offer(player, discord, facts(CharterServer.runtime(), player), false, null);
        }
    }

    /** /charter discord confirm: allows the web link waiting to replace this player's linked Discord. */
    private static int confirmSwap(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (!webOn()) {
            player.sendSystemMessage(Component.literal(Text.get("discord.web.confirm_none")).withStyle(ChatFormatting.GRAY));
            return 0;
        }
        WebLink.Swap swap = web.takeSwap(new PlayerId(player.getUUID()), System.currentTimeMillis());
        if (swap == null) {
            player.sendSystemMessage(Component.literal(Text.get("discord.web.confirm_none")).withStyle(ChatFormatting.GRAY));
            return 0;
        }
        applyWeb(ctx.getSource().getServer(), swap.player(), swap.discord(), swap.username(), true);
        return 1;
    }

    /** "Discord <name> wants to replace your linked Discord <old>. Type /charter discord confirm to allow it." */
    static Component swapLine(String username, String old) {
        String who = username == null || username.isBlank() ? Text.get("discord.web.someone") : username;
        return Component.literal(Text.get("discord.web.swap", "name", who, "old", old)).withStyle(s -> s.withColor(ChatFormatting.GOLD)
                .withClickEvent(new ClickEvent.SuggestCommand("/charter discord confirm")));
    }

    /** What finishing a web link did: the DM to send (null for none), and whether a link was made. */
    public record Finished(String dm, boolean linked) {
    }

    /**
     * A finished web link, on the server thread, exactly as a good /link: the link, the line in game, the reward when
     * they are online. Returns the DM, which names the Valor only when the reward really paid just now. Public for the
     * gametest, which passes its own book and config.
     */
    public static Finished finishWebLink(MinecraftServer server, LinkBook book, DiscordConfig cfg, WebLink web, PlayerId player,
                                         String discord, String username, boolean confirmed, Runnable save) {
        ServerPlayer online = server.getPlayerList().getPlayer(player.value());
        CharterRuntime rt = CharterServer.running() ? CharterServer.runtime() : null;
        String name = online != null ? online.getGameProfile().name() : rt == null ? Text.get("name.someone") : rt.describe.player(player);
        // A Discord account that speaks for someone else is never taken over from the web: they unlink it first.
        var holder = book.playerOf(discord).filter(other -> !other.equals(player));
        if (holder.isPresent()) {
            if (online != null) online.sendSystemMessage(Component.literal(Text.get("discord.web.taken_game")).withStyle(ChatFormatting.RED));
            String other = rt == null ? Text.get("name.someone") : rt.describe.player(holder.get());
            return new Finished(Text.get("discord.web.dm.taken", "other", other), false);
        }
        // Already linked to this very account: a replay changes nothing and says nothing.
        if (book.discordOf(player).filter(discord::equals).isPresent()) return new Finished(null, false);
        // Linked to another Discord: a leaked link must not swap it quietly. The player allows it in game first.
        var old = book.discordOf(player);
        if (old.isPresent() && !confirmed) {
            web.holdSwap(player, discord, username, System.currentTimeMillis());
            if (online != null) online.sendSystemMessage(swapLine(username, old.get()));
            return new Finished(Text.get("discord.web.dm.swap_wait", "player", name), false);
        }
        book.link(player, discord);
        if (online != null && username != null && !username.isBlank()) {
            online.sendSystemMessage(Component.literal(Text.get("discord.web.linked_to", "name", username)).withStyle(ChatFormatting.GRAY));
        }
        justLinked(book, cfg, player);
        boolean owed = book.owed(player);
        save.run();
        if (online != null) payLinkReward(server, book, cfg, online, save);
        boolean paid = owed && !book.owed(player);
        boolean member = rt != null && rt.state.membership(player).isPresent();
        return new Finished(WebLink.dmText(name, paid ? cfg.linkRewardValor : 0, member, cfg.ticketsChannelId), true);
    }

    private static final java.util.Set<String> rewardWarned = new java.util.HashSet<>();
    /** Players just linked, in no kingdom, whose next step rides on the reward's thanks. Server thread. */
    private static final java.util.Set<java.util.UUID> awaitingReward = new java.util.HashSet<>();

    /** On the server thread: a mercenary blew a raid horn; message every linked member of the kingdom who has not muted Charter. */
    private static void toldOfRaid(charter.raid.RaidEvents.RaidStarted raid) {
        if (!config.notifyRaids || links == null || rest == null || !CharterServer.running()) return;
        var rt = CharterServer.runtime();
        String notice = Text.get("discord.raid", "raider", rt.describe.player(raid.raider()), "kingdom", rt.describe.org(raid.kingdom()),
                "minutes", rt.knobs.raidWindowMinutes);
        for (String user : raidRecipients(links, gate, charter.mc.raid.RaidWorld.members(rt, raid.kingdom()))) {
            rest.directMessage(user, DiscordMessages.text(notice));
        }
    }

    /**
     * On the server thread: a horn at one of a kingdom's outposts. Only members who opted in hear it, outside their quiet
     * hours and at most once every half hour (outpost season, build spec).
     */
    private static void toldOfHorn(charter.season.SeasonEvents.OutpostHorned horn) {
        if (!config.notifyRaids || links == null || rest == null || !CharterServer.running()) return;
        var rt = CharterServer.runtime();
        var book = rt.state.season;
        var s = book.standingOn(horn.spot()).orElse(null);
        int x = s != null && s.stamped ? s.flagX : book.spot(horn.spot()).map(p -> p.chunk.x() * 16 + 8).orElse(0);
        int z = s != null && s.stamped ? s.flagZ : book.spot(horn.spot()).map(p -> p.chunk.z() * 16 + 8).orElse(0);
        String notice = Text.get("discord.outpost_horn", "name", horn.name(), "attacker", rt.describe.org(horn.attacker()),
                "kingdom", rt.describe.org(horn.defender()), "minutes", Math.max(0, (horn.opensAt() - horn.at() + 59_999) / 60_000),
                "x", x, "z", z);
        long now = rt.clock.now();
        java.util.List<PlayerId> wanted = new java.util.ArrayList<>();
        // A long notice (too few defenders home) goes to every linked defender, opted in or not and quiet hours or not:
        // it is the call to come home. A short one keeps each player's own alert choices.
        boolean away = horn.opensAt() - horn.at() > java.util.concurrent.TimeUnit.MINUTES.toMillis(rt.knobs.outpostAssaultNoticeMinutes) + 60_000;
        for (PlayerId member : charter.mc.raid.RaidWorld.members(rt, horn.defender())) {
            if (away || book.alertNow(member, now)) wanted.add(member);
        }
        for (String user : raidRecipients(links, gate, wanted)) rest.directMessage(user, DiscordMessages.text(notice));
    }

    /** The Discord users to tell of a raid: each member with a linked account, unless they muted Charter's messages. */
    public static java.util.List<String> raidRecipients(LinkBook links, NoticeGate gate, java.util.Collection<PlayerId> members) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (PlayerId member : members) {
            if (gate != null && gate.isMuted(member)) continue;
            links.discordOf(member).ifPresent(out::add);
        }
        return out;
    }

    /** On the server thread, every ten seconds: one message to each member whose held requests are due. */
    private static void sendDigests() {
        if (!on() || gate == null || rest == null || !CharterServer.running()) return;
        JoinDesk d = desk();
        if (d == null) return;
        for (var due : gate.due(System.currentTimeMillis()).entrySet()) {
            PlayerId member = due.getKey();
            var open = d.answerable(member);
            if (open.isEmpty()) continue;
            String notice = Text.get("discord.digest", "count", due.getValue());
            links.discordOf(member).ifPresent(user -> rest.directMessage(user, DiscordMessages.requests(open, notice)));
        }
    }

    private static int notify(CommandContext<CommandSourceStack> ctx, boolean on) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (!on() || gate == null) {
            player.sendSystemMessage(Component.literal(Text.get("discord.off")).withStyle(ChatFormatting.GRAY));
            return 0;
        }
        gate.setMuted(new PlayerId(player.getUUID()), !on);
        gate.save(linksDir, CharterMod.LOG::warn);
        player.sendSystemMessage(Component.literal(Text.get(on ? "discord.notify_on" : "discord.notify_off")).withStyle(ChatFormatting.AQUA));
        return 1;
    }

    // ---- for the Charter book (each answers the same as its command, and does nothing while Discord is off) ----

    public static boolean linked(PlayerId player) {
        return on() && links.discordOf(player).isPresent();
    }

    /** Whether join-request messages reach this player on Discord. */
    public static boolean notified(PlayerId player) {
        return on() && gate != null && !gate.isMuted(player);
    }

    /** A brand new one-use link code (the old one stops working), or null while Discord is off. */
    public static String newCode(PlayerId player) {
        if (!on()) return null;
        return asked(player, "link page in the Charter book");
    }

    public static int codeMinutes() {
        return config.linkCodeMinutes;
    }

    /** Returns false when there was no account to unlink. */
    public static boolean unlinkPlayer(PlayerId player) {
        if (!on()) return false;
        boolean had = links.unlink(player);
        if (had) saveLinks();
        return had;
    }

    public static void setNotified(PlayerId player, boolean on) {
        if (!on() || gate == null) return;
        gate.setMuted(player, !on);
        gate.save(linksDir, CharterMod.LOG::warn);
    }

    // ---- staff ----

    /** The player an admin named: online by name, a UUID, or anyone Charter knows by name. */
    private static java.util.Optional<PlayerId> namedPlayer(CommandContext<CommandSourceStack> ctx) {
        String name = StringArgumentType.getString(ctx, "player");
        ServerPlayer online = ctx.getSource().getServer().getPlayerList().getPlayer(name);
        if (online != null) return java.util.Optional.of(new PlayerId(online.getUUID()));
        try {
            return java.util.Optional.of(new PlayerId(java.util.UUID.fromString(name)));
        } catch (IllegalArgumentException notUuid) {
            return CharterServer.runtime().state.allPlayers().stream().filter(p -> p.name.equalsIgnoreCase(name)).map(p -> p.id).findFirst();
        }
    }

    private static int adminFail(CommandContext<CommandSourceStack> ctx, String line) {
        ctx.getSource().sendFailure(Component.literal(line));
        return 0;
    }

    /** Checks shared by the admin commands: Discord on, Charter running, the player known. Null when one fails. */
    private static PlayerId adminTarget(CommandContext<CommandSourceStack> ctx) {
        if (!on()) {
            adminFail(ctx, Text.get("discord.off"));
            return null;
        }
        if (!CharterServer.running()) {
            adminFail(ctx, Text.get("book.not_running"));
            return null;
        }
        var who = namedPlayer(ctx);
        if (who.isEmpty()) adminFail(ctx, Text.get("admin.discord.no_player", "name", StringArgumentType.getString(ctx, "player")));
        return who.orElse(null);
    }

    private static void adminSaid(CommandContext<CommandSourceStack> ctx, String line) {
        CharterRuntime rt = CharterServer.runtime();
        rt.siegeLog.admin(rt.clock.now(), ctx.getSource().getTextName(), ctx.getInput());
        ctx.getSource().sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.AQUA), true);
    }

    private static int adminLink(CommandContext<CommandSourceStack> ctx) {
        PlayerId player = adminTarget(ctx);
        if (player == null) return 0;
        String typed = StringArgumentType.getString(ctx, "discord");
        String discord = LinkBook.discordId(typed);
        if (discord != null) return adminLinkTo(ctx, player, discord);
        String name = LinkBook.discordUsername(typed);
        if (name == null) return adminFail(ctx, Text.get("admin.discord.bad_id"));
        if (config.guildId == null || config.guildId.isBlank()) return adminFail(ctx, Text.get("admin.discord.no_guild"));
        DiscordRest r = rest;
        MinecraftServer server = ctx.getSource().getServer();
        r.searchMembers(config.guildId, name, 10).thenAccept(found -> server.execute(() -> {
            if (!on()) return;
            java.util.List<String> ids = LinkBook.exactUsername(found, name);
            if (ids.isEmpty()) adminFail(ctx, Text.get("admin.discord.no_member", "name", name));
            else if (ids.size() > 1) adminFail(ctx, Text.get("admin.discord.many", "name", name));
            else adminLinkTo(ctx, player, ids.get(0));
        }));
        return 1;
    }

    private static int adminLinkTo(CommandContext<CommandSourceStack> ctx, PlayerId player, String discord) {
        var describe = CharterServer.runtime().describe;
        String name = describe.player(player);
        if (links.discordOf(player).filter(discord::equals).isPresent()) {
            return adminFail(ctx, Text.get("admin.discord.already", "player", name, "discord", discord));
        }
        var hadOther = links.discordOf(player);
        var otherPlayer = links.playerOf(discord);
        links.link(player, discord);
        flow(player, "linked by staff (" + ctx.getSource().getTextName() + ")");
        linksChanged();
        adminSaid(ctx, Text.get("admin.discord.linked", "player", name, "discord", discord));
        syncOne(ctx, player, true);
        hadOther.ifPresent(old -> ctx.getSource().sendSuccess(() -> Component.literal(
                Text.get("admin.discord.dropped", "discord", old)).withStyle(ChatFormatting.GRAY), false));
        otherPlayer.ifPresent(old -> ctx.getSource().sendSuccess(() -> Component.literal(
                Text.get("admin.discord.moved", "player", describe.player(old))).withStyle(ChatFormatting.GRAY), false));
        return 1;
    }

    private static int adminUnlink(CommandContext<CommandSourceStack> ctx) {
        PlayerId player = adminTarget(ctx);
        if (player == null) return 0;
        String name = CharterServer.runtime().describe.player(player);
        if (!links.unlink(player)) return adminFail(ctx, Text.get("admin.discord.none", "player", name));
        saveLinks();
        adminSaid(ctx, Text.get("admin.discord.unlinked", "player", name));
        return 1;
    }

    private static int adminWho(CommandContext<CommandSourceStack> ctx) {
        PlayerId player = adminTarget(ctx);
        if (player == null) return 0;
        String name = CharterServer.runtime().describe.player(player);
        var discord = links.discordOf(player);
        if (discord.isEmpty()) return adminFail(ctx, Text.get("admin.discord.none", "player", name));
        boolean muted = gate != null && gate.isMuted(player);
        ctx.getSource().sendSuccess(() -> Component.literal(Text.get(muted ? "admin.discord.who_muted" : "admin.discord.who",
                "player", name, "discord", discord.get())).withStyle(ChatFormatting.AQUA), false);
        return 1;
    }

    // ---- the book on Discord ----

    private static final java.util.Set<String> BOOK_COMMANDS = java.util.Set.of("me", "inbox", "members");

    /** On the server thread: the book's commands, clicks and modals, or null for anything else. */
    private static JsonObject bookPages(String user, JsonObject interaction) {
        if (!config.book || !CharterServer.running()) return null;
        int type = DiscordInteractions.type(interaction);
        JsonObject data = interaction.has("data") ? interaction.getAsJsonObject("data") : new JsonObject();
        String name = type == DiscordInteractions.TYPE_COMMAND && data.has("name") ? data.get("name").getAsString() : null;
        String customId = type != DiscordInteractions.TYPE_COMMAND && data.has("custom_id") ? data.get("custom_id").getAsString() : null;
        boolean forBook = (name != null && BOOK_COMMANDS.contains(name)) || (customId != null && customId.startsWith(DiscordBook.PREFIX));
        boolean forStaff = "staff".equals(name) || (customId != null && customId.startsWith(DiscordStaff.PREFIX));
        if (!forBook && !forStaff) return null;
        var me = links.playerOf(user);
        if (me.isEmpty()) return DiscordMessages.text(withAddress(Text.get("discord.not_linked"), addressLine()));
        CharterRuntime rt = CharterServer.runtime();
        DiscordBook book = new DiscordBook(rt.state, rt.engine, rt.describe, DiscordBridge::chroniclePage, charter.mc.book.LeaderPages::doesNothing);
        if (forBook) {
            if (name == null) return book.click(me.get(), customId, data);
            return switch (name) {
                case "me" -> book.me(me.get());
                case "inbox" -> book.inbox(me.get(), null);
                default -> book.members(me.get(), 0, null);
            };
        }
        MinecraftServer server = CharterServer.server();
        String why = DiscordStaff.refusal(interaction, config.staffRoleId, me,
                p -> server != null && DiscordStaff.isOp(server, p, rt.describe.player(p)));
        if (why != null) return DiscordMessages.text(Text.get(why));
        if (staff == null) staff = new DiscordStaff(server, rt, book);
        if (name != null) return staff.menu(null);
        return staff.click(user, me.get(), customId, data, startedAt);
    }

    /** The newest Chronicle page of a kingdom, or of the realm for null. */
    private static String chroniclePage(OrgId kingdom) {
        CharterRuntime rt = CharterServer.runtime();
        var templates = charter.mc.chronicle.Chronicles.templates();
        var volume = kingdom == null
                ? charter.mc.chronicle.ChronicleBooks.realm(rt.state, templates, rt.knobs.chronicleShowAdmin, 1)
                : charter.mc.chronicle.ChronicleBooks.faction(rt.state, templates, rt.knobs.chronicleShowAdmin, kingdom, 1);
        return volume.pages().size() > 1 ? volume.pages().get(1) : null;
    }

    // ---- Discord roles ----

    /** What Charter knows of this player for their Discord roles, by Charter ids. On the server thread. */
    static RoleBook.Who facts(CharterRuntime rt, PlayerId p) {
        var st = rt.state;
        OrgId kingdom = st.membership(p).map(m -> st.root(m.org())).orElse(null);
        OrgId race = st.raceOf(p).orElse(null);
        String rank = st.ranks.rankOf(st, p).map(charter.org.Ranks.Rank::id).orElse(null);
        String title = st.ranks.title(st, p).orElse(null);
        boolean defaultRank = charter.org.Ranks.DEFAULT.equals(rank);
        long now = rt.clock.now();
        boolean prisoner = st.contracts.custodyOf(p).map(c -> charter.contract.Justice.custodyLive(c, rt.knobs, now)).orElse(false)
                || charter.contract.Justice.holding(st, rt.knobs, p, now).isPresent();
        boolean executed = charter.mc.justice.Executions.waiting(p.value());
        return new RoleBook.Who(kingdom, race, rank, title, defaultRank, charter.guild.Guild.mercenary(st, p), prisoner, executed);
    }

    /** The kingdoms players belong to, with their ranks, as the role book sees them. On the server thread. */
    public static java.util.List<RoleBook.Kingdom> kingdoms(CharterRuntime rt) {
        java.util.List<RoleBook.Kingdom> out = new java.util.ArrayList<>();
        for (var org : rt.state.orgs()) {
            if (!org.isTopLevel() || !org.exists() || org.npc || org.adminKingdom || org.raceOnly) continue;
            int colour = charter.mc.map.MapView.parseColour(rt.knobs.tagColors.get(charter.mc.map.MapView.colourKey(org.name())));
            out.add(new RoleBook.Kingdom(org.id, org.name(), colour, rt.state.ranks.ladder(org.id)));
        }
        return out;
    }

    /** Every race a player can have: kingdoms' own and those with no kingdom. */
    public static java.util.List<RoleBook.Race> races(CharterRuntime rt) {
        java.util.List<RoleBook.Race> out = new java.util.ArrayList<>();
        for (var org : rt.state.orgs()) {
            if (!org.isTopLevel() || !org.exists() || org.npc) continue;
            int colour = charter.mc.map.MapView.parseColour(rt.knobs.tagColors.get(charter.mc.map.MapView.colourKey(org.name())));
            out.add(new RoleBook.Race(org.id, org.name(), colour, org.raceOnly && !org.adminKingdom));
        }
        return out;
    }

    /** Every half minute: queue each linked player whose roles should change. */
    private static void sweepRoles() {
        RoleSync r = roles;
        if (r == null || !r.ready() || links == null || !CharterServer.running()) return;
        CharterRuntime rt = CharterServer.runtime();
        r.adoptIfNew(kingdoms(rt), races(rt));
        r.reconcile(kingdoms(rt), races(rt));
        for (var e : links.all().entrySet()) r.offer(e.getKey(), e.getValue(), facts(rt, e.getKey()), false, null);
    }

    /** Sync one player now; tell the admin who asked what came of it. */
    private static boolean syncOne(CommandContext<CommandSourceStack> ctx, PlayerId player, boolean quietWhenOff) {
        return syncOne(ctx, player, quietWhenOff, false);
    }

    /** As above; {@code real} changes this player's roles even while role sync is dry. */
    private static boolean syncOne(CommandContext<CommandSourceStack> ctx, PlayerId player, boolean quietWhenOff, boolean real) {
        RoleSync r = roles;
        if (r == null) {
            if (!quietWhenOff) adminFail(ctx, Text.get("admin.discord.sync.off"));
            return false;
        }
        if (!r.ready()) {
            adminFail(ctx, Text.get("admin.discord.sync.not_ready"));
            return false;
        }
        var discord = links.discordOf(player);
        CharterRuntime rt = CharterServer.runtime();
        String name = rt.describe.player(player);
        if (discord.isEmpty()) {
            adminFail(ctx, Text.get("admin.discord.none", "player", name));
            return false;
        }
        MinecraftServer server = ctx.getSource().getServer();
        r.offer(player, discord.get(), facts(rt, player), true, report -> server.execute(() -> {
            String add = report.added().isEmpty() ? Text.get("admin.discord.sync.nothing") : String.join(", ", report.added());
            String remove = report.removed().isEmpty() ? Text.get("admin.discord.sync.nothing") : String.join(", ", report.removed());
            String key = switch (report.result()) {
                case CHANGED -> "admin.discord.sync.done";
                case WOULD_CHANGE -> "admin.discord.sync.would";
                case SAME -> "admin.discord.sync.same";
                case NOT_MEMBER -> "admin.discord.sync.not_member";
                case FAILED -> "admin.discord.sync.failed";
            };
            ctx.getSource().sendSuccess(() -> Component.literal(Text.get(key, "player", name, "add", add, "remove", remove))
                    .withStyle(ChatFormatting.AQUA), false);
        }), real);
        return true;
    }

    /** Step 2 of a rollout: this one player's roles change for real; everyone else stays dry. */
    private static int adminSyncReal(CommandContext<CommandSourceStack> ctx) {
        PlayerId player = adminTarget(ctx);
        if (player == null) return 0;
        return syncOne(ctx, player, false, true) ? 1 : 0;
    }

    /**
     * Dry or on while running, saved to discord.json so a restart keeps it. Off is not offered here: a server that
     * started with role sync off has none to switch, and turning it off is a restart with roleSync "off".
     */
    private static int adminRoleMode(CommandContext<CommandSourceStack> ctx, String mode) {
        if (!on()) return adminFail(ctx, Text.get("discord.off"));
        RoleSync r = roles;
        if (r == null) return adminFail(ctx, Text.get("admin.discord.rolesync.was_off"));
        r.setDryRun(mode.equals("dry"));
        config.roleSync = mode;
        boolean saved = DiscordConfig.saveRoleSync(configDir, mode, CharterMod.LOG::warn);
        CharterMod.LOG.info("Discord role sync set to {} by {}{}.", mode, ctx.getSource().getTextName(), saved ? "" : " (not saved to discord.json)");
        charter.mc.CharterServer.runtime().siegeLog.admin(charter.mc.CharterServer.runtime().clock.now(), ctx.getSource().getTextName(), ctx.getInput());
        adminSaid(ctx, Text.get(saved ? "admin.discord.rolesync.set" : "admin.discord.rolesync.set_unsaved", "mode", mode));
        if (r.ready()) {
            r.forget();
            sweepRoles();
            adminSaid(ctx, Text.get(r.dryRun() ? "admin.discord.sync.all_dry" : "admin.discord.sync.all", "count", links.size()));
        }
        return 1;
    }

    private static int adminSync(CommandContext<CommandSourceStack> ctx) {
        PlayerId player = adminTarget(ctx);
        if (player == null) return 0;
        return syncOne(ctx, player, false) ? 1 : 0;
    }

    private static int adminSyncAll(CommandContext<CommandSourceStack> ctx) {
        if (!on()) return adminFail(ctx, Text.get("discord.off"));
        RoleSync r = roles;
        if (r == null) return adminFail(ctx, Text.get("admin.discord.sync.off"));
        if (!r.ready()) return adminFail(ctx, Text.get("admin.discord.sync.not_ready"));
        r.forget();
        sweepRoles();
        adminSaid(ctx, Text.get(r.dryRun() ? "admin.discord.sync.all_dry" : "admin.discord.sync.all", "count", links.size()));
        return 1;
    }

    /** Which role each kingdom, race and rank gets, as the server's roles stand: for filling in discord-roles.json. */
    private static int adminRoles(CommandContext<CommandSourceStack> ctx) {
        if (!on()) return adminFail(ctx, Text.get("discord.off"));
        RoleSync r = roles;
        if (r == null) return adminFail(ctx, Text.get("admin.discord.sync.off"));
        if (!r.ready()) return adminFail(ctx, Text.get("admin.discord.sync.not_ready"));
        CharterRuntime rt = CharterServer.runtime();
        var st = rt.state;
        r.adoptIfNew(kingdoms(rt), races(rt));
        RoleBook book = r.book();
        var src = ctx.getSource();
        src.sendSuccess(() -> Component.literal(Text.get(r.dryRun() ? "admin.discord.roles.title_dry" : "admin.discord.roles.title"))
                .withStyle(ChatFormatting.GOLD), false);
        for (RoleBook.Kingdom k : kingdoms(rt)) {
            StringBuilder line = new StringBuilder(k.name()).append(": ").append(held(r, book.role(RoleBook.kingdomKey(k.id()))))
                    .append(", race ").append(held(r, book.role(RoleBook.raceKey(k.id()))));
            for (var rank : k.ranks()) {
                String role = rank.id().equals(charter.org.Ranks.DEFAULT) ? book.role(RoleBook.specialKey("commoners"))
                        : book.role(RoleBook.rankKey(k.id(), rank.id()));
                line.append("; ").append(rank.name()).append(" ").append(held(r, role));
            }
            for (String title : st.ranks.titles(st, k.id()).values()) {
                line.append("; ").append(title).append(" ").append(held(r, book.role(RoleBook.titleKey(k.id(), title))));
            }
            String text = line.toString();
            src.sendSuccess(() -> Component.literal(text).withStyle(ChatFormatting.GRAY), false);
        }
        String rest = Text.get("admin.discord.roles.rest", "mercenary", held(r, book.role(RoleBook.specialKey("mercenary"))),
                "commoners", held(r, book.role(RoleBook.specialKey("commoners"))),
                "prisoner", held(r, book.role(RoleBook.specialKey("prisoner"))), "executed", held(r, book.role(RoleBook.specialKey("executed"))));
        src.sendSuccess(() -> Component.literal(rest).withStyle(ChatFormatting.GRAY), false);
        return 1;
    }

    /** A role from the book as staff should read it: its name, or that it will be made (or not yet). */
    private static String held(RoleSync r, String id) {
        if (id == null) return Text.get("admin.discord.roles.none");
        return r.id(id) == null ? Text.get("admin.discord.roles.unknown", "role", id) : r.name(id);
    }

    /** A role from the file as the admin should read it: its name, missing, or not in the server. */
    private static String shown(RoleSync r, String ref) {
        if (ref == null || ref.isBlank()) return Text.get("admin.discord.roles.none");
        String id = r.id(ref);
        return id == null ? Text.get("admin.discord.roles.unknown", "role", ref) : r.name(id);
    }

    // ---- in game ----

    private static int status(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (!on()) {
            player.sendSystemMessage(Component.literal(Text.get("discord.off")).withStyle(ChatFormatting.GRAY));
            return 0;
        }
        boolean linked = links.discordOf(new PlayerId(player.getUUID())).isPresent();
        player.sendSystemMessage(Component.literal(Text.get(linked ? "discord.status.linked" : "discord.status.not_linked"))
                .withStyle(ChatFormatting.AQUA));
        return 1;
    }

    /** /charter discord link: a brand new code, so a player whose code leaked can cancel it. */
    private static int issueCode(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (!on()) {
            player.sendSystemMessage(Component.literal(Text.get("discord.off")).withStyle(ChatFormatting.GRAY));
            return 0;
        }
        String url = webUrlFor(new PlayerId(player.getUUID()));
        if (url != null) player.sendSystemMessage(webLine(url));
        String code = asked(new PlayerId(player.getUUID()), "/charter discord link");
        player.sendSystemMessage(Component.literal(Text.get(url != null ? "discord.code.intro_or" : "discord.code.intro")).withStyle(ChatFormatting.AQUA)
                .append(Component.literal(" " + code + " ").withStyle(s -> s.withColor(ChatFormatting.GOLD).withBold(true)
                        .withClickEvent(new ClickEvent.CopyToClipboard(code))
                        .withHoverEvent(new HoverEvent.ShowText(Component.literal(Text.get("discord.code.hover")))))));
        player.sendSystemMessage(Component.literal(Text.get("discord.code.how", "code", code, "minutes", config.linkCodeMinutes))
                .withStyle(ChatFormatting.GRAY));
        return 1;
    }

    private static int unlink(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (!on()) {
            player.sendSystemMessage(Component.literal(Text.get("discord.off")).withStyle(ChatFormatting.GRAY));
            return 0;
        }
        boolean had = links.unlink(new PlayerId(player.getUUID()));
        if (had) saveLinks();
        player.sendSystemMessage(Component.literal(Text.get(had ? "discord.unlinked_here" : "discord.not_linked_here"))
                .withStyle(ChatFormatting.AQUA));
        return 1;
    }
}
