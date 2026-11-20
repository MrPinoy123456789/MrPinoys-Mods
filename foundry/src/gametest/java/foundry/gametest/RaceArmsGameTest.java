package foundry.gametest;

import foundry.mc.Tidewater;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * The race arms of 2026-11-09, second wave (tools/gen_arms.py): the Tidebreaker (Merfolk), and the weapons after it.
 * Each fixture stays inside its own test's plot.
 */
public final class RaceArmsGameTest {
    static Item item(String id) {
        return BuiltInRegistries.ITEM.getValue(Identifier.parse(id));
    }

    @SuppressWarnings("removal")
    static ServerPlayer player(GameTestHelper helper, double x, double y, double z, String held) {
        var player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        player.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        var at = helper.absoluteVec(new Vec3(x, y, z));
        player.snapTo(at.x, at.y, at.z, 0f, 0f);
        if (held != null) player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item(held)));
        return player;
    }

    /** A NoAI target: an iron golem has 100 health and no armour, so a blow's full damage shows. */
    static Mob golem(GameTestHelper helper, double x, double y, double z) {
        Mob m = (Mob) helper.spawn(EntityTypes.IRON_GOLEM, new Vec3(x, y, z));
        m.setNoAi(true);
        return m;
    }

    static Mob still(GameTestHelper helper, net.minecraft.world.entity.EntityType<? extends Mob> type, double x, double y, double z) {
        Mob m = (Mob) helper.spawn(type, new Vec3(x, y, z));
        m.setNoAi(true);
        return m;
    }

    /** A full swing: the attack strength meter is topped up and what it wears and holds counts, as after a real tick. */
    static void ready(LivingEntity p) {
        try {
            var f = LivingEntity.class.getDeclaredField("attackStrengthTicker");
            f.setAccessible(true);
            f.setInt(p, 1000);
            // the held weapon's attributes take hold on the next tick; take them now
            var m = LivingEntity.class.getDeclaredMethod("detectEquipmentUpdates");
            m.setAccessible(true);
            m.invoke(p);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static void enchant(GameTestHelper helper, ItemStack stack, ResourceKey<Enchantment> key, int level) {
        stack.enchant(helper.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key), level);
    }

    static boolean takes(GameTestHelper helper, ItemStack stack, ResourceKey<Enchantment> key) {
        return helper.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key).value().canEnchant(stack);
    }

    /** An anvil with this item on the left and a book of {@code key} at {@code level} on the right: the result, or empty. */
    static ItemStack anvil(GameTestHelper helper, ItemStack item, ResourceKey<Enchantment> key, int level) {
        var player = helper.makeMockServerPlayerInLevel();
        // survival: a creative player's anvil puts any enchant on anything
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        player.experienceLevel = 100;
        var menu = new net.minecraft.world.inventory.AnvilMenu(1, player.getInventory(),
                net.minecraft.world.inventory.ContainerLevelAccess.create(helper.getLevel(), helper.absolutePos(new net.minecraft.core.BlockPos(1, 1, 1))));
        var book = new ItemStack(net.minecraft.world.item.Items.ENCHANTED_BOOK);
        var stored = new net.minecraft.world.item.enchantment.ItemEnchantments.Mutable(net.minecraft.world.item.enchantment.ItemEnchantments.EMPTY);
        stored.set(helper.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key), level);
        book.set(net.minecraft.core.component.DataComponents.STORED_ENCHANTMENTS, stored.toImmutable());
        menu.getSlot(0).set(item);
        menu.getSlot(1).set(book);
        menu.createResult();
        return menu.getSlot(2).getItem();
    }

    /**
     * Wear and its enchants (owner, 2026-11-11 and 2026-11-14): what wears takes Unbreaking and Mending at an anvil (the
     * Safety Goggles, worn as a helmet); the Quake Maul, the Tidebreaker and the Harvest Scythes never wear, so they show
     * no durability bar and take neither, and keep their own enchants.
     */
    @GameTest(maxTicks = 20)
    public void whatWearsTakesUnbreakingAndMendingAndTheMacesShowNoBar(GameTestHelper helper) {
        var unbreaking = net.minecraft.world.item.enchantment.Enchantments.UNBREAKING;
        var mending = net.minecraft.world.item.enchantment.Enchantments.MENDING;
        for (String id : java.util.List.of("kingdoms:safety_goggles")) {
            var stack = new ItemStack(item(id));
            helper.assertTrue(stack.isDamageableItem(), id + " does not wear");
            var withUnbreaking = anvil(helper, stack.copy(), unbreaking, 3);
            helper.assertTrue(level(helper, withUnbreaking, unbreaking) == 3, id + " took no Unbreaking III at an anvil: " + withUnbreaking);
            var withMending = anvil(helper, stack.copy(), mending, 1);
            helper.assertTrue(level(helper, withMending, mending) == 1, id + " took no Mending at an anvil: " + withMending);
        }
        helper.assertTrue(takes(helper, new ItemStack(item("kingdoms:sheldorian_scythe_1")), net.minecraft.world.item.enchantment.Enchantments.SHARPNESS),
                "the scythe lost its melee enchants");
        for (String id : java.util.List.of("kingdoms:quake_maul", "kingdoms:tidebreaker", "kingdoms:sheldorian_scythe_1",
                "kingdoms:sheldorian_scythe_2", "kingdoms:sheldorian_scythe_3")) {
            var stack = new ItemStack(item(id));
            helper.assertFalse(stack.isDamageableItem() || stack.isBarVisible(), id + " shows a durability bar");
            helper.assertFalse(takes(helper, stack, unbreaking) || takes(helper, stack, mending), id + " takes Unbreaking or Mending");
            helper.assertTrue(anvil(helper, stack.copy(), mending, 1).isEmpty(), id + " took Mending at an anvil");
            var own = id.contains("scythe") ? net.minecraft.world.item.enchantment.Enchantments.SWEEPING_EDGE
                    : net.minecraft.world.item.enchantment.Enchantments.DENSITY;
            helper.assertTrue(takes(helper, stack, own), id + " lost its own enchants");
            helper.assertTrue(new ItemStack(item(id)).get(net.minecraft.core.component.DataComponents.LORE).lines().stream()
                    .anyMatch(l -> l.getString().equals("Never wears.")), id + " does not say it never wears");
        }
        // a scythe made before 2026-11-14 keeps its worn damage and its Mending, which now do nothing: it shows no bar
        var old = new ItemStack(item("kingdoms:sheldorian_scythe_2"));
        old.set(net.minecraft.core.component.DataComponents.DAMAGE, 850);
        old.enchant(helper.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(mending), 1);
        helper.assertFalse(old.isDamageableItem() || old.isBarVisible(), "an old worn scythe shows a durability bar");
        helper.assertTrue(level(helper, old, mending) == 1, "an old scythe lost its Mending");
        helper.succeed();
    }

    private static int level(GameTestHelper helper, ItemStack stack, ResourceKey<Enchantment> key) {
        return net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(
                helper.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key), stack);
    }

    // ---- The 2026-11-11 weapon batch ----

    /**
     * The Thornglaive takes Piercing, Punch and Lunge by id, and nothing else from the bow and crossbow: Power and Multishot
     * stay off. The Tidebreaker takes Lunge, and still never wears.
     */
    @GameTest(maxTicks = 20)
    public void theGlaiveAndTheTidebreakerTakeTheirNewEnchants(GameTestHelper helper) {
        var glaive = new ItemStack(item("kingdoms:thornglaive"));
        helper.assertTrue(level(helper, anvil(helper, glaive.copy(), Enchantments.PIERCING, 4), Enchantments.PIERCING) == 4, "no Piercing IV on the glaive");
        helper.assertTrue(level(helper, anvil(helper, glaive.copy(), Enchantments.PUNCH, 2), Enchantments.PUNCH) == 2, "no Punch II on the glaive");
        // Lunge is built in since 2026-11-20 (a sprinting full swing), so a Lunge book no longer goes on
        helper.assertTrue(anvil(helper, glaive.copy(), Enchantments.LUNGE, 3).isEmpty(), "the glaive took a Lunge book");
        helper.assertTrue(anvil(helper, glaive.copy(), Enchantments.POWER, 5).isEmpty(), "the glaive took Power");
        helper.assertTrue(anvil(helper, glaive.copy(), Enchantments.MULTISHOT, 1).isEmpty(), "the glaive took Multishot");
        var breaker = new ItemStack(item("kingdoms:tidebreaker"));
        helper.assertTrue(level(helper, anvil(helper, breaker.copy(), Enchantments.LUNGE, 3), Enchantments.LUNGE) == 3, "no Lunge III on the Tidebreaker");
        helper.assertFalse(breaker.isDamageableItem(), "the Tidebreaker wears");
        helper.succeed();
    }

    /** Each of the glaive's new enchants does something: Punch knocks further, Piercing cuts armour, Lunge jabs forward. */
    @GameTest(maxTicks = 20)
    public void theGlaivesPunchPiercingAndLungeEachDoSomething(GameTestHelper helper) {
        var p = player(helper, 1.5, 2, 1.5, "kingdoms:thornglaive");
        var glaive = p.getMainHandItem();
        enchant(helper, glaive, Enchantments.PUNCH, 2);
        enchant(helper, glaive, Enchantments.PIERCING, 4);
        Mob target = still(helper, EntityTypes.ZOMBIE, 1.5, 2, 3.5);
        target.setDeltaMovement(Vec3.ZERO);
        foundry.mc.MeleeEnchants.punch(p, glaive, target);
        double flat = Math.hypot(target.getDeltaMovement().x, target.getDeltaMovement().z);
        helper.assertTrue(flat > 0.5, "Punch II did not knock the target back: " + target.getDeltaMovement());
        float through = foundry.mc.ArmourPierce.adjust(helper.getLevel(), glaive, 1.0f);
        helper.assertTrue(Math.abs(through - 0.6f) < 1e-4, "Piercing IV should let armour block 60%, got " + through);
        // a plain glaive pierces nothing
        helper.assertTrue(Math.abs(foundry.mc.ArmourPierce.adjust(helper.getLevel(), new ItemStack(item("kingdoms:thornglaive")), 1.0f) - 1.0f) < 1e-4,
                "a plain glaive pierced");
        // Lunge III, by book on the Tidebreaker (the glaive's own lunge is built in): 0.458 a level along the look, flat,
        // then not again until the attack cooldown is back
        var breaker = new ItemStack(item("kingdoms:tidebreaker"));
        enchant(helper, breaker, Enchantments.LUNGE, 3);
        p.setItemInHand(InteractionHand.MAIN_HAND, breaker);
        p.setYRot(0f);
        p.setXRot(0f);
        p.setDeltaMovement(Vec3.ZERO);
        p.getFoodData().setFoodLevel(20);
        foundry.mc.MeleeEnchants.readyForTest(p);
        long now = helper.getLevel().getServer().getTickCount();
        helper.assertTrue(foundry.mc.MeleeEnchants.lunge(p, now), "Lunge did not fire");
        var v = p.getDeltaMovement();
        helper.assertTrue(Math.abs(Math.hypot(v.x, v.z) - 0.458 * 3) < 1e-3 && Math.abs(v.y) < 1e-6, "Lunge III threw " + v);
        helper.assertFalse(foundry.mc.MeleeEnchants.lunge(p, now + 1), "Lunge fired again inside the attack cooldown");
        foundry.mc.MeleeEnchants.readyForTest(p);
        p.getFoodData().setFoodLevel(6);
        helper.assertFalse(foundry.mc.MeleeEnchants.lunge(p, now + 100), "Lunge fired on 6 food");
        helper.succeed();
    }

    /** The Tide Net pulls what it hit to the thrower; a boss or a mob of 100 health or more comes a quarter as far. */
    @GameTest(maxTicks = 20)
    public void theTideNetPullsAndHeavyMobsComeLess(GameTestHelper helper) {
        var p = player(helper, 1.5, 2, 1.5, "kingdoms:tide_net");
        Mob zombie = still(helper, EntityTypes.ZOMBIE, 1.5, 2, 7.5);
        foundry.mc.Effects.yank(p, zombie, 1.0, 0.25);
        helper.assertTrue(zombie.getDeltaMovement().z < -0.9, "the net did not pull the zombie in: " + zombie.getDeltaMovement());
        Mob ravager = still(helper, EntityTypes.RAVAGER, 4.5, 2, 7.5);
        helper.assertTrue(foundry.mc.Effects.heavy(ravager) && !foundry.mc.Effects.heavy(zombie) && !foundry.mc.Effects.heavy(p),
                "who counts as heavy is wrong");
        ravager.setDeltaMovement(Vec3.ZERO);
        foundry.mc.Effects.yank(p, ravager, 1.0, 0.0);
        double pulled = Math.hypot(ravager.getDeltaMovement().x, ravager.getDeltaMovement().z);
        helper.assertTrue(pulled <= 0.25 + 1e-6, "a heavy mob was pulled " + pulled);
        var net = foundry.mc.FoundryMod.loaded().items().get(foundry.core.Ident.parse("kingdoms:tide_net"));
        helper.assertTrue(net.mechanics().stream().flatMap(m -> m.actions().stream()).anyMatch(a -> a.type().equals("knockback")
                && "true".equals(a.param("yank", "false")) && "true".equals(a.param("only_hurt", "false"))),
                "the net's hit has no pull that only lands on what it hurt");
        helper.succeed();
    }

    /**
     * A bleed: a stack a blow, three at most, 0.5 a stack a second, and no knockback from a bite. The Oathblade's bleed
     * was cut (owner, 2026-11-14: "no bleed"); the bleed action stays for other content.
     */
    @GameTest(maxTicks = 140)
    public void aBleedStacksToThreeAndBitesAndTheOathbladeHasNone(GameTestHelper helper) {
        var p = player(helper, 1.5, 2, 1.5, "kingdoms:aurelia_oathblade_1");
        Mob target = golem(helper, 1.5, 2, 4.5);
        for (int i = 0; i < 4; i++) foundry.mc.Bleed.cut(p, target, 0.5, 4, 3, 0xB0101A);
        helper.assertValueEqual(foundry.mc.Bleed.stacks(target), 3, "stacks after four cuts");
        helper.assertValueEqual(foundry.mc.Bleed.line(2, 3), "Bleed 2/3", "the action bar line");
        float before = target.getHealth();
        helper.runAfterDelay(23, () -> {
            helper.assertTrue(Math.abs(before - target.getHealth() - 1.5f) < 0.01f, "one bite at 3 stacks should do 1.5, did " + (before - target.getHealth()));
            helper.assertTrue(target.getDeltaMovement().horizontalDistanceSqr() < 1e-6, "a bite knocked the target back");
        });
        helper.runAfterDelay(4 * 20 + 25, () -> {
            helper.assertValueEqual(foundry.mc.Bleed.stacks(target), 0, "the bleed outlasted 4s");
            var blade = foundry.mc.FoundryMod.loaded().items().get(foundry.core.Ident.parse("kingdoms:aurelia_oathblade_1"));
            helper.assertFalse(blade.mechanics().stream().flatMap(m -> m.actions().stream()).anyMatch(a -> a.type().equals("bleed")),
                    "the Oathblade still bleeds");
            helper.succeed();
        });
    }

    /**
     * The staff's root and poison are half again, and a rooted player cannot be rooted again for 5s after. Thorn Bolt and
     * its poison were cut (owner, 2026-11-14); Bramble Burst is the left click, with a 0.9s recharge since 2026-11-18
     * (owner: "faeloria staff can spam the left click attack a bit too much").
     */
    @GameTest(maxTicks = 20)
    public void theStaffRootIsLongerAndGuarded(GameTestHelper helper) {
        var staff = foundry.mc.FoundryMod.loaded().items().get(foundry.core.Ident.parse("kingdoms:faeloria_staff_1"));
        var actions = staff.mechanics().stream().flatMap(m -> m.actions().stream()).toList();
        helper.assertTrue(actions.stream().anyMatch(a -> a.type().equals("apply_effect") && a.param("effect", "").equals("minecraft:slowness")
                && a.param("duration", "").equals("60") && a.param("root_guard", "").equals("100")), "the root is not 3s and guarded");
        helper.assertTrue(actions.stream().anyMatch(a -> a.type().equals("apply_effect") && a.param("effect", "").equals("minecraft:poison")
                && a.param("duration", "").equals("150")), "the burst's poison is not 7.5s");
        helper.assertTrue(staff.mechanics().stream().anyMatch(m -> m.trigger() == foundry.core.mechanics.Trigger.ON_SWING
                && "Bramble Burst".equals(m.name()) && m.cooldownTicks() == 18), "Bramble Burst is not the left click with a 0.9s recharge");
        helper.assertFalse(staff.mechanics().stream().anyMatch(m -> "Thorn Bolt".equals(m.name())), "Thorn Bolt is still there");
        var victim = player(helper, 1.5, 2, 1.5, null);
        helper.assertTrue(foundry.mc.RootGuard.allow(victim, 60, 100), "the first root was refused");
        helper.assertFalse(foundry.mc.RootGuard.allow(victim, 30, 100), "a second root chained onto the first");
        Mob mob = still(helper, EntityTypes.ZOMBIE, 3.5, 2, 3.5);
        helper.assertTrue(foundry.mc.RootGuard.allow(mob, 60, 100) && foundry.mc.RootGuard.allow(mob, 60, 100), "a mob was guarded");
        helper.succeed();
    }

    /**
     * Fairy Fire: the target burns and its armour is halved for the time, with fire resistance only the burn stops, and
     * the armour comes back exactly when it ends. The wand's sparkle bolt sets it again since 2026-11-17 (owner: "Everdelle
     * needs to keep it's faerie fire"), 3s at half armour, and keeps its 3s of Slowness I (2026-11-14) beside it.
     */
    @GameTest(maxTicks = 80)
    public void fairyFireBurnsAndHalvesArmour(GameTestHelper helper) {
        Mob zombie = still(helper, EntityTypes.ZOMBIE, 1.5, 2, 1.5);
        zombie.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
        Mob shielded = still(helper, EntityTypes.ZOMBIE, 4.5, 2, 1.5);
        shielded.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
        shielded.addEffect(new net.minecraft.world.effect.MobEffectInstance(MobEffects.FIRE_RESISTANCE, 400));
        helper.runAfterDelay(1, () -> {
            double armour = zombie.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR);
            helper.assertTrue(armour > 0, "the zombie has no armour to halve");
            foundry.mc.FairyFire.light(zombie, 40, 0.5, 0xF59AC4);
            foundry.mc.FairyFire.light(shielded, 40, 0.5, 0xF59AC4);
            helper.assertTrue(Math.abs(zombie.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR) - armour / 2) < 1e-6,
                    "Fairy Fire did not halve the armour");
            helper.assertTrue(zombie.isOnFire() && foundry.mc.FairyFire.on(zombie), "Fairy Fire did not set it burning");
        });
        float[] hp = new float[1];
        helper.runAfterDelay(2, () -> hp[0] = shielded.getHealth());
        helper.runAfterDelay(30, () -> {
            helper.assertTrue(shielded.getHealth() >= hp[0], "fire resistance did not stop the burn");
            helper.assertTrue(foundry.mc.FairyFire.on(shielded) && shielded.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR)
                    < 7.0, "fire resistance stopped the armour cut too");
        });
        helper.runAfterDelay(45, () -> {
            helper.assertFalse(foundry.mc.FairyFire.on(zombie), "Fairy Fire outlasted its time");
            helper.assertTrue(zombie.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR).getModifier(foundry.mc.FairyFire.MODIFIER) == null,
                    "the armour cut outlasted Fairy Fire");
            var wand = foundry.mc.FoundryMod.loaded().items().get(foundry.core.Ident.parse("kingdoms:everdelle_wand_1"));
            for (String rank : java.util.List.of("1", "2", "3")) {
                var w = foundry.mc.FoundryMod.loaded().items().get(foundry.core.Ident.parse("kingdoms:everdelle_wand_" + rank));
                helper.assertTrue(w.mechanics().stream().flatMap(m -> m.actions().stream()).anyMatch(a -> a.type().equals("fairy_fire")
                        && a.param("ticks", "").equals("70") && a.param("armour", "").equals("0.5")),
                        "the sparkle bolt of rank " + rank + " sets no 3.5s of Fairy Fire at half armour");
            }
            helper.assertTrue(wand.mechanics().stream().flatMap(m -> m.actions().stream()).anyMatch(a -> a.type().equals("apply_effect")
                    && a.param("effect", "").equals("minecraft:slowness") && a.param("duration", "").equals("70")
                    && a.param("amplifier", "0").equals("0")), "the sparkle bolt has no 3.5s of Slowness I (owner, 2026-11-18)");
            helper.succeed();
        });
    }

    // ---- Tidebreaker ----

    private static ServerPlayer merfolk(GameTestHelper helper, double x, double z) {
        var p = player(helper, x, 2, z, "kingdoms:tidebreaker");
        TestPerms.grant(p, "race:azurius");
        return p;
    }

    /** Swims the player {@code blocks} along x in half block steps, all this tick, as the tracker sees it. */
    private static void swim(GameTestHelper helper, ServerPlayer p, double blocks) {
        long now = helper.getLevel().getServer().getTickCount();
        p.setSwimming(true);
        Tidewater.sample(p, now);
        for (double done = 0; done < blocks - 1e-9; done += 0.5) {
            p.snapTo(p.getX() + 0.5, p.getY(), p.getZ(), 0f, 0f);
            Tidewater.sample(p, now);
        }
        p.setSwimming(false);
    }

    /** On land it is a plain 6 damage blow, no crash. */
    @GameTest(maxTicks = 20)
    public void aTidebreakerOnLandHitsForSix(GameTestHelper helper) {
        var p = merfolk(helper, 1.5, 1.5);
        Mob target = golem(helper, 3.5, 2, 1.5);
        float before = target.getHealth();
        ready(p);
        p.attack(target);
        float lost = before - target.getHealth();
        helper.assertTrue(Math.abs(lost - 6f) < 0.01f, "a land blow does 6, did " + lost);
        helper.assertTrue(Tidewater.lastBonus(p) == 0, "and carries no crash");
        helper.succeed();
    }

    /** 8 blocks of swimming adds 12 + 6 = 18 to the blow; the momentum is then spent, so the next blow is plain. */
    @GameTest(maxTicks = 20)
    public void aTidebreakerCrashAddsItsMomentumAndThenResets(GameTestHelper helper) {
        var p = merfolk(helper, 0.5, 1.5);
        Mob target = golem(helper, 6.5, 2, 1.5);
        swim(helper, p, 8);
        helper.assertTrue(Math.abs(Tidewater.blocks(p) - 8) < 0.01, "8 blocks of momentum tracked, got " + Tidewater.blocks(p));
        float before = target.getHealth();
        ready(p);
        p.attack(target);
        float lost = before - target.getHealth();
        helper.assertTrue(Math.abs(lost - 24f) < 0.01f, "6 and a crash of 18, did " + lost);
        helper.assertTrue(Tidewater.blocks(p) == 0, "the blow spent the momentum");
        target.damageCooldownTime = 0;
        before = target.getHealth();
        ready(p);
        p.attack(target);
        helper.assertTrue(Math.abs(before - target.getHealth() - 6f) < 0.01f, "the next blow is plain 6, did " + (before - target.getHealth()));
        helper.succeed();
    }

    /** A swing at nothing spends it too, and so does a blow from someone else. */
    @GameTest(maxTicks = 20)
    public void aMissOrABlowTakenSpendsTheMomentum(GameTestHelper helper) {
        var p = merfolk(helper, 0.5, 1.5);
        swim(helper, p, 4);
        Tidewater.swung(p);
        helper.assertTrue(Tidewater.blocks(p) == 0, "a missed swing spends it");
        swim(helper, p, 4);
        Mob brute = still(helper, EntityTypes.HUSK, 0.5, 2, 4.5);
        var world = helper.getLevel();
        p.hurtServer(world, world.damageSources().mobAttack(brute), 1f);
        helper.assertTrue(Tidewater.blocks(p) == 0, "being struck spends it");
        swim(helper, p, 4);
        p.damageCooldownTime = 0;
        p.hurtServer(world, world.damageSources().fall(), 1f);
        helper.assertTrue(Tidewater.blocks(p) > 3.9, "a fall onto the shore does not");
        helper.succeed();
    }

    /** A crash slows (Slowness II) and drags in what is within 2 blocks of the struck one; a Merfolk beside it is spared. */
    @GameTest(maxTicks = 20)
    public void aCrashUndertowSlowsAndPulls(GameTestHelper helper) {
        var p = merfolk(helper, 0.5, 1.5);
        Mob target = golem(helper, 5.5, 2, 1.5);
        Mob near = still(helper, EntityTypes.HUSK, 5.5, 2, 3.0);
        var friend = player(helper, 6.8, 2, 1.5, null);
        TestPerms.grant(friend, "race:azurius");
        swim(helper, p, 4);
        ready(p);
        p.attack(target);
        var slow = near.getEffect(MobEffects.SLOWNESS);
        helper.assertTrue(slow != null && slow.getAmplifier() == 1 && slow.getDuration() == 40, "the husk beside it: Slowness II 2s");
        helper.assertTrue(target.hasEffect(MobEffects.SLOWNESS), "and the one struck");
        helper.assertTrue(near.getDeltaMovement().z < -0.1, "the husk is pulled toward the impact: " + near.getDeltaMovement());
        helper.assertFalse(friend.hasEffect(MobEffects.SLOWNESS), "a Merfolk is spared");
        helper.assertFalse(p.hasEffect(MobEffects.SLOWNESS), "and never the wielder");
        helper.succeed();
    }

    /** Only a Merfolk crashes: anyone else's blow carries nothing, however far they swam. */
    @GameTest(maxTicks = 20)
    public void onlyMerfolkCrash(GameTestHelper helper) {
        var human = player(helper, 0.5, 2, 1.5, "kingdoms:tidebreaker");
        Mob target = golem(helper, 6.5, 2, 1.5);
        swim(helper, human, 8);
        float before = target.getHealth();
        ready(human);
        human.attack(target);
        helper.assertTrue(Tidewater.lastBonus(human) == 0 && before - target.getHealth() <= 6.01f,
                "no crash for a Human, lost " + (before - target.getHealth()));
        helper.succeed();
    }

    /** Density II adds 0.5 x 2 per block: 8 blocks give 18 + 8. */
    @GameTest(maxTicks = 20)
    public void densityRaisesTheCrash(GameTestHelper helper) {
        var p = merfolk(helper, 0.5, 1.5);
        enchant(helper, p.getMainHandItem(), Enchantments.DENSITY, 2);
        Mob target = golem(helper, 6.5, 2, 1.5);
        swim(helper, p, 8);
        ready(p);
        float before = target.getHealth();
        p.attack(target);
        helper.assertTrue(Math.abs(Tidewater.lastBonus(p) - 26) < 0.01, "a crash of 26, got " + Tidewater.lastBonus(p));
        helper.assertTrue(Math.abs(before - target.getHealth() - 32f) < 0.01f, "6 and 26, did " + (before - target.getHealth()));
        helper.succeed();
    }

    /** Wind Burst I throws the wielder up after a crash, as after a smash; not after a plain blow. */
    @GameTest(maxTicks = 20)
    public void windBurstLaunchesAfterACrash(GameTestHelper helper) {
        var p = merfolk(helper, 0.5, 1.5);
        enchant(helper, p.getMainHandItem(), Enchantments.WIND_BURST, 1);
        Mob target = golem(helper, 6.5, 2, 1.5);
        ready(p);
        p.setDeltaMovement(Vec3.ZERO);
        p.attack(target);
        helper.assertTrue(p.getDeltaMovement().y < 0.5, "a plain blow throws nobody: " + p.getDeltaMovement());
        swim(helper, p, 4);
        target.damageCooldownTime = 0;
        ready(p);
        p.attack(target);
        helper.assertTrue(p.getDeltaMovement().y > 0.9, "a crash throws the wielder up: " + p.getDeltaMovement());
        helper.succeed();
    }

    /** It takes the mace's enchantments, not a sword's, and Breach cuts through armour on its blow. */
    @GameTest(maxTicks = 20)
    public void itTakesMaceEnchantsAndBreachWorks(GameTestHelper helper) {
        var stack = new ItemStack(item("kingdoms:tidebreaker"));
        helper.assertTrue(stack.is(TagKey.create(Registries.ITEM, Identifier.parse("minecraft:enchantable/mace"))), "a mace for enchanting");
        for (var key : java.util.List.of(Enchantments.DENSITY, Enchantments.BREACH, Enchantments.WIND_BURST, Enchantments.SMITE,
                Enchantments.BANE_OF_ARTHROPODS, Enchantments.FIRE_ASPECT)) {
            helper.assertTrue(takes(helper, stack, key), "it takes " + key);
        }
        helper.assertFalse(takes(helper, stack, Enchantments.SHARPNESS) || takes(helper, stack, Enchantments.LOOTING),
                "but not Sharpness or Looting, as a mace");
        helper.assertFalse(takes(helper, stack, Enchantments.UNBREAKING) || takes(helper, stack, Enchantments.MENDING),
                "nor Unbreaking or Mending: it never wears out");
        var plain = merfolk(helper, 0.5, 0.5);
        var breach = merfolk(helper, 0.5, 4.5);
        enchant(helper, breach.getMainHandItem(), Enchantments.BREACH, 4);
        Mob a = still(helper, EntityTypes.ZOMBIE, 2.5, 2, 0.5);
        Mob b = still(helper, EntityTypes.ZOMBIE, 2.5, 2, 4.5);
        for (Mob z : java.util.List.of(a, b)) {
            z.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
            z.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.DIAMOND_LEGGINGS));
            ready(z);
        }
        float ha = a.getHealth(), hb = b.getHealth();
        ready(plain);
        ready(breach);
        plain.attack(a);
        breach.attack(b);
        float lostA = ha - a.getHealth(), lostB = hb - b.getHealth();
        helper.assertTrue(lostB > lostA + 1, "Breach IV gets through more armour: " + lostA + " plain, " + lostB + " with Breach");
        helper.succeed();
    }

    // ---- Glimmerlance ----

    private static ServerPlayer fairy(GameTestHelper helper, double x, double y, double z) {
        var p = player(helper, x, y, z, "kingdoms:glimmerlance");
        TestPerms.grant(p, "race:everdelle");
        foundry.mc.RaceTraitsRuntime.assign(p, foundry.core.RaceTraits.defaults().of("race:everdelle"));
        return p;
    }

    /** A real netherite spear: its charge, jab and numbers are vanilla's, and the melee stays under the yardstick. */
    @GameTest(maxTicks = 20)
    public void aGlimmerlanceIsARealSpear(GameTestHelper helper) {
        var stack = new ItemStack(item("kingdoms:glimmerlance"));
        var vanilla = new ItemStack(Items.NETHERITE_SPEAR);
        helper.assertTrue(stack.has(net.minecraft.core.component.DataComponents.KINETIC_WEAPON)
                && stack.has(net.minecraft.core.component.DataComponents.PIERCING_WEAPON), "it charges and jabs as a spear");
        helper.assertValueEqual(stack.get(net.minecraft.core.component.DataComponents.KINETIC_WEAPON),
                vanilla.get(net.minecraft.core.component.DataComponents.KINETIC_WEAPON), "the netherite spear's charge");
        helper.assertValueEqual(stack.get(net.minecraft.core.component.DataComponents.ATTRIBUTE_MODIFIERS),
                vanilla.get(net.minecraft.core.component.DataComponents.ATTRIBUTE_MODIFIERS), "and its melee numbers");
        var p = fairy(helper, 1.5, 2, 1.5);
        ready(p);
        double dps = p.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE)
                * p.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_SPEED);
        helper.assertTrue(dps <= 12.8, "melee a second " + dps + " is under 12.8");
        item("kingdoms:glimmerlance").use(helper.getLevel(), p, InteractionHand.MAIN_HAND);
        helper.assertTrue(p.isUsingItem(), "a Fairy's right click starts the charge");
        for (var key : java.util.List.of(Enchantments.LUNGE, Enchantments.SHARPNESS, Enchantments.SMITE, Enchantments.BANE_OF_ARTHROPODS,
                Enchantments.KNOCKBACK, Enchantments.FIRE_ASPECT, Enchantments.LOOTING, Enchantments.UNBREAKING, Enchantments.MENDING)) {
            helper.assertTrue(takes(helper, stack, key), "it takes " + key);
        }
        helper.succeed();
    }

    /** A gliding charge hit gives a wingbeat back, pops the Fairy up and lights the target; then waits 1.5s. */
    @GameTest(maxTicks = 20)
    public void skewerAndSoarRefundsAWingbeat(GameTestHelper helper) {
        var p = fairy(helper, 1.5, 4, 1.5);
        Mob target = still(helper, EntityTypes.HUSK, 1.5, 2, 3.5);
        int most = foundry.core.RaceTraits.defaults().of("race:everdelle").flight().beats();
        foundry.mc.FairyFlight.spend(p);
        helper.assertValueEqual(foundry.mc.FairyFlight.beatsLeft(p), most - 1, "one wingbeat spent");
        p.startFallFlying();
        item("kingdoms:glimmerlance").use(helper.getLevel(), p, InteractionHand.MAIN_HAND);
        p.setDeltaMovement(0, -0.4, 0.8);
        p.fallDistance = 6;
        var lance = p.getMainHandItem();
        float before = target.getHealth();
        lance.getItem().hurtEnemy(lance, target, p);
        helper.assertTrue(before - target.getHealth() >= 2.9f, "a gliding charge hit does 3 more, did " + (before - target.getHealth()));
        helper.assertValueEqual(foundry.mc.FairyFlight.beatsLeft(p), most, "the hit gave it back");
        helper.assertTrue(p.getDeltaMovement().y >= 0.59 && p.fallDistance == 0, "and popped the Fairy up: " + p.getDeltaMovement());
        var glow = target.getEffect(MobEffects.GLOWING);
        var drift = target.getEffect(MobEffects.SLOW_FALLING);
        helper.assertTrue(glow != null && glow.getDuration() == 60 && drift != null && drift.getDuration() == 20,
                "the target glows 3s and drifts 1s");
        foundry.mc.FairyFlight.spend(p);
        lance.getItem().hurtEnemy(lance, target, p);
        helper.assertValueEqual(foundry.mc.FairyFlight.beatsLeft(p), most - 1, "a second hit inside 1.5s gives nothing back");
        helper.succeed();
    }

    /**
     * Skewer and Soar's 3 (owner, 2026-11-13: the 9 Nov design, as magic) is magic: it goes through armour in full and wears none of it, where the old
     * physical 5 lost most of itself to armour and cost each piece a point (Ferny: "does no dmg", armour "melting").
     */
    @GameTest(maxTicks = 20)
    public void skewerAndSoarGoesThroughArmourAndWearsNone(GameTestHelper helper) {
        var p = fairy(helper, 1.5, 4, 1.5);
        Mob target = still(helper, EntityTypes.HUSK, 1.5, 2, 3.5);
        var armour = new net.minecraft.world.entity.EquipmentSlot[] {net.minecraft.world.entity.EquipmentSlot.HEAD,
                net.minecraft.world.entity.EquipmentSlot.CHEST, net.minecraft.world.entity.EquipmentSlot.LEGS,
                net.minecraft.world.entity.EquipmentSlot.FEET};
        var pieces = new net.minecraft.world.item.Item[] {net.minecraft.world.item.Items.NETHERITE_HELMET,
                net.minecraft.world.item.Items.NETHERITE_CHESTPLATE, net.minecraft.world.item.Items.NETHERITE_LEGGINGS,
                net.minecraft.world.item.Items.NETHERITE_BOOTS};
        for (int i = 0; i < 4; i++) target.setItemSlot(armour[i], new ItemStack(pieces[i]));
        p.startFallFlying();
        item("kingdoms:glimmerlance").use(helper.getLevel(), p, InteractionHand.MAIN_HAND);
        var lance = p.getMainHandItem();
        float before = target.getHealth();
        lance.getItem().hurtEnemy(lance, target, p);
        float took = before - target.getHealth();
        helper.assertTrue(Math.abs(took - 3f) < 0.01f, "through full netherite the bonus lands in full, 3, did " + took);
        var source = target.getLastDamageSource();
        helper.assertTrue(source != null && source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_ARMOR),
                "the bonus is magic: " + source);
        for (int i = 0; i < 4; i++) {
            helper.assertValueEqual(target.getItemBySlot(armour[i]).getDamageValue(), 0, armour[i] + " wore");
        }
        helper.succeed();
    }

    /** On the ground a charge hit is a plain spear hit, and nobody but a Fairy can charge it. */
    @GameTest(maxTicks = 20)
    public void onTheGroundItIsJustASpearAndOnlyForFairies(GameTestHelper helper) {
        var p = fairy(helper, 1.5, 2, 1.5);
        Mob target = still(helper, EntityTypes.HUSK, 1.5, 2, 3.5);
        item("kingdoms:glimmerlance").use(helper.getLevel(), p, InteractionHand.MAIN_HAND);
        var lance = p.getMainHandItem();
        lance.getItem().hurtEnemy(lance, target, p);
        helper.assertFalse(target.hasEffect(MobEffects.GLOWING), "no glow from a ground charge");
        var human = player(helper, 5.5, 2, 1.5, "kingdoms:glimmerlance");
        item("kingdoms:glimmerlance").use(helper.getLevel(), human, InteractionHand.MAIN_HAND);
        helper.assertFalse(human.isUsingItem(), "a Human cannot charge it");
        helper.succeed();
    }

    // ---- Aurelian Arquebus ----

    private static ServerPlayer gunner(GameTestHelper helper, double x, double z, int powder) {
        var p = player(helper, x, 2, z, "kingdoms:arquebus");
        TestPerms.grant(p, "race:aurelia");
        if (powder > 0) p.getInventory().add(new ItemStack(Items.GUNPOWDER, powder));
        return p;
    }

    /** Loading takes one gunpowder and leaves it loaded; with none it will not even start. */
    @GameTest(maxTicks = 20)
    public void loadingTakesGunpowder(GameTestHelper helper) {
        var p = gunner(helper, 1.5, 1.5, 2);
        helper.assertTrue(foundry.mc.MechanicHost.fireNamed("Load", p), "it loads");
        helper.assertValueEqual(p.getInventory().countItem(Items.GUNPOWDER), 1, "one gunpowder used");
        helper.assertTrue(foundry.mc.ArmsRuntime.flagOn(p, "kingdoms:arquebus", "loaded"), "and it is loaded");
        helper.assertFalse(foundry.mc.MechanicHost.fireNamed("Load", p), "one shot at a time");
        var dry = gunner(helper, 5.5, 1.5, 0);
        item("kingdoms:arquebus").use(helper.getLevel(), dry, InteractionHand.MAIN_HAND);
        helper.assertFalse(dry.isUsingItem() || foundry.mc.MechanicHost.fireNamed("Load", dry), "no gunpowder, no load");
        var human = player(helper, 5.5, 2, 5.5, "kingdoms:arquebus");
        human.getInventory().add(new ItemStack(Items.GUNPOWDER, 2));
        helper.assertFalse(foundry.mc.MechanicHost.fireNamed("Load", human), "only a Human of Aurelia can load it");
        helper.assertValueEqual(human.getInventory().countItem(Items.GUNPOWDER), 2, "and nothing was taken");
        helper.succeed();
    }

    /** A left click fires a loaded gun once; a shot flies 63 blocks and does 10 the whole way (owner, 2026-11-14). */
    @GameTest(maxTicks = 20)
    public void aShotHitsForTenAllTheWay(GameTestHelper helper) {
        var p = gunner(helper, 1.5, 1.5, 1);
        foundry.mc.MechanicHost.fireNamed("Load", p);
        // aimed at the sky, so the real bolt flies off over nobody's plot
        p.snapTo(p.getX(), p.getY(), p.getZ(), 0f, -90f);
        p.swing(InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, false);
        foundry.mc.Swings.observe(p, helper.getLevel().getServer().getTickCount() + 10);
        helper.assertValueEqual(foundry.mc.Bolts.liveFor(p.getUUID()), 1, "the shot is in the air");
        helper.assertFalse(foundry.mc.ArmsRuntime.flagOn(p, "kingdoms:arquebus", "loaded"), "and the gun is empty");
        Mob near = golem(helper, 1.5, 2, 6.5);
        float before = near.getHealth();
        foundry.mc.MechanicHost.strike("shot", p, near);
        helper.assertTrue(Math.abs(before - near.getHealth() - 10f) < 0.01f, "10 up close, did " + (before - near.getHealth()));
        // far off: moved 26 blocks away for the one strike, then gone
        near.damageCooldownTime = 0;
        near.snapTo(p.getX(), p.getY(), p.getZ() + 26, 0f, 0f);
        before = near.getHealth();
        foundry.mc.MechanicHost.strike("shot", p, near);
        float far = before - near.getHealth();
        near.discard();
        helper.assertTrue(Math.abs(far - 10f) < 0.01f, "10 at 26 blocks too, did " + far);
        var gun = foundry.mc.FoundryMod.loaded().items().get(foundry.core.Ident.parse("kingdoms:arquebus"));
        helper.assertTrue(gun.mechanics().stream().flatMap(m -> m.actions().stream()).filter(a -> a.type().equals("launch_bolt"))
                .allMatch(a -> a.param("range", "").startsWith("63")), "the shot does not fly 63 blocks");
        helper.succeed();
    }

    /**
     * Armour piercing: half of a shot goes through armour. Against diamond armour (20, toughness 8) a plain 10 would do
     * 3; with half piercing it does about 6.25 (1.25 through the armour, 5 past it).
     */
    @GameTest(maxTicks = 20)
    public void halfAShotGoesThroughArmour(GameTestHelper helper) {
        var p = gunner(helper, 1.5, 1.5, 0);
        Mob target = golem(helper, 1.5, 2, 6.5);
        target.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR).setBaseValue(20);
        target.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR_TOUGHNESS).setBaseValue(8);
        float before = target.getHealth();
        foundry.mc.MechanicHost.strike("shot", p, target);
        float did = before - target.getHealth();
        helper.assertTrue(did > 5.5f && did < 7f, "half the shot pierces diamond armour, did " + did);
        helper.succeed();
    }

    /** A raised shield facing the shooter stops a shot, and the shield wears. */
    @GameTest(maxTicks = 20)
    public void aRaisedShieldStopsAShot(GameTestHelper helper) {
        var p = gunner(helper, 1.5, 1.5, 0);
        var guard = player(helper, 1.5, 2, 5.5, null);
        guard.snapTo(guard.getX(), guard.getY(), guard.getZ(), 180f, 0f);
        guard.setYHeadRot(180f);
        guard.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.SHIELD));
        guard.startUsingItem(InteractionHand.MAIN_HAND);
        try {
            var f = LivingEntity.class.getDeclaredField("useItemRemaining");
            f.setAccessible(true);
            f.setInt(guard, f.getInt(guard) - 20);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        helper.assertTrue(guard.isBlocking(), "the shield is up");
        float health = guard.getHealth();
        foundry.mc.MechanicHost.strike("shot", p, guard);
        helper.assertTrue(guard.getHealth() == health, "the shield took the shot");
        helper.assertTrue(guard.getUseItem().getDamageValue() > 0, "and wore for it");
        helper.succeed();
    }

    /** Steady Aim was cut (owner, 2026-11-14): sneaking or not, the right click loads, and nothing else. */
    @GameTest(maxTicks = 20)
    public void aSneakingRightClickLoadsAndThereIsNoSteadyAim(GameTestHelper helper) {
        var p = gunner(helper, 1.5, 1.5, 1);
        p.setShiftKeyDown(true);
        helper.assertTrue(foundry.mc.MechanicHost.fireNamed("Load", p), "sneaking, it loads");
        helper.assertFalse(foundry.mc.MechanicHost.fireNamed("Steady Aim", p), "and there is no Steady Aim");
        helper.assertFalse(p.hasEffect(MobEffects.SLOWNESS), "so the shooter is not slowed");
        helper.succeed();
    }

    // ---- Arquebus enchantments (owner, 2026-11-09) ----

    private static net.minecraft.core.Holder<Enchantment> ench(GameTestHelper helper, String id) {
        return helper.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                .getOrThrow(ResourceKey.create(Registries.ENCHANTMENT, Identifier.parse(id)));
    }

    /** A gunner whose gun carries these enchantments, as "id", level pairs. */
    private static ServerPlayer enchantedGunner(GameTestHelper helper, double x, double z, int powder, Object... levels) {
        var p = gunner(helper, x, z, powder);
        for (int i = 0; i < levels.length; i += 2) p.getMainHandItem().enchant(ench(helper, (String) levels[i]), (Integer) levels[i + 1]);
        return p;
    }

    /**
     * The gun takes Breach, Power, Punch, Quick Charge and Flame by book at an anvil, and none of their tag mates:
     * no Infinity, Multishot, Piercing, Density, Wind Burst or durability enchantments. Bows and crossbows are untouched.
     */
    @GameTest(maxTicks = 20)
    public void theArquebusTakesItsFiveBooks(GameTestHelper helper) {
        var gun = new ItemStack(item("kingdoms:arquebus"));
        for (String id : java.util.List.of("minecraft:breach", "minecraft:power", "minecraft:punch", "minecraft:quick_charge",
                "minecraft:flame")) {
            helper.assertTrue(ench(helper, id).value().canEnchant(gun) && ench(helper, id).value().isSupportedItem(gun), "takes " + id);
        }
        for (String id : java.util.List.of("minecraft:infinity", "minecraft:multishot", "minecraft:piercing", "minecraft:density",
                "minecraft:wind_burst", "minecraft:unbreaking", "minecraft:mending", "minecraft:sharpness", "minecraft:smite")) {
            helper.assertFalse(ench(helper, id).value().canEnchant(gun) || ench(helper, id).value().isSupportedItem(gun), "refuses " + id);
        }
        helper.assertTrue(ench(helper, "minecraft:multishot").value().canEnchant(new ItemStack(Items.CROSSBOW)), "a crossbow still takes Multishot");
        helper.assertFalse(ench(helper, "minecraft:breach").value().canEnchant(new ItemStack(Items.BOW)), "and a bow still refuses Breach");
        helper.assertFalse(ench(helper, "minecraft:power").value().canEnchant(new ItemStack(item("kingdoms:windbreak"))),
                "the other ranged arms take none of them");
        // a real anvil: a Power book goes on, an Infinity book does not
        var p = gunner(helper, 1.5, 1.5, 0);
        var anvil = new net.minecraft.world.inventory.AnvilMenu(0, p.getInventory(),
                net.minecraft.world.inventory.ContainerLevelAccess.create(helper.getLevel(), p.blockPosition()));
        anvil.getSlot(0).set(gun.copy());
        anvil.getSlot(1).set(net.minecraft.world.item.enchantment.EnchantmentHelper.createBook(
                new net.minecraft.world.item.enchantment.EnchantmentInstance(ench(helper, "minecraft:power"), 5)));
        anvil.createResult();
        var out = anvil.getSlot(2).getItem();
        helper.assertTrue(net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(ench(helper, "minecraft:power"), out) == 5,
                "a Power V book goes on at the anvil");
        anvil.getSlot(1).set(net.minecraft.world.item.enchantment.EnchantmentHelper.createBook(
                new net.minecraft.world.item.enchantment.EnchantmentInstance(ench(helper, "minecraft:infinity"), 1)));
        anvil.createResult();
        helper.assertTrue(anvil.getSlot(2).getItem().isEmpty(), "an Infinity book does not");
        helper.succeed();
    }

    /** Power adds what GunEnchants says to each shot, near or far (no falloff since 2026-11-14). */
    @GameTest(maxTicks = 20)
    public void powerAddsToEveryShotNearOrFar(GameTestHelper helper) {
        var p = enchantedGunner(helper, 1.5, 1.5, 0, "minecraft:power", 5);
        float extra = (float) (foundry.core.GunEnchants.POWER_DAMAGE_PER_LEVEL * 5);
        Mob target = golem(helper, 1.5, 2, 6.5);
        float before = target.getHealth();
        foundry.mc.MechanicHost.strike("shot", p, target);
        helper.assertTrue(Math.abs(before - target.getHealth() - 10f - extra) < 0.01f, "up close, did " + (before - target.getHealth()));
        target.damageCooldownTime = 0;
        target.snapTo(p.getX(), p.getY(), p.getZ() + 30, 0f, 0f);
        before = target.getHealth();
        foundry.mc.MechanicHost.strike("shot", p, target);
        float at30 = before - target.getHealth();
        target.damageCooldownTime = 0;
        target.snapTo(p.getX(), p.getY(), p.getZ() + 36, 0f, 0f);
        before = target.getHealth();
        foundry.mc.MechanicHost.strike("shot", p, target);
        float at36 = before - target.getHealth();
        target.discard();
        helper.assertTrue(Math.abs(at30 - 10f - extra) < 0.01f, "full damage at 30 blocks with Power V, did " + at30);
        helper.assertTrue(Math.abs(at36 - 10f - extra) < 0.01f, "and at 36, did " + at36);
        helper.succeed();
    }

    /** Flame sets what a shot hurt alight; Punch knocks it further; neither touches a plain gun. */
    @GameTest(maxTicks = 20)
    public void flameAndPunchOnAShot(GameTestHelper helper) {
        var plain = gunner(helper, 1.5, 1.5, 0);
        var hot = enchantedGunner(helper, 5.5, 1.5, 0, "minecraft:flame", 1, "minecraft:punch", 2);
        Mob a = still(helper, EntityTypes.ZOMBIE, 1.5, 2, 4.5);
        Mob b = still(helper, EntityTypes.ZOMBIE, 5.5, 2, 4.5);
        a.setDeltaMovement(Vec3.ZERO);
        b.setDeltaMovement(Vec3.ZERO);
        foundry.mc.MechanicHost.strike("shot", plain, a);
        foundry.mc.MechanicHost.strike("shot", hot, b);
        helper.assertTrue(a.getRemainingFireTicks() <= 0, "a plain shot burns nothing");
        helper.assertTrue(b.getRemainingFireTicks() >= 80, "a Flame shot sets it alight, " + b.getRemainingFireTicks() + " ticks");
        double plainKnock = a.getDeltaMovement().horizontalDistance(), punchKnock = b.getDeltaMovement().horizontalDistance();
        helper.assertTrue(punchKnock > plainKnock + 0.5, "Punch II knocks further: " + punchKnock + " against " + plainKnock);
        helper.succeed();
    }

    /** Breach lets more of the armoured half of a shot through. */
    @GameTest(maxTicks = 20)
    public void breachCutsArmourOnAShot(GameTestHelper helper) {
        var plain = gunner(helper, 1.5, 1.5, 0);
        var breach = enchantedGunner(helper, 5.5, 1.5, 0, "minecraft:breach", 4);
        float[] did = new float[2];
        int i = 0;
        for (var p : java.util.List.of(plain, breach)) {
            Mob target = golem(helper, p == plain ? 1.5 : 5.5, 2, 6.5);
            target.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR).setBaseValue(20);
            target.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR_TOUGHNESS).setBaseValue(8);
            float before = target.getHealth();
            foundry.mc.MechanicHost.strike("shot", p, target);
            did[i++] = before - target.getHealth();
        }
        helper.assertTrue(did[1] > did[0] + 1f, "Breach IV does more through diamond armour: " + did[1] + " against " + did[0]);
        helper.succeed();
    }

    /** Quick Charge III loads in 22 ticks instead of 25, through the real right click. */
    @GameTest(maxTicks = 40)
    public void quickChargeLoadsSooner(GameTestHelper helper) {
        var plain = gunner(helper, 1.5, 1.5, 1);
        var quick = enchantedGunner(helper, 5.5, 1.5, 1, "minecraft:quick_charge", 3);
        for (var p : java.util.List.of(plain, quick)) item("kingdoms:arquebus").use(helper.getLevel(), p, InteractionHand.MAIN_HAND);
        helper.runAfterDelay(23, () -> {
            for (var p : java.util.List.of(plain, quick)) {
                if (p.isUsingItem()) p.getMainHandItem().getItem().releaseUsing(p.getMainHandItem(), helper.getLevel(), p, 0);
            }
            helper.assertTrue(foundry.mc.ArmsRuntime.flagOn(quick, "kingdoms:arquebus", "loaded"), "Quick Charge III is loaded by 23 ticks");
            helper.assertFalse(foundry.mc.ArmsRuntime.flagOn(plain, "kingdoms:arquebus", "loaded"), "a plain gun is not");
            helper.succeed();
        });
    }

    // ---- Quake Maul ----

    private static ServerPlayer dwarf(GameTestHelper helper, double x, double z) {
        var p = player(helper, x, 2, z, "kingdoms:quake_maul");
        TestPerms.grant(p, "race:azrak");
        return p;
    }

    private static void floor(GameTestHelper helper) {
        for (int x = 0; x < 8; x++) for (int z = 0; z < 8; z++) helper.setBlock(new net.minecraft.core.BlockPos(x, 1, z),
                net.minecraft.world.level.block.Blocks.STONE);
    }

    /** The slam hurts and throws up a grounded mob in the line, leaves one beside it alone, and drifts a flyer above. */
    @GameTest(maxTicks = 40)
    public void aSlamHitsTheLineAndDriftsFlyers(GameTestHelper helper) {
        floor(helper);
        var p = dwarf(helper, 1.5, 0.5);
        Mob inLine = golem(helper, 1.5, 2, 5.5);
        Mob hopper = still(helper, EntityTypes.HUSK, 2.5, 2, 3.5);
        Mob aside = still(helper, EntityTypes.HUSK, 6.5, 2, 4.5);
        var flyer = player(helper, 1.5, 6, 4.5, null);
        TestPerms.grant(flyer, "race:everdelle");
        foundry.mc.RaceTraitsRuntime.assign(flyer, foundry.core.RaceTraits.defaults().of("race:everdelle"));
        int most = foundry.core.RaceTraits.defaults().of("race:everdelle").flight().beats();
        helper.runAfterDelay(10, () -> {
            for (Mob m : java.util.List.of(inLine, hopper, aside)) m.setOnGround(true);
            p.snapTo(p.getX(), p.getY(), p.getZ(), 0f, 0f);
            flyer.snapTo(flyer.getX(), helper.absoluteVec(new Vec3(0, 6, 0)).y, flyer.getZ(), 0f, 0f);
            flyer.setOnGround(false);
            float a = inLine.getHealth(), b = aside.getHealth();
            helper.assertTrue(foundry.mc.MechanicHost.fireNamed("Slam", p), "the Slam goes off");
            helper.assertTrue(Math.abs(a - inLine.getHealth() - 10f) < 0.01f, "10 to the golem in the line, did " + (a - inLine.getHealth()));
            helper.assertTrue(hopper.getDeltaMovement().y > 0.3, "the husk in it is thrown up: " + hopper.getDeltaMovement());
            helper.assertTrue(aside.getHealth() == b, "the one beside the line is untouched");
            var drift = flyer.getEffect(MobEffects.SLOW_FALLING);
            helper.assertTrue(drift != null && drift.getDuration() == 40, "the flyer over it drifts down 2s");
            helper.assertValueEqual(foundry.mc.FairyFlight.beatsLeft(flyer), most - 1, "and loses a wingbeat");
            helper.assertFalse(flyer.getHealth() < flyer.getMaxHealth(), "a flyer takes no damage");
            helper.succeed();
        });
    }

    /**
     * The Slam's blow knocks a grounded target up 0.4 and the quake adds its lift on top, both cut by knockback
     * resistance (full netherite resists 0.4). At lift 0.9 a bare target leaves at 1.3 (about 9.4 blocks up, 6.4 fall
     * damage) and one in netherite at 0.78 (about 3.8 blocks, under 1): the fall alone never kills a full health target.
     */
    @GameTest(maxTicks = 40)
    public void theSlamThrowsHigherButNeverToADeadlyFall(GameTestHelper helper) {
        floor(helper);
        var p = dwarf(helper, 1.5, 0.5);
        Mob bare = still(helper, EntityTypes.HUSK, 1.5, 2, 3.5);
        Mob heavy = still(helper, EntityTypes.PIGLIN, 2.5, 2, 5.5);
        heavy.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.NETHERITE_HELMET));
        heavy.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.NETHERITE_CHESTPLATE));
        heavy.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.NETHERITE_LEGGINGS));
        heavy.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.NETHERITE_BOOTS));
        helper.runAfterDelay(10, () -> {
            for (Mob m : java.util.List.of(bare, heavy)) {
                m.setOnGround(true);
                m.setDeltaMovement(Vec3.ZERO);
            }
            p.snapTo(p.getX(), p.getY(), p.getZ(), 0f, 0f);
            helper.assertTrue(foundry.mc.MechanicHost.fireNamed("Slam", p), "the Slam goes off");
            double lift = 0;
            for (var m : foundry.mc.FoundryMod.loaded().items().get(foundry.core.Ident.parse("kingdoms:quake_maul")).mechanics()) {
                for (var a : m.actions()) if (a.type().equals("shockwave")) lift = a.decimalParam("lift", 0);
            }
            double vb = bare.getDeltaMovement().y, vh = heavy.getDeltaMovement().y;
            helper.assertTrue(Math.abs(lift - 0.9) < 1e-9, "the shipped lift is 0.9: " + lift);
            helper.assertTrue(Math.abs(vb - (0.4 + lift)) < 0.01, "a bare target leaves at the blow's 0.4 and the lift: " + vb);
            helper.assertTrue(Math.abs(vh - 0.6 * (0.4 + lift)) < 0.01, "full netherite resists 0.4 of both: " + vh);
            foundry.mc.FoundryMod.LOG.info(String.format(java.util.Locale.ROOT,
                    "BALANCE Slam launch: bare %.2f a tick, %.1f blocks up, %.1f fall damage; netherite %.2f, %.1f blocks, %.1f",
                    vb, peak(vb), Math.max(0, peak(vb) - 3), vh, peak(vh), Math.max(0, peak(vh) - 3)));
            helper.assertTrue(peak(vb) - 3 < 20 && peak(vh) - 3 < 1, "the fall alone never kills: " + peak(vb) + ", " + peak(vh));
            helper.succeed();
        });
    }

    /** How high a living thing thrown up at v a tick climbs (gravity 0.08, drag 0.98 a tick). */
    private static double peak(double v) {
        double y = 0;
        while (v > 0) {
            y += v;
            v = (v - 0.08) * 0.98;
        }
        return y;
    }

    /** Underground (no sky over the wielder) the Slam is back in 10s; in the open it takes 14. */
    @GameTest(maxTicks = 260)
    public void underGroundTheSlamIsBackSooner(GameTestHelper helper) {
        floor(helper);
        var deep = dwarf(helper, 1.5, 1.5);
        var open = dwarf(helper, 6.5, 1.5);
        for (int x = 0; x < 4; x++) for (int z = 0; z < 4; z++) helper.setBlock(new net.minecraft.core.BlockPos(x, 5, z),
                net.minecraft.world.level.block.Blocks.STONE);
        // the sky test reads light, which catches up with the ceiling a few ticks later
        helper.runAfterDelay(20, () -> {
            helper.assertTrue(foundry.mc.MechanicHost.fireNamed("Slam", deep) && foundry.mc.MechanicHost.fireNamed("Slam", open), "both slam");
            helper.runAfterDelay(205, () -> {
                helper.assertTrue(foundry.mc.MechanicHost.fireNamed("Slam", deep), "the deep one is back after 10s");
                helper.assertFalse(foundry.mc.MechanicHost.fireNamed("Slam", open), "the open one is not");
                helper.succeed();
            });
        });
    }

    /** Breach cuts armour on the slam's damage, Density adds 1 a level, and Wind Burst throws the Dwarf up after. */
    @GameTest(maxTicks = 40)
    public void maceEnchantsWorkOnTheSlam(GameTestHelper helper) {
        floor(helper);
        var plain = dwarf(helper, 0.5, 0.5);
        var breach = dwarf(helper, 3.5, 0.5);
        var dense = dwarf(helper, 6.5, 0.5);
        enchant(helper, breach.getMainHandItem(), Enchantments.BREACH, 4);
        enchant(helper, dense.getMainHandItem(), Enchantments.DENSITY, 2);
        enchant(helper, dense.getMainHandItem(), Enchantments.WIND_BURST, 1);
        Mob a = still(helper, EntityTypes.ZOMBIE, 0.5, 2, 4.5);
        Mob b = still(helper, EntityTypes.ZOMBIE, 3.5, 2, 4.5);
        Mob g = golem(helper, 6.5, 2, 5.5);
        for (Mob z : java.util.List.of(a, b)) {
            z.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
            z.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.DIAMOND_LEGGINGS));
            ready(z);
        }
        helper.runAfterDelay(10, () -> {
            // a NoAI mob does not move, so it never lands by itself: stood on the floor
            for (Mob m : java.util.List.of(a, b, g)) m.setOnGround(true);
            float ha = a.getHealth(), hb = b.getHealth(), hg = g.getHealth();
            dense.setDeltaMovement(Vec3.ZERO);
            for (var d : java.util.List.of(plain, breach, dense)) {
                d.snapTo(d.getX(), d.getY(), d.getZ(), 0f, 0f);
                foundry.mc.MechanicHost.fireNamed("Slam", d);
            }
            helper.assertTrue(hb - b.getHealth() > ha - a.getHealth() + 1, "Breach gets through: " + (ha - a.getHealth()) + " plain, "
                    + (hb - b.getHealth()) + " with Breach IV");
            helper.assertTrue(Math.abs(hg - g.getHealth() - 12f) < 0.01f, "Density II: 10 and 2, did " + (hg - g.getHealth()));
            helper.assertTrue(dense.getDeltaMovement().y > 0.9, "Wind Burst throws the Dwarf up: " + dense.getDeltaMovement());
            helper.succeed();
        });
    }

    /** Only a Dwarf can slam; the Maul takes the mace's enchantments. */
    @GameTest(maxTicks = 20)
    public void onlyDwarvesSlam(GameTestHelper helper) {
        var human = player(helper, 1.5, 2, 1.5, "kingdoms:quake_maul");
        helper.assertFalse(foundry.mc.MechanicHost.fireNamed("Slam", human), "a Human cannot slam");
        var stack = new ItemStack(item("kingdoms:quake_maul"));
        for (var key : java.util.List.of(Enchantments.BREACH, Enchantments.DENSITY, Enchantments.WIND_BURST, Enchantments.SMITE,
                Enchantments.FIRE_ASPECT)) {
            helper.assertTrue(takes(helper, stack, key), "it takes " + key);
        }
        helper.assertFalse(takes(helper, stack, Enchantments.SHARPNESS), "not Sharpness");
        helper.assertFalse(takes(helper, stack, Enchantments.UNBREAKING) || takes(helper, stack, Enchantments.MENDING),
                "nor Unbreaking or Mending: it never wears out");
        helper.succeed();
    }

    // ---- ExcellentEnchants ----

    private static final ResourceKey<Enchantment> VENOM = ResourceKey.create(Registries.ENCHANTMENT,
            Identifier.fromNamespaceAndPath("excellentenchants", "venom"));

    /**
     * The maces and the spear take the server's ExcellentEnchants weapon set (Venom here, from the copy under
     * data/excellentenchants) by anvil and book, as the other melee arms do; the table keeps it for swords. Ranged and
     * shield items do not, and the Arquebus takes only its five gun enchantments (theArquebusTakesItsFiveBooks).
     */
    @GameTest(maxTicks = 20)
    public void theMacesAndSpearTakeExcellentEnchants(GameTestHelper helper) {
        var venom = helper.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(VENOM).value();
        for (String id : java.util.List.of("kingdoms:quake_maul", "kingdoms:tidebreaker", "kingdoms:glimmerlance",
                "kingdoms:gutting_knife", "kingdoms:thornglaive")) {
            helper.assertTrue(takes(helper, new ItemStack(item(id)), VENOM), id + " takes Venom");
        }
        for (String id : java.util.List.of("kingdoms:quake_maul", "kingdoms:tidebreaker", "kingdoms:glimmerlance")) {
            helper.assertFalse(venom.isPrimaryItem(new ItemStack(item(id))), id + " gets Venom from a book, not the table");
        }
        helper.assertTrue(venom.isPrimaryItem(new ItemStack(item("kingdoms:thornglaive"))), "a sword gets it at the table too");
        for (String id : java.util.List.of("kingdoms:arquebus", "kingdoms:windbreak", "kingdoms:trackers_sling",
                "kingdoms:tide_net", "kingdoms:stoneward")) {
            helper.assertFalse(takes(helper, new ItemStack(item(id)), VENOM), id + " does not take Venom");
        }
        helper.succeed();
    }

    // ---- Thornglaive ----

    private static ServerPlayer fae(GameTestHelper helper, double x, double z) {
        var p = player(helper, x, 2, z, "kingdoms:thornglaive");
        TestPerms.grant(p, "race:faeloria");
        return p;
    }

    private static void cut(ServerPlayer p, LivingEntity target) {
        var glaive = p.getMainHandItem();
        glaive.getItem().hurtEnemy(glaive, target, p);
    }

    /** The third thorn blooms: 4 damage, Poison I 3s and a root; the next bloom on that target waits 6s. */
    @GameTest(maxTicks = 20)
    public void threeThornsBloom(GameTestHelper helper) {
        var p = fae(helper, 1.5, 1.5);
        Mob target = still(helper, EntityTypes.VINDICATOR, 1.5, 2, 3.5);
        cut(p, target);
        cut(p, target);
        helper.assertValueEqual(foundry.mc.ArmsRuntime.marks(p, target, "thorn"), 2, "two thorns");
        float before = target.getHealth();
        cut(p, target);
        helper.assertTrue(Math.abs(before - target.getHealth() - 4f) < 0.01f, "the bloom does 4, did " + (before - target.getHealth()));
        var poison = target.getEffect(MobEffects.POISON);
        var root = target.getEffect(MobEffects.SLOWNESS);
        helper.assertTrue(poison != null && poison.getDuration() == 60 && root != null && root.getAmplifier() == 3
                && root.getDuration() == 30, "Poison I 3s and Slowness IV 1.5s");
        helper.assertValueEqual(foundry.mc.ArmsRuntime.marks(p, target, "thorn"), 0, "the thorns clear");
        target.removeAllEffects();
        for (int i = 0; i < 3; i++) cut(p, target);
        helper.assertFalse(target.hasEffect(MobEffects.POISON), "no second bloom inside 6s");
        helper.succeed();
    }

    /** An ambush from invisibility adds 4, counts as two thorns and ends the invisibility. */
    @GameTest(maxTicks = 20)
    public void anAmbushFromInvisibility(GameTestHelper helper) {
        var p = fae(helper, 1.5, 1.5);
        Mob target = golem(helper, 1.5, 2, 3.5);
        p.addEffect(new net.minecraft.world.effect.MobEffectInstance(MobEffects.INVISIBILITY, 200, 0));
        float before = target.getHealth();
        cut(p, target);
        helper.assertTrue(Math.abs(before - target.getHealth() - 4f) < 0.01f, "the ambush adds 4, did " + (before - target.getHealth()));
        helper.assertValueEqual(foundry.mc.ArmsRuntime.marks(p, target, "thorn"), 2, "two thorns");
        helper.assertFalse(p.hasEffect(MobEffects.INVISIBILITY), "and the Fae is seen");
        helper.succeed();
    }

    /** Within a second of a wing dash a blow is an ambush too; a Human with the glaive leaves no thorns. */
    @GameTest(maxTicks = 20)
    public void anAmbushAfterAWingDash(GameTestHelper helper) {
        var p = fae(helper, 1.5, 1.5);
        Mob target = golem(helper, 1.5, 2, 3.5);
        foundry.mc.DoubleJump.burst(p, foundry.core.RaceTraits.Dash.DEFAULT);
        float before = target.getHealth();
        cut(p, target);
        helper.assertTrue(Math.abs(before - target.getHealth() - 4f) < 0.01f, "the ambush adds 4, did " + (before - target.getHealth()));
        var human = player(helper, 5.5, 2, 1.5, "kingdoms:thornglaive");
        Mob other = still(helper, EntityTypes.HUSK, 5.5, 2, 3.5);
        cut(human, other);
        helper.assertValueEqual(foundry.mc.ArmsRuntime.marks(human, other, "thorn"), 0, "no thorns for a Human");
        helper.succeed();
    }

    /** The Fae fly as the Fairies do (2026-11-11), so within a second of a wingbeat a blow is an ambush as well. */
    @GameTest(maxTicks = 20)
    public void anAmbushAfterAWingbeat(GameTestHelper helper) {
        var p = fae(helper, 1.5, 1.5);
        Mob target = golem(helper, 1.5, 2, 3.5);
        foundry.mc.FairyFlight.beat(p, foundry.core.RaceTraits.defaults().of("race:faeloria").flight(), 1);
        float before = target.getHealth();
        cut(p, target);
        helper.assertTrue(Math.abs(before - target.getHealth() - 4f) < 0.01f, "the ambush adds 4, did " + (before - target.getHealth()));
        helper.assertValueEqual(foundry.mc.ArmsRuntime.marks(p, target, "thorn"), 2, "two thorns");
        helper.succeed();
    }

    /**
     * Briar Ward, a passive since 2026-11-14 (owner: "ward passive", ruled A): the first melee blow that lands raises it and
     * is not thorned; blows in the next 2s cost the attacker 3 each; then it stays down until 18s after it rose.
     */
    @GameTest(maxTicks = 80)
    public void briarWardRisesWhenStruckAndThornsTheNextBlows(GameTestHelper helper) {
        var p = fae(helper, 1.5, 1.5);
        Mob brute = golem(helper, 1.5, 2, 3.5);
        var world = helper.getLevel();
        p.setShiftKeyDown(true);
        item("kingdoms:thornglaive").use(world, p, InteractionHand.MAIN_HAND);
        p.setShiftKeyDown(false);
        float before = brute.getHealth();
        p.hurtServer(world, world.damageSources().mobAttack(brute), 2f);
        helper.assertTrue(brute.getHealth() == before, "a sneak right click raises nothing, and the blow that raises it is not thorned");
        // the ward rises at the end of the tick the blow landed in
        helper.runAfterDelay(1, () -> {
            p.damageCooldownTime = 0;
            p.hurtServer(world, world.damageSources().mobAttack(brute), 2f);
            helper.assertTrue(Math.abs(before - brute.getHealth() - 3f) < 0.01f, "the next blow costs the attacker 3, took " + (before - brute.getHealth()));
        });
        helper.runAfterDelay(46, () -> {
            float after = brute.getHealth();
            p.damageCooldownTime = 0;
            p.hurtServer(world, world.damageSources().mobAttack(brute), 2f);
            p.damageCooldownTime = 0;
            p.hurtServer(world, world.damageSources().mobAttack(brute), 2f);
            helper.assertTrue(brute.getHealth() == after, "the ward is down and does not rise again inside its 16s");
            helper.succeed();
        });
    }

    /**
     * A Foundry power's hit on a Thornglaive holder (owner review, 2026-11-17). Its damage lands while the power's own
     * mechanic runs, so the ward's on_hurt waits for the end of the tick instead of being refused. A physical blow from
     * within 6 blocks (an Arquebus shot up close) raises the ward like a melee blow; a magic one (a sparkle bolt) does
     * not, as Briar Ward is for blows.
     */
    @GameTest(maxTicks = 40)
    public void aFoundryPowersBlowRaisesBriarWardAndAMagicOneDoesNot(GameTestHelper helper) {
        var shot = fae(helper, 1.5, 1.5);
        var gun = gunner(helper, 1.5, 3.5, 0);
        var zapped = fae(helper, 5.5, 1.5);
        var wand = player(helper, 5.5, 2, 3.5, "kingdoms:everdelle_wand_1");
        TestPerms.grant(wand, "race:everdelle");
        Mob brute = golem(helper, 3.5, 2, 1.5);
        var world = helper.getLevel();
        float shotBefore = shot.getHealth(), zappedBefore = zapped.getHealth();
        helper.assertTrue(foundry.mc.MechanicHost.strike("shot", gun, shot), "the shot ran");
        helper.assertTrue(foundry.mc.MechanicHost.strike("sparkle", wand, zapped), "the sparkle ran");
        helper.assertTrue(shot.getHealth() < shotBefore && zapped.getHealth() < zappedBefore, "both powers hurt their Fae");
        helper.runAfterDelay(1, () -> {
            float before = brute.getHealth();
            shot.damageCooldownTime = 0;
            shot.hurtServer(world, world.damageSources().mobAttack(brute), 2f);
            helper.assertTrue(Math.abs(before - brute.getHealth() - 3f) < 0.01f,
                    "the shot raised the ward, so the next blow costs 3, took " + (before - brute.getHealth()));
            float mid = brute.getHealth();
            zapped.damageCooldownTime = 0;
            zapped.hurtServer(world, world.damageSources().mobAttack(brute), 2f);
            helper.assertTrue(brute.getHealth() == mid, "a magic sparkle raised no ward");
            helper.succeed();
        });
    }

    /**
     * The Tide Trident's hit in water or rain (owner, 2026-11-17: "tide trident needs to deal more extra damage and that
     * should be piercing"): 2, 2.5 and 3 extra by rank, magic damage that armour does not soften; nothing extra when dry.
     */
    @GameTest(maxTicks = 20)
    public void theTideTridentsWetHitIgnoresArmour(GameTestHelper helper) {
        float[] extra = {2f, 2.5f, 3f};
        for (int t = 0; t < 3; t++) {
            String id = "kingdoms:azurius_trident_" + (t + 1);
            var wet = player(helper, 1.5 + t * 2, 2, 1.5, id);
            var dry = player(helper, 1.5 + t * 2, 2, 5.5, id);
            TestPerms.grant(wet, "race:azurius");
            TestPerms.grant(dry, "race:azurius");
            try {
                var f = net.minecraft.world.entity.Entity.class.getDeclaredField("wasTouchingWater");
                f.setAccessible(true);
                f.setBoolean(wet, true);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
            Mob armoured = still(helper, EntityTypes.ZOMBIE, 1.5 + t * 2, 2, 3.5);
            armoured.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
            armoured.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.DIAMOND_LEGGINGS));
            Mob other = still(helper, EntityTypes.ZOMBIE, 1.5 + t * 2, 2, 7.5);
            float before = armoured.getHealth(), otherBefore = other.getHealth();
            var stack = wet.getMainHandItem();
            stack.getItem().hurtEnemy(stack, armoured, wet);
            float lost = before - armoured.getHealth();
            helper.assertTrue(Math.abs(lost - extra[t]) < 0.01f, id + " wet: " + extra[t] + " through diamond armour, lost " + lost);
            var dryStack = dry.getMainHandItem();
            dryStack.getItem().hurtEnemy(dryStack, other, dry);
            helper.assertTrue(other.getHealth() == otherBefore, id + " dry adds nothing, lost " + (otherBefore - other.getHealth()));
        }
        helper.succeed();
    }

    // ---- Sticky Shiv ----

    private static ServerPlayer goblin(GameTestHelper helper, double x, double z) {
        var p = player(helper, x, 2, z, "kingdoms:sticky_shiv");
        TestPerms.grant(p, "race:goblin");
        return p;
    }

    private static void stab(ServerPlayer p, LivingEntity target) {
        var shiv = p.getMainHandItem();
        shiv.getItem().hurtEnemy(shiv, target, p);
    }

    /** A hit nicks one consumable, never the totem or the armour, and only once in 5s from one player. */
    @GameTest(maxTicks = 20)
    public void aShivNicksOneSnack(GameTestHelper helper) {
        var g = goblin(helper, 1.5, 1.5);
        var mark = player(helper, 1.5, 2, 3.5, null);
        mark.getInventory().setItem(1, new ItemStack(Items.TOTEM_OF_UNDYING));
        mark.getInventory().setItem(2, new ItemStack(Items.DIAMOND_CHESTPLATE));
        mark.getInventory().setItem(3, new ItemStack(Items.GOLDEN_APPLE, 2));
        stab(g, mark);
        helper.assertValueEqual(mark.getInventory().countItem(Items.GOLDEN_APPLE), 1, "one golden apple nicked");
        helper.assertValueEqual(g.getInventory().countItem(Items.GOLDEN_APPLE), 1, "into the goblin's pocket");
        helper.assertTrue(mark.getInventory().countItem(Items.TOTEM_OF_UNDYING) == 1
                && mark.getInventory().countItem(Items.DIAMOND_CHESTPLATE) == 1, "never the totem or the armour");
        stab(g, mark);
        helper.assertValueEqual(mark.getInventory().countItem(Items.GOLDEN_APPLE), 1, "nothing more inside 5s");
        var human = player(helper, 5.5, 2, 1.5, "kingdoms:sticky_shiv");
        stab(human, mark);
        helper.assertValueEqual(mark.getInventory().countItem(Items.GOLDEN_APPLE), 1, "a Human's hand is not sticky");
        helper.succeed();
    }

    /** A full pocket drops the loot at the goblin's feet; a blow that is refused steals nothing. */
    @GameTest(maxTicks = 20)
    public void aFullPocketDropsItAndARefusedBlowTakesNothing(GameTestHelper helper) {
        var g = goblin(helper, 1.5, 1.5);
        for (int i = 0; i < 36; i++) if (g.getInventory().getItem(i).isEmpty()) g.getInventory().setItem(i, new ItemStack(Items.DIRT, 64));
        var mark = player(helper, 1.5, 2, 3.5, null);
        mark.getInventory().setItem(3, new ItemStack(Items.ENDER_PEARL, 4));
        stab(g, mark);
        helper.assertValueEqual(mark.getInventory().countItem(Items.ENDER_PEARL), 3, "a pearl nicked");
        var dropped = helper.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, g.getBoundingBox().inflate(2),
                e -> e.getItem().is(Items.ENDER_PEARL));
        helper.assertTrue(!dropped.isEmpty(), "and dropped at the goblin's feet");
        dropped.forEach(net.minecraft.world.entity.Entity::discard);
        var g2 = goblin(helper, 5.5, 1.5);
        var safe = player(helper, 5.5, 2, 3.5, null);
        safe.setGameMode(GameType.CREATIVE);
        safe.getInventory().setItem(3, new ItemStack(Items.GOLDEN_APPLE));
        ready(g2);
        g2.attack(safe);
        helper.assertValueEqual(safe.getInventory().countItem(Items.GOLDEN_APPLE), 1, "a blow that did not land takes nothing");
        helper.succeed();
    }

    /**
     * The Shiv has no right click power: the Smoke Bomb was cut (2026-11-14), then Pocket Sand (owner, 2026-11-17: "We can
     * get rid of pocket sand"). A right click with it leaves the use free, so a shield in the off hand raises.
     */
    @GameTest(maxTicks = 20)
    public void theShivHasNoRightClickAndTheOffHandShieldWorks(GameTestHelper helper) {
        var g = goblin(helper, 1.5, 1.5);
        var shiv = foundry.mc.FoundryMod.loaded().items().get(foundry.core.Ident.parse("kingdoms:sticky_shiv"));
        helper.assertFalse(shiv.mechanics().stream().anyMatch(m -> m.trigger() == foundry.core.mechanics.Trigger.ON_USE),
                "the Shiv still has a right click power");
        helper.assertFalse(foundry.mc.MechanicHost.fireNamed("Pocket Sand", g) || foundry.mc.MechanicHost.fireNamed("Smoke Bomb", g),
                "Pocket Sand or the Smoke Bomb still fires");
        g.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.SHIELD));
        var used = item("kingdoms:sticky_shiv").use(helper.getLevel(), g, InteractionHand.MAIN_HAND);
        helper.assertFalse(used.consumesAction() || g.isUsingItem(), "the Shiv's right click took the use: " + used);
        Items.SHIELD.use(helper.getLevel(), g, InteractionHand.OFF_HAND);
        helper.assertTrue(g.isUsingItem() && g.getUseItem().is(Items.SHIELD), "the off hand shield raises");
        helper.succeed();
    }

    /**
     * FoundryCooldowns.shift (owner, 2026-11-15, Charter's duel grace to rejoin): a paused fight does not recharge a
     * weapon ability for free. Ground Slam III (200 ticks) used at 0 and shifted by 100 at 50 is ready at 300, not before. A
     * recharge still running when a pause began keeps what it had left even if it ran out during the pause; one ready
     * before the pause stays ready; an unknown id and a zero pause change nothing.
     */
    @GameTest(maxTicks = 800)
    public void aPausedFightDoesNotRechargeAbilities(GameTestHelper helper) {
        ServerPlayer p = player(helper, 1.5, 2, 1.5, "kingdoms:azrak_pick_3");
        TestPerms.grant(p, "race:azrak");
        var server = helper.getLevel().getServer();
        long t0 = server.getTickCount();
        java.util.function.LongSupplier at = () -> server.getTickCount() - t0;
        // Mischief was cut (2026-11-14); Ground Slam III has the same 200 tick recharge
        java.util.function.BooleanSupplier slam = () -> foundry.mc.MechanicHost.fireNamed("Ground Slam", p);
        helper.assertTrue(slam.getAsBoolean(), "Ground Slam runs at tick 0");
        foundry.api.FoundryCooldowns.shift(java.util.UUID.randomUUID(), 100);  // an unknown id: nothing happens
        foundry.api.FoundryCooldowns.shift(p.getUUID(), 0);
        helper.runAfterDelay(50, () -> {
            helper.assertFalse(slam.getAsBoolean(), "Ground Slam is still recharging at tick " + at.getAsLong());
            foundry.api.FoundryCooldowns.shift(p.getUUID(), 100);
        });
        helper.runAfterDelay(200, () -> helper.assertFalse(slam.getAsBoolean(),
                "Ground Slam recharged through the pause at tick " + at.getAsLong()));
        helper.runAfterDelay(299, () -> helper.assertFalse(slam.getAsBoolean(),
                "Ground Slam is ready before 300, at tick " + at.getAsLong()));
        helper.runAfterDelay(300, () -> helper.assertTrue(slam.getAsBoolean(),
                "Ground Slam is not ready at tick " + at.getAsLong()));
        // used at 300, so ready at 500; a 30 tick pause from 490 to 520 leaves the 10 ticks it had
        helper.runAfterDelay(520, () -> {
            foundry.api.FoundryCooldowns.shift(p.getUUID(), 30);
            helper.assertFalse(slam.getAsBoolean(), "a pause that began before 500 gave the last 10 ticks free");
        });
        helper.runAfterDelay(529, () -> helper.assertFalse(slam.getAsBoolean(),
                "Ground Slam is ready before 530, at tick " + at.getAsLong()));
        helper.runAfterDelay(530, () -> helper.assertTrue(slam.getAsBoolean(),
                "Ground Slam is not ready at 530, at tick " + at.getAsLong()));
        // used at 530, so ready at 730; a pause from 735 to 740 began after it was ready, so it stays ready
        helper.runAfterDelay(740, () -> {
            foundry.api.FoundryCooldowns.shift(p.getUUID(), 5);
            helper.assertTrue(slam.getAsBoolean(), "a pause after it was ready took the ability away");
            helper.succeed();
        });
    }

    /**
     * The Thornglaive's built-in lunge (owner, 2026-11-20: "Sprint and swing: lunge forward", "Built-in, no book"): a full
     * sprinting swing, at a mob or at the air, throws the wielder forward as Lunge I (0.458, flat); not without the sprint,
     * not on a half swing, not on under 7 food, and not with a plain sword.
     */
    @GameTest(maxTicks = 20)
    public void theGlaiveLungesOnASprintingFullSwing(GameTestHelper helper) {
        var p = player(helper, 1.5, 2, 1.5, "kingdoms:thornglaive");
        long now = helper.getLevel().getServer().getTickCount();
        p.setYRot(0f);
        p.setXRot(0f);
        p.getFoodData().setFoodLevel(20);
        ready(p);
        p.setDeltaMovement(Vec3.ZERO);
        p.setSprinting(false);
        foundry.mc.MeleeEnchants.readyForTest(p);
        helper.assertFalse(foundry.mc.MeleeEnchants.sprintLunge(p, now, true), "it lunged without a sprint");
        p.setSprinting(true);
        helper.assertTrue(foundry.mc.MeleeEnchants.sprintLunge(p, now, true), "a sprinting full blow did not lunge");
        var v = p.getDeltaMovement();
        helper.assertTrue(Math.abs(Math.hypot(v.x, v.z) - 0.458) < 1e-3 && Math.abs(v.y) < 1e-6, "not a Lunge I push: " + v);
        // at the air: read from the end of the last tick, since the swing has already reset the meter
        p.setDeltaMovement(Vec3.ZERO);
        foundry.mc.MeleeEnchants.readyForTest(p);
        foundry.mc.MeleeEnchants.rememberForTest(p);
        p.resetAttackStrengthTicker();
        helper.assertTrue(foundry.mc.MeleeEnchants.sprintLunge(p, now + 40, false), "a sprinting full swing at the air did not lunge");
        // a half swing does not
        foundry.mc.MeleeEnchants.readyForTest(p);
        helper.assertFalse(foundry.mc.MeleeEnchants.sprintLunge(p, now + 80, true), "a half swing lunged");
        // hungry: no
        ready(p);
        p.getFoodData().setFoodLevel(6);
        foundry.mc.MeleeEnchants.readyForTest(p);
        helper.assertFalse(foundry.mc.MeleeEnchants.sprintLunge(p, now + 120, true), "it lunged on 6 food");
        // a plain sword: no
        p.getFoodData().setFoodLevel(20);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(net.minecraft.world.item.Items.IRON_SWORD));
        foundry.mc.MeleeEnchants.readyForTest(p);
        helper.assertFalse(foundry.mc.MeleeEnchants.sprintLunge(p, now + 160, true), "a plain sword lunged");
        helper.succeed();
    }
}
