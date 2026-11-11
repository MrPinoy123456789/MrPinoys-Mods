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
}
