package charter.gametest;

import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.discord.DiscordBook;
import charter.mc.discord.DiscordStaff;
import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;

import java.util.UUID;

/**
 * The book on Discord on a real server: staff act through the server's own admin commands as an operator who is not
 * online, on a player who is not online either, and the siege log names them; a player who is not an operator is
 * not staff; a Lord releases an offline member by id.
 */
public final class DiscordBookGameTest {

    @GameTest(maxTicks = 100)
    public void offlineStaffRunAdminCommandsOnOfflinePlayers(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            var rt = kit.rt;
            ServerPlayer lord = kit.faction("DiscordBk");
            OrgId org = kit.orgOf(lord);
            long now = rt.clock.now();

            PlayerId op = new PlayerId(UUID.nameUUIDFromBytes("discord-book-op".getBytes()));
            PlayerId away = new PlayerId(UUID.nameUUIDFromBytes(("discord-book-away" + System.nanoTime()).getBytes()));
            rt.state.touch(op, "DiscordBkOp", now);
            rt.state.touch(away, "DiscordBkAway", now);
            NameAndId opProfile = new NameAndId(op.value(), "DiscordBkOp");
            try {
                helper.assertTrue(!DiscordStaff.isOp(kit.server, op, "DiscordBkOp"), "A player who is not an operator counted as one");
                kit.server.getPlayerList().op(opProfile, java.util.Optional.of(net.minecraft.server.permissions.LevelBasedPermissionSet.OWNER), java.util.Optional.of(false));
                helper.assertTrue(DiscordStaff.isOp(kit.server, op, "DiscordBkOp"), "An offline operator was not seen as one");

                DiscordBook book = new DiscordBook(rt.state, rt.engine, rt.describe, k -> null, p -> false);
                DiscordStaff staff = new DiscordStaff(kit.server, rt, book);
                JsonObject asked = staff.click("111111111111111111", op, "cs:add:" + away.value(), select(org.value().toString()), 0);
                String yes = token(asked);
                helper.assertTrue(yes != null, "Adding to a kingdom did not ask to confirm: " + asked);
                helper.assertTrue(!rt.state.isMember(away, org), "The add ran before the Yes");
                JsonObject wrong = staff.click("222222222222222222", op, yes, new JsonObject(), 0);
                helper.assertTrue(!rt.state.isMember(away, org), "Another Discord account used someone else's Yes: " + wrong);

                JsonObject asked2 = staff.click("111111111111111111", op, "cs:add:" + away.value(), select(org.value().toString()), 0);
                staff.click("111111111111111111", op, token(asked2), new JsonObject(), 0);
                helper.assertTrue(rt.state.isMember(away, org), "An offline staff member could not add an offline player");

                PlayerId lordId = new PlayerId(lord.getUUID());
                book.release(lordId, away);
                helper.assertTrue(!rt.state.isMember(away, org), "The Lord could not release an offline member from Discord");
                helper.succeed();
            } finally {
                kit.server.getPlayerList().deop(opProfile);
            }
        }
    }

    /**
     * Ranks from Discord on a real server: a member who may not manage ranks is refused; the Lord adds, renames and
     * removes a rank by id; the role book sees the new rank at the next pass.
     */
    @GameTest(maxTicks = 100)
    public void aLordChangesRanksFromDiscord(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            var rt = kit.rt;
            ServerPlayer lordPlayer = kit.faction("DiscordRk");
            OrgId org = kit.orgOf(lordPlayer);
            PlayerId lord = new PlayerId(lordPlayer.getUUID());
            PlayerId plain = new PlayerId(UUID.nameUUIDFromBytes(("discord-rank-plain" + System.nanoTime()).getBytes()));
            rt.state.touch(plain, "DiscordRkPlain", rt.clock.now());
            rt.engine.run(new charter.engine.Actor.Admin("gametest"), new charter.org.actions.InviteMember(org, plain));
            rt.engine.run(new charter.engine.Actor.Player(plain), new charter.org.actions.AcceptInvite(plain, org));
            helper.assertTrue(rt.state.isMember(plain, org), "The plain member did not join");
            DiscordBook book = new DiscordBook(rt.state, rt.engine, rt.describe, k -> null, p -> false);

            int before = rt.state.ranks.ladder(org).size();
            book.click(plain, "cb:radd", modal("name", "Spy"));
            helper.assertTrue(rt.state.ranks.ladder(org).size() == before, "A member who may not manage ranks added one from Discord");

            book.click(lord, "cb:radd", modal("name", "Queen"));
            var queen = rt.state.ranks.find(org, "Queen");
            helper.assertTrue(queen.isPresent(), "The Lord could not add a rank from Discord");
            String id = queen.get().id();
            String kingdomName = rt.describe.org(org);
            var plan = new charter.mc.discord.RoleBook().plan(charter.mc.discord.DiscordBridge.kingdoms(rt), java.util.Map.of());
            helper.assertTrue(plan.create().stream().anyMatch(c -> c.name().equals("Queen of " + kingdomName)),
                    "The role pass does not see the rank added from Discord: " + plan.create());

            book.click(lord, "cb:rren:" + id, modal("name", "Duchess"));
            helper.assertTrue(rt.state.ranks.rank(org, id).map(charter.org.Ranks.Rank::name).orElse("").equals("Duchess"),
                    "The Lord could not rename a rank from Discord");
            book.setRank(lord, plain, id);
            helper.assertTrue(rt.state.ranks.rankOf(rt.state, plain).map(charter.org.Ranks.Rank::id).orElse("").equals(id), "The rank was not given");
            book.click(lord, "cb:rrm:" + id, new JsonObject());
            helper.assertTrue(rt.state.ranks.rank(org, id).isEmpty(), "The Lord could not remove a rank from Discord");
            helper.assertTrue(rt.state.ranks.rankOf(rt.state, plain).map(charter.org.Ranks.Rank::id).orElse("").equals(charter.org.Ranks.DEFAULT),
                    "The holder of a removed rank did not drop to the default");
            helper.succeed();
        }
    }

    /** Staff add a rank to a kingdom they are not in, through the admin command, after the Yes, as an offline operator. */
    @GameTest(maxTicks = 100)
    public void staffAddARankToAnotherKingdom(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            var rt = kit.rt;
            ServerPlayer lord = kit.faction("DiscordSt");
            OrgId org = kit.orgOf(lord);
            PlayerId op = new PlayerId(UUID.nameUUIDFromBytes(("discord-rank-op" + System.nanoTime()).getBytes()));
            rt.state.touch(op, "DiscordRkOp", rt.clock.now());
            NameAndId opProfile = new NameAndId(op.value(), "DiscordRkOp");
            try {
                kit.server.getPlayerList().op(opProfile, java.util.Optional.of(net.minecraft.server.permissions.LevelBasedPermissionSet.OWNER), java.util.Optional.of(false));
                DiscordBook book = new DiscordBook(rt.state, rt.engine, rt.describe, k -> null, p -> false);
                DiscordStaff staff = new DiscordStaff(kit.server, rt, book);
                helper.assertTrue(rt.state.membership(op).isEmpty(), "The operator should be in no kingdom");
                JsonObject page = staff.click("111111111111111111", op, "cs:krk", select(org.value().toString()), 0);
                helper.assertTrue(page.toString().contains("cs:m:kadd:" + org.value()), "The staff ranks page has no Add a rank: " + page);
                JsonObject asked = staff.click("111111111111111111", op, "cs:kadd:" + org.value(), modal("name", "Queen"), 0);
                helper.assertTrue(rt.state.ranks.find(org, "Queen").isEmpty(), "The rank was added before the Yes");
                JsonObject done = staff.click("111111111111111111", op, token(asked), new JsonObject(), 0);
                helper.assertTrue(rt.state.ranks.find(org, "Queen").isPresent(), "Staff could not add a rank to another kingdom: " + done);
                helper.assertTrue(done.toString().contains("cs:krank:" + org.value()), "After the Yes, staff are not back on that kingdom's ranks: " + done);
                helper.succeed();
            } finally {
                kit.server.getPlayerList().deop(opProfile);
            }
        }
    }

    /** A modal's answer: one text field. */
    private static JsonObject modal(String field, String value) {
        JsonObject input = new JsonObject();
        input.addProperty("type", 4);
        input.addProperty("custom_id", field);
        input.addProperty("value", value);
        com.google.gson.JsonArray inner = new com.google.gson.JsonArray();
        inner.add(input);
        JsonObject row = new JsonObject();
        row.addProperty("type", 1);
        row.add("components", inner);
        com.google.gson.JsonArray rows = new com.google.gson.JsonArray();
        rows.add(row);
        JsonObject data = new JsonObject();
        data.add("components", rows);
        return data;
    }

    private static JsonObject select(String value) {
        JsonObject data = new JsonObject();
        com.google.gson.JsonArray values = new com.google.gson.JsonArray();
        values.add(value);
        data.add("values", values);
        return data;
    }

    /** The custom id of the Yes button on a confirm, or null. */
    private static String token(JsonObject message) {
        for (var row : message.getAsJsonArray("components")) {
            for (var c : row.getAsJsonObject().getAsJsonArray("components")) {
                JsonObject o = c.getAsJsonObject();
                if (o.has("custom_id") && o.get("custom_id").getAsString().startsWith("cs:do:")) return o.get("custom_id").getAsString();
            }
        }
        return null;
    }
}
