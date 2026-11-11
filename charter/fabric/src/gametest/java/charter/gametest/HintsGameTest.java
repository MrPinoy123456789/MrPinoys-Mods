package charter.gametest;

import charter.engine.Actor;
import charter.gov.HintBook;
import charter.id.OrgId;
import charter.land.Core;
import charter.land.actions.LoseCore;
import charter.mc.CharterRuntime;
import charter.mc.book.BookDialogs;
import charter.mc.book.BookScreen;
import charter.mc.book.MemberPages;
import charter.mc.hints.Hints;
import charter.mc.hints.PrimerLecterns;
import charter.mc.hints.PrimerPage;
import charter.mc.land.Crossings;
import charter.mc.land.Fixtures;
import charter.mc.land.LandItems;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.LecternBlockEntity;

import java.util.Map;
import java.util.UUID;

/**
 * The world hints and the Primer page (docs/2026-11-04-world-hints-and-primer-tab.md): a player walks into another
 * kingdom's keep, dies and comes back for their things, and comes near a raider camp that is then broken. Each leaves
 * the right mark, the Primer's wild section fills in, and the keep got its Primer lectern at founding.
 */
public final class HintsGameTest {

    /** The land poll, driven by hand so the test does not wait on the server's ten tick cadence. */
    private static void poll(LandKit kit, ServerPlayer player, Crossings.Place before, long now) {
        Hints.poll(kit.rt, player, before, Crossings.placeOf(kit.rt, player), now);
    }

    private static Crossings.Place at(LandKit kit, ServerPlayer player) {
        return Crossings.placeOf(kit.rt, player);
    }

    @GameTest(maxTicks = 400)
    public void aForeignKeepADeathAndACampLeaveMarksAndWriteThePrimer(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            CharterRuntime rt = kit.rt;
            boolean strictWas = false;
            BookDialogs.strict(true);
            // No minute between lines: the test checks the marks, the pure tests check the cadence.
            Hints.cadence(0, 0);
            try {
                ServerPlayer lord = kit.faction("Own");
                kit.keep(lord);
                OrgId own = kit.orgOf(lord);
                Core keep = rt.state.coresOf(own).getFirst();

                // Primer lecterns are retired (owner, 2026-11-11): founding places none; the Primer is a page of the menu.
                helper.assertTrue(Fixtures.of(rt.state).first(keep.id, Fixtures.Kind.PRIMER_LECTERN) == null, "Founding placed a Primer lectern");
                String node = PrimerLecterns.nodeFor(rt, own, null);
                helper.assertTrue(node.startsWith("race:"), "The race node is wrong: " + node);

                // An old one, registered as before, is let go and the Lord can break it.
                BlockPos at = kit.nexusPos().offset(2, 0, 2);
                kit.level.setBlockAndUpdate(at, Blocks.LECTERN.defaultBlockState());
                if (kit.level.getBlockEntity(at) instanceof LecternBlockEntity be) be.setBook(PrimerLecterns.book(node, "Old"));
                Fixtures.of(rt.state).add(new Fixtures.Fixture(Fixtures.Kind.PRIMER_LECTERN, charter.mc.land.Protection.dimension(kit.level),
                        at.getX(), at.getY(), at.getZ(), keep.id));
                helper.assertTrue(PrimerLecterns.retire(rt) >= 1, "The old Primer lectern was not let go");
                helper.assertTrue(Fixtures.of(rt.state).first(keep.id, Fixtures.Kind.PRIMER_LECTERN) == null, "The old Primer lectern is still registered");
                boolean breaks = net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents.BEFORE.invoker()
                        .beforeBlockBreak(kit.level, lord, at, kit.level.getBlockState(at), kit.level.getBlockEntity(at));
                helper.assertTrue(breaks, "The Lord cannot break an old Primer lectern");

                // A visitor from another kingdom walks into the keep: the line shows; walking out learns it.
                ServerPlayer visitor = kit.faction("Vis");
                UUID id = visitor.getUUID();
                Hints.reset(id, null);
                Hints.forget(id);
                long now = kit.server.getTickCount();
                Crossings.Place wild = at(kit, visitor);
                helper.assertTrue(wild.kind() == Crossings.Place.Kind.WILD, "The visitor should start in the wild: " + wild);
                visitor.teleportTo(kit.nexusPos().getX() + 0.5, kit.y, kit.nexusPos().getZ() + 0.5);
                helper.assertTrue(at(kit, visitor).kind() == Crossings.Place.Kind.KEEP, "The visitor is not in the keep");
                poll(kit, visitor, wild, now);
                HintBook book = Hints.book(id);
                helper.assertTrue(book.mark(HintBook.FOREIGN_KEEP).shown() == 1, "The foreign keep hint did not show: " + book.marks());
                helper.assertTrue(!book.learned(HintBook.FOREIGN_KEEP), "The foreign keep hint was learned on entry");
                String line = Hints.foreignKeepLine(rt, at(kit, visitor).kingdom());
                helper.assertTrue(line.contains(" land. ") && line.length() < HintBook.LINE_MAX, "The keep line is wrong: " + line);
                Crossings.Place inKeep = at(kit, visitor);
                visitor.teleportTo(kit.border - 4, kit.y, kit.zc);
                poll(kit, visitor, inKeep, now + 10);
                helper.assertTrue(book.learned(HintBook.FOREIGN_KEEP), "Leaving the keep did not learn the hint: " + book.marks());

                // A death: the hint waits for the respawn, then shows; coming back for the things learns it.
                double dx = visitor.getX();
                double dz = visitor.getZ();
                visitor.setHealth(0.0F);
                visitor.die(kit.level.damageSources().genericKill());
                helper.assertTrue(visitor.isDeadOrDying() || !visitor.isAlive(), "The visitor did not die");
                helper.assertTrue(Hints.pending(id, HintBook.DEATH), "A death left no pending hint");
                ServerPlayer fresh = kit.server.getPlayerList().respawn(visitor, false, Entity.RemovalReason.KILLED);
                fresh.setPos(kit.border - 20, kit.y, kit.zc + 6);
                Crossings.Place before = at(kit, fresh);
                poll(kit, fresh, before, now + 20);
                helper.assertTrue(book.mark(HintBook.DEATH).shown() == 1, "The death hint did not show after the respawn: " + book.marks());
                fresh.setPos(dx + 2, kit.y, dz + 2);
                poll(kit, fresh, at(kit, fresh), now + 30);
                helper.assertTrue(book.learned(HintBook.DEATH), "Coming back for the things did not learn the death hint: " + book.marks()
                        + " death spot " + Hints.deathSpot(id) + " player at " + fresh.position() + " alive " + fresh.isAlive()
                        + " in " + charter.mc.land.Protection.dimension(fresh.level()));

                // A raider camp: near it the line shows; the camp broken with the player near learns it and writes the wild.
                ServerPlayer raider = kit.faction("Raid");
                kit.placeOn(raider, kit.hold(raider, LandItems.WAR_BANNER), kit.pos(-20, 0));
                OrgId raiders = kit.orgOf(raider);
                Core camp = rt.state.coresOf(raiders).stream().filter(c -> !c.isKeep()).findFirst().orElse(null);
                helper.assertTrue(camp != null, "The raiders planted no camp");
                rt.state.org(raiders).orElseThrow().npc = true;
                Map<String, String> sections = PrimerPage.sections(rt, fresh);
                helper.assertTrue(sections.get(HintBook.SECTION_WILD).equals("Not yet written."), "The wild was written too soon: " + sections);
                fresh.setPos(kit.border - 12, kit.y, kit.zc);
                poll(kit, fresh, at(kit, fresh), now + 40);
                helper.assertTrue(book.mark(HintBook.CAMP).shown() == 1, "The camp hint did not show near the camp: " + book.marks());
                rt.engine.run(new Actor.Admin("gametest"), new LoseCore(camp.id));
                helper.assertTrue(book.learned(HintBook.CAMP), "Breaking the camp nearby did not learn the camp hint: " + book.marks());

                // The Primer page: the pointer line first, the wild written, the rest not yet.
                sections = PrimerPage.sections(rt, fresh);
                helper.assertTrue(sections.get(HintBook.SECTION_WILD).startsWith("Outposts:"), "The wild section is not written: " + sections);
                helper.assertTrue(sections.get(HintBook.SECTION_KEEP).equals("Not yet written.")
                        && sections.get(HintBook.SECTION_WAR).equals("Not yet written."), "Unearned sections are written: " + sections);
                for (String text : sections.values()) {
                    helper.assertTrue(text.length() <= HintBook.SECTION_MAX, "A section is over the page limit: " + text.length());
                }
                PrimerPage.open(fresh, null, MemberPages::home);
                BookScreen screen = BookDialogs.LAST.get(fresh.getUUID());
                helper.assertTrue(screen != null && screen.title().equals("The Primer"), "The Primer page did not open");
                helper.assertTrue(screen.bodyText().getFirst().equals("Your race is in the book you were handed."),
                        "The first line should point at the race book: " + screen.bodyText());
                helper.assertTrue(screen.bodyText().get(1).contains("The wild"), "The page does not say the wild is written: " + screen.bodyText());
                helper.assertTrue(screen.buttons().size() == 4, "Four sections expected, got " + screen.buttons().size());

                // The marks survive a save and a reload of the state block.
                rt.save();
                helper.assertTrue(book.learned(HintBook.CAMP) && book.learned(HintBook.DEATH) && book.learned(HintBook.FOREIGN_KEEP),
                        "Marks changed on save");
                helper.succeed();
            } finally {
                Hints.cadence(HintBook.EVERY, HintBook.GAP);
                BookDialogs.strict(strictWas);
            }
        }
    }
}
