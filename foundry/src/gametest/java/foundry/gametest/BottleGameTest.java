package foundry.gametest;

import foundry.mc.Bottles;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.WritableBookContent;
import net.minecraft.world.phys.AABB;

/**
 * Message in a Bottle, redesigned (owner, 2026-11-22: "just right click to write into the bottle and drop it in the
 * water to send it off. other players should be able to add it to the chain"). A line is written on the game's writing
 * screen (simulated here: page 1 set, then the save hook), cleaned of links and checked by ChatGuard (a stand-in
 * refusing "rude", found by the same reflection as live); dropped in water it joins the sea; the finder adds a line and
 * sends it on; staff see every writer; a bottle sealed before the redesign still reads.
 */
public final class BottleGameTest {
    private static ItemStack bottle() {
        return new ItemStack(RaceCraftsGameTest.item(Bottles.ITEM));
    }

    /** What the writing screen does on save: page 1 onto the bottle, then the save hook. */
    private static void write(ServerPlayer p, ItemStack bottle, String page) {
        bottle.set(DataComponents.WRITABLE_BOOK_CONTENT, new WritableBookContent(List.of(Filterable.passThrough(page))));
        Bottles.written(p, bottle);
    }

    /** Drops the bottle the way a player does, and wets it so the next sea tick sees it in water. */
    private static ItemEntity dropInWater(GameTestHelper helper, ServerPlayer p, ItemStack bottle) {
        ItemEntity e = p.drop(bottle, false, net.minecraft.util.Prediction.SERVER_ONLY);
        helper.assertTrue(e != null, "the bottle did not drop");
        return e;
    }

    private static void wet(GameTestHelper helper, ServerPlayer near) {
        for (ItemEntity e : helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(near.blockPosition()).inflate(6))) {
            if (Bottles.isBottle(e.getItem())) {
                try {
                    var f = net.minecraft.world.entity.Entity.class.getDeclaredField("wasTouchingWater");
                    f.setAccessible(true);
                    f.setBoolean(e, true);
                } catch (ReflectiveOperationException ex) {
                    throw new IllegalStateException(ex);
                }
            }
        }
    }

    @GameTest(maxTicks = 120)
    public void aLineIsWrittenSentAndAddedToOnTheWay(GameTestHelper helper) {
        Bottles.persist = false;
        Bottles.resetForTest();
        var writer = RaceCraftsGameTest.player(helper, 1.5, 1.5);
        var finder = RaceCraftsGameTest.player(helper, 6.5, 1.5);
        var before = Bottles.filter;
        ItemStack b = bottle();
        try {
            Bottles.filter = null;  // ChatGuard decides (the stand-in refuses "rude")
            helper.assertTrue(b.has(DataComponents.WRITABLE_BOOK_CONTENT), "the bottle is not writable like a Book and Quill");
            write(writer, b, "something rude");
            helper.assertValueEqual(Bottles.draft(b), "", "a line the filter refused was kept");
            write(writer, b, "Hello from  Azurius https://spam.example/x and www.bad.link see you");
            helper.assertValueEqual(Bottles.draft(b), "Hello from Azurius and see you", "the line is not plain text without links");
            helper.assertValueEqual(Bottles.clean("x".repeat(300)).length(), Bottles.MAX_CHARS, "a line is not cut to 120 characters");
        } finally {
            Bottles.filter = before;
        }
        writer.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        dropInWater(helper, writer, b);
        // the item works out whether it is in water each tick, so it is wetted each tick
        helper.onEachTick(() -> {
            wet(helper, writer);
            wet(helper, finder);
        });
        helper.runAfterDelay(25, () -> {
            helper.assertValueEqual(Bottles.atSea().size(), 1, "the dropped bottle did not join the sea");
            var sent = Bottles.atSea().get(0);
            helper.assertValueEqual(sent.chain().size(), 1, "the sent bottle does not hold one line");
            helper.assertTrue(sent.chain().get(0).writer().equals(writer.getUUID()) && sent.thrower().equals(writer.getUUID()),
                    "the writer or sender is not recorded");
            helper.assertValueEqual(foundry.mc.RecipeUnlocks.nodeFor(Identifier.parse(Bottles.ITEM)), "race:azurius", "not a Merfolk recipe");
            // it washes up at the other player
            Bottles.shiftClockForTest(31 * 60_000L);
            Bottles.washUp(helper.getLevel().getServer(), finder);
            helper.assertValueEqual(Bottles.atSea().size(), 0, "a due bottle did not wash up");
        });
        helper.runAfterDelay(30, () -> {
            // on the ground at the finder, or already picked up
            ItemStack found = ItemStack.EMPTY;
            for (ItemEntity e : helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(finder.blockPosition()).inflate(3),
                    e -> Bottles.isBottle(e.getItem()))) {
                found = e.getItem().copy();
                e.discard();
            }
            for (int i = 0; found.isEmpty() && i < finder.getInventory().getContainerSize(); i++) {
                if (Bottles.isBottle(finder.getInventory().getItem(i))) found = finder.getInventory().removeItemNoUpdate(i);
            }
            helper.assertFalse(found.isEmpty(), "no bottle washed up at the finder");
            helper.assertValueEqual(Bottles.chain(found).size(), 1, "the found bottle lost its line");
            write(finder, found, "Got it, hi back");
            dropInWater(helper, finder, found);
        });
        helper.runAfterDelay(55, () -> {
            helper.assertValueEqual(Bottles.atSea().size(), 1, "the finder's bottle did not go back to sea");
            var chain = Bottles.atSea().get(0).chain();
            helper.assertValueEqual(chain.size(), 2, "the finder's line was not added to the chain");
            helper.assertTrue(chain.get(1).writer().equals(finder.getUUID()) && chain.get(1).text().equals("Got it, hi back"),
                    "the second line or its writer is wrong: " + chain);
            Bottles.resetForTest();
            helper.succeed();
        });
    }

    @GameTest(maxTicks = 20)
    public void oldBottlesStillReadAndAChainStopsAtEightLines(GameTestHelper helper) {
        Bottles.persist = false;
        var p = RaceCraftsGameTest.player(helper, 1.5, 4.5);
        // a bottle sealed before the redesign
        ItemStack old = bottle();
        CompoundTag tag = new CompoundTag();
        tag.putString("foundry_bottle_text", "old note");
        tag.putString("foundry_bottle_writer", p.getUUID().toString());
        tag.putString("foundry_bottle_name", "Someone");
        old.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        helper.assertValueEqual(Bottles.note(old), "old note", "an old sealed bottle does not read");
        // a bottle at sea saved before the redesign
        String json = "{\"sea\":[{\"text\":\"at sea\",\"writer\":\"" + p.getUUID() + "\",\"writerName\":\"S\",\"thrower\":\""
                + p.getUUID() + "\",\"due\":1}]}";
        var sea = Bottles.parseSea(json);
        helper.assertTrue(sea.size() == 1 && sea.get(0).chain().get(0).text().equals("at sea"), "an old bottle at sea does not load");
        // eight lines and no more
        ItemStack full = bottle();
        var before = Bottles.filter;
        try {
            Bottles.filter = s -> true;
            for (int i = 0; i < Bottles.MAX_LINES; i++) {
                write(p, full, "line " + i);
                var lines = new java.util.ArrayList<>(Bottles.chain(full));
                lines.add(new Bottles.Line(Bottles.draft(full), p.getUUID(), "P"));
                // what sending does to the chain, without the trip
                var stamped = bottle();
                stamped.set(DataComponents.CUSTOM_DATA, full.get(DataComponents.CUSTOM_DATA));
                full = sealedWith(lines);
            }
            write(p, full, "one too many");
            helper.assertValueEqual(Bottles.draft(full), "", "a ninth line was taken");
        } finally {
            Bottles.filter = before;
        }
        helper.succeed();
    }

    private static ItemStack sealedWith(List<Bottles.Line> lines) {
        ItemStack s = bottle();
        CompoundTag tag = new CompoundTag();
        var list = new net.minecraft.nbt.ListTag();
        for (var l : lines) {
            CompoundTag c = new CompoundTag();
            c.putString("text", l.text());
            c.putString("writer", l.writer().toString());
            c.putString("name", l.writerName());
            list.add(c);
        }
        tag.put("foundry_bottle_chain", list);
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return s;
    }
}
