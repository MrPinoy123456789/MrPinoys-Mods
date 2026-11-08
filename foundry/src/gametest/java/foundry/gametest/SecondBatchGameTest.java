package foundry.gametest;

import foundry.mc.IncendiumSwap;
import foundry.mc.KillPowers;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * The second nether batch and the loot fix (2026-11-08): a Bloodthorn kill heals at the end of the tick, the Martyr's
 * Cleaver takes its blood price only above half health and the price never kills, the Forgeburst Axe burns what is
 * around the target and no block, the Last Stand Helm is real armour that a Scout's Helm in the head slot turns into,
 * and an Incendium item with a dead power and no version of ours becomes the plain vanilla item.
 */
public final class SecondBatchGameTest {
    private static Item item(String id) {
        return BuiltInRegistries.ITEM.getValue(Identifier.parse("kingdoms:" + id));
    }

    @SuppressWarnings("removal")
    private static ServerPlayer holder(GameTestHelper helper, String id, double x, double z) {
        var player = helper.makeMockServerPlayerInLevel();
        var at = helper.absoluteVec(new Vec3(x, 2, z));
        player.snapTo(at.x, at.y, at.z, 0f, 0f);
        if (id != null) player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item(id)));
        return player;
    }

    private static LivingEntity still(GameTestHelper helper, net.minecraft.world.entity.EntityType<? extends Mob> type, double x, double z) {
        Mob mob = helper.spawn(type, new Vec3(x, 2, z));
        mob.setNoAi(true);
        return mob;
    }

    private static ItemStack incendium(Item base, String name, int count) {
        ItemStack stack = new ItemStack(base, count);
        CompoundTag inner = new CompoundTag();
        inner.putString("item", name);
        CompoundTag tag = new CompoundTag();
        tag.put("incendium", inner);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        stack.set(DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal(name));
        return stack;
    }

    /** A kill with the Bloodthorn Knife is queued and heals 3 hearts at the end of the tick; a kill with a plain sword does not. */
    @GameTest(maxTicks = 20)
    public void aBloodthornKillHeals(GameTestHelper helper) {
        var player = holder(helper, "bloodthorn_knife", 1.5, 1.5);
        player.setHealth(8);
        var victim = still(helper, EntityTypes.VINDICATOR, 1.5, 3.5);
        victim.hurtServer(helper.getLevel(), helper.getLevel().damageSources().playerAttack(player), 1000);
        helper.assertFalse(victim.isAlive(), "the vindicator died");
        helper.assertValueEqual(KillPowers.pending(player.getUUID()), 1, "the kill is queued for the end of the tick");
        var plain = holder(helper, null, 3.5, 1.5);
        plain.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.NETHERITE_SWORD));
        plain.setHealth(8);
        var other = still(helper, EntityTypes.VINDICATOR, 3.5, 3.5);
        other.hurtServer(helper.getLevel(), helper.getLevel().damageSources().playerAttack(plain), 1000);
        helper.assertValueEqual(KillPowers.pending(plain.getUUID()), 0, "a plain sword queues nothing");
        helper.runAfterDelay(2, () -> {
            helper.assertValueEqual(KillPowers.pending(player.getUUID()), 0, "the kill ran");
            helper.assertTrue(player.getHealth() >= 14 - 0.01f, "3 hearts back: " + player.getHealth());
            helper.assertTrue(plain.getHealth() <= 8 + 0.01f, "no heal for the plain sword");
            helper.succeed();
        });
    }

    /** Above half health a Cleaver hit costs 1 heart and deals 4 more; below half it costs nothing; the price never kills. */
    @GameTest
    public void theMartyrsCleaverPaysOnlyAboveHalf(GameTestHelper helper) {
        var player = holder(helper, "martyrs_cleaver", 1.5, 1.5);
        var cleaver = item("martyrs_cleaver");
        var target = still(helper, EntityTypes.VINDICATOR, 1.5, 3.5);
        player.setHealth(20);
        float before = target.getHealth();
        cleaver.hurtEnemy(player.getMainHandItem(), target, player);
        helper.assertTrue(Math.abs(player.getHealth() - 18) < 0.01f, "the price is paid: " + player.getHealth());
        helper.assertTrue(target.getHealth() <= before - 4 + 0.01f, "the bonus lands in full: " + target.getHealth());
        player.setHealth(8);
        float mid = target.getHealth();
        cleaver.hurtEnemy(player.getMainHandItem(), target, player);
        helper.assertTrue(Math.abs(player.getHealth() - 8) < 0.01f, "below half health nothing is taken");
        helper.assertTrue(Math.abs(target.getHealth() - mid) < 0.01f, "and nothing extra is dealt");
        var ten = holder(helper, "martyrs_cleaver", 3.5, 1.5);
        var tenTarget = still(helper, EntityTypes.VINDICATOR, 3.5, 3.5);
        ten.getAttribute(Attributes.MAX_HEALTH).setBaseValue(2);
        ten.setHealth(2);
        cleaver.hurtEnemy(ten.getMainHandItem(), tenTarget, ten);
        helper.assertTrue(ten.isAlive() && ten.getHealth() >= 1 - 0.01f, "the price never takes the last health: " + ten.getHealth());
        helper.succeed();
    }

    /** The Forgeburst hurts and burns the mobs around the target, sets no block alight, and waits its recharge. */
    @GameTest
    public void theForgeburstBurnsAroundTheTarget(GameTestHelper helper) {
        var player = holder(helper, "forgeburst_axe", 1.5, 1.5);
        var axe = item("forgeburst_axe");
        var target = still(helper, EntityTypes.VINDICATOR, 1.5, 3.5);
        var near = still(helper, EntityTypes.VINDICATOR, 3.0, 4.5);
        var far = still(helper, EntityTypes.VINDICATOR, 1.5, 8.5);
        float nearBefore = near.getHealth();
        axe.hurtEnemy(player.getMainHandItem(), target, player);
        helper.assertTrue(target.getRemainingFireTicks() > 0 && near.getRemainingFireTicks() > 0, "the target and its neighbour burn");
        helper.assertTrue(near.getHealth() < nearBefore, "the neighbour was hurt");
        helper.assertTrue(far.getRemainingFireTicks() <= 0, "nothing 5 blocks off burns");
        for (int x = 0; x <= 5; x++) {
            for (int y = 1; y <= 4; y++) {
                for (int z = 0; z <= 9; z++) {
                    helper.assertFalse(helper.getBlockState(new BlockPos(x, y, z)).is(Blocks.FIRE), "no block is set alight");
                }
            }
        }
        near.clearFire();
        axe.hurtEnemy(player.getMainHandItem(), target, player);
        helper.assertTrue(near.getRemainingFireTicks() <= 0, "on recharge the burst does not fire again");
        helper.succeed();
    }

    /**
     * A Scout's Helm worn on the head becomes the Last Stand Helm there, Protection kept: real netherite head armour. Worn
     * below 40% health it gives Speed within a second.
     */
    @GameTest(maxTicks = 60)
    public void aWornScoutsHelmBecomesTheLastStandHelm(GameTestHelper helper) {
        var player = holder(helper, null, 1.5, 1.5);
        var protection = helper.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.PROTECTION);
        ItemStack scout = incendium(Items.NETHERITE_HELMET, "scouts_battle_helm", 1);
        scout.enchant(protection, 4);
        var access = helper.getLevel().registryAccess();
        var trim = new net.minecraft.world.item.equipment.trim.ArmorTrim(
                access.lookupOrThrow(Registries.TRIM_MATERIAL).getOrThrow(net.minecraft.world.item.equipment.trim.TrimMaterials.GOLD),
                access.lookupOrThrow(Registries.TRIM_PATTERN).getOrThrow(net.minecraft.world.item.equipment.trim.TrimPatterns.SENTRY));
        scout.set(DataComponents.TRIM, trim);
        player.setItemSlot(EquipmentSlot.HEAD, scout);
        helper.assertValueEqual(IncendiumSwap.swapAll(player, player.getInventory()), 1, "the worn helm swapped");
        ItemStack helm = player.getItemBySlot(EquipmentSlot.HEAD);
        helper.assertTrue(helm.is(item("last_stand_helm")), "it is the Last Stand Helm, still on the head");
        helper.assertValueEqual(net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(protection, helm), 4,
                "Protection IV came along");
        helper.assertTrue(trim.equals(helm.get(DataComponents.TRIM)), "and its gold sentry trim");
        var equippable = helm.get(DataComponents.EQUIPPABLE);
        helper.assertTrue(equippable != null && equippable.slot() == EquipmentSlot.HEAD, "it goes on the head");
        double[] armour = {0, 0};
        helm.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, net.minecraft.world.item.component.ItemAttributeModifiers.EMPTY)
                .forEach(EquipmentSlot.HEAD, (attribute, modifier) -> {
                    if (attribute.value() == Attributes.ARMOR.value()) armour[0] += modifier.amount();
                    if (attribute.value() == Attributes.ARMOR_TOUGHNESS.value()) armour[1] += modifier.amount();
                });
        helper.assertTrue(armour[0] == 3 && armour[1] == 3, "netherite helmet armour: " + armour[0] + " and " + armour[1]);
        player.setHealth(6);
        helper.runAfterDelay(25, () -> {
            helper.assertTrue(player.hasEffect(MobEffects.SPEED), "below 40% health the helm gives Speed");
            helper.succeed();
        });
    }

    /** Incendium items with a dead power and no version of ours become the plain item, count and wear kept. */
    @GameTest
    public void deadIncendiumLootBecomesThePlainItem(GameTestHelper helper) {
        var player = holder(helper, null, 1.5, 1.5);
        var inv = player.getInventory();
        inv.setItem(3, incendium(Items.GLOWSTONE_DUST, "unstable_powder", 5));
        ItemStack trident = incendium(Items.TRIDENT, "voltaic_trident", 1);
        trident.set(DataComponents.ATTRIBUTE_MODIFIERS, net.minecraft.world.item.component.ItemAttributeModifiers.builder()
                .add(Attributes.ATTACK_DAMAGE, new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                        Identifier.parse("incendium:voltic"), 12, net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE),
                        net.minecraft.world.entity.EquipmentSlotGroup.MAINHAND).build());
        trident.setDamageValue(40);
        inv.setItem(4, trident);
        inv.setItem(5, incendium(Items.NETHERITE_SWORD, "scarlet_dagger", 1));
        inv.setItem(6, incendium(Items.CROSSBOW, "multiplex_crossbow", 1));
        helper.assertValueEqual(IncendiumSwap.swapAll(player, inv), 3, "the powder, the trident and the dagger changed");
        ItemStack dust = inv.getItem(3);
        helper.assertTrue(dust.is(Items.GLOWSTONE_DUST) && dust.getCount() == 5, "five plain glowstone dust");
        helper.assertFalse(dust.has(DataComponents.CUSTOM_DATA) || dust.has(DataComponents.CUSTOM_NAME), "no Incendium mark or name");
        ItemStack plain = inv.getItem(4);
        helper.assertTrue(plain.is(Items.TRIDENT) && plain.getDamageValue() == 40, "a plain trident with its wear");
        helper.assertTrue(plain.get(DataComponents.ATTRIBUTE_MODIFIERS).equals(Items.TRIDENT.components().get(DataComponents.ATTRIBUTE_MODIFIERS)),
                "the 12 damage is gone");
        helper.assertTrue(inv.getItem(5).is(item("bloodthorn_knife")), "the Scarlet Dagger became the Bloodthorn Knife");
        helper.assertTrue(inv.getItem(6).has(DataComponents.CUSTOM_DATA), "Multiplex still works, so it is left alone");
        helper.succeed();
    }
}
