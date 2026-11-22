package foundry.gametest;

import foundry.mc.MechanicHost;
import foundry.mc.Trinkets;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.animal.sniffer.Sniffer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * The Merfolk trinkets of 2026-11-20 (tools/gen_race_crafts.py, foundry.mc.Trinkets): the Driftwood Charm floats its
 * holder up in water unless they sneak; the Fih flops when its holder jumps out of water; Oh My Sharks pops a fin over a
 * full chest and counts chests nearby; the Mermaid's Comb sparkles another player (a Shel'dorian too) and wears; the
 * Sniffer's Whistle calls sniffers and halves their wait to dig, never below two minutes. All are Merfolk recipes.
 */
public final class MerfolkTrinketsGameTest {
    private static ItemStack stack(String id) {
        return new ItemStack(RaceCraftsGameTest.item(id));
    }

    private static void field(ServerPlayer p, String name, boolean value) {
        try {
            var f = net.minecraft.world.entity.Entity.class.getDeclaredField(name);
            f.setAccessible(true);
            f.setBoolean(p, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Driftwood: under water and not sneaking, the holder is pushed up; sneaking, they are left to sink. */
    @GameTest(maxTicks = 60)
    public void driftwoodFloatsUnlessYouSneak(GameTestHelper helper) {
        var floater = RaceCraftsGameTest.player(helper, 1.5, 1.5);
        var diver = RaceCraftsGameTest.player(helper, 3.5, 1.5);
        floater.setItemInHand(InteractionHand.OFF_HAND, stack("kingdoms:driftwood_charm"));
        diver.setItemInHand(InteractionHand.OFF_HAND, stack("kingdoms:driftwood_charm"));
        diver.setShiftKeyDown(true);
        helper.onEachTick(() -> {
            for (var p : new ServerPlayer[] {floater, diver}) {
                field(p, "wasTouchingWater", true);
                field(p, "wasEyeInWater", true);
                if (p.getDeltaMovement().y > 0.05) return;
                p.setDeltaMovement(0, -0.05, 0);
            }
        });
        helper.runAfterDelay(25, () -> {
            helper.assertTrue(Trinkets.on(floater, "driftwood"), "the Driftwood Charm is not on");
            helper.assertTrue(floater.getDeltaMovement().y >= 0.09, "the holder did not float up: " + floater.getDeltaMovement());
            helper.assertTrue(diver.getDeltaMovement().y < 0, "a sneaking holder was pushed up: " + diver.getDeltaMovement());
            helper.succeed();
        });
    }

    /** The Fih: going from in the water to out of it, moving up, flops once. */
    @GameTest(maxTicks = 60)
    public void theFihFlopsOutOfWater(GameTestHelper helper) {
        var fish = RaceCraftsGameTest.player(helper, 5.5, 1.5);
        fish.setItemInHand(InteractionHand.OFF_HAND, stack("kingdoms:the_fih"));
        helper.runAfterDelay(22, () -> field(fish, "wasTouchingWater", true));
        helper.runAfterDelay(24, () -> {
            helper.assertTrue(Trinkets.lastFlop(fish.getUUID()) == null, "it flopped while still in the water");
            field(fish, "wasTouchingWater", false);
            // as a real client: the server's own velocity stays at rest, the client reports it is going up
            fish.setDeltaMovement(0, -0.08, 0);
            fish.setKnownMovement(new Vec3(0, 0.4, 0));
        });
        helper.runAfterDelay(27, () -> {
            helper.assertTrue(Trinkets.lastFlop(fish.getUUID()) != null, "no flop on jumping out of the water");
            helper.succeed();
        });
    }

    /** Oh My Sharks: a full chest pops a fin, a half full one does not, and ten chests nearby are counted. */
    @GameTest(maxTicks = 60)
    public void ohMySharksSpotsAFullChest(GameTestHelper helper) {
        var hoarder = RaceCraftsGameTest.player(helper, 1.5, 4.5);
        hoarder.setItemInHand(InteractionHand.OFF_HAND, stack("kingdoms:oh_my_sharks"));
        BlockPos full = new BlockPos(1, 2, 6), half = new BlockPos(3, 2, 6);
        helper.setBlock(full, Blocks.CHEST);
        helper.setBlock(half, Blocks.CHEST);
        var fullBox = (net.minecraft.world.level.block.entity.ChestBlockEntity) helper.getBlockEntity(full, net.minecraft.world.level.block.entity.ChestBlockEntity.class);
        var halfBox = (net.minecraft.world.level.block.entity.ChestBlockEntity) helper.getBlockEntity(half, net.minecraft.world.level.block.entity.ChestBlockEntity.class);
        // full as a player sees it: every slot used, stacks not topped up; the other has one empty slot
        for (int i = 0; i < fullBox.getContainerSize(); i++) fullBox.setItem(i, new ItemStack(Items.COBBLESTONE, 3));
        for (int i = 1; i < halfBox.getContainerSize(); i++) halfBox.setItem(i, new ItemStack(Items.COBBLESTONE, 64));
        for (int i = 0; i < 8; i++) helper.setBlock(new BlockPos(i % 4 + 4, 2, 8 + i / 4 * 2), Blocks.CHEST);
        // a chest whose loot is still to be rolled (a structure chest): never read, so never filled by a passer by
        BlockPos loot = new BlockPos(1, 2, 2);
        helper.setBlock(loot, Blocks.CHEST);
        var lootBox = (net.minecraft.world.level.block.entity.ChestBlockEntity) helper.getBlockEntity(loot, net.minecraft.world.level.block.entity.ChestBlockEntity.class);
        lootBox.setLootTable(net.minecraft.world.level.storage.loot.BuiltInLootTables.SIMPLE_DUNGEON, 1L);
        // live bug (owner, 2026-11-22: "the oh my sharks fin thing doesn't work"): the fin shows on its own, once a
        // second, with no chest opened (it used to pop behind the chest screen)
        helper.runAfterDelay(45, () -> {
            var shown = Trinkets.finsShownTo(hoarder);
            helper.assertTrue(shown.contains(helper.absolutePos(full)), "no fin over a full chest by itself: " + shown);
            helper.assertFalse(shown.contains(helper.absolutePos(half)), "a fin over a chest with an empty slot");
            helper.assertTrue(lootBox.getLootTable() != null, "a passing holder rolled a structure chest's loot");
            helper.assertFalse(shown.contains(helper.absolutePos(loot)), "a fin over a chest whose loot is not rolled yet");
            int near = Trinkets.sharksNear(hoarder);
            helper.assertTrue(near >= 10, "ten chests nearby counted as " + near);
            helper.succeed();
        });
    }

    /** The Mermaid's Comb sparkles another player, a Shel'dorian across the PvE line too, and wears a point a use. */
    @GameTest(maxTicks = 40)
    public void theCombSparklesAFriendAndWears(GameTestHelper helper) {
        var giver = RaceCraftsGameTest.player(helper, 1.5, 7.5);
        var friend = RaceCraftsGameTest.player(helper, 3.5, 7.5);
        var farmer = RaceCraftsGameTest.player(helper, 5.5, 7.5);
        giver.setItemInHand(InteractionHand.MAIN_HAND, stack("kingdoms:mermaids_comb"));
        foundry.mc.RaceTraitsRuntime.assign(farmer, PveGameTest.pveTrait());
        MechanicHost.strike("comb", giver, friend);
        MechanicHost.strike("comb", giver, farmer);
        helper.assertTrue(Trinkets.sparkling(friend), "the friend has no sparkles");
        helper.assertTrue(Trinkets.sparkling(farmer), "a Shel'dorian missed out on a harmless gift");
        helper.assertFalse(Trinkets.sparkling(giver), "the giver sparkled themselves");
        helper.assertValueEqual(giver.getMainHandItem().getDamageValue(), 2, "two uses did not wear the comb two points");
        foundry.mc.RaceTraitsRuntime.assign(farmer, null);
        helper.succeed();
    }

    /** The whistle: a sniffer a few blocks off walks to the player, and its 8 minute wait to dig is halved to 4. */
    @GameTest(maxTicks = 40)
    public void theWhistleCallsSniffers(GameTestHelper helper) {
        var farmer = RaceCraftsGameTest.player(helper, 1.5, 1.5);
        farmer.setItemInHand(InteractionHand.MAIN_HAND, stack("kingdoms:sniffers_whistle"));
        // close by and a moment later, so the sniffer is in an entity section the search can see (CLAUDE.md)
        Sniffer sniffer = (Sniffer) helper.spawn(EntityTypes.SNIFFER, new Vec3(4.5, 2, 1.5));
        helper.runAfterDelay(2, () -> whistled(helper, farmer, sniffer));
    }

    private static void whistled(GameTestHelper helper, net.minecraft.server.level.ServerPlayer farmer, Sniffer sniffer) {
        sniffer.getBrain().setMemoryWithExpiry(MemoryModuleType.SNIFF_COOLDOWN, net.minecraft.util.Unit.INSTANCE, 9600L);
        RaceCraftsGameTest.item("kingdoms:sniffers_whistle").use(helper.getLevel(), farmer, InteractionHand.MAIN_HAND);
        var target = sniffer.getBrain().getMemory(MemoryModuleType.WALK_TARGET);
        helper.assertTrue(target.isPresent(), "the sniffer was not called");
        long left = sniffer.getBrain().getTimeUntilExpiry(MemoryModuleType.SNIFF_COOLDOWN);
        helper.assertTrue(left <= 4800 && left >= 2400, "its wait to dig is " + left + ", want halved to 4800");
        helper.assertValueEqual(farmer.getMainHandItem().getDamageValue(), 1, "the whistle did not wear");
        for (String key : new String[] {"driftwood_charm", "mermaids_comb", "the_fih", "sniffers_whistle", "oh_my_sharks"}) {
            helper.assertValueEqual(foundry.mc.RecipeUnlocks.nodeFor(Identifier.parse("kingdoms:" + key)), "race:azurius",
                    key + " is not a Merfolk recipe");
        }
        helper.succeed();
    }

    /**
     * Review L3 (2026-11-21): a sniffer on another kingdom's land stays put and keeps its wait; on the whistler's own
     * kingdom's land, or on wild land, it comes. Charter's land map and kingdoms are stood in for here.
     */
    @GameTest(maxTicks = 40)
    public void theWhistleLeavesAnotherKingdomsSniffer(GameTestHelper helper) {
        var farmer = RaceCraftsGameTest.player(helper, 1.5, 4.5);
        farmer.setItemInHand(InteractionHand.MAIN_HAND, stack("kingdoms:sniffers_whistle"));
        Sniffer sniffer = (Sniffer) helper.spawn(EntityTypes.SNIFFER, new Vec3(4.5, 2, 4.5));
        // no wandering of its own, so only a whistle can give it somewhere to walk
        sniffer.setNoAi(true);
        var land = Trinkets.landOf;
        var kingdom = MechanicHost.kingdomOf;
        helper.runAfterDelay(2, () -> {
            try {
                Trinkets.landOf = (dim, pos) -> java.util.Optional.of("Faeloria");
                MechanicHost.kingdomOf = p -> java.util.Optional.of("Azurius");
                // asked directly: another test's whistle, within 32 blocks, could call this sniffer too
                helper.assertFalse(Trinkets.mayCall(farmer, sniffer), "a sniffer on another kingdom's land may be called");
                MechanicHost.kingdomOf = p -> java.util.Optional.empty();
                helper.assertFalse(Trinkets.mayCall(farmer, sniffer), "a whistler in no kingdom may call a sniffer off held land");
                MechanicHost.kingdomOf = p -> java.util.Optional.of("Faeloria");
                helper.assertTrue(Trinkets.mayCall(farmer, sniffer), "a sniffer on the whistler's own kingdom's land may not be called");
                Trinkets.landOf = (dim, pos) -> java.util.Optional.empty();
                MechanicHost.kingdomOf = p -> java.util.Optional.of("Azurius");
                helper.assertTrue(Trinkets.mayCall(farmer, sniffer), "a sniffer on wild land may not be called");
            } finally {
                Trinkets.landOf = land;
                MechanicHost.kingdomOf = kingdom;
            }
            helper.succeed();
        });
    }

    /**
     * The fish slap (owner, 2026-11-22: "Fish slap, also turns the target 180 degrees (with a 5 second cooldown)"): a
     * blow with The Fih spins a mob round; a second blow inside 5 seconds does not; a player is spun round too.
     */
    @GameTest(maxTicks = 60)
    public void theFihSlapSpinsThemRound(GameTestHelper helper) {
        var slapper = RaceCraftsGameTest.player(helper, 1.5, 10.5);
        slapper.setItemInHand(InteractionHand.MAIN_HAND, stack("kingdoms:the_fih"));
        var husk = (net.minecraft.world.entity.Mob) helper.spawn(EntityTypes.HUSK, new Vec3(1.5, 2, 12.5));
        husk.setNoAi(true);
        var victim = RaceCraftsGameTest.player(helper, 5.5, 10.5);
        helper.runAfterDelay(5, () -> {
            husk.setYRot(0f);
            husk.setYHeadRot(0f);
            RaceArmsGameTest.ready(slapper);
            slapper.attack(husk);
            helper.assertTrue(Math.abs(net.minecraft.util.Mth.wrapDegrees(husk.getYRot() - 180f)) < 1f,
                    "the slapped mob was not spun round: " + husk.getYRot());
            float after = husk.getYRot();
            husk.damageCooldownTime = 0;
            RaceArmsGameTest.ready(slapper);
            slapper.attack(husk);
            helper.assertTrue(husk.getYRot() == after, "a second slap inside 5 seconds spun it again");
            helper.assertFalse(husk.hasEffect(net.minecraft.world.effect.MobEffects.NAUSEA), "a plain Fih made it seasick");
            victim.setYRot(30f);
            Trinkets.fishSlap(slapper, victim);
            helper.assertTrue(Math.abs(net.minecraft.util.Mth.wrapDegrees(victim.getYRot() - 210f)) < 1f,
                    "the slapped player was not spun round: " + victim.getYRot());
            helper.succeed();
        });
    }

    /**
     * Seasick (owner, 2026-11-22: "build both, merfolk craft it"): a Merfolk book the Fih takes at an anvil; its fish
     * slap leaves the one struck with 4 seconds of nausea. The book is a Merfolk recipe.
     */
    @GameTest(maxTicks = 40)
    public void aSeasickFihSlapLeavesThemDizzy(GameTestHelper helper) {
        var fih = RaceArmsGameTest.anvil(helper, stack("kingdoms:the_fih"), Trinkets.SEASICK, 1);
        helper.assertFalse(fih.isEmpty(), "the Fih did not take Seasick at an anvil");
        var slapper = RaceCraftsGameTest.player(helper, 1.5, 10.5);
        slapper.setItemInHand(InteractionHand.MAIN_HAND, fih);
        var husk = (net.minecraft.world.entity.Mob) helper.spawn(EntityTypes.HUSK, new Vec3(1.5, 2, 12.5));
        husk.setNoAi(true);
        helper.assertValueEqual(foundry.mc.RecipeUnlocks.nodeFor(Identifier.parse("kingdoms:seasick_book")), "race:azurius",
                "the Seasick book is not a Merfolk recipe");
        helper.runAfterDelay(5, () -> {
            RaceArmsGameTest.ready(slapper);
            slapper.attack(husk);
            var sick = husk.getEffect(net.minecraft.world.effect.MobEffects.NAUSEA);
            helper.assertTrue(sick != null && sick.getDuration() <= Trinkets.SEASICK_TICKS && sick.getDuration() > 60,
                    "the slapped mob is not seasick for 4 seconds: " + sick);
            helper.succeed();
        });
    }
}
