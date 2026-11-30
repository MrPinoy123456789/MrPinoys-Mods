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
    /**
     * Owner 2026-11-30: race mobs hold their race weapons. Every kind but the witch holds its race's weapon, tier 1 in the
     * wild and tier 2 for a Nether Warden minion, marked, with no drop chance, and none of them can pick up loot.
     */
    @GameTest(maxTicks = 20)
    @SuppressWarnings("removal")
    public void raceMobsHoldTheirRaceWeapons(GameTestHelper helper) {
        var level = helper.getLevel();
        Vec3 at = helper.absoluteVec(new Vec3(2.5, 2, 2.5));
        for (var kind : RaceMobRules.KINDS) {
            for (boolean minion : new boolean[] {false, true}) {
                Mob mob = minion ? RaceMobs.spawn(level, kind, at.x, at.y, at.z, foundry.mc.NetherWarden.ADD_TAG)
                        : RaceMobs.spawn(level, kind, at.x, at.y, at.z);
                mob.setNoAi(true);
                String want = RaceMobRules.weaponFor(kind, minion);
                var held = mob.getItemBySlot(EquipmentSlot.MAINHAND);
                if (want == null) {
                    helper.assertTrue(held.isEmpty() || !RaceMobs.isMobWeapon(held), kind.id() + " holds no race weapon");
                } else {
                    helper.assertValueEqual(BuiltInRegistries.ITEM.getKey(held.getItem()).toString(), want, kind.id() + (minion ? " minion" : "") + " weapon");
                    helper.assertTrue(RaceMobs.isMobWeapon(held), kind.id() + " weapon is marked");
                    helper.assertTrue(mob.getDropChances().byEquipment(EquipmentSlot.MAINHAND) == 0f, kind.id() + " weapon never drops");
                }
                helper.assertFalse(mob.canPickUpLoot(), kind.id() + " cannot pick up loot");
                mob.discard();
            }
        }
        helper.succeed();
    }

    /** A race mob's blow is its weapon's: a Skeletal Dwarf with its pick hits an iron golem for the pick's damage. */
    @GameTest(maxTicks = 20)
    @SuppressWarnings("removal")
    public void aRaceMobHitsWithItsWeapon(GameTestHelper helper) {
        var level = helper.getLevel();
        Vec3 at = helper.absoluteVec(new Vec3(2.5, 2, 2.5));
        Mob dwarf = RaceMobs.spawn(level, RaceMobRules.byId("skeletal_dwarf").orElseThrow(), at.x, at.y, at.z);
        dwarf.setNoAi(true);
        // the held weapon's attributes take hold at the mob's next tick; take them now
        RaceArmsGameTest.ready(dwarf);
        var plain = EntityTypes.SKELETON.create(level, EntitySpawnReason.COMMAND);
        double bare = plain.getAttributeValue(Attributes.ATTACK_DAMAGE);
        double armed = dwarf.getAttributeValue(Attributes.ATTACK_DAMAGE);
        helper.assertTrue(armed >= bare + 5, "the pick's damage counts: " + armed + " against a bare " + bare);
        var golem = helper.spawnWithNoFreeWill(EntityTypes.IRON_GOLEM, new Vec3(3.5, 2, 2.5));
        float before = golem.getHealth();
        helper.assertTrue(dwarf.doHurtTarget(level, golem), "the blow did not land");
        float dealt = before - golem.getHealth();
        helper.assertTrue(Math.abs(dealt - armed) < 0.51, "the blow dealt " + dealt + ", the weapon's " + armed);
        dwarf.discard();
        golem.discard();
        helper.succeed();
    }

    /** Killed by a player, no race mob drops its weapon; and a marked weapon put on the ground is taken away at once. */
    @GameTest(maxTicks = 40)
    @SuppressWarnings("removal")
    public void raceMobWeaponsNeverDrop(GameTestHelper helper) {
        var level = helper.getLevel();
        Vec3 at = helper.absoluteVec(new Vec3(2.5, 2, 2.5));
        var player = helper.makeMockServerPlayerInLevel();
        java.util.Set<net.minecraft.world.item.Item> weapons = new java.util.HashSet<>();
        for (var kind : RaceMobRules.KINDS) {
            Mob mob = RaceMobs.spawn(level, kind, at.x, at.y, at.z);
            mob.setNoAi(true);
            if (!mob.getMainHandItem().isEmpty()) weapons.add(mob.getMainHandItem().getItem());
            mob.hurtServer(level, level.damageSources().playerAttack(player), 1000);
        }
        // a marked weapon reaching the ground by any route is removed as it lands
        Mob spare = RaceMobs.spawn(level, RaceMobRules.byId("goblin_raider").orElseThrow(), at.x, at.y, at.z);
        var loose = new ItemEntity(level, at.x, at.y + 1, at.z, spare.getMainHandItem().copy());
        spare.discard();
        level.addFreshEntity(loose);
        helper.runAfterDelay(3, () -> {
            helper.assertTrue(loose.isRemoved(), "a loose race mob weapon was left on the ground");
            for (ItemEntity drop : level.getEntitiesOfClass(ItemEntity.class, new AABB(at, at).inflate(6))) {
                helper.assertFalse(RaceMobs.isMobWeapon(drop.getItem()), "a race weapon dropped: " + drop.getItem());
                helper.assertFalse(weapons.contains(drop.getItem().getItem()), "a race weapon dropped: " + drop.getItem());
            }
            helper.assertTrue(weapons.size() >= 7, "seven kinds hold a weapon: " + weapons);
            helper.succeed();
        });
    }
}
