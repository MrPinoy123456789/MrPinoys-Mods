package chartercurrency;

import chartercurrency.core.Denomination;
import chartercurrency.core.KingdomSource;
import eu.pb4.sgui.api.gui.SimpleGui;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.vault.VaultBlockEntity;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.zip.ZipFile;

/**
 * Every picture of a coin follows {@code coins.models}: on, it wears the coin's look; off, it is what it always was.
 *
 * <p>Each test flips the switch and puts it back inside one call, so no other test ever sees it changed: gametests
 * run on the server thread.
 */
public final class CoinIconGameTest {

    private static final Identifier SOVEREIGN = Identifier.fromNamespaceAndPath("chartercurrency", "gold_sovereign");
    private static final String SOVEREIGN_FORM = "textures/items/chartercurrency_gold_sovereign";

    /** A one player kingdom, so the treasury row of the Bank menu draws its Give and Take buttons. */
    private record OneLord(UUID lord) implements KingdomSource {
        @Override
        public Optional<String> kingdomOf(UUID player) {
            return Optional.of("icons");
        }

        @Override
        public Optional<UUID> lordOf(String kingdomId) {
            return Optional.of(lord);
        }

        @Override
        public String displayName(String kingdomId) {
            return "Icons";
        }

        @Override
        public Collection<String> kingdomIds() {
            return List.of("icons");
        }
    }

    private static Services services(GameTestHelper helper) {
        Services s = Services.current;
        helper.assertTrue(s != null, "Charter Currency did not start with the server");
        return s;
    }

    private static Identifier nugget(Item item) {
        return item.components().get(DataComponents.ITEM_MODEL);
    }

    private static void assertLook(GameTestHelper helper, SimpleGui gui, int slot, Item item, Identifier look) {
        ItemStack stack = gui.getGuiElement(slot).getItemStack();
        helper.assertTrue(stack.is(item), "Slot " + slot + " is not " + item + ": " + stack);
        helper.assertTrue(look.equals(stack.get(DataComponents.ITEM_MODEL)),
                "Slot " + slot + " wears " + stack.get(DataComponents.ITEM_MODEL) + ", not " + look);
        helper.assertTrue(CoinStacks.markerOf(stack).isEmpty(), "Slot " + slot + " is marked as real coin");
    }

    @GameTest
    public void theBankMenuWearsTheCoinLookOnlyWithTheSwitchOn(GameTestHelper helper) {
        Services s = services(helper);
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        boolean switched = CoinStacks.models;
        s.kingdoms.use(new OneLord(player.getUUID()), "gametest");
        try {
            // Your money, the three Bank buttons, the three Take out buttons, the two Give buttons and the three
            // treasury Take buttons.
            int[] coins = {2, 3, 4, 6, 7, 8, 12, 13, 15, 16, 17};

            CoinStacks.models = true;
            SimpleGui on = s.station.menu(player);
            assertLook(helper, on, 0, Items.GOLD_NUGGET, SOVEREIGN);
            for (int slot : coins) assertLook(helper, on, slot, Items.GOLD_NUGGET, SOVEREIGN);
            helper.assertTrue(on.getGuiElement(8).getItemStack().getCount() == 64, "The look lost the Take 64 button's count");

            CoinStacks.models = false;
            SimpleGui off = s.station.menu(player);
            assertLook(helper, off, 0, Items.GOLD_INGOT, nugget(Items.GOLD_INGOT));
            for (int slot : coins) assertLook(helper, off, slot, Items.GOLD_NUGGET, nugget(Items.GOLD_NUGGET));
        } finally {
            CoinStacks.models = switched;
            s.kingdoms.use(null, null);
        }
        helper.succeed();
    }

    @GameTest
    public void anIconIsNotCoinEvenInACoinsLook(GameTestHelper helper) {
        Services s = services(helper);
        Denomination gold = s.coin().largestFirst().get(0);
        boolean switched = CoinStacks.models;
        try {
            CoinStacks.models = true;
            ItemStack icon = CoinStacks.icon(gold);
            helper.assertTrue(SOVEREIGN.equals(icon.get(DataComponents.ITEM_MODEL)), "The icon has no look");
            helper.assertTrue(!CoinStacks.isCoin(icon, gold) && !CoinStacks.isAnyCoin(icon, s.coin()), "An icon counts as coin");
        } finally {
            CoinStacks.models = switched;
        }
        helper.succeed();
    }

    @GameTest
    public void otherModsAskForTheLookAndGetNothingWithTheSwitchOff(GameTestHelper helper) {
        services(helper);
        boolean switched = CoinStacks.models;
        try {
            CoinStacks.models = true;
            helper.assertTrue(SOVEREIGN.toString().equals(EconomyApi.coinModel("minecraft:gold_nugget")),
                    "The gold nugget has no look: " + EconomyApi.coinModel("minecraft:gold_nugget"));
            helper.assertTrue("chartercurrency:copper_mark".equals(EconomyApi.coinModel("minecraft:copper_nugget")), "The Mark has no look");
            helper.assertTrue(EconomyApi.coinModel("minecraft:diamond") == null, "A diamond got a coin's look");
            helper.assertTrue(SOVEREIGN_FORM.equals(CoinStacks.formIcon("gold")), "Form icon: " + CoinStacks.formIcon("gold"));

            CoinStacks.models = false;
            helper.assertTrue(EconomyApi.coinModel("minecraft:gold_nugget") == null, "The look outlived the switch");
            helper.assertTrue(CoinStacks.formIcon("gold") == null, "The form icon outlived the switch");
        } finally {
            CoinStacks.models = switched;
        }
        helper.succeed();
    }

    /** A wrong form path draws a blank square and logs nothing, so the path is checked against the pack itself. */
    @GameTest
    public void theFormIconIsATextureFoundrysPackShips(GameTestHelper helper) throws IOException {
        Path pack = pack();
        if (pack != null) {
            try (ZipFile zip = new ZipFile(pack.toFile())) {
                for (String id : CoinStacks.MODELS.keySet()) {
                    boolean switched = CoinStacks.models;
                    CoinStacks.models = true;
                    String path = CoinStacks.formIcon(id);
                    CoinStacks.models = switched;
                    helper.assertTrue(zip.getEntry(path + ".png") != null, "The Bedrock pack has no " + path + ".png");
                }
            }
        }
        helper.succeed();
    }

    /** Foundry's pack, found by walking up from the run directory; null outside this workspace. */
    private static Path pack() {
        for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
            Path pack = dir.resolve("foundry/examples/bedrock/foundry_bedrock.mcpack");
            if (Files.exists(pack)) return pack;
        }
        return null;
    }

    @GameTest
    public void aBankShowsTheCoinAndCatchesUpWhenTheSwitchChanges(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(1, 1, 1));
        helper.setBlock(new BlockPos(1, 1, 1), Blocks.VAULT);
        boolean switched = CoinStacks.models;
        try {
            CoinStacks.models = false;
            BankStation.tame(level, pos);
            ItemStack plain = shownBy(helper, level, pos);
            helper.assertTrue(plain.is(Items.GOLD_NUGGET) && nugget(Items.GOLD_NUGGET).equals(plain.get(DataComponents.ITEM_MODEL)),
                    "With the switch off the Bank does not show a nugget: " + plain);

            CoinStacks.models = true;
            BankStation.showTheCoin(level, pos);
            ItemStack coin = shownBy(helper, level, pos);
            helper.assertTrue(coin.is(Items.GOLD_NUGGET) && SOVEREIGN.equals(coin.get(DataComponents.ITEM_MODEL)),
                    "A standing Bank did not catch up to the switch: " + coin.get(DataComponents.ITEM_MODEL));

            CoinStacks.models = false;
            BankStation.showTheCoin(level, pos);
            helper.assertTrue(nugget(Items.GOLD_NUGGET).equals(shownBy(helper, level, pos).get(DataComponents.ITEM_MODEL)),
                    "A standing Bank did not go back with the switch");
        } finally {
            CoinStacks.models = switched;
        }
        helper.succeed();
    }

    /** One roll of the table this vault shows from. */
    private static ItemStack shownBy(GameTestHelper helper, ServerLevel level, BlockPos pos) {
        VaultBlockEntity vault = (VaultBlockEntity) level.getBlockEntity(pos);
        LootTable table = level.getServer().reloadableRegistries().getLootTable(vault.getConfig().overrideLootTableToDisplay().orElseThrow());
        List<ItemStack> rolled = table.getRandomItems(new LootParams.Builder(level).create(LootContextParamSets.EMPTY));
        helper.assertTrue(rolled.size() == 1, "The Bank's display table rolled " + rolled);
        return rolled.get(0);
    }
}
