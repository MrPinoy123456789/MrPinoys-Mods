package foundry.gametest;

import foundry.core.mechanics.Step;
import foundry.mc.Bolts;
import foundry.mc.MechanicHost;
import foundry.mc.Swings;
import java.util.Map;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * The Fairies' Everdelle Wand (two ability plan, owner 2026-11-14): a sparkle bolt on the left click that lands on a later
 * tick, sets Fairy Fire and slows, Healing Light on any right click, the swing detection, and the old demo:fairy_wand turning into it in a
 * player's inventory.
 */
public final class WandGameTest {
    /** Looked up on use: the class loads during test discovery, and a missing id would quietly resolve to air. */
    private static Item wand() {
        return BuiltInRegistries.ITEM.getValue(Identifier.parse("kingdoms:everdelle_wand_1"));
    }
    private static long now(ServerPlayer p) {
        return p.level().getServer().getTickCount();
    }

    @SuppressWarnings("removal")
    private static ServerPlayer holder(GameTestHelper helper, double x, double z) {
        var player = helper.makeMockServerPlayerInLevel();
        var at = helper.absoluteVec(new net.minecraft.world.phys.Vec3(x, 2, z));
        player.snapTo(at.x, at.y, at.z, 0f, 0f);
        TestPerms.grant(player, "race:everdelle");
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(wand()));
        return player;
    }

    private static void leftClick(ServerPlayer player) {
        player.swing(InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, false);
        Swings.observe(player, now(player));
    }

    @GameTest
    public void theWandIsRegisteredWithItsThreeMechanics(GameTestHelper helper) {
        helper.assertTrue(BuiltInRegistries.ITEM.containsKey(Identifier.parse("kingdoms:everdelle_wand_1")), "the wand is registered");
        helper.assertValueEqual(foundry.mc.FoundryMod.loaded().items().get(foundry.core.Ident.parse("kingdoms:everdelle_wand_1")).mechanics().size(), 3, "mechanics");
        helper.succeed();
    }

    /** A wand from before the move (demo:fairy_wand_2) becomes the Everdelle Wand II the moment a player carries it. */
    @GameTest
    public void anOldFairyWandBecomesTheEverdelleWand(GameTestHelper helper) {
        var player = holder(helper, 1.5, 1.5);
        var old = new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse("demo:fairy_wand_2")));
        player.getInventory().setItem(5, old);
        old.getItem().inventoryTick(old, helper.getLevel(), player, null);
        var now = player.getInventory().getItem(5);
        helper.assertTrue(now.is(BuiltInRegistries.ITEM.getValue(Identifier.parse("kingdoms:everdelle_wand_2"))),
                "The old wand did not become the Everdelle Wand II: " + now);
        helper.succeed();
    }

    @GameTest
    public void aLeftClickLaunchesOneSparkleBoltAndHoldingDoesNotRepeat(GameTestHelper helper) {
        var player = holder(helper, 1.5, 1.5);
        leftClick(player);
        helper.assertValueEqual(Bolts.liveFor(player.getUUID()), 1, "a left click launches a bolt");
        Swings.observe(player, now(player));
        Swings.observe(player, now(player) + 1);
        helper.assertValueEqual(Bolts.liveFor(player.getUUID()), 1, "the same swing does not launch again");
        helper.succeed();
    }

    @GameTest
    public void aRightClickHealsAndItsArmSwingIsNotALeftClick(GameTestHelper helper) {
        var player = holder(helper, 1.5, 1.5);
        wand().use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
        helper.assertTrue(player.hasEffect(MobEffects.REGENERATION), "a right click is Healing Light");
        player.swing(InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, false);
        Swings.observe(player, now(player));
        helper.assertValueEqual(Bolts.liveFor(player.getUUID()), 0, "the swing that follows a right click launches no sparkle bolt");
        helper.succeed();
    }

    @GameTest
    public void aSwingRightAfterHittingAnEntityOrStartingToMineIsNotALeftClick(GameTestHelper helper) {
        var player = holder(helper, 1.5, 1.5);
        Swings.suppress(player);
        leftClick(player);
        helper.assertValueEqual(Bolts.liveFor(player.getUUID()), 0, "a suppressed swing launches nothing");
        helper.succeed();
    }

    @GameTest
    public void sneakingRightClickHealsInsteadOfLaunchingAndOnlyNearbyPlayersGetIt(GameTestHelper helper) {
        var caster = holder(helper, 1.5, 1.5);
        var near = holder(helper, 3.5, 1.5);
        var far = holder(helper, 1.5, 30.5);
        caster.setShiftKeyDown(true);
        wand().use(helper.getLevel(), caster, InteractionHand.MAIN_HAND);
        helper.assertTrue(caster.hasEffect(MobEffects.REGENERATION), "the caster is healed");
        helper.assertTrue(near.hasEffect(MobEffects.REGENERATION), "a player within five blocks is healed");
        helper.assertTrue(!far.hasEffect(MobEffects.REGENERATION), "a player far away is not");
        helper.assertValueEqual(Bolts.liveFor(caster.getUUID()), 0, "the heal launches no bolt");
        helper.succeed();
    }

    @GameTest
    public void aPlainRightClickHealsToo(GameTestHelper helper) {
        var caster = holder(helper, 1.5, 1.5);
        wand().use(helper.getLevel(), caster, InteractionHand.MAIN_HAND);
        helper.assertTrue(caster.hasEffect(MobEffects.REGENERATION), "Healing Light needs no sneak since 2026-11-14");
        helper.succeed();
    }

    @GameTest
    public void aSparkleBoltDamagesWhatItHitsAndNeverTheCaster(GameTestHelper helper) {
        var player = holder(helper, 1.5, 1.5);
        LivingEntity zombie = helper.spawn(EntityTypes.ZOMBIE, 1, 2, 5);
        ((net.minecraft.world.entity.Mob) zombie).setNoAi(true);
        float before = zombie.getHealth();
        float mine = player.getHealth();
        leftClick(player);
        helper.runAfterDelay(12, () -> {
            helper.assertTrue(zombie.getHealth() < before, "the zombie took damage from the bolt");
            helper.assertTrue(player.getHealth() == mine, "the caster was not hurt");
            helper.assertValueEqual(Bolts.liveFor(player.getUUID()), 0, "the bolt is gone after landing");
            helper.succeed();
        });
    }

    @GameTest
    public void aSparkleBoltSlowsWhatItHitsAndSetsFairyFire(GameTestHelper helper) {
        var player = holder(helper, 1.5, 1.5);
        LivingEntity zombie = helper.spawn(EntityTypes.HUSK, 1, 2, 4);
        ((net.minecraft.world.entity.Mob) zombie).setNoAi(true);
        leftClick(player);
        helper.runAfterDelay(12, () -> {
            var slow = zombie.getEffect(MobEffects.SLOWNESS);
            helper.assertTrue(slow != null && slow.getAmplifier() == 0, "Slowness I on what the bolt hit (owner, 2026-11-14)");
            helper.assertTrue(foundry.mc.FairyFire.on(zombie), "and Fairy Fire (owner, 2026-11-17: \"Everdelle needs to keep it's faerie fire\")");
            helper.assertTrue(!player.hasEffect(MobEffects.SLOWNESS), "the caster is untouched");
            helper.succeed();
        });
    }

    @GameTest
    public void permissionFiltersRequireAndExcludeByNode(GameTestHelper helper) {
        var player = holder(helper, 1.5, 1.5);
        var node = Identifier.parse("test:allowed");
        var before = MechanicHost.permissionCheck;
        try {
            MechanicHost.permissionCheck = (entity, id) -> entity == player && id.equals(node);
            var require = new Step("apply_effect", Map.of("require_permission", "test:allowed"));
            var exclude = new Step("apply_effect", Map.of("exclude_permission", "test:allowed"));
            var none = new Step("apply_effect", Map.of());
            helper.assertTrue(MechanicHost.passesFilters(require, player), "require passes a holder");
            helper.assertTrue(!MechanicHost.passesFilters(exclude, player), "exclude refuses a holder");
            var other = helper.spawn(EntityTypes.ZOMBIE, 3, 2, 3);
            helper.assertTrue(!MechanicHost.passesFilters(require, other), "require refuses everyone else");
            helper.assertTrue(MechanicHost.passesFilters(exclude, other), "exclude lets everyone else through");
            helper.assertTrue(MechanicHost.passesFilters(none, other), "no filter passes everyone");
        } finally {
            MechanicHost.permissionCheck = before;
        }
        helper.succeed();
    }
}
