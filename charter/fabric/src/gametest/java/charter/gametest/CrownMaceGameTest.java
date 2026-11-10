package charter.gametest;

import charter.engine.Actor;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.Text;
import charter.mc.book.BookButton;
import charter.mc.book.BookDialogs;
import charter.mc.book.SeasonPages;
import charter.mc.book.BoundItems;
import charter.mc.season.crown.CrownMaceWorld;
import charter.org.actions.AddMember;
import charter.season.SeasonBook;
import charter.season.crown.CrownMaces;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * The Crown Mace in the world (owner, 2026-11-09). Charter's gametests carry no Foundry content, so the mace is made
 * of a vanilla mace here. Minted for the ruler, handed to a member, a creative copy taken away, a death giving a fresh
 * one, a copy on an outsider taken away, and the retired trophy.
 */
public final class CrownMaceGameTest {

    private static List<String> labels(ServerPlayer p) {
        return BookDialogs.buttons(BookDialogs.LAST.get(p.getUUID())).stream().map(BookButton::label).toList();
    }

    private static void press(GameTestHelper helper, ServerPlayer p, String label) {
        BookButton b = BookDialogs.buttons(BookDialogs.LAST.get(p.getUUID())).stream().filter(x -> x.label().equals(label)).findFirst().orElse(null);
        helper.assertTrue(b != null, "No [" + label + "] on the page: " + labels(p));
        b.run().accept(p);
    }

    private static PlayerId id(ServerPlayer p) {
        return new PlayerId(p.getUUID());
    }

    private static List<ItemStack> maces(ServerPlayer p) {
        List<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (s.has(DataComponents.CUSTOM_DATA) && s.get(DataComponents.CUSTOM_DATA).copyTag().contains(CrownMaceWorld.KEY)) out.add(s);
        }
        return out;
    }

    @GameTest(maxTicks = 100)
    public void theCrownMaceStaysWithItsHolder(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            CharterRuntime rt = kit.rt;
            SeasonBook book = rt.state.season;
            boolean enabledWas = rt.knobs.crownMaceEnabled;
            String itemWas = rt.knobs.crownMaceItem;
            String retiredWas = rt.knobs.crownMaceRetiredItem;
            List<SeasonBook.CrownMace> macesWas = new ArrayList<>(book.maces);
            rt.knobs.crownMaceEnabled = true;
            rt.knobs.crownMaceItem = "minecraft:mace";
            rt.knobs.crownMaceRetiredItem = "minecraft:mace";
            try {
                book.maces.clear();
                ServerPlayer lord = kit.faction("Crown");
                OrgId kingdom = kit.orgOf(lord);
                ServerPlayer gil = kit.outsider();
                helper.assertTrue(rt.engine.run(new Actor.Admin("gametest"), new AddMember(kingdom, id(gil))).done(), "Gil did not join");
                ServerPlayer stranger = kit.outsider();
                long now = rt.clock.now();
                int season = 900 + kit.rx;

                rt.engine.recordSystem(CrownMaces.seasonWon(rt.state, kingdom, season, now));
                CrownMaceWorld.look(rt, lord);
                List<ItemStack> mine = maces(lord);
                helper.assertTrue(mine.size() == 1 && CrownMaceWorld.isLive(mine.getFirst()), "The ruler was not given the Crown Mace");
                helper.assertTrue(mine.getFirst().getHoverName().getString().contains("Season " + season), "The mace does not name its season");
                helper.assertTrue(BoundItems.isBound(mine.getFirst()), "A live Crown Mace is not bound");

                // Handed to Gil: the ruler's copy goes, Gil's comes.
                helper.assertTrue(CrownMaces.give(rt.state, id(lord), false, id(gil), now).refused() == null, "The ruler could not hand it on");
                CrownMaceWorld.look(rt, lord);
                CrownMaceWorld.look(rt, gil);
                helper.assertTrue(maces(lord).isEmpty(), "The ruler kept a copy after handing it on");
                helper.assertTrue(maces(gil).size() == 1, "Gil was not given the mace");

                // A creative copy: only one stays.
                gil.getInventory().add(maces(gil).getFirst().copy());
                CrownMaceWorld.look(rt, gil);
                helper.assertTrue(maces(gil).size() == 1, "A copied Crown Mace stayed");

                // A death: the old copy is stale, a fresh one comes.
                ItemStack before = maces(gil).getFirst().copy();
                CrownMaces.died(rt.state, id(gil));
                CrownMaceWorld.look(rt, gil);
                List<ItemStack> after = maces(gil);
                helper.assertTrue(after.size() == 1 && !ItemStack.isSameItemSameComponents(before, after.getFirst()),
                        "A death did not give Gil a fresh mace");

                // A copy on someone outside the kingdom is taken away.
                stranger.getInventory().add(after.getFirst().copy());
                CrownMaceWorld.look(rt, stranger);
                helper.assertTrue(maces(stranger).isEmpty(), "An outsider kept a Crown Mace");

                // Stashed, it is in no pack; taken out, it is back.
                helper.assertTrue(CrownMaces.stash(rt.state, id(gil)).refused() == null, "Gil could not stash it");
                CrownMaceWorld.look(rt, gil);
                helper.assertTrue(maces(gil).isEmpty(), "A stashed mace stayed in the pack");
                helper.assertTrue(CrownMaces.take(rt.state, id(gil)).refused() == null, "Gil could not take it out");
                CrownMaceWorld.look(rt, gil);
                helper.assertTrue(maces(gil).size() == 1, "The mace did not come back out");

                // The same from the book's season page: the holder gets Put away, then Take out; nobody else sees either.
                String away = Text.get("book.season.mace_stash");
                String out = Text.get("book.season.mace_take");
                SeasonPages.page(lord, null, (q, n) -> { });
                helper.assertTrue(labels(lord).stream().noneMatch(l -> l.equals(away) || l.equals(out)), "The ruler sees mace buttons without holding it");
                SeasonPages.page(gil, null, (q, n) -> { });
                press(helper, gil, away);
                helper.assertTrue(CrownMaces.live(rt.state).orElseThrow().stashed, "Put away in the book did not stash the mace");
                helper.assertTrue(labels(gil).contains(out), "The season page did not offer Take out: " + labels(gil));
                press(helper, gil, out);
                helper.assertTrue(!CrownMaces.live(rt.state).orElseThrow().stashed, "Take out in the book did not bring it back");
                CrownMaceWorld.look(rt, gil);
                helper.assertTrue(maces(gil).size() == 1, "The mace is not back in the pack after the book");

                // The next season won by nobody: the mace goes dark and stays with Gil as a trophy.
                rt.engine.recordSystem(CrownMaces.seasonWon(rt.state, null, season + 1, now));
                CrownMaceWorld.look(rt, gil);
                List<ItemStack> trophy = maces(gil);
                helper.assertTrue(trophy.size() == 1 && !CrownMaceWorld.isLive(trophy.getFirst())
                        && trophy.getFirst().getHoverName().getString().contains("retired"), "The old mace did not become a trophy");
                helper.assertTrue(!BoundItems.isBound(trophy.getFirst()), "A retired mace is still bound");
                helper.succeed();
            } finally {
                book.maces.clear();
                book.maces.addAll(macesWas);
                rt.knobs.crownMaceEnabled = enabledWas;
                rt.knobs.crownMaceItem = itemWas;
                rt.knobs.crownMaceRetiredItem = retiredWas;
            }
        }
    }
}
