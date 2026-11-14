package foundry.gametest;

import foundry.mc.Farming;
import foundry.mc.RaceTraitsRuntime;
import foundry.mc.Scythe;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * The Shel'dorian (2026-11-10): a farming race with no kingdom. Their traits (the Fae's wing dash, 0.85 size, Harvest
 * sense), the five farming passives, and the Harvest Scythe's farm use and sweep.
 */
public final class SheldorianGameTest {
    private static ServerPlayer player(GameTestHelper helper, String race) {
        var p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        var at = helper.absoluteVec(new Vec3(1.5, 2, 1.5));
        p.snapTo(at.x, at.y, at.z, 0f, 0f);
        RaceTraitsRuntime.assignNode(p, race);
        if (race != null) TestPerms.grant(p, race);
        return p;
    }

    private static ItemStack scythe(int tier) {
        return new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse("kingdoms:sheldorian_scythe_" + tier)));
    }

    private static BlockState wheat(int age) {
        return ((CropBlock) Blocks.WHEAT).getStateForAge(age);
    }

    /** Planted wheat on farmland, a 3 by 3 from (1, 2, 1) to (3, 2, 3), at this age. */
    private static void field(GameTestHelper helper, int age) {
        for (int x = 1; x <= 3; x++) {
            for (int z = 1; z <= 3; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.FARMLAND);
                helper.setBlock(new BlockPos(x, 2, z), wheat(age));
            }
        }
    }

    /** The Shel'dorian never take fall damage (owner, 2026-11-12): the fall damage multiplier is cut to 0; a Goblin's is untouched. */
    @GameTest(maxTicks = 20)
    public void theShelDorianNeverTakeFallDamage(GameTestHelper helper) {
        var shel = player(helper, "race:shel_dorian");
        var goblin = player(helper, "race:goblin");
        helper.assertValueEqual(foundry.mc.RaceTraitsRuntime.landing(shel, 1.0f), 0.0f, "the Shel'dorian's fall damage multiplier");
        helper.assertTrue(foundry.mc.RaceTraitsRuntime.landing(goblin, 1.0f) > 0.9f, "a Goblin lost their fall damage");
        helper.succeed();
    }

    private static int wheatOnGround(GameTestHelper helper, net.minecraft.world.item.Item item) {
        return helper.getLevel().getEntitiesOfClass(ItemEntity.class, helper.getBounds(), e -> e.getItem().is(item))
                .stream().mapToInt(e -> e.getItem().getCount()).sum();
    }

    @GameTest(maxTicks = 20)
    public void theirTraitsAreTheFaesFlightSmallerWithFarming(GameTestHelper helper) {
        var p = player(helper, "race:shel_dorian");
        var t = RaceTraitsRuntime.of(p.getUUID());
        helper.assertTrue(t.dash() != null && t.dash().charges() == 3, "no wing dash of 3 charges");
        helper.assertTrue(Math.abs(t.scale() - 0.85) < 1e-6, "not 0.85 tall: " + t.scale());
        helper.assertTrue(t.fallDamage() == 1.0 && t.jumpDrift() == 0.15, "the Shel'dorian take fall damage: " + t.fallDamage());
        helper.assertTrue(t.sense() != null && t.sense().name().equals("Harvest sense"), "no Harvest sense");
        helper.assertTrue(t.farming() != null && t.farming().growRadius() == 6, "no farming passives");
        helper.assertTrue(RaceTraitsRuntime.of(player(helper, "race:goblin").getUUID()).farming() == null, "a Goblin farms like them");
        helper.succeed();
    }

    /** Green Thumb grows a crop one stage; a ripe crop, or a block that is not a crop, is left. */
    @GameTest(maxTicks = 20)
    public void greenThumbGrowsACropAStage(GameTestHelper helper) {
        var pos = new BlockPos(2, 2, 2);
        helper.setBlock(pos.below(), Blocks.FARMLAND);
        helper.setBlock(pos, wheat(3));
        var level = helper.getLevel();
        helper.assertTrue(Farming.grow(level, helper.absolutePos(pos)), "the wheat did not grow");
        helper.assertValueEqual(helper.getBlockState(pos).getValue(CropBlock.AGE), 4, "the wheat's age");
        helper.setBlock(pos, wheat(7));
        helper.assertFalse(Farming.grow(level, helper.absolutePos(pos)), "ripe wheat grew");
        helper.setBlock(pos, Blocks.OAK_SAPLING);
        helper.assertFalse(Farming.grow(level, helper.absolutePos(pos)), "a sapling grew");
        helper.setBlock(pos, wheat(0));
        // A pulse picks a height from 5 at random, so one pulse can miss the crop (about 3 in 100). Pulse until one lands.
        BlockPos grew = null;
        for (int pulse = 0; pulse < 20 && grew == null; pulse++) grew = Farming.greenThumb(level, helper.absolutePos(pos), 0, level.getRandom());
        helper.assertTrue(grew != null && helper.getBlockState(pos).getValue(CropBlock.AGE) == 1, "a pulse at the crop did not grow it");
        helper.succeed();
    }

    /** Harvest Hands: about a quarter of ripe crops broken by hand give one more; never with Fortune, never another race. */
    @GameTest(maxTicks = 20)
    public void harvestHandsGivesOneMoreSometimes(GameTestHelper helper) {
        var p = player(helper, "race:shel_dorian");
        var level = helper.getLevel();
        var at = helper.absolutePos(new BlockPos(2, 2, 2));
        int got = 0;
        for (int i = 0; i < 400; i++) if (Farming.harvestBonus(level, p, at, wheat(7), ItemStack.EMPTY)) got++;
        helper.assertTrue(got > 60 && got < 140, "a quarter of 400, got " + got);
        helper.assertFalse(Farming.harvestBonus(level, p, at, wheat(6), ItemStack.EMPTY), "an unripe crop gave more");
        var hoe = new ItemStack(Items.IRON_HOE);
        RaceArmsGameTest.enchant(helper, hoe, Enchantments.FORTUNE, 3);
        for (int i = 0; i < 50; i++) helper.assertFalse(Farming.harvestBonus(level, p, at, wheat(7), hoe), "it stacked with Fortune");
        var human = player(helper, "race:aurelia");
        for (int i = 0; i < 50; i++) helper.assertFalse(Farming.harvestBonus(level, human, at, wheat(7), ItemStack.EMPTY), "a Human got it");
        helper.killAllEntitiesOfClass(ItemEntity.class);
        helper.succeed();
    }

    /** Herder: two cows they breed wait 2.5 minutes, not 5, and the calf grows up a quarter sooner. */
    @GameTest(maxTicks = 20)
    public void herderBreedsSooner(GameTestHelper helper) {
        var p = player(helper, "race:shel_dorian");
        var level = helper.getLevel();
        var a = (Animal) helper.spawn(EntityTypes.COW, new BlockPos(1, 2, 3));
        var b = (Animal) helper.spawn(EntityTypes.COW, new BlockPos(3, 2, 3));
        a.setNoAi(true);
        b.setNoAi(true);
        a.setInLove(p);
        b.setInLove(p);
        a.spawnChildFromBreeding(level, b);
        helper.assertValueEqual(a.getAge(), 3000, "a parent's wait");
        helper.assertValueEqual(b.getAge(), 3000, "the other parent's wait");
        var calf = level.getEntitiesOfClass(net.minecraft.world.entity.animal.cow.Cow.class, helper.getBounds(), c -> c.getAge() < 0);
        helper.assertTrue(calf.size() == 1 && calf.get(0).getAge() == -18000, "the calf grows up in 18000 ticks, got "
                + calf.stream().map(c -> c.getAge()).toList());
        helper.succeed();
    }

    /** Hearty: bread fills a quarter more saturation for them than for anyone else. */
    @GameTest(maxTicks = 20)
    public void heartyCropFoodFillsMore(GameTestHelper helper) {
        float[] got = new float[2];
        String[] races = {"race:shel_dorian", "race:aurelia"};
        for (int i = 0; i < 2; i++) {
            var p = player(helper, races[i]);
            p.getFoodData().setFoodLevel(4);
            p.getFoodData().setSaturation(0);
            var bread = new ItemStack(Items.BREAD);
            bread.finishUsingItem(helper.getLevel(), p);
            got[i] = p.getFoodData().getSaturationLevel();
        }
        helper.assertTrue(Math.abs(got[0] - got[1] * 1.25f) < 0.01f, "Hearty bread: " + got[0] + " against " + got[1]);
        helper.succeed();
    }

    /** The scythe harvests and replants every ripe crop in a 3 by 3, leaves unripe ones, and never wears. */
    @GameTest(maxTicks = 20)
    public void theScytheHarvestsAndReplants(GameTestHelper helper) {
        field(helper, 7);
        helper.setBlock(new BlockPos(3, 2, 3), wheat(4));
        var p = player(helper, "race:shel_dorian");
        p.setItemInHand(InteractionHand.MAIN_HAND, scythe(1));
        int done = Scythe.use(helper.getLevel(), p, helper.absolutePos(new BlockPos(2, 2, 2)), Scythe.reach(p.getMainHandItem()));
        helper.assertValueEqual(done, 8, "ripe crops harvested");
        for (int x = 1; x <= 3; x++) {
            for (int z = 1; z <= 3; z++) {
                var s = helper.getBlockState(new BlockPos(x, 2, z));
                int want = x == 3 && z == 3 ? 4 : 0;
                helper.assertTrue(s.is(Blocks.WHEAT) && s.getValue(CropBlock.AGE) == want, "at " + x + "," + z + ": " + s);
            }
        }
        helper.assertValueEqual(p.getMainHandItem().getDamageValue(), 0, "durability used");
        helper.assertTrue(wheatOnGround(helper, Items.WHEAT) >= 8, "the wheat did not drop");
        helper.killAllEntitiesOfClass(ItemEntity.class);
        helper.succeed();
    }

    /** At tier III the scythe tills a 5 by 5 of dirt and grass. */
    @GameTest(maxTicks = 20)
    public void theScytheTillsASquare(GameTestHelper helper) {
        for (int x = 0; x <= 4; x++) for (int z = 0; z <= 4; z++) helper.setBlock(new BlockPos(x, 1, z), x % 2 == 0 ? Blocks.DIRT : Blocks.GRASS_BLOCK);
        var p = player(helper, "race:shel_dorian");
        p.setItemInHand(InteractionHand.MAIN_HAND, scythe(3));
        int done = Scythe.use(helper.getLevel(), p, helper.absolutePos(new BlockPos(2, 1, 2)), Scythe.reach(p.getMainHandItem()));
        helper.assertValueEqual(done, 25, "blocks tilled");
        helper.assertValueEqual(p.getMainHandItem().getDamageValue(), 0, "durability used tilling");
        helper.assertTrue(helper.getBlockState(new BlockPos(0, 1, 0)).is(Blocks.FARMLAND), "a corner was not tilled");
        helper.succeed();
    }

    /** The scythe is a sword to the game, so it sweeps and takes Sweeping Edge; it is the race's own. */
    @GameTest(maxTicks = 20)
    public void theScytheSweepsLikeASword(GameTestHelper helper) {
        for (int t = 1; t <= 3; t++) {
            var s = scythe(t);
            helper.assertTrue(s.is(ItemTags.SWORDS), "tier " + t + " is not in the swords tag");
            helper.assertTrue(RaceArmsGameTest.takes(helper, s, Enchantments.SWEEPING_EDGE), "tier " + t + " takes no Sweeping Edge");
            helper.assertValueEqual(Scythe.reach(s), t == 3 ? 2 : 1, "tier " + t + "'s reach");
        }
        helper.assertValueEqual(Scythe.reach(new ItemStack(Items.IRON_HOE)), -1, "a plain hoe is a scythe");
        helper.succeed();
    }
}
