package charter.gametest;

import charter.mc.land.Hazards;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.chicken.Chicken;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

/**
 * Kingdom land protects living things, not only blocks (audit CF-1, CF-10): villagers, frames and armour stands in a keep
 * survive an outsider's arrow, potion, wind charge and an ownerless dispenser arrow; a member's own work still goes
 * through, and neutral land is unchanged.
 */
public final class LivingThingsProtectionGameTest {

    private static Villager villager(LandKit kit, BlockPos pos) {
        Villager v = EntityTypes.VILLAGER.create(kit.level, EntitySpawnReason.COMMAND);
        v.setNoAi(true);
        v.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        kit.level.addFreshEntity(v);
        return v;
    }

    private static void fire(LandKit kit, BlockPos target, ServerPlayer owner) {
        Arrow arrow = EntityTypes.ARROW.create(kit.level, EntitySpawnReason.COMMAND);
        if (owner != null) arrow.setOwner(owner);
        arrow.setBaseDamage(50.0);
        arrow.snapTo(target.getX() - 3.5, target.getY() + 0.9, target.getZ() + 0.5);
        arrow.setDeltaMovement(1.5, 0, 0);
        kit.level.addFreshEntity(arrow);
    }

    private static Chicken chicken(LandKit kit, BlockPos pos) {
        Chicken c = EntityTypes.CHICKEN.create(kit.level, EntitySpawnReason.COMMAND);
        c.setNoAi(true);
        c.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        kit.level.addFreshEntity(c);
        return c;
    }

    /** Sends an ownerless projectile, as a dispenser does, flying at a chicken's middle. */
    private static void launch(LandKit kit, Entity shot, BlockPos target) {
        shot.snapTo(target.getX() - 3.5, target.getY() + 0.35, target.getZ() + 0.5);
        shot.setDeltaMovement(1.5, 0, 0);
        kit.level.addFreshEntity(shot);
    }

    private static boolean hurt(LivingEntity e) {
        return e.isRemoved() || e.getHealth() < e.getMaxHealth();
    }

    /** Real arrows in flight: an outsider's and an ownerless one at a keep villager, a member's, and neutral ground. */
    @GameTest(maxTicks = 120)
    public void aRealArrowFromAnOutsiderCannotKillAVillagerInAKeep(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        try {
            ServerPlayer lord = kit.faction("Archer");
            kit.keep(lord);
            ServerPlayer stranger = kit.outsider();
            Villager byStranger = villager(kit, kit.pos(8, 0));
            Villager byNobody = villager(kit, kit.pos(8, 6));
            Villager byMember = villager(kit, kit.pos(8, -6));
            Villager free = villager(kit, kit.pos(-8, 0));
            fire(kit, kit.pos(8, 0), stranger);
            fire(kit, kit.pos(8, 6), null);
            fire(kit, kit.pos(8, -6), lord);
            fire(kit, kit.pos(-8, 0), stranger);
            helper.runAfterDelay(40, () -> {
                try {
                    helper.assertTrue(hurt(free), "The control missed: an arrow did not hurt a villager on neutral land");
                    helper.assertTrue(!hurt(byStranger), "An outsider's arrow hurt a villager in a keep");
                    helper.assertTrue(!hurt(byNobody), "An ownerless (dispenser) arrow hurt a villager in a keep");
                    helper.assertTrue(hurt(byMember), "A member's own arrow could not hurt a villager in their keep");
                    helper.succeed();
                } finally {
                    kit.close();
                }
            });
        } catch (RuntimeException e) {
            kit.close();
            throw e;
        }
    }

    /**
     * A dispenser egg or chicken farm in a keep: eggs and snowballs deal nothing, so they pass and the chicks still come
     * (each egg rolls 1 in 8, so 96 eggs miss all of them about once in 400,000 runs). A real ownerless arrow does not.
     */
    @GameTest(maxTicks = 120)
    public void dispenserEggsAndSnowballsPassButAnOwnerlessArrowDoesNot(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        try {
            ServerPlayer lord = kit.faction("Farmer");
            kit.keep(lord);
            BlockPos eggLane = kit.pos(8, 0);
            Chicken byEggs = chicken(kit, eggLane);
            Chicken bySnowball = chicken(kit, kit.pos(8, 6));
            Chicken byArrow = chicken(kit, kit.pos(8, -6));
            Chicken free = chicken(kit, kit.pos(-8, 0));
            for (int i = 0; i < 96; i++) launch(kit, EntityTypes.EGG.create(kit.level, EntitySpawnReason.COMMAND), eggLane);
            launch(kit, EntityTypes.SNOWBALL.create(kit.level, EntitySpawnReason.COMMAND), kit.pos(8, 6));
            for (BlockPos lane : new BlockPos[]{kit.pos(8, -6), kit.pos(-8, 0)}) {
                Arrow arrow = EntityTypes.ARROW.create(kit.level, EntitySpawnReason.COMMAND);
                arrow.setBaseDamage(50.0);
                launch(kit, arrow, lane);
            }
            helper.runAfterDelay(40, () -> {
                try {
                    helper.assertTrue(hurt(free), "The control missed: an ownerless arrow did not hurt a chicken on neutral land");
                    helper.assertTrue(!hurt(byArrow), "An ownerless arrow hurt a chicken in a keep");
                    helper.assertTrue(!hurt(byEggs), "An egg hurt a chicken");
                    helper.assertTrue(!hurt(bySnowball), "A snowball hurt a chicken");
                    var chicks = kit.level.getEntitiesOfClass(Chicken.class, new AABB(eggLane).inflate(6), Chicken::isBaby);
                    helper.assertTrue(!chicks.isEmpty(), "96 dispenser eggs in a keep hatched no chick");
                    helper.succeed();
                } finally {
                    kit.close();
                }
            });
        } catch (RuntimeException e) {
            kit.close();
            throw e;
        }
    }

    /** The rule is the amount, not the projectile: nothing dealt passes, and real damage from the same shot does not. */
    @GameTest(maxTicks = 100)
    public void onlyAShotThatDealsNothingPassesAKeepAnimal(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Amount");
            kit.keep(lord);
            ServerPlayer stranger = kit.outsider();
            var damage = kit.level.damageSources();
            Chicken inside = chicken(kit, kit.pos(8, 0));
            var egg = EntityTypes.EGG.create(kit.level, EntitySpawnReason.COMMAND);
            var snowball = EntityTypes.SNOWBALL.create(kit.level, EntitySpawnReason.COMMAND);
            var fireball = EntityTypes.SMALL_FIREBALL.create(kit.level, EntitySpawnReason.COMMAND);
            helper.assertTrue(Hazards.livingMayBeHurt(kit.level, inside, damage.thrown(egg, null), 0f), "A dispenser egg was refused");
            helper.assertTrue(Hazards.livingMayBeHurt(kit.level, inside, damage.thrown(snowball, null), 0f), "A dispenser snowball was refused");
            helper.assertTrue(!Hazards.livingMayBeHurt(kit.level, inside, damage.thrown(snowball, null), 3f), "A snowball that dealt damage passed");
            // A stranger's snowball deals nothing but still pushes, so it is judged as their hit; the Lord's own passes.
            helper.assertTrue(!Hazards.livingMayBeHurt(kit.level, inside, damage.thrown(snowball, stranger), 0f), "A stranger's snowball pushed a keep chicken");
            helper.assertTrue(!Hazards.livingMayBeHurt(kit.level, inside, damage.thrown(egg, stranger), 0f), "A stranger's egg pushed a keep chicken");
            helper.assertTrue(Hazards.livingMayBeHurt(kit.level, inside, damage.thrown(snowball, lord), 0f), "The Lord's own snowball was refused");
            helper.assertTrue(!Hazards.livingMayBeHurt(kit.level, inside, damage.fireball(fireball, null), 5f), "A dispenser fire charge passed");
            helper.assertTrue(!Hazards.livingMayBeHurt(kit.level, inside, damage.playerAttack(stranger), 0f), "A hit with no projectile passed on its amount");
            helper.succeed();
        }
    }

    /** A frame or painting breaks at any amount, so a zero damage egg is still refused in a keep. */
    @GameTest(maxTicks = 100)
    public void anEggStillCannotBreakAFrameInAKeep(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Eggshell");
            kit.keep(lord);
            ServerPlayer stranger = kit.outsider();
            var damage = kit.level.damageSources();
            var egg = EntityTypes.EGG.create(kit.level, EntitySpawnReason.COMMAND);
            egg.setOwner(stranger);
            var loose = EntityTypes.EGG.create(kit.level, EntitySpawnReason.COMMAND);
            ItemFrame[] frames = new ItemFrame[2];
            BlockPos[] walls = {kit.pos(8, 4).above(2), kit.pos(-8, 4).above(2)};
            for (int i = 0; i < 2; i++) {
                kit.level.setBlockAndUpdate(walls[i], Blocks.STONE.defaultBlockState());
                frames[i] = new ItemFrame(kit.level, walls[i].north(), Direction.NORTH);
                kit.level.addFreshEntity(frames[i]);
            }
            frames[0].hurtServer(kit.level, damage.thrown(egg, stranger), 0f);
            frames[0].hurtServer(kit.level, damage.thrown(loose, null), 0f);
            helper.assertTrue(!frames[0].isRemoved(), "An egg broke an item frame in a keep");
            frames[1].hurtServer(kit.level, damage.thrown(egg, stranger), 0f);
            helper.assertTrue(frames[1].isRemoved(), "The control missed: an egg did not break a frame on neutral land");
            helper.succeed();
        }
    }

    /** Splash potions, melee, lava and the wind charge push, each decided on the damage or blast the engine reports. */
    @GameTest(maxTicks = 100)
    public void potionsAndWindChargesFromOutsidersSpareKeepVillagers(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Brewer");
            kit.keep(lord);
            ServerPlayer stranger = kit.outsider();
            var damage = kit.level.damageSources();
            Villager inside = villager(kit, kit.pos(8, 0));
            Villager outside = villager(kit, kit.pos(-8, 0));

            var potion = EntityTypes.SPLASH_POTION.create(kit.level, EntitySpawnReason.COMMAND);
            potion.setOwner(stranger);
            inside.hurtServer(kit.level, damage.indirectMagic(potion, stranger), 6f);
            helper.assertTrue(!hurt(inside), "An outsider's splash potion hurt a villager in a keep");
            outside.hurtServer(kit.level, damage.indirectMagic(potion, stranger), 6f);
            helper.assertTrue(hurt(outside), "The control missed: a potion did not hurt a villager on neutral land");

            var cloud = EntityTypes.AREA_EFFECT_CLOUD.create(kit.level, EntitySpawnReason.COMMAND);
            inside.hurtServer(kit.level, damage.indirectMagic(cloud, null), 6f);
            helper.assertTrue(!hurt(inside), "An ownerless potion cloud (a dispensed lingering potion) hurt a villager in a keep");

            inside.hurtServer(kit.level, damage.playerAttack(stranger), 6f);
            helper.assertTrue(!hurt(inside), "An outsider's melee damage hurt a villager in a keep");

            inside.hurtServer(kit.level, damage.lava(), 2f);
            helper.assertTrue(hurt(inside), "Damage with no player behind it (lava) was blocked in a keep");

            var byStranger = EntityTypes.WIND_CHARGE.create(kit.level, EntitySpawnReason.COMMAND);
            byStranger.setOwner(stranger);
            var byLord = EntityTypes.WIND_CHARGE.create(kit.level, EntitySpawnReason.COMMAND);
            byLord.setOwner(lord);
            var byNobody = EntityTypes.WIND_CHARGE.create(kit.level, EntitySpawnReason.COMMAND);
            helper.assertTrue(!Hazards.explosionMayHurt(inside, byStranger), "An outsider's wind charge could push a keep villager");
            helper.assertTrue(!Hazards.explosionMayHurt(inside, byNobody), "An ownerless wind charge could push a keep villager");
            helper.assertTrue(Hazards.explosionMayHurt(inside, byLord), "A member's wind charge was refused in their own keep");
            helper.assertTrue(Hazards.explosionMayHurt(outside, byStranger), "A wind charge was refused on neutral land");
            helper.succeed();
        }
    }

    /** Item frames and armour stands in a keep survive an outsider, fall to a member, and fall on neutral land. */
    @GameTest(maxTicks = 100)
    public void framesAndArmourStandsInAKeepSurviveAnOutsider(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Frames");
            kit.keep(lord);
            ServerPlayer stranger = kit.outsider();
            var damage = kit.level.damageSources();
            ArmorStand[] stands = new ArmorStand[3];
            ItemFrame[] frames = new ItemFrame[3];
            int[] xs = {8, 9, -8};
            for (int i = 0; i < 3; i++) {
                BlockPos at = kit.pos(xs[i], i == 1 ? 4 : 0);
                stands[i] = EntityTypes.ARMOR_STAND.create(kit.level, EntitySpawnReason.COMMAND);
                stands[i].snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
                kit.level.addFreshEntity(stands[i]);
                BlockPos wall = at.south(4).above(2);
                kit.level.setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
                frames[i] = new ItemFrame(kit.level, wall.north(), Direction.NORTH);
                kit.level.addFreshEntity(frames[i]);
            }
            // [0] hit by an outsider in the keep, [1] by the Lord in the keep, [2] by an outsider on neutral land.
            ServerPlayer[] hitter = {stranger, lord, stranger};
            for (int i = 0; i < 3; i++) {
                // Two punches: a survival player's first only shakes an armour stand, so one proves nothing.
                stands[i].hurtServer(kit.level, damage.playerAttack(hitter[i]), 50f);
                stands[i].hurtServer(kit.level, damage.playerAttack(hitter[i]), 50f);
                frames[i].hurtServer(kit.level, damage.playerAttack(hitter[i]), 50f);
            }
            // Arrows are the grief from outside the wall: an outsider's and an ownerless one, which names itself as the cause.
            var shot = EntityTypes.ARROW.create(kit.level, EntitySpawnReason.COMMAND);
            shot.setOwner(stranger);
            var loose = EntityTypes.ARROW.create(kit.level, EntitySpawnReason.COMMAND);
            for (var source : new net.minecraft.world.damagesource.DamageSource[]{damage.arrow(shot, stranger), damage.arrow(loose, loose)}) {
                stands[0].hurtServer(kit.level, source, 50f);
                stands[0].hurtServer(kit.level, source, 50f);
                frames[0].hurtServer(kit.level, source, 50f);
            }
            BlockPos open = kit.pos(-8, 8);
            ArmorStand openStand = EntityTypes.ARMOR_STAND.create(kit.level, EntitySpawnReason.COMMAND);
            openStand.snapTo(open.getX() + 0.5, open.getY(), open.getZ() + 0.5);
            kit.level.addFreshEntity(openStand);
            BlockPos openWall = open.south(4).above(2);
            kit.level.setBlockAndUpdate(openWall, Blocks.STONE.defaultBlockState());
            ItemFrame openFrame = new ItemFrame(kit.level, openWall.north(), Direction.NORTH);
            kit.level.addFreshEntity(openFrame);
            openStand.hurtServer(kit.level, damage.arrow(shot, stranger), 50f);
            openStand.hurtServer(kit.level, damage.arrow(shot, stranger), 50f);
            openFrame.hurtServer(kit.level, damage.arrow(shot, stranger), 50f);
            helper.assertTrue(openStand.isRemoved(), "The control missed: an arrow did not break an armour stand on neutral land");
            helper.assertTrue(openFrame.isRemoved(), "The control missed: an arrow did not break an item frame on neutral land");

            helper.assertTrue(!stands[0].isRemoved(), "An outsider broke an armour stand in a keep");
            helper.assertTrue(!frames[0].isRemoved(), "An outsider broke an item frame in a keep");
            helper.assertTrue(stands[1].isRemoved(), "A member could not break their own armour stand");
            helper.assertTrue(frames[1].isRemoved(), "A member could not break their own item frame");
            helper.assertTrue(stands[2].isRemoved(), "The control missed: an armour stand on neutral land survived");
            helper.assertTrue(frames[2].isRemoved(), "The control missed: an item frame on neutral land survived");
            helper.succeed();
        }
    }
}
