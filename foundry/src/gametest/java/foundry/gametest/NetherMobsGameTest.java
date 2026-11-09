package foundry.gametest;

import foundry.core.NetherMobRules;
import foundry.mc.FlueRayGoal;
import foundry.mc.NetherMobs;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.cubemob.MagmaCube;
import net.minecraft.world.entity.monster.cubemob.Slime;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Our nether mobs (2026-11-08): each kind is stamped once from its tag or biome, Sludgers are made under a cap and
 * poison on a hit, and the Flue Keeper's ray hurts and breaks nothing. Biomes and Incendium's structure tags are given
 * by hand here, since the test world has neither.
 */
public final class NetherMobsGameTest {
    private static <T extends Mob> T still(GameTestHelper helper, EntityType<T> type, double x, double z) {
        T mob = helper.spawn(type, new Vec3(x, 2, z));
        mob.setNoAi(true);
        return mob;
    }

    /** Zombies never break doors, even on Hard (owner, 2026-11-09): asking for it is refused, and no door goal is added. */
    @GameTest
    public void aZombieNeverBreaksDoors(GameTestHelper helper) {
        var zombie = still(helper, EntityTypes.ZOMBIE, 1.5, 1.5);
        var husk = still(helper, EntityTypes.HUSK, 3.5, 1.5);
        for (var z : java.util.List.of(zombie, husk)) {
            z.setCanBreakDoors(true);
            helper.assertFalse(z.canBreakDoors(), "a " + z.getName().getString() + " asked to break doors still cannot");
            var goals = ((foundry.mixin.MobGoals) z).foundry$goals().getAvailableGoals();
            helper.assertFalse(goals.stream().anyMatch(w -> w.getGoal() instanceof net.minecraft.world.entity.ai.goal.BreakDoorGoal),
                    "and has no door breaking goal");
        }
        helper.succeed();
    }

    @GameTest
    public void aPipelineBlazeBecomesAFlueKeeperOnce(GameTestHelper helper) {
        var blaze = still(helper, EntityTypes.BLAZE, 1.5, 1.5);
        blaze.addTag("in.sentry");
        helper.assertTrue(NetherMobs.examine(blaze, null, false), "the pipeline blaze is stamped");
        helper.assertValueEqual(blaze.getCustomName().getString(), "Flue Keeper", "name");
        helper.assertTrue(blaze.getAttributeValue(Attributes.SCALE) == 1.5, "it is half again as big");
        helper.assertTrue(blaze.getMaxHealth() == 40 && blaze.getHealth() == 40, "40 health");
        helper.assertTrue(blaze.getItemBySlot(EquipmentSlot.MAINHAND).is(Items.TOTEM_OF_UNDYING), "it holds a totem for a second life");
        helper.assertTrue(blaze.entityTags().contains(NetherMobRules.STAMPED) && blaze.entityTags().contains(NetherMobRules.FLUE_KEEPER),
                "it is tagged");
        var goals = ((foundry.mixin.MobGoals) blaze).foundry$goals().getAvailableGoals();
        helper.assertTrue(goals.stream().anyMatch(w -> w.getGoal() instanceof FlueRayGoal), "it has its ray");
        helper.assertFalse(NetherMobs.examine(blaze, null, false), "a second look changes nothing");
        helper.succeed();
    }

    @GameTest
    public void aDuneBlazeBecomesASandsparkButAFortressBlazeDoesNot(GameTestHelper helper) {
        var spark = still(helper, EntityTypes.BLAZE, 1.5, 1.5);
        var keep = still(helper, EntityTypes.BLAZE, 3.5, 1.5);
        helper.assertTrue(NetherMobs.examine(spark, NetherMobRules.INFERNAL_DUNES, false), "a dune blaze is stamped");
        helper.assertTrue(spark.getAttributeValue(Attributes.SCALE) == 0.7 && spark.getAttributeValue(Attributes.FOLLOW_RANGE) == 16,
                "small, with a short reach");
        helper.assertValueEqual(spark.getCustomName().getString(), "Sandspark", "name");
        helper.assertFalse(NetherMobs.examine(keep, NetherMobRules.INFERNAL_DUNES, true), "a fortress blaze is left alone");
        helper.assertTrue(keep.getCustomName() == null, "and keeps no name");
        helper.succeed();
    }

    /** Under the cap a heap magma cube becomes a Sludger at the end of the tick; at the cap it stays a magma cube. */
    @GameTest(maxTicks = 40)
    public void aHeapMagmaCubeBecomesASludgerUnderTheCap(GameTestHelper helper) {
        MagmaCube capped = still(helper, EntityTypes.MAGMA_CUBE, 1.5, 1.5);
        int before = NetherMobs.sludgerCap;
        try {
            NetherMobs.sludgerCap = 0;
            helper.assertFalse(NetherMobs.examine(capped, NetherMobRules.TOXIC_HEAP, false), "at the cap nothing changes");
        } finally {
            NetherMobs.sludgerCap = before;
        }
        MagmaCube cube = still(helper, EntityTypes.MAGMA_CUBE, 4.5, 4.5);
        cube.setSize(2, true);
        helper.assertTrue(NetherMobs.examine(cube, NetherMobRules.TOXIC_HEAP, false), "under the cap it is queued");
        helper.runAfterDelay(2, () -> {
            helper.assertTrue(cube.isRemoved(), "the magma cube is gone");
            helper.assertFalse(capped.isRemoved(), "the capped one is still a magma cube");
            var box = new AABB(helper.absoluteVec(new Vec3(2.5, 1, 2.5)), helper.absoluteVec(new Vec3(6.5, 5, 6.5)));
            var slimes = helper.getLevel().getEntitiesOfClass(Slime.class, box, s -> s.entityTags().contains(NetherMobRules.SLUDGER));
            helper.assertValueEqual(slimes.size(), 1, "one Sludger stands where it was");
            helper.assertValueEqual(slimes.get(0).getSize(), 2, "the same size");
            helper.assertValueEqual(slimes.get(0).getCustomName().getString(), "Sludger", "name");
            slimes.forEach(s -> s.discard());
            helper.succeed();
        });
    }

    @GameTest
    public void aSludgerHitPoisons(GameTestHelper helper) {
        Slime slime = still(helper, EntityTypes.SLIME, 1.5, 3.5);
        helper.assertTrue(NetherMobs.examine(slime, NetherMobRules.TOXIC_HEAP, false), "a heap slime is a Sludger");
        // a living victim (a gametest player is always creative and cannot be hurt)
        var victim = still(helper, EntityTypes.VINDICATOR, 1.5, 1.5);
        helper.assertTrue(victim.hurtServer(helper.getLevel(), helper.getLevel().damageSources().mobAttack(slime), 1), "the hit lands");
        helper.assertTrue(victim.hasEffect(MobEffects.POISON), "its hit poisons");
        var plain = still(helper, EntityTypes.SLIME, 3.5, 3.5);
        var other = still(helper, EntityTypes.VINDICATOR, 3.5, 1.5);
        other.hurtServer(helper.getLevel(), helper.getLevel().damageSources().mobAttack(plain), 1);
        helper.assertFalse(other.hasEffect(MobEffects.POISON), "a plain slime's does not");
        helper.succeed();
    }

    @GameTest
    public void aFlueRayHurtsAndBreaksNothing(GameTestHelper helper) {
        var blaze = still(helper, EntityTypes.BLAZE, 1.5, 1.5);
        var target = still(helper, EntityTypes.VINDICATOR, 1.5, 5.5);
        var floor = helper.getBlockState(new net.minecraft.core.BlockPos(1, 1, 5));
        float before = target.getHealth();
        helper.assertTrue(FlueRayGoal.fire(blaze, target), "the ray lands");
        helper.assertTrue(target.getHealth() <= before - NetherMobRules.RAY_DAMAGE + 0.1f, "for its damage");
        helper.assertTrue(target.getRemainingFireTicks() <= 0, "it sets nothing alight");
        helper.assertTrue(helper.getBlockState(new net.minecraft.core.BlockPos(1, 1, 5)) == floor, "the ground under the player is unchanged");
        helper.succeed();
    }

    @GameTest
    public void sanctumAndCastleMobsGetTheirNamesAndGear(GameTestHelper helper) {
        var keeper = still(helper, EntityTypes.PILLAGER, 1.5, 1.5);
        keeper.addTag("in.sanctum_guardian");
        helper.assertTrue(NetherMobs.examine(keeper, null, false), "the sanctum guardian is stamped");
        helper.assertValueEqual(keeper.getCustomName().getString(), "Vault Keeper", "name");
        helper.assertTrue(keeper.hasEffect(MobEffects.FIRE_RESISTANCE), "it does not burn");
        var smith = still(helper, EntityTypes.PIGLIN_BRUTE, 4.5, 1.5);
        smith.addTag("blacksmith");
        helper.assertTrue(NetherMobs.examine(smith, null, false), "the castle smith is stamped");
        helper.assertTrue(smith.getMaxHealth() == 50 && smith.getItemBySlot(EquipmentSlot.CHEST).is(Items.NETHERITE_CHESTPLATE),
                "50 health and its armour");
        var hand = still(helper, EntityTypes.BOGGED, 1.5, 4.5);
        hand.addTag("in.reactor_worker");
        helper.assertTrue(NetherMobs.examine(hand, null, false), "a reactor worker is stamped");
        helper.assertTrue(hand.getItemBySlot(EquipmentSlot.MAINHAND).is(Items.COPPER_SWORD), "with its copper sword");
        var untagged = still(helper, EntityTypes.PILLAGER, 4.5, 4.5);
        helper.assertFalse(NetherMobs.examine(untagged, null, false), "a pillager with no sanctum tag is left alone");
        helper.succeed();
    }
}
