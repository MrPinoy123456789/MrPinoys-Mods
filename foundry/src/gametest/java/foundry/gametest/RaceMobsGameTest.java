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
    @SuppressWarnings("removal")
    private static net.minecraft.server.level.ServerPlayer standing(GameTestHelper helper, double x, double z) {
        var p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        var at = helper.absoluteVec(new Vec3(x, 2, z));
        p.snapTo(at.x, at.y, at.z, 0f, 0f);
        return p;
    }

    private static Mob still(GameTestHelper helper, String kind, double x, double z, String... tags) {
        Vec3 at = helper.absoluteVec(new Vec3(x, 2, z));
        Mob mob = RaceMobs.spawn(helper.getLevel(), RaceMobRules.byId(kind).orElseThrow(), at.x, at.y, at.z, tags);
        mob.setNoAi(true);
        return mob;
    }

    /**
     * Owner 2026-11-30, "Hooks pull players": a Goblin Raider hooks a player in reach and drags them toward it, then waits
     * out its cooldown; it will not pull through a low wall in the way, onto lava, or on kingdom land.
     */
    @GameTest(maxTicks = 20)
    public void aHookPullsAPlayerOnlyWhenItIsSafe(GameTestHelper helper) {
        for (int x = 0; x < 8; x++) for (int z = 0; z < 8; z++) helper.setBlock(new BlockPos(x, 1, z), net.minecraft.world.level.block.Blocks.STONE);
        var saved = RaceMobs.landCheck;
        try {
            RaceMobs.landCheck = (d, x1, z1, x2, z2) -> false;
            Mob goblin = still(helper, "goblin_raider", 1.5, 0.5);
            var p = standing(helper, 6.5, 0.5);
            String why = foundry.mc.RaceMobAbilities.hookRefusal(goblin, p, true);
            helper.assertTrue(why == null, "the hook did not pull: " + why + " (" + p.gameMode.getGameModeForPlayer() + ")");
            helper.assertTrue(p.getDeltaMovement().x < -0.3, "the pull is not toward the goblin: " + p.getDeltaMovement());
            helper.assertValueEqual(foundry.mc.RaceMobAbilities.hookRefusal(goblin, p, false), "cooldown", "a second pull inside the cooldown");
            // a low wall across the path: the goblin sees over it, the player's feet would hit it
            Mob walled = still(helper, "goblin_raider", 1.5, 2.5);
            var p2 = standing(helper, 6.5, 2.5);
            helper.setBlock(new BlockPos(4, 2, 2), net.minecraft.world.level.block.Blocks.STONE);
            helper.assertValueEqual(foundry.mc.RaceMobAbilities.hookRefusal(walled, p2, false), "a wall in the way", "a pull through a wall");
            // lava where the pull would leave them
            Mob over = still(helper, "skarn_reaver", 1.5, 4.5);
            var p3 = standing(helper, 6.5, 4.5);
            helper.setBlock(new BlockPos(3, 2, 4), net.minecraft.world.level.block.Blocks.LAVA);
            helper.assertValueEqual(foundry.mc.RaceMobAbilities.hookRefusal(over, p3, false), "no safe landing", "a pull onto lava");
            helper.setBlock(new BlockPos(3, 2, 4), net.minecraft.world.level.block.Blocks.AIR);
            // kingdom land
            RaceMobs.landCheck = (d, x1, z1, x2, z2) -> true;
            Mob claimed = still(helper, "goblin_raider", 1.5, 6.5);
            var p4 = standing(helper, 6.5, 6.5);
            helper.assertValueEqual(foundry.mc.RaceMobAbilities.hookRefusal(claimed, p4, false), "kingdom land", "a pull on kingdom land");
            for (Mob m : new Mob[] {goblin, walled, over, claimed}) m.discard();
        } finally {
            RaceMobs.landCheck = saved;
        }
        helper.succeed();
    }

    /** "Drakari venom": a Drakari Wight's claws poison, short in the wild and longer for a Warden minion. */
    @GameTest(maxTicks = 20)
    public void drakariClawsPoisonByTier(GameTestHelper helper) {
        var level = helper.getLevel();
        Mob wild = still(helper, "drakari_wight", 1.5, 1.5);
        Mob minion = still(helper, "drakari_wight", 1.5, 5.5, foundry.mc.NetherWarden.ADD_TAG);
        RaceArmsGameTest.ready(wild);
        RaceArmsGameTest.ready(minion);
        var a = helper.spawnWithNoFreeWill(EntityTypes.IRON_GOLEM, new Vec3(3.5, 2, 1.5));
        var b = helper.spawnWithNoFreeWill(EntityTypes.IRON_GOLEM, new Vec3(3.5, 2, 5.5));
        helper.assertTrue(wild.doHurtTarget(level, a) && minion.doHurtTarget(level, b), "the claws did not land");
        var pa = a.getEffect(MobEffects.POISON);
        var pb = b.getEffect(MobEffects.POISON);
        helper.assertTrue(pa != null && pa.getDuration() <= RaceMobRules.VENOM_WILD_TICKS && pa.getDuration() > RaceMobRules.VENOM_WILD_TICKS - 5
                && pa.getAmplifier() == 0, "wild venom: " + pa);
        helper.assertTrue(pb != null && pb.getDuration() > RaceMobRules.VENOM_WILD_TICKS && pb.getAmplifier() == 0, "minion venom: " + pb);
        for (var e : new net.minecraft.world.entity.LivingEntity[] {wild, minion, a, b}) e.discard();
        helper.succeed();
    }

    /**
     * "Ranged bolts": a Rogue Fae's staff bolt strikes for the staff's damage with the staff's poison and the Fae's own
     * Slow; a bolt that meets a glass wall stops there, leaving the target and the glass as they were.
     */
    @GameTest(maxTicks = 40)
    public void aRogueFaeShootsItsStaffBolt(GameTestHelper helper) {
        Mob fae = still(helper, "rogue_fae", 1.5, 1.5);
        Mob blocked = still(helper, "rogue_fae", 1.5, 5.5);
        // the golems stand clear of the structure's edge (one too close takes wall damage)
        var target = helper.spawnWithNoFreeWill(EntityTypes.IRON_GOLEM, new Vec3(6.0, 2, 1.5));
        var safe = helper.spawnWithNoFreeWill(EntityTypes.IRON_GOLEM, new Vec3(6.0, 2, 5.5));
        for (int y = 2; y <= 5; y++) for (int z = 4; z <= 7; z++) helper.setBlock(new BlockPos(3, y, z), net.minecraft.world.level.block.Blocks.GLASS);
        float before = target.getHealth();
        helper.assertTrue(foundry.mc.RaceMobAbilities.fire(fae, target), "no bolt");
        helper.assertTrue(foundry.mc.RaceMobAbilities.fire(blocked, safe), "no second bolt");
        helper.runAfterDelay(15, () -> {
            helper.assertTrue(target.getHealth() <= before - 5.5f, "the bolt did not strike for the staff's damage: " + (before - target.getHealth()));
            helper.assertTrue(target.hasEffect(MobEffects.POISON), "the staff's poison did not land");
            helper.assertTrue(target.hasEffect(MobEffects.SLOWNESS), "the Fae's Slow did not land with the bolt");
            helper.assertTrue(safe.getHealth() == safe.getMaxHealth(), "a bolt went through glass: " + safe.getHealth() + " of "
                    + safe.getMaxHealth() + ", last hurt by " + safe.getLastDamageSource());
            helper.assertBlockPresent(net.minecraft.world.level.block.Blocks.GLASS, new BlockPos(3, 3, 5));
            for (var e : new net.minecraft.world.entity.LivingEntity[] {fae, blocked, target, safe}) e.discard();
            helper.succeed();
        });
    }
    /** The ids and counts of the items lying within a few blocks of a spot, which are then cleared away. */
    private static java.util.Map<String, Integer> pickUp(GameTestHelper helper, Vec3 at) {
        java.util.Map<String, Integer> got = new java.util.HashMap<>();
        for (ItemEntity e : helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(at, at).inflate(4))) {
            got.merge(BuiltInRegistries.ITEM.getKey(e.getItem().getItem()).toString(), e.getItem().getCount(), Integer::sum);
            e.discard();
        }
        return got;
    }

    /**
     * Owner 2026-11-30, "Upgrade loot table for these mobs": with every roll forced to come up, each kind killed by a
     * player drops all its race parts and its rare treasure, and never its weapon; killed by anything else it drops none
     * of them; a Warden minion's parts come twice.
     */
    @GameTest(maxTicks = 200)
    @SuppressWarnings("removal")
    public void raceMobsDropTheirLootOnlyToAPlayer(GameTestHelper helper) {
        var level = helper.getLevel();
        Vec3 at = helper.absoluteVec(new Vec3(3.5, 2, 3.5));
        var player = helper.makeMockServerPlayerInLevel();
        var savedRoll = RaceMobs.lootRoll;
        RaceMobs.lootRoll = () -> 0.0;
        // a failed check puts the real roll back, so forced drops never leak into the rest of the run
        java.util.function.UnaryOperator<Runnable> guard = r -> () -> {
            try {
                r.run();
            } catch (RuntimeException | Error e) {
                RaceMobs.lootRoll = savedRoll;
                throw e;
            }
        };
        java.util.List<Runnable> steps = new java.util.ArrayList<>();
        for (var kind : RaceMobRules.KINDS) {
            var commons = RaceMobRules.COMMONS.get(kind.id());
            var rare = RaceMobRules.RARES.get(kind.id());
            String rareId = switch (rare.make()) {
                case ENCHANTED -> "minecraft:enchanted_book";
                default -> rare.item();
            };
            // a player's kill: every part and the rare
            steps.add(() -> {
                Mob mob = RaceMobs.spawn(level, kind, at.x, at.y, at.z);
                mob.setNoAi(true);
                String weapon = mob.getMainHandItem().isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(mob.getMainHandItem().getItem()).toString();
                mob.hurtServer(level, level.damageSources().playerAttack(player), 1000);
                helper.runAfterDelay(1, guard.apply(() -> {
                    var got = pickUp(helper, at);
                    for (var d : commons) helper.assertTrue(got.containsKey(d.item()), kind.id() + " did not drop " + d.item() + ": " + got);
                    helper.assertTrue(got.containsKey(rareId), kind.id() + " did not drop its rare " + rareId + ": " + got);
                    helper.assertFalse(!weapon.isEmpty() && got.containsKey(weapon), kind.id() + " dropped its weapon");
                }));
            });
            // anything else's kill: none of them
            steps.add(() -> {
                Mob mob = RaceMobs.spawn(level, kind, at.x, at.y, at.z);
                mob.setNoAi(true);
                mob.hurtServer(level, level.damageSources().generic(), 1000);
                helper.runAfterDelay(1, guard.apply(() -> {
                    var got = pickUp(helper, at);
                    for (var d : commons) helper.assertFalse(got.containsKey(d.item()), kind.id() + " dropped " + d.item() + " without a player");
                    helper.assertFalse(got.containsKey(rareId), kind.id() + " dropped its rare without a player");
                }));
            });
        }
        // a Warden minion: its parts twice (the dwarf's coal comes as two drops of at least one)
        steps.add(() -> {
            Mob mob = RaceMobs.spawn(level, RaceMobRules.byId("skeletal_dwarf").orElseThrow(), at.x, at.y, at.z, foundry.mc.NetherWarden.ADD_TAG);
            mob.setNoAi(true);
            mob.hurtServer(level, level.damageSources().playerAttack(player), 1000);
            helper.runAfterDelay(1, guard.apply(() -> {
                var got = pickUp(helper, at);
                helper.assertTrue(got.getOrDefault("minecraft:coal", 0) >= 2, "a minion's parts come twice: " + got);
                helper.assertTrue(got.containsKey("minecraft:diamond"), "a minion's rare: " + got);
            }));
        });
        for (int i = 0; i < steps.size(); i++) helper.runAfterDelay(1 + i * 3L, guard.apply(steps.get(i)));
        helper.runAfterDelay(4 + steps.size() * 3L, () -> {
            RaceMobs.lootRoll = savedRoll;
            helper.succeed();
        });
    }

    /**
     * Review M1: the hook walks its whole path, not just the end. Lava in the floor halfway along, or an open trapdoor
     * over a pit halfway along, stops the pull even though the spot it would end at is solid stone.
     */
    @GameTest(maxTicks = 20)
    public void aHookNeverDragsAPlayerOverAHoleOrLava(GameTestHelper helper) {
        for (int x = 0; x < 8; x++) for (int z = 0; z < 8; z++) helper.setBlock(new BlockPos(x, 1, z), net.minecraft.world.level.block.Blocks.STONE);
        var savedLand = RaceMobs.landCheck;
        var savedArea = foundry.mc.RaceMobAbilities.spawnCheck;
        try {
            RaceMobs.landCheck = (d, x1, z1, x2, z2) -> false;
            foundry.mc.RaceMobAbilities.spawnCheck = (l, x, z) -> false;
            // the same pull on clean ground goes through, so the refusals below are the path's doing
            Mob clean = still(helper, "goblin_raider", 1.5, 6.5);
            var p0 = standing(helper, 6.5, 6.5);
            helper.assertTrue(foundry.mc.RaceMobAbilities.hookRefusal(clean, p0, false) == null,
                    "a clean pull was refused: " + foundry.mc.RaceMobAbilities.hookRefusal(clean, p0, false));
            // lava in the floor at x 5, between the player at 6.5 and the end of the pull at 3.5
            Mob lava = still(helper, "goblin_raider", 1.5, 0.5);
            var p1 = standing(helper, 6.5, 0.5);
            helper.setBlock(new BlockPos(5, 1, 0), net.minecraft.world.level.block.Blocks.LAVA);
            helper.assertValueEqual(foundry.mc.RaceMobAbilities.hookRefusal(lava, p1, false), "no safe landing", "lava mid path");
            // an open trapdoor over a pit at x 5
            Mob trap = still(helper, "goblin_raider", 1.5, 3.5);
            var p2 = standing(helper, 6.5, 3.5);
            helper.setBlock(new BlockPos(5, 0, 3), net.minecraft.world.level.block.Blocks.AIR);
            helper.setBlock(new BlockPos(5, 1, 3), net.minecraft.world.level.block.Blocks.OAK_TRAPDOOR.defaultBlockState()
                    .setValue(net.minecraft.world.level.block.TrapDoorBlock.OPEN, true));
            helper.assertValueEqual(foundry.mc.RaceMobAbilities.hookRefusal(trap, p2, false), "no safe landing", "trapdoor over a pit");
            for (Mob m : new Mob[] {clean, lava, trap}) m.discard();
        } finally {
            RaceMobs.landCheck = savedLand;
            foundry.mc.RaceMobAbilities.spawnCheck = savedArea;
        }
        helper.succeed();
    }

    /** Review M2: a player in Charter's spawn or a build area (a Friendly PvP area, the arena, the tavern) is never pulled. */
    @GameTest(maxTicks = 20)
    public void aHookNeverPullsInABuildArea(GameTestHelper helper) {
        for (int x = 0; x < 8; x++) for (int z = 0; z < 8; z++) helper.setBlock(new BlockPos(x, 1, z), net.minecraft.world.level.block.Blocks.STONE);
        var savedLand = RaceMobs.landCheck;
        var savedArea = foundry.mc.RaceMobAbilities.spawnCheck;
        try {
            RaceMobs.landCheck = (d, x1, z1, x2, z2) -> false;
            Mob goblin = still(helper, "goblin_raider", 1.5, 2.5);
            var p = standing(helper, 6.5, 2.5);
            int px = p.getBlockX(), pz = p.getBlockZ();
            // only the player's column is in the area: the goblin stands outside it
            foundry.mc.RaceMobAbilities.spawnCheck = (l, x, z) -> x == px && z == pz;
            helper.assertValueEqual(foundry.mc.RaceMobAbilities.hookRefusal(goblin, p, false), "spawn or build area", "player in a build area");
            helper.assertFalse(foundry.mc.RaceMobAbilities.tryHook(goblin, p), "the hook pulled a player out of a build area");
            helper.assertTrue(p.getDeltaMovement().horizontalDistanceSqr() < 1e-6, "the player was moved: " + p.getDeltaMovement());
            foundry.mc.RaceMobAbilities.spawnCheck = (l, x, z) -> false;
            helper.assertTrue(foundry.mc.RaceMobAbilities.hookRefusal(goblin, p, false) == null, "outside the area it would pull");
            goblin.discard();
        } finally {
            RaceMobs.landCheck = savedLand;
            foundry.mc.RaceMobAbilities.spawnCheck = savedArea;
        }
        helper.succeed();
    }

    /**
     * Review M3: a bolt strikes only what its line passes through. A glass pane just in front of the target, or a
     * closed door, stops it, though the target stands within half a block of where it stops.
     */
    @GameTest(maxTicks = 40)
    public void aBoltStopsAtAPaneOrADoor(GameTestHelper helper) {
        Mob paneFae = still(helper, "rogue_fae", 1.5, 1.5);
        Mob doorFae = still(helper, "rogue_fae", 1.5, 5.5);
        var behindPane = helper.spawnWithNoFreeWill(EntityTypes.IRON_GOLEM, new Vec3(6.4, 2, 1.5));
        var behindDoor = helper.spawnWithNoFreeWill(EntityTypes.IRON_GOLEM, new Vec3(6.0, 2, 5.5));
        for (int y = 2; y <= 5; y++) for (int z = 0; z <= 3; z++) {
            helper.setBlock(new BlockPos(5, y, z), net.minecraft.world.level.block.Blocks.GLASS_PANE);
        }
        var door = net.minecraft.world.level.block.Blocks.OAK_DOOR.defaultBlockState()
                .setValue(net.minecraft.world.level.block.DoorBlock.FACING, net.minecraft.core.Direction.WEST);
        for (int z = 4; z <= 7; z++) {
            helper.setBlock(new BlockPos(4, 2, z), door.setValue(net.minecraft.world.level.block.DoorBlock.HALF,
                    net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER));
            helper.setBlock(new BlockPos(4, 3, z), door.setValue(net.minecraft.world.level.block.DoorBlock.HALF,
                    net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER));
            helper.setBlock(new BlockPos(4, 4, z), net.minecraft.world.level.block.Blocks.STONE);
        }
        helper.assertTrue(foundry.mc.RaceMobAbilities.fire(paneFae, behindPane), "no bolt at the pane");
        helper.assertTrue(foundry.mc.RaceMobAbilities.fire(doorFae, behindDoor), "no bolt at the door");
        helper.runAfterDelay(15, () -> {
            helper.assertTrue(behindPane.getHealth() == behindPane.getMaxHealth(), "a bolt went through a glass pane");
            helper.assertTrue(behindDoor.getHealth() == behindDoor.getMaxHealth(), "a bolt went through a door");
            helper.assertFalse(behindPane.hasEffect(MobEffects.POISON) || behindDoor.hasEffect(MobEffects.POISON), "a blocked bolt's poison landed");
            helper.assertBlockPresent(net.minecraft.world.level.block.Blocks.GLASS_PANE, new BlockPos(5, 3, 1));
            for (var e : new net.minecraft.world.entity.LivingEntity[] {paneFae, doorFae, behindPane, behindDoor}) e.discard();
            helper.succeed();
        });
    }
    /**
     * Re-review MEDIUM: with Charter loaded but its land map or spawn rules out of reach (here: not on the class path),
     * the hook fails closed and refuses, rather than treating every spot as open.
     */
    @GameTest(maxTicks = 20)
    public void aHookRefusesWhenCharterCannotBeAsked(GameTestHelper helper) {
        for (int x = 0; x < 8; x++) for (int z = 0; z < 8; z++) helper.setBlock(new BlockPos(x, 1, z), net.minecraft.world.level.block.Blocks.STONE);
        var savedLoaded = foundry.mc.CharterCall.charterLoaded;
        var savedLand = RaceMobs.landCheck;
        try {
            Mob goblin = still(helper, "goblin_raider", 1.5, 2.5);
            var p = standing(helper, 6.5, 2.5);
            foundry.mc.CharterCall.charterLoaded = () -> false;
            helper.assertTrue(foundry.mc.RaceMobAbilities.hookRefusal(goblin, p, false) == null, "without Charter the hook works: "
                    + foundry.mc.RaceMobAbilities.hookRefusal(goblin, p, false));
            foundry.mc.CharterCall.charterLoaded = () -> true;
            helper.assertValueEqual(foundry.mc.RaceMobAbilities.hookRefusal(goblin, p, false), "kingdom land", "land map out of reach");
            RaceMobs.landCheck = (d, x1, z1, x2, z2) -> false;
            helper.assertValueEqual(foundry.mc.RaceMobAbilities.hookRefusal(goblin, p, false), "spawn or build area", "spawn rules out of reach");
            goblin.discard();
        } finally {
            foundry.mc.CharterCall.charterLoaded = savedLoaded;
            RaceMobs.landCheck = savedLand;
        }
        helper.succeed();
    }
}
