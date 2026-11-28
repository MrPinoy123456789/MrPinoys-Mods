package foundry.gametest;

import foundry.mc.WingArmour;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Real wings for a gliding race (owner, 2026-11-11): a chestplate in a Fairy's chest slot becomes a real elytra with its
 * armour, enchantments and wear, and turns back the moment it leaves; an empty chest slot gets free wings that never
 * drop. No armoured elytra or free wings survive anywhere else.
 */
public final class WingArmourGameTest {
    private static ServerPlayer fairy(GameTestHelper helper) {
        var p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        var at = helper.absoluteVec(new Vec3(1.5, 2, 1.5));
        p.snapTo(at.x, at.y, at.z, 0f, 0f);
        foundry.mc.RaceTraitsRuntime.assignNode(p, "race:everdelle");
        TestPerms.grant(p, "race:everdelle");
        foundry.mc.Wings.wingedForTest(p.getUUID(), true);
        return p;
    }

    private static ItemStack chestplate(GameTestHelper helper, int damage) {
        var stack = new ItemStack(Items.DIAMOND_CHESTPLATE);
        RaceArmsGameTest.enchant(helper, stack, Enchantments.PROTECTION, 4);
        RaceArmsGameTest.enchant(helper, stack, Enchantments.UNBREAKING, 3);
        stack.setDamageValue(damage);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("Old Faithful"));
        return stack;
    }

    private static int level(GameTestHelper helper, ItemStack stack, net.minecraft.resources.ResourceKey<net.minecraft.world.item.enchantment.Enchantment> key) {
        return EnchantmentHelper.getItemEnchantmentLevel(helper.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key), stack);
    }

    /** A chestplate becomes a real elytra with the same armour, toughness, enchantments, wear and name, and glides. */
    @GameTest(maxTicks = 20)
    public void aChestplateBecomesArmouredWings(GameTestHelper helper) {
        var p = fairy(helper);
        var human = helper.makeMockServerPlayerInLevel();
        human.setItemSlot(EquipmentSlot.CHEST, chestplate(helper, 100));
        RaceArmsGameTest.ready(human);
        p.setItemSlot(EquipmentSlot.CHEST, chestplate(helper, 100));
        WingArmour.dress(p);
        RaceArmsGameTest.ready(p);
        var wings = p.getItemBySlot(EquipmentSlot.CHEST);
        helper.assertTrue(wings.is(Items.ELYTRA) && WingArmour.isArmoured(wings), "the chestplate did not become wings: " + wings);
        helper.assertTrue(LivingEntity.canGlideUsing(wings, EquipmentSlot.CHEST), "the armoured wings do not glide");
        helper.assertValueEqual(p.getAttributeValue(Attributes.ARMOR), human.getAttributeValue(Attributes.ARMOR), "armour");
        helper.assertValueEqual(p.getAttributeValue(Attributes.ARMOR_TOUGHNESS), human.getAttributeValue(Attributes.ARMOR_TOUGHNESS), "toughness");
        helper.assertValueEqual(level(helper, wings, Enchantments.PROTECTION), 4, "Protection on the wings");
        helper.assertValueEqual(level(helper, wings, Enchantments.UNBREAKING), 3, "Unbreaking on the wings");
        helper.assertValueEqual(wings.getMaxDamage(), new ItemStack(Items.DIAMOND_CHESTPLATE).getMaxDamage(), "the wings' durability");
        helper.assertValueEqual(wings.getDamageValue(), 100, "the wings' wear");
        helper.assertValueEqual(wings.getHoverName().getString(), "Old Faithful", "the name");
        helper.succeed();
    }

    /** Taken off, the wings are the chestplate again, with their new wear and every enchantment; free wings take the slot. */
    @GameTest(maxTicks = 20)
    public void takenOffTheyTurnBack(GameTestHelper helper) {
        var p = fairy(helper);
        p.setItemSlot(EquipmentSlot.CHEST, chestplate(helper, 100));
        WingArmour.dress(p);
        var wings = p.getItemBySlot(EquipmentSlot.CHEST);
        wings.setDamageValue(150);                       // worn by gliding or a hit
        p.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
        p.getInventory().setItem(5, wings);              // shift clicked out
        WingArmour.dress(p);
        var back = p.getInventory().getItem(5);
        helper.assertTrue(back.is(Items.DIAMOND_CHESTPLATE), "the wings did not turn back: " + back);
        helper.assertValueEqual(back.getDamageValue(), 150, "the wear carried back");
        helper.assertValueEqual(level(helper, back, Enchantments.PROTECTION), 4, "Protection carried back");
        helper.assertValueEqual(back.getHoverName().getString(), "Old Faithful", "the name carried back");
        helper.assertTrue(WingArmour.isFree(p.getItemBySlot(EquipmentSlot.CHEST)), "the empty chest got no free wings");
        helper.succeed();
    }

    /** On death (before the drop), and when the player stops being of a gliding race, the chestplate is back. */
    @GameTest(maxTicks = 20)
    public void deathAndARaceChangeTurnThemBack(GameTestHelper helper) {
        var p = fairy(helper);
        p.setItemSlot(EquipmentSlot.CHEST, chestplate(helper, 10));
        WingArmour.dress(p);
        WingArmour.undress(p);
        helper.assertTrue(p.getItemBySlot(EquipmentSlot.CHEST).is(Items.DIAMOND_CHESTPLATE), "death would drop the wings");
        WingArmour.dress(p);
        helper.assertTrue(WingArmour.isArmoured(p.getItemBySlot(EquipmentSlot.CHEST)), "the wings did not come back");
        TestPerms.revoke(p, "race:everdelle");
        foundry.mc.Wings.wingedForTest(p.getUUID(), false);
        WingArmour.dress(p);
        helper.assertTrue(p.getItemBySlot(EquipmentSlot.CHEST).is(Items.DIAMOND_CHESTPLATE), "a race change kept the wings");
        helper.succeed();
    }

    /** Free wings: a plain real elytra that never wears out, never drops, and is gone wherever it lands outside the slot. */
    @GameTest(maxTicks = 20)
    public void freeWingsNeverDrop(GameTestHelper helper) {
        var p = fairy(helper);
        WingArmour.dress(p);
        var free = p.getItemBySlot(EquipmentSlot.CHEST);
        helper.assertTrue(WingArmour.isFree(free) && free.has(DataComponents.UNBREAKABLE), "no unbreakable free wings: " + free);
        helper.assertTrue(LivingEntity.canGlideUsing(free, EquipmentSlot.CHEST), "the free wings do not glide");
        helper.assertTrue(free.get(DataComponents.ATTRIBUTE_MODIFIERS) == null
                || free.get(DataComponents.ATTRIBUTE_MODIFIERS).modifiers().isEmpty(), "the free wings carry armour");
        WingArmour.undress(p);
        helper.assertTrue(p.getItemBySlot(EquipmentSlot.CHEST).isEmpty(), "death would drop the free wings");
        var at = helper.absoluteVec(new Vec3(3.5, 2, 3.5));
        var dropped = new ItemEntity(helper.getLevel(), at.x, at.y, at.z, WingArmour.freeWings());
        helper.getLevel().addFreshEntity(dropped);
        helper.assertTrue(dropped.isRemoved(), "dropped free wings stayed on the ground");
        var armoured = new ItemEntity(helper.getLevel(), at.x, at.y, at.z, WingArmour.armoured(helper.getLevel().registryAccess(), chestplate(helper, 5)));
        helper.getLevel().addFreshEntity(armoured);
        helper.assertTrue(armoured.getItem().is(Items.DIAMOND_CHESTPLATE), "dropped armoured wings stayed wings");
        armoured.discard();
        helper.succeed();
    }

    /** Put in an open chest, armoured wings are a chestplate again by the end of the tick; free wings are gone. */
    @GameTest(maxTicks = 20)
    public void noArmouredWingsInAChest(GameTestHelper helper) {
        var p = fairy(helper);
        var box = new SimpleContainer(27);
        p.openMenu(new SimpleMenuProvider((id, inv, who) -> ChestMenu.threeRows(id, inv, box), Component.literal("Chest")));
        box.setItem(0, WingArmour.armoured(helper.getLevel().registryAccess(), chestplate(helper, 7)));
        box.setItem(1, WingArmour.freeWings());
        WingArmour.dress(p);
        helper.assertTrue(box.getItem(0).is(Items.DIAMOND_CHESTPLATE) && box.getItem(0).getDamageValue() == 7, "armoured wings stayed in the chest");
        helper.assertTrue(box.getItem(1).isEmpty(), "free wings stayed in the chest");
        p.closeContainer();
        helper.succeed();
    }
    /**
     * Runs vanilla's glide step for ticks 0 to {@code ticks} - 1 of a glide already under way (a start needs a crouch,
     * FairyFlight), as LivingEntity.aiStep would; true when the player was still gliding at the end.
     */
    private static boolean glide(ServerPlayer p, int ticks) throws Exception {
        p.setOnGround(false);
        p.startFallFlying();
        var flyTicks = LivingEntity.class.getDeclaredField("fallFlyTicks");
        flyTicks.setAccessible(true);
        var step = LivingEntity.class.getDeclaredMethod("updateFallFlying");
        step.setAccessible(true);
        for (int t = 0; t < ticks; t++) {
            p.setOnGround(false);
            flyTicks.setInt(p, t);
            step.invoke(p);
        }
        return p.isFallFlying();
    }

    /**
     * Owner, 2026-11-28: "remove flying damaging chest plate for fairies and fae". A Fae gliding 100 ticks in an armoured
     * elytra keeps its wear, a plain elytra still wears the same way, a hit still wears the armoured one, and the
     * chestplate it turns back into has the hit's wear and nothing from the glide.
     */
    @GameTest(maxTicks = 20)
    public void glidingNeverWearsArmouredWingsButHitsDo(GameTestHelper helper) throws Exception {
        var fae = helper.makeMockServerPlayerInLevel();
        fae.setGameMode(GameType.SURVIVAL);
        var at = helper.absoluteVec(new Vec3(1.5, 2, 1.5));
        fae.snapTo(at.x, at.y, at.z, 0f, 0f);
        foundry.mc.RaceTraitsRuntime.assignNode(fae, "race:faeloria");
        TestPerms.grant(fae, "race:faeloria");
        foundry.mc.Wings.wingedForTest(fae.getUUID(), true);
        var plate = new ItemStack(Items.DIAMOND_CHESTPLATE);
        plate.setDamageValue(100);
        fae.setItemSlot(EquipmentSlot.CHEST, plate);
        WingArmour.dress(fae);
        var wings = fae.getItemBySlot(EquipmentSlot.CHEST);
        helper.assertTrue(WingArmour.isArmoured(wings), "the chestplate did not become wings: " + wings);
        helper.assertTrue(glide(fae, 100), "the Fae stopped gliding");
        helper.assertValueEqual(fae.getItemBySlot(EquipmentSlot.CHEST).getDamageValue(), 100, "wear after a 100 tick glide");
        // the same 100 ticks do wear a plain elytra on another Fae (elytras are race gated), so the glide really ran
        var other = helper.makeMockServerPlayerInLevel();
        other.setGameMode(GameType.SURVIVAL);
        other.snapTo(at.x, at.y, at.z, 0f, 0f);
        foundry.mc.RaceTraitsRuntime.assignNode(other, "race:faeloria");
        TestPerms.grant(other, "race:faeloria");
        foundry.mc.Wings.wingedForTest(other.getUUID(), true);
        other.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.ELYTRA));
        helper.assertTrue(glide(other, 100), "the other Fae stopped gliding");
        helper.assertTrue(other.getItemBySlot(EquipmentSlot.CHEST).getDamageValue() > 0, "a plain elytra should still wear from gliding");
        // a player is safe from harm until their game says it has loaded the world; this one has, so the hit lands
        var loaded = net.minecraft.server.network.ServerGamePacketListenerImpl.class.getDeclaredMethod("markClientLoaded");
        loaded.setAccessible(true);
        loaded.invoke(fae.connection);
        float before = fae.getHealth();
        fae.hurtServer(helper.getLevel(), fae.damageSources().cactus(), 6f);
        helper.assertTrue(fae.getHealth() < before, "the hit did not land");
        int hit = fae.getItemBySlot(EquipmentSlot.CHEST).getDamageValue();
        helper.assertTrue(hit > 100, "a hit should still wear the armoured wings: " + hit);
        var back = WingArmour.restore(helper.getLevel().registryAccess(), fae.getItemBySlot(EquipmentSlot.CHEST));
        helper.assertValueEqual(back.getDamageValue(), hit, "the chestplate's wear when it turns back");
        helper.succeed();
    }
}
