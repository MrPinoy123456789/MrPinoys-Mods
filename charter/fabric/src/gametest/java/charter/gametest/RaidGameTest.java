package charter.gametest;

import charter.config.Knobs;
import charter.engine.Actor;
import charter.engine.Reason;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.land.Core;
import charter.mc.CharterRuntime;
import charter.mc.Text;
import charter.mc.granary.GranaryBook;
import charter.mc.land.Protection;
import charter.mc.raid.RaidWorld;
import charter.org.actions.ChooseMercenaryRace;
import charter.raid.Raid;
import charter.raid.RaidReasons;
import charter.raid.Raids;
import charter.time.Durations;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Mercenary raids in a real world: the horn and each refusal it can give, a real chest emptied through its menu up to
 * the caps, blocks broken in the window, the granary left alone, the locks, and each way a raid ends. The wall clock is
 * real, so times are moved by setting a raid's own fields, never by waiting.
 */
public final class RaidGameTest {

    private static PlayerId id(ServerPlayer player) {
        return new PlayerId(player.getUUID());
    }

    /**
     * A kingdom with a keep, a rival whose race the raider took, and a funded mercenary standing on the kingdom's land.
     * The raid knobs are shared by every test running at once, so the first stage in sets them and the last one out puts
     * them back.
     */
    private static final class Stage implements AutoCloseable {
        private static int open;
        private static boolean enabledWas;
        private static int hoursWas;
        private static int graceWas;

        final LandKit kit;
        final CharterRuntime rt;
        final GamePort port;
        final ServerPlayer lord;
        final OrgId kingdom;
        final OrgId rival;
        final ServerPlayer merc;

        Stage(GameTestHelper helper) {
            kit = new LandKit(helper);
            rt = kit.rt;
            port = GamePort.of(rt);
            synchronized (Stage.class) {
                if (open++ == 0) {
                    enabledWas = rt.knobs.raidEnabled;
                    hoursWas = rt.knobs.raidMinMercHours;
                    graceWas = rt.knobs.raidNewKeepGraceDays;
                }
                rt.knobs.raidEnabled = true;
                rt.knobs.raidMinMercHours = 0;
                rt.knobs.raidNewKeepGraceDays = 0;
            }
            lord = kit.faction("Raided");
            kingdom = kit.orgOf(lord);
            kit.keep(lord);
            rival = kit.orgOf(kit.faction("Rival"));
            merc = mercenary(helper, 10_000);
            merc.teleportTo(kit.pos(4, 0).getX() + 0.5, kit.y, kit.pos(4, 0).getZ() + 0.5);
        }

        ServerPlayer mercenary(GameTestHelper helper, long wallet) {
            ServerPlayer m = kit.outsider();
            rt.state.touch(id(m), "merc", rt.clock.now());
            helper.assertTrue(rt.engine.run(new Actor.Player(id(m)), new ChooseMercenaryRace(id(m), rival)).done(), "No race was chosen");
            rt.state.touch(id(m), "merc", rt.clock.now());
            port.fundWallet(id(m), wallet);
            RaidWorld.forget(m.getUUID());
            return m;
        }

        /** Two blows of the horn where the mercenary stands. */
        InteractionResult blowTwice(GameTestHelper helper, ServerPlayer who) {
            InteractionResult first = RaidWorld.blow(who, kit.level);
            if (first != InteractionResult.FAIL || rt.state.raids.of(id(who)).isPresent()) return first;
            return RaidWorld.blow(who, kit.level);
        }

        Raid start(GameTestHelper helper) {
            helper.assertTrue(blowTwice(helper, merc) == InteractionResult.PASS, "The horn did not start a raid");
            return rt.state.raids.of(id(merc)).orElseThrow();
        }

        Core keep() {
            return rt.state.coresOf(kingdom).stream().filter(Core::isKeep).findFirst().orElseThrow();
        }

        /** A chest in the keep's core chunk, beside the Nexus, holding these stacks from slot 0. */
        ChestBlockEntity chest(int dx, ItemStack... stacks) {
            BlockPos pos = kit.nexusPos().offset(dx, 0, 2);
            kit.level.setBlockAndUpdate(pos, Blocks.CHEST.defaultBlockState());
            ChestBlockEntity chest = (ChestBlockEntity) kit.level.getBlockEntity(pos);
            for (int i = 0; i < stacks.length; i++) chest.setItem(i, stacks[i]);
            return chest;
        }

        /** Opens the chest for the player the way a right-click does, through the real use path. */
        InteractionResult use(ServerPlayer who, BlockPos pos) {
            BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
            who.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            return who.gameMode.useItemOn(who, kit.level, ItemStack.EMPTY, InteractionHand.MAIN_HAND, hit);
        }

        AbstractContainerMenu shiftClick(ServerPlayer who, int... slots) {
            AbstractContainerMenu menu = who.containerMenu;
            for (int slot : slots) menu.clicked(slot, 0, ContainerInput.QUICK_MOVE, who);
            return menu;
        }

        int count(ServerPlayer who, net.minecraft.world.item.Item item) {
            int n = 0;
            for (int i = 0; i < who.getInventory().getContainerSize(); i++) {
                ItemStack s = who.getInventory().getItem(i);
                if (s.is(item)) n += s.getCount();
            }
            return n;
        }

        @Override
        public void close() {
            for (Raid raid : java.util.List.copyOf(rt.state.raids.raids)) {
                if (raid.kingdom.equals(kingdom)) RaidWorld.end(kit.server, raid, Raids.End.STOPPED, null, null, null);
            }
            rt.state.raids.shields.removeIf(s -> s.kingdom().equals(kingdom));
            synchronized (Stage.class) {
                if (--open == 0) {
                    rt.knobs.raidEnabled = enabledWas;
                    rt.knobs.raidMinMercHours = hoursWas;
                    rt.knobs.raidNewKeepGraceDays = graceWas;
                }
            }
            kit.close();
        }
    }

    private static boolean is(Reason got, Reason want) {
        return got != null && got.key().equals(want.key());
    }

    @GameTest(maxTicks = 200)
    public void theHornAsksOnceThenStartsTheRaidAndTakesTheWrit(GameTestHelper helper) {
        try (Stage s = new Stage(helper)) {
            helper.assertTrue(RaidWorld.blow(s.merc, s.kit.level) == InteractionResult.FAIL, "The first blow did not stop to ask");
            helper.assertTrue(s.rt.state.raids.of(id(s.merc)).isEmpty(), "The first blow started a raid");
            helper.assertTrue(RaidWorld.blow(s.merc, s.kit.level) == InteractionResult.PASS, "The second blow did not start a raid");
            Raid raid = s.rt.state.raids.of(id(s.merc)).orElseThrow();
            helper.assertTrue(raid.kingdom.equals(s.kingdom), "The raid is on the wrong kingdom");
            helper.assertTrue(s.port.wallet(id(s.merc)) == 10_000 - s.rt.knobs.raidWritMarks, "The Writ was not taken: " + s.port.wallet(id(s.merc)));
            helper.assertTrue(raid.open(s.rt.clock.now()), "With no notice the chests are not open at the horn");
            helper.assertTrue(RaidWorld.barOf(raid) != null && RaidWorld.barOf(raid).getPlayers().contains(s.merc), "The raider has no boss bar");
            helper.assertTrue(RaidWorld.barOf(raid).getPlayers().contains(s.lord), "The kingdom's member online has no boss bar");
            helper.assertTrue(s.rt.state.history.has(charter.raid.RaidEvents.RaidStarted.class), "The horn is not in the history");
            // Off the land the horn is only a horn.
            ServerPlayer other = s.mercenary(helper, 10_000);
            other.teleportTo(s.kit.border - 6, s.kit.y, s.kit.zc);
            helper.assertTrue(RaidWorld.blow(other, s.kit.level) == null, "A horn in the open asked about a raid");
            // A member's horn on their own land is only a horn too.
            helper.assertTrue(RaidWorld.blow(s.lord, s.kit.level) == null, "A member's own horn asked about a raid");
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 200)
    public void everyRefusalTheHornCanGive(GameTestHelper helper) {
        try (Stage s = new Stage(helper)) {
            long now = s.rt.clock.now();
            // The knob refusals, asked of the live state with knobs of their own so the shared ones stay put.
            Knobs off = new Knobs();
            helper.assertTrue(is(Raids.startProblem(s.rt.state, off, now, id(s.merc), s.kingdom), RaidReasons.SHUT), "Shut was not refused");
            Knobs fresh = new Knobs();
            fresh.raidEnabled = true;
            fresh.raidNewKeepGraceDays = 0;
            helper.assertTrue(is(Raids.startProblem(s.rt.state, fresh, now, id(s.merc), s.kingdom), RaidReasons.TOO_NEW), "A new mercenary was not refused");
            Knobs grace = new Knobs();
            grace.raidEnabled = true;
            grace.raidMinMercHours = 0;
            helper.assertTrue(is(Raids.startProblem(s.rt.state, grace, now, id(s.merc), s.kingdom), RaidReasons.NEW_KEEP), "A new keep was not refused");

            // The rest through the horn itself.
            ServerPlayer broke = s.mercenary(helper, 10);
            broke.teleportTo(s.merc.getX() + 1, s.kit.y, s.merc.getZ());
            helper.assertTrue(RaidWorld.blow(broke, s.kit.level) == InteractionResult.FAIL && is(RaidWorld.wouldRefuse(broke), RaidReasons.NO_WRIT), "No Writ was not refused");
            s.rt.state.org(s.kingdom).orElseThrow().adminKingdom = true;
            helper.assertTrue(is(RaidWorld.wouldRefuse(s.merc), RaidReasons.NOT_RAIDABLE), "An admin kingdom was not refused");
            s.rt.state.org(s.kingdom).orElseThrow().adminKingdom = false;

            Raid raid = s.start(helper);
            helper.assertTrue(RaidWorld.blow(s.merc, s.kit.level) == InteractionResult.FAIL && is(RaidWorld.wouldRefuse(s.merc), RaidReasons.ALREADY), "A second raid was not refused");
            ServerPlayer second = s.mercenary(helper, 10_000);
            second.teleportTo(s.merc.getX() + 1, s.kit.y, s.merc.getZ());
            helper.assertTrue(is(RaidWorld.wouldRefuse(second), RaidReasons.BUSY_TARGET), "A kingdom under raid was not refused");
            RaidWorld.end(s.kit.server, raid, Raids.End.ESCAPED, s.merc, null, null);
            helper.assertTrue(is(RaidWorld.wouldRefuse(second), RaidReasons.SHIELDED), "A shielded kingdom was not refused");
            s.rt.state.raids.shields.removeIf(x -> x.kingdom().equals(s.kingdom));
            helper.assertTrue(is(RaidWorld.wouldRefuse(s.merc), RaidReasons.RESTING), "A second raid in a day was not refused");
            s.rt.state.raids.lastRaid.put(id(s.merc), now - Durations.hours(25));
            helper.assertTrue(is(RaidWorld.wouldRefuse(s.merc), RaidReasons.SAME_TARGET), "The same kingdom within a week was not refused");
            helper.assertTrue(RaidWorld.wouldRefuse(second) == null, "A fresh raider was refused once the shield was down");
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 200)
    public void aChestEmptiesUpToNineStacksAndTheRestStays(GameTestHelper helper) {
        try (Stage s = new Stage(helper)) {
            ItemStack[] stacks = new ItemStack[11];
            for (int i = 0; i < 10; i++) stacks[i] = new ItemStack(Items.COBBLESTONE, 64);
            stacks[10] = new ItemStack(Items.SHULKER_BOX);
            ChestBlockEntity chest = s.chest(2, stacks);
            BlockPos pos = chest.getBlockPos();
            helper.assertTrue(s.use(s.merc, pos) != InteractionResult.SUCCESS_SERVER && s.merc.containerMenu == s.merc.inventoryMenu,
                    "A mercenary opened a kingdom's chest without a raid");
            Raid raid = s.start(helper);
            s.use(s.merc, pos);
            helper.assertTrue(s.merc.containerMenu != s.merc.inventoryMenu, "The raider could not open the chest in the window");
            s.shiftClick(s.merc, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10);
            helper.assertTrue(s.count(s.merc, Items.COBBLESTONE) == 9 * 64, "The raider did not carry exactly nine stacks: " + s.count(s.merc, Items.COBBLESTONE));
            helper.assertTrue(chest.getItem(9).getCount() == 64, "The tenth stack left the chest");
            helper.assertTrue(chest.getItem(10).is(Items.SHULKER_BOX), "The shulker box left the chest");
            helper.assertTrue(s.count(s.merc, Items.SHULKER_BOX) == 0, "The raider holds the shulker box");
            helper.assertTrue(raid.slots() == 9, "The ledger does not say nine stacks: " + raid.slots());
            // A stranger who is not on the raid still cannot touch the chest.
            ServerPlayer stranger = s.mercenary(helper, 0);
            helper.assertTrue(!Protection.mayAct(stranger, s.kit.level, pos), "A stranger may use the kingdom's chest");
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 200)
    public void goldStopsAtThirtySovereignsAndDiamondsAtFour(GameTestHelper helper) {
        try (Stage s = new Stage(helper)) {
            ChestBlockEntity chest = s.chest(-2, new ItemStack(Items.GOLD_INGOT, 3), new ItemStack(Items.GOLD_INGOT, 2),
                    new ItemStack(Items.DIAMOND, 4), new ItemStack(Items.DIAMOND, 1));
            s.start(helper);
            s.use(s.merc, chest.getBlockPos());
            s.shiftClick(s.merc, 0, 1, 2, 3);
            helper.assertTrue(s.count(s.merc, Items.GOLD_INGOT) == 3, "Gold past the cap was carried: " + s.count(s.merc, Items.GOLD_INGOT));
            helper.assertTrue(chest.getItem(1).getCount() == 2, "The refused gold did not go back in the chest");
            helper.assertTrue(s.count(s.merc, Items.DIAMOND) == 4, "Diamonds past the cap were carried: " + s.count(s.merc, Items.DIAMOND));
            helper.assertTrue(chest.getItem(3).is(Items.DIAMOND), "The refused diamond did not go back in the chest");
            helper.assertTrue(s.merc.containerMenu.getCarried().isEmpty(), "A refused click left something on the cursor");
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 200)
    public void theGranaryStaysShut(GameTestHelper helper) {
        try (Stage s = new Stage(helper)) {
            ChestBlockEntity chest = s.chest(4, new ItemStack(Items.BREAD, 32));
            BlockPos pos = chest.getBlockPos();
            GranaryBook book = GranaryBook.of(s.rt.state);
            Core keep = s.keep();
            GranaryBook.Site site = book.site(keep.id) != null ? book.site(keep.id) : book.create(keep.id, Protection.dimension(s.kit.level));
            site.containers.add(new GranaryBook.Pos(pos.getX(), pos.getY(), pos.getZ()));
            try {
                s.start(helper);
                s.use(s.merc, pos);
                helper.assertTrue(s.merc.containerMenu == s.merc.inventoryMenu, "The raider opened the granary");
                helper.assertTrue(!s.merc.gameMode.destroyBlock(pos), "The raider broke the granary");
                helper.assertTrue(chest.getItem(0).getCount() == 32, "Food left the granary");
            } finally {
                site.containers.remove(new GranaryBook.Pos(pos.getX(), pos.getY(), pos.getZ()));
            }
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 200)
    public void blocksBreakInTheWindowOnlyWithRaidBreakBlocksAndNeverAContainerLecternOrNexus(GameTestHelper helper) {
        // The one raid test that flips raidBreakBlocks; the others never break a plain block, so sharing the knob is safe.
        boolean breakWas = charter.mc.CharterServer.runtime().knobs.raidBreakBlocks;
        try (Stage s = new Stage(helper)) {
            BlockPos stone = s.kit.pos(6, 2);
            BlockPos lectern = s.kit.pos(6, 3);
            s.kit.level.setBlockAndUpdate(stone, Blocks.STONE.defaultBlockState());
            s.kit.level.setBlockAndUpdate(lectern, Blocks.LECTERN.defaultBlockState());
            ChestBlockEntity chest = s.chest(3, new ItemStack(Items.COBBLESTONE, 64));
            s.rt.knobs.raidBreakBlocks = true;
            helper.assertTrue(!s.merc.gameMode.destroyBlock(stone), "A mercenary broke a block before any raid");
            Raid raid = s.start(helper);
            // Off (the default): the raider still opens the chest but breaks nothing.
            s.rt.knobs.raidBreakBlocks = false;
            helper.assertTrue(!s.merc.gameMode.destroyBlock(stone), "The raider broke stone with raidBreakBlocks off");
            helper.assertTrue(s.kit.level.getBlockState(stone).is(Blocks.STONE), "The stone went with raidBreakBlocks off");
            s.use(s.merc, chest.getBlockPos());
            helper.assertTrue(s.merc.containerMenu != s.merc.inventoryMenu, "The raider could not open the chest with raidBreakBlocks off");
            s.merc.closeContainer();
            // On: today's rule, any block but a container, lectern, banner or the Nexus, and nothing drops.
            s.rt.knobs.raidBreakBlocks = true;
            s.merc.gameMode.destroyBlock(stone);
            helper.assertTrue(s.kit.level.getBlockState(stone).isAir(), "The raider could not break stone in the window");
            // A broken block drops nothing, so a block of gold cannot walk out past the coin cap.
            BlockPos gold = s.kit.pos(6, 4);
            s.kit.level.setBlockAndUpdate(gold, Blocks.GOLD_BLOCK.defaultBlockState());
            s.merc.gameMode.destroyBlock(gold);
            helper.assertTrue(s.kit.level.getBlockState(gold).isAir(), "The raider could not break the gold block");
            helper.assertTrue(s.count(s.merc, Items.GOLD_BLOCK) == 0, "The gold block went into the raider's bag");
            helper.assertTrue(s.kit.level.getEntitiesOfClass(ItemEntity.class, new AABB(gold).inflate(2)).isEmpty(), "The gold block dropped");
            helper.assertTrue(raid.coinMarks == 0 && raid.taken.isEmpty(), "A broken block went on the ledger");
            helper.assertTrue(!s.merc.gameMode.destroyBlock(chest.getBlockPos()), "The raider broke a chest open");
            helper.assertTrue(!s.merc.gameMode.destroyBlock(lectern), "The raider broke a lectern");
            helper.assertTrue(!s.merc.gameMode.destroyBlock(s.kit.nexusPos()), "The raider broke the Nexus");
            ServerPlayer stranger = s.mercenary(helper, 0);
            s.kit.level.setBlockAndUpdate(stone, Blocks.STONE.defaultBlockState());
            helper.assertTrue(!stranger.gameMode.destroyBlock(stone), "A stranger broke a block during someone else's raid");
            raid.endsAt = s.rt.clock.now() - 1;
            helper.assertTrue(!s.merc.gameMode.destroyBlock(stone), "The raider broke a block after the window");
            helper.succeed();
        } finally {
            charter.mc.CharterServer.runtime().knobs.raidBreakBlocks = breakWas;
        }
    }

    @GameTest(maxTicks = 200)
    public void theLocksHoldARaiderOnFoot(GameTestHelper helper) {
        try (Stage s = new Stage(helper)) {
            s.start(helper);
            helper.assertTrue(charter.mc.justice.CommandGate.blocked(s.merc.createCommandSourceStack(), "bank"), "/bank ran on a raid");
            helper.assertTrue(charter.mc.justice.CommandGate.blocked(s.merc.createCommandSourceStack(), "/tpa someone"), "/tpa ran on a raid");
            helper.assertTrue(!charter.mc.justice.CommandGate.blocked(s.merc.createCommandSourceStack(), "charter"), "/charter was blocked on a raid");
            String refusal = charter.mc.cmd.Teleports.start(s.merc, charter.mc.cmd.Teleports.Kind.SPAWN);
            helper.assertTrue(Text.get("teleport.raiding").equals(refusal), "A raider could travel: " + refusal);
            ItemStack pearl = new ItemStack(Items.ENDER_PEARL, 4);
            s.merc.setItemInHand(InteractionHand.MAIN_HAND, pearl);
            helper.assertTrue(s.merc.gameMode.useItem(s.merc, s.kit.level, pearl, InteractionHand.MAIN_HAND) == InteractionResult.FAIL, "A raider threw a pearl");
            BlockPos ender = s.kit.pos(7, -2);
            s.kit.level.setBlockAndUpdate(ender, Blocks.ENDER_CHEST.defaultBlockState());
            s.use(s.merc, ender);
            helper.assertTrue(s.merc.containerMenu == s.merc.inventoryMenu, "A raider opened an ender chest");
            s.merc.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, 600));
            RaidWorld.look(s.kit.server);
            helper.assertTrue(!s.merc.hasEffect(MobEffects.INVISIBILITY), "A raider stayed invisible");
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 200)
    public void walkingOffTheLandKeepsTheLootAndTheWritAndRaisesTheShield(GameTestHelper helper) {
        try (Stage s = new Stage(helper)) {
            ChestBlockEntity chest = s.chest(1, new ItemStack(Items.COBBLESTONE, 64));
            s.start(helper);
            s.use(s.merc, chest.getBlockPos());
            s.shiftClick(s.merc, 0);
            s.merc.closeContainer();
            s.merc.teleportTo(s.kit.border - 3, s.kit.y, s.kit.zc);
            RaidWorld.look(s.kit.server);
            helper.assertTrue(s.rt.state.raids.of(id(s.merc)).isEmpty(), "Off the land, the raid did not end");
            helper.assertTrue(s.count(s.merc, Items.COBBLESTONE) == 64, "The raider lost the loot on a clean escape");
            helper.assertTrue(s.port.wallet(id(s.merc)) == 10_000, "The Writ did not come back: " + s.port.wallet(id(s.merc)));
            long shield = s.rt.state.raids.shieldUntil(s.kingdom) - s.rt.clock.now();
            helper.assertTrue(shield > Durations.hours(71) && shield <= Durations.hours(72), "The kingdom has no 72 hour shield: " + shield);
            helper.assertTrue(!charter.mc.justice.CommandGate.blocked(s.merc.createCommandSourceStack(), "bank"), "The locks outlived the raid");
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 200)
    public void runningOutOfTimeOnTheLandDropsTheLootAndForfeitsTheWrit(GameTestHelper helper) {
        try (Stage s = new Stage(helper)) {
            ChestBlockEntity chest = s.chest(1, new ItemStack(Items.COBBLESTONE, 64));
            Raid raid = s.start(helper);
            long treasury = s.port.marks(s.kingdom);
            s.use(s.merc, chest.getBlockPos());
            s.shiftClick(s.merc, 0);
            s.merc.closeContainer();
            s.merc.getInventory().add(new ItemStack(Items.COBBLESTONE, 10));
            raid.endsAt = s.rt.clock.now() - 1;
            RaidWorld.look(s.kit.server);
            helper.assertTrue(s.rt.state.raids.of(id(s.merc)).isEmpty(), "The raid outlived its window");
            helper.assertTrue(s.count(s.merc, Items.COBBLESTONE) == 10, "The stolen stack was not taken back, or the raider's own went too: " + s.count(s.merc, Items.COBBLESTONE));
            int dropped = 0;
            for (ItemEntity e : s.kit.level.getEntitiesOfClass(ItemEntity.class, new AABB(s.merc.blockPosition()).inflate(3))) {
                if (e.getItem().is(Items.COBBLESTONE)) dropped += e.getItem().getCount();
                e.discard();
            }
            helper.assertTrue(dropped == 64, "The loot was not dropped where the raider stood: " + dropped);
            helper.assertTrue(s.port.marks(s.kingdom) == treasury + s.rt.knobs.raidWritMarks, "The Writ did not go to the kingdom");
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 200)
    public void aDeathOrALogoutOrAVanishEndsTheRaidAgainstTheRaider(GameTestHelper helper) {
        try (Stage s = new Stage(helper)) {
            // A death: caught.
            s.start(helper);
            s.merc.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
            s.merc.hurtServer(s.kit.level, s.kit.level.damageSources().genericKill(), 1000f);
            var ended = s.rt.state.history.of(charter.raid.RaidEvents.RaidEnded.class);
            helper.assertTrue(s.rt.state.raids.of(id(s.merc)).isEmpty(), "A dead raider is still raiding");
            helper.assertTrue(ended.getLast().how().equals(Raids.End.CAUGHT.words), "A death did not end as caught: " + ended.getLast().how());

            // A vanish: a jump no runner makes, with the loot dropped where they were last seen.
            ServerPlayer runner = s.mercenary(helper, 10_000);
            s.rt.state.raids.shields.removeIf(x -> x.kingdom().equals(s.kingdom));
            runner.teleportTo(s.kit.pos(4, 1).getX() + 0.5, s.kit.y, s.kit.pos(4, 1).getZ() + 0.5);
            helper.assertTrue(s.blowTwice(helper, runner) == InteractionResult.PASS, "The runner's horn did not start a raid");
            ChestBlockEntity chest = s.chest(5, new ItemStack(Items.OAK_LOG, 64));
            s.use(runner, chest.getBlockPos());
            s.shiftClick(runner, 0);
            runner.closeContainer();
            Vec3 seen = runner.position();
            runner.teleportTo(seen.x + 200, s.kit.y, seen.z);
            RaidWorld.look(s.kit.server);
            helper.assertTrue(s.rt.state.raids.of(id(runner)).isEmpty(), "A vanished raider is still raiding");
            helper.assertTrue(s.count(runner, Items.OAK_LOG) == 0, "A vanished raider kept the loot");
            int dropped = 0;
            for (ItemEntity e : s.kit.level.getEntitiesOfClass(ItemEntity.class, new AABB(BlockPos.containing(seen)).inflate(3))) {
                if (e.getItem().is(Items.OAK_LOG)) dropped += e.getItem().getCount();
                e.discard();
            }
            helper.assertTrue(dropped == 64, "The loot was not dropped where the raider was last seen: " + dropped);

            // A logout: the same drop, from the disconnect.
            ServerPlayer quitter = s.mercenary(helper, 10_000);
            s.rt.state.raids.shields.removeIf(x -> x.kingdom().equals(s.kingdom));
            quitter.teleportTo(s.kit.pos(4, -1).getX() + 0.5, s.kit.y, s.kit.pos(4, -1).getZ() + 0.5);
            helper.assertTrue(s.blowTwice(helper, quitter) == InteractionResult.PASS, "The quitter's horn did not start a raid");
            Raid raid = s.rt.state.raids.of(id(quitter)).orElseThrow();
            ChestBlockEntity box = s.chest(6, new ItemStack(Items.BRICKS, 64));
            s.use(quitter, box.getBlockPos());
            s.shiftClick(quitter, 0);
            RaidWorld.end(s.kit.server, raid, Raids.End.LOGGED_OUT, quitter, null, null);
            helper.assertTrue(s.count(quitter, Items.BRICKS) == 0, "A raider logged out with the loot");
            for (ItemEntity e : s.kit.level.getEntitiesOfClass(ItemEntity.class, new AABB(quitter.blockPosition()).inflate(3))) e.discard();
            helper.succeed();
        }
    }
}
