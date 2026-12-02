package chartercurrency;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Team;

import java.util.ArrayList;
import java.util.List;

/**
 * Kingdom titles over names (owner, 2026-12-02): set live with {@code /chartercurrency title}, a member of the kingdom
 * gets the gold line and a non-member does not, clear takes it away, and the line hides like a name tag. Polymer is not
 * in the test server, so this also checks that without it no label is made.
 */
public final class KingdomTitleGameTest {

    private static final String ID = "gt_title_kingdom";
    private static final String TITLE = "Innkeepers of the Realm";

    @GameTest
    public void aTitleReachesItsMembersOnlyAndClearTakesItAway(GameTestHelper helper) {
        Services s = Services.current;
        var manual = s.kingdoms.manual();
        helper.assertTrue(s.kingdoms.manualActive(), "Charter is answering for kingdoms in this test server");
        manual.create(ID, "Title Kingdom");
        @SuppressWarnings("removal")
        ServerPlayer member = helper.makeMockServerPlayerInLevel();
        @SuppressWarnings("removal")
        ServerPlayer outsider = helper.makeMockServerPlayerInLevel();
        member.setGameMode(GameType.SURVIVAL);
        manual.setMember(member.getUUID(), ID);
        KingdomTitleLabels labels = s.titleLabels;
        try {
            // No title yet: nobody has the line.
            helper.assertTrue(labels.titleOf(member.getUUID()).isEmpty(), "A title is held before it is set");

            // Set it live, by name, from the console: members have it, others do not.
            List<String> lines = new ArrayList<>();
            helper.assertTrue(run(helper, lines, "chartercurrency title set \"Title Kingdom\" " + TITLE) == 1,
                    "title set failed: " + lines);
            helper.assertTrue(labels.titleOf(member.getUUID()).orElse("").equals(TITLE)
                            && labels.titleOf(outsider.getUUID()).isEmpty(),
                    "The title did not reach its member only");
            lines.clear();
            run(helper, lines, "chartercurrency title list");
            helper.assertTrue(lines.stream().anyMatch(l -> l.contains("Title Kingdom") && l.contains(TITLE)),
                    "title list does not show it: " + lines);

            // What the member's label shows: teamless, the title in gold over their name.
            String name = member.getName().getString();
            var look = KingdomTitleLabels.look(member, TITLE);
            helper.assertTrue(look.text() != null && look.text().getString().equals(TITLE + "\n" + name)
                            && TextColor.fromLegacyFormat(ChatFormatting.GOLD).equals(look.text().getSiblings().get(0).getStyle().getColor()),
                    "A teamless label is not the gold title over the name: " + look.text());

            // Hides like a name tag: sneaking keeps only the name, dimmed; invisible and spectator show nothing.
            member.setShiftKeyDown(true);
            var sneak = KingdomTitleLabels.look(member, TITLE);
            helper.assertTrue(sneak.text() != null && sneak.text().getString().equals(name) && sneak.discreet(),
                    "A sneaking teamless label keeps more or less than the name: " + sneak.text());
            member.setShiftKeyDown(false);
            member.setInvisible(true);
            helper.assertTrue(KingdomTitleLabels.look(member, TITLE).text() == null, "Invisible still shows");
            member.setInvisible(false);
            member.setGameMode(GameType.SPECTATOR);
            helper.assertTrue(KingdomTitleLabels.look(member, TITLE).text() == null, "A spectator shows");
            member.setGameMode(GameType.SURVIVAL);

            // On a team (the vanilla name stays): only the title, hidden when sneaking, off its feet or with hidden tags.
            var board = helper.getLevel().getServer().getScoreboard();
            PlayerTeam team = board.addPlayerTeam("cc_gt_title_" + Integer.toHexString(member.getId()));
            board.addPlayerToTeam(member.getScoreboardName(), team);
            var teamed = KingdomTitleLabels.look(member, TITLE);
            helper.assertTrue(teamed.text() != null && teamed.text().getString().equals(TITLE) && !teamed.teamless(),
                    "A teamed label is not just the title: " + teamed.text());
            member.setShiftKeyDown(true);
            helper.assertTrue(KingdomTitleLabels.look(member, TITLE).text() == null, "A teamed player sneaking still shows it");
            member.setShiftKeyDown(false);
            member.setPose(net.minecraft.world.entity.Pose.SWIMMING);
            helper.assertTrue(KingdomTitleLabels.look(member, TITLE).text() == null, "A swimming teamed player shows it");
            member.setPose(net.minecraft.world.entity.Pose.STANDING);
            team.setNameTagVisibility(Team.Visibility.NEVER);
            helper.assertTrue(KingdomTitleLabels.look(member, TITLE).text() == null, "A hidden name tag still shows the title");
            board.removePlayerTeam(team);

            // Bad input changes nothing.
            lines.clear();
            helper.assertTrue(run(helper, lines, "chartercurrency title set nowhere Some Title") != 1, "An unknown kingdom took a title");
            helper.assertTrue(run(helper, lines, "chartercurrency title set \"Title Kingdom\" Bad §cColour") != 1
                            && labels.titleOf(member.getUUID()).orElse("").equals(TITLE),
                    "A colour code was accepted, or it changed the title");

            // No Polymer here: no label is made for anyone.
            labels.joined(member);
            helper.assertTrue(!labels.active() && !labels.hasLabel(member.getUUID()), "A label was made without Polymer");

            // Clear takes it away from the member at once; clearing again says so.
            lines.clear();
            helper.assertTrue(run(helper, lines, "chartercurrency title clear \"Title Kingdom\"") == 1, "title clear failed: " + lines);
            helper.assertTrue(labels.titleOf(member.getUUID()).isEmpty(), "The member still has the title after clear");
            helper.assertTrue(run(helper, lines, "chartercurrency title clear \"Title Kingdom\"") != 1, "A second clear said it worked");
        } finally {
            labels.titles().clear(ID);
            manual.setMember(member.getUUID(), null);
            manual.remove(ID);
        }
        helper.succeed();
    }

    private static int run(GameTestHelper helper, List<String> lines, String command) {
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
        CommandSourceStack stack = helper.getLevel().getServer().createCommandSourceStack().withSource(sink);
        try {
            return helper.getLevel().getServer().getCommands().getDispatcher().execute(command, stack);
        } catch (CommandSyntaxException e) {
            lines.add("SYNTAX: " + e.getMessage());
            return -1;
        }
    }
}
