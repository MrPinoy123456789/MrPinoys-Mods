package charter.gametest;

import charter.id.ChunkKey;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.Text;
import charter.mc.land.BuildAreas;
import charter.mc.land.Protection;
import charter.mc.moderation.Freeze;
import charter.mc.season.JuggernautWorld;
import charter.season.juggernaut.Juggernaut;
import charter.season.juggernaut.JuggernautBook;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;

/**
 * The Juggernaut arena (owner, 2026-11-26): the round is held in a build area, only the Juggernaut can be hit there, a
 * lethal blow is no death (healed, frozen ten seconds, nothing dropped) and a Juggernaut brought down hands the title to
 * whoever did it. The Juggernaut is kept in the area and cannot use a wind charge or float away on levitation. The rest
 * of the Juggernaut (the buff, the bar, the red, gliding and pearls) is JuggernautGameTest's.
 */
public final class JuggernautArenaGameTest {

    private static void loaded(ServerPlayer p) {
        // A mock player takes no hit until its client says it has loaded (as in BattleGameTest).
        p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
    }

    /** An arena left with no ground to stand on (its chunks moved to another world here) ends the round; the Juggernaut never walks free. */
    @GameTest(maxTicks = 100)
    public void anArenaWithNoGroundEndsTheRound(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        CharterRuntime rt = kit.rt;
        JuggernautBook j = rt.state.season.juggernaut;
        helper.assertTrue(!j.running, "A Juggernaut round is already running in the test world");
        BuildAreas.Area area = BuildAreas.create("Bare" + Long.toString(System.nanoTime() & 0xFFFFFF, 36));
        ServerPlayer host = kit.outsider();
        try {
            helper.assertTrue(BuildAreas.add(rt, area, new ChunkKey("minecraft:the_nether", 6000, 6000)), "The bare arena took no chunk");
            area.pvp = true;
            BlockPos spot = new BlockPos(kit.border - 12, kit.y, kit.zc);
            helper.assertTrue(Juggernaut.start(j, rt.knobs, rt.clock.now(), new PlayerId(host.getUUID()), Protection.dimension(kit.level), area.name,
                    spot.getX(), spot.getY(), spot.getZ(), 20) == null, "The round did not start");
            JuggernautWorld.hold(kit.server);
            helper.assertTrue(!j.running, "The round ran on with no ground in its arena");
            helper.succeed();
        } finally {
            if (j.running) Juggernaut.stop(j, rt.clock.now());
            JuggernautWorld.tend(kit.server);
            rt.state.season.juggernaut = new JuggernautBook();
            BuildAreas.delete(area);
            kit.close();
        }
    }

    @GameTest(maxTicks = 100)
    public void theArenaHasOneTargetAndNoDeath(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        CharterRuntime rt = kit.rt;
        JuggernautBook j = rt.state.season.juggernaut;
        helper.assertTrue(!j.running, "A Juggernaut round is already running in the test world");
        String name = "Arena" + Long.toString(System.nanoTime() & 0xFFFFFF, 36);
        String dimension = Protection.dimension(kit.level);
        BuildAreas.Area area = BuildAreas.create(name);
        ServerPlayer host = kit.outsider();
        ServerPlayer anna = kit.outsider();
        ServerPlayer bob = kit.outsider();
        ServerPlayer carl = kit.outsider();
        int tagWas = rt.knobs.combatTagSeconds;
        try {
            // Combat tags on, as live (15 s, longer than the hold): a save must not leave a tag to log out on.
            rt.knobs.combatTagSeconds = 15;
            int ax = (kit.border >> 4) - 2;
            int az = kit.zc >> 4;
            helper.assertTrue(BuildAreas.add(rt, area, new ChunkKey(dimension, ax, az)) && BuildAreas.add(rt, area, new ChunkKey(dimension, ax + 1, az)),
                    "The arena did not take its chunks");
            for (ServerPlayer p : java.util.List.of(host, anna, bob, carl)) loaded(p);

            // No area, no round; PvP must be on there.
            helper.assertTrue(Text.get("juggernaut.admin.no_area").equals(JuggernautWorld.startRefusal(rt, host, null)), "A round started with no area");
            helper.assertTrue(Text.get("juggernaut.admin.build_area").equals(JuggernautWorld.startRefusal(rt, host, area)), "A round started with PvP off");
            area.pvp = true;
            helper.assertTrue(JuggernautWorld.startRefusal(rt, host, area) == null, "A round was refused in an area with PvP on");
            BlockPos spot = new BlockPos(kit.border - 12, kit.y, kit.zc);
            BlockPos safe = JuggernautWorld.safeSpot(kit.level, area);
            helper.assertTrue(safe != null && charter.mc.Frontier.standable(kit.level, safe) && BuildAreas.at(kit.level, safe) == area,
                    "The arena's safe spot is not safe ground in it: " + safe);
            helper.assertTrue(Juggernaut.start(j, rt.knobs, rt.clock.now(), new PlayerId(host.getUUID()), dimension, area.name,
                    spot.getX(), spot.getY(), spot.getZ(), 20) == null, "The round did not start");
            host.teleportTo(spot.getX() + 1.5, spot.getY(), spot.getZ() + 0.5);
            anna.teleportTo(spot.getX() - 1.5, spot.getY(), spot.getZ() + 0.5);
            bob.teleportTo(spot.getX() - 3.5, spot.getY(), spot.getZ() + 0.5);
            carl.teleportTo(kit.border + 20.5, kit.y, kit.zc + 0.5);
            JuggernautWorld.tend(kit.server);
            helper.assertTrue(JuggernautWorld.inArea(rt, j, anna) && !JuggernautWorld.inArea(rt, j, carl), "The arena is not the build area");
            var damage = kit.level.damageSources();

            // Only the Juggernaut is a target; the Juggernaut hits anyone.
            helper.assertTrue(!bob.hurtServer(kit.level, damage.playerAttack(anna), 2f) && bob.getHealth() == bob.getMaxHealth(),
                    "One fighter hurt another who is not the Juggernaut");
            // A Pit fight (another mod's, by tags) is not the arena's: the pair's own hits are not refused.
            anna.addTag(charter.mc.duel.Fights.FIGHT);
            bob.addTag(charter.mc.duel.Fights.FIGHT);
            anna.addTag(charter.mc.duel.Fights.FIGHT_VS + bob.getUUID());
            bob.addTag(charter.mc.duel.Fights.FIGHT_VS + anna.getUUID());
            try {
                helper.assertTrue(!JuggernautWorld.refusesHit(bob, damage.playerAttack(anna)), "The arena refused a Pit fight's own hit");
            } finally {
                anna.removeTag(charter.mc.duel.Fights.FIGHT);
                bob.removeTag(charter.mc.duel.Fights.FIGHT);
                anna.removeTag(charter.mc.duel.Fights.FIGHT_VS + bob.getUUID());
                bob.removeTag(charter.mc.duel.Fights.FIGHT_VS + anna.getUUID());
            }
            helper.assertTrue(JuggernautWorld.refusesHit(bob, damage.playerAttack(anna)), "After the Pit fight, the arena rule is back");
            helper.assertTrue(host.hurtServer(kit.level, damage.playerAttack(anna), 2f), "A fighter could not hurt the Juggernaut");
            helper.assertTrue(bob.hurtServer(kit.level, damage.playerAttack(host), 2f), "The Juggernaut could not hurt a fighter");
            bob.setHealth(bob.getMaxHealth());

            // A lethal blow on the host: no death. Healed, frozen, kept everything; the killer holds the title.
            host.getInventory().add(new ItemStack(Items.DIAMOND, 3));
            host.hurtServer(kit.level, damage.playerAttack(anna), 1000f);
            helper.assertTrue(host.isAlive() && !host.isDeadOrDying() && host.getHealth() == host.getMaxHealth(),
                    "The host died, or came back hurt: " + host.getHealth());
            helper.assertTrue(new PlayerId(anna.getUUID()).equals(j.holder) && !j.waiting, "The title did not pass to the killer: " + j.holder);
            helper.assertTrue(host.getInventory().countItem(Items.DIAMOND) == 3, "The host lost what they carried");
            helper.assertTrue(kit.level.getEntitiesOfClass(ItemEntity.class, new AABB(spot).inflate(8)).isEmpty(), "Something dropped at the death");
            helper.assertTrue(Freeze.heldFor(host) && Freeze.frozen(host), "The host was not frozen");
            helper.assertTrue(host.getMaxHealth() == 20f, "The old Juggernaut kept the health buff: " + host.getMaxHealth());
            // The heal after the save fires AFTER_DAMAGE: still no combat tag on either side.
            helper.assertTrue(!charter.mc.combat.CombatLog.tagged(host) && !charter.mc.combat.CombatLog.tagged(anna),
                    "A save in the arena left a combat tag");
            // Logging out during the hold leaves no combat body, and the hold is kept for when they are back.
            charter.mc.combat.CombatLog.tag(host);
            net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.DISCONNECT.invoker().onPlayDisconnect(host.connection, kit.server);
            helper.assertTrue(charter.mc.combat.CombatLog.bodyOf(host.getUUID()) == null, "Logging out during the hold left a combat body");
            helper.assertTrue(Freeze.heldFor(host), "Logging out ended the hold");
            helper.assertTrue(!charter.mc.combat.CombatLog.leavesBody(host, true), "A frozen player would leave a combat body");
            // A tag from a real fight outside is not excused by stepping into the arena to log out. A real survival login
            // (the mock player always reads as creative, which never leaves a body).
            com.mojang.authlib.GameProfile profile = new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "arena-logger");
            ServerPlayer logger = new ServerPlayer(kit.server, kit.level, profile, net.minecraft.server.level.ClientInformation.createDefault()) {
                @Override
                public net.minecraft.world.level.GameType gameMode() {
                    return net.minecraft.world.level.GameType.SURVIVAL;
                }
            };
            logger.setPos(kit.border - 5.5, kit.y, kit.zc + 0.5);
            var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
            new io.netty.channel.embedded.EmbeddedChannel(connection);
            kit.server.getPlayerList().placeNewPlayer(connection, logger, net.minecraft.server.network.CommonListenerCookie.createInitial(profile, false));
            try {
                charter.mc.combat.CombatLog.tag(logger);
                helper.assertTrue(JuggernautWorld.inRunningArena(logger), "The logger is not in the running arena: " + logger.position());
                helper.assertTrue(charter.mc.combat.CombatLog.tagged(logger), "The logger's tag did not take");
                helper.assertTrue(charter.mc.combat.CombatLog.leavesBody(logger, true), "A player tagged outside logged out free from inside the arena");
            } finally {
                charter.mc.combat.CombatLog.untag(logger);
                kit.server.getPlayerList().remove(logger);
            }
            // Back: the next tick holds them where they are, as a join does.
            Freeze.tend(kit.server);

            // Frozen: cannot be hit, cannot hit, cannot move.
            helper.assertTrue(!host.hurtServer(kit.level, damage.playerAttack(anna), 2f), "A frozen player was hit");
            helper.assertTrue(AttackEntityCallback.EVENT.invoker().interact(host, kit.level, InteractionHand.MAIN_HAND, bob, null) == InteractionResult.FAIL,
                    "A frozen player could attack");
            net.minecraft.world.phys.Vec3 held = host.position();
            // A step of their own (a teleport is the server moving them, which moves the hold with them).
            host.setPos(held.x + 3, held.y, held.z);
            Freeze.tend(kit.server);
            helper.assertTrue(host.position().distanceToSqr(held) < 1, "A frozen player moved: " + host.position());
            Freeze.endHoldForTest(host);
            Freeze.tend(kit.server);
            helper.assertTrue(!Freeze.heldFor(host) && !Freeze.frozen(host), "The freeze did not end on its clock");

            // The Juggernaut brought down hands the title to whoever did it.
            anna.hurtServer(kit.level, damage.playerAttack(bob), 1000f);
            helper.assertTrue(anna.isAlive() && new PlayerId(bob.getUUID()).equals(j.holder), "Killing the Juggernaut did not pass the title: " + j.holder);
            helper.assertTrue(Freeze.heldFor(anna) && anna.getHealth() == anna.getMaxHealth(), "The old Juggernaut was not healed and frozen");
            Freeze.endHoldForTest(anna);
            Freeze.tend(kit.server);

            // Escapes: a wind charge is refused, levitation is taken off.
            helper.assertTrue(JuggernautWorld.escapeItem(bob, new ItemStack(Items.WIND_CHARGE)) && !JuggernautWorld.escapeItem(anna, new ItemStack(Items.IRON_SWORD)),
                    "A wind charge is no escape for the Juggernaut");
            bob.addEffect(new MobEffectInstance(MobEffects.LEVITATION, 200, 0));
            helper.assertTrue(JuggernautWorld.standAndFight(bob) && !bob.hasEffect(MobEffects.LEVITATION), "The Juggernaut kept levitation");
            helper.assertTrue(!JuggernautWorld.windBurst(bob, new ItemStack(Items.IRON_SWORD)), "A sword counts as a Wind Burst mace");
            ItemStack mace = new ItemStack(Items.MACE);
            mace.enchant(kit.level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                    .getOrThrow(net.minecraft.world.item.enchantment.Enchantments.WIND_BURST), 1);
            bob.fallDistance = 3;
            helper.assertTrue(JuggernautWorld.windBurst(bob, mace), "A falling Wind Burst smash is not caught");
            helper.assertTrue(!JuggernautWorld.windBurst(bob, new ItemStack(Items.MACE)), "A plain mace smash counts as Wind Burst");
            bob.resetFallDistance();

            // Kept in the area: out of it, the Juggernaut is put back inside.
            JuggernautWorld.hold(kit.server);
            bob.teleportTo(kit.border + 20.5, kit.y, kit.zc + 0.5);
            JuggernautWorld.hold(kit.server);
            helper.assertTrue(JuggernautWorld.inArea(rt, j, bob), "The Juggernaut left the area: " + bob.position());

            // Lava: the Juggernaut (bob) dies there with nobody behind it. Saved out of the lava, frozen, the title back to the host.
            BlockPos pool = bob.blockPosition();
            kit.level.setBlockAndUpdate(pool, net.minecraft.world.level.block.Blocks.LAVA.defaultBlockState());
            try {
                bob.hurtServer(kit.level, damage.lava(), 1000f);
                helper.assertTrue(bob.isAlive() && !bob.blockPosition().equals(pool) && !kit.level.getFluidState(bob.blockPosition()).is(net.minecraft.tags.FluidTags.LAVA),
                        "A player saved from lava was left in it: " + bob.position());
                helper.assertTrue(JuggernautWorld.inArea(rt, j, bob), "A player saved from lava was put out of the area: " + bob.position());
                helper.assertTrue(new PlayerId(host.getUUID()).equals(j.holder), "A Juggernaut death with nobody behind it did not go back to the host: " + j.holder);
                Freeze.endHoldForTest(bob);
                Freeze.tend(kit.server);
                // The host, holding it again, dies to lava: keeps the title, healed, and is never frozen (no untouchable Juggernaut).
                host.teleportTo(pool.getX() + 0.5, pool.getY(), pool.getZ() + 0.5);
                host.hurtServer(kit.level, damage.lava(), 1000f);
                helper.assertTrue(host.isAlive() && new PlayerId(host.getUUID()).equals(j.holder) && host.getHealth() == host.getMaxHealth(),
                        "The host lost the title or came back hurt after lava: " + j.holder);
                helper.assertTrue(!Freeze.heldFor(host), "A Juggernaut who kept the title was frozen");
            } finally {
                kit.level.setBlockAndUpdate(pool, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            }

            // A capture's finish in the arena is the save, not a death: bob stays, healed and held, the title untouched.
            Freeze.endHoldForTest(bob);
            Freeze.tend(kit.server);
            charter.mc.combat.Capture.finish(bob, anna);
            helper.assertTrue(bob.isAlive() && Freeze.heldFor(bob) && new PlayerId(host.getUUID()).equals(j.holder),
                    "A capture's finish killed in the arena, or moved the title: " + j.holder);
            // A frozen player takes nothing, by a pet or anything else: the host keeps it.
            JuggernautWorld.died(kit.server, host, damage.playerAttack(bob));
            helper.assertTrue(new PlayerId(host.getUUID()).equals(j.holder), "A frozen player took the title: " + j.holder);

            // Outside the area, the old rules: players hurt each other as usual.
            helper.assertTrue(JuggernautWorld.refusesHit(carl, damage.playerAttack(anna)) == false, "A hit outside the area was refused");

            // Staff delete the arena mid round: the round ends rather than run with no rules.
            BuildAreas.delete(area);
            JuggernautWorld.tend(kit.server);
            helper.assertTrue(!j.running, "The round kept running with its arena gone");
            helper.succeed();
        } finally {
            rt.knobs.combatTagSeconds = tagWas;
            for (ServerPlayer p : java.util.List.of(host, anna, bob, carl)) charter.mc.combat.CombatLog.untag(p);
            if (j.running) Juggernaut.stop(j, rt.clock.now());
            JuggernautWorld.tend(kit.server);
            rt.state.season.juggernaut = new JuggernautBook();
            for (ServerPlayer p : java.util.List.of(host, anna, bob, carl)) Freeze.endHoldForTest(p);
            Freeze.tend(kit.server);
            BuildAreas.delete(area);
            kit.close();
        }
    }
}
