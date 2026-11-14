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

    @GameTest(maxTicks = 200)
    public void roundsRunSideBySideSkipDungeonsAndDoTheirWork(GameTestHelper helper) {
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
            Blocks.SCULK.defaultBlockState().spawnAfterBreak(level, ore, new ItemStack(Items.IRON_HOE), true);
            int blockTwo = xpAround(level, ore);
            helper.assertTrue(blockOne > 0 && blockTwo == blockOne * 2,
                    "Block XP did not double: " + blockOne + " then " + blockTwo);
            r.rounds.configure(new Rounds.Settings(before.kinds(), List.of(ServerRounds.dimension(level))));
            helper.assertTrue(ServerRounds.xpScale(level) == 1, "Scholar's doubled XP inside a dungeon");
            r.rounds.configure(before);

            // Staff stop, and the round can be bought again.
            helper.assertTrue(r.rounds.stop("miner") && r.buy(server, "miner", name) == 1,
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
