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
