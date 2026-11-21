package foundry.gametest;

import foundry.core.Floodgate;
import foundry.mc.Charging;
import foundry.mc.UseGuard;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * A right click meant for a chest, a door or a villager opens, swings or talks to it, and the weapon's on_use power does
 * not fire, for a Java player and for a Bedrock (Floodgate) player. Aimed at air, stone or a mob, the power still fires.
 * The test weapon is demo:crystal_sword, whose on_use gives Speed; a Faeloria staff stands in for a charged power.
 *
 * <p>Clicks go through the server's real handlers (ServerPlayerGameMode.useItemOn, Player.interactOn, then
 * ServerPlayerGameMode.useItem), in the order a Java client sends them. A Bedrock tap is the block click alone (Geyser),
 * with the same stray use after it that a Bedrock client may send.
 */
public final class UseGuardGameTest {
    private static final String SWORD = "demo:crystal_sword";
    private static final String STAFF = "kingdoms:faeloria_staff_1";

    /** Where the test's stand-in for a Fortune machine is: a gold block only a UseBlockCallback opens. */
    private static volatile BlockPos machine;

    static {
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            BlockPos at = machine;
            if (level.isClientSide() || at == null || !hit.getBlockPos().equals(at)) return InteractionResult.PASS;
            return InteractionResult.SUCCESS;
        });
    }

    private static Item item(String id) {
        return BuiltInRegistries.ITEM.getValue(Identifier.parse(id));
    }

    @SuppressWarnings("removal")
    private static ServerPlayer player(GameTestHelper helper, boolean bedrock, String id) {
        Vec3 at = helper.absoluteVec(new Vec3(1.5, 1, 0.5));
        // the case before stood on this spot: a pick from inside another player finds that player, as vanilla's does,
        // so earlier players step well aside first
        for (ServerPlayer earlier : helper.getLevel().players()) {
            if (earlier.position().distanceTo(at) < 4) earlier.snapTo(earlier.getX(), earlier.getY() + 40, earlier.getZ(), 0f, 0f);
        }
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.snapTo(at.x, at.y, at.z, 0f, 0f);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item(id)));
        Floodgate.treatAsBedrock(player.getUUID(), bedrock);
        return player;
    }

    private static void done(ServerPlayer... players) {
        for (ServerPlayer p : players) {
            Floodgate.treatAsBedrock(p.getUUID(), false);
            p.closeContainer();
        }
    }

    private static boolean fired(ServerPlayer player) {
        return player.hasEffect(MobEffects.SPEED);
    }

    private static BlockHitResult aimAt(GameTestHelper helper, ServerPlayer player, BlockPos rel) {
        BlockPos abs = helper.absolutePos(rel);
        player.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(abs));
        return new BlockHitResult(Vec3.atCenterOf(abs), Direction.NORTH, abs, false);
    }

    /** A right click on a block as a Java client sends it: the block click, then the item use. */
    private static InteractionResult javaClick(GameTestHelper helper, ServerPlayer player, BlockHitResult hit) {
        InteractionResult onBlock = player.gameMode.useItemOn(player, helper.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
        if (!(onBlock instanceof InteractionResult.Success)) {
            player.gameMode.useItem(player, helper.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND);
        }
        return onBlock;
    }

    /** A Bedrock tap on a block: Geyser sends the block click alone. */
    private static InteractionResult bedrockTap(GameTestHelper helper, ServerPlayer player, BlockHitResult hit) {
        return player.gameMode.useItemOn(player, helper.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
    }

    /** The item use a client may send on its own (a Bedrock click on air after a tap, or a Java use with no target). */
    private static void strayUse(GameTestHelper helper, ServerPlayer player) {
        player.gameMode.useItem(player, helper.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND);
    }

    private static void placeDoor(GameTestHelper helper, BlockPos rel) {
        BlockPos abs = helper.absolutePos(rel);
        BlockState lower = Blocks.OAK_DOOR.defaultBlockState();
        helper.getLevel().setBlock(abs.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        helper.getLevel().setBlock(abs, lower, Block.UPDATE_CLIENTS);
        helper.getLevel().setBlock(abs.above(), lower.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), Block.UPDATE_CLIENTS);
    }

    // ---- chests ----

    @GameTest
    public void aRightClickOnAChestOpensItAndFiresNoPower(GameTestHelper helper) {
        BlockPos chest = new BlockPos(1, 1, 3);
        helper.setBlock(chest, Blocks.CHEST);
        ServerPlayer java = player(helper, false, SWORD);
        javaClick(helper, java, aimAt(helper, java, chest));
        helper.assertTrue(java.containerMenu != java.inventoryMenu, "the Java player's click opens the chest");
        java.gameMode.useItem(java, helper.getLevel(), java.getMainHandItem(), InteractionHand.MAIN_HAND);
        helper.assertTrue(!fired(java), "and a use packet after it fires no power");
        java.closeContainer();

        ServerPlayer bedrock = player(helper, true, SWORD);
        bedrockTap(helper, bedrock, aimAt(helper, bedrock, chest));
        helper.assertTrue(bedrock.containerMenu != bedrock.inventoryMenu, "a Bedrock tap opens the chest");
        strayUse(helper, bedrock);
        helper.assertTrue(!fired(bedrock), "and a stray use after the tap fires no power");
        done(java, bedrock);
        helper.succeed();
    }

    /** Sneaking skips the chest's own use, as vanilla does with an item in hand, and fires no power either. */
    @GameTest
    public void aSneakingRightClickOnAChestFiresNoPower(GameTestHelper helper) {
        BlockPos chest = new BlockPos(1, 1, 3);
        helper.setBlock(chest, Blocks.CHEST);
        ServerPlayer java = player(helper, false, SWORD);
        java.setShiftKeyDown(true);
        javaClick(helper, java, aimAt(helper, java, chest));
        helper.assertTrue(java.containerMenu == java.inventoryMenu, "a sneaking click leaves the chest shut, as vanilla does");
        helper.assertTrue(!fired(java), "and the Java player's use after it fires no power");

        ServerPlayer bedrock = player(helper, true, SWORD);
        bedrock.setShiftKeyDown(true);
        InteractionResult tap = bedrockTap(helper, bedrock, aimAt(helper, bedrock, chest));
        helper.assertTrue(!tap.consumesAction(), "a sneaking Bedrock tap on a chest is not taken as a power: " + tap);
        helper.assertTrue(!fired(bedrock), "a sneaking Bedrock tap on a chest fires no power");
        strayUse(helper, bedrock);
        helper.assertTrue(!fired(bedrock), "nor does a stray use after it");

        // the aim alone is enough: no block click came first
        ServerPlayer aimOnly = player(helper, false, SWORD);
        aimOnly.setShiftKeyDown(true);
        aimAt(helper, aimOnly, chest);
        strayUse(helper, aimOnly);
        helper.assertTrue(!fired(aimOnly), "a use while aiming at a chest in reach fires no power");
        done(java, bedrock, aimOnly);
        helper.succeed();
    }

    // ---- doors ----

    @GameTest
    public void aRightClickOnADoorSwingsItAndFiresNoPower(GameTestHelper helper) {
        BlockPos door = new BlockPos(1, 1, 3);
        placeDoor(helper, door);
        ServerPlayer java = player(helper, false, SWORD);
        javaClick(helper, java, aimAt(helper, java, door));
        helper.assertTrue(helper.getBlockState(door).getValue(DoorBlock.OPEN), "the Java player's click opens the door");
        java.gameMode.useItem(java, helper.getLevel(), java.getMainHandItem(), InteractionHand.MAIN_HAND);
        helper.assertTrue(!fired(java), "and fires no power");

        ServerPlayer bedrock = player(helper, true, SWORD);
        bedrockTap(helper, bedrock, aimAt(helper, bedrock, door));
        helper.assertTrue(!helper.getBlockState(door).getValue(DoorBlock.OPEN), "a Bedrock tap swings it shut");
        strayUse(helper, bedrock);
        helper.assertTrue(!fired(bedrock), "and fires no power");

        ServerPlayer sneaking = player(helper, true, SWORD);
        sneaking.setShiftKeyDown(true);
        bedrockTap(helper, sneaking, aimAt(helper, sneaking, door));
        helper.assertTrue(!fired(sneaking), "a sneaking Bedrock tap on a door fires no power");
        done(java, bedrock, sneaking);
        helper.succeed();
    }

    // ---- villagers ----

    @GameTest
    public void aRightClickOnAVillagerTalksToItAndFiresNoPower(GameTestHelper helper) {
        Mob villager = (Mob) helper.spawn(EntityTypes.VILLAGER, new Vec3(1.5, 1, 2.5));
        villager.setNoAi(true);
        helper.getLevel().waitForEntities(net.minecraft.world.level.ChunkPos.containing(villager.blockPosition()), 0);
        Vec3 chest = villager.getBoundingBox().getCenter();

        ServerPlayer java = player(helper, false, SWORD);
        java.lookAt(EntityAnchorArgument.Anchor.EYES, chest);
        InteractionResult talked = java.interactOn(villager, InteractionHand.MAIN_HAND, chest.subtract(villager.position()));
        helper.assertTrue(talked.consumesAction(), "the villager takes the click: " + talked);
        strayUse(helper, java);
        helper.assertTrue(!fired(java), "a use after talking to a villager fires no power");

        ServerPlayer bedrock = player(helper, true, SWORD);
        bedrock.lookAt(EntityAnchorArgument.Anchor.EYES, chest);
        bedrock.interactOn(villager, InteractionHand.MAIN_HAND, chest.subtract(villager.position()));
        strayUse(helper, bedrock);
        helper.assertTrue(!fired(bedrock), "a stray Bedrock use after a villager tap fires no power");

        // no interact first (a Bedrock spear sends none): the aim alone keeps the power back
        ServerPlayer aimOnly = player(helper, true, SWORD);
        aimOnly.lookAt(EntityAnchorArgument.Anchor.EYES, chest);
        strayUse(helper, aimOnly);
        helper.assertTrue(!fired(aimOnly), "a use while aiming at a villager in reach fires no power");
        done(java, bedrock, aimOnly);
        helper.succeed();
    }

    /** Powers aimed at a mob still work: a zombie is not something a right click talks to. */
    @GameTest
    public void aPowerAimedAtAMobStillFires(GameTestHelper helper) {
        Mob zombie = (Mob) helper.spawn(EntityTypes.ZOMBIE, new Vec3(1.5, 1, 2.5));
        zombie.setNoAi(true);
        helper.getLevel().waitForEntities(net.minecraft.world.level.ChunkPos.containing(zombie.blockPosition()), 0);
        for (boolean bedrock : new boolean[] {false, true}) {
            ServerPlayer p = player(helper, bedrock, SWORD);
            p.lookAt(EntityAnchorArgument.Anchor.EYES, zombie.getBoundingBox().getCenter());
            helper.assertTrue(UseGuard.aim(p) instanceof net.minecraft.world.phys.EntityHitResult, "the pick finds the zombie");
            strayUse(helper, p);
            helper.assertTrue(fired(p), (bedrock ? "Bedrock" : "Java") + ": a power aimed at a zombie fires");
            done(p);
        }
        helper.succeed();
    }

    // ---- air and stone ----

    @GameTest
    public void aPowerAimedAtAirOrStoneStillFires(GameTestHelper helper) {
        BlockPos stone = new BlockPos(1, 1, 3);
        helper.setBlock(stone, Blocks.STONE);
        for (boolean bedrock : new boolean[] {false, true}) {
            String who = bedrock ? "Bedrock" : "Java";
            ServerPlayer air = player(helper, bedrock, SWORD);
            air.lookAt(EntityAnchorArgument.Anchor.EYES, air.getEyePosition().add(0, 10, 0));
            strayUse(helper, air);
            helper.assertTrue(fired(air), who + ": a power aimed at the sky fires");

            ServerPlayer atStone = player(helper, bedrock, SWORD);
            BlockHitResult hit = aimAt(helper, atStone, stone);
            if (bedrock) bedrockTap(helper, atStone, hit);
            else javaClick(helper, atStone, hit);
            helper.assertTrue(fired(atStone), who + ": a power aimed at stone fires");

            ServerPlayer sneaking = player(helper, bedrock, SWORD);
            sneaking.setShiftKeyDown(true);
            hit = aimAt(helper, sneaking, stone);
            if (bedrock) bedrockTap(helper, sneaking, hit);
            else javaClick(helper, sneaking, hit);
            helper.assertTrue(fired(sneaking), who + ": a sneaking power aimed at stone still fires");
            done(air, atStone, sneaking);
        }
        helper.succeed();
    }

    // ---- charged powers ----

    /** A charged staff starts no Java hold and no Bedrock cast at a chest, and does at stone. */
    @GameTest
    public void aChargedPowerStartsNothingAtAChest(GameTestHelper helper) {
        BlockPos chest = new BlockPos(1, 1, 3);
        BlockPos stone = new BlockPos(3, 1, 3);
        helper.setBlock(chest, Blocks.CHEST);
        helper.setBlock(stone, Blocks.STONE);
        for (boolean bedrock : new boolean[] {false, true}) {
            String who = bedrock ? "Bedrock" : "Java";
            ServerPlayer atChest = player(helper, bedrock, "kingdoms:quake_maul");
            TestPerms.grant(atChest, "race:azrak");
            atChest.setShiftKeyDown(true);
            BlockHitResult hit = aimAt(helper, atChest, chest);
            if (bedrock) bedrockTap(helper, atChest, hit);
            else javaClick(helper, atChest, hit);
            strayUse(helper, atChest);
            helper.assertTrue(!atChest.isUsingItem() && !Charging.casting(atChest.getUUID()), who + ": no hold or cast starts at a chest");

            ServerPlayer atStone = player(helper, bedrock, "kingdoms:quake_maul");
            TestPerms.grant(atStone, "race:azrak");
            hit = aimAt(helper, atStone, stone);
            if (bedrock) bedrockTap(helper, atStone, hit);
            else javaClick(helper, atStone, hit);
            helper.assertTrue(atStone.isUsingItem() || Charging.casting(atStone.getUUID()), who + ": a hold or cast starts at stone");
            atStone.stopUsingItem();
            // the cast fizzles rather than fire into a neighbouring test
            atStone.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            done(atChest, atStone);
        }
        helper.succeed();
    }

    // ---- server-only blocks ----

    /**
     * A block only the server opens (a Fortune machine is any registered block, here a gold block a UseBlockCallback
     * takes): the client sees a plain block and sends its use, which must not fire the power.
     */
    @GameTest
    public void aBlockAModOpensFiresNoPowerAfterIt(GameTestHelper helper) {
        BlockPos gold = new BlockPos(1, 1, 3);
        helper.setBlock(gold, Blocks.GOLD_BLOCK);
        machine = helper.absolutePos(gold);
        try {
            ServerPlayer java = player(helper, false, SWORD);
            BlockHitResult hit = aimAt(helper, java, gold);
            InteractionResult onBlock = java.gameMode.useItemOn(java, helper.getLevel(), java.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
            helper.assertTrue(onBlock.consumesAction(), "the mod takes the click: " + onBlock);
            strayUse(helper, java);
            helper.assertTrue(!fired(java), "the client's use after it fires no power");
            done(java);
        } finally {
            machine = null;
        }
        helper.succeed();
    }

    // ---- what counts ----

    @GameTest
    public void interactiveBlocksAndEntitiesAreTheOnesARightClickUses(GameTestHelper helper) {
        BlockPos at = new BlockPos(2, 1, 2);
        Block[] yes = {Blocks.CHEST, Blocks.BARREL, Blocks.FURNACE, Blocks.HOPPER, Blocks.ENDER_CHEST, Blocks.SHULKER_BOX,
                Blocks.CRAFTING_TABLE, Blocks.SMITHING_TABLE, Blocks.LECTERN, Blocks.LEVER, Blocks.BELL, Blocks.NOTE_BLOCK,
                Blocks.ANVIL, Blocks.ENCHANTING_TABLE, Blocks.STONECUTTER, Blocks.LOOM, Blocks.GRINDSTONE,
                Blocks.CARTOGRAPHY_TABLE, Blocks.BREWING_STAND, Blocks.DECORATED_POT, Blocks.OAK_TRAPDOOR,
                Blocks.OAK_FENCE_GATE, Blocks.STONE_BUTTON, Blocks.OAK_DOOR, Blocks.STRAW_BED};
        for (Block b : yes) {
            helper.getLevel().setBlock(helper.absolutePos(at), b.defaultBlockState(), Block.UPDATE_CLIENTS);
            helper.assertTrue(UseGuard.interactiveBlock(helper.getLevel(), helper.absolutePos(at), b.defaultBlockState()), b + " is interactive");
        }
        Block[] no = {Blocks.STONE, Blocks.GOLD_BLOCK, Blocks.IRON_DOOR, Blocks.IRON_TRAPDOOR, Blocks.OAK_PLANKS, Blocks.GRASS_BLOCK};
        for (Block b : no) {
            helper.getLevel().setBlock(helper.absolutePos(at), b.defaultBlockState(), Block.UPDATE_CLIENTS);
            helper.assertTrue(!UseGuard.interactiveBlock(helper.getLevel(), helper.absolutePos(at), b.defaultBlockState()), b + " is not interactive");
        }
        EntityType<?>[] talk = {EntityTypes.VILLAGER, EntityTypes.WANDERING_TRADER, EntityTypes.ITEM_FRAME, EntityTypes.GLOW_ITEM_FRAME,
                EntityTypes.ARMOR_STAND, EntityTypes.ALLAY, EntityTypes.OAK_BOAT, EntityTypes.MINECART, EntityTypes.INTERACTION};
        for (EntityType<?> t : talk) {
            Entity e = t.create(helper.getLevel(), EntitySpawnReason.COMMAND);
            helper.assertTrue(e != null && UseGuard.interactiveEntity(e), t + " is interactive");
        }
        EntityType<?>[] fight = {EntityTypes.ZOMBIE, EntityTypes.SKELETON, EntityTypes.PILLAGER, EntityTypes.HORSE, EntityTypes.COW};
        for (EntityType<?> t : fight) {
            Entity e = t.create(helper.getLevel(), EntitySpawnReason.COMMAND);
            helper.assertTrue(e != null && !UseGuard.interactiveEntity(e), t + " is not interactive");
        }
        AbstractHorse horse = EntityTypes.HORSE.create(helper.getLevel(), EntitySpawnReason.COMMAND);
        horse.setTamed(true);
        helper.assertTrue(UseGuard.interactiveEntity(horse), "a tamed horse is interactive (it is ridden)");
        ServerPlayer other = player(helper, false, SWORD);
        helper.assertTrue(!UseGuard.interactiveEntity(other), "another player is not interactive");
        done(other);
        helper.succeed();
    }
}
