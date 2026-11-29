package foundry.gametest;

import foundry.core.NetherWardenPlan;
import foundry.core.RaceMobRules;
import foundry.mc.NetherWarden;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * The Nether Warden (2026-11-27), in one test because there is only one Warden fight on the server: the key is refused
 * outside a fortress, too low and on kingdom land, starts in a fortress, refuses a second, raises a giant named wither
 * skeleton with its four piece rig and the Soulrender, shrugs off a fall, calls race mobs, ends on a kill with scrap for
 * the fighter who hurt it and its minions gone, leaves every block as it was, and a second fight ends on the time limit
 * with nothing left behind. The boss is kept quiet (no AI, no attacks of its own) so neighbouring tests are safe.
 */
public final class NetherWardenGameTest {
    @GameTest(maxTicks = 400)
    @SuppressWarnings("removal")
    public void aKeySummonsTheWardenAndTheFightEndsCleanly(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos rel = new BlockPos(2, 1, 2);
        BlockPos spot = helper.absolutePos(rel);
        BlockState[] floor = new BlockState[9];
        for (int i = 0; i < 9; i++) floor[i] = helper.getBlockState(new BlockPos(i % 3 + 1, 1, i / 3 + 1));
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        var at = helper.absoluteVec(new Vec3(4.5, 2, 4.5));
        player.snapTo(at.x, at.y, at.z, 0f, 0f);
        var keyItem = BuiltInRegistries.ITEM.getValue(Identifier.parse(NetherWardenPlan.KEY));
        helper.assertTrue(keyItem != Items.AIR, "the Nether Warden Key is registered");
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(keyItem, 2));
        ItemStack keys = player.getMainHandItem();
        var structureBefore = NetherWarden.structureCheck;
        var landBefore = NetherWarden.landCheck;
        int minYBefore = NetherWarden.minY;
        Runnable restore = () -> {
            NetherWarden.structureCheck = structureBefore;
            NetherWarden.landCheck = landBefore;
            NetherWarden.minY = minYBefore;
            NetherWarden.quiet = false;
            NetherWarden.resetCooling();
        };
        NetherWarden.resetCooling();
        NetherWarden.quiet = true;
        try {
            NetherWarden.structureCheck = (l, p) -> null;
            helper.assertTrue(NetherWarden.trySummon(player, level, spot, keys) == NetherWardenPlan.Refusal.NOT_FORTRESS,
                    "refused outside a fortress");
            NetherWarden.structureCheck = (l, p) -> 42L;
            NetherWarden.minY = Integer.MAX_VALUE;
            helper.assertTrue(NetherWarden.trySummon(player, level, spot, keys) == NetherWardenPlan.Refusal.TOO_LOW, "refused too low");
            NetherWarden.minY = Integer.MIN_VALUE;
            helper.setBlock(new BlockPos(2, 4, 2), net.minecraft.world.level.block.Blocks.NETHER_BRICKS);
            helper.assertTrue(NetherWarden.trySummon(player, level, spot, keys) == NetherWardenPlan.Refusal.NO_ROOM,
                    "refused under a low ceiling");
            helper.setBlock(new BlockPos(2, 4, 2), net.minecraft.world.level.block.Blocks.AIR);
            NetherWarden.landCheck = (d, x1, z1, x2, z2) -> true;
            helper.assertTrue(NetherWarden.trySummon(player, level, spot, keys) == NetherWardenPlan.Refusal.KINGDOM_LAND,
                    "refused on kingdom land");
            helper.assertValueEqual(keys.getCount(), 2, "a refused summon keeps the key");
            NetherWarden.landCheck = (d, x1, z1, x2, z2) -> false;
            helper.assertTrue(NetherWarden.trySummon(player, level, spot, keys) == null, "wild fortress: it starts");
            helper.assertValueEqual(keys.getCount(), player.isCreative() ? 2 : 1, "the key is used up");
            helper.assertTrue(NetherWarden.running(), "a fight is on");
            helper.assertTrue(NetherWarden.trySummon(player, level, spot.east(3), keys) == NetherWardenPlan.Refusal.RUNNING,
                    "a second summon waits");
        } catch (RuntimeException e) {
            restore.run();
            throw e;
        }
        helper.runAfterDelay(NetherWardenPlan.START_DELAY + 5, () -> {
            Mob boss = NetherWarden.boss();
            try {
                helper.assertTrue(boss != null && boss.isAlive(), "the Warden rose after the delay");
                helper.assertValueEqual(boss.getCustomName().getString(), "Nether Warden", "name");
                helper.assertTrue(boss.getType() == net.minecraft.world.entity.EntityTypes.WITHER_SKELETON, "a wither skeleton underneath");
                helper.assertTrue(boss.getMaxHealth() == 600, "always 600 health: " + boss.getMaxHealth());
                helper.assertTrue(Math.abs(boss.getAttributeValue(Attributes.SCALE) - NetherWardenPlan.SCALE) < 1e-6, "towering");
                helper.assertTrue(Math.abs(boss.getAttributeValue(Attributes.ATTACK_KNOCKBACK) - 1.5) < 1e-6, "knockback 1.5");
                helper.assertTrue(NetherWarden.rig() != null && NetherWarden.rig().size() == 4, "antlers, ribs, banner and pauldrons");
                var blade = boss.getItemBySlot(EquipmentSlot.MAINHAND);
                helper.assertTrue(blade.getItem() == BuiltInRegistries.ITEM.getValue(Identifier.parse(NetherWardenPlan.WEAPON)),
                        "it wields the Soulrender");
                float hp = boss.getHealth();
                boss.hurtServer(level, level.damageSources().fall(), 50);
                helper.assertTrue(boss.getHealth() == hp, "falling never hurts it");
                NetherWarden.force(NetherWardenPlan.Attack.SOUL_SUMMON);
                var adds = NetherWarden.adds();
                helper.assertTrue(!adds.isEmpty(), "Soul Summon brings race mobs");
                for (Mob add : adds) {
                    helper.assertTrue(add.entityTags().contains(RaceMobRules.TAG) && add.entityTags().contains(NetherWarden.ADD_TAG),
                            "each is a race mobs of this fight");
                }
                boss.hurtServer(level, level.damageSources().playerAttack(player), 30);
                boss.hurtServer(level, level.damageSources().playerAttack(player), 5000);
                helper.assertFalse(NetherWarden.running(), "the fight ended on the kill");
                int scrap = 0;
                for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
                    var s = player.getInventory().getItem(i);
                    if (s.is(Items.NETHERITE_SCRAP)) scrap += s.getCount();
                }
                helper.assertTrue(scrap >= 1 && scrap <= 2, "the only fighter got the one set's 1 or 2 netherite scrap, got " + scrap);
                var split = NetherWarden.lastSplit();
                int lines = 0;
                for (var e : split.values()) lines += e.size();
                helper.assertTrue(split.size() <= 1 && split.keySet().stream().allMatch(id -> id.equals(player.getUUID())),
                        "only fighters in the arena who dealt damage share it");
                helper.assertTrue(lines >= 1 && lines <= 4, "one set, never more: " + lines);
                for (Mob add : adds) helper.assertTrue(add.isRemoved(), "its minions go with it");
                for (int i = 0; i < 9; i++) {
                    helper.assertTrue(helper.getBlockState(new BlockPos(i % 3 + 1, 1, i / 3 + 1)) == floor[i], "the floor is unchanged");
                }
                NetherWarden.resetCooling();
                helper.assertTrue(NetherWarden.trySummon(player, level, spot, keys) == null, "a new fight starts once it is cool");
                NetherWarden.age(NetherWardenPlan.MAX_TICKS);
            } catch (RuntimeException e) {
                restore.run();
                throw e;
            }
            helper.runAfterDelay(2, () -> {
                restore.run();
                helper.assertFalse(NetherWarden.running(), "time up: the fight is over");
                helper.assertTrue(NetherWarden.boss() == null, "and no boss is left");
                helper.succeed();
            });
        });
    }
}
