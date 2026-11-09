package charter.mc;

import charter.id.PlayerId;
import charter.mc.discord.DiscordBridge;
import charter.mc.discord.LinkBook;
import charter.mc.discord.NoticeGate;

import java.util.List;
import java.util.Map;
import java.util.Random;

import static charter.mc.FabricSuite.check;

/** Raids outside the game: who hears of a raid on Discord, and the raid lines players read. */
final class RaidTextTest {

    private RaidTextTest() {
    }

    static void run() {
        discordTellsLinkedMembersWhoHaveNotMuted();
        theRaidLinesAreShortAndHaveTheirHoles();
    }

    static void discordTellsLinkedMembersWhoHaveNotMuted() {
        PlayerId linked = new PlayerId(java.util.UUID.randomUUID());
        PlayerId muted = new PlayerId(java.util.UUID.randomUUID());
        PlayerId unlinked = new PlayerId(java.util.UUID.randomUUID());
        LinkBook links = new LinkBook(new Random(1), 60_000);
        links.link(linked, "111");
        links.link(muted, "222");
        NoticeGate gate = new NoticeGate(0, 0);
        gate.setMuted(muted, true);
        check("raid discord: only the linked member who has not muted",
                List.of("111").equals(DiscordBridge.raidRecipients(links, gate, List.of(linked, muted, unlinked))));
        check("raid discord: no gate tells every linked member",
                List.of("111", "222").equals(DiscordBridge.raidRecipients(links, null, List.of(linked, muted, unlinked))));
    }

    static void theRaidLinesAreShortAndHaveTheirHoles() {
        Map<String, String> text = Text.defaults();
        Map<String, List<String>> holes = Map.ofEntries(
                Map.entry("raid.horn.confirm", List.of("{kingdom}", "{writ}", "{minutes}")),
                Map.entry("raid.started", List.of("{kingdom}", "{minutes}")),
                Map.entry("raid.started.notice", List.of("{kingdom}", "{minutes}")),
                Map.entry("raid.bar", List.of("{raider}", "{kingdom}", "{time}", "{near}", "{slots}", "{max}")),
                Map.entry("raid.granary", List.of()),
                Map.entry("raid.locked.ender_chest", List.of()),
                Map.entry("raid.locked.item", List.of()),
                Map.entry("raid.locked.stolen", List.of()),
                Map.entry("raid.locked.command", List.of()),
                Map.entry("teleport.raiding", List.of()),
                Map.entry("notice.raid_on_you", List.of("{raider}", "{kingdom}")),
                Map.entry("notice.raid_got_away", List.of("{raider}", "{how}", "{slots}", "{coin}")),
                Map.entry("notice.raid_stopped", List.of("{raider}", "{how}")),
                Map.entry("notice.raid_you_got_away", List.of("{kingdom}", "{writ}")),
                Map.entry("notice.raid_you_lost", List.of("{kingdom}", "{writ}")),
                Map.entry("discord.raid", List.of("{raider}", "{kingdom}", "{minutes}")));
        holes.forEach((key, want) -> {
            String line = text.get(key);
            check("raid text: " + key + " exists", line != null);
            if (line == null) return;
            check("raid text: " + key + " is short", line.length() <= 140);
            for (String hole : want) check("raid text: " + key + " has " + hole, line.contains(hole));
        });
    }
}
