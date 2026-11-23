package charter.gametest;

import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.season.JuggernautWorld;
import charter.season.juggernaut.Juggernaut;
import charter.season.juggernaut.JuggernautBook;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;

/**
 * Juggernaut in a real world (owner, 2026-11-19): the host waits as the target with no clock, a real player kill of the
 * host starts it and buffs the killer (more health, more damage, glowing, the bar and the marker), a death with nobody
 * behind it hands the title back to the host, the round refuses claimed land, and stopping takes everything off. The
 * rules' clock (bell, overtime, the cap) is JuggernautTest's. The whole round runs inside this test's single tick.
 */
public final class JuggernautGameTest {

    @GameTest(maxTicks = 100)
    public void aKillPassesTheTitleAndTheBuff(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            CharterRuntime rt = kit.rt;
            JuggernautBook j = rt.state.season.juggernaut;
            helper.assertTrue(!j.running, "A Juggernaut round is already running in the test world");
            ServerPlayer host = kit.faction("JugHost");
            ServerPlayer anna = kit.faction("JugAnna");
            ServerPlayer bob = kit.faction("JugBob");
            kit.keep(anna);
            // A mock player takes no hit until its client says it has loaded (as in BattleGameTest).
            host.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
            anna.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
            BlockPos spot = kit.pos(-8, 0);
            try {
                helper.assertTrue(JuggernautWorld.startRefusal(rt, host, kit.level, kit.nexusPos()) != null, "A round started on claimed land");
                helper.assertTrue(JuggernautWorld.startRefusal(rt, host, kit.level, spot) == null, "A round was refused in the wild");
                helper.assertTrue(Juggernaut.start(j, rt.knobs, rt.clock.now(), new PlayerId(host.getUUID()),
                        charter.mc.land.Protection.dimension(kit.level), spot.getX(), spot.getY(), spot.getZ(), 20) == null, "The round did not start");
                host.teleportTo(spot.getX() + 1.5, spot.getY(), spot.getZ() + 0.5);
                anna.teleportTo(spot.getX() - 1.5, spot.getY(), spot.getZ() + 0.5);
                JuggernautWorld.tend(kit.server);
                helper.assertTrue(j.waiting && j.bellAt == 0, "The clock started before the host died");
                helper.assertTrue(JuggernautWorld.bar() != null && JuggernautWorld.bar().getPlayers().contains(anna), "A player in the area has no bar");
                String waiting = JuggernautWorld.barText(rt, j, rt.clock.now());
                helper.assertTrue(waiting.startsWith("Kill "), "The waiting bar does not ask for the host: " + waiting);
                helper.assertTrue(host.hasGlowingTag() && host.getMaxHealth() == 40f, "The host is not dressed as the Juggernaut: " + host.getMaxHealth());
                helper.assertTrue(JuggernautWorld.marked(anna), "The Juggernaut is not on the locator bar");
                helper.assertTrue(JuggernautWorld.plainKill(anna, host), "A kill of the Juggernaut in the area could be a capture down");

                // A real kill of the host: the clock starts and Anna holds it, healed and buffed.
                host.hurtServer(kit.level, kit.level.damageSources().playerAttack(anna), 1000f);
                helper.assertTrue(host.isDeadOrDying(), "The host did not die");
                helper.assertTrue(new PlayerId(anna.getUUID()).equals(j.holder) && !j.waiting && j.bellAt > 0, "The kill did not pass the title: " + j.holder);
                helper.assertTrue(anna.getMaxHealth() == 40f && anna.getHealth() == 40f, "The new Juggernaut was not healed to 20 hearts: " + anna.getHealth());
                var damage = anna.getAttribute(Attributes.ATTACK_DAMAGE);
                helper.assertTrue(damage.getModifier(JuggernautWorld.DAMAGE) != null && damage.getModifier(JuggernautWorld.DAMAGE).amount() == 0.5,
                        "The new Juggernaut has no damage bonus");
                helper.assertTrue(anna.hasGlowingTag(), "The new Juggernaut does not glow");
                // Owner, 2026-11-20: a quarter bigger, a fifth more reach, and red on every client.
                helper.assertTrue(Math.abs(anna.getScale() - 1.25f) < 0.001f, "The new Juggernaut is not a quarter bigger: " + anna.getScale());
                var reach = anna.getAttribute(Attributes.ENTITY_INTERACTION_RANGE);
                helper.assertTrue(reach.getModifier(JuggernautWorld.REACH) != null && reach.getModifier(JuggernautWorld.REACH).amount() == 0.2,
                        "The new Juggernaut has no extra reach");
                helper.assertTrue(anna.getAttribute(Attributes.BLOCK_INTERACTION_RANGE).getModifiers().stream()
                        .noneMatch(m -> m.id().getPath().startsWith("juggernaut")), "Block reach changed");
                helper.assertTrue(JuggernautWorld.shownRed(anna.getUUID()) && !JuggernautWorld.shownRed(host.getUUID()), "The new Juggernaut is not shown red");
                var redTeam = charter.mc.season.JuggernautWorld.redTeam(kit.server, anna);
                helper.assertTrue(redTeam.getColor().orElse(null) == net.minecraft.world.scores.TeamColor.RED && redTeam.getPlayers().contains(anna.getScoreboardName()),
                        "The red team is not red or misses the Juggernaut");
                var real = kit.server.getScoreboard().getPlayersTeam(anna.getScoreboardName());
                helper.assertTrue(real == null || real.getPlayerPrefix().equals(redTeam.getPlayerPrefix()), "The red team dropped the kingdom tag");
                helper.assertTrue(Math.abs(host.getScale() - 1f) < 0.001f, "The old Juggernaut kept the size: " + host.getScale());
                helper.assertTrue(host.getAttribute(Attributes.MAX_HEALTH).getModifier(JuggernautWorld.HEALTH) == null && !host.hasGlowingTag(),
                        "The host kept the buff");
                JuggernautWorld.tend(kit.server);
                String bar = JuggernautWorld.barText(rt, j, rt.clock.now());
                helper.assertTrue(bar.contains(" | Jugg: "), "The bar does not show the Juggernaut: " + bar);
                helper.assertTrue(bar.length() <= 66, "The bar is too long for Bedrock: " + bar.length() + " " + bar);

                // The Juggernaut can't cross onto new land (owner, 2026-11-20): from the wild onto a keep, they are put back.
                JuggernautWorld.hold(kit.server);
                helper.assertTrue(String.valueOf(JuggernautWorld.heldTo(anna.getUUID())).endsWith("|wild"),
                        "The new Juggernaut is not held to the wild: " + JuggernautWorld.heldTo(anna.getUUID()));
                net.minecraft.world.phys.Vec3 before = anna.position();
                BlockPos keep = kit.nexusPos();
                anna.teleportTo(keep.getX() + 2.5, keep.getY(), keep.getZ() + 0.5);
                JuggernautWorld.hold(kit.server);
                helper.assertTrue(anna.position().distanceToSqr(before) < 1, "The Juggernaut walked onto a keep: " + anna.position());
                helper.assertTrue(new PlayerId(anna.getUUID()).equals(j.holder), "Crossing onto a keep cost the title");
                // Far off in the wild is the same land: no circle any more.
                anna.teleportTo(spot.getX() - 20.5, spot.getY(), spot.getZ() + 0.5);
                JuggernautWorld.hold(kit.server);
                helper.assertTrue(Math.abs(anna.getX() - (spot.getX() - 20.5)) < 0.01, "The Juggernaut was held to a circle in the wild");
                anna.teleportTo(before.x, before.y, before.z);

                standAndFight(helper, kit, anna, bob);

                // Lava with nobody behind it: back to the host, the clock still running.
                anna.hurtServer(kit.level, kit.level.damageSources().lava(), 1000f);
                helper.assertTrue(new PlayerId(host.getUUID()).equals(j.holder), "A death with no killer did not go back to the host: " + j.holder);
                helper.assertTrue(j.running && !j.waiting, "The clock stopped");
                helper.assertTrue(anna.getAttribute(Attributes.MAX_HEALTH).getModifier(JuggernautWorld.HEALTH) == null && !anna.hasGlowingTag(),
                        "The old Juggernaut kept the buff");
                helper.assertTrue(Math.abs(anna.getScale() - 1f) < 0.001f && anna.getAttribute(Attributes.ENTITY_INTERACTION_RANGE).getModifier(JuggernautWorld.REACH) == null,
                        "The old Juggernaut kept the size or reach: " + anna.getScale());
                helper.assertTrue(!JuggernautWorld.shownRed(anna.getUUID()), "The old Juggernaut is still shown red");
                helper.assertTrue(!anna.entityTags().contains(JuggernautWorld.TAG), "The old Juggernaut kept the tag");

                Juggernaut.stop(j, rt.clock.now());
                JuggernautWorld.tend(kit.server);
                helper.assertTrue(JuggernautWorld.bar() == null, "The bar stayed after the round");
                helper.assertTrue(!JuggernautWorld.marked(anna), "The marker stayed after the round");
                helper.assertTrue(host.getAttribute(Attributes.MAX_HEALTH).getModifier(JuggernautWorld.HEALTH) == null && !host.hasGlowingTag(),
                        "The buff stayed after the round");
                helper.assertTrue(!JuggernautWorld.shownRed(host.getUUID()) && Math.abs(host.getScale() - 1f) < 0.001f, "The red or the size stayed after the round");
            } finally {
                if (j.running) Juggernaut.stop(j, rt.clock.now());
                JuggernautWorld.tend(kit.server);
                rt.state.season.juggernaut = new JuggernautBook();
            }
        }
        helper.succeed();
    }

    /**
     * Owner, 2026-11-21: "The juggernaut as it sounds should be fighting not running". The Juggernaut (anna) can't glide,
     * pearl, eat chorus fruit, ride or teleport by command; bob, another fighter in the round, still can.
     */
    /** Marks a mock player as standing in water, the flag the game sets each tick, so a Riptide trident may spin. */
    private static void wet(ServerPlayer p, boolean wet) {
        try {
            var field = net.minecraft.world.entity.Entity.class.getDeclaredField("wasTouchingWater");
            field.setAccessible(true);
            field.setBoolean(p, wet);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Could not mark a mock player wet", e);
        }
    }

    private static void standAndFight(GameTestHelper helper, LandKit kit, ServerPlayer anna, ServerPlayer bob) {
        net.minecraft.world.phys.Vec3 home = anna.position();
        bob.teleportTo(home.x + 3, home.y, home.z);
        for (ServerPlayer p : java.util.List.of(anna, bob)) {
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        }

        // Gliding: an elytra on, in the air.
        for (ServerPlayer p : java.util.List.of(anna, bob)) {
            p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ELYTRA));
            p.teleportTo(p.getX(), p.getY() + 10, p.getZ());
            p.setOnGround(false);
        }
        helper.assertTrue(!anna.tryToStartFallFlying() && !anna.isFallFlying(), "The Juggernaut started a glide");
        helper.assertTrue(bob.tryToStartFallFlying() && bob.isFallFlying(), "Another fighter could not glide");
        anna.startFallFlying();
        helper.assertTrue(JuggernautWorld.standAndFight(anna) && !anna.isFallFlying(), "A glide the Juggernaut was in did not stop");
        anna.startFallFlying();
        JuggernautWorld.hold(kit.server);
        helper.assertTrue(!anna.isFallFlying(), "The tick did not stop the Juggernaut's glide");
        helper.assertTrue(bob.isFallFlying(), "Another fighter's glide stopped");
        for (ServerPlayer p : java.util.List.of(anna, bob)) {
            p.stopFallFlying();
            p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, net.minecraft.world.item.ItemStack.EMPTY);
        }
        anna.teleportTo(home.x, home.y, home.z);
        bob.teleportTo(home.x + 3, home.y, home.z);

        // Pearls and chorus fruit: refused and kept for the Juggernaut, thrown by the other.
        for (var item : java.util.List.of(net.minecraft.world.item.Items.ENDER_PEARL, net.minecraft.world.item.Items.CHORUS_FRUIT)) {
            anna.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(item, 4));
            var result = anna.gameMode.useItem(anna, kit.level, anna.getMainHandItem(), net.minecraft.world.InteractionHand.MAIN_HAND);
            helper.assertTrue(result == net.minecraft.world.InteractionResult.FAIL && anna.getMainHandItem().getCount() == 4 && !anna.isUsingItem(),
                    "The Juggernaut used " + item + ": " + result);
        }
        bob.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ENDER_PEARL, 4));
        bob.gameMode.useItem(bob, kit.level, bob.getMainHandItem(), net.minecraft.world.InteractionHand.MAIN_HAND);
        helper.assertTrue(bob.getMainHandItem().getCount() == 3, "Another fighter could not throw a pearl");
        for (var pearl : java.util.List.copyOf(bob.getEnderPearls())) pearl.discard();
        // Wind charges: thrown by the Juggernaut too (owner, 2026-11-23: "unblock wind charges"), and by the other.
        anna.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WIND_CHARGE, 4));
        var charged = anna.gameMode.useItem(anna, kit.level, anna.getMainHandItem(), net.minecraft.world.InteractionHand.MAIN_HAND);
        helper.assertTrue(charged != net.minecraft.world.InteractionResult.FAIL && anna.getMainHandItem().getCount() == 3,
                "The Juggernaut could not throw a wind charge: " + charged);
        helper.assertTrue(!JuggernautWorld.escapeItem(anna,
                new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WIND_CHARGE)), "A wind charge still counts as a way out");
        bob.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WIND_CHARGE, 4));
        bob.gameMode.useItem(bob, kit.level, bob.getMainHandItem(), net.minecraft.world.InteractionHand.MAIN_HAND);
        helper.assertTrue(bob.getMainHandItem().getCount() == 3, "Another fighter could not throw a wind charge");
        // A Riptide trident, both standing wet (vanilla refuses a dry riptide by itself, which would prove nothing):
        // refused for the Juggernaut, charged by the other. A plain trident still throws for the Juggernaut.
        var riptide = kit.level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                .getOrThrow(net.minecraft.world.item.enchantment.Enchantments.RIPTIDE);
        wet(anna, true);
        wet(bob, true);
        for (ServerPlayer p : java.util.List.of(anna, bob)) {
            var trident = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.TRIDENT);
            trident.enchant(riptide, 3);
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, trident);
        }
        helper.assertTrue(anna.isInWaterOrRain() && bob.isInWaterOrRain(), "The test players are not wet");
        var spun = anna.gameMode.useItem(anna, kit.level, anna.getMainHandItem(), net.minecraft.world.InteractionHand.MAIN_HAND);
        helper.assertTrue(spun == net.minecraft.world.InteractionResult.FAIL && !anna.isUsingItem() && anna.getMainHandItem().is(net.minecraft.world.item.Items.TRIDENT),
                "The Juggernaut charged a Riptide trident: " + spun);
        bob.gameMode.useItem(bob, kit.level, bob.getMainHandItem(), net.minecraft.world.InteractionHand.MAIN_HAND);
        helper.assertTrue(bob.isUsingItem(), "Another fighter could not charge a Riptide trident");
        bob.stopUsingItem();
        anna.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.TRIDENT));
        anna.gameMode.useItem(anna, kit.level, anna.getMainHandItem(), net.minecraft.world.InteractionHand.MAIN_HAND);
        helper.assertTrue(anna.isUsingItem(), "The Juggernaut could not ready a plain trident");
        anna.stopUsingItem();
        wet(anna, false);
        wet(bob, false);
        // A pearl already in the air when the title came: it lands and moves nobody. A pearl in the air is left alone
        // until then (stasis chambers stay as they are).
        var thrown = new net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl(kit.level, anna,
                new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ENDER_PEARL));
        thrown.setPos(home.x + 6, home.y + 1.5, home.z);
        thrown.setDeltaMovement(0, -1.5, 0);
        kit.level.addFreshEntity(thrown);
        JuggernautWorld.hold(kit.server);
        helper.assertTrue(!thrown.isRemoved(), "A Juggernaut's pearl in the air was taken before it landed");
        for (int i = 0; i < 10 && !thrown.isRemoved(); i++) thrown.tick();
        helper.assertTrue(thrown.isRemoved(), "The test pearl never landed");
        helper.assertTrue(anna.position().distanceToSqr(home) < 0.01, "The Juggernaut's pearl moved them: " + anna.position());
        helper.assertTrue(!JuggernautWorld.refusesPearl(bob), "Another fighter's pearl is refused");
        anna.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
        bob.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);

        // Rides: off the boat for the Juggernaut, still aboard for the other.
        var annaBoat = net.minecraft.world.entity.EntityTypes.OAK_BOAT.create(kit.level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        var bobBoat = net.minecraft.world.entity.EntityTypes.OAK_BOAT.create(kit.level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        annaBoat.setPos(home.x, home.y, home.z);
        bobBoat.setPos(home.x + 3, home.y, home.z);
        kit.level.addFreshEntity(annaBoat);
        kit.level.addFreshEntity(bobBoat);
        helper.assertTrue(anna.startRiding(annaBoat, true, false) && bob.startRiding(bobBoat, true, false), "The test could not seat the riders");
        JuggernautWorld.hold(kit.server);
        helper.assertTrue(!anna.isPassenger(), "The Juggernaut stayed in a boat");
        helper.assertTrue(bob.isPassenger(), "Another fighter was put off a boat");
        bob.stopRiding();
        annaBoat.discard();
        bobBoat.discard();
        anna.teleportTo(home.x, home.y, home.z);

        // Teleport commands: refused for the Juggernaut by any mod's name, free for the other; Charter's own trips too.
        helper.assertTrue(anna.entityTags().contains(JuggernautWorld.TAG) && !bob.entityTags().contains(JuggernautWorld.TAG), "The Juggernaut tag is on the wrong player");
        for (String typed : java.util.List.of("rtp", "/rtp", "fastrtp:rtp", "rtpback", "home", "spawn", "hub", "tpa JugBob", "tpahere JugBob", "back")) {
            helper.assertTrue(charter.mc.justice.CommandGate.blocked(anna.createCommandSourceStack(), typed), "The Juggernaut ran /" + typed);
            helper.assertTrue(!charter.mc.justice.CommandGate.blocked(bob.createCommandSourceStack(), typed), "Another fighter was refused /" + typed);
        }
        helper.assertTrue(!charter.mc.justice.CommandGate.blocked(anna.createCommandSourceStack(), "msg JugBob hi"), "The Juggernaut can't chat");
        helper.assertTrue("The Juggernaut stands and fights".equals(charter.mc.cmd.Teleports.start(anna, charter.mc.cmd.Teleports.Kind.SPAWN)),
                "Charter's /spawn took the Juggernaut");
        helper.assertTrue("The Juggernaut stands and fights".equals(charter.mc.cmd.Teleports.start(anna, charter.mc.cmd.Teleports.Kind.TPA)),
                "An accepted /tpahere took the Juggernaut");
    }
}
