package foundry.gametest;

import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmithingRecipeInput;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.equipment.trim.ArmorTrim;
import net.minecraft.world.item.equipment.trim.TrimMaterials;
import net.minecraft.world.item.equipment.trim.TrimPatterns;

/**
 * The Goblin Helm (owner, 2026-11-28: "Goblins only but make it a helm instead", four tiers upgraded in turn): each
 * upgrade keeps the enchantments, trim and name, and takes its scrap (a bowl, a bucket, a clock, a lantern); only a
 * Goblin can wear it; Goblin Eyes
 * lights hostile mobs within 8, 12, 16 and 20 blocks while sneaking; the Gilded and Snagmaster helms give night vision
 * below y 40; and each tier has the vanilla helmet's armour.
 */
public final class GoblinHelmGameTest {
    private static final int[] RADIUS = {8, 12, 16, 20};

    private static ItemStack helm(int tier) {
        return new ItemStack(RaceArmsGameTest.item("kingdoms:goblin_helm_" + tier));
    }

    private static ServerPlayer goblin(GameTestHelper helper, double x, double z) {
        var p = RaceArmsGameTest.player(helper, x, 2, z, null);
        TestPerms.grant(p, "race:goblin");
        return p;
    }

    private static CraftingInput grid(ItemStack... stacks) {
        return CraftingInput.of(3, 3, java.util.Arrays.asList(java.util.stream.Stream.concat(java.util.Arrays.stream(stacks),
                java.util.stream.Stream.generate(() -> ItemStack.EMPTY)).limit(9).toArray(ItemStack[]::new)));
    }

    private static ItemStack dressed(GameTestHelper helper, ItemStack stack) {
        RaceArmsGameTest.enchant(helper, stack, Enchantments.PROTECTION, 3);
        RaceArmsGameTest.enchant(helper, stack, Enchantments.RESPIRATION, 2);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("Grubnik's Lid"));
        var reg = helper.getLevel().registryAccess();
        stack.set(DataComponents.TRIM, new ArmorTrim(reg.lookupOrThrow(Registries.TRIM_MATERIAL).getOrThrow(TrimMaterials.GOLD),
                reg.lookupOrThrow(Registries.TRIM_PATTERN).getOrThrow(TrimPatterns.COAST)));
        return stack;
    }

    private static void keeps(GameTestHelper helper, ItemStack made, int tier) {
        helper.assertTrue(made.is(RaceArmsGameTest.item("kingdoms:goblin_helm_" + tier)), "made tier " + tier + ": " + made);
        var level = helper.getLevel();
        var lookup = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        helper.assertValueEqual(made.getEnchantments().getLevel(lookup.getOrThrow(Enchantments.PROTECTION)), 3,
                "tier " + tier + " keeps Protection III");
        helper.assertValueEqual(made.getEnchantments().getLevel(lookup.getOrThrow(Enchantments.RESPIRATION)), 2,
                "tier " + tier + " keeps Respiration II");
        var name = made.get(DataComponents.CUSTOM_NAME);
        helper.assertTrue(name != null && name.getString().equals("Grubnik's Lid"), "tier " + tier + " keeps its name: " + name);
        helper.assertTrue(made.get(DataComponents.TRIM) != null, "tier " + tier + " keeps its trim");
    }

    @GameTest(maxTicks = 20)
    public void eachUpgradeKeepsEnchantmentsTrimAndName(GameTestHelper helper) {
        var level = helper.getLevel();
        // the first from a leather helmet and a bowl, its enchantments carried
        var first = grid(dressed(helper, new ItemStack(Items.LEATHER_HELMET)), new ItemStack(Items.RABBIT_HIDE),
                new ItemStack(Items.STRING), new ItemStack(Items.BONE), new ItemStack(Items.BOWL));
        var r1 = level.recipeAccess().getRecipeFor(RecipeType.CRAFTING, first, level).orElseThrow();
        var t1 = r1.value().assemble(first);
        keeps(helper, t1, 1);
        var second = grid(t1, new ItemStack(Items.IRON_INGOT), new ItemStack(Items.IRON_INGOT), new ItemStack(Items.IRON_INGOT),
                new ItemStack(Items.BUCKET));
        var t2 = level.recipeAccess().getRecipeFor(RecipeType.CRAFTING, second, level).orElseThrow().value().assemble(second);
        keeps(helper, t2, 2);
        var third = grid(t2, new ItemStack(Items.DIAMOND), new ItemStack(Items.DIAMOND), new ItemStack(Items.DIAMOND),
                new ItemStack(Items.GOLD_INGOT), new ItemStack(Items.CLOCK));
        var t3 = level.recipeAccess().getRecipeFor(RecipeType.CRAFTING, third, level).orElseThrow().value().assemble(third);
        keeps(helper, t3, 3);
        // the last at a crafting table: the netherite upgrade's template and ingot, and the lantern for the crest
        var fourth = grid(t3, new ItemStack(Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE), new ItemStack(Items.NETHERITE_INGOT),
                new ItemStack(Items.LANTERN));
        keeps(helper, level.recipeAccess().getRecipeFor(RecipeType.CRAFTING, fourth, level).orElseThrow().value().assemble(fourth), 4);
        // a plain diamond helmet is not a Gilded helm: vanilla's smithing upgrade still makes plain netherite
        var plain = new SmithingRecipeInput(new ItemStack(Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE), new ItemStack(Items.DIAMOND_HELMET),
                new ItemStack(Items.NETHERITE_INGOT));
        helper.assertTrue(level.recipeAccess().getRecipeFor(RecipeType.SMITHING, plain, level).orElseThrow().value().assemble(plain)
                .is(Items.NETHERITE_HELMET), "vanilla's netherite helmet upgrade is untouched");
        helper.succeed();
    }

    @GameTest(maxTicks = 20)
    public void eachTierHasItsVanillaHelmetsArmour(GameTestHelper helper) {
        double[][] want = {{1, 0}, {2, 0}, {3, 2}, {3, 3}};
        for (int t = 1; t <= 4; t++) {
            var p = goblin(helper, t + 0.5, 1.5);
            p.setItemSlot(EquipmentSlot.HEAD, helm(t));
            RaceArmsGameTest.ready(p);
            helper.assertValueEqual(p.getArmorValue(), (int) want[t - 1][0], "tier " + t + " armour");
            double tough = p.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR_TOUGHNESS);
            helper.assertTrue(Math.abs(tough - want[t - 1][1]) < 1e-6, "tier " + t + " toughness " + tough);
        }
        helper.assertValueEqual(helm(1).getMaxDamage(), 55, "Patched durability");
        helper.assertValueEqual(helm(4).getMaxDamage(), 407, "Snagmaster durability");
        helper.succeed();
    }

    @GameTest(maxTicks = 20)
    public void onlyAGoblinCanWearIt(GameTestHelper helper) {
        var human = RaceArmsGameTest.player(helper, 1.5, 2, 1.5, null);
        TestPerms.grant(human, "race:aurelia");
        human.setItemSlot(EquipmentSlot.HEAD, helm(2));
        foundry.mc.GoblinEyes.wornPulse(human);
        helper.assertTrue(human.getItemBySlot(EquipmentSlot.HEAD).isEmpty(), "a Human still wears the Goblin Helm");
        helper.assertTrue(human.getInventory().contains(s -> s.is(RaceArmsGameTest.item("kingdoms:goblin_helm_2"))),
                "the helm went back into the Human's inventory");
        var g = goblin(helper, 3.5, 1.5);
        g.setItemSlot(EquipmentSlot.HEAD, helm(2));
        foundry.mc.GoblinEyes.wornPulse(g);
        helper.assertTrue(g.getItemBySlot(EquipmentSlot.HEAD).is(RaceArmsGameTest.item("kingdoms:goblin_helm_2")), "a Goblin keeps it on");
        helper.succeed();
    }

    /** One tier's Goblin Eyes: a zombie a block inside the radius lights, one a block outside does not. */
    private static void radius(GameTestHelper helper, int tier) {
        int r = RADIUS[tier - 1];
        var g = goblin(helper, 1.5, 1.5);
        g.setItemSlot(EquipmentSlot.HEAD, helm(tier));
        Mob inside = RaceArmsGameTest.still(helper, EntityTypes.ZOMBIE, 1.5 + r - 1, 2, 1.5);
        Mob outside = RaceArmsGameTest.still(helper, EntityTypes.ZOMBIE, 1.5 + r + 1.5, 2, 1.5);
        Mob cow = RaceArmsGameTest.still(helper, EntityTypes.COW, 3.5, 2, 1.5);
        try {
            foundry.mc.GoblinEyes.wornPulse(g);
            foundry.mc.GoblinEyes.tickNow(g);
            helper.assertTrue(foundry.mc.GoblinEyes.lit(g).isEmpty(), "tier " + tier + ": nothing glows while standing");
            g.setShiftKeyDown(true);
            foundry.mc.GoblinEyes.tickNow(g);
            var lit = foundry.mc.GoblinEyes.lit(g);
            helper.assertTrue(lit.contains(inside.getId()), "tier " + tier + ": a zombie " + (r - 1) + " blocks off glows");
            helper.assertFalse(lit.contains(outside.getId()), "tier " + tier + ": a zombie " + (r + 1.5) + " blocks off glows");
            helper.assertFalse(lit.contains(cow.getId()), "tier " + tier + ": a cow glows");
            helper.assertFalse(inside.isCurrentlyGlowing(), "the zombie glows for everyone");
            g.setShiftKeyDown(false);
            foundry.mc.GoblinEyes.tickNow(g);
            helper.assertTrue(foundry.mc.GoblinEyes.lit(g).isEmpty(), "tier " + tier + ": the glow stays after sneaking stops");
        } finally {
            for (Mob m : List.of(inside, outside, cow)) m.discard();
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 20)
    public void patchedEyesReach8(GameTestHelper helper) {
        radius(helper, 1);
    }

    @GameTest(maxTicks = 20)
    public void rivetedEyesReach12(GameTestHelper helper) {
        radius(helper, 2);
    }

    @GameTest(maxTicks = 20)
    public void gildedEyesReach16(GameTestHelper helper) {
        radius(helper, 3);
    }

    @GameTest(maxTicks = 20)
    public void snagmasterEyesReach20(GameTestHelper helper) {
        radius(helper, 4);
    }

    @GameTest(maxTicks = 20)
    public void nightVisionFromGildedBelowY40(GameTestHelper helper) {
        var low = goblin(helper, 1.5, 1.5);
        helper.assertTrue(low.getY() < 40, "the test floor is below y 40: " + low.getY());
        low.setItemSlot(EquipmentSlot.HEAD, helm(3));
        foundry.mc.GoblinEyes.wornPulse(low);
        helper.assertTrue(low.hasEffect(MobEffects.NIGHT_VISION), "the Gilded helm gives night vision below y 40");
        var riveted = goblin(helper, 3.5, 1.5);
        riveted.setItemSlot(EquipmentSlot.HEAD, helm(2));
        foundry.mc.GoblinEyes.wornPulse(riveted);
        helper.assertFalse(riveted.hasEffect(MobEffects.NIGHT_VISION), "the Riveted helm gives night vision");
        var high = goblin(helper, 5.5, 1.5);
        high.setItemSlot(EquipmentSlot.HEAD, helm(4));
        high.snapTo(high.getX(), 120, high.getZ(), 0f, 0f);
        foundry.mc.GoblinEyes.wornPulse(high);
        helper.assertFalse(high.hasEffect(MobEffects.NIGHT_VISION), "the Snagmaster gives night vision at y 120");
        helper.succeed();
    }
}
