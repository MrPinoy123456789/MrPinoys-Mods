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
 * outside the Nether, under a low ceiling and on kingdom land, starts anywhere else in the Nether, raises a giant named wither
 * skeleton with its four piece rig and the Soulrender, shrugs off a fall, calls race mobs, ends on a kill with the big haul for
 * the fighter who hurt it and its minions gone, leaves every block as it was, and a second fight ends on the time limit
 * with nothing left behind. The boss is kept quiet (no AI, no attacks of its own) so neighbouring tests are safe.
 */
public final class NetherWardenGameTest {
    @GameTest(maxTicks = 500)
    @SuppressWarnings("removal")
    public void aKeySummonsTheWardenAndTheFightEndsCleanly(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos rel = new BlockPos(2, 1, 2);
        BlockPos spot = helper.absolutePos(rel);
        // the key is used on solid ground: a netherrack block, set before the floor is read so it counts as unchanged
        helper.setBlock(rel, net.minecraft.world.level.block.Blocks.NETHERRACK);
        helper.setBlock(rel.east(3), net.minecraft.world.level.block.Blocks.NETHERRACK);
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
        var netherBefore = NetherWarden.netherCheck;
        var landBefore = NetherWarden.landCheck;
        Runnable restore = () -> {
            NetherWarden.netherCheck = netherBefore;
            NetherWarden.landCheck = landBefore;
            NetherWarden.quiet = false;
        };
        NetherWarden.quiet = true;
        try {
            NetherWarden.netherCheck = l -> false;
            helper.assertTrue(NetherWarden.trySummon(player, level, spot, keys) == NetherWardenPlan.Refusal.NOT_NETHER,
                    "refused outside the Nether");
            // anywhere in the Nether: no fortress, no height rule (gametest floors sit far below y 50)
            NetherWarden.netherCheck = l -> true;
            helper.setBlock(new BlockPos(2, 4, 2), net.minecraft.world.level.block.Blocks.NETHER_BRICKS);
            helper.assertTrue(NetherWarden.trySummon(player, level, spot, keys) == NetherWardenPlan.Refusal.NO_ROOM,
                    "refused under a low ceiling");
            helper.setBlock(new BlockPos(2, 4, 2), net.minecraft.world.level.block.Blocks.AIR);
            helper.setBlock(new BlockPos(2, 2, 2), net.minecraft.world.level.block.Blocks.LAVA);
            helper.assertTrue(NetherWarden.trySummon(player, level, spot, keys) == NetherWardenPlan.Refusal.NO_ROOM,
                    "refused standing in lava");
            helper.setBlock(new BlockPos(2, 2, 2), net.minecraft.world.level.block.Blocks.AIR);
            helper.assertTrue(NetherWarden.trySummon(player, level, spot.above(), keys) == NetherWardenPlan.Refusal.NO_ROOM,
                    "refused on air, not solid ground");
            NetherWarden.landCheck = (d, x1, z1, x2, z2) -> true;
            var onLand = NetherWarden.trySummon(player, level, spot, keys);
            helper.assertTrue(onLand == NetherWardenPlan.Refusal.KINGDOM_LAND, "refused on kingdom land, got " + onLand
                    + " (ground " + level.getBlockState(spot) + ")");
            helper.assertValueEqual(keys.getCount(), 2, "a refused summon keeps the key");
            NetherWarden.landCheck = (d, x1, z1, x2, z2) -> false;
            helper.assertTrue(NetherWarden.trySummon(player, level, spot, keys) == null, "open ground in the Nether: it starts");
            helper.assertValueEqual(keys.getCount(), player.isCreative() ? 2 : 1, "the key is used up");
            helper.assertTrue(NetherWarden.running(), "a fight is on");
            helper.assertValueEqual(NetherWarden.fights(), 1, "one fight on");
        } catch (RuntimeException e) {
            restore.run();
            throw e;
        }
        helper.runAfterDelay(NetherWardenPlan.START_DELAY + 5, () -> {
            Mob boss = NetherWarden.boss();
            final java.util.List<Mob> adds = new java.util.ArrayList<>();
            try {
                helper.assertTrue(boss != null && boss.isAlive(), "the Warden rose after the delay");
                helper.assertValueEqual(boss.getCustomName().getString(), "Nether Warden", "name");
                helper.assertTrue(boss.getType() == net.minecraft.world.entity.EntityTypes.WITHER_SKELETON, "a wither skeleton underneath");
                helper.assertTrue(boss.getMaxHealth() == 1024, "1,024 health (the game's cap): " + boss.getMaxHealth());
                helper.assertTrue(boss.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE) >= 1, "no knockback");
                helper.assertTrue(Math.abs(boss.getAttributeValue(Attributes.SCALE) - NetherWardenPlan.SCALE) < 1e-6, "towering");
                helper.assertTrue(Math.abs(boss.getAttributeValue(Attributes.ATTACK_KNOCKBACK) - 1.5) < 1e-6, "knockback 1.5");
                helper.assertTrue(NetherWarden.rig() != null && NetherWarden.rig().size() == 4, "antlers, ribs, banner and pauldrons");
                var blade = boss.getItemBySlot(EquipmentSlot.MAINHAND);
                helper.assertTrue(blade.getItem() == BuiltInRegistries.ITEM.getValue(Identifier.parse(NetherWardenPlan.WEAPON)),
                        "it wields the Soulrender");
                float hp = boss.getHealth();
                boss.hurtServer(level, level.damageSources().magic(), 15);
                helper.assertTrue(Math.abs(hp - boss.getHealth() - 15 * NetherWardenPlan.damageScale()) < 0.01,
                        "a hit (magic, so armour does not count) is scaled to last as long as 1,500 health: " + (hp - boss.getHealth()));
                boss.setHealth(hp);
                boss.hurtServer(level, level.damageSources().fall(), 50);
                helper.assertTrue(boss.getHealth() == hp, "falling never hurts it");
                NetherWarden.force(NetherWardenPlan.Attack.SOUL_SUMMON);
                adds.addAll(NetherWarden.adds());
                helper.assertTrue(!adds.isEmpty(), "Soul Summon brings race mobs");
                for (Mob add : adds) {
                    helper.assertTrue(add.entityTags().contains(RaceMobRules.TAG) && add.entityTags().contains(NetherWarden.ADD_TAG),
                            "each is a race mob of this fight");
                }
                // phase 2: down to 60 percent, the shield goes up on the next tick
                boss.setHealth(1024 * 0.6f);
            } catch (RuntimeException e) {
                restore.run();
                throw e;
            }
            helper.runAfterDelay(2, () -> {
                try {
                    helper.assertTrue(NetherWarden.shielded(), "at two thirds the soul shield goes up");
                    for (Mob add : adds) helper.assertFalse(add.isRemoved(), "minions are kept, not swept up as strays");
                    var anchors = NetherWarden.anchors();
                    helper.assertValueEqual(anchors.size(), NetherWardenPlan.ANCHORS, "four Soul Anchors");
                    for (Mob anchor : anchors) {
                        helper.assertValueEqual(anchor.getCustomName().getString(), NetherWarden.ANCHOR_NAME, "anchor name");
                        helper.assertTrue(anchor.entityTags().contains(NetherWarden.ADD_TAG), "anchors are tagged for cleanup");
                        helper.assertTrue(anchor.getMaxHealth() == NetherWardenPlan.ANCHOR_HEALTH, "anchors have 60 health");
                        var under = anchor.blockPosition().below();
                        helper.assertTrue(level.getBlockState(under).isFaceSturdy(level, under, net.minecraft.core.Direction.UP),
                                "each anchor stands on solid ground, never over lava or in a wall");
                        float ah = anchor.getHealth();
                        anchor.hurtServer(level, level.damageSources().inWall(), 10);
                        anchor.hurtServer(level, level.damageSources().fall(), 10);
                        helper.assertTrue(anchor.getHealth() == ah, "walls and falls never break an anchor");
                    }
                    float before = boss.getHealth();
                    boss.hurtServer(level, level.damageSources().playerAttack(player), 200);
                    helper.assertTrue(boss.getHealth() == before, "the shield blocks every hit");
                    // the anchors' first pulse: 30 s with all four standing heals 20 percent
                    NetherWarden.pulseNow();
                } catch (RuntimeException e) {
                    restore.run();
                    throw e;
                }
                helper.runAfterDelay(2, () -> {
                    try {
                        helper.assertTrue(boss.getHealth() >= 1024 * 0.8f - 1, "anchors left alone heal it 5 percent each: " + boss.getHealth());
                        var anchors = NetherWarden.anchors();
                        for (int i = 0; i < anchors.size() - 1; i++) {
                            anchors.get(i).hurtServer(level, level.damageSources().playerAttack(player), 1000);
                        }
                    } catch (RuntimeException e) {
                        restore.run();
                        throw e;
                    }
                    helper.runAfterDelay(1, () -> {
                        try {
                            helper.assertTrue(NetherWarden.shielded(), "one anchor left: still shielded");
                            float held = boss.getHealth();
                            boss.hurtServer(level, level.damageSources().playerAttack(player), 100);
                            helper.assertTrue(boss.getHealth() == held, "still blocks every hit");
                            for (Mob anchor : NetherWarden.anchors()) anchor.hurtServer(level, level.damageSources().playerAttack(player), 1000);
                        } catch (RuntimeException e) {
                            restore.run();
                            throw e;
                        }
                        helper.runAfterDelay(2, () -> {
                            try {
                                helper.assertFalse(NetherWarden.shielded(), "all four broken: the shield drops");
                                float open = boss.getHealth();
                                boss.hurtServer(level, level.damageSources().playerAttack(player), 30);
                                helper.assertTrue(boss.getHealth() < open, "and it can be hurt again");
                                boss.hurtServer(level, level.damageSources().playerAttack(player), 5000);
                                helper.assertFalse(NetherWarden.running(), "the fight ended on the kill");
                                var ember = BuiltInRegistries.ITEM.getValue(Identifier.parse(NetherWardenPlan.ANCIENT_EMBER));
                                var shard = BuiltInRegistries.ITEM.getValue(Identifier.parse(NetherWardenPlan.SOUL_SHARD));
                                var inv = player.getInventory();
                                helper.assertTrue(inv.countItem(Items.NETHERITE_INGOT) == 2 && inv.countItem(ember) == 1 && inv.countItem(shard) == 2,
                                        "the only fighter got the whole big haul: 2 ingots, 1 Ember, 2 Shards, got "
                                                + inv.countItem(Items.NETHERITE_INGOT) + " " + inv.countItem(ember) + " " + inv.countItem(shard));
                                int pieces = 0;
                                for (int i = 0; i < inv.getContainerSize(); i++) {
                                    var st = inv.getItem(i);
                                    if (!(st.is(Items.NETHERITE_HELMET) || st.is(Items.NETHERITE_CHESTPLATE) || st.is(Items.NETHERITE_LEGGINGS)
                                            || st.is(Items.NETHERITE_BOOTS))) continue;
                                    pieces++;
                                    helper.assertTrue(st.get(net.minecraft.core.component.DataComponents.TRIM) != null, "the armour piece is trimmed");
                                    var ench = st.getEnchantments();
                                    helper.assertTrue(!ench.isEmpty(), "and enchanted");
                                    for (var e : ench.keySet()) {
                                        helper.assertFalse(e.is(net.minecraft.tags.EnchantmentTags.CURSE), "never a curse: " + e);
                                        helper.assertFalse(e.is(net.minecraft.tags.EnchantmentTags.TREASURE), "never a treasure enchant: " + e);
                                    }
                                }
                                helper.assertValueEqual(pieces, 1, "one netherite armour piece");
                                helper.assertValueEqual(inv.countItem(Items.ENCHANTED_GOLDEN_APPLE), 1, "an enchanted golden apple");
                                int gapples = inv.countItem(Items.GOLDEN_APPLE);
                                helper.assertTrue(gapples >= 1 && gapples <= 8, "1 to 8 golden apples, got " + gapples);
                                helper.assertTrue(NetherWarden.lastCoin().getOrDefault(player.getUUID(), 0) == NetherWardenPlan.COIN
                                        && NetherWarden.lastCoin().size() == 1, "and all 500 Sovereigns: " + NetherWarden.lastCoin());
                                // no Charter Currency on the test server: the payment fails, is logged, and is never claimed
                                helper.assertTrue(NetherWarden.lastPaid().isEmpty(), "unpaid coin is never claimed: " + NetherWarden.lastPaid());
                                var split = NetherWarden.lastSplit();
                                int lines = 0;
                                for (var e : split.values()) lines += e.size();
                                helper.assertTrue(split.size() <= 1 && split.keySet().stream().allMatch(id -> id.equals(player.getUUID())),
                                        "only fighters in the arena who dealt damage share it");
                                helper.assertTrue(lines >= 6 && lines <= 7, "one set, never more (6 lines, 7 with the Trophy): " + lines);
                                for (Mob add : adds) helper.assertTrue(add.isRemoved(), "its minions go with it");
                                helper.assertTrue(NetherWarden.anchors().isEmpty(), "no anchor is left");
                                var box = new net.minecraft.world.phys.AABB(spot).inflate(8);
                                for (var item : level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, box)) {
                                    var it = item.getItem();
                                    helper.assertFalse(it.is(Items.BONE) || it.is(Items.COAL) || it.is(Items.WITHER_SKELETON_SKULL),
                                            "the boss drops no vanilla loot: " + it);
                                }
                                for (int i = 0; i < 9; i++) {
                                    helper.assertTrue(helper.getBlockState(new BlockPos(i % 3 + 1, 1, i / 3 + 1)) == floor[i],
                                            "no block changed");
                                }
                                // no limit and no cooldown, like a wither: two more start at once, side by side
                                helper.assertTrue(NetherWarden.trySummon(player, level, spot, keys) == null, "a new fight starts at once");
                                helper.assertTrue(NetherWarden.trySummon(player, level, spot.east(3), keys) == null, "and another beside it");
                                helper.assertValueEqual(NetherWarden.fights(), 2, "two fights on at once");
                                NetherWarden.age(NetherWardenPlan.MAX_TICKS);
                            } catch (RuntimeException e) {
                                restore.run();
                                throw e;
                            }
                            helper.runAfterDelay(2, () -> {
                                restore.run();
                                helper.assertFalse(NetherWarden.running(), "time up: both fights are over");
                                helper.assertTrue(NetherWarden.boss() == null, "and no boss is left");
                                helper.succeed();
                            });
                        });
                    });
                });
            });
        });
    }
}
