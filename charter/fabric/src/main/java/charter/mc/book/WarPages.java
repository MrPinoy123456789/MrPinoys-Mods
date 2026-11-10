package charter.mc.book;

import charter.engine.Outcome;
import charter.id.CoreId;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.land.Core;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.cmd.Chat;
import charter.org.MemberRecord;
import charter.siege.WarBook;
import charter.siege.actions.DeclareWar;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * "War": the wars against the player's nation and by it, and the outposts of other nations it may name (protected
 * keeps, O1). The only goal is to capture an outpost; the page says what that takes, in plain words, before it asks.
 */
public final class WarPages {

    /** At most this many outposts are listed as targets. */
    private static final int TARGETS_MAX = 8;

    private WarPages() {
    }

    private static CharterRuntime rt() {
        return CharterServer.runtime();
    }

    private static OrgId nation(ServerPlayer player) {
        return rt().state.membership(new PlayerId(player.getUUID())).map(MemberRecord::org).map(rt().state::root).orElse(null);
    }

    /** War opened from My kingdom, its home. */
    public static void page(ServerPlayer player, String notice) {
        page(player, notice, MemberPages::faction);
    }

    /**
     * Targets first, named by direction and distance; the rules wait behind How war works. {@code parent} is the page
     * War was opened from (My kingdom, or Needs you): Back returns there, also after a page inside War.
     */
    public static void page(ServerPlayer player, String notice, BiConsumer<ServerPlayer, String> parent) {
        CharterRuntime rt = rt();
        OrgId nation = nation(player);
        if (nation == null) {
            NewcomerPages.home(player, null);
            return;
        }
        // Opening the War page is how the war hint is learned, and it writes the Primer's war section.
        charter.mc.hints.Hints.learn(player, charter.gov.HintBook.WAR);
        long now = rt.state.siegeClock.now();
        List<String> status = new ArrayList<>();
        for (WarBook.Goal goal : rt.state.wars.goals) {
            if (goal.defender.equals(nation)) status.add(against(rt, goal, now));
        }
        for (WarBook.Goal goal : rt.state.wars.goals) {
            if (goal.attacker.equals(nation)) status.add(by(rt, goal, now));
        }
        for (WarBook.Truce truce : rt.state.wars.truces) {
            if (now >= truce.untilSiege() || !(truce.a().equals(nation) || truce.b().equals(nation))) continue;
            OrgId other = truce.a().equals(nation) ? truce.b() : truce.a();
            status.add(Text.get("book.war.truce", "org", rt.describe.org(other), "time", Chat.duration(truce.untilSiege() - now)));
        }
        List<Core> mine = rt.state.cores().stream()
                .filter(c -> !c.isKeep() && c.activeCamp() && rt.state.root(c.owner).equals(nation)).toList();
        var land = new charter.land.LandGraph(rt.state, rt.knobs);
        List<Core> targets = new ArrayList<>();
        for (Core target : rt.state.cores()) {
            if (target.isKeep() || !target.activeCamp()) continue;
            OrgId defender = rt.state.root(target.owner);
            if (defender.equals(nation) || rt.state.org(defender).map(o -> o.npc || o.adminKingdom).orElse(true)) continue;
            if (rt.state.wars.against(target.id).isPresent()) continue;
            // A war is fought between two touching outposts, so only a neighbour of one of yours can be named.
            if (mine.stream().noneMatch(m -> land.touching(m, target))) continue;
            targets.add(target);
        }
        targets.sort(java.util.Comparator.comparingDouble(t -> distance(player, t)));
        List<BookButton> buttons = new ArrayList<>();
        // Room is kept for The season, How war works and, while bounties are on, the Bounty Board.
        boolean bounties = rt.knobs.bountyEnabled;
        boolean beef = charter.season.WarWeek.on(rt.knobs);
        for (Core target : targets.stream().limit(TARGETS_MAX - 2 - (bounties ? 1 : 0) - (beef ? 1 : 0)).toList()) {
            CoreId id = target.id;
            String label = Text.get("book.war.target", "org", BookDialogs.clip(rt.describe.org(rt.state.root(target.owner)), 10),
                    "n", Math.round(distance(player, target)), "dir", direction(player, target));
            buttons.add(BookDialogs.act(player, label, null, p -> confirm(p, id, parent)).icon(BookIcons.WAR));
        }
        if (mine.isEmpty()) status.add(Text.get("book.war.need_outpost"));
        else if (targets.isEmpty()) status.add(Text.get("book.war.no_targets"));
        buttons.add(BookDialogs.act(player, Text.get("book.season.button"), null,
                p -> SeasonPages.page(p, null, (q, n) -> page(q, n, parent))).icon(BookIcons.WAR));
        if (beef) buttons.add(BookDialogs.act(player, Text.get("book.war.beef"), null,
                p -> BeefPages.page(p, null, (q, n) -> page(q, n, parent))).icon(BookIcons.WAR));
        if (bounties) buttons.add(BookDialogs.act(player, Text.get("book.war.bounties"), null, p -> BountyPages.board(p, null)).icon(BookIcons.LEADER));
        buttons.add(BookDialogs.act(player, Text.get("book.war.how"), null, p -> rules(p, parent)).icon(BookIcons.WORDS));
        List<net.minecraft.network.chat.Component> text = new ArrayList<>();
        if (!status.isEmpty()) text.add(BookDialogs.text(String.join("\n", status)));
        BookDialogs.show(player, BookDialogs.list(Text.get("book.war.title"), BookDialogs.withNotice(notice, text), buttons,
                BookDialogs.back(player, p -> parent.accept(p, null))));
    }

    /** How war works, in plain words, read only. */
    private static void rules(ServerPlayer player, BiConsumer<ServerPlayer, String> parent) {
        CharterRuntime rt = rt();
        BookDialogs.show(player, BookDialogs.notice(Text.get("book.war.how"), List.of(
                BookDialogs.text(Text.get("book.war.intro")),
                BookDialogs.text(notice(rt)),
                BookDialogs.text(Text.get("book.war.rules_lapse", "days", rt.knobs.truceDays, "percent", rt.knobs.warStakePercent))),
                BookDialogs.back(player, p -> page(p, null, parent))));
    }

    private static double distance(ServerPlayer player, Core target) {
        double dx = target.center.x() * 16 + 8 - player.getX();
        double dz = target.center.z() * 16 + 8 - player.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** The main compass direction from the player to the target: north, south, east or west. */
    static String direction(ServerPlayer player, Core target) {
        double dx = target.center.x() * 16 + 8 - player.getX();
        double dz = target.center.z() * 16 + 8 - player.getZ();
        String key = Math.abs(dx) >= Math.abs(dz) ? (dx >= 0 ? "east" : "west") : (dz >= 0 ? "south" : "north");
        return Text.get("book.dir." + key);
    }

    private static String against(CharterRuntime rt, WarBook.Goal goal, long now) {
        String site = rt.describe.core(goal.outpost);
        String attacker = rt.describe.org(goal.attacker);
        if (!goal.opened) {
            return Text.get("book.war.against_waiting", "org", attacker, "site", site, "time", Chat.duration(waiting(rt, goal, now)));
        }
        return Text.get("book.war.against_open", "org", attacker, "site", site, "minutes", rt.knobs.outpostCaptureMinutes,
                "time", Chat.duration(left(rt, goal, now)));
    }

    private static String by(CharterRuntime rt, WarBook.Goal goal, long now) {
        String site = rt.describe.core(goal.outpost);
        String defender = rt.describe.org(goal.defender);
        if (!goal.opened) {
            return Text.get("book.war.by_waiting", "org", defender, "site", site, "time", Chat.duration(waiting(rt, goal, now)));
        }
        return Text.get("book.war.by_open", "org", defender, "site", site, "minutes", rt.knobs.outpostCaptureMinutes,
                "time", Chat.duration(left(rt, goal, now)));
    }

    /** How long, and when, a war is fought: the plain rule, or with the war week on, Saturday's window. */
    static String notice(CharterRuntime rt) {
        int[] w = charter.season.WarWeek.window(rt.knobs.warWindow);
        if (!charter.season.WarWeek.on(rt.knobs) || w == null) {
            return Text.get("book.war.confirm_notice", "hours", rt.knobs.warGoalNoticeHours, "minutes", rt.knobs.outpostCaptureMinutes,
                    "total", rt.knobs.warGoalHours, "attackers", rt.knobs.warMinAttackers);
        }
        String zone = "America/Los_Angeles".equals(rt.knobs.scheduleZone) ? "Pacific" : rt.knobs.scheduleZone;
        return Text.get("book.war.week_notice", "from", hhmm(w[0]), "to", hhmm(w[1]), "zone", zone,
                "minutes", rt.knobs.outpostCaptureMinutes, "attackers", rt.knobs.warMinAttackers);
    }

    private static String hhmm(int weekMinute) {
        int m = weekMinute % (24 * 60);
        return String.format(java.util.Locale.ROOT, "%02d:%02d", m / 60, m % 60);
    }

    /** Until capture may begin: the notice, and with the war week on, Saturday's window too. */
    static long waiting(CharterRuntime rt, WarBook.Goal goal, long now) {
        long notice = Math.max(0, goal.opensAt - now);
        if (!charter.season.WarWeek.on(rt.knobs)) return notice;
        long wall = rt.clock.now() + notice;
        int[] w = charter.season.WarWeek.window(rt.knobs.warWindow);
        long opens = charter.season.WarWeek.warWindow(rt.knobs, wall) || w == null ? wall : charter.season.WarWeek.next(rt.knobs, wall, w[0]);
        return Math.max(0, opens - rt.clock.now());
    }

    /** Until the war ends: its length, or with the war week on, until Saturday's window closes. */
    static long left(CharterRuntime rt, WarBook.Goal goal, long now) {
        if (charter.season.WarWeek.on(rt.knobs) && goal.lapsesAtWall > 0) return Math.max(0, goal.lapsesAtWall - rt.clock.now());
        return goal.expiresAt - now;
    }

    /** What declaring means, in plain words, then the question. */
    private static void confirm(ServerPlayer player, CoreId outpost, BiConsumer<ServerPlayer, String> parent) {
        CharterRuntime rt = rt();
        Core target = rt.state.core(outpost).orElse(null);
        OrgId nation = nation(player);
        if (target == null || nation == null) {
            page(player, null, parent);
            return;
        }
        String org = rt.describe.org(rt.state.root(target.owner));
        var land = new charter.land.LandGraph(rt.state, rt.knobs);
        Core from = rt.state.cores().stream().filter(c -> !c.isKeep() && c.activeCamp() && rt.state.root(c.owner).equals(nation)
                && land.touching(c, target)).findFirst().orElse(null);
        CoreId fromId = from == null ? null : from.id;
        List<net.minecraft.network.chat.Component> body = List.of(
                BookDialogs.text(Text.get("book.war.confirm", "org", org, "site", rt.describe.core(outpost),
                        "from", from == null ? "?" : rt.describe.core(from.id))),
                BookDialogs.text(notice(rt)),
                BookDialogs.text(Text.get("book.war.confirm_lapse", "days", rt.knobs.truceDays,
                        "stake", charter.chronicle.ChronicleRenderer.coins(DeclareWar.stake(rt.knobs, target)), "org", org)));
        BookButton yes = BookDialogs.act(player, Text.get("book.war.declare_yes"), null, p -> {
            OrgId n = nation(p);
            if (n == null) {
                page(p, null, parent);
                return;
            }
            BookRouter.run(p, new DeclareWar(n, outpost, fromId), line -> page(p, BookResult.of(line, Text.get("book.war.declared")), parent));
        });
        BookDialogs.show(player, BookDialogs.confirm(Text.get("book.war.title"), body, yes, BookDialogs.back(player, p -> page(p, null, parent))));
    }
}
