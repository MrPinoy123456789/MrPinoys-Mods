package charter.gametest;

import charter.engine.Actor;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.combat.CombatLog;
import charter.mc.duel.Duels;
import charter.mc.land.SpawnRules;
import charter.org.actions.AddMember;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.List;

/**
 * The duel audit of 2026-11-15, both parts, and the owner's picks of that day ("staff can duel, ranged in duels"), on
 * spawn land as on live. In its own batch, since the arena is one and its state is shared with {@link DuelGameTest}.
 *
 * <p>Part one: a stale Agree is not taken; a side in creative cannot start a duel, and one who goes creative in the count
 * calls it off with stakes back and nobody moved; every stake charge is flushed to the bank at once and names the duel
 * and the opponent; duel hits tag nobody, the killing blow included; only the opponent may reel or affect a duellist,
 * and a mob cannot hurt one; a server stop leaves the refunds owed in the file, paid at the next start.
 *
 * <p>Part two: a pet is cleared from the pit and its bite is no duel hit; staff godmode gives way to the opponent's hit;
 * both gates are shut when the fight starts; out of the pit with nobody to blame puts a duellist back, while the
 * opponent's ring out and the duellist's own pearl are losses; ranged weapons, potions, wind and fire work between the
 * two only, and their leftovers go at the end; a lethal hit with no source and no recent opponent's hit is a draw;
 * walking off in the count calls it off and cleanses nothing; an idle side is given up.
 */
public final class DuelAuditGameTest {

    private static final String BATCH = "charter-gametest:duel_alone";

    private static int[] at(BlockPos p, int dy) {
        return new int[] {p.getX(), p.getY() + dy, p.getZ()};
    }

    private static void loaded(ServerPlayer p) {
        p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        p.resetLastActionTime();
    }

    private static List<String> since(GamePort port, int from) {
        return List.copyOf(port.events.subList(from, port.events.size()));
    }

    /** Whether every charge in these events is followed at once by a flush. */
    private static boolean chargesFlushed(List<String> events) {
        boolean any = false;
        for (int i = 0; i < events.size(); i++) {
            if (!events.get(i).startsWith("charge ")) continue;
            any = true;
            if (i + 1 >= events.size() || !events.get(i + 1).equals("flush")) return false;
        }
        return any;
    }

    private static boolean in(ServerPlayer p) {
        return Duels.inPit(p.level(), p.getX(), p.getY(), p.getZ());
    }

    /** Both take their sides with these stakes, agree and ready; the count is skipped. */
    private static void duel(ServerPlayer red, ServerPlayer blue, int redStake, int blueStake) {
        Duels.testGate(red, Duels.Side.RED);
        Duels.testGate(blue, Duels.Side.BLUE);
        Duels.testStake(red, redStake);
        Duels.testStake(blue, blueStake);
        Duels.testReady(red, blue);
        Duels.testSkipCount();
    }

    /** Runs a step, cleaning up and failing the test if it throws. */
    private static void step(Runnable cleanup, Runnable body) {
        try {
            body.run();
        } catch (RuntimeException | Error e) {
            cleanup.run();
            throw e;
        }
    }

    private static Entity arrowOf(LandKit kit, ServerPlayer owner, BlockPos at) {
        var arrow = EntityTypes.ARROW.create(kit.level, EntitySpawnReason.COMMAND);
        arrow.setOwner(owner);
        arrow.setPos(at.getX() + 0.5, at.getY() + 0.2, at.getZ() + 0.5);
        return arrow;
    }

    @GameTest(maxTicks = 500, environment = BATCH)
    public void theDuelAuditFixesHold(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        CharterRuntime rt = kit.rt;
        var k = rt.knobs;
        int[] pitWas = k.duelPit, redGateWas = k.duelRedGate, redStartWas = k.duelRedStart, blueGateWas = k.duelBlueGate,
                blueStartWas = k.duelBlueStart;
        String dimWas = k.duelDimension;
        boolean onWas = k.duelsEnabled;
        boolean godWas = k.adminKingdomGodmode;
        boolean rulesWas = k.spawnRulesEnabled;
        // As on live: the pit stands on an admin kingdom's keep, so it is spawn land.
        ServerPlayer staff = kit.faction("AuditSpawn");
        kit.keep(staff);
        var spawnOrg = rt.state.org(rt.state.root(kit.orgOf(staff))).orElseThrow();
        BlockPos mid = kit.nexusPos();
        BlockPos lo = mid.offset(-6, 0, -6);
        BlockPos hi = mid.offset(6, 0, 6);
        k.duelPit = new int[] {lo.getX(), kit.y - 1, lo.getZ(), hi.getX(), kit.y + 20, hi.getZ()};
        k.duelRedGate = at(mid.offset(0, 0, -6), 1);
        k.duelRedStart = at(mid.offset(2, 0, -3), -1);
        k.duelBlueGate = at(mid.offset(0, 0, 6), 1);
        k.duelBlueStart = at(mid.offset(2, 0, 3), -1);
        k.duelDimension = charter.mc.land.Protection.dimension(kit.level);
        k.duelsEnabled = true;
        k.adminKingdomGodmode = true;
        Duels.testClear();
        BlockPos redGate = mid.offset(0, 1, -6);

        ServerPlayer red = kit.faction("AuditReds");
        ServerPlayer blue = kit.outsider();
        ServerPlayer third = kit.outsider();
        PlayerId r = new PlayerId(red.getUUID());
        PlayerId b = new PlayerId(blue.getUUID());
        rt.state.touch(b, "blue", rt.clock.now());
        helper.assertTrue(rt.engine.run(new Actor.Admin("test"), new AddMember(kit.orgOf(red), b)).done(), "Blue did not join red's kingdom");
        var redOrg = rt.state.org(rt.state.root(kit.orgOf(red))).orElseThrow();
        for (ServerPlayer p : new ServerPlayer[] {red, blue, third}) loaded(p);
        // A side is held only from near its own gate.
        red.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() - 7.5);
        blue.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() + 8.5);
        GamePort port = GamePort.of(rt);
        long full = 64L * 20;
        port.bank(r, full);
        port.bank(b, full);
        spawnOrg.adminKingdom = true;
        k.spawnRulesEnabled = true;
        SpawnRules.refresh();
        Runnable cleanup = () -> {
            Duels.testClear();
            red.setGameMode(GameType.SURVIVAL);
            blue.setGameMode(GameType.SURVIVAL);
            red.removeAllEffects();
            redOrg.adminKingdom = false;
            spawnOrg.adminKingdom = false;
            k.duelPit = pitWas;
            k.duelRedGate = redGateWas;
            k.duelRedStart = redStartWas;
            k.duelBlueGate = blueGateWas;
            k.duelBlueStart = blueStartWas;
            k.duelDimension = dimWas;
            k.duelsEnabled = onWas;
            k.adminKingdomGodmode = godWas;
            k.spawnRulesEnabled = rulesWas;
            SpawnRules.refresh();
            kit.close();
        };
        step(cleanup, () -> {
            helper.assertTrue(SpawnRules.inSpawn(kit.level, mid), "The test pit is not spawn land");
            Duels.testGate(red, Duels.Side.RED);
            Duels.testGate(blue, Duels.Side.BLUE);
            Duels.testStake(red, 10);
            Duels.testStake(blue, 5);
            // Part one, 8: an Agree from a screen drawn before the last change is not taken.
            Duels.testAgreeStale(red);
            helper.assertTrue(!Duels.testAgreed(red), "A stale Agree was taken");
            // Part one, 3: a side that went creative after the gate cannot start the duel, and nothing is charged.
            red.setGameMode(GameType.CREATIVE);
            Duels.testReady(red, blue);
            helper.assertTrue(!Duels.testCountingDown() && port.wallet(r) == full && port.wallet(b) == full,
                    "A duel started with a side in creative");
            red.setGameMode(GameType.SURVIVAL);
            // Part one, 1 and 9: each charge is flushed to the bank at once and names the duel and the opponent.
            int mark = port.events.size();
            Duels.testReady(red, blue);
            helper.assertTrue(Duels.testCountingDown(), "Both ready did not start the count");
            List<String> events = since(port, mark);
            helper.assertTrue(chargesFlushed(events), "A stake charge was not flushed at once: " + events);
            helper.assertTrue(events.stream().anyMatch(e -> e.startsWith("charge duel stake, duel ") && e.endsWith(", vs " + blue.getPlainTextName())),
                    "Red's bank line does not name the duel and blue: " + events);
            helper.assertTrue(red.entityTags().contains(Duels.TAG) && red.entityTags().contains(Duels.TAG_VS + blue.getUUID()),
                    "Red was not tagged for the count: " + red.entityTags());
            // Part one, 3: going creative in the count calls the duel off.
            blue.setGameMode(GameType.CREATIVE);
            Duels.testSkipCount();
        });
        helper.runAfterDelay(3, () -> step(cleanup, () -> {
            helper.assertTrue(!Duels.underway(), "A side in creative did not call the duel off");
            helper.assertTrue(port.wallet(r) == full && port.wallet(b) == full, "Calling off did not give the stakes back: red "
                    + port.wallet(r) + ", blue " + port.wallet(b));
            helper.assertTrue(!in(blue) && !in(red), "A called off duel moved someone into the pit");
            helper.assertTrue(!red.entityTags().contains(Duels.TAG), "The duel tag stayed after the duel");
            blue.setGameMode(GameType.SURVIVAL);
            // Part two, 1: a pet in the pit goes out when the count starts. Part two, 4: an open gate is shut at the fight.
            var wolf = EntityTypes.WOLF.create(kit.level, EntitySpawnReason.COMMAND);
            wolf.tame(blue);
            wolf.setPos(mid.getX() + 0.5, kit.y, mid.getZ() + 0.5);
            kit.level.addFreshEntity(wolf);
            kit.level.setBlock(redGate, Blocks.OAK_FENCE_GATE.defaultBlockState().setValue(BlockStateProperties.OPEN, true), 3);
            // Part two, 2: the reds are staff with godmode on.
            redOrg.adminKingdom = true;
            Duels.testNoBackDownWait();
            duel(red, blue, 10, 5);
            helper.assertTrue(Duels.testCountingDown(), "A staff duellist could not start a duel");
            helper.assertTrue(!Duels.inPit(wolf.level(), wolf.getX(), wolf.getY(), wolf.getZ()), "A pet stayed in the pit at the count");
            helper.runAfterDelay(3, () -> step(cleanup, () -> {
                helper.assertTrue(Duels.fighting(), "The second duel did not start");
                helper.assertTrue(!kit.level.getBlockState(redGate).getValue(BlockStateProperties.OPEN), "The gate was not shut when the fight started");
                helper.assertTrue(!Duels.duelHit(red, wolf), "A pet's bite counted as a duel hit");
                // Part one, 5 and part two, 3: only the opponent reels or affects a duellist; a mob does not hurt one.
                Zombie zombie = EntityTypes.ZOMBIE.create(kit.level, EntitySpawnReason.COMMAND);
                zombie.setPos(red.getX(), red.getY(), red.getZ());
                helper.assertTrue(!ServerLivingEntityEvents.ALLOW_DAMAGE.invoker().allowDamage(red, kit.level.damageSources().mobAttack(zombie), 4f),
                        "A mob could hurt a duellist");
                // Part two, 3 and 6: out of the pit with no hit from the opponent (a yank from outside) is no loss.
                red.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() - 12.5);
                helper.runAfterDelay(25, () -> step(cleanup, () -> {
                    helper.assertTrue(Duels.fighting() && in(red), "A duellist thrown out by nobody was not put back, or lost");
                    helper.assertTrue(Duels.pullRefused(red, third) && !Duels.pullRefused(red, blue), "The rod rule is wrong");
                    helper.assertTrue(!Duels.mayAffect(third, red) && Duels.mayAffect(blue, red), "The affect hook is wrong");
                    helper.assertTrue(!Duels.foundryMay(third, red) && Duels.foundryMay(blue, red) && !Duels.foundryMay(red, third)
                            && Duels.foundryMay(third, blue) == false && Duels.foundryMay(third, third), "The Foundry hook is wrong");
                    // Part two, 2: godmode gives way to the opponent's hit.
                    helper.assertTrue(charter.mc.AdminGodmode.protectedPlayer(red), "Red is not under godmode for the test");
                    float was = red.getHealth();
                    red.hurtServer(kit.level, kit.level.damageSources().playerAttack(blue), 2f);
                    helper.assertTrue(red.getHealth() < was, "Godmode stopped the opponent's hit");
                    helper.assertTrue(!CombatLog.tagged(red) && !CombatLog.tagged(blue), "A duel hit combat tagged a duellist");
                    // The opponent's ring out is a fair loss.
                    red.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() - 12.5);
                    helper.runAfterDelay(25, () -> step(cleanup, () -> {
                        helper.assertTrue(!Duels.underway(), "The opponent's ring out did not end the duel");
                        helper.assertTrue(port.wallet(r) == full - 64L * 10 && port.wallet(b) == full + 64L * 10,
                                "The ring out was not red's loss: red " + port.wallet(r) + ", blue " + port.wallet(b));
                        helper.assertTrue(charter.mc.AdminGodmode.shields(red, kit.level.damageSources().playerAttack(blue)),
                                "Godmode did not come back when the duel ended");
                        redOrg.adminKingdom = false;
                        port.bank(r, full);
                        port.bank(b, full);
                        red.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() - 7.5);
                        duel(red, blue, 10, 5);
                        helper.runAfterDelay(3, () -> step(cleanup, () -> ranged(helper, kit, cleanup, mid, red, blue, third, port, r, b, full)));
                    }));
                }));
            }));
        }));
    }

    /** The owner's "ranged in duels", then the rest of part one and two. */
    private static void ranged(GameTestHelper helper, LandKit kit, Runnable cleanup, BlockPos mid, ServerPlayer red, ServerPlayer blue,
                               ServerPlayer third, GamePort port, PlayerId r, PlayerId b, long full) {
        helper.assertTrue(Duels.fighting(), "The ranged duel did not start");
        // A duellist may draw a bow in spawn; anyone else may not.
        red.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOW));
        helper.assertTrue(SpawnRules.useItemVerdict(red, InteractionHand.MAIN_HAND) == null, "A duellist could not use a bow in the fight");
        third.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() + 0.5);
        third.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOW));
        helper.assertTrue(SpawnRules.useItemVerdict(third, InteractionHand.MAIN_HAND) == InteractionResult.FAIL, "A bystander could use a bow in spawn");
        third.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() + 20.5);
        // The opponent's arrow lands; a bystander's does not.
        Entity blueArrow = arrowOf(kit, blue, red.blockPosition());
        Entity thirdArrow = arrowOf(kit, third, red.blockPosition());
        float was = red.getHealth();
        red.hurtServer(kit.level, kit.level.damageSources().arrow((net.minecraft.world.entity.projectile.arrow.AbstractArrow) thirdArrow, third), 3f);
        helper.assertTrue(red.getHealth() == was, "A bystander's arrow hurt a duellist");
        red.setInvulnerableTime(0);
        red.hurtServer(kit.level, kit.level.damageSources().arrow((net.minecraft.world.entity.projectile.arrow.AbstractArrow) blueArrow, blue), 3f);
        helper.assertTrue(red.getHealth() < was, "The opponent's arrow did not land in spawn");
        red.setInvulnerableTime(0);
        // The opponent's harmful effect lands; a bystander's does not.
        red.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 400), thirdArrow);
        helper.assertTrue(!red.hasEffect(MobEffects.WEAKNESS), "A bystander's effect landed on a duellist");
        red.addEffect(new MobEffectInstance(MobEffects.POISON, 400), blueArrow);
        helper.assertTrue(red.hasEffect(MobEffects.POISON), "The opponent's poison did not land in spawn");
        // The opponent's wind charge pushes; a bystander's does not.
        helper.assertTrue(!SpawnRules.sparesEntityFromExplosion(red, blueArrow), "The opponent's wind did not push");
        helper.assertTrue(SpawnRules.sparesEntityFromExplosion(red, thirdArrow), "A bystander's wind pushed a duellist");
        // Fire burns in the fight: no rule of Charter's refuses the burn (the test world's own fire rules aside).
        red.igniteForSeconds(5);
        helper.assertTrue(ServerLivingEntityEvents.ALLOW_DAMAGE.invoker().allowDamage(red, kit.level.damageSources().onFire(), 1f),
                "Fire was refused on a duellist in the fight");
        // A stuck arrow of the fight is left in the pit.
        Entity leftover = arrowOf(kit, red, mid);
        kit.level.addFreshEntity(leftover);
        Duels.testRunOut();
        helper.runAfterDelay(2, () -> step(cleanup, () -> {
            helper.assertTrue(!Duels.underway(), "The ranged duel did not end on time");
            helper.assertTrue(!red.hasEffect(MobEffects.POISON) && !red.isOnFire(), "The duel's poison or fire outlived it");
            helper.assertTrue(leftover.isRemoved(), "The duel's arrow was left in the pit");
            helper.assertTrue(port.wallet(r) == full && port.wallet(b) == full, "The draw did not give the stakes back");
            // Second audit, 2: a lethal hit with no source (their own fall, a burn, a pearl) is the duellist's own loss, so
            // a loser cannot wait out the opponent's last hit and force a draw. Nobody dies.
            duel(red, blue, 10, 5);
            helper.runAfterDelay(3, () -> step(cleanup, () -> {
                helper.assertTrue(Duels.fighting(), "The sixth duel did not start");
                red.hurtServer(kit.level, kit.level.damageSources().generic(), 1000f);
                helper.assertTrue(!Duels.underway() && red.isAlive(), "A lethal hit from nobody did not end the duel");
                helper.assertTrue(port.wallet(r) == full - 64L * 10 && port.wallet(b) == full + 64L * 10,
                        "A sourceless death was not the duellist's loss: red " + port.wallet(r) + ", blue " + port.wallet(b));
                port.bank(r, full);
                port.bank(b, full);
                // Only damage from outside play (/kill, the void) is a draw.
                duel(red, blue, 10, 5);
                helper.runAfterDelay(3, () -> step(cleanup, () -> {
                    helper.assertTrue(Duels.fighting(), "The /kill duel did not start");
                    red.hurtServer(kit.level, kit.level.damageSources().genericKill(), Float.MAX_VALUE);
                    helper.assertTrue(!Duels.underway() && red.isAlive(), "/kill in a duel did not end it as a draw with nobody dead");
                    helper.assertTrue(port.wallet(r) == full && port.wallet(b) == full, "/kill in a duel was not a draw");
                    duel(red, blue, 10, 5);
                    helper.runAfterDelay(3, () -> step(cleanup, () -> rest(helper, kit, cleanup, mid, red, blue, port, r, b, full)));
                }));
            }));
        }));
    }

    private static void rest(GameTestHelper helper, LandKit kit, Runnable cleanup, BlockPos mid, ServerPlayer red, ServerPlayer blue,
                             GamePort port, PlayerId r, PlayerId b, long full) {
        helper.assertTrue(Duels.fighting(), "The seventh duel did not start");
        // Part one, 2: a stop settles but pays nothing; the refunds wait in the file for the next start.
        Duels.testStop();
        helper.assertTrue(!Duels.underway(), "The stop did not end the duel");
        helper.assertTrue(port.wallet(r) == full - 64L * 10 && port.wallet(b) == full - 64L * 5,
                "The stop paid coin while the bank may be closing: red " + port.wallet(r) + ", blue " + port.wallet(b));
        helper.assertTrue(Duels.testOwed() == 64L * 15, "The stop did not keep the refunds owed: " + Duels.testOwed());
        int before = port.events.size();
        Duels.testPayOwed();
        List<String> paid = since(port, before);
        helper.assertTrue(port.wallet(r) == full && port.wallet(b) == full && Duels.testOwed() == 0, "The next start did not pay the refunds");
        helper.assertTrue(!paid.isEmpty() && paid.get(paid.size() - 1).equals("flush"), "The refunds were not flushed: " + paid);
        // A pearl out of the pit is the duellist's own move: a loss.
        duel(red, blue, 10, 5);
        helper.runAfterDelay(3, () -> step(cleanup, () -> {
            helper.assertTrue(Duels.fighting(), "The pearl duel did not start");
            Duels.testPearl(red);
            red.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() - 12.5);
            helper.runAfterDelay(25, () -> step(cleanup, () -> {
                helper.assertTrue(!Duels.underway() && port.wallet(r) == full - 64L * 10, "Pearling out of the pit was not a loss");
                port.bank(r, full);
                port.bank(b, full);
                red.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() - 7.5);
                duel(red, blue, 10, 5);
                helper.runAfterDelay(3, () -> step(cleanup, () -> {
                    helper.assertTrue(Duels.fighting(), "The killing blow duel did not start");
                    int mark = port.events.size();
                    blue.setInvulnerableTime(0);
                    blue.hurtServer(kit.level, kit.level.damageSources().playerAttack(red), 1000f);
                    helper.assertTrue(!Duels.fighting() && blue.isAlive(), "The killing blow did not end the duel");
                    helper.assertTrue(!CombatLog.tagged(red) && !CombatLog.tagged(blue), "The killing blow combat tagged a duellist");
                    List<String> won = since(port, mark);
                    helper.assertTrue(won.stream().anyMatch(e -> e.startsWith("credit duel winnings, duel ") && e.endsWith(", beat " + blue.getPlainTextName())),
                            "The winnings line does not name the duel and the loser: " + won);
                    helper.assertTrue(port.wallet(r) == full + 64L * 5 && port.wallet(b) == full - 64L * 5,
                            "The winner did not take both stakes: red " + port.wallet(r) + ", blue " + port.wallet(b));
                    // Part two, 5: walking off from your gate in the count calls it off, and cleanses nothing.
                    red.addEffect(new MobEffectInstance(MobEffects.POISON, 1200));
                    Duels.testGate(red, Duels.Side.RED);
                    Duels.testGate(blue, Duels.Side.BLUE);
                    Duels.testReady(red, blue);
                    helper.assertTrue(Duels.testCountingDown(), "The walk off duel did not count");
                    red.teleportTo(mid.getX() + 20.5, kit.y, mid.getZ() - 7.5);
                    helper.runAfterDelay(2, () -> step(cleanup, () -> {
                        helper.assertTrue(!Duels.underway(), "Walking off in the count did not call the duel off");
                        helper.assertTrue(red.hasEffect(MobEffects.POISON), "A called off duel cleansed poison");
                        red.removeAllEffects();
                        red.teleportTo(mid.getX() + 0.5, kit.y, mid.getZ() - 7.5);
                        // Part two, 9: an idle side is given up.
                        Duels.testGate(red, Duels.Side.RED);
                        helper.assertTrue(Duels.testSideAt(red) == Duels.Side.RED, "Red could not take a side again");
                        Duels.testIdle(red);
                        helper.runAfterDelay(22, () -> {
                            try {
                                helper.assertTrue(Duels.testSideAt(red) == null, "An idle side was not given up");
                                helper.succeed();
                            } finally {
                                cleanup.run();
                            }
                        });
                    }));
                }));
            }));
        }));
    }
}
