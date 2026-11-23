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
     * No attribute swapping with Incendium weapons (owner, 2026-11-23): a hit in the tick of a swap with an Incendium item
     * on either side is cancelled, either way round; a real Witherblade hit lands, a swap with no Incendium item in it still
     * hits, and a Breach mace swapped onto a sword's swing breaches as in vanilla.
     */
    @GameTest(maxTicks = 40)
    public void anIncendiumSwapHitIsCancelled(GameTestHelper helper) {
        var player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        player.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        var at = helper.absoluteVec(new Vec3(1.5, 2, 1.5));
        player.snapTo(at.x, at.y, at.z, 0f, 0f);
        var blade = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.NETHERITE_SWORD);
        var tag = new net.minecraft.nbt.CompoundTag();
        var inc = new net.minecraft.nbt.CompoundTag();
        inc.putString("item", "witherblade");
        tag.put("incendium", inc);
        blade.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(tag));
        var sword = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_SWORD);
        var axe = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_AXE);
        var last = ((foundry.mixin.LastEquipment) player).foundry$lastEquipment();
        Object[][] cases = {
            {blade, sword, false, "the Witherblade in force, another sword in hand"},
            {sword, blade, false, "another sword in force, the Witherblade in hand"},
            {blade, blade, true, "the Witherblade really in force"},
            {axe, sword, true, "a swap with no Incendium item"},
        };
        var zombies = new java.util.ArrayList<Mob>();
        for (int i = 0; i < cases.length; i++) zombies.add(still(helper, EntityTypes.ZOMBIE, 2.5, 1.5 + i));
        helper.runAfterDelay(5, () -> {
            for (int i = 0; i < cases.length; i++) {
                var c = cases[i];
                var z = zombies.get(i);
                last.put(net.minecraft.world.entity.EquipmentSlot.MAINHAND, ((net.minecraft.world.item.ItemStack) c[0]).copy());
                player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ((net.minecraft.world.item.ItemStack) c[1]).copy());
                // zombies burn in the test world's daylight, which leaves them briefly hit-proof: clear that first
                z.clearFire();
                z.damageCooldownTime = 0;
                float before = z.getHealth();
                player.attack(z);
                boolean landed = z.getHealth() < before;
                helper.assertTrue(landed == (Boolean) c[2], c[3] + (landed ? ": the hit landed" : ": the hit did nothing"));
                z.discard();
            }
            // Breach is vanilla again: a Breach IV mace in hand breaches whatever was in force
            var level = helper.getLevel();
            var mace = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.MACE);
            mace.enchant(level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                    .getOrThrow(net.minecraft.world.item.enchantment.Enchantments.BREACH), 4);
            last.put(net.minecraft.world.entity.EquipmentSlot.MAINHAND, sword.copy());
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, mace);
            var target = still(helper, EntityTypes.ZOMBIE, 4.5, 1.5);
            float cut = net.minecraft.world.item.enchantment.EnchantmentHelper.modifyArmorEffectiveness(level, player.getMainHandItem(), target,
                    level.damageSources().playerAttack(player), 1f);
            helper.assertTrue(Math.abs(cut - 0.4f) < 1e-4, "a Breach mace swap is vanilla again: " + cut);
            target.discard();
            helper.succeed();
        });
    }
}
