package foundry.gametest;

import foundry.mc.Hunting;
import foundry.mc.RaceTraitsRuntime;
import foundry.mc.Venoms;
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
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The Drakari (owner, 2026-11-27): Natural Shears, Wild Hunter, Venom-Hardened, Treetop Leap, Predator's Instinct, the
 * crest, and the Venomfang Claws' coat and strike, each against a control that must not get the same.
 */
public final class DrakariGameTest {
    private static final int SCANNED = 25;

    @SuppressWarnings("removal")
    private static ServerPlayer player(GameTestHelper helper, double x, double y, double z, boolean drakari) {
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        var at = helper.absoluteVec(new Vec3(x, y, z));
        p.snapTo(at.x, at.y, at.z, 0f, 0f);
        if (drakari) {
            RaceTraitsRuntime.assignNode(p, "race:drakari");
            TestPerms.grant(p, "race:drakari");
        }
        return p;
    }

    private static Item item(String id) {
        return BuiltInRegistries.ITEM.getValue(Identifier.parse(id));
    }

    private static int dropped(GameTestHelper helper, BlockPos pos, Item what) {
        var box = new AABB(helper.absolutePos(pos)).inflate(1.5);
        int n = 0;
        for (ItemEntity e : helper.getLevel().getEntitiesOfClass(ItemEntity.class, box)) {
            if (!e.getItem().is(what)) continue;
            n += e.getItem().getCount();
            e.discard();
        }
        return n;
    }

    /** A cobweb and leaves broken by a Drakari with an empty hand drop themselves; by anyone else, string and nothing. */
    @GameTest(maxTicks = 20)
    public void naturalShearsDropTheBlockItself(GameTestHelper helper) {
        ServerPlayer drakari = player(helper, 1.5, 1, 1.5, true);
        ServerPlayer control = player(helper, 5.5, 1, 1.5, false);
        BlockPos web = new BlockPos(1, 1, 3);
        BlockPos webControl = new BlockPos(5, 1, 3);
        BlockPos leaves = new BlockPos(1, 1, 7);
        helper.setBlock(web, Blocks.COBWEB);
        helper.setBlock(webControl, Blocks.COBWEB);
        helper.setBlock(leaves, Blocks.OAK_LEAVES);
        var tool = Hunting.shears(helper.getLevel(), drakari, helper.absolutePos(web), Blocks.COBWEB.defaultBlockState(), null, ItemStack.EMPTY);
        helper.assertTrue(tool.is(Items.SHEARS), "A Drakari's empty hand is not shears on a cobweb: " + tool + " trait " + RaceTraitsRuntime.of(drakari.getUUID()).hunter());
        boolean broke = drakari.gameMode.destroyBlock(helper.absolutePos(web));
        helper.assertTrue(broke, "The cobweb did not break");
        control.gameMode.destroyBlock(helper.absolutePos(webControl));
        drakari.gameMode.destroyBlock(helper.absolutePos(leaves));
        helper.assertTrue(dropped(helper, web, Items.COBWEB) == 1, "A Drakari's cobweb did not drop itself");
        helper.assertTrue(dropped(helper, webControl, Items.COBWEB) == 0, "The control's cobweb dropped itself, so this proves nothing");
        helper.assertTrue(dropped(helper, leaves, Items.OAK_LEAVES) == 1, "A Drakari's leaves did not drop themselves");
        // a block shears do nothing for is left alone
        helper.assertTrue(Hunting.shears(helper.getLevel(), drakari, helper.absolutePos(web), Blocks.STONE.defaultBlockState(), null,
                ItemStack.EMPTY).isEmpty(), "Stone was broken with shears");
        helper.succeed();
    }

    /** One more meat from a wild cow when the roll comes up; never from a bred one, nor for anyone else. */
    @GameTest(maxTicks = 20)
    public void wildHunterTakesMoreMeatFromWildAnimals(GameTestHelper helper) {
        var level = helper.getLevel();
        ServerPlayer drakari = player(helper, 1.5, 1, 1.5, true);
        ServerPlayer control = player(helper, 6.5, 1, 1.5, false);
        Cow wild = helper.spawnWithNoFreeWill(EntityTypes.COW, new Vec3(2.5, 1, 4.5));
        Cow bred = helper.spawnWithNoFreeWill(EntityTypes.COW, new Vec3(5.5, 1, 4.5));
        bred.addTag(Hunting.BRED);
        helper.assertTrue(Hunting.wildMeat(level, drakari, wild, 0.1), "A lucky roll on a wild cow gave no meat");
        helper.assertFalse(Hunting.wildMeat(level, drakari, wild, 0.5), "An unlucky roll gave meat");
        helper.assertFalse(Hunting.wildMeat(level, drakari, bred, 0.0), "A bred cow gave extra meat");
        helper.assertFalse(Hunting.wildMeat(level, control, wild, 0.0), "Someone else got the extra meat");
        helper.assertTrue(dropped(helper, new BlockPos(2, 1, 4), Items.BEEF) == 1, "The meat is not on the ground");
        wild.discard();
        bred.discard();
        helper.succeed();
    }

    /** Poison on a Drakari lasts half as long; other effects, and poison on anyone else, as given. */
    @GameTest(maxTicks = 20)
    public void venomHardenedHalvesPoison(GameTestHelper helper) {
        ServerPlayer drakari = player(helper, 1.5, 1, 1.5, true);
        ServerPlayer control = player(helper, 4.5, 1, 1.5, false);
        drakari.addEffect(new MobEffectInstance(MobEffects.POISON, 100));
        control.addEffect(new MobEffectInstance(MobEffects.POISON, 100));
        drakari.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 100));
        helper.assertTrue(drakari.getEffect(MobEffects.POISON).getDuration() == 50, "Poison on a Drakari: " + drakari.getEffect(MobEffects.POISON).getDuration());
        helper.assertTrue(control.getEffect(MobEffects.POISON).getDuration() == 100, "Poison on the control was cut");
        helper.assertTrue(drakari.getEffect(MobEffects.SLOWNESS).getDuration() == 100, "Slowness on a Drakari was cut");
        helper.succeed();
    }

    /** Treetop Leap: more jump on leaves or logs, none on stone. */
    @GameTest(maxTicks = 20)
    public void treetopLeapOnLeavesAndLogs(GameTestHelper helper) {
        helper.setBlock(new BlockPos(1, 1, 1), Blocks.OAK_LEAVES);
        helper.setBlock(new BlockPos(3, 1, 1), Blocks.OAK_LOG);
        helper.setBlock(new BlockPos(5, 1, 1), Blocks.STONE);
        ServerPlayer leaves = player(helper, 1.5, 2, 1.5, true);
        ServerPlayer log = player(helper, 3.5, 2, 1.5, true);
        ServerPlayer stone = player(helper, 5.5, 2, 1.5, true);
        var trait = RaceTraitsRuntime.traits().of("race:drakari");
        for (ServerPlayer p : new ServerPlayer[] {leaves, log, stone}) Hunting.leap(p, trait);
        double base = stone.getAttributeValue(Attributes.JUMP_STRENGTH);
        helper.assertTrue(Math.abs(leaves.getAttributeValue(Attributes.JUMP_STRENGTH) - base - 0.17) < 1e-6
                && Math.abs(log.getAttributeValue(Attributes.JUMP_STRENGTH) - base - 0.17) < 1e-6,
                "No leap on leaves or logs: " + leaves.getAttributeValue(Attributes.JUMP_STRENGTH) + " vs " + base);
        helper.succeed();
    }

    /** Predator's Instinct: what a Drakari hurts is marked, the nearest pointed at, three at most; nobody else marks. */
    @GameTest(maxTicks = 20)
    public void predatorsInstinctMarksTheLastThreeHurt(GameTestHelper helper) {
        var level = helper.getLevel();
        ServerPlayer drakari = player(helper, 1.5, 1, 1.5, true);
        ServerPlayer control = player(helper, 6.5, 1, 1.5, false);
        Cow[] cows = new Cow[4];
        for (int i = 0; i < 4; i++) cows[i] = helper.spawnWithNoFreeWill(EntityTypes.COW, new Vec3(1.5 + i * 1.5, 1, 6.5));
        cows[0].hurtServer(level, level.damageSources().playerAttack(drakari), 1f);
        helper.assertTrue(Hunting.marks(drakari.getUUID()) == 1, "A hurt cow was not marked");
        cows[0].hurtServer(level, level.damageSources().playerAttack(control), 1f);
        helper.assertTrue(Hunting.marks(control.getUUID()) == 0, "The control marked prey");
        for (int i = 1; i < 4; i++) cows[i].hurtServer(level, level.damageSources().playerAttack(drakari), 1f);
        helper.assertTrue(Hunting.marks(drakari.getUUID()) == 3, "Marks should stop at three: " + Hunting.marks(drakari.getUUID()));
        var found = Hunting.point(drakari, RaceTraitsRuntime.traits().of("race:drakari").hunter().prey());
        helper.assertTrue(found != null && found != cows[0], "The sense pointed at the oldest mark or nothing: " + found);
        for (Cow c : cows) c.discard();
        helper.succeed();
    }

    /** The race wears its crest. */
    @GameTest(maxTicks = 40)
    public void aDrakariWearsTheCrest(GameTestHelper helper) {
        ServerPlayer drakari = player(helper, 1.5, 1, 1.5, true);
        helper.runAfterDelay(SCANNED, () -> {
            var head = foundry.mc.WornDisplays.headItemFor(drakari.getUUID());
            helper.assertTrue(head != null && head.is(item("kingdoms:drakari_crest")), "The crest is not on the head: " + head);
            helper.succeed();
        });
    }

    /**
     * The claws: a right click spends the off hand vial and coats them; a coated hit poisons and spends the coat; a
     * recoat with another venom is on the shared 18 s recharge; an uncoated hit does nothing more.
     */
    @GameTest(maxTicks = 120)
    public void theClawsCoatStrikeAndShareARecharge(GameTestHelper helper) {
        ServerPlayer drakari = player(helper, 1.5, 1, 1.5, true);
        drakari.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item("kingdoms:drakari_claws_1")));
        drakari.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(item("kingdoms:viper_venom"), 2));
        drakari.getInventory().add(new ItemStack(item("kingdoms:crippling_venom")));
        Cow cow = helper.spawnWithNoFreeWill(EntityTypes.COW, new Vec3(1.5, 1, 3.0));
        Cow plain = helper.spawnWithNoFreeWill(EntityTypes.COW, new Vec3(4.5, 1, 3.0));
        helper.runAfterDelay(SCANNED, () -> {
            drakari.attack(plain);
            helper.assertFalse(plain.hasEffect(MobEffects.POISON), "An uncoated hit poisoned");
            drakari.getMainHandItem().getItem().use(helper.getLevel(), drakari, InteractionHand.MAIN_HAND);
            helper.assertTrue(drakari.getOffhandItem().getCount() == 1, "No vial was spent: " + drakari.getOffhandItem().getCount());
            helper.assertTrue(Venoms.coating(drakari, "kingdoms:drakari_claws_1") != null, "The claws are not coated");
            helper.runAfterDelay(25, () -> {
                drakari.attack(cow);
                helper.assertTrue(cow.hasEffect(MobEffects.POISON), "A coated hit did not poison");
                helper.assertTrue(Venoms.coating(drakari, "kingdoms:drakari_claws_1") == null, "The hit did not spend the coat");
                // the off hand vial goes first; take it away so the bag's crippling vial is used
                drakari.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
                helper.runAfterDelay(25, () -> {
                    drakari.getMainHandItem().getItem().use(helper.getLevel(), drakari, InteractionHand.MAIN_HAND);
                    helper.assertTrue(Venoms.coating(drakari, "kingdoms:drakari_claws_1") != null
                            && Venoms.coating(drakari, "kingdoms:drakari_claws_1").flag().equals("crippling"), "The bag's vial did not coat");
                    plain.removeAllEffects();
                    drakari.attack(plain);
                    helper.assertFalse(plain.hasEffect(MobEffects.SLOWNESS), "A second venom struck inside the shared recharge");
                    cow.discard();
                    plain.discard();
                    helper.succeed();
                });
            });
        });
    }
    /** How fast a player's own game breaks this block: speed over hardness, over 30 or 100 as the vanilla rule says. */
    private static double clientRate(ServerPlayer p, GameTestHelper helper, BlockPos pos) {
        var state = helper.getLevel().getBlockState(helper.absolutePos(pos));
        var tool = p.getMainHandItem();
        boolean harvests = !state.requiresCorrectToolForDrops() || tool.isCorrectToolForDrops(state);
        return p.getDestroySpeed(state) / state.getDestroySpeed(helper.getLevel(), helper.absolutePos(pos)) / (harvests ? 30.0 : 100.0);
    }

    /**
     * Owner, 2026-11-28: "slightly slower than vanilla shears minimum". A bare handed Drakari aiming at oak leaves or a
     * cobweb breaks it at least 0.85 of plain shears' speed (and not faster), as their own game times it; a sword that is
     * already faster on the cobweb gets nothing; anyone else gets nothing; aiming at stone takes it off.
     */
    @GameTest(maxTicks = 20)
    public void naturalShearsBreakNearlyAsFastAsShears(GameTestHelper helper) {
        ServerPlayer drakari = player(helper, 1.5, 1, 1.5, true);
        ServerPlayer control = player(helper, 5.5, 1, 1.5, false);
        ServerPlayer shearer = player(helper, 3.5, 1, 1.5, false);
        shearer.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.SHEARS));
        BlockPos leaves = new BlockPos(1, 1, 3);
        BlockPos web = new BlockPos(3, 1, 3);
        BlockPos stone = new BlockPos(5, 1, 3);
        helper.setBlock(leaves, Blocks.OAK_LEAVES);
        helper.setBlock(web, Blocks.COBWEB);
        helper.setBlock(stone, Blocks.STONE);
        for (BlockPos pos : new BlockPos[] {leaves, web}) {
            double plain = clientRate(drakari, helper, pos);
            helper.assertTrue(Hunting.shearSpeed(drakari, helper.absolutePos(pos)) > 0, "no shear speed at " + pos);
            double shears = clientRate(shearer, helper, pos);
            double now = clientRate(drakari, helper, pos);
            helper.assertTrue(now >= Hunting.SHEAR_SPEED_SHARE * shears - 1e-6 && now < shears,
                    "at " + pos + " a Drakari breaks at " + now + " against shears " + shears + " (bare " + plain + ")");
            helper.assertTrue(Hunting.shearSpeed(control, helper.absolutePos(pos)) == 0
                    && control.getAttributeValue(Attributes.BLOCK_BREAK_SPEED) == 1, "someone else got shear speed at " + pos);
        }
        Hunting.shearSpeed(drakari, helper.absolutePos(stone));
        helper.assertValueEqual(drakari.getAttributeValue(Attributes.BLOCK_BREAK_SPEED), 1.0, "break speed after aiming at stone");
        drakari.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_SWORD));
        helper.assertTrue(Hunting.shearSpeed(drakari, helper.absolutePos(web)) == 0, "a sword already fast on a cobweb was sped up");
        Hunting.shearSpeed(drakari, null);
        helper.succeed();
    }
    /**
     * Review, 28 Nov: the shear speed is set from the aim, so it must not carry to another block. With the cobweb's
     * bonus on and a diamond pickaxe in hand (about 42 times on a cobweb), a first hit on stone does not break it and
     * an early finish on stone is turned back; the bonus still counts on another cobweb and on leaves.
     */
    @GameTest(maxTicks = 20)
    public void shearSpeedNeverCarriesToAnotherBlock(GameTestHelper helper) {
        var level = helper.getLevel();
        ServerPlayer drakari = player(helper, 2.5, 1, 1.5, true);
        drakari.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_PICKAXE));
        drakari.setOnGround(true);  // the sums below are for a player standing on the ground
        BlockPos web = new BlockPos(1, 1, 3);
        BlockPos web2 = new BlockPos(2, 1, 3);
        BlockPos stone = new BlockPos(3, 1, 3);
        BlockPos stone2 = new BlockPos(4, 1, 3);
        helper.setBlock(web, Blocks.COBWEB);
        helper.setBlock(web2, Blocks.COBWEB);
        helper.setBlock(stone, Blocks.STONE);
        helper.setBlock(stone2, Blocks.STONE);
        double boost = Hunting.shearSpeed(drakari, helper.absolutePos(web));
        helper.assertTrue(boost > 30, "the pickaxe on a cobweb should be sped up a lot: " + boost);
        // the server's progress per tick: full on a cobweb, the plain pickaxe's on stone
        var stoneState = Blocks.STONE.defaultBlockState();
        float onStone = stoneState.getDestroyProgress(drakari, level, helper.absolutePos(stone));
        float plainOnStone = 8f / 1.5f / 30f;
        helper.assertTrue(Math.abs(onStone - plainOnStone) < 1e-4, "stone progress with the cobweb bonus on is " + onStone
                + ", not the plain pickaxe's " + plainOnStone);
        float onWeb = Blocks.COBWEB.defaultBlockState().getDestroyProgress(drakari, level, helper.absolutePos(web2));
        helper.assertTrue(onWeb > 0.08, "another cobweb lost the bonus: " + onWeb);
        // a first hit on stone does not break it
        drakari.gameMode.handleBlockBreakAction(helper.absolutePos(stone),
                net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, net.minecraft.core.Direction.UP,
                level.getMaxY(), 1);
        helper.assertBlockPresent(Blocks.STONE, stone);
        // finishing it at once is turned back
        drakari.gameMode.handleBlockBreakAction(helper.absolutePos(stone),
                net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, net.minecraft.core.Direction.UP,
                level.getMaxY(), 2);
        helper.assertBlockPresent(Blocks.STONE, stone);
        // and a finish on a second stone the first hit was never on
        drakari.gameMode.handleBlockBreakAction(helper.absolutePos(stone2),
                net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, net.minecraft.core.Direction.UP,
                level.getMaxY(), 3);
        helper.assertBlockPresent(Blocks.STONE, stone2);
        // bare handed on leaves the bonus still counts, at the 0.85 rate: an instant break on the first hit
        drakari.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        BlockPos leaves = new BlockPos(1, 1, 5);
        helper.setBlock(leaves, Blocks.OAK_LEAVES);
        Hunting.shearSpeed(drakari, helper.absolutePos(leaves));
        float onLeaves = level.getBlockState(helper.absolutePos(leaves)).getDestroyProgress(drakari, level, helper.absolutePos(leaves));
        helper.assertTrue(onLeaves >= Hunting.SHEAR_SPEED_SHARE * 15f / 0.2f / 30f - 1e-3, "leaves lost the bonus: " + onLeaves);
        drakari.gameMode.handleBlockBreakAction(helper.absolutePos(leaves),
                net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, net.minecraft.core.Direction.UP,
                level.getMaxY(), 4);
        helper.assertBlockNotPresent(Blocks.OAK_LEAVES, leaves);
        Hunting.shearSpeed(drakari, null);
        helper.succeed();
    }
}
