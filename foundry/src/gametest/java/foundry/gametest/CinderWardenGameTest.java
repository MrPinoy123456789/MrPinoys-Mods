package foundry.gametest;

import foundry.core.WardenPlan;
import foundry.mc.CinderWarden;
import foundry.mc.Furniture;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * The Cinder Warden (2026-11-08), in one test because there is only ever one fight on the server: the summon is
 * refused outside the Nether and on kingdom land, starts on an Ember Shrine, refuses a second, brings the boss after the
 * delay, ends on a win with loot for the fighter who hurt it, leaves every block as it was, and a second fight ends on
 * the ten minute limit with nothing left behind.
 */
public final class CinderWardenGameTest {
    @GameTest(maxTicks = 400)
    @SuppressWarnings("removal")
    public void aSummonIsRefusedOrStartsAndAFightEndsCleanly(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos rel = new BlockPos(2, 2, 2);
        var shrineBlock = Furniture.block(foundry.core.Ident.parse("kingdoms:ember_shrine"));
        helper.assertTrue(shrineBlock != null, "the Ember Shrine is registered");
        helper.setBlock(rel, shrineBlock.defaultBlockState());
        BlockPos shrine = helper.absolutePos(rel);
        BlockState[] floor = new BlockState[9];
        for (int i = 0; i < 9; i++) floor[i] = helper.getBlockState(new BlockPos(i % 3 + 1, 1, i / 3 + 1));
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        var at = helper.absoluteVec(new Vec3(4.5, 2, 4.5));
        player.snapTo(at.x, at.y, at.z, 0f, 0f);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.NETHER_STAR, 2));
        ItemStack stars = player.getMainHandItem();
        var netherBefore = CinderWarden.netherCheck;
        var landBefore = CinderWarden.landCheck;
        CinderWarden.resetCooling();
        try {
            helper.assertTrue(CinderWarden.trySummon(player, level, shrine, stars) == WardenPlan.Refusal.NOT_NETHER,
                    "refused outside the Nether");
            CinderWarden.netherCheck = l -> true;
            CinderWarden.landCheck = (d, x1, z1, x2, z2) -> true;
            helper.assertTrue(CinderWarden.trySummon(player, level, shrine, stars) == WardenPlan.Refusal.KINGDOM_LAND,
                    "refused on kingdom land");
            helper.assertValueEqual(stars.getCount(), 2, "a refused summon keeps the star");
            CinderWarden.landCheck = (d, x1, z1, x2, z2) -> false;
            helper.assertTrue(CinderWarden.trySummon(player, level, shrine, stars) == null, "wild land: it starts");
            // a gametest player is always creative, and a creative summoner keeps the star
            helper.assertValueEqual(stars.getCount(), player.isCreative() ? 2 : 1, "the star is taken from a survival player");
            helper.assertTrue(CinderWarden.running(), "a fight is on");
            helper.assertTrue(CinderWarden.trySummon(player, level, shrine.east(3), stars) == WardenPlan.Refusal.RUNNING,
                    "a second summon waits for this one");
            helper.assertValueEqual(stars.getCount(), player.isCreative() ? 2 : 1, "and keeps its star");
        } catch (RuntimeException e) {
            CinderWarden.netherCheck = netherBefore;
            CinderWarden.landCheck = landBefore;
            throw e;
        }
        helper.runAfterDelay(WardenPlan.START_DELAY + 5, () -> {
            var boss = CinderWarden.boss();
            try {
                helper.assertTrue(boss != null && boss.isAlive(), "the boss rose after the delay");
                helper.assertValueEqual(boss.getCustomName().getString(), "Cinder Warden", "name");
                // other tests' players may stand in the 20 block arena too, and each counts as a fighter
                helper.assertTrue(boss.getMaxHealth() >= WardenPlan.maxHealth(1) && boss.getMaxHealth() <= 700,
                        "health scales with fighters: " + boss.getMaxHealth());
                boss.hurtServer(level, level.damageSources().playerAttack(player), 30);
                boss.hurtServer(level, level.damageSources().playerAttack(player), 2000);
                helper.assertFalse(CinderWarden.running(), "the fight ended on the kill");
                boolean prize = false;
                for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
                    var id = BuiltInRegistries.ITEM.getKey(player.getInventory().getItem(i).getItem()).toString();
                    if (WardenPlan.LOOT.stream().anyMatch(p -> p.item().equals(id))) prize = true;
                }
                helper.assertTrue(prize, "the fighter who hurt it got a nether item");
                for (int i = 0; i < 9; i++) {
                    helper.assertTrue(helper.getBlockState(new BlockPos(i % 3 + 1, 1, i / 3 + 1)) == floor[i], "the floor is unchanged");
                }
                helper.assertTrue(helper.getBlockState(rel).is(shrineBlock), "the shrine is still there");
                // a second fight that runs out of time leaves nothing behind
                CinderWarden.resetCooling();
                helper.assertTrue(CinderWarden.trySummon(player, level, shrine, stars) == null, "a new fight starts once the shrine is cool");
                CinderWarden.age(WardenPlan.MAX_TICKS);
            } catch (RuntimeException e) {
                CinderWarden.netherCheck = netherBefore;
                CinderWarden.landCheck = landBefore;
                throw e;
            }
            helper.runAfterDelay(2, () -> {
                CinderWarden.netherCheck = netherBefore;
                CinderWarden.landCheck = landBefore;
                CinderWarden.resetCooling();
                helper.assertFalse(CinderWarden.running(), "ten minutes up: the fight is over");
                helper.assertTrue(CinderWarden.boss() == null, "and no boss is left");
                helper.succeed();
            });
        });
    }
}
