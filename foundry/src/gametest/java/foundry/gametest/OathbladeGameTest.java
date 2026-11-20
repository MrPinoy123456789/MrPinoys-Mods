package foundry.gametest;

import foundry.mc.Combo;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;

/**
 * The Oathblade (two ability plan, owner 2026-11-14): left click is a three hit combo, full hits in a row within 1.5s
 * paying 15 on the third at rank III; hold right click is Quickdraw, a dash along the ground that cuts what it passes,
 * shorter and softer for a quick release, and stopped by walls.
 */
public final class OathbladeGameTest {
    private static Item item(String id) {
        return BuiltInRegistries.ITEM.getValue(Identifier.parse(id));
    }

    @SuppressWarnings("removal")
    private static ServerPlayer human(GameTestHelper helper, String id, double x, double z) {
        var player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        // a player whose client has not said it loaded the world cannot be hurt; this one has
        player.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        var at = helper.absoluteVec(new net.minecraft.world.phys.Vec3(x, 2, z));
        player.snapTo(at.x, at.y, at.z, 0f, 0f);
        TestPerms.grant(player, "race:aurelia");
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item(id)));
        return player;
    }

    private static Mob still(GameTestHelper helper, double x, double z) {
        // a husk: a zombie that does not burn in daylight, so its health moves only by what the test does
        Mob zombie = (Mob) helper.spawn(EntityTypes.HUSK, new net.minecraft.world.phys.Vec3(x, 2, z));
        zombie.setNoAi(true);
        return zombie;
    }

    /** One blow of the blade on {@code target}, begun with the swing meter at {@code scale} (1 is full). */
    private static void blow(ServerPlayer player, Mob target, float scale) {
        Combo.attacking(player, scale);
        var stack = player.getMainHandItem();
        stack.getItem().hurtEnemy(stack, target, player);
    }

    @GameTest(maxTicks = 60)
    public void threeFullHitsInARowPayOnTheThird(GameTestHelper helper) {
        String id = "kingdoms:aurelia_oathblade_3";
        var player = human(helper, id, 1.5, 1.5);
        Mob zombie = still(helper, 1.5, 3);
        float before = zombie.getHealth();
        blow(player, zombie, 1f);
        helper.assertValueEqual(Combo.count(player, id), 1, "the first full hit");
        blow(player, zombie, 1f);
        helper.assertValueEqual(Combo.count(player, id), 2, "the second");
        helper.assertTrue(zombie.getHealth() == before, "the first two add nothing to the blow");
        blow(player, zombie, 1f);
        helper.assertValueEqual(Combo.count(player, id), 3, "the third");
        float lost = before - zombie.getHealth();
        // the bonus counts armour since 2026-11-20 (owner: "have none of it ignore armour"): the husk's own 2 armour takes a little
        helper.assertTrue(lost >= 8.8f && lost <= 8.9f, "the third adds 9 to the blade's 6 (less the husk's 2 armour); it added " + lost);
        blow(player, zombie, 1f);
        helper.assertValueEqual(Combo.count(player, id), 1, "then it starts again at 1");
        helper.succeed();
    }

    /**
     * None of the Oathblade's damage ignores armour (owner, 2026-11-20: "have none of it ignore armour"): against a husk
     * in full netherite the third hit's bonus is what vanilla's armour rule leaves of 9, about 1.8, not the full 9 it
     * dealt as magic before; on all three ranks the bonus is a physical blow.
     */
    @GameTest(maxTicks = 60)
    public void theThirdHitsBonusCountsArmour(GameTestHelper helper) {
        String id = "kingdoms:aurelia_oathblade_3";
        var player = human(helper, id, 1.5, 1.5);
        Mob zombie = still(helper, 1.5, 3);
        zombie.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(net.minecraft.world.item.Items.NETHERITE_HELMET));
        zombie.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, new ItemStack(net.minecraft.world.item.Items.NETHERITE_CHESTPLATE));
        zombie.setItemSlot(net.minecraft.world.entity.EquipmentSlot.LEGS, new ItemStack(net.minecraft.world.item.Items.NETHERITE_LEGGINGS));
        zombie.setItemSlot(net.minecraft.world.entity.EquipmentSlot.FEET, new ItemStack(net.minecraft.world.item.Items.NETHERITE_BOOTS));
        // a mob takes on worn armour's points on its next tick
        helper.runAfterDelay(2, () -> {
            float before = zombie.getHealth();
            for (int i = 0; i < 3; i++) blow(player, zombie, 1f);
            float lost = before - zombie.getHealth();
            float expected = net.minecraft.world.damagesource.CombatRules.getDamageAfterAbsorb(zombie, 9f,
                    zombie.level().damageSources().playerAttack(player), (float) zombie.getArmorValue(),
                    (float) zombie.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR_TOUGHNESS));
            helper.assertTrue(zombie.getArmorValue() >= 20 && Math.abs(lost - expected) < 0.05f && lost < 3f,
                    "in full netherite (armour " + zombie.getArmorValue() + ") the bonus should be " + expected + " after armour, it took " + lost);
            helper.succeed();
        });
        for (int rank = 1; rank <= 3; rank++) {
            var def = foundry.mc.FoundryMod.loaded().items().get(foundry.core.Ident.parse("kingdoms:aurelia_oathblade_" + rank));
            boolean allPhysical = def.mechanics().stream().flatMap(m -> m.actions().stream())
                    .filter(a -> a.type().equals("damage")).allMatch(a -> Boolean.parseBoolean(a.param("physical", "false"))
                            && a.decimalParam("pierce", 0) == 0);
            helper.assertTrue(allPhysical, "Oathblade " + rank + " has damage that ignores armour");
        }
    }

    @GameTest(maxTicks = 60)
    public void aRankOneThirdHitAddsSix(GameTestHelper helper) {
        String id = "kingdoms:aurelia_oathblade_1";
        var player = human(helper, id, 1.5, 1.5);
        Mob zombie = still(helper, 1.5, 3);
        float before = zombie.getHealth();
        for (int i = 0; i < 3; i++) blow(player, zombie, 1f);
        float lost = before - zombie.getHealth();
        helper.assertTrue(lost >= 5.85f && lost <= 5.95f, "rank I's third adds 6 to its 5 (less the husk's 2 armour); it added " + lost);
        helper.succeed();
    }

    @GameTest(maxTicks = 60)
    public void aWeakHitBreaksTheCombo(GameTestHelper helper) {
        String id = "kingdoms:aurelia_oathblade_3";
        var player = human(helper, id, 1.5, 1.5);
        Mob zombie = still(helper, 1.5, 3);
        blow(player, zombie, 1f);
        blow(player, zombie, 1f);
        float before = zombie.getHealth();
        blow(player, zombie, 0.5f);
        helper.assertValueEqual(Combo.count(player, id), 0, "a hit before the arm is back counts nothing and breaks it");
        helper.assertTrue(zombie.getHealth() == before, "so it pays nothing");
        blow(player, zombie, 1f);
        helper.assertValueEqual(Combo.count(player, id), 1, "the next full hit starts again");
        helper.succeed();
    }

    @GameTest(maxTicks = 80)
    public void theComboRunsOutAfterASecondAndAHalf(GameTestHelper helper) {
        String id = "kingdoms:aurelia_oathblade_3";
        var player = human(helper, id, 1.5, 1.5);
        Mob zombie = still(helper, 1.5, 3);
        blow(player, zombie, 1f);
        blow(player, zombie, 1f);
        helper.runAfterDelay(25, () -> {
            helper.assertValueEqual(Combo.count(player, id), 2, "still up inside the window");
            helper.runAfterDelay(10, () -> {
                helper.assertValueEqual(Combo.count(player, id), 0, "gone once 1.5s pass with no hit");
                helper.succeed();
            });
        });
    }

    @GameTest(maxTicks = 40)
    public void puttingTheBladeAwayBreaksTheCombo(GameTestHelper helper) {
        String id = "kingdoms:aurelia_oathblade_3";
        var player = human(helper, id, 1.5, 1.5);
        Mob zombie = still(helper, 1.5, 3);
        blow(player, zombie, 1f);
        blow(player, zombie, 1f);
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        helper.runAfterDelay(2, () -> {
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item(id)));
            helper.assertValueEqual(Combo.count(player, id), 0, "a blade put away loses its combo");
            helper.succeed();
        });
    }

    @GameTest(maxTicks = 40)
    public void beingHitDoesNotBreakTheCombo(GameTestHelper helper) {
        String id = "kingdoms:aurelia_oathblade_3";
        var player = human(helper, id, 1.5, 1.5);
        Mob zombie = still(helper, 1.5, 3);
        blow(player, zombie, 1f);
        blow(player, zombie, 1f);
        player.hurtServer(helper.getLevel(), helper.getLevel().damageSources().mobAttack(zombie), 2f);
        helper.runAfterDelay(2, () -> {
            helper.assertValueEqual(Combo.count(player, id), 2, "a blow taken leaves the count alone");
            helper.succeed();
        });
    }

    /** Ticks for a newly offered draw to settle on the client (Charging.SETTLE_TICKS) with room to spare. */
    private static final int SETTLES = 8;

    /**
     * Stands in for the client: a mock player has none, and a pushed player is moved by its client. Each tick it moves by
     * its motion, with walls in the way, and the ground slows it as walking would.
     */
    private static void moveLikeAClient(GameTestHelper helper, ServerPlayer player) {
        helper.onEachTick(() -> {
            var v = player.getDeltaMovement();
            player.move(net.minecraft.world.entity.MoverType.SELF, new net.minecraft.world.phys.Vec3(v.x, 0, v.z));
            player.setDeltaMovement(v.x * 0.546, 0, v.z * 0.546);
        });
    }

    @GameTest(maxTicks = 100)
    public void aFullQuickdrawCutsEverythingOnThePathAndStopsAtAWall(GameTestHelper helper) {
        // a wall two blocks tall across the path, 9 blocks ahead
        for (int x = 0; x < 4; x++) {
            helper.setBlock(new BlockPos(x, 2, 9), Blocks.STONE);
            helper.setBlock(new BlockPos(x, 3, 9), Blocks.STONE);
        }
        var player = human(helper, "kingdoms:aurelia_oathblade_1", 1.5, 0.5);
        Mob near = still(helper, 1.5, 2.5);
        Mob far = still(helper, 1.8, 6.5);
        float nearBefore = near.getHealth(), farBefore = far.getHealth();
        double startZ = player.getZ();
        var blade = item("kingdoms:aurelia_oathblade_1");
        moveLikeAClient(helper, player);
        player.setShiftKeyDown(true);
        helper.runAfterDelay(SETTLES, () -> {
            blade.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
            helper.assertTrue(player.isUsingItem(), "a right click starts the draw");
            helper.runAfterDelay(22, () -> {
                blade.releaseUsing(player.getMainHandItem(), helper.getLevel(), player, 0);
                player.stopUsingItem();
                helper.assertTrue(foundry.mc.Quickdraw.dashing(player.getUUID()), "letting go starts the dash");
                helper.runAfterDelay(16, () -> {
                    double went = player.getZ() - startZ;
                    double wallFace = helper.absoluteVec(new net.minecraft.world.phys.Vec3(0, 0, 9)).z;
                    helper.assertTrue(went > 7 && player.getZ() + 0.3 <= wallFace + 1e-6, "the dash runs into the wall and stops, went "
                            + went + " to " + player.getZ() + ", wall at " + wallFace);
                    helper.assertTrue(nearBefore - near.getHealth() >= 5.9f && farBefore - far.getHealth() >= 5.9f,
                            "both zombies on the path are cut for the full 6, they lost " + (nearBefore - near.getHealth())
                                    + " and " + (farBefore - far.getHealth()));
                    helper.assertTrue(near.hasEffect(MobEffects.SLOWNESS) && far.hasEffect(MobEffects.SLOWNESS), "and slowed");
                    helper.assertTrue(player.getHealth() == player.getMaxHealth(), "the dash never cuts its owner");
                    helper.succeed();
                });
            });
        });
    }

    @GameTest(maxTicks = 100)
    public void aFullQuickdrawGoesTenBlocksOnOpenGround(GameTestHelper helper) {
        // the test area is 8 blocks across, so the 10 block dash runs corner to corner
        var player = human(helper, "kingdoms:aurelia_oathblade_1", 0.4, 0.4);
        player.setYRot(-45f);
        var start = player.position();
        var blade = item("kingdoms:aurelia_oathblade_1");
        moveLikeAClient(helper, player);
        player.setShiftKeyDown(true);
        helper.runAfterDelay(SETTLES, () -> {
            blade.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
            helper.runAfterDelay(22, () -> {
                blade.releaseUsing(player.getMainHandItem(), helper.getLevel(), player, 0);
                player.stopUsingItem();
                helper.runAfterDelay(16, () -> {
                    double went = player.position().subtract(start).horizontalDistance();
                    helper.assertTrue(went >= 9.8 && went <= 11, "a full draw dashes about 10 blocks, went " + went);
                    helper.succeed();
                });
            });
        });
    }

    @GameTest(maxTicks = 100)
    public void aQuickReleaseGoesShortAndSoftAndTooQuickDoesNothing(GameTestHelper helper) {
        var player = human(helper, "kingdoms:aurelia_oathblade_1", 1.5, 0.5);
        Mob zombie = still(helper, 1.5, 2.5);
        float before = zombie.getHealth();
        double startZ = player.getZ();
        var blade = item("kingdoms:aurelia_oathblade_1");
        moveLikeAClient(helper, player);
        player.setShiftKeyDown(true);
        helper.runAfterDelay(SETTLES, () -> {
            blade.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
            helper.runAfterDelay(2, () -> {
                blade.releaseUsing(player.getMainHandItem(), helper.getLevel(), player, 0);
                player.stopUsingItem();
                helper.assertTrue(!foundry.mc.Quickdraw.dashing(player.getUUID()) && zombie.getHealth() == before,
                        "let go before a quarter second, nothing happens: dashing " + foundry.mc.Quickdraw.dashing(player.getUUID())
                                + ", zombie " + zombie.getHealth() + " of " + before + ", casting " + foundry.mc.Charging.casting(player.getUUID()));
                blade.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
                helper.runAfterDelay(6, () -> {
                    blade.releaseUsing(player.getMainHandItem(), helper.getLevel(), player, 0);
                    player.stopUsingItem();
                    helper.runAfterDelay(12, () -> {
                        double went = player.getZ() - startZ;
                        // 6 ticks of the 10 tick draw (0.5s since 2026-11-14), past the 5 tick least: a fifth of the
                        // way from 3 blocks to 10, and from half the cut to all of it
                        helper.assertTrue(went >= 2.9 && went <= 5.2, "a quick release dashes about 4 blocks, went " + went);
                        float lost = before - zombie.getHealth();
                        helper.assertTrue(lost >= 2.9f && lost < 4.5f, "and cuts for a little over half, lost " + lost);
                        helper.succeed();
                    });
                });
            });
        });
    }

    @GameTest(maxTicks = 40)
    public void noQuickdrawWhileRiding(GameTestHelper helper) {
        var player = human(helper, "kingdoms:aurelia_oathblade_1", 1.5, 1.5);
        var boat = helper.spawn(EntityTypes.OAK_BOAT, new net.minecraft.world.phys.Vec3(1.5, 2, 1.5));
        player.startRiding(boat, true, false);
        helper.assertTrue(player.isPassenger(), "the player is seated");
        player.setShiftKeyDown(true);
        item("kingdoms:aurelia_oathblade_1").use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
        helper.assertTrue(!player.isUsingItem() && !foundry.mc.Charging.casting(player.getUUID()), "no draw starts while riding");
        helper.succeed();
    }

    @GameTest(maxTicks = 40)
    public void aHoldThatEndsWithoutAReleaseIsForgotten(GameTestHelper helper) {
        var player = human(helper, "kingdoms:aurelia_oathblade_1", 1.5, 1.5);
        player.setShiftKeyDown(true);
        helper.runAfterDelay(SETTLES, () -> {
            item("kingdoms:aurelia_oathblade_1").use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
            helper.assertTrue(foundry.mc.Charging.holding(player.getUUID()), "the draw is a hold");
            // switching slot mid draw stops the use with no release
            player.stopUsingItem();
            helper.runAfterDelay(4, () -> {
                helper.assertTrue(!foundry.mc.Charging.holding(player.getUUID()), "a hold dropped without a release is forgotten");
                helper.succeed();
            });
        });
    }

    /** Sneak and right click while sprinting: the Human slide and the Quickdraw draw both start, in the same tick. */
    @GameTest(maxTicks = 60)
    public void aSlideAndAQuickdrawDrawStartTogether(GameTestHelper helper) {
        var player = human(helper, "kingdoms:aurelia_oathblade_1", 1.5, 1.5);
        player.setShiftKeyDown(true);
        helper.runAfterDelay(SETTLES, () -> {
            var slide = foundry.core.RaceTraits.Slide.DEFAULT;
            foundry.mc.HumanSlide.slide(player, slide);
            var blade = item("kingdoms:aurelia_oathblade_1");
            blade.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
            var v = player.getDeltaMovement();
            helper.assertTrue(Math.abs(v.z - slide.speed()) < 1e-6, "the slide keeps its push: " + v);
            helper.assertTrue(player.isUsingItem() && foundry.mc.Charging.holding(player.getUUID()), "and the draw has started");
            helper.succeed();
        });
    }

    /**
     * The sword is offered as drawable (the bow pose) while a right click would draw: Quickdraw is its only right click
     * since 2026-11-14, so standing or sneaking, with Quickdraw off recharge.
     */
    @GameTest(maxTicks = 60)
    public void theDrawIsOfferedStandingOrSneaking(GameTestHelper helper) {
        var player = human(helper, "kingdoms:aurelia_oathblade_1", 1.5, 1.5);
        helper.runAfterDelay(SETTLES, () -> {
            helper.assertTrue(foundry.mc.Charging.drawSettled(player, "kingdoms:aurelia_oathblade_1"), "standing, the sword can be drawn");
            player.setShiftKeyDown(true);
            helper.runAfterDelay(SETTLES, () -> {
                helper.assertTrue(foundry.mc.Charging.drawSettled(player, "kingdoms:aurelia_oathblade_1"), "sneaking, too");
                helper.succeed();
            });
        });
    }

    /** A right click before the client was offered the draw: no hold that would never end, a cast that fires itself. */
    @GameTest(maxTicks = 80)
    public void aDrawPressedBeforeTheClientCanDrawCastsInstead(GameTestHelper helper) {
        var player = human(helper, "kingdoms:aurelia_oathblade_1", 0.4, 0.4);
        player.setYRot(-45f);
        var start = player.position();
        moveLikeAClient(helper, player);
        // pressed in the first tick, before any drawable copy reached the client
        item("kingdoms:aurelia_oathblade_1").use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
        helper.assertTrue(!player.isUsingItem() && foundry.mc.Charging.casting(player.getUUID()), "the press becomes a cast");
        helper.runAfterDelay(36, () -> {
            double went = player.position().subtract(start).horizontalDistance();
            helper.assertTrue(went > 9.5, "which dashes at full charge by itself, went " + went);
            helper.succeed();
        });
    }
}
