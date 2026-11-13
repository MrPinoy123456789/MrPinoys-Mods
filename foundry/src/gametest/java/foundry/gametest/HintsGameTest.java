package foundry.gametest;

import foundry.core.HintBook;
import foundry.core.Primer;
import foundry.core.RaceTraits;
import foundry.mc.Hints;
import foundry.mc.RaceTraitsRuntime;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The race hints and the Primer (Hints, HintBook, Primer): the book handed over at race choice with one page written,
 * a page filling in when the ability is used, the sense hint on the first find, the glide hint for a falling Fairy that
 * yields in a fight, the keep lectern handing a lost Primer back, and the operator's reset.
 */
public class HintsGameTest {

    private static ServerPlayer player(GameTestHelper helper, String node, double x, double y, double z) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        var at = helper.absoluteVec(new Vec3(x, y, z));
        player.snapTo(at.x, at.y, at.z, 0f, 0f);
        player.getInventory().clearContent();
        // Primers are off by default since 2026-11-13; these tests cover the books, so each player has them on
        Hints.overrideForTest(player.getUUID(), true);
        Hints.reset(player, null);
        if (node != null) {
            TestPerms.grant(player, node);
            RaceTraitsRuntime.assignNode(player, node);
        }
        return player;
    }

    private static long now(GameTestHelper helper) {
        return helper.getLevel().getServer().getTickCount();
    }

    /** Runs the player's hint tick once on a tick that evaluates the triggers. */
    private static void tick(ServerPlayer player) {
        long now = player.level().getServer().getTickCount();
        Hints.tickPlayer(player, now - now % 5);
    }

    private static ItemStack primer(ServerPlayer player) {
        var inv = player.getInventory();
        for (int slot = 0; slot < inv.getContainerSize(); slot++) {
            if (Hints.isPrimer(inv.getItem(slot))) return inv.getItem(slot);
        }
        return ItemStack.EMPTY;
    }

    private static List<String> pages(ItemStack book) {
        List<String> out = new ArrayList<>();
        WrittenBookContent content = book.get(DataComponents.WRITTEN_BOOK_CONTENT);
        if (content == null) return out;
        for (var page : content.pages()) out.add(page.raw().getString());
        return out;
    }

    /** A Dwarf's first tick hands over the Primer: page one written, the stride written (no hint to learn), the rest not. */
    @GameTest(maxTicks = 40)
    public void thePrimerIsHandedOverWithOnePageWritten(GameTestHelper helper) {
        ServerPlayer dwarf = player(helper, "race:azrak", 2.5, 2, 2.5);
        tick(dwarf);
        ItemStack book = primer(dwarf);
        helper.assertTrue(!book.isEmpty(), "no Primer was handed over");
        helper.assertTrue(dwarf.getInventory().getItem(0) == book || dwarf.getInventory().getItem(0).equals(book), "the Primer should sit in the hotbar");
        List<String> pages = pages(book);
        helper.assertTrue(pages.size() == 5, "a Dwarf's Primer has five pages: " + pages);
        helper.assertTrue(pages.get(0).startsWith("You are a Dwarf of Azrak. Your sense: ore glows in the rock."), "page one: " + pages.get(0));
        helper.assertTrue(pages.get(0).endsWith(Primer.PROMISE), "page one ends with the promise: " + pages.get(0));
        helper.assertTrue(pages.get(1).endsWith("That is all, and it is enough."), "a Dwarf's stride is written from the start: " + pages.get(1));
        helper.assertTrue(pages.get(2).endsWith(Primer.UNWRITTEN) && pages.get(3).endsWith(Primer.UNWRITTEN), "sense and blade wait: " + pages);
        helper.assertTrue(pages.get(3).startsWith("Your blade"), "the blade page exists because the Dwarves have a starter recipe: " + pages.get(3));
        helper.assertTrue(pages.get(4).equals(Primer.REST), "the last page points at the Charter book");
        helper.assertTrue(Hints.learned(dwarf.getUUID(), HintBook.PRIMER_GIVEN), "the hand over is remembered");
        tick(dwarf);
        int books = 0;
        for (int slot = 0; slot < dwarf.getInventory().getContainerSize(); slot++) if (Hints.isPrimer(dwarf.getInventory().getItem(slot))) books++;
        helper.assertTrue(books == 1, "a second tick must not hand over a second Primer: " + books);
        helper.assertTrue(Primer.tooLong(pages).isEmpty(), "every page fits a Bedrock page");
        helper.succeed();
    }

    /** A Human who slides has learned the slide: the hint never shows, and the Primer's stride page is written. */
    @GameTest(maxTicks = 40)
    public void doingTheThingWritesThePageAndSilencesTheHint(GameTestHelper helper) {
        ServerPlayer human = player(helper, "race:aurelia", 2.5, 2, 2.5);
        tick(human);
        helper.assertTrue(pages(primer(human)).get(1).endsWith(Primer.UNWRITTEN), "a Human's stride waits for the slide");
        foundry.mc.HumanSlide.slide(human, RaceTraits.defaults().of("race:aurelia").slide());
        helper.assertTrue(Hints.learned(human.getUUID(), HintBook.SLIDE), "the slide is learned by sliding");
        helper.assertTrue(Hints.learned(human.getUUID(), HintBook.STRIDE), "and the stride page is earned");
        helper.assertTrue(pages(primer(human)).get(1).contains("Sneak while sprinting to slide"),
                "the Primer in hand is rewritten: " + pages(primer(human)).get(1));
        helper.assertTrue(!Hints.book(human.getUUID()).show(HintBook.SLIDE, now(helper) + 5000, false), "a learned hint never shows");
        helper.succeed();
    }

    /** The first sense find shows the sense hint; standing by the find learns it and writes the sense page. */
    @GameTest(maxTicks = 40)
    public void theFirstSenseFindIsExplainedThenLearnedByWalkingToIt(GameTestHelper helper) {
        helper.setBlock(new BlockPos(4, 1, 2), Blocks.IRON_ORE);
        ServerPlayer dwarf = player(helper, "race:azrak", 2.5, 2, 2.5);
        tick(dwarf);
        var sense = RaceTraits.defaults().of("race:azrak").sense();
        BlockPos found = RaceTraitsRuntime.sense(dwarf, sense);
        helper.assertTrue(found != null, "the ore sense should find the iron ore");
        helper.assertTrue(Hints.book(dwarf.getUUID()).mark(HintBook.SENSE).shown() == 1, "the first find shows the sense hint");
        helper.assertTrue(!Hints.learned(dwarf.getUUID(), HintBook.SENSE), "showing is not learning");
        tick(dwarf);
        helper.assertTrue(Hints.learned(dwarf.getUUID(), HintBook.SENSE), "standing within three blocks of the find learns it");
        helper.assertTrue(pages(primer(dwarf)).get(2).startsWith("Your sense\n\nOre sense: ore glows in the rock within 8 blocks"),
                "the sense page is written: " + pages(primer(dwarf)).get(2));
        helper.succeed();
    }

    /** A Fairy falling without gliding is told to hold jump, unless they were just hit; a Dwarf falling is told nothing. */
    @GameTest(maxTicks = 40)
    public void aFallingFairyIsToldToTrustTheWingsButNotInAFight(GameTestHelper helper) {
        ServerPlayer hurt = player(helper, "race:everdelle", 1.5, 8, 1.5);
        tick(hurt);
        hurt.fallDistance = 6;
        Hints.hurt(hurt);
        tick(hurt);
        helper.assertTrue(Hints.book(hurt.getUUID()).mark(HintBook.GLIDE).shown() == 0, "a Fairy just hit gets no hint");
        ServerPlayer fairy = player(helper, "race:everdelle", 3.5, 8, 3.5);
        tick(fairy);
        fairy.fallDistance = 6;
        tick(fairy);
        helper.assertTrue(Hints.book(fairy.getUUID()).mark(HintBook.GLIDE).shown() == 1, "a falling Fairy is told to hold jump");
        ServerPlayer dwarf = player(helper, "race:azrak", 5.5, 8, 5.5);
        tick(dwarf);
        dwarf.fallDistance = 6;
        tick(dwarf);
        helper.assertTrue(Hints.book(dwarf.getUUID()).mark(HintBook.GLIDE).shown() == 0, "a Dwarf has no wings to trust");
        helper.succeed();
    }

    /** The keep lectern hands a player who lost their Primer a fresh copy; a player with no race is told there is nothing yet. */
    @GameTest(maxTicks = 40)
    public void theKeepLecternHandsALostPrimerBack(GameTestHelper helper) {
        BlockPos lectern = new BlockPos(2, 2, 4);
        helper.setBlock(lectern, Blocks.LECTERN);
        var level = helper.getLevel();
        BlockPos at = helper.absolutePos(lectern);
        helper.assertTrue(LecternBlock.tryPlaceBook(null, level, at, level.getBlockState(at), Hints.lecternBook("race:azurius")),
                "the lectern book should go on the lectern");
        ServerPlayer merfolk = player(helper, "race:azurius", 2.5, 2, 2.5);
        tick(merfolk);
        merfolk.getInventory().clearContent();
        helper.assertTrue(primer(merfolk).isEmpty(), "the Primer is lost");
        var hit = new BlockHitResult(Vec3.atCenterOf(at), Direction.UP, at, false);
        var result = UseBlockCallback.EVENT.invoker().interact(merfolk, level, InteractionHand.MAIN_HAND, hit);
        helper.assertTrue(result.consumesAction(), "the lectern answers the right click: " + result);
        ItemStack back = primer(merfolk);
        helper.assertTrue(!back.isEmpty() && pages(back).get(0).startsWith("You are one of the Merfolk of Azurius"),
                "the lectern hands the Primer back: " + pages(back));
        ServerPlayer nobody = player(helper, null, 4.5, 2, 2.5);
        var none = UseBlockCallback.EVENT.invoker().interact(nobody, level, InteractionHand.MAIN_HAND, hit);
        helper.assertTrue(none.consumesAction() && primer(nobody).isEmpty(), "a player of no race gets no Primer");
        helper.succeed();
    }

    /** The operator's reset forgets every mark and rewrites the Primer blank, so a first hour can be replayed. */
    @GameTest(maxTicks = 40)
    public void resetForgetsTheMarksAndBlanksThePrimer(GameTestHelper helper) {
        ServerPlayer human = player(helper, "race:aurelia", 2.5, 2, 2.5);
        tick(human);
        foundry.mc.HumanSlide.slide(human, RaceTraits.defaults().of("race:aurelia").slide());
        helper.assertTrue(pages(primer(human)).get(1).contains("slide"), "the stride page was written");
        Hints.reset(human, HintBook.SLIDE);
        helper.assertTrue(!Hints.learned(human.getUUID(), HintBook.SLIDE) && Hints.learned(human.getUUID(), HintBook.STRIDE),
                "one hint forgotten, the rest kept");
        Hints.reset(human, null);
        helper.assertTrue(Hints.book(human.getUUID()).isEmpty(), "every mark forgotten");
        helper.assertTrue(pages(primer(human)).get(1).endsWith(Primer.UNWRITTEN), "the Primer in hand is blank again");
        helper.succeed();
    }

    /**
     * Primers off (the default since 2026-11-13, owner: the guide pages replace them). A new player of a race gets no
     * book, is sent the races page once, and still earns their marks by doing, so nothing is lost if Primers return.
     */
    @GameTest(maxTicks = 40)
    public void withPrimersOffANewPlayerGetsTheGuideLineOnceAndNoBook(GameTestHelper helper) {
        ServerPlayer human = player(helper, "race:aurelia", 2.5, 2, 2.5);
        Hints.overrideForTest(human.getUUID(), null);
        helper.assertFalse(Hints.primersOn(human), "Primers are off with no primer_switch.json");
        tick(human);
        tick(human);
        helper.assertTrue(primer(human).isEmpty(), "no Primer is handed over");
        helper.assertFalse(Hints.learned(human.getUUID(), HintBook.PRIMER_GIVEN), "the hand over is not marked, so turning Primers on later still gives one");
        helper.assertTrue(Hints.learned(human.getUUID(), Hints.GUIDE_TOLD), "the races page was sent, once");
        helper.assertTrue(Hints.guideLine().getString().endsWith("https://kof-guide.pages.dev/races/"), "the line ends with the link");
        foundry.mc.HumanSlide.slide(human, RaceTraits.defaults().of("race:aurelia").slide());
        helper.assertTrue(Hints.learned(human.getUUID(), HintBook.STRIDE), "a page is still earned by doing");
        helper.assertTrue(primer(human).isEmpty(), "and still no book appears");
        helper.succeed();
    }

    /**
     * Primers off: a Primer already carried is left as it is (not rewritten), and a keep lectern hands no book back. On
     * again, the player's next Primer has every page they earned while they were off.
     */
    @GameTest(maxTicks = 40)
    public void withPrimersOffOldBooksStayAndLecternsGiveNone(GameTestHelper helper) {
        BlockPos lectern = new BlockPos(2, 2, 4);
        helper.setBlock(lectern, Blocks.LECTERN);
        var level = helper.getLevel();
        BlockPos at = helper.absolutePos(lectern);
        helper.assertTrue(LecternBlock.tryPlaceBook(null, level, at, level.getBlockState(at), Hints.lecternBook("race:aurelia")),
                "the lectern book should go on the lectern");
        ServerPlayer human = player(helper, "race:aurelia", 2.5, 2, 2.5);
        tick(human);
        ItemStack old = primer(human).copy();
        helper.assertTrue(!old.isEmpty(), "with Primers on, one was handed over");
        Hints.overrideForTest(human.getUUID(), false);
        foundry.mc.HumanSlide.slide(human, RaceTraits.defaults().of("race:aurelia").slide());
        helper.assertTrue(ItemStack.matches(primer(human), old), "the old book is not rewritten while Primers are off");
        human.getInventory().clearContent();
        var hit = new BlockHitResult(Vec3.atCenterOf(at), Direction.UP, at, false);
        var result = UseBlockCallback.EVENT.invoker().interact(human, level, InteractionHand.MAIN_HAND, hit);
        helper.assertTrue(result.consumesAction() && primer(human).isEmpty(), "the lectern hands no book back: " + result);
        Hints.overrideForTest(human.getUUID(), true);
        Hints.give(human, "race:aurelia");
        helper.assertTrue(pages(primer(human)).get(1).contains("Sneak while sprinting to slide"),
                "back on, the page earned while off is written: " + pages(primer(human)));
        helper.succeed();
    }
}
