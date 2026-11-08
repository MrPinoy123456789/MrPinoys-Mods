package charter.gametest;

import charter.gametest.mixin.FireHitAccess;
import charter.gametest.mixin.LightningFireAccess;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.entity.projectile.hurtingprojectile.SmallFireball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Outsiders cannot burn a kingdom (owner, 2026-11-07, after Aurelia's canopy caught fire from an ownerless fireball).
 * One test per way fire reaches protected land: fire lit inside it spreading ({@code fireInKingdoms}), a small fireball
 * with no owner, a stranger's or a member's, flint and steel and a fire charge used on the face of a block just outside
 * the border, a flaming arrow, a lightning bolt, and lava inside the land. Each has a control on neutral ground or for
 * a member, so a pass means the guard stopped a thing that really happens. Fire only ticks near a player under the
 * {@code fire_spread_radius_around_player} rule, so each test sets it to everywhere (-1) and puts it back, and every knob
 * and rule is restored in the same tick.
 */
public final class FireGuardGameTest {

    private static int spreadEverywhere(LandKit kit) {
        int was = kit.level.getGameRules().get(GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER);
        kit.level.getGameRules().set(GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER, -1, kit.server);
        return was;
    }

    private static void restoreSpread(LandKit kit, int was) {
        kit.level.getGameRules().set(GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER, was, kit.server);
    }

    private static boolean knob(boolean on) {
        boolean was = charter.mc.CharterServer.runtime().knobs.fireInKingdoms;
        charter.mc.CharterServer.runtime().knobs.fireInKingdoms = on;
        return was;
    }

    private static void set(LandKit kit, BlockPos pos, Block block) {
        kit.level.setBlockAndUpdate(pos, block.defaultBlockState());
    }

    /** Two rows of planks on the east side of {@code fire}, three wide and two high: the fuel a fire there would eat. */
    private static void fuel(LandKit kit, BlockPos fire) {
        for (int dz = -1; dz <= 1; dz++) {
            set(kit, fire.offset(1, 0, dz), Blocks.OAK_PLANKS);
            set(kit, fire.offset(1, 1, dz), Blocks.OAK_PLANKS);
        }
    }

    private static int count(LandKit kit, Block block, BlockPos from, BlockPos to) {
        int n = 0;
        for (BlockPos pos : BlockPos.betweenClosed(from, to)) {
            if (kit.level.getBlockState(pos).is(block)) n++;
        }
        return n;
    }

    /** Ticks a fire kept alight at {@code fire} many times with a fixed random, the way a long burn would. */
    private static void burn(LandKit kit, BlockPos fire, long seed) {
        RandomSource random = RandomSource.create(seed);
        for (int i = 0; i < 1500; i++) {
            if (!kit.level.getBlockState(fire).is(Blocks.FIRE)) set(kit, fire, Blocks.FIRE);
            kit.level.getBlockState(fire).tick(kit.level, fire, random);
        }
    }

    private static void clear(LandKit kit, BlockPos from, BlockPos to) {
        for (BlockPos pos : BlockPos.betweenClosed(from, to)) {
            if (!kit.level.getBlockState(pos).isAir()) set(kit, pos, Blocks.AIR);
        }
    }

    @GameTest(maxTicks = 100)
    public void fireLitInsideAKeepStaysPutUnlessTheKnobAllowsIt(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            kit.keep(kit.faction("Ember"));
            int rule = spreadEverywhere(kit);
            boolean was = knob(false);
            try {
                // Fire set straight inside the keep, the way a datapack's setblock or an unknown mod would.
                BlockPos inside = kit.pos(6, 0);
                BlockPos wild = kit.pos(-14, 0);
                fuel(kit, inside);
                fuel(kit, wild);
                burn(kit, inside, 11);
                burn(kit, wild, 11);
                helper.assertTrue(count(kit, Blocks.OAK_PLANKS, wild.offset(1, 0, -1), wild.offset(1, 1, 1)) < 6,
                        "The control fire on neutral ground burned nothing, so the test proves nothing");
                int left = count(kit, Blocks.OAK_PLANKS, inside.offset(1, 0, -1), inside.offset(1, 1, 1));
                helper.assertTrue(left == 6, "With fireInKingdoms off a fire inside the keep burned planks: " + left + " of 6 left");
                int fires = count(kit, Blocks.FIRE, inside.offset(-2, 0, -2), inside.offset(2, 3, 2));
                helper.assertTrue(fires <= 1, "With fireInKingdoms off a fire inside the keep spread: " + fires + " fires");

                // The knob on: fire spreads inside one owner's land as in the wild, and still never across the border.
                knob(true);
                clear(kit, inside.offset(-2, 0, -2), inside.offset(2, 3, 2));
                fuel(kit, inside);
                BlockPos edge = kit.pos(-1, 0);
                fuel(kit, edge);
                burn(kit, inside, 13);
                burn(kit, edge, 13);
                left = count(kit, Blocks.OAK_PLANKS, inside.offset(1, 0, -1), inside.offset(1, 1, 1));
                helper.assertTrue(left < 6, "With fireInKingdoms on a member's fire inside the keep burned nothing");
                int across = count(kit, Blocks.OAK_PLANKS, edge.offset(1, 0, -1), edge.offset(1, 1, 1));
                helper.assertTrue(across == 6, "With fireInKingdoms on fire crossed the border into the keep: " + across + " of 6 left");
            } finally {
                knob(was);
                restoreSpread(kit, rule);
            }
            helper.succeed();
        }
    }

    /** Lands a small fireball on the floor at {@code pos} and says whether a fire was set there. */
    private static boolean fireballLights(LandKit kit, BlockPos pos, Player owner) {
        set(kit, pos, Blocks.AIR);
        SmallFireball ball = new SmallFireball(kit.level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, Vec3.ZERO);
        if (owner != null) ball.setOwner(owner);
        BlockPos floor = pos.below();
        ((FireHitAccess) ball).charter$onHitBlock(new BlockHitResult(Vec3.atCenterOf(floor).add(0, 0.5, 0), Direction.UP, floor, false));
        boolean lit = kit.level.getBlockState(pos).is(Blocks.FIRE);
        set(kit, pos, Blocks.AIR);
        return lit;
    }

    @GameTest(maxTicks = 100)
    public void fireballsLightAKeepOnlyForItsMembers(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Blaze");
            kit.keep(lord);
            ServerPlayer stranger = kit.outsider();
            BlockPos inside = kit.pos(6, 2);
            BlockPos wild = kit.pos(-6, 2);
            helper.assertTrue(fireballLights(kit, wild, null), "Control: an ownerless fireball lit nothing on neutral ground");
            helper.assertTrue(!fireballLights(kit, inside, null),
                    "An ownerless fireball (a dispenser's, or a bow's summoned one) set fire inside a keep");
            helper.assertTrue(!fireballLights(kit, inside, stranger), "A stranger's fireball set fire inside a keep");
            helper.assertTrue(fireballLights(kit, inside, lord), "A member's own fireball could not set fire in their keep");
            helper.succeed();
        }
    }

    /** The player uses an item on a face of {@code clicked}; says whether fire now stands on the block that face points at. */
    private static boolean useLights(LandKit kit, ServerPlayer player, ItemStack stack, BlockPos clicked, Direction face) {
        BlockPos target = clicked.relative(face);
        set(kit, target, Blocks.AIR);
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        Vec3 at = Vec3.atCenterOf(clicked).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
        player.gameMode.useItemOn(player, kit.level, stack, InteractionHand.MAIN_HAND, new BlockHitResult(at, face, clicked, false));
        boolean lit = kit.level.getBlockState(target).is(Blocks.FIRE);
        set(kit, target, Blocks.AIR);
        return lit;
    }

    @GameTest(maxTicks = 100)
    public void flintAndFireChargesCannotReachOverTheBorder(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Flint");
            kit.keep(lord);
            lord.teleportTo(kit.border - 4, kit.y, kit.zc);
            ServerPlayer stranger = kit.outsider();
            // A stone block on neutral ground right against the border; its east face points into the keep.
            BlockPos post = kit.pos(-1, 0);
            set(kit, post, Blocks.STONE);
            for (var item : new net.minecraft.world.item.Item[] {Items.FLINT_AND_STEEL, Items.FIRE_CHARGE}) {
                String name = item == Items.FLINT_AND_STEEL ? "flint and steel" : "a fire charge";
                helper.assertTrue(useLights(kit, stranger, new ItemStack(item), post, Direction.WEST),
                        "Control: a stranger's " + name + " lit nothing on neutral ground");
                helper.assertTrue(!useLights(kit, stranger, new ItemStack(item), post, Direction.EAST),
                        "A stranger's " + name + " on a block outside the border set fire inside the keep");
                helper.assertTrue(useLights(kit, lord, new ItemStack(item), post, Direction.EAST),
                        "A member's " + name + " could not light their own keep from just outside it");
            }
            helper.succeed();
        }
    }

    /** A flaming arrow strikes an unlit campfire at {@code pos}; says whether the campfire is lit after. */
    private static boolean arrowLights(LandKit kit, BlockPos pos, Player owner) {
        BlockState unlit = Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, false);
        kit.level.setBlockAndUpdate(pos, unlit);
        Arrow arrow = new Arrow(kit.level, pos.getX() + 0.5, pos.getY() + 1.5, pos.getZ() + 0.5, new ItemStack(Items.ARROW), null);
        if (owner != null) arrow.setOwner(owner);
        arrow.setRemainingFireTicks(100);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos).add(0, 0.5, 0), Direction.UP, pos, false);
        kit.level.getBlockState(pos).onProjectileHit(kit.level, kit.level.getBlockState(pos), hit, arrow);
        boolean lit = kit.level.getBlockState(pos).getValue(CampfireBlock.LIT);
        set(kit, pos, Blocks.AIR);
        return lit;
    }

    @GameTest(maxTicks = 100)
    public void flamingArrowsLightNothingInAKeepForStrangers(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Arrow");
            kit.keep(lord);
            ServerPlayer stranger = kit.outsider();
            BlockPos inside = kit.pos(6, -2);
            BlockPos wild = kit.pos(-6, -2);
            helper.assertTrue(arrowLights(kit, wild, stranger), "Control: a flaming arrow lit no campfire on neutral ground");
            helper.assertTrue(!arrowLights(kit, inside, stranger), "A stranger's flaming arrow lit a campfire inside a keep");
            helper.assertTrue(!arrowLights(kit, inside, null), "An ownerless flaming arrow lit a campfire inside a keep");
            helper.assertTrue(arrowLights(kit, inside, lord), "A member's flaming arrow could not light their own campfire");
            helper.succeed();
        }
    }

    /** A bolt called by {@code cause} (null for natural lightning) sets its fire at {@code pos}; says whether it lit. */
    private static boolean boltLights(LandKit kit, BlockPos pos, ServerPlayer cause) {
        set(kit, pos, Blocks.AIR);
        LightningBolt bolt = new LightningBolt(EntityTypes.LIGHTNING_BOLT, kit.level);
        bolt.setPos(Vec3.atBottomCenterOf(pos));
        if (cause != null) bolt.setCause(cause);
        ((LightningFireAccess) bolt).charter$spawnFire(0);
        boolean lit = kit.level.getBlockState(pos).is(Blocks.FIRE);
        set(kit, pos, Blocks.AIR);
        return lit;
    }

    @GameTest(maxTicks = 100)
    public void lightningSetsNoFireInAKeepUnlessAMemberCalledIt(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Storm");
            kit.keep(lord);
            ServerPlayer stranger = kit.outsider();
            int rule = spreadEverywhere(kit);
            try {
                BlockPos inside = kit.pos(8, 3);
                BlockPos wild = kit.pos(-8, 3);
                helper.assertTrue(boltLights(kit, wild, null), "Control: natural lightning set no fire on neutral ground");
                helper.assertTrue(!boltLights(kit, inside, stranger), "A stranger's Channeling bolt set fire inside a keep");
                helper.assertTrue(!boltLights(kit, inside, null), "A bolt with no player behind it set fire inside a keep");
                helper.assertTrue(boltLights(kit, inside, lord), "A member's own Channeling bolt set no fire in their keep");
            } finally {
                restoreSpread(kit, rule);
            }
            helper.succeed();
        }
    }

    /** Lava at {@code lava} under a roof of planks two up; random ticks it and counts the fires it lit around it. */
    private static int lavaFires(LandKit kit, BlockPos lava) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) set(kit, lava.offset(dx, 2, dz), Blocks.OAK_PLANKS);
        }
        set(kit, lava, Blocks.LAVA);
        RandomSource random = RandomSource.create(5);
        for (int i = 0; i < 2000; i++) kit.level.getFluidState(lava).randomTick(kit.level, lava, random);
        int fires = count(kit, Blocks.FIRE, lava.offset(-3, 0, -3), lava.offset(3, 4, 3));
        clear(kit, lava.offset(-3, 0, -3), lava.offset(3, 4, 3));
        return fires;
    }

    @GameTest(maxTicks = 100)
    public void lavaInsideAKeepLightsNothingWithTheKnobOff(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            kit.keep(kit.faction("Magma"));
            int rule = spreadEverywhere(kit);
            boolean was = knob(false);
            try {
                helper.assertTrue(lavaFires(kit, kit.pos(-10, 0)) > 0, "Control: lava on neutral ground lit nothing");
                int inside = lavaFires(kit, kit.pos(8, 0));
                helper.assertTrue(inside == 0, "With fireInKingdoms off lava inside a keep lit " + inside + " fires");
            } finally {
                knob(was);
                restoreSpread(kit, rule);
            }
            helper.succeed();
        }
    }
}
