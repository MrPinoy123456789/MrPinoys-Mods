package charter.gametest;

import charter.config.NewcomerShieldRule;
import charter.config.NewcomerShieldRule.Stage;
import charter.mc.CharterServer;
import charter.mc.NewcomerShield;
import charter.mc.Text;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.Difficulty;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.bee.Bee;
import net.minecraft.world.entity.monster.spider.CaveSpider;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The newcomer shield on a Hard world: a shielded newcomer meets mob damage, starvation and poison at Normal while a
 * veteran meets Hard; the Greenhorn's Ribbon is handed out, comes back after death, and losing it or running out of
 * hours ends the shield for good.
 *
 * <p>Every other gametest runs with the shield off ({@link ShieldOffForGametests}), so no other test's mock player is
 * handed a ribbon. Each case here switches the shield on and the world to Hard, does its whole work in the same tick,
 * and switches both back before returning, so no other test sees either.
 */
public final class NewcomerShieldGameTest {

    private static final long HOUR = NewcomerShieldRule.TICKS_PER_HOUR;

    /** Runs the body with a 10 hour shield on a Hard world, then puts both back. */
    private static void onHard(LandKit kit, Runnable body) {
        MinecraftServer server = kit.server;
        Difficulty was = kit.level.getDifficulty();
        int hoursWere = kit.rt.knobs.newcomerShieldHours;
        long sinceWas = kit.rt.knobs.newcomerShieldSince;
        kit.rt.knobs.newcomerShieldHours = 10;
        kit.rt.knobs.newcomerShieldSince = 0;
        server.setDifficulty(Difficulty.HARD, true);
        try {
            body.run();
        } finally {
            server.setDifficulty(was, true);
            kit.rt.knobs.newcomerShieldHours = hoursWere;
            kit.rt.knobs.newcomerShieldSince = sinceWas;
        }
    }

    private static void played(ServerPlayer player, long ticks) {
        player.getStats().setValue(player, Stats.CUSTOM.get(Stats.PLAY_TIME), (int) ticks);
    }

    private static ServerPlayer veteran(LandKit kit) {
        ServerPlayer vet = kit.outsider();
        played(vet, 50 * HOUR);
        return vet;
    }

    private static ServerPlayer newcomer(LandKit kit) {
        ServerPlayer fresh = kit.outsider();
        played(fresh, 0);
        NewcomerShield.forget(fresh);
        return fresh;
    }

    /** A new player is hurt-proof for a moment after joining; every hit below waits that out. */
    @GameTest(maxTicks = 200)
    public void aNewcomerTakesNormalMobDamageAndAVeteranHard(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        ServerPlayer fresh = newcomer(kit);
        ServerPlayer vet = veteran(kit);
        helper.runAfterDelay(100, () -> {
            try {
                onHard(kit, () -> {
                    Zombie zombie = EntityTypes.ZOMBIE.create(kit.level, EntitySpawnReason.COMMAND);
                    var hit = kit.level.damageSources().mobAttack(zombie);
                    helper.assertTrue(fresh.hurtServer(kit.level, hit, 4f), "The newcomer was not hurt");
                    helper.assertTrue(vet.hurtServer(kit.level, hit, 4f), "The veteran was not hurt");
                    float freshLost = fresh.getMaxHealth() - fresh.getHealth();
                    float vetLost = vet.getMaxHealth() - vet.getHealth();
                    helper.assertTrue(Math.abs(freshLost - 4f) < 0.01f, "A shielded newcomer lost " + freshLost + ", not the Normal 4");
                    helper.assertTrue(Math.abs(vetLost - 6f) < 0.01f, "A veteran lost " + vetLost + ", not the Hard 6");
                });
                helper.succeed();
            } finally {
                kit.close();
            }
        });
    }

    @GameTest(maxTicks = 200)
    public void starvationStopsAtHalfAHeartForANewcomer(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        ServerPlayer fresh = newcomer(kit);
        ServerPlayer vet = veteran(kit);
        helper.runAfterDelay(100, () -> {
            try {
                onHard(kit, () -> {
                    fresh.setHealth(1f);
                    fresh.getFoodData().setFoodLevel(0);
                    fresh.getFoodData().setSaturation(0f);
                    for (int i = 0; i < 90; i++) fresh.getFoodData().tick(fresh);
                    helper.assertTrue(fresh.isAlive() && fresh.getHealth() == 1f,
                            "A starving newcomer went below half a heart: " + fresh.getHealth());
                    helper.assertTrue(NewcomerShield.difficultyFor(vet, Difficulty.HARD) == Difficulty.HARD,
                            "A veteran's hunger was not read as Hard");
                });
                helper.succeed();
            } finally {
                kit.close();
            }
        });
    }

    @GameTest(maxTicks = 200)
    public void poisonLastsNormalTimesForANewcomer(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        ServerPlayer freshA = newcomer(kit);
        ServerPlayer vetA = veteran(kit);
        ServerPlayer freshB = newcomer(kit);
        ServerPlayer vetB = veteran(kit);
        helper.runAfterDelay(100, () -> {
            try {
                onHard(kit, () -> {
                    CaveSpider spider = EntityTypes.CAVE_SPIDER.create(kit.level, EntitySpawnReason.COMMAND);
                    spider.snapTo(freshA.getX(), freshA.getY(), freshA.getZ(), 0f, 0f);
                    helper.assertTrue(spider.doHurtTarget(kit.level, freshA), "The cave spider missed the newcomer");
                    helper.assertTrue(spider.doHurtTarget(kit.level, vetA), "The cave spider missed the veteran");
                    int freshPoison = freshA.getEffect(MobEffects.POISON).getDuration();
                    int vetPoison = vetA.getEffect(MobEffects.POISON).getDuration();
                    helper.assertTrue(freshPoison == 7 * 20, "Cave spider poison on a newcomer lasted " + freshPoison + " ticks, not 140");
                    helper.assertTrue(vetPoison == 15 * 20, "Cave spider poison on a veteran lasted " + vetPoison + " ticks, not 300");

                    Bee bee = EntityTypes.BEE.create(kit.level, EntitySpawnReason.COMMAND);
                    bee.snapTo(freshB.getX(), freshB.getY(), freshB.getZ(), 0f, 0f);
                    helper.assertTrue(bee.doHurtTarget(kit.level, freshB), "The bee missed the newcomer");
                    Bee second = EntityTypes.BEE.create(kit.level, EntitySpawnReason.COMMAND);
                    second.snapTo(vetB.getX(), vetB.getY(), vetB.getZ(), 0f, 0f);
                    helper.assertTrue(second.doHurtTarget(kit.level, vetB), "The bee missed the veteran");
                    int freshSting = freshB.getEffect(MobEffects.POISON).getDuration();
                    int vetSting = vetB.getEffect(MobEffects.POISON).getDuration();
                    helper.assertTrue(freshSting == 10 * 20, "A sting on a newcomer lasted " + freshSting + " ticks, not 200");
                    helper.assertTrue(vetSting == 18 * 20, "A sting on a veteran lasted " + vetSting + " ticks, not 360");
                });
                helper.succeed();
            } finally {
                kit.close();
            }
        });
    }

    /** Reinforcements, phantoms and wither skulls all ask the same question about the one player concerned. */
    @GameTest(maxTicks = 100)
    public void reinforcementsAndPhantomsFollowThePlayer(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer fresh = newcomer(kit);
            ServerPlayer vet = veteran(kit);
            onHard(kit, () -> {
                Zombie zombie = EntityTypes.ZOMBIE.create(kit.level, EntitySpawnReason.COMMAND);
                var damage = kit.level.damageSources();
                helper.assertTrue(NewcomerShield.reinforcementDifficulty(zombie, damage.playerAttack(fresh), Difficulty.HARD) == Difficulty.NORMAL,
                        "A zombie hit by a newcomer could still call reinforcements");
                helper.assertTrue(NewcomerShield.reinforcementDifficulty(zombie, damage.playerAttack(vet), Difficulty.HARD) == Difficulty.HARD,
                        "A zombie hit by a veteran could not call reinforcements");
                // The mock player counts as creative, so no mob will target it: the burning zombie chasing a newcomer
                // (no attacker, the target decides) is a live check. With no attacker and no target, Hard stands.
                helper.assertTrue(NewcomerShield.reinforcementDifficulty(zombie, damage.onFire(), Difficulty.HARD) == Difficulty.HARD,
                        "A burning zombie with nobody to chase changed difficulty");
                helper.assertTrue(NewcomerShield.difficultyFor(fresh, Difficulty.NORMAL) == Difficulty.NORMAL,
                        "The shield changed a Normal world");
                helper.assertTrue(NewcomerShield.difficultyFor(zombie, Difficulty.HARD) == Difficulty.HARD,
                        "The shield changed a mob's own difficulty");
            });
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 100)
    public void aNewcomerGetsTheRibbonAndAVeteranDoesNot(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer fresh = newcomer(kit);
            ServerPlayer vet = veteran(kit);
            NewcomerShield.forget(vet);
            onHard(kit, () -> {
                NewcomerShield.check(fresh);
                NewcomerShield.check(vet);
                helper.assertTrue(NewcomerShield.carries(fresh), "The newcomer was given no ribbon");
                helper.assertTrue(NewcomerShield.stage(fresh) == Stage.GIVEN, "Stage: " + NewcomerShield.stage(fresh));
                helper.assertTrue(NewcomerShield.shielded(fresh), "The newcomer is not shielded");
                NewcomerShield.check(fresh);
                int ribbons = 0;
                for (int i = 0; i < fresh.getInventory().getContainerSize(); i++) {
                    if (NewcomerShield.isRibbon(fresh.getInventory().getItem(i))) ribbons++;
                }
                helper.assertTrue(ribbons == 1, "A second check handed out another ribbon: " + ribbons);
                helper.assertTrue(!NewcomerShield.carries(vet) && !NewcomerShield.shielded(vet), "A veteran was given the shield");
            });
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 100)
    public void losingTheRibbonEndsTheShieldForGood(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer fresh = newcomer(kit);
            onHard(kit, () -> {
                NewcomerShield.check(fresh);
                helper.assertTrue(NewcomerShield.carries(fresh), "No ribbon to give up");
                NewcomerShield.takeAll(fresh); // dropped, stored in a chest, burnt: all leave the inventory
                NewcomerShield.check(fresh);
                helper.assertTrue(NewcomerShield.stage(fresh) == Stage.ENDED, "Losing the ribbon did not end the shield");
                helper.assertTrue(!NewcomerShield.shielded(fresh), "A newcomer without a ribbon is still shielded");
                helper.assertTrue(NewcomerShield.difficultyFor(fresh, Difficulty.HARD) == Difficulty.HARD, "The newcomer still meets Normal");
                // Picking a ribbon back up does not bring the shield back, and the stray ribbon goes.
                fresh.getInventory().add(NewcomerShield.ribbon());
                NewcomerShield.check(fresh);
                helper.assertTrue(!NewcomerShield.shielded(fresh) && !NewcomerShield.carries(fresh),
                        "A ribbon picked back up revived the shield or was left in the inventory");
            });
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 100)
    public void tenHoursOfPlayEndTheShield(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer fresh = newcomer(kit);
            onHard(kit, () -> {
                NewcomerShield.check(fresh);
                played(fresh, 10 * HOUR - 1);
                NewcomerShield.check(fresh);
                helper.assertTrue(NewcomerShield.shielded(fresh) && NewcomerShield.carries(fresh), "The shield ended before ten hours");
                played(fresh, 10 * HOUR);
                helper.assertTrue(!NewcomerShield.shielded(fresh), "Still shielded at ten hours");
                NewcomerShield.check(fresh);
                helper.assertTrue(NewcomerShield.stage(fresh) == Stage.ENDED, "The stage did not end at ten hours");
                helper.assertTrue(!NewcomerShield.carries(fresh), "The frayed ribbon was left in the inventory");
                played(fresh, 0);
                helper.assertTrue(!NewcomerShield.shielded(fresh), "An ended shield came back");
            });
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 100)
    public void dyingKeepsTheRibbonAndAFullInventoryWaits(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer fresh = newcomer(kit);
            onHard(kit, () -> {
                NewcomerShield.check(fresh);
                NewcomerShield.takeAtDeath(fresh);
                helper.assertTrue(!NewcomerShield.carries(fresh), "The ribbon stayed in the inventory to drop at death");
                NewcomerShield.check(fresh);
                helper.assertTrue(NewcomerShield.carries(fresh) && NewcomerShield.stage(fresh) == Stage.GIVEN,
                        "The ribbon did not come back after death");

                ServerPlayer packed = newcomer(kit);
                for (int i = 0; i < 36; i++) packed.getInventory().setItem(i, new ItemStack(Items.COBBLESTONE, 64));
                NewcomerShield.check(packed);
                NewcomerShield.check(packed);
                helper.assertTrue(NewcomerShield.stage(packed) == Stage.GIVEN && NewcomerShield.shielded(packed),
                        "A full inventory cost the newcomer their shield");
                packed.getInventory().setItem(0, ItemStack.EMPTY);
                NewcomerShield.check(packed);
                helper.assertTrue(NewcomerShield.carries(packed), "The waiting ribbon was not handed over once there was room");
            });
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 100)
    public void zeroHoursTurnsTheShieldOff(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer fresh = newcomer(kit);
            onHard(kit, () -> {
                kit.rt.knobs.newcomerShieldHours = 0;
                NewcomerShield.check(fresh);
                helper.assertTrue(!NewcomerShield.carries(fresh), "A ribbon was handed out with the shield off");
                helper.assertTrue(NewcomerShield.difficultyFor(fresh, Difficulty.HARD) == Difficulty.HARD, "The shield applied with 0 hours");
            });
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 40)
    public void theLinesAreShort(GameTestHelper helper) {
        helper.assertTrue(Text.get("shield.ribbon.name").equals("Greenhorn's Ribbon"), Text.get("shield.ribbon.name"));
        helper.assertTrue(Text.get("shield.given", "hours", 10).equals("Keep this ribbon. Mobs go easy on you for your first 10 hours."),
                Text.get("shield.given", "hours", 10));
        helper.assertTrue(Text.get("shield.expired").equals("Your ribbon frays. The world plays fair now: Hard."), Text.get("shield.expired"));
        helper.assertTrue(Text.get("shield.lost").equals("Your ribbon is gone. The world plays fair now: Hard."), Text.get("shield.lost"));
        helper.assertTrue(CharterServer.runtime().knobs.newcomerShieldHours == 0, "Other gametests ran with the shield on");
        helper.succeed();
    }

    /** Only new joiners (owner, 2026-11-08): a player on the server before the cutoff plays full Hard, ribbon or not. */
    @GameTest(maxTicks = 40)
    public void aPlayerFromBeforeTheShieldGetsNoRibbon(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            onHard(kit, () -> {
                ServerPlayer old = kit.outsider();
                played(old, HOUR);
                var id = new charter.id.PlayerId(old.getUUID());
                kit.rt.state.touch(id, "old", 1_000L);
                kit.rt.state.player(id).firstSeen = 1_000L;
                kit.rt.knobs.newcomerShieldSince = 2_000L;
                charter.mc.NewcomerShield.check(old);
                helper.assertTrue(!charter.mc.NewcomerShield.shielded(old), "A player from before the cutoff was shielded");
                helper.assertTrue(charter.mc.NewcomerShield.stage(old) == charter.config.NewcomerShieldRule.Stage.ENDED,
                        "A player from before the cutoff was not marked done");
                ServerPlayer fresh = kit.outsider();
                played(fresh, HOUR);
                var freshId = new charter.id.PlayerId(fresh.getUUID());
                kit.rt.state.touch(freshId, "fresh", 3_000L);
                kit.rt.state.player(freshId).firstSeen = 3_000L;
                charter.mc.NewcomerShield.check(fresh);
                helper.assertTrue(charter.mc.NewcomerShield.shielded(fresh), "A player after the cutoff was not shielded");
            });
            helper.succeed();
        }
    }

    /** An admin can give anyone the shield, whatever their hours or first join, and take it back. */
    @GameTest(maxTicks = 40)
    public void anAdminCanGiveAndTakeTheShield(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            onHard(kit, () -> {
                ServerPlayer vet = veteran(kit);
                charter.mc.NewcomerShield.check(vet);
                helper.assertTrue(!charter.mc.NewcomerShield.shielded(vet), "A veteran was shielded before the admin gave it");
                charter.mc.NewcomerShield.grant(vet);
                charter.mc.NewcomerShield.check(vet);
                helper.assertTrue(charter.mc.NewcomerShield.shielded(vet), "The admin's shield did not hold past the hours");
                helper.assertTrue(charter.mc.NewcomerShield.carries(vet), "The admin's shield gave no ribbon");
                charter.mc.NewcomerShield.revoke(vet);
                helper.assertTrue(!charter.mc.NewcomerShield.shielded(vet), "Taking the shield back did not end it");
                helper.assertTrue(!charter.mc.NewcomerShield.carries(vet), "Taking the shield back left the ribbon");
            });
            helper.succeed();
        }
    }
}
