package chartercurrency;

import chartercurrency.core.Rounds;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.List;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.LevelBasedValue;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.functions.ApplyBonusCount;
import net.minecraft.world.level.storage.loot.functions.LootItemFunction;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.level.storage.loot.predicates.BonusLevelTableCondition;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.minecraft.world.level.storage.loot.predicates.LootItemRandomChanceWithEnchantedBonusCondition;
import net.minecraft.world.phys.Vec3;

/**
 * Server rounds (owner, 2026-11-14): side by side, a running round refused (so the shop refunds), never inside a
 * dungeon and back on the way out, the Feast feeds without saturation, Harvest doubles a grown crop a player breaks,
 * Scholar's doubles mob and block XP. One test so the global rounds never overlap each other.
 */
public final class ServerRoundsGameTest {

    private static void stopAll(ServerRounds r) {
        for (String key : Rounds.KEYS) r.rounds.stop(key);
    }

    private static int wheatAround(ServerLevel level, BlockPos pos) {
        int n = 0;
        for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2))) {
            if (e.getItem().is(Items.WHEAT)) n += e.getItem().getCount();
            e.discard();
        }
        return n;
    }

    private static int xpAround(ServerLevel level, BlockPos pos) {
        int n = 0;
        for (ExperienceOrb o : level.getEntitiesOfClass(ExperienceOrb.class, new AABB(pos).inflate(2))) {
            n += o.getValue();
            o.discard();
        }
        return n;
    }

    private static LootContext kill(ServerLevel level, net.minecraft.world.entity.Entity victim, ServerPlayer killer) {
        LootParams params = new LootParams.Builder(level)
                .withParameter(LootContextParams.THIS_ENTITY, victim)
                .withParameter(LootContextParams.ORIGIN, victim.position())
                .withParameter(LootContextParams.DAMAGE_SOURCE, level.damageSources().playerAttack(killer))
                .withParameter(LootContextParams.ATTACKING_ENTITY, killer)
                .create(LootContextParamSets.ENTITY);
        return new LootContext.Builder(params).create(Optional.empty());
    }

    private static LootContext dig(ServerLevel level, BlockPos pos, net.minecraft.world.entity.Entity breaker,
                                   ItemStack tool) {
        LootParams.Builder b = new LootParams.Builder(level)
                .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(pos))
                .withParameter(LootContextParams.BLOCK_STATE, Blocks.DIAMOND_ORE.defaultBlockState())
                .withParameter(LootContextParams.TOOL, tool);
        if (breaker != null) b.withOptionalParameter(LootContextParams.THIS_ENTITY, breaker);
        return new LootContext.Builder(b.create(LootContextParamSets.BLOCK)).create(Optional.empty());
    }

    /** Whether a +1 uniform Fortune bonus ever adds to a one-item stack in 64 tries (it never does at Fortune 0). */
    private static boolean fortuneAdds(LootItemFunction bonus, LootContext ctx) {
        for (int i = 0; i < 64; i++) if (bonus.apply(new ItemStack(Items.DIAMOND), ctx).getCount() > 1) return true;
        return false;
    }

    @GameTest(maxTicks = 200)
    public void roundsRunSideBySideSkipDungeonsAndDoTheirWork(GameTestHelper helper) throws Exception {
        ServerRounds r = Services.current.rounds;
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        Rounds.Settings before = r.rounds.settings();
        stopAll(r);
        try {
            ServerPlayer p = helper.makeMockServerPlayerInLevel();
            String name = p.getName().getString();

            helper.assertTrue(r.buy(server, "miner", name) == 1, "Miner's Round did not start");
            MobEffectInstance haste = p.getEffect(MobEffects.HASTE);
            helper.assertTrue(haste != null && haste.getAmplifier() == 0 && haste.isAmbient() && !haste.isVisible(),
                    "Everyone did not get Haste I");
            helper.assertTrue(r.buy(server, "miner", name) == 0 && r.rounds.left("miner") == 1800,
                    "A running round was sold again (the shop refunds only on 0)");
            helper.assertTrue(r.buy(server, "lantern", name) == 1 && p.getEffect(MobEffects.NIGHT_VISION) != null,
                    "A different round did not run side by side");
            helper.assertTrue(r.buy(server, "angler", name) == 1
                    && p.getEffect(MobEffects.LUCK) != null && p.getEffect(MobEffects.LUCK).getAmplifier() == 1,
                    "Angler's Round did not give Luck II");
            helper.assertTrue(r.buy(server, "traveller", name) == 0, "A round that does not exist was sold");

            // A dungeon: rounds leave the player alone and come back when they leave.
            r.rounds.configure(new Rounds.Settings(before.kinds(), List.of(ServerRounds.dimension(level))));
            r.apply(server);
            helper.assertTrue(p.getEffect(MobEffects.HASTE) == null && p.getEffect(MobEffects.NIGHT_VISION) == null,
                    "A round reached a player inside a dungeon");
            r.rounds.configure(new Rounds.Settings(before.kinds(), List.of()));
            r.apply(server);
            helper.assertTrue(p.getEffect(MobEffects.HASTE) != null, "The round did not come back on leaving");

            // A beacon's stronger Haste is left alone.
            p.removeEffect(MobEffects.HASTE);
            p.addEffect(new MobEffectInstance(MobEffects.HASTE, 260, 1, true, true));
            r.apply(server);
            helper.assertTrue(p.getEffect(MobEffects.HASTE).getAmplifier() == 1, "A stronger Haste was replaced");

            // The Feast: hunger only.
            p.getFoodData().setFoodLevel(4);
            p.getFoodData().setSaturation(0f);
            helper.assertTrue(r.buy(server, "feast", name) == 1, "The Feast did not start");
            helper.assertTrue(p.getFoodData().getFoodLevel() == 20 && p.getFoodData().getSaturationLevel() == 0f,
                    "The Feast did not feed, or added saturation");

            // Clear Skies.
            helper.assertTrue(r.buy(server, "skies", name) == 1 && !level.isRaining()
                    && r.buy(server, "skies", name) == 0, "Clear Skies did not clear, or sold twice");
            var dayClock = server.overworld().dimensionType().defaultClock().orElseThrow();
            long evening = server.clockManager().getInstance(dayClock).totalTicks() / 24000L * 24000L + 13000L;
            server.clockManager().setTotalTicks(dayClock, evening);
            ServerRounds.holdDay(server);
            helper.assertTrue(server.clockManager().getInstance(dayClock).totalTicks() == evening - 7000L,
                    "Rise and Shine let the sun set");

            // Happy Hour: the server's mix, Haste and double XP with no round of its own bought.
            stopAll(r);
            p.removeEffect(MobEffects.HASTE);
            r.startHappy(server, r.rounds.start("happy", Rounds.SERVER));
            helper.assertTrue(p.getEffect(MobEffects.HASTE) != null && ServerRounds.xpScale(level) == 2
                    && !r.rounds.running("miner") && !r.rounds.running("scholar"),
                    "Happy Hour did not give its mix");
            stopAll(r);
            r.apply(server);
            p.removeEffect(MobEffects.HASTE);

            // Harvest: a grown crop a survival player breaks drops twice; nothing else does.
            FakePlayer farmer = FakePlayer.get(level);
            farmer.setGameMode(GameType.SURVIVAL);
            BlockPos crop = helper.absolutePos(new BlockPos(1, 2, 1));
            BlockState grown = ((CropBlock) Blocks.WHEAT).getStateForAge(7);
            helper.assertTrue(!r.harvest(farmer, level, crop, grown, null), "Harvest doubled before it was bought");
            helper.assertTrue(r.buy(server, "harvest", name) == 1, "Harvest Round did not start");
            helper.assertTrue(r.harvest(farmer, level, crop, grown, null) && wheatAround(level, crop) >= 1,
                    "A grown crop broken by a player did not drop again");
            helper.assertTrue(!r.harvest(farmer, level, crop, ((CropBlock) Blocks.WHEAT).getStateForAge(3), null)
                            && !r.harvest(farmer, level, crop, Blocks.PUMPKIN.defaultBlockState(), null)
                            && !r.harvest(p, level, crop, grown, null),
                    "A young crop, a pumpkin or a creative player's break was doubled");
            ItemStack silk = new ItemStack(Items.IRON_HOE);
            silk.enchant(level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                    .getOrThrow(net.minecraft.world.item.enchantment.Enchantments.SILK_TOUCH), 1);
            farmer.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, silk);
            helper.assertTrue(!r.harvest(farmer, level, crop, Blocks.MELON.defaultBlockState(), null),
                    "A Silk Touch melon was doubled (place and break again would dupe it)");
            farmer.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            helper.assertTrue(r.harvest(farmer, level, crop, Blocks.MELON.defaultBlockState(), null),
                    "A grown melon broken by hand did not drop again");
            helper.assertTrue(ServerRounds.grown(Blocks.NETHER_WART.defaultBlockState()
                    .setValue(net.minecraft.world.level.block.NetherWartBlock.AGE, 3))
                    && ServerRounds.grown(Blocks.MELON.defaultBlockState()), "Nether wart or melon is not a crop");

            // Scholar's: mob and block XP double.
            Zombie zombie = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
            int mobOne = zombie.getExperienceReward(level, farmer);
            BlockPos ore = helper.absolutePos(new BlockPos(3, 2, 3));
            Blocks.SCULK.defaultBlockState().spawnAfterBreak(level, ore, new ItemStack(Items.IRON_HOE), true);
            int blockOne = xpAround(level, ore);
            helper.assertTrue(r.buy(server, "scholar", name) == 1, "Scholar's Round did not start");
            helper.assertTrue(mobOne > 0 && zombie.getExperienceReward(level, farmer) == mobOne * 2,
                    "Mob XP did not double: " + mobOne + " then " + zombie.getExperienceReward(level, farmer));
            farmer.experienceLevel = 3;
            int deathXp = farmer.getExperienceReward(level, zombie);
            r.rounds.stop("scholar");
            helper.assertTrue(deathXp == farmer.getExperienceReward(level, zombie), "A player's death XP was doubled");
            r.rounds.start("scholar", name);
            Blocks.SCULK.defaultBlockState().spawnAfterBreak(level, ore, new ItemStack(Items.IRON_HOE), true);
            int blockTwo = xpAround(level, ore);
            helper.assertTrue(blockOne > 0 && blockTwo == blockOne * 2,
                    "Block XP did not double: " + blockOne + " then " + blockTwo);
            r.rounds.configure(new Rounds.Settings(before.kinds(), List.of(ServerRounds.dimension(level))));
            helper.assertTrue(ServerRounds.xpScale(level) == 1, "Scholar's doubled XP inside a dungeon");
            r.rounds.configure(before);

            // Looter (owner, 2026-11-17): +1 Looting on a player's mob kill, on top of the sword, past III; nothing else.
            var enchants = level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT);
            Holder<Enchantment> looting = enchants.getOrThrow(Enchantments.LOOTING);
            Holder<Enchantment> fortune = enchants.getOrThrow(Enchantments.FORTUNE);
            r.rounds.stop("looter");
            Zombie victim = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
            victim.setPos(Vec3.atCenterOf(helper.absolutePos(new BlockPos(2, 2, 2))));
            LootContext killed = kill(level, victim, farmer);
            // The real rare-drop condition: chance 0 with no Looting, certain with any.
            LootItemCondition rare = new LootItemRandomChanceWithEnchantedBonusCondition(0f, LevelBasedValue.constant(1f),
                    looting);
            helper.assertTrue(RoundsHooks.looting(looting, farmer, killed, 0) == 0 && !rare.test(killed),
                    "A kill looted before the round");
            helper.assertTrue(r.buy(server, "looter", name) == 1, "The looter round did not start");
            helper.assertTrue(RoundsHooks.looting(looting, farmer, killed, 0) == 1 && rare.test(killed),
                    "A player's kill with no Looting did not loot at Looting I");
            ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
            sword.enchant(looting, 3);
            farmer.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, sword);
            helper.assertTrue(RoundsHooks.looting(looting, farmer, killed,
                            EnchantmentHelper.getEnchantmentLevel(looting, farmer)) == 4,
                    "A Looting III sword did not loot at IV");
            // Level IV really works in the loot functions: the rare-drop chance keeps scaling past III.
            LootItemCondition overCap = new LootItemRandomChanceWithEnchantedBonusCondition(0f,
                    LevelBasedValue.lookup(List.of(0f, 0f, 0f), LevelBasedValue.constant(1f)), looting);
            helper.assertTrue(overCap.test(killed), "Looting IV did not reach the loot condition");
            farmer.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            LootContext chest = new LootContext.Builder(new LootParams.Builder(level)
                    .withParameter(LootContextParams.ORIGIN, victim.position())
                    .withOptionalParameter(LootContextParams.THIS_ENTITY, farmer)
                    .create(LootContextParamSets.CHEST)).create(Optional.empty());
            helper.assertTrue(RoundsHooks.looting(looting, farmer, kill(level, p, farmer), 0) == 0,
                    "A player's own drops were looted");
            helper.assertTrue(RoundsHooks.looting(looting, farmer, chest, 0) == 0, "A chest was looted");
            helper.assertTrue(RoundsHooks.looting(fortune, farmer, killed, 0) == 0, "Another enchantment was raised");
            helper.assertTrue(RoundsHooks.looting(looting, victim, killed, 0) == 0, "A mob's kill was looted");
            r.rounds.configure(new Rounds.Settings(before.kinds(), List.of(ServerRounds.dimension(level))));
            helper.assertTrue(RoundsHooks.looting(looting, farmer, killed, 0) == 0 && !rare.test(killed),
                    "The looter round reached a dungeon");
            r.rounds.configure(before);
            helper.assertTrue(r.rounds.left("looter") == 1800 && r.rounds.tick(1800).contains("looter")
                            && RoundsHooks.looting(looting, farmer, killed, 0) == 0 && !rare.test(killed),
                    "The looter round did not end on time");

            // Prospector (owner, 2026-11-18): +1 Fortune on a player's block break, on top of the tool, past III.
            BlockPos diamond = helper.absolutePos(new BlockPos(2, 2, 3));
            ItemStack pick = new ItemStack(Items.IRON_PICKAXE);
            LootContext mined = dig(level, diamond, farmer, pick);
            LootItemCondition sapling = BonusLevelTableCondition.bonusLevelFlatChance(fortune, 0f, 1f).build();
            LootItemFunction bonus = ApplyBonusCount.addUniformBonusCount(fortune, 1).build();
            helper.assertTrue(RoundsHooks.fortune(fortune, mined, 0) == 0 && !sapling.test(mined)
                    && !fortuneAdds(bonus, mined), "A break had Fortune before the round");
            helper.assertTrue(r.buy(server, "prospector", name) == 1, "The prospector round did not start");
            helper.assertTrue(RoundsHooks.fortune(fortune, mined, 0) == 1 && sapling.test(mined)
                    && fortuneAdds(bonus, mined), "A player's break with no Fortune did not mine at Fortune I");
            ItemStack rich = new ItemStack(Items.DIAMOND_PICKAXE);
            rich.enchant(fortune, 3);
            helper.assertTrue(RoundsHooks.fortune(fortune, dig(level, diamond, farmer, rich),
                    EnchantmentHelper.getItemEnchantmentLevel(fortune, rich)) == 4, "A Fortune III pick did not mine at IV");
            // Level IV really works in the loot functions: a chance table keeps reading past III.
            LootItemCondition pastIII = BonusLevelTableCondition.bonusLevelFlatChance(fortune, 0f, 0f, 0f, 0f, 1f).build();
            helper.assertTrue(pastIII.test(dig(level, diamond, farmer, rich)), "Fortune IV did not reach the loot table");
            helper.assertTrue(RoundsHooks.fortune(fortune, dig(level, diamond, null, pick), 0) == 0,
                    "A break with no player (an explosion) had Fortune");
            helper.assertTrue(RoundsHooks.fortune(fortune, dig(level, diamond, victim, pick), 0) == 0,
                    "A mob's break had Fortune");
            helper.assertTrue(RoundsHooks.fortune(fortune, killed, 0) == 0 && RoundsHooks.fortune(looting, mined, 0) == 0,
                    "A mob kill had Fortune, or another enchantment was raised");
            r.rounds.configure(new Rounds.Settings(before.kinds(), List.of(ServerRounds.dimension(level))));
            helper.assertTrue(RoundsHooks.fortune(fortune, mined, 0) == 0 && !sapling.test(mined),
                    "The prospector round reached a dungeon");
            r.rounds.configure(before);
            helper.assertTrue(r.rounds.tick(1800).contains("prospector") && RoundsHooks.fortune(fortune, mined, 0) == 0,
                    "The prospector round did not end on time");
            victim.discard();

            // A rounds.json written with the old fortuneLevel key still reads.
            java.nio.file.Path old = java.nio.file.Files.createTempDirectory("cc-rounds");
            java.nio.file.Files.writeString(old.resolve("rounds.json"),
                    "{\"dungeonDimensions\": [], \"lootingBonus\": 1, \"fortuneLevel\": 2, \"rounds\": []}");
            helper.assertTrue(ServerRounds.read(old).fortuneBonus() == 2, "The old fortuneLevel key was not read");
            // Happy Hour: the older single window still reads, and a list of windows reads as two.
            java.nio.file.Files.writeString(old.resolve("rounds.json"),
                    "{\"happyHour\": {\"fromHour\": 17, \"toHour\": 21}}");
            helper.assertTrue(ServerRounds.read(old).happyHour().windows().equals(List.of(new Rounds.Window(17, 21))),
                    "The single Happy Hour window did not read");
            java.nio.file.Files.writeString(old.resolve("rounds.json"),
                    "{\"happyHour\": {\"windows\": [{\"fromHour\": 16, \"toHour\": 20}, {\"fromHour\": 0, \"toHour\": 4}]}}");
            Rounds.HappyHour twoHours = ServerRounds.read(old).happyHour();
            helper.assertTrue(twoHours.windows().equals(List.of(new Rounds.Window(16, 20), new Rounds.Window(0, 4)))
                            && twoHours.mix().equals(Rounds.HappyHour.defaults().mix()) && twoHours.quietMinutes() == 10,
                    "Two Happy Hour windows did not read, or the shared fields lost their defaults");
            java.nio.file.Path fresh = java.nio.file.Files.createTempDirectory("cc-rounds-new");
            helper.assertTrue(ServerRounds.read(fresh).happyHour().equals(Rounds.HappyHour.defaults())
                            && ServerRounds.read(fresh).happyHour().equals(Rounds.HappyHour.defaults()),
                    "A written default rounds.json did not read back as today's single window");

            // Through the real shop: the name expands, a second buy is refused and refunded in full.
            stopAll(r);
            chartercurrency.core.Currency valor = Services.current.currencies.byId("valor").orElseThrow();
            Services.current.economy.deposit(p.getUUID(), valor, 300);
            long had = Services.current.economy.getBalance(p.getUUID(), valor);
            chartercurrency.core.ShopEntry listing = chartercurrency.core.ShopEntry.command("gametest_round_lantern",
                    java.util.Map.of(valor, 50L), "Server Rounds", true, new chartercurrency.core.ShopEntry.Details(
                            "chartercurrency round start lantern %player%", "Night Vision for everyone, 30 min.",
                            null, null, 0, 0));
            helper.assertTrue(ShopPurchase.attempt(Services.current.economy, Services.current.log, p, listing, true).ok()
                    && r.rounds.running("lantern")
                    && Services.current.economy.getBalance(p.getUUID(), valor) == had - 50,
                    "Buying Lumos through the shop did not start it and charge 50");
            helper.assertTrue(ShopPurchase.attempt(Services.current.economy, Services.current.log, p, listing, true)
                            .status() == chartercurrency.core.Shop.PurchaseStatus.COMMAND_FAILED
                            && Services.current.economy.getBalance(p.getUUID(), valor) == had - 50,
                    "A second Lumos through the shop was not refunded in full");

            // Review L4: during Happy Hour a round in its mix is refused and refunded; one not in the mix still buys,
            // and the mix round buys again once Happy Hour ends.
            r.rounds.start("happy", Rounds.SERVER);
            chartercurrency.core.ShopEntry minerListing = chartercurrency.core.ShopEntry.command("gametest_round_miner",
                    java.util.Map.of(valor, 50L), "Server Rounds", true, new chartercurrency.core.ShopEntry.Details(
                            "chartercurrency round start miner %player%", "Haste for everyone, 30 min.",
                            null, null, 0, 0));
            helper.assertTrue(ShopPurchase.attempt(Services.current.economy, Services.current.log, p, minerListing, true)
                            .status() == chartercurrency.core.Shop.PurchaseStatus.COMMAND_FAILED
                            && !r.rounds.running("miner")
                            && Services.current.economy.getBalance(p.getUUID(), valor) == had - 50,
                    "A mix round bought during Happy Hour started or was charged");
            helper.assertTrue(r.buy(server, "looter", name) == 1, "A round outside the mix did not buy during Happy Hour");
            r.rounds.stop("happy");
            helper.assertTrue(ShopPurchase.attempt(Services.current.economy, Services.current.log, p, minerListing, true).ok()
                            && r.rounds.running("miner")
                            && Services.current.economy.getBalance(p.getUUID(), valor) == had - 100,
                    "The mix round did not buy after Happy Hour ended");
            r.rounds.stop("miner");
            r.rounds.stop("looter");

            // Staff stop, and the round can be bought again.
            helper.assertTrue(r.rounds.stop("lantern") && r.buy(server, "lantern", name) == 1,
                    "A stopped round could not be bought again");
            zombie.discard();
        } finally {
            r.rounds.configure(before);
            stopAll(r);
            r.apply(server);
        }
        helper.succeed();
    }
}
