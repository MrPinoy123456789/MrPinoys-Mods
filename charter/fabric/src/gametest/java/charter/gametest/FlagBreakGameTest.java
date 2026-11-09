package charter.gametest;

import charter.id.ChunkKey;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.land.Protection;
import charter.mc.season.HolderNode;
import charter.mc.season.SeasonWorld;
import charter.season.SeasonBook;
import charter.season.Seasons;
import charter.time.Durations;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.fabric.api.permission.v1.PermissionContextOwner;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

import java.util.Random;

/**
 * The outpost flag the owner asked for (2026-11-09): a banner the server places on the operator's block, touching
 * nothing round it; broken by a side, it stands again at once as theirs and drops nothing; the holders never break
 * their own; a held flag breaks only in an open gate; an explosion leaves it. The holder's node (the War Drum) follows
 * the flag: the holders' member and their contracted mercenary have it, a stranger never, and the old holders lose it
 * the moment the flag is taken.
 *
 * <p>The season is shared by every test, so the whole season runs inside this one test's single tick, as in
 * {@link SeasonGameTest}.
 */
public final class FlagBreakGameTest {

    private static final Identifier DRUM = Identifier.parse("kingdoms:war_drum");

    private static PlayerId id(ServerPlayer player) {
        return new PlayerId(player.getUUID());
    }

    private static boolean drum(ServerPlayer player) {
        return ((PermissionContextOwner) player).checkPermission(DRUM, false);
    }

    private static net.minecraft.world.level.block.Block white() {
        return ((net.minecraft.world.item.BlockItem) net.minecraft.world.item.Items.BANNER.white()).getBlock();
    }

    @GameTest(maxTicks = 100)
    public void theFlagIsBrokenToBeTakenAndTheDrumFollowsIt(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            CharterRuntime rt = kit.rt;
            SeasonBook book = rt.state.season;
            helper.assertTrue(!book.running, "A season is already running in the test world");
            boolean enabledWas = rt.knobs.seasonEnabled;
            int outpostsWas = rt.knobs.seasonOutposts;
            boolean breakWas = rt.knobs.outpostCaptureByBreak;
            boolean dailyWas = rt.knobs.seasonDailyNeutral;
            int padWas = rt.knobs.seasonFlagPadBlocks;
            int holdWas = rt.knobs.seasonBreakHoldSeconds;
            String nodeWas = rt.knobs.seasonHolderNode;
            var spotsWas = new java.util.ArrayList<>(book.spots);
            charter.guild.HireContract contract = null;
            rt.knobs.seasonEnabled = true;
            rt.knobs.seasonOutposts = 1;
            rt.knobs.outpostCaptureByBreak = true;
            rt.knobs.seasonDailyNeutral = false;
            rt.knobs.seasonFlagPadBlocks = 0;
            // The first rule, taken at the break; FlagHoldGameTest plays the hold (seasonBreakHoldSeconds).
            rt.knobs.seasonBreakHoldSeconds = 0;
            rt.knobs.seasonHolderNode = DRUM.toString();
            ServerPlayer lord = null;
            ServerPlayer rival = null;
            ServerPlayer stranger = null;
            ServerPlayer merc = null;
            try {
                lord = kit.faction("Drummers");
                OrgId holders = kit.orgOf(lord);
                rival = kit.faction("Takers");
                OrgId takers = kit.orgOf(rival);
                stranger = kit.outsider();
                merc = kit.outsider();
                rt.state.player(id(merc)).race = holders;
                contract = new charter.guild.HireContract();
                contract.id = rt.state.guild.nextId++;
                contract.kind = charter.guild.HireContract.Kind.OUTPOST;
                contract.kingdom = holders;
                contract.share = 64;
                contract.slots = 1;
                contract.expiresAtSiege = Long.MAX_VALUE;
                contract.assignments.add(new charter.guild.Assignment(id(merc), 0));
                rt.state.guild.contracts.add(contract);

                // One spot, in the kit's forced chunks, with the flag on the block the operator stood on.
                book.spots.clear();
                SeasonBook.Spot spot = new SeasonBook.Spot();
                spot.id = 9_500 + kit.rx;
                spot.chunk = new ChunkKey(Protection.dimension(kit.level), kit.rx + 1, kit.rz);
                spot.name = "Drum Ruin " + kit.rx;
                spot.stood = true;
                spot.x = spot.chunk.x() * 16 + 5;
                spot.y = kit.y;
                spot.z = spot.chunk.z() * 16 + 5;
                book.spots.add(spot);
                BlockPos stood = new BlockPos(spot.x, spot.y, spot.z);
                BlockPos beside = stood.east(2);
                BlockPos floorBeside = stood.offset(3, -1, 0);
                var besideWas = kit.level.getBlockState(beside);
                var floorWas = kit.level.getBlockState(floorBeside);
                rt.engine.recordSystem(Seasons.start(rt.state, rt.knobs, rt.clock.now(), new Random(3), false));
                helper.assertTrue(book.running && book.standing.size() == 1, "The season did not start with one outpost");
                SeasonBook.Standing s = book.standing.getFirst();
                SeasonWorld.tend(kit.server);
                BlockPos flag = new BlockPos(s.flagX, s.flagY, s.flagZ);
                helper.assertTrue(flag.equals(stood), "The flag is not on the operator's block: " + flag);
                helper.assertTrue(kit.level.getBlockState(flag).is(white()), "A neutral flag is not a plain white banner");
                helper.assertTrue(kit.level.getBlockState(beside).equals(besideWas) && kit.level.getBlockState(floorBeside).equals(floorWas),
                        "Placing the flag changed the ground round it");
                helper.assertTrue(!drum(lord) && !drum(merc), "A neutral flag gave somebody the drum");

                s.awake = true;
                // The flag takes seasonFlagBreakSeconds to break, the same with a fist and a netherite axe; only in the plot.
                lord.teleportTo(s.flagX + 1.5, s.flagY, s.flagZ + 0.5);
                // Two chunks east of the plot (rx..rx+2 by rz-1..rz+1), still in the kit's forced chunks.
                stranger.teleportTo((kit.rx + 4) * 16 + 8.5, kit.y, kit.rz * 16 + 8.5);
                var breakSpeed = net.minecraft.world.entity.ai.attributes.Attributes.BLOCK_BREAK_SPEED;
                lord.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
                charter.mc.season.FlagDig.apply(rt, lord);
                charter.mc.season.FlagDig.apply(rt, stranger);
                helper.assertTrue(lord.getAttribute(breakSpeed).getModifier(charter.mc.season.FlagDig.MODIFIER) != null, "No dig modifier in the plot");
                helper.assertTrue(stranger.getAttribute(breakSpeed).getModifier(charter.mc.season.FlagDig.MODIFIER) == null, "A dig modifier outside the plot");
                int want = (int) Math.round(rt.knobs.seasonFlagBreakSeconds * 20);
                int fist = charter.mc.season.FlagDig.ticksToBreak(lord, s);
                lord.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.NETHERITE_AXE));
                charter.mc.season.FlagDig.apply(rt, lord);
                int axe = charter.mc.season.FlagDig.ticksToBreak(lord, s);
                helper.assertTrue(Math.abs(fist - want) <= 2 && Math.abs(axe - want) <= 2, "Fist " + fist + " and axe " + axe + " ticks, want " + want);
                lord.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);

                s.awake = true;
                helper.assertTrue(!stranger.gameMode.destroyBlock(flag), "A stranger broke the flag");
                helper.assertTrue(s.holder == null && kit.level.getBlockState(flag).is(BlockTags.BANNERS), "A stranger's break did something");

                // The holders take it by breaking the neutral flag: it stands again at once, theirs, and nothing drops.
                lord.teleportTo(s.flagX + 1.5, s.flagY, s.flagZ + 0.5);
                SeasonWorld.look(kit.server);
                helper.assertTrue(!lord.gameMode.destroyBlock(flag), "The vanilla break went through");
                helper.assertTrue(holders.equals(s.holder), "Breaking the neutral flag did not take it");
                helper.assertTrue(kit.level.getBlockState(flag).is(BlockTags.BANNERS), "The flag was not put back");
                AABB around = new AABB(flag).inflate(3);
                helper.assertTrue(kit.level.getEntitiesOfClass(ItemEntity.class, around).isEmpty(), "The flag dropped an item");
                helper.assertTrue(drum(lord), "The holders' member cannot beat the drum");
                helper.assertTrue(drum(merc), "The holders' contracted mercenary cannot beat the drum");
                helper.assertTrue(!drum(stranger), "A stranger can beat the drum");
                helper.assertTrue(!drum(rival), "A rival can beat the drum");
                helper.assertTrue(HolderNode.holds(rt, id(lord)), "HolderNode disagrees with the permission answer");

                // Refused at the first hit, not after the dig: the holder digs at no speed and is told why.
                lord.teleportTo(s.flagX + 1.5, s.flagY, s.flagZ + 0.5);
                charter.mc.season.FlagDig.apply(rt, lord);
                helper.assertTrue(charter.mc.season.FlagDig.ticksToBreak(lord, s) == Integer.MAX_VALUE, "The holder can still dig at their own flag");
                helper.assertTrue(charter.mc.season.SeasonWorld.refuseDig(lord, s), "The holder's first hit on their own flag was not refused");
                rival.teleportTo(s.flagX - 1.5, s.flagY, s.flagZ + 0.5);
                charter.mc.season.FlagDig.apply(rt, rival);
                helper.assertTrue(charter.mc.season.FlagDig.ticksToBreak(rival, s) == Integer.MAX_VALUE, "A rival with the gate shut can still dig");

                // The daily count (seasonDailyNeutral false): the day is scored, the holders keep the flag and the drum.
                long countAt = rt.clock.now();
                book.lastPassAt = countAt;
                book.nextCountAt = countAt;
                rt.engine.recordSystem(Seasons.pass(rt.state, rt.knobs, countAt, new Random(4)));
                helper.assertTrue(book.standing.size() == 1 && book.standing.getFirst() == s && holders.equals(s.holder),
                        "The daily count took the outpost from its holders");
                helper.assertTrue(kit.level.getBlockState(flag).is(BlockTags.BANNERS), "The flag went at the count");
                helper.assertTrue(drum(lord), "The holders lost the drum at the count");
                SeasonWorld.tend(kit.server);
                helper.assertTrue(kit.level.getBlockState(flag).is(BlockTags.BANNERS) && holders.equals(s.holder), "The flag went after the count");

                // The holders and their mercenary never break their own; a rival with no open gate cannot either.
                helper.assertTrue(!lord.gameMode.destroyBlock(flag) && holders.equals(s.holder), "The holders broke their own flag");
                helper.assertTrue(!merc.gameMode.destroyBlock(flag) && holders.equals(s.holder), "The holders' mercenary broke their flag");
                helper.assertTrue(!rival.gameMode.destroyBlock(flag) && holders.equals(s.holder), "A rival broke the flag with no horn");

                // An explosion at the flag leaves it standing. Everyone steps well away first.
                for (ServerPlayer p : new ServerPlayer[]{lord, rival, stranger, merc}) p.teleportTo(kit.rx * 16 + 1.5, kit.y, kit.rz * 16 - 14.5);
                kit.level.explode(null, s.flagX + 0.5, s.flagY + 0.5, s.flagZ + 0.5, 3.0f, Level.ExplosionInteraction.TNT);
                helper.assertTrue(kit.level.getBlockState(flag).is(BlockTags.BANNERS) && holders.equals(s.holder), "An explosion took the flag");
                // What the blast threw about is not the flag's: clear it so the next check sees only the flag.
                kit.level.getEntitiesOfClass(ItemEntity.class, around).forEach(net.minecraft.world.entity.Entity::discard);

                // An assault: refused while the gate is shut, taken once it opens. The old holders lose the drum at once.
                long now = rt.clock.now();
                SeasonBook.Assault a = new SeasonBook.Assault();
                a.id = book.nextAssaultId++;
                a.spot = s.spot;
                a.attacker = takers;
                a.defender = holders;
                a.blower = id(rival);
                a.hornAt = now;
                a.opensAt = now + Durations.minutes(10);
                a.closesAt = a.opensAt + Durations.minutes(10);
                book.assaults.add(a);
                // The takers fly a red banner (the kit's kingdoms have none set), so their flag can be told apart.
                rt.state.org(takers).orElseThrow().people.banner = "{\"item\":\"minecraft:red_banner\"}";
                helper.assertTrue(!rival.gameMode.destroyBlock(flag) && holders.equals(s.holder), "A rival broke the flag before the gate opened");
                a.opened = true;
                a.opensAt = now;
                a.closesAt = now + Durations.minutes(10);
                rival.teleportTo(s.flagX + 1.5, s.flagY, s.flagZ + 0.5);
                helper.assertTrue(!rival.gameMode.destroyBlock(flag), "The vanilla break went through for the rival");
                helper.assertTrue(takers.equals(s.holder), "Breaking the flag in the open gate did not take it");
                helper.assertTrue(kit.level.getBlockState(flag).is(((net.minecraft.world.item.BlockItem) net.minecraft.world.item.Items.BANNER.red()).getBlock()),
                        "The flag was not put back as the takers' own banner: " + kit.level.getBlockState(flag));
                helper.assertTrue(kit.level.getEntitiesOfClass(ItemEntity.class, around).isEmpty(), "The flag dropped an item for the takers");
                helper.assertTrue(book.assaultOn(s.spot).isEmpty(), "The assault stayed open after the take");
                helper.assertTrue(drum(rival), "The takers cannot beat the drum");
                helper.assertTrue(!drum(lord), "The old holders kept the drum after the flag fell");
                helper.assertTrue(!drum(merc), "The old holders' mercenary kept the drum");

                // The season ends: nobody has the drum, and the block the flag stood on is as it was.
                rt.engine.recordSystem(Seasons.end(rt.state, rt.knobs, rt.clock.now()));
                SeasonWorld.tend(kit.server);
                helper.assertTrue(!drum(rival), "The drum stayed after the season ended");
                charter.mc.season.FlagDig.apply(rt, lord);
                helper.assertTrue(lord.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.BLOCK_BREAK_SPEED)
                        .getModifier(charter.mc.season.FlagDig.MODIFIER) == null, "The dig modifier stayed after the season ended");
                helper.assertTrue(!kit.level.getBlockState(flag).is(BlockTags.BANNERS), "The flag stayed after the season ended");
            } finally {
                if (book.running) {
                    rt.engine.recordSystem(Seasons.end(rt.state, rt.knobs, rt.clock.now()));
                    SeasonWorld.tend(kit.server);
                }
                book.spots.clear();
                book.spots.addAll(spotsWas);
                book.table.clear();
                book.champion = null;
                book.championSeason = 0;
                book.champions.clear();
                if (contract != null) rt.state.guild.contracts.remove(contract);
                for (ServerPlayer p : new ServerPlayer[]{lord, rival, stranger, merc}) if (p != null) HolderNode.forget(p.getUUID());
                rt.knobs.seasonEnabled = enabledWas;
                rt.knobs.seasonOutposts = outpostsWas;
                rt.knobs.outpostCaptureByBreak = breakWas;
                rt.knobs.seasonDailyNeutral = dailyWas;
                rt.knobs.seasonFlagPadBlocks = padWas;
                rt.knobs.seasonBreakHoldSeconds = holdWas;
                rt.knobs.seasonHolderNode = nodeWas;
            }
        }
        helper.succeed();
    }
}
