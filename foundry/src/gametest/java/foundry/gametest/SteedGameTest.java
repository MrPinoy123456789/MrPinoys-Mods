package foundry.gametest;

import foundry.mc.Steeds;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.equine.Horse;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;

/**
 * The Lucky Horseshoe (owner, 2026-11-22: "an item that summons a mount that they immediately ride and disappears when
 * they dismount", then "build it"): a Human is put on a saddled horse at once; off it, dead, logged off, killed or the
 * server stopping, it is gone with nothing left; nobody feeds, names, leashes, shears or mounts it; its bag never opens;
 * one at a time; a leftover vanishes as it loads; only Humans use it; the Humans' riding trait speeds it.
 */
public final class SteedGameTest {
    private static final String ID = "kingdoms:lucky_horseshoe";

    private static ServerPlayer human(GameTestHelper helper, double x, double z) {
        var p = RaceCraftsGameTest.player(helper, x, z);
        TestPerms.grant(p, "race:aurelia");
        foundry.mc.RaceTraitsRuntime.assignNode(p, "race:aurelia");
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RaceCraftsGameTest.item(ID)));
        return p;
    }

    private static Horse call(GameTestHelper helper, ServerPlayer p) {
        RaceCraftsGameTest.item(ID).use(helper.getLevel(), p, InteractionHand.MAIN_HAND);
        return Steeds.of(p.getUUID());
    }

    /** Nothing at all is left where a steed was: no horse, no item, no experience. */
    private static void nothingLeft(GameTestHelper helper, Horse h, String when) {
        helper.assertTrue(h.isRemoved(), "the steed is still there " + when);
        var box = new AABB(h.blockPosition()).inflate(4);
        helper.assertTrue(helper.getLevel().getEntitiesOfClass(ItemEntity.class, box).isEmpty(), "an item was left " + when);
        helper.assertTrue(helper.getLevel().getEntitiesOfClass(ExperienceOrb.class, box).isEmpty(), "experience was left " + when);
        helper.assertTrue(helper.getLevel().getEntitiesOfClass(Horse.class, box, Steeds::is).isEmpty(), "a steed was left " + when);
    }

    @GameTest(maxTicks = 60)
    public void aHumanRidesAtOnceAndGettingOffLeavesNothing(GameTestHelper helper) {
        var rider = human(helper, 2.5, 2.5);
        Horse h = call(helper, rider);
        helper.assertTrue(h != null && rider.getVehicle() == h, "the Human is not riding a steed");
        helper.assertTrue(Steeds.is(h) && h.isTamed() && h.getItemBySlot(EquipmentSlot.SADDLE).is(Items.SADDLE), "not a tamed, saddled steed");
        helper.assertTrue(h.getHealth() == 26f, "not 13 hearts: " + h.getHealth());
        // a second use while riding it calls nothing new
        RaceCraftsGameTest.item(ID).use(helper.getLevel(), rider, InteractionHand.MAIN_HAND);
        helper.assertTrue(Steeds.of(rider.getUUID()) == h, "a second use called another steed");
        helper.runAfterDelay(25, () -> {
            // the Humans' riding trait: 0.3 speed, 20% faster under a Human
            double speed = h.getAttributeValue(Attributes.MOVEMENT_SPEED);
            helper.assertTrue(Math.abs(speed - 0.36) < 1e-6, "the Humans' riding trait did not speed it: " + speed);
            rider.stopRiding();
        });
        helper.runAfterDelay(28, () -> {
            nothingLeft(helper, h, "after getting off");
            helper.assertTrue(Steeds.of(rider.getUUID()) == null, "the steed is still on record");
            helper.succeed();
        });
    }

    @GameTest(maxTicks = 40)
    public void killedOrLoggedOffItVanishesWithNoDrops(GameTestHelper helper) {
        var a = human(helper, 1.5, 6.5);
        var b = human(helper, 5.5, 6.5);
        Horse killed = call(helper, a);
        Horse logged = call(helper, b);
        helper.runAfterDelay(5, () -> {
            killed.hurtServer(helper.getLevel(), helper.getLevel().damageSources().generic(), 1000f);
            Steeds.dismiss(b.getUUID());  // what a log off does
        });
        helper.runAfterDelay(7, () -> {
            nothingLeft(helper, killed, "after it was killed");
            helper.assertTrue(a.getVehicle() == null, "the rider still sits on a killed steed");
            nothingLeft(helper, logged, "after its rider logged off");
            helper.succeed();
        });
    }

    @GameTest(maxTicks = 40)
    public void nobodyFeedsNamesLeashesShearsOrMountsIt(GameTestHelper helper) {
        var rider = human(helper, 2.5, 2.5);
        var other = RaceCraftsGameTest.player(helper, 5.5, 2.5);
        Horse h = call(helper, rider);
        helper.assertTrue(h != null, "no steed was called");
        for (var item : new ItemStack[] {new ItemStack(Items.GOLDEN_CARROT), new ItemStack(Items.NAME_TAG), new ItemStack(Items.LEAD),
                new ItemStack(Items.SHEARS), new ItemStack(Items.WHEAT), ItemStack.EMPTY}) {
            other.setItemInHand(InteractionHand.MAIN_HAND, item);
            var r = UseEntityCallback.EVENT.invoker().interact(other, helper.getLevel(), InteractionHand.MAIN_HAND, h, null);
            helper.assertTrue(r == InteractionResult.FAIL, "another player's " + item + " was let at the steed: " + r);
        }
        helper.assertFalse(h.isInLove(), "the steed is in love mode");
        // the rider's inventory key opens nothing, so the saddle stays on
        h.openCustomInventoryScreen(rider);
        helper.assertTrue(rider.containerMenu == rider.inventoryMenu, "the steed's bag opened: " + rider.containerMenu);
        helper.assertTrue(rider.getVehicle() == h, "the rider fell off");
        Steeds.dismiss(rider.getUUID());
        helper.succeed();
    }

    @GameTest(maxTicks = 20)
    public void aLeftoverSteedVanishesAsItLoadsAndOnlyHumansCallOne(GameTestHelper helper) {
        var level = helper.getLevel();
        Horse stray = EntityTypes.HORSE.create(level, EntitySpawnReason.MOB_SUMMONED);
        var at = helper.absoluteVec(new net.minecraft.world.phys.Vec3(13.5, 2, 9.5));
        stray.snapTo(at.x, at.y, at.z, 0f, 0f);
        stray.addTag(Steeds.TAG);
        level.addFreshEntity(stray);
        helper.assertTrue(stray.isRemoved(), "a steed nobody rides stayed when it loaded");
        var farmer = RaceCraftsGameTest.player(helper, 1.5, 11.5);
        farmer.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RaceCraftsGameTest.item(ID)));
        RaceCraftsGameTest.item(ID).use(level, farmer, InteractionHand.MAIN_HAND);
        helper.assertTrue(Steeds.of(farmer.getUUID()) == null && farmer.getVehicle() == null, "a non Human called a steed");
        var jug = human(helper, 5.5, 11.5);
        jug.addTag(foundry.mc.Juggernaut.TAG);
        helper.assertTrue(Steeds.summon(jug) == null, "the Juggernaut called a steed");
        jug.removeTag(foundry.mc.Juggernaut.TAG);
        helper.succeed();
    }
}
