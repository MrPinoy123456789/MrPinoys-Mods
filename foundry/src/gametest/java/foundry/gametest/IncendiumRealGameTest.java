package foundry.gametest;

import foundry.mc.IncendiumLoot;
import foundry.mc.IncendiumRevival;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

/**
 * Incendium's real item code, run by Foundry, with the cuts in place. These run only with the real Incendium jar on
 * the test server ({@code -PincendiumTestJar=<jar>}); otherwise each passes at once. Incendium's own clocks are cleared
 * first, so only Foundry runs its functions, as on the kingdom server.
 */
public final class IncendiumRealGameTest {
    private static final boolean REAL = Boolean.getBoolean("foundry.incendiumReal");
    private static final String[] CLOCKS = {"main", "2t", "1s", "7s", "1m", "wait_for_player"};

    private static void command(GameTestHelper helper, String command) {
        var server = helper.getLevel().getServer();
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
    }

    private static void clocksOff(GameTestHelper helper) {
        for (String c : CLOCKS) command(helper, "schedule clear incendium:clocks/" + c);
        IncendiumRevival.ignoreClocks();
    }

    @SuppressWarnings("removal")
    private static ServerPlayer shooter(GameTestHelper helper, String table, String name) {
        var player = helper.makeMockServerPlayerInLevel();
        var at = helper.absoluteVec(new net.minecraft.world.phys.Vec3(2.5, 2, 2.5));
        player.snapTo(at.x, at.y, at.z, 0f, 0f);
        var bow = IncendiumLoot.roll(helper.getLevel(), table, player);
        helper.assertTrue(bow != null && name.equals(IncendiumLoot.name(bow)), "Incendium rolled a real " + name);
        player.setItemInHand(InteractionHand.MAIN_HAND, bow);
        return player;
    }

    private static void score(GameTestHelper helper, ServerPlayer p, String objective, int value) {
        command(helper, "scoreboard players set " + p.getGameProfile().name() + " " + objective + " " + value);
    }

    private static boolean fireNear(GameTestHelper helper) {
        for (int x = -1; x <= 6; x++) {
            for (int y = 1; y <= 6; y++) {
                for (int z = -1; z <= 6; z++) {
                    if (helper.getBlockState(new BlockPos(x, y, z)).is(Blocks.FIRE)) return true;
                }
            }
        }
        return false;
    }

    /** Ragnarok let go too soon always calls lightning on the shooter: it must be the drawn kind. */
    @GameTest(maxTicks = 100)
    public void aRagnarokMisfireCallsOnlyDrawnLightning(GameTestHelper helper) {
        if (!REAL) {
            helper.succeed();
            return;
        }
        clocksOff(helper);
        var player = shooter(helper, "incendium:artifact/weapon/ragnarok", "ragnarok");
        // mock players share one score name, so the shot runs at once (Incendium's own shot function, as player/main calls it)
        score(helper, player, "in.ragnarok", 5);
        command(helper, "execute as " + player.getStringUUID() + " at @s run function incendium:item/ragnarok/shot");
        helper.runAfterDelay(3, () -> {
            var box = new AABB(helper.absolutePos(BlockPos.ZERO)).inflate(12);
            helper.assertTrue(helper.getLevel().getEntitiesOfClass(LightningBolt.class, box).isEmpty(), "no real bolt in the world");
            helper.assertTrue(player.isOnFire() || player.getHealth() < player.getMaxHealth(), "the misfire did strike the shooter");
        });
        helper.runAfterDelay(30, () -> {
            helper.assertFalse(fireNear(helper), "no fire on the ground");
            player.discard();
            helper.succeed();
        });
    }

    /** Trailblazer let go too soon drops five small fireballs on the shooter: they burn, the ground does not. */
    @GameTest(maxTicks = 100)
    public void aTrailblazerMisfireLightsNoBlock(GameTestHelper helper) {
        if (!REAL) {
            helper.succeed();
            return;
        }
        clocksOff(helper);
        var player = shooter(helper, "incendium:artifact/weapon/trailblazer", "trailblazer");
        score(helper, player, "in.trailblazer", 5);
        command(helper, "execute as " + player.getStringUUID() + " at @s run function incendium:item/trailblazer/shot");
        var box = new AABB(helper.absolutePos(BlockPos.ZERO)).inflate(8);
        var fireballs = helper.getLevel().getEntitiesOfClass(net.minecraft.world.entity.projectile.hurtingprojectile.SmallFireball.class, box);
        helper.assertTrue(!fireballs.isEmpty(), "Incendium's misfire dropped its fireballs");
        helper.assertTrue(fireballs.stream().allMatch(IncendiumRevival::tame), "every one is marked to place no fire");
        helper.runAfterDelay(40, () -> {
            helper.assertFalse(fireNear(helper), "no fire on the ground");
            player.discard();
            helper.succeed();
        });
    }

    /** Players holding Incendium items: what Foundry's Incendium pass costs a tick per player (logged, for the server check). */
    @GameTest(maxTicks = 200)
    public void tenHoldersCostLittle(GameTestHelper helper) {
        if (!REAL) {
            helper.succeed();
            return;
        }
        clocksOff(helper);
        String[][] items = {{"incendium:artifact/weapon/ragnarok", "ragnarok"}, {"incendium:artifact/weapon/trailblazer", "trailblazer"},
                {"incendium:artifact/weapon/firestorm", "firestorm"}, {"incendium:artifact/weapon/sentrys_wrath", "sentrys_wrath"},
                {"incendium:artifact/tool/hefty_pickaxe", "hefty_pickaxe"}};
        var players = new java.util.ArrayList<ServerPlayer>();
        for (int i = 0; i < 10; i++) players.add(shooter(helper, items[i % items.length][0], items[i % items.length][1]));
        helper.runAfterDelay(150, () -> {
            long nanos = IncendiumRevival.averageNanos();
            int online = Math.max(1, helper.getLevel().getServer().getPlayerList().getPlayerCount());
            foundry.mc.FoundryMod.LOG.info("Foundry test: Incendium pass with {} players online costs {} ms a tick on average ({} us a player)",
                    online, String.format("%.3f", nanos / 1e6), nanos / online / 1000);
            helper.assertTrue(nanos / online < 100_000, "under 0.1 ms a player a tick: " + nanos / online / 1000 + " us");
            players.forEach(ServerPlayer::discard);
            helper.succeed();
        });
    }
}
