package charter.gametest;

import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.book.BedrockForms;
import charter.mc.book.BookDialogs;
import charter.mc.book.BookMod;
import charter.mc.book.BookResult;
import charter.mc.book.BookScreen;
import charter.mc.book.BoundItems;
import charter.mc.book.CharterBook;
import charter.mc.land.HopperGate;
import charter.mc.land.LandItems;
import charter.mc.land.LecternLift;
import charter.mc.land.NexusLift;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ShulkerBoxSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.CustomData;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The free Charter book (2026-11-09): any container takes it, anyone may pick it up and use it for themselves, extra
 * copies stay, {@code /charter book} gives one behind a five second cooldown, and every login offers a button that runs
 * it. A lifted Nexus and a lifted keep lectern stay bound. Knobs changed here are put back in the same tick.
 */
public final class BookFreeGameTest {

    private static ServerPlayer emptyHanded(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) player.getInventory().setItem(i, ItemStack.EMPTY);
        return player;
    }

    private static int books(ServerPlayer player) {
        int n = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            if (CharterBook.isBook(player.getInventory().getItem(i))) n++;
        }
        return n;
    }

    private static int firstBookSlot(ServerPlayer player) {
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            if (CharterBook.isBook(player.getInventory().getItem(i))) return i;
        }
        return -1;
    }

    private static void command(ServerPlayer player, String command) {
        player.level().getServer().getCommands().performPrefixedCommand(player.createCommandSourceStack(), command);
    }

    /** A stack that reads as the given lifted kind; only the kind key decides whether an item is lifted. */
    private static ItemStack lifted(net.minecraft.world.item.Item item, String kind) {
        ItemStack stack = new ItemStack(item);
        CompoundTag tag = new CompoundTag();
        tag.putString(LandItems.KEY, kind);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return stack;
    }

    @GameTest(maxTicks = 20)
    public void theBookGoesIntoAChestAndTheLiftedItemsStillDoNot(GameTestHelper helper) {
        ServerPlayer player = emptyHanded(helper);
        ItemStack book = CharterBook.create();
        SimpleContainer chest = new SimpleContainer(9);
        helper.assertTrue(new Slot(chest, 0, 0, 0).mayPlace(book), "A chest slot refused the book");
        helper.assertTrue(new ShulkerBoxSlot(chest, 0, 0, 0).mayPlace(book), "A shulker box slot refused the book");
        helper.assertTrue(BundleContents.canItemBeInBundle(book), "A bundle refused the book");
        helper.assertTrue(HopperGate.offer(null, chest, book, Direction.DOWN) == null, "A hopper refused the book");
        helper.assertTrue(!BoundItems.isBound(book), "The book still counts as bound");
        chest.setItem(0, book);
        helper.assertTrue(CharterBook.isBook(chest.getItem(0)), "The chest did not keep the book");

        ItemStack nexus = lifted(Items.LODESTONE, NexusLift.KIND);
        ItemStack lectern = lifted(Items.LECTERN, LecternLift.KIND);
        for (ItemStack item : List.of(nexus, lectern)) {
            String name = item.getItem().toString();
            helper.assertTrue(NexusLift.isLiftedItem(item) || LecternLift.isLiftedItem(item), "The test stack is not lifted: " + name);
            helper.assertTrue(BoundItems.isBound(item), "A lifted " + name + " is no longer bound");
            helper.assertTrue(!new Slot(chest, 1, 0, 0).mayPlace(item), "A chest slot took a lifted " + name);
            helper.assertTrue(!new ShulkerBoxSlot(chest, 1, 0, 0).mayPlace(item), "A shulker box slot took a lifted " + name);
            helper.assertTrue(new Slot(player.getInventory(), 3, 0, 0).mayPlace(item), "The carrier's own slot refused a lifted " + name);
            helper.assertTrue(!BundleContents.canItemBeInBundle(item), "A bundle took a lifted " + name);
            helper.assertTrue(HopperGate.offer(null, chest, item, Direction.DOWN) == item, "A hopper took a lifted " + name);
        }

        // With the affiliation rule on, a mock player (no kingdom, no race) is refused everything anyway; switch it off
        // for these calls so the answer seen is the item's own.
        var knobs = CharterServer.runtime().knobs;
        boolean affiliation = knobs.requireAffiliation;
        knobs.requireAffiliation = false;
        try {
            ItemFrame frame = net.minecraft.world.entity.EntityTypes.ITEM_FRAME.create(helper.getLevel(), EntitySpawnReason.COMMAND);
            player.setItemInHand(InteractionHand.MAIN_HAND, CharterBook.create());
            InteractionResult used = UseEntityCallback.EVENT.invoker().interact(player, helper.getLevel(), InteractionHand.MAIN_HAND, frame, null);
            helper.assertTrue(used != InteractionResult.FAIL, "An item frame refused the book: " + used);
            player.setItemInHand(InteractionHand.MAIN_HAND, nexus.copy());
            InteractionResult refused = UseEntityCallback.EVENT.invoker().interact(player, helper.getLevel(), InteractionHand.MAIN_HAND, frame, null);
            helper.assertTrue(refused == InteractionResult.FAIL, "An item frame took a lifted Nexus: " + refused);
        } finally {
            knobs.requireAffiliation = affiliation;
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 40)
    public void anotherPlayerPicksUpADroppedBookAndItOpensTheirOwnMenu(GameTestHelper helper) {
        ServerPlayer dropper = emptyHanded(helper);
        ServerPlayer finder = emptyHanded(helper);
        BookMod.giveBook(dropper, CharterBook.create());
        ItemStack theirs = dropper.getInventory().removeItemNoUpdate(firstBookSlot(dropper));
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        ItemEntity dropped = new ItemEntity(helper.getLevel(), at.getX() + 0.5, at.getY(), at.getZ() + 0.5, theirs);
        helper.getLevel().addFreshEntity(dropped);
        dropped.setNoPickUpDelay();
        dropped.playerTouch(finder);
        helper.assertTrue(books(finder) == 1, "Another player could not pick up a dropped book");

        BookDialogs.LAST.remove(finder.getUUID());
        command(finder, "charter");
        BookScreen byCommand = BookDialogs.LAST.get(finder.getUUID());
        helper.assertTrue(byCommand != null, "/charter sent the finder no dialog");

        BookDialogs.LAST.remove(finder.getUUID());
        BookDialogs.LAST.remove(dropper.getUUID());
        ItemStack found = finder.getInventory().removeItemNoUpdate(firstBookSlot(finder));
        finder.setItemInHand(InteractionHand.MAIN_HAND, found);
        CharterBook.use(finder, InteractionHand.MAIN_HAND);
        BookScreen byBook = BookDialogs.LAST.get(finder.getUUID());
        helper.assertTrue(byBook != null, "Someone else's book opened nothing for the finder");
        helper.assertTrue(byBook.title().equals(byCommand.title()), "The book and /charter differ: " + byBook.title() + ", " + byCommand.title());
        helper.assertTrue(!BookDialogs.LAST.containsKey(dropper.getUUID()), "The book opened a menu for the player who dropped it");
        helper.succeed();
    }

    @GameTest(maxTicks = 20)
    public void aBookFromSomeoneElseOpensABedrockPlayersForms(GameTestHelper helper) {
        ServerPlayer bedrock = emptyHanded(helper);
        UUID id = bedrock.getUUID();
        List<UUID> sentTo = new ArrayList<>();
        boolean knob = CharterServer.runtime().knobs.bedrockNativeForms;
        BedrockForms.install(new BedrockForms.Sender() {
            @Override
            public boolean isBedrock(UUID who) {
                return who.equals(id);
            }

            @Override
            public boolean send(UUID who, BedrockForms.Form form, BedrockForms.Handler handler) {
                sentTo.add(who);
                return true;
            }
        });
        try {
            CharterServer.runtime().knobs.bedrockNativeForms = true;
            // A book made for nobody in particular, as one taken from a chest or off the ground is.
            bedrock.setItemInHand(InteractionHand.MAIN_HAND, CharterBook.create());
            CharterBook.use(bedrock, InteractionHand.MAIN_HAND);
            helper.assertTrue(sentTo.equals(List.of(id)), "The Bedrock player got no native form from the book: " + sentTo);
        } finally {
            BedrockForms.install(null);
            CharterServer.runtime().knobs.bedrockNativeForms = knob;
            BedrockForms.forget(id);
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 200)
    public void charterBookGivesABookThenWaitsAFewSeconds(GameTestHelper helper) {
        ServerPlayer player = emptyHanded(helper);
        BookMod.resetCooldown(player.getUUID());
        command(player, "charter book");
        helper.assertTrue(books(player) == 1, "/charter book gave " + books(player) + " books");
        command(player, "charter book");
        helper.assertTrue(books(player) == 1, "A second /charter book at once gave another book");
        String refused = BookMod.giveNew(player);
        helper.assertTrue(!BookResult.isOk(refused) && refused.equals(Text.get("book.new.wait")), "The cooldown line is wrong: " + refused);
        helper.assertTrue(BookMod.GIVE_COOLDOWN_TICKS >= 60 && BookMod.GIVE_COOLDOWN_TICKS <= 200,
                "The cooldown is not a few seconds: " + BookMod.GIVE_COOLDOWN_TICKS);
        helper.runAfterDelay(BookMod.GIVE_COOLDOWN_TICKS + 1, () -> {
            command(player, "charter book");
            helper.assertTrue(books(player) == 2, "After the cooldown /charter book did not give a second book: " + books(player));
            BookMod.policeAll(helper.getLevel().getServer());
            helper.assertTrue(books(player) == 2, "An extra copy was taken away");
            helper.succeed();
        });
    }

    @GameTest(maxTicks = 120)
    public void everyLoginOffersAButtonThatRunsTheCommandAndGivesNoBook(GameTestHelper helper) {
        ServerPlayer player = emptyHanded(helper);
        // A returning player: played before, and left.
        player.getStats().setValue(player, net.minecraft.stats.Stats.CUSTOM.get(net.minecraft.stats.Stats.PLAY_TIME), 1000);
        player.getStats().setValue(player, net.minecraft.stats.Stats.CUSTOM.get(net.minecraft.stats.Stats.LEAVE_GAME), 1);
        BookMod.onJoin(player);
        helper.assertTrue(books(player) == 0, "A join handed out " + books(player) + " books");
        helper.assertTrue(BookMod.loginLineQueued(player.getUUID()), "A join queued no login line");

        Component java = BookMod.loginLine(false);
        helper.assertTrue(java.getString().equals(Text.get("book.login.line") + " [" + Text.get("book.login.button") + "]"),
                "The login line reads wrong: " + java.getString());
        ClickEvent click = null;
        for (Component part : java.getSiblings()) {
            if (part.getStyle().getClickEvent() != null) click = part.getStyle().getClickEvent();
        }
        helper.assertTrue(click instanceof ClickEvent.RunCommand run && run.command().equals(BookMod.COMMAND)
                && BookMod.COMMAND.equals("/charter book"), "The login button does not run /charter book: " + click);
        Component bedrock = BookMod.loginLine(true);
        helper.assertTrue(bedrock.getString().contains("/charter book"), "The Bedrock line does not name the command: " + bedrock.getString());

        helper.runAfterDelay(BookMod.LOGIN_LINE_DELAY_TICKS + 2, () -> {
            helper.assertTrue(!BookMod.loginLineQueued(player.getUUID()), "The login line was never sent");
            helper.assertTrue(books(player) == 0, "The login line handed out a book by itself");
            helper.succeed();
        });
    }

    /** Owner, 2026-11-26: a brand new player gets one book at the start; a later join, after a restart or not, gets none. */
    @GameTest(maxTicks = 20)
    public void aFirstJoinGetsOneBookInTheLastHotbarSlotAndASecondJoinNone(GameTestHelper helper) {
        // A mock player joins through the real join, as a brand new player: no play time, never left.
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        int last = net.minecraft.world.entity.player.Inventory.SELECTION_SIZE - 1;
        helper.assertTrue(books(player) == 1, "A first join gave " + books(player) + " books");
        helper.assertTrue(CharterBook.isBook(player.getInventory().getItem(last)), "The first book is not in the last hotbar slot");
        helper.assertTrue(BookMod.loginLineQueued(player.getUUID()), "A first join queued no login line");

        // Leaving counts at once, so the next join, after a restart or not, is no first join.
        player.getStats().setValue(player, net.minecraft.stats.Stats.CUSTOM.get(net.minecraft.stats.Stats.LEAVE_GAME), 1);
        BookMod.onJoin(player);
        helper.assertTrue(books(player) == 1, "A second join gave another book: " + books(player));

        ServerPlayer fresh = emptyHanded(helper);
        fresh.getStats().setValue(fresh, net.minecraft.stats.Stats.CUSTOM.get(net.minecraft.stats.Stats.PLAY_TIME), 0);
        fresh.getStats().setValue(fresh, net.minecraft.stats.Stats.CUSTOM.get(net.minecraft.stats.Stats.LEAVE_GAME), 0);
        helper.assertTrue(BookMod.firstJoin(fresh), "A brand new player was not seen as a first join");
        BookMod.onJoin(fresh);
        helper.assertTrue(books(fresh) == 1, "A first join by hand gave " + books(fresh) + " books");

        player.getInventory().setItem(last, ItemStack.EMPTY);
        player.getStats().setValue(player, net.minecraft.stats.Stats.CUSTOM.get(net.minecraft.stats.Stats.PLAY_TIME), 1000);
        player.getStats().setValue(player, net.minecraft.stats.Stats.CUSTOM.get(net.minecraft.stats.Stats.LEAVE_GAME), 1);
        helper.assertTrue(!BookMod.firstJoin(player), "A returning player was seen as a first join");
        BookMod.onJoin(player);
        helper.assertTrue(books(player) == 0, "A returning join gave " + books(player) + " books");

        ServerPlayer leftQuick = emptyHanded(helper);
        leftQuick.getStats().setValue(leftQuick, net.minecraft.stats.Stats.CUSTOM.get(net.minecraft.stats.Stats.PLAY_TIME), 0);
        leftQuick.getStats().setValue(leftQuick, net.minecraft.stats.Stats.CUSTOM.get(net.minecraft.stats.Stats.LEAVE_GAME), 1);
        helper.assertTrue(!BookMod.firstJoin(leftQuick), "Someone who already left once was seen as a first join");
        helper.succeed();
    }

    @GameTest(maxTicks = 20)
    public void everyCopyIsKeptAndShowsItsHoldersCount(GameTestHelper helper) {
        ServerPlayer player = emptyHanded(helper);
        player.getInventory().setItem(2, CharterBook.create());
        player.getInventory().setItem(5, CharterBook.create());
        player.getInventory().setItem(20, CharterBook.create());
        BookMod.policeAll(helper.getLevel().getServer());
        helper.assertTrue(books(player) == 3, "Extra copies were removed: " + books(player));
        // A copy picked up from someone else still wears their count: the next refresh rewrites every copy.
        ItemStack theirs = player.getInventory().getItem(5);
        theirs.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        theirs.set(DataComponents.CUSTOM_NAME, Component.literal(Text.get("book.item.name_needs", "n", 2)));
        BookMod.refresh(player);
        for (int slot : new int[]{2, 5, 20}) {
            ItemStack book = player.getInventory().getItem(slot);
            helper.assertTrue(!book.has(DataComponents.ENCHANTMENT_GLINT_OVERRIDE), "The copy in slot " + slot + " glints with someone else's count");
            helper.assertTrue(book.getHoverName().getString().equals(Text.get("book.item.name")),
                    "The copy in slot " + slot + " shows " + book.getHoverName().getString());
        }
        helper.succeed();
    }
}
