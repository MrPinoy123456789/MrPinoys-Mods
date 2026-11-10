package foundry.gametest;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Running Incendium's own item code again (IncendiumRevival), with the cuts that keep it from griefing. Incendium is
 * not installed here: small stand ins under src/gametest/resources/data/incendium switch the revival on, and the
 * commands below are the ones Incendium's functions use.
 */
public final class IncendiumGameTest {
    private static void run(GameTestHelper helper, String command) {
        var server = helper.getLevel().getServer();
        try {
            int result = server.getCommands().getDispatcher().execute(command, server.createCommandSourceStack().withSuppressedOutput());
            helper.assertTrue(result > 0, "the command ran: " + command);
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            throw helper.assertionException("the command failed: " + command + " (" + e.getMessage() + ")");
        }
    }

    private static String at(GameTestHelper helper, double x, double y, double z) {
        Vec3 v = helper.absoluteVec(new Vec3(x, y, z));
        return String.format(java.util.Locale.ROOT, "%.3f %.3f %.3f", v.x, v.y, v.z);
    }

    private static <T extends Mob> T still(GameTestHelper helper, EntityType<T> type, double x, double z) {
        T mob = helper.spawn(type, new Vec3(x, 2, z));
        mob.setNoAi(true);
        return mob;
    }

    private static boolean fireNear(GameTestHelper helper) {
        for (int x = 0; x <= 4; x++) {
            for (int y = 1; y <= 4; y++) {
                for (int z = 0; z <= 4; z++) {
                    if (helper.getBlockState(new BlockPos(x, y, z)).is(Blocks.FIRE)) return true;
                }
            }
        }
        return false;
    }

    /** A summoned bolt is drawn: it hurts and burns a mob in the box, converts nothing, and is never in the world. */
    @GameTest
    public void aSummonedBoltIsDrawnNotPlaced(GameTestHelper helper) {
        var husk = still(helper, EntityTypes.HUSK, 2.5, 2.5);
        var pig = still(helper, EntityTypes.PIG, 1.5, 2.5);
        helper.runAfterDelay(2, () -> {
            float before = husk.getHealth();
            run(helper, "summon lightning_bolt " + at(helper, 2.5, 2, 2.5));
            var box = new AABB(helper.absolutePos(BlockPos.ZERO)).inflate(8);
            helper.assertTrue(helper.getLevel().getEntitiesOfClass(LightningBolt.class, box).isEmpty(), "no real bolt is in the world");
            helper.assertTrue(husk.getHealth() < before, "the husk was struck: " + husk.getHealth());
            helper.assertTrue(husk.isOnFire(), "and set alight");
        });
        helper.runAfterDelay(12, () -> {
            helper.assertTrue(pig.isAlive() && !pig.isRemoved(), "the pig was not turned into a zombified piglin");
            helper.assertFalse(fireNear(helper), "no fire on the ground");
            helper.succeed();
        });
    }

    /** An ownerless small fireball from a command burns what it hits but sets no block alight. */
    @GameTest
    public void aSummonedFireballLightsNoBlock(GameTestHelper helper) {
        run(helper, "summon small_fireball " + at(helper, 2.5, 3.5, 2.5) + " {Motion:[0.0,-0.9,0.0]}");
        helper.runAfterDelay(20, () -> {
            helper.assertFalse(fireNear(helper), "no fire where it landed");
            helper.succeed();
        });
    }

    /** A data command cannot charge a creeper (Ragnarok's bolt did). */
    @GameTest
    public void aDataCommandChargesNoCreeper(GameTestHelper helper) {
        Creeper creeper = still(helper, EntityTypes.CREEPER, 2.5, 2.5);
        run(helper, "data merge entity " + creeper.getStringUUID() + " {powered:1b}");
        helper.assertFalse(creeper.isPowered(), "still uncharged");
        helper.succeed();
    }

    /** An entity Incendium tags in.ticking_entity runs Incendium's per tick code, found when tagged, not by a search. */
    @GameTest
    public void aTaggedEntityRunsIncendiumsTick(GameTestHelper helper) {
        if (Boolean.getBoolean("foundry.incendiumReal")) {
            // the stand in tick is left out when the real Incendium runs (IncendiumRealGameTest covers that)
            helper.succeed();
            return;
        }
        var board = helper.getLevel().getServer().getScoreboard();
        if (board.getObjective("foundry.ticked") == null) run(helper, "scoreboard objectives add foundry.ticked dummy");
        var objective = board.getObjective("foundry.ticked");
        var marker = helper.spawn(EntityTypes.MARKER, new Vec3(1.5, 2, 1.5));
        var plain = helper.spawn(EntityTypes.MARKER, new Vec3(3.5, 2, 3.5));
        run(helper, "tag " + marker.getStringUUID() + " add in.ticking_entity");
        helper.assertTrue(marker.entityTags().contains(foundry.mc.IncendiumRevival.LIVE), "stamped as made now");
        helper.runAfterDelay(5, () -> {
            var ticked = board.getPlayerScoreInfo(marker, objective);
            helper.assertTrue(ticked != null && ticked.value() >= 3, "the tagged marker ran Incendium's tick: " + (ticked == null ? 0 : ticked.value()));
            helper.assertTrue(board.getPlayerScoreInfo(plain, objective) == null, "an untagged one did not");
            marker.discard();
            plain.discard();
            helper.succeed();
        });
    }
    /**
     * A swing made in the same tick as a swap off the Greatsword of Sacrifice still deals its damage, so it still costs
     * the wielder (2026-11-09): Foundry runs Incendium's drain for it. A hit with the Greatsword really in hand is left to
     * Incendium, so Foundry never charges it twice.
     */
    @GameTest(maxTicks = 40)
    public void aGreatswordSwapStillPaysThePrice(GameTestHelper helper) {
        var player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        player.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        var at = helper.absoluteVec(new Vec3(1.5, 2, 1.5));
        player.snapTo(at.x, at.y, at.z, 0f, 0f);
        var first = still(helper, EntityTypes.ZOMBIE, 2.5, 1.5);
        var second = still(helper, EntityTypes.ZOMBIE, 1.5, 2.5);
        var sword = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.NETHERITE_SWORD);
        var tag = new net.minecraft.nbt.CompoundTag();
        var inc = new net.minecraft.nbt.CompoundTag();
        inc.putString("item", "greatsword_of_sacrifice");
        tag.put("incendium", inc);
        sword.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(tag));
        var last = ((foundry.mixin.LastEquipment) player).foundry$lastEquipment();
        helper.runAfterDelay(5, () -> {
            // the Greatsword's attributes are in force, but a stick is in hand: the swap trick
            last.put(net.minecraft.world.entity.EquipmentSlot.MAINHAND, sword.copy());
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STICK));
            // zombies burn in the daylight of the test world, and a burn leaves them briefly hit-proof, which would eat this
            // stick's blow; clear that first so the test is about the swap, not the sun
            first.clearFire();
            first.damageCooldownTime = 0;
            player.attack(first);
            helper.assertTrue(player.entityTags().contains("foundry_test_sacrificed"), "a swap off the Greatsword dodged its price");
            player.removeTag("foundry_test_sacrificed");
            // really holding it: Incendium's own advancement pays, so Foundry stays out
            last.put(net.minecraft.world.entity.EquipmentSlot.MAINHAND, sword.copy());
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, sword.copy());
            second.clearFire();
            second.damageCooldownTime = 0;
            player.attack(second);
            helper.assertFalse(player.entityTags().contains("foundry_test_sacrificed"), "Foundry charged a real Greatsword hit too");
            first.discard();
            second.discard();
            helper.succeed();
        });
    }
}
