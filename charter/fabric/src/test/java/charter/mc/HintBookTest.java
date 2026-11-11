package charter.mc;

import charter.gov.HintBook;

import java.util.List;
import java.util.Map;

import static charter.mc.FabricSuite.check;

/**
 * The world hints' rules (docs/2026-11-04-world-hints-and-primer-tab.md): one line a minute per player, thirty seconds
 * between two shows of one hint, three shows at most, learned beats shown, a fight or a siege pushes a hint back, and
 * every line and every Primer section fits its cap.
 */
final class HintBookTest {

    private HintBookTest() {
    }

    static void run() {
        oneHintAMinuteAcrossEveryHint();
        thirtySecondsBetweenShowsAndThreeShowsAtMost();
        learnedBeatsShown();
        busyPushesAHintBackWithoutSpendingIt();
        resetForgetsOneOrAll();
        sectionsFollowTheMarks();
        linesFitTheActionBar();
        sectionsFitABedrockPage();
    }

    static void oneHintAMinuteAcrossEveryHint() {
        HintBook book = new HintBook();
        check("hints: the first hint shows at once", book.show(HintBook.DEATH, 100, false));
        check("hints: another hint in the same minute waits", !book.show(HintBook.CAMP, 100 + HintBook.EVERY - 1, false));
        check("hints: the other hint shows once the minute is up", book.show(HintBook.CAMP, 100 + HintBook.EVERY, false));
        check("hints: a wait does not count as a show", book.mark(HintBook.CAMP).shown() == 1 && book.mark(HintBook.DEATH).shown() == 1);
    }

    static void thirtySecondsBetweenShowsAndThreeShowsAtMost() {
        HintBook book = new HintBook();
        long t = 0;
        check("hints: show one", book.show(HintBook.WAR, t, false));
        t += HintBook.EVERY;
        check("hints: show two after the minute", book.show(HintBook.WAR, t, false));
        t += HintBook.EVERY;
        check("hints: show three", book.show(HintBook.WAR, t, false));
        t += HintBook.EVERY;
        check("hints: no fourth show, ever", !book.show(HintBook.WAR, t, false) && !book.show(HintBook.WAR, t + 100_000, false));
        check("hints: three shows are recorded", book.mark(HintBook.WAR).shown() == HintBook.MAX_SHOWN && !book.live(HintBook.WAR));

        HintBook quick = new HintBook();
        quick.cadence(0, HintBook.GAP);
        check("hints: with no minute rule the same hint still waits thirty seconds", quick.show(HintBook.NEXUS, 0, false)
                && !quick.show(HintBook.NEXUS, HintBook.GAP - 1, false) && quick.show(HintBook.NEXUS, HintBook.GAP, false));
    }

    static void learnedBeatsShown() {
        HintBook book = new HintBook();
        check("hints: learning is new the first time only", book.learn(HintBook.LODESTONE) && !book.learn(HintBook.LODESTONE));
        check("hints: a learned hint never shows", !book.show(HintBook.LODESTONE, 5000, false) && book.learned(HintBook.LODESTONE));
        check("hints: a learned hint is not live", !book.live(HintBook.LODESTONE));
        HintBook shown = new HintBook();
        shown.show(HintBook.SOVEREIGN, 0, false);
        check("hints: learning after a show keeps the count", shown.learn(HintBook.SOVEREIGN)
                && shown.mark(HintBook.SOVEREIGN).equals(new HintBook.Mark(true, 1)));
    }

    static void busyPushesAHintBackWithoutSpendingIt() {
        HintBook book = new HintBook();
        check("hints: a fight pushes the hint back", !book.show(HintBook.FOREIGN_KEEP, 0, true));
        check("hints: nothing was spent", book.mark(HintBook.FOREIGN_KEEP).shown() == 0 && book.live(HintBook.FOREIGN_KEEP));
        check("hints: it shows at the next quiet moment", book.show(HintBook.FOREIGN_KEEP, 1, false));
    }

    static void resetForgetsOneOrAll() {
        HintBook book = new HintBook();
        book.show(HintBook.DEATH, 0, false);
        book.learn(HintBook.WAR);
        book.reset(HintBook.DEATH);
        check("hints: one hint forgotten, the other kept", book.mark(HintBook.DEATH).shown() == 0 && book.learned(HintBook.WAR));
        check("hints: a forgotten hint may show again at once", book.show(HintBook.DEATH, HintBook.EVERY, false));
        book.reset(null);
        check("hints: everything forgotten", book.isEmpty() && !book.learned(HintBook.WAR));
        check("hints: the minute clock is forgotten too", book.show(HintBook.CAMP, HintBook.EVERY + 1, false));
    }

    static void sectionsFollowTheMarks() {
        HintBook book = new HintBook();
        check("primer: nothing written at first", book.writtenSections().isEmpty());
        book.learn(HintBook.OUTPOST);
        check("primer: the outpost hint writes the wild", book.written(HintBook.SECTION_WILD) && book.writtenSections().equals(List.of(HintBook.SECTION_WILD)));
        book.learn(HintBook.CAMP);
        check("primer: the camp hint writes the same section", book.writtenSections().size() == 1);
        book.learn(HintBook.KEEP_LEFT);
        check("primer: leaving the keep writes nothing", !book.written(HintBook.SECTION_KEEP));
        book.learn(HintBook.KEEP_RETURN);
        book.learn(HintBook.WAR);
        book.learn(HintBook.CHRONICLE);
        check("primer: all four written, in order", book.writtenSections().equals(HintBook.SECTIONS));
        check("primer: sectionOf names the section of each writing mark", HintBook.SECTION_KEEP.equals(HintBook.sectionOf(HintBook.KEEP_RETURN))
                && HintBook.SECTION_WILD.equals(HintBook.sectionOf(HintBook.CAMP)) && HintBook.sectionOf(HintBook.DEATH) == null);
        HintBook restored = new HintBook();
        restored.restore(HintBook.WAR, true, 9);
        check("primer: a restored mark is capped at three shows", restored.mark(HintBook.WAR).equals(new HintBook.Mark(true, HintBook.MAX_SHOWN)));
    }

    static void linesFitTheActionBar() {
        Map<String, String> text = Text.defaults();
        for (String id : HintBook.HINTS) {
            String line = text.get("hint." + id);
            check("hints: a line exists for " + id, line != null && !line.isBlank());
            if (line == null) continue;
            String filled = line.replace("{race}", "Merfolk");
            check("hints: the " + id + " line fits the action bar (" + filled.length() + ")", filled.length() < HintBook.LINE_MAX);
            check("hints: the " + id + " line has no dash", !filled.contains("—") && !filled.contains("--"));
        }
        String longRace = text.get("hint.foreign_keep").replace("{race}", "Mossbeard's Muddle");
        check("hints: a long kingdom name overflows the long form, so the short form exists", longRace.length() >= HintBook.LINE_MAX
                && text.get("hint.foreign_keep.short").replace("{race}", "Mossbeard's Muddle").length() < HintBook.LINE_MAX);
    }

    static void sectionsFitABedrockPage() {
        Map<String, String> text = Text.defaults();
        check("primer: the first line is the pointer to the race book", "Your race is in the book you were handed. Lost it? Get your race book here.".equals(text.get("primer.intro")));
        check("primer: the unwritten line", "Not yet written.".equals(text.get("primer.unwritten")));
        check("primer: the new page line", "The Primer has a new page.".equals(text.get("primer.new_page")));
        check("primer: the wild fits", text.get("primer.wild").length() < HintBook.SECTION_MAX);
        check("primer: the wild has four lines", text.get("primer.wild").split("\n").length == 4);
        check("primer: war fits", text.get("primer.war").replace("{days}", "30").length() < HintBook.SECTION_MAX);
        check("primer: the Chronicle fits and ends with the promise", text.get("primer.chronicle").length() < HintBook.SECTION_MAX
                && text.get("primer.chronicle").endsWith("Your name goes here when you earn it."));
        String keep = text.get("primer.keep").replace("{ranks}", "Lord, Knight, Citizen, Commoner").replace("{lord}", "Heather and Kriss");
        check("primer: the keep fits with a full ladder", keep.length() < HintBook.SECTION_MAX);
        for (String section : HintBook.SECTIONS) {
            check("primer: a title for " + section, text.get("primer.section." + section) != null);
        }
    }
}
