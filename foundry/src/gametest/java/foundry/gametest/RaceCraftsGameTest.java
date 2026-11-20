package foundry.gametest;

import foundry.mc.FoodBuffs;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * The race crafts of 2026-11-20 (tools/gen_race_crafts.py): each race crafts its own, anyone uses it.
 * Humans: buff food, one at a time (Trail Rations: hunger a quarter slower; Smith's Pasty: wear a quarter slower;
 * Knight's Loaf: a heart).
 */
public final class RaceCraftsGameTest {
    static Item item(String id) {
        return BuiltInRegistries.ITEM.getValue(Identifier.parse(id));
    }

    @SuppressWarnings("removal")
    static ServerPlayer player(GameTestHelper helper, double x, double z) {
        var p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        var at = helper.absoluteVec(new Vec3(x, 2, z));
        p.snapTo(at.x, at.y, at.z, 0f, 0f);
        return p;
    }

    /** Eats (or drinks) one of the held stack to the end, as a finished use does. */
    static ItemStack consume(GameTestHelper helper, ServerPlayer p, String id) {
        var stack = new ItemStack(item(id), 2);
        p.setItemInHand(InteractionHand.MAIN_HAND, stack);
        return stack.getItem().finishUsingItem(stack, helper.getLevel(), p);
    }

    private static float exhaustion(ServerPlayer p) {
        try {
            var f = net.minecraft.world.food.FoodData.class.getDeclaredField("exhaustionLevel");
            f.setAccessible(true);
            return f.getFloat(p.getFoodData());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void setExhaustion(ServerPlayer p, float value) {
        try {
            var f = net.minecraft.world.food.FoodData.class.getDeclaredField("exhaustionLevel");
            f.setAccessible(true);
            f.setFloat(p.getFoodData(), value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Trail Rations feed 8 and make hunger count three quarters; a Knight's Loaf eaten after replaces that buff with a
     * heart; one of each is used up. Each is a Human recipe.
     */
    @GameTest(maxTicks = 20)
    public void buffFoodFeedsAndOneBuffReplacesTheLast(GameTestHelper helper) {
        var p = player(helper, 1.5, 1.5);
        p.getFoodData().setFoodLevel(4);
        var left = consume(helper, p, "kingdoms:trail_rations");
        helper.assertValueEqual(left.getCount(), 1, "one Trail Rations used up");
        helper.assertValueEqual(p.getFoodData().getFoodLevel(), 12, "Trail Rations did not feed 8");
        var buff = FoodBuffs.of(p);
        helper.assertTrue(buff != null && buff.name().equals("trail_rations"), "no Trail Rations buff: " + buff);
        setExhaustion(p, 0f);
        p.causeFoodExhaustion(1.0f);
        helper.assertTrue(Math.abs(exhaustion(p) - 0.75f) < 1e-4, "hunger did not drain a quarter slower: " + exhaustion(p));
        helper.assertTrue(Math.abs(p.getAttributeValue(Attributes.MAX_HEALTH) - 20) < 1e-6, "Trail Rations changed max health");
        consume(helper, p, "kingdoms:knights_loaf");
        buff = FoodBuffs.of(p);
        helper.assertTrue(buff != null && buff.name().equals("knights_loaf"), "the loaf did not replace the rations: " + buff);
        helper.assertTrue(Math.abs(p.getAttributeValue(Attributes.MAX_HEALTH) - 22) < 1e-6,
                "the loaf did not add a heart: " + p.getAttributeValue(Attributes.MAX_HEALTH));
        setExhaustion(p, 0f);
        p.causeFoodExhaustion(1.0f);
        helper.assertTrue(Math.abs(exhaustion(p) - 1f) < 1e-4, "the rations' slow hunger outlived the loaf");
        for (String key : new String[] {"trail_rations", "smiths_pasty", "knights_loaf"}) {
            helper.assertValueEqual(foundry.mc.RecipeUnlocks.nodeFor(Identifier.parse("kingdoms:" + key)), "race:aurelia",
                    key + " is not a Human recipe");
        }
        helper.succeed();
    }

    /** Smith's Pasty: about a quarter of 400 points of wear on a pickaxe are skipped. */
    @GameTest(maxTicks = 20)
    public void smithsPastySkipsAQuarterOfTheWear(GameTestHelper helper) {
        var p = player(helper, 3.5, 1.5);
        consume(helper, p, "kingdoms:smiths_pasty");
        helper.assertTrue(Math.abs(FoodBuffs.wearSkip(p) - 0.25) < 1e-9, "no Smith's Pasty buff");
        var pick = new ItemStack(Items.DIAMOND_PICKAXE);
        for (int i = 0; i < 400; i++) pick.hurtAndBreak(1, helper.getLevel(), p, item -> {});
        int worn = pick.getDamageValue();
        helper.assertTrue(worn >= 260 && worn <= 340, "400 points wore " + worn + ", want about 300");
        helper.succeed();
    }

    /** The loaf's heart goes when its time runs out, and health over the new most is cut back. */
    @GameTest(maxTicks = 80)
    public void theLoafsHeartGoesWhenItEnds(GameTestHelper helper) {
        var p = player(helper, 5.5, 1.5);
        FoodBuffs.feed(p, "knights_loaf", "Knight's Loaf", 30, 1, 0, 2);
        p.setHealth(22f);
        helper.assertTrue(Math.abs(p.getMaxHealth() - 22) < 1e-6, "no heart while it lasts");
        helper.runAfterDelay(60, () -> {
            helper.assertTrue(FoodBuffs.of(p) == null, "the buff outlasted its time");
            helper.assertTrue(Math.abs(p.getMaxHealth() - 20) < 1e-6 && p.getHealth() <= 20f,
                    "the heart stayed: max " + p.getMaxHealth() + ", health " + p.getHealth());
            helper.succeed();
        });
    }

    /**
     * Fae elixirs: drunk on a full stomach, the bottle comes back. The Long Night gives 20m of Night Vision and clears
     * Darkness and Blindness; Delver's Draught 10m of Haste; Bloomwake 10m of Hero of the Village. Each is a Fae recipe.
     */
    @GameTest(maxTicks = 20)
    public void elixirsGiveWhatABrewingStandCannot(GameTestHelper helper) {
        var p = player(helper, 7.5, 1.5);
        p.getFoodData().setFoodLevel(20);
        p.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.DARKNESS, 200));
        p.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.BLINDNESS, 200));
        var night = new ItemStack(item("kingdoms:elixir_of_the_long_night"));
        var drink = night.get(net.minecraft.core.component.DataComponents.CONSUMABLE);
        helper.assertTrue(drink != null && drink.animation() == net.minecraft.world.item.ItemUseAnimation.DRINK,
                "the elixir is not drunk: " + drink);
        helper.assertTrue(night.get(net.minecraft.core.component.DataComponents.FOOD) == null,
                "an elixir should not be food (it is drunk on a full stomach)");
        var remainder = night.get(net.minecraft.core.component.DataComponents.USE_REMAINDER);
        helper.assertTrue(remainder != null && remainder.convertInto().is(Items.GLASS_BOTTLE), "the bottle does not come back");
        consume(helper, p, "kingdoms:elixir_of_the_long_night");
        var nv = p.getEffect(net.minecraft.world.effect.MobEffects.NIGHT_VISION);
        helper.assertTrue(nv != null && nv.getDuration() > 23900, "no 20m Night Vision: " + nv);
        helper.assertFalse(p.hasEffect(net.minecraft.world.effect.MobEffects.DARKNESS) || p.hasEffect(net.minecraft.world.effect.MobEffects.BLINDNESS),
                "Darkness or Blindness stayed");
        consume(helper, p, "kingdoms:delvers_draught");
        var haste = p.getEffect(net.minecraft.world.effect.MobEffects.HASTE);
        helper.assertTrue(haste != null && haste.getAmplifier() == 0 && haste.getDuration() > 11900, "no 10m Haste I: " + haste);
        consume(helper, p, "kingdoms:bloomwake");
        var hero = p.getEffect(net.minecraft.world.effect.MobEffects.HERO_OF_THE_VILLAGE);
        helper.assertTrue(hero != null && hero.getDuration() > 11900, "no 10m Hero of the Village: " + hero);
        for (String key : new String[] {"elixir_of_the_long_night", "delvers_draught", "bloomwake"}) {
            helper.assertValueEqual(foundry.mc.RecipeUnlocks.nodeFor(Identifier.parse("kingdoms:" + key)), "race:faeloria",
                    key + " is not a Fae recipe");
        }
        helper.succeed();
    }

    private static void wet(ServerPlayer p, boolean eyes) {
        try {
            var touching = net.minecraft.world.entity.Entity.class.getDeclaredField("wasTouchingWater");
            touching.setAccessible(true);
            touching.setBoolean(p, true);
            if (eyes) {
                var eye = net.minecraft.world.entity.Entity.class.getDeclaredField("wasEyeInWater");
                eye.setAccessible(true);
                eye.setBoolean(p, true);
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Sea charms work from the off hand only: the Pearl Charm gives Water Breathing with the eyes under water, the Tide
     * Charm Dolphin's Grace in water and wears a point every 10 seconds of it; the same charm in the main hand does
     * nothing. Each is a Merfolk recipe.
     */
    @GameTest(maxTicks = 260)
    public void seaCharmsWorkFromTheOffHandAndWearOut(GameTestHelper helper) {
        var diver = player(helper, 1.5, 4.5);
        var swimmer = player(helper, 3.5, 4.5);
        var wrong = player(helper, 5.5, 4.5);
        diver.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(item("kingdoms:pearl_charm")));
        swimmer.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(item("kingdoms:tide_charm")));
        wrong.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item("kingdoms:tide_charm")));
        helper.onEachTick(() -> {
            wet(diver, true);
            wet(swimmer, false);
            wet(wrong, false);
        });
        helper.runAfterDelay(25, () -> {
            helper.assertTrue(diver.hasEffect(net.minecraft.world.effect.MobEffects.WATER_BREATHING), "the Pearl Charm gave no Water Breathing");
            helper.assertTrue(swimmer.hasEffect(net.minecraft.world.effect.MobEffects.DOLPHINS_GRACE), "the Tide Charm gave no Dolphin's Grace");
            helper.assertFalse(wrong.hasEffect(net.minecraft.world.effect.MobEffects.DOLPHINS_GRACE), "a charm in the main hand worked");
        });
        helper.runAfterDelay(225, () -> {
            int worn = swimmer.getOffhandItem().getDamageValue();
            helper.assertTrue(worn == 1, "10 seconds in water wore the Tide Charm " + worn + " points, want 1");
            helper.assertValueEqual(swimmer.getOffhandItem().getMaxDamage(), 360, "the Tide Charm should last 360 points");
            for (String key : new String[] {"pearl_charm", "tide_charm", "conch_charm"}) {
                helper.assertValueEqual(foundry.mc.RecipeUnlocks.nodeFor(Identifier.parse("kingdoms:" + key)), "race:azurius",
                        key + " is not a Merfolk recipe");
            }
            helper.succeed();
        });
    }

    /** The Conch Charm gives Luck while a fishing rod is in the main hand, and wears one point per catch. */
    @GameTest(maxTicks = 80)
    public void theConchCharmLucksAndWearsPerCatch(GameTestHelper helper) {
        var fisher = player(helper, 7.5, 4.5);
        fisher.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(item("kingdoms:conch_charm")));
        fisher.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.FISHING_ROD));
        helper.runAfterDelay(25, () -> {
            var luck = fisher.getEffect(net.minecraft.world.effect.MobEffects.LUCK);
            helper.assertTrue(luck != null && luck.getAmplifier() == 0, "no +1 Luck with a rod: " + luck);
            helper.assertValueEqual(fisher.getOffhandItem().getDamageValue(), 0, "the charm wore without a catch");
            fisher.awardStat(net.minecraft.stats.Stats.FISH_CAUGHT);
            fisher.awardStat(net.minecraft.stats.Stats.FISH_CAUGHT);
        });
        helper.runAfterDelay(50, () -> {
            helper.assertValueEqual(fisher.getOffhandItem().getDamageValue(), 2, "two catches did not wear the charm two points");
            helper.assertValueEqual(fisher.getOffhandItem().getMaxDamage(), 256, "the Conch Charm should last 256 catches");
            helper.succeed();
        });
    }
}
