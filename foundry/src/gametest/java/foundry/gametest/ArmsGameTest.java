package foundry.gametest;

import foundry.mc.Bolts;
import foundry.mc.MechanicHost;
import foundry.mc.Parry;
import foundry.mc.ShieldBlocks;
import foundry.mc.ShieldBreak;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * The PvP arms of 2026-11-09 (tools/gen_arms.py, docs/2026-11-09-pvp-survey-and-weapons.md), each against what it must
 * take away: a diver's fall, a hiding place, a golden apple, a raised shield, a dive onto a spearman, a doorway rush,
 * a flyer, a climb in a fight, and an enemy's share of a war drum.
 */
public final class ArmsGameTest {
    private static Item item(String id) {
        return BuiltInRegistries.ITEM.getValue(Identifier.parse(id));
    }

    @SuppressWarnings("removal")
    private static ServerPlayer player(GameTestHelper helper, double x, double y, double z, String held) {
        var player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        // a player whose client has not said it loaded the world cannot be hurt; this one has
        player.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        var at = helper.absoluteVec(new Vec3(x, y, z));
        player.snapTo(at.x, at.y, at.z, 0f, 0f);
        if (held != null) player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item(held)));
        return player;
    }

    private static Mob still(GameTestHelper helper, double x, double y, double z) {
        // a husk: a zombie that does not burn in daylight, so its health moves only by what the test does
        Mob husk = (Mob) helper.spawn(EntityTypes.HUSK, new Vec3(x, y, z));
        husk.setNoAi(true);
        return husk;
    }

    /** Puts a raised item past its block delay, as a client holding right click for a moment would. */
    private static void raisedLongAgo(LivingEntity who) {
        try {
            var f = LivingEntity.class.getDeclaredField("useItemRemaining");
            f.setAccessible(true);
            f.setInt(who, f.getInt(who) - 20);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- Windbreak ----

    /** A gust that hits a falling target takes its fall away (Slow Falling), lights it up, and does a poke of damage. */
    @GameTest(maxTicks = 40)
    public void aWindbreakGustTakesTheFallOutOfADiver(GameTestHelper helper) {
        var caster = player(helper, 1.5, 2, 1.5, "kingdoms:windbreak");
        // in the air, falling: a NoAI mob still falls, it only stops thinking
        Mob diver = still(helper, 3.5, 9, 3.5);
        diver.fallDistance = 12;
        // it was struck a moment ago: the gust still lands
        diver.hurtServer(helper.getLevel(), helper.getLevel().damageSources().generic(), 1f);
        float before = diver.getHealth();
        helper.assertTrue(MechanicHost.strike("gust", caster, diver), "the Windbreak has a gust");
        helper.assertTrue(diver.hasEffect(MobEffects.SLOW_FALLING) && diver.getEffect(MobEffects.SLOW_FALLING).getDuration() == 20,
                "a second of Slow Falling");
        helper.assertTrue(diver.hasEffect(MobEffects.GLOWING) && diver.getEffect(MobEffects.GLOWING).getDuration() == 80, "4s of Glowing");
        helper.assertTrue(before - diver.getHealth() >= 1.9f, "and 2 damage, lost " + (before - diver.getHealth()));
        helper.runAfterDelay(2, () -> {
            helper.assertTrue(diver.fallDistance < 1.5, "the fall a smash would read is gone: " + diver.fallDistance);
            helper.succeed();
        });
    }

    /** A gust that may not hurt its target (here a creative player) leaves it alone: no slow fall, no glow. */
    @GameTest(maxTicks = 20)
    public void aRefusedGustDoesNothing(GameTestHelper helper) {
        var caster = player(helper, 1.5, 2, 1.5, "kingdoms:windbreak");
        var safe = player(helper, 3.5, 2, 3.5, null);
        safe.setGameMode(GameType.CREATIVE);
        MechanicHost.strike("gust", caster, safe);
        helper.assertFalse(safe.hasEffect(MobEffects.SLOW_FALLING) || safe.hasEffect(MobEffects.GLOWING),
                "what the gust could not hurt it does not touch");
        helper.succeed();
    }

    /** Right click launches the gust and starts the 5 second recharge. */
    @GameTest(maxTicks = 20)
    public void aWindbreakShootsOnRightClick(GameTestHelper helper) {
        var caster = player(helper, 1.5, 2, 1.5, "kingdoms:windbreak");
        item("kingdoms:windbreak").use(helper.getLevel(), caster, InteractionHand.MAIN_HAND);
        helper.assertValueEqual(Bolts.liveFor(caster.getUUID()), 1, "one gust in the air");
        item("kingdoms:windbreak").use(helper.getLevel(), caster, InteractionHand.MAIN_HAND);
        helper.assertValueEqual(Bolts.liveFor(caster.getUUID()), 1, "the second press is on recharge");
        helper.succeed();
    }

    // ---- Tracker's Sling ----

    /** A stone does 3 damage and leaves the target glowing for 8 seconds. */
    @GameTest(maxTicks = 20)
    public void aSlingStoneMakesItsTargetGlow(GameTestHelper helper) {
        var caster = player(helper, 1.5, 2, 1.5, "kingdoms:trackers_sling");
        Mob target = still(helper, 3.5, 2, 3.5);
        float before = target.getHealth();
        helper.assertTrue(MechanicHost.strike("stone", caster, target), "the sling has a stone");
        helper.assertTrue(target.hasEffect(MobEffects.GLOWING) && target.getEffect(MobEffects.GLOWING).getDuration() == 160,
                "8s of Glowing");
        helper.assertTrue(before - target.getHealth() >= 2.9f, "and 3 damage, lost " + (before - target.getHealth()));
        helper.succeed();
    }

    // ---- Gutting Knife ----

    /** A cut strips Absorption (and its hearts) and Regeneration, then waits 8 seconds before it can again. */
    @GameTest(maxTicks = 20)
    public void aGuttingKnifeCutsThroughAGoldenApple(GameTestHelper helper) {
        var wielder = player(helper, 1.5, 2, 1.5, "kingdoms:gutting_knife");
        // a living target: the undead take no Regeneration
        Mob target = (Mob) helper.spawn(EntityTypes.VINDICATOR, new Vec3(2.5, 2, 1.5));
        target.setNoAi(true);
        target.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 2400, 1));
        target.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 100, 1));
        target.setAbsorptionAmount(8);
        helper.assertTrue(target.hasEffect(MobEffects.REGENERATION), "the target is healing");
        var knife = wielder.getMainHandItem();
        knife.getItem().hurtEnemy(knife, target, wielder);
        helper.assertFalse(target.hasEffect(MobEffects.ABSORPTION) || target.hasEffect(MobEffects.REGENERATION),
                "both effects are gone");
        helper.assertTrue(target.getAbsorptionAmount() == 0, "and the gold hearts with them: " + target.getAbsorptionAmount());
        target.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 100, 1));
        knife.getItem().hurtEnemy(knife, target, wielder);
        helper.assertTrue(target.hasEffect(MobEffects.REGENERATION), "a second cut inside 8s takes nothing");
        helper.succeed();
    }

    // ---- Guardbreaker ----

    /** Stands in for a client: each tick the pushed player moves by its motion, walls in the way, slowed as walking. */
    private static void moveLikeAClient(GameTestHelper helper, ServerPlayer player) {
        helper.onEachTick(() -> {
            var v = player.getDeltaMovement();
            player.move(net.minecraft.world.entity.MoverType.SELF, new Vec3(v.x, 0, v.z));
            player.setDeltaMovement(v.x * 0.546, 0, v.z * 0.546);
        });
    }

    /** Damage or speed a stack adds in the main hand, summed (the player's own 1 damage and 4 swings excluded). */
    private static double added(ItemStack stack, net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attribute) {
        double sum = 0;
        for (var e : stack.getOrDefault(net.minecraft.core.component.DataComponents.ATTRIBUTE_MODIFIERS,
                net.minecraft.world.item.component.ItemAttributeModifiers.EMPTY).modifiers()) {
            if (e.attribute().equals(attribute)) sum += e.modifier().amount();
        }
        return sum;
    }

    /**
     * The Guardbreaker is a netherite axe (owner, 2026-11-14): its damage and speed, it chops and strips like one, its blow
     * disables a shield, it takes axe enchantments, it does not burn, and it still never wears.
     */
    @GameTest(maxTicks = 20)
    public void theGuardbreakerIsANetheriteAxe(GameTestHelper helper) {
        var gb = new ItemStack(item("kingdoms:guardbreaker"));
        var axe = new ItemStack(Items.NETHERITE_AXE);
        var damage = net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE;
        var speed = net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_SPEED;
        helper.assertValueEqual(added(gb, damage), added(axe, damage), "the axe's damage");
        helper.assertValueEqual(added(gb, speed), added(axe, speed), "the axe's speed");
        var log = Blocks.OAK_LOG.defaultBlockState();
        helper.assertValueEqual(gb.getDestroySpeed(log), axe.getDestroySpeed(log), "chops at netherite speed");
        helper.assertTrue(gb.isCorrectToolForDrops(Blocks.OAK_LOG.defaultBlockState()), "a log drops");
        var weapon = gb.get(net.minecraft.core.component.DataComponents.WEAPON);
        helper.assertTrue(weapon != null && weapon.disableBlockingForSeconds() == 5f, "a blow disables a shield for 5s");
        helper.assertTrue(gb.has(net.minecraft.core.component.DataComponents.DAMAGE_RESISTANT), "fire resistant like netherite");
        helper.assertFalse(gb.isDamageableItem(), "it never wears");
        helper.assertTrue(gb.is(net.minecraft.tags.ItemTags.AXES), "an axe to the enchantments");
        var enchants = helper.getLevel().registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT);
        for (var key : java.util.List.of(net.minecraft.world.item.enchantment.Enchantments.SHARPNESS,
                net.minecraft.world.item.enchantment.Enchantments.EFFICIENCY, net.minecraft.world.item.enchantment.Enchantments.FORTUNE,
                net.minecraft.world.item.enchantment.Enchantments.SILK_TOUCH, net.minecraft.world.item.enchantment.Enchantments.LOOTING)) {
            helper.assertTrue(enchants.getOrThrow(key).value().canEnchant(gb), "takes " + key.identifier());
        }
        helper.assertFalse(enchants.getOrThrow(net.minecraft.world.item.enchantment.Enchantments.UNBREAKING).value().canEnchant(gb),
                "no Unbreaking on what never wears");
        // a right click on a log strips it
        var chopper = player(helper, 1.5, 2, 1.5, "kingdoms:guardbreaker");
        BlockPos at = new BlockPos(2, 2, 2);
        helper.setBlock(at, Blocks.OAK_LOG);
        var abs = helper.absolutePos(at);
        var hit = new net.minecraft.world.phys.BlockHitResult(Vec3.atCenterOf(abs), net.minecraft.core.Direction.UP, abs, false);
        chopper.getMainHandItem().useOn(new net.minecraft.world.item.context.UseOnContext(chopper, InteractionHand.MAIN_HAND, hit));
        helper.assertBlockPresent(Blocks.STRIPPED_OAK_LOG, at);
        helper.assertFalse(chopper.getMainHandItem().isDamageableItem(), "still unworn after stripping");
        helper.succeed();
    }

    /**
     * A Guardbreaker crafted from an enchanted netherite axe keeps its enchantments and anvil work (owner, 2026-11-14:
     * "carry enchants"), in the grid a Bedrock player's craft goes through too. Unbreaking and Mending, which it refuses,
     * and the axe's custom name are left off.
     */
    @GameTest(maxTicks = 20)
    public void aGuardbreakerKeepsTheAxesEnchants(GameTestHelper helper) {
        var enchants = helper.getLevel().registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT);
        var sharpness = enchants.getOrThrow(net.minecraft.world.item.enchantment.Enchantments.SHARPNESS);
        var efficiency = enchants.getOrThrow(net.minecraft.world.item.enchantment.Enchantments.EFFICIENCY);
        var unbreaking = enchants.getOrThrow(net.minecraft.world.item.enchantment.Enchantments.UNBREAKING);
        var mending = enchants.getOrThrow(net.minecraft.world.item.enchantment.Enchantments.MENDING);
        var axe = new ItemStack(Items.NETHERITE_AXE);
        axe.enchant(sharpness, 5);
        axe.enchant(efficiency, 4);
        axe.enchant(unbreaking, 3);
        axe.enchant(mending, 1);
        axe.set(net.minecraft.core.component.DataComponents.REPAIR_COST, 7);
        axe.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("Old Chopper"));
        axe.setDamageValue(500);
        var player = player(helper, 1.5, 2, 1.5, null);
        var grid = player.inventoryMenu;
        grid.getSlot(1).set(axe);
        var made = grid.getSlot(0).getItem();
        helper.assertTrue(made.is(item("kingdoms:guardbreaker")), "an axe in the grid makes a Guardbreaker: " + made);
        helper.assertValueEqual(net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(sharpness, made), 5, "Sharpness V");
        helper.assertValueEqual(net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(efficiency, made), 4, "Efficiency IV");
        helper.assertValueEqual(net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(unbreaking, made), 0, "no Unbreaking");
        helper.assertValueEqual(net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(mending, made), 0, "no Mending");
        helper.assertValueEqual(made.getOrDefault(net.minecraft.core.component.DataComponents.REPAIR_COST, 0), 7, "the anvil work");
        helper.assertFalse(made.has(net.minecraft.core.component.DataComponents.CUSTOM_NAME), "the axe's name is not kept");
        helper.assertFalse(made.isDamageableItem(), "and it never wears");
        // a plain axe makes a plain Guardbreaker
        grid.getSlot(1).set(new ItemStack(Items.NETHERITE_AXE));
        helper.assertTrue(!grid.getSlot(0).getItem().isEnchanted(), "a plain axe gives no enchants");
        helper.succeed();
    }

    /** The Ram charges 4 blocks: a raised shield in its path takes the blow and is useless for 6s; a mob takes 6. */
    @GameTest(maxTicks = 100)
    public void aRamBreaksARaisedShieldAndCutsWhatItPasses(GameTestHelper helper) {
        var ram = player(helper, 1.5, 2, 0.5, "kingdoms:guardbreaker");
        var guard = player(helper, 1.5, 2, 3.5, null);
        // the guard faces the charge with a shield up
        guard.snapTo(guard.getX(), guard.getY(), guard.getZ(), 180f, 0f);
        guard.setYHeadRot(180f);
        guard.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.SHIELD));
        Mob husk = still(helper, 2.2, 2, 2.5);
        float huskBefore = husk.getHealth();
        moveLikeAClient(helper, ram);
        // a plain hold since 2026-11-14 (owner: "ram right click"), no sneak
        var axe = item("kingdoms:guardbreaker");
        helper.runAfterDelay(8, () -> {
            guard.startUsingItem(InteractionHand.MAIN_HAND);
            raisedLongAgo(guard);
            helper.assertTrue(guard.isBlocking(), "the guard's shield is up");
            axe.use(helper.getLevel(), ram, InteractionHand.MAIN_HAND);
            helper.assertTrue(ram.isUsingItem(), "a right click starts the Ram");
            helper.runAfterDelay(17, () -> {
                axe.releaseUsing(ram.getMainHandItem(), helper.getLevel(), ram, 0);
                ram.stopUsingItem();
                helper.assertTrue(foundry.mc.Quickdraw.dashing(ram.getUUID()), "letting go charges");
                helper.runAfterDelay(10, () -> {
                    helper.assertTrue(huskBefore - husk.getHealth() >= 5.9f, "the husk on the path took 6, lost "
                            + (huskBefore - husk.getHealth()));
                    helper.assertTrue(husk.hasEffect(MobEffects.SLOWNESS), "and is slowed");
                    helper.assertTrue(guard.getHealth() == guard.getMaxHealth(), "the shield took the guard's blow");
                    helper.assertTrue(!guard.isUsingItem() && guard.getCooldowns().isOnCooldown(guard.getMainHandItem()),
                            "and is down, on a cooldown");
                    helper.succeed();
                });
            });
        });
    }

    /** A blow that is refused (a creative guard) is no block: it breaks no shield. */
    @GameTest(maxTicks = 20)
    public void aRefusedBlowBreaksNoShield(GameTestHelper helper) {
        var ram = player(helper, 1.5, 2, 0.5, "kingdoms:guardbreaker");
        var guard = player(helper, 1.5, 2, 2.5, null);
        guard.setGameMode(GameType.CREATIVE);
        guard.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.SHIELD));
        guard.startUsingItem(InteractionHand.MAIN_HAND);
        raisedLongAgo(guard);
        var outcome = ShieldBreak.strike(helper.getLevel(), guard, helper.getLevel().damageSources().playerAttack(ram), 6f);
        helper.assertValueEqual(outcome, ShieldBreak.Outcome.REFUSED, "a creative guard cannot be struck at all");
        helper.assertFalse(guard.getCooldowns().isOnCooldown(guard.getMainHandItem()), "and the shield is untouched");
        helper.succeed();
    }

    // ---- Brace Pike ----

    /** A brace lets a blow from level ground through and stops the first from above, answering it. */
    @GameTest(maxTicks = 40)
    public void aBraceStopsOnlyABlowFromAbove(GameTestHelper helper) {
        var pike = player(helper, 1.5, 2, 1.5, "kingdoms:brace_pike");
        Mob level = still(helper, 1.5, 2, 3.5);
        helper.setBlock(new BlockPos(3, 4, 1), Blocks.STONE);
        Mob high = still(helper, 3.5, 5, 1.5);
        pike.setShiftKeyDown(true);
        item("kingdoms:brace_pike").use(helper.getLevel(), pike, InteractionHand.MAIN_HAND);
        helper.assertTrue(Parry.open(pike.getUUID()), "sneak and right click braces");
        var world = helper.getLevel();
        boolean landed = pike.hurtServer(world, world.damageSources().mobAttack(level), 3f);
        helper.assertTrue(landed && Parry.open(pike.getUUID()), "a blow from level ground lands and the brace stays up");
        pike.damageCooldownTime = 0;
        float health = pike.getHealth();
        float highBefore = high.getHealth();
        landed = pike.hurtServer(world, world.damageSources().mobAttack(high), 5f);
        helper.assertTrue(!landed && pike.getHealth() == health, "the blow from 3 blocks up is stopped");
        helper.assertFalse(Parry.open(pike.getUUID()), "the brace takes one blow");
        helper.runAfterDelay(2, () -> {
            helper.assertTrue(highBefore - high.getHealth() >= 5.9f, "the diver takes 6, lost " + (highBefore - high.getHealth()));
            helper.assertTrue(high.hasEffect(MobEffects.SLOW_FALLING), "and falls slowly");
            helper.succeed();
        });
    }

    /** A blow from someone falling counts as from above, even at the same height. */
    @GameTest(maxTicks = 20)
    public void aBraceStopsAFallingAttacker(GameTestHelper helper) {
        var pike = player(helper, 1.5, 2, 1.5, "kingdoms:brace_pike");
        Mob diver = still(helper, 1.5, 2, 3.5);
        diver.fallDistance = 5;
        pike.setShiftKeyDown(true);
        item("kingdoms:brace_pike").use(helper.getLevel(), pike, InteractionHand.MAIN_HAND);
        var world = helper.getLevel();
        helper.assertFalse(pike.hurtServer(world, world.damageSources().mobAttack(diver), 5f), "a diver's blow is stopped");
        helper.succeed();
    }

    // ---- Stoneward ----

    /** Blocking a melee blow hurts and shoves the attacker; a blocked arrow sends nothing back to the archer. */
    @GameTest(maxTicks = 20)
    public void aStonewardAnswersMeleeButNotArrows(GameTestHelper helper) {
        var dwarf = player(helper, 1.5, 2, 1.5, "kingdoms:stoneward");
        TestPerms.grant(dwarf, "race:azrak");
        Mob archer = still(helper, 1.5, 2, 5.5);
        Mob brute = still(helper, 2.5, 2, 1.5);
        dwarf.startUsingItem(InteractionHand.MAIN_HAND);
        helper.assertTrue(dwarf.isUsingItem(), "the Stoneward is raised");
        var world = helper.getLevel();
        var arrow = new net.minecraft.world.entity.projectile.arrow.Arrow(world, dwarf.getX(), dwarf.getY() + 1, dwarf.getZ() + 3,
                new ItemStack(Items.ARROW), null);
        arrow.setOwner(archer);
        float archerBefore = archer.getHealth(), bruteBefore = brute.getHealth();
        ShieldBlocks.blocked(dwarf, world.damageSources().arrow(arrow, archer));
        ShieldBlocks.blocked(dwarf, world.damageSources().mobAttack(brute));
        helper.runAfterDelay(2, () -> {
            helper.assertTrue(archer.getHealth() == archerBefore, "the archer is untouched");
            helper.assertTrue(bruteBefore - brute.getHealth() >= 2.9f, "the brute takes 3, lost " + (bruteBefore - brute.getHealth()));
            helper.succeed();
        });
    }

    /** Dig In makes the Dwarf tough and slow, and the shield still goes up; anyone else cannot use it. */
    @GameTest(maxTicks = 20)
    public void digInIsToughAndSlowAndOnlyForDwarves(GameTestHelper helper) {
        var dwarf = player(helper, 1.5, 2, 1.5, "kingdoms:stoneward");
        TestPerms.grant(dwarf, "race:azrak");
        var human = player(helper, 3.5, 2, 1.5, "kingdoms:stoneward");
        dwarf.setShiftKeyDown(true);
        human.setShiftKeyDown(true);
        item("kingdoms:stoneward").use(helper.getLevel(), dwarf, InteractionHand.MAIN_HAND);
        item("kingdoms:stoneward").use(helper.getLevel(), human, InteractionHand.MAIN_HAND);
        var tough = dwarf.getEffect(MobEffects.RESISTANCE);
        var slow = dwarf.getEffect(MobEffects.SLOWNESS);
        helper.assertTrue(tough != null && tough.getAmplifier() == 1 && slow != null && slow.getAmplifier() == 2,
                "Resistance II and Slowness III");
        helper.assertTrue(dwarf.isUsingItem(), "and the shield is up as well");
        helper.assertFalse(human.hasEffect(MobEffects.RESISTANCE) || human.isUsingItem(), "a Human cannot use it");
        helper.succeed();
    }

    // ---- Tide Net ----

    /** A net does 3 damage, slows hard (longer when the thrower is wet) and drops a flyer; Merfolk are passed by. */
    @GameTest(maxTicks = 20)
    public void aTideNetSlowsHarderWet(GameTestHelper helper) {
        var dry = player(helper, 1.5, 2, 1.5, "kingdoms:tide_net");
        var wet = player(helper, 3.5, 2, 1.5, "kingdoms:tide_net");
        TestPerms.grant(dry, "race:azurius");
        TestPerms.grant(wet, "race:azurius");
        try {
            var f = net.minecraft.world.entity.Entity.class.getDeclaredField("wasTouchingWater");
            f.setAccessible(true);
            f.setBoolean(wet, true);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        Mob a = still(helper, 1.5, 2, 4.5);
        Mob b = still(helper, 3.5, 2, 4.5);
        float before = a.getHealth();
        MechanicHost.strike("net", dry, a);
        MechanicHost.strike("net", wet, b);
        helper.assertTrue(before - a.getHealth() >= 2.9f, "3 damage, lost " + (before - a.getHealth()));
        var slowA = a.getEffect(MobEffects.SLOWNESS);
        var slowB = b.getEffect(MobEffects.SLOWNESS);
        helper.assertTrue(slowA != null && slowA.getAmplifier() == 2 && slowA.getDuration() == 50, "Slowness III for 2.5s dry");
        helper.assertTrue(slowB != null && slowB.getDuration() == 70, "and 3.5s wet");
        helper.assertTrue(a.hasEffect(MobEffects.SLOW_FALLING), "a flyer drops slowly");
        helper.succeed();
    }

    // ---- Climbing Hook ----

    /** The hook flies for someone at peace and refuses for 3s after they are hurt. */
    @GameTest(maxTicks = 20)
    public void aClimbingHookWillNotFireInAFight(GameTestHelper helper) {
        var calm = player(helper, 1.5, 2, 1.5, "kingdoms:climbing_hook");
        var hurt = player(helper, 3.5, 2, 1.5, "kingdoms:climbing_hook");
        Mob brute = still(helper, 3.5, 2, 3.5);
        var world = helper.getLevel();
        helper.assertTrue(hurt.hurtServer(world, world.damageSources().mobAttack(brute), 2f), "the second climber is hurt");
        item("kingdoms:climbing_hook").use(world, calm, InteractionHand.MAIN_HAND);
        item("kingdoms:climbing_hook").use(world, hurt, InteractionHand.MAIN_HAND);
        helper.assertValueEqual(Bolts.liveFor(calm.getUUID()), 1, "a calm climber throws the hook");
        helper.assertValueEqual(Bolts.liveFor(hurt.getUUID()), 0, "a hurt one does not");
        helper.succeed();
    }

    // ---- War Drum ----

    /** Kingdoms for the drum test, by player; anyone else is asked of the real lookup. */
    private static final Map<java.util.UUID, String> KINGDOMS = new ConcurrentHashMap<>();

    static {
        var real = MechanicHost.kingdomOf;
        MechanicHost.kingdomOf = p -> KINGDOMS.containsKey(p.getUUID()) ? Optional.of(KINGDOMS.get(p.getUUID())) : real.apply(p);
    }

    /** The drum cheers on the drummer's kingdom within 8 blocks, never an enemy beside them, and lights up the drummer. */
    @GameTest(maxTicks = 20)
    public void aWarDrumCheersOnlyItsOwnKingdom(GameTestHelper helper) {
        var drummer = player(helper, 1.5, 2, 1.5, "kingdoms:war_drum");
        var ally = player(helper, 4.5, 2, 1.5, null);
        var enemy = player(helper, 1.5, 2, 4.5, null);
        var stranger = player(helper, 4.5, 2, 4.5, null);
        KINGDOMS.put(drummer.getUUID(), "Azrak");
        KINGDOMS.put(ally.getUUID(), "Azrak");
        KINGDOMS.put(enemy.getUUID(), "Aurelia");
        TestPerms.grant(drummer, "kingdoms:war_drum");
        item("kingdoms:war_drum").use(helper.getLevel(), drummer, InteractionHand.MAIN_HAND);
        helper.assertTrue(drummer.hasEffect(MobEffects.GLOWING) && drummer.hasEffect(MobEffects.SPEED), "the drummer glows and runs");
        helper.assertTrue(ally.hasEffect(MobEffects.SPEED) && ally.hasEffect(MobEffects.RESISTANCE)
                && ally.getEffect(MobEffects.RESISTANCE).getDuration() == 100, "an ally gets Speed and 5s of Resistance");
        helper.assertFalse(enemy.hasEffect(MobEffects.SPEED) || enemy.hasEffect(MobEffects.RESISTANCE), "an enemy gets nothing");
        helper.assertFalse(stranger.hasEffect(MobEffects.SPEED), "nor does someone in no kingdom");
        helper.succeed();
    }

    /** The drum is a war reward (2026-11-09): without kingdoms.war_drum it does nothing, even in its kingdom's hands. */
    @GameTest(maxTicks = 20)
    public void aWarDrumDoesNothingWithoutTheWarNode(GameTestHelper helper) {
        var drummer = player(helper, 1.5, 2, 1.5, "kingdoms:war_drum");
        var ally = player(helper, 4.5, 2, 1.5, null);
        KINGDOMS.put(drummer.getUUID(), "Azrak");
        KINGDOMS.put(ally.getUUID(), "Azrak");
        item("kingdoms:war_drum").use(helper.getLevel(), drummer, InteractionHand.MAIN_HAND);
        helper.assertFalse(drummer.hasEffect(MobEffects.GLOWING) || drummer.hasEffect(MobEffects.SPEED), "a drum beat without the node");
        helper.assertFalse(ally.hasEffect(MobEffects.SPEED), "an ally was cheered by a locked drum");
        helper.succeed();
    }
}
