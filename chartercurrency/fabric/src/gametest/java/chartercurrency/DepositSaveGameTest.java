package chartercurrency;

import chartercurrency.core.Currency;
import chartercurrency.core.Denomination;
import chartercurrency.core.KingdomSource;
import chartercurrency.core.Mint;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Review N3: every deposit writes the player's file before it credits a bank or a treasury, and flushes the money
 * files after. A hard crash can then lose a deposit, never hand the coins back with the balance kept.
 *
 * <p>Each order test swaps {@link Services#savePlayer} for a recorder that notes, at the moment of the save, what the
 * player carries and what the bank and the treasury hold. The real save is checked once against the file on disk.
 */
public final class DepositSaveGameTest {

    private static final String KINGDOM = "depositsave";

    /** One kingdom everyone is in, so the treasury deposit and the Mint tax have somewhere to go. */
    private record One() implements KingdomSource {
        @Override
        public Optional<String> kingdomOf(UUID player) {
            return Optional.of(KINGDOM);
        }

        @Override
        public Optional<UUID> lordOf(String kingdomId) {
            return Optional.empty();
        }

        @Override
        public String displayName(String kingdomId) {
            return "Deposit Save";
        }

        @Override
        public Collection<String> kingdomIds() {
            return List.of(KINGDOM);
        }
    }

    /** What the world looked like when the player was saved, or a flush mark. */
    private record Event(String what, long coins, long ingots, long bank, long treasury, long mintedToday) { }

    /** Swaps in the recorders, runs the body, puts the real hooks back whatever happens. */
    private static List<Event> recording(Services s, ServerPlayer player, Runnable body) {
        List<Event> events = new ArrayList<>();
        Consumer<ServerPlayer> realSave = s.savePlayer;
        Runnable realFlush = s.flushMoney;
        java.util.function.BooleanSupplier realFlushOk = s.flushMoneyOk;
        s.savePlayer = p -> events.add(snapshot(s, p, "save"));
        s.flushMoney = () -> {
            events.add(new Event("flush", 0, 0, 0, 0, 0));
            realFlush.run();
        };
        // The checked save (2026-11-15) is a flush too.
        s.flushMoneyOk = () -> {
            events.add(new Event("flush", 0, 0, 0, 0, 0));
            return realFlushOk.getAsBoolean();
        };
        try {
            body.run();
        } finally {
            s.savePlayer = realSave;
            s.flushMoney = realFlush;
            s.flushMoneyOk = realFlushOk;
        }
        return events;
    }

    private static Event snapshot(Services s, ServerPlayer p, String what) {
        return new Event(what,
                ItemBank.count(p, stack -> CoinStacks.markerOf(stack).isPresent()),
                ItemBank.count(p, Items.GOLD_INGOT),
                s.economy.getBalance(p.getUUID(), s.coin()),
                s.treasury.balance(KINGDOM),
                s.mint.state(p.getUUID(), s.settings.today()).ingotsToday);
    }

    private static Denomination gold(Services s) {
        return s.coin().denominations().stream().filter(d -> d.id().equals("gold")).findFirst().orElseThrow();
    }

    /** The first event is a save taken with the coins gone and nothing credited; a flush comes after it. */
    private static void assertSavedFirst(GameTestHelper helper, List<Event> events, long bankBefore,
                                         long treasuryBefore, String path) {
        helper.assertTrue(!events.isEmpty() && events.get(0).what().equals("save"),
                path + ": the player was not saved before anything else: " + events);
        Event first = events.get(0);
        helper.assertTrue(first.coins() == 0, path + ": the save still held " + first.coins() + " coin");
        helper.assertTrue(first.bank() == bankBefore, path + ": the bank was credited before the save");
        helper.assertTrue(first.treasury() == treasuryBefore, path + ": the treasury was credited before the save");
        helper.assertTrue(events.stream().skip(1).anyMatch(e -> e.what().equals("flush")),
                path + ": the money files were not flushed after the save: " + events);
    }

    @GameTest(maxTicks = 100)
    public void bankCommandSavesThePlayerBeforeTheCredit(GameTestHelper helper) {
        Services s = Services.current;
        helper.assertTrue(s != null, "Charter Currency did not start with the server");
        Denomination gold = gold(s);
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.getInventory().setItem(0, CoinStacks.make(gold, s.coin(), 5));
        long bank = s.economy.getBalance(player.getUUID(), s.coin());
        long treasury = s.treasury.balance(KINGDOM);

        List<Event> events = recording(s, player, () -> helper.getLevel().getServer().getCommands()
                .performPrefixedCommand(player.createCommandSourceStack(), "bank all"));

        assertSavedFirst(helper, events, bank, treasury, "/bank all");
        helper.assertTrue(s.economy.getBalance(player.getUUID(), s.coin()) == bank + 5L * gold.value(),
                "/bank all did not credit the five Sovereigns");
        helper.succeed();
    }

    @GameTest(maxTicks = 100)
    public void rightClickBankingSavesThePlayerBeforeTheCredit(GameTestHelper helper) {
        Services s = Services.current;
        Denomination gold = gold(s);
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.getInventory().setItem(0, CoinStacks.make(gold, s.coin(), 3));
        player.getInventory().setSelectedSlot(0);
        long bank = s.economy.getBalance(player.getUUID(), s.coin());
        long treasury = s.treasury.balance(KINGDOM);

        List<Event> events = recording(s, player, () -> UseItemCallback.EVENT.invoker()
                .interact(player, helper.getLevel(), InteractionHand.MAIN_HAND));

        assertSavedFirst(helper, events, bank, treasury, "right-click");
        helper.assertTrue(s.economy.getBalance(player.getUUID(), s.coin()) == bank + 3L * gold.value(),
                "right-click did not credit the three Sovereigns");
        helper.succeed();
    }

    @GameTest(maxTicks = 100)
    public void treasuryDepositSavesThePlayerBeforeTheCredit(GameTestHelper helper) {
        Services s = Services.current;
        Denomination gold = gold(s);
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.getInventory().setItem(0, CoinStacks.make(gold, s.coin(), 4));
        s.kingdoms.use(new One(), "gametest");
        try {
            long bank = s.economy.getBalance(player.getUUID(), s.coin());
            long treasury = s.treasury.balance(KINGDOM);

            List<Event> events = recording(s, player, () -> helper.getLevel().getServer().getCommands()
                    .performPrefixedCommand(player.createCommandSourceStack(), "treasury deposit all"));

            assertSavedFirst(helper, events, bank, treasury, "/treasury deposit all");
            helper.assertTrue(s.treasury.balance(KINGDOM) == treasury + 4L * gold.value(),
                    "/treasury deposit all did not credit the four Sovereigns");
        } finally {
            s.kingdoms.use(null, null);
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 100)
    public void aMintStrikeSavesThePlayerBeforeTheTaxAndTheBank(GameTestHelper helper) {
        Services s = Services.current;
        Currency coin = s.coin();
        Denomination gold = gold(s);
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        // Nine ingots and a packed inventory, so part of the strike overflows into the bank.
        player.getInventory().setItem(0, new ItemStack(Items.GOLD_INGOT, 9));
        for (int slot = 1; slot < 36; slot++) player.getInventory().setItem(slot, new ItemStack(Items.COBBLESTONE, 64));
        player.getInventory().setSelectedSlot(0);

        BlockPos at = helper.absolutePos(new BlockPos(1, 1, 1));
        helper.getLevel().setBlockAndUpdate(at, Blocks.SMITHING_TABLE.defaultBlockState());
        s.sites.bind(helper.getLevel(), at);
        s.kingdoms.use(new One(), "gametest");
        try {
            Mint.Plan plan = s.mint.preview(player.getUUID(), gold.id(), gold.value(), 9, s.settings.today());
            helper.assertTrue(plan.struck() && plan.coinsToPlayer() > 64 && plan.coinsToKingdom() > 0,
                    "The plan did not strike enough to overflow and tax: " + plan.coinsToPlayer());
            long bank = s.economy.getBalance(player.getUUID(), coin);
            long treasury = s.treasury.balance(KINGDOM);
            long minted = s.mint.state(player.getUUID(), s.settings.today()).ingotsToday;

            BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(at).add(0, 0.5, 0), Direction.UP, at, false);
            List<Event> events = recording(s, player, () -> UseBlockCallback.EVENT.invoker()
                    .interact(player, helper.getLevel(), InteractionHand.MAIN_HAND, hit));

            helper.assertTrue(!events.isEmpty() && events.get(0).what().equals("save"),
                    "The striker was not saved before anything else: " + events);
            Event first = events.get(0);
            helper.assertTrue(first.ingots() == 0, "The save still held " + first.ingots() + " ingots");
            helper.assertTrue(first.coins() == 64, "The save did not hold the coins that fit: " + first.coins());
            helper.assertTrue(first.bank() == bank, "The overflow was banked before the save");
            helper.assertTrue(first.treasury() == treasury, "The tax reached the treasury before the save");
            helper.assertTrue(first.mintedToday() == minted, "The day count moved before the save");
            helper.assertTrue(events.stream().skip(1).anyMatch(e -> e.what().equals("flush")),
                    "The money files were not flushed after the strike: " + events);
            helper.assertTrue(s.economy.getBalance(player.getUUID(), coin) > bank, "The overflow was not banked");
            helper.assertTrue(s.treasury.balance(KINGDOM) > treasury, "The tax was not paid");
        } finally {
            s.kingdoms.use(null, null);
            s.sites.unbind(helper.getLevel(), at);
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 100)
    public void aDepositWritesThePlayerFileWithoutTheCoins(GameTestHelper helper) {
        Services s = Services.current;
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.getInventory().setItem(0, CoinStacks.make(gold(s), s.coin(), 6));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 7));
        Path file = helper.getLevel().getServer().getWorldPath(LevelResource.PLAYER_DATA_DIR)
                .resolve(player.getStringUUID() + ".dat");
        try {
            Files.deleteIfExists(file);
            helper.getLevel().getServer().getCommands()
                    .performPrefixedCommand(player.createCommandSourceStack(), "bank all");
            helper.assertTrue(Files.exists(file), "The deposit did not write " + file);
            CompoundTag tag = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
            String saved = tag.toString();
            helper.assertTrue(saved.contains("minecraft:dirt"), "The saved file does not show the inventory: " + saved);
            helper.assertFalse(saved.contains(CoinStacks.ROOT), "The saved file still holds the banked coin");
        } catch (java.io.IOException e) {
            throw new IllegalStateException("Could not read " + file, e);
        }
        helper.succeed();
    }
}
