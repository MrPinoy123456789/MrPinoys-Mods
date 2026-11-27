package foundry.gametest;

import foundry.core.RaceTraits;
import foundry.mc.Combo;
import foundry.mc.MechanicHost;
import foundry.mc.Pve;
import foundry.mc.RaceTraitsRuntime;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * A PvE race (owner, 2026-11-14, switched on 2026-11-17: "make sheldorian pve only, can't take damage or deal damage in
 * from other players"): no damage, harmful effect or weapon power crosses the line, either way; mobs are fair game, and
 * two players who both fight are untouched. The switch is {@code "pve": true} in race_traits.json, off by default, so
 * these tests put a PvE trait on the player themselves (and again before each check, as the race scan every half
 * second puts back the file's traits).
 */
public final class PveGameTest {
    @SuppressWarnings("removal")
    private static ServerPlayer player(GameTestHelper helper, double x, double z, String held, String... races) {
        var player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        player.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        var at = helper.absoluteVec(new Vec3(x, 2, z));
        player.snapTo(at.x, at.y, at.z, 0f, 0f);
        player.setItemInHand(InteractionHand.MAIN_HAND, held == null ? ItemStack.EMPTY
                : new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(held))));
        for (String race : races) TestPerms.grant(player, race);
        return player;
    }

    private static ServerPlayer player(GameTestHelper helper, double x, double z) {
        return player(helper, x, z, "kingdoms:trackers_sling");
    }

    /** The Shel'dorian traits with the switch on. */
    static RaceTraits.Trait pveTrait() {
        var t = RaceTraitsRuntime.traits().of("race:shel_dorian");
        return new RaceTraits.Trait(t.stride(), t.mount(), t.fallDamage(), t.jumpDrift(), t.sense(), t.tradeDiscount(),
                t.flight(), t.dash(), t.slide(), t.scrabble(), t.ironGut(), t.scale(), t.furnaceExp(), t.farming(), true);
    }

    private static void on(ServerPlayer p) {
        RaceTraitsRuntime.assign(p, pveTrait());
    }

    private static void off(ServerPlayer p) {
        RaceTraitsRuntime.assign(p, null);
    }

    private static Mob husk(GameTestHelper helper, double x, double z) {
        Mob m = (Mob) helper.spawn(EntityTypes.HUSK, new Vec3(x, 2, z));
        m.setNoAi(true);
        return m;
    }

    private static boolean harmed(LivingEntity e) {
        // Fairy Fire is a burn and an armour cut, not an effect
        if (e.isOnFire() || foundry.mc.FairyFire.on(e) || foundry.mc.Crack.stacks(e) > 0) return true;
        return e.getActiveEffects().stream().anyMatch(i -> i.getEffect().value().getCategory() == MobEffectCategory.HARMFUL);
    }

    private static void reset(LivingEntity e) {
        e.removeAllEffects();
        e.clearFire();
        e.setHealth(e.getMaxHealth());
        e.damageCooldownTime = 0;
        e.setDeltaMovement(Vec3.ZERO);
    }

    /** Whether the game counts this player as standing in water (the trident's wet hit). */
    private static void wet(ServerPlayer p, boolean wet) {
        try {
            var f = net.minecraft.world.entity.Entity.class.getDeclaredField("wasTouchingWater");
            f.setAccessible(true);
            f.setBoolean(p, wet);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** One hit of the held weapon on {@code target}, as a landed melee blow (its on_hit powers run). */
    private static void blow(ServerPlayer p, LivingEntity target) {
        Combo.attacking(p, 1f);
        var stack = p.getMainHandItem();
        stack.getItem().hurtEnemy(stack, target, p);
    }

    @FunctionalInterface
    private interface TriConsumer {
        void accept(String what, boolean sure, Runnable power);
    }

    /** What one power did to {@code victim}: lost health, a harmful effect, or a push. */
    private record Mark(float lost, boolean harmed, double moved) {
        boolean nothing() {
            return lost < 0.01f && !harmed && moved < 1.0e-4;
        }
    }

    private static Mark after(LivingEntity victim, float before) {
        return new Mark(before - victim.getHealth(), harmed(victim), victim.getDeltaMovement().lengthSqr());
    }

    /**
     * Runs every weapon power from {@code a} on {@code b}, checking each against {@code lands}: true when the two may
     * fight, false across the PvE line. {@code pve} is the one of the two to keep PvE (or null), set again before each.
     */
    private static void everyPower(GameTestHelper helper, ServerPlayer a, ServerPlayer b, ServerPlayer pve, boolean lands) {
        var level = helper.getLevel();
        // sure: the power is known to land on a mock player in a test, so two fighters must see it land
        TriConsumer check = (what, sure, power) -> {
            if (pve != null) on(pve);
            reset(b);
            float before = b.getHealth();
            power.run();
            Mark m = after(b, before);
            if (lands && sure) helper.assertFalse(m.nothing(), what + " did nothing between two players who fight");
            else if (!lands) helper.assertTrue(m.nothing(), what + " crossed the PvE line: lost " + m.lost() + ", harmed " + m.harmed()
                    + ", pushed " + m.moved());
        };
        // a hit the damage rules allow (the difficulty may still scale a mob's bite or a blast to nothing in a test world)
        java.util.function.BiConsumer<String, net.minecraft.world.damagesource.DamageSource> allowed = (what, source) -> {
            if (pve != null) on(pve);
            helper.assertValueEqual(net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.ALLOW_DAMAGE.invoker()
                    .allowDamage(b, source, 4f), lands, what + " is allowed");
        };
        java.util.function.Consumer<String> hold = id ->
                a.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(id))));

        check.accept("a fist", true, () -> {
            a.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            a.resetAttackStrengthTicker();
            a.attack(b);
        });
        check.accept("the Scythe's swing", true, () -> {
            hold.accept("kingdoms:sheldorian_scythe_1");
            a.resetAttackStrengthTicker();
            a.attack(b);
        });
        var arrow = new net.minecraft.world.entity.projectile.arrow.Arrow(level, a, new ItemStack(Items.ARROW), null);
        allowed.accept("an arrow", level.damageSources().arrow(arrow, a));
        var tnt = new net.minecraft.world.entity.item.PrimedTnt(level, b.getX(), b.getY(), b.getZ(), a);
        allowed.accept("lit TNT", level.damageSources().explosion(tnt, a));
        var wolf = (net.minecraft.world.entity.animal.wolf.Wolf) helper.spawn(EntityTypes.WOLF, new Vec3(3.5, 2, 6.5));
        wolf.tame(a);
        allowed.accept("a pet", level.damageSources().mobAttack(wolf));
        wolf.discard();
        var splash = new net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownSplashPotion(level, a,
                new ItemStack(Items.SPLASH_POTION));
        allowed.accept("a splash of Harming", level.damageSources().indirectMagic(splash, a));
        check.accept("a splash of Poison", true, () -> {
            b.addEffect(new MobEffectInstance(MobEffects.POISON, 100), splash);
        });
        check.accept("the Oathblade's combo third hit", true, () -> {
            hold.accept("kingdoms:aurelia_oathblade_3");
            blow(a, b);
            blow(a, b);
            b.damageCooldownTime = 0;
            blow(a, b);
        });
        check.accept("the Guardbreaker's armour piercing hit", true, () -> {
            hold.accept("kingdoms:guardbreaker");
            blow(a, b);
        });
        check.accept("the Thornglaive's thorns and bloom", false, () -> {
            hold.accept("kingdoms:thornglaive");
            blow(a, b);
            b.damageCooldownTime = 0;
            blow(a, b);
        });
        check.accept("the Sparkle Bolt", true, () -> {
            hold.accept("kingdoms:everdelle_wand_1");
            MechanicHost.strike("sparkle", a, b);
        });
        check.accept("the Tide Trident's wet hit", true, () -> {
            hold.accept("kingdoms:azurius_trident_3");
            wet(a, true);
            blow(a, b);
            wet(a, false);
        });
        check.accept("Bramble Burst", true, () -> {
            hold.accept("kingdoms:faeloria_staff_1");
            MechanicHost.strike("bramble", a, b);
        });
        check.accept("the Arquebus", true, () -> {
            hold.accept("kingdoms:arquebus");
            MechanicHost.strike("shot", a, b);
        });
        check.accept("the Snag", true, () -> {
            hold.accept("kingdoms:goblin_snaghook_1");
            MechanicHost.strike("snag", a, b);
        });
        check.accept("the Trident's throw", true, () -> {
            hold.accept("kingdoms:azurius_trident_1");
            MechanicHost.strike("trident_out", a, b);
        });
        check.accept("Ground Slam", true, () -> {
            hold.accept("kingdoms:azrak_pick_1");
            helper.assertTrue(MechanicHost.fireNamed("Ground Slam", a), "the slam ran");
        });

        // Quickdraw's cut asks the same filter as bolts, chains and slams: the PvE line
        var blade = foundry.mc.FoundryMod.loaded().items().get(foundry.core.Ident.parse("kingdoms:aurelia_oathblade_1"));
        var dash = blade.mechanics().stream().filter(m -> "Quickdraw".equals(m.name())).findFirst().orElseThrow()
                .actions().stream().filter(s -> s.type().equals("dash_strike")).findFirst().orElseThrow();
        if (pve != null) on(pve);
        helper.assertValueEqual(MechanicHost.passesFilters(dash, b, a), lands, "Quickdraw may cut the other player");

        // the Sticky Shiv's theft
        if (pve != null) on(pve);
        hold.accept("kingdoms:sticky_shiv");
        b.getInventory().clearContent();
        b.getInventory().add(new ItemStack(Items.GOLDEN_APPLE));
        blow(a, b);
        helper.assertValueEqual(b.getInventory().countItem(Items.GOLDEN_APPLE) == 0, lands, "the Shiv nicked the apple");

        // the Trident's pull waits on a throw that landed
        hold.accept("kingdoms:azurius_trident_1");
        reset(b);
        if (pve != null) on(pve);
        MechanicHost.strike("trident_out", a, b);
        Vec3 was = a.position();
        a.setDeltaMovement(Vec3.ZERO);
        var trident = BuiltInRegistries.ITEM.getValue(Identifier.parse("kingdoms:azurius_trident_1"));
        if (pve != null) on(pve);
        if (!lands) {
            trident.use(level, a, InteractionHand.MAIN_HAND);
            helper.assertTrue(a.getDeltaMovement().lengthSqr() < 1.0e-4 && a.position().distanceToSqr(was) < 1.0e-4,
                    "the Trident pulled its thrower to a player across the PvE line");
        }
        a.stopUsingItem();
    }

    @GameTest(maxTicks = 20)
    public void noPowerCrossesThePveLine(GameTestHelper helper) {
        var a = player(helper, 1.5, 1.5);
        var b = player(helper, 3.5, 3.5);
        var c = player(helper, 5.5, 1.5);
        try {
            on(b);
            helper.assertTrue(Pve.is(b) && !Pve.is(a), "only b is PvE");
            helper.assertTrue(Pve.apart(a, b) && Pve.apart(b, a), "the line runs both ways");
            helper.assertFalse(Pve.apart(a, c), "two players who fight are not apart");
            helper.assertFalse(Pve.apart(b, b), "nobody is apart from themselves");

            // a fighter's stone does nothing to the PvE player
            float health = b.getHealth();
            MechanicHost.strike("stone", a, b);
            helper.assertFalse(b.hasEffect(MobEffects.GLOWING), "a PvE player was made to glow");
            helper.assertValueEqual(b.getHealth(), health, "a PvE player's health");

            // nor the PvE player's stone to a fighter
            health = a.getHealth();
            MechanicHost.strike("stone", b, a);
            helper.assertFalse(a.hasEffect(MobEffects.GLOWING), "a PvE player made a fighter glow");
            helper.assertValueEqual(a.getHealth(), health, "a fighter's health");

            // two fighters, and a PvE player against a mob, as before
            MechanicHost.strike("stone", a, c);
            helper.assertTrue(c.hasEffect(MobEffects.GLOWING), "a fighter's stone stopped working on a fighter");
            Mob husk = husk(helper, 3.5, 1.5);
            MechanicHost.strike("stone", b, husk);
            helper.assertTrue(husk.hasEffect(MobEffects.GLOWING), "a PvE player's stone stopped working on a mob");
        } finally {
            off(b);
        }
        helper.succeed();
    }

    /** Plain blows, arrows and a pet's bite are refused between a PvE player and another player, both ways. */
    @GameTest(maxTicks = 20)
    public void noPlayerDamageEitherWay(GameTestHelper helper) {
        var a = player(helper, 1.5, 1.5);
        var b = player(helper, 3.5, 3.5);
        var c = player(helper, 5.5, 1.5);
        var level = helper.getLevel();
        try {
            on(b);
            helper.assertFalse(b.hurtServer(level, level.damageSources().playerAttack(a), 4), "a fighter hurt a PvE player");
            helper.assertFalse(a.hurtServer(level, level.damageSources().playerAttack(b), 4), "a PvE player hurt a fighter");
            var arrow = new net.minecraft.world.entity.projectile.arrow.Arrow(level, a, new ItemStack(Items.ARROW), null);
            helper.assertFalse(b.hurtServer(level, level.damageSources().arrow(arrow, a), 4), "a fighter's arrow hurt a PvE player");
            var wolf = (net.minecraft.world.entity.animal.wolf.Wolf) helper.spawn(EntityTypes.WOLF, new Vec3(2.5, 2, 2.5));
            wolf.tame(a);
            helper.assertFalse(b.hurtServer(level, level.damageSources().mobAttack(wolf), 4), "a fighter's wolf hurt a PvE player");
            helper.assertTrue(c.hurtServer(level, level.damageSources().playerAttack(a), 1), "two fighters can no longer fight");
            // (not a fall: a Shel'dorian takes no fall damage at all)
            b.damageCooldownTime = 0;
            helper.assertTrue(b.hurtServer(level, level.damageSources().generic(), 1), "a PvE player no longer takes world damage");
            Mob husk = husk(helper, 1.5, 3.5);
            b.damageCooldownTime = 0;
            helper.assertTrue(net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.ALLOW_DAMAGE.invoker()
                    .allowDamage(b, level.damageSources().mobAttack(husk), 4f), "a wild mob's blow on a PvE player was refused");
            helper.assertTrue(husk.hurtServer(level, level.damageSources().playerAttack(b), 1), "a PvE player can no longer hurt a mob");
            // a helpful effect from another player still lands; a harmful one does not
            helper.assertTrue(b.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 40), a), "a friend's Regeneration was refused");
            helper.assertFalse(b.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40), a), "a fighter slowed a PvE player");
            helper.assertTrue(husk.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40), b), "a PvE player can no longer slow a mob");
        } finally {
            off(b);
        }
        helper.succeed();
    }

    /** Kingdoms for the staff tests, by player; anyone else is asked of the real lookup. */
    private static final java.util.Map<java.util.UUID, String> KINGDOMS = new java.util.concurrent.ConcurrentHashMap<>();

    static {
        var real = MechanicHost.kingdomOf;
        MechanicHost.kingdomOf = p -> KINGDOMS.containsKey(p.getUUID()) ? java.util.Optional.of(KINGDOMS.get(p.getUUID())) : real.apply(p);
    }

    /**
     * Staff may hurt a Shel'dorian (owner, 2026-11-26: "make sheldorian attackable by mods kingdom and op"): an operator,
     * a member of the admin kingdom and a holder of a listed node hit and slow one; the Shel'dorian still hurts none of
     * them, and an ordinary player or another kingdom's member is still kept out.
     */
    @GameTest(maxTicks = 20)
    public void staffMayHurtAPvePlayer(GameTestHelper helper) {
        var op = player(helper, 1.5, 1.5);
        var muddle = player(helper, 3.5, 1.5);
        var mod = player(helper, 5.5, 1.5);
        var azrak = player(helper, 1.5, 5.5);
        var plain = player(helper, 3.5, 5.5);
        var b = player(helper, 3.5, 3.5);
        var level = helper.getLevel();
        var ops = level.getServer().getPlayerList();
        var opId = new net.minecraft.server.players.NameAndId(op.getGameProfile());
        var before = RaceTraitsRuntime.traits().pveHitBy();
        try {
            ops.op(opId, java.util.Optional.of(net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER), java.util.Optional.empty());
            KINGDOMS.put(muddle.getUUID(), "Mossbeard's Muddle");
            KINGDOMS.put(azrak.getUUID(), "Azrak");
            TestPerms.grant(mod, "foundry:pve_staff");
            RaceTraitsRuntime.pveHitByForTest(java.util.List.of("op", "kingdom:mossbeard's muddle", "foundry:pve_staff"));
            on(b);
            for (var staff : java.util.List.of(op, muddle, mod)) {
                helper.assertTrue(Pve.mayHitPve(staff), "staff is named by pveHitBy");
                helper.assertFalse(Pve.apart(staff, b), "staff may reach a PvE player");
                helper.assertTrue(Pve.apart(b, staff), "a PvE player still may not reach staff");
                reset(b);
                helper.assertTrue(b.hurtServer(level, level.damageSources().playerAttack(staff), 1), "staff could not hurt a PvE player");
                helper.assertFalse(staff.hurtServer(level, level.damageSources().playerAttack(b), 1), "a PvE player hurt staff");
                helper.assertTrue(b.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40), staff), "staff could not slow a PvE player");
                helper.assertFalse(staff.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40), b), "a PvE player slowed staff");
                // the staff hit goes through their powers too
                reset(b);
                MechanicHost.strike("stone", staff, b);
                helper.assertTrue(b.hasEffect(MobEffects.GLOWING), "a staff power did nothing to a PvE player");
            }
            for (var other : java.util.List.of(azrak, plain)) {
                helper.assertFalse(Pve.mayHitPve(other), "an ordinary player is not staff");
                helper.assertTrue(Pve.apart(other, b), "an ordinary player is still kept out");
                reset(b);
                helper.assertFalse(b.hurtServer(level, level.damageSources().playerAttack(other), 1), "an ordinary player hurt a PvE player");
            }
            // with the list empty, nobody gets through, operators included
            RaceTraitsRuntime.pveHitByForTest(java.util.List.of());
            helper.assertTrue(Pve.apart(op, b) && Pve.apart(muddle, b), "an empty pveHitBy lets nobody through");
        } finally {
            RaceTraitsRuntime.pveHitByForTest(before);
            ops.deop(opId);
            KINGDOMS.remove(muddle.getUUID());
            KINGDOMS.remove(azrak.getUUID());
            TestPerms.revoke(mod, "foundry:pve_staff");
            off(b);
        }
        helper.succeed();
    }

    /** Every power, from an operator on a Shel'dorian: each lands as it would on anyone. */
    @GameTest(maxTicks = 20)
    public void everyStaffPowerReachesAPvePlayer(GameTestHelper helper) {
        var a = player(helper, 1.5, 1.5, null, "race:aurelia", "race:everdelle", "race:faeloria", "race:azurius", "race:azrak",
                "race:goblin", "race:shel_dorian");
        var b = player(helper, 1.5, 3.5, null);
        var ops = helper.getLevel().getServer().getPlayerList();
        var id = new net.minecraft.server.players.NameAndId(a.getGameProfile());
        try {
            ops.op(id, java.util.Optional.of(net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER), java.util.Optional.empty());
            helper.assertTrue(Pve.mayHitPve(a), "an operator is staff");
            everyPower(helper, a, b, b, true);
        } finally {
            ops.deop(id);
            off(b);
        }
        helper.succeed();
    }

    /** Every power, the new ones too, from a fighter on a Shel'dorian: nothing lands. */
    @GameTest(maxTicks = 20)
    public void noPowerReachesAPvePlayer(GameTestHelper helper) {
        var a = player(helper, 1.5, 1.5, null, "race:aurelia", "race:everdelle", "race:faeloria", "race:azurius", "race:azrak",
                "race:goblin", "race:shel_dorian");
        var b = player(helper, 1.5, 3.5, null);
        try {
            everyPower(helper, a, b, b, false);
        } finally {
            off(b);
        }
        helper.succeed();
    }

    /** Every power, from a Shel'dorian on a fighter: nothing lands. */
    @GameTest(maxTicks = 20)
    public void aPvePlayersPowersReachNoPlayer(GameTestHelper helper) {
        var a = player(helper, 1.5, 1.5, null, "race:aurelia", "race:everdelle", "race:faeloria", "race:azurius", "race:azrak",
                "race:goblin", "race:shel_dorian");
        var b = player(helper, 1.5, 3.5, null);
        try {
            everyPower(helper, a, b, a, false);
        } finally {
            off(a);
        }
        helper.succeed();
    }

    /**
     * The Runesteel Warhammer's Crack and the Rune Knuckles' Build (owner, 2026-11-17) across the Shel'dorian line, both
     * ways, and between two fighters. Their own tests, so the many blows stay under the runner's 20 a second.
     */
    private static void runesteelBlows(GameTestHelper helper, ServerPlayer a, ServerPlayer b, ServerPlayer pve, boolean lands) {
        if (pve != null) on(pve);
        reset(b);
        a.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse("kingdoms:runesteel_warhammer"))));
        blow(a, b);
        helper.assertValueEqual(foundry.mc.Crack.stacks(b) > 0, lands, "the Warhammer cracked the other player's armour");
        if (pve != null) on(pve);
        reset(b);
        a.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse("kingdoms:rune_knuckles"))));
        float before = b.getHealth();
        blow(a, b);
        b.damageCooldownTime = 0;
        blow(a, b);
        helper.assertValueEqual(b.getHealth() < before, lands, "the Knuckles' build hurt the other player");
        // the Axe of Dwarven Lords' Hurl, out and back
        if (pve != null) on(pve);
        reset(b);
        a.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse("kingdoms:axe_of_dwarven_lords"))));
        before = b.getHealth();
        MechanicHost.strike("lords_out", a, b);
        b.damageCooldownTime = 0;
        MechanicHost.strike("lords_back", a, b);
        helper.assertValueEqual(b.getHealth() < before, lands, "the Axe of Dwarven Lords' Hurl hurt the other player");
    }

    @GameTest(maxTicks = 20)
    public void runesteelBlowsReachNoPvePlayer(GameTestHelper helper) {
        var a = player(helper, 1.5, 1.5, null);
        var b = player(helper, 1.5, 3.5, null);
        try {
            runesteelBlows(helper, a, b, b, false);
        } finally {
            off(b);
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 20)
    public void aPvePlayersRunesteelBlowsReachNoPlayer(GameTestHelper helper) {
        var a = player(helper, 1.5, 1.5, null);
        var b = player(helper, 1.5, 3.5, null);
        try {
            runesteelBlows(helper, a, b, a, false);
        } finally {
            off(a);
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 20)
    public void runesteelBlowsLandBetweenTwoFighters(GameTestHelper helper) {
        var a = player(helper, 1.5, 1.5, null);
        var b = player(helper, 1.5, 3.5, null);
        runesteelBlows(helper, a, b, null, true);
        helper.succeed();
    }

    /** Two players who both fight are untouched: every power lands as before. */
    @GameTest(maxTicks = 20)
    public void twoFightersAreUnaffected(GameTestHelper helper) {
        var a = player(helper, 1.5, 1.5, null, "race:aurelia", "race:everdelle", "race:faeloria", "race:azurius", "race:azrak",
                "race:goblin", "race:shel_dorian");
        var b = player(helper, 1.5, 3.5, null);
        helper.assertFalse(Pve.is(a) || Pve.is(b), "neither is PvE");
        everyPower(helper, a, b, null, true);
        helper.succeed();
    }

    /** A Shel'dorian's powers still work on mobs. */
    @GameTest(maxTicks = 20)
    public void aPvePlayerStillFightsMobs(GameTestHelper helper) {
        var a = player(helper, 1.5, 1.5, "kingdoms:azrak_pick_1", "race:azrak");
        Mob near = husk(helper, 2.5, 2.5);
        try {
            on(a);
            float before = near.getHealth();
            helper.assertTrue(MechanicHost.fireNamed("Ground Slam", a), "the slam ran");
            helper.assertTrue(near.getHealth() < before, "a PvE player's slam missed a mob");
            on(a);
            a.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse("kingdoms:faeloria_staff_1"))));
            // a pig, as poison never takes on the undead
            Mob pig = (Mob) helper.spawn(EntityTypes.PIG, new Vec3(2.5, 2, 2.5));
            pig.setNoAi(true);
            MechanicHost.strike("bramble", a, pig);
            helper.assertTrue(pig.hasEffect(MobEffects.POISON), "a PvE player's bramble missed a mob");
        } finally {
            off(a);
        }
        helper.succeed();
    }

    /** The switch is off unless race_traits.json says so, and the file's "pve": true turns it on. */
    @GameTest(maxTicks = 20)
    public void theSwitchIsOffUntilTheFileSetsIt(GameTestHelper helper) {
        helper.assertFalse(RaceTraits.defaults().of("race:shel_dorian").pve(), "the built in Shel'dorian are PvE");
        var parsed = RaceTraits.parse("{\"race:shel_dorian\": {\"pve\": true, \"scale\": 0.85}}");
        helper.assertTrue(parsed.problems().isEmpty(), "the switch is a problem: " + parsed.problems());
        helper.assertTrue(parsed.traits().of("race:shel_dorian").pve(), "\"pve\": true did not switch it on");
        var plain = RaceTraits.parse("{\"race:shel_dorian\": {\"scale\": 0.85}}");
        helper.assertFalse(plain.traits().of("race:shel_dorian").pve(), "no pve key, yet PvE");
        // leaving the race (no traits) ends it at once; joining starts it
        var p = player(helper, 1.5, 1.5);
        var q = player(helper, 3.5, 1.5);
        on(p);
        helper.assertTrue(Pve.apart(q, p), "joining did not start it");
        off(p);
        helper.assertFalse(Pve.apart(q, p), "leaving did not end it");
        helper.succeed();
    }

    /** A swing across the line shows the attacker one line, at most every 3 seconds. */
    @GameTest(maxTicks = 20)
    public void theAttackerIsToldOnceInAWhile(GameTestHelper helper) {
        var a = player(helper, 1.5, 1.5);
        Pve.forget(a.getUUID());
        helper.assertTrue(Pve.tell(a), "the first swing is told");
        helper.assertFalse(Pve.tell(a), "the next swing straight after is not");
        helper.succeed();
    }
}
