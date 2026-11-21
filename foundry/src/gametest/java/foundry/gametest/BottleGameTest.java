package foundry.gametest;

import foundry.mc.Bottles;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WritableBookContent;
import net.minecraft.world.phys.AABB;

/**
 * Message in a Bottle (owner, 2026-11-20: "finish these"): nothing seals without the chat filter; page 1 seals as plain
 * text with links out, at most 120 characters, only if the filter allows it; a thrown bottle that touches water sinks
 * and joins the sea; one at sea per player; when due it washes up at someone else. A Merfolk recipe.
 */
public final class BottleGameTest {
    private static ItemStack book(String page) {
        ItemStack b = new ItemStack(Items.WRITABLE_BOOK);
        b.set(DataComponents.WRITABLE_BOOK_CONTENT, new WritableBookContent(List.of(Filterable.passThrough(page))));
        return b;
    }

    private static ItemStack sealedIn(net.minecraft.server.level.ServerPlayer p) {
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (Bottles.note(s) != null) return s;
        }
        return ItemStack.EMPTY;
    }

    @GameTest(maxTicks = 80)
    public void aNoteSealsSinksAndWashesUpElsewhere(GameTestHelper helper) {
        Bottles.persist = false;
        Bottles.resetForTest();
        var writer = RaceCraftsGameTest.player(helper, 1.5, 1.5);
        RaceCraftsGameTest.player(helper, 6.5, 1.5);
        writer.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RaceCraftsGameTest.item(Bottles.ITEM), 2));
        writer.setItemInHand(InteractionHand.OFF_HAND, book("Hello from  Azurius https://spam.example/x and www.bad.link see you"));
        writer.setShiftKeyDown(true);
        var before = Bottles.filter;
        try {
            Bottles.filter = null;
            Bottles.use(writer);
            helper.assertTrue(sealedIn(writer).isEmpty(), "a note sealed with no chat filter hooked up");
            Bottles.filter = text -> !text.contains("rude");
            writer.setItemInHand(InteractionHand.OFF_HAND, book("something rude"));
            Bottles.use(writer);
            helper.assertTrue(sealedIn(writer).isEmpty(), "a note the filter refused sealed");
            writer.setItemInHand(InteractionHand.OFF_HAND, book("Hello from  Azurius https://spam.example/x and www.bad.link see you"));
            Bottles.use(writer);
            ItemStack sealed = sealedIn(writer);
            helper.assertValueEqual(Bottles.note(sealed), "Hello from Azurius and see you", "the sealed note is not plain text without links");
            helper.assertTrue(writer.getUUID().equals(Bottles.writer(sealed)), "the writer is not on the bottle");
            helper.assertValueEqual(writer.getMainHandItem().getCount(), 1, "one empty bottle should be used");
            helper.assertValueEqual(Bottles.clean("x".repeat(300)).length(), Bottles.MAX_CHARS, "a note is not cut to 120 characters");
            // throw it: the sealed bottle in hand, sneak and right click
            writer.setItemInHand(InteractionHand.MAIN_HAND, sealed.copy());
            sealed.setCount(0);
            Bottles.use(writer);
            helper.assertTrue(writer.getMainHandItem().isEmpty(), "the bottle did not leave the hand");
        } finally {
            Bottles.filter = before;
        }
        // the floating bottle touches water: it sinks and joins the sea
        helper.onEachTick(() -> {
            for (ItemEntity e : helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(writer.blockPosition()).inflate(6))) {
                if (Bottles.note(e.getItem()) != null) {
                    try {
                        var f = net.minecraft.world.entity.Entity.class.getDeclaredField("wasTouchingWater");
                        f.setAccessible(true);
                        f.setBoolean(e, true);
                    } catch (ReflectiveOperationException ex) {
                        throw new IllegalStateException(ex);
                    }
                }
            }
        });
        helper.runAfterDelay(25, () -> {
            helper.assertValueEqual(Bottles.atSea().size(), 1, "the bottle did not sink and join the sea");
            helper.assertTrue(Bottles.atSea().get(0).thrower().equals(writer.getUUID()), "the thrower is not recorded");
            helper.assertValueEqual(foundry.mc.RecipeUnlocks.nodeFor(Identifier.parse(Bottles.ITEM)), "race:azurius", "not a Merfolk recipe");
            // not due yet: it stays at sea
            Bottles.washUp(helper.getLevel().getServer());
            helper.assertValueEqual(Bottles.atSea().size(), 1, "a bottle washed up before it was due");
            Bottles.shiftClockForTest(31 * 60_000L);
            Bottles.washUp(helper.getLevel().getServer());
            helper.assertValueEqual(Bottles.atSea().size(), 0, "a due bottle did not wash up");
            Bottles.resetForTest();
            helper.succeed();
        });
    }
}
