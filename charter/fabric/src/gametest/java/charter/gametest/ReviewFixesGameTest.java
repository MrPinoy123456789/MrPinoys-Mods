package charter.gametest;

import charter.id.PlayerId;
import charter.mc.CharterServer;
import charter.mc.justice.BuilderTime;
import charter.mc.justice.Executions;
import charter.mc.land.Protection;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Regressions for the adversarial review of 2026-11-08, one test per finding. */
public final class ReviewFixesGameTest {

    private static InteractionResult useItem(LandKit kit, ServerPlayer player, ItemStack held) {
        player.setItemInHand(InteractionHand.MAIN_HAND, held);
        return UseItemCallback.EVENT.invoker().interact(player, kit.level, InteractionHand.MAIN_HAND);
    }

    private static BlockHitResult clip(LandKit kit, ServerPlayer player, ClipContext.Fluid fluid) {
        Vec3 from = player.getEyePosition();
        Vec3 to = from.add(player.getLookAngle().scale(player.blockInteractionRange()));
        return kit.level.clip(new ClipContext(from, to, ClipContext.Block.OUTLINE, fluid, player));
    }

    /** H8: a full bucket aims through fluids, so Charter must judge the block past a pool, not the pool. */
    @GameTest(maxTicks = 100)
    public void lavaCannotBePouredThroughAPoolIntoAClaim(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Pool");
            kit.keep(lord);
            ServerPlayer stranger = kit.outsider();
            BlockPos pool = kit.pos(-1, 0);
            kit.level.setBlockAndUpdate(pool, Blocks.WATER.defaultBlockState());
            try {
                // In the wild two blocks west of the border, looking east and down through the pool at the keep's floor.
                stranger.snapTo(kit.border - 1.5, kit.y, kit.zc + 0.5, -90, 28.4F);
                BlockHitResult water = clip(kit, stranger, ClipContext.Fluid.ANY);
                helper.assertTrue(water.getType() == HitResult.Type.BLOCK && water.getBlockPos().equals(pool),
                        "The stranger's aim does not meet the pool first: " + water.getBlockPos());
                BlockHitResult through = clip(kit, stranger, ClipContext.Fluid.NONE);
                helper.assertTrue(through.getType() == HitResult.Type.BLOCK && Protection.claimed(kit.level, through.getBlockPos()),
                        "The stranger's aim through the pool does not reach the keep: " + through.getBlockPos());

                helper.assertTrue(useItem(kit, stranger, new ItemStack(Items.LAVA_BUCKET)) == InteractionResult.FAIL,
                        "A stranger poured lava through a pool into the keep");
                helper.assertTrue(useItem(kit, stranger, new ItemStack(Items.WATER_BUCKET)) == InteractionResult.FAIL,
                        "A stranger poured water through a pool into the keep");

                // Still free in the wild: the same stranger looking west at open ground.
                stranger.snapTo(kit.border - 1.5, kit.y, kit.zc + 0.5, 90, 45F);
                helper.assertTrue(useItem(kit, stranger, new ItemStack(Items.WATER_BUCKET)) == InteractionResult.PASS,
                        "A stranger could not pour water in the wild");
            } finally {
                kit.level.setBlockAndUpdate(pool, Blocks.AIR.defaultBlockState());
            }
            helper.succeed();
        }
    }

    private static BlockState chest(ChestType type) {
        return Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH).setValue(ChestBlock.TYPE, type);
    }

    /** H9: a chest set down in the wild must not join a kingdom's chest on the border, and a straddling one is judged at both halves. */
    @GameTest(maxTicks = 100)
    public void aChestInTheWildDoesNotOpenAKingdomsChest(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Chest");
            kit.keep(lord);
            ServerPlayer stranger = kit.outsider();
            BlockPos theirs = kit.pos(0, 2);
            BlockPos mine = kit.pos(-1, 2);
            helper.assertTrue(Protection.claimed(kit.level, theirs) && !Protection.claimed(kit.level, mine),
                    "The test's chests do not sit either side of the border");
            kit.level.setBlockAndUpdate(theirs, chest(ChestType.SINGLE));
            // Facing north, so the new chest faces south like the kingdom's and would pair with it.
            stranger.snapTo(kit.border - 3.5, kit.y, theirs.getZ() + 0.5, 180, 0);
            kit.placeOn(stranger, new ItemStack(Items.CHEST), mine);
            helper.assertTrue(kit.level.getBlockState(mine).is(Blocks.CHEST), "The stranger could not set a chest down in the wild");
            helper.assertTrue(kit.level.getBlockState(mine).getValue(ChestBlock.TYPE) == ChestType.SINGLE,
                    "A chest in the wild joined the kingdom's chest");
            helper.assertTrue(kit.level.getBlockState(theirs).getValue(ChestBlock.TYPE) == ChestType.SINGLE,
                    "The kingdom's chest joined a chest in the wild");

            // Two chests in the wild still make a double chest.
            BlockPos a = kit.pos(-8, 2);
            BlockPos b = kit.pos(-9, 2);
            kit.level.setBlockAndUpdate(a, chest(ChestType.SINGLE));
            kit.placeOn(stranger, new ItemStack(Items.CHEST), b);
            helper.assertTrue(kit.level.getBlockState(b).is(Blocks.CHEST) && kit.level.getBlockState(b).getValue(ChestBlock.TYPE) != ChestType.SINGLE,
                    "Two chests in the wild no longer join");

            // A double chest that already straddles the border: the wild half no longer opens the kingdom's half.
            kit.level.setBlock(theirs, chest(ChestType.LEFT), 2);
            kit.level.setBlock(mine, chest(ChestType.RIGHT), 2);
            helper.assertTrue(ChestBlock.getConnectedBlockPos(mine, kit.level.getBlockState(mine)).equals(theirs),
                    "The test's straddling chest is not one double chest");
            stranger.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(mine), Direction.UP, mine, false);
            helper.assertTrue(UseBlockCallback.EVENT.invoker().interact(stranger, kit.level, InteractionHand.MAIN_HAND, hit) == InteractionResult.FAIL,
                    "A stranger opened a double chest whose other half is the kingdom's");
            BlockHitResult wildHit = new BlockHitResult(Vec3.atCenterOf(b), Direction.UP, b, false);
            helper.assertTrue(UseBlockCallback.EVENT.invoker().interact(stranger, kit.level, InteractionHand.MAIN_HAND, wildHit) == InteractionResult.PASS,
                    "A stranger could not open a double chest in the wild");

            // A hopper under the wild half takes nothing from either half, and puts nothing in; one under a wild double chest works.
            kit.level.setBlock(mine.below(), Blocks.HOPPER.defaultBlockState(), 2);
            kit.level.setBlock(b.below(), Blocks.HOPPER.defaultBlockState(), 2);
            var hopper = (net.minecraft.world.Container) kit.level.getBlockEntity(mine.below());
            var wildHopper = (net.minecraft.world.Container) kit.level.getBlockEntity(b.below());
            var straddling = new net.minecraft.world.CompoundContainer((net.minecraft.world.Container) kit.level.getBlockEntity(mine),
                    (net.minecraft.world.Container) kit.level.getBlockEntity(theirs));
            var wild = new net.minecraft.world.CompoundContainer((net.minecraft.world.Container) kit.level.getBlockEntity(b),
                    (net.minecraft.world.Container) kit.level.getBlockEntity(a));
            ItemStack bread = new ItemStack(Items.BREAD);
            helper.assertTrue(charter.mc.land.HopperGate.offer(straddling, hopper, bread, null) == bread,
                    "A hopper under the wild half drained a double chest whose other half is the kingdom's");
            helper.assertTrue(charter.mc.land.HopperGate.offer(hopper, straddling, bread, Direction.UP) == bread,
                    "A hopper pushed into a double chest across the border");
            helper.assertTrue(charter.mc.land.HopperGate.offer(wild, wildHopper, bread, null) == null,
                    "A hopper under a double chest in the wild was stopped");
            kit.level.setBlock(mine.below(), Blocks.AIR.defaultBlockState(), 2);
            kit.level.setBlock(b.below(), Blocks.AIR.defaultBlockState(), 2);
            for (BlockPos p : java.util.List.of(theirs, mine, a, b)) kit.level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
            helper.succeed();
        }
    }

    /** Vanilla's mock player always says creative; the player a respawn makes is a plain one whose mode can change. */
    private static ServerPlayer real(GameTestHelper helper) {
        ServerPlayer mock = helper.makeMockServerPlayerInLevel();
        return helper.getLevel().getServer().getPlayerList().respawn(mock, false, net.minecraft.world.entity.Entity.RemovalReason.KILLED);
    }

    /**
     * H2: a wait or builder time that ends while the server is down. The timers are saved (StoreTest); here the next
     * join gives the mode back with no Wait in memory, the way it is after a restart.
     */
    @GameTest(maxTicks = 100)
    public void aWaitThatEndedWhileDownGivesTheModeBack(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        var rt = CharterServer.runtime();
        ServerPlayer executed = real(helper);
        executed.setGameMode(GameType.ADVENTURE);
        helper.assertTrue(executed.gameMode() == GameType.ADVENTURE, "The test could not put a player in adventure: " + executed.gameMode());
        executed.addTag(Executions.HELD_TAG);
        Executions.enforce(executed);
        helper.assertTrue(executed.gameMode() == server.getDefaultGameType(),
                "A player whose wait ended while the server was down stayed in " + executed.gameMode());
        helper.assertTrue(!executed.entityTags().contains(Executions.HELD_TAG), "The wait's mark stayed on the player");

        // Someone in adventure for any other reason is left alone.
        ServerPlayer visitor = real(helper);
        visitor.setGameMode(GameType.ADVENTURE);
        GameType before = visitor.gameMode();
        Executions.enforce(visitor);
        helper.assertTrue(visitor.gameMode() == before, "A player in " + before + " with no wait was changed to " + visitor.gameMode()
                + "; tags " + visitor.entityTags());

        // Builder time saved before a restart and over by the next join ends in survival.
        ServerPlayer builder = real(helper);
        builder.setGameMode(GameType.CREATIVE);
        rt.state.player(new PlayerId(builder.getUUID())).builderUntil = rt.clock.now() - 1;
        BuilderTime.enforce(builder);
        helper.assertTrue(builder.gameMode() == GameType.SURVIVAL, "Builder time that ran out left the player in " + builder.gameMode());
        helper.assertTrue(rt.state.player(new PlayerId(builder.getUUID())).builderUntil == 0, "Builder time that ran out was not cleared");
        helper.succeed();
    }

    /** H4: a typo in racePassives threw inside the server tick and stopped the server. Now it is skipped with a warning. */
    @GameTest(maxTicks = 100)
    public void aTypoInRacePassivesDoesNotStopTheServer(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer dwarf = kit.faction("Typo");
            String race = charter.mc.RaceNodes.slug(kit.rt.state.org(kit.orgOf(dwarf)).orElseThrow().name());
            var before = kit.rt.knobs.racePassives;
            kit.rt.knobs.racePassives = java.util.Map.of(race, java.util.List.of(
                    "Minecraft:Speed", "water: minecraft:night_vision", "minecraft:no_such_effect", "minecraft:water_breathing"));
            try {
                charter.mc.RacePassives.applyTo(dwarf, kit.rt);
                charter.mc.RacePassives.applyWaterTo(dwarf, kit.rt);
                charter.mc.RacePassives.apply(kit.server, kit.rt);
                charter.mc.RacePassives.applyWater(kit.server, kit.rt);
            } catch (RuntimeException e) {
                throw helper.assertionException(net.minecraft.network.chat.Component.literal("A bad racePassives id threw: " + e));
            } finally {
                kit.rt.knobs.racePassives = before;
            }
            helper.assertTrue(dwarf.hasEffect(net.minecraft.world.effect.MobEffects.WATER_BREATHING),
                    "The good entry beside the typos was not given");
            helper.succeed();
        }
    }

    private static boolean pulled(LandKit kit, ServerPlayer angler, net.minecraft.world.entity.Entity caught) throws Exception {
        var hook = new net.minecraft.world.entity.projectile.FishingHook(angler, kit.level, 0, 0);
        hook.snapTo(caught.getX(), caught.getY() + 1, caught.getZ());
        caught.setDeltaMovement(Vec3.ZERO);
        var pull = net.minecraft.world.entity.projectile.FishingHook.class.getDeclaredMethod("pullEntity", net.minecraft.world.entity.Entity.class);
        pull.setAccessible(true);
        pull.invoke(hook, caught);
        hook.discard();
        return caught.getDeltaMovement().lengthSqr() > 0;
    }

    /** H10: a stranger's fishing rod dragged a kingdom's villagers out, and a boat could be dropped in its land. */
    @GameTest(maxTicks = 100)
    public void aRodAndABoatCannotTakeAKingdomsVillager(GameTestHelper helper) throws Exception {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Rod");
            kit.keep(lord);
            ServerPlayer stranger = kit.outsider();
            stranger.snapTo(kit.border - 1.5, kit.y, kit.zc + 0.5, -90, 28.4F);
            var theirs = net.minecraft.world.entity.EntityTypes.VILLAGER.create(kit.level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            var wild = net.minecraft.world.entity.EntityTypes.VILLAGER.create(kit.level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            theirs.snapTo(kit.border + 3.5, kit.y, kit.zc + 0.5);
            wild.snapTo(kit.border - 6.5, kit.y, kit.zc + 0.5);
            kit.level.addFreshEntity(theirs);
            kit.level.addFreshEntity(wild);
            try {
                helper.assertTrue(Protection.claimed(kit.level, theirs.blockPosition()), "The test's villager is not in the keep");
                helper.assertTrue(!pulled(kit, stranger, theirs), "A stranger's rod pulled a kingdom's villager");
                helper.assertTrue(pulled(kit, stranger, wild), "A rod no longer pulls a villager in the wild");
                helper.assertTrue(pulled(kit, lord, theirs), "The Lord's rod could not pull their own villager");

                // A boat aimed at the keep's floor from the wild.
                BlockHitResult aim = clip(kit, stranger, ClipContext.Fluid.ANY);
                helper.assertTrue(Protection.claimed(kit.level, aim.getBlockPos()), "The stranger does not aim into the keep: " + aim.getBlockPos());
                helper.assertTrue(useItem(kit, stranger, new ItemStack(Items.OAK_BOAT)) == InteractionResult.FAIL,
                        "A stranger set a boat down in the keep");
                stranger.snapTo(kit.border - 1.5, kit.y, kit.zc + 0.5, 90, 45F);
                helper.assertTrue(useItem(kit, stranger, new ItemStack(Items.OAK_BOAT)) == InteractionResult.PASS,
                        "A stranger could not set a boat down in the wild");
            } finally {
                theirs.discard();
                wild.discard();
            }
            helper.succeed();
        }
    }
}
