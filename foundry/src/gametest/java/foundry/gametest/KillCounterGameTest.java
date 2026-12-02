package foundry.gametest;

import foundry.mc.KillCounter;
import java.util.List;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.entity.projectile.arrow.ThrownTrident;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.GrindstoneMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/** The Kill Counter (owner, 2026-12-02): applied at the anvil, one per weapon, counting real player kills only. */
public final class KillCounterGameTest {
    /** Stands in for Charter's knock outs (a Friendly PvP area, a down, the Pit): the death is refused. */
    private static final String KNOCK_OUT = "foundry.test.knock_out";

    /** Stands in for Charter's logout finish: a downed player who leaves is finished by their captor. */
    private static final java.util.Map<java.util.UUID, ServerPlayer> FINISH_ON_LEAVE = new java.util.HashMap<>();

    static {
        // as Charter does: the refused death leaves them standing
        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
            if (!entity.entityTags().contains(KNOCK_OUT)) return true;
            entity.setHealth(1);
            return false;
        });
        // as Charter does: finish the down from a DISCONNECT listener in the default phase
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ServerPlayer victim = handler.getPlayer();
            ServerPlayer killer = FINISH_ON_LEAVE.remove(victim.getUUID());
            if (killer == null) return;
            victim.addTag("charter.finishing");
            victim.hurtServer(victim.level(), victim.level().damageSources().playerAttack(killer), Float.MAX_VALUE);
            victim.removeTag("charter.finishing");
        });
    }

    @SuppressWarnings("removal")
    private static ServerPlayer player(GameTestHelper helper, double x, double z) {
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        p.getInventory().clearContent();
        var at = helper.absoluteVec(new Vec3(x, 2, z));
        p.snapTo(at.x, at.y, at.z, 0f, 0f);
        return p;
    }

    private static ItemStack counter(int n) {
        return new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(KillCounter.ITEM)), n);
    }

    private static AnvilMenu anvil(ServerPlayer player, ItemStack first, ItemStack second) {
        AnvilMenu anvil = new AnvilMenu(0, player.getInventory());
        anvil.getSlot(AnvilMenu.INPUT_SLOT).set(first);
        anvil.getSlot(AnvilMenu.ADDITIONAL_SLOT).set(second);
        anvil.createResult();
        return anvil;
    }

    private static ItemStack counted(ItemStack weapon) {
        ItemStack out = KillCounter.applied(weapon);
        if (out.isEmpty()) throw new IllegalStateException("no counter on " + weapon);
        return out;
    }

    private static String lastLore(ItemStack stack) {
        var lore = stack.get(DataComponents.LORE);
        return lore == null || lore.lines().isEmpty() ? "" : lore.lines().get(lore.lines().size() - 1).getString();
    }

    private static void killedBy(GameTestHelper helper, ServerPlayer victim, net.minecraft.world.damagesource.DamageSource source) {
        victim.hurtServer(helper.getLevel(), source, 1000);
    }

    /** At the anvil: a weapon and a counter make a counted weapon for one level and one counter; never twice, never on a non weapon. */
    @GameTest
    public void aCounterGoesOnAWeaponOnceAtTheAnvil(GameTestHelper helper) {
        var player = player(helper, 1.5, 1.5);
        player.giveExperienceLevels(10);
        var anvil = anvil(player, new ItemStack(Items.DIAMOND_SWORD), counter(2));
        var slot = anvil.getSlot(AnvilMenu.RESULT_SLOT);
        ItemStack result = slot.getItem().copy();
        helper.assertTrue(KillCounter.has(result) && KillCounter.count(result) == 0, "the sword was not counted: " + result);
        helper.assertValueEqual(lastLore(result), "Player kills: 0", "the line");
        helper.assertValueEqual(anvil.getCost(), 1, "one level");
        helper.assertFalse(result.isEnchanted() || result.hasFoil(), "it is not an enchantment");
        helper.assertTrue(result.getOrDefault(DataComponents.REPAIR_COST, 0) == 0, "no repair cost added");
        helper.assertTrue(slot.mayPickup(player), "the result can be taken");
        ItemStack taken = slot.remove(1);
        slot.onTake(player, taken);
        helper.assertValueEqual(anvil.getSlot(AnvilMenu.ADDITIONAL_SLOT).getItem().getCount(), 1, "one counter used");
        // one per weapon
        helper.assertTrue(anvil(player, taken, counter(1)).getSlot(AnvilMenu.RESULT_SLOT).getItem().isEmpty(), "a second counter went on");
        // not a weapon
        for (ItemStack no : List.of(new ItemStack(Items.DIAMOND_PICKAXE), new ItemStack(Items.DIRT), new ItemStack(Items.DIAMOND_CHESTPLATE))) {
            helper.assertTrue(anvil(player, no, counter(1)).getSlot(AnvilMenu.RESULT_SLOT).getItem().isEmpty(), "counted " + no);
        }
        // ranged and race weapons take one
        for (ItemStack yes : List.of(new ItemStack(Items.BOW), new ItemStack(Items.CROSSBOW), new ItemStack(Items.TRIDENT), new ItemStack(Items.MACE),
                new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse("kingdoms:faeloria_staff_1"))),
                new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse("kingdoms:goblin_snaghook_2"))))) {
            helper.assertTrue(KillCounter.has(anvil(player, yes, counter(1)).getSlot(AnvilMenu.RESULT_SLOT).getItem()), "not counted: " + yes);
        }
        helper.succeed();
    }

    /** A real player kill with the blade counts one; a mob does not. */
    @GameTest
    public void aPlayerKillCountsOnTheBlade(GameTestHelper helper) {
        var killer = player(helper, 1.5, 1.5);
        var victim = player(helper, 3.5, 1.5);
        killer.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, counted(new ItemStack(Items.IRON_SWORD)));
        killedBy(helper, victim, helper.getLevel().damageSources().playerAttack(killer));
        helper.assertTrue(victim.isDeadOrDying(), "the victim did not die");
        ItemStack sword = killer.getMainHandItem();
        helper.assertValueEqual(KillCounter.count(sword), 1, "player kills");
        helper.assertValueEqual(lastLore(sword), "Player kills: 1", "the line");
        var zombie = helper.spawnWithNoFreeWill(EntityTypes.ZOMBIE, new Vec3(5.5, 2, 5.5));
        zombie.hurtServer(helper.getLevel(), helper.getLevel().damageSources().playerAttack(killer), 1000);
        helper.assertValueEqual(KillCounter.count(killer.getMainHandItem()), 1, "a mob kill counted");
        helper.succeed();
    }

    /** The bow that fired the arrow counts, wherever it sits in the inventory, and a thrown trident counts on itself. */
    @GameTest
    public void aBowAndAThrownTridentCount(GameTestHelper helper) {
        var level = helper.getLevel();
        var killer = player(helper, 1.5, 1.5);
        ItemStack bow = counted(new ItemStack(Items.BOW));
        killer.getInventory().setItem(5, bow);
        var arrow = new Arrow(level, killer, new ItemStack(Items.ARROW), bow.copy());
        var first = player(helper, 3.5, 1.5);
        killedBy(helper, first, level.damageSources().arrow(arrow, killer));
        helper.assertValueEqual(KillCounter.count(killer.getInventory().getItem(5)), 1, "the bow's count");
        var trident = new ThrownTrident(level, killer, counted(new ItemStack(Items.TRIDENT)));
        var second = player(helper, 5.5, 1.5);
        killedBy(helper, second, level.damageSources().trident(trident, killer));
        helper.assertValueEqual(KillCounter.count(trident.getPickupItemStackOrigin()), 1, "the thrown trident's count");
        arrow.discard();
        trident.discard();
        helper.succeed();
    }

    /** No count in a duel or the Pit (their fight tags), for the Juggernaut's fight, or for a knock out that is not a death. */
    @GameTest
    public void noCountInDuelsThePitOrKnockOuts(GameTestHelper helper) {
        var level = helper.getLevel();
        var killer = player(helper, 1.5, 1.5);
        killer.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, counted(new ItemStack(Items.IRON_SWORD)));
        int z = 1;
        for (String tag : List.of("charter.duelling", "charter.fight", foundry.mc.Juggernaut.TAG)) {
            var victim = player(helper, 4.5, z += 1);
            victim.addTag(tag);
            killedBy(helper, victim, level.damageSources().playerAttack(killer));
            helper.assertValueEqual(KillCounter.count(killer.getMainHandItem()), 0, "counted with " + tag);
        }
        var knocked = player(helper, 6.5, 6.5);
        knocked.addTag(KNOCK_OUT);
        killedBy(helper, knocked, level.damageSources().playerAttack(killer));
        helper.assertFalse(knocked.isDeadOrDying(), "the knock out killed");
        helper.assertValueEqual(KillCounter.count(killer.getMainHandItem()), 0, "a knock out counted");
        knocked.removeTag(KNOCK_OUT);
        helper.succeed();
    }

    /** The count stays through an anvil rename, an anvil repair, the grindstone and a crafting grid repair. */
    @GameTest
    public void theCountStaysThroughRenameAndRepair(GameTestHelper helper) {
        var player = player(helper, 1.5, 1.5);
        player.giveExperienceLevels(30);
        var killer = player(helper, 5.5, 5.5);
        killer.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, counted(new ItemStack(Items.DIAMOND_SWORD)));
        for (int i = 0; i < 4; i++) killedBy(helper, player(helper, 3.5, 3.5), helper.getLevel().damageSources().playerAttack(killer));
        ItemStack sword = killer.getMainHandItem().copy();
        helper.assertValueEqual(KillCounter.count(sword), 4, "set up");
        sword.setDamageValue(500);
        // rename
        AnvilMenu rename = new AnvilMenu(0, player.getInventory());
        rename.getSlot(AnvilMenu.INPUT_SLOT).set(sword.copy());
        rename.setItemName("Widowmaker");
        ItemStack named = rename.getSlot(AnvilMenu.RESULT_SLOT).getItem();
        helper.assertTrue(named.getHoverName().getString().equals("Widowmaker") && KillCounter.count(named) == 4, "rename lost it: " + named);
        // repair with diamonds
        ItemStack repaired = anvil(player, sword.copy(), new ItemStack(Items.DIAMOND, 2)).getSlot(AnvilMenu.RESULT_SLOT).getItem();
        helper.assertTrue(repaired.getDamageValue() < 500 && KillCounter.count(repaired) == 4, "repair lost it: " + repaired);
        helper.assertValueEqual(lastLore(repaired), "Player kills: 4", "the line after repair");
        // the grindstone takes enchants, not the count
        ItemStack enchanted = sword.copy();
        enchanted.enchant(helper.getLevel().registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                .getOrThrow(Enchantments.SHARPNESS), 3);
        GrindstoneMenu grind = new GrindstoneMenu(0, player.getInventory());
        grind.getSlot(0).set(enchanted);
        ItemStack ground = grind.getSlot(2).getItem();
        helper.assertTrue(!ground.isEnchanted() && KillCounter.count(ground) == 4, "the grindstone lost it: " + ground);
        // a crafting grid repair carries the higher count of the two
        ItemStack other = counted(new ItemStack(Items.DIAMOND_SWORD));
        ItemStack fresh = KillCounter.carry(new ItemStack(Items.DIAMOND_SWORD), List.of(other, sword));
        helper.assertValueEqual(KillCounter.count(fresh), 4, "the grid repair's count");
        helper.succeed();
    }

    /** Review M1: an upgrade or the Guardbreaker (a different item) carries the counter and the highest count. */
    @GameTest
    public void aCounterMovesToWhatAWeaponIsMadeInto(GameTestHelper helper) {
        ItemStack one = counted(new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse("kingdoms:aurelia_oathblade_1"))));
        ItemStack other = counted(new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse("kingdoms:aurelia_oathblade_1"))));
        var killer = player(helper, 1.5, 1.5);
        killer.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, one);
        for (int i = 0; i < 3; i++) killedBy(helper, player(helper, 3.5, 3.5), helper.getLevel().damageSources().playerAttack(killer));
        ItemStack two = KillCounter.carry(new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse("kingdoms:aurelia_oathblade_2"))),
                List.of(other, killer.getMainHandItem()));
        helper.assertValueEqual(KillCounter.count(two), 3, "the upgrade's count");
        helper.assertValueEqual(lastLore(two), "Player kills: 3", "the upgrade's line");
        ItemStack breaker = KillCounter.carry(new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse("kingdoms:guardbreaker"))),
                List.of(new ItemStack(Items.NETHERITE_AXE), counted(new ItemStack(Items.NETHERITE_AXE))));
        helper.assertTrue(KillCounter.has(breaker), "the Guardbreaker lost the counter");
        // an anvil joining two counted weapons keeps the higher count
        var player = player(helper, 2.5, 2.5);
        player.giveExperienceLevels(30);
        ItemStack joined = anvil(player, worn(counted(new ItemStack(Items.IRON_SWORD))), worn(swordWith(3)))
                .getSlot(AnvilMenu.RESULT_SLOT).getItem();
        helper.assertValueEqual(KillCounter.count(joined), 3, "two counted swords at the anvil");
        // the counted one in the second slot of a join: the first has none
        ItemStack joined2 = anvil(player, worn(new ItemStack(Items.IRON_SWORD)), worn(swordWith(3))).getSlot(AnvilMenu.RESULT_SLOT).getItem();
        helper.assertValueEqual(KillCounter.count(joined2), 3, "the counted second weapon's counter was dropped");
        helper.succeed();
    }

    /** Joining two weapons at an anvil needs them worn. */
    private static ItemStack worn(ItemStack stack) {
        stack.setDamageValue(100);
        return stack;
    }

    private static ItemStack swordWith(int kills) {
        ItemStack sword = counted(new ItemStack(Items.IRON_SWORD));
        net.minecraft.world.item.component.CustomData.update(DataComponents.CUSTOM_DATA, sword, t -> t.putInt("foundry_kills", kills));
        return sword;
    }

    /**
     * Review M2: a death Charter makes without the damage call (a combat log debt: die with the killer's attack) counts
     * only the counted weapon that last hit the victim, found by its id; with no recent hit it counts nothing, whatever
     * the killer holds. A combat log body killed by a counted blow counts, and thorns never do.
     */
    @GameTest
    public void aDeathMadeByCharterCountsTheWeaponThatHitLast(GameTestHelper helper) {
        var level = helper.getLevel();
        var killer = player(helper, 1.5, 1.5);
        ItemStack sword = counted(new ItemStack(Items.IRON_SWORD));
        killer.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, sword);
        var victim = player(helper, 3.5, 1.5);
        victim.hurtServer(level, level.damageSources().playerAttack(killer), 1);
        helper.assertTrue(victim.isAlive(), "the first hit killed");
        // the killer now holds something else, the counted sword sits in the pack
        killer.getInventory().setItem(7, killer.getMainHandItem());
        killer.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
        victim.setHealth(0);
        victim.die(level.damageSources().playerAttack(killer));
        helper.assertValueEqual(KillCounter.count(killer.getInventory().getItem(7)), 1, "the sword that hit last");
        // no recent hit: nothing, though the killer holds a counted sword
        killer.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, killer.getInventory().getItem(7));
        var stranger = player(helper, 5.5, 1.5);
        stranger.setHealth(0);
        stranger.die(level.damageSources().playerAttack(killer));
        helper.assertValueEqual(KillCounter.count(killer.getMainHandItem()), 1, "a debt with no hit counted");
        // a combat log body killed by a counted blow
        var body = net.minecraft.world.entity.EntityTypes.MANNEQUIN.create(level, net.minecraft.world.entity.EntitySpawnReason.TRIGGERED);
        var at = helper.absoluteVec(new Vec3(5.5, 2, 5.5));
        body.snapTo(at.x, at.y, at.z, 0f, 0f);
        body.addTag("charter.combat_body");
        level.addFreshEntity(body);
        body.hurtServer(level, level.damageSources().playerAttack(killer), 1000);
        helper.assertValueEqual(KillCounter.count(killer.getMainHandItem()), 2, "the body's kill");
        // thorns
        var thorned = player(helper, 6.5, 6.5);
        thorned.hurtServer(level, level.damageSources().thorns(killer), 1000);
        helper.assertValueEqual(KillCounter.count(killer.getMainHandItem()), 2, "thorns counted");
        helper.succeed();
    }

    /**
     * Review M2-a: Charter finishing a down (tagged charter.finishing) counts the weapon of the down blow, not what the
     * killer holds then, and nothing when that blow had no counted weapon or was not theirs.
     */
    @GameTest
    public void aFinishedDownCountsTheWeaponOfTheDownBlow(GameTestHelper helper) {
        var level = helper.getLevel();
        var killer = player(helper, 1.5, 1.5);
        killer.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, counted(new ItemStack(Items.IRON_SWORD)));
        var victim = player(helper, 3.5, 1.5);
        victim.hurtServer(level, level.damageSources().playerAttack(killer), 1);
        helper.assertTrue(victim.isAlive(), "the down blow killed");
        // the down blow's sword goes to the pack, another counted sword is in the hand
        killer.getInventory().setItem(7, killer.getMainHandItem());
        killer.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, counted(new ItemStack(Items.DIAMOND_SWORD)));
        victim.addTag("charter.finishing");
        killedBy(helper, victim, level.damageSources().playerAttack(killer));
        helper.assertTrue(victim.isDeadOrDying(), "the finish did not kill");
        helper.assertValueEqual(KillCounter.count(killer.getInventory().getItem(7)), 1, "the down blow's sword");
        helper.assertValueEqual(KillCounter.count(killer.getMainHandItem()), 0, "the held sword counted");
        // no down blow on record: nothing
        var stranger = player(helper, 5.5, 1.5);
        stranger.addTag("charter.finishing");
        killedBy(helper, stranger, level.damageSources().playerAttack(killer));
        helper.assertTrue(stranger.isDeadOrDying(), "the second finish did not kill");
        helper.assertValueEqual(KillCounter.count(killer.getMainHandItem()), 0, "a finish with no down blow counted");
        helper.assertValueEqual(KillCounter.count(killer.getInventory().getItem(7)), 1, "a finish with no down blow counted the old sword");
        // the down blow was someone else's: nothing
        var other = player(helper, 1.5, 5.5);
        other.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, counted(new ItemStack(Items.IRON_AXE)));
        var third = player(helper, 3.5, 5.5);
        third.hurtServer(level, level.damageSources().playerAttack(other), 1);
        third.addTag("charter.finishing");
        killedBy(helper, third, level.damageSources().playerAttack(killer));
        helper.assertValueEqual(KillCounter.count(killer.getMainHandItem()) + KillCounter.count(other.getMainHandItem()), 0,
                "a finish of another player's down counted");
        helper.succeed();
    }

    /** Review L1: a combat log debt (tagged charter.debt) counts nothing, with or without the damage call. */
    @GameTest
    public void aCombatLogDebtCountsNothing(GameTestHelper helper) {
        var level = helper.getLevel();
        var killer = player(helper, 1.5, 1.5);
        killer.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, counted(new ItemStack(Items.IRON_SWORD)));
        var victim = player(helper, 3.5, 1.5);
        victim.hurtServer(level, level.damageSources().playerAttack(killer), 1);
        victim.addTag("charter.debt");
        victim.setHealth(0);
        victim.die(level.damageSources().playerAttack(killer));
        helper.assertValueEqual(KillCounter.count(killer.getMainHandItem()), 0, "the debt counted the last hit");
        var second = player(helper, 5.5, 1.5);
        second.hurtServer(level, level.damageSources().playerAttack(killer), 1);
        second.addTag("charter.debt");
        killedBy(helper, second, level.damageSources().playerAttack(killer));
        helper.assertTrue(second.isDeadOrDying(), "the debt did not kill");
        helper.assertValueEqual(KillCounter.count(killer.getMainHandItem()), 0, "the debt counted the held sword");
        helper.succeed();
    }

    /** Review L1: a player who disconnects is forgotten, so a later death without the damage call counts nothing. */
    @GameTest
    public void aDisconnectForgetsTheLastHit(GameTestHelper helper) {
        var level = helper.getLevel();
        var killer = player(helper, 1.5, 1.5);
        killer.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, counted(new ItemStack(Items.IRON_SWORD)));
        var victim = player(helper, 3.5, 1.5);
        victim.hurtServer(level, level.damageSources().playerAttack(killer), 1);
        victim.connection.disconnect(net.minecraft.network.chat.Component.literal("left"));
        // the player is gone from the level, so call the death handler as a later debt would reach it
        KillCounter.died(victim, level.damageSources().playerAttack(killer));
        helper.assertValueEqual(KillCounter.count(killer.getMainHandItem()), 0, "the hit outlived the disconnect");
        helper.succeed();
    }

    /** Review M1: a finish long after the down blow (a bleed out, a carried prisoner) still counts the down blow's weapon. */
    @GameTest(maxTicks = 800)
    public void aLateFinishStillCountsTheDownBlow(GameTestHelper helper) {
        var level = helper.getLevel();
        var killer = player(helper, 1.5, 1.5);
        killer.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, counted(new ItemStack(Items.IRON_SWORD)));
        var victim = player(helper, 3.5, 1.5);
        victim.hurtServer(level, level.damageSources().playerAttack(killer), 1);
        killer.getInventory().setItem(7, killer.getMainHandItem());
        killer.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_AXE));
        helper.runAfterDelay(700, () -> {
            victim.addTag("charter.finishing");
            killedBy(helper, victim, level.damageSources().playerAttack(killer));
            helper.assertTrue(victim.isDeadOrDying(), "the finish did not kill");
            helper.assertValueEqual(KillCounter.count(killer.getInventory().getItem(7)), 1, "a finish 700 ticks after the down blow");
            helper.succeed();
        });
    }

    /** Review M2: Charter's logout finish from its own DISCONNECT listener still finds the down blow. */
    @GameTest
    public void aLogoutFinishCountsBeforeTheHitIsForgotten(GameTestHelper helper) {
        var level = helper.getLevel();
        var killer = player(helper, 1.5, 1.5);
        killer.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, counted(new ItemStack(Items.IRON_SWORD)));
        var victim = player(helper, 3.5, 1.5);
        victim.hurtServer(level, level.damageSources().playerAttack(killer), 1);
        killer.getInventory().setItem(7, killer.getMainHandItem());
        killer.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        FINISH_ON_LEAVE.put(victim.getUUID(), killer);
        victim.connection.disconnect(net.minecraft.network.chat.Component.literal("left"));
        helper.assertFalse(FINISH_ON_LEAVE.containsKey(victim.getUUID()), "the stand in finish did not run");
        helper.assertValueEqual(KillCounter.count(killer.getInventory().getItem(7)), 1, "the logout finish");
        helper.succeed();
    }

    /** Review L3 (fix 4): a combat log body killed by a duelling, fighting or Juggernaut killer counts nothing. */
    @GameTest
    public void aCombatLogBodyCountsNothingForATaggedKiller(GameTestHelper helper) {
        var level = helper.getLevel();
        int x = 0;
        for (String tag : List.of("charter.duelling", "charter.fight", foundry.mc.Juggernaut.TAG)) {
            x += 2;
            var killer = player(helper, x + 0.5, 1.5);
            killer.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, counted(new ItemStack(Items.IRON_SWORD)));
            killer.addTag(tag);
            var body = EntityTypes.MANNEQUIN.create(level, net.minecraft.world.entity.EntitySpawnReason.TRIGGERED);
            var at = helper.absoluteVec(new Vec3(x + 0.5, 2, 4.5));
            body.snapTo(at.x, at.y, at.z, 0f, 0f);
            body.addTag("charter.combat_body");
            level.addFreshEntity(body);
            body.hurtServer(level, level.damageSources().playerAttack(killer), 1000);
            helper.assertTrue(body.isDeadOrDying(), "the body did not die with " + tag);
            helper.assertValueEqual(KillCounter.count(killer.getMainHandItem()), 0, "a body counted with " + tag);
            killer.removeTag(tag);
        }
        helper.succeed();
    }

    /** Review L3 (fix 3): a death with no player killer still clears the hit, so a later call that tick counts nothing. */
    @GameTest
    public void aDeathWithNoPlayerKillerClearsTheHit(GameTestHelper helper) {
        var level = helper.getLevel();
        var killer = player(helper, 1.5, 1.5);
        killer.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, counted(new ItemStack(Items.IRON_SWORD)));
        var victim = player(helper, 3.5, 1.5);
        victim.hurtServer(level, level.damageSources().playerAttack(killer), 1);
        killedBy(helper, victim, level.damageSources().generic());
        helper.assertTrue(victim.isDeadOrDying(), "the generic death did not kill");
        KillCounter.died(victim, level.damageSources().playerAttack(killer));
        helper.assertValueEqual(KillCounter.count(killer.getMainHandItem()), 0, "the hit outlived a death with no player killer");
        helper.succeed();
    }
}
