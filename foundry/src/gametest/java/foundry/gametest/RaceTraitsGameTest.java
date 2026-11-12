package foundry.gametest;

import foundry.core.RaceTraits;
import foundry.mc.RaceTraitsRuntime;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/**
 * The race traits from race_traits.json (RaceTraitsRuntime), driven directly with the built in values: the strides,
 * the Human mount, the Fae's lighter landing and the senses. Movement is all server side (attribute modifiers and fall
 * damage), which is why Bedrock players get it too.
 */
public class RaceTraitsGameTest {
    private static final Identifier STRIDE = Identifier.fromNamespaceAndPath("foundry", "race_stride");
    private static final Identifier MOUNT_SPEED = Identifier.fromNamespaceAndPath("foundry", "race_mount_speed");

    private static ServerPlayer player(GameTestHelper helper, double x, double y, double z) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        var at = helper.absoluteVec(new net.minecraft.world.phys.Vec3(x, y, z));
        player.snapTo(at.x, at.y, at.z, 0f, 0f);
        return player;
    }

    private static RaceTraits.Trait trait(String node) {
        return RaceTraits.defaults().of(node);
    }

    /** Twenty raw iron smelted (14 experience): what taking it from a furnace pops around this player, as experience. */
    private static int furnaceExpFor(GameTestHelper helper, ServerPlayer player, BlockPos furnaceAt) {
        var level = helper.getLevel();
        helper.setBlock(furnaceAt, Blocks.FURNACE);
        var furnace = (net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity) level.getBlockEntity(helper.absolutePos(furnaceAt));
        var recipe = level.getServer().getRecipeManager().byKey(net.minecraft.resources.ResourceKey.create(
                net.minecraft.core.registries.Registries.RECIPE, Identifier.withDefaultNamespace("iron_ingot_from_smelting_raw_iron"))).orElseThrow();
        for (int i = 0; i < 20; i++) furnace.setRecipeUsed(recipe);
        furnace.awardUsedRecipesAndPopExperience(player);
        int total = 0;
        for (var orb : level.getEntitiesOfClass(net.minecraft.world.entity.ExperienceOrb.class, player.getBoundingBox().inflate(1))) {
            try {
                var count = net.minecraft.world.entity.ExperienceOrb.class.getDeclaredField("count");
                count.setAccessible(true);
                total += orb.getValue() * count.getInt(orb);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }
        return total;
    }

    /** A Dwarf takes half as much experience again from a furnace; a player of no such race the plain amount. */
    @GameTest(maxTicks = 60)
    public void dwarvesTakeMoreExperienceFromAFurnace(GameTestHelper helper) {
        ServerPlayer dwarf = player(helper, 1.5, 2, 1.5);
        ServerPlayer control = player(helper, 6.5, 2, 1.5);
        TestPerms.grant(dwarf, "race:azrak");
        helper.runAfterDelay(25, () -> {
            int more = furnaceExpFor(helper, dwarf, new BlockPos(1, 1, 3));
            int plain = furnaceExpFor(helper, control, new BlockPos(6, 1, 3));
            helper.assertTrue(plain == 14 || plain == 15, "The plain furnace exp changed: " + plain);
            helper.assertTrue(more == 21 || more == 22, "A Dwarf should take half as much again, took " + more);
            helper.succeed();
        });
    }

    /**
     * A Fairy's takeoff leap throws them upward, and a wingbeat while gliding lifts them out of a fall and pushes them
     * on, with no rocket and nothing in the chest slot.
     */
    @GameTest(maxTicks = 40)
    public void fairiesLeapAndBeatTheirWings(GameTestHelper helper) {
        ServerPlayer fairy = player(helper, 2.5, 2, 2.5);
        var f = trait("race:everdelle").flight();
        foundry.mc.FairyFlight.leap(fairy, f);
        helper.assertTrue(fairy.getDeltaMovement().y == f.leap(), "The leap did not throw the Fairy up: " + fairy.getDeltaMovement());
        fairy.setDeltaMovement(0.2, -0.9, 0);
        fairy.setKnownMovement(new net.minecraft.world.phys.Vec3(0.2, -0.9, 0));
        fairy.setYRot(0f);
        fairy.setXRot(0f);
        foundry.mc.FairyFlight.beat(fairy, f, 2);
        var v = fairy.getDeltaMovement();
        helper.assertTrue(v.y == f.beatLift() && v.z > 0.25, "The wingbeat should lift and push the way the Fairy looks: " + v);
        helper.assertTrue(fairy.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST).isEmpty(), "Something went in the chest slot");
        helper.succeed();
    }

    /**
     * A wingbeat builds on the motion the Fairy's client reports, not the server's own copy (which the server never moves
     * for a player). Voidaimbot, 2026-11-12: "flying and then it abruptly stopped". Gliding south at 2.5 blocks a tick
     * with the server's copy at rest, a beat used to set them to the push alone (0.3); now they keep 2.5 and rise.
     */
    @GameTest(maxTicks = 40)
    public void aWingbeatKeepsAFastGlide(GameTestHelper helper) {
        ServerPlayer fairy = player(helper, 2.5, 2, 2.5);
        var f = trait("race:everdelle").flight();
        fairy.setYRot(0f);
        fairy.setXRot(0f);
        fairy.setDeltaMovement(0, 0, 0);
        fairy.setKnownMovement(new net.minecraft.world.phys.Vec3(0, -0.3, 2.5));
        foundry.mc.FairyFlight.beat(fairy, f, 2);
        var v = fairy.getDeltaMovement();
        helper.assertTrue(Math.abs(v.horizontalDistance() - 2.5) < 1e-6 && v.z > 2.4 && v.y == f.beatLift(),
                "The beat should keep the 2.5 glide and lift: " + v);
        // and a second beat does not stack the climb on the server's stale copy
        fairy.setKnownMovement(new net.minecraft.world.phys.Vec3(0, 0.1, 1.0));
        foundry.mc.FairyFlight.beat(fairy, f, 1);
        helper.assertTrue(fairy.getDeltaMovement().y == 0.1 + f.beatLift(), "The climb stacked: " + fairy.getDeltaMovement());
        helper.succeed();
    }

    /** A Human's crouch slide throws them forward the way they face, along the ground; only the Humans have it. */
    @GameTest(maxTicks = 40)
    public void humansSlideForwardAndNobodyElseDoes(GameTestHelper helper) {
        ServerPlayer human = player(helper, 2.5, 2, 2.5);
        var slide = trait("race:aurelia").slide();
        helper.assertTrue(slide != null && slide.speed() > 1 && slide.cooldown() >= 40, "The Humans have no slide: " + slide);
        for (String other : java.util.List.of("race:azrak", "race:faeloria", "race:azurius", "race:everdelle", "race:mossbeard_s_muddle")) {
            helper.assertTrue(trait(other).slide() == null, other + " can slide");
        }
        helper.assertTrue(RaceTraits.parse("{\"race:aurelia\":{\"slide\":{}}}").traits().of("race:aurelia").slide().equals(RaceTraits.Slide.DEFAULT),
                "an empty slide block should take the defaults");
        human.setYRot(90f);
        human.setDeltaMovement(0, -0.08, 0);
        foundry.mc.HumanSlide.slide(human, slide);
        var v = human.getDeltaMovement();
        helper.assertTrue(Math.abs(v.x + slide.speed()) < 1e-6 && Math.abs(v.z) < 1e-6 && v.y == 0,
                "Facing west the slide should push along the ground to -x: " + v);
        helper.succeed();
    }

    /** The folk of Mossbeard's Muddle walk faster on living ground (grass) and not on stone. */
    @GameTest(maxTicks = 40)
    public void mossbeardStridesOnLivingGround(GameTestHelper helper) {
        helper.setBlock(new BlockPos(2, 1, 2), Blocks.GRASS_BLOCK);
        ServerPlayer p = player(helper, 2.5, 2, 2.5);
        p.setOnGround(true);
        var t = trait("race:mossbeard_s_muddle");
        RaceTraitsRuntime.stride(p, t);
        var speed = p.getAttribute(Attributes.MOVEMENT_SPEED);
        helper.assertTrue(speed.getModifier(STRIDE) != null && speed.getModifier(STRIDE).amount() == 0.15,
                "On grass the Old Forest walk should add 0.15 of base speed");
        helper.setBlock(new BlockPos(2, 1, 2), Blocks.STONE);
        RaceTraitsRuntime.stride(p, t);
        helper.assertTrue(speed.getModifier(STRIDE) == null, "On stone the stride stayed");
        RaceTraitsRuntime.stride(p, null);
        helper.succeed();
    }

    /** A Dwarf walks faster under a roof of blocks, not under open sky; a player of no race never does. */
    @GameTest(maxTicks = 60)
    public void dwarvesStrideUnderground(GameTestHelper helper) {
        ServerPlayer dwarf = player(helper, 2.5, 2, 2.5);
        ServerPlayer nobody = player(helper, 4.5, 2, 4.5);
        var t = trait("race:azrak");
        RaceTraitsRuntime.stride(dwarf, t);
        helper.assertTrue(dwarf.getAttribute(Attributes.MOVEMENT_SPEED).getModifier(STRIDE) == null,
                "Under open sky a Dwarf should not get the underground stride");
        for (int x = 0; x < 8; x++) for (int z = 0; z < 8; z++) helper.setBlock(new BlockPos(x, 6, z), Blocks.STONE);
        helper.runAfterDelay(10, () -> {
            RaceTraitsRuntime.stride(dwarf, t);
            RaceTraitsRuntime.stride(nobody, null);
            helper.assertTrue(dwarf.getAttribute(Attributes.MOVEMENT_SPEED).getModifier(STRIDE) != null,
                    "Under a stone roof a Dwarf should get the underground stride");
            helper.assertTrue(nobody.getAttribute(Attributes.MOVEMENT_SPEED).getModifier(STRIDE) == null,
                    "A player of no race got a stride");
            RaceTraitsRuntime.stride(dwarf, null);
            helper.succeed();
        });
    }

    /** A Human's horse runs faster while they ride it, and loses the boost the moment they get down. */
    @GameTest(maxTicks = 40)
    public void humansRideFaster(GameTestHelper helper) {
        ServerPlayer human = player(helper, 2.5, 2, 2.5);
        var horse = helper.spawn(EntityTypes.HORSE, new BlockPos(2, 2, 2));
        helper.assertTrue(human.startRiding(horse, true, false), "The Human could not get on the horse");
        var t = trait("race:aurelia");
        RaceTraitsRuntime.mount(human, t);
        var speed = horse.getAttribute(Attributes.MOVEMENT_SPEED);
        helper.assertTrue(speed.getModifier(MOUNT_SPEED) != null && speed.getModifier(MOUNT_SPEED).amount() == 0.2,
                "A Human's horse should get 0.2 more of its base speed");
        human.stopRiding();
        RaceTraitsRuntime.mount(human, t);
        helper.assertTrue(speed.getModifier(MOUNT_SPEED) == null, "The horse kept the boost after the Human got down");
        helper.succeed();
    }

    /**
     * The Fae take half the fall damage of anyone else from the same fall: the multiplier the LivingEntityFall mixin hands
     * vanilla is halved for a Fae and untouched for anyone else. (A mock player never takes fall damage, it counts as
     * creative, so the multiplier is checked rather than the health; the mixin itself is applied or the server would
     * not start, as mixins here are required.)
     */
    @GameTest(maxTicks = 40)
    public void theFaeLandLightly(GameTestHelper helper) {
        ServerPlayer fae = player(helper, 2.5, 2, 2.5);
        ServerPlayer other = player(helper, 4.5, 2, 4.5);
        RaceTraitsRuntime.assign(fae, trait("race:faeloria"));
        RaceTraitsRuntime.assign(other, null);
        float faeM = RaceTraitsRuntime.landing(fae, 1.0f), otherM = RaceTraitsRuntime.landing(other, 1.0f);
        RaceTraitsRuntime.assign(fae, null);
        helper.assertTrue(faeM == 0.5f && otherM == 1.0f, "Fall damage multiplier: the Fae " + faeM + ", anyone else " + otherM);
        helper.succeed();
    }

    /**
     * A Dwarf smells iron close by and is pointed at it, but not a diamond ore nearer still (gems are the Fairies');
     * a Fairy finds the diamond. Nothing is found for a player of no race.
     */
    @GameTest(maxTicks = 40)
    public void dwarvesSmellOreAndFairiesGems(GameTestHelper helper) {
        helper.setBlock(new BlockPos(3, 2, 2), Blocks.DEEPSLATE_DIAMOND_ORE);
        helper.setBlock(new BlockPos(6, 2, 6), Blocks.IRON_ORE);
        ServerPlayer dwarf = player(helper, 2.5, 2, 2.5);
        var found = RaceTraitsRuntime.sense(dwarf, trait("race:azrak").sense());
        helper.assertTrue(helper.absolutePos(new BlockPos(6, 2, 6)).equals(found), "The Dwarf should smell the iron, not the diamond: " + found);
        var gem = RaceTraitsRuntime.sense(dwarf, trait("race:everdelle").sense());
        helper.assertTrue(helper.absolutePos(new BlockPos(3, 2, 2)).equals(gem), "A Fairy should sense the diamond: " + gem);
        helper.assertTrue(trait("race:nobody").sense() == null, "A player of no race has a sense");
        helper.succeed();
    }

    /** The Fae sense a rare herb (a torchflower) and not a common one (a dandelion). */
    @GameTest(maxTicks = 40)
    public void theFaeSenseHerbs(GameTestHelper helper) {
        helper.setBlock(new BlockPos(5, 1, 5), Blocks.GRASS_BLOCK);
        helper.setBlock(new BlockPos(5, 2, 5), Blocks.TORCHFLOWER);
        helper.setBlock(new BlockPos(3, 1, 3), Blocks.GRASS_BLOCK);
        helper.setBlock(new BlockPos(3, 2, 3), Blocks.DANDELION);
        ServerPlayer fae = player(helper, 1.5, 2, 1.5);
        var found = RaceTraitsRuntime.sense(fae, trait("race:faeloria").sense());
        helper.assertTrue(helper.absolutePos(new BlockPos(5, 2, 5)).equals(found), "The Fae should be pointed at the torchflower: " + found);
        helper.succeed();
    }

    /**
     * A Human senses a surface structure's unopened loot (a village chest) and not an ordinary chest or an unopened
     * dungeon chest (deep loot is not theirs to find).
     */
    @GameTest(maxTicks = 40)
    public void humansSenseSurfaceLoot(GameTestHelper helper) {
        helper.setBlock(new BlockPos(3, 2, 3), Blocks.CHEST);
        helper.setBlock(new BlockPos(4, 2, 2), Blocks.CHEST);
        helper.setBlock(new BlockPos(6, 2, 6), Blocks.CHEST);
        loot(helper, new BlockPos(4, 2, 2), net.minecraft.world.level.storage.loot.BuiltInLootTables.SIMPLE_DUNGEON);
        loot(helper, new BlockPos(6, 2, 6), net.minecraft.world.level.storage.loot.BuiltInLootTables.VILLAGE_WEAPONSMITH);
        ServerPlayer human = player(helper, 2.5, 2, 2.5);
        var found = RaceTraitsRuntime.sense(human, trait("race:aurelia").sense());
        helper.assertTrue(helper.absolutePos(new BlockPos(6, 2, 6)).equals(found), "The Human should sense the village chest only: " + found);
        helper.succeed();
    }

    private static void loot(GameTestHelper helper, BlockPos pos,
                             net.minecraft.resources.ResourceKey<net.minecraft.world.level.storage.loot.LootTable> table) {
        if (helper.getLevel().getBlockEntity(helper.absolutePos(pos))
                instanceof net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity c) {
            c.setLootTable(table);
        }
    }

    /**
     * A Human trades a little cheaper: when a villager starts trading with them, a 10 emerald offer costs 9, a 1 emerald
     * offer still 1; anyone else pays full price, and the discount comes off a wandering trader when trading stops.
     */
    @GameTest(maxTicks = 40)
    public void humansGetBetterTrades(GameTestHelper helper) {
        ServerPlayer human = player(helper, 2.5, 2, 2.5);
        ServerPlayer other = player(helper, 4.5, 2, 4.5);
        RaceTraitsRuntime.assign(human, trait("race:aurelia"));
        RaceTraitsRuntime.assign(other, null);
        var trader = helper.spawn(net.minecraft.world.entity.EntityTypes.WANDERING_TRADER, new BlockPos(3, 2, 3));
        var offers = trader.getOffers();
        offers.clear();
        offers.add(new net.minecraft.world.item.trading.MerchantOffer(
                new net.minecraft.world.item.trading.ItemCost(net.minecraft.world.item.Items.EMERALD, 10),
                new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND), 4, 1, 0.05f));
        offers.add(new net.minecraft.world.item.trading.MerchantOffer(
                new net.minecraft.world.item.trading.ItemCost(net.minecraft.world.item.Items.EMERALD, 1),
                new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STICK), 4, 1, 0.05f));
        trader.setTradingPlayer(other);
        helper.assertTrue(offers.get(0).getCostA().getCount() == 10, "Someone of no race got a discount");
        trader.setTradingPlayer(null);
        trader.setTradingPlayer(human);
        int big = offers.get(0).getCostA().getCount(), small = offers.get(1).getCostA().getCount();
        trader.setTradingPlayer(null);
        RaceTraitsRuntime.undiscount(trader);
        int after = offers.get(0).getCostA().getCount();
        RaceTraitsRuntime.assign(human, null);
        helper.assertTrue(big == 9 && small == 1, "A Human should pay 9 and 1, pays " + big + " and " + small);
        helper.assertTrue(after == 10, "The discount stayed on the wandering trader after trading: " + after);
        helper.succeed();
    }

    /**
     * Small races reach less, at half strength (owner, 2026-11-11, "go halfway, not full nerf"): attack reach is
     * 3 x (1 - strength x (1 - scale)). A 0.7 race hits from 2.55 at 0.5, from 3 at 0 (off) and 2.1 at 1 (full);
     * block reach never changes, and a full size player is back to 3.
     */
    @GameTest(maxTicks = 20)
    public void smallRacesReachLessToHitAtHalfStrength(GameTestHelper helper) {
        var attack = net.minecraft.world.entity.ai.attributes.Attributes.ENTITY_INTERACTION_RANGE;
        var block = net.minecraft.world.entity.ai.attributes.Attributes.BLOCK_INTERACTION_RANGE;
        ServerPlayer small = player(helper, 2.5, 2, 2.5);
        double blocks = small.getAttributeValue(block);
        var trait = new RaceTraits.Trait(null, null, 0, 0, null, 0, null, null, null, null, false, 0.7);
        double before = foundry.mc.RaceTraitsRuntime.reachStrength();
        try {
            for (double[] c : new double[][] {{0.5, 2.55}, {0, 3.0}, {1, 2.1}}) {
                foundry.mc.RaceTraitsRuntime.reachStrengthForTest(c[0]);
                foundry.mc.RaceTraitsRuntime.scale(small, trait);
                double reach = small.getAttributeValue(attack);
                helper.assertTrue(Math.abs(reach - c[1]) < 1e-6, "at strength " + c[0] + " a 0.7 race should hit from " + c[1] + ", hits from " + reach);
                helper.assertTrue(small.getAttributeValue(block) == blocks, "block reach changed with size");
            }
            foundry.mc.RaceTraitsRuntime.reachStrengthForTest(0.5);
            var shel = new RaceTraits.Trait(null, null, 0, 0, null, 0, null, null, null, null, false, 0.85);
            foundry.mc.RaceTraitsRuntime.scale(small, shel);
            helper.assertTrue(Math.abs(small.getAttributeValue(attack) - 2.775) < 1e-6, "a 0.85 race should hit from 2.775");
            foundry.mc.RaceTraitsRuntime.scale(small, null);
            helper.assertTrue(small.getAttributeValue(attack) == 3, "a full size player should hit from 3 again");
        } finally {
            foundry.mc.RaceTraitsRuntime.reachStrengthForTest(before);
        }
        helper.succeed();
    }
}
