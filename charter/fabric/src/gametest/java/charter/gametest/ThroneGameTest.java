package charter.gametest;

import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.throne.ThroneLock;
import charter.season.SeasonBook;
import charter.season.Thrones;
import charter.season.battle.Battles;
import charter.season.battle.Beefs;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Throne challenges (owner, 2026-11-11): the item lock and its release, the container rule, and allies in a staff
 * beef war. Synchronous, one tick each, so shared knobs and the field are restored before any other test looks.
 */
public final class ThroneGameTest {

    private static int console(LandKit kit, String command) {
        try {
            return kit.server.getCommands().getDispatcher().execute(command, kit.server.createCommandSourceStack().withSuppressedOutput());
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            return -1;
        }
    }

    private static String quoted(LandKit kit, OrgId org) {
        return "\"" + kit.rt.describe.org(org) + "\"";
    }

    private static int count(ServerPlayer p, net.minecraft.world.item.Item item) {
        int n = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (s.is(item)) n += s.getCount();
        }
        return n;
    }

    private static InteractionResult use(ServerPlayer p, BlockPos pos) {
        return UseBlockCallback.EVENT.invoker().interact(p, p.level(), InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
    }

    @GameTest(maxTicks = 100)
    public void theLockSetsTheStashAsideAndGivesItAllBack(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer king = kit.faction("ThroneKing");
            OrgId kingdom = kit.orgOf(king);
            ServerPlayer rebel = kit.faction("ThroneRebels");
            OrgId rebels = kit.orgOf(rebel);

            ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
            sword.set(DataComponents.CUSTOM_NAME, Component.literal("Oathkeeper"));
            ItemStack shulker = new ItemStack(Items.SHULKER_BOX);
            shulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.DIAMOND, 5))));
            rebel.getInventory().clearContent(); // the book a brand new player is handed would join the stash
            rebel.getInventory().setItem(0, sword);
            rebel.getInventory().setItem(1, new ItemStack(Items.BREAD, 3));
            rebel.getInventory().setItem(2, new ItemStack(Items.COBBLESTONE, 64));
            rebel.getInventory().setItem(3, shulker);
            rebel.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
            rebel.getEnderChestInventory().setItem(0, new ItemStack(Items.EMERALD, 7));

            helper.assertTrue(console(kit, "charter admin throne start " + quoted(kit, kingdom) + " \"No Such Rebels\"") == 0, "An unknown kingdom was not refused");
            helper.assertTrue(console(kit, "charter admin throne start " + quoted(kit, kingdom) + " " + quoted(kit, kingdom)) == 0,
                    "A kingdom challenged itself");
            helper.assertTrue(console(kit, "charter admin throne start " + quoted(kit, kingdom) + " " + quoted(kit, rebels)) == 1, "The challenge did not start");
            try {
                helper.assertTrue(console(kit, "charter admin throne start " + quoted(kit, kingdom) + " " + quoted(kit, rebels)) == 0,
                        "A second challenge by the same rebels started");
                // The start command locks everyone online (mock players are on the list); the pass is run again by hand.
                ThroneLock.tend(rebel);
                helper.assertTrue(ThroneLock.lockedNow(rebel), "The rebel is not under the lock");
                helper.assertTrue(!ThroneLock.lockedNow(king), "The kingdom's ruler was locked");
                helper.assertTrue(count(rebel, Items.DIAMOND_SWORD) == 1 && count(rebel, Items.BREAD) == 3, "The weapon or the food was taken");
                helper.assertTrue(count(rebel, Items.COBBLESTONE) == 0 && count(rebel, Items.SHULKER_BOX) == 0, "The stash was not set aside");
                helper.assertTrue(rebel.getItemBySlot(EquipmentSlot.CHEST).is(Items.IRON_CHESTPLATE), "Worn armour was taken");
                helper.assertTrue(rebel.getEnderChestInventory().getItem(0).is(Items.EMERALD)
                        && rebel.getEnderChestInventory().getItem(0).getCount() == 7, "The ender chest's contents changed");

                // The escrow is on disk: forget the memory copy and read it back.
                ThroneLock.forget();
                List<ItemStack> held = ThroneLock.held(rebel.getUUID());
                helper.assertTrue(held.size() == 2, "The escrow did not load back from disk: " + held);
                ItemStack box = held.stream().filter(s -> s.is(Items.SHULKER_BOX)).findFirst().orElse(ItemStack.EMPTY);
                ItemContainerContents inside = box.get(DataComponents.CONTAINER);
                helper.assertTrue(inside != null && inside.nonEmptyItemCopyStream().anyMatch(s -> s.is(Items.DIAMOND) && s.getCount() == 5),
                        "The shulker's contents did not survive the save and load");

                BlockPos ender = new BlockPos(kit.rx * 16 + 4, kit.y, kit.zc);
                kit.level.setBlockAndUpdate(ender, Blocks.ENDER_CHEST.defaultBlockState());
                helper.assertTrue(use(rebel, ender) == InteractionResult.FAIL, "The ender chest opened under the lock");
                helper.assertTrue(ThroneLock.tend(rebel) == false, "A locked player was locked twice");

                helper.assertTrue(console(kit, "charter admin throne end " + quoted(kit, rebels)) == 1, "The challenge did not end");
                ThroneLock.tend(rebel);
                helper.assertTrue(count(rebel, Items.COBBLESTONE) == 64 && count(rebel, Items.SHULKER_BOX) == 1, "The stash did not come back");
                helper.assertTrue(ThroneLock.held(rebel.getUUID()).isEmpty(), "Items are still set aside after the release");
                helper.assertTrue(use(rebel, ender) != InteractionResult.FAIL || !ThroneLock.lockedNow(rebel), "The rebel is still locked");
                helper.assertTrue(console(kit, "charter admin throne end " + quoted(kit, rebels)) == 0, "A challenge ended twice");
                helper.succeed();
            } finally {
                Thrones.end(kit.rt.state, kit.rt.clock.now(), rebels, "test");
            }
        }
    }

    @GameTest(maxTicks = 100)
    public void onlyChestsPlacedSinceTheSplitOrUnopenedLootOpen(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer king = kit.faction("CellKing");
            OrgId kingdom = kit.orgOf(king);
            ServerPlayer rebel = kit.faction("CellRebels");
            OrgId rebels = kit.orgOf(rebel);
            kit.keep(rebel);
            // An old stash on what is now the rebels' own land, and one in the wild, both from before the split.
            BlockPos home = kit.nexusPos().offset(3, 0, 0);
            BlockPos wild = new BlockPos(kit.rx * 16 + 6, kit.y, kit.zc);
            BlockPos loot = new BlockPos(kit.rx * 16 + 8, kit.y, kit.zc);
            BlockPos old = new BlockPos(kit.rx * 16 + 14, kit.y, kit.zc);
            for (BlockPos p : List.of(home, wild, loot, old)) kit.level.setBlockAndUpdate(p, Blocks.CHEST.defaultBlockState());
            ((ChestBlockEntity) kit.level.getBlockEntity(loot)).setLootTable(
                    ResourceKey.create(Registries.LOOT_TABLE, Identifier.parse("minecraft:chests/simple_dungeon")));
            Thrones.start(kit.rt.state, kit.rt.clock.now(), kingdom, rebels);
            try {
                ThroneLock.tend(rebel);
                helper.assertTrue(ThroneLock.lockedNow(rebel), "The rebel is not under the lock");
                helper.assertTrue(charter.mc.land.Protection.claimAt(kit.level, home) != null, "The home chest is not on the rebels' land");
                helper.assertTrue(ThroneLock.refusedContainer(rebel, kit.level, home, kit.level.getBlockEntity(home)),
                        "An old chest on their own land opened (a keep over a stash)");
                helper.assertTrue(ThroneLock.refusedContainer(rebel, kit.level, wild, kit.level.getBlockEntity(wild)), "An old chest in the wild opened");
                helper.assertTrue(!ThroneLock.refusedContainer(rebel, kit.level, loot, kit.level.getBlockEntity(loot)), "An unopened loot chest was refused");
                helper.assertTrue(use(rebel, wild) == InteractionResult.FAIL, "Using an old chest was not refused");
                boolean breaks = net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents.BEFORE.invoker()
                        .beforeBlockBreak(kit.level, rebel, wild, kit.level.getBlockState(wild), kit.level.getBlockEntity(wild));
                helper.assertTrue(!breaks, "An old chest could be broken");

                // A chest they place now is theirs to use, in the wild too.
                BlockPos fresh = new BlockPos(kit.rx * 16 + 11, kit.y, kit.zc);
                rebel.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.CHEST));
                rebel.getItemInHand(InteractionHand.MAIN_HAND).useOn(new net.minecraft.world.item.context.UseOnContext(rebel, InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(fresh.below()), Direction.UP, fresh.below(), false)));
                helper.assertTrue(kit.level.getBlockState(fresh).is(Blocks.CHEST), "The rebel could not place a chest");
                helper.assertTrue(!ThroneLock.refusedContainer(rebel, kit.level, fresh, kit.level.getBlockEntity(fresh)), "A chest placed since the split was refused");

                // A new half beside an old chest must not open the old one.
                BlockPos beside = old.east();
                rebel.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.CHEST));
                rebel.getItemInHand(InteractionHand.MAIN_HAND).useOn(new net.minecraft.world.item.context.UseOnContext(rebel, InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(beside.below()), Direction.UP, beside.below(), false)));
                var besideState = kit.level.getBlockState(beside);
                if (besideState.is(Blocks.CHEST) && besideState.getValue(net.minecraft.world.level.block.ChestBlock.TYPE)
                        != net.minecraft.world.level.block.state.properties.ChestType.SINGLE) {
                    helper.assertTrue(ThroneLock.refusedContainer(rebel, kit.level, beside, kit.level.getBlockEntity(beside)),
                            "A new half opened a double chest with an old stash");
                }
                helper.assertTrue(!ThroneLock.refusedContainer(king, kit.level, wild, kit.level.getBlockEntity(wild)), "The rule reached a player who is not locked");
                helper.succeed();
            } finally {
                Thrones.end(kit.rt.state, kit.rt.clock.now(), rebels, "test");
                ThroneLock.tend(rebel);
            }
        }
    }

    @GameTest(maxTicks = 100)
    public void alliesFightForTheirSideAndTheBeefSettlesTheThrone(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            CharterRuntime rt = kit.rt;
            SeasonBook book = rt.state.season;
            SeasonBook.Battle was = book.battle;
            List<SeasonBook.Beef> beefsWas = new ArrayList<>(book.beefs);
            boolean weekWas = rt.knobs.weekScheduleEnabled;
            int daysWas = rt.knobs.warMemberDays;
            OrgId drumWas = book.drumWinner;
            long drumUntilWas = book.drumUntil;
            book.battle = new SeasonBook.Battle();
            OrgId rebels = null;
            try {
                rt.knobs.weekScheduleEnabled = false;
                rt.knobs.warMemberDays = 0;
                book.beefs.clear();
                ServerPlayer red = kit.faction("AllyKing");
                OrgId kingdom = kit.orgOf(red);
                ServerPlayer blue = kit.faction("AllyRebels");
                rebels = kit.orgOf(blue);
                ServerPlayer green = kit.faction("AllyFriends");
                OrgId friends = kit.orgOf(green);
                Thrones.start(rt.state, rt.clock.now(), kingdom, rebels);
                String k = quoted(kit, kingdom), r = quoted(kit, rebels), f = quoted(kit, friends);

                helper.assertTrue(console(kit, "charter admin battle beef " + k + " " + r + " 5 0 none \"Nobody Here At All\"") == 0,
                        "An unknown ally was not refused");
                helper.assertTrue(console(kit, "charter admin battle beef " + k + " " + r + " 5 0 none " + k) == 0, "An ally that is a side was not refused");
                helper.assertTrue(console(kit, "charter admin battle beef " + k + " " + r + " 5 0 " + f + " " + f) == 0, "One ally for both sides was not refused");
                helper.assertTrue(book.beefs.isEmpty(), "A refused beef war started");

                var mid = kit.pos(0, 0);
                Battles.setField(rt.state, charter.mc.land.Protection.dimension(kit.level), mid.getX(), mid.getZ(), 30);
                Battles.addCamp(rt.state, kit.pos(-8, 0).getX(), mid.getY(), mid.getZ());
                Battles.addCamp(rt.state, kit.pos(8, 0).getX(), mid.getY(), mid.getZ());
                helper.assertTrue(console(kit, "charter admin battle beef " + k + " " + r + " 5 0 none " + f) == 1, "The beef war with an ally did not start");
                SeasonBook.Beef b = book.beefs.getFirst();
                helper.assertTrue(friends.equals(b.allyDefender) && b.allyAttacker == null, "The ally was not recorded for the second side");

                var cmds = kit.server.getCommands();
                for (ServerPlayer p : List.of(red, blue, green)) cmds.performPrefixedCommand(p.createCommandSourceStack(), "battle");
                helper.assertTrue(rebels.equals(b.fighters.get(new PlayerId(green.getUUID()))), "The ally did not muster for the side it is allied to: " + b.fighters);
                SeasonBook.Camp camp2 = book.battle.camps.get(1);
                helper.assertTrue(Math.abs(green.getX() - (camp2.x() + 0.5)) < 0.01, "/battle did not take the ally to its side's camp");
                helper.assertTrue(Beefs.left(b, rebels) == 2, "The ally does not count as a fighter of its side");

                for (ServerPlayer p : List.of(red, blue, green)) {
                    p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
                }
                b.slotAt = rt.clock.now() - 1;
                charter.mc.season.battle.BattleWorld.tendBeef(rt, List.of(red, blue, green));
                helper.assertTrue(Beefs.FIGHT.equals(b.stage), "The fight did not start: " + b.stage);
                blue.hurtServer(kit.level, kit.level.damageSources().playerAttack(green), 1000f);
                helper.assertTrue(blue.isAlive(), "An ally hurt a fighter of its own side");

                blue.hurtServer(kit.level, kit.level.damageSources().playerAttack(red), 1000f);
                helper.assertTrue(!Beefs.DONE.equals(b.stage), "The beef ended with the ally still standing");
                green.hurtServer(kit.level, kit.level.damageSources().playerAttack(red), 1000f);
                helper.assertTrue(Beefs.DONE.equals(b.stage) && kingdom.equals(b.winner), "The kingdom did not win: " + b.result);

                List<SeasonBook.Throne> ended = Thrones.settle(rt.state, rt.clock.now());
                helper.assertTrue(ended.size() == 1 && "won".equals(ended.getFirst().endedBy), "The beef war's result did not end the challenge");
                helper.assertTrue(Thrones.runningFor(rt.state, rebels).isEmpty(), "The challenge is still running");
                helper.succeed();
            } finally {
                if (rebels != null) Thrones.end(rt.state, rt.clock.now(), rebels, "test");
                book.battle = was;
                book.beefs.clear();
                book.beefs.addAll(beefsWas);
                book.drumWinner = drumWas;
                book.drumUntil = drumUntilWas;
                rt.knobs.weekScheduleEnabled = weekWas;
                rt.knobs.warMemberDays = daysWas;
            }
        }
    }
}
