package charter.gametest;

import charter.mc.land.Hazards;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.level.block.Blocks;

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
