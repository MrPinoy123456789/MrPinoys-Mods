package foundry.gametest;

import foundry.core.RaceMobRules;
import foundry.mc.RaceMobs;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Race mobs (2026-11-27): every kind spawns with its name and looks; a Skeletal Dwarf never drops its beard; winged
 * kinds and the witch's hat get displays that go with the mob; traits are set; and the wild swap only takes mobs the world
 * spawned on its own, off kingdom land.
 */
public final class RaceMobsGameTest {
    @GameTest(maxTicks = 60)
    @SuppressWarnings("removal")
    public void everyKindSpawnsWithItsLooks(GameTestHelper helper) {
        var level = helper.getLevel();
        Vec3 at = helper.absoluteVec(new Vec3(2.5, 2, 2.5));
        java.util.List<Mob> made = new java.util.ArrayList<>();
        for (var kind : RaceMobRules.KINDS) {
            Mob mob = RaceMobs.spawn(level, kind, at.x, at.y, at.z);
            helper.assertTrue(mob != null, kind.id() + " spawns");
            mob.setNoAi(true);
            made.add(mob);
            helper.assertValueEqual(mob.getCustomName().getString(), kind.name(), "name");
            helper.assertTrue(RaceMobs.kindOf(mob) == kind, kind.id() + " knows its kind");
            if (kind.head() != null && !(mob instanceof net.minecraft.world.entity.monster.Witch)) {
                var look = BuiltInRegistries.ITEM.getValue(Identifier.parse(kind.head()));
                helper.assertTrue(mob.getItemBySlot(EquipmentSlot.HEAD).getItem() == look, kind.id() + " wears its head look");
                helper.assertTrue(foundry.mc.HeadVisual.isMarked(mob.getItemBySlot(EquipmentSlot.HEAD)), "marked as a look, not an item");
            }
        }
        Mob dwarf = made.get(0);
        helper.assertTrue(dwarf.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE) >= RaceMobRules.STURDY_KNOCKBACK_RESIST - 1e-6,
                "dwarves are hard to knock back");
        Mob fairy = made.stream().filter(m -> RaceMobs.kindOf(m).id().equals("zombie_fairy")).findFirst().orElseThrow();
        helper.assertTrue(fairy.hasEffect(MobEffects.SLOW_FALLING), "fairies glide");
        helper.runAfterDelay(1, () -> {
            for (Mob m : made) {
                var k = RaceMobs.kindOf(m);
                boolean needs = k.back() != null || m instanceof net.minecraft.world.entity.monster.Witch;
                helper.assertValueEqual(RaceMobs.rigged(m), needs, k.id() + " displays");
            }
            for (Mob m : made) m.discard();
            helper.runAfterDelay(1, () -> {
                for (Mob m : made) helper.assertFalse(RaceMobs.rigged(m), "displays go with the mob");
                helper.succeed();
            });
        });
    }

    @GameTest(maxTicks = 60)
    @SuppressWarnings("removal")
    public void aSkeletalDwarfNeverDropsItsBeard(GameTestHelper helper) {
        var level = helper.getLevel();
        Vec3 at = helper.absoluteVec(new Vec3(2.5, 2, 2.5));
        Mob dwarf = RaceMobs.spawn(level, RaceMobRules.byId("skeletal_dwarf").orElseThrow(), at.x, at.y, at.z);
        dwarf.setNoAi(true);
        var beard = BuiltInRegistries.ITEM.getValue(Identifier.parse("kingdoms:dwarf_beard"));
        var axe = dwarf.getItemBySlot(EquipmentSlot.MAINHAND).getItem();
        var player = helper.makeMockServerPlayerInLevel();
        dwarf.hurtServer(level, level.damageSources().playerAttack(player), 1000);
        helper.runAfterDelay(3, () -> {
            for (ItemEntity drop : level.getEntitiesOfClass(ItemEntity.class, new AABB(at, at).inflate(4))) {
                helper.assertFalse(drop.getItem().getItem() == beard, "the beard never drops");
                helper.assertFalse(drop.getItem().getItem() == axe, "nor its axe");
            }
            helper.succeed();
        });
    }

    @GameTest(maxTicks = 40)
    @SuppressWarnings("removal")
    public void onlyWildMobsOffKingdomLandAreSwapped(GameTestHelper helper) {
        BlockPos pos = helper.absolutePos(new BlockPos(2, 2, 2));
        var rollBefore = RaceMobs.wildRoll;
        var landBefore = RaceMobs.landCheck;
        try {
            // a witch becomes a Hexer anywhere, so the test does not depend on the biome it runs in
            RaceMobs.landCheck = (d, x1, z1, x2, z2) -> false;
            RaceMobs.wildRoll = () -> 0.0;
            Mob natural = witch(helper, pos, EntitySpawnReason.NATURAL);
            Mob spawner = witch(helper, pos, EntitySpawnReason.SPAWNER);
            RaceMobs.landCheck = (d, x1, z1, x2, z2) -> true;
            Mob claimed = witch(helper, pos, EntitySpawnReason.NATURAL);
            RaceMobs.landCheck = (d, x1, z1, x2, z2) -> false;
            RaceMobs.wildRoll = () -> 0.99;
            Mob unlucky = witch(helper, pos, EntitySpawnReason.NATURAL);
            RaceMobs.wildRoll = rollBefore;
            RaceMobs.landCheck = landBefore;
            helper.assertTrue(natural.entityTags().contains(RaceMobRules.TAG), "a wild witch under the roll becomes a Hexer");
            helper.assertValueEqual(natural.getCustomName().getString(), "Shel'dorian Hexer", "named");
            helper.assertFalse(natural.entityTags().contains(RaceMobRules.NATURAL), "the spawn mark is gone once read");
            helper.assertFalse(spawner.entityTags().contains(RaceMobRules.TAG), "a spawner's witch never is");
            helper.assertFalse(claimed.entityTags().contains(RaceMobRules.TAG), "never on kingdom land");
            helper.assertFalse(unlucky.entityTags().contains(RaceMobRules.TAG), "over the roll it stays a witch");
            helper.assertFalse(unlucky.entityTags().contains(RaceMobRules.NATURAL), "and its mark is gone too");
            for (Mob m : new Mob[] {natural, spawner, claimed, unlucky}) m.discard();
        } finally {
            RaceMobs.wildRoll = rollBefore;
            RaceMobs.landCheck = landBefore;
        }
        helper.succeed();
    }

    private static Mob witch(GameTestHelper helper, BlockPos pos, EntitySpawnReason reason) {
        var level = helper.getLevel();
        Mob m = EntityTypes.WITCH.create(level, reason);
        m.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0, 0);
        m.finalizeSpawn(level, level.getCurrentDifficultyAt(pos), reason, null);
        m.setNoAi(true);
        level.addFreshEntity(m);
        return m;
    }
}
