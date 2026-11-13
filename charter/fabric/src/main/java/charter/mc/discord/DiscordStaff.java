package charter.mc.discord;

import charter.api.Coin;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.Text;
import charter.org.Organization;
import charter.org.Ranks;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.server.permissions.PermissionLevel;
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The Admin Book's people, currency and checks on Discord, for staff only: a Discord member holding the staff role
 * whose linked player is an operator. Nothing here is a console: every action is one of a fixed list of the server's
 * own admin commands, shown in plain words, asked to confirm, run as that operator (online or not, so the command's
 * own log names them) and written to the siege log with a {@code discord:} name. Runs on the server thread.
 *
 * <p>Ids: {@code cs:} then the verb and its arguments. A confirm button carries a one-use token for the exact command
 * it showed, bound to the Discord account that asked, for five minutes.
 */
public final class DiscordStaff {

    public static final String PREFIX = "cs:";
    static final long CONFIRM_MILLIS = 5 * 60_000L;

    /** A command waiting for its Yes. */
    record Pending(String discord, String command, String what, PlayerId target, OrgId kingdom, long expires) {
    }

    private final MinecraftServer server;
    private final CharterRuntime rt;
    private final DiscordBook book;
    private final Map<String, Pending> pending = new HashMap<>();
    private final SecureRandom random = new SecureRandom();

    public DiscordStaff(MinecraftServer server, CharterRuntime rt, DiscordBook book) {
        this.server = server;
        this.rt = rt;
        this.book = book;
    }

    // ---- who may ----

    /**
     * Why this interaction may not use the staff pages, as a text key, or null when it may. Staff means all three: it
     * came from inside the server (a DM carries no roles), the member holds {@code staffRole}, and their linked player
     * is an operator.
     */
    public static String refusal(JsonObject interaction, String staffRole, Optional<PlayerId> linked, java.util.function.Predicate<PlayerId> isOp) {
        if (staffRole == null || staffRole.isBlank()) return "discord.staff.off";
        if (!interaction.has("member") || !interaction.getAsJsonObject("member").has("roles")) return "discord.staff.in_server";
        boolean hasRole = false;
        for (JsonElement r : interaction.getAsJsonObject("member").getAsJsonArray("roles")) {
            if (staffRole.strip().equals(r.getAsString())) hasRole = true;
        }
        if (!hasRole) return "discord.staff.no_role";
        if (linked.isEmpty()) return "discord.not_linked";
        if (!isOp.test(linked.get())) return "discord.staff.not_op";
        return null;
    }

    /** An operator at game master level or above, read from the server's operator list: they need not be online. */
    public static boolean isOp(MinecraftServer server, PlayerId player, String name) {
        LevelBasedPermissionSet perms = permissions(server, player, name);
        return perms != null && perms.level().isEqualOrHigherThan(PermissionLevel.GAMEMASTERS);
    }

    /** An operator's level from the operator list itself (ops.json), else what the server says for that profile. */
    static LevelBasedPermissionSet permissions(MinecraftServer server, PlayerId player, String name) {
        NameAndId profile = new NameAndId(player.value(), name);
        var entry = server.getPlayerList().getOps().get(profile);
        if (entry != null) return entry.permissions();
        return server.getProfilePermissions(profile);
    }

    // ---- pages ----

    public JsonObject menu(String notice) {
        var m = DiscordUi.msg();
        if (notice != null) m.line(notice).line("");
        m.bold(Text.get("discord.staff.title"));
        m.button(DiscordUi.PRIMARY, Text.get("discord.staff.find"), "cs:m:find");
        m.button(DiscordUi.SECONDARY, Text.get("discord.staff.online"), "cs:online");
        m.button(DiscordUi.SECONDARY, Text.get("discord.staff.status"), "cs:status");
        m.button(DiscordUi.SECONDARY, Text.get("discord.staff.cores"), "cs:cores");
        m.row();
        m.button(DiscordUi.PRIMARY, Text.get("discord.staff.ledger"), "cs:m:ledger");
        m.button(DiscordUi.SECONDARY, Text.get("discord.staff.orphans"), "cs:orphans");
        m.button(DiscordUi.SECONDARY, Text.get("book.ranks.title"), "cs:kr");
        return m.build();
    }

    /** A player's card: where they stand, their coin, and what staff may do to them. */
    public JsonObject card(PlayerId who, String notice) {
        var st = rt.state;
        var m = DiscordUi.msg();
        if (notice != null) m.line(notice).line("");
        m.bold(rt.describe.player(who));
        Optional<OrgId> org = st.membership(who).map(r -> r.org());
        Optional<OrgId> kingdom = org.map(st::root);
        m.line(Text.get("discord.book.me.kingdom", "kingdom", org.map(rt.describe::org).orElse(Text.get("discord.book.none"))));
        st.ranks.shown(st, who).ifPresent(r -> m.line(Text.get("discord.book.me.rank", "rank", r.name())));
        m.line(Text.get("discord.book.me.race", "race",
                st.raceOf(who).flatMap(st::org).map(Organization::raceLabel).orElse(Text.get("discord.book.none"))));
        m.line(Text.get("discord.book.me.coin", "amount", Coin.words(st.payment.balanceOfPlayer(who.value()))));
        if (charter.mc.justice.Executions.waiting(who.value())) m.line(Text.get("discord.staff.waiting"));

        List<DiscordUi.Option> kingdoms = new ArrayList<>();
        for (Organization o : kingdoms()) kingdoms.add(new DiscordUi.Option(o.name(), o.id.value().toString(), null));
        m.select("cs:add:" + who.value(), Text.get("discord.staff.add"), kingdoms);
        if (kingdom.isPresent()) {
            List<DiscordUi.Option> ranks = new ArrayList<>();
            for (Ranks.Rank r : st.ranks.ladder(kingdom.get())) if (!r.id().equals(Ranks.TOP)) ranks.add(new DiscordUi.Option(r.name(), r.id(), null));
            m.select("cs:rank:" + who.value(), Text.get("discord.staff.rank"), ranks);
        } else {
            m.select("cs:guest:" + who.value(), Text.get("discord.staff.guest"), kingdoms);
        }
        m.row();
        if (org.isPresent()) {
            m.button(DiscordUi.PRIMARY, Text.get("discord.staff.lord"), "cs:lord:" + who.value());
            m.button(DiscordUi.DANGER, Text.get("discord.staff.release"), "cs:rel:" + who.value());
        }
        m.button(DiscordUi.SECONDARY, Text.get("discord.staff.pardon"), "cs:pardon:" + who.value());
        m.button(DiscordUi.DANGER, Text.get("discord.staff.hold"), "cs:m:hold:" + who.value());
        m.button(DiscordUi.SUCCESS, Text.get("discord.staff.free"), "cs:free:" + who.value());
        m.row();
        if (charter.mc.moderation.Freeze.frozen(who)) m.button(DiscordUi.SUCCESS, Text.get("discord.staff.unfreeze"), "cs:unfreeze:" + who.value());
        else m.button(DiscordUi.DANGER, Text.get("discord.staff.freeze"), "cs:freeze:" + who.value());
        m.row();
        m.button(DiscordUi.SECONDARY, Text.get("discord.staff.balance"), "cs:bal:" + who.value());
        m.button(DiscordUi.SECONDARY, Text.get("discord.staff.payments"), "cs:pay:" + who.value());
        m.button(DiscordUi.SUCCESS, Text.get("discord.staff.give"), "cs:m:give:" + who.value());
        m.button(DiscordUi.DANGER, Text.get("discord.staff.take"), "cs:m:take:" + who.value());
        m.button(DiscordUi.SECONDARY, Text.get("discord.button.back"), "cs:menu");
        return m.build();
    }

    private List<Organization> kingdoms() {
        return rt.state.orgs().stream().filter(o -> o.isTopLevel() && o.exists() && !o.npc)
                .sorted(Comparator.comparing(o -> o.name().toLowerCase(Locale.ROOT))).toList();
    }

    public JsonObject online() {
        List<String> names = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) names.add(p.getGameProfile().name());
        names.sort(String.CASE_INSENSITIVE_ORDER);
        return DiscordUi.msg().bold(Text.get("discord.staff.online_title", "count", names.size()))
                .line(names.isEmpty() ? Text.get("discord.staff.nobody") : String.join(", ", names))
                .button(DiscordUi.SECONDARY, Text.get("discord.button.back"), "cs:menu").build();
    }

    public JsonObject status(long startedAt) {
        double mspt = server.getAverageTickTimeNanos() / 1_000_000.0;
        double tps = Math.min(20.0, mspt <= 0 ? 20.0 : 1000.0 / mspt);
        long minutes = Math.max(0, (System.currentTimeMillis() - startedAt) / 60_000);
        return DiscordUi.msg().bold(Text.get("discord.staff.status"))
                .line(Text.get("discord.staff.status_line", "tps", String.format(Locale.ROOT, "%.1f", tps),
                        "mspt", String.format(Locale.ROOT, "%.1f", mspt), "players", server.getPlayerCount(),
                        "max", server.getMaxPlayers(), "hours", minutes / 60, "minutes", minutes % 60))
                .button(DiscordUi.SECONDARY, Text.get("discord.button.back"), "cs:menu").build();
    }

    // ---- confirm, then run ----

    /** Shows exactly what will run and a Yes that runs only that. */
    JsonObject confirm(String discord, String command, String what, PlayerId target) {
        return confirm(discord, command, what, target, null);
    }

    /** As above; with a kingdom, Back and the answer go to that kingdom's ranks. */
    JsonObject confirm(String discord, String command, String what, PlayerId target, OrgId kingdom) {
        long now = System.currentTimeMillis();
        pending.values().removeIf(p -> p.expires() <= now);
        String token = Long.toString(random.nextLong() & Long.MAX_VALUE, 36);
        pending.put(token, new Pending(discord, command, what, target, kingdom, now + CONFIRM_MILLIS));
        var m = DiscordUi.msg().line(what).line("`/" + command + "`");
        m.button(DiscordUi.DANGER, Text.get("discord.staff.yes"), "cs:do:" + token);
        m.button(DiscordUi.SECONDARY, Text.get("discord.button.back"), target != null ? "cs:who:" + target.value()
                : kingdom != null ? "cs:kranks:" + kingdom.value() : "cs:menu");
        return m.build();
    }

    /** The Yes: runs the command it was given for, once, as the operator, and writes the siege log line. */
    JsonObject yes(String discord, PlayerId staff, String token) {
        Pending p = pending.get(token);
        if (p == null || !p.discord().equals(discord)) return menu(Text.get("discord.staff.expired"));
        pending.remove(token);
        if (p.expires() <= System.currentTimeMillis()) return menu(Text.get("discord.staff.expired"));
        List<String> out = run(staff, p.command());
        String said = out.isEmpty() ? Text.get("discord.staff.done") : String.join("\n", out);
        if (p.target() != null) return card(p.target(), said);
        return p.kingdom() != null ? kingdomRanks(p.kingdom(), said) : menu(said);
    }

    /** Runs one of this class's own commands as {@code staff}, offline or not, and returns what it said. */
    List<String> run(PlayerId staff, String command) {
        List<String> lines = new ArrayList<>();
        execute(staff, command, lines, Vec3.ZERO);
        List<String> clipped = new ArrayList<>();
        int size = 0;
        for (String l : lines) {
            if (size + l.length() > 1500) {
                clipped.add("...");
                break;
            }
            clipped.add(l);
            size += l.length() + 1;
        }
        return clipped;
    }

    /** Runs the command as {@code staff} at {@code at} in the overworld, every line it says going into {@code lines}. */
    private void execute(PlayerId staff, String command, List<String> lines, Vec3 at) {
        String name = rt.describe.player(staff);
        rt.siegeLog.admin(rt.clock.now(), "discord:" + name, command);
        CommandSource sink = new CommandSource() {
            @Override
            public void sendSystemMessage(Component message) {
                lines.add(message.getString());
            }

            @Override
            public boolean acceptsSuccess() {
                return true;
            }

            @Override
            public boolean acceptsFailure() {
                return true;
            }

            @Override
            public boolean shouldInformAdmins() {
                return false;
            }
        };
        LevelBasedPermissionSet perms = permissions(server, staff, name);
        CommandSourceStack source = new CommandSourceStack(sink, at, Vec2.ZERO, server.overworld(), perms,
                Component.literal(name), server);
        try {
            server.getCommands().getDispatcher().execute(command, source);
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            lines.add(e.getMessage());
        } catch (RuntimeException e) {
            lines.add(Text.get("discord.failed"));
        }
    }

    // ---- clicks ----

    public JsonObject click(String discord, PlayerId staff, String id, JsonObject data, long startedAt) {
        String[] p = id.split(":");
        String verb = p.length > 1 ? p[1] : "";
        try {
            switch (verb) {
                case "menu":
                    return menu(null);
                case "online":
                    return online();
                case "status":
                    return status(startedAt);
                case "cores": {
                    List<String> out = run(staff, "charter admin keeps cores");
                    var m = DiscordUi.msg().bold(Text.get("discord.staff.cores"));
                    m.line(out.isEmpty() ? Text.get("discord.staff.done") : String.join("\n", out));
                    m.button(DiscordUi.DANGER, Text.get("discord.staff.cores_fix"), "cs:coresfix");
                    return m.button(DiscordUi.SECONDARY, Text.get("discord.button.back"), "cs:menu").build();
                }
                case "orphans":
                    return confirm(discord, "charter admin grants orphans clear", Text.get("discord.staff.orphans_ask"), null);
                case "ledger":
                    return ledger(staff, DiscordUi.field(data, "who"), DiscordUi.field(data, "where"), DiscordUi.field(data, "since"));
                case "coresfix":
                    return confirm(discord, "charter admin keeps cores fix", Text.get("discord.staff.cores_fix_ask"), null);
                case "find": {
                    Optional<PlayerId> who = book.named(DiscordUi.field(data, "name"));
                    return who.isPresent() ? card(who.get(), null)
                            : menu(Text.get("discord.book.members.no_player", "name", String.valueOf(DiscordUi.field(data, "name"))));
                }
                case "who":
                    return card(player(p[2]), null);
                case "do":
                    return yes(discord, staff, p[2]);
                case "kr":
                    return kingdomPick(null);
                case "krk":
                    return DiscordUi.values(data).isEmpty() ? kingdomPick(null) : kingdomRanks(org(DiscordUi.values(data).get(0)), null);
                case "kranks":
                    return kingdomRanks(org(p[2]), null);
                case "krank":
                    return DiscordUi.values(data).isEmpty() ? kingdomRanks(org(p[2]), null) : kingdomRank(org(p[2]), DiscordUi.values(data).get(0), null);
                case "kadd": case "kren": case "kup": case "kdn": case "krm": case "kpow": case "ktitle":
                    return rankAsk(discord, verb, org(p[2]), p.length > 3 ? p[3] : null, data);
                default:
                    return target(discord, staff, verb, player(p[2]), data);
            }
        } catch (RuntimeException bad) {
            return menu(Text.get("discord.unknown"));
        }
    }

    /** The actions on one player: each builds its command and asks first, except reading a balance. */
    private JsonObject target(String discord, PlayerId staff, String verb, PlayerId who, JsonObject data) {
        String name = rt.describe.player(who);
        String uuid = who.value().toString();
        var st = rt.state;
        Optional<OrgId> org = st.membership(who).map(r -> r.org());
        List<String> picked = DiscordUi.values(data);
        switch (verb) {
            case "add": {
                if (picked.isEmpty()) return card(who, null);
                OrgId k = new OrgId(UUID.fromString(picked.get(0)));
                return confirm(discord, "charter admin faction add " + quoted(k) + " " + uuid,
                        Text.get("discord.staff.add_ask", "player", name, "kingdom", rt.describe.org(k)), who);
            }
            case "rank": {
                if (picked.isEmpty() || org.isEmpty()) return card(who, null);
                OrgId k = st.root(org.get());
                String rank = st.ranks.rank(k, picked.get(0)).map(Ranks.Rank::name).orElse(null);
                if (rank == null) return card(who, Text.get("discord.unknown"));
                return confirm(discord, "charter admin faction title " + StringArgumentType.escapeIfRequired(rt.describe.org(k)) + " set " + uuid + " " + rank,
                        Text.get("discord.staff.rank_ask", "player", name, "rank", rank), who);
            }
            case "guest": {
                if (picked.isEmpty()) return card(who, null);
                OrgId k = new OrgId(UUID.fromString(picked.get(0)));
                List<DiscordUi.Option> roles = new ArrayList<>();
                st.guests.roles(k).forEach(r -> roles.add(new DiscordUi.Option(r.name(), k.value() + "|" + r.name(), null)));
                if (roles.isEmpty()) return card(who, Text.get("discord.staff.no_roles", "kingdom", rt.describe.org(k)));
                return DiscordUi.msg().line(Text.get("discord.staff.guest_role", "player", name, "kingdom", rt.describe.org(k)))
                        .select("cs:guestrole:" + uuid, Text.get("discord.staff.guest_pick"), roles)
                        .button(DiscordUi.SECONDARY, Text.get("discord.button.back"), "cs:who:" + uuid).build();
            }
            case "guestrole": {
                if (picked.isEmpty()) return card(who, null);
                String[] kr = picked.get(0).split("\\|", 2);
                OrgId k = new OrgId(UUID.fromString(kr[0]));
                String kname = rt.describe.org(k);
                return confirm(discord, "charter admin guests " + StringArgumentType.escapeIfRequired(kname) + " add " + uuid + " "
                                + StringArgumentType.escapeIfRequired(kr[1]),
                        Text.get("discord.staff.guest_ask", "player", name, "kingdom", kname, "role", kr[1]), who);
            }
            case "lord": {
                if (org.isEmpty()) return card(who, null);
                return confirm(discord, "charter admin faction leader " + quoted(org.get()) + " " + uuid,
                        Text.get("discord.staff.lord_ask", "player", name, "kingdom", rt.describe.org(org.get())), who);
            }
            case "rel": {
                if (org.isEmpty()) return card(who, null);
                return confirm(discord, "charter admin faction remove " + quoted(org.get()) + " " + uuid,
                        Text.get("discord.staff.release_ask", "player", name, "kingdom", rt.describe.org(org.get())), who);
            }
            case "free":
                return confirm(discord, "charter admin justice free " + uuid, Text.get("discord.staff.free_ask", "player", name), who);
            case "freeze":
                return confirm(discord, "charter admin freeze " + uuid, Text.get("discord.staff.freeze_ask", "player", name), who);
            case "unfreeze":
                return confirm(discord, "charter admin unfreeze " + uuid, Text.get("discord.staff.unfreeze_ask", "player", name), who);
            case "hold": {
                String kname = DiscordUi.field(data, "kingdom");
                Optional<Organization> k = kingdoms().stream().filter(o -> kname != null && o.name().equalsIgnoreCase(kname.strip())).findFirst();
                if (k.isEmpty()) return card(who, Text.get("discord.staff.no_kingdom", "kingdom", String.valueOf(kname)));
                String time = DiscordUi.field(data, "time");
                if (time == null || !time.strip().toLowerCase(Locale.ROOT).matches("(\\d{1,4}[smhdw])+")) return card(who, Text.get("discord.staff.hold_bad"));
                String cell = DiscordUi.field(data, "cell");
                boolean inCell = cell != null && !cell.isBlank();
                String command = "charter admin justice " + (inCell ? "prisoner " : "bond ") + uuid + " " + quoted(k.get().id)
                        + (inCell ? " " + StringArgumentType.escapeIfRequired(cell.strip()) : "") + " " + time.strip().toLowerCase(Locale.ROOT);
                return confirm(discord, command, Text.get(inCell ? "discord.staff.hold_cell_ask" : "discord.staff.hold_bond_ask",
                        "player", name, "kingdom", k.get().name(), "cell", inCell ? cell.strip() : "", "time", time.strip()), who);
            }
            case "pardon":
                return confirm(discord, "charter admin pardon " + uuid, Text.get("discord.staff.pardon_ask", "player", name), who);
            case "pay": {
                // Currency answers on its own thread; names are read back on the server thread.
                later = rt.state.payment.paymentsOfPlayer(who.value(), 15).thenApplyAsync(rows -> payments(who, name, rows), server);
                return DiscordUi.msg().line(Text.get("discord.staff.looking")).build();
            }
            case "bal":
                return card(who, String.join("\n", run(staff, "chartercurrency balance " + name)));
            case "give":
            case "take": {
                long n = amount(DiscordUi.field(data, "amount"));
                if (n <= 0) return card(who, Text.get("discord.staff.bad_amount"));
                boolean give = verb.equals("give");
                return confirm(discord, "chartercurrency " + (give ? "add " : "remove ") + name + " " + n + " coin",
                        Text.get(give ? "discord.staff.give_ask" : "discord.staff.take_ask", "player", name, "amount", n), who);
            }
            default:
                return menu(Text.get("discord.unknown"));
        }
    }

    // ---- ranks of any kingdom ----

    private JsonObject kingdomPick(String notice) {
        var m = DiscordUi.msg();
        if (notice != null) m.line(notice).line("");
        m.bold(Text.get("book.ranks.title"));
        List<DiscordUi.Option> options = new ArrayList<>();
        for (Organization o : kingdoms()) options.add(new DiscordUi.Option(o.name(), o.id.value().toString(), null));
        m.select("cs:krk", Text.get("discord.staff.ranks_pick"), options);
        return m.button(DiscordUi.SECONDARY, Text.get("discord.button.back"), "cs:menu").build();
    }

    /** A kingdom's ladder, a rank to pick, Add a rank, and a title button for each Lord. */
    JsonObject kingdomRanks(OrgId kingdom, String notice) {
        var st = rt.state;
        if (st.org(kingdom).isEmpty()) return kingdomPick(Text.get("discord.unknown"));
        var m = DiscordUi.msg();
        if (notice != null) m.line(notice).line("");
        DiscordBook.ladderLines(m, st, rt.describe, rt.clock.now(), kingdom);
        List<DiscordUi.Option> options = new ArrayList<>();
        for (Ranks.Rank r : st.ranks.ladder(kingdom)) {
            options.add(new DiscordUi.Option(r.name(), r.id(), Text.get("discord.book.ranks.held", "n", st.ranks.holders(st, kingdom, r.id()).size())));
        }
        m.select("cs:krank:" + kingdom.value(), Text.get("discord.book.ranks.pick"), options);
        if (st.ranks.ladder(kingdom).size() < Ranks.MAX_RANKS) m.button(DiscordUi.SUCCESS, Text.get("book.ranks.add"), "cs:m:kadd:" + kingdom.value());
        for (var seat : charter.gov.Deciders.of(st, kingdom).map(o -> o.holders()).orElse(List.of())) {
            m.button(DiscordUi.PRIMARY, Text.get("book.ranks.title_of", "player", rt.describe.player(seat.player())),
                    "cs:m:ktitle:" + kingdom.value() + ":" + seat.player().value());
        }
        m.row().button(DiscordUi.SECONDARY, Text.get("discord.button.back"), "cs:kr");
        return m.build();
    }

    /** One rank of any kingdom: rename, move, remove and what it may do. */
    JsonObject kingdomRank(OrgId kingdom, String rankId, String notice) {
        var st = rt.state;
        Optional<Ranks.Rank> rank = st.ranks.rank(kingdom, rankId);
        if (rank.isEmpty()) return kingdomRanks(kingdom, Text.get("book.ranks.gone"));
        var m = DiscordUi.msg();
        if (notice != null) m.line(notice).line("");
        DiscordBook.rankAbout(m, st, rt.clock.now(), kingdom, rank.get());
        int at = st.ranks.position(kingdom, rankId);
        int size = st.ranks.ladder(kingdom).size();
        boolean middle = !rankId.equals(Ranks.TOP) && !rankId.equals(Ranks.DEFAULT);
        String ids = kingdom.value() + ":" + rankId;
        m.button(DiscordUi.PRIMARY, Text.get("book.ranks.rename"), "cs:m:kren:" + ids);
        if (middle && at > 1) m.button(DiscordUi.SECONDARY, Text.get("book.ranks.up"), "cs:kup:" + ids);
        if (middle && at < size - 2) m.button(DiscordUi.SECONDARY, Text.get("book.ranks.down"), "cs:kdn:" + ids);
        if (middle) m.button(DiscordUi.DANGER, Text.get("book.ranks.remove"), "cs:krm:" + ids);
        if (!rankId.equals(Ranks.TOP)) {
            java.util.Set<charter.grant.Power> has = Ranks.powers(st, rt.clock.now(), kingdom, rankId);
            List<DiscordUi.Option> powers = new ArrayList<>();
            for (charter.grant.Power power : DiscordBook.rankPowers(book.doesNothing())) powers.add(DiscordBook.powerOption(power, has.contains(power)));
            m.select("cs:kpow:" + ids, Text.get("discord.book.ranks.power_pick"), powers);
        }
        m.row().button(DiscordUi.SECONDARY, Text.get("discord.button.back"), "cs:kranks:" + kingdom.value());
        return m.build();
    }

    /** Each rank change as the admin rank command it is, asked first like every staff action. */
    private JsonObject rankAsk(String discord, String verb, OrgId kingdom, String rankId, JsonObject data) {
        var st = rt.state;
        if (st.org(kingdom).isEmpty()) return kingdomPick(Text.get("discord.unknown"));
        String kname = rt.describe.org(kingdom);
        String base = "charter admin faction title " + StringArgumentType.escapeIfRequired(kname) + " ";
        boolean byRank = !verb.equals("kadd") && !verb.equals("ktitle");
        String rank = byRank ? st.ranks.rank(kingdom, rankId).map(Ranks.Rank::name).orElse(null) : null;
        if (byRank && rank == null) return kingdomRanks(kingdom, Text.get("book.ranks.gone"));
        switch (verb) {
            case "kadd": {
                String name = typedName(DiscordUi.field(data, "name"));
                if (name == null) return kingdomRanks(kingdom, Text.get("book.ranks.no_name"));
                return confirm(discord, base + "add " + name, Text.get("discord.staff.rank_add_ask", "rank", name, "kingdom", kname), null, kingdom);
            }
            case "kren": {
                String name = typedName(DiscordUi.field(data, "name"));
                if (name == null) return kingdomRank(kingdom, rankId, Text.get("book.ranks.no_name"));
                return confirm(discord, base + "rename " + rankId + " " + name,
                        Text.get("discord.staff.rank_rename_ask", "rank", rank, "kingdom", kname, "name", name), null, kingdom);
            }
            case "kup":
            case "kdn":
                return confirm(discord, base + (verb.equals("kup") ? "up " : "down ") + rankId,
                        Text.get(verb.equals("kup") ? "discord.staff.rank_up_ask" : "discord.staff.rank_down_ask", "rank", rank, "kingdom", kname), null, kingdom);
            case "krm": {
                List<Ranks.Rank> ladder = st.ranks.ladder(kingdom);
                return confirm(discord, base + "remove " + rankId, Text.get("discord.staff.rank_remove_ask", "rank", rank, "kingdom", kname,
                        "n", st.ranks.holders(st, kingdom, rankId).size(), "default", ladder.get(ladder.size() - 1).name()), null, kingdom);
            }
            case "kpow": {
                List<String> picked = DiscordUi.values(data);
                if (picked.isEmpty()) return kingdomRank(kingdom, rankId, null);
                charter.grant.Power power = charter.grant.Power.valueOf(picked.get(0));
                boolean on = !Ranks.powers(st, rt.clock.now(), kingdom, rankId).contains(power);
                return confirm(discord, base + "power " + rankId + " " + power.name().toLowerCase(Locale.ROOT) + (on ? " on" : " off"),
                        Text.get(on ? "discord.staff.rank_power_on_ask" : "discord.staff.rank_power_off_ask", "rank", rank, "kingdom", kname,
                                "power", charter.mc.Describe.power(power)), null, kingdom);
            }
            case "ktitle": {
                PlayerId lord = player(rankId);
                String who = rt.describe.player(lord);
                String top = st.ranks.ladder(kingdom).get(0).name();
                String typed = DiscordUi.field(data, "title");
                String title = typed == null || typed.isBlank() ? "" : typedName(typed);
                if (title == null) return kingdomRanks(kingdom, Text.get("book.ranks.no_title", "top", top));
                return confirm(discord, base + "lordtitle " + lord.value() + (title.isEmpty() ? "" : " " + title),
                        title.isEmpty() ? Text.get("discord.staff.title_clear_ask", "player", who, "top", top)
                                : Text.get("discord.staff.title_ask", "player", who, "title", title), null, kingdom);
            }
            default:
                return menu(Text.get("discord.unknown"));
        }
    }

    /** A typed rank name or title on one line, or null when there is nothing usable. The command checks it again. */
    static String typedName(String typed) {
        if (typed == null) return null;
        String s = typed.strip().replaceAll("\\s+", " ");
        return s.isEmpty() || s.length() > 64 ? null : s;
    }

    private static OrgId org(String s) {
        return new OrgId(UUID.fromString(s));
    }

    // ---- answers that come later ----

    private java.util.concurrent.CompletableFuture<JsonObject> later;

    /** A reply that needs more time (a payment history, a Ledger search), set by the last click; taken once. */
    public java.util.concurrent.CompletableFuture<JsonObject> takeLater() {
        var l = later;
        later = null;
        return l;
    }

    private JsonObject payments(PlayerId who, String name, List<Map<String, Object>> rows) {
        var m = DiscordUi.msg().bold(Text.get("discord.staff.payments_of", "player", name));
        if (rows.isEmpty()) m.line(Text.get("discord.staff.payments_none"));
        long now = System.currentTimeMillis();
        for (Map<String, Object> r : rows) {
            long at = r.get("at") instanceof Number n ? n.longValue() : now;
            long marks = r.get("marks") instanceof Number n ? n.longValue() : 0;
            boolean in = "in".equals(r.get("direction"));
            String other = r.get("other") == null ? "" : String.valueOf(r.get("other"));
            if (other.startsWith("org:")) {
                try {
                    other = rt.describe.org(new OrgId(UUID.fromString(other.substring(4))));
                } catch (IllegalArgumentException notAnId) {
                    // left as Currency sent it
                }
            }
            m.line(Text.get(in ? "discord.staff.payment_in" : "discord.staff.payment_out", "ago", ago(now - at),
                    "amount", Coin.words(marks), "other", other, "kind", String.valueOf(r.get("kind"))));
        }
        return m.button(DiscordUi.SECONDARY, Text.get("discord.button.back"), "cs:who:" + who.value()).build();
    }

    static String ago(long millis) {
        long minutes = Math.max(0, millis / 60_000);
        if (minutes < 60) return minutes + "m";
        if (minutes < 48 * 60) return (minutes / 60) + "h";
        return (minutes / (24 * 60)) + "d";
    }

    /**
     * A Ledger search by player, by place (x y z in the overworld), or both, since a time ("2h", "1d"). Ledger answers
     * on its own thread, so the summary follows once its first page arrives.
     */
    JsonObject ledger(PlayerId staff, String who, String where, String since) {
        StringBuilder cmd = new StringBuilder("ledger search");
        if (who != null && !who.isBlank()) {
            if (!who.strip().matches("[A-Za-z0-9_.]{1,32}")) return menu(Text.get("discord.staff.ledger_bad"));
            cmd.append(" source:").append(who.strip());
        }
        Vec3 at = Vec3.ZERO;
        if (where != null && !where.isBlank()) {
            String[] xyz = where.strip().replace(",", " ").split("\\s+");
            if (xyz.length != 3) return menu(Text.get("discord.staff.ledger_bad"));
            try {
                at = new Vec3(Integer.parseInt(xyz[0]) + 0.5, Integer.parseInt(xyz[1]), Integer.parseInt(xyz[2]) + 0.5);
            } catch (NumberFormatException bad) {
                return menu(Text.get("discord.staff.ledger_bad"));
            }
            cmd.append(" range:").append(LEDGER_RANGE);
        }
        if (cmd.length() == "ledger search".length()) return menu(Text.get("discord.staff.ledger_bad"));
        String span = since == null || since.isBlank() ? "1d" : since.strip().toLowerCase(Locale.ROOT);
        if (!span.matches("\\d{1,3}[smhdw]")) return menu(Text.get("discord.staff.ledger_bad"));
        cmd.append(" after:").append(span);
        List<String> lines = new java.util.concurrent.CopyOnWriteArrayList<>();
        String command = cmd.toString();
        execute(staff, command, lines, at);
        later = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            long until = System.currentTimeMillis() + 10_000;
            while (System.currentTimeMillis() < until && !LedgerSummary.finished(lines)) {
                try {
                    Thread.sleep(250);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            return DiscordUi.msg().bold(Text.get("discord.staff.ledger")).line("`/" + command + "`")
                    .line(LedgerSummary.summary(lines)).button(DiscordUi.SECONDARY, Text.get("discord.button.back"), "cs:menu").build();
        });
        return DiscordUi.msg().line(Text.get("discord.staff.looking")).build();
    }

    static final int LEDGER_RANGE = 8;

    /** A faction as the admin commands read it: its id, "org:<uuid>", quoted. */
    static String quoted(OrgId org) {
        return StringArgumentType.escapeIfRequired(org.toString());
    }

    /** A whole number of Sovereigns from 1 to 10,000, or 0. */
    static long amount(String typed) {
        if (typed == null) return 0;
        try {
            long n = Long.parseLong(typed.strip().replace(",", ""));
            return n >= 1 && n <= 10_000 ? n : 0;
        } catch (NumberFormatException bad) {
            return 0;
        }
    }

    /** The modal a {@code cs:m:} button opens, built without the game state (it must answer at once). */
    public static JsonObject modal(String id) {
        if ("cs:m:find".equals(id)) {
            return DiscordUi.modal("cs:find", Text.get("discord.staff.find"),
                    List.<String[]>of(new String[] {"name", Text.get("discord.book.members.invite_name")}));
        }
        if (id.startsWith("cs:m:hold:")) {
            return DiscordUi.modal("cs:hold:" + id.substring(10), Text.get("discord.staff.hold"), List.<String[]>of(
                    new String[] {"kingdom", Text.get("discord.staff.hold_kingdom")},
                    new String[] {"cell", Text.get("discord.staff.hold_cell"), "optional"},
                    new String[] {"time", Text.get("discord.staff.hold_time")}));
        }
        if ("cs:m:ledger".equals(id)) {
            return DiscordUi.modal("cs:ledger", Text.get("discord.staff.ledger"), List.<String[]>of(
                    new String[] {"who", Text.get("discord.staff.ledger_who"), "optional"},
                    new String[] {"where", Text.get("discord.staff.ledger_where"), "optional"},
                    new String[] {"since", Text.get("discord.staff.ledger_since"), "optional"}));
        }
        if (id.startsWith("cs:m:kadd:")) {
            return DiscordUi.modal("cs:kadd:" + id.substring(10), Text.get("book.ranks.add"),
                    List.<String[]>of(new String[] {"name", Text.get("discord.book.ranks.name")}));
        }
        if (id.startsWith("cs:m:kren:")) {
            return DiscordUi.modal("cs:kren:" + id.substring(10), Text.get("book.ranks.rename_title"),
                    List.<String[]>of(new String[] {"name", Text.get("discord.book.ranks.new_name")}));
        }
        if (id.startsWith("cs:m:ktitle:")) {
            return DiscordUi.modal("cs:ktitle:" + id.substring(12), Text.get("book.ranks.title_form"),
                    List.<String[]>of(new String[] {"title", Text.get("discord.book.ranks.title_field"), "optional"}));
        }
        if (id.startsWith("cs:m:give:") || id.startsWith("cs:m:take:")) {
            String verb = id.substring(5, 9);
            String who = id.substring(10);
            return DiscordUi.modal("cs:" + verb + ":" + who, Text.get(verb.equals("give") ? "discord.staff.give" : "discord.staff.take"),
                    List.<String[]>of(new String[] {"amount", Text.get("discord.staff.amount")}));
        }
        return null;
    }

    private static PlayerId player(String s) {
        return new PlayerId(UUID.fromString(s));
    }
}
